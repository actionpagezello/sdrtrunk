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
import io.github.dsheirer.module.decode.ctcss.CTCSSCode;
import io.github.dsheirer.sample.complex.ComplexSamples;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (ap-31): the tone of an FM transmission read from the channel's baseband.  The probe was also run over
 * recordings: Wenham Police 118.8 Hz, Newton Police 131.8 Hz and Bridgton Police 225.7 Hz, each the tone measured
 * independently in the recording, and no tone between calls.  The NAC, color code and RAN come from decoded
 * messages (Waltham Police: NAC from the C4FM decoder).
 */
public class SignalIdentifierProbeTest
{
    private static final double RATE = 25_000;

    private static List<RadioReferenceTone> run(float[][] samples)
    {
        List<RadioReferenceTone> reported = new ArrayList<>();
        SignalIdentifierProbe probe = new SignalIdentifierProbe(RATE, true, reported::add);
        int buffer = 500;

        for(int start = 0; start + buffer <= samples[0].length; start += buffer)
        {
            float[] i = new float[buffer];
            float[] q = new float[buffer];
            System.arraycopy(samples[0], start, i, 0, buffer);
            System.arraycopy(samples[1], start, q, 0, buffer);
            probe.getComplexSamplesListener().receive(new ComplexSamples(i, q, 0));
        }

        return reported;
    }

    /**
     * FM carrier with a voice-band tone that wanders and a squelch tone
     */
    private static float[][] transmission(double toneHertz, double seconds, Random random)
    {
        int length = (int)(RATE * seconds);
        float[][] samples = new float[2][length];
        double phase = 0, audioPhase = 0, tonePhase = 0;

        for(int x = 0; x < length; x++)
        {
            double pitch = 500 + 1500 * (0.5 + 0.5 * Math.sin(2 * Math.PI * 1.3 * x / RATE));
            audioPhase += 2 * Math.PI * pitch / RATE;
            tonePhase += 2 * Math.PI * toneHertz / RATE;
            phase += 2 * Math.PI * (1500 * Math.sin(audioPhase) + 600 * Math.sin(tonePhase)) / RATE;
            samples[0][x] = (float)(Math.cos(phase) + 0.05 * random.nextGaussian());
            samples[1][x] = (float)(Math.sin(phase) + 0.05 * random.nextGaussian());
        }

        return samples;
    }

    @Test
    public void reportsTheToneOfAnFmTransmissionOnce()
    {
        List<RadioReferenceTone> reported = run(transmission(123.0, 6, new Random(1)));
        assertEquals(1, reported.size(), reported.toString());
        assertEquals(RadioReferenceTone.Type.CTCSS, reported.get(0).type());
        assertEquals(CTCSSCode.fromFrequency(123.0f), reported.get(0).ctcssCode());
        assertEquals(RadioReferenceTone.parse("123.0 PL"), reported.get(0), "the same as the listing's tone");
    }

    @Test
    public void noiseBetweenTransmissionsHasNoTone()
    {
        Random random = new Random(2);
        int length = (int)(RATE * 30);
        float[][] noise = new float[2][length];

        for(int x = 0; x < length; x++)
        {
            noise[0][x] = (float)random.nextGaussian();
            noise[1][x] = (float)random.nextGaussian();
        }

        assertTrue(run(noise).isEmpty());
    }
}
