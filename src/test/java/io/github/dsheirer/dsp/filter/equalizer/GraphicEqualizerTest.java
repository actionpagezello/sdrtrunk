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
package io.github.dsheirer.dsp.filter.equalizer;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.xml.JacksonXmlModule;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import io.github.dsheirer.module.decode.edacs.DecodeConfigEDACS;
import io.github.dsheirer.module.decode.p25.phase1.DecodeConfigP25Phase1;
import io.github.dsheirer.module.decode.smartnet.DecodeConfigSmartNet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork: the 20-band equalizer (280 Hz - 3 kHz with a band limit, ap-27), and conversion of settings saved for the
 * earlier 20-band (ap-11) and 10-band equalizers.
 */
public class GraphicEqualizerTest
{
    private static final double[] LEGACY = {-6, -3, 0, 2, 4, 6, 4, 2, 0, 3};

    private static ObjectMapper mapper()
    {
        JacksonXmlModule xmlModule = new JacksonXmlModule();
        xmlModule.setDefaultUseWrapper(false);
        return new XmlMapper(xmlModule).configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    @Test
    public void bandsRunFrom280HzTo3000Hz()
    {
        assertEquals(20, GraphicEqualizer.BAND_COUNT);
        assertEquals(20, GraphicEqualizer.DEFAULT_CENTER_FREQUENCIES.length);
        assertEquals(20, GraphicEqualizer.BAND_LABELS.length);
        assertEquals(20, GraphicEqualizer.BAND_SHORT_LABELS.length);
        assertEquals(280.0, GraphicEqualizer.DEFAULT_CENTER_FREQUENCIES[0]);
        assertEquals(3000.0, GraphicEqualizer.DEFAULT_CENTER_FREQUENCIES[19]);

        for(int i = 1; i < GraphicEqualizer.BAND_COUNT; i++)
        {
            double ratio = GraphicEqualizer.DEFAULT_CENTER_FREQUENCIES[i] / GraphicEqualizer.DEFAULT_CENTER_FREQUENCIES[i - 1];
            assertTrue(ratio > 1.08 && ratio < 1.18, "band " + i + " spacing " + ratio);
        }
    }

    /**
     * Gain in dB of a tone through the equalizer, after it has settled
     */
    private static double gainDb(GraphicEqualizer equalizer, double frequency)
    {
        double peak = 0;

        for(int n = 0; n < 24000; n++)
        {
            float out = equalizer.process((float)(0.1 * Math.sin(2 * Math.PI * frequency * n / 8000.0)));

            if(n > 16000)
            {
                peak = Math.max(peak, Math.abs(out));
            }
        }

        return 20 * Math.log10(peak / 0.1);
    }

    @Test
    public void audioBelow280HzAndAbove3000HzIsRemoved()
    {
        GraphicEqualizer equalizer = new GraphicEqualizer(8000);
        equalizer.setEnabled(true);

        //Every band at 0 dB: the band between 280 Hz and 3 kHz is passed
        for(double frequency : new double[]{280, 300, 500, 1000, 2000, 2900, 3000})
        {
            double gain = gainDb(equalizer, frequency);
            assertTrue(gain > -1.5 && gain < 0.2, frequency + " Hz gain " + gain);
        }

        assertTrue(gainDb(equalizer, 200) < -15, "200 Hz gain " + gainDb(equalizer, 200));
        assertTrue(gainDb(equalizer, 150) < -30, "150 Hz gain " + gainDb(equalizer, 150));
        assertTrue(gainDb(equalizer, 60) < -60, "60 Hz gain " + gainDb(equalizer, 60));
        assertTrue(gainDb(equalizer, 3400) < -20, "3400 Hz gain " + gainDb(equalizer, 3400));
        assertTrue(gainDb(equalizer, 3700) < -50, "3700 Hz gain " + gainDb(equalizer, 3700));
    }

    @Test
    public void disabledEqualizerLeavesTheAudioUnchanged()
    {
        GraphicEqualizer equalizer = new GraphicEqualizer(8000);
        float[] samples = new float[800];

        for(int n = 0; n < samples.length; n++)
        {
            samples[n] = (float)(0.1 * Math.sin(2 * Math.PI * 100 * n / 8000.0));
        }

        float[] expected = samples.clone();
        assertArrayEquals(expected, equalizer.process(samples));
        assertEquals(0.05f, equalizer.process(0.05f));
    }

    @Test
    public void oneBandBoostsItsOwnFrequencyAndLittleOfItsNeighbors()
    {
        GraphicEqualizer equalizer = new GraphicEqualizer(8000);
        equalizer.setEnabled(true);
        equalizer.setBandGain(10, 6.0);
        assertEquals(6.0, gainDb(equalizer, 980), 0.3);
        assertTrue(gainDb(equalizer, 860) < 2.0);
        assertTrue(gainDb(equalizer, 1100) < 2.0);
    }

    @Test
    public void settingsOfTheEarlierTwentyBandEqualizerAreConvertedByFrequency()
    {
        //Earlier bands: 170, 200, 240, 280, 330, 390, 460, 550, 650, 770, 920, 1100, 1300, 1500, 1800, 2100, 2500,
        //2900, 3200, 3500
        double[] previous = {-12, -12, -6, 2, 2, 2, 4, 0, 0, 0, 0, 6, 0, 0, -3, 5, 0, -4, -8, 12};
        double[] gains = GraphicEqualizer.fromPreviousGains(previous);
        assertEquals(20, gains.length);
        assertEquals(2.0, gains[0], "280 Hz is a band of both");
        assertEquals(2.0, gains[1], "320 Hz, between 280 and 330 Hz");
        assertEquals(4.0, gains[4], "460 Hz is a band of both");
        assertEquals(6.0, gains[11], "1.1 kHz is a band of both");
        assertEquals(-3.0, gains[15], "1.8 kHz is a band of both");
        assertEquals(3.5, gains[16], "2.05 kHz, most of the way from 1.8 kHz (-3) to 2.1 kHz (5)");
        assertEquals(-5.5, gains[19], "3 kHz, a third of the way from 2.9 kHz (-4) to 3.2 kHz (-8)");

        for(double gain : gains)
        {
            assertEquals(Math.round(gain * 2) / 2.0, gain, "half dB steps");
        }

        //Flat stays flat, and the bands with no counterpart go back flat
        assertArrayEquals(new double[20], GraphicEqualizer.fromPreviousGains(new double[20]));
        double[] back = GraphicEqualizer.toPreviousGains(gains);
        assertEquals(0.0, back[0]);
        assertEquals(0.0, back[2]);
        assertEquals(0.0, back[19]);
        assertEquals(2.0, back[3]);
        assertEquals(6.0, back[11]);
    }

    @Test
    public void tenBandSettingsAreConvertedThroughTheEarlierTwentyBands()
    {
        double[] gains = GraphicEqualizer.fromLegacyGains(LEGACY);
        assertEquals(20, gains.length);
        assertEquals(-3.0, gains[0], "280 Hz was the second of the ten bands");
        assertEquals(6.0, gains[11], "1.1 kHz was the sixth");
        assertEquals(4.5, gains[13], "1.4 kHz, between 1.3 kHz (5) and 1.5 kHz (4)");
        assertEquals(2.0, gains[16], "2.05 kHz, just below 2.1 kHz, the eighth (2)");
        assertArrayEquals(gains, GraphicEqualizer.normalizeGains(LEGACY));

        double[] legacy = GraphicEqualizer.toLegacyGains(gains);
        assertEquals(10, legacy.length);
        assertEquals(0.0, legacy[0], "200 Hz has no band now");
        assertEquals(-3.0, legacy[1]);
        assertEquals(6.0, legacy[5]);
        assertEquals(2.0, legacy[7]);
        assertEquals(0.0, legacy[9], "3.5 kHz has no band now");
    }

    @Test
    public void normalizedGainsAreClampedAndSized()
    {
        double[] gains = GraphicEqualizer.normalizeGains(new double[]{20, -20, 1});
        assertEquals(20, gains.length);
        assertEquals(12.0, gains[0]);
        assertEquals(-12.0, gains[1]);
        assertEquals(1.0, gains[2]);
        assertEquals(0.0, gains[19]);
        assertEquals(20, GraphicEqualizer.normalizeGains(null).length);
    }

    @Test
    public void allBandsBoostedAddUpToAboutWhatTheEarlierEqualizersGave()
    {
        //All 20 bands at +6 dB: neighboring bands add up to between +5 and +10.5 dB across the bands
        GraphicEqualizer equalizer = new GraphicEqualizer(8000);
        equalizer.setEnabled(true);
        double[] gains = new double[20];
        java.util.Arrays.fill(gains, 6.0);
        equalizer.setBandGains(gains);

        for(double frequency : new double[]{500, 715, 1000, 1500, 2000})
        {
            double gain = gainDb(equalizer, frequency);
            assertTrue(gain > 5 && gain < 10.5, frequency + " Hz gain " + gain);
        }
    }

    /**
     * Removes an element and its content
     */
    private static String remove(String xml, String element)
    {
        int start = xml.indexOf("<" + element + ">");
        int end = xml.indexOf("</" + element + ">") + element.length() + 3;
        assertTrue(start > 0, xml);
        return xml.substring(0, start) + xml.substring(end);
    }

    /**
     * Replaces the content of an element with the gains
     */
    private static String replace(String xml, String element, String item, double[] values)
    {
        int start = xml.indexOf("<" + element + ">") + element.length() + 2;
        int end = xml.indexOf("</" + element + ">");
        assertTrue(start > element.length() + 2 && end > 0, xml);
        StringBuilder gains = new StringBuilder();

        for(double value : values)
        {
            gains.append("<").append(item).append(">").append(value).append("</").append(item).append(">");
        }

        return xml.substring(0, start) + gains + xml.substring(end);
    }

    @Test
    public void playlistsWithOnlyTheTenBandElementAreConverted() throws Exception
    {
        DecodeConfigP25Phase1 old = new DecodeConfigP25Phase1();
        old.setGraphicEQBandGains(new double[20]);
        //Simulate a playlist saved by ap-10: only the 10-band element
        String xml = mapper().writeValueAsString(old);
        xml = remove(remove(xml, "graphic_eq_band_gains_280_3000"), "graphic_eq_band_gains_20");
        xml = replace(xml, "graphic_eq_band_gains_200_3500", "gain", LEGACY);

        DecodeConfigP25Phase1 loaded = mapper().readValue(xml, DecodeConfigP25Phase1.class);
        assertArrayEquals(GraphicEqualizer.fromLegacyGains(LEGACY), loaded.getGraphicEQBandGains());
    }

    @Test
    public void playlistsSavedWithTheEarlierTwentyBandEqualizerAreConverted() throws Exception
    {
        double[] previous = {-12, -12, -6, 2, 2, 2, 4, 0, 0, 0, 0, 6, 0, 0, -3, 5, 0, -4, -8, 12};
        double[] expected = GraphicEqualizer.fromPreviousGains(previous);

        //Simulate a playlist saved by ap-11 to ap-26: the earlier 20-band element and the 10-band one, in both orders
        DecodeConfigP25Phase1 p25 = new DecodeConfigP25Phase1();
        p25.setGraphicEQBandGains(new double[20]);
        String xml = remove(mapper().writeValueAsString(p25), "graphic_eq_band_gains_280_3000");
        xml = replace(xml, "graphic_eq_band_gains_20", "band_gain", previous);
        xml = replace(xml, "graphic_eq_band_gains_200_3500", "gain", LEGACY);
        assertArrayEquals(expected, mapper().readValue(xml, DecodeConfigP25Phase1.class).getGraphicEQBandGains());

        //The order the elements are written in isn't fixed, so swap whichever comes first with the other
        int twenty = xml.indexOf("<graphic_eq_band_gains_20>");
        int twentyEnd = xml.indexOf("</graphic_eq_band_gains_20>") + "</graphic_eq_band_gains_20>".length();
        int ten = xml.indexOf("<graphic_eq_band_gains_200_3500>");
        int tenEnd = xml.indexOf("</graphic_eq_band_gains_200_3500>") + "</graphic_eq_band_gains_200_3500>".length();
        assertTrue(twenty > 0 && ten > 0 && twenty != ten, xml);
        int first = Math.min(twenty, ten);
        int firstEnd = twenty < ten ? twentyEnd : tenEnd;
        int second = Math.max(twenty, ten);
        int secondEnd = twenty < ten ? tenEnd : twentyEnd;
        String swapped = xml.substring(0, first) + xml.substring(second, secondEnd) +
            xml.substring(firstEnd, second) + xml.substring(first, firstEnd) + xml.substring(secondEnd);
        assertTrue(swapped.indexOf("<graphic_eq_band_gains_20>") != twenty, "the elements changed places");
        assertArrayEquals(expected, mapper().readValue(swapped, DecodeConfigP25Phase1.class).getGraphicEQBandGains());

        DecodeConfigEDACS edacs = new DecodeConfigEDACS();
        edacs.setGraphicEQBandGains(new double[20]);
        String edacsXml = remove(mapper().writeValueAsString(edacs), "graphic_eq_band_gains_280_3000");
        edacsXml = replace(edacsXml, "graphic_eq_band_gains_20", "band_gain", previous);
        assertArrayEquals(expected, mapper().readValue(edacsXml, DecodeConfigEDACS.class).getGraphicEQBandGains());

        DecodeConfigSmartNet smartNet = new DecodeConfigSmartNet();
        smartNet.setGraphicEQBandGains(new double[20]);
        String smartNetXml = remove(mapper().writeValueAsString(smartNet), "graphic_eq_band_gains_280_3000");
        smartNetXml = replace(smartNetXml, "graphic_eq_band_gains_20", "band_gain", previous);
        assertArrayEquals(expected,
            mapper().readValue(smartNetXml, DecodeConfigSmartNet.class).getGraphicEQBandGains());
    }

    @Test
    public void allThreeElementsAreWrittenAndTheCurrentOneIsUsed() throws Exception
    {
        double[] twenty = new double[20];

        for(int i = 0; i < 20; i++)
        {
            twenty[i] = i % 2 == 0 ? 1.5 : -2.0;
        }

        DecodeConfigEDACS edacs = new DecodeConfigEDACS();
        edacs.setGraphicEQBandGains(twenty);
        String xml = mapper().writeValueAsString(edacs);
        assertTrue(xml.contains("<graphic_eq_band_gains_280_3000>"), xml);
        assertTrue(xml.contains("<graphic_eq_band_gains_20>"), xml);
        assertTrue(xml.contains("<graphic_eq_band_gains_200_3500>"), xml);
        assertArrayEquals(twenty, mapper().readValue(xml, DecodeConfigEDACS.class).getGraphicEQBandGains());

        DecodeConfigSmartNet smartNet = new DecodeConfigSmartNet();
        smartNet.setGraphicEQBandGains(twenty);
        String smartNetXml = mapper().writeValueAsString(smartNet);
        assertArrayEquals(twenty, mapper().readValue(smartNetXml, DecodeConfigSmartNet.class).getGraphicEQBandGains());

        DecodeConfigP25Phase1 p25 = new DecodeConfigP25Phase1();
        p25.setGraphicEQBandGains(twenty);
        String p25Xml = mapper().writeValueAsString(p25);
        assertArrayEquals(twenty, mapper().readValue(p25Xml, DecodeConfigP25Phase1.class).getGraphicEQBandGains());

        //The current element is used wherever it is among the earlier ones
        int current = p25Xml.indexOf("<graphic_eq_band_gains_280_3000>");
        int currentEnd = p25Xml.indexOf("</graphic_eq_band_gains_280_3000>") + "</graphic_eq_band_gains_280_3000>".length();
        String moved = p25Xml.substring(0, current) + p25Xml.substring(currentEnd);
        int close = moved.lastIndexOf("</");
        moved = moved.substring(0, close) + p25Xml.substring(current, currentEnd) + moved.substring(close);
        assertArrayEquals(twenty, mapper().readValue(moved, DecodeConfigP25Phase1.class).getGraphicEQBandGains());
        String first = p25Xml.substring(0, current) + p25Xml.substring(currentEnd);
        int open = first.indexOf(">") + 1;
        first = first.substring(0, open) + p25Xml.substring(current, currentEnd) + first.substring(open);
        assertArrayEquals(twenty, mapper().readValue(first, DecodeConfigP25Phase1.class).getGraphicEQBandGains());
    }
}
