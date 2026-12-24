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

import java.util.HexFormat;

/**
 * AP-fork (1.1.0-ap-8): identifies the filler that P25 Phase 1 radios transmit in place of voice.
 *
 * A voice data unit (LDU) always carries nine IMBE voice frames.  A radio that is unkeyed part way through one sends
 * the rest of it as a fixed bit pattern, and the same pattern replaces a voice frame that the radio or the
 * infrastructure did not have.  The patterns are not valid IMBE frames - every code word of the first is at the limit
 * of what the error correction can repair (3, 3, 3, 3, 1, 1, 1 errors) - so the codec treats each as a lost frame: it
 * repeats the previous frame, and after three repeats plays noise.
 *
 * Measured 2026-12-22..24 on 39,114 voice frames from eleven baseband recordings:
 *
 * - Pattern 1 on Rockingham County Sheriff East and West, Portsmouth Police and Fire (NH), Lowell, Chelsea and Revere
 *   Police (MA).  Chelsea is Motorola infrastructure.  569 frames: 511 exact, 54 within 8 bits, 4 within 24 bits.
 * - Pattern 2 (alternating bits) on Malden Police (MA).  9 frames, all exact.
 * - No other frame was within 47 bits of either pattern.
 * - Burlington Police (MA) sent neither in 123 voice data units.
 */
public final class P25P1VoiceFiller
{
    /**
     * Number of bits of a 144-bit frame that may differ from a pattern.  Bit errors moved a measured filler frame by up
     * to 24 bits and the nearest voice frame was 48 bits away.
     */
    static final int MAXIMUM_BIT_DIFFERENCE = 24;

    private static final int FRAME_LENGTH_BYTES = 18;

    private static final byte[][] PATTERNS = {
        HexFormat.of().parseHex("6fce96bb1522e013049fa54a318090704114"),
        HexFormat.of().parseHex("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")};

    private P25P1VoiceFiller()
    {
    }

    /**
     * Indicates if the IMBE voice frame is filler.
     * @param frame of 18 bytes as transmitted, with the interleaving and error correction intact
     * @return true if the frame is within MAXIMUM_BIT_DIFFERENCE bits of a filler pattern
     */
    public static boolean isFiller(byte[] frame)
    {
        if(frame == null || frame.length != FRAME_LENGTH_BYTES)
        {
            return false;
        }

        for(byte[] pattern : PATTERNS)
        {
            int difference = 0;

            for(int x = 0; x < FRAME_LENGTH_BYTES && difference <= MAXIMUM_BIT_DIFFERENCE; x++)
            {
                difference += Integer.bitCount((frame[x] ^ pattern[x]) & 0xFF);
            }

            if(difference <= MAXIMUM_BIT_DIFFERENCE)
            {
                return true;
            }
        }

        return false;
    }
}
