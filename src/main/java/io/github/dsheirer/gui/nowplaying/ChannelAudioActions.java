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
package io.github.dsheirer.gui.nowplaying;

import io.github.dsheirer.audio.AbstractAudioModule;
import io.github.dsheirer.controller.channel.Channel;
import io.github.dsheirer.controller.channel.ChannelProcessingManager;
import io.github.dsheirer.module.Module;
import io.github.dsheirer.module.ProcessingChain;
import io.github.dsheirer.settings.Settings;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AP-fork: Mute/Unmute for a Now Playing channel that has no alias.  Upstream's Mute/Unmute (AliasMuteAction) changes
 * the Listen setting of the channel's alias and offers nothing for a channel without one; this keeps the fork's mute
 * for those channels, mostly channels added for a short time to see whether they can be received.
 *
 * The mute is held per channel in the Now Playing settings and applied at the channel's audio modules.  It affects
 * the local speakers only: recording and streaming continue.
 */
public class ChannelAudioActions
{
    private static final Logger mLog = LoggerFactory.getLogger(ChannelAudioActions.class);

    /**
     * Prefix the traffic channel managers give a traffic channel's name, ahead of the parent channel's name.
     */
    private static final String TRAFFIC_CHANNEL_NAME_PREFIX = "T-";

    private final ChannelProcessingManager mChannelProcessingManager;
    private final Settings mSettings;

    /**
     * Constructs an instance
     * @param channelProcessingManager for the running processing chains
     * @param settings for the per-channel mute store
     */
    public ChannelAudioActions(ChannelProcessingManager channelProcessingManager, Settings settings)
    {
        mChannelProcessingManager = channelProcessingManager;
        mSettings = settings;
    }

    /**
     * Applies a stored mute to a channel that has just started.  A processing chain is built fresh on every start
     * with its audio modules unmuted, so without this a muted channel would be audible again after each restart of
     * the channel.
     * @param channel that started
     */
    void reapplyChannelMute(Channel channel)
    {
        if(isChannelMuted(channel))
        {
            setProcessingChainMuted(mChannelProcessingManager.getRunningProcessingChain(channel), true);
        }
    }

    /**
     * Builds the identity under which a channel's own mute state is stored.
     *
     * Channel.getChannelID() cannot serve: it is assigned from an incrementing counter at
     * construction, so it changes on every run and every traffic channel receives a fresh one.
     * System, site and name come from the playlist and do not.
     *
     * Traffic channels are created as "T-" plus the parent channel's name, carrying the parent's
     * system and site, so stripping that prefix folds a channel and its traffic channels onto one
     * identity.  The prefix is only stripped from channels of type TRAFFIC, so a conventional
     * channel whose name genuinely begins with "T-" is unaffected.
     *
     * @param channel to identify
     * @return mute identity for the channel, never null
     */
    static String getChannelMuteKey(Channel channel)
    {
        String name = channel.getName() != null ? channel.getName() : "";

        if(channel.isTrafficChannel() && name.startsWith(TRAFFIC_CHANNEL_NAME_PREFIX))
        {
            name = name.substring(TRAFFIC_CHANNEL_NAME_PREFIX.length());
        }

        String system = channel.getSystem() != null ? channel.getSystem() : "";
        String site = channel.getSite() != null ? channel.getSite() : "";

        return (system + "|" + site + "|" + name).toLowerCase();
    }

    /**
     * Indicates if the channel's own mute is set.
     * @param channel to check
     * @return true if muted
     */
    boolean isChannelMuted(Channel channel)
    {
        return mSettings.getNowPlayingSettings().isChannelMuted(getChannelMuteKey(channel));
    }

    /**
     * Sets or clears the channel's own mute and applies it to every running channel with the same identity.
     * @param channel to mute or unmute
     * @param mute true to mute
     */
    void setChannelMuted(Channel channel, boolean mute)
    {
        String muteKey = getChannelMuteKey(channel);
        mSettings.getNowPlayingSettings().setChannelMuted(muteKey, mute);

        for(Map.Entry<Channel,ProcessingChain> entry : mChannelProcessingManager.getProcessingChains().entrySet())
        {
            if(getChannelMuteKey(entry.getKey()).equals(muteKey))
            {
                setProcessingChainMuted(entry.getValue(), mute);
            }
        }

        mLog.info("Channel [{}] {} to local speakers from the Now Playing window", muteKey,
            mute ? "muted" : "unmuted");
    }

    /**
     * Applies a module-level mute to every audio module in a processing chain.  AbstractAudioModule ends the
     * current audio segment on both mute and unmute, so the change takes effect immediately.
     * @param processingChain to apply to, may be null
     * @param mute true to mute
     */
    private static void setProcessingChainMuted(ProcessingChain processingChain, boolean mute)
    {
        if(processingChain == null)
        {
            return;
        }

        for(Module module : processingChain.getModules())
        {
            if(module instanceof AbstractAudioModule)
            {
                ((AbstractAudioModule)module).setMuted(mute);
            }
        }
    }
}
