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
package io.github.dsheirer.source.tuner.hydrasdr;

import io.github.dsheirer.source.tuner.hydrasdr.HydraSdrTunerController.Gain;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * AP-fork (ap-10): the HydraSDR gain setting in words, for the log
 */
public class HydraSdrGainDescriptionTest
{
    @Test
    public void aLinearitySettingListsItsStages()
    {
        Gain gain = Gain.LINEARITY_11;
        assertEquals("Linearity 11 (LNA 6, mixer 1, IF 10)", HydraSdrTunerController.describeGain(gain, gain.getLNA(),
            gain.getMixer(), gain.getIF(), false, false));
    }

    @Test
    public void aSensitivitySettingIsNamed()
    {
        Gain gain = Gain.SENSITIVITY_22;
        assertEquals("Sensitivity 22 (LNA 14, mixer 12, IF 13)", HydraSdrTunerController.describeGain(gain,
            gain.getLNA(), gain.getMixer(), gain.getIF(), false, false));
    }

    @Test
    public void aCustomSettingListsTheStagesThatWereSet()
    {
        //North Hampton, 12-26
        assertEquals("Custom (LNA 9, mixer 0, IF 4)", HydraSdrTunerController.describeGain(Gain.CUSTOM, 9, 0, 4, false,
            false));
    }

    @Test
    public void aStageOnAutomaticGainSaysSo()
    {
        assertEquals("Custom (LNA automatic, mixer automatic, IF 8)", HydraSdrTunerController.describeGain(Gain.CUSTOM,
            9, 0, 8, true, true));
    }

    @Test
    public void noSettingHasNoDescription()
    {
        assertNull(HydraSdrTunerController.describeGain(null, 0, 0, 0, false, false));
    }
}
