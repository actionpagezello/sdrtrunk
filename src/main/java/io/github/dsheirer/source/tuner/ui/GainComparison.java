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

import io.github.dsheirer.message.DroppedSamplesMessage;
import io.github.dsheirer.message.EmptyTimeslotPlaceholderMessage;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.message.StuffBitsMessage;
import io.github.dsheirer.message.SyncLossMessage;
import io.github.dsheirer.sample.Listener;
import io.github.dsheirer.source.tuner.TunerNoiseFloorEstimator;
import io.github.dsheirer.source.tuner.TunerSignalMonitor;
import io.github.dsheirer.source.tuner.channel.TunerChannel;
import io.github.dsheirer.source.tuner.gain.GainOptimizer;
import io.github.dsheirer.source.tuner.gain.GainOptimizerRule;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * AP-fork (gain comparison test, temporary - to be removed once the data is in): one sweep of the tuner's gain
 * settings whose measurements go to the Gain Check's rules and to the gain optimizer's rule at the same time, so the
 * two are judged on the same samples, plus a count of the messages that the tuner's channels decode at each setting.
 *
 * Each setting is held for SETTLE_MS and then measured for MEASURE_MS:
 * <ul>
 *     <li>The first RULE_ESTIMATES noise floor estimates make the Gain Check's StepResult exactly as GainSweep makes
 *     it, and the optimizer's StepMeasurement exactly as GainOptimizer makes it.  Each rule therefore gets what it
 *     gets when it runs alone, except that the optimizer's rule sees every setting.</li>
 *     <li>The whole measuring time gives the yardstick: samples at full scale, the peak, and the valid messages a
 *     second of each standard channel on the tuner.</li>
 * </ul>
 * Four settings come out of it: the Gain Check's, the optimizer rule's, the highest setting that decodes fully without
 * overload, and a combination (the optimizer's choice kept between the Gain Check's noise floor setting and what
 * overload, decoding and the tuner's history allow).  Nothing is applied: the tuner's own setting is put back.
 */
public class GainComparison
{
    static final long SETTLE_MS = GainSweep.SETTLE_MS;
    static final long MEASURE_MS = 8000;
    //Both rules take the first two estimates of a setting, as each does when it runs alone
    static final int RULE_ESTIMATES = 2;
    //A channel that decodes at least this many messages a second at its best setting is on the air continuously
    static final double MINIMUM_MESSAGE_RATE = 5.0;
    //A setting loses decoding when a counted channel is under this share of its own best rate.  An 8 second count
    //of a channel that decodes steadily varies by a few percent (gaintest-1 used 97% and failed good settings)
    static final double DECODE_LOSS_SHARE = 0.90;
    //The decoding window: settings whose decoding is within this share of the best setting's
    static final double DECODE_WINDOW_SHARE = 0.92;
    //A channel that is not a control channel by its decoder is counted when its median message rate over the
    //settings without overload is at least this share of its best rate
    static final double STEADY_SHARE = 0.6;
    //Front end overload: the noise floor rises this much in one setting, and this much more than the signals do
    static final double NOISE_JUMP_DB = 7.0;
    static final double NOISE_JUMP_EXCESS_DB = 5.0;

    /**
     * A channel on the tuner whose decoded messages are counted.
     */
    public interface MessageSource
    {
        String name();

        /**
         * Frequency the channel is on, or 0 when not known
         */
        long frequency();

        void addListener(Listener<IMessage> listener);

        void removeListener(Listener<IMessage> listener);
    }

    /**
     * One gain setting.
     * @param ours the Gain Check's measurement
     * @param optimizer the optimizer's measurement, or null when the tuner had no active channels
     * @param window samples at full scale, peak and tuner overload reports over the whole measuring time
     * @param messageRates valid messages a second of each counted channel, by channel name
     * @param seconds of the measuring time
     */
    public record Step(GainSweep.StepResult ours, GainOptimizer.StepMeasurement optimizer,
                       TunerSignalMonitor.Reading window, Map<String,Double> messageRates, double seconds)
    {
        public int index()
        {
            return ours.index();
        }

        public String label()
        {
            return ours.label();
        }

        /**
         * Overload over the whole measuring time
         */
        public boolean isOverloaded()
        {
            return (window != null && window.isOverloaded()) || ours.isOverloaded();
        }
    }

    /**
     * A setting that one of the rules picked.
     * @param name of the rule
     * @param index of the setting, or -1 for none
     * @param explanation of the rule
     */
    public record Pick(String name, int index, String explanation) {}

    /**
     * How a pick did against what the sweep measured at its setting.
     * @param overloaded true when the tuner overloaded there (full scale or a tuner report)
     * @param frontEndOverload true when the setting is at or above a noise floor jump, without the above
     * @param decodeShare lowest share of a counted channel's best message rate there, or NaN with nothing counted
     * @param stepsBelowFloor how many settings it is below the noise floor setting (0 when not below, or unknown)
     */
    public record Score(boolean overloaded, boolean frontEndOverload, double decodeShare, int stepsBelowFloor)
    {
        public boolean decodesFully()
        {
            return Double.isNaN(decodeShare) || decodeShare >= DECODE_LOSS_SHARE;
        }

        public String describe()
        {
            StringBuilder sb = new StringBuilder();
            sb.append(overloaded ? "OVERLOAD" : frontEndOverload ? "OVERLOAD (noise floor jump)" : "no overload");
            sb.append(Double.isNaN(decodeShare) ? ", decoding not measured" :
                String.format(", decoding %.0f%% of best%s", 100.0 * decodeShare, decodesFully() ? "" : " (LOSS)"));

            if(stepsBelowFloor > 0)
            {
                sb.append(", ").append(stepsBelowFloor).append(stepsBelowFloor == 1 ? " setting" : " settings")
                    .append(" below the noise floor setting (weak channels may suffer)");
            }

            return sb.toString();
        }
    }

    /**
     * Outcome of a comparison.
     */
    public record Result(List<Step> steps, int current, List<Pick> picks, List<String> countedChannels,
                         int floorIndex, int jumpIndex, Map<String,Long> controlFrequencies)
    {
        public Context context()
        {
            return new Context(steps, countedChannels, jumpIndex);
        }

        public Step step(int index)
        {
            for(Step step : steps)
            {
                if(step.index() == index)
                {
                    return step;
                }
            }

            return null;
        }

        public Score score(Pick pick)
        {
            Step step = step(pick.index());
            return step != null ? GainComparison.score(context(), step, floorIndex) : null;
        }
    }

    /**
     * Listener for progress, called on the sweep thread
     */
    public interface ProgressListener
    {
        void stepStarted(int step, int of, String label);

        void stepMeasured(Step step);
    }

    /**
     * Counts the valid messages of a channel.  Sync loss, dropped sample, stuff bit and empty timeslot messages are
     * the decoder's own bookkeeping (they report valid) and are not counted.
     */
    static class MessageCounter implements Listener<IMessage>
    {
        private final AtomicLong mCount = new AtomicLong();

        @Override
        public void receive(IMessage message)
        {
            if(isDecoded(message))
            {
                mCount.incrementAndGet();
            }
        }

        long count()
        {
            return mCount.get();
        }
    }

    static boolean isDecoded(IMessage message)
    {
        return message != null && message.isValid() && !(message instanceof SyncLossMessage) &&
            !(message instanceof DroppedSamplesMessage) && !(message instanceof StuffBitsMessage) &&
            !(message instanceof EmptyTimeslotPlaceholderMessage);
    }

    private final GainSteps mSteps;
    private final TunerNoiseFloorEstimator mEstimator;
    private final TunerSignalMonitor mMonitor;
    private final List<GainCheckReference.Candidate> mCandidates;
    private final Supplier<SortedSet<TunerChannel>> mChannels;
    private final LongSupplier mOverloadCount;
    private final List<MessageSource> mSources;
    private final AtomicBoolean mCancelled = new AtomicBoolean();
    private long mMeasureMs = MEASURE_MS;
    private GainCheckReference.Candidate mReference;
    private Set<TunerChannel> mSurvivors = new LinkedHashSet<>();

    /**
     * Constructs an instance
     * @param steps the editor's gain control
     * @param estimator of the tuner
     * @param monitor of the tuner
     * @param candidates possible control channels on the tuner, for the Gain Check's control channel rule
     * @param channels supplies the tuner's active channels, for the optimizer's rule
     * @param overloadCount supplies the tuner's count of hardware overload reports, for the optimizer's rule
     * @param sources the channels on the tuner whose decoded messages are counted
     */
    public GainComparison(GainSteps steps, TunerNoiseFloorEstimator estimator, TunerSignalMonitor monitor,
                          List<GainCheckReference.Candidate> candidates, Supplier<SortedSet<TunerChannel>> channels,
                          LongSupplier overloadCount, List<MessageSource> sources)
    {
        mSteps = steps;
        mEstimator = estimator;
        mMonitor = monitor;
        mCandidates = candidates;
        mChannels = channels;
        mOverloadCount = overloadCount;
        mSources = sources;
    }

    /**
     * Sets how long each setting is measured, for tests
     */
    void setMeasureMs(long measureMs)
    {
        mMeasureMs = measureMs;
    }

    public void cancel()
    {
        mCancelled.set(true);
    }

    public boolean isCancelled()
    {
        return mCancelled.get();
    }

    /**
     * The control channel the Gain Check's rule measured against, or null
     */
    public GainCheckReference.Candidate getReference()
    {
        return mReference;
    }

    /**
     * The channels the optimizer's rule measured that stayed active throughout
     */
    public Set<TunerChannel> getSurvivors()
    {
        return mSurvivors;
    }

    /**
     * Runs the sweep on the calling thread (not the JavaFX application thread), then puts the original setting back.
     * @return one step per measured setting, lowest gain first
     */
    public List<Step> run(ProgressListener listener) throws Exception
    {
        int original = onUi(mSteps::current);
        int count = onUi(mSteps::count);
        List<Step> steps = new ArrayList<>();
        List<TunerChannel> channels = new ArrayList<>();

        for(TunerChannel channel : mChannels.get())
        {
            //Copy, since the channel source can change the channel's frequency (as the optimizer does)
            channels.add(new TunerChannel(channel.getFrequency(), channel.getBandwidth()));
        }

        mSurvivors = new LinkedHashSet<>(channels);
        //The Gain Check's control channel, picked exactly as the Gain Check picks it, before anything changes
        GainSweep picker = new GainSweep(mSteps, mEstimator, mMonitor, mCandidates);
        mReference = picker.chooseReference();
        Map<MessageSource,MessageCounter> counters = new LinkedHashMap<>();

        for(MessageSource source : mSources)
        {
            MessageCounter counter = new MessageCounter();
            counters.put(source, counter);
            source.addListener(counter);
        }

        mMonitor.setIntensive(true);

        try
        {
            for(int index = 0; index < count && !mCancelled.get(); index++)
            {
                final int step = index;
                String label = onUi(() -> mSteps.label(step));
                listener.stepStarted(index + 1, count, label);
                runOnUi(() -> mSteps.apply(step));
                Step measured = measure(index, label, channels, counters);

                if(measured != null)
                {
                    if(measured.optimizer() != null)
                    {
                        mSurvivors.retainAll(measured.optimizer().ratios().keySet());
                    }

                    steps.add(measured);
                    listener.stepMeasured(measured);
                }
            }
        }
        finally
        {
            mMonitor.setIntensive(false);

            for(Map.Entry<MessageSource,MessageCounter> entry : counters.entrySet())
            {
                entry.getKey().removeListener(entry.getValue());
            }

            runOnUi(() -> mSteps.apply(original));
        }

        return steps;
    }

    private Step measure(int index, String label, List<TunerChannel> channels,
                         Map<MessageSource,MessageCounter> counters) throws InterruptedException
    {
        long start = System.currentTimeMillis();

        //As GainSweep: keep the band measurement running and let the gain change and the old measurement pass
        while(System.currentTimeMillis() - start < SETTLE_MS && !mCancelled.get())
        {
            mEstimator.getBandPowers();
            mEstimator.getPeak();
            Thread.sleep(100);
        }

        long measureStart = System.currentTimeMillis();
        mMonitor.startWindow();
        long overloadCount = mOverloadCount.getAsLong();
        Map<MessageSource,Long> countsAtStart = new HashMap<>();

        for(Map.Entry<MessageSource,MessageCounter> entry : counters.entrySet())
        {
            countsAtStart.put(entry.getKey(), entry.getValue().count());
        }

        //Gain Check
        List<double[]> estimates = new ArrayList<>();
        List<Double> referenceSnr = new ArrayList<>();
        TunerSignalMonitor.Reading oursReading = null;
        //Optimizer
        Map<TunerChannel,List<Double>> estimateDbs = new HashMap<>();
        Set<TunerChannel> departed = new LinkedHashSet<>();
        double optimizerPeak = Double.NaN;
        int optimizerEstimates = 0;
        boolean optimizerEvents = false;
        long lastTimestamp = measureStart;

        while(System.currentTimeMillis() - measureStart < mMeasureMs && !mCancelled.get())
        {
            TunerNoiseFloorEstimator.BandPowers powers = mEstimator.getBandPowers();
            mEstimator.getPeak();

            if(powers != null && powers.timestamp() > lastTimestamp)
            {
                lastTimestamp = powers.timestamp();

                if(estimates.size() < RULE_ESTIMATES)
                {
                    estimates.add(powers.binPowersDb());
                    GainCheckReference.Candidate reference = mReference;

                    if(reference != null)
                    {
                        TunerNoiseFloorEstimator.ChannelSnr snr = mEstimator.getChannelSnr(reference.frequency(),
                            reference.bandwidth());

                        if(snr != null)
                        {
                            referenceSnr.add(snr.snrDb());
                        }
                    }

                    if(estimates.size() == RULE_ESTIMATES)
                    {
                        oursReading = mMonitor.getWindowReading();
                    }
                }

                if(optimizerEstimates < RULE_ESTIMATES && !channels.isEmpty())
                {
                    //As GainOptimizer.measure(): an estimate counts when every channel still active has a density
                    //and the peak is known
                    SortedSet<TunerChannel> active = new TreeSet<>(mChannels.get());
                    Map<TunerChannel,Double> ratios = new HashMap<>();
                    boolean valid = true;

                    for(TunerChannel channel : channels)
                    {
                        if(!active.contains(channel))
                        {
                            departed.add(channel);
                            continue;
                        }

                        TunerNoiseFloorEstimator.ChannelDensity density =
                            mEstimator.getChannelDensity(channel.getFrequency(), channel.getBandwidth());

                        if(density == null || !(density.noiseDensity() > 0))
                        {
                            valid = false;
                            break;
                        }

                        ratios.put(channel, density.channelDensity() / density.noiseDensity());
                    }

                    double peak = mEstimator.getPeak();

                    if(valid && Double.isFinite(peak))
                    {
                        for(Map.Entry<TunerChannel,Double> entry : ratios.entrySet())
                        {
                            estimateDbs.computeIfAbsent(entry.getKey(), c -> new ArrayList<>())
                                .add(10.0 * Math.log10(entry.getValue()));
                        }

                        optimizerPeak = Double.isNaN(optimizerPeak) ? peak : Math.max(optimizerPeak, peak);
                        optimizerEstimates++;

                        if(optimizerEstimates == RULE_ESTIMATES)
                        {
                            optimizerEvents = mOverloadCount.getAsLong() != overloadCount;
                        }
                    }
                }
            }

            Thread.sleep(100);
        }

        if(mCancelled.get())
        {
            return null;
        }

        double seconds = (System.currentTimeMillis() - measureStart) / 1000.0;
        TunerSignalMonitor.Reading window = mMonitor.getWindowReading();
        Map<String,Double> rates = new LinkedHashMap<>();

        for(Map.Entry<MessageSource,MessageCounter> entry : counters.entrySet())
        {
            long counted = entry.getValue().count() - countsAtStart.get(entry.getKey());
            rates.merge(entry.getKey().name(), counted / seconds, Double::sum);
        }

        if(oursReading == null)
        {
            oursReading = window;
        }

        GainSweep.StepResult ours = oursResult(index, label, estimates, referenceSnr, oursReading);
        GainOptimizer.StepMeasurement optimizer = channels.isEmpty() ? null : optimizerMeasurement(index, channels,
            departed, estimateDbs, optimizerEstimates, optimizerPeak, optimizerEvents ||
                (optimizerEstimates < RULE_ESTIMATES && mOverloadCount.getAsLong() != overloadCount));
        return new Step(ours, optimizer, window, rates, seconds);
    }

    /**
     * The Gain Check's result of a setting, computed as GainSweep.measure() computes it.
     */
    static GainSweep.StepResult oursResult(int index, String label, List<double[]> estimates,
                                           List<Double> referenceSnr, TunerSignalMonitor.Reading reading)
    {
        double[] band = GainSweep.average(estimates);
        double noise = band != null ? GainSweep.noiseFloor(band) : Double.NaN;
        double signal = band != null ? GainSweep.strongestSignals(band) - noise : Double.NaN;
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;

        for(double[] estimate : estimates)
        {
            double each = GainSweep.strongestSignals(estimate) - GainSweep.noiseFloor(estimate);
            low = Math.min(low, each);
            high = Math.max(high, each);
        }

        double spread = estimates.size() > 1 ? high - low : Double.NaN;
        double reference = Double.NaN;

        if(!referenceSnr.isEmpty())
        {
            double sum = 0;

            for(double value : referenceSnr)
            {
                sum += Math.pow(10.0, value / 10.0);
            }

            reference = 10.0 * Math.log10(sum / referenceSnr.size());
        }

        return new GainSweep.StepResult(index, label, noise, signal, reading.peakDbfs(), reading.clippedPercent(),
            reading.overloadEvents(), spread, reference);
    }

    /**
     * The optimizer's measurement of a setting, computed as GainOptimizer.measure() computes it.
     */
    static GainOptimizer.StepMeasurement optimizerMeasurement(int step, List<TunerChannel> channels,
        Set<TunerChannel> departed, Map<TunerChannel,List<Double>> estimateDbs, int estimates, double peak,
        boolean overloadReported)
    {
        Map<TunerChannel,Double> ratios = new HashMap<>();
        double varianceSum = 0.0;
        int varianceCount = 0;

        for(TunerChannel channel : channels)
        {
            if(departed.contains(channel))
            {
                continue;
            }

            List<Double> values = estimateDbs.get(channel);

            if(estimates == RULE_ESTIMATES && values != null && values.size() == estimates)
            {
                double mean = values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
                ratios.put(channel, mean);

                if(values.size() > 1)
                {
                    double squares = 0.0;

                    for(double value : values)
                    {
                        squares += (value - mean) * (value - mean);
                    }

                    varianceSum += squares / (values.size() - 1) / values.size();
                    varianceCount++;
                }
            }
            else
            {
                ratios.put(channel, Double.NaN);
            }
        }

        double uncertainty = varianceCount > 0 ? Math.sqrt(varianceSum / varianceCount) : Double.NaN;
        boolean overloaded = (Double.isFinite(peak) && peak >= GainOptimizer.PEAK_LIMIT) || overloadReported;
        return new GainOptimizer.StepMeasurement(step, ratios, peak, overloaded, uncertainty);
    }

    /**
     * What the rules need to know about a sweep as a whole.
     * @param steps of the sweep, lowest gain first
     * @param counted names of the channels whose decoding is judged
     * @param jumpIndex index of the first setting of a front end overload (see frontEndOverloadIndex), or -1
     */
    public record Context(List<Step> steps, List<String> counted, int jumpIndex)
    {
        /**
         * Overload at a setting: samples at full scale, a tuner overload report, or at or above a noise floor jump.
         */
        public boolean overloaded(Step step)
        {
            return step.isOverloaded() || isFrontEndOverload(step);
        }

        public boolean isFrontEndOverload(Step step)
        {
            return jumpIndex >= 0 && step.index() >= jumpIndex;
        }
    }

    /**
     * Makes the context of a sweep.
     * @param controlNames names of the channels that are control channels by their decoder (GainCheckReference)
     */
    static Context context(List<Step> steps, Collection<String> controlNames)
    {
        return new Context(steps, countedChannels(steps, controlNames), frontEndOverloadIndex(steps));
    }

    /**
     * Names of the channels whose decoding is judged: those that decoded at least MINIMUM_MESSAGE_RATE messages a
     * second at their best setting and are either a control channel by their decoder, or decode steadily: their
     * median rate over the settings without overload is at least that and at least STEADY_SHARE of their best (a P25
     * Phase 2, DMR or NXDN control channel, which the decoder type can't tell from a conventional channel).  A conventional channel that had a transmission during a setting
     * or two is not judged (gaintest-1 judged those and scored settings 0% for them).
     */
    static List<String> countedChannels(List<Step> steps, Collection<String> controlNames)
    {
        Map<String,Double> best = bestRates(steps);
        List<Step> clean = new ArrayList<>();

        for(Step step : steps)
        {
            if(!step.isOverloaded())
            {
                clean.add(step);
            }
        }

        if(clean.size() < 2)
        {
            clean = steps;
        }

        List<String> counted = new ArrayList<>();

        for(Map.Entry<String,Double> entry : best.entrySet())
        {
            if(entry.getValue() < MINIMUM_MESSAGE_RATE)
            {
                continue;
            }

            //The channel's median rate over the settings without overload.  A control channel decodes at much
            //the same rate wherever it decodes; a busy conventional channel's rate follows who is talking
            //(12-16 Somerville: Chelsea Police median 6 a second, best 36)
            double[] rates = new double[clean.size()];

            for(int x = 0; x < rates.length; x++)
            {
                Double rate = clean.get(x).messageRates().get(entry.getKey());
                rates[x] = rate != null ? rate : 0.0;
            }

            java.util.Arrays.sort(rates);
            double median = rates[rates.length / 2];

            if((controlNames != null && controlNames.contains(entry.getKey())) ||
                (median >= MINIMUM_MESSAGE_RATE && median >= STEADY_SHARE * entry.getValue()))
            {
                counted.add(entry.getKey());
            }
        }

        return counted;
    }

    static Map<String,Double> bestRates(List<Step> steps)
    {
        Map<String,Double> best = new LinkedHashMap<>();

        for(Step step : steps)
        {
            for(Map.Entry<String,Double> entry : step.messageRates().entrySet())
            {
                best.merge(entry.getKey(), entry.getValue(), Math::max);
            }
        }

        return best;
    }

    /**
     * Index of the first setting where the tuner's front end overloads without the converter clipping: from one
     * setting to the next the noise floor rises NOISE_JUMP_DB or more and at least NOISE_JUMP_EXCESS_DB more than the
     * strongest signals do.  More gain raises noise and signals alike; a noise floor that leaps while the signals
     * barely move is intermodulation filling the band.  (12-16 sweeps: Summit 800 Airspy 10 to 11, noise +18.1 dB and
     * signals +2.3 dB, and Paxton RSP1B LNA 5 to LNA 4, +12.9 dB and +6.5 dB - decoding collapsed at both, with no
     * sample at full scale.)
     * @return index of the setting, or -1 when there is no such jump
     */
    static int frontEndOverloadIndex(List<Step> steps)
    {
        Step previous = null;

        for(Step step : steps)
        {
            if(!GainSweep.isMeasured(step.ours()) || Double.isNaN(step.ours().signalDb()))
            {
                continue;
            }

            if(previous != null)
            {
                double noiseRise = step.ours().noiseFloorDb() - previous.ours().noiseFloorDb();
                double signalRise = (step.ours().noiseFloorDb() + step.ours().signalDb()) -
                    (previous.ours().noiseFloorDb() + previous.ours().signalDb());

                if(noiseRise >= NOISE_JUMP_DB && noiseRise - signalRise >= NOISE_JUMP_EXCESS_DB)
                {
                    return step.index();
                }
            }

            previous = step;
        }

        return -1;
    }

    /**
     * Lowest share, over the counted channels, of the channel's best message rate at this setting.
     * @return share from 0 to 1, or NaN when no channel is counted
     */
    static double decodeShare(Context context, Step step)
    {
        Map<String,Double> best = bestRates(context.steps());
        double share = Double.NaN;

        for(String name : context.counted())
        {
            Double rate = step.messageRates().get(name);
            double each = rate != null ? rate / best.get(name) : 0.0;
            share = Double.isNaN(share) ? each : Math.min(share, each);
        }

        return share;
    }

    /**
     * Index of the Gain Check's noise floor setting among the settings without overload: the lowest one, from the
     * setting with the lowest noise floor up, where the noise floor has risen NOISE_RISE_DB above the tuner's own
     * noise at its lowest measured settings (GainSweep.recommend, rule 3).
     * @return index of the setting, or -1 when the noise floor rose that far at none of them
     */
    static int noiseFloorIndex(Context context)
    {
        List<GainSweep.StepResult> measured = new ArrayList<>();

        for(Step step : context.steps())
        {
            if(GainSweep.isMeasured(step.ours()))
            {
                measured.add(step.ours());
            }
        }

        if(measured.isEmpty())
        {
            return -1;
        }

        double[] lowest = new double[Math.min(3, measured.size())];

        for(int x = 0; x < lowest.length; x++)
        {
            lowest[x] = measured.get(x).noiseFloorDb();
        }

        double ownNoise = GainSweep.noiseFloor(lowest);
        int risingFrom = Integer.MIN_VALUE;
        double quietest = Double.POSITIVE_INFINITY;

        for(GainSweep.StepResult result : measured)
        {
            if(result.noiseFloorDb() < quietest)
            {
                quietest = result.noiseFloorDb();
                risingFrom = result.index();
            }
        }

        for(Step step : context.steps())
        {
            if(!context.overloaded(step) && GainSweep.isMeasured(step.ours()) && step.index() >= risingFrom &&
                step.ours().noiseFloorDb() >= ownNoise + GainSweep.NOISE_RISE_DB)
            {
                return step.index();
            }
        }

        return -1;
    }

    /**
     * Highest setting the tuner's history at its own setting allows (GainSweep.recommend, rule 2, without its finer
     * points: an overload in the history allows only lower settings; otherwise a higher setting is allowed while the
     * history's highest peak keeps HEADROOM_MARGIN_DB of headroom; with too little history, nothing higher).
     * @param note receives the reason
     * @return index, or Integer.MAX_VALUE when the tuner's own setting isn't known
     */
    static int historyCeiling(List<Step> steps, int current, TunerSignalMonitor.History history, StringBuilder note)
    {
        List<GainSweep.StepResult> results = new ArrayList<>();
        GainSweep.StepResult own = null;

        for(Step step : steps)
        {
            results.add(step.ours());

            if(step.index() == current)
            {
                own = step.ours();
            }
        }

        if(current < 0 || own == null)
        {
            return Integer.MAX_VALUE;
        }

        boolean enough = history != null && history.coveredMs() >= GainSweep.HISTORY_MINIMUM_MS &&
            history.reading().samplesChecked() > 0;

        if(!enough)
        {
            note.append("too little history at your setting, so nothing higher than it");
            return current;
        }

        long minutes = history.coveredMs() / 60000;

        if(history.reading().isOverloaded())
        {
            note.append(String.format("the tuner overloaded at your setting over the last %d minutes (%.3f%% of " +
                "samples at full scale), so only lower settings", minutes, history.reading().clippedPercent()));
            return current - 1;
        }

        double peak = history.reading().peakDbfs();
        double allowance = Math.max(0.0, -peak - GainSweep.HEADROOM_MARGIN_DB);
        int ceiling = current;

        for(GainSweep.StepResult result : results)
        {
            if(result.index() > current)
            {
                double db = GainSweep.estimatedGainUp(results, own, result);

                if(Double.isNaN(db))
                {
                    if(GainSweep.isMeasured(result))
                    {
                        break;
                    }

                    continue;
                }

                if(db > allowance + 0.05 || allowance <= 0.0)
                {
                    break;
                }

                ceiling = result.index();
            }
        }

        note.append(String.format("the highest peak at your setting over the last %d minutes was %.1f dBFS, which " +
            "leaves room for %.1f dB more gain", minutes, peak, allowance));
        return ceiling;
    }

    /**
     * The settings around the best-decoding one where decoding stays within DECODE_WINDOW_SHARE of it, without
     * overload and without a gap.
     * @return positions in the steps of the window's lowest, best and highest settings, or null with nothing counted
     */
    static int[] decodeWindow(Context context)
    {
        if(context.counted().isEmpty() || context.steps().isEmpty())
        {
            return null;
        }

        List<Step> steps = context.steps();
        boolean anyClean = steps.stream().anyMatch(step -> !context.overloaded(step));
        int best = -1;

        for(int x = 0; x < steps.size(); x++)
        {
            if((!anyClean || !context.overloaded(steps.get(x))) &&
                (best < 0 || decodeShare(context, steps.get(x)) > decodeShare(context, steps.get(best))))
            {
                best = x;
            }
        }

        double bar = DECODE_WINDOW_SHARE * decodeShare(context, steps.get(best));
        int low = best;
        int high = best;

        while(low > 0 && (!anyClean || !context.overloaded(steps.get(low - 1))) &&
            decodeShare(context, steps.get(low - 1)) >= bar)
        {
            low--;
        }

        while(high < steps.size() - 1 && (!anyClean || !context.overloaded(steps.get(high + 1))) &&
            decodeShare(context, steps.get(high + 1)) >= bar)
        {
            high++;
        }

        return new int[]{low, best, high};
    }

    /**
     * The decoding pick: the noise floor setting when decoding is good there, otherwise the nearest setting of the
     * decoding window; the best-decoding setting when the noise floor setting isn't known.
     */
    static Pick decodePick(Context context)
    {
        int[] window = decodeWindow(context);

        if(window == null)
        {
            return new Pick("Decoding", -1, "No control channel on this tuner decoded messages continuously, so " +
                "there is nothing to judge decoding by.");
        }

        List<Step> steps = context.steps();
        Step low = steps.get(window[0]);
        Step best = steps.get(window[1]);
        Step high = steps.get(window[2]);
        int floor = noiseFloorIndex(context);
        Step chosen = best;
        String how = "the noise floor setting isn't known, so the best-decoding setting";

        if(steps.stream().allMatch(context::overloaded))
        {
            //Monson 23140980 on 12-16: full scale at every setting, the P25 control channels decode only at the lowest
            chosen = low;
            how = "every setting overloads, so the lowest setting that decodes";
        }
        else if(floor >= 0)
        {
            if(floor < low.index())
            {
                chosen = low;
                how = "the noise floor setting is below it, so its lowest setting";
            }
            else if(floor > high.index())
            {
                chosen = high;
                how = "the noise floor setting is above it, so its highest setting";
            }
            else
            {
                for(Step step : steps)
                {
                    if(step.index() == floor)
                    {
                        chosen = step;
                    }
                }

                how = "the noise floor setting is inside it";
            }
        }

        return new Pick("Decoding", chosen.index(), String.format("%s.  %s decoded best at %s (%.0f%% of each " +
            "channel's best rate) and within %d%% of that from %s to %s; %s.", chosen.label(),
            String.join(", ", context.counted()), best.label(), 100.0 * decodeShare(context, best),
            (int)Math.round(100 * DECODE_WINDOW_SHARE), low.label(), high.label(), how));
    }

    /**
     * The optimizer's rule on the control channels only: its measurements with the other channels left out, and
     * with the comparison's own overload tests added to its own.
     * @param controlFrequencies of the counted channels
     * @return the choice, or null when the optimizer measured none of the control channels
     */
    static GainOptimizerRule.Choice controlChoice(Context context, Set<TunerChannel> survivors,
                                                  Collection<Long> controlFrequencies)
    {
        List<GainOptimizer.StepMeasurement> measurements = new ArrayList<>();
        Map<Integer,String> labels = new HashMap<>();
        Set<TunerChannel> control = new LinkedHashSet<>();

        for(TunerChannel channel : survivors)
        {
            if(controlFrequencies.contains(channel.getFrequency()))
            {
                control.add(channel);
            }
        }

        if(control.isEmpty())
        {
            return null;
        }

        for(Step step : context.steps())
        {
            labels.put(step.index(), step.label());

            if(step.optimizer() != null)
            {
                Map<TunerChannel,Double> ratios = new HashMap<>();

                for(Map.Entry<TunerChannel,Double> entry : step.optimizer().ratios().entrySet())
                {
                    if(control.contains(entry.getKey()))
                    {
                        ratios.put(entry.getKey(), entry.getValue());
                    }
                }

                measurements.add(new GainOptimizer.StepMeasurement(step.index(), ratios, step.optimizer().peak(),
                    step.optimizer().overloaded() || context.overloaded(step), step.optimizer().uncertainty()));
            }
        }

        return measurements.isEmpty() ? null : GainOptimizerRule.choose(measurements, control, labels::get);
    }

    /**
     * The combination (gaintest-2): the optimizer's rule applied to the control channels only, where the tuner has
     * any; the Gain Check's noise floor setting otherwise.  Never below the noise floor setting, never at an
     * overloaded setting (full scale, tuner report or noise floor jump), never above what the tuner's history allows.
     * Decoding plays no part in it, so that decoding can score it.
     */
    static Pick combinedPick(Context context, int current, TunerSignalMonitor.History history,
                             GainOptimizerRule.Choice control)
    {
        List<Step> steps = context.steps();

        if(steps.isEmpty())
        {
            return new Pick("Combined", -1, "No settings were measured.");
        }

        StringBuilder historyNote = new StringBuilder();
        int historyCeiling = historyCeiling(steps, current, history, historyNote);
        List<Step> eligible = new ArrayList<>();

        for(Step step : steps)
        {
            if(!context.overloaded(step) && step.index() <= historyCeiling)
            {
                eligible.add(step);
            }
        }

        String limit = historyNote.isEmpty() ? "" : "  History: " + historyNote + ".";

        if(eligible.isEmpty())
        {
            return new Pick("Combined", steps.get(0).index(), steps.get(0).label() + ".  Every setting the " +
                "history allows overloads, so this is the lowest gain.  A filter, an attenuator or a separate " +
                "tuner for the strongest signal will help more than a gain setting." + limit);
        }

        Step ceiling = eligible.get(eligible.size() - 1);
        int floor = noiseFloorIndex(context);
        String floorLabel = null;

        for(Step step : steps)
        {
            if(step.index() == floor)
            {
                floorLabel = step.label();
            }
        }

        int target;
        StringBuilder sb = new StringBuilder();

        if(control != null && control.chose())
        {
            target = floor >= 0 ? Math.max(control.step(), floor) : control.step();
            sb.append("The optimizer's rule on the control channels alone chose ").append(control.message());

            if(floor > control.step())
            {
                sb.append("  Raised to the noise floor setting ").append(floorLabel).append('.');
            }
        }
        else if(floor >= 0)
        {
            target = floor;
            sb.append(control == null ? "No control channel on this tuner for the optimizer's rule" :
                "The optimizer's rule on the control channels alone made no choice (" + control.message() + ")")
                .append(", so this is the noise floor setting ").append(floorLabel).append('.');
        }
        else
        {
            target = ceiling.index();
            sb.append(control == null ? "No control channel on this tuner for the optimizer's rule" :
                "The optimizer's rule on the control channels alone made no choice (" + control.message() + ")")
                .append(", and the noise floor did not rise 3 dB at any setting, so this is the highest setting " +
                    "allowed.");
        }

        //The highest eligible setting that is not above the target; the lowest eligible one when all are above it
        Step chosen = eligible.get(0);

        for(Step step : eligible)
        {
            if(step.index() <= target)
            {
                chosen = step;
            }
        }

        if(chosen.index() != target)
        {
            sb.append("  Limited to ").append(chosen.label()).append(" by overload or the history.");
        }

        if(floor >= 0 && floor > ceiling.index())
        {
            sb.append("  NO SETTING SATISFIES BOTH: weak channels need at least ").append(floorLabel)
                .append(", but overload or the history stops at ").append(ceiling.label()).append(".  A filter, an " +
                    "attenuator or a separate tuner for the strongest signal is the fix, not a gain setting.");
        }

        return new Pick("Combined", chosen.index(), chosen.label() + ".  " + sb + limit);
    }

    static Score score(Context context, Step step, int floorIndex)
    {
        int below = 0;

        if(floorIndex >= 0)
        {
            for(Step each : context.steps())
            {
                if(each.index() > step.index() && each.index() <= floorIndex)
                {
                    below++;
                }
            }
        }

        return new Score(step.isOverloaded(), !step.isOverloaded() && context.isFrontEndOverload(step),
            decodeShare(context, step), below);
    }

    /**
     * Applies the four rules to the sweep.
     * @param steps of the sweep, lowest gain first
     * @param current index of the tuner's own setting
     * @param history of the tuner at its own setting, from before the sweep
     * @param referenceName the Gain Check's control channel, or null
     * @param survivors channels the optimizer rule measured that stayed active throughout
     * @param controlNames names of the channels that are control channels by their decoder
     * @param frequencies of the counted channels' sources, by channel name
     */
    public static Result compare(List<Step> steps, int current, TunerSignalMonitor.History history,
                                 String referenceName, Set<TunerChannel> survivors, Collection<String> controlNames,
                                 Map<String,Long> frequencies)
    {
        Context context = context(steps, controlNames);
        List<GainSweep.StepResult> ours = new ArrayList<>();
        List<GainOptimizer.StepMeasurement> measurements = new ArrayList<>();
        Map<Integer,String> labels = new HashMap<>();

        for(Step step : steps)
        {
            ours.add(step.ours());
            labels.put(step.index(), step.label());

            if(step.optimizer() != null)
            {
                measurements.add(step.optimizer());
            }
        }

        Map<String,Long> controlFrequencies = new LinkedHashMap<>();

        for(String name : context.counted())
        {
            if(frequencies != null && frequencies.get(name) != null)
            {
                controlFrequencies.put(name, frequencies.get(name));
            }
        }

        List<Pick> picks = new ArrayList<>();
        GainSweep.Recommendation recommendation = GainSweep.recommend(ours, current, history, referenceName);
        picks.add(new Pick("Gain Check", recommendation.index(), recommendation.explanation()));
        GainOptimizerRule.Choice choice = measurements.isEmpty() ? new GainOptimizerRule.Choice(-1, Double.NaN,
            Double.NaN, Double.NaN, "No channels were active on this tuner.") :
            GainOptimizerRule.choose(measurements, survivors, labels::get);
        picks.add(new Pick("Optimizer rule", choice.step(), choice.message()));
        picks.add(decodePick(context));
        picks.add(combinedPick(context, current, history, controlChoice(context, survivors,
            controlFrequencies.values())));
        return new Result(List.copyOf(steps), current, picks, context.counted(), noiseFloorIndex(context),
            context.jumpIndex(), controlFrequencies);
    }

    /**
     * The comparison as text, for the log: the picks with their scores, then one line per setting.
     */
    public static String describe(Result result)
    {
        Context context = result.context();
        StringBuilder sb = new StringBuilder();
        Step own = result.step(result.current());
        sb.append("\n  Your setting: ").append(own != null ? own.label() : "unknown");

        if(own != null)
        {
            sb.append(" - ").append(score(context, own, result.floorIndex()).describe());
        }

        Step floor = result.step(result.floorIndex());
        sb.append("\n  Noise floor setting: ").append(floor != null ? floor.label() : "none (the noise floor did not " +
            "rise 3 dB at any setting without overload)");
        Step jump = result.step(result.jumpIndex());
        sb.append("\n  Front end overload (noise floor jump) from: ").append(jump != null ? jump.label() : "none");
        sb.append("\n  Channels counted for decoding: ");

        if(result.countedChannels().isEmpty())
        {
            sb.append("none");
        }
        else
        {
            boolean first = true;

            for(String name : result.countedChannels())
            {
                Long frequency = result.controlFrequencies().get(name);
                sb.append(first ? "" : ", ").append(name);

                if(frequency != null)
                {
                    sb.append(String.format(" (%.4f MHz)", frequency / 1E6));
                }

                first = false;
            }
        }

        for(Pick pick : result.picks())
        {
            Step step = result.step(pick.index());
            sb.append("\n  ").append(pick.name()).append(": ").append(step != null ? step.label() : "no pick");

            if(step != null)
            {
                sb.append(" - ").append(score(context, step, result.floorIndex()).describe());
            }

            sb.append("\n      ").append(pick.explanation());
        }

        for(Step step : result.steps())
        {
            sb.append("\n  ").append(describe(result, step));
        }

        return sb.toString();
    }

    static String describe(Result result, Step step)
    {
        Context context = result.context();
        GainSweep.StepResult ours = step.ours();
        StringBuilder sb = new StringBuilder();
        sb.append(step.label()).append(": noise ").append(GainSweep.isMeasured(ours) ?
            String.format("%.1f dBFS", ours.noiseFloorDb()) : "not measured");
        sb.append(String.format(", signals +%.1f dB", ours.signalDb()));

        if(!Double.isNaN(ours.referenceSnrDb()))
        {
            sb.append(String.format(", control channel %.1f dB", ours.referenceSnrDb()));
        }

        if(step.optimizer() != null)
        {
            double worst = Double.POSITIVE_INFINITY;

            for(double ratio : step.optimizer().ratios().values())
            {
                worst = Double.isFinite(ratio) ? Math.min(worst, ratio) : Double.NaN;

                if(Double.isNaN(worst))
                {
                    break;
                }
            }

            sb.append(Double.isFinite(worst) ? String.format(", worst (S+N)/N %.1f dB", worst) : ", (S+N)/N --");

            if(step.optimizer().overloaded())
            {
                sb.append(" (optimizer: overload)");
            }

            //Every channel's ratio, a * on the control channels (gaintest-2)
            List<TunerChannel> channels = new ArrayList<>(step.optimizer().ratios().keySet());
            channels.sort(java.util.Comparator.comparingLong(TunerChannel::getFrequency));
            sb.append(", ratios [");
            boolean first = true;

            for(TunerChannel channel : channels)
            {
                double ratio = step.optimizer().ratios().get(channel);
                sb.append(first ? "" : " ").append(String.format("%.4f", channel.getFrequency() / 1E6))
                    .append(result.controlFrequencies().containsValue(channel.getFrequency()) ? "*" : "")
                    .append('=').append(Double.isFinite(ratio) ? String.format("%.1f", ratio) : "--");
                first = false;
            }

            sb.append(']');
        }

        if(step.window() != null)
        {
            sb.append(String.format(", peak %.1f dBFS, full scale %.3f%%", step.window().peakDbfs(),
                step.window().clippedPercent()));

            if(step.window().overloadEvents() > 0)
            {
                sb.append(", ").append(step.window().overloadEvents()).append(" tuner overload events");
            }
        }

        for(String name : result.countedChannels())
        {
            Double rate = step.messageRates().get(name);
            sb.append(String.format(", %s %.1f msg/s", name, rate != null ? rate : 0.0));
        }

        double share = decodeShare(context, step);

        if(!Double.isNaN(share))
        {
            sb.append(String.format(", decoding %.0f%%", 100.0 * share));
        }

        if(step.isOverloaded())
        {
            sb.append(", OVERLOAD");
        }
        else if(context.isFrontEndOverload(step))
        {
            sb.append(", OVERLOAD (noise floor jump)");
        }

        return sb.toString();
    }

    private static <T> T onUi(java.util.concurrent.Callable<T> callable) throws Exception
    {
        if(javafx.application.Platform.isFxApplicationThread())
        {
            return callable.call();
        }

        java.util.concurrent.CompletableFuture<T> future = new java.util.concurrent.CompletableFuture<>();
        javafx.application.Platform.runLater(() -> {
            try
            {
                future.complete(callable.call());
            }
            catch(Throwable t)
            {
                future.completeExceptionally(t);
            }
        });

        try
        {
            return future.get(10, java.util.concurrent.TimeUnit.SECONDS);
        }
        catch(java.util.concurrent.ExecutionException e)
        {
            throw e.getCause() instanceof Exception exception ? exception : e;
        }
    }

    private static void runOnUi(Runnable runnable) throws Exception
    {
        onUi(() -> {
            runnable.run();
            return null;
        });
    }
}
