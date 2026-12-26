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

package io.github.dsheirer.source.tuner.manager;

import io.github.dsheirer.source.tuner.Tuner;
import io.github.dsheirer.source.tuner.TunerController;
import io.github.dsheirer.util.ThreadPool;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AP-fork (ap-10): logs each running tuner's gain setting shortly after it starts and whenever the setting changes,
 * and hands the setting to the tuner's signal monitor, which adds it to its five-minute summary.  A day's log then
 * shows the gain every tuner ran at, however the setting was changed: in the tuner panel, by the Gain Check, by the
 * gain optimizer or from the saved configuration.
 *
 * The check runs every 30 seconds.  It is skipped while a Gain Check steps through the settings, so only the setting
 * the check leaves in place is logged.
 */
public class TunerGainLog
{
    private static final Logger LOG = LoggerFactory.getLogger(TunerGainLog.class);
    static final long CHECK_INTERVAL_SECONDS = 30;

    private final Supplier<List<Tuner>> mTuners;
    private final Map<String,String> mLogged = new HashMap<>();
    private ScheduledFuture<?> mTimer;

    /**
     * Constructs an instance
     * @param tuners supplies the running tuners
     */
    public TunerGainLog(Supplier<List<Tuner>> tuners)
    {
        mTuners = tuners;
    }

    /**
     * Starts checking
     */
    public synchronized void start()
    {
        if(mTimer == null)
        {
            mTimer = ThreadPool.SCHEDULED.scheduleAtFixedRate(this::check, CHECK_INTERVAL_SECONDS,
                CHECK_INTERVAL_SECONDS, TimeUnit.SECONDS);
        }
    }

    /**
     * Stops checking
     */
    public synchronized void stop()
    {
        if(mTimer != null)
        {
            mTimer.cancel(false);
            mTimer = null;
        }
    }

    private void check()
    {
        try
        {
            for(Tuner tuner : mTuners.get())
            {
                TunerController controller = tuner.getTunerController();

                if(controller == null || controller.getSignalMonitor().isIntensive())
                {
                    continue;
                }

                String gain = controller.getGainDescription();
                controller.getSignalMonitor().setGainDescription(gain);
                String name = tuner.getPreferredName();
                String message = message(name, mLogged.get(name), gain);

                if(message != null)
                {
                    mLogged.put(name, gain);
                    LOG.info(message);
                }
            }
        }
        catch(RuntimeException e)
        {
            LOG.debug("Couldn't read the gain of each tuner", e);
        }
    }

    /**
     * The line to log for a tuner, or null when there is nothing new to log.
     * @param name of the tuner
     * @param previous gain setting that was logged, or null when none was
     * @param current gain setting, or null when it isn't known
     */
    static String message(String name, String previous, String current)
    {
        if(current == null || current.equals(previous))
        {
            return null;
        }

        return previous == null ? "Tuner [" + name + "] gain: " + current :
            "Tuner [" + name + "] gain changed from " + previous + " to " + current;
    }
}
