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
package io.github.dsheirer.source.tuner.sdrplay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * AP-fork (ap-10): the RSP gain setting in words, for the log
 */
public class RspGainDescriptionTest
{
    @Test
    public void theLnaStateGainReductionAndAgcAreListed()
    {
        assertEquals("LNA state 3, IF gain reduction 40 dB, IF AGC off",
            RspTunerController.describeGain(3, 40, RspAgcMode.DISABLE));
        assertEquals("LNA state 0, IF gain reduction 59 dB, IF AGC on",
            RspTunerController.describeGain(0, 59, RspAgcMode.ENABLE));
    }

    @Test
    public void theAgcIsLeftOutWhenItIsNotKnown()
    {
        assertEquals("LNA state 3, IF gain reduction 40 dB", RspTunerController.describeGain(3, 40, null));
    }
}
