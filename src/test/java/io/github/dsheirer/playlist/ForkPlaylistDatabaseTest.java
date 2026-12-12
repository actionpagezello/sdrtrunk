/*
 * AP-fork test.
 */
package io.github.dsheirer.playlist;

import io.github.dsheirer.alias.Alias;
import io.github.dsheirer.alias.id.nac.Nac;
import io.github.dsheirer.alias.id.talkgroup.Talkgroup;
import io.github.dsheirer.audio.broadcast.BroadcastConfiguration;
import io.github.dsheirer.audio.broadcast.code3stream.Code3StreamConfiguration;
import io.github.dsheirer.audio.broadcast.zello.ZelloConfiguration;
import io.github.dsheirer.audio.broadcast.zello.ZelloConsumerConfiguration;
import io.github.dsheirer.controller.channel.Channel;
import io.github.dsheirer.database.DatabaseConfiguration;
import io.github.dsheirer.database.DatabaseManager;
import io.github.dsheirer.database.DatabaseType;
import io.github.dsheirer.module.decode.moto.DecodeConfigMotorolaTypeII;
import io.github.dsheirer.protocol.Protocol;
import io.github.dsheirer.settings.Setting;
import io.github.dsheirer.settings.Settings;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork: a playlist file of this fork, with its companion file, moves into the playlist database complete - the
 * streams, alias identifiers and channels that upstream SDRTrunk can't read included - and an export writes the two
 * files again.
 */
public class ForkPlaylistDatabaseTest
{
    @TempDir
    Path mTempDir;

    private Settings mSettings;
    private DatabaseManager mDatabaseManager;

    @BeforeEach
    void setUp()
    {
        clearPreferences();
        mSettings = new Settings();
        mSettings.getDirectorySettings().setDirectoryApplicationRoot(mTempDir);
        mSettings.getDatabaseSettings().setDatabaseConfiguration(
            new DatabaseConfiguration(DatabaseType.H2, "", 0, "", DatabaseConfiguration.DEFAULT_SCHEMA, "", ""));
    }

    @AfterEach
    void tearDown()
    {
        if(mDatabaseManager != null)
        {
            mDatabaseManager.stop();
        }

        mSettings.getDirectorySettings().resetDirectoryApplicationRoot();
        clearPreferences();
    }

    private static void clearPreferences()
    {
        Setting.PLAYLIST_ACTIVE.with().remove();
        Setting.PLAYLIST_LIST.with().remove();
        Setting.PLAYLIST_PATH.with().remove();
        Setting.DATABASE_TYPE.with().remove();
        Setting.DATABASE_SCHEMA.with().remove();
    }

    private static PlaylistV2 createForkPlaylist()
    {
        PlaylistV2 playlist = PlaylistCodecTest.createPlaylist();

        ZelloConfiguration zello = new ZelloConfiguration();
        zello.setName("Zello Work");
        zello.setNetworkName("example");
        zello.setChannel("Fire");
        playlist.getBroadcastConfigurations().add(zello);

        ZelloConsumerConfiguration consumer = new ZelloConsumerConfiguration();
        consumer.setName("Zello Friends");
        consumer.setChannel("Police");
        playlist.getBroadcastConfigurations().add(consumer);

        Code3StreamConfiguration code3 = new Code3StreamConfiguration();
        code3.setName("Code 3");
        code3.setHost("https://example.com/api/call-upload");
        code3.setSystemID(7);
        playlist.getBroadcastConfigurations().add(code3);

        Alias alias = new Alias("Channel 2 NAC");
        alias.setAliasListName("Metro");
        alias.addAliasID(new Talkgroup(Protocol.APCO25, 77));
        alias.addAliasID(new Nac());
        playlist.getAliases().add(alias);

        Channel typeII = new Channel("Type II Control");
        typeII.setSystem("State");
        typeII.setSite("Boston");
        DecodeConfigMotorolaTypeII decode = new DecodeConfigMotorolaTypeII();
        decode.setSite(14);
        typeII.setDecodeConfiguration(decode);
        playlist.getChannels().add(typeII);
        return playlist;
    }

    private static List<String> streamNames(PlaylistV2 playlist)
    {
        return playlist.getBroadcastConfigurations().stream().map(BroadcastConfiguration::getName).sorted().toList();
    }

    @Test
    void forkPlaylistFileMovesIntoTheDatabaseComplete() throws Exception
    {
        Path file = mSettings.getDirectorySettings().getDirectoryPlaylist().resolve("default.xml");
        Path companion = PlaylistCompatibility.getCompanion(file);
        PlaylistCodec.writeFile(createForkPlaylist(), file);

        //The playlist file is the part upstream can read; the companion has everything
        String playlistXml = Files.readString(file);
        String companionXml = Files.readString(companion);
        assertFalse(playlistXml.contains("zelloConfiguration"));
        assertFalse(playlistXml.contains("code3StreamConfiguration"));
        assertFalse(playlistXml.contains("decodeConfigMotorolaTypeII"));
        assertTrue(companionXml.contains("zelloConfiguration"));
        assertTrue(companionXml.contains("zelloConsumerConfiguration"));
        assertTrue(companionXml.contains("code3StreamConfiguration"));
        assertTrue(companionXml.contains("decodeConfigMotorolaTypeII"));

        mDatabaseManager = new DatabaseManager(mSettings);
        mDatabaseManager.start();
        PlaylistStore store = new PlaylistStore(mDatabaseManager, mSettings.getPlaylistSettings());
        PlaylistV2 loaded = store.loadActive();

        assertEquals(List.of("Calls", "Code 3", "Zello Friends", "Zello Work"), streamNames(loaded));
        assertEquals(2, loaded.getChannels().size());
        Channel typeII = loaded.getChannels().stream().filter(c -> c.getName().equals("Type II Control")).findFirst()
            .orElseThrow();
        assertEquals(14, assertInstanceOf(DecodeConfigMotorolaTypeII.class, typeII.getDecodeConfiguration()).getSite());
        Alias alias = loaded.getAliases().stream().filter(a -> a.getName().equals("Channel 2 NAC")).findFirst()
            .orElseThrow();
        assertTrue(alias.getAliasIdentifiers().stream().anyMatch(id -> id instanceof Nac));
        ZelloConfiguration zello = (ZelloConfiguration)loaded.getBroadcastConfigurations().stream()
            .filter(b -> b.getName().equals("Zello Work")).findFirst().orElseThrow();
        assertEquals("example", zello.getNetworkName());
        assertEquals("Fire", zello.getChannel());

        //The files are left as they were
        assertEquals(playlistXml, Files.readString(file));
        assertEquals(companionXml, Files.readString(companion));

        //A second start reads the database, not the files
        Files.delete(file);
        Files.delete(companion);
        store.unload();
        assertEquals(List.of("Calls", "Code 3", "Zello Friends", "Zello Work"), streamNames(store.loadActive()));

        //An export writes the two files again, and they read back complete
        Path exported = mTempDir.resolve("exported.xml");
        store.exportFile(store.getActiveName(), exported);
        assertFalse(Files.readString(exported).contains("zelloConfiguration"));
        assertTrue(Files.readString(PlaylistCompatibility.getCompanion(exported)).contains("zelloConfiguration"));
        PlaylistV2 reread = PlaylistCodec.readFile(exported);
        assertEquals(List.of("Calls", "Code 3", "Zello Friends", "Zello Work"), streamNames(reread));
        assertEquals(2, reread.getChannels().size());
    }
}
