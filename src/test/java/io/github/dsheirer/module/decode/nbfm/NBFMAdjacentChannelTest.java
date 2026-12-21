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

import io.github.dsheirer.module.decode.analog.DecodeConfigAnalog.Bandwidth;
import io.github.dsheirer.sample.complex.ComplexSamples;
import io.github.dsheirer.source.SourceEvent;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (1.1.0-ap-6): a strong signal on the neighbouring channel must not open an NBFM channel.
 *
 * North Hampton, 2026-12-20: Portsmouth Fire Ch 3 (155.6175 MHz, 7.5 kHz) opened on every transmission of a P25 station
 * on 155.6025 MHz, 30 dB above the noise.  The channel filter that the fork had kept had a response spike at the edge of
 * the decimated band, -6 dB at 12.0 kHz and +8 dB at 12.5 kHz from the channel center.
 */
public class NBFMAdjacentChannelTest
{
    private static final double SAMPLE_RATE = 50000.0;

    /**
     * Seconds that the noise squelch is open over 6 seconds of noise with a constant envelope, 4.8 kHz wide FM signal
     * at the offset from the channel center, 30 dB above the noise in its own bandwidth.
     */
    private static double openSeconds(Bandwidth bandwidth, double offset)
    {
        DecodeConfigNBFM config = new DecodeConfigNBFM();
        config.setBandwidth(bandwidth);
        NBFMDecoder decoder = new NBFMDecoder(config);
        long[] samples = {0};
        long[] openedAt = {-1};
        double[] open = {0};
        decoder.setNoiseSquelchStateListener(state -> {
            if(!state.squelch() && openedAt[0] < 0)
            {
                openedAt[0] = samples[0];
            }
            else if(state.squelch() && openedAt[0] >= 0)
            {
                open[0] += (samples[0] - openedAt[0]) / SAMPLE_RATE;
                openedAt[0] = -1;
            }
        });
        decoder.getSourceEventListener().receive(SourceEvent.sampleRateChange(SAMPLE_RATE));

        Random random = new Random(7);
        //Noise of 0.001 per sample in each rail over 50 kHz; the signal is 30 dB above the noise in 7 kHz
        double noise = 0.001;
        double amplitude = noise * Math.sqrt(2.0) * Math.sqrt(7000.0 / SAMPLE_RATE) * Math.pow(10.0, 30.0 / 20.0);
        double phase = 0;
        double level = 0;

        for(int block = 0; block < 6 * (int)SAMPLE_RATE / 2000; block++)
        {
            float[] i = new float[2000];
            float[] q = new float[2000];

            for(int x = 0; x < i.length; x++, samples[0]++)
            {
                //Four level symbols at 4,800 a second, +/-1.8 and +/-0.6 kHz, smoothed
                if(samples[0] % 10 == 0)
                {
                    level = (random.nextInt(4) * 2 - 3) * 600.0;
                }

                phase += 2 * Math.PI * (offset + level) / SAMPLE_RATE;
                i[x] = (float)(amplitude * Math.cos(phase) + noise * random.nextGaussian());
                q[x] = (float)(amplitude * Math.sin(phase) + noise * random.nextGaussian());
            }

            decoder.receive(new ComplexSamples(i, q, 0));
        }

        if(openedAt[0] >= 0)
        {
            open[0] += (samples[0] - openedAt[0]) / SAMPLE_RATE;
        }

        return open[0];
    }

    @Test
    public void neighbouringChannelDoesNotOpenTheSquelch()
    {
        for(Bandwidth bandwidth : new Bandwidth[]{Bandwidth.BW_7_5, Bandwidth.BW_12_5})
        {
            for(double offset : new double[]{-15000, -12500, 12500, 15000})
            {
                assertEquals(0.0, openSeconds(bandwidth, offset), 0.0, bandwidth + " with a signal at " + offset +
                    " Hz");
            }
        }
    }

    @Test
    public void sameSignalOnTheChannelOpensIt()
    {
        //The test signal itself is one that the squelch opens on, so the test above means something
        assertTrue(openSeconds(Bandwidth.BW_12_5, 0) > 5.0);
    }
}
