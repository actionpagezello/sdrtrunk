/*
 * *****************************************************************************
 * sdrtrunk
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

package io.github.dsheirer.settings.diagnostics;

/**
 * Named groups of Java loggers that the user can toggle to DEBUG at runtime from the
 * Diagnostics preferences panel (ap-14.6).
 */
public enum DiagnosticsCategory
{
    ZELLO("Zello streaming", "io.github.dsheirer.audio.broadcast.zello"),
    //1.0.0-ap-1: the constant keeps its name so the saved tick box carries over; the stream is now Code 3 Stream
    THINLINE("Code 3 Stream streaming", "io.github.dsheirer.audio.broadcast.code3stream"),
    RDIO("Rdio Scanner / Thinline Radio streaming", "io.github.dsheirer.audio.broadcast.rdioscanner"),
    SDRPLAY("SDRPlay / RSP tuners", "io.github.dsheirer.source.tuner.sdrplay"),
    RTLSDR("Nooelec / RTL-SDR tuners", "io.github.dsheirer.source.tuner.rtl"),
    //edacs-12: both tuner types log through WidebandStreamMonitor, whose loggers are all named under this prefix
    AIRSPY_HYDRA("Airspy / HydraSDR tuners", "io.github.dsheirer.source.tuner.wideband"),
    CHANNELIZER("Channelizer / DDC", "io.github.dsheirer.dsp.filter.channelizer"),
    TUNER_POOL("Tuner manager / pool", "io.github.dsheirer.source.tuner.manager"),
    P25("P25 decoder", "io.github.dsheirer.module.decode.p25"),
    DMR("DMR decoder", "io.github.dsheirer.module.decode.dmr"),
    SMARTNET("Motorola Type II decoder", "io.github.dsheirer.module.decode.smartnet"),
    EDACS("EDACS / ProVoice decoder", "io.github.dsheirer.module.decode.edacs"),
    NBFM_AUDIO("NBFM / audio output", "io.github.dsheirer.audio"),
    CTCSS_DCS("CTCSS / DCS squelch codes", "io.github.dsheirer.module.decode.nbfm"),
    HUM_ANALYSIS("Mains hum analysis (audio)", "io.github.dsheirer.dsp.audio"),
    //ap-36: not a debug logging subsystem - turns the memory report itself on and off, see LogLevelController
    MEMORY_REPORT("Memory report", "io.github.dsheirer.monitor.MemoryHistogramLogger");

    private final String mDisplayName;
    private final String mLoggerName;

    DiagnosticsCategory(String displayName, String loggerName)
    {
        mDisplayName = displayName;
        mLoggerName = loggerName;
    }

    public String getDisplayName()
    {
        return mDisplayName;
    }

    /**
     * Root logger name to toggle. When a category is enabled, this logger and every logger
     * whose name starts with it are switched to DEBUG.
     */
    public String getLoggerName()
    {
        return mLoggerName;
    }
}
