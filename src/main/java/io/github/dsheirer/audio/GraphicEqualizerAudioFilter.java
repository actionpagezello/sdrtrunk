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
package io.github.dsheirer.audio;

import io.github.dsheirer.dsp.filter.equalizer.GraphicEqualizer;

/**
 * AP-fork (ap-38): applies the 20-band graphic equalizer to 8 kHz audio, as one of an audio module's filters.
 */
public class GraphicEqualizerAudioFilter extends AbstractAudioFilter
{
    private final GraphicEqualizer mEqualizer = new GraphicEqualizer(8000.0);

    /**
     * Constructs an instance
     * @param bandGains in dB, one per band
     */
    public GraphicEqualizerAudioFilter(double[] bandGains)
    {
        mEqualizer.setBandGains(bandGains);
        mEqualizer.setEnabled(true);
    }

    @Override
    public float[] filter(float[] audio)
    {
        return mEqualizer.process(audio);
    }
}
