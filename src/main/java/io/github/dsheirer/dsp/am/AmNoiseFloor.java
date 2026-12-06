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

/**
 * Measures the noise power of an AM channel while no transmission is present, for the AmNoiseReducer.
 *
 * The power is averaged in quarter second intervals.  An interval is used only when it looks like noise: the ratio
 * mean(power^2) / mean(power)^2 is 2.0 for gaussian noise, lower for a steady carrier that is too weak to open the
 * squelch and much higher for an interval that holds the start or the end of a transmission.
 */
public class AmNoiseFloor
{
    private static final double INTERVAL_SECONDS = 0.25;
    private static final double MINIMUM_NOISE_RATIO = 1.7;
    private static final double MAXIMUM_NOISE_RATIO = 2.5;
    private static final float NEW_INTERVAL_WEIGHT = 0.5f;
    private int mIntervalSamples;
    private int mSampleCount;
    private double mPowerSum;
    private double mPowerSquaredSum;
    private float mPower;

    /**
     * Constructs an instance
     * @param sampleRate of the channel samples in hertz
     */
    public AmNoiseFloor(double sampleRate)
    {
        setSampleRate(sampleRate);
    }

    /**
     * Sets the sample rate.  The measured noise power is kept.
     * @param sampleRate of the channel samples in hertz
     */
    public void setSampleRate(double sampleRate)
    {
        mIntervalSamples = Math.max(1, (int)Math.round(sampleRate * INTERVAL_SECONDS));
        discard();
    }

    /**
     * Processes a sample received while there is no transmission.
     * @param power of the complex sample (inphase * inphase + quadrature * quadrature)
     */
    public void process(float power)
    {
        mPowerSum += power;
        mPowerSquaredSum += (double)power * power;
        mSampleCount++;

        if(mSampleCount >= mIntervalSamples)
        {
            double mean = mPowerSum / mSampleCount;

            if(mean > 0.0)
            {
                double ratio = mPowerSquaredSum / mSampleCount / (mean * mean);

                if(ratio >= MINIMUM_NOISE_RATIO && ratio <= MAXIMUM_NOISE_RATIO)
                {
                    mPower = mPower > 0.0f ? mPower + ((float)mean - mPower) * NEW_INTERVAL_WEIGHT : (float)mean;
                }
            }

            discard();
        }
    }

    /**
     * Discards the interval in progress.  Call when a transmission starts, so that its first samples are not counted.
     */
    public void discard()
    {
        mSampleCount = 0;
        mPowerSum = 0.0;
        mPowerSquaredSum = 0.0;
    }

    /**
     * Noise power of the channel, or zero until it has been measured.
     */
    public float getPower()
    {
        return mPower;
    }
}
