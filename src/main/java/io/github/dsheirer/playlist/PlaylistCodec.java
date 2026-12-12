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
import com.fasterxml.jackson.dataformat.xml.JacksonXmlModule;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import io.github.dsheirer.alias.Alias;
import io.github.dsheirer.alias.AliasListConfiguration;
import io.github.dsheirer.audio.broadcast.BroadcastConfiguration;
import io.github.dsheirer.controller.channel.Channel;
import io.github.dsheirer.controller.channel.map.ChannelMap;
import io.github.dsheirer.database.playlist.PlaylistItem;
import io.github.dsheirer.database.playlist.PlaylistItemType;
import io.github.dsheirer.module.decode.config.DecodeConfigJMBE;
import io.github.dsheirer.module.decode.nbfm.DecodeConfigNBFM;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Converts playlists between the playlist XML file format, the playlist model objects and the stored playlist items.
 * Each stored item is the same Jackson XML that the item has inside a playlist file, so a playlist exported from the
 * database is a normal playlist file that older versions of sdrtrunk can load.
 */
public final class PlaylistCodec
{
    private static final Logger LOGGER = LoggerFactory.getLogger(PlaylistCodec.class);
    private static final ObjectMapper MAPPER = createMapper();

    private PlaylistCodec()
    {
    }

    private static ObjectMapper createMapper()
    {
        JacksonXmlModule xmlModule = new JacksonXmlModule();
        xmlModule.setDefaultUseWrapper(false);
        return new XmlMapper(xmlModule).configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    /**
     * Reads a playlist file
     * @throws IOException if the file can't be read or isn't a playlist
     */
    public static PlaylistV2 readFile(Path path) throws IOException
    {
        //AP-fork (ap-15.9.26): a playlist file written by this fork has a companion file beside it that holds what
        //upstream SDRTrunk can't read (see PlaylistCompatibility).  The two are merged before the playlist is read.
        String playlistXml = Files.readString(path);
        Path companionPath = PlaylistCompatibility.getCompanion(path);
        String companionXml = null;

        if(Files.exists(companionPath))
        {
            try
            {
                companionXml = Files.readString(companionPath);
            }
            catch(IOException ioe)
            {
                LOGGER.error("PLAYLIST COMPANION COULD NOT BE READ [" + companionPath + "] - reading the playlist " +
                    "without its Zello/Code 3 streams and fork-only settings.  Cause: " + ioe.getMessage());
            }
        }

        PlaylistV2 playlist = read(playlistXml, companionXml, "file [" + path + "]");
        migrateJmbeComfortNoiseGain(playlist, path);
        return playlist;
    }

    /**
     * AP-fork: reads playlist XML merged with companion XML (or null).  A playlist of ap-37 and earlier is converted
     * (Motorola Type II decoder), and CTCSS/DCS settings written by upstream are adopted.  If the merged playlist
     * can't be read but the playlist itself can, the playlist is read on its own and the problem is logged.
     * @throws IOException if the playlist itself can't be read
     */
    private static PlaylistV2 read(String playlistXml, String companionXml, String description) throws IOException
    {
        PlaylistCompatibility.LoadResult result = null;

        try
        {
            result = PlaylistCompatibility.prepareLoad(playlistXml, companionXml);
        }
        catch(Exception companionError)
        {
            if(companionXml != null)
            {
                LOGGER.error("PLAYLIST COMPANION COULD NOT BE USED for " + description + " - reading the playlist " +
                    "without its Zello/Code 3 streams and fork-only settings.  Cause: " + companionError.getMessage());

                try
                {
                    result = PlaylistCompatibility.prepareLoad(playlistXml, null);
                }
                catch(Exception playlistError)
                {
                    result = null;
                }
            }
        }

        PlaylistV2 playlist = null;

        if(result != null)
        {
            try
            {
                playlist = MAPPER.readValue(result.xml(), PlaylistV2.class);
            }
            catch(Exception mergeError)
            {
                LOGGER.error("PLAYLIST MERGE FAILED for " + description + " - reading the playlist as it is, " +
                    "without its companion.  Please report this with the log.  Cause: " + mergeError.getMessage(),
                    mergeError);
            }
        }

        if(playlist == null)
        {
            playlist = MAPPER.readValue(playlistXml, PlaylistV2.class);

            if(playlist == null)
            {
                throw new IOException("The file is empty");
            }

            return playlist;
        }

        int adopted = 0;

        for(Channel channel: playlist.getChannels())
        {
            if(channel.getDecodeConfiguration() instanceof DecodeConfigNBFM nbfm && nbfm.adoptUpstreamSquelchDecoders())
            {
                adopted++;
            }
        }

        LOGGER.info("Playlist read from " + description + " - last saved by " +
            (result.foreignWriter() ? "ANOTHER PROGRAM (or an older version)" : "this fork") +
            "; from the companion: " + result.restoredStreams() + " stream(s), " + result.restoredChannels() +
            " Type II/EDACS channel(s), " + result.restoredAliasIds() + " alias identifier(s), fork settings for " +
            result.restoredSettings() + " channel(s)/alias(es); converted from ap-37 and earlier: " +
            result.convertedTypeII() + " Type II channel(s)/identifier(s); CTCSS/DCS taken from upstream squelch " +
            "settings on " + adopted + " channel(s)");
        return playlist;
    }

    /**
     * AP-fork (ap-15.10.10): once per playlist file on each machine, a stored JMBE comfort noise gain of 1.0 becomes
     * the default.  See PlaylistManager.migrateJmbeComfortNoiseGain().
     */
    private static void migrateJmbeComfortNoiseGain(PlaylistV2 playlist, Path path)
    {
        try
        {
            String key = "apJmbeNoiseMigrated." + Integer.toHexString(path.toAbsolutePath().toString().toLowerCase()
                .hashCode());
            int count = PlaylistManager.migrateJmbeComfortNoiseGain(playlist.getChannels(),
                java.util.prefs.Preferences.userNodeForPackage(PlaylistManager.class), key);

            if(count > 0)
            {
                LOGGER.info("JMBE comfort noise gain: " + count + " channel(s) changed from " +
                    DecodeConfigJMBE.LEGACY_FORK_COMFORT_NOISE_GAIN + " to the default " +
                    DecodeConfigJMBE.DEFAULT_COMFORT_NOISE_GAIN + " (one time for this playlist file)");
            }
        }
        catch(RuntimeException e)
        {
            LOGGER.error("Couldn't check the JMBE comfort noise gain of the playlist", e);
        }
    }

    /**
     * Indicates if the file is a playlist file that can be read.
     */
    public static boolean isPlaylist(Path path)
    {
        if(path == null || !Files.exists(path))
        {
            return false;
        }

        try
        {
            readFile(path);
            return true;
        }
        catch(IOException ioe)
        {
            LOGGER.error("Unable to read playlist file [" + path + "] - " + ioe.getMessage());
            return false;
        }
    }

    /**
     * Reads playlist file content
     * @throws IOException if the content isn't a playlist
     */
    public static PlaylistV2 readXml(byte[] xml) throws IOException
    {
        //AP-fork: playlist content has no companion, but may still need converting
        return read(new String(xml, java.nio.charset.StandardCharsets.UTF_8), null, "playlist content");
    }

    /**
     * Playlist file content (indented), as writeFile writes it
     */
    public static byte[] writeXml(PlaylistV2 playlist) throws IOException
    {
        //AP-fork: the complete playlist in one piece, including what upstream SDRTrunk can't read
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(playlist);
    }

    /**
     * AP-fork (ap-15.9.26): the playlist as the two files this fork writes - the playlist that upstream SDRTrunk can
     * read, and the complete playlist for the companion file.  See PlaylistCompatibility.
     */
    private static PlaylistCompatibility.SaveFiles split(PlaylistV2 playlist) throws IOException
    {
        try
        {
            String complete = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(playlist);
            return PlaylistCompatibility.prepareSave(complete, java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-" + System.nanoTime());
        }
        catch(IOException ioe)
        {
            throw ioe;
        }
        catch(Exception e)
        {
            throw new IOException("Couldn't prepare the playlist for writing - " + e.getMessage(), e);
        }
    }

    /**
     * Writes the playlist to a playlist file (indented), replacing an existing file.  The playlist is written to a
     * temporary file first so that an error doesn't leave a partial file.
     */
    public static void writeFile(PlaylistV2 playlist, Path path) throws IOException
    {
        //AP-fork (ap-15.9.26): two files - the complete playlist goes to the companion, and the playlist file gets
        //everything except the element types upstream SDRTrunk can't read.  The companion is written first, so a
        //playlist file is never left with an older companion.
        PlaylistCompatibility.SaveFiles files = split(playlist);
        write(PlaylistCompatibility.getCompanion(path), files.companion());
        write(path, files.playlist());
    }

    private static void write(Path path, String content) throws IOException
    {
        Path temp = path.resolveSibling(path.getFileName() + ".part");

        try
        {
            Files.writeString(temp, content);
        }
        catch(IOException ioe)
        {
            Files.deleteIfExists(temp);
            throw ioe;
        }

        Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Item type of a playlist model object
     * @throws IllegalArgumentException for an object that isn't a playlist item
     */
    public static PlaylistItemType getType(Object item)
    {
        return switch(item)
        {
            case Alias alias -> PlaylistItemType.ALIAS;
            case AliasListConfiguration configuration -> PlaylistItemType.ALIAS_LIST;
            case BroadcastConfiguration configuration -> PlaylistItemType.BROADCAST;
            case Channel channel -> PlaylistItemType.CHANNEL;
            case ChannelMap channelMap -> PlaylistItemType.CHANNEL_MAP;
            default -> throw new IllegalArgumentException("Not a playlist item: " + item.getClass());
        };
    }

    /**
     * Model class for the item type
     */
    public static Class<?> getModelClass(PlaylistItemType type)
    {
        return switch(type)
        {
            case ALIAS -> Alias.class;
            case ALIAS_LIST -> AliasListConfiguration.class;
            case BROADCAST -> BroadcastConfiguration.class;
            case CHANNEL -> Channel.class;
            case CHANNEL_MAP -> ChannelMap.class;
        };
    }

    /**
     * Name of a playlist model object, for the item row
     */
    public static String getName(Object item)
    {
        return switch(item)
        {
            case Alias alias -> alias.getName();
            case AliasListConfiguration configuration -> configuration.getName();
            case BroadcastConfiguration configuration -> configuration.getName();
            case Channel channel -> channel.getName();
            case ChannelMap channelMap -> channelMap.getName();
            default -> null;
        };
    }

    /**
     * Serializes the playlist model object to its stored form.  The object is written as its item type's base class,
     * so that the type of a broadcast configuration is included.
     * @throws IOException on serialization error
     */
    public static String serialize(Object item) throws IOException
    {
        return MAPPER.writerFor(getModelClass(getType(item))).writeValueAsString(item);
    }

    /**
     * Creates the stored (unsaved) item for the playlist model object
     */
    public static PlaylistItem toItem(Object item) throws IOException
    {
        return new PlaylistItem(0, 0, getType(item), getName(item), serialize(item));
    }

    /**
     * Deserializes a stored item to its playlist model object
     * @throws IOException on deserialization error
     */
    public static Object deserialize(PlaylistItem item) throws IOException
    {
        Object value = MAPPER.readValue(item.config(), getModelClass(item.type()));

        if(value == null)
        {
            throw new IOException("Empty playlist item");
        }

        return value;
    }

    /**
     * The model objects of the playlist in stored item order: aliases, alias lists, broadcast configurations, channel
     * maps and then channels.
     */
    public static List<Object> getModelObjects(PlaylistV2 playlist)
    {
        List<Object> objects = new ArrayList<>();
        addAll(objects, playlist.getAliases());
        addAll(objects, playlist.getAliasListConfigurations());
        addAll(objects, playlist.getBroadcastConfigurations());
        addAll(objects, playlist.getChannelMaps());
        addAll(objects, playlist.getChannels());
        return objects;
    }

    private static void addAll(List<Object> objects, List<?> items)
    {
        if(items != null)
        {
            for(Object item: items)
            {
                if(item != null)
                {
                    objects.add(item);
                }
            }
        }
    }

    /**
     * Creates the stored (unsaved) items for each item of the playlist file
     */
    public static List<PlaylistItem> toItems(PlaylistV2 playlist) throws IOException
    {
        List<PlaylistItem> items = new ArrayList<>();

        for(Object object: getModelObjects(playlist))
        {
            items.add(toItem(object));
        }

        return items;
    }

    /**
     * Adds the deserialized model object to the playlist.
     */
    public static void add(PlaylistV2 playlist, Object object)
    {
        switch(object)
        {
            case Alias alias -> playlist.getAliases().add(alias);
            case AliasListConfiguration configuration -> playlist.getAliasListConfigurations().add(configuration);
            case BroadcastConfiguration configuration -> playlist.getBroadcastConfigurations().add(configuration);
            case Channel channel -> playlist.getChannels().add(channel);
            case ChannelMap channelMap -> playlist.getChannelMaps().add(channelMap);
            default -> throw new IllegalArgumentException("Not a playlist item: " + object.getClass());
        }
    }

    /**
     * Creates a playlist from stored items.  Items that can't be deserialized are logged and left out.
     * @param items stored
     * @param version of the stored playlist
     */
    public static PlaylistV2 fromItems(List<PlaylistItem> items, int version)
    {
        PlaylistV2 playlist = new PlaylistV2();
        playlist.setVersion(version);

        for(PlaylistItem item: items)
        {
            try
            {
                add(playlist, deserialize(item));
            }
            catch(Exception e)
            {
                LOGGER.error("Unable to read stored playlist " + item.type() + " item [" + item.name() + "] id " +
                    item.id() + " - " + e.getMessage());
            }
        }

        return playlist;
    }
}
