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

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (1.1.0-ap-4): Zello sends go out one at a time and failures are reported.
 */
public class ZelloSendQueueTest
{
    /**
     * Behaves like Java's WebSocket: a send that begins while the previous one is still going out fails with
     * IllegalStateException "Send pending" and is never sent.
     */
    private static class PendingTransport implements ZelloSendQueue.Transport
    {
        final List<String> mSent = new ArrayList<>();
        final List<CompletableFuture<Object>> mFutures = new ArrayList<>();
        final AtomicBoolean mPending = new AtomicBoolean();
        boolean mCompleteAtOnce;

        @Override
        public CompletableFuture<?> send(ZelloSendQueue.Message message)
        {
            if(!mPending.compareAndSet(false, true))
            {
                return CompletableFuture.failedFuture(new IllegalStateException("Send pending"));
            }

            mSent.add(message.description());
            CompletableFuture<Object> future = new CompletableFuture<>();
            mFutures.add(future);

            if(mCompleteAtOnce)
            {
                mPending.set(false);
                future.complete(null);
            }

            return future;
        }

        void complete(int index)
        {
            mPending.set(false);
            mFutures.get(index).complete(null);
        }

        void fail(int index, Throwable error)
        {
            mPending.set(false);
            mFutures.get(index).completeExceptionally(error);
        }
    }

    private static class Failures implements ZelloSendQueue.Listener
    {
        final List<String> mFailed = new ArrayList<>();
        int mDiscarded;

        @Override
        public void sendFailed(String description, boolean audio, Throwable error)
        {
            mFailed.add(description + "|" + audio + "|" + error.getClass().getSimpleName() + ": " + error.getMessage());
        }

        @Override
        public void audioDiscarded(int count)
        {
            mDiscarded += count;
        }
    }

    private static ByteBuffer packet()
    {
        return ByteBuffer.allocate(16);
    }

    /**
     * Test: the fault that Zello support found.  Sent directly, a stop_stream that begins while an audio packet is
     * still going out is refused and never sent.
     */
    @Test
    void testDirectSendWhileAnotherIsGoingOutIsLost()
    {
        PendingTransport transport = new PendingTransport();
        transport.send(new ZelloSendQueue.Message(null, packet(), "audio stream_id=7", 0));
        CompletableFuture<?> stop = transport.send(new ZelloSendQueue.Message("{}", null, "stop_stream seq=1550", 0));

        assertTrue(stop.isCompletedExceptionally(), "The second send is refused");
        assertEquals(List.of("audio stream_id=7"), transport.mSent, "The stop_stream never went out");
    }

    /**
     * Test: through the queue the same stop_stream waits for the audio packet and is then sent, and nothing fails.
     */
    @Test
    void testCommandWaitsForTheSendBeforeIt()
    {
        PendingTransport transport = new PendingTransport();
        Failures failures = new Failures();
        ZelloSendQueue queue = new ZelloSendQueue(null, transport, failures, System::currentTimeMillis);

        queue.sendBinary(packet(), "audio stream_id=7");
        queue.sendText("{}", "stop_stream seq=1550");
        queue.sendText("{}", "start_stream seq=1551");

        assertEquals(List.of("audio stream_id=7"), transport.mSent, "Only the first is going out");
        assertEquals(2, queue.size());

        transport.complete(0);
        assertEquals(List.of("audio stream_id=7", "stop_stream seq=1550"), transport.mSent);

        transport.complete(1);
        assertEquals(List.of("audio stream_id=7", "stop_stream seq=1550", "start_stream seq=1551"), transport.mSent,
            "In the order given");
        transport.complete(2);

        assertTrue(failures.mFailed.isEmpty(), "Nothing was refused: " + failures.mFailed);
        assertEquals(0, queue.size());
    }

    /**
     * Test: a send that completes inside the call - the usual case - leaves the queue empty and each message goes
     * straight out, a long run of them included.
     */
    @Test
    void testSendsThatCompleteAtOnceGoStraightOut()
    {
        PendingTransport transport = new PendingTransport();
        transport.mCompleteAtOnce = true;
        Failures failures = new Failures();
        ZelloSendQueue queue = new ZelloSendQueue(null, transport, failures, System::currentTimeMillis);

        for(int x = 0; x < 5000; x++)
        {
            queue.sendBinary(packet(), "audio " + x);
            assertEquals(x + 1, transport.mSent.size());
        }

        assertEquals(0, queue.size());
        assertTrue(failures.mFailed.isEmpty());
    }

    /**
     * Test: a failed send is reported with its description and the reason, and the messages behind it are still sent.
     */
    @Test
    void testFailedSendIsReportedAndTheQueueCarriesOn()
    {
        PendingTransport transport = new PendingTransport();
        Failures failures = new Failures();
        ZelloSendQueue queue = new ZelloSendQueue(null, transport, failures, System::currentTimeMillis);

        queue.sendText("{}", "stop_stream seq=1550 stream_id=7");
        queue.sendText("{}", "start_stream seq=1551");
        transport.fail(0, new java.io.IOException("Output closed"));

        assertEquals(List.of("stop_stream seq=1550 stream_id=7|false|IOException: Output closed"), failures.mFailed);
        assertEquals(List.of("stop_stream seq=1550 stream_id=7", "start_stream seq=1551"), transport.mSent);
    }

    /**
     * Test: a transport that throws is reported the same way as one whose future fails.
     */
    @Test
    void testTransportThatThrowsIsReported()
    {
        Failures failures = new Failures();
        ZelloSendQueue queue = new ZelloSendQueue(null, message ->
        {
            throw new IllegalStateException("closed");
        }, failures, System::currentTimeMillis);

        queue.sendBinary(packet(), "audio stream_id=7");
        queue.sendText("{}", "keepalive seq=3");

        assertEquals(List.of("audio stream_id=7|true|IllegalStateException: closed",
            "keepalive seq=3|false|IllegalStateException: closed"), failures.mFailed);
    }

    /**
     * Test: after a stall, audio that waited more than half a second is discarded so the backlog is not sent in one
     * burst, but the commands - the stop_stream above all - are still sent, and in order.
     */
    @Test
    void testStaleAudioIsDiscardedButCommandsAreNot()
    {
        PendingTransport transport = new PendingTransport();
        Failures failures = new Failures();
        AtomicLong clock = new AtomicLong(1_000_000);
        ZelloSendQueue queue = new ZelloSendQueue(null, transport, failures, clock::get);

        queue.sendBinary(packet(), "audio 0");

        //The socket stalls for 18 seconds (Zello support's case G) while a call's audio and its stop arrive
        for(int x = 1; x <= 20; x++)
        {
            clock.addAndGet(60);
            queue.sendBinary(packet(), "audio " + x);
        }

        queue.sendText("{}", "stop_stream seq=3292");
        clock.addAndGet(18_000);
        queue.sendText("{}", "start_stream seq=3293");
        queue.sendBinary(packet(), "audio new");

        transport.mCompleteAtOnce = true;
        transport.complete(0);

        assertEquals(List.of("audio 0", "stop_stream seq=3292", "start_stream seq=3293", "audio new"), transport.mSent);
        assertEquals(20, failures.mDiscarded);
        assertTrue(failures.mFailed.isEmpty());
    }

    /**
     * Test: audio that waited less than half a second is sent.
     */
    @Test
    void testRecentAudioIsKept()
    {
        PendingTransport transport = new PendingTransport();
        Failures failures = new Failures();
        AtomicLong clock = new AtomicLong(1_000_000);
        ZelloSendQueue queue = new ZelloSendQueue(null, transport, failures, clock::get);

        queue.sendBinary(packet(), "audio 0");
        queue.sendBinary(packet(), "audio 1");
        clock.addAndGet(ZelloSendQueue.MAX_AUDIO_AGE_MS);
        transport.mCompleteAtOnce = true;
        transport.complete(0);

        assertEquals(List.of("audio 0", "audio 1"), transport.mSent);
        assertEquals(0, failures.mDiscarded);
    }

    /**
     * Test: a closed queue - its connection was replaced - sends nothing more, so a command for the old session
     * can't reach the new one.
     */
    @Test
    void testClosedQueueSendsNothing()
    {
        PendingTransport transport = new PendingTransport();
        Failures failures = new Failures();
        ZelloSendQueue queue = new ZelloSendQueue(null, transport, failures, System::currentTimeMillis);

        queue.sendText("{}", "start_stream seq=1");
        queue.sendText("{}", "stop_stream seq=2");
        queue.close();
        transport.complete(0);
        queue.sendText("{}", "stop_stream seq=3");

        assertEquals(List.of("start_stream seq=1"), transport.mSent);
        assertEquals(0, queue.size());
        assertFalse(transport.mPending.get());
    }

    /**
     * Test: many threads sending at once - the encoder, the keepalive and a stop - never overlap a send, and every
     * message goes out exactly once.
     */
    @Test
    void testThreadsSendingAtOnceNeverOverlap() throws Exception
    {
        AtomicBoolean pending = new AtomicBoolean();
        AtomicBoolean overlapped = new AtomicBoolean();
        java.util.concurrent.atomic.AtomicInteger sent = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.ExecutorService completer = java.util.concurrent.Executors.newSingleThreadExecutor();
        Failures failures = new Failures();

        ZelloSendQueue queue = new ZelloSendQueue(null, message ->
        {
            if(!pending.compareAndSet(false, true))
            {
                overlapped.set(true);
                return CompletableFuture.failedFuture(new IllegalStateException("Send pending"));
            }

            int count = sent.incrementAndGet();

            //Every third send completes later, on another thread
            if(count % 3 == 0)
            {
                CompletableFuture<Object> future = new CompletableFuture<>();
                completer.execute(() ->
                {
                    pending.set(false);
                    future.complete(null);
                });
                return future;
            }

            pending.set(false);
            return CompletableFuture.completedFuture(null);
        }, failures, System::currentTimeMillis);

        Thread[] threads = new Thread[8];

        for(int t = 0; t < threads.length; t++)
        {
            threads[t] = new Thread(() ->
            {
                for(int x = 0; x < 2000; x++)
                {
                    queue.sendText("{}", "command");
                }
            });
            threads[t].start();
        }

        for(Thread thread: threads)
        {
            thread.join();
        }

        long deadline = System.currentTimeMillis() + 5000;

        while(sent.get() < 16_000 && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(5);
        }

        completer.shutdown();
        assertFalse(overlapped.get(), "No send began while another was going out");
        assertEquals(16_000, sent.get());
        assertTrue(failures.mFailed.isEmpty());
    }
}
