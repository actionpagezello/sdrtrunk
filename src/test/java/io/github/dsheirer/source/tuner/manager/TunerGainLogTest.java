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
package io.github.dsheirer.source.tuner.manager;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * AP-fork (ap-10): the gain log writes a tuner's gain once, and again only when it changes
 */
public class TunerGainLogTest
{
    private static final String AUDUBON = "RTL-2832/R820T 66061443";

    @Test
    public void theGainIsLoggedWhenTheTunerIsFirstSeen()
    {
        assertEquals("Tuner [RTL-2832/R820T 66061443] gain: 16.6 dB", TunerGainLog.message(AUDUBON, null, "16.6 dB"));
    }

    @Test
    public void aChangeNamesBothSettings()
    {
        assertEquals("Tuner [RTL-2832/R820T 66061443] gain changed from 16.6 dB to 15.7 dB",
            TunerGainLog.message(AUDUBON, "16.6 dB", "15.7 dB"));
    }

    @Test
    public void nothingIsLoggedWhileTheGainStaysTheSame()
    {
        assertNull(TunerGainLog.message(AUDUBON, "16.6 dB", "16.6 dB"));
    }

    @Test
    public void nothingIsLoggedWhenTheGainIsNotKnown()
    {
        assertNull(TunerGainLog.message(AUDUBON, null, null));
        assertNull(TunerGainLog.message(AUDUBON, "16.6 dB", null));
    }
}
