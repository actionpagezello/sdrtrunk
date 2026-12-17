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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (1.1.0-ap-4): a start_stream that the server answers with "bad mid" is sent once more after a short delay
 * (Zello support, 2026-12-17), and the broadcaster's commands go out through its send queue.
 */
public class ZelloStartRetryTest
{
    /**
     * Records what the broadcaster sends
     */
    private static class RecordingWebSocket implements WebSocket
    {
        final List<String> mText = new ArrayList<>();
        int mBinary;

        synchronized List<String> commands()
        {
            List<String> commands = new ArrayList<>();

            for(String text: mText)
            {
                commands.add(text.contains("\"start_stream\"") ? "start_stream" :
                    text.contains("\"stop_stream\"") ? "stop_stream" : "other");
            }

            return commands;
        }

        @Override
        public synchronized CompletableFuture<WebSocket> sendText(CharSequence data, boolean last)
        {
            mText.add(data.toString());
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public synchronized CompletableFuture<WebSocket> sendBinary(ByteBuffer data, boolean last)
        {
            mBinary++;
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
        }
    }

    private ZelloBroadcaster mBroadcaster;
    private RecordingWebSocket mWebSocket;

    @BeforeAll
    public static void initJavaFx() throws Exception
    {
        //The broadcaster reports its state and error text on the JavaFX thread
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

    @BeforeEach
    public void setup()
    {
        ZelloConfiguration config = new ZelloConfiguration(BroadcastFormat.MP3);
        config.setNetworkName("testnet");
        config.setChannel("test-channel");
        config.setUsername("user");
        config.setPassword("pass");
        config.setRelaxationTimeMs(0);
        mBroadcaster = new ZelloBroadcaster(config, InputAudioFormat.SR_8000, MP3Setting.getDefault(), new AliasModel());
        mWebSocket = new RecordingWebSocket();
        mBroadcaster.setWebSocketForTesting(mWebSocket);
        mBroadcaster.setConnectionStateForTesting(true, true);
    }

    @AfterEach
    public void tearDown()
    {
        mBroadcaster.stopRealTimeStream();
    }

    private static void sleep(long ms) throws InterruptedException
    {
        Thread.sleep(ms);
    }

    /**
     * Test: "bad mid" on the start - the stream stays wanted, and one more start_stream is sent after the delay.
     */
    @Test
    void testBadMidOnStartIsRetriedOnce() throws Exception
    {
        mBroadcaster.startRealTimeStream(null);
        assertEquals(List.of("start_stream"), mWebSocket.commands());

        mBroadcaster.handleStartStreamFailureForTesting("bad mid", 1);
        assertTrue(mBroadcaster.isStreamActiveForTesting(), "Still waiting for a stream");
        assertEquals(List.of("start_stream"), mWebSocket.commands(), "Not resent before the delay");

        sleep(ZelloProtocolUtil.BAD_MID_START_RETRY_MS + 400);
        assertEquals(List.of("start_stream", "start_stream"), mWebSocket.commands(), "Resent once");
        assertTrue(mBroadcaster.isStreamActiveForTesting());
    }

    /**
     * Test: when the retry is answered with "bad mid" too, the start is given up as before - no third start_stream.
     */
    @Test
    void testSecondBadMidIsNotRetried() throws Exception
    {
        mBroadcaster.startRealTimeStream(null);
        mBroadcaster.handleStartStreamFailureForTesting("bad mid", 1);
        sleep(ZelloProtocolUtil.BAD_MID_START_RETRY_MS + 400);
        assertEquals(2, mWebSocket.commands().size());

        mBroadcaster.handleStartStreamFailureForTesting("bad mid", 2);
        assertFalse(mBroadcaster.isStreamActiveForTesting(), "Given up");

        sleep(ZelloProtocolUtil.BAD_MID_START_RETRY_MS + 400);
        assertEquals(List.of("start_stream", "start_stream"), mWebSocket.commands(), "No third start");
    }

    /**
     * Test: other start errors are not retried.  "channel busy" keeps its own handling.
     */
    @Test
    void testChannelBusyIsNotRetried() throws Exception
    {
        mBroadcaster.startRealTimeStream(null);
        mBroadcaster.handleStartStreamFailureForTesting("channel busy", 1);
        assertFalse(mBroadcaster.isStreamActiveForTesting());

        sleep(ZelloProtocolUtil.BAD_MID_START_RETRY_MS + 400);
        assertEquals(List.of("start_stream"), mWebSocket.commands());
    }

    /**
     * Test: the transmission ends while the retry is waiting - nothing more is sent, and it is not counted as a
     * ghost stream, since the server did answer.
     */
    @Test
    void testSegmentEndingBeforeTheRetryCancelsIt() throws Exception
    {
        mBroadcaster.startRealTimeStream(null);
        mBroadcaster.handleStartStreamFailureForTesting("bad mid", 1);
        mBroadcaster.stopRealTimeStream();

        sleep(ZelloProtocolUtil.BAD_MID_START_RETRY_MS + 400);
        assertEquals(List.of("start_stream"), mWebSocket.commands(), "No retry and no stop for a stream that never opened");
        assertFalse(mBroadcaster.isStreamActiveForTesting());
        assertEquals(0, mBroadcaster.getConsecutiveGhostStreamsForTesting(), "Not a ghost stream");
    }

    /**
     * Test: a channel can stream again straight after a retried start that ended.
     */
    @Test
    void testChannelIsReadyAgainAfterwards() throws Exception
    {
        mBroadcaster.startRealTimeStream(null);
        mBroadcaster.handleStartStreamFailureForTesting("bad mid", 1);
        mBroadcaster.stopRealTimeStream();
        sleep(200);
        assertTrue(mBroadcaster.isRealTimeReady());
    }
}
