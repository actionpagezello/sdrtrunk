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

package io.github.dsheirer.module.decode.p25.phase1;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import io.github.dsheirer.module.decode.config.AccessCodeFilter;
import io.github.dsheirer.module.decode.config.DecodeConfiguration;
import io.github.dsheirer.module.decode.p25.phase2.DecodeConfigP25Phase2;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork: playlists saved before ap-25 carry the fork's own NAC filter.  It loads as upstream's access code filter.
 */
public class LegacyNacFilterTest
{
    private static final XmlMapper MAPPER = (XmlMapper)new XmlMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static DecodeConfiguration read(String xml) throws Exception
    {
        return MAPPER.readValue(xml, DecodeConfiguration.class);
    }

    @Test
    public void enabledForkFilterBecomesAnEnabledIncludeFilter() throws Exception
    {
        DecodeConfiguration config = read("<decode_configuration type=\"decodeConfigP25Phase1\" modulation=\"C4FM\" " +
            "nacFilterEnabled=\"true\"><allowedNACs><nac>918</nac><nac>659</nac></allowedNACs></decode_configuration>");

        AccessCodeFilter filter = assertInstanceOf(DecodeConfigP25Phase1.class, config).getNacFilter();
        assertTrue(filter.isEnabled());
        assertEquals(AccessCodeFilter.Mode.INCLUDE, filter.getMode());
        assertEquals(Set.of(918, 659), filter.getValueSet());
        assertTrue(filter.passes(918));
        assertFalse(filter.passes(100));
    }

    @Test
    public void listBeforeTheAttributeGivesTheSameResult() throws Exception
    {
        //The list arrives before the enabled flag when the flag is written as an element
        DecodeConfiguration config = read("<decode_configuration type=\"decodeConfigP25Phase1\" modulation=\"C4FM\">" +
            "<allowedNACs><nac>918</nac></allowedNACs><nacFilterEnabled>true</nacFilterEnabled></decode_configuration>");

        AccessCodeFilter filter = ((DecodeConfigP25Phase1)config).getNacFilter();
        assertTrue(filter.isEnabled());
        assertEquals(Set.of(918), filter.getValueSet());
    }

    @Test
    public void disabledForkFilterKeepsItsValuesButStaysOff() throws Exception
    {
        DecodeConfiguration config = read("<decode_configuration type=\"decodeConfigP25Phase1\" modulation=\"C4FM\" " +
            "nacFilterEnabled=\"false\"><allowedNACs><nac>918</nac></allowedNACs></decode_configuration>");

        AccessCodeFilter filter = ((DecodeConfigP25Phase1)config).getNacFilter();
        assertFalse(filter.isEnabled());
        assertEquals(Set.of(918), filter.getValueSet());
        assertTrue(filter.passes(100), "A filter that is off passes every NAC");
    }

    @Test
    public void channelWithoutAForkFilterHasNoFilter() throws Exception
    {
        DecodeConfiguration config = read("<decode_configuration type=\"decodeConfigP25Phase1\" modulation=\"C4FM\" " +
            "nacFilterEnabled=\"false\"><allowedNACs/></decode_configuration>");

        AccessCodeFilter filter = ((DecodeConfigP25Phase1)config).getNacFilter();
        assertFalse(filter.isEnabled());
        assertTrue(filter.getValueSet().isEmpty());
    }

    @Test
    public void convertedFilterIsSavedInTheNewFormOnly() throws Exception
    {
        DecodeConfiguration config = read("<decode_configuration type=\"decodeConfigP25Phase1\" modulation=\"C4FM\" " +
            "nacFilterEnabled=\"true\"><allowedNACs><nac>918</nac></allowedNACs></decode_configuration>");

        String saved = MAPPER.writeValueAsString(config);
        assertTrue(saved.contains("nac_access_filter"), saved);
        assertFalse(saved.contains("allowedNACs"), saved);
        assertFalse(saved.contains("nacFilterEnabled"), saved);

        AccessCodeFilter reloaded = ((DecodeConfigP25Phase1)read(saved)).getNacFilter();
        assertTrue(reloaded.isEnabled());
        assertEquals(Set.of(918), reloaded.getValueSet());
    }

    @Test
    public void phase2ChannelWithTheOldAttributesStillLoads() throws Exception
    {
        DecodeConfiguration config = read("<decode_configuration type=\"decodeConfigP25Phase2\" " +
            "nacFilterEnabled=\"false\"><allowedNACs/></decode_configuration>");

        assertInstanceOf(DecodeConfigP25Phase2.class, config);
    }
}
