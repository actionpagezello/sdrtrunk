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
package io.github.dsheirer.module.decode;

import io.github.dsheirer.module.decode.analog.DecodeConfigAnalog;
import io.github.dsheirer.module.decode.nbfm.DecodeConfigNBFM;
import io.github.dsheirer.module.decode.traffic.CallLimit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (ap-38): the NBFM configuration of a Motorola Type II or EDACS analog traffic channel is a plain 12.5 kHz
 * channel, as upstream's, and not the fork's configuration for a conventional channel.  Measured on Type II
 * recordings (2026-12-05): with the conventional configuration the audio was 3 to 6 dB louder and clipped, and 4 dB
 * down at 2 to 3 kHz; with this one it matches ap-37 within 0.3 dB.
 */
public class TrunkedAnalogVoiceConfigurationTest
{
    @Test
    void trafficChannelIsAPlainTwelveAndAHalfKilohertzChannel()
    {
        DecodeConfigNBFM config = DecoderFactory.createTrunkedAnalogVoiceConfiguration();
        assertEquals(DecodeConfigAnalog.Bandwidth.BW_12_5, config.getBandwidth());
        assertEquals(25000.0, config.getChannelSpecification().getMinimumSampleRate());
        assertFalse(config.isLowPassEnabled());
        assertFalse(config.isHissReductionEnabled());
        assertFalse(config.isNoiseBlankerEnabled());
        assertFalse(config.isAgcEnabled());
        assertEquals(0.0f, config.getAgcMaxGain());
        assertFalse(config.isMaxCallDurationEnabled());
        assertFalse(config.isDeemphasisEnabled());
        assertFalse(config.hasToneFiltering());
        //The squelch tail is removed, which also keeps it away from the background noise reduction
        assertTrue(config.isSquelchTailRemovalEnabled());
    }

    @Test
    void callLimitIsReportedOnce() throws Exception
    {
        CallLimit none = new CallLimit();
        none.start();
        assertFalse(none.check());

        CallLimit limit = new CallLimit();
        limit.setMaximumMilliseconds(20);
        limit.start();
        assertFalse(limit.check());
        Thread.sleep(40);
        assertTrue(limit.check());
        assertTrue(limit.isReached());
        assertFalse(limit.check(), "reported once");
        limit.start();
        assertFalse(limit.isReached());
        assertFalse(limit.check());
    }
}
