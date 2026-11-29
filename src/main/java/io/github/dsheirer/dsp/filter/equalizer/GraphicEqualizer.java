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

package io.github.dsheirer.dsp.filter.equalizer;

import io.github.dsheirer.dsp.filter.IIRBiQuadraticFilter;

/**
 * 20-band graphic equalizer using cascaded IIR biquad peak filters, for decoded voice audio at 8 kHz, with a band
 * limit that removes the audio below 280 Hz and above 3 kHz (ap-27).
 *
 * Center frequencies from 280 Hz to 3 kHz, about a sixth of an octave apart (a ratio of 1.13):
 *   280, 320, 360, 410, 460, 520, 590, 670, 760, 860, 980, 1100, 1250, 1400, 1600, 1800, 2050, 2350, 2650 and 3000 Hz
 *
 * Each band has an adjustable gain from -12 dB to +12 dB.  Q (bandwidth) is fixed at 8.0, so each band covers about
 * the space between its neighbors.  With all 20 bands at +6 dB the response peaks at about +10 dB.
 *
 * The band limit is an 8th order Butterworth high pass and low pass, applied whenever the equalizer is enabled, with
 * every band at 0 dB as well.  It's about 1 dB down at 280 Hz and 0.5 dB down at 3 kHz, 17 dB down at 200 Hz and
 * 27 dB down at 3.4 kHz.
 *
 * Earlier equalizers and their saved settings:
 * - ap-11 to ap-26: 20 bands from 170 Hz to 3.5 kHz (PREVIOUS_CENTER_FREQUENCIES) and no band limit.  Converted with
 *   fromPreviousGains(): each band here takes the gain the earlier setting had at its center frequency.
 * - ap-15.10.6 to ap-10: 10 bands from 200 Hz to 3.5 kHz, which are bands 1, 3, 5 ... 19 of the ap-11 equalizer.
 *   Converted with fromLegacyGains().
 */
public class GraphicEqualizer
{
    public static final int BAND_COUNT = 20;
    public static final double DEFAULT_Q = 8.0;
    public static final double MIN_GAIN_DB = -12.0;
    public static final double MAX_GAIN_DB = 12.0;

    /**
     * Audio below and above these frequencies is removed when the equalizer is enabled
     */
    public static final double LOW_CUT_FREQUENCY = 280.0;
    public static final double HIGH_CUT_FREQUENCY = 3000.0;

    /**
     * Corner (-3 dB) frequencies of the band limit filters, set so that the lowest and highest bands are passed
     */
    private static final double HIGH_PASS_CORNER = 257.0;
    private static final double LOW_PASS_CORNER = 3130.0;

    /**
     * Q of each second order section of an 8th order Butterworth filter
     */
    private static final double[] BAND_LIMIT_Q = {0.50979558, 0.60134489, 0.89997622, 2.56291545};

    public static final double[] DEFAULT_CENTER_FREQUENCIES = {
        280.0, 320.0, 360.0, 410.0, 460.0, 520.0, 590.0, 670.0, 760.0, 860.0,
        980.0, 1100.0, 1250.0, 1400.0, 1600.0, 1800.0, 2050.0, 2350.0, 2650.0, 3000.0
    };
    public static final String[] BAND_LABELS = {
        "280 Hz", "320 Hz", "360 Hz", "410 Hz", "460 Hz", "520 Hz", "590 Hz", "670 Hz", "760 Hz", "860 Hz",
        "980 Hz", "1.1 kHz", "1.25 kHz", "1.4 kHz", "1.6 kHz", "1.8 kHz", "2.05 kHz", "2.35 kHz", "2.65 kHz", "3 kHz"
    };

    /**
     * Short band labels for the narrow slider columns in the editors
     */
    public static final String[] BAND_SHORT_LABELS = {
        "280", "320", "360", "410", "460", "520", "590", "670", "760", "860",
        "980", "1100", "1250", "1400", "1600", "1800", "2050", "2350", "2650", "3000"
    };

    /**
     * Center frequencies of the 20-band equalizer of ap-11 to ap-26
     */
    public static final double[] PREVIOUS_CENTER_FREQUENCIES = {
        170.0, 200.0, 240.0, 280.0, 330.0, 390.0, 460.0, 550.0, 650.0, 770.0,
        920.0, 1100.0, 1300.0, 1500.0, 1800.0, 2100.0, 2500.0, 2900.0, 3200.0, 3500.0
    };

    /**
     * Number of bands of the earliest equalizer (ap-15.10.6 to ap-10): 200, 280, 390, 550, 770, 1100, 1500, 2100, 2900
     * and 3500 Hz, which are bands 1, 3, 5 ... 19 of the ap-11 equalizer.
     */
    public static final int LEGACY_BAND_COUNT = 10;

    /**
     * Converts gains saved for the 20-band equalizer of ap-11 to ap-26 (170 Hz to 3.5 kHz) to this equalizer's bands.
     * Each band takes the gain the earlier setting had at its center frequency, between the two nearest earlier
     * bands, to the nearest half dB.  The earlier bands below 280 Hz and above 3 kHz have no band here.
     * @param previousGains 20 gains in dB
     * @return 20 gains in dB
     */
    public static double[] fromPreviousGains(double[] previousGains)
    {
        return convert(previousGains, PREVIOUS_CENTER_FREQUENCIES, DEFAULT_CENTER_FREQUENCIES);
    }

    /**
     * Converts this equalizer's gains to the bands of the 20-band equalizer of ap-11 to ap-26, so that a playlist
     * opened in one of those versions keeps an approximation of the settings.  The earlier bands below 280 Hz and
     * above 3 kHz are left flat.
     * @param gains 20 gains in dB
     * @return 20 gains in dB
     */
    public static double[] toPreviousGains(double[] gains)
    {
        return convert(gains, DEFAULT_CENTER_FREQUENCIES, PREVIOUS_CENTER_FREQUENCIES);
    }

    /**
     * Gains at the target center frequencies, from gains at the source center frequencies: between two source bands
     * the gain follows a straight line on a logarithmic frequency scale, and outside the source bands it's 0 dB.
     */
    private static double[] convert(double[] sourceGains, double[] source, double[] target)
    {
        double[] gains = new double[target.length];

        if(sourceGains == null)
        {
            return gains;
        }

        for(int i = 0; i < target.length; i++)
        {
            double frequency = target[i];

            for(int k = 0; k < source.length; k++)
            {
                double gain = k < sourceGains.length ? sourceGains[k] : 0.0;

                if(frequency == source[k])
                {
                    gains[i] = roundToHalf(clamp(gain));
                    break;
                }
                else if(k + 1 < source.length && frequency > source[k] && frequency < source[k + 1])
                {
                    double next = k + 1 < sourceGains.length ? sourceGains[k + 1] : 0.0;
                    double position = Math.log(frequency / source[k]) / Math.log(source[k + 1] / source[k]);
                    gains[i] = roundToHalf(clamp(gain + (next - gain) * position));
                    break;
                }
            }
        }

        return gains;
    }

    private static double roundToHalf(double gainDb)
    {
        return Math.round(gainDb * 2.0) / 2.0;
    }

    /**
     * Converts gains saved for the 10-band equalizer (ap-15.10.6 to ap-10) to this equalizer's 20 bands.
     * @param legacyGains 10 gains in dB
     * @return 20 gains in dB
     */
    public static double[] fromLegacyGains(double[] legacyGains)
    {
        double[] previous = new double[PREVIOUS_CENTER_FREQUENCIES.length];

        if(legacyGains != null)
        {
            for(int k = 0; k < LEGACY_BAND_COUNT && k < legacyGains.length; k++)
            {
                previous[2 * k + 1] = clamp(legacyGains[k]);
            }

            for(int k = 0; k < LEGACY_BAND_COUNT - 1 && k + 1 < legacyGains.length; k++)
            {
                previous[2 * k + 2] = clamp((legacyGains[k] + legacyGains[k + 1]) / 2.0);
            }
        }

        return fromPreviousGains(previous);
    }

    /**
     * Converts this equalizer's 20 gains to the 10-band equalizer's bands, so that a playlist opened in one of those
     * versions keeps an approximation of the settings.
     * @param gains 20 gains in dB
     * @return 10 gains in dB
     */
    public static double[] toLegacyGains(double[] gains)
    {
        double[] previous = toPreviousGains(gains);
        double[] legacy = new double[LEGACY_BAND_COUNT];

        for(int k = 0; k < LEGACY_BAND_COUNT; k++)
        {
            legacy[k] = previous[2 * k + 1];
        }

        return legacy;
    }

    /**
     * Returns a copy of gains for this equalizer's bands with exactly BAND_COUNT values, each clamped to the gain
     * range.  An array of LEGACY_BAND_COUNT values is converted with fromLegacyGains(); any other length is padded
     * with 0 dB or cut.
     * @param gains in dB, or null
     * @return BAND_COUNT gains in dB (all 0 dB for null)
     */
    public static double[] normalizeGains(double[] gains)
    {
        if(gains != null && gains.length == LEGACY_BAND_COUNT)
        {
            return fromLegacyGains(gains);
        }

        double[] normalized = new double[BAND_COUNT];

        if(gains != null)
        {
            for(int i = 0; i < Math.min(gains.length, BAND_COUNT); i++)
            {
                normalized[i] = clamp(gains[i]);
            }
        }

        return normalized;
    }

    private static double clamp(double gainDb)
    {
        return Math.max(MIN_GAIN_DB, Math.min(MAX_GAIN_DB, gainDb));
    }

    private final IIRBiQuadraticFilter[] mBands;
    private final IIRBiQuadraticFilter[] mBandLimit;
    private final double[] mGainDb;
    private final double mSampleRate;
    private boolean mEnabled;

    /**
     * Creates a 20-band graphic equalizer.
     *
     * @param sampleRate audio sample rate (typically 8000 Hz for decoded P25 audio)
     */
    public GraphicEqualizer(double sampleRate)
    {
        mSampleRate = sampleRate;
        mEnabled = false;
        mGainDb = new double[BAND_COUNT];
        mBands = new IIRBiQuadraticFilter[BAND_COUNT];

        for(int i = 0; i < BAND_COUNT; i++)
        {
            mGainDb[i] = 0.0;
            mBands[i] = new IIRBiQuadraticFilter(IIRBiQuadraticFilter.Type.PEAK,
                DEFAULT_CENTER_FREQUENCIES[i], sampleRate, DEFAULT_Q, 0.0);
        }

        //High pass sections followed by low pass sections
        mBandLimit = new IIRBiQuadraticFilter[2 * BAND_LIMIT_Q.length];

        for(int i = 0; i < BAND_LIMIT_Q.length; i++)
        {
            mBandLimit[i] = new IIRBiQuadraticFilter(IIRBiQuadraticFilter.Type.HIGHPASS, HIGH_PASS_CORNER, sampleRate,
                BAND_LIMIT_Q[i]);
            mBandLimit[BAND_LIMIT_Q.length + i] = new IIRBiQuadraticFilter(IIRBiQuadraticFilter.Type.LOWPASS,
                LOW_PASS_CORNER, sampleRate, BAND_LIMIT_Q[i]);
        }
    }

    /**
     * Indicates if the equalizer is enabled.
     */
    public boolean isEnabled()
    {
        return mEnabled;
    }

    /**
     * Sets the enabled state of the equalizer.
     */
    public void setEnabled(boolean enabled)
    {
        mEnabled = enabled;
    }

    /**
     * Gets the gain in dB for the specified band.
     *
     * @param band index (0-19)
     * @return gain in dB
     */
    public double getBandGain(int band)
    {
        if(band >= 0 && band < BAND_COUNT)
        {
            return mGainDb[band];
        }
        return 0.0;
    }

    /**
     * Sets the gain for a specific band.
     *
     * @param band index (0-19)
     * @param gainDb gain in dB, clamped to [-12, +12]
     */
    public void setBandGain(int band, double gainDb)
    {
        if(band >= 0 && band < BAND_COUNT)
        {
            gainDb = Math.max(MIN_GAIN_DB, Math.min(MAX_GAIN_DB, gainDb));
            mGainDb[band] = gainDb;

            // Reconfigure the biquad filter with new gain
            mBands[band].configure(IIRBiQuadraticFilter.Type.PEAK,
                DEFAULT_CENTER_FREQUENCIES[band], mSampleRate, DEFAULT_Q, gainDb);
        }
    }

    /**
     * Sets all band gains at once.
     *
     * @param gains array of 20 gain values in dB
     */
    public void setBandGains(double[] gains)
    {
        if(gains != null)
        {
            for(int i = 0; i < Math.min(gains.length, BAND_COUNT); i++)
            {
                setBandGain(i, gains[i]);
            }
        }
    }

    /**
     * Gets all band gains.
     *
     * @return array of 20 gain values in dB
     */
    public double[] getBandGains()
    {
        return mGainDb.clone();
    }

    /**
     * Resets all band gains to 0 dB (flat response).
     */
    public void reset()
    {
        for(int i = 0; i < BAND_COUNT; i++)
        {
            setBandGain(i, 0.0);
            mBands[i].reset();
        }

        for(IIRBiQuadraticFilter filter : mBandLimit)
        {
            filter.reset();
        }
    }

    /**
     * Processes a single audio sample through the band limit and all 20 EQ bands in series.
     *
     * @param sample input audio sample
     * @return filtered audio sample
     */
    public float process(float sample)
    {
        if(!mEnabled)
        {
            return sample;
        }

        double result = sample;

        for(IIRBiQuadraticFilter filter : mBandLimit)
        {
            result = filter.filter(result);
        }

        for(int i = 0; i < BAND_COUNT; i++)
        {
            // Skip bands with 0 dB gain (no processing needed)
            if(mGainDb[i] != 0.0)
            {
                result = mBands[i].filter(result);
            }
        }

        return (float) result;
    }

    /**
     * Processes an array of audio samples through the equalizer.
     *
     * @param samples input audio buffer
     * @return processed audio buffer (same array, modified in place)
     */
    public float[] process(float[] samples)
    {
        if(!mEnabled || samples == null)
        {
            return samples;
        }

        for(int s = 0; s < samples.length; s++)
        {
            double result = samples[s];

            for(IIRBiQuadraticFilter filter : mBandLimit)
            {
                result = filter.filter(result);
            }

            for(int i = 0; i < BAND_COUNT; i++)
            {
                if(mGainDb[i] != 0.0)
                {
                    result = mBands[i].filter(result);
                }
            }

            samples[s] = (float) result;
        }

        return samples;
    }
}