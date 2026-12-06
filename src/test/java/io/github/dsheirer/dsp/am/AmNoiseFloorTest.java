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

package io.github.dsheirer.dsp.am;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the noise measurement of an idle AM channel
 */
class AmNoiseFloorTest
{
    private static final int SAMPLE_RATE = 25000;

    private static float noise(Random random, double variance)
    {
        double i = random.nextGaussian() * Math.sqrt(variance / 2.0);
        double q = random.nextGaussian() * Math.sqrt(variance / 2.0);
        return (float)(i * i + q * q);
    }

    @Test
    void measuresThePowerOfNoise()
    {
        AmNoiseFloor floor = new AmNoiseFloor(SAMPLE_RATE);
        Random random = new Random(1);

        for(int x = 0; x < SAMPLE_RATE * 3; x++)
        {
            floor.process(noise(random, 1.0e-4));
        }

        assertEquals(0.0, 10.0 * Math.log10(floor.getPower() / 1.0e-4), 0.5);
    }

    @Test
    void isZeroUntilMeasured()
    {
        AmNoiseFloor floor = new AmNoiseFloor(SAMPLE_RATE);
        assertEquals(0.0f, floor.getPower());

        for(int x = 0; x < SAMPLE_RATE; x++)
        {
            floor.process(0.0f);
        }

        assertEquals(0.0f, floor.getPower());
    }

    @Test
    void ignoresASteadyCarrier()
    {
        AmNoiseFloor floor = new AmNoiseFloor(SAMPLE_RATE);
        Random random = new Random(2);

        for(int x = 0; x < SAMPLE_RATE; x++)
        {
            floor.process(noise(random, 1.0e-4));
        }

        float measured = floor.getPower();

        //A carrier too weak to open the squelch: a steady power with a little noise
        for(int x = 0; x < SAMPLE_RATE * 2; x++)
        {
            floor.process(4.0e-4f + noise(random, 1.0e-6));
        }

        assertEquals(measured, floor.getPower());
    }

    @Test
    void ignoresAnIntervalWithTheStartOfATransmission()
    {
        AmNoiseFloor floor = new AmNoiseFloor(SAMPLE_RATE);
        Random random = new Random(3);

        for(int x = 0; x < SAMPLE_RATE; x++)
        {
            floor.process(noise(random, 1.0e-4));
        }

        float measured = floor.getPower();

        //10 ms of a strong carrier at the end of an interval
        for(int x = 0; x < SAMPLE_RATE / 4; x++)
        {
            floor.process(x < SAMPLE_RATE / 4 - 250 ? noise(random, 1.0e-4) : 1.0f);
        }

        assertEquals(measured, floor.getPower());
    }

    @Test
    void discardDropsTheIntervalInProgress()
    {
        AmNoiseFloor floor = new AmNoiseFloor(SAMPLE_RATE);
        Random random = new Random(4);

        for(int x = 0; x < SAMPLE_RATE / 4 - 1; x++)
        {
            floor.process(noise(random, 1.0e-4));
        }

        floor.discard();
        floor.process(noise(random, 1.0e-4));
        assertEquals(0.0f, floor.getPower());
    }
}
