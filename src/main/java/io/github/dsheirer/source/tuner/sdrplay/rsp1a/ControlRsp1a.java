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

package io.github.dsheirer.source.tuner.sdrplay.rsp1a;

import io.github.dsheirer.sdrplay.DeviceInfo;
import io.github.dsheirer.sdrplay.Rsp1aDevice;
import io.github.dsheirer.source.tuner.sdrplay.ControlRsp;
import io.github.dsheirer.source.tuner.sdrplay.RspException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Control wrapper for an RSP1A Device
 */
public class ControlRsp1a extends ControlRsp<Rsp1aDevice> implements IControlRsp1a
{
    private static final Logger mLog = LoggerFactory.getLogger(ControlRsp1a.class);

    /**
     * Constructs an instance
     * @param deviceInfo for the device
     */
    public ControlRsp1a(DeviceInfo deviceInfo)
    {
        super(deviceInfo, Rsp1aDevice.class);
    }

    @Override
    public boolean isBiasT() throws RspException
    {
        return query("get Bias-T", Rsp1aDevice::isBiasT);
    }

    @Override
    public void setBiasT(boolean enabled) throws RspException
    {
        command("set Bias-T", device -> device.setBiasT(enabled));
    }

    @Override
    public boolean isRfDabNotch() throws RspException
    {
        return query("get RF DAB notch", Rsp1aDevice::isRfDabNotch);
    }

    @Override
    public void setRfDabNotch(boolean enabled) throws RspException
    {
        command("set RF DAB notch", device -> device.setRfDabNotch(enabled));
    }

    @Override
    public boolean isRfNotch() throws RspException
    {
        return query("get RF notch", Rsp1aDevice::isRfNotch);
    }

    @Override
    public void setRfNotch(boolean enabled) throws RspException
    {
        command("set RF notch", device -> device.setRfNotch(enabled));
    }

    /**
     * Frequency below which the LNA has the low (HF) band gain table.
     */
    protected long getLowBandLimit()
    {
        return 60_000_000;
    }

    /**
     * Maximum LNA index value as determined by frequency range using the API section 5. Gain Reduction Table values.
     * @return maximum (valid) LNA index value.
     */
    @Override
    public int getMaximumLNASetting()
    {
        try
        {
            long frequency = getTunedFrequency();

            if(frequency < getLowBandLimit())
            {
                return 6;
            }
            else if(frequency < 1_000_000_000)
            {
                return 9;
            }
            else
            {
                return 8;
            }
        }
        catch(RspException se)
        {
            mLog.error("Error getting tuned frequency while determining maximum LNA setting.");
        }

        return 6; //Use the most restrictive setting as a default.
    }

    //AP-fork (1.1.0-ap-15): SDRplay API Specification v3.15, section 5 Gain Reduction Tables, RSP1A and RSP1B: LNA
    //gain reduction in dB by LNA state.  The RSP1B's table is the RSP1A's with the low band ending at 50 MHz
    //(getLowBandLimit).  The last state of each band includes mixer gain reduction.
    private static final double[] LNA_GR_LOW_BAND = {0, 6, 12, 18, 37, 42, 61};
    private static final double[] LNA_GR_TO_420_MHZ = {0, 6, 12, 18, 20, 26, 32, 38, 57, 62};
    private static final double[] LNA_GR_TO_1000_MHZ = {0, 7, 13, 19, 20, 27, 33, 39, 45, 64};
    private static final double[] LNA_GR_TO_2000_MHZ = {0, 6, 12, 20, 26, 32, 38, 43, 62};

    @Override
    public double getLnaGainReduction(int lnaState)
    {
        try
        {
            return lnaGainReduction(getTunedFrequency(), getLowBandLimit(), lnaState);
        }
        catch(RspException se)
        {
            return Double.NaN;
        }
    }

    /**
     * AP-fork (1.1.0-ap-15): LNA gain reduction from the table
     * @param frequency tuned, Hz
     * @param lowBandLimit frequency below which the low band table applies, Hz
     * @param lnaState LNA state
     * @return gain reduction in dB, or NaN for a state that isn't in the band's table
     */
    public static double lnaGainReduction(long frequency, long lowBandLimit, int lnaState)
    {
        double[] table = frequency < lowBandLimit ? LNA_GR_LOW_BAND : frequency < 420_000_000 ? LNA_GR_TO_420_MHZ :
            frequency < 1_000_000_000 ? LNA_GR_TO_1000_MHZ : LNA_GR_TO_2000_MHZ;
        return lnaState >= 0 && lnaState < table.length ? table[lnaState] : Double.NaN;
    }
}
