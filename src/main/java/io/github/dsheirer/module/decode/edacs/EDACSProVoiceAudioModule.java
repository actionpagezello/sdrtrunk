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

package io.github.dsheirer.module.decode.edacs;

import io.github.dsheirer.alias.AliasList;
import io.github.dsheirer.audio.codec.mbe.JmbeAudioModule;
import io.github.dsheirer.audio.squelch.SquelchState;
import io.github.dsheirer.audio.squelch.SquelchStateEvent;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.message.SyncLossMessage;
import io.github.dsheirer.module.decode.edacs.message.provoice.EndOfTransmission;
import io.github.dsheirer.module.decode.edacs.message.provoice.VoiceMessage;
import io.github.dsheirer.audio.AudioSegment;
import io.github.dsheirer.dsp.filter.equalizer.GraphicEqualizer;
import io.github.dsheirer.sample.Listener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.github.dsheirer.settings.Settings;
import java.util.List;
import jmbe.frame.CorrectedProVoiceFrame;

/**
 * Audio module for EDACS ProVoice traffic channels.  Converts the 4 IMBE 7100 voice frames of each ProVoice voice
 * message to audio with the JMBE library's PROVOICE codec, which is in JMBE version 3.0.0 and later.
 */
public class EDACSProVoiceAudioModule extends JmbeAudioModule
{
    private static final String PROVOICE_CODEC = "PROVOICE";
    private final SquelchStateListener mSquelchStateListener = new SquelchStateListener();
    private final EDACSProVoiceEncryptionTracker mEncryptionTracker = new EDACSProVoiceEncryptionTracker();

    /**
     * AP-fork: a transmission whose loudest sample stays below this (full scale = 1.0) is silence.  Measured on
     * Cambridge, 2026-11-13: a transmission of 94 error-free frames with no sound peaked at 0.0012 (the codec's
     * comfort noise); the quietest of 20 transmissions with speech peaked at 0.31.
     */
    public static final float SILENCE_PEAK = 0.01f;
    private static final Logger LOGGER = LoggerFactory.getLogger(EDACSProVoiceAudioModule.class);
    private volatile GraphicEqualizer mGraphicEqualizer;
    private float mSegmentPeak;
    private int mSegmentFrames;

    public EDACSProVoiceAudioModule(Settings settings, AliasList aliasList)
    {
        super(settings, aliasList, DEFAULT_TIMESLOT);
    }

    /**
     * AP-fork (ap-38): sets the graphic equalizer for the decoded audio.
     * @param bandGains in dB, or null for no equalizer
     */
    public void setGraphicEqualizer(double[] bandGains)
    {
        if(bandGains != null)
        {
            GraphicEqualizer equalizer = new GraphicEqualizer(8000.0);
            equalizer.setBandGains(bandGains);
            equalizer.setEnabled(true);
            mGraphicEqualizer = equalizer;
        }
        else
        {
            mGraphicEqualizer = null;
        }
    }

    /**
     * AP-fork (ap-38): a transmission that is silence from start to finish is flagged, so that it is not recorded or
     * streamed.
     */
    @Override
    protected void segmentClosing(AudioSegment audioSegment)
    {
        if(mSegmentFrames > 0 && mSegmentPeak < SILENCE_PEAK)
        {
            audioSegment.setSilent(true);
            LOGGER.debug(String.format("ProVoice transmission TO:%s FROM:%s was silence throughout (%.1f s, loudest " +
                    "sample %.4f of full scale) - not recorded, not streamed",
                audioSegment.getIdentifierCollection().getToIdentifier(),
                audioSegment.getIdentifierCollection().getFromIdentifier(), mSegmentFrames * 0.02, mSegmentPeak));
        }

        mSegmentPeak = 0;
        mSegmentFrames = 0;
    }

    @Override
    protected String getCodecName()
    {
        return PROVOICE_CODEC;
    }

    @Override
    public Listener<SquelchStateEvent> getSquelchStateListener()
    {
        return mSquelchStateListener;
    }

    @Override
    public void reset()
    {
        getIdentifierCollection().clear();
        mEncryptionTracker.reset();
    }

    @Override
    public void start()
    {
    }

    @Override
    public void receive(IMessage message)
    {
        if(message instanceof SyncLossMessage || message instanceof EndOfTransmission)
        {
            //The transmission ended, and the next one on this traffic channel can be clear
            closeAudioSegment();
            mEncryptionTracker.reset();
        }
        else if(hasAudioCodec() && message instanceof VoiceMessage voice)
        {
            //Encrypted voice is never played: neither a frame whose IV field is encrypted (before the call has enough
            //consecutive encrypted frames to be called encrypted) nor any frame once the call is found encrypted.
            if(mEncryptionTracker.process(voice) || voice.isEncrypted())
            {
                return;
            }

            List<byte[]> frames = voice.getIMBEFrames();

            //Only error correct the frames in sdrtrunk when the JMBE library (version 3+) can synthesize from them
            List<CorrectedProVoiceFrame> correctedFrames = isCorrectedFrameSupported() ?
                voice.getCorrectedIMBEFrames() : null;

            for(int x = 0; x < frames.size(); x++)
            {
                float[] audio = getAudio(frames.get(x), correctedFrames != null ? correctedFrames.get(x) : null);

                //AP-fork (ap-38): graphic equalizer, and the loudest sample of the transmission
                GraphicEqualizer equalizer = mGraphicEqualizer;

                if(equalizer != null && audio != null)
                {
                    audio = equalizer.process(audio);
                }

                if(audio != null)
                {
                    for(float sample : audio)
                    {
                        mSegmentPeak = Math.max(mSegmentPeak, Math.abs(sample));
                    }

                    mSegmentFrames++;
                }

                addAudio(audio);
            }
        }
    }

    public class SquelchStateListener implements Listener<SquelchStateEvent>
    {
        @Override
        public void receive(SquelchStateEvent event)
        {
            if(event.getSquelchState() == SquelchState.SQUELCH)
            {
                closeAudioSegment();
                mEncryptionTracker.reset();
            }
        }
    }
}
