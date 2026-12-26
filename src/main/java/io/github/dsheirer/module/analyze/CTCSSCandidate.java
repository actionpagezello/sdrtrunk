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

package io.github.dsheirer.module.analyze;

import io.github.dsheirer.module.decode.squelch.ctcss.CTCSSCode;
import io.github.dsheirer.module.decode.nbfm.CTCSSDetector;

/**
 * Continuous tone coded squelch (CTCSS) candidate.  The detector looks for any standard tone in the FM demodulated
 * audio, and its detected tone is read every 512 samples (64 ms).  The low frequency content of digital signals and
 * noise makes a detector report a tone in scattered blocks, while a real tone persists, so a block counts as valid
 * evidence only once the same tone has been detected in at least 8 consecutive blocks (half a second).
 *
 * AP-fork (ap-3): uses the fork's CTCSS detector (module.decode.nbfm.CTCSSDetector), the one the NBFM decoder uses,
 * because the fork doesn't carry upstream's module.decode.squelch package.
 */
public class CTCSSCandidate extends ProtocolCandidate
{
    private static final int BLOCK_SIZE = 512;
    private static final int MIN_RUN = 8;
    private static final float AUDIO_SAMPLE_RATE = 8000.0f;
    private CTCSSCode mRunCode;
    private int mRunLength;
    private CTCSSDetector mDetector;
    private int mBlockPointer;

    /**
     * Constructs an instance
     * @param confidenceCount of detected blocks for a 95% score
     */
    public CTCSSCandidate(double confidenceCount)
    {
        super("CTCSS", CandidateGroup.SIGNALING, confidenceCount, null);
    }

    @Override
    protected void startDecoder(double sampleRate)
    {
        //No target codes: every standard tone is accepted
        mDetector = new CTCSSDetector(null, AUDIO_SAMPLE_RATE);
        mBlockPointer = 0;
        mRunCode = null;
        mRunLength = 0;
    }

    @Override
    protected void processAudio(float[] audio)
    {
        if(mDetector == null)
        {
            return;
        }

        int offset = 0;

        while(offset < audio.length)
        {
            int count = Math.min(audio.length - offset, BLOCK_SIZE - mBlockPointer);
            mDetector.process(count == audio.length ? audio : java.util.Arrays.copyOfRange(audio, offset, offset + count));
            mBlockPointer += count;
            offset += count;

            if(mBlockPointer == BLOCK_SIZE)
            {
                mBlockPointer = 0;
                CTCSSCode code = mDetector.getDetectedCode();

                if(code == null || code == CTCSSCode.UNKNOWN)
                {
                    mRunCode = null;
                    mRunLength = 0;
                    continue;
                }

                mRunLength = code == mRunCode ? mRunLength + 1 : 1;
                mRunCode = code;

                if(mRunLength >= MIN_RUN)
                {
                    receiveEvidence("Tone", code.getFrequency() + " Hz");
                }
            }
        }
    }

    @Override
    public void stop()
    {
        mDetector = null;
    }
}
