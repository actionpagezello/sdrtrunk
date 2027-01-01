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

package io.github.dsheirer.source.tuner.sdrplay.rsp1a;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (1.1.0-ap-15): the LNA gain reduction of each LNA state, for the gain check.  Values from the SDRplay API
 * Specification v3.15, section 5 Gain Reduction Tables, RSP1A and RSP1B.
 */
public class ControlRsp1aLnaGainReductionTest
{
    private static final long RSP1A_LOW_BAND = 60_000_000;
    private static final long RSP1B_LOW_BAND = 50_000_000;

    @Test
    public void statesAreUnequalSteps()
    {
        //420 to 1000 MHz: the last state is 19 dB below the one before it, and state 3 to 4 is 1 dB
        assertEquals(64, ControlRsp1a.lnaGainReduction(455_000_000, RSP1B_LOW_BAND, 9));
        assertEquals(45, ControlRsp1a.lnaGainReduction(455_000_000, RSP1B_LOW_BAND, 8));
        assertEquals(20, ControlRsp1a.lnaGainReduction(455_000_000, RSP1B_LOW_BAND, 4));
        assertEquals(19, ControlRsp1a.lnaGainReduction(455_000_000, RSP1B_LOW_BAND, 3));
        assertEquals(13, ControlRsp1a.lnaGainReduction(455_000_000, RSP1B_LOW_BAND, 2));
        assertEquals(0, ControlRsp1a.lnaGainReduction(455_000_000, RSP1B_LOW_BAND, 0));

        //60 to 420 MHz: the 19 dB step is between states 7 and 8
        assertEquals(38, ControlRsp1a.lnaGainReduction(155_000_000, RSP1B_LOW_BAND, 7));
        assertEquals(57, ControlRsp1a.lnaGainReduction(155_000_000, RSP1B_LOW_BAND, 8));
        assertEquals(62, ControlRsp1a.lnaGainReduction(155_000_000, RSP1B_LOW_BAND, 9));
    }

    @Test
    public void bandsFollowTheTunedFrequency()
    {
        assertEquals(61, ControlRsp1a.lnaGainReduction(10_000_000, RSP1A_LOW_BAND, 6));
        assertEquals(62, ControlRsp1a.lnaGainReduction(1_500_000_000, RSP1A_LOW_BAND, 8));
        assertEquals(12, ControlRsp1a.lnaGainReduction(419_999_999, RSP1A_LOW_BAND, 2));
        assertEquals(13, ControlRsp1a.lnaGainReduction(420_000_000, RSP1A_LOW_BAND, 2));

        //50 to 60 MHz is the low band on an RSP1A and the 60 to 420 MHz table on an RSP1B
        assertEquals(37, ControlRsp1a.lnaGainReduction(55_000_000, RSP1A_LOW_BAND, 4));
        assertEquals(20, ControlRsp1a.lnaGainReduction(55_000_000, RSP1B_LOW_BAND, 4));
    }

    @Test
    public void aStateThatIsNotInTheBandsTableHasNoValue()
    {
        assertTrue(Double.isNaN(ControlRsp1a.lnaGainReduction(10_000_000, RSP1A_LOW_BAND, 7)));
        assertTrue(Double.isNaN(ControlRsp1a.lnaGainReduction(1_500_000_000, RSP1A_LOW_BAND, 9)));
        assertTrue(Double.isNaN(ControlRsp1a.lnaGainReduction(455_000_000, RSP1A_LOW_BAND, -1)));
    }
}
