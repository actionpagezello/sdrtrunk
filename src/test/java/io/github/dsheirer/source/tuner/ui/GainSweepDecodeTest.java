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
package io.github.dsheirer.source.tuner.ui;

import io.github.dsheirer.buffer.FloatNativeBuffer;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.message.SyncLossMessage;
import io.github.dsheirer.protocol.Protocol;
import io.github.dsheirer.sample.Listener;
import io.github.dsheirer.source.tuner.TunerNoiseFloorEstimator;
import io.github.dsheirer.source.tuner.TunerSignalMonitor;
import io.github.dsheirer.source.tuner.sdrplay.rsp1a.ControlRsp1a;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (1.1.0-ap-5): the Gain Check's decoding rule and noise floor jump, on sweeps logged by the gain comparison
 * test build on 2026-12-16.
 */
public class GainSweepDecodeTest
{
    /**
     * Summit 800 2026-12-16, Airspy 637862DC-2F2031D7 at 10 (Metro Boston Control).  Rows: label, noise floor, signals above noise, peak, percent at full scale, control
     * channel SNR, messages a second by channel.
     */
    private static final String[] SUMMIT = {
        "1|-83.2|28.7|-37.1|0.000|29.6|Nashua Control=0.0;Central MA Control=6.7;Metro Boston Control=35.4;MBTA Control=0.0;Boston Control=0.0",
        "2|-83.0|39.1|-31.3|0.000|39.9|Nashua Control=0.1;Central MA Control=24.3;Metro Boston Control=36.1;MBTA Control=0.2;Boston Control=0.0",
        "3|-82.8|39.9|-28.9|0.000|33.9|Nashua Control=18.5;Central MA Control=26.8;Metro Boston Control=35.9;MBTA Control=11.4;Boston Control=0.0",
        "4|-82.5|46.9|-22.2|0.000|44.3|Nashua Control=11.2;Central MA Control=29.8;Metro Boston Control=37.4;MBTA Control=27.7;Boston Control=0.7",
        "5|-81.9|45.7|-19.2|0.000|45.9|Nashua Control=11.2;Central MA Control=31.8;Metro Boston Control=35.6;MBTA Control=31.7;Boston Control=9.8",
        "6|-81.1|50.6|-22.1|0.000|50.4|Nashua Control=25.4;Central MA Control=31.3;Metro Boston Control=35.7;MBTA Control=32.6;Boston Control=8.7",
        "7|-79.4|50.3|-17.3|0.000|49.5|Nashua Control=39.8;Central MA Control=31.8;Metro Boston Control=35.6;MBTA Control=32.8;Boston Control=23.4",
        "8|-79.2|55.8|-14.8|0.000|52.3|Nashua Control=38.6;Central MA Control=31.2;Metro Boston Control=36.6;MBTA Control=31.8;Boston Control=24.6",
        "9|-78.8|58.3|-9.4|0.000|53.8|Nashua Control=39.5;Central MA Control=31.1;Metro Boston Control=36.0;MBTA Control=32.8;Boston Control=16.8",
        "10|-77.3|63.0|-2.6|0.000|53.8|Nashua Control=37.4;Central MA Control=31.4;Metro Boston Control=35.0;MBTA Control=32.2;Boston Control=23.7",
        "11|-59.2|47.2|-2.0|0.000|45.2|Nashua Control=29.8;Central MA Control=31.2;Metro Boston Control=37.2;MBTA Control=32.4;Boston Control=20.3",
        "12|-51.4|43.6|-1.1|0.000|42.8|Nashua Control=11.9;Central MA Control=30.4;Metro Boston Control=36.5;MBTA Control=18.8;Boston Control=5.5",
        "13|-47.1|39.1|-0.7|0.000|39.2|Nashua Control=0.4;Central MA Control=18.1;Metro Boston Control=34.7;MBTA Control=3.9;Boston Control=0.6",
        "14|-47.7|40.6|1.8|3.566|41.2|Nashua Control=1.2;Central MA Control=25.6;Metro Boston Control=34.7;MBTA Control=12.0;Boston Control=0.5",
        "15|-45.0|36.5|1.9|3.888|33.2|Nashua Control=0.1;Central MA Control=22.9;Metro Boston Control=36.9;MBTA Control=13.4;Boston Control=1.1",
        "16|-36.6|25.3|1.8|1.625|25.4|Nashua Control=2.0;Central MA Control=24.9;Metro Boston Control=36.0;MBTA Control=7.7;Boston Control=0.2",
        "17|-48.8|41.7|0.7|0.000|41.6|Nashua Control=2.4;Central MA Control=25.1;Metro Boston Control=36.6;MBTA Control=10.9;Boston Control=0.2",
        "18|-48.5|41.4|0.4|0.000|41.8|Nashua Control=1.5;Central MA Control=25.9;Metro Boston Control=35.2;MBTA Control=10.7;Boston Control=0.9",
        "19|-48.3|41.2|0.6|0.000|41.4|Nashua Control=2.7;Central MA Control=25.7;Metro Boston Control=35.8;MBTA Control=14.0;Boston Control=1.2",
        "20|-52.9|45.8|1.0|0.001|44.6|Nashua Control=0.9;Central MA Control=20.1;Metro Boston Control=35.8;MBTA Control=5.5;Boston Control=0.2",
        "21|-46.3|39.2|1.5|0.004|39.2|Nashua Control=0.0;Central MA Control=15.8;Metro Boston Control=35.6;MBTA Control=0.4;Boston Control=0.0",
        "22|-46.3|39.2|1.4|0.001|39.7|Nashua Control=0.1;Central MA Control=17.4;Metro Boston Control=36.5;MBTA Control=3.4;Boston Control=0.0",
    };

    /**
     * Paxton 2026-12-16, RSP1B 24050E7560 at LNA 4.  Rows: label, noise floor, signals above noise, peak, percent at full scale, control
     * channel SNR, messages a second by channel.
     */
    private static final String[] PAXTON_RSP1B = {
        "LNA 9|-84.5|5.1|-38.9|0.000|4.2|MSP Troop C Analog=30.1;MSP Analog Athol=0.0;Worcester Simulcast=36.0;Cambridge Simulcast=0.0;Boston City Simulcast=0.0;RISCON East Simulcast=0.0",
        "LNA 8|-75.8|22.3|-30.5|0.000|19.2|MSP Troop C Analog=31.2;MSP Analog Athol=14.2;Worcester Simulcast=39.4;Cambridge Simulcast=7.5;Boston City Simulcast=37.9;RISCON East Simulcast=0.1",
        "LNA 7|-74.8|27.3|-25.0|0.000|20.2|MSP Troop C Analog=31.0;MSP Analog Athol=30.9;Worcester Simulcast=39.2;Cambridge Simulcast=18.8;Boston City Simulcast=40.2;RISCON East Simulcast=24.4",
        "LNA 6|-72.7|32.1|-19.3|0.000|21.4|MSP Troop C Analog=31.0;MSP Analog Athol=31.6;Worcester Simulcast=39.8;Cambridge Simulcast=15.5;Boston City Simulcast=40.2;RISCON East Simulcast=37.3",
        "LNA 5|-69.6|34.6|-13.2|0.000|21.5|MSP Troop C Analog=31.5;MSP Analog Athol=30.5;Worcester Simulcast=39.2;Cambridge Simulcast=18.3;Boston City Simulcast=39.9;RISCON East Simulcast=39.7",
        "LNA 4|-56.7|28.2|-7.9|0.000|22.2|MSP Troop C Analog=31.6;MSP Analog Athol=30.5;Worcester Simulcast=39.1;Cambridge Simulcast=12.4;Boston City Simulcast=39.4;RISCON East Simulcast=19.3",
        "LNA 3|-50.8|24.1|-2.8|0.000|19.2|MSP Troop C Analog=32.0;MSP Analog Athol=21.8;Worcester Simulcast=39.4;Cambridge Simulcast=10.0;Boston City Simulcast=37.1;RISCON East Simulcast=1.4",
        "LNA 2|-45.4|19.3|-0.0|0.000|15.9|MSP Troop C Analog=31.9;MSP Analog Athol=2.7;Worcester Simulcast=39.7;Cambridge Simulcast=4.9;Boston City Simulcast=31.4;RISCON East Simulcast=0.1",
        "LNA 1|-46.6|19.8|-0.0|0.000|16.3|MSP Troop C Analog=32.1;MSP Analog Athol=4.9;Worcester Simulcast=39.7;Cambridge Simulcast=5.8;Boston City Simulcast=30.6;RISCON East Simulcast=0.0",
        "LNA 0|-45.9|19.8|-0.0|0.000|17.7|MSP Troop C Analog=31.6;MSP Analog Athol=3.7;Worcester Simulcast=39.1;Cambridge Simulcast=4.6;Boston City Simulcast=35.3;RISCON East Simulcast=0.1",
    };

    /**
     * Monson 2026-12-16, RTL 16531039 at 0.0 dB (West Hartford Simulcast, a P25 Phase 2 control channel).  Rows: label, noise floor, signals above noise, peak, percent at full scale, control
     * channel SNR, messages a second by channel.
     */
    private static final String[] MONSON_16531039 = {
        "0.0 dB|-66.4|28.0|-25.7|0.000|NaN|West Hartford Simulcast=23.4",
        "0.9 dB|-66.7|27.4|-27.2|0.000|NaN|West Hartford Simulcast=26.5",
        "1.4 dB|-66.7|25.5|-23.4|0.000|NaN|West Hartford Simulcast=26.4",
        "2.7 dB|-66.3|31.3|-22.5|0.000|NaN|West Hartford Simulcast=26.7",
        "3.7 dB|-66.1|34.7|-16.3|0.000|NaN|West Hartford Simulcast=26.7",
        "7.7 dB|-64.9|35.0|-16.3|0.000|NaN|West Hartford Simulcast=26.6",
        "8.7 dB|-62.8|38.1|-12.2|0.000|NaN|West Hartford Simulcast=26.7",
        "12.5 dB|-62.2|38.4|-12.1|0.000|NaN|West Hartford Simulcast=26.6",
        "14.4 dB|-61.7|36.8|-9.8|0.000|NaN|West Hartford Simulcast=26.7",
        "15.7 dB|-59.0|38.5|-8.4|0.000|NaN|West Hartford Simulcast=26.6",
        "16.6 dB|-58.0|38.9|-7.4|0.000|NaN|West Hartford Simulcast=22.1",
        "19.7 dB|-45.8|25.9|-4.7|0.000|NaN|West Hartford Simulcast=6.3",
        "20.7 dB|-43.7|23.1|-3.6|0.000|NaN|West Hartford Simulcast=1.1",
        "22.9 dB|-44.3|28.0|-0.3|0.000|NaN|West Hartford Simulcast=26.0",
        "25.4 dB|-45.6|34.3|-0.0|0.000|NaN|West Hartford Simulcast=26.6",
        "28.0 dB|-43.7|35.5|-0.0|0.302|NaN|West Hartford Simulcast=26.7",
        "29.7 dB|-42.9|33.0|-0.0|0.059|NaN|West Hartford Simulcast=26.6",
        "32.8 dB|-40.6|30.6|-0.0|1.437|NaN|West Hartford Simulcast=22.1",
        "33.8 dB|-39.2|31.8|-0.0|3.722|NaN|West Hartford Simulcast=26.6",
        "36.4 dB|-34.3|23.5|-0.0|2.137|NaN|West Hartford Simulcast=26.8",
        "37.2 dB|-34.4|25.0|-0.0|2.295|NaN|West Hartford Simulcast=25.8",
        "38.6 dB|-33.4|22.6|-0.0|3.191|NaN|West Hartford Simulcast=26.4",
        "40.2 dB|-33.7|20.7|-0.0|3.181|NaN|West Hartford Simulcast=25.2",
        "42.1 dB|-34.7|18.4|-0.0|1.595|NaN|West Hartford Simulcast=15.7",
        "43.4 dB|-34.6|20.1|-0.0|0.329|NaN|West Hartford Simulcast=22.6",
        "43.9 dB|-31.8|11.9|-0.0|0.494|NaN|West Hartford Simulcast=25.0",
        "44.5 dB|-32.4|15.6|-0.0|0.738|NaN|West Hartford Simulcast=23.8",
        "48.0 dB|-32.3|12.6|-0.0|0.253|NaN|West Hartford Simulcast=19.0",
        "49.6 dB|-32.3|13.7|-0.0|0.213|NaN|West Hartford Simulcast=15.5",
    };

    /**
     * Somerville 2026-12-16, RTL 00000122 at 15.7 dB: conventional channels only.  Rows: label, noise floor, signals above noise, peak, percent at full scale, control
     * channel SNR, messages a second by channel.
     */
    private static final String[] SOMERVILLE_00000122 = {
        "0.0 dB|-62.2|15.8|-27.5|0.000|NaN|",
        "0.9 dB|-62.2|17.3|-27.2|0.000|NaN|",
        "1.4 dB|-62.1|20.0|-23.5|0.000|NaN|",
        "2.7 dB|-62.1|25.7|-21.6|0.000|NaN|",
        "3.7 dB|-62.0|26.5|-21.8|0.000|NaN|",
        "7.7 dB|-61.9|28.7|-19.5|0.000|NaN|",
        "8.7 dB|-61.8|28.9|-17.8|0.000|NaN|",
        "12.5 dB|-61.6|30.1|-14.0|0.000|NaN|",
        "14.4 dB|-61.2|35.8|-10.7|0.000|NaN|",
        "15.7 dB|-60.5|35.9|-8.2|0.000|NaN|",
        "16.6 dB|-60.7|33.8|-10.2|0.000|NaN|",
        "19.7 dB|-62.1|33.9|-10.4|0.000|NaN|",
        "20.7 dB|-60.4|38.7|-7.2|0.000|NaN|",
        "22.9 dB|-60.2|43.7|-6.1|0.000|NaN|",
        "25.4 dB|-59.2|39.9|-5.9|0.000|NaN|",
        "28.0 dB|-59.1|43.7|-4.9|0.000|NaN|",
        "29.7 dB|-60.4|46.4|-0.0|0.000|NaN|",
        "32.8 dB|-43.9|20.2|-0.0|0.015|NaN|",
        "33.8 dB|-56.4|29.0|-2.5|0.000|NaN|",
        "36.4 dB|-44.5|29.8|-0.0|0.017|NaN|",
        "37.2 dB|-50.8|23.5|-7.4|0.000|NaN|",
        "38.6 dB|-40.0|16.2|-0.0|0.289|NaN|",
        "40.2 dB|-43.8|18.9|-0.0|0.062|NaN|",
        "42.1 dB|-44.9|17.7|-0.0|0.000|NaN|",
        "43.4 dB|-43.7|29.9|-0.0|0.008|NaN|",
        "43.9 dB|-38.3|23.8|-0.0|0.009|NaN|",
        "44.5 dB|-44.7|31.4|-0.0|0.011|NaN|",
        "48.0 dB|-40.4|26.9|-0.0|0.015|NaN|",
        "49.6 dB|-40.4|27.2|-0.0|0.007|NaN|",
    };

    /**
     * Somerville 2026-12-16, RTL 05781888 at 12.5 dB: conventional channels only, strong transmitters.  Rows: label, noise floor, signals above noise, peak, percent at full scale, control
     * channel SNR, messages a second by channel.
     */
    private static final String[] SOMERVILLE_05781888 = {
        "0.0 dB|-62.2|6.5|-27.2|0.000|NaN|",
        "0.9 dB|-62.4|17.1|-22.7|0.000|NaN|",
        "1.4 dB|-62.0|26.3|-23.5|0.000|NaN|",
        "2.7 dB|-61.6|20.8|-21.6|0.000|NaN|",
        "3.7 dB|-62.1|16.3|-22.5|0.000|NaN|",
        "7.7 dB|-61.8|25.8|-18.3|0.000|NaN|",
        "8.7 dB|-59.6|18.6|-18.4|0.000|NaN|",
        "12.5 dB|-50.9|15.2|-12.8|0.000|NaN|",
        "14.4 dB|-48.9|15.8|-10.2|0.000|NaN|",
        "15.7 dB|-51.7|18.7|-9.2|0.000|NaN|",
        "16.6 dB|-50.9|19.0|-10.2|0.000|NaN|",
        "19.7 dB|-58.2|30.7|-7.4|0.000|NaN|",
        "20.7 dB|-49.0|24.0|-6.2|0.000|NaN|",
        "22.9 dB|-57.5|30.7|-7.2|0.000|NaN|",
        "25.4 dB|-58.3|32.7|-4.6|0.000|NaN|",
        "28.0 dB|-52.9|42.3|-0.0|3.719|NaN|",
        "29.7 dB|-48.9|27.8|-0.0|0.718|NaN|",
        "32.8 dB|-43.6|25.3|-0.0|1.109|NaN|",
        "33.8 dB|-47.2|30.4|-0.0|4.206|NaN|",
        "36.4 dB|-45.8|31.8|-0.0|3.934|NaN|",
        "37.2 dB|-43.9|26.6|-0.0|8.304|NaN|",
        "38.6 dB|-36.9|28.6|-0.0|35.019|NaN|",
        "40.2 dB|-37.9|33.3|-0.0|42.532|NaN|",
        "42.1 dB|-29.9|21.9|-0.0|41.978|NaN|",
        "43.4 dB|-33.4|22.0|-0.0|24.663|NaN|",
        "43.9 dB|-31.2|24.0|-0.0|33.167|NaN|",
        "44.5 dB|-28.4|14.3|-0.0|18.400|NaN|",
        "48.0 dB|-27.6|19.1|-0.0|36.342|NaN|",
        "49.6 dB|-31.9|26.4|-0.0|62.554|NaN|",
    };

    /**
     * Cambridge 2026-12-16, RTL 20260002 at 29.7 dB (MBTA Control).  Rows: label, noise floor, signals above noise, peak, percent at full scale, control
     * channel SNR, messages a second by channel.
     */
    private static final String[] CAMBRIDGE_20260002 = {
        "0.0 dB|-62.0|5.9|-31.0|0.000|0.4|Boston Control=12.6;MBTA Control=1.6",
        "0.9 dB|-62.1|1.4|-31.0|0.000|0.9|Boston Control=33.3;MBTA Control=26.2",
        "1.4 dB|-62.0|3.0|-31.0|0.000|1.6|Boston Control=36.0;MBTA Control=30.3",
        "2.7 dB|-62.0|3.1|-31.0|0.000|3.6|Boston Control=37.3;MBTA Control=33.3",
        "3.7 dB|-61.9|4.5|-31.0|0.000|4.8|Boston Control=37.5;MBTA Control=33.2",
        "7.7 dB|-61.8|6.9|-28.9|0.000|7.7|Boston Control=36.8;MBTA Control=33.4",
        "8.7 dB|-61.5|10.7|-27.2|0.000|9.1|Boston Control=37.4;MBTA Control=33.3",
        "12.5 dB|-61.5|14.5|-27.2|0.000|11.9|Boston Control=37.0;MBTA Control=33.3",
        "14.4 dB|-61.3|16.1|-24.5|0.000|13.9|Boston Control=37.1;MBTA Control=33.2",
        "15.7 dB|-61.1|18.4|-20.9|0.000|10.7|Boston Control=36.8;MBTA Control=33.4",
        "16.6 dB|-60.9|21.0|-22.5|0.000|15.3|Boston Control=37.0;MBTA Control=33.4",
        "19.7 dB|-60.5|23.5|-15.1|0.000|17.9|Boston Control=37.0;MBTA Control=33.3",
        "20.7 dB|-60.3|29.9|-14.7|0.000|19.3|Boston Control=37.5;MBTA Control=33.4",
        "22.9 dB|-59.9|20.9|-16.8|0.000|21.9|Boston Control=37.8;MBTA Control=32.9",
        "25.4 dB|-59.3|21.8|-18.9|0.000|20.8|Boston Control=36.9;MBTA Control=33.4",
        "28.0 dB|-58.4|23.1|-13.6|0.000|24.0|Boston Control=37.2;MBTA Control=33.5",
        "29.7 dB|-57.5|24.0|-13.3|0.000|24.8|Boston Control=36.9;MBTA Control=33.3",
        "32.8 dB|-56.7|26.5|-9.4|0.000|17.5|Boston Control=37.3;MBTA Control=33.4",
        "33.8 dB|-55.7|25.8|-8.6|0.000|26.0|Boston Control=37.0;MBTA Control=32.8",
        "36.4 dB|-55.8|26.7|-10.9|0.000|27.0|Boston Control=37.2;MBTA Control=33.4",
        "37.2 dB|-54.6|27.1|-6.6|0.000|27.6|Boston Control=37.4;MBTA Control=33.3",
        "38.6 dB|-54.4|30.1|-1.7|0.000|26.2|Boston Control=37.0;MBTA Control=33.1",
        "40.2 dB|-53.5|39.8|-0.0|0.101|26.5|Boston Control=37.3;MBTA Control=33.4",
        "42.1 dB|-52.7|41.9|-0.0|1.604|25.3|Boston Control=37.3;MBTA Control=32.9",
        "43.4 dB|-46.5|37.1|-0.0|8.781|18.7|Boston Control=37.0;MBTA Control=33.4",
        "43.9 dB|-44.6|34.6|-0.0|8.937|10.7|Boston Control=37.4;MBTA Control=33.2",
        "44.5 dB|-48.9|38.6|-0.0|6.877|14.3|Boston Control=37.3;MBTA Control=33.4",
        "48.0 dB|-40.1|31.6|-0.0|22.892|15.6|Boston Control=37.0;MBTA Control=33.3",
        "49.6 dB|-41.5|33.9|-0.0|21.727|12.0|Boston Control=36.6;MBTA Control=33.4",
    };

    private static List<GainSweep.StepResult> sweep(String[] rows, boolean withRates)
    {
        List<GainSweep.StepResult> results = new ArrayList<>();

        for(int x = 0; x < rows.length; x++)
        {
            String[] f = rows[x].split("\\|", -1);
            Map<String,Double> rates = new LinkedHashMap<>();

            if(withRates && !f[6].isEmpty())
            {
                for(String each : f[6].split(";"))
                {
                    int equals = each.lastIndexOf('=');
                    rates.put(each.substring(0, equals), Double.parseDouble(each.substring(equals + 1)));
                }
            }

            results.add(new GainSweep.StepResult(x, f[0], Double.parseDouble(f[1]), Double.parseDouble(f[2]),
                Double.parseDouble(f[3]), Double.parseDouble(f[4]), 0, 0.5, Double.parseDouble(f[5]), rates));
        }

        return results;
    }

    private static int index(List<GainSweep.StepResult> results, String label)
    {
        for(GainSweep.StepResult result : results)
        {
            if(result.label().equals(label))
            {
                return result.index();
            }
        }

        throw new IllegalArgumentException(label);
    }

    /**
     * Half an hour at the tuner's own setting with the readings that the check took there
     */
    private static TunerSignalMonitor.History history(List<GainSweep.StepResult> results, int current)
    {
        GainSweep.StepResult own = results.get(current);
        return new TunerSignalMonitor.History(new TunerSignalMonitor.Reading(1_000_000_000L, own.clippedPercent(),
            own.peakDbfs(), 0), 30 * 60_000L);
    }

    private static String pick(String[] rows, String current, List<String> control)
    {
        List<GainSweep.StepResult> results = sweep(rows, true);
        int own = index(results, current);
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, own, history(results, own),
            control.isEmpty() ? null : control.get(0), control);
        return results.get(recommendation.index()).label() + " - " + recommendation.explanation();
    }

    @Test
    public void summitNoiseJumpIsOverloadAndDecodingPicksInsideTheRange()
    {
        List<GainSweep.StepResult> results = sweep(SUMMIT, true);
        //10 to 11: noise floor -77.3 to -59.2 dBFS, nothing at full scale until 14
        assertEquals(index(results, "11"), GainSweep.frontEndOverloadIndex(results));
        assertFalse(results.get(index(results, "11")).isOverloaded());
        assertTrue(GainSweep.isFrontEndOverload(results, results.get(index(results, "12"))));
        assertFalse(GainSweep.isFrontEndOverload(results, results.get(index(results, "10"))));

        //Boston Control decodes 23 a second at best beside a control channel 50 dB stronger and varies from setting
        //to setting: it is a control channel by its decoder only when the user's channel says so, and here it isn't
        List<String> counted = GainSweep.countedChannels(results, List.of("Metro Boston Control"));
        assertEquals(List.of("Nashua Control", "Central MA Control", "Metro Boston Control", "MBTA Control"), counted);

        String pick = pick(SUMMIT, "10", List.of("Metro Boston Control"));
        //They all decode from 7 to 10; Nashua Control falls from 39.8 to 25.4 a second at 6.  One setting in from 7.
        assertTrue(pick.startsWith("8 - "), pick);
        assertTrue(pick.contains("from 7 to 10"), pick);
        assertTrue(pick.contains("the noise floor jumped 18.1 dB"), pick);
        //1.1.0-ap-15: the settings that are out are named ("from 11 up" before)
        assertTrue(pick.contains("the tuner's front end overloads at 11 and at every setting with more gain (11 to " +
            results.get(results.size() - 1).label() + ")"), pick);
    }

    /**
     * Audubon 2026-12-30 16:56, RSP1B 24040A4460 at LNA 2, 450 to 460 MHz, conventional channels only ("no channel
     * on this tuner decodes continuously", "no control channel on the air").  Rows: label, noise floor, signals
     * above noise, peak, how much the signals varied.  Nothing at full scale and no overload reported at any setting.
     */
    private static final String[] AUDUBON_RSP1B = {
        "LNA 9|-123.1|21.6|-45.2|0.2",
        "LNA 8|-97.9|2.5|-39.2|1.9",
        "LNA 7|-83.5|4.7|-45.0|0.1",
        "LNA 6|-80.8|16.2|-44.7|6.9",
        "LNA 5|-78.2|14.8|-37.2|0.7",
        "LNA 4|-76.1|21.8|-34.1|2.2",
        "LNA 3|-76.0|24.7|-30.1|0.1",
        "LNA 2|-73.3|27.6|-24.9|2.4",
        "LNA 1|-59.0|20.5|-14.6|0.3",
        "LNA 0|-47.2|9.5|-8.0|0.9",
    };

    /**
     * @param table true to give each LNA state the maker's gain figure, as the tuner editor does for an RSP1B
     * @param reference signal-to-noise ratio of a control channel at every setting, or NaN for none
     */
    private static List<GainSweep.StepResult> rsp1b(String[] rows, boolean table, double reference)
    {
        List<GainSweep.StepResult> results = new ArrayList<>();

        for(int x = 0; x < rows.length; x++)
        {
            String[] f = rows[x].split("\\|", -1);
            int lnaState = rows.length - 1 - x;
            double gainDb = table ? -ControlRsp1a.lnaGainReduction(455_000_000, 50_000_000, lnaState) : Double.NaN;
            results.add(new GainSweep.StepResult(x, f[0], Double.parseDouble(f[1]), Double.parseDouble(f[2]),
                Double.parseDouble(f[3]), 0.0, 0, Double.parseDouble(f[4]), reference, Map.of(), gainDb));
        }

        return results;
    }

    @Test
    public void audubonRsp1bWithNothingSteadyToMeasureIsNotCalledOverloaded()
    {
        for(boolean table : new boolean[]{false, true})
        {
            List<GainSweep.StepResult> results = rsp1b(AUDUBON_RSP1B, table, Double.NaN);
            //LNA 9 to LNA 8 read +25.2 dB of noise for +5.9 dB of "signals": ap-14 called LNA 8 to LNA 0 overloaded
            assertEquals(-1, GainSweep.frontEndOverloadIndex(results), "table " + table);

            int own = index(results, "LNA 2");
            //30 minutes at LNA 2 without overload, highest peak -17.0 dBFS
            TunerSignalMonitor.History history = new TunerSignalMonitor.History(
                new TunerSignalMonitor.Reading(1_000_000_000L, 0.0, -17.0, 0), 30 * 60_000L);
            GainSweep.Recommendation recommendation = GainSweep.recommend(results, own, history, null, List.of());
            String text = results.get(recommendation.index()).label() + " - " + recommendation.explanation();
            assertFalse(text.contains("jumped"), text);
            //ap-14 recommended LNA 9, the least gain there is.  Without the jump the steady signals rule chose
            //LNA 3, where a transmission read steady; at LNA 2 it read 2.9 dB better and varied 2.4 dB.
            assertEquals(own, recommendation.index(), text);
            assertTrue(text.contains("Recommended: keep LNA 2."), text);
        }
    }

    @Test
    public void aNoiseJumpWithoutDbLabelsNeedsSomethingSteadyAtBothSettings()
    {
        //The same readings with a control channel measured at every setting: the rule applies as before, and with
        //the maker's table the gain step is 19 dB, not the 5.9 dB that the strongest signals rose
        assertEquals(1, GainSweep.frontEndOverloadIndex(rsp1b(AUDUBON_RSP1B, false, 20.0)));
        assertEquals(1, GainSweep.frontEndOverloadIndex(rsp1b(AUDUBON_RSP1B, true, 20.0)));

        //Settings labelled in dB (RTL-SDR) are judged without one, as before
        List<GainSweep.StepResult> real = List.of(step(0, "0.0 dB", -60), step(1, "1.0 dB", -59.5),
            step(2, "2.0 dB", -45), step(3, "3.0 dB", -44));
        assertEquals(2, GainSweep.frontEndOverloadIndex(real));
        //... and the same noise floors on an Airspy's steps, with nothing steady, are not
        List<GainSweep.StepResult> steps = List.of(step(0, "1", -60), step(1, "2", -59.5), step(2, "3", -45),
            step(3, "4", -44));
        assertEquals(-1, GainSweep.frontEndOverloadIndex(steps));
    }

    @Test
    public void paxtonRsp1bNoiseJumpHoldsWithTheMakersTable()
    {
        //LNA 5 to LNA 4 at 850 MHz is 7 dB by the table; the noise floor rose 12.9 dB
        List<GainSweep.StepResult> results = new ArrayList<>();

        for(GainSweep.StepResult result : sweep(PAXTON_RSP1B, true))
        {
            int lnaState = PAXTON_RSP1B.length - 1 - result.index();
            results.add(new GainSweep.StepResult(result.index(), result.label(), result.noiseFloorDb(),
                result.signalDb(), result.peakDbfs(), result.clippedPercent(), result.overloadEvents(),
                result.signalSpreadDb(), result.referenceSnrDb(), result.messageRates(),
                -ControlRsp1a.lnaGainReduction(851_000_000, 50_000_000, lnaState)));
        }

        assertEquals(index(results, "LNA 4"), GainSweep.frontEndOverloadIndex(results));
    }

    @Test
    public void anRspKeepsItsLnaStateWithoutOverloadOrAMeasuredReason()
    {
        //Noise floor up 3 dB from the third setting; nothing steady to measure; peaks to -4 dBFS at the tuner's own
        //setting and no overload in half an hour.  The noise floor rule alone chose the third setting.
        String[] labels = {"LNA 5", "LNA 4", "LNA 3", "LNA 2", "LNA 1", "LNA 0"};
        String[] rtl = {"0.0 dB", "6.0 dB", "12.0 dB", "18.0 dB", "24.0 dB", "30.0 dB"};
        double[] noise = {-90, -89.8, -86, -80, -74, -68};
        TunerSignalMonitor.History history = new TunerSignalMonitor.History(
            new TunerSignalMonitor.Reading(1_000_000_000L, 0.0, -4.0, 0), 30 * 60_000L);

        for(String[] each : new String[][]{labels, rtl})
        {
            List<GainSweep.StepResult> results = new ArrayList<>();

            for(int x = 0; x < each.length; x++)
            {
                results.add(new GainSweep.StepResult(x, each[x], noise[x], 2.0, -30 + 5 * x, 0, 0, 0.5));
            }

            GainSweep.Recommendation recommendation = GainSweep.recommend(results, 4, history, null, List.of());
            String text = results.get(recommendation.index()).label() + " - " + recommendation.explanation();

            if(each == labels)
            {
                assertEquals(4, recommendation.index(), text);
                assertTrue(text.contains("On an RSP the LNA is best left at the most gain that doesn't overload"),
                    text);
            }
            else
            {
                //An RTL-SDR is recommended as before
                assertEquals(2, recommendation.index(), text);
            }
        }
    }

    @Test
    public void paxtonRsp1bNoiseJumpWithoutDbLabels()
    {
        List<GainSweep.StepResult> results = sweep(PAXTON_RSP1B, true);
        //LNA 5 to LNA 4: noise +12.9 dB while the strongest signals rose 6.5 dB
        assertEquals(index(results, "LNA 4"), GainSweep.frontEndOverloadIndex(results));
        String pick = pick(PAXTON_RSP1B, "LNA 4", List.of("MSP Troop C Analog"));
        assertTrue(pick.startsWith("LNA 5 - "), pick);
        assertTrue(pick.contains("At your setting (LNA 4) the weakest of them decodes 49%"), pick);
    }

    @Test
    public void monsonPhase2ControlChannelIsFoundByItsSteadyDecoding()
    {
        List<GainSweep.StepResult> results = sweep(MONSON_16531039, true);
        //16.6 to 19.7 dB: noise +12.2 dB for 3.1 dB of gain, nothing at full scale until 28.0 dB
        assertEquals(index(results, "19.7 dB"), GainSweep.frontEndOverloadIndex(results));
        //No control channel by decoder type: P25 Phase 2
        assertEquals(List.of("West Hartford Simulcast"), GainSweep.countedChannels(results, List.of()));
        String pick = pick(MONSON_16531039, "0.0 dB", List.of());
        assertTrue(pick.startsWith("8.7 dB - "), pick);
        assertTrue(pick.contains("At your setting (0.0 dB) it decodes 87%"), pick);
    }

    @Test
    public void cambridgeStrongControlChannelsGetTheNoiseFloorSetting()
    {
        String pick = pick(CAMBRIDGE_20260002, "29.7 dB", List.of("MBTA Control"));
        //Decoding is full from 2.7 to 38.6 dB, so the noise floor decides within it.  The control channel's
        //signal-to-noise ratio (ap-4) went to 36.4 dB, one setting below where samples reach full scale.
        assertTrue(pick.startsWith("28.0 dB - "), pick);
        assertTrue(pick.contains("Within that range this is the noise floor setting"), pick);
    }

    @Test
    public void conventionalTunersAreRecommendedAsBefore()
    {
        for(String[] rows : new String[][]{SOMERVILLE_00000122, SOMERVILLE_05781888})
        {
            String current = rows == SOMERVILLE_00000122 ? "15.7 dB" : "12.5 dB";
            List<GainSweep.StepResult> counted = sweep(rows, true);
            List<GainSweep.StepResult> bare = sweep(rows, false);
            int own = index(counted, current);
            assertTrue(GainSweep.countedChannels(counted, List.of()).isEmpty());
            GainSweep.Recommendation with = GainSweep.recommend(counted, own, history(counted, own), null, List.of());
            GainSweep.Recommendation without = GainSweep.recommend(bare, own, history(bare, own), null);
            assertEquals(without.index(), with.index());
            assertEquals(without.explanation(), with.explanation());
            assertFalse(with.explanation().contains("jumped"), with.explanation());
        }
    }

    @Test
    public void noiseFloorThatFallsBackIsNotOverload()
    {
        List<GainSweep.StepResult> results = sweep(SOMERVILLE_05781888, true);
        //19.7 to 20.7 dB the noise floor read +9.2 dB and at 22.9 dB it was back down 8.5 dB: a transmitter, not the
        //front end.  The first jump that stays up is among the settings that are at full scale anyway.
        int jump = GainSweep.frontEndOverloadIndex(results);
        assertTrue(jump < 0 || jump > index(results, "28.0 dB"), "jump at " + jump);

        //Synthetic: a jump at the highest setting can't be confirmed, and a jump no bigger than the gain step is gain
        List<GainSweep.StepResult> last = List.of(step(0, "0.0 dB", -60), step(1, "1.0 dB", -59.5),
            step(2, "2.0 dB", -45));
        assertEquals(-1, GainSweep.frontEndOverloadIndex(last));
        List<GainSweep.StepResult> gain = List.of(step(0, "0.0 dB", -60), step(1, "9.0 dB", -51),
            step(2, "18.0 dB", -42), step(3, "27.0 dB", -33));
        assertEquals(-1, GainSweep.frontEndOverloadIndex(gain));
        List<GainSweep.StepResult> real = List.of(step(0, "0.0 dB", -60), step(1, "1.0 dB", -59.5),
            step(2, "2.0 dB", -45), step(3, "3.0 dB", -44));
        assertEquals(2, GainSweep.frontEndOverloadIndex(real));
        assertEquals(1, GainSweep.recommend(real).index());
    }

    private static GainSweep.StepResult step(int index, String label, double noise)
    {
        return new GainSweep.StepResult(index, label, noise, 30, -20, 0, 0, 0.5, Double.NaN);
    }

    @Test
    public void aConventionalChannelWithATransmissionOrTwoIsNotJudged()
    {
        List<GainSweep.StepResult> results = new ArrayList<>();
        double[] police = {0, 0, 36, 0, 6, 0, 0, 12};

        for(int x = 0; x < police.length; x++)
        {
            results.add(new GainSweep.StepResult(x, x + ".0 dB", -60 + x * 0.3, 30, -30, 0, 0, 0.5, Double.NaN,
                Map.of("Chelsea Police", police[x])));
        }

        assertTrue(GainSweep.countedChannels(results, List.of()).isEmpty());
        assertTrue(Double.isNaN(GainSweep.decodeShare(results, List.of(), results.get(0))));
        //Named as a control channel by its decoder, it is judged whatever its rates
        assertEquals(List.of("Chelsea Police"), GainSweep.countedChannels(results, List.of("Chelsea Police")));
    }

    @Test
    public void bookkeepingMessagesAreNotCounted()
    {
        GainSweep.MessageCounter counter = new GainSweep.MessageCounter();
        counter.receive(message(true));
        counter.receive(message(true));
        counter.receive(message(false));
        counter.receive(new SyncLossMessage(0L, 48, Protocol.APCO25));
        assertEquals(2, counter.count());
        assertFalse(GainSweep.isDecoded(null));
    }

    private static IMessage message(boolean valid)
    {
        return new IMessage()
        {
            public long getTimestamp() { return 0; }
            public boolean isValid() { return valid; }
            public Protocol getProtocol() { return Protocol.APCO25; }
            public int getTimeslot() { return 0; }
            public List<io.github.dsheirer.identifier.Identifier> getIdentifiers() { return List.of(); }
        };
    }

    /**
     * A source that decodes at a rate that depends on the gain setting, like a control channel
     */
    private static class SimulatedChannel implements GainSweep.MessageSource
    {
        private final String mName;
        private final double[] mRates;
        private final List<Listener<IMessage>> mListeners = new CopyOnWriteArrayList<>();
        final AtomicInteger mAdded = new AtomicInteger();
        final AtomicInteger mRemoved = new AtomicInteger();

        SimulatedChannel(String name, double... ratesBySetting)
        {
            mName = name;
            mRates = ratesBySetting;
        }

        public String name() { return mName; }

        public void addListener(Listener<IMessage> listener)
        {
            mAdded.incrementAndGet();
            mListeners.add(listener);
        }

        public void removeListener(Listener<IMessage> listener)
        {
            mRemoved.incrementAndGet();
            mListeners.remove(listener);
        }

        void run(AtomicInteger setting, AtomicBoolean running)
        {
            Thread thread = new Thread(() -> {
                double owed = 0;

                while(running.get())
                {
                    owed += mRates[setting.get()] * 0.02;

                    while(owed >= 1)
                    {
                        owed--;

                        for(Listener<IMessage> listener : mListeners)
                        {
                            listener.receive(message(true));
                        }
                    }

                    try
                    {
                        Thread.sleep(20);
                    }
                    catch(InterruptedException e)
                    {
                        return;
                    }
                }
            });
            thread.setDaemon(true);
            thread.start();
        }
    }

    private static List<GainSweep.StepResult> run(List<GainSweep.MessageSource> sources, AtomicInteger setting,
        GainSweep[] made) throws Exception
    {
        return run(sources, setting, made, 3, new ArrayList<>());
    }

    private static List<GainSweep.StepResult> run(List<GainSweep.MessageSource> sources, AtomicInteger setting,
        GainSweep[] made, int settings, List<String> stopped) throws Exception
    {
        try
        {
            System.setProperty("glass.platform", "Headless");
            javafx.application.Platform.startup(() -> {});
        }
        catch(IllegalStateException alreadyStarted)
        {
            //Started by another test
        }

        TunerNoiseFloorEstimator estimator = new TunerNoiseFloorEstimator(() -> 100_000_000L, () -> 2_400_000.0,
            () -> 2_000_000);
        TunerSignalMonitor monitor = new TunerSignalMonitor(() -> "simulated");
        AtomicBoolean running = new AtomicBoolean(true);
        double[] gains = settings == 3 ? new double[]{0.02, 0.06, 0.2} : new double[]{0.02, 0.03, 0.05, 0.08, 0.12};

        Thread generator = new Thread(() -> {
            Random random = new Random(1);
            int length = 32768;

            while(running.get())
            {
                double gain = gains[setting.get()];
                float[] samples = new float[length * 2];

                for(int x = 0; x < samples.length; x++)
                {
                    samples[x] = (float)(gain * 0.05 * random.nextGaussian() + 0.004 * random.nextGaussian());
                }

                FloatNativeBuffer buffer = new FloatNativeBuffer(samples, System.currentTimeMillis(), 2400);
                estimator.receive(buffer);
                monitor.receive(buffer);

                try
                {
                    Thread.sleep(length / 2400);
                }
                catch(InterruptedException e)
                {
                    return;
                }
            }
        });
        generator.setDaemon(true);
        generator.start();

        GainSteps steps = new GainSteps()
        {
            public boolean isAvailable() { return true; }
            public String getUnavailableReason() { return ""; }
            public String getControlName() { return "Gain"; }
            public int count() { return gains.length; }
            public int current() { return setting.get(); }
            public String label(int index) { return "step " + index; }
            public void apply(int index) { setting.set(index); }
        };

        for(GainSweep.MessageSource source : sources)
        {
            ((SimulatedChannel)source).run(setting, running);
        }

        try
        {
            GainSweep sweep = new GainSweep(steps, estimator, monitor, List.of(), sources);
            sweep.setDecodeTimes(1500, 3000);
            made[0] = sweep;
            return sweep.run(new GainSweep.Listener()
            {
                public void stepStarted(int step, int of, String label) {}
                public void stepMeasured(GainSweep.StepResult result) {}
                public void countingStopped(String name, String label) { stopped.add(name + " at " + label); }
            });
        }
        finally
        {
            running.set(false);
        }
    }

    @Test
    public void sweepCountsWhatAContinuousChannelDecodesAtEachSetting() throws Exception
    {
        //The control channel decodes 40 a second at the two lower settings and 10 at the highest; the conventional
        //channel decodes nothing while the check looks for channels to count
        SimulatedChannel control = new SimulatedChannel("Simulated control", 40, 40, 10);
        SimulatedChannel quiet = new SimulatedChannel("Simulated conventional", 0, 0, 0);
        AtomicInteger setting = new AtomicInteger(1);
        GainSweep[] sweep = new GainSweep[1];
        long start = System.currentTimeMillis();
        List<GainSweep.StepResult> results = run(List.of(control, quiet), setting, sweep);
        long elapsed = System.currentTimeMillis() - start;

        assertEquals(3, results.size());
        assertEquals(1, setting.get(), "the original setting is put back");
        assertTrue(sweep[0].isCountingMessages());
        assertEquals(List.of("Simulated control"), sweep[0].getCountedNames());
        assertEquals(4.5, sweep[0].getSecondsPerStep(), 1e-9);
        //Three settings of 1.5 seconds settling and 3 seconds counting each
        assertTrue(elapsed > 12_000, "took " + elapsed);

        for(GainSweep.StepResult result : results)
        {
            assertEquals(List.of("Simulated control"), new ArrayList<>(result.messageRates().keySet()));
            assertFalse(Double.isNaN(result.noiseFloorDb()), results.toString());
        }

        assertEquals(40, results.get(0).messageRates().get("Simulated control"), 6, results.toString());
        assertEquals(40, results.get(1).messageRates().get("Simulated control"), 6, results.toString());
        assertEquals(10, results.get(2).messageRates().get("Simulated control"), 3, results.toString());
        assertEquals(1, control.mAdded.get());
        assertEquals(1, control.mRemoved.get(), "the listener is taken off the channel when the check ends");
        assertEquals(1, quiet.mRemoved.get());
        assertEquals(List.of("Simulated control"), GainSweep.countedChannels(results, List.of()));
        assertEquals(0.25, GainSweep.decodeShare(results, List.of("Simulated control"), results.get(2)), 0.08);
    }

    /**
     * 1.1.0-ap-6: a conventional channel in a call while the check looks for channels to count is counted at first
     * and dropped once the call is over.  Somerville RTL 00000002, 2026-12-20: Malden Police.
     */
    @Test
    public void aCallThatEndsIsDroppedAndTheRestOfTheCheckIsQuick() throws Exception
    {
        //In a call (30 a second) at the tuner's own setting, which is the lowest, and silent at the other two
        SimulatedChannel call = new SimulatedChannel("Simulated call", 30, 0, 0, 0, 0);
        AtomicInteger setting = new AtomicInteger(0);
        GainSweep[] sweep = new GainSweep[1];
        List<String> stopped = new ArrayList<>();
        long start = System.currentTimeMillis();
        List<GainSweep.StepResult> results = run(List.of(call), setting, sweep, 5, stopped);
        long elapsed = System.currentTimeMillis() - start;

        assertEquals(5, results.size());
        //Counted at the first three settings: decoding at the first, silent at the next two
        assertEquals(List.of("Simulated call at step 2"), stopped);
        assertEquals(30, results.get(0).messageRates().get("Simulated call"), 6, results.toString());
        assertEquals(0, results.get(1).messageRates().get("Simulated call"), 0.5, results.toString());
        assertTrue(results.get(3).messageRates().isEmpty(), results.toString());
        assertTrue(results.get(4).messageRates().isEmpty(), results.toString());
        assertFalse(sweep[0].isCountingMessages());
        //1.5 seconds finding the channels to count, three settings of 4.5 seconds and two of 3.0: 21.2 seconds by
        //design (measured 21.3 on Linux, 21.5 to 21.7 on the Windows PC, whose timers overshoot each 100 ms wait).
        //With the call still counted, five settings of 4.5 seconds make it 24.0.  The limit is midway between the
        //two; it was 21.5, then 22.0, which left the Windows PC 0.3 seconds.
        assertTrue(elapsed < 23_000, "took " + elapsed);
        assertTrue(GainSweep.countedChannels(results, List.of()).isEmpty());
        assertEquals(1, call.mRemoved.get());
    }

    /**
     * 1.1.0-ap-6: a weak control channel decodes nothing at the lowest gains.  It is not dropped for that.
     */
    @Test
    public void aControlChannelSilentAtTheLowestGainsIsKept() throws Exception
    {
        SimulatedChannel control = new SimulatedChannel("Simulated weak control", 0, 0, 0, 40, 40);
        AtomicInteger setting = new AtomicInteger(4);
        GainSweep[] sweep = new GainSweep[1];
        List<String> stopped = new ArrayList<>();
        List<GainSweep.StepResult> results = run(List.of(control), setting, sweep, 5, stopped);

        assertTrue(stopped.isEmpty(), stopped.toString());
        assertTrue(sweep[0].isCountingMessages());
        assertEquals(40, results.get(4).messageRates().get("Simulated weak control"), 6, results.toString());
        assertEquals(0, results.get(0).messageRates().get("Simulated weak control"), 0.5, results.toString());
        assertEquals(4, setting.get());
    }

    @Test
    public void sweepWithoutAContinuousChannelTakesNoLonger() throws Exception
    {
        SimulatedChannel quiet = new SimulatedChannel("Simulated conventional", 1, 1, 1);
        AtomicInteger setting = new AtomicInteger(0);
        GainSweep[] sweep = new GainSweep[1];
        List<GainSweep.StepResult> results = run(List.of(quiet), setting, sweep);
        assertFalse(sweep[0].isCountingMessages());
        assertEquals(3.5, sweep[0].getSecondsPerStep(), 1e-9);

        for(GainSweep.StepResult result : results)
        {
            assertTrue(result.messageRates().isEmpty());
        }

        assertEquals(1, quiet.mRemoved.get());
        assertNull(sweep[0].getReference());
    }

    /**
     * Denmark 2026-12-27 11:35, 1.1.0-ap-10, HydraSDR RF One 36B463DC-356539C7 at Linearity 8 (Denmark Control, Waterboro
     * Control).  Rows: label, noise floor, signals above noise, peak, percent at full scale, control channel SNR,
     * messages a second by channel.
     */
    private static final String[] DENMARK_356539C7_1135 = {
        "1|-88.0|46.4|-34.1|0.000|46.7|Denmark Control=22.9;Waterboro Control=22.9",
        "2|-87.1|48.7|-31.4|0.000|48.6|Denmark Control=23.2;Waterboro Control=23.1",
        "3|-85.3|51.3|-27.4|0.000|50.5|Denmark Control=22.9;Waterboro Control=22.9",
        "4|-83.1|52.0|-24.7|0.000|51.4|Denmark Control=23.1;Waterboro Control=23.2",
        "5|-80.6|52.2|-22.0|0.000|51.7|Denmark Control=23.5;Waterboro Control=23.7",
        "6|-77.3|52.4|-18.6|0.000|51.8|Denmark Control=23.2;Waterboro Control=23.2",
        "7|-73.8|53.9|-13.7|0.000|53.6|Denmark Control=23.4;Waterboro Control=23.5",
        "8|-72.9|56.5|-10.3|0.000|56.8|Denmark Control=23.2;Waterboro Control=23.0",
        "9|-71.6|59.6|-5.9|0.000|60.6|Denmark Control=23.1;Waterboro Control=23.1",
        "10|-69.4|61.4|-2.0|0.000|62.9|Denmark Control=23.0;Waterboro Control=23.1",
        "11|-66.6|61.9|1.4|66.957|64.3|Denmark Control=23.0;Waterboro Control=23.1",
        "12|-61.3|57.7|4.8|100.000|61.7|Denmark Control=23.0;Waterboro Control=22.9",
        "13|-61.3|57.8|5.3|100.000|59.5|Denmark Control=22.9;Waterboro Control=23.1",
        "14|-62.3|58.8|5.3|100.000|59.4|Denmark Control=23.0;Waterboro Control=22.8",
        "15|-60.8|57.3|5.3|100.000|58.1|Denmark Control=23.0;Waterboro Control=23.0",
        "16|-61.1|57.6|5.3|100.000|58.1|Denmark Control=22.9;Waterboro Control=23.3",
        "17|-62.3|58.8|5.7|99.976|59.5|Denmark Control=23.1;Waterboro Control=23.8",
        "18|-42.2|38.6|6.0|99.270|39.7|Denmark Control=23.1;Waterboro Control=16.5",
        "19|-61.0|57.5|5.5|100.000|55.8|Denmark Control=23.1;Waterboro Control=23.6",
        "20|-42.7|37.9|6.8|98.682|41.3|Denmark Control=23.1;Waterboro Control=16.3",
        "21|-59.1|55.6|6.1|98.338|57.0|Denmark Control=22.8;Waterboro Control=22.5",
        "22|-52.8|49.2|5.9|98.834|54.1|Denmark Control=23.0;Waterboro Control=19.9",
    };

    /**
     * Denmark 2026-12-27 14:40, 1.1.0-ap-11, HydraSDR RF One 36B463DC-356539C7 at Linearity 8 (Denmark Control, Waterboro
     * Control).  Rows: label, noise floor, signals above noise, peak, percent at full scale, control channel SNR,
     * messages a second by channel.
     */
    private static final String[] DENMARK_356539C7_1440 = {
        "1|-88.0|46.3|-34.0|0.000|46.8|Denmark Control=22.9;Waterboro Control=23.1",
        "2|-87.0|48.7|-31.5|0.000|48.6|Denmark Control=23.0;Waterboro Control=23.0",
        "3|-85.2|51.2|-27.4|0.000|50.5|Denmark Control=22.8;Waterboro Control=22.8",
        "4|-83.0|51.9|-24.7|0.000|51.3|Denmark Control=23.0;Waterboro Control=23.0",
        "5|-80.4|52.0|-22.0|0.000|51.8|Denmark Control=23.2;Waterboro Control=23.0",
        "6|-77.3|52.3|-18.6|0.000|52.0|Denmark Control=23.2;Waterboro Control=23.3",
        "7|-73.8|53.9|-13.6|0.000|53.7|Denmark Control=23.1;Waterboro Control=23.2",
        "8|-73.0|56.6|-10.2|0.000|56.8|Denmark Control=23.1;Waterboro Control=23.1",
        "9|-71.6|59.7|-5.9|0.000|60.7|Denmark Control=23.1;Waterboro Control=23.1",
        "10|-69.1|61.2|-2.0|0.000|62.4|Denmark Control=22.8;Waterboro Control=23.3",
        "11|-66.6|61.9|1.4|66.806|64.4|Denmark Control=22.9;Waterboro Control=22.9",
        "12|-60.9|57.2|4.7|100.000|60.9|Denmark Control=23.0;Waterboro Control=23.0",
        "13|-61.3|57.8|5.3|100.000|58.8|Denmark Control=22.8;Waterboro Control=22.8",
        "14|-62.1|58.6|5.3|100.000|58.7|Denmark Control=23.1;Waterboro Control=23.1",
        "15|-62.0|58.5|5.3|100.000|58.8|Denmark Control=22.8;Waterboro Control=22.8",
        "16|-62.3|58.8|5.3|100.000|58.7|Denmark Control=23.2;Waterboro Control=23.0",
        "17|-62.2|58.7|6.0|99.876|58.9|Denmark Control=23.2;Waterboro Control=23.2",
        "18|-62.1|58.6|5.2|100.000|58.8|Denmark Control=23.2;Waterboro Control=23.0",
        "19|-54.3|50.7|5.8|99.891|52.9|Denmark Control=23.4;Waterboro Control=23.3",
        "20|-48.9|45.4|5.8|99.894|54.7|Denmark Control=23.2;Waterboro Control=20.0",
        "21|-40.7|37.1|6.3|99.088|53.5|Denmark Control=22.9;Waterboro Control=13.4",
        "22|-44.0|40.4|6.3|99.079|53.6|Denmark Control=22.8;Waterboro Control=7.9",
    };

    private static String pickDenmark(String[] rows, double historyPeak)
    {
        List<GainSweep.StepResult> results = sweep(rows, true);
        int own = index(results, "8");
        //half an hour at 8 with nothing at full scale; the peak leaves no room for a higher setting
        TunerSignalMonitor.History history = new TunerSignalMonitor.History(new TunerSignalMonitor.Reading(
            1_000_000_000L, 0.0, historyPeak, 0), 30 * 60_000L);
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, own, history, "Denmark Control",
            List.of("Denmark Control", "Waterboro Control"));
        return results.get(recommendation.index()).label() + " - " + recommendation.explanation();
    }

    @Test
    public void denmarkFullDecodingAtEverySettingDoesNotLowerAGainThatMeasuresBetter()
    {
        //Decoding is full from 1 to 8 and the noise floor rule chose 4; the control channel is 56.8 dB above the
        //noise at 8, 53.6 at 7 and 51.4 at 4
        String pick = pickDenmark(DENMARK_356539C7_1135, -4.2);
        assertTrue(pick.startsWith("8 - "), pick);
        //1.1.0-ap-14: decoding is full up to 10, the last setting without overload; the history allows up to 8
        assertTrue(pick.contains("decode fully (within 8% of the best) from 1 to 10; the limit above allows 1 to 8"),
            pick);
        assertTrue(pick.contains("The noise floor alone would put the gain at 4, but the control channel Denmark " +
            "Control is 51.4 dB above the noise there against 56.8 dB at your setting (8)"), pick);
        assertTrue(pick.contains("your setting is kept"), pick);

        pick = pickDenmark(DENMARK_356539C7_1440, -4.3);
        assertTrue(pick.startsWith("8 - "), pick);
        assertTrue(pick.contains("51.3 dB above the noise there against 56.8 dB at your setting (8)"), pick);
    }

    @Test
    public void aLowerSettingThatMeasuresAsWellIsStillRecommended()
    {
        //Cambridge at 29.7 dB: MBTA Control is 24.8 dB above the noise there and 24.0 dB at the noise floor setting,
        //28.0 dB - within 1.5 dB, so the lower setting stands (cambridgeStrongControlChannelsGetTheNoiseFloorSetting)
        List<GainSweep.StepResult> results = sweep(CAMBRIDGE_20260002, true);
        GainSweep.StepResult own = results.get(index(results, "29.7 dB"));
        GainSweep.StepResult noise = results.get(index(results, "28.0 dB"));
        assertEquals(noise, GainSweep.lowestAsGoodAsOwn(results, results, noise, own));

        //Denmark: 7 is 3.2 dB short of 8, so nothing below 8 is as good
        results = sweep(DENMARK_356539C7_1135, true);
        own = results.get(index(results, "8"));
        assertEquals(own, GainSweep.lowestAsGoodAsOwn(results, results, results.get(index(results, "4")), own));

        //Summit 800 at 10: 8 is 1.5 dB short of 10 (52.3 against 53.8), which is within the tolerance
        results = sweep(SUMMIT, true);
        own = results.get(index(results, "10"));
        GainSweep.StepResult eight = results.get(index(results, "8"));
        assertEquals(eight, GainSweep.lowestAsGoodAsOwn(results, results, eight, own));
    }

    /**
     * Denmark 2026-12-27 18:32, 1.1.0-ap-13, RTL 24711130 at 0.0 dB (Woodstock Control), 30 minutes of history with a
     * peak of -1.8 dBFS and nothing at full scale.  Rows as above.
     */
    private static final String[] DENMARK_24711130_1832 = {
        "0.0 dB|-61.5|16.4|-27.2|0.000|17.1|Woodstock Control=22.9",
        "0.9 dB|-59.8|18.2|-23.7|0.000|18.8|Woodstock Control=23.0",
        "1.4 dB|-58.9|18.8|-22.5|0.000|19.3|Woodstock Control=23.1",
        "2.7 dB|-55.8|19.4|-19.5|0.000|20.2|Woodstock Control=23.1",
        "3.7 dB|-54.4|19.9|-17.3|0.000|20.6|Woodstock Control=23.1",
        "7.7 dB|-51.4|20.2|-14.3|0.000|20.7|Woodstock Control=23.2",
        "8.7 dB|-49.6|20.2|-13.6|0.000|21.0|Woodstock Control=23.1",
        "12.5 dB|-47.5|20.3|-10.6|0.000|21.0|Woodstock Control=23.1",
        "14.4 dB|-46.2|20.4|-8.6|0.000|21.0|Woodstock Control=22.9",
        "15.7 dB|-44.6|20.4|-7.4|0.000|20.9|Woodstock Control=22.8",
        "16.6 dB|-43.2|20.2|-5.1|0.000|20.9|Woodstock Control=23.2",
        "19.7 dB|-40.6|20.3|-3.4|0.000|20.9|Woodstock Control=23.0",
        "20.7 dB|-39.3|20.5|-1.5|0.000|21.0|Woodstock Control=23.0",
        "22.9 dB|-36.5|20.2|-0.0|0.000|20.9|Woodstock Control=23.1",
        "25.4 dB|-35.1|20.5|-0.0|0.001|21.0|Woodstock Control=23.0",
        "28.0 dB|-32.5|20.7|-0.0|0.310|21.0|Woodstock Control=23.1",
        "29.7 dB|-31.0|20.3|-0.0|1.047|20.8|Woodstock Control=23.1",
        "32.8 dB|-32.0|20.8|-0.0|9.350|21.5|Woodstock Control=23.1",
        "33.8 dB|-31.8|21.4|-0.0|16.424|21.7|Woodstock Control=23.0",
        "36.4 dB|-28.8|22.2|-0.0|35.580|22.5|Woodstock Control=18.4",
        "37.2 dB|-28.7|22.5|-0.0|37.324|23.0|Woodstock Control=23.0",
        "38.6 dB|-28.7|22.1|-0.0|44.130|22.7|Woodstock Control=22.9",
        "40.2 dB|-28.1|22.2|-0.0|48.390|22.8|Woodstock Control=23.1",
        "42.1 dB|-28.3|22.5|-0.0|59.012|22.8|Woodstock Control=23.0",
        "43.4 dB|-28.4|22.6|-0.0|60.506|22.8|Woodstock Control=23.1",
        "43.9 dB|-27.9|22.1|-0.0|57.260|22.5|Woodstock Control=23.1",
        "44.5 dB|-27.4|21.3|-0.0|47.982|21.6|Woodstock Control=22.7",
        "48.0 dB|-25.5|18.2|-0.0|49.336|19.0|Woodstock Control=22.3",
        "49.6 dB|-28.4|20.8|-0.0|26.604|20.8|Woodstock Control=20.9",
    };

    @Test
    public void denmarkTheRangeThatDecodesFullyIsNotCutToTheOneSettingAllowed()
    {
        //1.1.0-ap-14: the check said "decodes fully ... only at 0.0 dB", the one setting the peak allowed, with 23
        //messages a second at every setting up to 25.4 dB
        List<GainSweep.StepResult> results = sweep(DENMARK_24711130_1832, true);
        TunerSignalMonitor.History history = new TunerSignalMonitor.History(new TunerSignalMonitor.Reading(
            1_000_000_000L, 0.0, -1.8, 0), 30 * 60_000L);
        GainSweep.Recommendation recommendation = GainSweep.recommend(results, 0, history, "Woodstock Control",
            List.of("Woodstock Control"));
        String text = recommendation.explanation();
        assertEquals(0, recommendation.index(), text);
        assertTrue(text.contains("Woodstock Control decodes fully (within 8% of the best) from 0.0 dB to 25.4 dB; " +
            "the limit above allows only 0.0 dB."), text);
        assertFalse(text.contains("only at 0.0 dB"), text);
        assertTrue(text.contains("Overload starts above 25.4 dB."), text);
    }

    @Test
    public void theRangeIsSaidAsBeforeWhenNothingLimitsIt()
    {
        //no history: every setting without overload is allowed, so there is one range to give
        List<GainSweep.StepResult> results = sweep(DENMARK_24711130_1832, true);
        String text = GainSweep.recommend(results, -1, null, "Woodstock Control", List.of("Woodstock Control"))
            .explanation();
        assertTrue(text.contains("decodes fully (within 8% of the best) from 0.0 dB to 25.4 dB."), text);
        assertFalse(text.contains("the limit above"), text);
    }
}
