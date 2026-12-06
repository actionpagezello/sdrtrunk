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
package io.github.dsheirer.module.decode.traffic;

/**
 * AP-fork (ap-38): the longest that the call on a traffic channel may last.  A call normally ends when the
 * transmission does.  The limit releases a traffic channel that stays open, for example on interference.
 */
public class CallLimit
{
    private long mMaximumMilliseconds;
    private long mStarted = System.currentTimeMillis();
    private boolean mReached;

    /**
     * Sets the limit.
     * @param milliseconds limit, or zero for none
     */
    public void setMaximumMilliseconds(long milliseconds)
    {
        mMaximumMilliseconds = milliseconds;
    }

    /**
     * The traffic channel started.
     */
    public void start()
    {
        mStarted = System.currentTimeMillis();
        mReached = false;
    }

    /**
     * Indicates if the limit was reached before this check.
     */
    public boolean isReached()
    {
        return mReached;
    }

    /**
     * Checks the limit while the call is in progress.
     * @return true once, when the call has lasted longer than the limit and should be ended
     */
    public boolean check()
    {
        if(mMaximumMilliseconds > 0 && !mReached && System.currentTimeMillis() - mStarted > mMaximumMilliseconds)
        {
            mReached = true;
            return true;
        }

        return false;
    }
}
