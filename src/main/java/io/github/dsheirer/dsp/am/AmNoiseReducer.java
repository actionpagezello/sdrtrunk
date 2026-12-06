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

import java.util.Arrays;
import org.jtransforms.fft.FloatFFT_1D;

/**
 * Reduces the receiver hiss of an AM voice transmission.
 *
 * AM audio is levelled to the carrier, so the hiss of each transmission is as loud as its carrier is weak: a strong
 * station has almost none and a weak aircraft has a lot.  The level of the hiss is not learned from the audio.  It is
 * worked out for each transmission from the noise power of the channel, measured while the channel is idle, and the
 * gain that the audio normalizer applies for the carrier.  A strong transmission is left alone because its hiss is far
 * below its voice, whatever else is heard in its background.
 *
 * The 8 kHz audio is processed in 64 ms frames a quarter apart.  Each frequency is turned down by as much as it
 * resembles the hiss, up to the limit, and left alone where the voice is stronger.  This is the same rule as the
 * Motorola Type II BackgroundNoiseReducer.  The audio is delayed by 48 ms.
 */
public class AmNoiseReducer
{
    public static final int SAMPLE_RATE = 8000;
    public static final int FRAME_LENGTH = 512;
    public static final int HOP_LENGTH = 128;
    public static final int BIN_COUNT = FRAME_LENGTH / 2 + 1;
    /** Delay through the reducer in samples */
    public static final int DELAY = FRAME_LENGTH - HOP_LENGTH;
    private static final float OVERSUBTRACTION = 2.0f;
    private static final float SMOOTHING = 0.96f;
    private static final float SYNTHESIS_SCALE = 1.0f / 1.5f; //Sum of the squared Hann window at a quarter hop
    /** Share of the channel bandwidth that the channel filter passes, both sidebands */
    private static final double NOISE_BANDWIDTH_RATIO = 0.9;
    private static final float[] WINDOW = new float[FRAME_LENGTH];
    private static final float WINDOW_POWER;

    static
    {
        float power = 0.0f;

        for(int x = 0; x < FRAME_LENGTH; x++)
        {
            WINDOW[x] = (float)(0.5 - 0.5 * Math.cos(2.0 * Math.PI * x / FRAME_LENGTH));
            power += WINDOW[x] * WINDOW[x];
        }

        WINDOW_POWER = power;
    }

    private final float mGainFloor;
    private final float mBinScale;
    private final FloatFFT_1D mFFT = new FloatFFT_1D(FRAME_LENGTH);
    private final float[] mHistory = new float[FRAME_LENGTH];
    private final float[] mOverlap = new float[FRAME_LENGTH];
    private final float[] mFrame = new float[FRAME_LENGTH];
    private final float[] mPrevious = new float[BIN_COUNT];
    private final float[] mPending = new float[HOP_LENGTH];
    private int mPendingCount;
    private int mDiscard = DELAY;
    private float[] mOutput = new float[4096];
    private int mOutputCount;

    /**
     * Constructs an instance
     * @param limit the most that the hiss is turned down, in dB (18 is strong, 9 is gentle)
     * @param channelBandwidth of the AM channel in hertz, both sidebands
     */
    public AmNoiseReducer(double limit, double channelBandwidth)
    {
        mGainFloor = (float)Math.pow(10.0, -Math.max(0.0, limit) / 20.0);
        //The hiss is spread evenly over the audio that the channel filter passes: half the passed bandwidth
        double audioBandwidth = channelBandwidth * NOISE_BANDWIDTH_RATIO / 2.0;
        mBinScale = (float)(WINDOW_POWER * (SAMPLE_RATE / 2.0) / audioBandwidth);
    }

    /**
     * Expected power of the hiss in each frequency bin of a frame.
     * @param noisePower of the audio: the variance of the hiss
     */
    public float getBinNoisePower(float noisePower)
    {
        return noisePower * mBinScale;
    }

    /**
     * Processes a buffer of 8 kHz audio of a transmission.
     * @param samples of audio
     * @param noisePower of the audio at this moment: the variance of the hiss, or zero when it is not known, which
     * passes the audio unchanged.
     * @return the audio that is finished, delayed by DELAY samples.  The length differs from the length of the buffer;
     * call flush() at the end of the transmission for the remainder.
     */
    public float[] filter(float[] samples, float noisePower)
    {
        mOutputCount = 0;
        float binNoise = getBinNoisePower(Math.max(noisePower, 0.0f));

        for(float sample: samples)
        {
            mPending[mPendingCount++] = sample;

            if(mPendingCount == HOP_LENGTH)
            {
                processHop(binNoise);
                mPendingCount = 0;
            }
        }

        return Arrays.copyOf(mOutput, mOutputCount);
    }

    /**
     * Returns the remaining audio at the end of a transmission and resets this reducer for the next transmission.
     * @param noisePower of the audio, as for filter()
     */
    public float[] flush(float noisePower)
    {
        mOutputCount = 0;
        float binNoise = getBinNoisePower(Math.max(noisePower, 0.0f));
        int remaining = DELAY + mPendingCount - mDiscard;

        if(remaining > 0)
        {
            int partial = mPendingCount;

            while(mOutputCount < remaining)
            {
                Arrays.fill(mPending, partial, HOP_LENGTH, 0.0f);
                partial = 0;
                processHop(binNoise);
            }
        }

        float[] output = Arrays.copyOf(mOutput, Math.max(remaining, 0));
        reset();
        return output;
    }

    /**
     * Resets this reducer for a new transmission.
     */
    public void reset()
    {
        Arrays.fill(mHistory, 0.0f);
        Arrays.fill(mOverlap, 0.0f);
        Arrays.fill(mPrevious, 0.0f);
        mPendingCount = 0;
        mOutputCount = 0;
        mDiscard = DELAY;
    }

    /**
     * Takes the next HOP_LENGTH samples from mPending and adds the finished samples to the output.
     */
    private void processHop(float binNoise)
    {
        System.arraycopy(mHistory, HOP_LENGTH, mHistory, 0, FRAME_LENGTH - HOP_LENGTH);
        System.arraycopy(mPending, 0, mHistory, FRAME_LENGTH - HOP_LENGTH, HOP_LENGTH);

        for(int x = 0; x < FRAME_LENGTH; x++)
        {
            mFrame[x] = mHistory[x] * WINDOW[x];
        }

        mFFT.realForward(mFrame);

        if(binNoise > 0.0f)
        {
            for(int bin = 0; bin < BIN_COUNT; bin++)
            {
                float power;

                if(bin == 0)
                {
                    power = mFrame[0] * mFrame[0];
                }
                else if(bin == BIN_COUNT - 1)
                {
                    power = mFrame[1] * mFrame[1];
                }
                else
                {
                    power = mFrame[2 * bin] * mFrame[2 * bin] + mFrame[2 * bin + 1] * mFrame[2 * bin + 1];
                }

                float posterior = power / (OVERSUBTRACTION * binNoise);
                float prior = SMOOTHING * mPrevious[bin] + (1.0f - SMOOTHING) * Math.max(posterior - 1.0f, 0.0f);
                float gain = Math.max(prior / (1.0f + prior), mGainFloor);
                mPrevious[bin] = gain * gain * posterior;

                if(bin == 0)
                {
                    mFrame[0] *= gain;
                }
                else if(bin == BIN_COUNT - 1)
                {
                    mFrame[1] *= gain;
                }
                else
                {
                    mFrame[2 * bin] *= gain;
                    mFrame[2 * bin + 1] *= gain;
                }
            }
        }

        mFFT.realInverse(mFrame, true);

        for(int x = 0; x < FRAME_LENGTH; x++)
        {
            mOverlap[x] += mFrame[x] * WINDOW[x] * SYNTHESIS_SCALE;
        }

        for(int x = 0; x < HOP_LENGTH; x++)
        {
            if(mDiscard > 0)
            {
                mDiscard--;
            }
            else
            {
                if(mOutputCount == mOutput.length)
                {
                    mOutput = Arrays.copyOf(mOutput, mOutput.length * 2);
                }

                mOutput[mOutputCount++] = mOverlap[x];
            }
        }

        System.arraycopy(mOverlap, HOP_LENGTH, mOverlap, 0, FRAME_LENGTH - HOP_LENGTH);
        Arrays.fill(mOverlap, FRAME_LENGTH - HOP_LENGTH, FRAME_LENGTH, 0.0f);
    }
}
