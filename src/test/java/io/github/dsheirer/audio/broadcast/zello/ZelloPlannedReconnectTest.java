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

import io.github.dsheirer.alias.AliasModel;
import io.github.dsheirer.audio.broadcast.BroadcastFormat;
import io.github.dsheirer.audio.convert.InputAudioFormat;
import io.github.dsheirer.audio.convert.MP3Setting;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork: a connection is closed and opened again while its channel is quiet, ahead of Zello's 24-hour limit (Zello
 * support, 2026-12-29).
 */
public class ZelloPlannedReconnectTest
{
    private static final long HOUR = 3_600_000L;

    /**
     * Records what happens to the connection, in order
     */
    private static class RecordingWebSocket implements WebSocket
    {
        private final List<String> mEvents;

        RecordingWebSocket(List<String> events)
        {
            mEvents = events;
        }

        @Override
        public CompletableFuture<WebSocket> sendText(CharSequence data, boolean last)
        {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletableFuture<WebSocket> sendBinary(ByteBuffer data, boolean last)
        {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletableFuture<WebSocket> sendPing(ByteBuffer message)
        {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletableFuture<WebSocket> sendPong(ByteBuffer message)
        {
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletableFuture<WebSocket> sendClose(int statusCode, String reason)
        {
            mEvents.add("close " + statusCode);
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public void request(long n)
        {
        }

        @Override
        public String getSubprotocol()
        {
            return "";
        }

        @Override
        public boolean isOutputClosed()
        {
            return false;
        }

        @Override
        public boolean isInputClosed()
        {
            return false;
        }

        @Override
        public void abort()
        {
            mEvents.add("abort");
        }
    }

    /**
     * A Zello Work broadcaster that records the new connection of a planned reconnect and doesn't open one
     */
    private static class TestBroadcaster extends ZelloBroadcaster
    {
        private final List<String> mEvents;

        TestBroadcaster(ZelloConfiguration configuration, List<String> events)
        {
            super(configuration, InputAudioFormat.SR_8000, MP3Setting.getDefault(), new AliasModel());
            mEvents = events;
        }

        @Override
        protected void reconnectAfterPlannedClose()
        {
            mEvents.add("connect");
        }
    }

    @BeforeAll
    public static void initJavaFx() throws Exception
    {
        //The broadcaster reports its state on the JavaFX thread
        System.setProperty("glass.platform", "Headless");
        CompletableFuture<Void> started = new CompletableFuture<>();

        try
        {
            Platform.startup(() -> started.complete(null));
        }
        catch(IllegalStateException alreadyStarted)
        {
            started.complete(null);
        }

        started.get(10, TimeUnit.SECONDS);
    }

    private static TestBroadcaster broadcaster(List<String> events)
    {
        ZelloConfiguration config = new ZelloConfiguration(BroadcastFormat.MP3);
        config.setNetworkName("testnet");
        config.setChannel("test-channel");
        config.setUsername("user");
        config.setPassword("pass");
        return new TestBroadcaster(config, events);
    }

    @Test
    public void aYoungOrBusyConnectionIsLeftAlone()
    {
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        TestBroadcaster broadcaster = broadcaster(events);
        RecordingWebSocket webSocket = new RecordingWebSocket(events);
        broadcaster.setWebSocketForTesting(webSocket);
        broadcaster.setConnectionStateForTesting(true, true);

        //22 hours old: not yet
        broadcaster.setConnectionAgeForTesting(22 * HOUR, 23 * HOUR);
        broadcaster.setLastAudioAgeForTesting(HOUR);
        assertFalse(broadcaster.plannedReconnectIfDue());

        //Old enough, but a transmission ended 5 seconds ago
        broadcaster.setConnectionAgeForTesting(23 * HOUR + 60_000, 23 * HOUR);
        broadcaster.setLastAudioAgeForTesting(5_000);
        assertFalse(broadcaster.plannedReconnectIfDue());

        //Old enough and quiet, but a transmission is being sent
        broadcaster.setLastAudioAgeForTesting(HOUR);
        broadcaster.setStreamActiveForTesting(true);
        assertFalse(broadcaster.plannedReconnectIfDue());

        assertTrue(events.isEmpty(), events.toString());
        broadcaster.setStreamActiveForTesting(false);
        assertTrue(broadcaster.isRealTimeReady(), "the connection is untouched");
        assertEquals(webSocket, broadcaster.getWebSocket());
    }

    @Test
    public void anOldQuietConnectionIsClosedThenOpenedAgain() throws Exception
    {
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        TestBroadcaster broadcaster = broadcaster(events);
        RecordingWebSocket webSocket = new RecordingWebSocket(events);
        broadcaster.setWebSocketForTesting(webSocket);
        broadcaster.setConnectionStateForTesting(true, true);
        broadcaster.setConnectionAgeForTesting(23 * HOUR + 60_000, 23 * HOUR);
        broadcaster.setLastAudioAgeForTesting(45_000);

        assertTrue(broadcaster.plannedReconnectIfDue());
        //The old connection is closed at once, and the channel takes no transmission until the new one is up
        assertEquals(List.of("close 1000"), events);
        assertFalse(broadcaster.isRealTimeReady());
        assertNull(broadcaster.getWebSocket());
        //It isn't started twice
        assertFalse(broadcaster.plannedReconnectIfDue());

        //Zello's answer to our close is not a disconnect: nothing is reconnected or reported for it
        broadcaster.deliverCloseForTesting(webSocket, 1000);

        long deadline = System.currentTimeMillis() + ZelloProtocolUtil.PLANNED_RECONNECT_CLOSE_WAIT_MS + 3000;

        while(events.size() < 3 && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(50);
        }

        //The old connection is gone before the new logon
        assertEquals(List.of("close 1000", "abort", "connect"), events);
    }

    @Test
    public void aLateCloseOfTheOldConnectionDoesNotTouchTheNewOne() throws Exception
    {
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        TestBroadcaster broadcaster = broadcaster(events);
        RecordingWebSocket old = new RecordingWebSocket(events);
        broadcaster.setWebSocketForTesting(old);
        broadcaster.setConnectionStateForTesting(true, true);
        broadcaster.setConnectionAgeForTesting(23 * HOUR + 60_000, 23 * HOUR);
        broadcaster.setLastAudioAgeForTesting(45_000);
        assertTrue(broadcaster.plannedReconnectIfDue());

        //The new connection is up
        RecordingWebSocket current = new RecordingWebSocket(events);
        broadcaster.setWebSocketForTesting(current);
        broadcaster.setConnectionStateForTesting(true, true);
        assertTrue(broadcaster.isRealTimeReady());

        //The server's close of the old connection arrives now
        broadcaster.deliverCloseForTesting(old, 1000);
        assertTrue(broadcaster.isRealTimeReady(), "the new connection stays up");

        //A close of the current connection is still a disconnect
        broadcaster.deliverCloseForTesting(current, 1006);
        assertFalse(broadcaster.isRealTimeReady());
        broadcaster.stop();
    }
}
