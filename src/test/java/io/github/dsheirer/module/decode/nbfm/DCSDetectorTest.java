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

package io.github.dsheirer.module.decode.nbfm;

import io.github.dsheirer.module.decode.squelch.dcs.DCSCode;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The channel DCS detector against a generated 134.4 baud code stream at 8 kHz
 */
public class DCSDetectorTest
{
    private static final double SAMPLES_PER_BIT = 8000.0 / 134.4;

    /**
     * Three seconds of a normal code's stream.  The code's value is the order the 23 bits are transmitted in, first bit
     * in the high bit.  Inverted polarity sends every bit complemented.
     */
    private static float[] stream(DCSCode normal, boolean invertedPolarity)
    {
        int value = normal.getValue();
        float[] samples = new float[24000];
        float level = 0;

        for(int x = 0; x < samples.length; x++)
        {
            int bit = (int)(x / SAMPLES_PER_BIT) % 23;
            boolean one = ((value >> (22 - bit)) & 1) == 1;

            if(invertedPolarity)
            {
                one = !one;
            }

            //The edges of a transmitted code are rounded by the radio's low pass filter
            level += ((one ? 0.2f : -0.2f) - level) * 0.15f;
            samples[x] = level;
        }

        return samples;
    }

    /**
     * Feeds the stream to a detector for the target codes
     * @return what the detector reported: "detected N023", "rejected N047"
     */
    private static List<String> detect(Set<DCSCode> targets, float[] stream)
    {
        List<String> reports = new ArrayList<>();
        DCSDetector detector = new DCSDetector(targets);
        detector.setListener(new DCSDetector.DCSDetectorListener()
        {
            @Override
            public void dcsDetected(DCSCode code)
            {
                if(!reports.contains("detected " + code.name()))
                {
                    reports.add("detected " + code.name());
                }
            }

            @Override
            public void dcsRejected(DCSCode code)
            {
                if(!reports.contains("rejected " + code.name()))
                {
                    reports.add("rejected " + code.name());
                }
            }

            @Override
            public void dcsLost()
            {
            }
        });

        for(int offset = 0; offset + 800 <= stream.length; offset += 800)
        {
            float[] block = new float[800];
            System.arraycopy(stream, offset, block, 0, 800);
            detector.process(block);
        }

        return reports;
    }

    @Test
    public void aNormalCodeOpensItsChannelAndNoOther()
    {
        assertEquals(List.of("detected N023"), detect(EnumSet.of(DCSCode.N023), stream(DCSCode.N023, false)));
        List<String> other = detect(EnumSet.of(DCSCode.N023), stream(DCSCode.N047, false));
        assertFalse(other.contains("detected N023"), other.toString());
        assertTrue(other.contains("rejected N047"), other.toString());
    }

    @Test
    public void anInvertedCodeOpensItsChannel()
    {
        //023 inverted is 023 normal sent with the opposite polarity
        assertEquals(List.of("detected I023"), detect(EnumSet.of(DCSCode.I023), stream(DCSCode.N023, true)));
        assertEquals(List.of("detected I754"), detect(EnumSet.of(DCSCode.I754), stream(DCSCode.N754, true)));
        //and not for the normal code of the same number
        assertFalse(detect(EnumSet.of(DCSCode.I023), stream(DCSCode.N023, false)).contains("detected I023"));
    }

    @Test
    public void codesThatShareAStreamAreTheConfiguredCode()
    {
        //023 inverted and 047 normal are one stream: a receiver can't tell them apart
        assertEquals(List.of("detected N047"), detect(EnumSet.of(DCSCode.N047), stream(DCSCode.N023, true)));
        assertEquals(List.of("detected I023"), detect(EnumSet.of(DCSCode.I023), stream(DCSCode.N047, false)));
    }

    @Test
    public void channelsOn526And645Open()
    {
        //526 and 645 normal are rotations of each other, so the stream holds both values
        assertEquals(List.of("detected N526"), detect(EnumSet.of(DCSCode.N526), stream(DCSCode.N526, false)));
        assertEquals(List.of("detected N645"), detect(EnumSet.of(DCSCode.N645), stream(DCSCode.N645, false)));
        assertEquals(List.of("detected N645"), detect(EnumSet.of(DCSCode.N645), stream(DCSCode.N526, false)));
        //and another channel hears one wrong code, not two that never confirm
        assertEquals(1, detect(EnumSet.of(DCSCode.N023), stream(DCSCode.N526, false)).size());
    }

    @Test
    public void everyCodeIsNamedWhenAllAreWatched()
    {
        //Hover Listen watches for every code and names the one received by its normal number
        Set<DCSCode> all = EnumSet.allOf(DCSCode.class);
        all.remove(DCSCode.UNKNOWN);
        assertEquals(List.of("detected N023"), detect(all, stream(DCSCode.N023, false)));
        assertEquals(List.of("detected N047"), detect(all, stream(DCSCode.N023, true)));
        assertEquals(List.of("detected N526"), detect(all, stream(DCSCode.N645, false)));
    }
}
