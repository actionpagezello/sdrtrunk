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

package io.github.dsheirer.gui.spectrum.layer;

import io.github.dsheirer.module.decode.p25.phase1.P25P1DecoderLSM;
import io.github.dsheirer.source.tuner.channel.ChannelSpecification;
import io.github.dsheirer.source.tuner.channel.TunerChannel;
import io.github.dsheirer.source.tuner.channel.TunerChannelSource;
import io.github.dsheirer.settings.source.ChannelizerType;
import io.github.dsheirer.source.tuner.Tuner;
import io.github.dsheirer.source.tuner.TunerClass;
import io.github.dsheirer.source.tuner.test.TestTunerController;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * North Hampton 2026-12-29: a hover near the edge of the display retuned the tuner, and it stayed there for nine
 * hours with two strong transmitters inside its span.  The tuner now goes back to its center frequency when hover
 * listening ends.
 */
public class HoverListenHomeTest
{
    private static final ChannelSpecification SPECIFICATION = new ChannelSpecification(24000.0, 12500, 5750.0, 6500.0,
        P25P1DecoderLSM.getChannelFilter());

    /**
     * A tuner on the test controller with the channel manager the SDR tuners use
     */
    private static class TestTuner extends Tuner
    {
        TestTuner(Object unused)
        {
            super(new TestTunerController(), null, ChannelizerType.POLYPHASE);
        }

        @Override
        public int getMaximumUSBBitsPerSecond()
        {
            return 0;
        }

        @Override
        public String getUniqueID()
        {
            return "test";
        }

        @Override
        public TunerClass getTunerClass()
        {
            return TunerClass.TEST_TUNER;
        }

        @Override
        public String getPreferredName()
        {
            return "Test Tuner";
        }

        @Override
        public double getSampleSize()
        {
            return 16.0;
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier condition) throws InterruptedException
    {
        long deadline = System.currentTimeMillis() + 5000;

        while(!condition.getAsBoolean() && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(20);
        }
    }

    @Test
    public void theTunerGoesBackOnlyWhenItsChannelsFit() throws Exception
    {
        TestTuner tuner = new TestTuner(null);
        long center = tuner.getTunerController().getFrequency();
        //A channel of the playlist, then one that needs a retune, as a hover at the edge of the display does
        assertNotNull(tuner.getChannelSourceManager().getSource(new TunerChannel(center + 100_000, 12_500),
            SPECIFICATION, "test"));
        TunerChannelSource hover = tuner.getChannelSourceManager().getSource(
            new TunerChannel(center + 1_900_000, 12_500), SPECIFICATION, "test");
        assertNotNull(hover);
        long moved = tuner.getTunerController().getFrequency();
        assertNotEquals(center, moved, "the far channel retuned the tuner");

        //While the far channel is running the tuner can't go back
        assertFalse(tuner.returnToCenterFrequency(center));
        assertEquals(moved, tuner.getTunerController().getFrequency());

        //The far channel has ended: nothing moves the tuner back by itself
        hover.stop();
        waitFor(() -> tuner.getChannelSourceManager().getTunerChannelCount() == 1);
        assertEquals(1, tuner.getChannelSourceManager().getTunerChannelCount());
        assertEquals(moved, tuner.getTunerController().getFrequency());

        //A held frequency stays held
        tuner.getTunerController().setFrequencyHeld(true);
        assertFalse(tuner.returnToCenterFrequency(center));
        tuner.getTunerController().setFrequencyHeld(false);

        assertTrue(tuner.returnToCenterFrequency(center));
        assertEquals(center, tuner.getTunerController().getFrequency());
        //Already there
        assertFalse(tuner.returnToCenterFrequency(center));
    }

    @Test
    public void aTunerWithNoChannelsIsLeftWhereItIs() throws Exception
    {
        TestTuner tuner = new TestTuner(null);
        long center = tuner.getTunerController().getFrequency();
        tuner.getTunerController().setFrequency(center + 500_000);
        assertFalse(tuner.returnToCenterFrequency(center));
        assertEquals(center + 500_000, tuner.getTunerController().getFrequency());
    }

    @Test
    public void theTunerReturnsAfterTheLastHoverEnds() throws Exception
    {
        TestTuner tuner = new TestTuner(null);
        long center = tuner.getTunerController().getFrequency();
        assertNotNull(tuner.getChannelSourceManager().getSource(new TunerChannel(center + 100_000, 12_500),
            SPECIFICATION, "test"));
        HoverListenHome home = new HoverListenHome(300);

        //First hover: retunes the tuner
        home.hoverStarted(tuner);
        TunerChannelSource first = tuner.getChannelSourceManager().getSource(
            new TunerChannel(center + 1_900_000, 12_500), SPECIFICATION, "test");
        assertNotNull(first);
        long moved = tuner.getTunerController().getFrequency();
        assertNotEquals(center, moved);
        first.stop();
        waitFor(() -> tuner.getChannelSourceManager().getTunerChannelCount() == 1);
        home.hoverStopped();

        //A second hover follows at once: the tuner is not sent back in between
        home.hoverStarted(tuner);
        Thread.sleep(600);
        assertEquals(moved, tuner.getTunerController().getFrequency(), "no return while hovering continues");
        home.hoverStopped();

        //The frequency from before the first hover is the one it returns to
        waitFor(() -> tuner.getTunerController().getFrequency() == center);
        assertEquals(center, tuner.getTunerController().getFrequency());
    }
}
