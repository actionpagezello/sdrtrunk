/*
 * *****************************************************************************
 * Copyright (C) 2014-2026 Dennis Sheirer
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>
 * ****************************************************************************
 */

package io.github.dsheirer.source.tuner.ui;

import io.github.dsheirer.buffer.FloatNativeBuffer;
import io.github.dsheirer.identifier.Identifier;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.message.SyncLossMessage;
import io.github.dsheirer.protocol.Protocol;
import io.github.dsheirer.sample.Listener;
import io.github.dsheirer.source.tuner.TunerNoiseFloorEstimator;
import io.github.dsheirer.source.tuner.TunerSignalMonitor;
import io.github.dsheirer.source.tuner.channel.TunerChannel;
import io.github.dsheirer.source.tuner.gain.GainOptimizer;
import io.github.dsheirer.source.tuner.gain.GainOptimizerRule;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Gain comparison test feature (temporary): the rules that work on the sweep's measurements.
 */
public class GainComparisonTest
{
    private static final TunerChannel CONTROL = new TunerChannel(854_937_500L, 12_500);
    private static final String NAME = "MSP Control";
    private static final long MINUTE = 60_000;

    /**
     * A setting of an RTL-like tuner, 3 dB a setting from 0 dB.
     * @param noise floor, dBFS
     * @param ratio of the control channel, dB (both rules get it)
     * @param peak dBFS over the measuring time
     * @param clipped percent of samples at full scale over the measuring time
     * @param rate valid messages a second on the control channel
     */
    private static GainComparison.Step step(int index, double noise, double ratio, double peak, double clipped,
                                            double rate)
    {
        TunerSignalMonitor.Reading reading = new TunerSignalMonitor.Reading(1_000_000, clipped, peak, 0);
        //The rules' own two-second view saw no clipping unless the whole measuring time did
        GainSweep.StepResult ours = new GainSweep.StepResult(index, String.format("%.1f dB", index * 3.0), noise,
            ratio + 2, peak, clipped, 0, 0.5, ratio);
        GainOptimizer.StepMeasurement optimizer = new GainOptimizer.StepMeasurement(index, Map.of(CONTROL, ratio),
            Math.pow(10.0, peak / 20.0), Math.pow(10.0, peak / 20.0) >= GainOptimizer.PEAK_LIMIT, 0.2);
        Map<String,Double> rates = new LinkedHashMap<>();
        rates.put(NAME, rate);
        rates.put("County Fire", 0.0);
        return new GainComparison.Step(ours, optimizer, reading, rates, 8.0);
    }

    private static TunerSignalMonitor.History history(double clippedPercent, double peakDbfs, long coveredMs)
    {
        return new TunerSignalMonitor.History(new TunerSignalMonitor.Reading(1_000_000, clippedPercent, peakDbfs, 0),
            coveredMs);
    }

    /**
     * Ten settings.  The tuner's own noise is -80 dBFS and the noise floor has risen 3 dB by setting 4.  The control
     * channel's ratio is flat from setting 3.  Decoding is full up to setting 6, drops at 7 (a second carrier shares
     * the converter) and the tuner clips from 8.
     */
    private static List<GainComparison.Step> strongCarrier()
    {
        List<GainComparison.Step> steps = new ArrayList<>();
        double[] noise = {-80, -80, -80, -79, -77, -74, -71, -68, -65, -62};
        double[] ratio = {12, 18, 24, 29.6, 30, 30, 30, 30, 29, 27};
        double[] peak = {-40, -37, -34, -31, -28, -25, -22, -6, -0.5, 0};
        double[] clipped = {0, 0, 0, 0, 0, 0, 0, 0, 2.5, 30};
        double[] rate = {12, 30, 39.5, 40, 40, 40, 39.8, 33, 20, 4};

        for(int x = 0; x < noise.length; x++)
        {
            steps.add(step(x, noise[x], ratio[x], peak[x], clipped[x], rate[x]));
        }

        return steps;
    }

    private static IMessage message(boolean valid)
    {
        return new IMessage()
        {
            @Override
            public long getTimestamp()
            {
                return 0;
            }

            @Override
            public boolean isValid()
            {
                return valid;
            }

            @Override
            public Protocol getProtocol()
            {
                return Protocol.APCO25;
            }

            @Override
            public int getTimeslot()
            {
                return 0;
            }

            @Override
            public List<Identifier> getIdentifiers()
            {
                return List.of();
            }
        };
    }

    @Test
    void onlyDecodedMessagesAreCounted()
    {
        GainComparison.MessageCounter counter = new GainComparison.MessageCounter();
        counter.receive(message(true));
        counter.receive(message(false));
        //Reports valid, but it is the decoder saying it lost the signal
        counter.receive(new SyncLossMessage(0, 4800, Protocol.APCO25));
        counter.receive(message(true));
        assertEquals(2, counter.count());
    }

    private static final List<String> CONTROLS = List.of(NAME);

    private static GainComparison.Context context(List<GainComparison.Step> steps)
    {
        return GainComparison.context(steps, CONTROLS);
    }

    @Test
    void aControlChannelIsCountedWhenItDecodes()
    {
        List<GainComparison.Step> steps = strongCarrier();
        GainComparison.Context context = context(steps);
        assertEquals(List.of(NAME), context.counted());
        assertEquals(1.0, GainComparison.decodeShare(context, steps.get(4)), 1E-9);
        assertEquals(33.0 / 40.0, GainComparison.decodeShare(context, steps.get(7)), 1E-9);
    }

    /**
     * gaintest-1 counted a conventional channel that had transmissions during the sweep, and then scored the
     * settings where nobody spoke 0% for it (12-16: Somerville, Paxton, Monson).
     */
    @Test
    void aBusyConventionalChannelIsNotCounted()
    {
        List<GainComparison.Step> steps = new ArrayList<>();

        for(GainComparison.Step step : strongCarrier())
        {
            Map<String,Double> rates = new LinkedHashMap<>(step.messageRates());
            //As Chelsea Police at Somerville on 12-16: decodes at most settings, at whatever rate the traffic gives
            rates.put("Chelsea Police", new double[]{0, 6.2, 4.2, 7.2, 16.2, 28.7, 14.4, 19.6, 0, 36.2}[step.index()]);
            steps.add(new GainComparison.Step(step.ours(), step.optimizer(), step.window(), rates, 8.0));
        }

        assertEquals(List.of(NAME), GainComparison.context(steps, CONTROLS).counted());
        //A channel that decodes steadily is counted without being a control channel by its decoder
        assertEquals(List.of(NAME), GainComparison.context(steps, List.of()).counted());
    }

    @Test
    void withNothingDecodingThereIsNoDecodingPick()
    {
        List<GainComparison.Step> steps = new ArrayList<>();

        for(GainComparison.Step step : strongCarrier())
        {
            steps.add(new GainComparison.Step(step.ours(), step.optimizer(), step.window(), Map.of("County Fire", 0.0),
                8.0));
        }

        GainComparison.Context context = context(steps);
        assertTrue(context.counted().isEmpty());
        assertTrue(Double.isNaN(GainComparison.decodeShare(context, steps.get(3))));
        assertEquals(-1, GainComparison.decodePick(context).index());
    }

    @Test
    void decodingPicksTheNoiseFloorSettingWhenDecodingIsGoodThere()
    {
        //Decoding is within 92% of the best from setting 2 to setting 6; the noise floor setting 4 is inside
        GainComparison.Context context = context(strongCarrier());
        int[] window = GainComparison.decodeWindow(context);
        assertEquals(2, window[0]);
        assertEquals(6, window[2]);
        assertEquals(4, GainComparison.decodePick(context).index());
    }

    @Test
    void noiseFloorSettingIsWhereTheNoiseHasRisenThreeDecibels()
    {
        assertEquals(4, GainComparison.noiseFloorIndex(context(strongCarrier())));
    }

    @Test
    void historyStopsAHigherSettingWhenItIsShortOrOverloaded()
    {
        List<GainComparison.Step> steps = strongCarrier();
        assertEquals(5, GainComparison.historyCeiling(steps, 5, history(0, -20, 2 * MINUTE), new StringBuilder()));
        assertEquals(4, GainComparison.historyCeiling(steps, 5, history(1.5, -0.1, 20 * MINUTE), new StringBuilder()));
        //Peak -12 dBFS leaves 9 dB: three settings of 3 dB
        assertEquals(8, GainComparison.historyCeiling(steps, 5, history(0, -12, 20 * MINUTE), new StringBuilder()));
        assertEquals(Integer.MAX_VALUE, GainComparison.historyCeiling(steps, -1, null, new StringBuilder()));
    }

    @Test
    void theOptimizerRuleChoosesAsTheOptimizerDoes()
    {
        List<GainOptimizer.StepMeasurement> measurements = new ArrayList<>();

        for(GainComparison.Step step : strongCarrier())
        {
            measurements.add(step.optimizer());
        }

        Set<TunerChannel> survivors = new LinkedHashSet<>(List.of(CONTROL));
        GainOptimizerRule.Choice choice = GainOptimizerRule.choose(measurements, survivors, step -> "step " + step);
        //Lowest setting within 0.5 dB of the best ratio (30 dB): 29.6 dB at setting 3
        assertEquals(3, choice.step(), choice.message());
        assertEquals(29.6, choice.ratio(), 1E-9);
        assertTrue(choice.message().startsWith("step 3"), choice.message());
    }

    @Test
    void theOptimizerRuleFailsWithoutAContinuousSignal()
    {
        List<GainOptimizer.StepMeasurement> measurements = new ArrayList<>();

        for(int x = 0; x < 6; x++)
        {
            measurements.add(new GainOptimizer.StepMeasurement(x, Map.of(CONTROL, 0.4 + 0.1 * x), 0.1, false, 0.2));
        }

        GainOptimizerRule.Choice choice = GainOptimizerRule.choose(measurements, new LinkedHashSet<>(List.of(CONTROL)),
            String::valueOf);
        assertFalse(choice.chose());
        assertTrue(choice.message().contains("continuous signal"), choice.message());
    }

    /**
     * The optimizer's rule is silent when an idle channel shares the tuner (22 of 30 tuners on 12-16).  On the
     * control channels alone it chooses.
     */
    @Test
    void theOptimizerRuleOnTheControlChannelsAloneIsNotSilencedByAnIdleChannel()
    {
        TunerChannel idle = new TunerChannel(855_000_000L, 12_500);
        List<GainComparison.Step> steps = new ArrayList<>();
        List<GainOptimizer.StepMeasurement> all = new ArrayList<>();

        for(GainComparison.Step step : strongCarrier())
        {
            Map<TunerChannel,Double> ratios = new java.util.HashMap<>(step.optimizer().ratios());
            ratios.put(idle, 0.2);
            GainOptimizer.StepMeasurement measurement = new GainOptimizer.StepMeasurement(step.index(), ratios,
                step.optimizer().peak(), step.optimizer().overloaded(), step.optimizer().uncertainty());
            all.add(measurement);
            steps.add(new GainComparison.Step(step.ours(), measurement, step.window(), step.messageRates(), 8.0));
        }

        Set<TunerChannel> survivors = new LinkedHashSet<>(List.of(CONTROL, idle));
        assertFalse(GainOptimizerRule.choose(all, survivors, String::valueOf).chose());
        GainOptimizerRule.Choice control = GainComparison.controlChoice(context(steps), survivors,
            List.of(CONTROL.getFrequency()));
        assertEquals(3, control.step(), control.message());
        //No control channel among the optimizer's channels: no choice to give
        assertEquals(null, GainComparison.controlChoice(context(steps), survivors, List.of(1L)));
    }

    @Test
    void combinedRaisesTheControlChannelChoiceToTheNoiseFloorSetting()
    {
        List<GainComparison.Step> steps = strongCarrier();
        GainOptimizerRule.Choice control = new GainOptimizerRule.Choice(3, 29.6, 30, 0.5, "9.0 dB.");
        GainComparison.Pick pick = GainComparison.combinedPick(context(steps), 5, history(0, -25, 20 * MINUTE),
            control);
        assertEquals(4, pick.index(), pick.explanation());
        assertTrue(pick.explanation().contains("Raised to the noise floor setting"), pick.explanation());
    }

    @Test
    void combinedKeepsAControlChannelChoiceAboveTheNoiseFloorSetting()
    {
        List<GainComparison.Step> steps = strongCarrier();
        GainOptimizerRule.Choice control = new GainOptimizerRule.Choice(6, 30, 30, 0.5, "18.0 dB.");
        assertEquals(6, GainComparison.combinedPick(context(steps), 5, history(0, -12, 20 * MINUTE), control).index());
    }

    @Test
    void combinedNeverPicksAnOverloadedSetting()
    {
        List<GainComparison.Step> steps = strongCarrier();
        //Setting 8 clips
        GainOptimizerRule.Choice control = new GainOptimizerRule.Choice(8, 30, 30, 0.5, "24.0 dB.");
        GainComparison.Pick pick = GainComparison.combinedPick(context(steps), 5, history(0, -12, 20 * MINUTE),
            control);
        assertEquals(7, pick.index(), pick.explanation());
        assertTrue(pick.explanation().contains("Limited to"), pick.explanation());
    }

    @Test
    void combinedFollowsTheHistory()
    {
        List<GainComparison.Step> steps = strongCarrier();
        GainOptimizerRule.Choice control = new GainOptimizerRule.Choice(6, 30, 30, 0.5, "18.0 dB.");
        //The tuner overloaded at its own setting 5 over the last 20 minutes: nothing above 4
        GainComparison.Pick pick = GainComparison.combinedPick(context(steps), 5, history(1.5, -0.1, 20 * MINUTE),
            control);
        assertEquals(4, pick.index(), pick.explanation());
    }

    @Test
    void combinedSaysWhenNoSettingServesBothWeakChannelsAndTheStrongCarrier()
    {
        List<GainComparison.Step> steps = strongCarrier();
        //Overloaded in the history at setting 3: only 0 to 2 are allowed, below the noise floor setting 4
        GainComparison.Pick pick = GainComparison.combinedPick(context(steps), 3, history(1.5, -0.1, 20 * MINUTE),
            null);
        assertEquals(2, pick.index(), pick.explanation());
        assertTrue(pick.explanation().contains("NO SETTING SATISFIES BOTH"), pick.explanation());
    }

    @Test
    void combinedIsTheNoiseFloorSettingWithoutAControlChannelChoice()
    {
        List<GainComparison.Step> steps = strongCarrier();
        GainOptimizerRule.Choice failed = new GainOptimizerRule.Choice(-1, Double.NaN, 3, 0.5, "too weak");
        assertEquals(4, GainComparison.combinedPick(context(steps), 5, history(0, -25, 20 * MINUTE), failed).index());
        assertEquals(4, GainComparison.combinedPick(context(steps), 5, history(0, -25, 20 * MINUTE), null).index());
    }

    /**
     * gaintest-1's combination fell to the lowest gain whenever no setting passed every test, decoding included, and
     * picked settings that decoded nothing (12-16: Summit 800 setting 1, Paxton RSP1B LNA 9).  Now only overload at
     * every allowed setting sends it there.
     */
    @Test
    void combinedIsTheLowestGainOnlyWhenEverySettingOverloads()
    {
        List<GainComparison.Step> steps = new ArrayList<>();

        for(int x = 0; x < 6; x++)
        {
            //As Monson 23140980 on 12-16: samples at full scale at every setting
            steps.add(step(x, -50 + x, 20, 0.0, 47.0 + 10 * x, x == 0 ? 34 : 2));
        }

        GainComparison.Pick pick = GainComparison.combinedPick(context(steps), 0, history(20.8, 0, 30 * MINUTE), null);
        assertEquals(0, pick.index(), pick.explanation());
        assertTrue(pick.explanation().contains("attenuator"), pick.explanation());
    }

    @Test
    void scoreSaysOverloadDecodingLossAndHowFarBelowTheNoiseFloorSetting()
    {
        List<GainComparison.Step> steps = strongCarrier();
        GainComparison.Context context = context(steps);
        GainComparison.Score low = GainComparison.score(context, steps.get(2), 4);
        assertFalse(low.overloaded());
        assertEquals(2, low.stepsBelowFloor());
        assertTrue(low.decodesFully());
        GainComparison.Score lossy = GainComparison.score(context, steps.get(7), 4);
        assertFalse(lossy.overloaded());
        assertFalse(lossy.decodesFully());
        assertTrue(lossy.describe().contains("LOSS"), lossy.describe());
        GainComparison.Score clipped = GainComparison.score(context, steps.get(8), 4);
        assertTrue(clipped.overloaded());
        assertTrue(clipped.describe().startsWith("OVERLOAD"), clipped.describe());
        //An 8 second count within a few percent of the best is not a loss (gaintest-1 said LOSS at 96%)
        assertTrue(new GainComparison.Score(false, false, 0.94, 0).decodesFully());
    }

    /**
     * The Paxton RSP1B sweep of 12-16 (LNA 9 down to LNA 0), as logged.  The noise floor leaps 12.9 dB from LNA 5 to
     * LNA 4 while the signals rise 6.5 dB and no sample is at full scale; decoding is whole only at LNA 5.
     */
    private static List<GainComparison.Step> paxtonRsp1b()
    {
        double[] noise = {-84.5, -75.8, -74.8, -72.7, -69.6, -56.7, -50.8, -45.4, -46.6, -45.9};
        double[] signal = {5.1, 22.3, 27.3, 32.1, 34.6, 28.2, 24.1, 19.3, 19.8, 19.8};
        double[] peak = {-38.9, -30.5, -25.0, -19.3, -13.2, -7.9, -2.8, -0.0, -0.0, -0.0};
        int[] events = {0, 0, 0, 0, 0, 0, 58, 227, 298, 231};
        String[] names = {"MSP Troop C Analog", "MSP Analog Athol", "Worcester Simulcast", "Cambridge Simulcast",
            "Boston City Simulcast", "RISCON East Simulcast"};
        double[][] rates = {
            {30.1, 31.2, 31.0, 31.0, 31.5, 31.6, 32.0, 31.9, 32.1, 31.6},
            {0.0, 14.2, 30.9, 31.6, 30.5, 30.5, 21.8, 2.7, 4.9, 3.7},
            {36.0, 39.4, 39.2, 39.8, 39.2, 39.1, 39.4, 39.7, 39.7, 39.1},
            {0.0, 7.5, 18.8, 15.5, 18.3, 12.4, 10.0, 4.9, 5.8, 4.6},
            {0.0, 37.9, 40.2, 40.2, 39.9, 39.4, 37.1, 31.4, 30.6, 35.3},
            {0.0, 0.1, 24.4, 37.3, 39.7, 19.3, 1.4, 0.1, 0.0, 0.1}};
        List<GainComparison.Step> steps = new ArrayList<>();

        for(int x = 0; x < noise.length; x++)
        {
            Map<String,Double> each = new LinkedHashMap<>();

            for(int n = 0; n < names.length; n++)
            {
                each.put(names[n], rates[n][x]);
            }

            steps.add(new GainComparison.Step(new GainSweep.StepResult(x, "LNA " + (9 - x), noise[x], signal[x],
                peak[x], 0.0, events[x], 0.5, Double.NaN), null,
                new TunerSignalMonitor.Reading(1_000_000, 0.0, peak[x], events[x]), each, 8.0));
        }

        return steps;
    }

    @Test
    void aNoiseFloorJumpIsAFrontEndOverload()
    {
        List<GainComparison.Step> steps = paxtonRsp1b();
        //LNA 9 to LNA 8 is +8.7 dB of noise, but the signals rise 25.9 dB: that is gain, not overload
        assertEquals(5, GainComparison.frontEndOverloadIndex(steps));
        GainComparison.Context context = GainComparison.context(steps, List.of());
        assertFalse(steps.get(5).isOverloaded(), "no sample at full scale and no tuner report at LNA 4");
        assertTrue(context.overloaded(steps.get(5)));
        assertFalse(context.overloaded(steps.get(4)));
        assertEquals(-1, GainComparison.frontEndOverloadIndex(strongCarrier()));
    }

    @Test
    void paxtonSweepPicksTheOneSettingThatDecodesEveryControlChannel()
    {
        List<GainComparison.Step> steps = paxtonRsp1b();
        GainComparison.Context context = GainComparison.context(steps, List.of("MSP Troop C Analog",
            "MSP Analog Athol"));
        assertEquals(6, context.counted().size(), context.counted().toString());
        //Noise floor setting LNA 6; decoding is whole only at LNA 5
        assertEquals(3, GainComparison.noiseFloorIndex(context));
        int[] window = GainComparison.decodeWindow(context);
        assertEquals(4, window[0]);
        assertEquals(4, window[2]);
        GainComparison.Pick pick = GainComparison.decodePick(context);
        assertEquals(4, pick.index(), pick.explanation());
        //His setting that day, LNA 4: a loss and a front end overload
        GainComparison.Score score = GainComparison.score(context, steps.get(5), 3);
        assertFalse(score.decodesFully());
        assertTrue(score.describe().startsWith("OVERLOAD (noise floor jump)"), score.describe());
        //The combination never goes above the jump, and no longer falls to LNA 9
        GainComparison.Pick combined = GainComparison.combinedPick(context, 5, history(0, -8, 30 * MINUTE), null);
        assertEquals(3, combined.index(), combined.explanation());
    }

    @Test
    void comparisonGivesFourPicksAndALogText()
    {
        List<GainComparison.Step> steps = strongCarrier();
        GainComparison.Result result = GainComparison.compare(steps, 5, history(0, -25, 20 * MINUTE), NAME,
            new LinkedHashSet<>(List.of(CONTROL)), CONTROLS, Map.of(NAME, CONTROL.getFrequency()));
        assertEquals(4, result.picks().size());
        assertEquals("Gain Check", result.picks().get(0).name());
        //The Gain Check's own recommendation, from the same results
        List<GainSweep.StepResult> ours = new ArrayList<>();

        for(GainComparison.Step step : steps)
        {
            ours.add(step.ours());
        }

        assertEquals(GainSweep.recommend(ours, 5, history(0, -25, 20 * MINUTE), NAME).index(),
            result.picks().get(0).index());
        assertEquals(3, result.picks().get(1).index());
        assertEquals(4, result.picks().get(2).index());
        //The optimizer's rule on the control channel chose 3; raised to the noise floor setting 4
        assertEquals(4, result.picks().get(3).index(), result.picks().get(3).explanation());
        assertEquals(4, result.floorIndex());
        assertEquals(-1, result.jumpIndex());
        String text = GainComparison.describe(result);
        assertTrue(text.contains("Optimizer rule: 9.0 dB"), text);
        assertTrue(text.contains("Decoding: 12.0 dB"), text);
        assertTrue(text.contains("MSP Control (854.9375 MHz)"), text);
        assertTrue(text.contains("MSP Control 33.0 msg/s"), text);
        //Every channel's ratio at every setting, the control channels starred
        assertTrue(text.contains("ratios [854.9375*=30.0]"), text);
        assertTrue(text.contains("24.0 dB:") && text.contains("OVERLOAD"), text);
    }

    /**
     * A whole sweep on a simulated tuner: noise and a control channel carrier scaled by the gain, converter noise that
     * is not, clipping at the top setting, and a decoder that loses messages at the lowest and the top settings.
     */
    @Test
    void sweepMeasuresEverySettingForBothRulesAndCountsMessages() throws Exception
    {
        //Gain settings are applied on the JavaFX application thread
        System.setProperty("glass.platform", "Headless");

        try
        {
            javafx.application.Platform.startup(() -> {});
        }
        catch(IllegalStateException alreadyStarted)
        {
            //Started by another test
        }

        double[] gains = {0.002, 0.02, 0.2, 2.0};
        //Messages a second the simulated decoder gives at each setting
        int[] rates = {4, 40, 40, 10};
        AtomicInteger setting = new AtomicInteger(0);
        TunerNoiseFloorEstimator estimator = new TunerNoiseFloorEstimator(() -> 100_000_000L, () -> 2_400_000.0,
            () -> 2_000_000);
        TunerSignalMonitor monitor = new TunerSignalMonitor(() -> "simulated");
        AtomicBoolean running = new AtomicBoolean(true);
        List<Listener<IMessage>> listeners = new CopyOnWriteArrayList<>();

        Thread generator = new Thread(() -> {
            Random random = new Random(1);
            int length = 32768;
            long n = 0;
            double owed = 0;
            long last = System.nanoTime();

            while(running.get())
            {
                double gain = gains[setting.get()];
                float[] samples = new float[length * 2];

                for(int x = 0; x < length; x++, n++)
                {
                    double phase = 2 * Math.PI * n * 0.15;
                    double i = gain * (0.05 * random.nextGaussian() + 0.4 * Math.cos(phase));
                    double q = gain * (0.05 * random.nextGaussian() + 0.4 * Math.sin(phase));
                    i += 0.004 * random.nextGaussian();
                    q += 0.004 * random.nextGaussian();
                    samples[2 * x] = (float)Math.max(-1, Math.min(1, i));
                    samples[2 * x + 1] = (float)Math.max(-1, Math.min(1, q));
                }

                FloatNativeBuffer buffer = new FloatNativeBuffer(samples, System.currentTimeMillis(), 2400);
                estimator.receive(buffer);
                monitor.receive(buffer);
                //The decoder's messages for the time since the last buffer, and a sync loss message with each
                long now = System.nanoTime();
                owed += rates[setting.get()] * ((now - last) / 1E9);
                last = now;

                while(owed >= 1.0)
                {
                    owed -= 1.0;

                    for(Listener<IMessage> listener : listeners)
                    {
                        listener.receive(message(true));
                        listener.receive(new SyncLossMessage(0, 4800, Protocol.APCO25));
                    }
                }

                try
                {
                    Thread.sleep(length / 2400);
                }
                catch(InterruptedException e)
                {
                    return;
                }
            }
        });
        generator.setDaemon(true);
        generator.start();

        GainSteps steps = new GainSteps()
        {
            public boolean isAvailable() { return true; }
            public String getUnavailableReason() { return ""; }
            public String getControlName() { return "Gain"; }
            public int count() { return gains.length; }
            public int current() { return setting.get(); }
            public String label(int index) { return "step " + index; }
            public void apply(int index) { setting.set(index); }
        };
        GainComparison.MessageSource source = new GainComparison.MessageSource()
        {
            public String name() { return "Simulated control"; }
            public long frequency() { return 100_360_000L; }
            public void addListener(Listener<IMessage> listener) { listeners.add(listener); }
            public void removeListener(Listener<IMessage> listener) { listeners.remove(listener); }
        };
        //The tone at 0.15 cycles per sample sits 360 kHz above the 100 MHz center
        TunerChannel channel = new TunerChannel(100_360_000L, 12_500);
        SortedSet<TunerChannel> channels = new TreeSet<>(List.of(channel));
        setting.set(1);

        try
        {
            GainComparison comparison = new GainComparison(steps, estimator, monitor,
                List.of(new GainCheckReference.Candidate("Simulated control", 100_360_000L, 12_500)), () -> channels,
                () -> 0, List.of(source));
            comparison.setMeasureMs(4000);
            List<GainComparison.Step> measured = comparison.run(new GainComparison.ProgressListener()
            {
                public void stepStarted(int step, int of, String label) {}
                public void stepMeasured(GainComparison.Step step) {}
            });

            assertEquals(4, measured.size());
            assertEquals(1, setting.get(), "the original setting is put back");
            assertTrue(listeners.isEmpty(), "the message listeners are removed");
            assertEquals("Simulated control", comparison.getReference() != null ?
                comparison.getReference().name() : null);
            assertEquals(Set.of(channel), comparison.getSurvivors());

            //Gain Check's view
            assertFalse(measured.get(2).isOverloaded(), measured.toString());
            assertTrue(measured.get(3).isOverloaded(), measured.toString());
            assertTrue(measured.get(2).ours().referenceSnrDb() > measured.get(1).ours().referenceSnrDb() + 5,
                measured.toString());
            //The optimizer's view of the same settings (TunerChannel has no hashCode: look up by the sweep's own)
            TunerChannel swept = comparison.getSurvivors().iterator().next();
            double low = measured.get(0).optimizer().ratios().get(swept);
            double high = measured.get(2).optimizer().ratios().get(swept);
            assertTrue(high > low + 10, measured.toString());
            assertTrue(measured.get(3).optimizer().overloaded(), measured.toString());
            //Messages: about 40 a second at the two middle settings, sync losses not counted
            assertEquals(40.0, measured.get(1).messageRates().get("Simulated control"), 6.0, measured.toString());
            assertEquals(40.0, measured.get(2).messageRates().get("Simulated control"), 6.0, measured.toString());
            assertTrue(measured.get(0).messageRates().get("Simulated control") < 8, measured.toString());
            assertTrue(measured.get(3).messageRates().get("Simulated control") < 16, measured.toString());

            GainComparison.Result result = GainComparison.compare(measured, 1, history(0, -31, 30 * MINUTE),
                "Simulated control", comparison.getSurvivors(), List.of("Simulated control"),
                Map.of("Simulated control", 100_360_000L));
            String text = GainComparison.describe(result);
            assertEquals(List.of("Simulated control"), result.countedChannels(), text);
            //Decoding: full at the two middle settings only
            assertTrue(result.picks().get(2).index() == 1 || result.picks().get(2).index() == 2, text);
            assertTrue(text.contains("100.3600*="), text);
            //No pick is the clipped setting
            for(GainComparison.Pick pick : result.picks())
            {
                assertTrue(pick.index() != 3, text);
            }
        }
        finally
        {
            running.set(false);
        }
    }

    @Test
    void theRulesGetTheirOwnMeasurements()
    {
        //Two flat estimates of 80 bins at -70 dBFS with one strong bin
        double[] estimate = new double[80];
        java.util.Arrays.fill(estimate, -70.0);
        estimate[10] = -30.0;
        GainSweep.StepResult ours = GainComparison.oursResult(2, "6.0 dB", List.of(estimate, estimate.clone()),
            List.of(20.0, 20.0), new TunerSignalMonitor.Reading(1000, 0.0, -12.0, 0));
        assertEquals(-70.0, ours.noiseFloorDb(), 1E-9);
        assertEquals(0.0, ours.signalSpreadDb(), 1E-9);
        assertEquals(20.0, ours.referenceSnrDb(), 1E-9);
        assertEquals(-12.0, ours.peakDbfs(), 1E-9);

        Map<TunerChannel,List<Double>> dbs = Map.of(CONTROL, List.of(29.0, 31.0));
        GainOptimizer.StepMeasurement measurement = GainComparison.optimizerMeasurement(2, List.of(CONTROL),
            Set.of(), dbs, 2, 0.95, false);
        assertEquals(30.0, measurement.ratios().get(CONTROL), 1E-9);
        assertTrue(measurement.overloaded(), "peak at 0.95 of full scale is over the optimizer's limit");
        assertEquals(1.0, measurement.uncertainty(), 1E-9);
        //A channel that left is dropped; one without both estimates has no ratio
        GainOptimizer.StepMeasurement partial = GainComparison.optimizerMeasurement(2, List.of(CONTROL), Set.of(),
            Map.of(CONTROL, List.of(29.0)), 1, 0.2, false);
        assertTrue(Double.isNaN(partial.ratios().get(CONTROL)));
        assertTrue(GainComparison.optimizerMeasurement(2, List.of(CONTROL), Set.of(CONTROL), Map.of(), 2, 0.2, false)
            .ratios().isEmpty());
    }
}
