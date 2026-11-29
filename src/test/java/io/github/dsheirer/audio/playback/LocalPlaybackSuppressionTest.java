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

package io.github.dsheirer.audio.playback;

import io.github.dsheirer.alias.AliasList;
import io.github.dsheirer.audio.AudioSegment;
import io.github.dsheirer.settings.Settings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork: the mute for a channel with no alias and the routing of an alias to its own audio device both keep a
 * segment off the speakers without an alias setting.  In ap-24 and ap-25 they set the segment's monitor priority,
 * which the speaker player had stopped reading, so neither worked.
 */
public class LocalPlaybackSuppressionTest
{
    private static AudioSegment segment()
    {
        AudioSegment segment = new AudioSegment(new AliasList("test"), 0);
        segment.incrementConsumerCount();
        segment.addAudio(new float[AudioChannel.SAMPLES_PER_INTERVAL]);
        return segment;
    }

    @Test
    public void suppressedSegmentIsDoNotMonitorWithoutAnAlias()
    {
        AudioSegment segment = segment();
        assertFalse(segment.isDoNotMonitor());

        segment.suppressLocalPlayback();
        assertTrue(segment.isDoNotMonitor());
    }

    @Test
    public void suppressedSegmentIsNotPlayed()
    {
        AudioChannel channel = new AudioChannel(new Settings(), "TEST");

        try
        {
            AudioSegment segment = segment();
            segment.suppressLocalPlayback();
            channel.play(segment);

            for(int x = 0; x < 20; x++)
            {
                assertNull(channel.getAudio(), "A suppressed segment produces no speaker audio");
            }

            assertFalse(channel.hasAudioSegment());
            assertSame(segment, channel.pollMutedAudioSegment(), "It is held until it completes");
        }
        finally
        {
            channel.dispose();
        }
    }

    @Test
    public void segmentSuppressedWhilePlayingStops()
    {
        AudioChannel channel = new AudioChannel(new Settings(), "TEST");

        try
        {
            AudioSegment segment = segment();
            channel.play(segment);
            channel.getAudio();
            assertTrue(channel.hasAudioSegment());

            segment.suppressLocalPlayback();

            //The start tone that is already buffered plays out first
            for(int x = 0; x < 50 && channel.hasAudioSegment(); x++)
            {
                channel.getAudio();
            }

            assertFalse(channel.hasAudioSegment(), "Muting a channel stops the call that is playing");
        }
        finally
        {
            channel.dispose();
        }
    }
}
