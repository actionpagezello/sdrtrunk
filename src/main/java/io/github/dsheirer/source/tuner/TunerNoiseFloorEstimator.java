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
import io.github.dsheirer.dsp.fft.ComplexFFT;
import io.github.dsheirer.dsp.fft.ComplexFFTFactory;
import io.github.dsheirer.dsp.window.WindowFactory;
import io.github.dsheirer.dsp.window.WindowType;
import io.github.dsheirer.sample.complex.InterleavedComplexSamples;
import io.github.dsheirer.util.ThreadPool;
import java.util.Arrays;
import java.util.Iterator;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Estimates a tuner's noise floor from the tuner's sample buffers, independent of the channelizer that sources the
 * tuner's channels.  A windowed FFT with bins of about 25 kHz measures the tuner bandwidth and each bin's mean power is
 * converted to a noise power density once a second.
 *
 * A channel's noise floor is the median of the 40 usable bins nearest the channel (about +/- 500 kHz), excluding the
 * channel's own bins and their immediate neighbors.  Near a band edge, the search continues toward the band center so
 * that channels anywhere in the tuner's usable bandwidth get an estimate.  Usable bins are the tuner's usable
 * bandwidth, which is where the channel source managers place channels, minus the DC spur.  Most bins hold only noise, so the median is a robust noise estimate unless more than
 * half of the neighborhood is occupied.  The estimate is local because real tuner noise floors aren't flat: a
 * HydraSDR airband recording tilts about 6 dB across 8 MHz, which put a tuner-wide median 2 dB above the noise at one
 * end of the band.
 *
 * The noise density is in full-scale units per Hertz, where a complex tone with a magnitude of 1.0 has a power of 1.0
 * (0 dBFS).  The channelizers preserve the tuner's full scale, so the noise density applies directly to channel
 * samples.
 *
 * The estimate also gives the mean density of a channel's own bins, for the channel's signal plus noise to noise
 * ratio, and the peak sample level, which the gain optimizer uses to detect overload.  A restart discards the
 * estimate after a tuner setting change, so that the next estimate only measures buffers with the new setting.
 *
 * Measurement is on demand.  A noise density request turns it on and it turns itself off when there are no requests
 * for a few seconds.  While it's off, the tuner's buffer delivery thread only checks a flag.  While it's on, the
 * delivery thread keeps a reference to the latest buffer and a scheduled task measures a few FFT blocks from it 20
 * times a second.  The estimator never registers as a buffer listener, since that starts and stops tuner streaming.
 */
public class TunerNoiseFloorEstimator
{
    private static final Logger LOGGER = LoggerFactory.getLogger(TunerNoiseFloorEstimator.class);
    private static final double BIN_WIDTH = 25000.0;
    //Minimum size so that low sample rate tuners have enough bins for a channel neighborhood, with narrower bins
    private static final int MINIMUM_FFT_SIZE = 64;
    //Window with low sidelobes so that strong signals don't leak into the noise bins
    private static final WindowType WINDOW_TYPE = WindowType.BLACKMAN_HARRIS_7;
    private static final long PROCESSING_INTERVAL_MS = 50;
    private static final int BLOCKS_PER_INTERVAL = 8;
    private static final long ESTIMATE_INTERVAL_MS = 1000;
    private static final long REQUEST_TIMEOUT_MS = 3000;
    //Fraction of the sample rate, centered on DC, that is used when the tuner's usable bandwidth isn't known.  The
    //tuner's anti-alias filter rolls off the edges.
    private static final double DEFAULT_USABLE_BANDWIDTH_FRACTION = 0.8;
    //Bins on each side of DC that are skipped to avoid the tuner's DC spur
    private static final int DC_EXCLUSION_BINS = 1;
    //Usable bins nearest the channel that form its noise neighborhood (+/- 500 kHz at 25 kHz bins)
    private static final int NEIGHBORHOOD_BINS = 40;
    //Bins on each side of a channel's own bins that are excluded since they can hold the channel's signal
    private static final int GUARD_BINS = 1;
    //Fewest neighborhood bins for an estimate
    private static final int MINIMUM_NEIGHBORHOOD_BINS = 8;

    /**
     * Noise density of each bin, with the tuner frequency and sample rate that it was measured at.  Bins are in FFT
     * order: bin 0 is DC and bins above size / 2 are negative frequencies.
     */
    private record Estimate(long frequency, double sampleRate, double[] density, boolean[] usable, float peak,
                            long timestamp) {}

    /**
     * Noise density near a channel and the mean density of the bins that the channel occupies.
     * @param noiseDensity median density of the channel's noise neighborhood, full-scale units per Hertz
     * @param channelDensity mean density of the channel's own bins (signal plus noise), full-scale units per Hertz
     */
    public record ChannelDensity(double noiseDensity, double channelDensity)
    {
        /**
         * Ratio of the channel's signal plus noise to the noise, in dB.  A channel with no signal measures about 0 dB.
         */
        public double getSignalPlusNoiseToNoise()
        {
            return 10.0 * Math.log10(channelDensity / noiseDensity);
        }
    }

    private final LongSupplier mFrequency;
    private final DoubleSupplier mSampleRate;
    private final IntSupplier mUsableBandwidth;
    private final boolean mScheduled;
    private final AtomicReference<INativeBuffer> mLatestBuffer = new AtomicReference<>();
    private final Object mLock = new Object();
    private volatile boolean mActive;
    private volatile long mLastRequestTimestamp;
    private volatile Estimate mEstimate;
    private volatile long mEstimateCount;
    private volatile int mGeneration;
    private volatile long mLastPeakRequestTimestamp;
    private ScheduledFuture<?> mProcessingTask;

    //Measurement state, accessed only by the processing task
    private long mMeasurementFrequency;
    private double mMeasurementSampleRate;
    private ComplexFFT mFFT;
    private float[] mWindow;
    private double mWindowPower;
    private float[] mBlock;
    private int mBlockPointer;
    private double[] mBinPowerAccumulator;
    private int mAccumulatedBlocks;
    private long mMeasurementStart;
    private float mPeak;
    private int mMeasurementGeneration;

    /**
     * Constructs an instance
     * @param frequency supplier for the tuner's center frequency
     * @param sampleRate supplier for the tuner's sample rate
     * @param usableBandwidth supplier for the tuner's usable bandwidth in Hertz, or 0 or less if unknown
     */
    public TunerNoiseFloorEstimator(LongSupplier frequency, DoubleSupplier sampleRate, IntSupplier usableBandwidth)
    {
        this(frequency, sampleRate, usableBandwidth, true);
    }

    /**
     * Constructs an instance
     * @param frequency supplier for the tuner's center frequency
     * @param sampleRate supplier for the tuner's sample rate
     * @param usableBandwidth supplier for the tuner's usable bandwidth in Hertz, or 0 or less if unknown
     * @param scheduled true to measure on a scheduled task, or false for tests that call process() directly
     */
    TunerNoiseFloorEstimator(LongSupplier frequency, DoubleSupplier sampleRate, IntSupplier usableBandwidth,
                             boolean scheduled)
    {
        mFrequency = frequency;
        mSampleRate = sampleRate;
        mUsableBandwidth = usableBandwidth;
        mScheduled = scheduled;
    }

    /**
     * Receives each tuner buffer on the tuner's buffer delivery thread.  Keeps the buffer only while measuring.
     */
    public void receive(INativeBuffer buffer)
    {
        if(mActive)
        {
            mLatestBuffer.set(buffer);
        }
    }

    /**
     * Noise power density near a channel, in full-scale units per Hertz.  Turns on the measurement.  Thread safe.
     * @param frequency of the channel
     * @param bandwidth of the channel in Hertz
     * @return noise density, or NaN when there isn't an estimate yet, the tuner frequency or sample rate changed since
     * the estimate, or the channel isn't within the usable tuner bandwidth.
     */
    public double getNoiseDensity(long frequency, int bandwidth)
    {
        ChannelDensity density = getChannelDensity(frequency, bandwidth);
        return density != null ? density.noiseDensity() : Double.NaN;
    }

    /**
     * Noise density near a channel and the density of the channel's own bins.  Turns on the measurement.  Thread
     * safe.  The channel's bins are the FFT bins whose centers are within the channel's bandwidth, or the bin nearest
     * the channel when the channel is narrower than a bin.
     * @param frequency of the channel
     * @param bandwidth of the channel in Hertz
     * @return densities, or null when there isn't an estimate yet, the tuner frequency or sample rate changed since
     * the estimate, or the channel isn't within the usable tuner bandwidth.
     */
    public ChannelDensity getChannelDensity(long frequency, int bandwidth)
    {
        mLastRequestTimestamp = System.currentTimeMillis();

        if(!mActive)
        {
            start();
        }

        Estimate estimate = mEstimate;

        if(estimate == null || estimate.frequency() != mFrequency.getAsLong() ||
            estimate.sampleRate() != mSampleRate.getAsDouble())
        {
            return null;
        }

        int size = estimate.density().length;
        double binWidth = estimate.sampleRate() / size;
        //Signed bin offsets from DC of the bins that the channel overlaps
        int low = (int)Math.round((frequency - bandwidth / 2.0 - estimate.frequency()) / binWidth);
        int high = (int)Math.round((frequency + bandwidth / 2.0 - estimate.frequency()) / binWidth);
        int center = (int)Math.round((double)(frequency - estimate.frequency()) / binWidth);

        if(Math.abs(center) >= size / 2)
        {
            return null;
        }

        double[] values = new double[NEIGHBORHOOD_BINS];
        int count = 0;
        int below = low - GUARD_BINS - 1;
        int above = high + GUARD_BINS + 1;

        //Alternate outward on each side of the channel, so that a channel near a band edge continues toward the center
        while(count < NEIGHBORHOOD_BINS && (below > -size / 2 || above < size / 2))
        {
            if(below > -size / 2)
            {
                int bin = below < 0 ? below + size : below;

                if(estimate.usable()[bin])
                {
                    values[count++] = estimate.density()[bin];
                }

                below--;
            }

            if(count < NEIGHBORHOOD_BINS && above < size / 2)
            {
                int bin = above < 0 ? above + size : above;

                if(estimate.usable()[bin])
                {
                    values[count++] = estimate.density()[bin];
                }

                above++;
            }
        }

        if(count < MINIMUM_NEIGHBORHOOD_BINS)
        {
            return null;
        }

        //Bins whose centers are within the channel, or the center bin for a channel narrower than a bin
        int first = (int)Math.ceil((frequency - bandwidth / 2.0 - estimate.frequency()) / binWidth);
        int last = (int)Math.floor((frequency + bandwidth / 2.0 - estimate.frequency()) / binWidth);

        if(first > last)
        {
            first = center;
            last = center;
        }

        double channelSum = 0.0;
        int channelBins = 0;

        for(int offset = Math.max(first, -size / 2 + 1); offset <= Math.min(last, size / 2 - 1); offset++)
        {
            channelSum += estimate.density()[offset < 0 ? offset + size : offset];
            channelBins++;
        }

        if(channelBins == 0)
        {
            return null;
        }

        return new ChannelDensity(median(values, count), channelSum / channelBins);
    }

    /**
     * Center frequencies of the usable bins of the latest estimate, lowest first, for a search of the spectrum for
     * signals.  Turns on the measurement.  Thread safe.
     * @return frequencies, or null when there isn't an estimate yet or the tuner frequency or sample rate changed since
     * the estimate.
     */
    public long[] getUsableBinFrequencies()
    {
        mLastRequestTimestamp = System.currentTimeMillis();

        if(!mActive)
        {
            start();
        }

        Estimate estimate = mEstimate;

        if(estimate == null || estimate.frequency() != mFrequency.getAsLong() ||
            estimate.sampleRate() != mSampleRate.getAsDouble())
        {
            return null;
        }

        int size = estimate.density().length;
        double binWidth = estimate.sampleRate() / size;
        long[] frequencies = new long[size];
        int count = 0;

        for(int offset = -size / 2 + 1; offset < size / 2; offset++)
        {
            if(estimate.usable()[offset < 0 ? offset + size : offset])
            {
                frequencies[count++] = estimate.frequency() + Math.round(offset * binWidth);
            }
        }

        return Arrays.copyOf(frequencies, count);
    }

    /**
     * Peak sample component magnitude, max(|I|, |Q|), of the buffers measured for the latest estimate, where 1.0 is
     * full scale.  Turns on the measurement and, while requested, peak tracking over every sample of each measured
     * buffer instead of only the FFT blocks.  Thread safe.
     * @return peak, or NaN when there isn't an estimate yet or the tuner frequency or sample rate changed since it.
     */
    public double getPeak()
    {
        mLastPeakRequestTimestamp = System.currentTimeMillis();
        mLastRequestTimestamp = mLastPeakRequestTimestamp;

        if(!mActive)
        {
            start();
        }

        Estimate estimate = mEstimate;

        if(estimate == null || estimate.frequency() != mFrequency.getAsLong() ||
            estimate.sampleRate() != mSampleRate.getAsDouble())
        {
            return Double.NaN;
        }

        return estimate.peak();
    }

    /**
     * Discards the current estimate and restarts the measurement, so that the next estimate only includes buffers
     * that arrive after this call.  Used after a tuner setting change, such as gain.  Thread safe.
     */
    public void restart()
    {
        synchronized(mLock)
        {
            //Drop the held buffer before the generation changes, so that a measurement that reads the new
            //generation only sees buffers that arrived after this call
            mLatestBuffer.set(null);
            mEstimate = null;
            mGeneration++;
        }
    }

    /**
     * Count of estimates published since construction.  A change in the count means that a new estimate is
     * available.
     */
    public long getEstimateCount()
    {
        return mEstimateCount;
    }

    /**
     * Turns on the measurement.
     */
    private void start()
    {
        synchronized(mLock)
        {
            if(!mActive)
            {
                mActive = true;

                if(mScheduled)
                {
                    mProcessingTask = ThreadPool.SCHEDULED.scheduleAtFixedRate(this::processScheduled,
                        PROCESSING_INTERVAL_MS, PROCESSING_INTERVAL_MS, TimeUnit.MILLISECONDS);
                }
            }
        }
    }

    /**
     * Turns off the measurement and discards the estimate, so that a stale estimate isn't used when it turns back on.
     */
    private void stop()
    {
        synchronized(mLock)
        {
            //A request can arrive between the timeout check and here
            if(System.currentTimeMillis() - mLastRequestTimestamp <= REQUEST_TIMEOUT_MS)
            {
                return;
            }

            mActive = false;

            if(mProcessingTask != null)
            {
                mProcessingTask.cancel(false);
                mProcessingTask = null;
            }

            mLatestBuffer.set(null);
            mEstimate = null;
            mBinPowerAccumulator = null;
        }
    }

    private void processScheduled()
    {
        try
        {
            if(System.currentTimeMillis() - mLastRequestTimestamp > REQUEST_TIMEOUT_MS)
            {
                stop();
                return;
            }

            process(System.currentTimeMillis());
        }
        catch(Throwable t)
        {
            LOGGER.error("Error estimating tuner noise floor", t);
        }
    }

    /**
     * Measures a few FFT blocks from the latest buffer and updates the estimate once a second.  Package private for
     * tests, which call it directly instead of waiting for the scheduled task.
     * @param now timestamp in milliseconds
     */
    void process(long now)
    {
        int generation = mGeneration;
        INativeBuffer buffer = mLatestBuffer.getAndSet(null);

        if(buffer == null)
        {
            return;
        }

        long frequency = mFrequency.getAsLong();
        double sampleRate = mSampleRate.getAsDouble();

        if(sampleRate <= 0)
        {
            return;
        }

        if(mBinPowerAccumulator == null || frequency != mMeasurementFrequency ||
            sampleRate != mMeasurementSampleRate || generation != mMeasurementGeneration)
        {
            mMeasurementGeneration = generation;
            configure(frequency, sampleRate, now);
        }

        int blocks = 0;
        int size = mWindow.length;
        mBlockPointer = 0;
        boolean trackPeak = System.currentTimeMillis() - mLastPeakRequestTimestamp <= REQUEST_TIMEOUT_MS;
        Iterator<InterleavedComplexSamples> iterator = buffer.iteratorInterleaved();

        while((trackPeak || blocks < BLOCKS_PER_INTERVAL) && iterator.hasNext())
        {
            float[] samples = iterator.next().samples();

            if(trackPeak)
            {
                mPeak = Math.max(mPeak, peak(samples, 0, samples.length));
            }

            int pointer = 0;

            while(blocks < BLOCKS_PER_INTERVAL && pointer < samples.length)
            {
                int count = Math.min(samples.length - pointer, 2 * (size - mBlockPointer));

                if(!trackPeak)
                {
                    mPeak = Math.max(mPeak, peak(samples, pointer, count));
                }

                System.arraycopy(samples, pointer, mBlock, 2 * mBlockPointer, count);
                pointer += count;
                mBlockPointer += count / 2;

                if(mBlockPointer == size)
                {
                    measureBlock();
                    mBlockPointer = 0;
                    blocks++;
                }
            }
        }

        if(now - mMeasurementStart >= ESTIMATE_INTERVAL_MS && mAccumulatedBlocks > 0)
        {
            publish();
            mMeasurementStart = now;
        }
    }

    /**
     * Sets up the FFT for the tuner's sample rate and restarts the measurement.
     */
    private void configure(long frequency, double sampleRate, long now)
    {
        mMeasurementFrequency = frequency;
        mMeasurementSampleRate = sampleRate;
        mMeasurementStart = now;
        mEstimate = null;

        int size = getFftSize(sampleRate);

        if(mWindow == null || mWindow.length != size)
        {
            mFFT = ComplexFFTFactory.getComplexFFT(size);
            mWindow = WindowFactory.getWindow(WINDOW_TYPE, size);
            mBlock = new float[size * 2];
            double sumSquares = 0.0;

            for(float coefficient: mWindow)
            {
                sumSquares += coefficient * coefficient;
            }

            mWindowPower = sumSquares;
        }

        mBinPowerAccumulator = new double[size];
        mAccumulatedBlocks = 0;
        mPeak = 0.0f;
    }

    /**
     * Largest absolute value of the interleaved sample components in the range.
     */
    private static float peak(float[] samples, int offset, int length)
    {
        float peak = 0.0f;

        for(int x = offset; x < offset + length; x++)
        {
            peak = Math.max(peak, Math.abs(samples[x]));
        }

        return peak;
    }

    /**
     * FFT size that gives bins of about 25 kHz, or narrower bins at low sample rates, using a size that the mixed
     * radix FFT supports.
     */
    static int getFftSize(double sampleRate)
    {
        int size = Math.max(MINIMUM_FFT_SIZE, (int)Math.round(sampleRate / BIN_WIDTH));

        while(size > MINIMUM_FFT_SIZE && !ComplexFFT.isSupported(size))
        {
            size--;
        }

        return size;
    }

    /**
     * Windows the block, runs the FFT and accumulates each bin's power.
     */
    private void measureBlock()
    {
        for(int x = 0; x < mWindow.length; x++)
        {
            mBlock[2 * x] *= mWindow[x];
            mBlock[2 * x + 1] *= mWindow[x];
        }

        mFFT.forward(mBlock, 0);

        for(int bin = 0; bin < mWindow.length; bin++)
        {
            float i = mBlock[2 * bin];
            float q = mBlock[2 * bin + 1];
            mBinPowerAccumulator[bin] += i * i + q * q;
        }

        mAccumulatedBlocks++;
    }

    /**
     * Converts the accumulated bin powers to noise densities and publishes the estimate.  For white noise with variance
     * s^2 per complex sample, a windowed FFT bin has a mean power of s^2 * sum(w^2), and the noise density is s^2 / fs.
     */
    private void publish()
    {
        int size = mBinPowerAccumulator.length;
        double[] density = new double[size];
        boolean[] usable = new boolean[size];
        double scale = 1.0 / (mAccumulatedBlocks * mWindowPower * mMeasurementSampleRate);
        int usableBandwidth = mUsableBandwidth != null ? mUsableBandwidth.getAsInt() : 0;
        double usableFraction = usableBandwidth > 0 ? Math.min(1.0, usableBandwidth / mMeasurementSampleRate) :
            DEFAULT_USABLE_BANDWIDTH_FRACTION;
        double maximumOffset = size * usableFraction / 2.0;

        for(int bin = 0; bin < size; bin++)
        {
            density[bin] = mBinPowerAccumulator[bin] * scale;
            int offset = bin < (size + 1) / 2 ? bin : bin - size;
            usable[bin] = Math.abs(offset) > DC_EXCLUSION_BINS && Math.abs(offset) <= maximumOffset;
        }

        synchronized(mLock)
        {
            //Discard a measurement that a restart made stale while it was in progress
            if(mMeasurementGeneration == mGeneration)
            {
                mEstimate = new Estimate(mMeasurementFrequency, mMeasurementSampleRate, density, usable, mPeak,
                    System.currentTimeMillis());
                mEstimateCount++;
            }
        }

        Arrays.fill(mBinPowerAccumulator, 0.0);
        mAccumulatedBlocks = 0;
        mPeak = 0.0f;
    }

    /**
     * Median of the first count values.  Sorts the values.
     */
    private static double median(double[] values, int count)
    {
        Arrays.sort(values, 0, count);
        int middle = count / 2;
        return (count % 2 == 1) ? values[middle] : (values[middle - 1] + values[middle]) / 2.0;
    }

    /**
     * AP-fork (ap-13): signal-to-noise ratio of a channel in the latest measurement, for the gain check: the mean power
     * density across the channel's bins over the noise density near it (getNoiseDensity()), in dB.  This is (S+N)/N,
     * so about 0 dB with nothing on the channel.  Turns on the measurement.
     * @return the ratio and the time it was measured, or null when there is no current measurement or the channel
     * isn't within the usable bandwidth
     */
    public ChannelSnr getChannelSnr(long frequency, int bandwidth)
    {
        Estimate estimate = mEstimate;
        double noise = getNoiseDensity(frequency, bandwidth);

        if(estimate == null || Double.isNaN(noise) || noise <= 0 || estimate != mEstimate)
        {
            return null;
        }

        int size = estimate.density().length;
        double binWidth = estimate.sampleRate() / size;
        int low = (int)Math.round((frequency - bandwidth / 2.0 - estimate.frequency()) / binWidth);
        int high = (int)Math.round((frequency + bandwidth / 2.0 - estimate.frequency()) / binWidth);
        double sum = 0;
        int count = 0;

        for(int offset = low; offset <= high; offset++)
        {
            if(Math.abs(offset) < size / 2)
            {
                int bin = offset < 0 ? offset + size : offset;

                if(estimate.usable()[bin])
                {
                    sum += estimate.density()[bin];
                    count++;
                }
            }
        }

        if(count == 0)
        {
            return null;
        }

        return new ChannelSnr(10.0 * Math.log10((sum / count) / noise), estimate.timestamp());
    }

    /**
     * AP-fork: indicates that a channel can't be measured because it is at the tuner's center frequency, where the
     * bins around DC aren't used: every bin of the channel is one of them.  Chicago 2026-12-29: Cook South Control on
     * 770.46875 MHz with the tuner centered 25 kHz below it had no signal-to-noise reading, and the gain check
     * reported that the tuner had no control channel on the air.
     * @param frequency of the channel
     * @param bandwidth of the channel in Hertz
     * @return true when the latest estimate has no usable bin for the channel because of the bins excluded around DC
     */
    public boolean isAtCenter(long frequency, int bandwidth)
    {
        Estimate estimate = mEstimate;

        if(estimate == null)
        {
            return false;
        }

        int size = estimate.density().length;
        double binWidth = estimate.sampleRate() / size;
        int low = (int)Math.round((frequency - bandwidth / 2.0 - estimate.frequency()) / binWidth);
        int high = (int)Math.round((frequency + bandwidth / 2.0 - estimate.frequency()) / binWidth);

        for(int offset = low; offset <= high; offset++)
        {
            if(Math.abs(offset) > DC_EXCLUSION_BINS)
            {
                return false;
            }
        }

        return true;
    }

    /**
     * AP-fork (ap-13): channel signal-to-noise ratio in dB, measured at the timestamp
     */
    public record ChannelSnr(double snrDb, long timestamp) {}

    /**
     * AP-fork (ap-12): the latest measurement of the tuner's usable bandwidth, for the gain meter and gain check.
     * Turns on the measurement, like getNoiseDensity().
     * @return power of each usable bin (about 25 kHz wide) in dBFS and the time it was measured, or null when there is
     * no current measurement yet
     */
    public BandPowers getBandPowers()
    {
        mLastRequestTimestamp = System.currentTimeMillis();

        if(!mActive)
        {
            start();
        }

        Estimate estimate = mEstimate;

        if(estimate == null || estimate.frequency() != mFrequency.getAsLong() ||
            estimate.sampleRate() != mSampleRate.getAsDouble())
        {
            return null;
        }

        double binWidth = estimate.sampleRate() / estimate.density().length;
        int count = 0;

        for(boolean usable : estimate.usable())
        {
            if(usable)
            {
                count++;
            }
        }

        double[] powers = new double[count];
        int pointer = 0;

        for(int bin = 0; bin < estimate.density().length; bin++)
        {
            if(estimate.usable()[bin])
            {
                powers[pointer++] = 10.0 * Math.log10(Math.max(estimate.density()[bin] * binWidth, 1e-20));
            }
        }

        return new BandPowers(powers, estimate.timestamp());
    }

    /**
     * AP-fork (ap-16): the strongest signal in the tuner's usable bandwidth from the latest estimate, for the overload
     * warning: the frequency of the strongest bin and how far it is above the median (the noise floor).
     * @return strongest signal, or null when there is no current estimate
     */
    public StrongestSignal getStrongestSignal()
    {
        Estimate estimate = mEstimate;

        if(estimate == null || estimate.frequency() != mFrequency.getAsLong() ||
            estimate.sampleRate() != mSampleRate.getAsDouble())
        {
            return null;
        }

        int size = estimate.density().length;
        double binWidth = estimate.sampleRate() / size;
        java.util.List<Double> usablePowers = new java.util.ArrayList<>();
        int strongestBin = -1;
        double strongest = Double.NEGATIVE_INFINITY;

        for(int bin = 0; bin < size; bin++)
        {
            if(estimate.usable()[bin])
            {
                double power = 10.0 * Math.log10(Math.max(estimate.density()[bin] * binWidth, 1e-20));
                usablePowers.add(power);

                if(power > strongest)
                {
                    strongest = power;
                    strongestBin = bin;
                }
            }
        }

        if(strongestBin < 0)
        {
            return null;
        }

        java.util.Collections.sort(usablePowers);
        double median = usablePowers.get(usablePowers.size() / 2);
        int offset = strongestBin < (size + 1) / 2 ? strongestBin : strongestBin - size;
        long frequency = estimate.frequency() + Math.round(offset * binWidth);
        return new StrongestSignal(frequency, strongest - median, usablePowers.size());
    }

    /**
     * AP-fork (ap-16): strongest signal in the tuner's bandwidth
     * @param frequency of the strongest bin, Hz
     * @param aboveNoiseDb how far it is above the noise floor, dB
     * @param usableBins 1.1.0-ap-14: number of bins the noise floor is the median of
     */
    public record StrongestSignal(long frequency, double aboveNoiseDb, int usableBins)
    {
        /**
         * 1.1.0-ap-14: true when the signal by itself is at least as strong as all of the noise in the tuner's
         * usable bandwidth added together.  The noise floor is the power of one bin and the tuner's samples carry
         * every bin, so the noise as a whole is 10 log10(bins) above it: about 20 dB for an RTL-SDR and 25 dB for a
         * HydraSDR at 10 MSPS.  A signal below that adds less to the samples than the noise does and can't be what
         * drives the converter to full scale.  Denmark 2026-12-27, RTL 97350833: Cornish Control at 11 to 17 dB was
         * named as the cause; the transmitter that was is 49 to 55 dB above the noise.
         */
        public boolean canOverload()
        {
            return usableBins > 0 && aboveNoiseDb >= 10.0 * Math.log10(usableBins);
        }
    }

    /**
     * AP-fork (ap-12): power of each usable bin in dBFS, measured at the timestamp
     */
    public record BandPowers(double[] binPowersDb, long timestamp) {}

    /**
     * Indicates if the measurement is turned on.
     */
    public boolean isActive()
    {
        return mActive;
    }
}
