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
package io.github.dsheirer.source.tuner.rtl;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * AP-fork (ap-10): the RTL gain setting in words, for the log
 */
public class RtlGainDescriptionTest
{
    @Test
    public void manualGainIsInDecibels()
    {
        assertEquals("16.6 dB", RTL2832TunerController.describeGain(true, false, 166));
        assertEquals("0.0 dB", RTL2832TunerController.describeGain(true, false, 0));
    }

    @Test
    public void automaticGainSaysSo()
    {
        assertEquals("automatic (tuner AGC)", RTL2832TunerController.describeGain(true, true, 166));
    }

    @Test
    public void aTunerWithoutManualGainSaysSo()
    {
        assertEquals("set by the tuner (no manual gain)", RTL2832TunerController.describeGain(false, false, 0));
    }
}
