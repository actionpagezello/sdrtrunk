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
package io.github.dsheirer.dsp.detect;

import io.github.dsheirer.gui.playlist.radioreference.RadioReferenceTone;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.message.IMessageListener;
import io.github.dsheirer.module.Module;
import io.github.dsheirer.module.decode.squelch.ctcss.CTCSSCode;
import io.github.dsheirer.module.decode.squelch.dcs.DCSCode;
import io.github.dsheirer.module.decode.dmr.message.data.DataMessage;
import io.github.dsheirer.module.decode.dmr.message.voice.VoiceEMBMessage;
import io.github.dsheirer.module.decode.nbfm.CTCSSDetector;
import io.github.dsheirer.module.decode.nbfm.DCSDetector;
import io.github.dsheirer.module.decode.nxdn.NXDNMessage;
import io.github.dsheirer.module.decode.p25.identifier.APCO25Nac;
import io.github.dsheirer.module.decode.p25.phase1.message.P25P1Message;
import io.github.dsheirer.sample.Listener;
import io.github.dsheirer.sample.complex.ComplexSamples;
import io.github.dsheirer.sample.complex.IComplexSamplesListener;
import io.github.dsheirer.source.ISourceEventListener;
import io.github.dsheirer.source.SourceEvent;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * AP-fork (ap-31): channel module for a hover listening channel that reports what identifies the transmission on the
 * air, each time it changes: the NAC of a P25 signal, the color code of DMR, the RAN of NXDN and, on an FM channel,
 * the CTCSS tone or DCS code.  Radio Reference lists the same things, so the listing that is transmitting can be
 * named when several share a frequency.
 *
 * A tone or code that a listing on the frequency has is reported as soon as it is detected.  Any other has to stay
 * the detected one for {@link #UNLISTED_TONE_SECONDS} of carrier first (ap-33): a signal tuned off its centre gives
 * a tone that wanders between neighbours, and the first moments of a digital signal can pass for a low tone.
 *
 * The digital identifiers come from the channel's decoded messages.  The FM tone comes from the channel's baseband,
 * demodulated here and given to the fork's CTCSS and DCS detectors with every code as a target, since the hover
 * listening channel has no tone filter of its own.
 */
public class SignalIdentifierProbe extends Module implements IComplexSamplesListener, IMessageListener,
    ISourceEventListener
{
    private static final float AUDIO_SAMPLE_RATE = 8000;
    /**
     * A digital identifier is reported once this many messages in a row carry it, so one bad decode doesn't count
     */
    static final int REQUIRED_MESSAGES = 3;
    /**
     * Largest sample to sample phase change, RMS over a block, that counts as a carrier.  Noise alone measures about
     * 1.5 to 1.8 radians and a voice transmission under 0.5.
     */
    static final double CARRIER_MAXIMUM_RMS_RADIANS = 1.0;
    /**
     * Seconds of carrier that a tone or code no listing has must stay the detected one before it is reported.  On
     * Audubon (2026-11-29 23:40) a signal 3.75 kHz off centre changed tone every 0.5 to 1.0 seconds, and a P25 signal
     * on an FM listing read as 67.0 Hz for the 0.25 seconds before it was recognised.
     */
    static final double UNLISTED_TONE_SECONDS = 1.25;

    private final Consumer<RadioReferenceTone> mListener;
    private final boolean mDetectTones;
    private final Predicate<RadioReferenceTone> mListed;
    //A detected tone or code that no listing has, and the carrier audio samples since it was detected
    private RadioReferenceTone mPending;
    private int mPendingSamples;
    private CTCSSDetector mCTCSSDetector;
    private DCSDetector mDCSDetector;
    private double mSampleRate;
    private float mPreviousI;
    private float mPreviousQ;
    private boolean mHasPrevious;
    //Resampling of the demodulated audio to 8 kHz: each output sample is the average of the input samples it spans
    private double mPosition;
    private double mSum;
    private int mSummed;
    private float[] mAudio = new float[1024];
    private int mAudioCount;
    private double mBlockEnergy;
    private int mBlockSamples;
    private boolean mCarrier;
    private RadioReferenceTone mReported;
    private RadioReferenceTone mCandidate;
    private int mCandidateCount;

    /**
     * Constructs an instance
     * @param sampleRate of the channel in Hertz
     * @param detectTones true for an FM channel, to look for a CTCSS tone or DCS code in the baseband
     * @param listener called on the channel's thread with each new identifier
     */
    public SignalIdentifierProbe(double sampleRate, boolean detectTones, Consumer<RadioReferenceTone> listener)
    {
        this(sampleRate, detectTones, null, listener);
    }

    /**
     * Constructs an instance
     * @param sampleRate of the channel in Hertz
     * @param detectTones true for an FM channel, to look for a CTCSS tone or DCS code in the baseband
     * @param listed indicates a tone or code that a listing on the frequency has, or null when there are no listings
     * @param listener called on the channel's thread with each new identifier
     */
    public SignalIdentifierProbe(double sampleRate, boolean detectTones, Predicate<RadioReferenceTone> listed,
                                 Consumer<RadioReferenceTone> listener)
    {
        mSampleRate = sampleRate;
        mDetectTones = detectTones;
        mListed = listed;
        mListener = listener;

        if(detectTones)
        {
            Set<CTCSSCode> tones = EnumSet.allOf(CTCSSCode.class);
            tones.remove(CTCSSCode.UNKNOWN);
            mCTCSSDetector = new CTCSSDetector(tones, AUDIO_SAMPLE_RATE);
            mCTCSSDetector.setChannelLabel("Hover listen");
            mCTCSSDetector.setListener(new CTCSSDetector.CTCSSDetectorListener()
            {
                @Override
                public void ctcssDetected(CTCSSCode code)
                {
                    if(code != null && code != CTCSSCode.UNKNOWN)
                    {
                        detected(new RadioReferenceTone(RadioReferenceTone.Type.CTCSS, code, null, 0));
                    }
                }

                @Override
                public void ctcssRejected(CTCSSCode code)
                {
                }

                @Override
                public void ctcssLost()
                {
                    lost(RadioReferenceTone.Type.CTCSS);
                }
            });

            Set<DCSCode> codes = EnumSet.allOf(DCSCode.class);
            codes.remove(DCSCode.UNKNOWN);
            mDCSDetector = new DCSDetector(codes);
            mDCSDetector.setChannelLabel("Hover listen");
            mDCSDetector.setListener(new DCSDetector.DCSDetectorListener()
            {
                @Override
                public void dcsDetected(DCSCode code)
                {
                    if(code != null && code != DCSCode.UNKNOWN)
                    {
                        detected(new RadioReferenceTone(RadioReferenceTone.Type.DCS, null, code, 0));
                    }
                }

                @Override
                public void dcsRejected(DCSCode code)
                {
                }

                @Override
                public void dcsLost()
                {
                    lost(RadioReferenceTone.Type.DCS);
                }
            });
        }
    }

    /**
     * A tone or code from the detectors: reported now when a listing has it, and otherwise once it has stayed the
     * detected one for long enough
     */
    private void detected(RadioReferenceTone identifier)
    {
        if(identifier.equals(mReported) || mListed != null && mListed.test(identifier))
        {
            mPending = null;
            report(identifier);
        }
        else if(!identifier.equals(mPending))
        {
            mPending = identifier;
            mPendingSamples = 0;
        }
    }

    /**
     * The detector no longer has its tone or code
     */
    private void lost(RadioReferenceTone.Type type)
    {
        if(mPending != null && mPending.type() == type)
        {
            mPending = null;
        }
    }

    /**
     * Reports an identifier that differs from the last one reported
     */
    private void report(RadioReferenceTone identifier)
    {
        if(!Objects.equals(identifier, mReported))
        {
            mReported = identifier;
            mListener.accept(identifier);
        }
    }

    @Override
    public Listener<ComplexSamples> getComplexSamplesListener()
    {
        return samples -> {
            if(mDetectTones)
            {
                synchronized(this)
                {
                    demodulate(samples.i(), samples.q());
                }
            }
        };
    }

    /**
     * FM demodulates the samples to 8 kHz audio for the tone detectors
     */
    private void demodulate(float[] i, float[] q)
    {
        double step = AUDIO_SAMPLE_RATE / mSampleRate;

        for(int x = 0; x < i.length; x++)
        {
            if(mHasPrevious)
            {
                float real = i[x] * mPreviousI + q[x] * mPreviousQ;
                float imaginary = q[x] * mPreviousI - i[x] * mPreviousQ;
                double angle = Math.atan2(imaginary, real);
                mSum += angle;
                mSummed++;
                mBlockEnergy += angle * angle;
                mBlockSamples++;
                mPosition += step;

                if(mPosition >= 1.0)
                {
                    mPosition -= 1.0;
                    mAudio[mAudioCount++] = (float)(mSum / mSummed);
                    mSum = 0;
                    mSummed = 0;

                    if(mAudioCount == mAudio.length)
                    {
                        float[] audio = mAudio;
                        mAudio = new float[audio.length];
                        mAudioCount = 0;
                        double rms = Math.sqrt(mBlockEnergy / Math.max(1, mBlockSamples));
                        mBlockEnergy = 0;
                        mBlockSamples = 0;

                        //Noise swings the phase by a large angle from sample to sample and a carrier doesn't.  The
                        //detectors only hear a carrier: on noise they find the lowest tones now and then (67.0 Hz
                        //on Newton Police between calls).
                        if(rms < CARRIER_MAXIMUM_RMS_RADIANS)
                        {
                            mCTCSSDetector.process(audio);
                            mDCSDetector.process(audio);

                            if(mPending != null)
                            {
                                mPendingSamples += audio.length;

                                if(mPendingSamples >= UNLISTED_TONE_SECONDS * AUDIO_SAMPLE_RATE)
                                {
                                    RadioReferenceTone pending = mPending;
                                    mPending = null;
                                    report(pending);
                                }
                            }
                        }
                        else if(mCarrier)
                        {
                            mCTCSSDetector.reset();
                            mDCSDetector.reset();
                            mPending = null;
                        }

                        mCarrier = rms < CARRIER_MAXIMUM_RMS_RADIANS;
                    }
                }
            }

            mPreviousI = i[x];
            mPreviousQ = q[x];
            mHasPrevious = true;
        }
    }

    @Override
    public Listener<IMessage> getMessageListener()
    {
        return message -> {
            RadioReferenceTone identifier = identify(message);

            if(identifier != null)
            {
                synchronized(this)
                {
                    if(identifier.equals(mCandidate))
                    {
                        mCandidateCount++;
                    }
                    else
                    {
                        mCandidate = identifier;
                        mCandidateCount = 1;
                    }

                    if(mCandidateCount >= REQUIRED_MESSAGES)
                    {
                        report(identifier);
                    }
                }
            }
        };
    }

    /**
     * Identifier carried by a decoded message, or null
     */
    static RadioReferenceTone identify(IMessage message)
    {
        if(message == null || !message.isValid())
        {
            return null;
        }

        if(message instanceof P25P1Message p25 && p25.getNAC() instanceof APCO25Nac nac && nac.getValue() > 0)
        {
            return new RadioReferenceTone(RadioReferenceTone.Type.NAC, null, null, nac.getValue());
        }

        if(message instanceof DataMessage data && data.getSlotType() != null && data.getSlotType().isValid())
        {
            return new RadioReferenceTone(RadioReferenceTone.Type.COLOR_CODE, null, null,
                data.getSlotType().getColorCode());
        }

        if(message instanceof VoiceEMBMessage voice && voice.getEMB() != null && voice.getEMB().isValid())
        {
            return new RadioReferenceTone(RadioReferenceTone.Type.COLOR_CODE, null, null, voice.getEMB().getColorCode());
        }

        if(message instanceof NXDNMessage nxdn)
        {
            return new RadioReferenceTone(RadioReferenceTone.Type.RAN, null, null, nxdn.getRAN());
        }

        return null;
    }

    @Override
    public Listener<SourceEvent> getSourceEventListener()
    {
        return event -> {
            if(event.getEvent() == SourceEvent.Event.NOTIFICATION_SAMPLE_RATE_CHANGE)
            {
                synchronized(this)
                {
                    mSampleRate = event.getValue().doubleValue();
                    mHasPrevious = false;
                    mPosition = 0;
                    mSum = 0;
                    mSummed = 0;
                }
            }
        };
    }

    @Override
    public void reset()
    {
    }

    @Override
    public void start()
    {
    }

    @Override
    public void stop()
    {
    }
}
