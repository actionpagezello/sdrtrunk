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

package io.github.dsheirer.dsp.am;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the AM noise reducer
 */
class AmNoiseReducerTest
{
    private static final double BANDWIDTH = 8000.0 / 0.9; //Hiss that is white over the whole 4 kHz of the audio

    /**
     * Passes the audio through the reducer in buffers of the length, as one transmission.
     */
    private static float[] reduce(AmNoiseReducer reducer, float[] audio, float noisePower, int buffer)
    {
        float[] output = new float[audio.length + AmNoiseReducer.FRAME_LENGTH];
        int count = 0;

        for(int x = 0; x < audio.length; x += buffer)
        {
            float[] reduced = reducer.filter(Arrays.copyOfRange(audio, x, Math.min(x + buffer, audio.length)), noisePower);
            System.arraycopy(reduced, 0, output, count, reduced.length);
            count += reduced.length;
        }

        float[] remaining = reducer.flush(noisePower);
        System.arraycopy(remaining, 0, output, count, remaining.length);
        return Arrays.copyOf(output, count + remaining.length);
    }

    private static float[] noise(int length, double variance, long seed)
    {
        Random random = new Random(seed);
        float[] audio = new float[length];

        for(int x = 0; x < length; x++)
        {
            audio[x] = (float)(random.nextGaussian() * Math.sqrt(variance));
        }

        return audio;
    }

    private static double power(float[] audio, int start, int end)
    {
        double sum = 0.0;

        for(int x = start; x < end; x++)
        {
            sum += (double)audio[x] * audio[x];
        }

        return sum / (end - start);
    }

    @Test
    void returnsEverySampleOfATransmission()
    {
        for(int length: new int[]{1, 100, 383, 384, 385, 512, 1000, 8000, 12345})
        {
            for(int buffer: new int[]{1, 160, 512, 4096})
            {
                AmNoiseReducer reducer = new AmNoiseReducer(18.0, 6000.0);
                assertEquals(length, reduce(reducer, noise(length, 0.01, 1), 0.01f, buffer).length, length + "/" + buffer);
                //and again for the next transmission
                assertEquals(length, reduce(reducer, noise(length, 0.01, 2), 0.01f, buffer).length, length + "/" + buffer);
            }
        }
    }

    @Test
    void passesTheAudioUnchangedUntilTheNoiseIsKnown()
    {
        float[] audio = noise(8000, 0.01, 3);
        float[] output = reduce(new AmNoiseReducer(18.0, 6000.0), audio, 0.0f, 160);

        for(int x = 0; x < audio.length; x++)
        {
            assertEquals(audio[x], output[x], 1.0e-4f, "sample " + x);
        }
    }

    @Test
    void turnsTheHissDownByTheLimit()
    {
        float[] audio = noise(16000, 0.01, 4);

        for(double limit: new double[]{9.0, 18.0})
        {
            float[] output = reduce(new AmNoiseReducer(limit, BANDWIDTH), audio, 0.01f, 160);
            assertEquals(-limit, 10.0 * Math.log10(power(output, 4000, 16000) / power(audio, 4000, 16000)), 1.0,
                "limit " + limit);
        }
    }

    @Test
    void theExpectedHissMatchesWhiteNoise()
    {
        //Mean power of a frequency bin of white noise is the variance times the power of the window
        AmNoiseReducer reducer = new AmNoiseReducer(18.0, BANDWIDTH);
        assertEquals(0.01 * 192.0, reducer.getBinNoisePower(0.01f), 0.01 * 192.0 * 0.01);
        //A 6 kHz channel passes 2.7 kHz of audio, so the same hiss is denser there
        assertEquals(0.01 * 192.0 * 4000.0 / 2700.0, new AmNoiseReducer(18.0, 6000.0).getBinNoisePower(0.01f), 0.03);
    }

    @Test
    void leavesAVoiceThatIsFarAboveTheHissAlone()
    {
        //A 1 kHz tone 30 dB above the hiss
        float[] audio = noise(16000, 1.0e-4, 5);

        for(int x = 0; x < audio.length; x++)
        {
            audio[x] += (float)(0.447 * Math.sin(2.0 * Math.PI * 1000.0 * x / 8000.0));
        }

        float[] output = reduce(new AmNoiseReducer(18.0, BANDWIDTH), audio, 1.0e-4f, 160);
        assertEquals(0.0, 10.0 * Math.log10(power(output, 4000, 16000) / power(audio, 4000, 16000)), 0.2);

        //and the tone is where it was: the output is aligned with the input
        double difference = 0.0;

        for(int x = 4000; x < 16000; x++)
        {
            difference += Math.pow(output[x] - audio[x], 2.0);
        }

        assertTrue(10.0 * Math.log10(difference / 12000 / power(audio, 4000, 16000)) < -25.0);
    }

    @Test
    void aHissThatIsFarBelowTheExpectedLevelIsTurnedDownWhole()
    {
        //A transmission too weak to carry a voice
        float[] audio = noise(16000, 0.001, 6);
        float[] output = reduce(new AmNoiseReducer(18.0, BANDWIDTH), audio, 0.01f, 160);
        assertEquals(-18.0, 10.0 * Math.log10(power(output, 4000, 16000) / power(audio, 4000, 16000)), 0.5);
    }
}
