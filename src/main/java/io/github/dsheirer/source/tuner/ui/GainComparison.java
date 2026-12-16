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
    //A setting decodes fully when every such channel is within this share of its own best rate
    static final double FULL_DECODE_SHARE = 0.97;

    /**
     * A channel on the tuner whose decoded messages are counted.
     */
    public interface MessageSource
    {
        String name();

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
     * @param overloaded true when the tuner overloaded there
     * @param decodeShare lowest share of a counted channel's best message rate there, or NaN with nothing counted
     * @param stepsBelowFloor how many settings it is below the noise floor setting (0 when not below, or unknown)
     */
    public record Score(boolean overloaded, double decodeShare, int stepsBelowFloor)
    {
        public boolean decodesFully()
        {
            return Double.isNaN(decodeShare) || decodeShare >= FULL_DECODE_SHARE;
        }

        public String describe()
        {
            StringBuilder sb = new StringBuilder();
            sb.append(overloaded ? "OVERLOAD" : "no overload");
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
                         int floorIndex, String note)
    {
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
            return step != null ? GainComparison.score(steps, step, floorIndex) : null;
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
     * Names of the channels that decode continuously: at least MINIMUM_MESSAGE_RATE messages a second at their best
     * setting.
     */
    static List<String> countedChannels(List<Step> steps)
    {
        Map<String,Double> best = bestRates(steps);
        List<String> counted = new ArrayList<>();

        for(Map.Entry<String,Double> entry : best.entrySet())
        {
            if(entry.getValue() >= MINIMUM_MESSAGE_RATE)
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
     * Lowest share, over the counted channels, of the channel's best message rate at this setting.
     * @return share from 0 to 1, or NaN when no channel is counted
     */
    static double decodeShare(List<Step> steps, Step step)
    {
        Map<String,Double> best = bestRates(steps);
        double share = Double.NaN;

        for(String name : countedChannels(steps))
        {
            Double rate = step.messageRates().get(name);
            double each = rate != null ? rate / best.get(name) : 0.0;
            share = Double.isNaN(share) ? each : Math.min(share, each);
        }

        return share;
    }

    static boolean decodesFully(List<Step> steps, Step step)
    {
        double share = decodeShare(steps, step);
        return Double.isNaN(share) || share >= FULL_DECODE_SHARE;
    }

    /**
     * Index of the Gain Check's noise floor setting among the settings without overload: the lowest one, from the
     * setting with the lowest noise floor up, where the noise floor has risen NOISE_RISE_DB above the tuner's own
     * noise at its lowest measured settings (GainSweep.recommend, rule 3).
     * @return index of the setting, or -1 when the noise floor rose that far at none of them
     */
    static int noiseFloorIndex(List<Step> steps)
    {
        List<GainSweep.StepResult> measured = new ArrayList<>();

        for(Step step : steps)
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

        for(Step step : steps)
        {
            if(!step.isOverloaded() && GainSweep.isMeasured(step.ours()) && step.index() >= risingFrom &&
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
     * The highest setting that decodes fully without overload.
     */
    static Pick decodePick(List<Step> steps)
    {
        List<String> counted = countedChannels(steps);

        if(counted.isEmpty())
        {
            return new Pick("Decoding", -1, "No channel on this tuner decoded messages continuously (at least " +
                (int)MINIMUM_MESSAGE_RATE + " a second), so there is nothing to judge decoding by.");
        }

        Step chosen = null;

        for(Step step : steps)
        {
            if(!step.isOverloaded() && decodesFully(steps, step))
            {
                chosen = step;
            }
        }

        if(chosen == null)
        {
            return new Pick("Decoding", -1, "No setting decoded " + String.join(", ", counted) + " fully without " +
                "overload.");
        }

        return new Pick("Decoding", chosen.index(), chosen.label() + ".  The highest setting where " +
            String.join(", ", counted) + " decoded at " + (int)(100 * FULL_DECODE_SHARE) + "% or more of the best " +
            "rate and the tuner did not overload.");
    }

    /**
     * The combination: the optimizer rule's choice (the noise floor setting when it made none), not below the noise
     * floor setting, and not above what overload, decoding and the tuner's history allow.
     */
    static Pick combinedPick(List<Step> steps, int current, TunerSignalMonitor.History history,
                             GainOptimizerRule.Choice optimizer)
    {
        if(steps.isEmpty())
        {
            return new Pick("Combined", -1, "No settings were measured.");
        }

        StringBuilder historyNote = new StringBuilder();
        int historyCeiling = historyCeiling(steps, current, history, historyNote);
        List<Step> eligible = new ArrayList<>();

        for(Step step : steps)
        {
            if(!step.isOverloaded() && decodesFully(steps, step) && step.index() <= historyCeiling)
            {
                eligible.add(step);
            }
        }

        String limit = historyNote.isEmpty() ? "" : "  History: " + historyNote + ".";

        if(eligible.isEmpty())
        {
            return new Pick("Combined", steps.get(0).index(), steps.get(0).label() + ".  No setting is free of " +
                "overload, decodes fully and is within what the tuner's history allows, so this is the lowest gain.  " +
                "A filter or a separate tuner for the strongest signal will help more than a gain setting." + limit);
        }

        int ceiling = eligible.get(eligible.size() - 1).index();
        int floor = noiseFloorIndex(steps);
        boolean floorKnown = floor >= 0;

        if(!floorKnown)
        {
            //The noise floor never rose: the tuner's own noise still dominates, so as high as allowed
            floor = ceiling;
        }

        int base = optimizer != null && optimizer.chose() ? optimizer.step() : floor;
        int target = Math.max(floor, Math.min(base, ceiling));

        if(floor > ceiling)
        {
            target = ceiling;
        }

        //The eligible setting nearest the target; of two equally near, the lower
        Step chosen = eligible.get(0);

        for(Step step : eligible)
        {
            if(Math.abs(step.index() - target) < Math.abs(chosen.index() - target))
            {
                chosen = step;
            }
        }

        StringBuilder sb = new StringBuilder(chosen.label()).append(".  ");
        Step floorStep = null;

        for(Step step : steps)
        {
            if(step.index() == floor)
            {
                floorStep = step;
            }
        }

        String floorLabel = floorStep != null ? floorStep.label() : String.valueOf(floor);
        sb.append(optimizer != null && optimizer.chose() ? "Starts from the optimizer rule's choice" :
            "The optimizer rule made no choice, so this starts from the noise floor setting");
        sb.append(floorKnown ? "; noise floor setting " + floorLabel :
            "; the noise floor did not rise 3 dB at any setting, so as high as allowed");
        sb.append("; highest setting without overload, with full decoding and within the history: ")
            .append(eligible.get(eligible.size() - 1).label()).append(".");

        if(floorKnown && floor > ceiling)
        {
            sb.append("  NO SETTING SATISFIES BOTH: weak channels need at least ").append(floorLabel)
                .append(", but overload, decoding or the history stops at ")
                .append(eligible.get(eligible.size() - 1).label()).append(".  A filter or a separate tuner for the " +
                    "strongest signal is the fix, not a gain setting.");
        }

        return new Pick("Combined", chosen.index(), sb + limit);
    }

    static Score score(List<Step> steps, Step step, int floorIndex)
    {
        int below = 0;

        if(floorIndex >= 0)
        {
            for(Step each : steps)
            {
                if(each.index() > step.index() && each.index() <= floorIndex)
                {
                    below++;
                }
            }
        }

        return new Score(step.isOverloaded(), decodeShare(steps, step), below);
    }

    /**
     * Applies the four rules to the sweep.
     * @param steps of the sweep, lowest gain first
     * @param current index of the tuner's own setting
     * @param history of the tuner at its own setting, from before the sweep
     * @param referenceName the Gain Check's control channel, or null
     * @param survivors channels the optimizer rule measured that stayed active throughout
     */
    public static Result compare(List<Step> steps, int current, TunerSignalMonitor.History history,
                                 String referenceName, Set<TunerChannel> survivors)
    {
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

        List<Pick> picks = new ArrayList<>();
        GainSweep.Recommendation recommendation = GainSweep.recommend(ours, current, history, referenceName);
        picks.add(new Pick("Gain Check", recommendation.index(), recommendation.explanation()));
        GainOptimizerRule.Choice choice = measurements.isEmpty() ? new GainOptimizerRule.Choice(-1, Double.NaN,
            Double.NaN, Double.NaN, "No channels were active on this tuner.") :
            GainOptimizerRule.choose(measurements, survivors, labels::get);
        picks.add(new Pick("Optimizer rule", choice.step(), choice.message()));
        picks.add(decodePick(steps));
        picks.add(combinedPick(steps, current, history, choice));
        return new Result(List.copyOf(steps), current, picks, countedChannels(steps), noiseFloorIndex(steps), "");
    }

    /**
     * The comparison as text, for the log: the picks with their scores, then one line per setting.
     */
    public static String describe(Result result)
    {
        StringBuilder sb = new StringBuilder();
        Step own = result.step(result.current());
        sb.append("\n  Your setting: ").append(own != null ? own.label() : "unknown");

        if(own != null)
        {
            sb.append(" - ").append(score(result.steps(), own, result.floorIndex()).describe());
        }

        Step floor = result.step(result.floorIndex());
        sb.append("\n  Noise floor setting: ").append(floor != null ? floor.label() : "none (the noise floor did not " +
            "rise 3 dB at any setting without overload)");
        sb.append("\n  Channels counted for decoding: ").append(result.countedChannels().isEmpty() ? "none" :
            String.join(", ", result.countedChannels()));

        for(Pick pick : result.picks())
        {
            Step step = result.step(pick.index());
            sb.append("\n  ").append(pick.name()).append(": ").append(step != null ? step.label() : "no pick");

            if(step != null)
            {
                sb.append(" - ").append(score(result.steps(), step, result.floorIndex()).describe());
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

        double share = decodeShare(result.steps(), step);

        if(!Double.isNaN(share))
        {
            sb.append(String.format(", decoding %.0f%%", 100.0 * share));
        }

        if(step.isOverloaded())
        {
            sb.append(", OVERLOAD");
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
