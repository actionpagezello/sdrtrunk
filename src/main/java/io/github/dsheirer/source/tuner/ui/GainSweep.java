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
import io.github.dsheirer.source.tuner.TunerNoiseFloorEstimator;
import io.github.dsheirer.source.tuner.TunerSignalMonitor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AP-fork (ap-12): gain check.  Steps a tuner through its gain settings, measures each one and recommends one.
 *
 * Each setting is measured over about two seconds after a short settling time:
 * - noise floor: the median power of the tuner's usable bandwidth in 25 kHz bins (most bins hold no signal)
 * - strongest signals: the mean power of the strongest 1% of bins (at least 3), as dB above the noise floor
 * - samples at full scale and the peak sample level, from the tuner's signal monitor
 *
 * Recommendation (see recommend()): settings that overloaded are out; the tuner's history at its own setting limits
 * how high it can go (ap-12, after ap-11 sent a Somerville RTL from 32.8 to 42.1 dB, where it then overloaded most of
 * the time); then, with a control channel on the tuner, the lowest setting where its signal-to-noise ratio is within
 * 1 dB of the best (ap-13), and without one the setting where the noise floor has risen 3 dB above the tuner's own
 * noise.  ap-16: the control channel rule never goes below the noise floor setting, so the weaker channels on the
 * tuner keep their gain, and overload reported only by the tuner lowers the gain by two settings at most.
 *
 * 1.1.0-ap-5: decoding decides where it can be measured.  The check counts the valid messages that the tuner's
 * channels decode at each setting, and when a channel decodes continuously (a control channel) the recommendation
 * stays where every such channel decodes fully.  A sudden rise of the noise floor from one setting to the next is
 * taken as overload even when no sample reaches full scale.  Both came out of the gain comparison test of
 * 2026-12-16/17 (30 sweeps on Summit 800, Cambridge, Paxton, Monson and Somerville): the signal-to-noise ratio of a
 * control channel read near 0 dB on channels that decoded perfectly, three tuners sat at settings that lost control
 * channel messages, and on three tuners decoding collapsed at a noise floor jump with nothing at full scale.  Tuners
 * with no channel that decodes continuously - conventional channels only - follow the rules above as before.
 */
public class GainSweep
{
    private static final Logger LOG = LoggerFactory.getLogger(GainSweep.class);
    static final long SETTLE_MS = 1500;
    static final int ESTIMATES_PER_STEP = 2;
    static final long STEP_TIMEOUT_MS = 8000;
    //Strongest signals within this of the best count as equally good
    static final double SIGNAL_TOLERANCE_DB = 1.0;
    //A setting whose strongest signals are less than this above the noise had nothing to measure
    static final double MINIMUM_SIGNAL_DB = 3.0;
    /**
     * ap-16: when the tuner itself reported overload at its setting but no samples reached full scale, the
     * recommendation goes down at most this many settings.  ap-15 sent a Daly RSP1B from LNA 0 to LNA 9 on 10 such
     * reports, and every weak channel on it went silent.
     */
    static final int EVENTS_ONLY_MAX_STEPS_DOWN = 2;

    //1.1.0-ap-5 decoding
    /**
     * How long a setting is measured when decoding is counted.  The two noise floor estimates take about two seconds;
     * a message count needs longer to be steady (a control channel sends 25 to 40 messages a second).
     */
    static final long DECODE_MEASURE_MS = 8000;
    /**
     * How long the tuner's channels are counted at its own setting before the check, to find the ones that decode
     * continuously
     */
    static final long DECODE_PRECOUNT_MS = 4000;
    //A channel that decodes at least this many messages a second at its best setting is on the air continuously
    static final double MINIMUM_MESSAGE_RATE = 5.0;
    //The decoding window: settings where every counted channel decodes at least this share of the best setting's.
    //An 8 second count of a channel that decodes steadily varies by a few percent.
    static final double DECODE_WINDOW_SHARE = 0.92;
    //A channel that is not a control channel by its decoder is counted when its median message rate over the
    //settings without overload is at least this share of its best rate (see countedChannels)
    static final double STEADY_SHARE = 0.6;
    //Decoding this much better above the highest setting allowed is worth telling the user
    static final double DECODE_BETTER_SHARE = 0.08;
    //Front end overload: the noise floor rises this much in one setting ...
    static final double NOISE_JUMP_DB = 7.0;
    //... and this much more than the gain did (or than the signals did, for settings without dB values) ...
    static final double NOISE_JUMP_EXCESS_DB = 5.0;
    //... and stays within this of the new level at the settings measured next
    static final double NOISE_JUMP_FALLBACK_DB = 3.0;
    static final int NOISE_JUMP_CONFIRM_STEPS = 2;

    private final GainSteps mSteps;
    private final TunerNoiseFloorEstimator mEstimator;
    private final TunerSignalMonitor mMonitor;
    private final AtomicBoolean mCancelled = new AtomicBoolean();

    /**
     * Result of one gain setting
     * @param index of the setting
     * @param label of the setting
     * @param noiseFloorDb median bin power, dBFS per 25 kHz bin, or NaN when not measured
     * @param signalDb strongest signals above the noise floor, dB, or NaN when not measured
     * @param peakDbfs highest sample level, dBFS, or NaN
     * @param clippedPercent samples at full scale, percent
     * @param overloadEvents overloads reported by the tuner
     * @param signalSpreadDb how much the strongest signals differed between the setting's measurements, dB (NaN with
     * one measurement): a few dB for a steady signal such as a control channel, much more when transmissions come
     * and go
     * @param referenceSnrDb ap-13: signal-to-noise ratio of the tuner's control channel at this setting, dB, or NaN
     * when the tuner has no control channel on the air continuously
     * @param messageRates 1.1.0-ap-5: valid messages a second that each counted channel decoded at this setting, by
     * channel name; empty when decoding wasn't counted
     * @param gainDb 1.1.0-ap-15: the setting's gain in dB relative to the tuner's other settings, from the maker's
     * table (GainSteps.gainDb: RSP LNA states), or NaN when the label carries the dB value or there is none
     */
    public record StepResult(int index, String label, double noiseFloorDb, double signalDb, double peakDbfs,
                             double clippedPercent, int overloadEvents, double signalSpreadDb, double referenceSnrDb,
                             Map<String,Double> messageRates, double gainDb)
    {
        /**
         * Constructs a result without a gain figure from the maker's table
         */
        public StepResult(int index, String label, double noiseFloorDb, double signalDb, double peakDbfs,
                          double clippedPercent, int overloadEvents, double signalSpreadDb, double referenceSnrDb,
                          Map<String,Double> messageRates)
        {
            this(index, label, noiseFloorDb, signalDb, peakDbfs, clippedPercent, overloadEvents, signalSpreadDb,
                referenceSnrDb, messageRates, Double.NaN);
        }

        /**
         * Constructs a result without message counts
         */
        public StepResult(int index, String label, double noiseFloorDb, double signalDb, double peakDbfs,
                          double clippedPercent, int overloadEvents, double signalSpreadDb, double referenceSnrDb)
        {
            this(index, label, noiseFloorDb, signalDb, peakDbfs, clippedPercent, overloadEvents, signalSpreadDb,
                referenceSnrDb, Map.of());
        }

        /**
         * Constructs a result without a control channel measurement
         */
        public StepResult(int index, String label, double noiseFloorDb, double signalDb, double peakDbfs,
                          double clippedPercent, int overloadEvents, double signalSpreadDb)
        {
            this(index, label, noiseFloorDb, signalDb, peakDbfs, clippedPercent, overloadEvents, signalSpreadDb,
                Double.NaN);
        }

        /**
         * Constructs a result without a measure of how steady the signals were
         */
        public StepResult(int index, String label, double noiseFloorDb, double signalDb, double peakDbfs,
                          double clippedPercent, int overloadEvents)
        {
            this(index, label, noiseFloorDb, signalDb, peakDbfs, clippedPercent, overloadEvents, Double.NaN,
                Double.NaN);
        }

        public boolean isOverloaded()
        {
            //ap-22: a peak above 0 dBFS is the converter clipping, whatever the share of samples at full scale
            return TunerSignalMonitor.isReportable(clippedPercent) || overloadEvents > 0 ||
                TunerSignalMonitor.isConverterClipping(peakDbfs);
        }
    }

    /**
     * Recommendation
     * @param index of the recommended setting, or -1 for none
     * @param explanation for the user
     */
    public record Recommendation(int index, String explanation) {}

    /**
     * Listener for progress, called on the sweep thread
     */
    public interface Listener
    {
        void stepStarted(int step, int of, String label);

        void stepMeasured(StepResult result);

        /**
         * ap-13: the control channel the check measures against, or null for none (the noise floor decides)
         */
        default void referenceChosen(GainCheckReference.Candidate reference)
        {
        }

        /**
         * 1.1.0-ap-6: a channel that was counted because it was decoding before the check has gone silent and is
         * no longer counted (it was a call, not a control channel)
         * @param name of the channel
         * @param label of the setting where it was dropped
         */
        default void countingStopped(String name, String label)
        {
        }
    }

    //ap-13: control channel selection, at the tuner's own setting before the check starts
    static final int REFERENCE_ESTIMATES = 4;
    static final long REFERENCE_TIMEOUT_MS = 8000;
    //A control channel is on the air the whole time: at least this far above the noise in every measurement ...
    static final double REFERENCE_MINIMUM_SNR_DB = 10.0;
    //... and steady to within this
    static final double REFERENCE_MAXIMUM_SPREAD_DB = 3.0;

    private final List<GainCheckReference.Candidate> mCandidates;
    private GainCheckReference.Candidate mReference;
    //Control channels that can't be measured because they are at the tuner's center frequency
    private final List<GainCheckReference.Candidate> mCandidatesAtCenter = new ArrayList<>();
    //How long the control channels are held on their frequency after the original setting is back, so that they are
    //decoding again before they are allowed to rotate.  A channel asks to rotate within 2 seconds of losing its signal.
    static final long ROTATION_HOLD_RELEASE_MS = 5000;
    private long mRotationHoldReleaseMs = ROTATION_HOLD_RELEASE_MS;
    private java.util.function.Consumer<Boolean> mRotationHold;

    /**
     * 1.1.0-ap-5: a channel on the tuner whose decoded messages are counted
     */
    public interface MessageSource
    {
        String name();

        void addListener(io.github.dsheirer.sample.Listener<IMessage> listener);

        void removeListener(io.github.dsheirer.sample.Listener<IMessage> listener);
    }

    /**
     * 1.1.0-ap-5: counts the valid messages of a channel.  Sync loss, dropped sample, stuff bit and empty timeslot
     * messages are the decoder's own bookkeeping (they report valid) and are not counted.
     */
    static class MessageCounter implements io.github.dsheirer.sample.Listener<IMessage>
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

    private final List<MessageSource> mSources;
    //Counters of the channels that are counted during the check; empty when decoding isn't counted
    private final Map<String,MessageCounter> mCounters = new LinkedHashMap<>();
    //1.1.0-ap-6: counted channels that are not control channels by their decoder, with how many settings in a row
    //each has decoded nothing, and the ones that have decoded at a setting of this check
    private final Map<String,Integer> mSilentSteps = new LinkedHashMap<>();
    private final java.util.Set<String> mDecodedInCheck = new java.util.HashSet<>();
    //A channel that decodes fewer messages a second than this at a setting is silent there
    static final double SILENT_MESSAGE_RATE = 0.5;
    //Settings in a row without decoding after which a channel counted for its activity is dropped
    static final int SILENT_STEPS_TO_DROP = 2;
    private long mMeasureMs = DECODE_MEASURE_MS;
    private long mPrecountMs = DECODE_PRECOUNT_MS;

    public GainSweep(GainSteps steps, TunerNoiseFloorEstimator estimator, TunerSignalMonitor monitor)
    {
        this(steps, estimator, monitor, List.of());
    }

    /**
     * Constructs an instance
     * @param candidates ap-13: possible control channels on the tuner (GainCheckReference.find())
     */
    public GainSweep(GainSteps steps, TunerNoiseFloorEstimator estimator, TunerSignalMonitor monitor,
                     List<GainCheckReference.Candidate> candidates)
    {
        this(steps, estimator, monitor, candidates, List.of());
    }

    /**
     * Constructs an instance
     * @param candidates ap-13: possible control channels on the tuner (GainCheckReference.find())
     * @param sources 1.1.0-ap-5: the standard channels on the tuner, for counting what they decode
     */
    public GainSweep(GainSteps steps, TunerNoiseFloorEstimator estimator, TunerSignalMonitor monitor,
                     List<GainCheckReference.Candidate> candidates, List<MessageSource> sources)
    {
        mSteps = steps;
        mEstimator = estimator;
        mMonitor = monitor;
        mCandidates = candidates;
        mSources = sources;
    }

    /**
     * 1.1.0-ap-5: sets how long the channels are counted before the check and at each setting, for tests
     */
    void setDecodeTimes(long precountMs, long measureMs)
    {
        mPrecountMs = precountMs;
        mMeasureMs = measureMs;
    }

    /**
     * 1.1.0-ap-5: indicates if the check counts decoded messages, which makes each setting take longer.  Known once
     * the check has looked for the control channel (Listener.referenceChosen).
     */
    public boolean isCountingMessages()
    {
        return !mCounters.isEmpty();
    }

    /**
     * 1.1.0-ap-5: names of the channels whose messages are counted
     */
    public List<String> getCountedNames()
    {
        return new ArrayList<>(mCounters.keySet());
    }

    /**
     * 1.1.0-ap-5: seconds that one setting takes
     */
    public double getSecondsPerStep()
    {
        return (SETTLE_MS + (isCountingMessages() ? mMeasureMs : 2000)) / 1000.0;
    }

    /**
     * 1.1.0-ap-5: counts every channel for a few seconds at the tuner's own setting and keeps the ones worth counting
     * during the check: the control channels by their decoder, and any channel that decodes MINIMUM_MESSAGE_RATE
     * messages a second (a P25 Phase 2, DMR or NXDN control channel, which the decoder type can't tell from a
     * conventional channel).  With none, nothing is counted and each setting takes as long as it always did.
     * @param started time the counters were attached
     */
    private void chooseCounted(Map<MessageSource,MessageCounter> counters, long started) throws InterruptedException
    {
        if(counters.isEmpty())
        {
            return;
        }

        while(System.currentTimeMillis() - started < mPrecountMs && !mCancelled.get())
        {
            mEstimator.getBandPowers();
            Thread.sleep(100);
        }

        double seconds = Math.max(0.001, (System.currentTimeMillis() - started) / 1000.0);

        for(Map.Entry<MessageSource,MessageCounter> entry : counters.entrySet())
        {
            String name = entry.getKey().name();
            boolean control = false;

            for(GainCheckReference.Candidate candidate : mCandidates)
            {
                control |= candidate.name().equals(name);
            }

            if((control || entry.getValue().count() / seconds >= MINIMUM_MESSAGE_RATE) && !mCounters.containsKey(name))
            {
                mCounters.put(name, entry.getValue());

                if(!control)
                {
                    mSilentSteps.put(name, 0);
                }
            }
        }
    }

    /**
     * 1.1.0-ap-6: stops counting a channel that turned out to be a call.  A channel that isn't a control channel by
     * its decoder is counted because it decoded before the check, which a conventional P25, DMR or NXDN channel in
     * the middle of a call does as well (Somerville RTL 00000002, 2026-12-20: Malden Police was in a call, and the
     * check took 4.5 minutes instead of 1.5).  A control channel never stops; a call does.  Such a channel is dropped
     * when it decodes nothing at SILENT_STEPS_TO_DROP settings in a row, provided it has decoded at a setting of this
     * check before, or both settings are at or above the tuner's own setting - where it decoded before the check.
     * The settings below the tuner's own don't count until it has decoded, because a weak control channel decodes
     * nothing at the lowest gains.  Once no channel is left, the settings are measured as quickly as without counting.
     *
     * @param result of the setting just measured
     * @param original index of the tuner's own setting
     */
    private void dropSilentChannels(StepResult result, int original, Listener listener)
    {
        for(String name : new ArrayList<>(mSilentSteps.keySet()))
        {
            Double rate = result.messageRates().get(name);

            if(rate == null)
            {
                continue;
            }

            if(rate >= SILENT_MESSAGE_RATE)
            {
                mDecodedInCheck.add(name);
                mSilentSteps.put(name, 0);
                continue;
            }

            int silent = mSilentSteps.get(name) + 1;

            //Silence below the tuner's own setting says nothing until the channel has decoded in this check
            if(!mDecodedInCheck.contains(name) && result.index() < original)
            {
                silent = 0;
            }

            mSilentSteps.put(name, silent);

            if(silent >= SILENT_STEPS_TO_DROP)
            {
                mSilentSteps.remove(name);
                mCounters.remove(name);
                listener.countingStopped(name, result.label());
            }
        }
    }

    /**
     * ap-13: the control channel measured against, or null
     */
    public GainCheckReference.Candidate getReference()
    {
        return mReference;
    }

    /**
     * Control channels on the tuner that couldn't be measured because they are at the tuner's center frequency
     */
    public List<GainCheckReference.Candidate> getCandidatesAtCenter()
    {
        return List.copyOf(mCandidatesAtCenter);
    }

    /**
     * Sets what holds the tuner's multi-frequency channels on their current frequency (true) and lets them rotate
     * again (false).  The check holds them while it changes the gain: at the low settings a control channel stops
     * decoding, and without the hold it hunts through its other frequencies - Chicago 2026-12-29, 68 to 107 seconds
     * to get back after each check, and the channels were counted on the wrong frequency meanwhile.
     */
    public void setRotationHold(java.util.function.Consumer<Boolean> rotationHold)
    {
        mRotationHold = rotationHold;
    }

    /**
     * Sets how long the hold stays on after the original setting is back, for tests
     */
    void setRotationHoldReleaseMs(long rotationHoldReleaseMs)
    {
        mRotationHoldReleaseMs = rotationHoldReleaseMs;
    }

    /**
     * What the check measures on, for the log: the control channel, or why there is none.
     * @param reference control channel chosen, or null
     * @param atCenter control channels that couldn't be measured at the tuner's center frequency
     */
    public static String referenceNote(GainCheckReference.Candidate reference,
                                       List<GainCheckReference.Candidate> atCenter)
    {
        if(reference != null)
        {
            return "measuring on control channel " + reference.name() + " (" + reference.frequency() + " Hz)";
        }

        if(atCenter != null && !atCenter.isEmpty())
        {
            List<String> names = new ArrayList<>();

            for(GainCheckReference.Candidate candidate : atCenter)
            {
                names.add(candidate.name() + " (" + candidate.frequency() + " Hz)");
            }

            return "the signal level of control channel " + String.join(", ", names) + " can't be measured - it " +
                "is next to the tuner's center frequency, which the level measurement leaves out - using the " +
                "noise floor";
        }

        return "no control channel on the air on this tuner - using the noise floor";
    }

    /**
     * ap-13: picks the control channel to measure against: of the candidates, the one that was at least 10 dB above
     * the noise in every one of 4 measurements and steady to within 3 dB, the strongest if there are several.  A
     * conventional P25 or DMR channel, or a control channel too weak or fading, isn't picked.
     */
    private GainCheckReference.Candidate chooseReference() throws InterruptedException
    {
        mCandidatesAtCenter.clear();

        if(mCandidates.isEmpty())
        {
            return null;
        }

        List<List<Double>> readings = new ArrayList<>();

        for(int x = 0; x < mCandidates.size(); x++)
        {
            readings.add(new ArrayList<>());
        }

        long start = System.currentTimeMillis();
        long lastTimestamp = 0;
        int measured = 0;

        while(measured < REFERENCE_ESTIMATES && System.currentTimeMillis() - start < REFERENCE_TIMEOUT_MS &&
            !mCancelled.get())
        {
            mEstimator.getBandPowers();
            TunerNoiseFloorEstimator.ChannelSnr first = null;

            for(int x = 0; x < mCandidates.size(); x++)
            {
                GainCheckReference.Candidate candidate = mCandidates.get(x);
                TunerNoiseFloorEstimator.ChannelSnr snr = mEstimator.getChannelSnr(candidate.frequency(),
                    candidate.bandwidth());

                if(snr != null && snr.timestamp() > lastTimestamp)
                {
                    readings.get(x).add(snr.snrDb());
                    first = snr;
                }
            }

            if(first != null)
            {
                lastTimestamp = first.timestamp();
                measured++;
            }

            Thread.sleep(100);
        }

        GainCheckReference.Candidate best = null;
        double bestMinimum = Double.NEGATIVE_INFINITY;

        for(int x = 0; x < mCandidates.size(); x++)
        {
            List<Double> values = readings.get(x);

            if(values.isEmpty() && mEstimator.isAtCenter(mCandidates.get(x).frequency(),
                mCandidates.get(x).bandwidth()))
            {
                mCandidatesAtCenter.add(mCandidates.get(x));
            }

            if(values.size() < REFERENCE_ESTIMATES)
            {
                continue;
            }

            double minimum = values.stream().mapToDouble(Double::doubleValue).min().orElse(Double.NaN);
            double maximum = values.stream().mapToDouble(Double::doubleValue).max().orElse(Double.NaN);

            if(minimum >= REFERENCE_MINIMUM_SNR_DB && maximum - minimum <= REFERENCE_MAXIMUM_SPREAD_DB &&
                minimum > bestMinimum)
            {
                best = mCandidates.get(x);
                bestMinimum = minimum;
            }
        }

        return best;
    }

    /**
     * Stops the sweep after the current step
     */
    public void cancel()
    {
        mCancelled.set(true);
    }

    public boolean isCancelled()
    {
        return mCancelled.get();
    }

    /**
     * Runs the sweep on the calling thread (not the JavaFX application thread), then puts the original setting back.
     * @return results, one per measured setting, lowest gain first
     */
    public List<StepResult> run(Listener listener) throws Exception
    {
        int original = onUi(mSteps::current);
        int count = onUi(mSteps::count);
        List<StepResult> results = new ArrayList<>();
        //1.1.0-ap-5: every channel is counted while the control channel is looked for
        Map<MessageSource,MessageCounter> counters = new LinkedHashMap<>();
        long countingStarted = System.currentTimeMillis();

        for(MessageSource source : mSources)
        {
            MessageCounter counter = new MessageCounter();
            counters.put(source, counter);
            source.addListener(counter);
        }

        mCounters.clear();
        mSilentSteps.clear();
        mDecodedInCheck.clear();

        try
        {
            //ap-13: the control channel, measured at the tuner's own setting before anything changes
            mReference = chooseReference();
            chooseCounted(counters, countingStarted);
        }
        catch(InterruptedException | RuntimeException e)
        {
            for(Map.Entry<MessageSource,MessageCounter> entry : counters.entrySet())
            {
                entry.getKey().removeListener(entry.getValue());
            }

            throw e;
        }

        listener.referenceChosen(mReference);
        mMonitor.setIntensive(true);
        java.util.function.Consumer<Boolean> rotationHold = mRotationHold;

        if(rotationHold != null)
        {
            rotationHold.accept(true);
        }

        try
        {
            for(int index = 0; index < count && !mCancelled.get(); index++)
            {
                String label = labelOf(index);
                listener.stepStarted(index + 1, count, label);
                final int step = index;
                //1.1.0-ap-15
                double gainDb = onUi(() -> mSteps.gainDb(step));
                runOnUi(() -> mSteps.apply(step));
                StepResult result = measure(index, label, gainDb);

                if(result != null)
                {
                    results.add(result);
                    listener.stepMeasured(result);
                    dropSilentChannels(result, original, listener);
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

            try
            {
                runOnUi(() -> mSteps.apply(original));

                if(rotationHold != null)
                {
                    //The channels are decoding again at the original setting before they may rotate
                    Thread.sleep(mRotationHoldReleaseMs);
                }
            }
            catch(InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
            finally
            {
                if(rotationHold != null)
                {
                    rotationHold.accept(false);
                }
            }
        }

        return results;
    }

    private String labelOf(int index) throws Exception
    {
        return onUi(() -> mSteps.label(index));
    }

    private StepResult measure(int index, String label, double gainDb) throws InterruptedException
    {
        //Keep the band measurement running and let the gain change and the old measurement pass
        long start = System.currentTimeMillis();

        while(System.currentTimeMillis() - start < SETTLE_MS && !mCancelled.get())
        {
            mEstimator.getBandPowers();
            Thread.sleep(100);
        }

        long measureStart = System.currentTimeMillis();
        mMonitor.startWindow();
        List<double[]> estimates = new ArrayList<>();
        List<Double> referenceSnr = new ArrayList<>();
        long lastTimestamp = measureStart;
        //1.1.0-ap-5: when decoding is counted the setting is held for the whole counting time.  The noise floor and
        //signal measurements are still the first two estimates, so the other rules get what they always got;
        //samples at full scale, the peak and the tuner's overload reports cover the whole time.
        boolean counting = !mCounters.isEmpty();
        Map<String,Long> countsAtStart = new LinkedHashMap<>();

        for(Map.Entry<String,MessageCounter> entry : mCounters.entrySet())
        {
            countsAtStart.put(entry.getKey(), entry.getValue().count());
        }

        while(!mCancelled.get() && (counting ? System.currentTimeMillis() - measureStart < mMeasureMs :
            estimates.size() < ESTIMATES_PER_STEP && System.currentTimeMillis() - measureStart < STEP_TIMEOUT_MS))
        {
            TunerNoiseFloorEstimator.BandPowers powers = mEstimator.getBandPowers();

            if(powers != null && powers.timestamp() > lastTimestamp && estimates.size() < ESTIMATES_PER_STEP)
            {
                estimates.add(powers.binPowersDb());
                lastTimestamp = powers.timestamp();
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
            }

            Thread.sleep(100);
        }

        if(mCancelled.get())
        {
            return null;
        }

        TunerSignalMonitor.Reading reading = mMonitor.getWindowReading();
        double[] band = average(estimates);
        double noise = band != null ? noiseFloor(band) : Double.NaN;
        double signal = band != null ? strongestSignals(band) - noise : Double.NaN;
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;

        for(double[] estimate : estimates)
        {
            double each = strongestSignals(estimate) - noiseFloor(estimate);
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

        Map<String,Double> rates = new LinkedHashMap<>();
        double seconds = Math.max(0.001, (System.currentTimeMillis() - measureStart) / 1000.0);

        for(Map.Entry<String,MessageCounter> entry : mCounters.entrySet())
        {
            rates.put(entry.getKey(), (entry.getValue().count() - countsAtStart.get(entry.getKey())) / seconds);
        }

        return new StepResult(index, label, noise, signal, reading.peakDbfs(), reading.clippedPercent(),
            reading.overloadEvents(), spread, reference, rates, gainDb);
    }

    /**
     * Averages bin powers (in dB) over the estimates, in power.  Null when there are none or their sizes differ.
     */
    static double[] average(List<double[]> estimates)
    {
        if(estimates.isEmpty())
        {
            return null;
        }

        int size = estimates.get(0).length;
        double[] sum = new double[size];

        for(double[] estimate : estimates)
        {
            if(estimate.length != size)
            {
                return null;
            }

            for(int x = 0; x < size; x++)
            {
                sum[x] += Math.pow(10.0, estimate[x] / 10.0);
            }
        }

        for(int x = 0; x < size; x++)
        {
            sum[x] = 10.0 * Math.log10(sum[x] / estimates.size());
        }

        return sum;
    }

    /**
     * Median bin power in dB
     */
    static double noiseFloor(double[] binPowersDb)
    {
        if(binPowersDb.length == 0)
        {
            return Double.NaN;
        }

        double[] sorted = binPowersDb.clone();
        Arrays.sort(sorted);
        int middle = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2.0;
    }

    /**
     * Mean power, in dB, of the strongest 1% of bins (at least 3)
     */
    static double strongestSignals(double[] binPowersDb)
    {
        if(binPowersDb.length == 0)
        {
            return Double.NaN;
        }

        double[] sorted = binPowersDb.clone();
        Arrays.sort(sorted);
        int count = Math.min(sorted.length, Math.max(3, sorted.length / 100));
        double sum = 0;

        for(int x = sorted.length - count; x < sorted.length; x++)
        {
            sum += Math.pow(10.0, sorted[x] / 10.0);
        }

        return 10.0 * Math.log10(sum / count);
    }

    //ap-12 recommendation settings
    //History at the tuner's own setting needed before a higher setting is considered
    static final long HISTORY_MINIMUM_MS = 5 * 60 * 1000;
    /**
     * 1.1.0-ap-13: history shorter than this without overload is said to be thin.  Denmark 2026-12-27, HydraSDR RF
     * One 35933AC7 at Linearity 10: 5 of 15 five minute periods had clipping, so a 5 or 10 minute history at that
     * setting often shows none.  Just under the monitor's 30 minutes, since the history is kept in whole minutes.
     */
    static final long THIN_HISTORY_MS = 25 * 60 * 1000;
    //Headroom kept below full scale when a higher setting is allowed from the history's peak
    static final double HEADROOM_MARGIN_DB = 3.0;
    //Without gain values in dB, one setting higher is allowed only when the history's peak is at or below this
    static final double ONE_STEP_UP_PEAK_DBFS = -6.0;
    //Noise floor rise, above the tuner's own noise at its lowest settings, that marks the useful gain
    static final double NOISE_RISE_DB = 3.0;
    //ap-18: a noise floor at or below this is the estimator's "no estimate" value (-200 dBFS), not a measurement
    static final double INVALID_NOISE_FLOOR_DBFS = -190.0;

    /**
     * 1.1.0-ap-13: overload at the tuner's own setting below this share of samples at full scale over the history,
     * percent, is a trace: the setting is kept unless the check measured that a lower one does as well.  At Denmark
     * on 2026-12-27 the check recommended 8 for a HydraSDR RF One at 10 with 0.016%, which costs every channel 3 to
     * 4 dB.  1.1.0-ap-14: the limits and what they were measured on are in TunerSignalMonitor, whose five minute
     * warning uses them too.
     */
    static final double TRACE_OVERLOAD_PERCENT = TunerSignalMonitor.TRACE_OVERLOAD_PERCENT;
    //1.1.0-ap-13: ... and the history's peak is at or below this, dBFS
    static final double TRACE_OVERLOAD_PEAK_DBFS = TunerSignalMonitor.TRACE_OVERLOAD_PEAK_DBFS;

    /**
     * 1.1.0-ap-13: true when the history's overload is a trace (TunerSignalMonitor.Reading.isTrace): samples at full
     * scale or a converter that clipped, a small share of them, a peak barely over, and no overload reported by the
     * tuner itself (those have their own rule, ap-16).
     */
    static boolean isTraceOverload(TunerSignalMonitor.Reading reading)
    {
        return reading != null && reading.isTrace();
    }

    /**
     * ap-18: true when the step's noise floor is a real measurement.  Daly 2026-11-22 (RSP1B 24050F5260 at LNA 9):
     * LNA 8 and LNA 7 read -200 dBFS, which as part of the tuner's own noise made LNA 9 look 99 dB above it.
     */
    static boolean isMeasured(StepResult result)
    {
        return !Double.isNaN(result.noiseFloorDb()) && result.noiseFloorDb() > INVALID_NOISE_FLOOR_DBFS;
    }

    //ap-19: signals at or above this, steady within a step, are taken as real signals from the antenna
    static final double STEADY_SIGNAL_MIN_DB = 10.0;
    //ap-19: how much a steady signal may vary between a step's measurements
    static final double STEADY_SIGNAL_MAX_SPREAD_DB = 2.0;
    //ap-19: a steady signal also seen at a neighbouring setting, within this much, isn't a passing transmission
    static final double STEADY_NEIGHBOUR_DB = 6.0;
    //ap-19: the lowest setting whose steady signals are within this of the best is recommended
    static final double SNR_TOLERANCE_DB = 1.5;
    //ap-19: history peaks at or below this leave so much headroom that the gain isn't lowered without a measured
    //reason (the noise floor rule alone isn't one)
    static final double QUIET_PEAK_DBFS = -10.0;

    /**
     * ap-19: true when the step measured a real, steady signal: strong enough, steady between its measurements and
     * seen at a neighbouring setting at a similar level (a transmission passing during one step isn't)
     */
    static boolean isSteadySignal(List<StepResult> results, StepResult result)
    {
        if(!isSteadyAlone(result))
        {
            return false;
        }

        int position = results.indexOf(result);

        for(int offset : new int[]{-1, 1, -2, 2})
        {
            int x = position + offset;

            if(x >= 0 && x < results.size() && isSteadyAlone(results.get(x)) &&
                Math.abs(results.get(x).signalDb() - result.signalDb()) <= STEADY_NEIGHBOUR_DB)
            {
                return true;
            }
        }

        return false;
    }

    /**
     * ap-22: groups the steps whose steady signals are the same signals.  Between neighbouring settings the
     * signal-to-noise ratio of a signal that stays on the air moves by a few dB; a jump of more than
     * STEADY_NEIGHBOUR_DB means a transmission started or stopped between the two steps, and the readings on either
     * side of it are of different signals and can't be compared.  Denmark 2026-11-24, HydraSDR RF One 35933AC7 (NBFM
     * channels only, 3 s a step): Oxford County Fire was transmitting during Linearity 1-7 (40 to 52 dB above the
     * noise) and not during 8-11 (22 to 28 dB), so 7 read 27 dB better than the tuner's own setting of 9 and was
     * recommended.
     * @return for each step, the number of its group, or -1 for a step with no steady signal
     */
    static int[] steadyGroups(List<StepResult> results)
    {
        int[] groups = new int[results.size()];
        int next = 0;

        for(int x = 0; x < results.size(); x++)
        {
            groups[x] = -1;

            if(!isSteadyAlone(results.get(x)))
            {
                continue;
            }

            //the nearest steady step below, at most two away, decides: same signals or not
            for(int back = 1; back <= 2 && groups[x] < 0; back++)
            {
                int y = x - back;

                if(y >= 0 && groups[y] >= 0)
                {
                    if(Math.abs(results.get(y).signalDb() - results.get(x).signalDb()) <= STEADY_NEIGHBOUR_DB)
                    {
                        groups[x] = groups[y];
                    }

                    break;
                }
            }

            if(groups[x] < 0)
            {
                groups[x] = next++;
            }
        }

        return groups;
    }

    /**
     * ap-22: true when both steps measured the same steady signals (see steadyGroups)
     */
    static boolean sameSteadySignals(List<StepResult> results, StepResult a, StepResult b)
    {
        int x = results.indexOf(a);
        int y = results.indexOf(b);

        if(x < 0 || y < 0 || !isSteadySignal(results, a) || !isSteadySignal(results, b))
        {
            return false;
        }

        int[] groups = steadyGroups(results);
        return groups[x] >= 0 && groups[x] == groups[y];
    }

    /**
     * ap-22: number of groups of steady signals with at least two steps
     */
    static int steadyGroupCount(List<StepResult> results)
    {
        int[] groups = steadyGroups(results);
        java.util.Set<Integer> counted = new java.util.HashSet<>();

        for(int x = 0; x < groups.length; x++)
        {
            if(groups[x] >= 0 && isSteadySignal(results, results.get(x)))
            {
                counted.add(groups[x]);
            }
        }

        return counted.size();
    }

    private static boolean isSteadyAlone(StepResult result)
    {
        return isMeasured(result) && !Double.isNaN(result.signalDb()) && result.signalDb() >= STEADY_SIGNAL_MIN_DB &&
            !Double.isNaN(result.signalSpreadDb()) && result.signalSpreadDb() <= STEADY_SIGNAL_MAX_SPREAD_DB;
    }

    /**
     * ap-18/ap-19: how much more gain (negative: less) a setting has than another, estimated from the check's own
     * measurements when the settings have no dB values (RSP LNA states, Airspy/HydraSDR steps).  In order of
     * preference: the steady signals' own level (both settings), the peak, the noise floor.  Used for how far down an
     * overload needs to go.  1.1.0-ap-12: the noise floor also when the peaks moved against the gain
     * (isPeakAgainstGain).
     * @return estimated dB, or NaN when neither setting has a usable measurement
     */
    static double estimatedGainAbove(List<StepResult> results, StepResult own, StepResult result)
    {
        double ownDb = gainDb(own);
        double resultDb = gainDb(result);

        if(!Double.isNaN(ownDb) && !Double.isNaN(resultDb))
        {
            return resultDb - ownDb;
        }

        if(!isMeasured(own) || !isMeasured(result))
        {
            return Double.NaN;
        }

        if(sameSteadySignals(results, own, result))
        {
            //signalDb is above the noise floor: compare the signals' own levels
            return signalLevel(result) - signalLevel(own);
        }

        if(hasPeak(own) && hasPeak(result))
        {
            if(!isPeakAgainstGain(own, result))
            {
                return result.peakDbfs() - own.peakDbfs();
            }

            //1.1.0-ap-12: the noise floor of a setting that overloaded during the check isn't a measure of its gain
            if(own.isOverloaded() || result.isOverloaded())
            {
                return Double.NaN;
            }
        }

        return result.noiseFloorDb() - own.noiseFloorDb();
    }

    /**
     * 1.1.0-ap-12: true when the peaks of the two settings moved against the gain: the lower setting's peak is no
     * lower.  Less gain can't raise a peak, so a stronger transmission was on the air while one setting was measured
     * than during the other, and the peaks can't be compared.  The noise floor, which a transmission on one channel
     * barely moves, is compared instead.
     *
     * Denmark 2026-12-27, HydraSDR RF One 35933AC7 at Linearity 13, overloading in every 5 minute period: a
     * transmitter 59 dB above the noise keyed up while 8 to 12 were measured (peak -11.8 dBFS at 8, -3.9 at 10, 0.6
     * and 84% of samples at full scale at 12) and was off at 13 (-15.4).  The overload needed 7.9 dB less gain.  8
     * to 12 all read louder than 13 and were passed over, so the first setting found far enough down was 7.  By the
     * noise floor 10 is 9.1 dB below 13, and with that transmitter on the air 10 peaked 3.9 dB below full scale.
     */
    static boolean isPeakAgainstGain(StepResult own, StepResult result)
    {
        if(!hasPeak(own) || !hasPeak(result) || own.index() == result.index())
        {
            return false;
        }

        double byPeak = result.peakDbfs() - own.peakDbfs();
        return result.index() < own.index() ? byPeak >= 0.0 : byPeak <= 0.0;
    }

    /**
     * 1.1.0-ap-12: true when estimatedGainAbove compares the two settings by their noise floor because their peaks
     * can't be compared (isPeakAgainstGain)
     */
    static boolean isEstimatedByNoiseFloor(List<StepResult> results, StepResult own, StepResult result)
    {
        return Double.isNaN(gainDb(own)) && isMeasured(own) && isMeasured(result) &&
            !sameSteadySignals(results, own, result) && isPeakAgainstGain(own, result);
    }

    /**
     * ap-20: how much more gain a higher setting has, for how far up the history's headroom allows.  The largest of
     * the estimates, never below 0, so the estimate errs high (less gain allowed).  Denmark 2026-11-23 07:23: the
     * steady signals alone put Linearity 15 1.9 dB *below* 11, so with 0.0 dB of headroom (peak 0.1 dBFS) settings up
     * to 15 were allowed and 12 was recommended.
     * @return estimated dB, or NaN when neither setting has a usable measurement
     */
    static double estimatedGainUp(List<StepResult> results, StepResult own, StepResult result)
    {
        double ownDb = gainDb(own);
        double resultDb = gainDb(result);

        if(!Double.isNaN(ownDb) && !Double.isNaN(resultDb))
        {
            return resultDb - ownDb;
        }

        if(!isMeasured(own) || !isMeasured(result))
        {
            return Double.NaN;
        }

        double estimate = result.noiseFloorDb() - own.noiseFloorDb();

        if(hasPeak(own) && hasPeak(result))
        {
            estimate = Math.max(estimate, result.peakDbfs() - own.peakDbfs());
        }

        if(sameSteadySignals(results, own, result))
        {
            estimate = Math.max(estimate, signalLevel(result) - signalLevel(own));
        }

        return Math.max(0.0, estimate);
    }

    private static double signalLevel(StepResult result)
    {
        return result.noiseFloorDb() + result.signalDb();
    }

    private static boolean hasPeak(StepResult result)
    {
        return !Double.isNaN(result.peakDbfs()) && result.peakDbfs() > INVALID_NOISE_FLOOR_DBFS;
    }

    private static final java.util.regex.Pattern DB_LABEL = java.util.regex.Pattern.compile("^(-?\\d+(\\.\\d+)?) dB");

    /**
     * Gain of a setting in dB, read from its label ("28.0 dB" for an RTL-SDR), or NaN when the label has none (Airspy
     * and HydraSDR gain steps, RSP LNA states)
     */
    static double gainDb(String label)
    {
        java.util.regex.Matcher matcher = DB_LABEL.matcher(label != null ? label : "");
        return matcher.find() ? Double.parseDouble(matcher.group(1)) : Double.NaN;
    }

    /**
     * 1.1.0-ap-15: gain of a setting in dB: from its label, otherwise the maker's figure for it (an RSP1A or RSP1B
     * LNA state), otherwise NaN.  An LNA state is not an even step: at 420 to 1000 MHz state 9 to state 8 is 19 dB
     * and state 4 to state 3 is 1 dB, and the check had been estimating each from a few seconds of measurement.
     */
    static double gainDb(StepResult result)
    {
        double db = gainDb(result.label());
        return Double.isNaN(db) ? result.gainDb() : db;
    }

    /**
     * 1.1.0-ap-15: true when the setting was measured with something steady to judge it by: a control channel's
     * signal-to-noise ratio, or the messages that the tuner's channels decoded
     */
    private static boolean hasReference(StepResult result)
    {
        return !Double.isNaN(result.referenceSnrDb()) || !result.messageRates().isEmpty();
    }

    /**
     * 1.1.0-ap-15: true when the setting is an RSP's LNA state ("LNA 2", RspTunerEditor's gain steps)
     */
    static boolean isLnaState(StepResult result)
    {
        return result != null && result.label() != null && result.label().startsWith("LNA ");
    }

    /**
     * 1.1.0-ap-5: index of the first setting where the tuner's front end overloads without the converter clipping, or
     * -1.  From one measured setting to the next the noise floor rises NOISE_JUMP_DB or more, and at least
     * NOISE_JUMP_EXCESS_DB more than the gain did (settings with dB values) or than the strongest signals did
     * (settings without), and it stays up: the settings measured next (up to NOISE_JUMP_CONFIRM_STEPS, at least one)
     * are not more than NOISE_JUMP_FALLBACK_DB below it.  More gain raises noise and signals alike; a noise floor that
     * leaps while the gain barely moved is intermodulation filling the band.
     *
     * Gain comparison test, 2026-12-16, each with no sample at full scale and decoding collapsing at the jump: Summit
     * 800 Airspy 10 to 11, noise +18.1 dB and signals +2.3 dB; Paxton RSP1B LNA 5 to LNA 4, +12.9 dB and +6.5 dB;
     * Monson RTL 16531039 16.6 to 19.7 dB, +12.2 dB for 3.1 dB of gain (West Hartford Simulcast from 82% to 24%).
     * The noise floor must stay up because on a tuner with strong conventional transmitters it also swings with who
     * is transmitting: Somerville RTL 05781888 read +9.2 dB at one setting and -8.5 dB at the next.
     */
    static int frontEndOverloadIndex(List<StepResult> results)
    {
        List<StepResult> measured = new ArrayList<>();

        for(StepResult result : results)
        {
            if(isMeasured(result))
            {
                measured.add(result);
            }
        }

        for(int x = 1; x < measured.size(); x++)
        {
            StepResult previous = measured.get(x - 1);
            StepResult step = measured.get(x);
            double noiseRise = step.noiseFloorDb() - previous.noiseFloorDb();

            if(noiseRise < NOISE_JUMP_DB)
            {
                continue;
            }

            //1.1.0-ap-15: settings that aren't labelled in dB (RSP LNA states, Airspy and HydraSDR steps) are only
            //judged when the check had something steady to measure at both - a control channel, or channels whose
            //decoding was counted.  Every case this rule was built on had one, and decoding collapsed at the jump.
            //Audubon 2026-12-30, RSP1B 24040A4460 at LNA 2, conventional channels only: from LNA 9 to LNA 8 the
            //noise floor read +25.2 dB and the strongest signals +5.9 dB (at LNA 9 they were not signals from the
            //antenna), so LNA 8 to LNA 0 were called overloaded and LNA 9 was recommended, on a tuner that
            //receives every day at LNA 2.  The step itself is 19 dB by the maker's table, and the peak at LNA 8
            //was -39.2 dBFS.
            boolean labelled = !Double.isNaN(gainDb(step.label())) && !Double.isNaN(gainDb(previous.label()));

            if(!labelled && !(hasReference(step) && hasReference(previous)))
            {
                continue;
            }

            double gainRise = gainDb(step) - gainDb(previous);

            if(Double.isNaN(gainRise))
            {
                //No dB values: how much the strongest signals themselves rose stands in for the gain
                gainRise = signalLevel(step) - signalLevel(previous);
            }

            if(Double.isNaN(gainRise) || noiseRise - gainRise < NOISE_JUMP_EXCESS_DB)
            {
                continue;
            }

            int confirmed = 0;
            boolean fellBack = false;

            for(int y = x + 1; y < measured.size() && confirmed < NOISE_JUMP_CONFIRM_STEPS; y++)
            {
                confirmed++;
                fellBack |= measured.get(y).noiseFloorDb() < step.noiseFloorDb() - NOISE_JUMP_FALLBACK_DB;
            }

            if(confirmed > 0 && !fellBack)
            {
                return step.index();
            }
        }

        return -1;
    }

    /**
     * 1.1.0-ap-5: true when the setting is at or above a front end overload (see frontEndOverloadIndex)
     */
    public static boolean isFrontEndOverload(List<StepResult> results, StepResult result)
    {
        int jump = frontEndOverloadIndex(results);
        return jump >= 0 && result.index() >= jump;
    }

    /**
     * 1.1.0-ap-5: highest message rate of each channel over the settings
     */
    static Map<String,Double> bestRates(List<StepResult> results)
    {
        Map<String,Double> best = new LinkedHashMap<>();

        for(StepResult result : results)
        {
            for(Map.Entry<String,Double> entry : result.messageRates().entrySet())
            {
                best.merge(entry.getKey(), entry.getValue(), Math::max);
            }
        }

        return best;
    }

    /**
     * 1.1.0-ap-5: names of the channels whose decoding is judged: those that decoded at least MINIMUM_MESSAGE_RATE
     * messages a second at their best setting and are either a control channel by their decoder, or decode steadily -
     * their median rate over the settings without overload is at least that and at least STEADY_SHARE of their best
     * (a P25 Phase 2, DMR or NXDN control channel, which the decoder type can't tell from a conventional channel).
     * A conventional channel that had a transmission during a setting or two is not judged: the first test build
     * judged those and scored good settings 0% (2026-12-16 Somerville: Chelsea Police median 6 a second, best 36).
     *
     * @param controlNames names of the channels that are control channels by their decoder (GainCheckReference)
     */
    public static List<String> countedChannels(List<StepResult> results, Collection<String> controlNames)
    {
        int jump = frontEndOverloadIndex(results);
        List<StepResult> clean = new ArrayList<>();

        for(StepResult result : results)
        {
            if(!result.isOverloaded() && (jump < 0 || result.index() < jump))
            {
                clean.add(result);
            }
        }

        if(clean.size() < 2)
        {
            clean = results;
        }

        List<String> counted = new ArrayList<>();

        for(Map.Entry<String,Double> entry : bestRates(results).entrySet())
        {
            if(entry.getValue() < MINIMUM_MESSAGE_RATE)
            {
                continue;
            }

            double[] rates = new double[clean.size()];

            for(int x = 0; x < rates.length; x++)
            {
                Double rate = clean.get(x).messageRates().get(entry.getKey());
                rates[x] = rate != null ? rate : 0.0;
            }

            Arrays.sort(rates);
            double median = rates.length > 0 ? rates[rates.length / 2] : 0.0;

            if((controlNames != null && controlNames.contains(entry.getKey())) ||
                (median >= MINIMUM_MESSAGE_RATE && median >= STEADY_SHARE * entry.getValue()))
            {
                counted.add(entry.getKey());
            }
        }

        return counted;
    }

    /**
     * 1.1.0-ap-5: lowest share, over the counted channels, of the channel's best message rate at this setting.
     * @return share from 0 to 1, or NaN when no channel is counted
     */
    public static double decodeShare(List<StepResult> results, List<String> counted, StepResult step)
    {
        Map<String,Double> best = bestRates(results);
        double share = Double.NaN;

        for(String name : counted)
        {
            Double rate = step.messageRates().get(name);
            Double top = best.get(name);
            double each = rate != null && top != null && top > 0 ? rate / top : 0.0;
            share = Double.isNaN(share) ? each : Math.min(share, each);
        }

        return share;
    }

    private static String percent(double share)
    {
        return String.format("%.0f%%", 100.0 * share);
    }

    /**
     * 1.1.0-ap-5: the decoding rule.  Among the allowed settings, the decoding window is the run of settings around
     * the best-decoding one where every counted channel decodes at least DECODE_WINDOW_SHARE of that.  The
     * recommendation is the noise floor setting when it is inside the window, and otherwise the nearest setting of
     * the window - one setting in from an edge where decoding falls off, when the window has three settings or more,
     * because where decoding falls off moves a little from one check to the next (Summit 800, 2026-12-16 and 12-17:
     * Boston Control beside a control channel 50 dB stronger decoded 95% at 7 in one check and 36% in the next).
     *
     * @return recommendation, or null when no counted channel decoded at an allowed setting
     */
    private static Recommendation recommendByDecoding(List<StepResult> results, List<StepResult> clean,
        List<StepResult> allowed, List<String> counted, StepResult noiseChoice, String noiseReason, StepResult own,
        boolean limited, String note, String referenceName)
    {
        StepResult best = null;
        double bestShare = 0.0;

        for(StepResult result : allowed)
        {
            double share = decodeShare(results, counted, result);

            if(share > bestShare)
            {
                best = result;
                bestShare = share;
            }
        }

        if(best == null)
        {
            return null;
        }

        double bar = DECODE_WINDOW_SHARE * bestShare;
        int low = allowed.indexOf(best);
        int high = low;

        while(low > 0 && decodeShare(results, counted, allowed.get(low - 1)) >= bar)
        {
            low--;
        }

        while(high < allowed.size() - 1 && decodeShare(results, counted, allowed.get(high + 1)) >= bar)
        {
            high++;
        }

        //An edge where decoding falls off: there is an allowed setting beyond it, and it decodes less
        boolean fallsOffBelow = low > 0;
        boolean fallsOffAbove = high < allowed.size() - 1;
        int innerLow = low;
        int innerHigh = high;

        if(high - low >= 2)
        {
            innerLow = fallsOffBelow ? low + 1 : low;
            innerHigh = fallsOffAbove ? high - 1 : high;
        }

        StepResult choice = noiseChoice;
        String how;

        if(noiseChoice.index() < allowed.get(innerLow).index())
        {
            choice = allowed.get(innerLow);
            how = "The noise floor alone would put the gain at " + noiseChoice.label() + ", where they decode " +
                percent(decodeShare(results, counted, noiseChoice)) + (innerLow > low ? "; this is one setting " +
                "inside the range, since where decoding falls off moves a little between checks" :
                "; this is the lowest setting of the range");
        }
        else if(noiseChoice.index() > allowed.get(innerHigh).index())
        {
            choice = allowed.get(innerHigh);
            how = "The noise floor alone would put the gain at " + noiseChoice.label() + ", where they decode " +
                percent(decodeShare(results, counted, noiseChoice)) + (innerHigh < high ? "; this is one setting " +
                "inside the range, since where decoding falls off moves a little between checks" :
                "; this is the highest setting of the range");
        }
        else
        {
            how = "Within that range this is the noise floor setting: " + noiseReason;
        }

        //1.1.0-ap-12: not below the tuner's own setting further than the measured signal-to-noise ratio holds up
        if(own != null && choice.index() < own.index() && allowed.contains(own) &&
            own.index() >= allowed.get(innerLow).index() && own.index() <= allowed.get(innerHigh).index())
        {
            StepResult kept = lowestAsGoodAsOwn(results, allowed, choice, own);

            if(kept != null && kept.index() > choice.index())
            {
                boolean byReference = !Double.isNaN(own.referenceSnrDb()) && !Double.isNaN(choice.referenceSnrDb());
                String what = byReference ? (referenceName != null ? "the control channel " + referenceName + " is " :
                    "the control channel is ") : "the steady signals on this tuner are ";
                how = "The noise floor alone would put the gain at " + choice.label() + ", but " + what +
                    String.format("%.1f", signalToNoise(results, own, choice)) + " dB above the noise there against " +
                    String.format("%.1f", signalToNoise(results, own, own)) + " dB at your setting (" + own.label() +
                    "), and every channel on the tuner loses signal-to-noise with the setting the same way, the " +
                    "weak ones included" + (kept.index() == own.index() ? "; your setting is kept" : "; " +
                    kept.label() + " is the lowest setting within " + SNR_TOLERANCE_DB + " dB of your setting's");
                choice = kept;
            }
        }

        StringBuilder sb = new StringBuilder(note);
        sb.append("Recommended: ").append(choice.label()).append(".  Measured by decoding: ")
            .append(String.join(", ", counted)).append(counted.size() == 1 ? " decodes" : " decode")
            .append(" fully (within ").append(Math.round(100 * (1.0 - DECODE_WINDOW_SHARE))).append("% of the best) ");

        //1.1.0-ap-14: the range is given over every setting without overload, and the allowed part of it said
        //separately.  Denmark 2026-12-27, RTL 24711130 at 0.0 dB, the only setting its peaks allowed: "Woodstock
        //Control decodes fully only at 0.0 dB", with 23 messages a second at every setting up to 25.4 dB.
        int cleanLow = clean.indexOf(allowed.get(low));
        int cleanHigh = clean.indexOf(allowed.get(high));

        while(cleanLow > 0 && decodeShare(results, counted, clean.get(cleanLow - 1)) >= bar)
        {
            cleanLow--;
        }

        while(cleanHigh >= 0 && cleanHigh < clean.size() - 1 &&
            decodeShare(results, counted, clean.get(cleanHigh + 1)) >= bar)
        {
            cleanHigh++;
        }

        boolean wider = cleanLow >= 0 && cleanHigh >= 0 && (clean.get(cleanLow).index() < allowed.get(low).index() ||
            clean.get(cleanHigh).index() > allowed.get(high).index());

        if(wider)
        {
            sb.append("from ").append(clean.get(cleanLow).label()).append(" to ").append(clean.get(cleanHigh).label())
                .append("; the limit above allows ");

            if(low == high)
            {
                sb.append("only ").append(allowed.get(low).label());
            }
            else
            {
                sb.append(allowed.get(low).label()).append(" to ").append(allowed.get(high).label());
            }
        }
        else if(low == high)
        {
            sb.append("only at ").append(allowed.get(low).label());
        }
        else
        {
            sb.append("from ").append(allowed.get(low).label()).append(" to ").append(allowed.get(high).label());
        }

        sb.append(".  ").append(how).append(".");

        if(own != null && own.index() != choice.index())
        {
            double ownShare = decodeShare(results, counted, own);

            if(ownShare < bar)
            {
                sb.append("  At your setting (").append(own.label()).append(") ")
                    .append(counted.size() == 1 ? "it decodes " : "the weakest of them decodes ")
                    .append(percent(ownShare)).append(" of its best.");
            }
        }

        //Decoding is better above what overload or the history allows
        if(limited && choice.index() == allowed.get(allowed.size() - 1).index())
        {
            for(StepResult result : clean)
            {
                double share = decodeShare(results, counted, result);

                if(result.index() > choice.index() && share >= bestShare + DECODE_BETTER_SHARE)
                {
                    sb.append("  They decode better at ").append(result.label()).append(" (").append(percent(share))
                        .append(" against ").append(percent(decodeShare(results, counted, choice)))
                        .append(" here), but no setting above ").append(choice.label())
                        .append(" is considered (see the limit above).");
                    break;
                }
            }
        }

        StepResult highestClean = clean.get(clean.size() - 1);

        if(highestClean.index() < results.get(results.size() - 1).index())
        {
            sb.append("  Overload starts above ").append(highestClean.label()).append(".");
        }

        return new Recommendation(choice.index(), sb.toString());
    }

    /**
     * 1.1.0-ap-12: signal-to-noise ratio measured at a setting, for comparing it with the tuner's own setting: the
     * control channel's when it was measured at both, otherwise the steady signals' when both settings measured the
     * same ones (sameSteadySignals), otherwise NaN.
     */
    static double signalToNoise(List<StepResult> results, StepResult own, StepResult result)
    {
        if(!Double.isNaN(own.referenceSnrDb()) && !Double.isNaN(result.referenceSnrDb()))
        {
            return result.referenceSnrDb();
        }

        if(own.index() == result.index() ? isSteadySignal(results, own) : sameSteadySignals(results, own, result))
        {
            return result.signalDb();
        }

        return Double.NaN;
    }

    /**
     * 1.1.0-ap-12: the lowest allowed setting, from the candidate up to the tuner's own setting, whose measured
     * signal-to-noise ratio is within SNR_TOLERANCE_DB of the tuner's own setting's.  Where decoding is full over a
     * range of settings it can't tell them apart, and the noise floor rule then chose the low end of the range
     * although the check measured the signals further above the noise at the tuner's setting.
     *
     * Denmark 2026-12-27, HydraSDR RF One 356539C7 at Linearity 8, never at full scale in 41 five minute periods:
     * Denmark Control and Waterboro Control decoded 23 messages a second at every setting from 1 to 22, and the noise
     * floor rule chose 4.  The control channel was 56.8 dB above the noise at 8 and 51.3 dB at 4, in three checks.
     *
     * @return the setting, or null when the signal-to-noise ratio wasn't measured at both the candidate and the
     * tuner's own setting (nothing measured says the candidate is worse, and the recommendation stands)
     */
    static StepResult lowestAsGoodAsOwn(List<StepResult> results, List<StepResult> allowed, StepResult candidate,
                                        StepResult own)
    {
        double ownSnr = signalToNoise(results, own, own);

        if(Double.isNaN(ownSnr) || Double.isNaN(signalToNoise(results, own, candidate)))
        {
            return null;
        }

        for(StepResult result : allowed)
        {
            if(result.index() >= candidate.index() && result.index() <= own.index())
            {
                double snr = signalToNoise(results, own, result);

                if(!Double.isNaN(snr) && snr >= ownSnr - SNR_TOLERANCE_DB - 0.05)
                {
                    return result;
                }
            }
        }

        return own;
    }

    /**
     * Recommends a setting from the results alone, without the tuner's history (for tests)
     */
    public static Recommendation recommend(List<StepResult> results)
    {
        return recommend(results, -1, null, null);
    }

    /**
     * Recommends a setting without a control channel
     */
    public static Recommendation recommend(List<StepResult> results, int current, TunerSignalMonitor.History history)
    {
        return recommend(results, current, history, null);
    }

    /**
     * Recommends a setting.
     *
     * 1. Settings that overloaded during the check are out.
     * 2. The tuner's history at its own setting limits how high the recommendation can go, because a two-second
     *    measurement can miss a strong transmitter that keys up now and then.  If the tuner overloaded at its own
     *    setting during the history (up to 30 minutes), only lower settings are considered.  If it didn't, a higher
     *    setting is allowed only as far as the history's highest peak leaves room for (keeping 3 dB of headroom); with
     *    less than 5 minutes of history, nothing higher is allowed.
     *    ap-16: when the tuner reported overload but no samples reached full scale, at most two settings lower.
     *    1.1.0-ap-13: when that overload was a trace (isTraceOverload), the tuner's own setting stays allowed and is
     *    kept unless the check measured that a lower one does as well.
     * 3. The noise floor gives the lowest useful setting: the lowest allowed setting where the noise floor has risen
     *    3 dB above the tuner's own noise at its lowest settings - below that the tuner's own noise hides weak signals,
     *    and past it more gain mostly amplifies noise along with the signals.
     * 4. ap-13: with a control channel on the tuner (on the air continuously), the lowest allowed setting where its
     *    signal-to-noise ratio is within 1 dB of the best - ap-16: but not below the noise floor setting, since the
     *    other channels on the tuner may be much weaker than the control channel.
     *
     * @param results of the check, lowest gain first
     * @param current index of the tuner's own setting, or -1 when unknown
     * @param history at the tuner's own setting, or null
     * @param referenceName name of the control channel measured against, or null for none
     */
    public static Recommendation recommend(List<StepResult> results, int current, TunerSignalMonitor.History history,
                                           String referenceName)
    {
        return recommend(results, current, history, referenceName, List.of());
    }

    /**
     * Recommends a setting.  As above, and (1.1.0-ap-5):
     *
     * 1b. Settings at and above a noise floor jump are out as well (frontEndOverloadIndex).
     * 5.  When the check counted decoded messages and a channel on the tuner decodes continuously, decoding decides
     *     among the allowed settings (recommendByDecoding), ahead of rule 4 and the steady signal rule.
     * 5b. 1.1.0-ap-12: where decoding is full at the tuner's own setting and the noise floor setting is below it, the
     *     recommendation goes down only as far as the measured signal-to-noise ratio stays within 1.5 dB of the
     *     tuner's own setting's (lowestAsGoodAsOwn).
     *
     * @param controlNames names of the channels that are control channels by their decoder (GainCheckReference)
     */
    public static Recommendation recommend(List<StepResult> results, int current, TunerSignalMonitor.History history,
                                           String referenceName, Collection<String> controlNames)
    {
        if(results.isEmpty())
        {
            return new Recommendation(-1, "No settings were measured.");
        }

        List<StepResult> clean = new ArrayList<>();
        //1.1.0-ap-5
        int jump = frontEndOverloadIndex(results);

        for(StepResult result : results)
        {
            //ap-18: a setting with no noise floor measurement can't be judged, so it isn't recommended
            if(!result.isOverloaded() && isMeasured(result) && (jump < 0 || result.index() < jump))
            {
                clean.add(result);
            }
        }

        if(clean.isEmpty())
        {
            return new Recommendation(results.get(0).index(), "Overload at every setting, even the lowest gain.  " +
                "Use the lowest gain, and look for a very strong nearby transmitter: a band-pass or notch filter " +
                "(or an attenuator) ahead of the tuner will help more than any gain setting.");
        }

        //Limit from the history at the tuner's own setting
        String minimumNote = null;
        boolean quietHistory = false;
        //1.1.0-ap-15: there is enough history at the tuner's own setting and it shows no overload
        boolean cleanHistory = false;
        int maxIndex = Integer.MAX_VALUE;
        int minIndex = Integer.MIN_VALUE;
        //1.1.0-ap-11: the history at the tuner's own setting showed overload, which set the highest setting allowed
        boolean overloadCeiling = false;
        //1.1.0-ap-13: that overload was a trace, and the tuner's own setting is the highest allowed
        boolean traceOverload = false;
        //1.1.0-ap-14: the history showed no overload, and its highest peak set the highest setting allowed
        double headroomPeak = Double.NaN;
        StringBuilder note = new StringBuilder();
        StepResult own = null;

        //1.1.0-ap-5
        if(jump >= 0)
        {
            StepResult jumped = null;
            StepResult before = null;

            for(StepResult result : results)
            {
                if(isMeasured(result))
                {
                    if(result.index() == jump)
                    {
                        jumped = result;
                        break;
                    }

                    before = result;
                }
            }

            if(jumped != null && before != null && !jumped.isOverloaded())
            {
                note.append("From ").append(before.label()).append(" to ").append(jumped.label())
                    .append(" the noise floor jumped ")
                    .append(String.format("%.1f", jumped.noiseFloorDb() - before.noiseFloorDb()))
                    .append(" dB in one setting and stayed up: the tuner's front end overloads at ")
                    .append(jumped.label());

                //1.1.0-ap-15: "from LNA 8 up" read as LNA 8 and LNA 9; the settings are named
                StepResult highest = results.get(results.size() - 1);

                if(highest.index() != jumped.index())
                {
                    note.append(" and at every setting with more gain (").append(jumped.label()).append(" to ")
                        .append(highest.label()).append(")");
                }

                note.append(", though no sample reached full scale, so ")
                    .append(highest.index() != jumped.index() ? "those settings are" : "that setting is")
                    .append(" out.  ");
            }
        }

        for(StepResult result : results)
        {
            if(result.index() == current)
            {
                own = result;
            }
        }

        if(current >= 0 && own != null)
        {
            boolean enough = history != null && history.coveredMs() >= HISTORY_MINIMUM_MS &&
                history.reading().samplesChecked() > 0;
            long minutes = history != null ? history.coveredMs() / 60000 : 0;

            if(enough && isTraceOverload(history.reading()))
            {
                //1.1.0-ap-13
                overloadCeiling = true;
                traceOverload = true;
                maxIndex = current;
                note.append("At your setting (").append(own.label()).append(") the tuner overloaded over the last ")
                    .append(minutes).append(" minutes, but only just: ")
                    .append(String.format("%.3f", history.reading().clippedPercent()))
                    .append("% of samples at full scale");

                if(!Double.isNaN(history.reading().peakDbfs()))
                {
                    note.append(", peak ").append(String.format("%.1f", history.reading().peakDbfs())).append(" dBFS");
                }

                note.append(".  A trace like this (under ").append(TRACE_OVERLOAD_PERCENT)
                    .append("%) has not been found to harm reception, and a lower setting costs every channel on " +
                        "the tuner, so no higher setting is considered and a lower one only if the check measured " +
                        "that it does as well.  ");
            }
            else if(enough && history.reading().isOverloaded())
            {
                overloadCeiling = true;
                maxIndex = current - 1;
                note.append("At your setting (").append(own.label()).append(") the tuner overloaded over the last ")
                    .append(minutes).append(" minutes (").append(String.format("%.3f", history.reading().clippedPercent()))
                    .append("% of samples at full scale");

                //ap-22
                if(TunerSignalMonitor.isConverterClipping(history.reading().peakDbfs()))
                {
                    note.append(", peak ").append(String.format("%.1f", history.reading().peakDbfs()))
                        .append(" dBFS: the tuner's converter clipped");
                }

                //ap-19: with samples at full scale, go down as far as the history's peak needs (3 dB of headroom
                //below full scale), estimated from the check's measurements - not further: every step lower costs
                //the weaker channels signal-to-noise
                double peak = history.reading().peakDbfs();

                if(history.reading().isClipping() && !Double.isNaN(peak) && peak > -100)
                {
                    double needed = Math.max(0.0, peak) + HEADROOM_MARGIN_DB;
                    int reach = Integer.MIN_VALUE;
                    StepResult reachStep = null;
                    double reachDb = Double.NaN;

                    for(StepResult result : results)
                    {
                        if(result.index() < current && isMeasured(result))
                        {
                            double db = -estimatedGainAbove(results, own, result);

                            //a lower setting estimated at no less gain is a measurement fluke - skip it
                            if(!Double.isNaN(db) && db > 0 && db >= needed)
                            {
                                reach = result.index();
                                reachStep = result;
                                reachDb = db;
                            }
                        }
                    }

                    if(reachStep != null)
                    {
                        maxIndex = reach;
                        //1.1.0-ap-13: "at least" - samples at full scale hide how far over the signal went
                        minimumNote = "the history's peak (" + String.format("%.1f", peak) + " dBFS) needs at least " +
                            String.format("%.1f", needed) + " dB less gain, and " + reachStep.label() + " is about " +
                            String.format("%.1f", reachDb) + " dB below your setting";

                        //1.1.0-ap-12
                        if(isEstimatedByNoiseFloor(results, own, reachStep))
                        {
                            minimumNote += " by its noise floor - a stronger transmission was on the air while it " +
                                "was measured, so its peak can't be compared";
                        }
                    }
                }

                if(history.reading().overloadEvents() > 0)
                {
                    note.append(", ").append(history.reading().overloadEvents()).append(" overload events");
                }

                note.append("), so only lower settings are considered");

                if(minimumNote != null)
                {
                    note.append(" (").append(minimumNote).append(")");
                }

                //ap-16: overload reported only by the tuner (no samples at full scale) is mild: at most two lower
                if(!history.reading().isClipping())
                {
                    int position = results.indexOf(own);
                    minIndex = results.get(Math.max(0, position - EVENTS_ONLY_MAX_STEPS_DOWN)).index();
                    note.append(", and since only the tuner reported it (no samples reached full scale), at most ")
                        .append(EVENTS_ONLY_MAX_STEPS_DOWN).append(" settings lower");
                }

                note.append(".  ");

                //1.1.0-ap-13: the peak was cut off at full scale, so how far over it went isn't known
                if(history.reading().isClipping())
                {
                    note.append("How far over full scale the signal went can't be measured, so this is the least " +
                        "the gain has to come down.  If the tuner still overloads at the new setting, run the check " +
                        "again; when lower gain doesn't cure it, the signal is too strong for any setting and a " +
                        "filter or attenuator ahead of the tuner is the cure.  ");
                }
            }
            else if(enough)
            {
                double peak = history.reading().peakDbfs();
                double ownDb = gainDb(own);
                cleanHistory = true;
                quietHistory = !Double.isNaN(peak) && peak <= QUIET_PEAK_DBFS;
                headroomPeak = peak;

                if(!Double.isNaN(ownDb))
                {
                    double allowance = Math.max(0.0, -peak - HEADROOM_MARGIN_DB);
                    maxIndex = current;

                    for(StepResult result : results)
                    {
                        double db = gainDb(result);

                        if(!Double.isNaN(db) && db <= ownDb + allowance + 0.05)
                        {
                            maxIndex = Math.max(maxIndex, result.index());
                        }
                    }

                    note.append("At your setting the highest peak over the last ").append(minutes)
                        .append(" minutes was ").append(String.format("%.1f", peak)).append(" dBFS, which leaves room for ")
                        .append(String.format("%.1f", allowance)).append(" dB more gain at most.  ");
                }
                else
                {
                    //ap-18: no dB values - estimate each higher setting's gain from the check's own measurements,
                    //so a setting far too low can climb more than one step (Daly: LNA 9 with VHF silent for days)
                    double allowance = Math.max(0.0, -peak - HEADROOM_MARGIN_DB);
                    int estimatedMax = current;
                    StepResult estimatedStep = null;
                    double estimatedDb = Double.NaN;

                    for(StepResult result : results)
                    {
                        if(result.index() > current)
                        {
                            double db = estimatedGainUp(results, own, result);

                            if(Double.isNaN(db))
                            {
                                if(isMeasured(result))
                                {
                                    break;
                                }

                                //Not measured: can't be estimated, but doesn't block the settings above it
                                continue;
                            }

                            //ap-20: a higher setting is more gain even when the check can't see it - with no headroom
                            //left none is allowed
                            if(db > allowance + 0.05 || allowance <= 0.0)
                            {
                                break;
                            }

                            estimatedMax = result.index();
                            estimatedStep = result;
                            estimatedDb = db;
                        }
                    }

                    if(estimatedStep != null)
                    {
                        maxIndex = estimatedMax;
                        note.append("At your setting the highest peak over the last ").append(minutes)
                            .append(" minutes was ").append(String.format("%.1f", peak))
                            .append(" dBFS, which leaves room for ").append(String.format("%.1f", allowance))
                            .append(" dB more gain at most; measured during the check, ").append(estimatedStep.label())
                            .append(" is about ").append(String.format("%.1f", estimatedDb))
                            .append(" dB above your setting, so settings up to it are considered.  ");
                    }
                    else
                    {
                        maxIndex = peak <= ONE_STEP_UP_PEAK_DBFS ? current + 1 : current;
                        note.append("At your setting the highest peak over the last ").append(minutes)
                            .append(" minutes was ").append(String.format("%.1f", peak)).append(" dBFS, so ")
                            .append(maxIndex > current ? "at most one setting higher is considered.  " :
                                "no higher setting is considered.  ");
                    }
                }
            }
            else
            {
                maxIndex = current;
                note.append("There are only ").append(minutes).append(" minutes of history at your setting, so no " +
                    "higher setting is considered (a strong transmitter that keys up now and then can be missed in a " +
                    "check).  That is too little to judge by: this check can't tell whether the tuner overloads at " +
                    "your setting.  Run it again after half an hour at one setting.  ");
            }

            //1.1.0-ap-13: overload that comes in bursts shows in some half hours and not in others
            if(enough && !history.reading().isOverloaded() && history.coveredMs() < THIN_HISTORY_MS)
            {
                note.append("The history covers only ").append(minutes).append(" minutes; overload that comes in " +
                    "bursts can be missed in that time, so run the check again after half an hour at one setting " +
                    "before relying on it.  ");
            }
        }

        List<StepResult> allowed = new ArrayList<>();

        for(StepResult result : clean)
        {
            if(result.index() <= maxIndex && result.index() >= minIndex)
            {
                allowed.add(result);
            }
        }

        if(allowed.isEmpty())
        {
            if(minIndex != Integer.MIN_VALUE)
            {
                //ap-16: the settings within reach overloaded during the check; stay at the lowest of them
                StepResult lowestInReach = null;

                for(StepResult result : results)
                {
                    if(result.index() >= minIndex && lowestInReach == null)
                    {
                        lowestInReach = result;
                    }
                }

                if(lowestInReach != null)
                {
                    return new Recommendation(lowestInReach.index(), note + "The settings within reach overloaded " +
                        "during the check too.  Recommended: " + lowestInReach.label() + ".  A strong nearby " +
                        "transmitter is the likely cause: a band-pass or notch filter (or an attenuator) ahead of the " +
                        "tuner will help more than lowering the gain further, which also loses the weaker channels.");
                }
            }

            //1.1.0-ap-13: Denmark 2026-12-27, RTL 24711130 at 0.0 dB was told "every lower setting overloaded"
            if(own != null && own.index() == results.get(0).index())
            {
                return new Recommendation(own.index(), note + "Your setting is already the lowest gain, so there " +
                    "is nothing lower to try.  Look for a very strong nearby transmitter: a band-pass or notch " +
                    "filter (or an attenuator) ahead of the tuner will help more than any gain setting.");
            }

            return new Recommendation(results.get(0).index(), note + "Every lower setting overloaded during the " +
                "check too.  Use the lowest gain, and look for a very strong nearby transmitter: a band-pass or notch " +
                "filter (or an attenuator) ahead of the tuner will help more than any gain setting.");
        }

        //Noise floor rule: the lowest useful setting.  ap-18: the tuner's own noise from the lowest settings that
        //were actually measured
        List<StepResult> measured = new ArrayList<>();

        for(StepResult result : results)
        {
            if(isMeasured(result))
            {
                measured.add(result);
            }
        }

        double[] lowest = new double[Math.min(3, measured.size())];

        for(int x = 0; x < lowest.length; x++)
        {
            lowest[x] = measured.get(x).noiseFloorDb();
        }

        double ownNoise = noiseFloor(lowest);

        //ap-18: the noise rule applies where the noise floor rises with gain - from the setting with the lowest noise
        //floor up.  A low setting whose floor reads higher than the ones just above it isn't "more gain amplifying
        //noise".
        int risingFrom = Integer.MIN_VALUE;
        double quietest = Double.POSITIVE_INFINITY;

        for(StepResult result : measured)
        {
            if(result.noiseFloorDb() < quietest)
            {
                quietest = result.noiseFloorDb();
                risingFrom = result.index();
            }
        }
        StepResult noiseChoice = null;
        String noiseReason;

        if(Double.isNaN(ownNoise))
        {
            noiseChoice = allowed.get(allowed.size() - 1);
            noiseReason = "the highest setting allowed (the noise floor couldn't be measured)";
        }
        else
        {
            for(StepResult result : allowed)
            {
                if(noiseChoice == null && isMeasured(result) && result.index() >= risingFrom &&
                    result.noiseFloorDb() >= ownNoise + NOISE_RISE_DB)
                {
                    noiseChoice = result;
                }
            }

            if(noiseChoice != null)
            {
                noiseReason = "here the noise floor is " +
                    String.format("%.1f", noiseChoice.noiseFloorDb() - ownNoise) + " dB above the tuner's own noise, " +
                    "the point past which more gain mostly amplifies noise along with the signals";
            }
            else
            {
                noiseChoice = allowed.get(allowed.size() - 1);
                noiseReason = "the highest setting allowed: the noise floor didn't rise by " + NOISE_RISE_DB +
                    " dB at any allowed setting, so the tuner's own noise still dominates there";
            }
        }

        //1.1.0-ap-5: decoding decides where it was measured
        List<String> counted = countedChannels(results, controlNames);

        if(!counted.isEmpty())
        {
            Recommendation byDecoding = recommendByDecoding(results, clean, allowed, counted, noiseChoice,
                noiseReason, own, maxIndex != Integer.MAX_VALUE, note.toString(), referenceName);

            if(byDecoding != null)
            {
                return byDecoding;
            }
        }

        //ap-13: control channel rule - its signal-to-noise ratio at each allowed setting
        double best = Double.NEGATIVE_INFINITY;
        int referenceMeasured = 0;

        for(StepResult result : allowed)
        {
            if(!Double.isNaN(result.referenceSnrDb()))
            {
                referenceMeasured++;
                best = Math.max(best, result.referenceSnrDb());
            }
        }

        if(referenceName != null && referenceMeasured == allowed.size() && best >= MINIMUM_SIGNAL_DB)
        {
            for(StepResult result : allowed)
            {
                if(result.referenceSnrDb() >= best - SIGNAL_TOLERANCE_DB)
                {
                    StepResult highestClean = clean.get(clean.size() - 1);
                    String overload = highestClean.index() < results.get(results.size() - 1).index() ?
                        "  Overload starts above " + highestClean.label() + "." : "";

                    //ap-16: not below the noise floor setting - the other channels may be much weaker
                    if(result.index() < noiseChoice.index())
                    {
                        return new Recommendation(noiseChoice.index(), note + "Recommended: " + noiseChoice.label() +
                            ".  The control channel " + referenceName + " is already " +
                            String.format("%.1f", result.referenceSnrDb()) + " dB above the noise at " +
                            result.label() + ", but weaker channels on this tuner need more gain than that: at " +
                            noiseChoice.label() + " " + noiseReason + "." + overload);
                    }

                    return new Recommendation(result.index(), note + "Recommended: " + result.label() +
                        ".  Measured on the control channel " + referenceName + ": it is " +
                        String.format("%.1f", result.referenceSnrDb()) + " dB above the noise here, and more gain " +
                        "doesn't improve it (best " + String.format("%.1f", best) + " dB) and leaves less headroom." +
                        overload);
                }
            }
        }

        //ap-19: signal-to-noise rule.  Every channel on the tuner gains or loses signal-to-noise with the setting the
        //same way, so the steady signals the check can see stand in for the weak channels it can't (Denmark
        //2026-11-22: the noise floor rule picked Linearity 4 on the RF One, where the signals were 16.8 dB above
        //the noise against 28 dB at 11, and Bridgton Police turned hissy).  The lowest allowed setting within
        //SNR_TOLERANCE_DB of the best allowed signal-to-noise ratio, never below the noise floor setting.
        //
        //ap-22: when a transmission started or stopped during the check the steady signals fall into more than one
        //group (steadyGroups), and only the steps that measured the same signals as the tuner's own setting are
        //compared.
        StepResult snrChoice = null;
        StepResult bestStep = null;
        boolean signalsChanged = steadyGroupCount(results) > 1;
        java.util.function.Predicate<StepResult> comparable = result -> isSteadySignal(results, result);

        if(signalsChanged)
        {
            StepResult ownStep = own;
            comparable = result -> ownStep != null && sameSteadySignals(results, ownStep, result);
        }

        for(StepResult result : allowed)
        {
            if(comparable.test(result) && (bestStep == null || result.signalDb() > bestStep.signalDb()))
            {
                bestStep = result;
            }
        }

        if(bestStep != null)
        {
            for(StepResult result : allowed)
            {
                if(snrChoice == null && comparable.test(result) &&
                    result.signalDb() >= bestStep.signalDb() - SNR_TOLERANCE_DB)
                {
                    snrChoice = result;
                }
            }
        }

        //ap-22: signals came and went during the check and the tuner's own setting has none to compare with -
        //nothing was measured that says another setting is better.  Keep it rather than fall back to the noise
        //floor rule, which goes too low for the weak channels (ap-19).
        if(signalsChanged && snrChoice == null && own != null && allowed.contains(own))
        {
            return new Recommendation(own.index(), note + "Recommended: keep " + own.label() + ".  Transmissions " +
                "started or stopped on this tuner during the check, so its settings were measured on different " +
                "signals and can't be compared.  Run the check again; it is most reliable on a tuner with a signal " +
                "that is always on the air.");
        }

        StepResult choice = noiseChoice;
        String reason;

        if(snrChoice != null && snrChoice.index() >= noiseChoice.index())
        {
            choice = snrChoice;
            reason = "Measured on the steady signals on this tuner: they are " +
                String.format("%.1f", snrChoice.signalDb()) + " dB above the noise here (best allowed " +
                String.format("%.1f", bestStep.signalDb()) + " dB at " + bestStep.label() + "), and every channel " +
                "on the tuner gains or loses signal-to-noise with the setting the same way, the weak ones included" +
                (signalsChanged ? ".  Transmissions started or stopped during the check, so only the settings " +
                    "measured on the same signals as yours were compared" : "");
        }
        else
        {
            String why = referenceName == null ? "This tuner has no control channel on the air continuously and " +
                "no steady signal to measure, so this follows the noise floor" : "The control channel " +
                referenceName + " couldn't be measured at every setting, so this follows the noise floor";
            reason = why + ": " + noiseReason;
        }

        //1.1.0-ap-11: overload at the tuner's own setting set the highest setting allowed - as far down as the
        //overload needs (ap-19: "not further: every step lower costs the weaker channels").  Going lower than that
        //needs a measured reason: a steady signal measured at that setting too, which does as well lower down.  The
        //noise floor rule alone isn't one.  North Hampton 2026-12-24, HydraSDR RF One 3339ADC7 at Linearity 13: the
        //overload needed 11, the steady signals were measured at 2 to 6 only, and the noise floor rule chose 4, where
        //Raymond Police decoded nothing (729 of 729 voice LDUs played at 11).  Denmark 2026-11-22 went the same way
        //and the signal-to-noise rule (ap-19) fixed it there, but that rule needs steady signals at the setting.
        StepResult ceiling = allowed.get(allowed.size() - 1);

        if(overloadCeiling && choice.index() < ceiling.index() && !comparable.test(ceiling))
        {
            //1.1.0-ap-13
            if(traceOverload && own != null && ceiling.index() == own.index())
            {
                return new Recommendation(own.index(), note + "Recommended: keep " + own.label() + ".  Nothing the " +
                    "check measured shows that a lower setting keeps the signals as far above the noise.");
            }

            return new Recommendation(ceiling.index(), note + "Recommended: " + ceiling.label() + ".  That is as far " +
                "down as the overload needs.  Nothing the check measured shows that a lower setting keeps the " +
                "signals as far above the noise, and every setting lower costs the weaker channels.");
        }

        //ap-19: the history at your setting has plenty of headroom and nothing measured says a lower setting does as
        //well - keep it (Daly 2026-11-22: LNA 4 with peaks at -24 dBFS was lowered to LNA 5 by the noise floor rule)
        if(quietHistory && own != null && choice.index() < own.index() && allowed.contains(own) &&
            (snrChoice == null || snrChoice.index() >= own.index()))
        {
            return new Recommendation(own.index(), note + "Recommended: keep " + own.label() + ".  Its peaks " +
                "leave plenty of headroom, and the check found no setting below it that keeps the signals as far " +
                "above the noise; lower gain would cost the weaker channels.");
        }

        //1.1.0-ap-15: an RSP's LNA state sets its noise figure, and SDRplay's advice is the most RF gain that
        //doesn't overload.  With no overload in the history at the tuner's own setting and nothing measured that
        //says a lower setting does as well, the noise floor rule alone doesn't lower it, whatever the peak.  A
        //lower setting's steady signals are a measured reason only when the tuner's own setting was measured on the
        //same signals: Audubon 2026-12-30, RSP1B 24040A4460, was sent from LNA 2 to LNA 3 because a transmission
        //read steady at LNA 3 (24.7 dB above the noise) and varied 2.4 dB at LNA 2, where it read 27.6 dB.
        if(isLnaState(own) && cleanHistory && choice.index() < own.index() && allowed.contains(own) &&
            (snrChoice == null || snrChoice.index() >= own.index() || !comparable.test(own)))
        {
            return new Recommendation(own.index(), note + "Recommended: keep " + own.label() + ".  The tuner " +
                "didn't overload at it, and the check found no setting below it that keeps the signals as far " +
                "above the noise.  On an RSP the LNA is best left at the most gain that doesn't overload; less " +
                "would cost the weaker channels.");
        }

        //ap-19: signal-to-noise still improving above the highest allowed setting - say what stops it
        String limited = "";

        if(maxIndex != Integer.MAX_VALUE && choice.index() == allowed.get(allowed.size() - 1).index())
        {
            for(StepResult result : clean)
            {
                if(result.index() > choice.index() && comparable.test(result) &&
                    (!signalsChanged || comparable.test(choice)) &&
                    result.signalDb() > choice.signalDb() + SNR_TOLERANCE_DB)
                {
                    limited = "  More gain would still help the weaker channels (" +
                        String.format("%.1f", result.signalDb()) + " dB above the noise at " + result.label() + "), ";

                    //1.1.0-ap-14: "a strong signal is overloading this tuner" was said whatever stopped the higher
                    //setting.  Denmark 2026-12-27, HydraSDR RF One 35933AC7 at Linearity 9: clean in 21 of 21 five
                    //minute periods, highest peak -1.3 dBFS.
                    if(overloadCeiling)
                    {
                        limited += "but the tuner's peaks leave no room for it: a strong signal is overloading " +
                            "this tuner.  Moving the strongest signals to another tuner, or a notch filter for " +
                            "them ahead of this one, would let the gain go higher.";
                    }
                    else if(!Double.isNaN(headroomPeak))
                    {
                        limited += "but the tuner's peaks leave no room for it (highest peak " +
                            String.format("%.1f", headroomPeak) + " dBFS at your setting).  The strongest signals " +
                            "on this tuner set that limit: moving them to another tuner, or a notch filter for " +
                            "them ahead of this one, would let the gain go higher.";
                    }
                    else
                    {
                        limited += "but no higher setting is considered until there is more history at your " +
                            "setting.";
                    }

                    break;
                }
            }
        }

        return new Recommendation(choice.index(), note + "Recommended: " + choice.label() + ".  " + reason + "." +
            limited);
    }

    /**
     * AP-fork (ap-17): when the tuner overloaded and the strongest signal in its bandwidth is one of its own channels,
     * says that lowering the gain costs that channel nothing.  Denmark 2026-11-22: Oxford County Fire on RTL 24711130
     * was 60 dB above the noise and clipping the tuner it is received on.
     *
     * 1.1.0-ap-14: the signal is the strongest one measured while the tuner overloaded over the history, not the
     * strongest at the end of the check, and it is only named when it is strong enough to be the cause
     * (StrongestSignal.canOverload).  Denmark 2026-12-27, RTL 97350833 at 0.0 dB: the check named Cornish Control,
     * 17 dB above the noise, as "what overloads the tuner" and added that lowering the gain costs it nothing - on a
     * tuner at its lowest gain, overloaded by a transmitter on 173.7875 MHz that isn't one of its channels.  A signal
     * that isn't one of the tuner's channels is now named too, and at the lowest setting nothing is said about
     * lowering the gain.
     *
     * @param strongest signal while the tuner overloaded, or null when it didn't or none was measured
     * @param channel name of the tuner's channel at the signal's frequency, or null
     * @param lowest true when the tuner's own setting is its lowest
     * @return note starting with two spaces, or an empty string
     */
    static String strongestSignalNote(TunerNoiseFloorEstimator.StrongestSignal strongest, String channel,
                                      boolean lowest)
    {
        if(strongest == null || !strongest.canOverload())
        {
            return "";
        }

        if(channel == null)
        {
            return String.format(java.util.Locale.US, "  The strongest signal while the tuner overloaded was at %.4f " +
                "MHz, %.0f dB above the noise; it is not one of this tuner's channels.", strongest.frequency() / 1E6,
                strongest.aboveNoiseDb());
        }

        return String.format(java.util.Locale.US, "  The strongest signal while the tuner overloaded was one of its " +
            "own channels, %s (%.4f MHz, %.0f dB above the noise), and it is what overloads the tuner.", channel,
            strongest.frequency() / 1E6, strongest.aboveNoiseDb()) + (lowest ? "" : "  Lowering the gain costs it " +
            "nothing - check that the weakest channels on this tuner still come through.");
    }

    /**
     * Runs a call on the JavaFX application thread (the tuner editors' controls are JavaFX since ap-14) and waits for
     * its result.
     */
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
