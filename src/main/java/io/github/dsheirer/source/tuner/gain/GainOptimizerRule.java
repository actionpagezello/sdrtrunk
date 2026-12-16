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

package io.github.dsheirer.source.tuner.gain;

import io.github.dsheirer.source.tuner.channel.TunerChannel;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * AP-fork (gain comparison test, temporary): the gain optimizer's choice from measurements that something else took.
 * The optimizer measures and chooses in one run; this applies only its choosing (GainOptimizer.choose and the two
 * checks GainOptimizer.run makes of the result) so that the comparison can give it the same measurements as the Gain
 * Check.  It lives in this package to reach the optimizer's own methods, and changes nothing in the optimizer.
 *
 * Differences from a run of the optimizer itself: it sees every step (the optimizer measures every few steps, stops
 * early and then fills in below its choice), and a noisy choice is not measured again.
 */
public final class GainOptimizerRule
{
    private GainOptimizerRule()
    {
    }

    /**
     * The optimizer's choice.
     * @param step chosen, or -1 when the optimizer would have failed
     * @param ratio (S+N)/N in dB of the worst channel at the chosen step, or NaN
     * @param plateau ratio in dB, or NaN
     * @param tolerance in dB that the choice used
     * @param message as the optimizer would give it
     */
    public record Choice(int step, double ratio, double plateau, double tolerance, String message)
    {
        public boolean chose()
        {
            return step >= 0;
        }
    }

    /**
     * Chooses a step as the optimizer does.
     * @param measurements of the steps, in any order
     * @param survivors the channels that stayed active through every measurement
     * @param label of a step, for the message
     */
    public static Choice choose(List<GainOptimizer.StepMeasurement> measurements, Set<TunerChannel> survivors,
                                IntFunction<String> label)
    {
        double plateau = GainOptimizer.getPlateauRatio(measurements, survivors);
        double tolerance = GainOptimizer.getTolerance(measurements);
        int step = measurements.isEmpty() ? -1 : GainOptimizer.choose(measurements, survivors);

        if(step < 0)
        {
            String message;

            if(survivors.isEmpty())
            {
                message = "The channels that were active at the start all stopped during the sweep.";
            }
            else if(measurements.stream().noneMatch(m -> Double.isFinite(GainOptimizer.getWorstRatio(m, survivors))))
            {
                message = "Couldn't measure " + GainOptimizer.describe(survivors) + ".";
            }
            else
            {
                message = "No gain step could be measured without overload.";
            }

            return new Choice(-1, Double.NaN, plateau, tolerance, message);
        }

        if(plateau < GainOptimizer.MINIMUM_RATIO_DB)
        {
            return new Choice(-1, Double.NaN, plateau, tolerance, String.format("The (S+N)/N on %s only reached " +
                "%.1f dB.  The optimizer needs a continuous signal of at least %.0f dB, such as a control channel.",
                GainOptimizer.describe(survivors), plateau, GainOptimizer.MINIMUM_RATIO_DB));
        }

        double ratio = Double.NaN;

        for(GainOptimizer.StepMeasurement measurement: measurements)
        {
            if(measurement.step() == step)
            {
                ratio = GainOptimizer.getWorstRatio(measurement, survivors);
            }
        }

        return new Choice(step, ratio, plateau, tolerance, String.format("%s.  Worst (S+N)/N %.1f dB on %s " +
            "(plateau %.1f dB, tolerance %.1f dB).", label.apply(step), ratio, GainOptimizer.describe(survivors),
            plateau, tolerance));
    }
}
