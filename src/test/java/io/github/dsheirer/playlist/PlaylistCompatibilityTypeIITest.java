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
package io.github.dsheirer.playlist;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.xml.JacksonXmlModule;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import io.github.dsheirer.alias.Alias;
import io.github.dsheirer.alias.id.AliasID;
import io.github.dsheirer.alias.id.radio.Radio;
import io.github.dsheirer.alias.id.talkgroup.Talkgroup;
import io.github.dsheirer.controller.channel.Channel;
import io.github.dsheirer.module.decode.DecoderFactory;
import io.github.dsheirer.module.decode.edacs.DecodeConfigEDACS;
import io.github.dsheirer.module.decode.edacs.type.VoiceMode;
import io.github.dsheirer.module.decode.moto.DecodeConfigMotorolaTypeII;
import io.github.dsheirer.module.decode.moto.type.AnalogDeemphasis;
import io.github.dsheirer.module.decode.moto.type.BandplanType;
import io.github.dsheirer.module.decode.moto.type.NoiseReduction;
import io.github.dsheirer.protocol.Protocol;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (ap-38): a playlist saved by ap-37, with channels and aliases of the fork's own Motorola Type II and EDACS
 * decoders, is converted to upstream's decoders when it is read, with every setting kept.  Type II, EDACS and TETRA
 * channels and identifiers stay out of the playlist file that upstream reads, and come back from the companion.
 *
 * The two resource files were written by ap-37 (commit ce231954) with PlaylistCompatibility.prepareSave().
 */
public class PlaylistCompatibilityTypeIITest
{
    private static ObjectMapper mapper()
    {
        JacksonXmlModule xmlModule = new JacksonXmlModule();
        xmlModule.setDefaultUseWrapper(false);
        ObjectMapper mapper = new XmlMapper(xmlModule).configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper;
    }

    private static String resource(String name) throws Exception
    {
        try(var stream = PlaylistCompatibilityTypeIITest.class.getResourceAsStream("/playlist/" + name))
        {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static PlaylistV2 loadLegacy() throws Exception
    {
        PlaylistCompatibility.LoadResult result = PlaylistCompatibility.prepareLoad(resource("ap37.xml"),
            resource("ap37.ap.xml"));
        //3 Type II channels, 2 Type II alias identifiers
        assertEquals(5, result.convertedTypeII());
        assertEquals(5, result.restoredChannels());
        assertEquals(4, result.restoredAliasIds());
        return mapper().readValue(result.xml(), PlaylistV2.class);
    }

    private static Channel channel(PlaylistV2 playlist, String name)
    {
        return playlist.getChannels().stream().filter(c -> c.getName().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void typeIIChannelsOfAp37AreConverted() throws Exception
    {
        PlaylistV2 playlist = loadLegacy();
        assertEquals(6, playlist.getChannels().size());

        DecodeConfigMotorolaTypeII config = (DecodeConfigMotorolaTypeII)channel(playlist, "MSP Control")
            .getDecodeConfiguration();
        assertEquals(BandplanType.EIGHT_HUNDRED_DOMESTIC_SPLINTER, config.getBandplanType());
        assertEquals(6, config.getTrafficChannelPoolSize());
        assertEquals(120, config.getMaximumCallSeconds());
        assertTrue(config.getIgnoreUnaliasedTalkgroups());
        assertEquals(14, config.getSite());
        assertEquals(NoiseReduction.GENTLE, config.getNoiseReduction());
        assertEquals(500, config.getAudioHangtimeMs());
        assertTrue(config.isGraphicEQEnabled());
        assertEquals(-6.0, config.getGraphicEQBandGains()[1]);
        assertEquals(3.0, config.getGraphicEQBandGains()[19]);
        //The fork's decoder had no de-emphasis, so the audio stays as it was
        assertEquals(AnalogDeemphasis.NONE, config.getAnalogDeemphasis());

        DecodeConfigMotorolaTypeII standard = (DecodeConfigMotorolaTypeII)channel(playlist, "MSP Standard")
            .getDecodeConfiguration();
        assertEquals(BandplanType.EIGHT_HUNDRED_DOMESTIC, standard.getBandplanType());
        assertEquals(AnalogDeemphasis.NONE, standard.getAnalogDeemphasis());

        //Defaults of the fork's decoder: rebanded, 20 traffic channels, 180 second call limit
        DecodeConfigMotorolaTypeII defaults = (DecodeConfigMotorolaTypeII)channel(playlist, "MSP Default")
            .getDecodeConfiguration();
        assertEquals(BandplanType.EIGHT_HUNDRED_REBANDED, defaults.getBandplanType());
        assertEquals(20, defaults.getTrafficChannelPoolSize());
        assertEquals(180, defaults.getMaximumCallSeconds());
        assertFalse(defaults.getIgnoreUnaliasedTalkgroups());
        assertEquals(0, defaults.getSite());
        assertEquals(NoiseReduction.OFF, defaults.getNoiseReduction());
        assertFalse(defaults.isGraphicEQEnabled());
        assertEquals(AnalogDeemphasis.NONE, defaults.getAnalogDeemphasis());

        //A channel made in this build has upstream's de-emphasis default
        assertEquals(DecodeConfigMotorolaTypeII.ANALOG_DEEMPHASIS_DEFAULT,
            new DecodeConfigMotorolaTypeII().getAnalogDeemphasis());
    }

    @Test
    void edacsChannelsOfAp37AreConverted() throws Exception
    {
        PlaylistV2 playlist = loadLegacy();
        DecodeConfigEDACS config = (DecodeConfigEDACS)channel(playlist, "MBTA Control").getDecodeConfiguration();
        assertEquals("860000000,0,861012500,862025000", config.getLcnFrequencies());
        assertEquals(860_000_000L, config.getFrequency(1));
        assertEquals(0L, config.getFrequency(2));
        assertEquals(861_012_500L, config.getFrequency(3));
        assertEquals(862_025_000L, config.getFrequency(4));
        assertEquals(90, config.getMaximumCallSeconds());
        assertEquals(5, config.getTrafficChannelPoolSize());
        assertTrue(config.getIgnoreUnaliasedTalkgroups());
        assertTrue(config.isEsk());
        assertEquals(250, config.getAudioHangtimeMs());
        assertTrue(config.isGraphicEQEnabled());
        assertEquals(2.0, config.getGraphicEQBandGains()[0]);
        assertEquals(-4.0, config.getGraphicEQBandGains()[19]);
        assertEquals(VoiceMode.AUTO, config.getVoiceMode());

        DecodeConfigEDACS defaults = (DecodeConfigEDACS)channel(playlist, "EDACS Default").getDecodeConfiguration();
        assertEquals("857000000", defaults.getLcnFrequencies());
        assertFalse(defaults.isEsk());
        assertEquals(180, defaults.getMaximumCallSeconds());
        assertEquals(20, defaults.getTrafficChannelPoolSize());
    }

    @Test
    void aliasIdentifiersOfAp37AreConverted() throws Exception
    {
        PlaylistV2 playlist = loadLegacy();
        Alias troop = playlist.getAliases().stream().filter(a -> a.getName().equals("Troop A")).findFirst()
            .orElseThrow();
        List<AliasID> ids = troop.getAliasIdentifiers();
        assertEquals(3, ids.size());
        assertTrue(ids.stream().anyMatch(id -> id instanceof Talkgroup t &&
            t.getProtocol() == Protocol.MOTOROLA_TYPE_II && t.getValue() == 40624));
        assertTrue(ids.stream().anyMatch(id -> id instanceof Radio r &&
            r.getProtocol() == Protocol.MOTOROLA_TYPE_II && r.getValue() == 52612));
        assertTrue(ids.stream().anyMatch(id -> id instanceof Talkgroup t && t.getProtocol() == Protocol.APCO25));

        Alias bus = playlist.getAliases().stream().filter(a -> a.getName().equals("Bus Ops")).findFirst()
            .orElseThrow();
        assertTrue(bus.getAliasIdentifiers().stream().anyMatch(id -> id instanceof Talkgroup t &&
            t.getProtocol() == Protocol.EDACS && t.getValue() == 1234));
        assertTrue(bus.getAliasIdentifiers().stream().anyMatch(id -> id instanceof Radio r &&
            r.getProtocol() == Protocol.EDACS && r.getValue() == 5678));
    }

    /**
     * Saving the converted playlist and reading it again gives the same playlist, with nothing converted the second
     * time, and the file for upstream has no Type II, EDACS or fork-only content.
     */
    @Test
    void convertedPlaylistRoundTrips() throws Exception
    {
        ObjectMapper mapper = mapper();
        PlaylistV2 playlist = loadLegacy();
        String complete = mapper.writeValueAsString(playlist);
        assertFalse(complete.contains("decodeConfigSmartNet"), complete);
        assertFalse(complete.contains("SMARTNET"), complete);
        assertFalse(complete.contains("band_plan"), complete);
        assertFalse(complete.contains("system_key"), complete);
        assertFalse(complete.contains("lcn_frequencies"), complete);

        PlaylistCompatibility.SaveFiles files = PlaylistCompatibility.prepareSave(complete, "s1");
        assertFalse(files.playlist().contains("decodeConfigMotorolaTypeII"), files.playlist());
        assertFalse(files.playlist().contains("decodeConfigEDACS"), files.playlist());
        assertFalse(files.playlist().contains("MOTOROLA_TYPE_II"), files.playlist());
        assertFalse(files.playlist().contains("\"EDACS\""), files.playlist());
        assertTrue(files.playlist().contains("APCO25"), "other identifiers stay");
        assertEquals(1, mapper.readValue(files.playlist(), PlaylistV2.class).getChannels().size());

        PlaylistCompatibility.LoadResult result = PlaylistCompatibility.prepareLoad(files.playlist(), files.companion());
        assertEquals(0, result.convertedTypeII());
        assertEquals(5, result.restoredChannels());
        assertEquals(4, result.restoredAliasIds());
        PlaylistV2 loaded = mapper.readValue(result.xml(), PlaylistV2.class);
        assertEquals(complete, mapper.writeValueAsString(loaded));

        //After another program saved the playlist file without the fork's stamp
        PlaylistV2 upstream = mapper.readValue(files.playlist(), PlaylistV2.class);
        upstream.getChannels().get(0).setName("Fire Dispatch");
        PlaylistCompatibility.LoadResult foreign = PlaylistCompatibility.prepareLoad(
            mapper.writeValueAsString(upstream), files.companion());
        assertTrue(foreign.foreignWriter());
        PlaylistV2 merged = mapper.readValue(foreign.xml(), PlaylistV2.class);
        assertEquals(6, merged.getChannels().size());
        assertTrue(merged.getChannels().stream().anyMatch(c -> c.getName().equals("Fire Dispatch")));
        assertEquals(3, merged.getAliases().stream().filter(a -> a.getName().equals("Troop A")).findFirst()
            .orElseThrow().getAliasIdentifiers().size());
    }

    /**
     * The settings that the fork adds are saved and loaded, and go to the copy of a channel.
     */
    @Test
    void forkSettingsAreSavedAndCopied() throws Exception
    {
        DecodeConfigMotorolaTypeII config = new DecodeConfigMotorolaTypeII();
        config.setSite(14);
        config.setIgnoreUnaliasedTalkgroups(true);
        config.setMaximumCallSeconds(60);
        config.setNoiseReduction(NoiseReduction.STRONG);
        config.setGraphicEQEnabled(true);
        DecodeConfigMotorolaTypeII loaded = mapper().readValue(mapper().writeValueAsString(config),
            DecodeConfigMotorolaTypeII.class);
        assertEquals(14, loaded.getSite());
        assertTrue(loaded.getIgnoreUnaliasedTalkgroups());
        assertEquals(60, loaded.getMaximumCallSeconds());
        assertEquals(NoiseReduction.STRONG, loaded.getNoiseReduction());
        assertTrue(loaded.isGraphicEQEnabled());
        assertEquals(DecodeConfigMotorolaTypeII.ANALOG_DEEMPHASIS_DEFAULT, loaded.getAnalogDeemphasis());

        DecodeConfigMotorolaTypeII copy = (DecodeConfigMotorolaTypeII)DecoderFactory.copy(config);
        assertEquals(14, copy.getSite());
        assertTrue(copy.getIgnoreUnaliasedTalkgroups());
        assertEquals(60, copy.getMaximumCallSeconds());
        assertTrue(copy.isGraphicEQEnabled());

        DecodeConfigEDACS edacs = new DecodeConfigEDACS();
        edacs.setIgnoreUnaliasedTalkgroups(true);
        edacs.setMaximumCallSeconds(45);
        DecodeConfigEDACS edacsCopy = (DecodeConfigEDACS)DecoderFactory.copy(edacs);
        assertTrue(edacsCopy.getIgnoreUnaliasedTalkgroups());
        assertEquals(45, edacsCopy.getMaximumCallSeconds());
    }
}
