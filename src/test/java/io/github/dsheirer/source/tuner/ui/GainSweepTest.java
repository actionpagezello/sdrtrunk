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
import io.github.dsheirer.source.tuner.TunerNoiseFloorEstimator;
import io.github.dsheirer.source.tuner.TunerSignalMonitor;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (ap-12): gain check measurements and recommendation
 */
public class GainSweepTest
{
    private static final String[][] SUMMIT = {
        {"1", "-83.3", "31.9", "-37.4", "0.000"},
        {"2", "-83.3", "34.8", "-36.9", "0.000"},
        {"3", "-83.0", "31.6", "-39.2", "0.000"},
        {"4", "-83.0", "35.1", "-37.4", "0.000"},
        {"5", "-82.7", "37.7", "-35.5", "0.000"},
        {"6", "-81.6", "38.9", "-33.9", "0.000"},
        {"7", "-79.4", "44.1", "-20.5", "0.000"},
        {"8", "-78.9", "53.5", "-13.3", "0.000"},
        {"9", "-78.5", "57.3", "-8.0", "0.000"},
        {"10", "-74.7", "58.4", "-3.6", "0.000"},
        {"11", "-54.7", "42.3", "-0.6", "0.000"},
        {"12", "-49.7", "40.4", "-0.5", "0.000"},
        {"13", "-54.3", "40.7", "-1.1", "0.000"},
        {"14", "-55.2", "48.2", "1.2", "0.000"},
        {"15", "-53.9", "46.9", "1.2", "0.001"},
        {"16", "-51.4", "44.3", "-1.0", "0.000"},
        {"17", "-49.8", "42.8", "-0.3", "0.000"},
        {"18", "-45.5", "37.1", "0.7", "0.003"},
        {"19", "-45.9", "37.2", "1.8", "2.691"},
        {"20", "-41.0", "31.0", "1.8", "3.274"},
        {"21", "-44.4", "37.4", "1.1", "0.004"},
        {"22", "-50.5", "43.5", "1.2", "0.000"},
    };

    private static final String[][] SOM_65089485 = {
        {"0.0 dB", "-63.6", "0.6", "-33.8", "0.000"},
        {"0.9 dB", "-63.6", "0.6", "-33.8", "0.000"},
        {"1.4 dB", "-63.4", "0.5", "-33.8", "0.000"},
        {"2.7 dB", "-63.5", "0.5", "-33.8", "0.000"},
        {"3.7 dB", "-63.5", "0.9", "-33.8", "0.000"},
        {"7.7 dB", "-63.4", "5.8", "-33.8", "0.000"},
        {"8.7 dB", "-63.2", "0.7", "-33.8", "0.000"},
        {"12.5 dB", "-63.2", "1.0", "-33.8", "0.000"},
        {"14.4 dB", "-63.1", "0.9", "-33.8", "0.000"},
        {"15.7 dB", "-63.0", "1.4", "-33.8", "0.000"},
        {"16.6 dB", "-62.7", "1.4", "-31.5", "0.000"},
        {"19.7 dB", "-62.6", "3.2", "-31.0", "0.000"},
        {"20.7 dB", "-62.0", "7.0", "-28.9", "0.000"},
        {"22.9 dB", "-61.4", "8.8", "-27.5", "0.000"},
        {"25.4 dB", "-61.0", "9.8", "-28.9", "0.000"},
        {"28.0 dB", "-59.1", "10.8", "-24.8", "0.000"},
        {"29.7 dB", "-58.5", "12.8", "-23.7", "0.000"},
        {"32.8 dB", "-55.1", "9.9", "-20.1", "0.000"},
        {"33.8 dB", "-56.4", "13.4", "-21.6", "0.000"},
        {"36.4 dB", "-54.4", "13.9", "-17.7", "0.000"},
        {"37.2 dB", "-53.3", "14.3", "-16.4", "0.000"},
        {"38.6 dB", "-49.6", "11.6", "-10.9", "0.000"},
        {"40.2 dB", "-45.6", "9.6", "-8.8", "0.000"},
        {"42.1 dB", "-43.3", "21.5", "-5.4", "0.000"},
        {"43.4 dB", "-42.5", "18.0", "-4.9", "0.000"},
        {"43.9 dB", "-34.0", "4.3", "-0.4", "0.000"},
        {"44.5 dB", "-34.5", "3.8", "-0.8", "0.000"},
        {"48.0 dB", "-28.6", "3.6", "-0.0", "0.081"},
        {"49.6 dB", "-28.8", "3.7", "-0.0", "0.075"},
    };

    private static final String[][] SOM_73396553 = {
        {"0.0 dB", "-63.5", "14.4", "-33.9", "0.000"},
        {"0.9 dB", "-63.4", "8.8", "-31.5", "0.000"},
        {"1.4 dB", "-63.4", "10.8", "-31.0", "0.000"},
        {"2.7 dB", "-63.4", "22.7", "-20.9", "0.000"},
        {"3.7 dB", "-63.3", "22.3", "-21.6", "0.000"},
        {"7.7 dB", "-63.4", "15.9", "-28.9", "0.000"},
        {"8.7 dB", "-63.0", "27.5", "-15.9", "0.000"},
        {"12.5 dB", "-63.1", "29.3", "-14.0", "0.000"},
        {"14.4 dB", "-63.0", "30.1", "-23.5", "0.000"},
        {"15.7 dB", "-62.9", "40.0", "-5.0", "0.000"},
        {"16.6 dB", "-62.7", "46.9", "-3.6", "0.000"},
        {"19.7 dB", "-62.4", "48.9", "-1.1", "0.000"},
        {"20.7 dB", "-41.5", "33.6", "-0.0", "46.312"},
        {"22.9 dB", "-39.5", "30.3", "-0.0", "50.736"},
        {"25.4 dB", "-41.1", "33.9", "-0.0", "34.341"},
        {"28.0 dB", "-59.9", "39.4", "-11.2", "0.000"},
        {"29.7 dB", "-53.4", "37.1", "-0.0", "6.133"},
        {"32.8 dB", "-47.0", "32.8", "-0.0", "5.499"},
        {"33.8 dB", "-55.0", "40.9", "-5.4", "0.000"},
        {"36.4 dB", "-51.3", "21.5", "-10.9", "0.000"},
        {"37.2 dB", "-49.5", "17.2", "-13.1", "0.000"},
        {"38.6 dB", "-32.2", "25.4", "-0.0", "67.268"},
        {"40.2 dB", "-35.0", "28.0", "-0.0", "44.685"},
        {"42.1 dB", "-43.8", "27.9", "-7.9", "0.000"},
        {"43.4 dB", "-42.4", "27.8", "-6.8", "0.000"},
        {"43.9 dB", "-37.5", "30.2", "-0.0", "59.263"},
        {"44.5 dB", "-37.1", "31.1", "-0.0", "60.436"},
        {"48.0 dB", "-33.1", "26.6", "-0.0", "66.170"},
        {"49.6 dB", "-30.2", "23.6", "-0.0", "44.763"},
    };

    /**
     * Results from a Gain Check table in the ap-11 logs, with the signal spread the check didn't measure then
     */
    private static List<GainSweep.StepResult> table(String[][] rows, double spread)
    {
        List<GainSweep.StepResult> results = new java.util.ArrayList<>();

        for(int x = 0; x < rows.length; x++)
        {
            results.add(new GainSweep.StepResult(x, rows[x][0], Double.parseDouble(rows[x][1]),
                Double.parseDouble(rows[x][2]), Double.parseDouble(rows[x][3]), Double.parseDouble(rows[x][4]), 0,
                spread));
        }

        return results;
    }

    private static TunerSignalMonitor.History history(long minutes, double clippedPercent, double peakDbfs, int events)
    {
        return new TunerSignalMonitor.History(new TunerSignalMonitor.Reading(1_000_000, clippedPercent, peakDbfs,
            events), minutes * 60_000);
    }

    private static int index(String[][] rows, String label)
    {
        for(int x = 0; x < rows.length; x++)
        {
            if(rows[x][0].equals(label))
            {
                return x;
            }
        }

        throw new IllegalArgumentException(label);
    }

    @Test
    public void summit800AirspyStaysAt10()
    {
        //2026-11-19 14:53: control channel on the tuner (steady), at 10 for 30 minutes with peaks near -0.3 dBFS
        List<GainSweep.StepResult> results = new java.util.ArrayList<>();

        for(GainSweep.StepResult result : table(SUMMIT, 1.0))
        {
            //The control channel stood in for by the strongest signals, which it was at Summit 800
            results.add(new GainSweep.StepResult(result.index(), result.label(), result.noiseFloorDb(),
                result.signalDb(), result.peakDbfs(), result.clippedPercent(), 0, 1.0, result.signalDb()));
        }

        GainSweep.Recommendation recommendation = GainSweep.recommend(results, index(SUMMIT, "10"),
            history(30, 0.0, -0.3, 0), "EDACS Control");
        assertEquals("10", SUMMIT[recommendation.index()][0], recommendation.explanation());
    }

    @Test
    public void somervilleTunerIsNotSentUpTo42dB()
    {
        //2026-11-19 15:06: ap-11 recommended 42.1 dB from 32.8; the tuner then overloaded 4-50% of the time.  Traffic
        //came and went (unsteady); at 32.8 for 5 minutes, peak -3.4 dBFS, no overload
        int own = index(SOM_65089485, "32.8 dB");
        GainSweep.Recommendation recommendation = GainSweep.recommend(table(SOM_65089485, 10.0), own,
            history(5, 0.0, -3.4, 0));
        assertEquals("28.0 dB", SOM_65089485[recommendation.index()][0], recommendation.explanation());

        //Too little history: nothing above 32.8 either
        recommendation = GainSweep.recommend(table(SOM_65089485, 10.0), own, history(2, 0.0, -3.4, 0));
        assertTrue(recommendation.index() <= own, recommendation.explanation());
        assertTrue(recommendation.explanation().contains("minutes of history"), recommendation.explanation());
    }

    @Test
    public void somervilleTunerOverloadedAtItsSettingOnlyGoesDown()
    {
        //2026-11-19 15:01: ap-11 recommended 19.7 dB from 15.7; with overload at 15.7 in the history only lower
        //settings are allowed
        int own = index(SOM_73396553, "15.7 dB");
        GainSweep.Recommendation recommendation = GainSweep.recommend(table(SOM_73396553, 10.0), own,
            history(20, 0.15, 0.0, 0));
        assertTrue(recommendation.index() < own, recommendation.explanation());
        assertTrue(recommendation.explanation().contains("only lower settings"), recommendation.explanation());
    }

    @Test
    public void rspOverloadEventsInTheHistoryOnlyGoDown()
    {
        List<GainSweep.StepResult> results = List.of(new GainSweep.StepResult(0, "LNA 6", -80, 20, -30, 0, 0, 1),
            new GainSweep.StepResult(1, "LNA 5", -78, 25, -25, 0, 0, 1),
            new GainSweep.StepResult(2, "LNA 4", -75, 26, -20, 0, 0, 1));
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, 2, history(30, 0.0, -6.0, 2772));
        assertTrue(recommendation.index() < 2, recommendation.explanation());
    }

    @Test
    public void gainInDbIsReadFromRtlLabelsOnly()
    {
        assertEquals(28.0, GainSweep.gainDb("28.0 dB"), 1e-9);
        assertTrue(Double.isNaN(GainSweep.gainDb("10")));
        assertTrue(Double.isNaN(GainSweep.gainDb("LNA 4")));
    }

    private static GainSweep.StepResult step(int index, double noise, double signal, double clipped)
    {
        return new GainSweep.StepResult(index, String.valueOf(index), noise, signal, -10, clipped, 0);
    }

    /**
     * A setting with the control channel measured at the signal-to-noise ratio
     */
    private static GainSweep.StepResult control(int index, double noise, double snr, double clipped)
    {
        return new GainSweep.StepResult(index, String.valueOf(index), noise, snr, -10, clipped, 0, 1.0, snr);
    }

    @Test
    public void recommendsTheLowestGainWithinOneDbOfTheBestSignals()
    {
        //Signals improve while the tuner's own noise dominates, level off, then overload sets in
        List<GainSweep.StepResult> results = List.of(
            control(0, -80, 10, 0), control(1, -78, 16, 0), control(2, -74, 21.5, 0), control(3, -70, 22.0, 0),
            control(4, -66, 22.2, 0), control(5, -60, 19, 0.2));
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, -1, null, "CC");
        assertEquals(2, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("Overload starts above 4"), recommendation.explanation());
    }

    /**
     * ap-16: a strong control channel is within 1 dB of its best at every setting.  ap-15 then recommended the lowest
     * gain; now the noise floor setting is the minimum, so the weaker channels on the tuner keep their gain.
     */
    @Test
    public void strongControlChannelDoesNotPullTheGainBelowTheNoiseFloorSetting()
    {
        List<GainSweep.StepResult> results = List.of(control(0, -80, 30, 0), control(1, -80, 30.2, 0),
            control(2, -79.5, 30.4, 0), control(3, -76, 30.5, 0), control(4, -70, 30.5, 0));
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, -1, null, "CC");
        assertEquals(3, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("weaker channels"), recommendation.explanation());
    }

    /**
     * ap-16: the Daly RSP1B case - the tuner reported overload 10 times at its setting (the highest gain) but no sample
     * reached full scale.  ap-15 recommended the lowest gain (LNA 9); now it goes down two settings at most.
     */
    @Test
    public void overloadReportedOnlyByTheTunerLowersTheGainTwoSettingsAtMost()
    {
        List<GainSweep.StepResult> results = new java.util.ArrayList<>();

        for(int x = 0; x < 10; x++)
        {
            //LNA 9 (index 0, least gain) to LNA 0 (index 9, most gain); the control channel is strong everywhere
            results.add(new GainSweep.StepResult(x, "LNA " + (9 - x), -80 + Math.max(0, x - 5) * 2, 30, -10, 0, 0, 1.0,
                30));
        }

        GainSweep.Recommendation recommendation = GainSweep.recommend(results, 9, history(19, 0.0, -9.3, 10), "CC");
        assertEquals(7, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("at most 2 settings lower"), recommendation.explanation());
    }

    @Test
    public void overloadedSettingsAreNeverRecommended()
    {
        List<GainSweep.StepResult> results = List.of(step(0, -80, 10, 0), step(1, -70, 30, 0.05));
        assertEquals(0, GainSweep.recommend(results).index());
    }

    @Test
    public void withoutAControlChannelTheStrongestSignalsDontDecide()
    {
        //ap-13: a passing transmission at setting 3 doesn't pull the recommendation up; the noise floor decides
        List<GainSweep.StepResult> results = List.of(step(0, -80, 2, 0), step(1, -80, 2, 0), step(2, -76.5, 3, 0),
            step(3, -72, 30, 0), step(4, -66, 4, 0));
        GainSweep.Recommendation recommendation = GainSweep.recommend(results);
        assertEquals(2, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("no control channel"), recommendation.explanation());
    }

    @Test
    public void controlChannelMissingAtSomeSettingFallsBackToTheNoiseFloor()
    {
        List<GainSweep.StepResult> results = List.of(control(0, -80, 10, 0), control(1, -80, 20, 0),
            step(2, -76, 3, 0), control(3, -70, 25, 0));
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, -1, null, "CC");
        //ap-19: the control channel rule doesn't apply, but its readings are steady signals for the signal-to-noise
        //rule (was the noise floor rule, setting 2)
        assertEquals(3, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("steady signals"), recommendation.explanation());
    }

    @Test
    public void overloadEverywhereRecommendsTheLowestGainAndAFilter()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(List.of(step(0, -50, 20, 1), step(1, -40, 15, 5)));
        assertEquals(0, recommendation.index());
        assertTrue(recommendation.explanation().contains("filter"));
    }

    @Test
    public void withoutSignalsToMeasureTheNoiseFloorDecides()
    {
        //ap-12: no strong signals - the setting where the noise floor has risen 3 dB above the tuner's own noise
        GainSweep.Recommendation recommendation = GainSweep.recommend(List.of(step(0, -80, 1, 0), step(1, -80, 1, 0),
            step(2, -79.5, 1.5, 0), step(3, -77, 1.5, 0), step(4, -70, 1.5, 0)));
        assertEquals(3, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("noise floor"));
    }

    @Test
    public void noiseFloorIsTheMedianAndSignalsTheStrongestBins()
    {
        double[] band = new double[300];
        java.util.Arrays.fill(band, -90);
        band[10] = -40;
        band[20] = -40;
        band[30] = -40;
        assertEquals(-90, GainSweep.noiseFloor(band), 1e-9);
        assertEquals(-40, GainSweep.strongestSignals(band), 1e-9);
    }

    /**
     * Chicago 2026-12-29: Cook South Control, 25 kHz above the tuner's center, was reported as "no control channel
     * on the air" and then counted by its decoded messages.
     */
    @Test
    public void aControlChannelAtTheTunersCenterIsNamed()
    {
        GainCheckReference.Candidate cook = new GainCheckReference.Candidate("Cook South Control", 770_468_750L,
            12_500);
        String note = GainSweep.referenceNote(null, List.of(cook));
        assertTrue(note.contains("Cook South Control (770468750 Hz)"), note);
        assertTrue(note.contains("next to the tuner's center frequency"), note);
        assertFalse(note.contains("no control channel"), note);
        assertEquals("no control channel on the air on this tuner - using the noise floor",
            GainSweep.referenceNote(null, List.of()));
        assertEquals("measuring on control channel Cook South Control (770468750 Hz)",
            GainSweep.referenceNote(cook, List.of()));
    }

    /**
     * End to end on a simulated tuner: an 8-bit-like ADC with its own fixed noise, an antenna noise floor and a signal
     * that both scale with the gain, and clipping at full scale.  The best setting is the one where the antenna noise
     * just rises above the ADC noise, before the signal clips.
     */
    @Test
    public void sweepOnASimulatedTunerFindsTheSettingBeforeOverload() throws Exception
    {
        //ap-14: gain settings are applied on the JavaFX application thread.  Headless as in the other tests that
        //start the toolkit: without it this test can't start the toolkit on a machine with no display when it
        //happens to be the first one to try, and every later test that waits for the JavaFX thread then hangs.
        try
        {
            System.setProperty("glass.platform", "Headless");
            javafx.application.Platform.startup(() -> {});
        }
        catch(IllegalStateException alreadyStarted)
        {
            //Started by another test
        }

        double[] gains = {0.002, 0.02, 0.2, 2.0};
        AtomicInteger setting = new AtomicInteger(0);
        List<String> events = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        TunerNoiseFloorEstimator estimator = new TunerNoiseFloorEstimator(() -> 100_000_000L, () -> 2_400_000.0,
            () -> 2_000_000);
        TunerSignalMonitor monitor = new TunerSignalMonitor(() -> "simulated");
        AtomicBoolean running = new AtomicBoolean(true);

        Thread generator = new Thread(() -> {
            Random random = new Random(1);
            int length = 32768;
            long n = 0;

            while(running.get())
            {
                double gain = gains[setting.get()];
                float[] samples = new float[length * 2];

                for(int x = 0; x < length; x++, n++)
                {
                    double phase = 2 * Math.PI * n * 0.15;
                    //Antenna noise and a signal 30 dB above it in its bin, both scaled by the gain
                    double i = gain * (0.05 * random.nextGaussian() + 0.4 * Math.cos(phase));
                    double q = gain * (0.05 * random.nextGaussian() + 0.4 * Math.sin(phase));
                    //ADC noise, independent of the gain
                    i += 0.004 * random.nextGaussian();
                    q += 0.004 * random.nextGaussian();
                    samples[2 * x] = (float)Math.max(-1, Math.min(1, i));
                    samples[2 * x + 1] = (float)Math.max(-1, Math.min(1, q));
                }

                FloatNativeBuffer buffer = new FloatNativeBuffer(samples, System.currentTimeMillis(), 2400);
                estimator.receive(buffer);
                monitor.receive(buffer);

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
            public void apply(int index) { setting.set(index); events.add("apply " + index); }
        };

        setting.set(1);

        try
        {
            //The tone at 0.15 cycles per sample sits 360 kHz above the 100 MHz center: the simulated control channel.
            //A second control channel 25 kHz from the center is in the bins that aren't measured.
            GainSweep sweep = new GainSweep(steps, estimator, monitor,
                List.of(new GainCheckReference.Candidate("Center control", 100_025_000L, 12_500),
                    new GainCheckReference.Candidate("Simulated control", 100_360_000L, 12_500)));
            sweep.setRotationHold(held -> events.add("hold " + held));
            sweep.setRotationHoldReleaseMs(50);
            List<GainSweep.StepResult> results = sweep.run(new GainSweep.Listener()
            {
                public void stepStarted(int step, int of, String label) {}
                public void stepMeasured(GainSweep.StepResult result) {}
            });

            assertEquals(4, results.size());
            assertEquals(1, setting.get(), "the original setting is put back");
            //Control channels are held on their frequency from before the first setting until the original is back
            assertEquals(List.of("hold true", "apply 0", "apply 1", "apply 2", "apply 3", "apply 1", "hold false"),
                events);
            assertEquals(List.of("Center control"), sweep.getCandidatesAtCenter().stream()
                .map(GainCheckReference.Candidate::name).toList());
            assertFalse(results.get(2).isOverloaded(), results.toString());
            assertTrue(results.get(3).isOverloaded(), results.toString());
            assertTrue(results.get(1).signalDb() > results.get(0).signalDb() + 10, results.toString());
            assertEquals("Simulated control", sweep.getReference() != null ? sweep.getReference().name() : null);
            assertTrue(results.get(2).referenceSnrDb() > results.get(1).referenceSnrDb() + 5, results.toString());
            //Half an hour at setting 1 peaking at -31 dBFS allows one setting higher
            assertEquals(2, GainSweep.recommend(results, 1, history(30, 0.0, -31.0, 0),
                sweep.getReference().name()).index(), results.toString());
            //Without history at setting 1, nothing higher
            assertEquals(1, GainSweep.recommend(results, 1, null, sweep.getReference().name()).index());
            //Without the control channel the noise floor gives the same answer here
            assertEquals(2, GainSweep.recommend(results).index(), results.toString());
        }
        finally
        {
            running.set(false);
        }
    }

    /**
     * ap-18: Daly 2026-11-22, RSP1B 24050F5260 at LNA 9 with VHF silent for days.  LNA 8 and LNA 7 read -200 dBFS (no
     * estimate); ap-17 took them as the tuner's own noise and recommended LNA 9 again ("99.1 dB above the tuner's own
     * noise").  RSP LNA states have no dB values, which also held it to one step up.
     */
    private static List<GainSweep.StepResult> dalySweep()
    {
        //index, label, noise floor, signals above noise, peak
        Object[][] rows = {
            {"LNA 9", -100.9, 8.0, -45.0},
            {"LNA 8", -200.0, Double.NaN, -44.0},
            {"LNA 7", -200.0, Double.NaN, -43.0},
            {"LNA 6", -101.6, 8.5, -41.0},
            {"LNA 5", -101.4, 9.0, -39.5},
            {"LNA 4", -100.8, 10.0, -37.0},
            {"LNA 3", -97.6, 12.0, -33.0},
            {"LNA 2", -93.0, 13.0, -28.0},
            {"LNA 1", -86.0, 14.0, -21.0},
            {"LNA 0", -64.4, 15.0, -15.1}};
        List<GainSweep.StepResult> results = new java.util.ArrayList<>();

        for(int x = 0; x < rows.length; x++)
        {
            results.add(new GainSweep.StepResult(x, (String)rows[x][0], (double)rows[x][1], (double)rows[x][2],
                (double)rows[x][3], 0, 0, 1));
        }

        return results;
    }

    @Test
    public void dalyUnmeasuredStepsDontPoisonTheOwnNoise()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(dalySweep(), 0, history(5, 0.0, -24.3, 0));
        assertTrue(recommendation.index() > 0, recommendation.explanation());
        assertTrue(!recommendation.explanation().contains("99."), recommendation.explanation());
    }

    @Test
    public void dalyClimbsMoreThanOneStepWithoutDbLabels()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(dalySweep(), 0, history(5, 0.0, -24.3, 0));
        //LNA 3 is the first setting 3 dB above the own noise (about -101.2); it is within the 21.3 dB of headroom
        assertEquals(6, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("measured during the check"), recommendation.explanation());
    }

    @Test
    public void unmeasuredStepIsNeverRecommended()
    {
        List<GainSweep.StepResult> results = List.of(new GainSweep.StepResult(0, "LNA 9", -100, 8, -40, 0, 0, 1),
            new GainSweep.StepResult(1, "LNA 8", -200, Double.NaN, -40, 0, 0, 1));
        GainSweep.Recommendation recommendation = GainSweep.recommend(results);
        assertEquals(0, recommendation.index(), recommendation.explanation());
    }

    @Test
    public void noisyBottomSettingIsNotTheNoiseChoice()
    {
        //The lowest setting reads 4 dB above the settings just above it; the noise rule starts at the quietest one
        List<GainSweep.StepResult> results = List.of(new GainSweep.StepResult(0, "10", -96, 8, -40, 0, 0, 1),
            new GainSweep.StepResult(1, "11", -100, 8, -39, 0, 0, 1),
            new GainSweep.StepResult(2, "12", -100, 8, -38, 0, 0, 1),
            new GainSweep.StepResult(3, "13", -99, 8, -37, 0, 0, 1),
            new GainSweep.StepResult(4, "14", -96, 8, -36, 0, 0, 1));
        GainSweep.Recommendation recommendation = GainSweep.recommend(results);
        assertEquals(4, recommendation.index(), recommendation.explanation());
    }

    /**
     * Builds results from rows of label, noise floor, signals above noise, peak, percent at full scale, spread
     */
    private static List<GainSweep.StepResult> sweep(Object[][] rows)
    {
        List<GainSweep.StepResult> results = new java.util.ArrayList<>();

        for(int x = 0; x < rows.length; x++)
        {
            results.add(new GainSweep.StepResult(x, (String)rows[x][0], ((Number)rows[x][1]).doubleValue(),
                ((Number)rows[x][2]).doubleValue(), ((Number)rows[x][3]).doubleValue(),
                ((Number)rows[x][4]).doubleValue(), 0, ((Number)rows[x][5]).doubleValue()));
        }

        return results;
    }

    /**
     * Denmark 2026-11-22 21:25, HydraSDR RF One 36B463DC-35933AC7 at Linearity 12, which clipped (1.1% of samples at
     * full scale, peak 6.4 dBFS over 15 minutes).  ap-18 recommended 4 by the noise floor rule, where the signals were
     * 16.8 dB above the noise against 28 dB at 11, and Bridgton Police turned hissy.
     */
    private static final Object[][] DENMARK_RF_ONE = {
        {"1", -88.9, 11.3, -46.3, 0.0, 0.2}, {"2", -87.7, 8.8, -45.6, 0.0, 0.4}, {"3", -85.7, 11.3, -44.7, 0.0, 1.8},
        {"4", -83.7, 16.8, -43.3, 0.0, 0.1}, {"5", -80.8, 16.6, -40.3, 0.0, 0.2}, {"6", -77.6, 17.2, -37.5, 0.0, 0.1},
        {"7", -74.3, 19.0, -33.6, 0.0, 0.3}, {"8", -73.6, 22.0, -31.9, 0.0, 0.3}, {"9", -72.5, 24.6, -28.9, 0.0, 0.0},
        {"10", -70.4, 26.6, -25.8, 0.0, 0.1}, {"11", -67.5, 28.0, -22.3, 0.0, 0.4}, {"12", -63.8, 27.1, -17.2, 0.0, 4.3},
        {"13", -61.0, 28.6, -13.7, 0.0, 1.4}, {"14", -57.3, 28.8, -10.9, 0.0, 0.3}, {"15", -53.0, 28.9, -6.8, 0.0, 0.1},
        {"16", -49.1, 28.0, -3.5, 0.0, 1.4}, {"17", -45.4, 28.2, 0.2, 0.0, 1.0}, {"18", -41.3, 27.7, 3.4, 0.739, 0.7},
        {"19", -36.7, 26.3, 5.2, 18.617, 0.2}, {"20", -34.3, 28.2, 6.5, 73.508, 0.4},
        {"21", -38.5, 33.3, 6.4, 64.297, 5.4}};

    @Test
    public void denmarkRfOneGoesDownOnlyAsFarAsThePeakNeeds()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE), 11,
            history(15, 1.115, 6.4, 0));
        //6.4 dBFS + 3 dB of headroom: 9.4 dB less; the steady signals put 9 11.2 dB below 12 and 10 only 7.1
        assertEquals("9", DENMARK_RF_ONE[recommendation.index()][0], recommendation.explanation());
        assertTrue(recommendation.explanation().contains("steady signals"), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("More gain would still help"), recommendation.explanation());
    }

    @Test
    public void denmarkRfOneWithoutOverloadUsesTheSignalToNoisePlateau()
    {
        //Same sweep, no history: the signals level off from 11 (28.0 dB, best 28.9 at 15)
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE));
        assertEquals("11", DENMARK_RF_ONE[recommendation.index()][0], recommendation.explanation());
    }

    /**
     * Daly 2026-11-22 21:12 (ap-18), RSP1B 24050F5260 at LNA 4 for 5+ minutes, peaks -23.6 dBFS.  ap-18 recommended
     * LNA 5 by the noise floor rule although the signals rose from +5 to +19 dB above the noise from LNA 5 to LNA 1.
     */
    private static final Object[][] DALY_AP18 = {
        {"LNA 9", -103.3, 2.6, -44.6, 0.0, 0.2}, {"LNA 8", -200.0, 0.0, -45.2, 0.0, 0.0},
        {"LNA 7", -113.4, 9.8, -45.2, 0.0, 0.9}, {"LNA 6", -114.7, 9.6, -45.0, 0.0, 0.2},
        {"LNA 5", -107.5, 5.3, -45.0, 0.0, 0.5}, {"LNA 4", -89.2, 4.7, -44.6, 0.0, 0.0},
        {"LNA 3", -78.4, 15.8, -35.0, 0.0, 1.9}, {"LNA 2", -74.4, 17.2, -29.3, 0.0, 0.2},
        {"LNA 1", -69.8, 18.8, -20.6, 0.0, 0.5}, {"LNA 0", -64.1, 31.2, -13.4, 0.0, 15.6}};

    @Test
    public void dalyLna4IsNotLoweredToLna5()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DALY_AP18), 5, history(10, 0.0, -23.6, 0));
        assertTrue(recommendation.index() >= 5, recommendation.explanation());
        //Peaks -23.6 dBFS leave 20.6 dB: LNA 2 is 15.3 dB above by its peak, LNA 1 24 dB; signals level at LNA 3-2
        assertEquals("LNA 3", DALY_AP18[recommendation.index()][0], recommendation.explanation());
    }

    @Test
    public void dalyWithoutHistoryKeepsLna4()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DALY_AP18), 5, history(0, 0.0, -23.6, 0));
        assertTrue(recommendation.index() >= 4, recommendation.explanation());
    }

    @Test
    public void passingTransmissionInOneStepIsNotASteadySignal()
    {
        List<GainSweep.StepResult> results = sweep(new Object[][]{
            {"1", -90.0, 4.0, -40.0, 0.0, 0.3}, {"2", -88.0, 4.0, -38.0, 0.0, 0.3}, {"3", -85.0, 30.0, -20.0, 0.0, 0.5},
            {"4", -82.0, 4.0, -36.0, 0.0, 0.3}});
        assertTrue(!GainSweep.isSteadySignal(results, results.get(2)));
    }

    @Test
    public void noHeadroomAllowsNoHigherSettingEvenIfTheSignalsSayLessGain()
    {
        //ap-20, Denmark 2026-11-23 07:23: RF One at 11 with a peak of 0.1 dBFS over 30 minutes; the steady signals
        //measured 15 lower than 11, so ap-19 allowed up to 15 and recommended 12
        List<GainSweep.StepResult> results = sweep(new Object[][]{
            {"9", -72.0, 24.0, -29.0, 0.0, 0.3}, {"10", -70.0, 25.5, -26.0, 0.0, 0.3},
            {"11", -67.5, 26.5, -22.0, 0.0, 0.3}, {"12", -64.0, 27.1, -18.0, 0.0, 0.4},
            {"13", -61.0, 27.1, -14.0, 0.0, 0.5}, {"14", -57.5, 26.0, -11.0, 0.0, 0.4},
            {"15", -53.5, 22.1, -7.0, 0.0, 0.6}});
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, 2, history(30, 0.0, 0.1, 0));
        assertTrue(recommendation.index() <= 2, recommendation.explanation());
        //1.1.0-ap-13: a peak of 0.1 dBFS with no samples counted at full scale is a trace - 11 is kept, where
        //ap-20 to 1.1.0-ap-12 went down to 10
        assertEquals(2, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("but only just"), recommendation.explanation());
    }

    /**
     * Denmark 2026-11-24 10:47 (ap-21), HydraSDR RF One 36B463DC-35933AC7 at Linearity 9, NBFM channels only, about
     * 3 s a step.  Oxford County Fire was transmitting during 1-7 and 12-14 and not during 8-11 and 15-19, so 7 read
     * 27 dB better than 9 and ap-21 recommended 7.  16 and 17 peaked above 0 dBFS with 0.000% and 0.002% of samples
     * at full scale.
     */
    private static final Object[][] DENMARK_RF_ONE_AP21 = {
        {"1", -87.6, 40.4, -37.3, 0.0, 3.4}, {"2", -86.4, 43.7, -34.2, 0.0, 1.2}, {"3", -84.7, 46.3, -30.7, 0.0, 0.1},
        {"4", -82.8, 48.7, -27.0, 0.0, 0.1}, {"5", -80.4, 49.0, -24.4, 0.0, 0.1}, {"6", -77.7, 49.4, -21.2, 0.0, 0.2},
        {"7", -74.1, 51.6, -15.6, 0.0, 0.3}, {"8", -73.5, 21.7, -27.6, 0.0, 0.6}, {"9", -72.4, 24.6, -23.6, 0.0, 0.2},
        {"10", -70.2, 25.9, -21.1, 0.0, 0.3}, {"11", -67.5, 27.9, -16.0, 0.0, 0.0},
        {"12", -62.6, 51.4, 0.6, 33.911, 27.1}, {"13", -59.3, 52.5, 0.9, 30.445, 7.0},
        {"14", -56.4, 52.8, 1.7, 89.158, 0.1}, {"15", -52.3, 27.2, -0.6, 0.0, 0.3}, {"16", -49.1, 25.8, 1.7, 0.0, 0.2},
        {"17", -45.6, 25.3, 3.4, 0.002, 0.0}, {"18", -41.6, 25.3, 4.5, 0.345, 0.9},
        {"19", -37.5, 25.9, 5.4, 11.933, 0.1}, {"20", -37.9, 32.3, 6.6, 65.848, 2.4},
        {"21", -39.1, 35.7, 5.3, 97.751, 1.1}, {"22", -39.6, 36.2, 5.4, 97.890, 1.3}};

    @Test
    public void transmissionDuringTheCheckIsNotComparedWithTheSettingsMeasuredWithoutIt()
    {
        List<GainSweep.StepResult> results = sweep(DENMARK_RF_ONE_AP21);
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, 8, history(30, 0.0, -3.4, 0));
        assertEquals("9", DENMARK_RF_ONE_AP21[recommendation.index()][0], recommendation.explanation());
        assertTrue(recommendation.explanation().contains("started or stopped"), recommendation.explanation());

        //1-7 and 8-11 are different signals; 7 and 9 can't be compared
        assertFalse(GainSweep.sameSteadySignals(results, results.get(6), results.get(8)));
        assertTrue(GainSweep.sameSteadySignals(results, results.get(7), results.get(8)));
        assertTrue(GainSweep.steadyGroupCount(results) > 1);
    }

    @Test
    public void settingWithNoSignalsOfItsOwnToCompareIsKeptWhenTransmissionsCameAndWent()
    {
        //The tuner's own setting (12) was measured with a spread of 27 dB: nothing to compare it with
        List<GainSweep.StepResult> results = sweep(DENMARK_RF_ONE_AP21);
        results.set(11, new GainSweep.StepResult(11, "12", -62.6, 51.4, -8.0, 0.0, 0, 27.1));
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, 11, history(30, 0.0, -12.0, 0));
        assertEquals("12", DENMARK_RF_ONE_AP21[recommendation.index()][0], recommendation.explanation());
        assertTrue(recommendation.explanation().contains("Run the check again"), recommendation.explanation());
    }

    @Test
    public void peakAboveZeroDbfsIsOverloadWithoutSamplesAtFullScale()
    {
        List<GainSweep.StepResult> results = sweep(DENMARK_RF_ONE_AP21);
        assertFalse(results.get(14).isOverloaded(), "15: -0.6 dBFS");
        assertTrue(results.get(15).isOverloaded(), "16: +1.7 dBFS, 0.000%");
        assertTrue(results.get(16).isOverloaded(), "17: +3.4 dBFS, 0.002%");

        //History that peaked above 0 dBFS with no samples counted at full scale: overloaded, lower settings only,
        //and far enough down for the peak (3.4 dBFS + 3 dB)
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE), 10,
            history(30, 0.0, 3.4, 0));
        assertTrue(recommendation.index() < 10, recommendation.explanation());
        assertTrue(recommendation.explanation().contains("converter clipped"), recommendation.explanation());
        assertFalse(recommendation.explanation().contains("only the tuner reported it"), recommendation.explanation());
    }

    /**
     * North Hampton 2026-12-24 11:28, HydraSDR RF One 36B463DC-3339ADC7 at Linearity 13, which clipped (7.4% of
     * samples at full scale, peak 2.3 dBFS over 30 minutes).  NBFM and conventional P25 channels only: steady signals
     * were measured at 2 to 6 and nowhere near the settings the overload allowed.  ap-8 recommended 4 by the noise
     * floor rule; Raymond Police then played no voice at all, and all 729 LDUs once the tuner was set to 11 by hand.
     * Rows: setting, noise floor, signals above the noise, peak, % at full scale, how much the signals varied.
     */
    private static final Object[][] NORTH_HAMPTON_RF_ONE = {
        {"1", -89.4, 21.3, -47.7, 0.0, 2.5}, {"2", -88.0, 24.2, -45.4, 0.0, 0.1}, {"3", -85.9, 26.7, -40.1, 0.0, 1.3},
        {"4", -83.5, 24.5, -38.8, 0.0, 1.8}, {"5", -80.6, 24.8, -36.0, 0.0, 0.9}, {"6", -77.5, 20.8, -35.2, 0.0, 2.0},
        {"7", -74.0, 31.5, -27.9, 0.0, 0.5}, {"8", -73.4, 29.5, -25.9, 0.0, 3.2}, {"9", -72.2, 32.8, -4.3, 0.0, 4.5},
        {"10", -70.1, 29.8, -18.6, 0.0, 2.5}, {"11", -67.7, 33.8, -13.9, 0.0, 1.0}, {"12", -64.1, 36.7, -8.1, 0.0, 4.3},
        {"13", -61.6, 42.8, -3.7, 0.0, 2.2}, {"14", -56.7, 44.6, 1.5, 0.007, 1.9}};

    @Test
    public void northHamptonRfOneStopsWhereTheOverloadNeeds()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(NORTH_HAMPTON_RF_ONE), 12,
            history(30, 7.4, 2.3, 0));
        //2.3 dBFS + 3 dB of headroom: 5.3 dB less, and 11 is the highest setting that far below 13
        assertEquals("11", NORTH_HAMPTON_RF_ONE[recommendation.index()][0], recommendation.explanation());
        assertTrue(recommendation.explanation().contains("as far down as the overload needs"),
            recommendation.explanation());
        assertFalse(recommendation.explanation().contains("follows the noise floor"), recommendation.explanation());
    }

    @Test
    public void northHamptonRfOneWithoutOverloadHistoryIsJudgedAsBefore()
    {
        //Same sweep with a quiet half hour at 11: no overload set a ceiling, so the new rule doesn't apply
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(NORTH_HAMPTON_RF_ONE), 10,
            history(30, 0.0, -13.9, 0));
        assertFalse(recommendation.explanation().contains("as far down as the overload needs"),
            recommendation.explanation());
    }

    /**
     * Denmark 2026-12-27 13:08, 1.1.0-ap-11, HydraSDR RF One 36B463DC-35933AC7 at Linearity 13, no control channel.
     * A transmitter about 59 dB above the noise was on the air while 8 to 12 were measured and off from 13 up.
     */
    private static final Object[][] DENMARK_RF_ONE_1308 = {
        {"1", -88.6, 10.5, -47.5, 0.0, 0.3}, {"2", -87.4, 13.1, -46.6, 0.0, 0.5}, {"3", -85.5, 16.1, -44.3, 0.0, 0.4},
        {"4", -83.2, 16.5, -42.5, 0.0, 0.1}, {"5", -80.6, 14.8, -40.1, 0.0, 2.7}, {"6", -77.6, 14.3, -38.7, 0.0, 0.2},
        {"7", -74.1, 16.7, -34.0, 0.0, 2.6}, {"8", -73.4, 53.4, -11.8, 0.0, 5.1}, {"9", -72.2, 58.3, -7.7, 0.0, 0.2},
        {"10", -69.8, 59.7, -3.9, 0.0, 0.2}, {"11", -66.8, 60.7, 0.1, 0.503, 0.2},
        {"12", -63.5, 59.2, 0.6, 83.658, 0.3}, {"13", -60.7, 23.1, -15.4, 0.0, 2.0},
        {"14", -56.4, 28.2, -10.3, 0.0, 0.5}, {"15", -52.1, 28.4, -4.9, 0.0, 0.7}, {"16", -49.0, 23.1, -4.7, 0.0, 1.7},
        {"17", -45.3, 27.4, 0.4, 0.0, 1.4}, {"18", -41.3, 27.7, 2.7, 0.101, 0.3}, {"19", -37.3, 27.5, 4.8, 8.489, 0.2},
        {"20", -30.8, 26.5, 5.5, 97.233, 10.5}, {"21", -29.3, 23.9, 7.2, 92.970, 15.2},
        {"22", -38.4, 33.0, 5.6, 97.689, 7.5}};

    /**
     * Denmark 2026-12-27 11:32, 1.1.0-ap-10, the same tuner at Linearity 13.  The transmitter was on the air while 5
     * and 8 to 10 were measured.
     */
    private static final Object[][] DENMARK_RF_ONE_1132 = {
        {"1", -88.5, 11.5, -48.4, 0.0, 0.0}, {"2", -87.4, 13.0, -47.9, 0.0, 0.3}, {"3", -85.4, 16.3, -44.9, 0.0, 1.3},
        {"4", -83.3, 16.3, -43.0, 0.0, 1.4}, {"5", -80.5, 47.2, -23.8, 0.0, 13.3}, {"6", -77.6, 17.4, -37.8, 0.0, 0.4},
        {"7", -74.0, 19.3, -33.2, 0.0, 0.2}, {"8", -73.3, 53.2, -12.0, 0.0, 5.3}, {"9", -72.0, 57.5, -7.8, 0.0, 0.8},
        {"10", -69.9, 57.7, -4.1, 0.0, 4.3}, {"11", -67.1, 27.8, -20.3, 0.0, 0.5}, {"12", -63.3, 28.1, -16.8, 0.0, 0.7},
        {"13", -60.6, 28.2, -13.7, 0.0, 0.5}, {"14", -56.4, 28.3, -8.6, 0.0, 0.0}, {"15", -52.2, 29.0, -4.0, 0.0, 0.2},
        {"16", -48.4, 26.9, -1.7, 0.0, 1.8}, {"17", -45.2, 28.4, 1.5, 0.009, 0.5},
        {"18", -42.2, 37.4, 6.6, 90.631, 6.2}, {"19", -34.4, 26.5, 6.6, 56.630, 2.0},
        {"20", -32.4, 25.1, 6.5, 69.743, 3.2}, {"21", -40.6, 36.6, 6.4, 69.341, 0.0},
        {"22", -31.1, 24.5, 6.5, 82.507, 9.2}};

    /**
     * Denmark 2026-12-27 10:31, 1.1.0-ap-11, the same tuner at Linearity 15.  No strong transmission during the check.
     */
    private static final Object[][] DENMARK_RF_ONE_1031 = {
        {"1", -88.5, 11.8, -48.6, 0.0, 0.8}, {"2", -87.4, 13.0, -47.9, 0.0, 0.6}, {"3", -85.5, 13.8, -45.6, 0.0, 3.5},
        {"4", -83.3, 17.5, -43.7, 0.0, 0.4}, {"5", -80.6, 17.5, -40.5, 0.0, 0.3}, {"6", -77.6, 18.1, -37.6, 0.0, 0.9},
        {"7", -74.3, 19.4, -33.2, 0.0, 0.1}, {"8", -73.5, 22.8, -31.6, 0.0, 0.6}, {"9", -72.4, 25.1, -28.8, 0.0, 0.1},
        {"10", -70.3, 26.7, -24.0, 0.0, 0.7}, {"11", -67.2, 28.2, -20.4, 0.0, 0.2}, {"12", -63.6, 22.3, -18.5, 0.0, 4.6},
        {"13", -60.9, 22.4, -15.5, 0.0, 8.6}, {"14", -56.4, 28.8, -9.5, 0.0, 0.4}, {"15", -52.0, 28.8, -5.1, 0.0, 0.6},
        {"16", -48.6, 28.9, -0.3, 0.0, 0.2}, {"17", -45.3, 28.6, 2.0, 0.002, 0.3},
        {"18", -34.7, 22.5, 5.2, 11.322, 0.6}, {"19", -33.2, 27.9, 6.3, 62.102, 6.0},
        {"20", -37.5, 32.9, 6.6, 64.917, 2.1}, {"21", -30.8, 23.9, 6.9, 87.414, 8.6},
        {"22", -37.2, 31.6, 6.5, 77.390, 0.4}};

    @Test
    public void denmarkRfOneTransmitterDuringTheCheckDoesNotPushTheCeilingDown()
    {
        //4.9 dBFS + 3 dB of headroom: 7.9 dB less.  8 to 12 read louder than 13; by the noise floor 10 is 9.1 dB down
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1308), 12,
            history(30, 6.494, 4.9, 0));
        assertEquals("10", DENMARK_RF_ONE_1308[recommendation.index()][0], recommendation.explanation());
        assertTrue(recommendation.explanation().contains("10 is about 9.1 dB below your setting by its noise floor"),
            recommendation.explanation());
    }

    @Test
    public void denmarkRfOneTransmitterDuringAnEarlierCheck()
    {
        //5.2 dBFS + 3 dB: 8.2 dB less.  12 and 11 are 3.1 and 6.6 dB down by their peaks; 10 is 9.3 by its noise floor
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1132), 12,
            history(29, 10.0, 5.2, 0));
        assertEquals("10", DENMARK_RF_ONE_1132[recommendation.index()][0], recommendation.explanation());
    }

    @Test
    public void denmarkRfOneQuietCheckIsEstimatedByItsPeaksAsBefore()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1031), 14,
            history(30, 19.583, 6.4, 0));
        assertEquals("13", DENMARK_RF_ONE_1031[recommendation.index()][0], recommendation.explanation());
        assertTrue(recommendation.explanation().contains("13 is about 10.4 dB below your setting)"),
            recommendation.explanation());
    }

    @Test
    public void peakAgainstGainIsRecognisedBothWays()
    {
        List<GainSweep.StepResult> results = sweep(DENMARK_RF_ONE_1308);
        GainSweep.StepResult own = results.get(12);
        assertTrue(GainSweep.isPeakAgainstGain(own, results.get(9)));
        assertFalse(GainSweep.isPeakAgainstGain(own, results.get(6)));
        assertFalse(GainSweep.isPeakAgainstGain(own, results.get(13)));
        assertFalse(GainSweep.isPeakAgainstGain(own, own));
        //a setting that overloaded during the check has no usable noise floor: not estimated
        assertTrue(Double.isNaN(GainSweep.estimatedGainAbove(results, own, results.get(11))));
        assertEquals(-9.1, GainSweep.estimatedGainAbove(results, own, results.get(9)), 0.05);
        assertEquals(-18.6, GainSweep.estimatedGainAbove(results, own, results.get(6)), 0.05);
    }

    /**
     * Denmark 2026-12-27 14:38, 1.1.0-ap-11, HydraSDR RF One 36B463DC-35933AC7 at Linearity 10 for 70 minutes: 5 of
     * 15 five minute periods with a trace of clipping (0.11% of samples at most, peaks to 1.8 dBFS), and over the 30
     * minutes before the check 0.016% and 1.5 dBFS.  No strong transmission during the check.  ap-11 recommended 8.
     */
    private static final Object[][] DENMARK_RF_ONE_1438 = {
        {"1", -88.6, 11.0, -47.9, 0.000, 0.2}, {"2", -87.5, 13.1, -46.8, 0.000, 0.2},
        {"3", -85.5, 15.4, -44.9, 0.000, 0.3}, {"4", -83.4, 15.2, -43.7, 0.000, 2.9},
        {"5", -80.7, 10.1, -41.5, 0.000, 3.4}, {"6", -77.6, 10.9, -38.0, 0.000, 1.6},
        {"7", -74.2, 17.2, -34.1, 0.000, 2.5}, {"8", -73.4, 21.2, -31.4, 0.000, 0.7},
        {"9", -72.0, 24.2, -27.2, 0.000, 0.3}, {"10", -70.0, 24.3, -23.9, 0.000, 2.8},
        {"11", -67.4, 23.9, -21.3, 0.000, 1.0}, {"12", -63.6, 27.8, -16.4, 0.000, 0.6},
        {"13", -60.8, 28.2, -14.0, 0.000, 0.3}, {"14", -56.5, 28.1, -9.5, 0.000, 0.3},
        {"15", -52.1, 27.7, -4.3, 0.000, 0.2}, {"16", -48.6, 26.9, -1.4, 0.000, 1.6},
        {"17", -45.3, 27.8, 1.3, 0.006, 0.3}, {"18", -41.5, 27.9, 3.6, 1.064, 0.2},
        {"19", -37.1, 26.7, 4.7, 23.409, 0.2}, {"20", -36.8, 33.2, 5.9, 96.924, 0.6},
        {"21", -37.9, 34.5, 5.4, 97.822, 1.7}, {"22", -37.4, 34.0, 5.4, 97.241, 2.3}};

    /**
     * Denmark 2026-12-27 10:29, 1.1.0-ap-11, RTL 24711130 at 0.0 dB, its lowest setting (0.098% of samples at full
     * scale over 30 minutes).  A transmitter keyed on and off during the check.
     */
    private static final Object[][] DENMARK_RTL_1029 = {
        {"0.0 dB", -61.8, 2.8, -31.0, 0.000, 0.5}, {"0.9 dB", -60.4, 49.2, -0.0, 27.812, 47.4},
        {"1.4 dB", -58.4, 51.1, -0.0, 21.589, 11.1}, {"2.7 dB", -59.2, 5.2, -27.2, 0.000, 2.9},
        {"3.7 dB", -58.2, 6.4, -24.5, 0.000, 4.2}, {"7.7 dB", -52.7, 43.7, -0.0, 56.171, 37.6},
        {"8.7 dB", -51.6, 44.8, -0.0, 30.102, 8.1}, {"12.5 dB", -51.7, 47.6, -0.0, 100.000, 0.3},
        {"14.4 dB", -47.9, 42.0, -0.0, 92.601, 5.5}, {"15.7 dB", -46.4, 41.1, -0.0, 57.334, 4.5},
        {"16.6 dB", -48.1, 10.3, -11.9, 0.000, 0.0}, {"19.7 dB", -45.7, 9.8, -10.9, 0.000, 0.0},
        {"20.7 dB", -44.1, 16.4, -5.7, 0.000, 9.7}, {"22.9 dB", -41.6, 9.8, -6.8, 0.000, 0.1},
        {"25.4 dB", -40.2, 9.9, -6.1, 0.000, 0.1}, {"28.0 dB", -37.2, 9.5, -2.9, 0.000, 1.3},
        {"29.7 dB", -36.2, 12.2, -0.9, 0.000, 5.3}, {"32.8 dB", -32.3, 10.9, -0.0, 0.128, 0.0},
        {"33.8 dB", -31.7, 9.5, -0.0, 0.005, 0.5}, {"36.4 dB", -29.9, 15.3, -0.0, 7.314, 8.6},
        {"37.2 dB", -27.8, 15.1, -0.0, 17.966, 4.5}, {"38.6 dB", -27.7, 9.6, -0.0, 0.875, 0.5},
        {"40.2 dB", -27.0, 12.4, -0.0, 13.838, 5.1}, {"42.1 dB", -27.9, 11.6, -0.0, 2.754, 7.3},
        {"43.4 dB", -25.7, 7.9, -0.0, 4.490, 0.1}, {"43.9 dB", -25.1, 8.2, -0.0, 3.208, 8.7},
        {"44.5 dB", -25.7, 9.4, -0.0, 5.433, 6.8}, {"48.0 dB", -27.0, 12.3, -0.0, 6.468, 3.2},
        {"49.6 dB", -28.5, 13.7, -0.0, 4.096, 1.5}};

    @Test
    public void traceOfOverloadKeepsTheSetting()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1438), 9,
            history(30, 0.016, 1.5, 0));
        assertEquals("10", DENMARK_RF_ONE_1438[recommendation.index()][0], recommendation.explanation());
        assertTrue(recommendation.explanation().contains("but only just: 0.016% of samples at full scale, peak 1.5 " +
            "dBFS"), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("Recommended: keep 10."), recommendation.explanation());
        assertFalse(recommendation.explanation().contains("only lower settings"), recommendation.explanation());
    }

    @Test
    public void overloadAboveATraceStillGoesDownAndSaysItIsTheLeastNeeded()
    {
        //the same sweep and peak with 0.5% of samples at full scale: 1.5 dBFS + 3 dB, and 8 is 7.5 dB down
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1438), 9,
            history(30, 0.5, 1.5, 0));
        assertEquals("8", DENMARK_RF_ONE_1438[recommendation.index()][0], recommendation.explanation());
        assertTrue(recommendation.explanation().contains("needs at least 4.5 dB less gain"),
            recommendation.explanation());
        assertTrue(recommendation.explanation().contains("this is the least the gain has to come down"),
            recommendation.explanation());
        assertTrue(recommendation.explanation().contains("a filter or attenuator ahead of the tuner is the cure"),
            recommendation.explanation());

        //a small share with a peak well over full scale is a converter on its rails, not a trace
        recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1438), 9, history(30, 0.016, 3.4, 0));
        assertTrue(recommendation.index() < 9, recommendation.explanation());
        assertTrue(recommendation.explanation().contains("only lower settings"), recommendation.explanation());
    }

    @Test
    public void traceOfOverloadIsAShareAPeakAndNoTunerEvents()
    {
        assertTrue(GainSweep.isTraceOverload(history(30, 0.016, 1.5, 0).reading()));
        assertTrue(GainSweep.isTraceOverload(history(30, 0.098, -0.0, 0).reading()));
        assertTrue(GainSweep.isTraceOverload(history(30, 0.0, 0.1, 0).reading()), "converter just over, 0.000%");
        assertFalse(GainSweep.isTraceOverload(history(30, 0.1, -0.0, 0).reading()));
        assertFalse(GainSweep.isTraceOverload(history(30, 0.016, 2.1, 0).reading()));
        assertFalse(GainSweep.isTraceOverload(history(30, 0.016, 1.5, 3).reading()), "the tuner reported overload");
        assertFalse(GainSweep.isTraceOverload(history(30, 0.0, -6.0, 0).reading()), "no overload at all");
        assertFalse(GainSweep.isTraceOverload(history(30, 0.0, -6.0, 4).reading()), "tuner events only: ap-16");
    }

    @Test
    public void lowestSettingIsNotToldThatLowerSettingsOverloaded()
    {
        //0.5%: more than a trace, and there is nothing below 0.0 dB
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RTL_1029), 0,
            history(30, 0.5, -0.0, 0));
        assertEquals(0, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("Your setting is already the lowest gain"),
            recommendation.explanation());
        assertFalse(recommendation.explanation().contains("Every lower setting overloaded"),
            recommendation.explanation());

        //as it was that morning, 0.098%: a trace, and the setting is kept
        recommendation = GainSweep.recommend(sweep(DENMARK_RTL_1029), 0, history(30, 0.098, -0.0, 0));
        assertEquals(0, recommendation.index(), recommendation.explanation());
        assertTrue(recommendation.explanation().contains("but only just"), recommendation.explanation());
    }

    @Test
    public void thinHistoryWithoutOverloadIsSaid()
    {
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1438), 9,
            history(10, 0.0, -3.5, 0));
        assertTrue(recommendation.explanation().contains("The history covers only 10 minutes"),
            recommendation.explanation());

        recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1438), 9, history(30, 0.0, -3.5, 0));
        assertFalse(recommendation.explanation().contains("The history covers only"), recommendation.explanation());

        //under 5 minutes: nothing can be said about overload at the setting
        recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1438), 9, history(2, 0.0, -3.5, 0));
        assertTrue(recommendation.explanation().contains("can't tell whether the tuner overloads at your setting"),
            recommendation.explanation());
        assertTrue(recommendation.index() <= 9, recommendation.explanation());
    }

    /**
     * Denmark 2026-12-27 18:37, 1.1.0-ap-13, HydraSDR RF One 35933AC7 at Linearity 9: clean in 21 of 21 five minute
     * periods, highest peak -1.3 dBFS.  A transmission came and went while 7 and 8 were measured.
     */
    private static final Object[][] DENMARK_RF_ONE_1837 = {
        {"1", -88.6, 10.8, -48.8, 0.000, 0.3}, {"2", -87.5, 13.1, -47.5, 0.000, 0.3},
        {"3", -85.6, 15.5, -45.2, 0.000, 0.4}, {"4", -83.4, 15.3, -43.6, 0.000, 0.7},
        {"5", -80.5, 12.0, -41.4, 0.000, 2.6}, {"6", -77.7, 11.8, -38.5, 0.000, 0.9},
        {"7", -74.1, 48.7, -14.7, 0.000, 34.3}, {"8", -73.3, 52.2, -11.3, 0.000, 34.1},
        {"9", -71.9, 57.3, -7.1, 0.000, 0.7}, {"10", -69.8, 60.0, -3.8, 0.000, 0.0},
        {"11", -66.7, 57.8, 0.3, 8.745, 10.1}, {"12", -62.3, 54.3, 0.6, 21.027, 8.6},
        {"13", -59.8, 54.0, 0.7, 43.109, 6.5}, {"14", -55.9, 52.4, 1.4, 100.000, 0.8},
        {"15", -51.9, 46.1, 1.8, 44.041, 0.5}, {"16", -51.0, 45.8, 1.6, 57.104, 2.9},
        {"17", -55.2, 51.7, 1.8, 100.000, 1.2}, {"18", -38.6, 29.3, 5.4, 15.656, 12.0},
        {"19", -41.9, 38.4, 6.6, 95.573, 3.2}, {"20", -34.7, 29.0, 6.5, 91.800, 0.9},
        {"21", -38.3, 34.7, 5.8, 97.096, 2.2}, {"22", -43.2, 39.7, 5.6, 97.927, 0.1},
    };

    @Test
    public void aCleanTunerWithNoHeadroomIsNotCalledOverloaded()
    {
        //1.1.0-ap-14: "a strong signal is overloading this tuner" on a tuner that had not overloaded
        GainSweep.Recommendation recommendation = GainSweep.recommend(sweep(DENMARK_RF_ONE_1837), 8,
            history(30, 0.0, -1.3, 0));
        String text = recommendation.explanation();
        assertEquals("9", DENMARK_RF_ONE_1837[recommendation.index()][0], text);
        assertTrue(text.contains("More gain would still help the weaker channels (60.0 dB above the noise at 10), " +
            "but the tuner's peaks leave no room for it (highest peak -1.3 dBFS at your setting).  The strongest " +
            "signals on this tuner set that limit"), text);
        assertFalse(text.contains("is overloading this tuner"), text);
    }

    @Test
    public void theStrongestSignalIsOnlyBlamedWhenItCanOverload()
    {
        //Denmark 2026-12-27, RTL 97350833 at 0.0 dB, its lowest setting.  The check named Cornish Control, 17 dB
        //above the noise; the transmitter that overloads it is at 173.79 MHz, 51 dB above the noise.  An RTL's
        //noise as a whole is about 20 dB above its noise floor (95 bins).
        TunerNoiseFloorEstimator.StrongestSignal cornish = new TunerNoiseFloorEstimator.StrongestSignal(172_526_400L,
            17.0, 95);
        assertEquals("", GainSweep.strongestSignalNote(cornish, "Cornish Control", true));

        TunerNoiseFloorEstimator.StrongestSignal other = new TunerNoiseFloorEstimator.StrongestSignal(173_790_600L,
            51.0, 95);
        assertEquals("  The strongest signal while the tuner overloaded was at 173.7906 MHz, 51 dB above the noise; " +
            "it is not one of this tuner's channels.", GainSweep.strongestSignalNote(other, null, true));

        //Denmark, HydraSDR RF One 35933AC7: Oxford County Fire, one of its own channels, 60 dB above the noise
        TunerNoiseFloorEstimator.StrongestSignal oxford = new TunerNoiseFloorEstimator.StrongestSignal(154_070_000L,
            60.0, 320);
        String note = GainSweep.strongestSignalNote(oxford, "Oxford County Fire", false);
        assertTrue(note.startsWith("  The strongest signal while the tuner overloaded was one of its own channels, " +
            "Oxford County Fire (154.0700 MHz, 60 dB above the noise), and it is what overloads the tuner."), note);
        assertTrue(note.endsWith("Lowering the gain costs it nothing - check that the weakest channels on this " +
            "tuner still come through."), note);

        //at the lowest setting there is no gain to take away
        assertFalse(GainSweep.strongestSignalNote(oxford, "Oxford County Fire", true).contains("Lowering the gain"));
        assertEquals("", GainSweep.strongestSignalNote(null, null, false));
    }
}
