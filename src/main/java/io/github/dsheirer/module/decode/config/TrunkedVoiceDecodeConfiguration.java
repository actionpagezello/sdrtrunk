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
package io.github.dsheirer.module.decode.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import io.github.dsheirer.dsp.filter.equalizer.GraphicEqualizer;

/**
 * AP-fork (ap-38): settings that the fork adds to the Motorola Type II and EDACS decode configurations: the longest
 * that a followed call may last, ignoring calls to talkgroups without an alias, and the graphic equalizer for analog
 * voice.  They are saved under the names that the fork's own decoders used before ap-38, so a playlist from an earlier
 * build keeps its settings.
 */
public abstract class TrunkedVoiceDecodeConfiguration extends DecodeConfiguration
{
    public static final int MAXIMUM_CALL_DEFAULT_SECONDS = 180;

    private int mMaximumCallSeconds = MAXIMUM_CALL_DEFAULT_SECONDS;
    private boolean mIgnoreUnaliasedTalkgroups = false;
    private boolean mGraphicEQEnabled = false;
    private double[] mGraphicEQBandGains = new double[GraphicEqualizer.BAND_COUNT];
    //Which saved element the gains came from: 0 none, 1 the 10-band, 2 the 170 Hz - 3.5 kHz 20-band, 3 the current
    private int mGraphicEQBandGainsSource;

    /**
     * Longest that a followed call may last, in seconds.  A call normally ends when the transmission does.  This
     * limit releases a traffic channel that stays open, for example on interference.
     */
    @JacksonXmlProperty(isAttribute = true, localName = "call_timeout")
    public int getMaximumCallSeconds()
    {
        return mMaximumCallSeconds;
    }

    public void setMaximumCallSeconds(int seconds)
    {
        if(CALL_TIMEOUT_MINIMUM <= seconds && seconds <= CALL_TIMEOUT_MAXIMUM)
        {
            mMaximumCallSeconds = seconds;
        }
        else
        {
            mMaximumCallSeconds = MAXIMUM_CALL_DEFAULT_SECONDS;
        }
    }

    /**
     * When true, a call to a talkgroup that has no alias in the channel's alias list is listed but not followed.
     */
    @JacksonXmlProperty(isAttribute = true, localName = "ignore_unaliased_talkgroups")
    public boolean getIgnoreUnaliasedTalkgroups()
    {
        return mIgnoreUnaliasedTalkgroups;
    }

    public void setIgnoreUnaliasedTalkgroups(boolean ignore)
    {
        mIgnoreUnaliasedTalkgroups = ignore;
    }

    /**
     * Graphic equalizer (the same 20-band 280 Hz - 3 kHz equalizer as P25) applied to the voice channel audio
     */
    @JacksonXmlProperty(isAttribute = true, localName = "graphic_eq_enabled")
    public boolean isGraphicEQEnabled()
    {
        return mGraphicEQEnabled;
    }

    public void setGraphicEQEnabled(boolean enabled)
    {
        mGraphicEQEnabled = enabled;
    }

    /**
     * Graphic equalizer band gains in dB, one per band of the 20-band GraphicEqualizer (280 Hz - 3 kHz).
     */
    @JacksonXmlElementWrapper(localName = "graphic_eq_band_gains_280_3000")
    @JacksonXmlProperty(localName = "gain_db")
    public double[] getGraphicEQBandGains()
    {
        return mGraphicEQBandGains;
    }

    /**
     * Sets the graphic equalizer band gains.
     * @param gains in dB (-12 to +12)
     */
    @JacksonXmlElementWrapper(localName = "graphic_eq_band_gains_280_3000")
    @JacksonXmlProperty(localName = "gain_db")
    public void setGraphicEQBandGains(double[] gains)
    {
        if(gains != null && gains.length > 0)
        {
            mGraphicEQBandGains = GraphicEqualizer.normalizeGains(gains);
            mGraphicEQBandGainsSource = 3;
        }
    }

    /**
     * Reads the gains that ap-11 to ap-26 saved (170 Hz - 3.5 kHz), when the playlist has none for the current
     * equalizer.  Not written.
     */
    @JacksonXmlElementWrapper(localName = "graphic_eq_band_gains_20")
    @JacksonXmlProperty(localName = "band_gain")
    public void setPreviousGraphicEQBandGains(double[] gains)
    {
        if(mGraphicEQBandGainsSource < 2 && gains != null && gains.length > 0)
        {
            mGraphicEQBandGains = gains.length == GraphicEqualizer.LEGACY_BAND_COUNT ?
                GraphicEqualizer.fromLegacyGains(gains) : GraphicEqualizer.fromPreviousGains(gains);
            mGraphicEQBandGainsSource = 2;
        }
    }

    /**
     * Reads the gains that the 10-band equalizer saved, when the playlist has no 20-band gains.  Not written.
     */
    @JacksonXmlElementWrapper(localName = "graphic_eq_band_gains_200_3500")
    @JacksonXmlProperty(localName = "gain")
    public void setLegacyGraphicEQBandGains(double[] gains)
    {
        if(mGraphicEQBandGainsSource < 1 && gains != null && gains.length > 0)
        {
            mGraphicEQBandGains = GraphicEqualizer.fromLegacyGains(gains);
            mGraphicEQBandGainsSource = 1;
        }
    }

    /**
     * Copies the settings of this class to another configuration, for the traffic channel of a call.
     */
    @JsonIgnore
    public void copyTrunkedVoiceSettingsTo(TrunkedVoiceDecodeConfiguration other)
    {
        other.setMaximumCallSeconds(getMaximumCallSeconds());
        other.setIgnoreUnaliasedTalkgroups(getIgnoreUnaliasedTalkgroups());
        other.setGraphicEQEnabled(isGraphicEQEnabled());
        other.setGraphicEQBandGains(getGraphicEQBandGains());
        other.setAudioHangtimeMs(getAudioHangtimeMs());
    }
}
