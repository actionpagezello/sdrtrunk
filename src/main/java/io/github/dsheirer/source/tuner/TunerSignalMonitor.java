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
package io.github.dsheirer.source.tuner;

import io.github.dsheirer.buffer.INativeBuffer;
import io.github.dsheirer.sample.complex.InterleavedComplexSamples;
import java.text.DecimalFormat;
import java.util.Iterator;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AP-fork (ap-12): watches a tuner's samples for overload - samples at or near the top of the tuner's range, where the
 * ADC (or the tuner's digital filter after it) clips and strong signals create false signals and a raised noise floor
 * across the band.
 *
 * The samples are already scaled so that the tuner's full scale is 1.0.  A sample is counted as at full scale when its
 * I or Q value reaches FULL_SCALE_THRESHOLD (-0.26 dBFS).  The peak sample level is also tracked, as headroom.
 *
 * Cost: one buffer is checked every CHECK_INTERVAL_MS (a quarter of a second), on the tuner's sample delivery thread,
 * which is a few hundred microseconds a second at 10 MSPS.  A gain check (setIntensive) checks every buffer.
 *
 * A summary is logged every LOG_INTERVAL_MS: a warning when at least REPORT_PERCENT of the checked samples were at full
 * scale, or the tuner itself reported an overload (RSP), otherwise nothing.
 *
 * 1.1.0-ap-14: the warning names the strongest signal measured while the samples were at full scale, over the whole
 * period, and its advice depends on how much overload there was (see advice()).
 */
public class TunerSignalMonitor
{
    private static final Logger LOG = LoggerFactory.getLogger(TunerSignalMonitor.class);
    private static final DecimalFormat PERCENT_FORMAT = new DecimalFormat("0.000");
    private static final DecimalFormat DB_FORMAT = new DecimalFormat("0.0");

    /**
     * I or Q magnitude counted as full scale: 0.97 is -0.26 dBFS.  An 8-bit RTL-SDR's top codes are 0.996.
     */
    public static final float FULL_SCALE_THRESHOLD = 0.97f;

    /**
     * Share of checked samples at full scale, in percent, at or above which the tuner is reported as overloaded.  At
     * 0.01% an occasional peak is ignored; sustained overload from a strong signal is far above it.
     */
    public static final double REPORT_PERCENT = 0.01;

    /**
     * Peak level, in dBFS, above which the meter shows little headroom left
     */
    public static final double LOW_HEADROOM_DBFS = -3.0;

    /**
     * AP-fork (ap-22): a peak above 0 dBFS means the tuner's converter clipped.  It only occurs on tuners with a real
     * (not I/Q) converter, Airspy and HydraSDR: their clipped samples are spread by the conversion to I/Q, so the
     * share of I/Q samples at full scale stays near zero while the converter is on its rails.  Denmark 2026-11-24,
     * HydraSDR RF One 35933AC7: three 5-minute periods peaked at +2.2 to +3.4 dBFS with 0.000% at full scale and
     * were logged as a normal signal level; in the gain check, Linearity 16 and 17 peaked at +1.7 and +3.4 dBFS
     * with 0.000% and 0.002% and counted as clean.
     * @param peakDbfs highest sample level
     */
    public static boolean isConverterClipping(double peakDbfs)
    {
        return !Double.isNaN(peakDbfs) && peakDbfs > 0.0;
    }

    /**
     * 1.1.0-ap-13 (moved here from the gain check in 1.1.0-ap-14): overload below this share of samples at full
     * scale, percent, is a trace.
     *
     * Denmark 2026-12-27, HydraSDR RF One 35933AC7, overloaded by Oxford County Fire, one of its own channels, 60 dB
     * above the noise.  At Linearity 13 (7 to 10% over 30 minutes) every one of Saco Valley Fire's 20 calls fell
     * inside an Oxford County Fire transmission and 17 were under a second: overload products, not traffic.  At 10
     * (0.03 to 0.05%, peaks to 1.8 dBFS) there were none in 54 transmissions, and the other channels' calls were no
     * shorter in the 5 minute periods with clipping (1 of 32 under a second) than in those without (4 of 64).
     * Nothing was measured between 0.05% and 1%, so the limit sits just above what was shown to be harmless.
     */
    public static final double TRACE_OVERLOAD_PERCENT = 0.1;
    /**
     * 1.1.0-ap-13: ... and the peak is at or below this, dBFS.  The share of samples at full scale understates a
     * converter that clips (isConverterClipping): Denmark 2026-11-24 peaked 2.2 to 3.4 dBFS with 0.000%.  The peaks
     * found harmless on 2026-12-27 were 0.3 to 1.8 dBFS.
     */
    public static final double TRACE_OVERLOAD_PEAK_DBFS = 2.0;

    static final long CHECK_INTERVAL_MS = 250;
    static final long LOG_INTERVAL_MS = 5 * 60 * 1000;
    //Period covered by the meter readings
    static final long RECENT_MS = 3000;

    private final Supplier<String> mTunerName;
    //ap-16: the strongest signal in the tuner's bandwidth in the latest spectrum measurement, or null
    private volatile Supplier<TunerNoiseFloorEstimator.StrongestSignal> mStrongestSignal = () -> null;
    //1.1.0-ap-14: puts a strongest signal in words for the overload warning, or returns null
    private volatile Function<TunerNoiseFloorEstimator.StrongestSignal,String> mStrongestSignalText = signal -> null;
    //ap-16: keeps the spectrum measurement running
    private volatile Runnable mStrongestSignalWarmUp = () -> {};
    /**
     * 1.1.0-ap-14: after samples at full scale, the strongest signal is read for this long.  The spectrum is measured
     * over a second at a time, so the measurement that holds the overload is published up to a second after it.
     */
    static final long STRONGEST_SIGNAL_SAMPLE_MS = 1500;
    private long mSampleStrongestUntil;
    //1.1.0-ap-14: the strongest signal measured while the tuner overloaded in this logging period, or null
    private TunerNoiseFloorEstimator.StrongestSignal mLogStrongest;
    //ap-10: the tuner's gain setting in words, added to each summary so a day's log shows the gain it ran at
    private volatile String mGainDescription;
    private volatile boolean mIntensive;
    private long mLastCheck;

    //Logging period
    private long mLogPeriodStart;
    private long mLogChecked;
    private long mLogClipped;
    private float mLogPeak;
    private int mLogOverloadEvents;

    //Recent readings for the meter: one slot per check, oldest overwritten
    private static final int RECENT_SLOTS = 64;
    private final long[] mSlotTime = new long[RECENT_SLOTS];
    private final long[] mSlotChecked = new long[RECENT_SLOTS];
    private final long[] mSlotClipped = new long[RECENT_SLOTS];
    private final float[] mSlotPeak = new float[RECENT_SLOTS];
    private int mSlot;
    private volatile long mLastOverloadEvent;

    //Measurement window for a gain check step
    private long mWindowChecked;
    private long mWindowClipped;
    private float mWindowPeak;
    private int mWindowOverloadEvents;

    /**
     * Constructs an instance
     * @param tunerName for log messages
     */
    public TunerSignalMonitor(Supplier<String> tunerName)
    {
        mTunerName = tunerName;
    }

    /**
     * AP-fork (ap-16): sets the source of the strongest signal added to the overload warning, so the transmitter
     * causing the overload can be found.
     *
     * 1.1.0-ap-14: the signal is read while samples are at full scale and the strongest one of the period is kept.
     * Until then one second of spectrum was read as the warning was written, which names whatever is on the air at
     * that moment.  Denmark 2026-12-27, RTL 97350833, overloaded in 21 of 21 five minute periods by a transmitter on
     * 173.7875 MHz, 51 dB above the noise, that keys up now and then: 20 of the 21 warnings named Cornish Control,
     * the tuner's own control channel at 11 to 12 dB, and said that lowering the gain would cost it nothing.
     *
     * @param strongestSignal supplies the strongest signal of the latest spectrum measurement, or null when there is
     * none
     * @param text puts a signal in words for the warning, or returns null to leave it out
     * @param warmUp keeps the spectrum measurement running; called while samples are at full scale
     */
    public void setStrongestSignal(Supplier<TunerNoiseFloorEstimator.StrongestSignal> strongestSignal,
                                   Function<TunerNoiseFloorEstimator.StrongestSignal,String> text, Runnable warmUp)
    {
        mStrongestSignal = strongestSignal != null ? strongestSignal : () -> null;
        mStrongestSignalText = text != null ? text : signal -> null;
        mStrongestSignalWarmUp = warmUp != null ? warmUp : () -> {};
    }

    /**
     * AP-fork (ap-10): sets the tuner's gain setting in words, which is added to each summary.  Set by the tuner
     * manager's gain log once a minute, so the summary never asks the tuner itself.
     * @param gainDescription for example "16.6 dB", or null when unknown
     */
    public void setGainDescription(String gainDescription)
    {
        mGainDescription = gainDescription;
    }

    /**
     * AP-fork (ap-10): the gain setting last set, or null
     */
    public String getGainDescription()
    {
        return mGainDescription;
    }

    /**
     * AP-fork (ap-10): the gain part of a summary: ", gain 16.6 dB", or nothing when the gain isn't known
     */
    static String gainSuffix(String gainDescription)
    {
        return gainDescription != null && !gainDescription.isEmpty() ? ", gain " + gainDescription : "";
    }

    /**
     * Receives a tuner buffer.  Called on the tuner's sample delivery thread.
     */
    public void receive(INativeBuffer buffer)
    {
        receive(buffer, System.currentTimeMillis());
    }

    void receive(INativeBuffer buffer, long now)
    {
        if(!mIntensive && now - mLastCheck < CHECK_INTERVAL_MS)
        {
            return;
        }

        mLastCheck = now;
        long checked = 0;
        long clipped = 0;
        float peak = 0;
        Iterator<InterleavedComplexSamples> iterator = buffer.iteratorInterleaved();

        while(iterator.hasNext())
        {
            float[] samples = iterator.next().samples();

            for(int x = 0; x < samples.length; x += 2)
            {
                float i = Math.abs(samples[x]);
                float q = Math.abs(samples[x + 1]);
                float max = Math.max(i, q);

                if(max > peak)
                {
                    peak = max;
                }

                if(max >= FULL_SCALE_THRESHOLD)
                {
                    clipped++;
                }
            }

            checked += samples.length / 2;
        }

        record(checked, clipped, peak, now);
    }

    synchronized void record(long checked, long clipped, float peak, long now)
    {
        if(mLogPeriodStart == 0)
        {
            mLogPeriodStart = now;
        }

        //ap-12: a gain check's samples are measured at settings that aren't the tuner's own - they stay out of the
        //5-minute log and the history
        if(!mIntensive)
        {
            mLogChecked += checked;
            mLogClipped += clipped;
            mLogPeak = Math.max(mLogPeak, peak);
            addHistory(checked, clipped, peak, 0, now);

            //1.1.0-ap-14: a peak above full scale is a converter that clips with no sample counted (ap-22)
            if(clipped > 0 || peak > 1.0f)
            {
                mSampleStrongestUntil = now + STRONGEST_SIGNAL_SAMPLE_MS;
            }

            if(now <= mSampleStrongestUntil)
            {
                sampleStrongestSignal();
            }
        }

        mSlot = (mSlot + 1) % RECENT_SLOTS;
        mSlotTime[mSlot] = now;
        mSlotChecked[mSlot] = checked;
        mSlotClipped[mSlot] = clipped;
        mSlotPeak[mSlot] = peak;

        mWindowChecked += checked;
        mWindowClipped += clipped;
        mWindowPeak = Math.max(mWindowPeak, peak);

        if(now - mLogPeriodStart >= LOG_INTERVAL_MS)
        {
            logPeriod(now);
        }
    }

    /**
     * 1.1.0-ap-14: reads the strongest signal of the latest spectrum measurement and keeps it when it is the strongest
     * seen while the tuner overloaded, for this logging period and for the history.  Keeps the measurement running.
     */
    private void sampleStrongestSignal()
    {
        TunerNoiseFloorEstimator.StrongestSignal signal = null;

        try
        {
            mStrongestSignalWarmUp.run();
            signal = mStrongestSignal.get();
        }
        catch(RuntimeException e)
        {
            //The warning is written without the strongest signal
        }

        if(signal == null)
        {
            return;
        }

        if(mLogStrongest == null || signal.aboveNoiseDb() > mLogStrongest.aboveNoiseDb())
        {
            mLogStrongest = signal;
        }

        long[] bucket = mHistory.peekLast();

        //Kept in the minute's bucket as thousandths of a dB; a bin count of 0 means none
        if(bucket != null && (bucket[7] == 0 || signal.aboveNoiseDb() * 1000 > bucket[6]))
        {
            bucket[5] = signal.frequency();
            bucket[6] = Math.round(signal.aboveNoiseDb() * 1000);
            bucket[7] = Math.max(1, signal.usableBins());
        }
    }

    /**
     * Records an overload reported by the tuner itself (RSP power overload event)
     */
    public synchronized void overloadEvent()
    {
        long now = System.currentTimeMillis();
        mWindowOverloadEvents++;
        mLastOverloadEvent = now;

        if(!mIntensive)
        {
            mLogOverloadEvents++;
            addHistory(0, 0, 0, 1, now);
            //1.1.0-ap-14: the strongest signal is read with the samples that follow
            mSampleStrongestUntil = now + STRONGEST_SIGNAL_SAMPLE_MS;
        }
    }

    //ap-12: history at the tuner's current gain setting, one bucket per minute, for the gain check
    static final long HISTORY_MS = 30 * 60 * 1000;
    private static final long BUCKET_MS = 60 * 1000;
    private final java.util.ArrayDeque<long[]> mHistory = new java.util.ArrayDeque<>();
    private long mHistoryStart;

    private void addHistory(long checked, long clipped, float peak, int events, long now)
    {
        if(mHistoryStart == 0)
        {
            mHistoryStart = now;
        }

        long bucket = now / BUCKET_MS;
        long[] last = mHistory.peekLast();

        if(last == null || last[0] != bucket)
        {
            //1.1.0-ap-14: 5 to 7 hold the strongest signal while overloaded (sampleStrongestSignal)
            last = new long[]{bucket, 0, 0, 0, 0, 0, 0, 0};
            mHistory.addLast(last);
        }

        last[1] += checked;
        last[2] += clipped;
        //Peak kept in millionths of full scale
        last[3] = Math.max(last[3], (long)(peak * 1_000_000));
        last[4] += events;

        while(!mHistory.isEmpty() && mHistory.peekFirst()[0] < bucket - HISTORY_MS / BUCKET_MS)
        {
            mHistory.removeFirst();
        }
    }

    /**
     * ap-12: forgets the history, because the tuner's gain setting changed.  Called when the user or the gain check
     * changes the setting.
     */
    public synchronized void markSettingChange()
    {
        mHistory.clear();
        mHistoryStart = 0;
    }

    /**
     * ap-12: readings at the current gain setting over up to the last 30 minutes (gain check samples excluded)
     */
    public synchronized History getHistory()
    {
        return getHistory(System.currentTimeMillis());
    }

    synchronized History getHistory(long now)
    {
        long checked = 0;
        long clipped = 0;
        long peak = 0;
        int events = 0;
        long earliest = now / BUCKET_MS - HISTORY_MS / BUCKET_MS;
        long[] strongest = null;

        for(long[] bucket : mHistory)
        {
            if(bucket[0] >= earliest)
            {
                checked += bucket[1];
                clipped += bucket[2];
                peak = Math.max(peak, bucket[3]);
                events += bucket[4];

                if(bucket[7] > 0 && (strongest == null || bucket[6] > strongest[6]))
                {
                    strongest = bucket;
                }
            }
        }

        long covered = mHistoryStart == 0 ? 0 : Math.min(HISTORY_MS, now - mHistoryStart);
        Reading reading = new Reading(checked, checked > 0 ? 100.0 * clipped / checked : 0.0,
            checked > 0 ? toDb(peak / 1_000_000f) : Double.NaN, events);
        return new History(reading, covered, strongest == null ? null :
            new TunerNoiseFloorEstimator.StrongestSignal(strongest[5], strongest[6] / 1000.0, (int)strongest[7]));
    }

    /**
     * ap-12: readings at the current gain setting
     * @param reading over the period
     * @param coveredMs length of the period, up to 30 minutes
     * @param strongestWhileOverloaded 1.1.0-ap-14: the strongest signal measured while the tuner overloaded during
     * the period, or null when it didn't overload or nothing was measured then
     */
    public record History(Reading reading, long coveredMs,
                          TunerNoiseFloorEstimator.StrongestSignal strongestWhileOverloaded)
    {
        /**
         * Constructs a history without a strongest signal
         */
        public History(Reading reading, long coveredMs)
        {
            this(reading, coveredMs, null);
        }
    }

    private void logPeriod(long now)
    {
        double percent = mLogChecked > 0 ? 100.0 * mLogClipped / mLogChecked : 0.0;
        long minutes = Math.max(1, Math.round((now - mLogPeriodStart) / 60000.0));

        //ap-22: a peak above 0 dBFS is overload whatever the share of samples at full scale
        if(isReportable(percent) || mLogOverloadEvents > 0 || mLogPeak > 1.0f)
        {
            StringBuilder sb = new StringBuilder();
            sb.append("Tuner [").append(mTunerName.get()).append("] overload over the last ").append(minutes)
                .append(" minutes: ").append(PERCENT_FORMAT.format(percent)).append("% of samples at full scale, peak ")
                .append(DB_FORMAT.format(toDb(mLogPeak))).append(" dBFS");

            if(mLogOverloadEvents > 0)
            {
                sb.append(", ").append(mLogOverloadEvents).append(" overload events from the tuner");
            }

            //ap-16: peaks above 0 dBFS only occur on tuners with a real (not I/Q) ADC, Airspy and HydraSDR, when the
            //ADC itself clips
            if(mLogPeak > 1.0f)
            {
                sb.append(" (above 0 dBFS: the tuner's converter is clipping)");
            }

            //1.1.0-ap-14: the strongest signal measured while the samples were at full scale
            String strongest = null;

            try
            {
                strongest = mLogStrongest != null ? mStrongestSignalText.apply(mLogStrongest) : null;
            }
            catch(RuntimeException e)
            {
                //Leave it out
            }

            if(strongest != null)
            {
                sb.append(", strongest signal while overloaded ").append(strongest);
            }

            sb.append(gainSuffix(mGainDescription));
            sb.append(advice(new Reading(mLogChecked, percent, toDb(mLogPeak), mLogOverloadEvents)));
            LOG.warn(sb.toString());
        }
        else if(LOG.isDebugEnabled())
        {
            LOG.debug("Tuner [" + mTunerName.get() + "] signal level over the last " + minutes + " minutes: " +
                PERCENT_FORMAT.format(percent) + "% of samples at full scale, peak " +
                DB_FORMAT.format(toDb(mLogPeak)) + " dBFS" + gainSuffix(mGainDescription));
        }

        mLogPeriodStart = now;
        mLogChecked = 0;
        mLogClipped = 0;
        mLogPeak = 0;
        mLogOverloadEvents = 0;
        mLogStrongest = null;
    }

    /**
     * 1.1.0-ap-14: what the overload warning tells the user to do.  A trace needs nothing done (Reading.isTrace).
     * Anything more asks for less gain, and says what to do when there is none to take away: until now every warning
     * ended "reduce the gain", also for a trace and for a tuner at its lowest setting (Denmark 2026-12-27, RTL
     * 97350833 at 0.0 dB, 21 warnings in a row).
     * @param period readings of the logging period
     * @return the end of the warning
     */
    static String advice(Reading period)
    {
        if(period.isTrace())
        {
            return " - a trace: no need to reduce the gain for this alone";
        }

        return " - reduce the gain if it can go lower (Gain Check in the tuner panel finds a setting); at the lowest " +
            "gain a filter or attenuator ahead of the tuner is the cure";
    }

    /**
     * Indicates if a share of samples at full scale is reported as overload
     * @param percent of samples at full scale
     */
    public static boolean isReportable(double percent)
    {
        return percent >= REPORT_PERCENT;
    }

    /**
     * Checks every buffer instead of one every quarter second, for a gain check.  Turn it off afterwards.
     */
    public void setIntensive(boolean intensive)
    {
        mIntensive = intensive;
    }

    /**
     * Indicates a gain check is running on this tuner
     */
    public boolean isIntensive()
    {
        return mIntensive;
    }

    /**
     * Starts a new measurement window (gain check step)
     */
    public synchronized void startWindow()
    {
        mWindowChecked = 0;
        mWindowClipped = 0;
        mWindowPeak = 0;
        mWindowOverloadEvents = 0;
    }

    /**
     * Readings since startWindow()
     */
    public synchronized Reading getWindowReading()
    {
        return new Reading(mWindowChecked, mWindowChecked > 0 ? 100.0 * mWindowClipped / mWindowChecked : 0.0,
            mWindowChecked > 0 ? toDb(mWindowPeak) : Double.NaN, mWindowOverloadEvents);
    }

    /**
     * Readings over the last few seconds, for the meter
     */
    public synchronized Reading getRecentReading()
    {
        return getRecentReading(System.currentTimeMillis());
    }

    synchronized Reading getRecentReading(long now)
    {
        long checked = 0;
        long clipped = 0;
        float peak = 0;

        for(int x = 0; x < RECENT_SLOTS; x++)
        {
            if(mSlotTime[x] > 0 && now - mSlotTime[x] <= RECENT_MS)
            {
                checked += mSlotChecked[x];
                clipped += mSlotClipped[x];
                peak = Math.max(peak, mSlotPeak[x]);
            }
        }

        int events = mLastOverloadEvent > 0 && now - mLastOverloadEvent <= RECENT_MS ? 1 : 0;
        return new Reading(checked, checked > 0 ? 100.0 * clipped / checked : 0.0,
            checked > 0 ? toDb(peak) : Double.NaN, events);
    }

    static double toDb(float magnitude)
    {
        return magnitude > 0 ? 20.0 * Math.log10(magnitude) : -120.0;
    }

    /**
     * Signal level readings
     * @param samplesChecked number of samples the readings come from (0 for none)
     * @param clippedPercent share of samples at full scale, in percent
     * @param peakDbfs highest sample level in dBFS, or NaN with no samples
     * @param overloadEvents overloads reported by the tuner itself
     */
    public record Reading(long samplesChecked, double clippedPercent, double peakDbfs, int overloadEvents)
    {
        /**
         * Indicates overload: samples at full scale at the reporting level, a peak above 0 dBFS (ap-22), or an
         * overload reported by the tuner
         */
        public boolean isOverloaded()
        {
            return isClipping() || overloadEvents > 0;
        }

        /**
         * ap-22: the samples themselves show the overload - enough of them at full scale, or a peak above 0 dBFS
         */
        public boolean isClipping()
        {
            return isReportable(clippedPercent) || isConverterClipping(peakDbfs);
        }

        /**
         * 1.1.0-ap-13 (here since 1.1.0-ap-14): the overload is a trace: samples at full scale or a converter that
         * clipped, a small share of them (TRACE_OVERLOAD_PERCENT), a peak barely over (TRACE_OVERLOAD_PEAK_DBFS),
         * and no overload reported by the tuner itself (those have their own rule in the gain check, ap-16).
         */
        public boolean isTrace()
        {
            return isClipping() && overloadEvents == 0 && clippedPercent < TRACE_OVERLOAD_PERCENT &&
                (Double.isNaN(peakDbfs) || peakDbfs <= TRACE_OVERLOAD_PEAK_DBFS);
        }

        /**
         * Indicates little headroom left, without overload
         */
        public boolean isLowHeadroom()
        {
            return !isOverloaded() && !Double.isNaN(peakDbfs) && peakDbfs >= LOW_HEADROOM_DBFS;
        }
    }
}
