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

package io.github.dsheirer.audio.broadcast.zello;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ZelloProtocolUtilTest
{
    @Test
    public void mapBridgeErrorCodeKnownErrors()
    {
        assertEquals(3001, ZelloProtocolUtil.mapBridgeErrorCode("not connected"));
        assertEquals(3002, ZelloProtocolUtil.mapBridgeErrorCode("invalid credentials"));
        assertEquals(3002, ZelloProtocolUtil.mapBridgeErrorCode("not authorized"));
        assertEquals(3003, ZelloProtocolUtil.mapBridgeErrorCode("channel is not ready"));
        assertEquals(3006, ZelloProtocolUtil.mapBridgeErrorCode("failed to start stream"));
        assertEquals(3007, ZelloProtocolUtil.mapBridgeErrorCode("invalid stream id"));
        assertEquals(3007, ZelloProtocolUtil.mapBridgeErrorCode("failed to stop stream"));
        assertEquals(3009, ZelloProtocolUtil.mapBridgeErrorCode("kicked"));
    }

    @Test
    public void mapBridgeErrorCodeUnknown()
    {
        assertEquals(3008, ZelloProtocolUtil.mapBridgeErrorCode("something else"));
        assertEquals(3008, ZelloProtocolUtil.mapBridgeErrorCode(null));
    }

    @Test
    public void isTransientStreamError()
    {
        assertTrue(ZelloProtocolUtil.isTransientStreamError("channel busy"));
        assertTrue(ZelloProtocolUtil.isTransientStreamError("invalid stream id"));
        assertTrue(ZelloProtocolUtil.isTransientStreamError("failed to start sending message"));
        assertFalse(ZelloProtocolUtil.isTransientStreamError("invalid credentials"));
        assertFalse(ZelloProtocolUtil.isTransientStreamError(null));
    }

    @Test
    public void getStreamRetryBackoffMs()
    {
        assertEquals(750, ZelloProtocolUtil.getStreamRetryBackoffMs("channel busy"));
        assertEquals(0, ZelloProtocolUtil.getStreamRetryBackoffMs("failed to start stream"));
        assertEquals(0, ZelloProtocolUtil.getStreamRetryBackoffMs(null));
    }

    /**
     * AP-fork (1.1.0-ap-4): only the first reconnect after a working session is the quick one, and a channel gets one
     * in any minute.
     */
    @Test
    public void quickReconnectIsTheFirstAttemptOnceAMinute()
    {
        long now = 10_000_000;
        assertTrue(ZelloProtocolUtil.isQuickReconnect(0, now, 0), "First attempt, never used");
        assertFalse(ZelloProtocolUtil.isQuickReconnect(1, now, 0), "Second attempt");
        assertFalse(ZelloProtocolUtil.isQuickReconnect(0, now, now - 59_999), "Used less than a minute ago");
        assertTrue(ZelloProtocolUtil.isQuickReconnect(0, now, now - 60_000), "Used a minute ago");
    }

    /**
     * AP-fork (1.1.0-ap-4): the waits after the quick attempt are the ones the fork always used: 15, 30, 60, 120 s.
     */
    @Test
    public void reconnectBackoffAfterTheQuickAttempt()
    {
        assertEquals(15_000, ZelloProtocolUtil.getReconnectBaseMs(0), "First attempt when it can't be quick");
        assertEquals(15_000, ZelloProtocolUtil.getReconnectBaseMs(1));
        assertEquals(30_000, ZelloProtocolUtil.getReconnectBaseMs(2));
        assertEquals(60_000, ZelloProtocolUtil.getReconnectBaseMs(3));
        assertEquals(120_000, ZelloProtocolUtil.getReconnectBaseMs(4));
        assertEquals(120_000, ZelloProtocolUtil.getReconnectBaseMs(50));
    }

    /**
     * AP-fork (1.1.0-ap-4): "bad mid" is the only start_stream error that is retried.
     */
    @Test
    public void onlyBadMidIsARetryableStartError()
    {
        assertTrue(ZelloProtocolUtil.isRetryableStartError("bad mid"));
        assertFalse(ZelloProtocolUtil.isRetryableStartError("channel busy"));
        assertFalse(ZelloProtocolUtil.isRetryableStartError("failed to start stream"));
        assertFalse(ZelloProtocolUtil.isRetryableStartError(null));
    }
}
