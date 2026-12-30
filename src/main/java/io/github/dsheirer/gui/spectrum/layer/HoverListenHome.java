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

import io.github.dsheirer.source.tuner.Tuner;
import io.github.dsheirer.util.ThreadPool;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AP-fork: puts a tuner back on its center frequency after hover listening has moved it.
 *
 * The temporary channel of a hover is sourced like any other, so a signal near the edge of the display retunes the
 * tuner to fit it with the channels the tuner carries, and the tuner stays there once the hover has ended.  North
 * Hampton 2026-12-29 22:45: a hover at 152.5775 MHz moved the RTL that carries the 151 MHz channels from 151.4125 to
 * 152.0125 MHz.  That put two strong transmitters near 152.6 MHz, which had been at the edge of its span, well inside
 * it, and from then on 17 to 58 percent of its samples were at full scale, until the next restart nine hours later.
 *
 * The center frequency is noted when hovering starts, and the tuner is returned to it RETURN_DELAY_MS after the last
 * hover ends, so that moving along the display from signal to signal doesn't retune the tuner each time.  It is
 * returned only while it carries channels and all of them fit at that frequency (see
 * {@link Tuner#returnToCenterFrequency(long)}): a tuner with no channels is the user's to tune.
 */
public class HoverListenHome
{
    private static final Logger LOG = LoggerFactory.getLogger(HoverListenHome.class);
    public static final long RETURN_DELAY_MS = 10_000;

    private final long mReturnDelayMs;
    private Tuner mTuner;
    private long mFrequency;
    private ScheduledFuture<?> mReturn;

    public HoverListenHome()
    {
        this(RETURN_DELAY_MS);
    }

    /**
     * @param returnDelayMs after the last hover ends, for tests
     */
    HoverListenHome(long returnDelayMs)
    {
        mReturnDelayMs = returnDelayMs;
    }

    /**
     * A hover is about to start its channel.
     * @param tuner whose spectrum is displayed, or null
     */
    public synchronized void hoverStarted(Tuner tuner)
    {
        cancelReturn();

        //The display was switched to another tuner while the first was still away from its frequency
        if(mTuner != null && mTuner != tuner)
        {
            returnHome();
        }

        if(mTuner == null && tuner != null)
        {
            try
            {
                mFrequency = tuner.getTunerController().getFrequency();
                mTuner = tuner;
            }
            catch(Exception e)
            {
                //A tuner that can't say where it is tuned is left alone
            }
        }
    }

    /**
     * A hover ended, or its channel couldn't be started.
     */
    public synchronized void hoverStopped()
    {
        cancelReturn();

        if(mTuner != null)
        {
            mReturn = ThreadPool.SCHEDULED.schedule(this::returnHome, mReturnDelayMs, TimeUnit.MILLISECONDS);
        }
    }

    private void cancelReturn()
    {
        if(mReturn != null)
        {
            mReturn.cancel(false);
            mReturn = null;
        }
    }

    private synchronized void returnHome()
    {
        Tuner tuner = mTuner;
        long frequency = mFrequency;
        mTuner = null;
        mReturn = null;

        if(tuner == null)
        {
            return;
        }

        try
        {
            long moved = tuner.getTunerController().getFrequency();

            if(tuner.returnToCenterFrequency(frequency))
            {
                LOG.info("Hover listen: tuner [" + tuner.getPreferredName() + "] is back on its center frequency of " +
                    megahertz(frequency) + " MHz - hover listening had moved it to " + megahertz(moved) + " MHz");
            }
            else if(moved != frequency && tuner.getChannelSourceManager() != null &&
                tuner.getChannelSourceManager().getTunerChannelCount() > 0)
            {
                LOG.info("Hover listen: tuner [" + tuner.getPreferredName() + "] stays on " + megahertz(moved) +
                    " MHz - the channels it carries now don't all fit at " + megahertz(frequency) + " MHz, where it " +
                    "was before hover listening");
            }
        }
        catch(Exception e)
        {
            LOG.warn("Hover listen: couldn't return tuner [" + tuner.getPreferredName() + "] to its center " +
                "frequency - " + e.getMessage());
        }
    }

    private static String megahertz(long frequency)
    {
        return String.format("%.4f", frequency / 1E6);
    }
}
