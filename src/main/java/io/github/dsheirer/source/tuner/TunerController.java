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
import io.github.dsheirer.buffer.INativeBufferProvider;
import io.github.dsheirer.settings.Settings;
import io.github.dsheirer.record.RecorderFactory;
import io.github.dsheirer.record.wave.IRecordingStatusListener;
import io.github.dsheirer.record.wave.NativeBufferWaveRecorder;
import io.github.dsheirer.sample.Broadcaster;
import io.github.dsheirer.sample.Listener;
import io.github.dsheirer.source.ISourceEventListener;
import io.github.dsheirer.source.ISourceEventProcessor;
import io.github.dsheirer.source.SourceEvent;
import io.github.dsheirer.source.SourceEventListenerToProcessorAdapter;
import io.github.dsheirer.source.SourceException;
import io.github.dsheirer.source.tuner.channel.TunerChannel;
import io.github.dsheirer.source.tuner.configuration.TunerConfiguration;
import io.github.dsheirer.source.tuner.frequency.FrequencyController;
import io.github.dsheirer.source.tuner.gain.GainLadder;
import io.github.dsheirer.source.tuner.frequency.FrequencyController.Tunable;
import io.github.dsheirer.source.tuner.frequency.TunerFrequencyErrorManager;
import java.text.DecimalFormat;
import java.util.SortedSet;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Base tuner controller implementation.
 */
public abstract class TunerController implements Tunable, ISourceEventProcessor, ISourceEventListener,
        INativeBufferProvider, Listener<INativeBuffer>, ITunerErrorListener
{
    private final static Logger mLog = LoggerFactory.getLogger(TunerController.class);

    //Protects access to the native buffer broadcaster for adding, removing or checking for listener count.
    private ReentrantLock mBufferListenerLock = new ReentrantLock();
    private ReentrantLock mLock = new ReentrantLock();
    protected Broadcaster<INativeBuffer> mNativeBufferBroadcaster = new Broadcaster();
    private volatile boolean mChannelRotationHeld;
    private volatile boolean mFrequencyHeld;
    private final TunerNoiseFloorEstimator mNoiseFloorEstimator = new TunerNoiseFloorEstimator(this::getFrequency,
        this::getSampleRate, this::getUsableBandwidth);
    //AP-fork (ap-12): overload detection
    private final TunerSignalMonitor mSignalMonitor = new TunerSignalMonitor(this::getSampleDropMonitorTunerName);
    protected FrequencyController mFrequencyController;
    private int mMiddleUnusableHalfBandwidth;
    private int mMeasuredFrequencyError;
    private double mUsableBandwidthPercentage;
    private SourceEventListenerToProcessorAdapter mSourceEventListener;
    private NativeBufferWaveRecorder mRecorder;
    private ITunerErrorListener mTunerErrorListener;
    private static final DecimalFormat DF = new DecimalFormat("0.000");
    protected TunerFrequencyErrorManager mTunerFrequencyErrorManager;
    private final SampleDropMonitor mSampleDropMonitor;
    private volatile String mSampleDropMonitorTunerName;

    /**
     * AP-fork: the Tuner that owns this controller, registered by {@link Tuner}'s constructor so that log
     * lines emitted from controller level can name the physical device. Null until then.
     */
    private Tuner mTuner;

    /**
     * Abstract tuner controller class.  The tuner controller manages frequency bandwidth and currently tuned channels
     * that are being fed samples from the tuner.
     * @param tunerErrorListener to monitor errors produced from this tuner controller
     */
    public TunerController(ITunerErrorListener tunerErrorListener)
    {
        mTunerErrorListener = tunerErrorListener;
        mFrequencyController = new FrequencyController(this);
        mSourceEventListener = new SourceEventListenerToProcessorAdapter(this);
        mTunerFrequencyErrorManager = new TunerFrequencyErrorManager(this);
        mSampleDropMonitor = isSampleDropMonitorSupported() ? new SampleDropMonitor(this::getSampleDropMonitorTunerName,
                this::getSampleRate) : null;
        //AP-fork (ap-16): the overload warning names the strongest signal in the tuner's bandwidth
        //1.1.0-ap-14: the one measured while the tuner overloaded
        mSignalMonitor.setStrongestSignal(mNoiseFloorEstimator::getStrongestSignal, this::describeStrongestSignal,
            mNoiseFloorEstimator::getBandPowers);
    }

    /**
     * AP-fork (ap-17): names the channel on this tuner at a frequency (within half a 25 kHz channel), or returns null.
     * Set by the tuner manager's channel log once a minute.
     */
    private volatile java.util.function.LongFunction<String> mChannelNameLookup = frequency -> null;

    /**
     * AP-fork (ap-17): sets the lookup that names this tuner's channel at a frequency
     */
    public void setChannelNameLookup(java.util.function.LongFunction<String> lookup)
    {
        mChannelNameLookup = lookup != null ? lookup : frequency -> null;
    }

    /**
     * AP-fork (ap-17): the channel on this tuner at the frequency, or null
     */
    public String getChannelNameAt(long frequency)
    {
        return mChannelNameLookup.apply(frequency);
    }

    /**
     * AP-fork (ap-16, ap-17): describes a strongest signal in the tuner's bandwidth for the overload warning, and
     * names it when it is one of this tuner's own channels.
     *
     * 1.1.0-ap-14: the channel is said to lose nothing from less gain only when the signal is strong enough to be
     * what overloads the tuner (StrongestSignal.canOverload); a weaker one is named and nothing more.
     * @param strongest signal, or null
     * @return description or null
     */
    public String describeStrongestSignal(TunerNoiseFloorEstimator.StrongestSignal strongest)
    {
        return describeStrongestSignal(strongest, strongest != null ? getChannelNameAt(strongest.frequency()) : null);
    }

    /**
     * 1.1.0-ap-14: describes a strongest signal
     * @param strongest signal, or null
     * @param channel name of the tuner's channel at the signal's frequency, or null
     */
    static String describeStrongestSignal(TunerNoiseFloorEstimator.StrongestSignal strongest, String channel)
    {
        if(strongest == null)
        {
            return null;
        }

        String text = String.format(java.util.Locale.US, "%.4f MHz, %.0f dB above the noise",
            strongest.frequency() / 1E6, strongest.aboveNoiseDb());

        if(channel != null && strongest.canOverload())
        {
            text += " (" + channel + ", one of this tuner's channels: it is strong enough that lowering the gain " +
                "costs it nothing - the weaker channels decide how low to go)";
        }
        else if(channel != null)
        {
            text += " (" + channel + ", one of this tuner's channels)";
        }

        return text;
    }

    /**
     * Indicates if the tuner's sample stream should be monitored for dropped samples by counting the samples delivered
     * against the sample rate.  Override to disable for sources that aren't real-time (ie recordings) or for tuners
     * that detect dropped samples from hardware sample counters or timestamps.
     *
     * Note: invoked from this class's constructor, so overrides must not depend on subclass state.
     * @return true to monitor (default).
     */
    protected boolean isSampleDropMonitorSupported()
    {
        return true;
    }

    /**
     * Sets the tuner name used when logging dropped sample warnings.
     * @param tunerName to log
     */
    public void setSampleDropMonitorTunerName(String tunerName)
    {
        mSampleDropMonitorTunerName = tunerName;
    }

    /**
     * Tuner name for dropped sample warnings: the name set by the tuner, or the tuner type.
     */
    private String getSampleDropMonitorTunerName()
    {
        String name = mSampleDropMonitorTunerName;
        return name != null ? name : String.valueOf(getTunerType());
    }

    /**
     * AP-fork: registers the owning Tuner. Called by {@link Tuner}'s constructor.
     *
     * @param tuner that owns this controller
     */
    void setTuner(Tuner tuner)
    {
        mTuner = tuner;
    }

    /**
     * AP-fork: a label identifying this tuner in log lines, preferring the device name - which carries the
     * serial number, e.g. "RSP1B SER#24050F5260" - over the controller class name.
     *
     * <p>The class name alone is not an identity: a machine with four RTL-2832 dongles produced four
     * streams of frequency-error reports all labelled "RTL2832TunerController", so a fleet-wide PPM audit
     * could not tell which physical dongle was off. A Daly dongle running at 10 PPM (about 4.8 kHz at
     * 483 MHz) was found by hand for exactly this reason.
     *
     * <p>Resolved lazily rather than cached at construction: this controller is built before the Tuner
     * that wraps it, and {@code getPreferredName()} is abstract, so it is not safe to call until the
     * subclass is fully constructed. Falls back to the class name whenever the name is not yet available.
     *
     * @return device name with serial where available, otherwise the controller class name
     */
    public String getTunerLabel()
    {
        Tuner tuner = mTuner;

        if(tuner != null)
        {
            try
            {
                String name = tuner.getPreferredName();

                if(name != null && !name.isEmpty())
                {
                    return name;
                }
            }
            catch(Exception e)
            {
                //Fall through to the class name - the tuner is not yet able to name itself.
            }
        }

        return getClass().getSimpleName();
    }

    /**
     * Lock for controlling configuration access to this tuner controller and any embedded tuner to ensure that
     * configuration changes happen atomically.  There are at least two threads that can touch this controller:
     *
     * A: channel processing that changes the center tuned frequency and frequency correction.
     * B: user ui thread that can touch any of the frequency correction and gain controls.
     *
     * Generally, we'll lock on each of the primary configuration change points - getter and setter for:
     *      Frequency
     *      Frequency Correction
     *      Sample Rate
     *      Gain Controls
     *
     * @return lock for controlling access to tuner controller and em
     */
    public ReentrantLock getLock()
    {
        return mLock;
    }

    /**
     * Auto-PPM Tuner frequency error manager.  Works in tandem with the ChannelFrequencyErrorManager instance in each
     * of the child tuner channel sources to receive feedback from the primary channel decoder of frequency correction
     * needed to align the signal within the channel.  When enabled, this manager automatically updates the tuner's PPM
     * value from the average residual error across each of the allocated channels.
     *
     * Note: each channel will independently correct any residual error after the tuner makes adjustements.
     * @return tuner frequency error manager
     */
    public TunerFrequencyErrorManager getTunerFrequencyErrorManager()
    {
        return mTunerFrequencyErrorManager;
    }

    /**
     * Updates the frequency controller with the new minimum and maximum values.
     * @param minimum frequency Hertz
     * @param maximum frequency Hertz
     */
    public void setFrequencyExtents(long minimum, long maximum)
    {
        mFrequencyController.setMinimumFrequency(minimum);
        mFrequencyController.setMaximumFrequency(maximum);
    }

    protected void dispose()
    {
        mTunerFrequencyErrorManager.dispose();
        mNativeBufferBroadcaster.clear();
        mFrequencyController.dispose();
        mSourceEventListener.dispose();
        mTunerErrorListener = null;
    }

    /**
     * Perform startup operations
     * @throws SourceException if there is an error that makes this tuner controller unusable
     */
    public abstract void start() throws SourceException;

    /**
     * Perform shutdown and disposal operations.
     *
     * Note: implementation should notify any native buffer listeners that we're shutting down.
     */
    public abstract void stop();

    /**
     * Tuner type for this controller
     */
    public abstract TunerType getTunerType();

    /**
     * Sets an unrecoverable error for this tuner controller that will be handled by the listener
     * @param errorMessage to set
     */
    @Override
    public void setErrorMessage(String errorMessage)
    {
        if(mTunerErrorListener != null)
        {
            mTunerErrorListener.setErrorMessage(errorMessage);
        }
    }

    /**
     * Indicates that the tuner has been removed from the system and requests the listener to process the cleanup.
     */
    @Override
    public void tunerRemoved()
    {
        //Request parent tuner process the shutdown and cleanup
        if(mTunerErrorListener != null)
        {
            mTunerErrorListener.tunerRemoved();
        }
    }

    /**
     * Number of samples contained in each complex buffer provided by this tuner.
     *
     * @return number of complex sample in each buffer.
     */
    public abstract int getBufferSampleCount();

    /**
     * Duration in milliseconds for each sample buffer provided by this tuner
     */
    public long getBufferDuration()
    {
        return (long)(1000.0 / (getSampleRate() / (double)getBufferSampleCount()));
    }

    /**
     * Implements the ISourceEventListener interface to receive requests from sample consumers
     */
    @Override
    public Listener<SourceEvent> getSourceEventListener()
    {
        return mSourceEventListener;
    }

    /**
     * Applies the settings in the tuner configuration.
     *
     * AP-fork (ap-15.11.5): the frequency range is applied first and a saved centre frequency outside it is moved
     * inside before tuning, and no step here throws, so a subclass that calls super.apply() still applies its sample
     * rate and gain.  Baker 2026-11-04: two RTL-2832s had a range set while running (Port 6.2 150-170 MHz while tuned
     * to 483.5125 MHz; Port 6.1.1 from 150 MHz while tuned to 101.1 MHz).  On the next start the frequency correction
     * step re-tuned the saved frequency against the new range, threw, and the tuners ran without their gain settings.
     */
    public void apply(TunerConfiguration config) throws SourceException
    {
        String tuner = getTunerType() + " " + config.getUniqueID();
        long minimum = config.getMinimumFrequency();
        long maximum = config.getMaximumFrequency();

        if(minimum > 0 && maximum > 0 && minimum >= maximum)
        {
            mLog.warn("Tuner [" + tuner + "] frequency range minimum [" + minimum + "] is not below the " +
                    "maximum [" + maximum + "] - range ignored");
        }
        else
        {
            if(minimum > 0)
            {
                setMinimumFrequency(minimum);
            }
            if(maximum > 0)
            {
                setMaximumFrequency(maximum);
            }
        }

        long saved = config.getFrequency();
        long frequency = moveIntoRange(saved, getMinimumFrequency(), getMaximumFrequency(), getUsableHalfBandwidth());

        if(frequency != saved)
        {
            mLog.warn("Tuner [" + tuner + "] saved frequency [" + saved + "] is outside its frequency " +
                    "range [" + getMinimumFrequency() + "-" + getMaximumFrequency() + "] - moved to [" + frequency + "]");
            config.setFrequency(frequency);
        }

        //Set the frequency from the config.  If the config frequency generates an error, try setting the default
        //frequency before we give up on the tuner as having an error.
        try
        {
            setFrequency(frequency);
        }
        catch(Exception e)
        {
            mLog.warn("Unable to restore previous frequency [" + frequency + "] trying default frequency");

            if(frequency != TunerConfiguration.DEFAULT_FREQUENCY && canTune(TunerConfiguration.DEFAULT_FREQUENCY))
            {
                try
                {
                    setFrequency(TunerConfiguration.DEFAULT_FREQUENCY);
                    //If we're successful to here, update the config with the default frequency.
                    config.setFrequency(TunerConfiguration.DEFAULT_FREQUENCY);
                }
                catch(Exception e2)
                {
                    mLog.error("Tuner [" + tuner + "] unable to set the default frequency [" +
                            TunerConfiguration.DEFAULT_FREQUENCY + "] - continuing with the other settings", e2);
                }
            }
            else
            {
                mLog.error("Tuner [" + tuner + "] unable to set frequency [" + frequency + "] - continuing " +
                        "with the other settings", e);
            }
        }

        try
        {
            setFrequencyCorrection(config.getFrequencyCorrection());
        }
        catch(Exception e)
        {
            mLog.error("Tuner [" + tuner + "] unable to apply frequency correction [" +
                    config.getFrequencyCorrection() + "] - continuing with the other settings", e);
        }

        getTunerFrequencyErrorManager().setEnabled(config.getAutoPPMCorrectionEnabled());
    }

    /**
     * AP-fork (ap-15.11.5): moves a centre frequency inside a frequency range.  A frequency below the range moves to
     * minimum + half bandwidth and one above it to maximum - half bandwidth, so the usable band sits inside the range;
     * when the bandwidth is unknown or the range is narrower than the bandwidth it moves to the middle of the range.
     * @param frequency to check
     * @param minimum of the range
     * @param maximum of the range
     * @param halfBandwidth usable half bandwidth (0 or less when unknown)
     * @return frequency unchanged when it is inside the range, otherwise the moved frequency
     */
    static long moveIntoRange(long frequency, long minimum, long maximum, long halfBandwidth)
    {
        if(minimum >= maximum || (minimum <= frequency && frequency <= maximum))
        {
            return frequency;
        }

        long half = Math.max(0, halfBandwidth);

        //AP-fork (ap-16.0): an RSP applies its sample rate after this, so its bandwidth is still unknown here - use
        //the middle of the range rather than an edge (Baker 2026-11-07: RSP1B moved to exactly 160 MHz)
        if(half == 0 || maximum - minimum < 2 * half)
        {
            return minimum + (maximum - minimum) / 2;
        }

        return frequency < minimum ? minimum + half : maximum - half;
    }

    /**
     * Responds to requests to set the frequency
     */
    @Override
    public void process(SourceEvent sourceEvent ) throws SourceException
    {
        switch(sourceEvent.getEvent())
        {
            case REQUEST_FREQUENCY_CHANGE:
                setFrequency( sourceEvent.getValue().longValue() );
                break;
            case REQUEST_START_SAMPLE_STREAM:
                if(sourceEvent.getSource() instanceof Listener)
                {
                    addBufferListener((Listener<INativeBuffer>)sourceEvent.getSource());
                }
                break;
            case REQUEST_STOP_SAMPLE_STREAM:
                if(sourceEvent.getSource() instanceof Listener)
                {
                    removeBufferListener((Listener<INativeBuffer>)sourceEvent.getSource());
                }
                break;
            default:
                mLog.error("Ignoring unrecognized source event: " + sourceEvent.getEvent().name() + " from [" +
                    sourceEvent.getSource().getClass() + "]" );
        }
    }

    /**
     * Indicates if the sample rate control is locked by another process.  User interface controls should monitor source
     * events and check the locked state via this method to correctly render the enabled state of the sample rate control.
     *
     * @return true if the tuner controller is locked.
     */
    public boolean isLockedSampleRate()
    {
        //Note: this access is not protected by the mFrequencyControllerLock
        return mFrequencyController.isSampleRateLocked();
    }

    /**
     * Sets the sample rate locked state to the locked argument value.  This should only be changed by a downstream
     * consumer of samples to prevent users or other processes from modifying the sample rate of the tuner while
     * processing samples.
     *
     * @param locked true to indicate the tuner controller is in a locked state, otherwise false.
     */
    public void setLockedSampleRate(boolean locked)
    {
        try
        {
            //Note: this access is not protected by the mFrequencyControllerLock
            mFrequencyController.setSampleRateLocked(locked);
        }
        catch(SourceException se)
        {
            mLog.error("Couldn't set frequency controller locked state to: " + locked);
        }
    }

    public int getBandwidth()
    {
        //Note: this access is not protected by the mFrequencyControllerLock
        return mFrequencyController.getBandwidth();
    }

    /**
     * Sets the center frequency of the local oscillator.
     *
     * @param frequency in hertz
     * @throws SourceException - if the tuner has any issues, or the frequency is held and the frequency changes
     */
    public void setFrequency(long frequency) throws SourceException
    {
        if(mFrequencyHeld && frequency != getFrequency())
        {
            throw new SourceException("The tuner frequency is held while the gain optimizer measures the tuner");
        }

        try
        {
            getLock().lock();
            mFrequencyController.setFrequency(frequency);
        }
        finally
        {
            getLock().unlock();
        }
    }

    /**
     * Gets the center frequency of the local oscillator
     *
     * @return frequency in hertz
     */
    public long getFrequency()
    {
        return mFrequencyController.getFrequency();
    }

    @Override
    public boolean canTune(long frequency)
    {
        boolean canTune;

        try
        {
            getLock().lock();
            canTune = mFrequencyController.canTune(frequency);
        }
        finally
        {
            getLock().unlock();
        }

        return canTune;
    }

    public double getSampleRate()
    {
        //Note: this access is not protected by the mFrequencyControllerLock
        return mFrequencyController.getSampleRate();
    }

    public double getFrequencyCorrection()
    {
        return mFrequencyController.getFrequencyCorrection();
    }

    public void setFrequencyCorrection(double correction) throws SourceException
    {
        try
        {
            getLock().lock();
            mFrequencyController.setFrequencyCorrection(correction);
        }
        finally
        {
            getLock().unlock();
        }
    }

    /**
     * Minimum tunable frequency
     * @return minimum in Hertz
     */
    public long getMinimumFrequency()
    {
        long minimum;

        try
        {
            getLock().lock();
            minimum = mFrequencyController.getMinimumFrequency();
        }
        finally
        {
            getLock().unlock();
        }

        return minimum;
    }

    /**
     * Sets the minimum tunable frequency
     * @param minimum frequency in Hertz
     */
    public void setMinimumFrequency(long minimum)
    {
        try
        {
            getLock().lock();
            mFrequencyController.setMinimumFrequency(minimum);
        }
        finally
        {
            getLock().unlock();
        }
    }

    /**
     * Maximum tunable frequency
     * @return maximum in Hertz
     */
    public long getMaximumFrequency()
    {
        long maximum;

        try
        {
            getLock().lock();
            maximum = mFrequencyController.getMaximumFrequency();
        }
        finally
        {
            getLock().unlock();
        }

        return maximum;
    }

    /**
     * Sets the maximum tunable frequency
     * @param maximum in Hertz
     */
    public void setMaximumFrequency(long maximum)
    {
        try
        {
            getLock().lock();
            mFrequencyController.setMaximumFrequency(maximum);
        }
        finally
        {
            getLock().unlock();
        }
    }

    public long getMinTunedFrequency() throws SourceException
    {
        long minTuned;

        try
        {
            getLock().lock();
            minTuned = mFrequencyController.getFrequency() - (getUsableBandwidth() / 2);
        }
        finally
        {
            getLock().unlock();
        }

        return minTuned;
    }

    public long getMaxTunedFrequency() throws SourceException
    {
        long maxTuned;

        try
        {
            getLock().lock();
            maxTuned = mFrequencyController.getFrequency() + (getUsableBandwidth() / 2);
        }
        finally
        {
            getLock().unlock();
        }

        return maxTuned;
    }

    /**
     * Half of the total bandwidth of the middle unusable bandwidth region.  This value is used to avoid a central DC
     * spike present in some tuners.
     */
    public int getMiddleUnusableHalfBandwidth()
    {
        return mMiddleUnusableHalfBandwidth;
    }

    /**
     * Sets the middle unusable half bandwidth value
     * @param halfBandwidth in Hertz
     */
    public void setMiddleUnusableHalfBandwidth(int halfBandwidth)
    {
        mMiddleUnusableHalfBandwidth = halfBandwidth;
    }

    /**
     * Indicates if this tuner controller has a middle unusable bandwidth region.
     */
    public boolean hasMiddleUnusableBandwidth()
    {
        return mMiddleUnusableHalfBandwidth != 0;
    }

    /**
     * Usable bandwidth - total bandwidth minus the unusable space at either end of the spectrum.
     */
    public int getUsableBandwidth()
    {
        return (int)(getBandwidth() * mUsableBandwidthPercentage);
    }

    /**
     * Sets the usable bandwidth percentage -- this can change based on samplerate for some tuners
     */
    public void setUsableBandwidthPercentage(double usableBandwidthPercentage)
    {
        mUsableBandwidthPercentage = usableBandwidthPercentage;
    }

    /**
     * Usable half bandwidth - total bandwidth minus unusable space at either end of the spectrum.
     *
     * Note: this does not account for any DC spike protected frequency region at the center of the tuner
     */
    public int getUsableHalfBandwidth()
    {
        return (int)(getUsableBandwidth() / 2);
    }

    /**
     * Current measured frequency error as received/reported from certain downstream decoders.
      * @return measured frequency error in hertz averaged over 1-second intervals
     */
    public int getMeasuredFrequencyError()
    {
        return mMeasuredFrequencyError;
    }

    /**
     * Status of measured frequency and PPM error
     */
    public String getMeasuredErrorStatus()
    {
        if(hasMeasuredFrequencyError())
        {
            StringBuilder sb = new StringBuilder();
            sb.append("Average Channel Error: ");
            sb.append(getMeasuredFrequencyError());
            sb.append(" Hz (");
            sb.append(DF.format(getPPMFrequencyError()));
            sb.append("ppm)");
            return sb.toString();
        }

        return "";
    }

    /**
     * Indicates if this tuner controller has a non-zero measured frequency error value.
     */
    public boolean hasMeasuredFrequencyError()
    {
        return mMeasuredFrequencyError != 0;
    }

    /**
     * Calculates the current PPM error value as measured by certain downstream decoders.
     * @return
     */
    public double getPPMFrequencyError()
    {
        if(hasMeasuredFrequencyError())
        {
            return mMeasuredFrequencyError / ((double)getFrequency() / 1E6d);
        }

        return 0.0d;
    }

    /**
     * Sets the measured frequency error average from the TunerFrequencyErrorManager
     * @param measuredFrequencyError in hertz
     */
    public void setMeasuredFrequencyError(int measuredFrequencyError)
    {
        mMeasuredFrequencyError = measuredFrequencyError;

        try
        {
            mFrequencyController.broadcast(SourceEvent.frequencyErrorMeasurement(measuredFrequencyError));
        }
        catch(SourceException e)
        {
            //Ignore
        }
    }

    /**
     * Sets the listener to be notified any time that the tuner changes frequency
     * or bandwidth/sample rate.
     *
     * Note: this is normally used by the Tuner.  Any additional listeners can
     * be registered on the tuner.
     */
    public void addListener( ISourceEventProcessor processor )
    {
        mFrequencyController.addSourceEventProcessor(processor);
    }

    /**
     * Removes the frequency change listener
     */
    public void removeListener( ISourceEventProcessor processor )
    {
        mFrequencyController.removeSourceEventProcessor(processor);
    }

    /**
     * Adds the listener to receive complex buffer samples
     */
    @Override
    public void addBufferListener(Listener<INativeBuffer> listener)
    {
        mBufferListenerLock.lock();

        try
        {
            //Tuners stop the sample stream when the last listener is removed and start it again for the first
            //listener, so the time the stream was stopped isn't dropped samples (upstream #2858).
            if(mSampleDropMonitor != null && !mNativeBufferBroadcaster.hasListeners())
            {
                mSampleDropMonitor.reset();
            }

            mNativeBufferBroadcaster.addListener(listener);
        }
        finally
        {
            mBufferListenerLock.unlock();
        }
    }

    /**
     * Removes the listener from receiving complex buffer samples
     */
    @Override
    public void removeBufferListener(Listener<INativeBuffer> listener)
    {
        mBufferListenerLock.lock();

        try
        {
            mNativeBufferBroadcaster.removeListener(listener);
        }
        finally
        {
            mBufferListenerLock.unlock();
        }
    }

    /**
     * Indicates if there are any complex buffer listeners registered on this controller
     */
    @Override
    public boolean hasBufferListeners()
    {
        boolean hasListeners;

        mBufferListenerLock.lock();

        try
        {
            hasListeners = mNativeBufferBroadcaster.hasListeners();
        }
        finally
        {
            mBufferListenerLock.unlock();
        }

        return hasListeners;
    }

    /**
     * AP-fork: counts samples the tuner received but discarded without broadcasting, so the sample drop monitor doesn't
     * mistake them for samples lost on the USB bus.  The fork's RTL-2832 controller keeps its stream running while the
     * tuner has no channels and drops those samples on arrival (edacs-10).  Counting only broadcast samples, the monitor
     * reported every short idle gap between traffic channels as dropped samples (Cambridge, 2026-11-17: 141 warnings in
     * 4.8 hours on the tuner carrying only P25 traffic channels).
     * @param sampleCount number of complex samples received and discarded
     */
    protected void countDiscardedSamples(int sampleCount)
    {
        if(mSampleDropMonitor != null)
        {
            mSampleDropMonitor.process(sampleCount);
        }
    }

    /**
     * Broadcasts the buffer to any registered listeners
     */
    protected void broadcast(INativeBuffer complexSamples)
    {
        if(mSampleDropMonitor != null)
        {
            mSampleDropMonitor.process(complexSamples.sampleCount());
        }

        //Note: unprotected access to the broadcaster ... the broadcaster uses thread-save internal list
        mNativeBufferBroadcaster.broadcast(complexSamples);
        mNoiseFloorEstimator.receive(complexSamples);
        mSignalMonitor.receive(complexSamples);
    }

    /**
     * AP-fork (ap-12): overload and headroom monitor for this tuner's samples
     */
    public TunerSignalMonitor getSignalMonitor()
    {
        return mSignalMonitor;
    }

    /**
     * Noise floor estimator for this tuner, which measures on demand from the buffers that this controller delivers.
     */
    public TunerNoiseFloorEstimator getNoiseFloorEstimator()
    {
        return mNoiseFloorEstimator;
    }

    /**
     * Holds or releases frequency rotation of the multi-frequency channels that this tuner sources, so that they
     * stay on their current frequency and tuner, e.g. while the gain optimizer measures them.
     */
    public void setChannelRotationHeld(boolean held)
    {
        mChannelRotationHeld = held;
    }

    /**
     * Indicates if frequency rotation of the channels that this tuner sources is held.
     */
    public boolean isChannelRotationHeld()
    {
        return mChannelRotationHeld;
    }

    /**
     * Holds or releases the tuner's center frequency, e.g. while the gain optimizer measures the tuner's channels.
     * While held, setFrequency() refuses a frequency change and the channel source managers refuse channels that would
     * need a retune, so the tuner manager sources them from another tuner.
     */
    public void setFrequencyHeld(boolean held)
    {
        mFrequencyHeld = held;
    }

    /**
     * Indicates if the tuner's center frequency is held.
     */
    public boolean isFrequencyHeld()
    {
        return mFrequencyHeld;
    }

    /**
     * AP-fork (ap-10): the tuner's current gain settings in words, for the log, for example "16.6 dB" or
     * "Linearity 11 (LNA 6, mixer 1, IF 10)".  Defaults to the current step of the gain ladder.
     * @return description, or null when the tuner's gain isn't known
     */
    public String getGainDescription()
    {
        try
        {
            GainLadder ladder = getGainLadder();
            return ladder != null && ladder.getStepCount() > 0 ? ladder.getStepLabel(ladder.getStep()) : null;
        }
        catch(RuntimeException e)
        {
            return null;
        }
    }

    /**
     * Manual gain settings of this tuner as an ordered ladder of steps, for the gain optimizer.
     * @return gain ladder, or null if the tuner doesn't support gain optimization.  Defaults to null.
     */
    public GainLadder getGainLadder()
    {
        return null;
    }

    /**
     * Implements the Listener<T> interface to receive and distribute complex buffers from subclass implementations
     */
    @Override
    public void receive(INativeBuffer nativeBuffer)
    {
        broadcast(nativeBuffer);
    }

    /**
     * Indicates if the current center frequency and bandwidth is correct to source the tuner channel set
     *
     * @param tunerChannels to test
     * @return true if the current center frequency and bandwidth is correct for the channel set
     */
    public boolean isTunedFor(SortedSet<TunerChannel> tunerChannels)
    {
        try
        {
            if(tunerChannels.first().getMinFrequency() < getMinTunedFrequency())
            {
                return false;
            }

            if(tunerChannels.last().getMaxFrequency() > getMaxTunedFrequency())
            {
                return false;
            }

            if(hasMiddleUnusableBandwidth())
            {
                long minAvoid = getFrequency() - getMiddleUnusableHalfBandwidth();
                long maxAvoid = getFrequency() + getMiddleUnusableHalfBandwidth();

                for(TunerChannel tunerChannel: tunerChannels)
                {
                    if(tunerChannel.overlaps(minAvoid, maxAvoid))
                    {
                        return false;
                    }
                }
            }
        }
        catch(SourceException se)
        {
            return false;
        }

        return true;
    }

    /**
     * Records the complex I/Q buffers produced by the tuner
     * @param settings to obtain a baseband recorder
     * @param statusListener to receive updates on recording file name and size
     * @param prefix for the recording file name (ie tuner class name)
     */
    public void startRecorder(Settings settings, IRecordingStatusListener statusListener, String prefix)
    {
        if(!isRecording())
        {
            mRecorder = RecorderFactory.getTunerRecorder(prefix, getFrequency(), settings, statusListener);
            mRecorder.setSampleRate((float)getSampleRate());
            mRecorder.start();
            addBufferListener(mRecorder);
        }
    }

    /**
     * Stops the recording of complex I/Q buffers
     */
    public void stopRecorder()
    {
        if(isRecording())
        {
            removeBufferListener(mRecorder);
            mRecorder.stop();
            mRecorder = null;
        }
    }

    /**
     * Indicates if this tuner controller is currently reocording the complex I/Q sample buffers produced by this tuner
     */
    public boolean isRecording()
    {
        return mRecorder != null;
    }
}