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

package io.github.dsheirer.module.decode.am;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import io.github.dsheirer.module.decode.DecoderFactory;
import io.github.dsheirer.module.decode.moto.type.NoiseReduction;
import io.github.dsheirer.sample.complex.ComplexSamples;
import io.github.dsheirer.source.SourceEvent;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the noise reduction of the AM decoder
 */
class AMDecoderNoiseReductionTest
{
    private static final int SAMPLE_RATE = 25000;
    private static final int BUFFER = 2048;
    private static final double NOISE = 1.0e-6; //Power of the channel noise
    private static final double IDLE_SECONDS = 2.0;
    private static final double TONE_SECONDS = 3.0;
    private static final double CARRIER_SECONDS = 3.0;

    /**
     * Decodes two seconds of noise, then a transmission of a 1 kHz tone at 50% followed by the carrier alone, then
     * noise.
     * @param carrierToNoise of the transmission in dB
     * @return the audio of the transmission
     */
    private static float[] decode(NoiseReduction noiseReduction, double carrierToNoise)
    {
        DecodeConfigAM config = new DecodeConfigAM();
        config.setSquelchAutoTrack(false);
        config.setSquelchThreshold(-52);
        config.setNoiseReduction(noiseReduction);
        AMDecoder decoder = new AMDecoder(config);
        decoder.getSourceEventListener().receive(SourceEvent.sampleRateChange(SAMPLE_RATE));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        decoder.setBufferListener(audio -> {
            ByteBuffer buffer = ByteBuffer.allocate(audio.length * 4);
            buffer.asFloatBuffer().put(audio);
            bytes.writeBytes(buffer.array());
        });

        Random random = new Random(7);
        double carrier = Math.sqrt(NOISE * Math.pow(10.0, carrierToNoise / 10.0));
        int start = (int)(IDLE_SECONDS * SAMPLE_RATE);
        int toneEnd = start + (int)(TONE_SECONDS * SAMPLE_RATE);
        int end = toneEnd + (int)(CARRIER_SECONDS * SAMPLE_RATE);
        int total = end + SAMPLE_RATE;

        for(int offset = 0; offset < total; offset += BUFFER)
        {
            float[] i = new float[BUFFER];
            float[] q = new float[BUFFER];

            for(int x = 0; x < BUFFER; x++)
            {
                int sample = offset + x;
                i[x] = (float)(random.nextGaussian() * Math.sqrt(NOISE / 2.0));
                q[x] = (float)(random.nextGaussian() * Math.sqrt(NOISE / 2.0));

                if(sample >= start && sample < end)
                {
                    double modulation = sample < toneEnd ? 0.5 * Math.cos(2.0 * Math.PI * 1000.0 * sample / SAMPLE_RATE) : 0.0;
                    i[x] += (float)(carrier * (1.0 + modulation));
                }
            }

            decoder.receive(new ComplexSamples(i, q, offset * 1000L / SAMPLE_RATE));
        }

        float[] audio = new float[bytes.size() / 4];
        ByteBuffer.wrap(bytes.toByteArray()).asFloatBuffer().get(audio);
        return audio;
    }

    private static double decibels(float[] audio, double startSeconds, double endSeconds)
    {
        double sum = 0.0;
        int start = (int)(startSeconds * 8000);
        int end = (int)(endSeconds * 8000);

        for(int x = start; x < end; x++)
        {
            sum += (double)audio[x] * audio[x];
        }

        return 10.0 * Math.log10(sum / (end - start));
    }

    @Test
    void isOffByDefault()
    {
        assertEquals(NoiseReduction.OFF, new DecodeConfigAM().getNoiseReduction());
    }

    @Test
    void theAudioOfATransmissionKeepsItsLength()
    {
        float[] off = decode(NoiseReduction.OFF, 20.0);
        assertTrue(off.length > 5 * 8000, "audio " + off.length);
        assertEquals(off.length, decode(NoiseReduction.GENTLE, 20.0).length);
        assertEquals(off.length, decode(NoiseReduction.STRONG, 20.0).length);
    }

    @Test
    void theHissOfAWeakTransmissionIsTurnedDownByTheLimit()
    {
        float[] off = decode(NoiseReduction.OFF, 20.0);
        float[] gentle = decode(NoiseReduction.GENTLE, 20.0);
        float[] strong = decode(NoiseReduction.STRONG, 20.0);

        //The carrier alone: 3.5 to 5.5 seconds into the transmission
        assertEquals(-9.0, decibels(gentle, 3.5, 5.5) - decibels(off, 3.5, 5.5), 1.0);
        assertEquals(-18.0, decibels(strong, 3.5, 5.5) - decibels(off, 3.5, 5.5), 1.5);

        //The tone, 20 dB - 6 dB above the noise of the channel, keeps its level
        assertEquals(0.0, decibels(strong, 0.5, 2.5) - decibels(off, 0.5, 2.5), 0.5);
    }

    @Test
    void aStrongTransmissionIsLeftAlone()
    {
        float[] off = decode(NoiseReduction.OFF, 50.0);
        float[] strong = decode(NoiseReduction.STRONG, 50.0);
        assertEquals(0.0, decibels(strong, 0.5, 2.5) - decibels(off, 0.5, 2.5), 0.05);

        double difference = 0.0;
        double power = 0.0;

        for(int x = 4000; x < 20000; x++)
        {
            difference += Math.pow(strong[x] - off[x], 2.0);
            power += Math.pow(off[x], 2.0);
        }

        assertTrue(10.0 * Math.log10(difference / power) < -40.0, "difference " + 10.0 * Math.log10(difference / power));
    }

    @Test
    void theSettingIsSavedAsAnAttribute() throws Exception
    {
        XmlMapper mapper = new XmlMapper();
        DecodeConfigAM config = new DecodeConfigAM();
        config.setNoiseReduction(NoiseReduction.GENTLE);
        String xml = mapper.writeValueAsString(config);
        assertTrue(xml.contains("noise_reduction=\"GENTLE\""), xml);
        assertEquals(NoiseReduction.GENTLE, mapper.readValue(xml, DecodeConfigAM.class).getNoiseReduction());

        //A playlist saved before the setting existed, or by upstream
        String without = xml.replace(" noise_reduction=\"GENTLE\"", "");
        assertEquals(NoiseReduction.OFF, mapper.readValue(without, DecodeConfigAM.class).getNoiseReduction());
    }

    @Test
    void theSettingIsCopied()
    {
        DecodeConfigAM config = new DecodeConfigAM();
        config.setNoiseReduction(NoiseReduction.STRONG);
        assertEquals(NoiseReduction.STRONG, ((DecodeConfigAM)DecoderFactory.copy(config)).getNoiseReduction());
    }
}
