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
package io.github.dsheirer.module.decode.p25.audio;

import io.github.dsheirer.alias.AliasList;
import io.github.dsheirer.audio.AudioSegment;
import io.github.dsheirer.bits.CorrectedBinaryMessage;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.module.decode.p25.phase1.message.hdu.HDUMessage;
import io.github.dsheirer.module.decode.p25.phase1.message.hdu.HeaderData;
import io.github.dsheirer.module.decode.p25.phase1.message.lc.LinkControlWord;
import io.github.dsheirer.module.decode.p25.phase1.message.lc.standard.LCGroupVoiceChannelUser;
import io.github.dsheirer.module.decode.p25.phase1.message.ldu.EncryptionSyncParameters;
import io.github.dsheirer.module.decode.p25.phase1.message.ldu.LDU1Message;
import io.github.dsheirer.module.decode.p25.phase1.message.ldu.LDU2Message;
import io.github.dsheirer.module.decode.p25.phase1.message.ldu.LDUMessage;
import io.github.dsheirer.module.decode.p25.phase1.message.tdu.TDUMessage;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import jmbe.frame.CorrectedIMBEFrame;
import jmbe.frame.ICorrectedFrame;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (1.1.0-ap-8): the filler that P25 Phase 1 radios transmit in place of voice is dropped at the end of a
 * transmission and played as before within one.  The voice frames are as received on Rockingham County Sheriff East
 * (NH), 2026-12-22.
 */
public class P25P1VoiceFillerTest
{
    private static final int NAC = 0x293;
    private static final int CLEAR = 0x80;
    private static final String FILLER_1 = "6fce96bb1522e013049fa54a318090704114";
    private static final String FILLER_2 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String VOICE_A = "f8df8586134be9a15ee3195b2ffbd9d9d493";
    private static final String VOICE_B = "52c0b4d4719c7bfc5cbd10ca735648ea0ae0";
    private static final String VOICE_C = "6a46b9a684f619a4afedb077e2501bbb8de3";
    //Sent in place of voice while a keyed radio is silent: a valid frame, received with no bit errors
    private static final String SILENCE = "6c42e85de2e8269363d981f9be23b18ae004";

    private TestAudioModule mAudioModule;
    private final List<AudioSegment> mSegments = new ArrayList<>();
    private long mTimestamp = 1_700_000_000_000L;

    @BeforeEach
    public void setup()
    {
        mSegments.clear();
        mAudioModule = new TestAudioModule();
        mAudioModule.setAudioSegmentListener(mSegments::add);
    }

    private static byte[] bytes(String hex)
    {
        return HexFormat.of().parseHex(hex);
    }

    private void receive(IMessage message)
    {
        mAudioModule.receive(message);
        mTimestamp += 180;
    }

    private void header()
    {
        receive(new TestHDU(mTimestamp));
    }

    private void terminator()
    {
        receive(new TDUMessage(new CorrectedBinaryMessage(28), NAC, mTimestamp));
    }

    /**
     * Nine frames: the count of voice frames, then filler.
     */
    private static String[] frames(int voice, String filler)
    {
        String[] frames = new String[9];

        for(int x = 0; x < 9; x++)
        {
            frames[x] = x < voice ? (x % 2 == 0 ? VOICE_A : VOICE_B) : filler;
        }

        return frames;
    }

    private List<String> played()
    {
        List<String> played = new ArrayList<>(mAudioModule.mPlayed);
        mAudioModule.mPlayed.clear();
        return played;
    }

    @Test
    public void patternsAreFiller()
    {
        assertTrue(P25P1VoiceFiller.isFiller(bytes(FILLER_1)), "Pattern 1");
        assertTrue(P25P1VoiceFiller.isFiller(bytes(FILLER_2)), "Pattern 2");
    }

    @Test
    public void voiceAndSilenceAreNotFiller()
    {
        assertFalse(P25P1VoiceFiller.isFiller(bytes(VOICE_A)), "Voice A");
        assertFalse(P25P1VoiceFiller.isFiller(bytes(VOICE_B)), "Voice B");
        assertFalse(P25P1VoiceFiller.isFiller(bytes(VOICE_C)), "Voice C");
        assertFalse(P25P1VoiceFiller.isFiller(bytes(SILENCE)), "Silence");
        assertFalse(P25P1VoiceFiller.isFiller(new byte[18]), "All zeros");
        assertFalse(P25P1VoiceFiller.isFiller(null), "Null");
        assertFalse(P25P1VoiceFiller.isFiller(new byte[11]), "Short frame");
    }

    /**
     * A filler frame with bit errors is still filler, up to the limit.
     */
    @Test
    public void fillerWithBitErrors()
    {
        for(String pattern : new String[]{FILLER_1, FILLER_2})
        {
            byte[] frame = bytes(pattern);

            for(int bit = 0; bit < P25P1VoiceFiller.MAXIMUM_BIT_DIFFERENCE; bit++)
            {
                frame[(bit * 5) / 8 % 18] ^= (byte)(1 << ((bit * 5) % 8));
            }

            assertTrue(P25P1VoiceFiller.isFiller(frame), "At the limit");
            frame[17] ^= (byte)0x80;
            assertFalse(P25P1VoiceFiller.isFiller(frame), "One bit over the limit");
        }
    }

    /**
     * The codec cannot repair the patterns: this is what made them audible.
     */
    @Test
    public void patternsAreAtTheErrorCorrectionLimit()
    {
        assertArrayEquals(new int[]{3, 3, 3, 3, 1, 1, 1}, CorrectedIMBEFrame.correct(bytes(FILLER_1)).getErrors());
        assertEquals(15, CorrectedIMBEFrame.correct(bytes(FILLER_2)).getErrorCountTotal(), "Pattern 2 errors");
        assertEquals(0, CorrectedIMBEFrame.correct(bytes(SILENCE)).getErrorCountTotal(), "Silence errors");
    }

    /**
     * The usual case: the last voice data unit ends with three or six filler frames, then the terminator.
     */
    @Test
    public void fillerAtEndOfTransmissionIsDropped()
    {
        for(String filler : new String[]{FILLER_1, FILLER_2})
        {
            for(int voice : new int[]{6, 3})
            {
                setup();
                header();
                receive(new TestLDU1(mTimestamp, frames(9, filler)));
                receive(new TestLDU2(mTimestamp, frames(voice, filler)));
                terminator();
                assertEquals(9 + voice, played().size(), "Frames played with " + voice + " voice frames");
                assertEquals(1, mSegments.size(), "Audio segments");
                assertEquals(9 + voice, mSegments.get(0).getVoiceFrameCount(), "Voice frames measured");
                assertEquals(100, mSegments.get(0).getVoiceQuality(), "Voice quality");
            }
        }
    }

    /**
     * Filler in the middle of a voice data unit, with voice after it, is a lost frame: played, in its place.
     */
    @Test
    public void fillerWithinSpeechIsPlayed()
    {
        header();
        receive(new TestLDU1(mTimestamp, VOICE_A, FILLER_1, FILLER_1, VOICE_B, VOICE_C, VOICE_A, VOICE_B, VOICE_C,
            VOICE_A));
        assertEquals(List.of(VOICE_A, FILLER_1, FILLER_1, VOICE_B, VOICE_C, VOICE_A, VOICE_B, VOICE_C, VOICE_A),
            played(), "Frames played, in order");
    }

    /**
     * Filler at the end of one voice data unit, with voice in the next, is played before that voice.
     */
    @Test
    public void fillerBeforeMoreVoiceIsPlayed()
    {
        header();
        receive(new TestLDU1(mTimestamp, frames(8, FILLER_1)));
        assertEquals(8, played().size(), "Frames played before the next voice data unit");
        receive(new TestLDU2(mTimestamp, frames(9, FILLER_1)));
        List<String> played = played();
        assertEquals(10, played.size(), "The held frame and nine voice frames");
        assertEquals(FILLER_1, played.get(0), "The held frame is played first");
        terminator();
        assertEquals(0, played().size(), "Nothing after the terminator");
    }

    /**
     * A whole voice data unit of filler followed by the terminator plays nothing and opens no audio segment.
     */
    @Test
    public void fillerOnlyTransmissionMakesNoAudio()
    {
        header();
        receive(new TestLDU1(mTimestamp, frames(0, FILLER_1)));
        terminator();
        assertEquals(0, played().size(), "Frames played");
        assertEquals(0, mSegments.size(), "Audio segments");
    }

    /**
     * Held filler does not carry over to the next transmission when its header ends this one.
     */
    @Test
    public void fillerIsDroppedByTheNextHeader()
    {
        header();
        receive(new TestLDU1(mTimestamp, frames(6, FILLER_1)));
        header();
        receive(new TestLDU1(mTimestamp, frames(9, FILLER_1)));
        assertEquals(15, played().size(), "Six and nine voice frames");
    }

    /**
     * Held filler is dropped when the channel ends the call.
     */
    @Test
    public void fillerIsDroppedBySquelch()
    {
        header();
        receive(new TestLDU1(mTimestamp, frames(6, FILLER_1)));
        mAudioModule.reset();
        header();
        receive(new TestLDU1(mTimestamp, frames(9, FILLER_1)));
        assertEquals(15, played().size(), "Six and nine voice frames");
    }

    /**
     * Silence frames at the end of a transmission are valid voice frames and are played.
     */
    @Test
    public void silenceAtEndOfTransmissionIsPlayed()
    {
        header();
        receive(new TestLDU1(mTimestamp, frames(3, SILENCE)));
        terminator();
        assertEquals(9, played().size(), "Frames played");
    }

    /**
     * Filler without end is held up to the limit.
     */
    @Test
    public void heldFillerIsBounded()
    {
        header();

        for(int x = 0; x < 20; x++)
        {
            receive(new TestLDU1(mTimestamp, frames(0, FILLER_1)));
        }

        assertEquals(0, played().size(), "Nothing played while only filler arrives");
        receive(new TestLDU2(mTimestamp, frames(9, FILLER_1)));
        assertEquals(P25P1AudioModule.MAXIMUM_HELD_FILLER_FRAMES + 9, played().size(), "The held limit and nine voice");
    }

    /**
     * Header with the clear algorithm ID.
     */
    private static class TestHDU extends HDUMessage
    {
        private final HeaderData mTestHeaderData;

        TestHDU(long timestamp)
        {
            super(new CorrectedBinaryMessage(648), NAC, timestamp);
            CorrectedBinaryMessage header = new CorrectedBinaryMessage(120);
            header.load(80, 8, CLEAR);
            header.load(104, 16, 100);
            mTestHeaderData = new HeaderData(header);
            mTestHeaderData.setValid(true);
        }

        @Override
        public HeaderData getHeaderData()
        {
            return mTestHeaderData;
        }

        @Override
        public boolean isValid()
        {
            return true;
        }
    }

    /**
     * Voice data unit message with the nine voice frames in place.
     */
    private static CorrectedBinaryMessage voiceDataUnit(String... frames)
    {
        assertEquals(9, frames.length, "Voice frames");
        int[] offsets = {LDUMessage.IMBE_FRAME_1, LDUMessage.IMBE_FRAME_2, LDUMessage.IMBE_FRAME_3,
            LDUMessage.IMBE_FRAME_4, LDUMessage.IMBE_FRAME_5, LDUMessage.IMBE_FRAME_6, LDUMessage.IMBE_FRAME_7,
            LDUMessage.IMBE_FRAME_8, LDUMessage.IMBE_FRAME_9};
        CorrectedBinaryMessage message = new CorrectedBinaryMessage(1568);

        for(int frame = 0; frame < 9; frame++)
        {
            byte[] bytes = bytes(frames[frame]);

            for(int x = 0; x < bytes.length; x++)
            {
                message.load(offsets[frame] + x * 8, 8, bytes[x] & 0xFF);
            }
        }

        return message;
    }

    private static class TestLDU1 extends LDU1Message
    {
        private final LinkControlWord mLinkControlWord;

        TestLDU1(long timestamp, String... frames)
        {
            super(voiceDataUnit(frames), NAC, timestamp);
            CorrectedBinaryMessage lc = new CorrectedBinaryMessage(72);
            lc.load(32, 16, 100);
            lc.load(48, 24, 1001);
            mLinkControlWord = new LCGroupVoiceChannelUser(lc, timestamp, false);
            mLinkControlWord.setValid(true);
        }

        @Override
        public LinkControlWord getLinkControlWord()
        {
            return mLinkControlWord;
        }

        @Override
        public boolean isValid()
        {
            return true;
        }
    }

    private static class TestLDU2 extends LDU2Message
    {
        private final EncryptionSyncParameters mEncryptionSyncParameters;

        TestLDU2(long timestamp, String... frames)
        {
            super(voiceDataUnit(frames), NAC, timestamp);
            CorrectedBinaryMessage esp = new CorrectedBinaryMessage(96);
            esp.load(72, 8, CLEAR);
            mEncryptionSyncParameters = new EncryptionSyncParameters(esp);
            mEncryptionSyncParameters.setValid(true);
        }

        @Override
        public EncryptionSyncParameters getEncryptionSyncParameters()
        {
            return mEncryptionSyncParameters;
        }

        @Override
        public boolean isValid()
        {
            return true;
        }
    }

    /**
     * P25 Phase 1 audio module with a stub audio codec that records the voice frames it is asked to synthesize.
     */
    private static class TestAudioModule extends P25P1AudioModule
    {
        private final List<String> mPlayed = new ArrayList<>();

        TestAudioModule()
        {
            super(null, new AliasList("test"));
        }

        @Override
        protected void loadConverter()
        {
            //No JMBE library for unit tests
        }

        @Override
        protected boolean hasAudioCodec()
        {
            return true;
        }

        @Override
        protected float[] getAudio(byte[] frame, ICorrectedFrame correctedFrame)
        {
            mPlayed.add(HexFormat.of().formatHex(frame));
            return new float[160];
        }
    }
}
