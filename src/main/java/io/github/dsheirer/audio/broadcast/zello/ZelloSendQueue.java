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

import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.LongSupplier;

/**
 * AP-fork (1.1.0-ap-4): sends the messages of one Zello WebSocket one at a time, in the order they were given, and
 * reports every send that fails.
 *
 * Java's WebSocket refuses a text or binary send that begins while the previous one is still going out: the future it
 * returns fails with IllegalStateException "Send pending" and the message is never sent.  The broadcasters used to
 * call sendText() and sendBinary() directly and ignore that future, so a command issued while an audio packet was
 * still being written - the socket slow or stalled, or two threads sending at once - was dropped with nothing in the
 * log.  Zello support matched one such case against their servers (2026-12-17): the client logged stop_stream
 * seq 1550, the server never received it, the stream stayed open and the next transmission was refused with
 * "channel busy".  Their advice: make sure each send completes before the next begins, and log send failures.
 *
 * A send normally completes inside the call, so a message given to an idle queue goes out on the caller's thread
 * exactly as before.  Only when a send is still going out does the next message wait for it.
 *
 * Commands are never discarded.  An audio packet that has waited longer than MAX_AUDIO_AGE_MS is: after a stall the
 * backlog would otherwise go out in one burst, and Zello ends a stream that is sent audio faster than real time
 * ("audio data sent too fast" - see FLUSH_BURST_FRAMES in AbstractZelloBroadcaster for the measured limit).
 *
 * One queue belongs to one WebSocket.  A new connection gets a new queue, so nothing queued for a dead connection
 * (stream ids of a session that is gone) is ever sent on the next one.
 */
public class ZelloSendQueue
{
    /**
     * Longest that an audio packet may wait to be sent: 500 ms is 8 frames of 60 ms, the burst size the server is
     * known to accept.
     */
    public static final long MAX_AUDIO_AGE_MS = 500;

    /**
     * Sends one message and returns a future that completes when it has gone out
     */
    public interface Transport
    {
        CompletableFuture<?> send(Message message);
    }

    /**
     * Told about every message that was not sent
     */
    public interface Listener
    {
        /**
         * A send failed
         * @param description of the message, e.g. "stop_stream seq=1550".  Never the message content.
         * @param audio true for an audio packet
         * @param error that the send failed with
         */
        void sendFailed(String description, boolean audio, Throwable error);

        /**
         * Audio packets were discarded because they waited too long behind a send that was slow to complete
         * @param count of packets
         */
        void audioDiscarded(int count);
    }

    /**
     * A message to send
     * @param text of a command, or null for an audio packet
     * @param binary audio packet, or null for a command
     * @param description for the log.  Never the message content, which can carry a password.
     * @param queuedMs time it was given to the queue
     */
    public record Message(String text, ByteBuffer binary, String description, long queuedMs)
    {
        public boolean isAudio()
        {
            return binary != null;
        }
    }

    private final WebSocket mWebSocket;
    private final Transport mTransport;
    private final Listener mListener;
    private final LongSupplier mClock;
    private final Deque<Message> mQueue = new ArrayDeque<>();
    private boolean mSending;
    private boolean mClosed;

    /**
     * Constructs a queue for a WebSocket
     * @param webSocket to send on
     * @param listener for failed sends
     */
    public ZelloSendQueue(WebSocket webSocket, Listener listener)
    {
        this(webSocket, message -> message.isAudio() ? webSocket.sendBinary(message.binary(), true) :
            webSocket.sendText(message.text(), true), listener, System::currentTimeMillis);
    }

    /**
     * Constructs a queue with its own transport and clock, for tests
     */
    ZelloSendQueue(WebSocket webSocket, Transport transport, Listener listener, LongSupplier clock)
    {
        mWebSocket = webSocket;
        mTransport = transport;
        mListener = listener;
        mClock = clock;
    }

    /**
     * WebSocket that this queue sends on
     */
    public WebSocket getWebSocket()
    {
        return mWebSocket;
    }

    /**
     * Queues a command
     * @param text JSON of the command
     * @param description for the log, e.g. "stop_stream seq=1550"
     */
    public void sendText(String text, String description)
    {
        add(new Message(text, null, description, mClock.getAsLong()));
    }

    /**
     * Queues an audio packet
     * @param packet to send
     * @param description for the log, e.g. "audio stream_id=12345"
     */
    public void sendBinary(ByteBuffer packet, String description)
    {
        add(new Message(null, packet, description, mClock.getAsLong()));
    }

    /**
     * Number of messages waiting behind the one being sent
     */
    public synchronized int size()
    {
        return mQueue.size();
    }

    /**
     * Discards everything that is waiting.  Used when the connection is replaced.
     */
    public synchronized void close()
    {
        mClosed = true;
        mQueue.clear();
    }

    private void add(Message message)
    {
        synchronized(this)
        {
            if(mClosed)
            {
                return;
            }

            mQueue.addLast(message);
        }

        drain();
    }

    /**
     * Sends waiting messages until one is still going out or none are left.  Only one message is ever being sent: the
     * thread that takes a message is the only one sending until that message completes.
     */
    private void drain()
    {
        while(true)
        {
            Message next;
            int discarded = 0;

            synchronized(this)
            {
                if(mSending || mClosed)
                {
                    return;
                }

                long now = mClock.getAsLong();

                while((next = mQueue.pollFirst()) != null && next.isAudio() && now - next.queuedMs() > MAX_AUDIO_AGE_MS)
                {
                    discarded++;
                }

                if(next != null)
                {
                    mSending = true;
                }
            }

            if(discarded > 0)
            {
                notifyDiscarded(discarded);
            }

            if(next == null)
            {
                return;
            }

            CompletableFuture<?> future;

            try
            {
                future = mTransport.send(next);
            }
            catch(Throwable t)
            {
                future = CompletableFuture.failedFuture(t);
            }

            if(future == null)
            {
                future = CompletableFuture.completedFuture(null);
            }

            if(future.isDone())
            {
                //The usual case: it went out inside the call.  Carry on with the next one on this thread.
                completed(next, errorOf(future));
            }
            else
            {
                final Message sent = next;
                future.whenComplete((result, error) ->
                {
                    completed(sent, error);
                    drain();
                });
                return;
            }
        }
    }

    private void completed(Message message, Throwable error)
    {
        synchronized(this)
        {
            mSending = false;
        }

        if(error != null)
        {
            Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;

            try
            {
                mListener.sendFailed(message.description(), message.isAudio(), cause);
            }
            catch(Throwable t)
            {
                //A listener must not stop the queue
            }
        }
    }

    private void notifyDiscarded(int count)
    {
        try
        {
            mListener.audioDiscarded(count);
        }
        catch(Throwable t)
        {
            //A listener must not stop the queue
        }
    }

    private static Throwable errorOf(CompletableFuture<?> future)
    {
        if(!future.isCompletedExceptionally())
        {
            return null;
        }

        try
        {
            future.join();
            return null;
        }
        catch(Throwable t)
        {
            return t;
        }
    }
}
