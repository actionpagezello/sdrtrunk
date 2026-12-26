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
package io.github.dsheirer.source.tuner.airspy;

import io.github.dsheirer.source.tuner.airspy.AirspyTunerController.Gain;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * AP-fork (ap-10): the Airspy gain setting in words, for the log
 */
public class AirspyGainDescriptionTest
{
    @Test
    public void aLinearitySettingListsItsStages()
    {
        Gain gain = Gain.LINEARITY_11;
        assertEquals("Linearity 11 (LNA 6, mixer 1, IF 10)", AirspyTunerController.describeGain(gain, gain.getLNA(),
            gain.getMixer(), gain.getIF(), false, false));
    }

    @Test
    public void aCustomSettingListsTheStagesThatWereSet()
    {
        assertEquals("Custom (LNA 9, mixer 0, IF 4)", AirspyTunerController.describeGain(Gain.CUSTOM, 9, 0, 4, false,
            false));
    }
}
