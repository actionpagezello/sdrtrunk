/*
 * *****************************************************************************
 * Copyright (C) 2014-2024 Dennis Sheirer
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

import io.github.dsheirer.module.decode.config.DecodeConfigJMBE;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import io.github.dsheirer.module.decode.config.DecodeConfigJMBE;
import io.github.dsheirer.dsp.filter.equalizer.GraphicEqualizer;
import io.github.dsheirer.module.decode.config.DecodeConfiguration;
import io.github.dsheirer.module.decode.p25.phase2.DecodeConfigP25Phase2;
import java.util.ArrayList;
import java.util.List;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = DecodeConfigP25Phase1.class, name = "decodeConfigP25Phase1"),
        @JsonSubTypes.Type(value = DecodeConfigP25Phase2.class, name = "decodeConfigP25Phase2"),
})
public abstract class DecodeConfigP25 extends DecodeConfigJMBE
{
    private int mTrafficChannelPoolSize = TRAFFIC_CHANNEL_LIMIT_DEFAULT;
    private boolean mIgnoreDataCalls = false;
    private boolean mIgnoreUnaliasedTalkgroups = false;
    private List<Integer> mLegacyAllowedNACs = new ArrayList<>();
    private boolean mLegacyNacFilterEnabled = false;
    private int mTalkgroup = 0;

    // 20-band graphic equalizer settings
    private boolean mGraphicEQEnabled = false;
    private double[] mGraphicEQBandGains = new double[GraphicEqualizer.BAND_COUNT];
    //Which saved element the gains came from: 0 none, 1 the 10-band, 2 the 170 Hz - 3.5 kHz 20-band, 3 the current
    private int mGraphicEQBandGainsSource;
    private boolean mIgnoreEncryptedCalls = false;

    public DecodeConfigP25()
    {
    }

    @JacksonXmlProperty(isAttribute = true, localName = "ignore_data_calls")
    public boolean getIgnoreDataCalls()
    {
        return mIgnoreDataCalls;
    }

    public void setIgnoreDataCalls(boolean ignore)
    {
        mIgnoreDataCalls = ignore;
    }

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
     * Indicates if the traffic channel manager should not allocate (ie tune) a traffic channel for a channel grant
     * where the service options indicate the call is encrypted.
     */
    @JacksonXmlProperty(isAttribute = true, localName = "ignore_encrypted_calls")
    public boolean getIgnoreEncryptedCalls()
    {
        return mIgnoreEncryptedCalls;
    }

    /**
     * Sets the ignore encrypted calls option.
     * @param ignore true to not allocate traffic channels for encrypted calls.
     */
    public void setIgnoreEncryptedCalls(boolean ignore)
    {
        mIgnoreEncryptedCalls = ignore;
    }


    @JacksonXmlProperty(isAttribute = true, localName = "traffic_channel_pool_size")
    public int getTrafficChannelPoolSize()
    {
        return mTrafficChannelPoolSize;
    }

    /**
     * Sets the traffic channel pool size which is the maximum number of
     * simultaneous traffic channels that can be allocated.
     *
     * This limits the maximum calls so that busy systems won't cause more
     * traffic channels to be allocated than the decoder/software/host computer
     * can support.
     */
    public void setTrafficChannelPoolSize(int size)
    {
        mTrafficChannelPoolSize = size;
    }

    /**
     * AP-fork: reads the fork's own NAC filter from playlists saved by builds before ap-25, which stored it as a
     * 'nacFilterEnabled' attribute and an 'allowedNACs' list.  From ap-25 the filter is upstream's access code filter
     * (#2727, 'nac_access_filter' on the P25 Phase 1 configuration); the old values are converted to it when the
     * playlist loads.  There are no getters, so the old attribute and list are read but never written.
     * @param enabled state of the fork's filter
     */
    @JacksonXmlProperty(isAttribute = true, localName = "nacFilterEnabled")
    public void setLegacyNacFilterEnabled(Boolean enabled)
    {
        mLegacyNacFilterEnabled = enabled != null && enabled;
        legacyNacFilter(mLegacyNacFilterEnabled, mLegacyAllowedNACs);
    }

    /**
     * AP-fork: the list half of the fork's old NAC filter - see setLegacyNacFilterEnabled().
     * @param nacs that the fork's filter allowed
     */
    @JacksonXmlElementWrapper(localName = "allowedNACs")
    @JacksonXmlProperty(localName = "nac")
    public void setLegacyAllowedNACs(List<Integer> nacs)
    {
        mLegacyAllowedNACs = nacs != null ? new ArrayList<>(nacs) : new ArrayList<>();
        legacyNacFilter(mLegacyNacFilterEnabled, mLegacyAllowedNACs);
    }

    /**
     * AP-fork: receives the fork's old NAC filter each time either half of it is read.  P25 Phase 1 converts it;
     * Phase 2 never used it.
     * @param enabled state of the old filter
     * @param nacs the old filter allowed, never null
     */
    protected void legacyNacFilter(boolean enabled, List<Integer> nacs)
    {
    }

    /**
     * Talkgroup to assign for conventional (non-trunked) P25 operation.
     * Value of 0 means no override (default).
     */
    @JacksonXmlProperty(isAttribute = true, localName = "talkgroup")
    public int getTalkgroup()
    {
        return mTalkgroup;
    }

    public void setTalkgroup(int talkgroup)
    {
        mTalkgroup = Math.max(0, Math.min(talkgroup, 65535));
    }

    /**
     * Indicates if a talkgroup override is configured
     */
    @JsonIgnore
    public boolean hasTalkgroupOverride()
    {
        return mTalkgroup > 0;
    }

    /**
     * Indicates if the graphic equalizer is enabled.
     */
    @JacksonXmlProperty(isAttribute = true, localName = "graphic_eq_enabled")
    public boolean isGraphicEQEnabled()
    {
        return mGraphicEQEnabled;
    }

    /**
     * Sets the enabled state of the graphic equalizer.
     */
    public void setGraphicEQEnabled(boolean enabled)
    {
        mGraphicEQEnabled = enabled;
    }

    /**
     * Graphic equalizer band gains in dB, one per band of the 20-band GraphicEqualizer (280 Hz - 3 kHz, ap-27).
     */
    @JacksonXmlElementWrapper(localName = "graphic_eq_band_gains_280_3000")
    @JacksonXmlProperty(localName = "gain_db")
    public double[] getGraphicEQBandGains()
    {
        return mGraphicEQBandGains;
    }

    /**
     * Sets the graphic equalizer band gains.  Gains for the 10-band equalizer (10 values) are converted.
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
     * Gains for the 20-band equalizer of ap-11 to ap-26 (170 Hz - 3.5 kHz), still written so that a playlist opened
     * in one of those versions keeps an approximation of the settings.  Read only when the playlist has no gains for
     * the current equalizer.
     */
    @JacksonXmlElementWrapper(localName = "graphic_eq_band_gains_20")
    @JacksonXmlProperty(localName = "band_gain")
    public double[] getPreviousGraphicEQBandGains()
    {
        return GraphicEqualizer.toPreviousGains(mGraphicEQBandGains);
    }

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
     * Gains for the 10-band equalizer of ap-15.10.6 to ap-10, still written so that a playlist opened in one of those
     * versions keeps an approximation of the settings.  Read only when the playlist has no 20-band gains.
     */
    @JacksonXmlElementWrapper(localName = "graphic_eq_band_gains_200_3500")
    @JacksonXmlProperty(localName = "gain")
    public double[] getLegacyGraphicEQBandGains()
    {
        return GraphicEqualizer.toLegacyGains(mGraphicEQBandGains);
    }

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
}
