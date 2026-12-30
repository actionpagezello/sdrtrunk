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

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.dsheirer.audio.broadcast.AbstractAudioBroadcaster;
import io.github.dsheirer.audio.broadcast.AudioRecording;
import io.github.dsheirer.audio.broadcast.BroadcastConfiguration;
import io.github.dsheirer.audio.broadcast.BroadcastEvent;
import io.github.dsheirer.audio.broadcast.BroadcastState;
import io.github.dsheirer.audio.broadcast.activity.StreamStatus;
import io.github.dsheirer.audio.broadcast.IRealTimeAudioBroadcaster;
import io.github.dsheirer.identifier.IdentifierCollection;
import io.github.dsheirer.util.ThreadPool;
import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusSignal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared Zello real-time broadcaster base for Work and Consumer implementations.
 */
public abstract class AbstractZelloBroadcaster<T extends BroadcastConfiguration> extends AbstractAudioBroadcaster<T>
    implements IRealTimeAudioBroadcaster
{
    private static final long RECONNECT_JITTER_MS = 5000;
    private static final long KICKED_BACKOFF_MS = 60000;
    private static final int MAX_KICKED_RETRIES = 5;
    private static final long WATCHDOG_INTERVAL_MS = 60000; // 1-minute watchdog check

    private static final long KEEPALIVE_INTERVAL_MS = 30000;
    private static final int KEEPALIVE_MISSED_ACK_THRESHOLD = 3;

    private static final int MAX_GHOST_STREAMS_BEFORE_RECONNECT = 3;
    private static final int MAX_CONSECUTIVE_3008_BEFORE_RECONNECT = 3;
    /**
     * AP-fork: safety net only, since ap-15.9.8. The seq-keyed ack for our own stop_stream is what
     * normally releases a pending stop - see {@link #handleStopStreamAck(String)}. This fires only when
     * that ack is lost, so it must stay comfortably longer than a round trip plus ENCODER_DRAIN_MS.
     */
    private static final long PENDING_STOP_TIMEOUT_MS = 500;

    /**
     * Prefix of the command string tracked against a stop_stream seq. The tracked value carries the
     * stream id as well, so this is a prefix test rather than an equality test.
     */
    private static final String STOP_STREAM_COMMAND = "stop_stream";

    /**
     * AP-fork: how long to wait for an answer to start_stream before resending it once.
     *
     * <p>Measured from the 2026-10-04 logs (ap-15.9.9, three machines, 20,592 streams). Normal
     * start_stream latency, taken from "stream started" to the "stream_id=" flush line:
     *
     * <pre>
     *   Work broadcaster     median 43-51 ms   p99  77-89 ms   max 330-1390 ms
     *   Consumer broadcaster median 43-55 ms   p99 523-662 ms  max 523-922 ms
     * </pre>
     *
     * <p>ap-15.9.9 used 750 ms, described in its own notes as "a large multiple of a plausible round
     * trip". It is not: it sits INSIDE the normal tail. All seven retries that fired that day were on
     * healthy-but-slow starts, each opening a second stream that the duplicate and orphan guards then
     * had to close. No audio was lost, but nothing was recovered either.
     *
     * <p>3000 ms is above every healthy start observed (max 1390 ms) and below every genuinely silent
     * one (the six ghost cases ran 1.7 s to 5.0 s), so it separates the two populations. Most segments
     * end before it elapses, and the retry checks mStreamActive, so it self-limits to long transmissions
     * that are genuinely stuck.
     */
    private static final long START_STREAM_RETRY_MS = 3000;
    /**
     * AP-fork: a stream that has been open this long with no audio arriving is orphaned - every real
     * call delivers buffers continuously, and the relaxation hold-over (default 700 ms) is far shorter.
     * Checked by the watchdog, so detection latency is this plus up to WATCHDOG_INTERVAL_MS.
     */
    private static final long STALE_STREAM_TIMEOUT_MS = 15000;
    private static final long CONNECTION_TIMEOUT_MS = 45000;
    private static final long ENCODER_DRAIN_MS = 15;

    /**
     * Cap on Opus frames buffered while waiting for the server to return a stream_id.
     * 30 frames = ~1.8s at 60ms/frame — large enough that the CTCSS confirmation flush
     * (~250-500ms of audio arriving faster than real time) plus normal server latency
     * never evicts the start of a call.
     */
    private static final int MAX_PENDING_OPUS_FRAMES = 30;

    /**
     * Number of pending frames sent immediately when the stream_id arrives. Log analysis
     * (ap-15.6 soak, 2026-07-30..08-01) showed the server killed streams with
     * "audio data sent too fast" only after unpaced bursts of 13+ frames; bursts of 12 or
     * fewer were accepted tens of thousands of times without a single kill. 8 covers the
     * common CTCSS-confirmation backlog (3-9 frames) instantly with a wide safety margin.
     */
    private static final int FLUSH_BURST_FRAMES = 8;

    /**
     * Interval for draining the remaining pending frames, slightly faster than the 60ms
     * real-time frame rate so the backlog catches up gradually without triggering the
     * server's "audio data sent too fast" [3008] stream kill.
     */
    private static final long FLUSH_FRAME_INTERVAL_MS = 55;

    /**
     * AP-fork (1.1.0-ap-4): least time between log lines for audio packets that failed to send
     */
    private static final long AUDIO_SEND_FAILURE_LOG_MS = 5000;

    protected final Logger mLog = LoggerFactory.getLogger(getClass());

    private final HttpClient mHttpClient;
    private final Gson mGson = new Gson();

    private WebSocket mWebSocket;

    //AP-fork (1.1.0-ap-4): every send goes through the queue of the current WebSocket - see ZelloSendQueue.
    private final Object mSendQueueLock = new Object();
    private ZelloSendQueue mSendQueue;
    private final AtomicInteger mAudioSendFailures = new AtomicInteger(0);
    private volatile long mAudioSendFailureLoggedMs = 0;
    private final ZelloSendQueue.Listener mSendListener = new ZelloSendQueue.Listener()
    {
        @Override
        public void sendFailed(String description, boolean audio, Throwable error)
        {
            handleSendFailure(description, audio, error);
        }

        @Override
        public void audioDiscarded(int count)
        {
            mLog.warn("{}Zello connection was slow to send - {} audio packets waited more than {} ms and were " +
                "not sent", ch(), count, ZelloSendQueue.MAX_AUDIO_AGE_MS);
            incident("audio_discarded", "packets=" + count + " max_wait_ms=" + ZelloSendQueue.MAX_AUDIO_AGE_MS + " " +
                connectionContext());
        }
    };
    private final AtomicBoolean mConnected = new AtomicBoolean(false);
    private final AtomicBoolean mChannelOnline = new AtomicBoolean(false);
    private final AtomicBoolean mKicked = new AtomicBoolean(false);
    private final AtomicBoolean mReconnecting = new AtomicBoolean(false);
    private final AtomicBoolean mStopped = new AtomicBoolean(false);

    /**
     * AP-fork (ap-15.11.2): set by dispose(), never cleared.  BroadcastModel schedules a broadcaster's start() for
     * staggered startup; when the broadcaster is replaced before that start runs (a reconnect from the streaming
     * window), the old instance is disposed - its HttpClient closed - and the scheduled start() then ran anyway.  It
     * cleared mStopped and retried on the closed client every 2 minutes for the rest of the session ("WebSocket
     * connection failed: closed"; Daly 2026-11-03, Lawrence MA Fire and Londonderry NH Fire/Police, 155 times each).
     */
    private final AtomicBoolean mDisposed = new AtomicBoolean(false);

    //AP-fork (ap-15.11.3): connection bookkeeping for ZelloIncidentLog lines - see incident().
    private volatile long mConnectedSinceMs = -1;
    private volatile long mDisconnectedAtMs = -1;
    private volatile String mLastCommand = null;
    private volatile int mLastCommandSeq = -1;
    private volatile long mLastCommandTimeMs = -1;
    private final AtomicInteger mSequence = new AtomicInteger(1);
    private final AtomicInteger mKickedCount = new AtomicInteger(0);
    private final AtomicInteger mReconnectAttempts = new AtomicInteger(0);
    //AP-fork (1.1.0-ap-4): time of this channel's last quick reconnect - see ZelloProtocolUtil.isQuickReconnect()
    private volatile long mLastQuickReconnectMs = 0;
    //AP-fork (1.1.0-ap-4): when the pending reconnect is due - see scheduleReconnect()
    private volatile long mReconnectDueMs = 0;
    private ScheduledFuture<?> mReconnectFuture;
    //AP-fork: the planned reconnect ahead of Zello's 24-hour limit - see ZelloProtocolUtil.PLANNED_RECONNECT_AGE_MS
    private ScheduledFuture<?> mPlannedReconnectFuture;
    private volatile long mPlannedReconnectAgeMs = Long.MAX_VALUE;
    //The connection that a planned reconnect closed.  Its close is expected and is not a disconnect.
    private volatile WebSocket mRetiredWebSocket;
    private ScheduledFuture<?> mKeepaliveFuture;
    private ScheduledFuture<?> mConnectionTimeoutFuture;
    private ScheduledFuture<?> mWatchdogFuture;
    private volatile boolean mKeepaliveAwaitingAck = false;
    private volatile int mKeepaliveMissedAcks = 0;

    private final AtomicInteger mSessionEpoch = new AtomicInteger(0);
    private final ConcurrentHashMap<Integer, String> mPendingCommands = new ConcurrentHashMap<>();

    private final AtomicBoolean mStreamActive = new AtomicBoolean(false);
    private final AtomicLong mCurrentStreamId = new AtomicLong(-1);
    private volatile long mLastStreamStopTime = 0;
    private volatile long mStreamGuardUntilTime = 0;
    private volatile long mPauseUntilTime = 0;
    private volatile int mStreamSessionEpoch = -1;
    private final LinkedTransferQueue<float[]> mAudioQueue = new LinkedTransferQueue<>();
    private ScheduledFuture<?> mEncoderFuture;
    private ScheduledFuture<?> mRelaxationFuture;
    private ScheduledFuture<?> mStreamGuardFuture;
    private ScheduledFuture<?> mPauseFuture;
    private volatile long mLastAudioReceivedTime = 0;
    private volatile long mStreamStartTime = 0;
    private volatile int mConsecutiveGhostStreams = 0;
    private volatile boolean mPendingStreamStart = false;
    private final ConcurrentLinkedQueue<byte[]> mPendingOpusFrames = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean mFlushDrainActive = new AtomicBoolean(false);
    private ScheduledFuture<?> mFlushDrainFuture;
    private final AtomicLong mPendingStopStreamId = new AtomicLong(-1);

    //AP-fork: one-shot retry of an unanswered start_stream - see scheduleStartStreamRetry()
    private ScheduledFuture<?> mStartStreamRetryFuture;
    private volatile boolean mStartStreamRetried = false;
    //AP-fork (1.1.0-ap-4): one-shot retry of a start_stream answered with "bad mid" - see handleStartStreamFailure()
    private volatile boolean mStartFailureRetried = false;
    private volatile boolean mStartFailureRetryPending = false;
    private volatile long mLastKnownStreamId = -1;
    private volatile int mConsecutive3008Errors = 0;
    private ScheduledFuture<?> mPendingStopTimeoutFuture;

    private OpusEncoder mOpusEncoder;
    private short[] mResampleBuffer = new short[ZelloProtocolUtil.ZELLO_FRAME_SIZE_SAMPLES];
    private int mResampleBufferPos = 0;
    private byte[] mOpusOutputBuffer = new byte[1275];
    private short mPreviousSample = 0;

    // ========================================================================
    // Shared WebSocket Pool support
    // ========================================================================
    private volatile boolean mPooledMode = false;
    private volatile ZelloSharedConnection mPooledConnection;

    protected AbstractZelloBroadcaster(T configuration)
    {
        super(configuration);
        mHttpClient = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(15))
            .build();
    }

    /**
     * Returns true if this broadcaster is operating in pooled mode (sharing a WebSocket).
     */
    protected boolean isPooled()
    {
        return mPooledMode && mPooledConnection != null;
    }

    protected ZelloChannelConfiguration zelloConfig()
    {
        return (ZelloChannelConfiguration)getBroadcastConfiguration();
    }

    protected String ch()
    {
        ZelloChannelConfiguration config = zelloConfig();
        return config != null && config.getChannel() != null ? "[" + config.getChannel() + "] " : "";
    }

    /**
     * AP-fork (ap-15.11.3): network label for incident lines - "Zello Work (network)" or "Zello Friends & Family", in
     * the terms Zello support uses.
     */
    private String incidentNetwork()
    {
        String label = connectTargetLabel();
        ZelloChannelConfiguration config = zelloConfig();
        String network = config != null ? config.getNetworkName() : null;

        if(network != null && !network.isEmpty())
        {
            return label + " (" + network + ")";
        }

        return label;
    }

    /**
     * AP-fork (ap-15.11.3): logs a ZELLO INCIDENT line for this channel.
     */
    protected void incident(String event, String details)
    {
        try
        {
            ZelloChannelConfiguration config = zelloConfig();
            ZelloIncidentLog.log(event, incidentNetwork(), config != null ? config.getUsername() : null,
                    config != null ? config.getChannel() : null, details);
        }
        catch(Exception e)
        {
            mLog.debug("{}Couldn't log Zello incident [{}]", ch(), event, e);
        }
    }

    /**
     * AP-fork (ap-15.11.3): connection age and the last command sent, for disconnect and error incident lines.
     */
    private String connectionContext()
    {
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        sb.append("connected_for=").append(ZelloIncidentLog.duration(mConnectedSinceMs > 0 ? now - mConnectedSinceMs : -1));

        if(mLastCommand != null)
        {
            sb.append(" last_command=").append(mLastCommand).append(" last_seq=").append(mLastCommandSeq)
              .append(" last_command_age=").append(ZelloIncidentLog.duration(now - mLastCommandTimeMs));
        }

        return sb.toString();
    }

    /**
     * AP-fork (ap-15.11.3): records a command sent on this broadcaster's own connection.
     */
    private void noteCommand(String command, int seq)
    {
        mLastCommand = command;
        mLastCommandSeq = seq;
        mLastCommandTimeMs = System.currentTimeMillis();
    }

    /**
     * AP-fork (ap-15.11.3): the session is up.  Logs a reconnected incident when this follows a disconnect.
     */
    private void markConnected()
    {
        long now = System.currentTimeMillis();

        if(mDisconnectedAtMs > 0)
        {
            incident("reconnected", "downtime=" + ZelloIncidentLog.duration(now - mDisconnectedAtMs) +
                    " reconnect_attempts=" + mReconnectAttempts.get());
        }

        mConnectedSinceMs = now;
        mDisconnectedAtMs = -1;
        mPlannedReconnectAgeMs = ZelloProtocolUtil.PLANNED_RECONNECT_AGE_MS +
            ThreadLocalRandom.current().nextLong(ZelloProtocolUtil.PLANNED_RECONNECT_SPREAD_MS);
    }

    /**
     * AP-fork (ap-15.11.3): the session is down.  Keeps the first disconnect time across failed reconnects.
     */
    private void markDisconnected()
    {
        if(mDisconnectedAtMs <= 0)
        {
            mDisconnectedAtMs = System.currentTimeMillis();
        }

        mConnectedSinceMs = -1;
    }

    /**
     * Sets error detail for connection, auth, or channel-offline problems. These change or reflect session health.
     */
    protected void setConnectionErrorDetail(String detail)
    {
        setLastErrorDetail(detail);
    }

    /**
     * Updates error detail for stream-level API responses. Clears the error column while CONNECTED so status and
     * error text do not contradict each other (e.g. channel busy during an otherwise healthy session).
     */
    protected void updateStreamErrorDetail(String detail)
    {
        if(getBroadcastState() == BroadcastState.CONNECTED)
        {
            setLastErrorDetail(null);
        }
        else if(detail != null)
        {
            setLastErrorDetail(detail);
        }
    }

    protected abstract String connectTargetLabel();

    protected abstract void onBeforeConnect();

    protected abstract void populateLogon(JsonObject logon);

    protected abstract void sendKeepalive() throws Exception;

    protected abstract boolean isKeepaliveAckCommand(String command);

    protected abstract void onInboundPing(WebSocket ws, ByteBuffer msg);

    protected abstract CompletionStage<?> onInboundPong(WebSocket ws, ByteBuffer msg);

    protected abstract boolean handleLogonExtras(JsonObject json);

    protected abstract boolean tryHandleAuthError(String errorMsg, int bridgeCode);

    protected WebSocket getWebSocket()
    {
        return mWebSocket;
    }

    protected Gson getGson()
    {
        return mGson;
    }

    protected int nextSequence()
    {
        return mSequence.getAndIncrement();
    }

    protected void trackPendingCommand(int seq, String command)
    {
        mPendingCommands.put(seq, command);
    }

    /**
     * AP-fork (1.1.0-ap-4): the send queue of a WebSocket.  A new connection gets a new queue, and whatever was still
     * waiting for the old connection is discarded.
     */
    private ZelloSendQueue sendQueue(WebSocket webSocket)
    {
        synchronized(mSendQueueLock)
        {
            ZelloSendQueue queue = mSendQueue;

            if(queue == null || queue.getWebSocket() != webSocket)
            {
                if(queue != null)
                {
                    queue.close();
                }

                queue = new ZelloSendQueue(webSocket, mSendListener);
                mSendQueue = queue;
            }

            return queue;
        }
    }

    /**
     * AP-fork (1.1.0-ap-4): sends a command on this broadcaster's own connection, after any send that is still going
     * out, and logs it when it fails.
     * @param text JSON of the command
     * @param description for the log, e.g. "stop_stream seq=1550".  Never the command text: a logon carries the
     * password.
     */
    protected void sendCommandText(String text, String description)
    {
        WebSocket webSocket = mWebSocket;

        if(webSocket != null)
        {
            sendQueue(webSocket).sendText(text, description);
        }
    }

    /**
     * AP-fork (1.1.0-ap-4): a message was not sent.  A command is logged every time.  Audio packets fail in runs when
     * a connection dies, so they are counted and logged at most every AUDIO_SEND_FAILURE_LOG_MS.
     */
    private void handleSendFailure(String description, boolean audio, Throwable error)
    {
        String reason = error.getClass().getSimpleName() + (error.getMessage() != null ? ": " + error.getMessage() : "");

        if(!audio)
        {
            mLog.warn("{}Zello send failed - {} was not sent: {}", ch(), description, reason);
            incident("send_failed", "what=" + ZelloIncidentLog.q(description) + " error=" + ZelloIncidentLog.q(reason) +
                " " + connectionContext());
            return;
        }

        int failures = mAudioSendFailures.incrementAndGet();
        long now = System.currentTimeMillis();

        if(now - mAudioSendFailureLoggedMs >= AUDIO_SEND_FAILURE_LOG_MS)
        {
            mAudioSendFailureLoggedMs = now;
            mAudioSendFailures.addAndGet(-failures);
            mLog.warn("{}Zello send failed - {} audio packets were not sent (last: {}): {}", ch(), failures,
                description, reason);
            incident("send_failed", "what=audio packets=" + failures + " last=" + ZelloIncidentLog.q(description) +
                " error=" + ZelloIncidentLog.q(reason) + " " + connectionContext());
        }
    }

    @Override
    public void start()
    {
        if(mDisposed.get())
        {
            mLog.info("{}Start skipped - this broadcaster was replaced and disposed before its scheduled start", ch());
            return;
        }

        mStopped.set(false);
        startWatchdog();
        setBroadcastState(BroadcastState.CONNECTING);

        try
        {
            initOpusEncoder();

            if(zelloConfig().isUseSharedPool())
            {
                startPooled();
            }
            else
            {
                connectWebSocket();
            }
        }
        catch(Exception e)
        {
            mLog.error("{}Error starting {} broadcaster", ch(), connectTargetLabel(), e);
            setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
            if(!mPooledMode)
            {
                scheduleReconnect();
            }
        }
    }

    /**
     * Starts this broadcaster in pooled mode — acquires a shared WebSocket from the pool.
     */
    private void startPooled()
    {
        ZelloChannelConfiguration config = zelloConfig();
        String wsUrl = config.getWebSocketUrl();
        String networkName = config.getNetworkName();
        String username = config.getUsername();
        String password = getBroadcastConfiguration().getPassword();
        String channel = config.getChannel();

        if(wsUrl == null || channel == null)
        {
            mLog.error("{}Cannot start pooled — missing WebSocket URL or channel", ch());
            setBroadcastState(BroadcastState.CONFIGURATION_ERROR);
            return;
        }

        mPooledMode = true;
        mPooledConnection = ZelloConnectionPool.getInstance()
            .acquire(wsUrl, networkName, username, password, channel, this);
        mLog.info("{}Started in pooled mode", ch());
    }

    @Override
    public void stop()
    {
        mStopped.set(true);

        stopKeepalive();

        if(mRelaxationFuture != null)
        {
            mRelaxationFuture.cancel(false);
            mRelaxationFuture = null;
        }

        if(mStreamGuardFuture != null)
        {
            mStreamGuardFuture.cancel(false);
            mStreamGuardFuture = null;
        }

        if(mPauseFuture != null)
        {
            mPauseFuture.cancel(false);
            mPauseFuture = null;
        }

        if(mReconnectFuture != null)
        {
            mReconnectFuture.cancel(true);
            mReconnectFuture = null;
        }

        cancelPlannedReconnectCheck();
        stopWatchdog();

        if(mStreamActive.get())
        {
            doStopRealTimeStream();
        }

        if(mEncoderFuture != null)
        {
            mEncoderFuture.cancel(false);
            mEncoderFuture = null;
        }

        mPauseUntilTime = 0;
        mStreamGuardUntilTime = 0;
        mPendingStopStreamId.set(-1);
        cancelPendingStopTimeout();
        mConsecutive3008Errors = 0;
        mKicked.set(false);
        mKickedCount.set(0);
        mReconnecting.set(false);

        if(mPooledMode && mPooledConnection != null)
        {
            ZelloChannelConfiguration config = zelloConfig();
            ZelloConnectionPool.getInstance().release(
                config.getWebSocketUrl(), config.getUsername(), config.getChannel());
            mPooledConnection = null;
            mPooledMode = false;
        }
        else
        {
            disconnectWebSocket();
        }

        setBroadcastState(BroadcastState.DISCONNECTED);
    }

    @Override
    public void dispose()
    {
        mDisposed.set(true);
        stop();

        //Release the HttpClient's selector and worker threads.  BroadcastModel destroys and recreates broadcasters on
        //reconnect, and each broadcaster builds its own client, so without this the threads accumulate across the life
        //of the application.
        try
        {
            mHttpClient.close();
        }
        catch(Throwable t)
        {
            mLog.debug("{}Error closing Zello HTTP client during dispose - ignoring", ch(), t);
        }
    }

    @Override
    public int getAudioQueueSize()
    {
        return mAudioQueue.size();
    }

    @Override
    public void receive(AudioRecording audioRecording)
    {
        if(audioRecording != null)
        {
            //Zello streams audio live, so the completed recording is not used
            audioRecording.setStatus(this, StreamStatus.SENT, "Streamed live");
        }
    }

    @Override
    public boolean isRealTimeReady()
    {
        long now = System.currentTimeMillis();
        boolean guardPending = mStreamGuardFuture != null && !mStreamGuardFuture.isDone();
        boolean pausePending = mPauseUntilTime > now;

        boolean connected;
        boolean channelOnline;
        if(mPooledMode)
        {
            connected = mPooledConnection != null && mPooledConnection.isConnected();
            channelOnline = mChannelOnline.get();
        }
        else
        {
            connected = mConnected.get();
            channelOnline = mChannelOnline.get();
        }

        return connected
            && channelOnline
            && !mStreamActive.get()
            && !guardPending
            && mStreamGuardUntilTime <= now
            && !pausePending
            && mPendingStopStreamId.get() <= 0;
    }

    @Override
    public synchronized void startRealTimeStream(IdentifierCollection identifiers)
    {
        boolean connected = mPooledMode
            ? (mPooledConnection != null && mPooledConnection.isConnected())
            : mConnected.get();

        if(!connected || !mChannelOnline.get())
        {
            mLog.warn("{}Cannot start Zello stream - not connected", ch());
            return;
        }

        if(mRelaxationFuture != null)
        {
            mRelaxationFuture.cancel(false);
            mRelaxationFuture = null;

            if(mStreamActive.get())
            {
                mLog.debug("{}Relaxation hold-over: continuing existing stream", ch());
                return;
            }
        }

        if(mStreamActive.get())
        {
            mPendingStreamStart = true;
            doStopRealTimeStream();
            return;
        }

        scheduleStreamStart();
    }

    private synchronized void scheduleStreamStart()
    {
        if(mStreamGuardFuture != null)
        {
            mStreamGuardFuture.cancel(false);
            mStreamGuardFuture = null;
        }

        long now = System.currentTimeMillis();
        long guardRemaining = Math.max(0, mStreamGuardUntilTime - now);
        long pauseRemaining = Math.max(0, mPauseUntilTime - now);
        long waitMs = Math.max(guardRemaining, pauseRemaining);

        if(waitMs > 0)
        {
            mStreamGuardFuture = ThreadPool.SCHEDULED.schedule(() ->
            {
                synchronized(AbstractZelloBroadcaster.this)
                {
                    beginStreamInternal();
                    mStreamGuardFuture = null;
                }
            }, waitMs, TimeUnit.MILLISECONDS);
        }
        else
        {
            beginStreamInternal();
        }
    }

    private synchronized void beginStreamInternal()
    {
        boolean connected = mPooledMode
            ? (mPooledConnection != null && mPooledConnection.isConnected())
            : mConnected.get();

        if(!connected || !mChannelOnline.get())
        {
            return;
        }

        long now = System.currentTimeMillis();
        if(mStreamGuardUntilTime > now || mPauseUntilTime > now)
        {
            scheduleStreamStart();
            return;
        }

        if(mPendingStopStreamId.get() > 0)
        {
            mLog.debug("{}Deferring stream start — pending stop not yet confirmed", ch());
            mPendingStreamStart = true;
            return;
        }

        int epoch = mSessionEpoch.get();
        mStreamActive.set(true);
        mStreamStartTime = System.currentTimeMillis();
        mLastAudioReceivedTime = mStreamStartTime;
        mStreamSessionEpoch = epoch;
        mCurrentStreamId.set(-1);
        mResampleBufferPos = 0;
        mPreviousSample = 0;
        mAudioQueue.clear();
        cancelFlushDrain();
        mPendingOpusFrames.clear();

        mStartStreamRetried = false;
        mStartFailureRetried = false;
        mStartFailureRetryPending = false;
        sendStartStream();
        scheduleStartStreamRetry();

        if(mEncoderFuture == null || mEncoderFuture.isDone())
        {
            mEncoderFuture = ThreadPool.SCHEDULED.scheduleAtFixedRate(
                this::processAudioQueue, 10, 10, TimeUnit.MILLISECONDS);
        }

        if(getBroadcastState() == BroadcastState.CONNECTED)
        {
            setLastErrorDetail(null);
        }

        mLog.debug("{}Zello stream started", ch()); //AP-fork (1.0.0-ap-7): DEBUG - per-call detail, written when its Diagnostics category is on
    }

    @Override
    public void receiveRealTimeAudio(float[] audioBuffer)
    {
        if(mStreamActive.get() && audioBuffer != null)
        {
            mLastAudioReceivedTime = System.currentTimeMillis();
            mAudioQueue.offer(audioBuffer);
        }
    }

    @Override
    public synchronized void stopRealTimeStream()
    {
        if(!mStreamActive.get())
        {
            //AP-fork: the segment that asked for this stream is finished, but the start it requested may
            //still be queued - as mPendingStreamStart behind a pending stop, or as a guard-delayed
            //beginStreamInternal(). Before this, that start fired anyway and opened a stream no segment
            //owned, which nothing ever stopped: isRealTimeReady() then stayed false and every later call
            //on the channel was skipped without a log line. Daly 2026-09-17: Lawrence MA Fire from 19:24
            //and Test Channel 1 from 22:53, each 'stream started' exactly 500 ms (PENDING_STOP_TIMEOUT_MS)
            //after a stop, then silent until restart.
            boolean guardStartPending = mStreamGuardFuture != null && !mStreamGuardFuture.isDone();

            if(mPendingStreamStart || guardStartPending)
            {
                mLog.debug("{}Stream stop for a segment whose start was still pending (flag={}, scheduled={}) - cancelling the start",
                    ch(), mPendingStreamStart, guardStartPending);
                mPendingStreamStart = false;

                if(guardStartPending)
                {
                    mStreamGuardFuture.cancel(false);
                    mStreamGuardFuture = null;
                }
            }

            return;
        }

        int relaxMs = zelloConfig().getRelaxationTimeMs();
        if(relaxMs > 0)
        {
            if(mRelaxationFuture != null)
            {
                mRelaxationFuture.cancel(false);
            }

            mRelaxationFuture = ThreadPool.SCHEDULED.schedule(() ->
            {
                synchronized(this)
                {
                    doStopRealTimeStream();
                }
            }, relaxMs, TimeUnit.MILLISECONDS);

            return;
        }

        doStopRealTimeStream();
    }

    private synchronized void doStopRealTimeStream()
    {
        if(!mStreamActive.get())
        {
            return;
        }

        mStreamActive.set(false);
        cancelStartStreamRetry();

        //AP-fork (1.1.0-ap-4): the segment ended while a "bad mid" retry was waiting to be sent.  The server did
        //answer the start - with an error - so this is a failed start like any other and not a ghost stream.
        if(mStartFailureRetryPending)
        {
            mStartFailureRetryPending = false;
            mCurrentStreamId.compareAndSet(-1, -2);
        }

        //AP-fork: mark the stop as pending HERE, at stop-begin, not in finishStopRealTimeStream after the
        //encoder drain. Between mStreamActive going false and the old marking point there was a window of
        //ENCODER_DRAIN_MS plus the tail-frame send loop in which mStreamActive was already false and
        //mPendingStopStreamId was still -1, so both guards in beginStreamInternal passed and a new segment
        //opened a second stream while the first was still closing. The server then rejected one of them
        //with "channel busy" (3008) - Stoneham ~740 lost transmissions/day, Somerville ~440. Zello Support
        //confirmed (2026-09-30) that the busy rejections are this client-side race and not channel
        //contention: these channels have exactly one sender, so extra channel priority cannot help.
        //
        //The watchdog is armed here too, so the pending mark can never outlive it if
        //finishStopRealTimeStream does not run. finishStopRealTimeStream re-arms it from the actual
        //stop_stream send, which is the round trip the ack is measured against.
        long stoppingStreamId = mCurrentStreamId.get();
        if(stoppingStreamId > 0)
        {
            mPendingStopStreamId.set(stoppingStreamId);
            schedulePendingStopTimeout();
        }

        if(mRelaxationFuture != null)
        {
            mRelaxationFuture.cancel(false);
            mRelaxationFuture = null;
        }

        if(mEncoderFuture != null)
        {
            mEncoderFuture.cancel(false);
            mEncoderFuture = null;
        }

        if(mPauseFuture != null)
        {
            mPauseFuture.cancel(false);
            mPauseFuture = null;
        }

        if(mStopped.get())
        {
            try
            {
                Thread.sleep(ENCODER_DRAIN_MS);
            }
            catch(InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }

            finishStopRealTimeStream();
        }
        else
        {
            ThreadPool.SCHEDULED.schedule(this::finishStopRealTimeStream, ENCODER_DRAIN_MS, TimeUnit.MILLISECONDS);
        }
    }

    private synchronized void finishStopRealTimeStream()
    {
        try
        {
            processAudioQueue();
            if(mResampleBufferPos > 0)
            {
                flushResampleBuffer();
            }
        }
        catch(Exception e)
        {
            mLog.debug("{}Error flushing audio on stream stop: {}", ch(), e.getMessage());
        }

        long streamId = mCurrentStreamId.get();
        if(streamId > 0)
        {
            // Send any undrained pending frames as a final bounded burst so short calls do not
            // lose their tail audio when the paced drain has not caught up. Bounded to
            // FLUSH_BURST_FRAMES — a burst size the server reliably accepts.
            cancelFlushDrain();
            int tailSent = 0;
            byte[] tailFrame;
            while(tailSent < FLUSH_BURST_FRAMES && (tailFrame = mPendingOpusFrames.poll()) != null)
            {
                sendAudioPacket(streamId, tailFrame);
                tailSent++;
            }

            if(!mPendingOpusFrames.isEmpty())
            {
                mLog.debug("{}Discarding {} undrained pending frames at stream stop",
                    ch(), mPendingOpusFrames.size());
            }

            sendStopStream(streamId);
            mPendingStopStreamId.set(streamId);
            schedulePendingStopTimeout();
            incrementStreamedAudioCount();
            mKickedCount.set(0);
            mConsecutiveGhostStreams = 0;
            mConsecutive3008Errors = 0;
            broadcast(new BroadcastEvent(this, BroadcastEvent.Event.BROADCASTER_STREAMED_COUNT_CHANGE));
        }
        else if(streamId == -1 && (mConnected.get() || (mPooledMode && mPooledConnection != null && mPooledConnection.isConnected())))
        {
            mConsecutiveGhostStreams++;
            mLog.warn("{}Zello ghost stream detected — server did not return stream_id ({}/{})",
                ch(), mConsecutiveGhostStreams, MAX_GHOST_STREAMS_BEFORE_RECONNECT);

            if(mConsecutiveGhostStreams >= MAX_GHOST_STREAMS_BEFORE_RECONNECT)
            {
                mLog.error("{}Zello session appears dead — {} consecutive ghost streams. Forcing reconnect.",
                    ch(), mConsecutiveGhostStreams);
                mConsecutiveGhostStreams = 0;
                mCurrentStreamId.set(-1);
                mPendingStopStreamId.set(-1);
                cancelPendingStopTimeout();
                mResampleBufferPos = 0;
                mAudioQueue.clear();
                cancelFlushDrain();
                mPendingOpusFrames.clear();
                mLastStreamStopTime = System.currentTimeMillis();
                mPauseUntilTime = 0;
                mStreamGuardUntilTime = 0;
                mPendingStreamStart = false;
                mLog.debug("{}Zello stream stopped", ch()); //AP-fork (1.0.0-ap-7): DEBUG - per-call detail, written when its Diagnostics category is on

                if(!mPooledMode)
                {
                    disconnectWebSocket();
                    scheduleReconnect();
                }

                setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
                return;
            }
        }

        mCurrentStreamId.set(-1);
        mResampleBufferPos = 0;
        mAudioQueue.clear();
        cancelFlushDrain();
        mPendingOpusFrames.clear();

        scheduleStreamCooldown(0);

        mLog.debug("{}Zello stream stopped", ch()); //AP-fork (1.0.0-ap-7): DEBUG - per-call detail, written when its Diagnostics category is on
    }

    /**
     * Applies configured pause/guard after a stream ends or a transient start_stream failure.
     */
    private synchronized void scheduleStreamCooldown(int additionalPauseMs)
    {
        if(mPauseFuture != null)
        {
            mPauseFuture.cancel(false);
            mPauseFuture = null;
        }

        int pauseMs = Math.max(zelloConfig().getPauseTimeMs(), additionalPauseMs);
        int guardMs = Math.max(0, zelloConfig().getStreamGuardMs());
        long now = System.currentTimeMillis();
        if(pauseMs > 0)
        {
            mPauseUntilTime = now + pauseMs;
            mPauseFuture = ThreadPool.SCHEDULED.schedule(() ->
            {
                long stopTime = System.currentTimeMillis();
                mLastStreamStopTime = stopTime;
                mPauseUntilTime = 0;
                mStreamGuardUntilTime = guardMs > 0 ? stopTime + guardMs : 0;
                if(getBroadcastState() == BroadcastState.CONNECTED)
                {
                    setLastErrorDetail(null);
                }
                maybeSchedulePendingStreamStart();
            }, pauseMs, TimeUnit.MILLISECONDS);
        }
        else
        {
            mPauseUntilTime = 0;
            mLastStreamStopTime = now;
            mStreamGuardUntilTime = guardMs > 0 ? now + guardMs : 0;
            maybeSchedulePendingStreamStart();
        }
    }

    /**
     * Schedules a safety timeout for the pending on_stream_stop acknowledgment. If the server does not
     * confirm the stop within PENDING_STOP_TIMEOUT_MS, the pending stop is cleared to avoid permanently
     * blocking new streams.
     */
    private void schedulePendingStopTimeout()
    {
        if(mPendingStopTimeoutFuture != null)
        {
            mPendingStopTimeoutFuture.cancel(false);
        }

        mPendingStopTimeoutFuture = ThreadPool.SCHEDULED.schedule(() ->
        {
            long pending = mPendingStopStreamId.getAndSet(-1);
            if(pending > 0)
            {
                // Zello Support confirmed (2026-09-30) that on_stream_stop is never sent to acknowledge
                // the sender's own stop_stream - only for server-initiated stops and for incoming
                // streams from other senders. We had inferred that from the ap-15.6 soak logs, where
                // this fired on essentially every stream stop (~53,000 per 3 days).
                //
                // Since ap-15.9.8 the seq-keyed stop_stream ack releases the pending stop instead, so
                // reaching this point means that ack was lost. That is worth noticing: WARN, and the
                // rate is the signal. If these return to soak-log volume, handleStopStreamAck is not
                // being reached and the 500 ms wait is back.
                mLog.warn("{}Zello stop_stream ack not received within {} ms — clearing pending stop for " +
                    "stream_id={}", ch(), PENDING_STOP_TIMEOUT_MS, pending);
                incident("stop_ack_timeout", "stream_id=" + pending + " timeout_ms=" + PENDING_STOP_TIMEOUT_MS + " " +
                        connectionContext());
                maybeSchedulePendingStreamStart();
            }
        }, PENDING_STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * AP-fork: resends start_stream once when the server has not answered the first one.
     *
     * <p>Zello Support confirmed (2026-10-03) that on an established session a start_stream always
     * returns either the stream_id or a seq-keyed error, that a response with neither is unusual, and
     * that the right handling is one retry after a short backoff rather than a full reconnect - the
     * socket is healthy when it happens.
     *
     * <p>Scheduling matters here. The ghost-stream warning fires at STOP time, by which point the
     * segment is over and a retry would only open a stream nobody owns. So the retry is timed from the
     * start instead, and fires only while the segment is still live.
     *
     * <p>On ap-15.9.7 this condition looked common - 1,687 "ghost" cases in a day across three machines
     * - but the median interval from start to detection was 13 to 16 ms against an ENCODER_DRAIN_MS of
     * 15, so those were transmissions shorter than a round trip, not a silent server. The ap-15.9.8 race
     * fix removed that whole population (6 cases in two days fleet-wide), and all six survivors ran 1.7 s
     * to 5.0 s with no response - the real condition Zello describes.
     *
     * <p>See {@link #START_STREAM_RETRY_MS} for the measured latency this threshold is set against.
     * ap-15.9.9's note here claimed normal latency could not be measured because stream_id arrival was
     * not logged. It is logged, by flushPendingFramesPaced, and that claim was simply not checked.
     */
    private synchronized void scheduleStartStreamRetry()
    {
        cancelStartStreamRetry();

        mStartStreamRetryFuture = ThreadPool.SCHEDULED.schedule(() ->
        {
            synchronized(this)
            {
                if(mStreamActive.get() && mCurrentStreamId.get() <= 0 && !mStartStreamRetried)
                {
                    mStartStreamRetried = true;
                    mLog.warn("{}Zello start_stream unanswered after {} ms - retrying once", ch(),
                        START_STREAM_RETRY_MS);
                    sendStartStream();
                }
            }
        }, START_STREAM_RETRY_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Cancels any pending start_stream retry.
     */
    private void cancelStartStreamRetry()
    {
        if(mStartStreamRetryFuture != null)
        {
            mStartStreamRetryFuture.cancel(false);
            mStartStreamRetryFuture = null;
        }
    }

    /**
     * Cancels any pending stop timeout.
     */
    private void cancelPendingStopTimeout()
    {
        if(mPendingStopTimeoutFuture != null)
        {
            mPendingStopTimeoutFuture.cancel(false);
            mPendingStopTimeoutFuture = null;
        }
    }

    /**
     * Handles a rejected start_stream without treating it as a ghost stream (no stream_id assigned).
     */
    private synchronized void handleStartStreamFailure(String error, int seq, String originCmd)
    {
        //AP-fork: the server answered, so the one-shot start_stream retry is no longer wanted.
        cancelStartStreamRetry();

        //AP-fork (1.1.0-ap-4): "bad mid" answering a start_stream means the stream did not start, most likely a
        //stream id conflict on Zello's side, and is worth one retry after a short delay (Zello support,
        //2026-12-17).  Before this the rest of the transmission was lost: the segment asks for its stream once.
        //
        //The stream is left active while the retry waits, so the audio that arrives meanwhile is encoded and held
        //(up to MAX_PENDING_OPUS_FRAMES) and goes out when the retry's stream_id arrives, as on any start.  The
        //retry is sent only while the segment is still live and unanswered; a second failure takes the path below.
        if(ZelloProtocolUtil.isRetryableStartError(error) && !mStartFailureRetried && mStreamActive.get() &&
            mCurrentStreamId.get() == -1)
        {
            mStartFailureRetried = true;
            mStartFailureRetryPending = true;
            mLog.warn("{}Zello start_stream failed: error=\"{}\" seq={} - retrying once in {} ms", ch(), error, seq,
                ZelloProtocolUtil.BAD_MID_START_RETRY_MS);

            mStartStreamRetryFuture = ThreadPool.SCHEDULED.schedule(() ->
            {
                synchronized(this)
                {
                    if(mStartFailureRetryPending)
                    {
                        mStartFailureRetryPending = false;

                        if(mStreamActive.get() && mCurrentStreamId.get() == -1)
                        {
                            sendStartStream();
                        }
                    }
                }
            }, ZelloProtocolUtil.BAD_MID_START_RETRY_MS, TimeUnit.MILLISECONDS);
            return;
        }

        if(mEncoderFuture != null)
        {
            mEncoderFuture.cancel(false);
            mEncoderFuture = null;
        }

        int bridgeCode = ZelloProtocolUtil.mapBridgeErrorCode(error);
        String command = originCmd != null ? originCmd : "start_stream";

        if(ZelloProtocolUtil.isTransientStreamError(error))
        {
            mLog.warn("{}Zello start_stream failed (transient): error=\"{}\" [{}] seq={} command={}",
                ch(), error, bridgeCode, seq, command);
        }
        else
        {
            mLog.error("{}Zello start_stream failed: error=\"{}\" [{}] seq={} command={}",
                ch(), error, bridgeCode, seq, command);
        }

        updateStreamErrorDetail("[" + bridgeCode + "] " + error);
        mCurrentStreamId.set(-2);
        mStreamActive.set(false);
        mAudioQueue.clear();
        mResampleBufferPos = 0;

        // Change 2 & 3: On "channel busy" (3008), send stop_stream for last known stream and
        // reconnect WebSocket after repeated failures
        if("channel busy".equals(error))
        {
            mConsecutive3008Errors++;

            // Send stop_stream for the last known stream to clear server-side orphan
            long pendingId = mPendingStopStreamId.get();
            long stopTarget = pendingId > 0 ? pendingId : mLastKnownStreamId;
            if(stopTarget > 0)
            {
                mLog.warn("{}Zello 3008 ({}/{}) — sending stop_stream for last known id={} before retry",
                    ch(), mConsecutive3008Errors, MAX_CONSECUTIVE_3008_BEFORE_RECONNECT, stopTarget);
                sendStopStream(stopTarget);
                mPendingStopStreamId.set(stopTarget);
                schedulePendingStopTimeout();
            }
            else
            {
                mLog.warn("{}Zello 3008 ({}/{}) — no last known stream_id to stop",
                    ch(), mConsecutive3008Errors, MAX_CONSECUTIVE_3008_BEFORE_RECONNECT);
            }

            // After repeated 3008s, close and reopen the WebSocket to clear stuck server state
            if(mConsecutive3008Errors >= MAX_CONSECUTIVE_3008_BEFORE_RECONNECT)
            {
                mLog.error("{}Zello {} consecutive 3008 errors — reconnecting WebSocket to clear stuck stream",
                    ch(), mConsecutive3008Errors);
                mConsecutive3008Errors = 0;
                mPendingStopStreamId.set(-1);
                cancelPendingStopTimeout();
                mLastKnownStreamId = -1;

                if(!mPooledMode)
                {
                    disconnectWebSocket();
                    scheduleReconnect();
                }

                setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
                updateStreamErrorDetail("[3008] channel busy — WebSocket reset after " +
                    MAX_CONSECUTIVE_3008_BEFORE_RECONNECT + " consecutive failures");
                return;
            }
        }
        else
        {
            mConsecutive3008Errors = 0;
        }

        if(ZelloProtocolUtil.isTransientStreamError(error))
        {
            scheduleStreamCooldown(ZelloProtocolUtil.getStreamRetryBackoffMs(error));
        }
    }

    private void maybeSchedulePendingStreamStart()
    {
        if(mPendingStreamStart)
        {
            mPendingStreamStart = false;
            synchronized(this)
            {
                scheduleStreamStart();
            }
        }
    }

    private synchronized void processAudioQueue()
    {
        try
        {
            float[] buffer;
            while((buffer = mAudioQueue.poll()) != null)
            {
                processAudioBuffer(buffer);
            }
        }
        catch(Exception | AssertionError e)
        {
            mLog.debug("{}Error processing audio queue (non-fatal): {}", ch(), e.getMessage());
        }
    }

    /**
     * Soft-clips a float audio sample to prevent hard clipping distortion when converting to short.
     * Uses tanh compression for samples exceeding [-1.0, 1.0] range, which can happen when the
     * graphic equalizer boosts frequency bands above the NonClippingGain ceiling.
     */
    private static short softClipToShort(float sample)
    {
        if(sample > 1.0f || sample < -1.0f)
        {
            sample = (float)Math.tanh(sample);
        }
        return (short)(sample * 32767.0f);
    }

    private void processAudioBuffer(float[] audio8k)
    {
        for(int i = 0; i < audio8k.length; i++)
        {
            short currentSample = softClipToShort(audio8k[i]);
            short midpoint = (short)((mPreviousSample + currentSample) / 2);

            if(mResampleBufferPos < ZelloProtocolUtil.ZELLO_FRAME_SIZE_SAMPLES)
            {
                mResampleBuffer[mResampleBufferPos++] = midpoint;
            }

            if(mResampleBufferPos >= ZelloProtocolUtil.ZELLO_FRAME_SIZE_SAMPLES)
            {
                encodeAndSendFrame();
                mResampleBufferPos = 0;
            }

            if(mResampleBufferPos < ZelloProtocolUtil.ZELLO_FRAME_SIZE_SAMPLES)
            {
                mResampleBuffer[mResampleBufferPos++] = currentSample;
            }

            if(mResampleBufferPos >= ZelloProtocolUtil.ZELLO_FRAME_SIZE_SAMPLES)
            {
                encodeAndSendFrame();
                mResampleBufferPos = 0;
            }

            mPreviousSample = currentSample;
        }
    }

    private void encodeAndSendFrame()
    {
        if(mOpusEncoder == null)
        {
            return;
        }

        long streamId = mCurrentStreamId.get();

        if(streamId <= 0 && !mStreamActive.get())
        {
            return;
        }

        if(mStreamSessionEpoch != mSessionEpoch.get())
        {
            mLog.debug("{}Dropping audio frame — session epoch changed (stream={}, current={})",
                ch(), mStreamSessionEpoch, mSessionEpoch.get());
            mStreamActive.set(false);
            return;
        }

        try
        {
            int encoded = mOpusEncoder.encode(mResampleBuffer, 0, ZelloProtocolUtil.ZELLO_FRAME_SIZE_SAMPLES,
                mOpusOutputBuffer, 0, mOpusOutputBuffer.length);

            if(encoded > 0)
            {
                byte[] opusFrame = new byte[encoded];
                System.arraycopy(mOpusOutputBuffer, 0, opusFrame, 0, encoded);

                if(streamId > 0 && !mFlushDrainActive.get() && mPendingOpusFrames.isEmpty())
                {
                    sendAudioPacket(streamId, opusFrame);
                }
                else
                {
                    // Buffer frame until stream_id arrives from server, or behind an
                    // in-progress paced drain so frame ordering is preserved
                    mPendingOpusFrames.offer(opusFrame);

                    // Cap the buffer to prevent unbounded growth
                    while(mPendingOpusFrames.size() > MAX_PENDING_OPUS_FRAMES)
                    {
                        mPendingOpusFrames.poll();
                    }

                    // Stream is open but a backlog exists — make sure a paced drain is running
                    if(streamId > 0)
                    {
                        ensureFlushDrainScheduled(streamId);
                    }
                }
            }
        }
        catch(Exception | AssertionError e)
        {
            mLog.debug("{}Opus encoding error (non-fatal): {}", ch(), e.getMessage());

            try
            {
                initOpusEncoder();
                mLog.debug("{}Opus encoder re-initialized after error", ch());
            }
            catch(Exception reinitEx)
            {
                mLog.warn("{}Failed to re-initialize Opus encoder: {}", ch(), reinitEx.getMessage());
                mOpusEncoder = null;
            }
        }
    }

    /**
     * Sends Opus frames buffered while waiting for the server's stream_id: an immediate burst
     * of FLUSH_BURST_FRAMES for low perceived latency, then the remainder paced at
     * FLUSH_FRAME_INTERVAL_MS per frame. Previously the entire backlog (up to ~900ms of audio)
     * was sent in one unpaced burst, which intermittently triggered the server's
     * "audio data sent too fast" [3008] stream kill.
     *
     * @param streamId the newly opened stream to send to
     */
    private void flushPendingFramesPaced(long streamId)
    {
        int burst = 0;
        byte[] frame;

        while(burst < FLUSH_BURST_FRAMES && (frame = mPendingOpusFrames.poll()) != null)
        {
            sendAudioPacket(streamId, frame);
            burst++;
        }

        if(!mPendingOpusFrames.isEmpty())
        {
            int remaining = mPendingOpusFrames.size();
            ensureFlushDrainScheduled(streamId);
            mLog.debug("{}Zello stream_id={}, sent {} burst frames, draining {} more at {}ms intervals",
                ch(), streamId, burst, remaining, FLUSH_FRAME_INTERVAL_MS);
        }
        else if(burst > 0)
        {
            mLog.debug("{}Zello stream_id={}, flushed {} pending frames", ch(), streamId, burst);
        }
        else
        {
            mLog.debug("{}Zello stream_id={}", ch(), streamId);
        }
    }

    /**
     * Starts the paced pending-frame drain if one is not already running.
     */
    private synchronized void ensureFlushDrainScheduled(long streamId)
    {
        if(mFlushDrainActive.getAndSet(true))
        {
            return;
        }

        scheduleFlushDrainTick(streamId);
    }

    /**
     * Schedules the next paced drain tick. Each tick sends one pending frame and reschedules
     * until the backlog is empty. The drain self-cancels if the stream it was started for is
     * no longer the active stream.
     */
    private synchronized void scheduleFlushDrainTick(long streamId)
    {
        mFlushDrainFuture = ThreadPool.SCHEDULED.schedule(() ->
        {
            try
            {
                if(mCurrentStreamId.get() != streamId || !mStreamActive.get())
                {
                    cancelFlushDrain();
                    return;
                }

                byte[] frame = mPendingOpusFrames.poll();

                if(frame != null)
                {
                    sendAudioPacket(streamId, frame);
                }

                if(!mPendingOpusFrames.isEmpty())
                {
                    scheduleFlushDrainTick(streamId);
                }
                else
                {
                    mFlushDrainActive.set(false);
                }
            }
            catch(Exception e)
            {
                mLog.debug("{}Pending frame drain error (non-fatal): {}", ch(), e.getMessage());
                mFlushDrainActive.set(false);
            }
        }, FLUSH_FRAME_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Cancels any in-progress paced drain and clears the drain flag. Called when a stream
     * starts or stops so a stale drain can never block direct sends for a new stream.
     */
    private synchronized void cancelFlushDrain()
    {
        if(mFlushDrainFuture != null)
        {
            mFlushDrainFuture.cancel(false);
            mFlushDrainFuture = null;
        }

        mFlushDrainActive.set(false);
    }

    private void flushResampleBuffer()
    {
        try
        {
            if(mResampleBufferPos <= 0 || mResampleBufferPos > ZelloProtocolUtil.ZELLO_FRAME_SIZE_SAMPLES)
            {
                mResampleBufferPos = 0;
                return;
            }

            for(int i = mResampleBufferPos; i < ZelloProtocolUtil.ZELLO_FRAME_SIZE_SAMPLES; i++)
            {
                mResampleBuffer[i] = 0;
            }

            encodeAndSendFrame();
        }
        catch(Exception | AssertionError e)
        {
            mLog.debug("{}Opus flush error (non-fatal): {}", ch(), e.getMessage());
        }
        finally
        {
            mResampleBufferPos = 0;
        }
    }

    private void initOpusEncoder() throws Exception
    {
        mOpusEncoder = new OpusEncoder(ZelloProtocolUtil.ZELLO_SAMPLE_RATE, ZelloProtocolUtil.ZELLO_CHANNELS,
            OpusApplication.OPUS_APPLICATION_VOIP);
        mOpusEncoder.setBitrate(ZelloProtocolUtil.OPUS_BITRATE);
        mOpusEncoder.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
        mOpusEncoder.setComplexity(8);
        mLog.debug("{}Opus encoder initialized: {}Hz, {}ch, {}kbps, {}ms frames",
            ch(), ZelloProtocolUtil.ZELLO_SAMPLE_RATE, ZelloProtocolUtil.ZELLO_CHANNELS,
            ZelloProtocolUtil.OPUS_BITRATE / 1000, ZelloProtocolUtil.ZELLO_FRAME_SIZE_MS);
    }

    /**
     * AP-fork (ap-15.11.3): connects once the machine-wide connection budget allows it.  Zello limits new connections
     * to 10 per minute per IP; ZelloConnectRateLimiter keeps every channel on this machine under that together.
     */
    private void connectWebSocket()
    {
        if(mDisposed.get() || mStopped.get())
        {
            return;
        }

        long waitMs = ZelloConnectRateLimiter.getInstance().reserve();

        if(waitMs > 0)
        {
            incident("connect_rate_limited", "wait_ms=" + waitMs + " machine_connections_last_minute=" +
                    ZelloConnectRateLimiter.getInstance().getRecentCount() + " limit=" +
                    ZelloConnectRateLimiter.MAX_CONNECTIONS_PER_WINDOW + "/" +
                    (ZelloConnectRateLimiter.WINDOW_MS / 1000) + "s");
            mLog.info("{}Delaying Zello connect {}ms - machine-wide limit of {} new connections per minute", ch(),
                    waitMs, ZelloConnectRateLimiter.MAX_CONNECTIONS_PER_WINDOW);

            if(mReconnectFuture != null && !mReconnectFuture.isDone())
            {
                mReconnectFuture.cancel(false);
            }

            mReconnectDueMs = System.currentTimeMillis() + waitMs;
            mReconnectFuture = ThreadPool.SCHEDULED.schedule(() ->
            {
                if(!mConnected.get() && !mStopped.get() && !mDisposed.get())
                {
                    connectWebSocketNow();
                }
            }, waitMs, TimeUnit.MILLISECONDS);
            return;
        }

        connectWebSocketNow();
    }

    private void connectWebSocketNow()
    {
        if(mDisposed.get())
        {
            return;
        }

        if(!mReconnecting.compareAndSet(false, true))
        {
            return;
        }

        if(mStopped.get())
        {
            mReconnecting.set(false);
            return;
        }

        onBeforeConnect();

        if(mWebSocket != null)
        {
            try
            {
                mWebSocket.sendClose(WebSocket.NORMAL_CLOSURE, "reconnecting");
            }
            catch(Exception e)
            {
                // ignore
            }
            mWebSocket = null;
        }

        mConnected.set(false);
        mChannelOnline.set(false);
        mPendingCommands.clear();
        mConsecutiveGhostStreams = 0;
        mConsecutive3008Errors = 0;
        mPendingStopStreamId.set(-1);
        cancelPendingStopTimeout();
        mLastKnownStreamId = -1;

        String wsUrl = zelloConfig().getWebSocketUrl();
        if(wsUrl == null)
        {
            mLog.error("{}Zello WebSocket URL is null", ch());
            setBroadcastState(BroadcastState.CONFIGURATION_ERROR);
            mReconnecting.set(false);
            return;
        }

        mLog.debug("{}Connecting to {}: {}", ch(), connectTargetLabel(), wsUrl);

        //AP-fork (1.1.0-ap-5): how connection attempts end tells whether this machine can reach Zello
        final ZelloConnectRateLimiter limiter = ZelloConnectRateLimiter.getInstance();
        final long attempt = limiter.connectStarted();

        try
        {
            mHttpClient.newWebSocketBuilder()
                .buildAsync(URI.create(wsUrl), new ZelloWebSocketListener())
                .thenAccept(ws ->
                {
                    limiter.connectFinished(attempt, true);
                    mWebSocket = ws;
                    mSessionEpoch.incrementAndGet();
                    mReconnecting.set(false);
                    setLastErrorDetail(null);
                    sendLogon();
                    startConnectionTimeout();
                })
                .exceptionally(ex ->
                {
                    limiter.connectFinished(attempt, false);
                    mLog.error("{}WebSocket connection failed: {}", ch(), ex.getMessage());
                    markDisconnected();
                    incident("connect_failed", "error=" + ZelloIncidentLog.q(ex.getMessage()) + " attempt=" +
                            (mReconnectAttempts.get() + 1));
                    setConnectionErrorDetail("WebSocket handshake failed");
                    setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
                    mReconnecting.set(false);
                    scheduleReconnect();
                    return null;
                });
        }
        catch(Exception e)
        {
            limiter.connectFinished(attempt, false);
            mLog.error("{}Error creating WebSocket connection", ch(), e);
            setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
            mReconnecting.set(false);
            scheduleReconnect();
        }
    }

    private void disconnectWebSocket()
    {
        mConnected.set(false);
        mChannelOnline.set(false);
        cancelConnectionTimeout();

        if(mWebSocket != null)
        {
            try
            {
                mWebSocket.sendClose(WebSocket.NORMAL_CLOSURE, "Shutting down");
            }
            catch(Exception e)
            {
                // ignore
            }
            mWebSocket = null;
        }
    }

    /**
     * AP-fork: starts looking for the moment to renew this connection ahead of Zello's 24-hour limit, once it is old
     * enough - see ZelloProtocolUtil.PLANNED_RECONNECT_AGE_MS.  Called when the channel comes online.
     */
    private void startPlannedReconnectCheck()
    {
        long since = mConnectedSinceMs;
        long age = since > 0 ? System.currentTimeMillis() - since : 0;
        schedulePlannedReconnectCheck(Math.max(ZelloProtocolUtil.PLANNED_RECONNECT_CHECK_MS,
            mPlannedReconnectAgeMs - age), mSessionEpoch.get());
    }

    /**
     * @param epoch of the session the check is for.  A check for a session that has ended is not scheduled, so it
     * can't replace the check of the session that followed.
     */
    private synchronized void schedulePlannedReconnectCheck(long delayMs, int epoch)
    {
        if(epoch != mSessionEpoch.get() || mStopped.get() || mDisposed.get())
        {
            return;
        }

        cancelPlannedReconnectCheck();
        mPlannedReconnectFuture = ThreadPool.SCHEDULED.schedule(() -> plannedReconnectCheck(epoch), delayMs,
            TimeUnit.MILLISECONDS);
    }

    private synchronized void cancelPlannedReconnectCheck()
    {
        if(mPlannedReconnectFuture != null)
        {
            mPlannedReconnectFuture.cancel(false);
            mPlannedReconnectFuture = null;
        }
    }

    private void plannedReconnectCheck(int epoch)
    {
        try
        {
            if(epoch != mSessionEpoch.get() || mStopped.get() || mDisposed.get() || mPooledMode)
            {
                return;
            }

            if(plannedReconnectIfDue())
            {
                return;
            }
        }
        catch(Exception e)
        {
            mLog.warn("{}Planned reconnect check failed: {}", ch(), e.getMessage());
        }

        schedulePlannedReconnectCheck(ZelloProtocolUtil.PLANNED_RECONNECT_CHECK_MS, epoch);
    }

    /**
     * AP-fork: closes this connection and opens a new one when it is due - see
     * ZelloProtocolUtil.isPlannedReconnectDue().  The old connection is closed first and given
     * PLANNED_RECONNECT_CLOSE_WAIT_MS before the new logon, and the new connection takes a slot of the machine-wide
     * limit like any other.  The automatic reconnect is untouched: if the new connection fails it takes over.
     *
     * @return true when the reconnect was started
     */
    protected boolean plannedReconnectIfDue()
    {
        final WebSocket retired;
        String context;
        long quietMs;
        long ageMs;

        synchronized(this)
        {
            long now = System.currentTimeMillis();
            long since = mConnectedSinceMs;

            if(since <= 0 || !mConnected.get() || !mChannelOnline.get())
            {
                return false;
            }

            boolean busy = mStreamActive.get() || mPendingStopStreamId.get() > 0 || mPendingStreamStart ||
                (mStreamGuardFuture != null && !mStreamGuardFuture.isDone()) ||
                (mRelaxationFuture != null && !mRelaxationFuture.isDone());
            ageMs = now - since;
            quietMs = now - Math.max(since, Math.max(mLastAudioReceivedTime, mStreamStartTime));
            ZelloConnectRateLimiter limiter = ZelloConnectRateLimiter.getInstance();

            if(!ZelloProtocolUtil.isPlannedReconnectDue(ageMs, mPlannedReconnectAgeMs, busy, quietMs,
                limiter.getRecentCount(), ZelloConnectRateLimiter.MAX_CONNECTIONS_PER_WINDOW))
            {
                return false;
            }

            //Another channel took the last free connection since it was counted: look again at the next check
            if(limiter.reserve() > 0)
            {
                return false;
            }

            context = connectionContext();
            retired = mWebSocket;
            mRetiredWebSocket = retired;
            mWebSocket = null;
            stopKeepalive();
            cancelConnectionTimeout();
            //From here a transmission that starts is told the channel isn't connected, as during any reconnect
            mConnected.set(false);
            mChannelOnline.set(false);
        }

        mLog.info("{}Zello connection is {} old - reconnecting now, while the channel is quiet, ahead of Zello's " +
            "24-hour limit", ch(), ZelloIncidentLog.duration(ageMs));
        incident("planned_reconnect", "reason=24h_limit quiet_for=" + ZelloIncidentLog.duration(quietMs) + " " +
            context);
        markDisconnected();
        setBroadcastState(BroadcastState.CONNECTING);

        if(retired != null)
        {
            try
            {
                retired.sendClose(WebSocket.NORMAL_CLOSURE, "planned reconnect");
            }
            catch(Exception e)
            {
                // ignore
            }
        }

        if(mReconnectFuture != null && !mReconnectFuture.isDone())
        {
            mReconnectFuture.cancel(false);
        }

        mReconnectDueMs = System.currentTimeMillis() + ZelloProtocolUtil.PLANNED_RECONNECT_CLOSE_WAIT_MS;
        mReconnectFuture = ThreadPool.SCHEDULED.schedule(() ->
        {
            if(retired != null)
            {
                try
                {
                    //The old connection is gone before the new logon, whether or not the server answered the close
                    retired.abort();
                }
                catch(Exception e)
                {
                    // ignore
                }
            }

            if(!mConnected.get() && !mStopped.get() && !mDisposed.get())
            {
                reconnectAfterPlannedClose();
            }
        }, ZelloProtocolUtil.PLANNED_RECONNECT_CLOSE_WAIT_MS, TimeUnit.MILLISECONDS);
        return true;
    }

    /**
     * Opens the new connection of a planned reconnect.  Its slot of the machine-wide limit is already reserved.
     */
    protected void reconnectAfterPlannedClose()
    {
        connectWebSocketNow();
    }

    private void startConnectionTimeout()
    {
        cancelConnectionTimeout();
        final int epoch = mSessionEpoch.get();
        mConnectionTimeoutFuture = ThreadPool.SCHEDULED.schedule(() ->
        {
            if(epoch == mSessionEpoch.get() && !mChannelOnline.get() && !mStopped.get())
            {
                mLog.warn("{}Zello connection timeout — no channel status after {}s. Forcing reconnect.",
                    ch(), CONNECTION_TIMEOUT_MS / 1000);
                setConnectionErrorDetail("Connection timeout (" + CONNECTION_TIMEOUT_MS / 1000 + "s)");
                incident("connection_timeout", "no_channel_status_after_s=" + CONNECTION_TIMEOUT_MS / 1000 + " " +
                        connectionContext());
                markDisconnected();
                disconnectWebSocket();
                setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
                scheduleReconnect();
            }
        }, CONNECTION_TIMEOUT_MS, TimeUnit.MILLISECONDS);
    }

    private void cancelConnectionTimeout()
    {
        if(mConnectionTimeoutFuture != null && !mConnectionTimeoutFuture.isDone())
        {
            mConnectionTimeoutFuture.cancel(false);
        }
        mConnectionTimeoutFuture = null;
    }

    private void scheduleReconnect()
    {
        if(mStopped.get() || mDisposed.get())
        {
            return;
        }

        if(mKicked.get())
        {
            int kickCount = mKickedCount.get();
            if(kickCount >= MAX_KICKED_RETRIES)
            {
                mLog.error("{}Zello kicked {} times - stopping reconnect attempts. Check channel permissions.",
                    ch(), kickCount);
                setBroadcastState(BroadcastState.CONFIGURATION_ERROR);
                return;
            }

            long backoff = KICKED_BACKOFF_MS * (1L << Math.min(kickCount, 4));
            mLog.warn("{}Zello kicked - backing off {}s ({}/{})",
                ch(), backoff / 1000, kickCount + 1, MAX_KICKED_RETRIES);
            incident("reconnect_scheduled", "reason=kicked kick_count=" + (kickCount + 1) + " delay_ms=" + backoff +
                    " since_disconnect=" + sinceDisconnect());
            scheduleReconnectWithDelay(backoff, false);
        }
        else
        {
            long now = System.currentTimeMillis();

            //AP-fork (1.1.0-ap-4): one disconnect often reaches here twice within a second - the close and the error
            //of the same socket, or our own disconnect and the close that answers it (Monson 2026-12-16: 14 of 19
            //disconnects).  The second call used to replace the pending reconnect with the next, longer backoff.  A
            //reconnect that is already waiting is now left alone.  One that is due - its task is running - is not
            //counted as waiting, so a failure inside the connect attempt still schedules the next try.
            if(mReconnectFuture != null && !mReconnectFuture.isDone() && mReconnectDueMs > now)
            {
                mLog.debug("{}Reconnect already scheduled in {}ms - not rescheduling", ch(), mReconnectDueMs - now);
                return;
            }

            int attempt = mReconnectAttempts.getAndIncrement();
            long base;
            long jitter;
            boolean quick = false;

            //AP-fork (1.1.0-ap-4): the first reconnect after a working session is tried after 1 to 3 seconds - see
            //ZelloProtocolUtil.QUICK_RECONNECT_MIN_MS.  connectWebSocket() still applies the machine-wide limit.
            if(ZelloProtocolUtil.isQuickReconnect(attempt, now, mLastQuickReconnectMs))
            {
                mLastQuickReconnectMs = now;
                quick = true;
                base = ZelloProtocolUtil.QUICK_RECONNECT_MIN_MS;
                jitter = ThreadLocalRandom.current().nextLong(ZelloProtocolUtil.QUICK_RECONNECT_SPREAD_MS);
            }
            else
            {
                base = ZelloProtocolUtil.getReconnectBaseMs(attempt);
                jitter = ThreadLocalRandom.current().nextLong(RECONNECT_JITTER_MS);
            }

            long delay = base + jitter;
            mLog.warn("{}Scheduling reconnect in {}ms (base {}ms + jitter {}ms, attempt {})",
                ch(), delay, base, jitter, attempt + 1);
            incident("reconnect_scheduled", "attempt=" + (attempt + 1) + " delay_ms=" + delay + " since_disconnect=" +
                    sinceDisconnect());
            scheduleReconnectWithDelay(delay, quick);
        }
    }

    private String sinceDisconnect()
    {
        return ZelloIncidentLog.duration(mDisconnectedAtMs > 0 ? System.currentTimeMillis() - mDisconnectedAtMs : -1);
    }

    /**
     * @param delayMs to wait
     * @param quick true for the 1 to 3 second reconnect of a single dropped channel, which gives way to the usual
     * wait when it turns out that several channels of this machine dropped together
     */
    private void scheduleReconnectWithDelay(long delayMs, boolean quick)
    {
        if(mReconnectFuture != null && !mReconnectFuture.isDone())
        {
            mLog.debug("{}Cancelling pending reconnect — replacing with {}ms delay", ch(), delayMs);
            mReconnectFuture.cancel(false);
        }

        mReconnectDueMs = System.currentTimeMillis() + delayMs;
        mReconnectFuture = ThreadPool.SCHEDULED.schedule(() ->
        {
            if(!mConnected.get() && !mStopped.get())
            {
                if(quick)
                {
                    //AP-fork (1.1.0-ap-5): only evidence that this machine can't reach Zello holds a quick
                    //reconnect back - see ZelloProtocolUtil.QUICK_RECONNECT_FAILURE_WINDOW_MS
                    String hold = ZelloConnectRateLimiter.getInstance().getQuickReconnectHold(
                        ZelloProtocolUtil.QUICK_RECONNECT_FAILURE_WINDOW_MS,
                        ZelloProtocolUtil.QUICK_RECONNECT_MAX_PENDING);

                    if(hold != null)
                    {
                        long wait = Math.max(0, ZelloProtocolUtil.getReconnectBaseMs(0) - delayMs) +
                            ThreadLocalRandom.current().nextLong(RECONNECT_JITTER_MS);
                        mLog.warn("{}This machine may not be reaching Zello ({}) - waiting {}ms more before " +
                            "reconnecting", ch(), hold, wait);
                        incident("reconnect_scheduled", "reason=network_suspect detail=" + hold + " delay_ms=" + wait +
                            " since_disconnect=" + sinceDisconnect());
                        scheduleReconnectWithDelay(wait, false);
                        return;
                    }
                }

                mLog.debug("{}Zello reconnecting...", ch());
                connectWebSocket();
            }
            else if(mConnected.get())
            {
                mLog.debug("{}Reconnect skipped — already connected", ch());
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    private void startKeepalive()
    {
        stopKeepalive();
        mKeepaliveAwaitingAck = false;
        mKeepaliveMissedAcks = 0;
        mKeepaliveFuture = ThreadPool.SCHEDULED.scheduleAtFixedRate(
            this::keepaliveTick, KEEPALIVE_INTERVAL_MS, KEEPALIVE_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void stopKeepalive()
    {
        if(mKeepaliveFuture != null)
        {
            mKeepaliveFuture.cancel(false);
            mKeepaliveFuture = null;
        }
    }

    /**
     * Starts a periodic watchdog that detects channels stuck in TEMPORARY_BROADCAST_ERROR
     * with no pending reconnect future. This catches race conditions where onError and onClose
     * interleave and both miss scheduling a reconnect.
     */
    private void startWatchdog()
    {
        stopWatchdog();
        mWatchdogFuture = ThreadPool.SCHEDULED.scheduleAtFixedRate(
            this::watchdogTick, WATCHDOG_INTERVAL_MS, WATCHDOG_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void stopWatchdog()
    {
        if(mWatchdogFuture != null)
        {
            mWatchdogFuture.cancel(false);
            mWatchdogFuture = null;
        }
    }

    private void watchdogTick()
    {
        try
        {
            if(mStopped.get() || mKicked.get())
            {
                return;
            }

            //AP-fork: belt and braces for the orphaned-stream case handled in stopRealTimeStream(), and
            //for any other way a stream can be left active with no segment feeding it. This is the
            //blind spot the ap-15.1 watchdog had: it only ever checked for 'disconnected'.
            if(mStreamActive.get())
            {
                long now = System.currentTimeMillis();
                long sinceAudio = now - Math.max(mLastAudioReceivedTime, mStreamStartTime);

                if(sinceAudio > STALE_STREAM_TIMEOUT_MS)
                {
                    mLog.warn("{}Watchdog: stream active for {} s with no audio for {} s (stream_id={}, pending_stop={}, pending_start={}) - forcing stop so the channel can stream again",
                        ch(), (now - mStreamStartTime) / 1000, sinceAudio / 1000, mCurrentStreamId.get(),
                        mPendingStopStreamId.get(), mPendingStreamStart);

                    synchronized(this)
                    {
                        mPendingStreamStart = false;
                        doStopRealTimeStream();
                    }
                }
            }

            if(mPooledMode)
            {
                return;
            }

            boolean noReconnectPending = (mReconnectFuture == null || mReconnectFuture.isDone());
            boolean notConnected = !mConnected.get();

            if(notConnected && noReconnectPending)
            {
                mLog.warn("{}Watchdog: channel disconnected with no reconnect pending (state={}) — forcing reconnect",
                    ch(), getBroadcastState());
                scheduleReconnect();
            }
        }
        catch(Exception e)
        {
            mLog.warn("{}Watchdog tick failed: {}", ch(), e.getMessage());
        }
    }

    private void keepaliveTick()
    {
        try
        {
            if(mWebSocket == null || !mConnected.get())
            {
                return;
            }

            if(mKeepaliveAwaitingAck)
            {
                mKeepaliveMissedAcks++;
                mLog.debug("{}Keepalive ack missed ({}/{})",
                    ch(), mKeepaliveMissedAcks, KEEPALIVE_MISSED_ACK_THRESHOLD);
            }

            if(mKeepaliveMissedAcks >= KEEPALIVE_MISSED_ACK_THRESHOLD)
            {
                mLog.warn("{}Keepalive timeout — {} consecutive missed acks, reconnecting",
                    ch(), mKeepaliveMissedAcks);
                stopKeepalive();
                mConnected.set(false);
                mChannelOnline.set(false);
                mStreamActive.set(false);
                mCurrentStreamId.set(-1);
                mPendingStopStreamId.set(-1);
                cancelPendingStopTimeout();

                if(mWebSocket != null)
                {
                    try
                    {
                        mWebSocket.abort();
                    }
                    catch(Exception e)
                    {
                        // ignore
                    }
                    mWebSocket = null;
                }

                incident("keepalive_timeout", "missed_acks=" + mKeepaliveMissedAcks + " " + connectionContext());
                markDisconnected();
                setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
                setConnectionErrorDetail("Keepalive timeout — connection dead");
                scheduleReconnect();
                return;
            }

            mKeepaliveAwaitingAck = true;
            sendKeepalive();
        }
        catch(Exception e)
        {
            mLog.warn("{}Keepalive tick failed (non-fatal): {}", ch(), e.getMessage());
            mKeepaliveMissedAcks++;
        }
    }

    protected void handleKeepaliveAck()
    {
        mKeepaliveAwaitingAck = false;
        mKeepaliveMissedAcks = 0;
    }

    /**
     * True when a seq-keyed ack belongs to a stop_stream command this broadcaster sent.
     *
     * @param command the tracked command string recovered from {@link #mPendingCommands}, or null
     */
    private static boolean isStopStreamAckCommand(String command)
    {
        return command != null && command.startsWith(STOP_STREAM_COMMAND);
    }

    /**
     * Releases a pending stop on the seq-keyed ack for our own stop_stream.
     *
     * <p>AP-fork: Zello Support confirmed (2026-09-30) that {@code on_stream_stop} is sent only for
     * server-initiated stops and for incoming streams from other senders - it is <b>never</b> sent to
     * acknowledge the sender's own {@code stop_stream}. The authoritative confirmation is the seq-keyed
     * {@code {"seq":n,"success":true}} response to the stop_stream command itself, and the server has
     * processed the stop as soon as that ack arrives.
     *
     * <p>Before this, nothing released the pending stop and every stop fell through to the
     * PENDING_STOP_TIMEOUT_MS watchdog, so the next transmission on the channel waited a fixed 500 ms
     * whether the server was ready or not. Field evidence: 43,745 stops across the fleet with zero
     * on_stream_stop acknowledgements, delaying 28-32% of follow-up transmissions. The watchdog stays as
     * a safety net for a lost ack; it is no longer the normal path.
     */
    private synchronized void handleStopStreamAck(String ackCmd)
    {
        long pending = mPendingStopStreamId.get();

        if(pending <= 0)
        {
            //Already released - by a server-initiated on_stream_stop, an error path, or the watchdog.
            return;
        }

        mPendingStopStreamId.set(-1);
        cancelPendingStopTimeout();
        mLog.debug("{}Zello stop_stream acknowledged by seq for stream_id={} ({})", ch(), pending, ackCmd);
        maybeSchedulePendingStreamStart();
    }

    protected void sendLogon()
    {
        if(mWebSocket == null)
        {
            return;
        }

        JsonObject logon = new JsonObject();
        logon.addProperty("command", "logon");
        int seq = nextSequence();
        logon.addProperty("seq", seq);
        trackPendingCommand(seq, "logon");
        noteCommand("logon", seq);
        JsonArray channels = new JsonArray();
        channels.add(zelloConfig().getChannel());
        logon.add("channels", channels);
        populateLogon(logon);
        sendCommandText(mGson.toJson(logon), "logon seq=" + seq);
    }

    protected void sendStartStream()
    {
        if(mPooledMode)
        {
            if(mPooledConnection == null || !mPooledConnection.isConnected())
            {
                return;
            }
        }
        else if(mWebSocket == null)
        {
            return;
        }

        if(!mPooledMode && mStreamSessionEpoch != mSessionEpoch.get())
        {
            mLog.warn("{}Aborting start_stream — session epoch changed during setup", ch());
            mStreamActive.set(false);
            return;
        }

        String channelName = zelloConfig().getChannel();
        JsonObject cmd = new JsonObject();
        cmd.addProperty("command", "start_stream");

        int seq;
        if(mPooledMode)
        {
            seq = mPooledConnection.nextSequenceFor(channelName, "start_stream");
        }
        else
        {
            seq = nextSequence();
            trackPendingCommand(seq, "start_stream");
            noteCommand("start_stream", seq);
        }

        cmd.addProperty("seq", seq);
        cmd.addProperty("channel", channelName);
        cmd.addProperty("type", "audio");
        cmd.addProperty("codec", "opus");
        cmd.addProperty("codec_header", ZelloProtocolUtil.CODEC_HEADER_B64);
        cmd.addProperty("packet_duration", ZelloProtocolUtil.ZELLO_FRAME_SIZE_MS);

        String text = mGson.toJson(cmd);
        if(mPooledMode)
        {
            mPooledConnection.sendText(text, "start_stream seq=" + seq + " channel=" + channelName);
        }
        else
        {
            sendCommandText(text, "start_stream seq=" + seq);
        }
    }

    protected void sendStopStream(long streamId)
    {
        if(mPooledMode)
        {
            if(mPooledConnection == null)
            {
                return;
            }
        }
        else if(mWebSocket == null)
        {
            return;
        }

        String channelName = zelloConfig().getChannel();
        JsonObject cmd = new JsonObject();
        cmd.addProperty("command", "stop_stream");

        int seq;
        if(mPooledMode)
        {
            seq = mPooledConnection.nextSequenceFor(channelName, "stop_stream");
            mPooledConnection.untrackStreamId(streamId);
        }
        else
        {
            seq = nextSequence();
            trackPendingCommand(seq, STOP_STREAM_COMMAND + "(id=" + streamId + ")");
            noteCommand("stop_stream", seq);
        }

        cmd.addProperty("seq", seq);
        cmd.addProperty("stream_id", streamId);
        cmd.addProperty("channel", channelName);

        String text = mGson.toJson(cmd);
        if(mPooledMode)
        {
            mPooledConnection.sendText(text, "stop_stream seq=" + seq + " stream_id=" + streamId + " channel=" +
                channelName);
        }
        else
        {
            sendCommandText(text, "stop_stream seq=" + seq + " stream_id=" + streamId);
        }
    }

    protected void sendAudioPacket(long streamId, byte[] opusData)
    {
        if(mPooledMode)
        {
            if(mPooledConnection == null)
            {
                return;
            }
        }
        else if(mWebSocket == null)
        {
            return;
        }

        ByteBuffer packet = ByteBuffer.allocate(1 + 4 + 4 + opusData.length);
        packet.order(ByteOrder.BIG_ENDIAN);
        packet.put((byte)0x01);
        packet.putInt((int)streamId);
        packet.putInt(0);
        packet.put(opusData);
        packet.flip();

        if(mPooledMode)
        {
            mPooledConnection.sendBinary(packet, "audio stream_id=" + streamId);
        }
        else
        {
            WebSocket webSocket = mWebSocket;

            if(webSocket != null)
            {
                sendQueue(webSocket).sendBinary(packet, "audio stream_id=" + streamId);
            }
        }
    }

    protected boolean isStopped()
    {
        return mStopped.get();
    }

    /**
     * AP-fork: sets how long the connection has been open and the age it is renewed at, for the planned reconnect
     */
    protected void setConnectionAgeForTesting(long ageMs, long plannedReconnectAgeMs)
    {
        mConnectedSinceMs = System.currentTimeMillis() - ageMs;
        mPlannedReconnectAgeMs = plannedReconnectAgeMs;
    }

    /**
     * AP-fork: sets when audio was last sent on the channel, for the planned reconnect
     */
    protected void setLastAudioAgeForTesting(long ageMs)
    {
        mLastAudioReceivedTime = System.currentTimeMillis() - ageMs;
    }

    /**
     * AP-fork: delivers a close of a connection to this broadcaster's listener, as the WebSocket would
     */
    protected void deliverCloseForTesting(WebSocket webSocket, int code)
    {
        new ZelloWebSocketListener().onClose(webSocket, code, "");
    }

    /**
     * Test support — sets connection flags without opening a WebSocket.
     */
    protected void setConnectionStateForTesting(boolean connected, boolean channelOnline)
    {
        mConnected.set(connected);
        mChannelOnline.set(channelOnline);
    }

    /**
     * Test support — sets the WebSocket that commands and audio are sent on.
     */
    protected void setWebSocketForTesting(WebSocket webSocket)
    {
        mWebSocket = webSocket;
    }

    /**
     * Test support — the server's error answer to a start_stream.
     */
    protected void handleStartStreamFailureForTesting(String error, int seq)
    {
        handleStartStreamFailure(error, seq, "start_stream");
    }

    /**
     * Test support — reads the stream-active flag.
     */
    protected boolean isStreamActiveForTesting()
    {
        return mStreamActive.get();
    }

    /**
     * Test support — sets broadcast state without dispatching to the JavaFX thread.
     */
    protected void setBroadcastStateForTesting(BroadcastState state)
    {
        mBroadcastState.setValue(state);
    }

    /**
     * Test support — sets last error detail without dispatching to the JavaFX thread.
     */
    protected void setLastErrorDetailForTesting(String detail)
    {
        mLastErrorDetail.setValue(detail);
    }

    /**
     * Test support — sets non-blocking pause/guard deadlines.
     */
    protected void setTimingStateForTesting(long pauseUntil, long guardUntil)
    {
        mPauseUntilTime = pauseUntil;
        mStreamGuardUntilTime = guardUntil;
    }

    /**
     * Test support — sets stream-active flag.
     */
    protected void setStreamActiveForTesting(boolean active)
    {
        mStreamActive.set(active);
    }

    /**
     * Test support — reads ghost-stream counter.
     */
    protected int getConsecutiveGhostStreamsForTesting()
    {
        return mConsecutiveGhostStreams;
    }

    /**
     * Test support — bumps session epoch as if a reconnect occurred.
     */
    protected int incrementSessionEpochForTesting()
    {
        return mSessionEpoch.incrementAndGet();
    }

    /**
     * Test support — captures stream epoch at start.
     */
    protected void setStreamSessionEpochForTesting(int epoch)
    {
        mStreamSessionEpoch = epoch;
    }

    protected int getSessionEpochForTesting()
    {
        return mSessionEpoch.get();
    }

    protected int getStreamSessionEpochForTesting()
    {
        return mStreamSessionEpoch;
    }

    // ========================================================================
    // Pool callbacks — called by ZelloSharedConnection when in pooled mode
    // ========================================================================

    /**
     * Called by the pool when our channel comes online.
     */
    public void onPoolChannelOnline()
    {
        if(!mChannelOnline.getAndSet(true))
        {
            setBroadcastState(BroadcastState.CONNECTED);
            mLog.info("{}Zello connected (pooled)", ch());
        }
    }

    /**
     * Called by the pool when our channel goes offline.
     */
    public void onPoolChannelOffline(String status)
    {
        if(mChannelOnline.getAndSet(false))
        {
            mLog.warn("{}Zello channel went offline (pooled, status={})", ch(), status);
            mStreamActive.set(false);
            mCurrentStreamId.set(-1);
            mPendingStopStreamId.set(-1);
            cancelPendingStopTimeout();
            setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
            setConnectionErrorDetail("Channel offline (status=" + status + ")");
        }
    }

    /**
     * Called by the pool when the shared WebSocket disconnects.
     */
    public void onPoolDisconnected()
    {
        mChannelOnline.set(false);
        mStreamActive.set(false);
        mCurrentStreamId.set(-1);
        mPendingStopStreamId.set(-1);
        cancelPendingStopTimeout();
        setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
    }

    /**
     * Called by the pool when a connection error occurs.
     */
    public void onPoolConnectionError(String error)
    {
        mLog.error("{}Zello pool connection error: {}", ch(), error);
        setConnectionErrorDetail("Pool: " + error);
        setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
    }

    /**
     * Called by the pool to deliver a routed message to this broadcaster.
     * Handles start_stream responses, on_stream_stop, and errors.
     */
    public void handlePooledMessage(JsonObject json)
    {
        try
        {
            // start_stream success response
            if(json.has("stream_id") && json.has("success"))
            {
                if(json.get("success").getAsBoolean())
                {
                    long streamId = json.get("stream_id").getAsLong();
                    mCurrentStreamId.set(streamId);
                    mLastKnownStreamId = streamId;
                    mConsecutiveGhostStreams = 0;
                    mConsecutive3008Errors = 0;
                    setLastErrorDetail(null);

                    // Flush pending Opus frames — burst then paced drain
                    flushPendingFramesPaced(streamId);
                }
                else
                {
                    String error = json.has("error") ? json.get("error").getAsString() : "unknown";
                    int seq = json.has("seq") ? json.get("seq").getAsInt() : -1;
                    handleStartStreamFailure(error, seq, "start_stream");
                }
                return;
            }

            // on_stream_stop
            if(json.has("command") && "on_stream_stop".equals(json.get("command").getAsString()))
            {
                long stoppedId = json.has("stream_id") ? json.get("stream_id").getAsLong() : -1;
                long currentId = mCurrentStreamId.get();
                long pendingStopId = mPendingStopStreamId.get();

                if(stoppedId > 0 && stoppedId == currentId)
                {
                    mLog.info("{}Zello server stopped our stream (pooled, id={})", ch(), stoppedId);
                    updateStreamErrorDetail("[3007] server stopped stream (id=" + stoppedId + ")");
                    mStreamActive.set(false);
                    mCurrentStreamId.set(-1);
                    mLastStreamStopTime = System.currentTimeMillis();
                }
                else if(stoppedId > 0 && stoppedId == pendingStopId)
                {
                    mPendingStopStreamId.set(-1);
                    cancelPendingStopTimeout();
                    mLog.info("{}Zello on_stream_stop confirmed (pooled, id={})", ch(), stoppedId);
                    maybeSchedulePendingStreamStart();
                }
                return;
            }

            // Error response
            if(json.has("error"))
            {
                String error = json.get("error").getAsString();
                int bridgeCode = ZelloProtocolUtil.mapBridgeErrorCode(error);
                mLog.warn("{}Zello pooled error [{}]: {}", ch(), bridgeCode, error);
                updateStreamErrorDetail("[" + bridgeCode + "] " + error);

                // "audio data sent too fast" kills the stream server-side asynchronously
                // (no seq) — reset local stream state with backoff so the next call starts
                // cleanly instead of sending audio into a dead stream. Other transient errors
                // are seq-matched responses handled by the start/stop recovery paths above.
                if("audio data sent too fast".equals(error))
                {
                    mStreamActive.set(false);
                    mCurrentStreamId.set(-1);
                    mPendingStopStreamId.set(-1);
                    cancelPendingStopTimeout();
                    cancelFlushDrain();
                    mPendingOpusFrames.clear();
                    mLastStreamStopTime = System.currentTimeMillis();
                    scheduleStreamCooldown(ZelloProtocolUtil.getStreamRetryBackoffMs(error));
                }
            }
        }
        catch(Exception e)
        {
            mLog.error("{}Error handling pooled message", ch(), e);
        }
    }

    protected class ZelloWebSocketListener implements WebSocket.Listener
    {
        private final StringBuilder mTextBuffer = new StringBuilder();

        @Override
        public void onOpen(WebSocket ws)
        {
            mLog.debug("{}WebSocket opened", ch());
            ws.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last)
        {
            mTextBuffer.append(data);
            if(last)
            {
                //Nothing from a connection that a planned reconnect closed belongs to the session that followed
                if(ws != mRetiredWebSocket)
                {
                    handleTextMessage(mTextBuffer.toString());
                }

                mTextBuffer.setLength(0);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last)
        {
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPing(WebSocket ws, ByteBuffer msg)
        {
            onInboundPing(ws, msg);
            return null;
        }

        @Override
        public CompletionStage<?> onPong(WebSocket ws, ByteBuffer msg)
        {
            return onInboundPong(ws, msg);
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int code, String reason)
        {
            //AP-fork: the close of a connection that a planned reconnect retired is expected.  It isn't a disconnect,
            //and it can arrive after the new connection is up, whose state it must not touch.
            if(ws == mRetiredWebSocket)
            {
                mLog.debug("{}Zello closed the connection retired by the planned reconnect (code={} {})", ch(), code,
                    reason);
                return null;
            }

            mLog.info("{}Zello disconnected (code={} {})", ch(), code, reason);
            incident("disconnect", "close_code=" + code + " reason=" + ZelloIncidentLog.q(reason) + " " +
                    connectionContext());
            markDisconnected();
            stopKeepalive();
            mConnected.set(false);
            mChannelOnline.set(false);
            mStreamActive.set(false);
            mCurrentStreamId.set(-1);
            mPendingStopStreamId.set(-1);
            cancelPendingStopTimeout();

            if(mKicked.get())
            {
                return null;
            }

            if(getBroadcastState() == BroadcastState.CONFIGURATION_ERROR)
            {
                return null;
            }

            try
            {
                setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
            }
            catch(Exception e)
            {
                mLog.warn("{}setBroadcastState threw in onClose — proceeding to reconnect: {}",
                    ch(), e.getMessage());
            }

            scheduleReconnect();
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error)
        {
            if(ws == mRetiredWebSocket)
            {
                mLog.debug("{}Error on the connection retired by the planned reconnect: {}", ch(),
                    error.getMessage());
                return;
            }

            mLog.error("{}Zello WebSocket error: {}", ch(), error.getMessage());
            incident("socket_error", "error=" + ZelloIncidentLog.q(error.getClass().getSimpleName() + ": " +
                    error.getMessage()) + " " + connectionContext());
            markDisconnected();
            stopKeepalive();
            mConnected.set(false);
            mChannelOnline.set(false);
            mStreamActive.set(false);
            mCurrentStreamId.set(-1);
            mPendingStopStreamId.set(-1);
            cancelPendingStopTimeout();

            if(!mKicked.get() && getBroadcastState() != BroadcastState.CONFIGURATION_ERROR)
            {
                try
                {
                    setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
                }
                catch(Exception e)
                {
                    mLog.warn("{}setBroadcastState threw in onError — proceeding to reconnect: {}",
                        ch(), e.getMessage());
                }

                scheduleReconnect();
            }
        }

        private void handleTextMessage(String message)
        {
            try
            {
                JsonObject json = JsonParser.parseString(message).getAsJsonObject();

                if(handleLogonExtras(json))
                {
                    if(!mConnected.get())
                    {
                        markConnected();
                        mConnected.set(true);
                        mKicked.set(false);
                        mReconnectAttempts.set(0);
                    }
                }
                else if(json.has("success") && json.get("success").getAsBoolean() && !json.has("stream_id"))
                {
                    if(!mConnected.get())
                    {
                        mLog.debug("{}Zello logon accepted", ch());
                        markConnected();
                        mConnected.set(true);
                        mKicked.set(false);
                        mReconnectAttempts.set(0);
                    }
                }
                else if(json.has("error") && !json.has("command"))
                {
                    String errorMsg = json.get("error").getAsString();
                    int seq = json.has("seq") ? json.get("seq").getAsInt() : -1;
                    String originCmd = seq > 0 ? mPendingCommands.remove(seq) : null;
                    int bridgeCode = ZelloProtocolUtil.mapBridgeErrorCode(errorMsg);

                    //AP-fork (ap-15.11.3): every server error, with the full response, before it is dispatched.
                    incident("server_error", "command=" + (originCmd != null ? originCmd : "unsolicited") + " seq=" +
                            seq + " error=" + ZelloIncidentLog.q(errorMsg) + " response=" +
                            ZelloIncidentLog.q(ZelloIncidentLog.redact(message)) + " " + connectionContext());

                    //AP-fork: a faulted session is never retried, and is checked FIRST so that a
                    //shared bridge code cannot route it into either branch below.
                    if(ZelloProtocolUtil.isSessionError(errorMsg))
                    {
                        mLog.error("{}Zello [{}]: session error=\"{}\" seq={} command={} - not retrying",
                            ch(), bridgeCode, errorMsg, seq, originCmd != null ? originCmd : "unknown");
                        updateStreamErrorDetail("[" + bridgeCode + "] " + errorMsg);
                        return;
                    }

                    //AP-fork: a transient error answering our own start_stream is a start failure, and is
                    //checked before the already-closed branch below because "bad mid" can answer either
                    //command. Field case: Boston MA EMS 2026-10-04 13:42, error="bad mid" seq=4617
                    //command=start_stream.
                    if("start_stream".equals(originCmd) && ZelloProtocolUtil.isTransientStreamError(errorMsg))
                    {
                        handleStartStreamFailure(errorMsg, seq, originCmd);
                        return;
                    }

                    //AP-fork: the server had already closed the stream this referred to. Zello Support
                    //confirmed (2026-10-03) that "bad mid", "invalid stream id" and "failed to stop
                    //stream" all mean the id is already gone, that there is nothing to retry, and that
                    //they must not gate the next start_stream.
                    //
                    //These were falling into the transient branch below, which ends in
                    //scheduleStreamCooldown() and so restarted mPauseUntilTime and mStreamGuardUntilTime
                    //from the moment the error arrived - a second cooldown for a stream that had already
                    //ended, delaying the next transmission on the channel by the configured pause again.
                    //
                    //ap-15.9.9 dispatched this on the origin command rather than the error string,
                    //reasoning that any error answering a stop_stream is an already-closed stream by
                    //definition. The 2026-10-04 logs refuted that: the server sends these unsolicited
                    //with no seq - error="failed to stop stream" seq=-1 command=unknown - so there was no
                    //origin command to match and the branch never fired. Eight occurrences across the
                    //fleet that day all took the old path. Matching the string is correct here, and is
                    //what isTransientStreamError already does; Zello's caution was against retrying by
                    //numeric CODE, which this does not do.
                    //
                    //mStreamActive and mCurrentStreamId are deliberately NOT touched - these can arrive
                    //after a new stream has started on the channel, and clearing them would kill it.
                    if(isStopStreamAckCommand(originCmd) || ZelloProtocolUtil.isAlreadyClosedStreamError(errorMsg))
                    {
                        mLog.debug("{}Zello error=\"{}\" [{}] seq={} ({}) - stream already closed, clearing " +
                            "pending stop", ch(), errorMsg, bridgeCode, seq,
                            originCmd != null ? originCmd : "unsolicited");
                        handleStopStreamAck(originCmd != null ? originCmd : STOP_STREAM_COMMAND);
                        return;
                    }

                    if(ZelloProtocolUtil.isTransientStreamError(errorMsg))
                    {
                        mLog.debug("{}Zello [{}]: error=\"{}\" seq={} command={}",
                            ch(), bridgeCode, errorMsg, seq, originCmd != null ? originCmd : "unknown");
                        updateStreamErrorDetail("[" + bridgeCode + "] " + errorMsg +
                            (originCmd != null ? " — " + originCmd : ""));
                        mStreamActive.set(false);
                        mCurrentStreamId.set(-1);
                        mPendingStopStreamId.set(-1);
                        cancelPendingStopTimeout();
                        cancelFlushDrain();
                        mPendingOpusFrames.clear();
                        mLastStreamStopTime = System.currentTimeMillis();

                        // Apply per-error backoff (e.g. "audio data sent too fast") before the
                        // next stream start so we do not immediately re-trigger the condition
                        scheduleStreamCooldown(ZelloProtocolUtil.getStreamRetryBackoffMs(errorMsg));
                        return;
                    }

                    if(tryHandleAuthError(errorMsg, bridgeCode))
                    {
                        return;
                    }

                    mLog.error("{}Zello [{}]: error=\"{}\" seq={} command={}",
                        ch(), bridgeCode, errorMsg, seq, originCmd != null ? originCmd : "unknown");
                    setConnectionErrorDetail("[" + bridgeCode + "] " + errorMsg);
                    setBroadcastState(BroadcastState.CONFIGURATION_ERROR);
                    return;
                }

                if(json.has("command"))
                {
                    String command = json.get("command").getAsString();
                    if("on_channel_status".equals(command))
                    {
                        String status = json.has("status") ? json.get("status").getAsString() : "";
                        if("online".equals(status))
                        {
                            if(!mChannelOnline.getAndSet(true))
                            {
                                cancelConnectionTimeout();
                                setBroadcastState(BroadcastState.CONNECTED);
                                startKeepalive();
                                startPlannedReconnectCheck();
                                mLog.info("{}Zello connected", ch());
                            }
                        }
                        else
                        {
                            if(mChannelOnline.getAndSet(false))
                            {
                                mLog.warn("{}Zello channel went offline (status={}), reconnecting", ch(), status);
                                stopKeepalive();
                                mConnected.set(false);
                                mStreamActive.set(false);
                                mCurrentStreamId.set(-1);
                                mPendingStopStreamId.set(-1);
                                cancelPendingStopTimeout();
                                if(mWebSocket != null)
                                {
                                    try
                                    {
                                        mWebSocket.sendClose(WebSocket.NORMAL_CLOSURE, "channel offline");
                                    }
                                    catch(Exception e)
                                    {
                                        // ignore
                                    }
                                    mWebSocket = null;
                                }
                                setBroadcastState(BroadcastState.TEMPORARY_BROADCAST_ERROR);
                                setConnectionErrorDetail("Channel offline (status=" + status + ")");
                                scheduleReconnect();
                            }
                        }
                    }
                    else if("on_stream_stop".equals(command))
                    {
                        long stoppedId = json.has("stream_id") ? json.get("stream_id").getAsLong() : -1;
                        long currentId = mCurrentStreamId.get();
                        long pendingStopId = mPendingStopStreamId.get();

                        if(stoppedId > 0 && stoppedId == currentId)
                        {
                            // Server-initiated stop of our active stream
                            mLog.info("{}Zello server stopped our stream (id={})", ch(), stoppedId);
                            updateStreamErrorDetail("[3007] server stopped stream (id=" + stoppedId + ")");
                            mStreamActive.set(false);
                            mCurrentStreamId.set(-1);
                            mLastStreamStopTime = System.currentTimeMillis();
                        }
                        else if(stoppedId > 0 && stoppedId == pendingStopId)
                        {
                            // Server confirmed our stop_stream — stream fully closed
                            mPendingStopStreamId.set(-1);
                            cancelPendingStopTimeout();
                            mLog.info("{}Zello on_stream_stop confirmed (id={})", ch(), stoppedId);
                            maybeSchedulePendingStreamStart();
                        }
                        else
                        {
                            mLog.debug("{}Zello on_stream_stop for stream_id={} (not ours: current={}, pendingStop={})",
                                ch(), stoppedId, currentId, pendingStopId);
                        }
                    }
                    else if("on_error".equals(command))
                    {
                        String error = json.has("error") ? json.get("error").getAsString() : "";
                        mLog.error("{}Zello [{}]: {}", ch(), ZelloProtocolUtil.mapBridgeErrorCode(error), message);

                        if("kicked".equals(error))
                        {
                            setConnectionErrorDetail("[3009] kicked");
                            mKicked.set(true);
                            mKickedCount.incrementAndGet();
                            mConnected.set(false);
                            mChannelOnline.set(false);
                            if(mWebSocket != null)
                            {
                                try
                                {
                                    mWebSocket.abort();
                                }
                                catch(Exception e)
                                {
                                    // ignore
                                }
                                mWebSocket = null;
                            }
                            scheduleReconnect();
                            return;
                        }
                    }
                }

                if(json.has("seq") && json.has("success") && json.get("success").getAsBoolean())
                {
                    int ackSeq = json.get("seq").getAsInt();
                    String ackCmd = mPendingCommands.remove(ackSeq);
                    if(isKeepaliveAckCommand(ackCmd))
                    {
                        handleKeepaliveAck();
                    }
                    else if(isStopStreamAckCommand(ackCmd))
                    {
                        handleStopStreamAck(ackCmd);
                    }
                }

                if(json.has("stream_id") && json.has("success"))
                {
                    if(json.get("success").getAsBoolean())
                    {
                        long streamId = json.get("stream_id").getAsLong();

                        //AP-fork: do not adopt a stream whose segment has already ended. The server can
                        //take seconds to answer a start_stream - measured 1.7 s to 5.0 s on the six
                        //ghost-stream cases across the fleet on 2026-10-02/03 - and the squelch segment
                        //that asked for it is long over by then.
                        //
                        //Before this there was no such check: the late stream_id was adopted as the
                        //current stream, the ghost counter was reset, and flushPendingFramesPaced()
                        //pushed buffered audio into a stream no segment owned. Nothing ever stopped it,
                        //so it stayed open server-side - and because one sender may hold only one stream,
                        //that orphan is what makes the NEXT transmission on the channel fail. Same family
                        //as the orphaned-stream collisions fixed in ap-15.4.
                        //
                        //Now the stream is closed immediately instead. The ack for that stop lands in
                        //handleStopStreamAck(), which sees no pending stop and returns, so this does not
                        //gate the next start.
                        if(!mStreamActive.get())
                        {
                            mLastKnownStreamId = streamId;
                            mLog.warn("{}Zello start_stream answered after the segment ended (id={}) - " +
                                "closing it rather than streaming into an unowned stream", ch(), streamId);
                            sendStopStream(streamId);
                            return;
                        }

                        //AP-fork: scheduleStartStreamRetry() can put two start_stream commands on the
                        //wire, so both may be answered. Keep the stream already adopted and close the
                        //duplicate - without this the retry would trade one orphan for another, since
                        //overwriting mCurrentStreamId abandons the first stream with nothing to stop it.
                        long adopted = mCurrentStreamId.get();

                        if(adopted > 0 && adopted != streamId)
                        {
                            mLog.warn("{}Zello start_stream answered twice (keeping id={}, closing " +
                                "duplicate id={})", ch(), adopted, streamId);
                            sendStopStream(streamId);
                            return;
                        }

                        cancelStartStreamRetry();
                        mCurrentStreamId.set(streamId);
                        mLastKnownStreamId = streamId;
                        mConsecutiveGhostStreams = 0;
                        mConsecutive3008Errors = 0;
                        setLastErrorDetail(null);

                        // Flush any Opus frames buffered while waiting for stream_id — burst then paced drain
                        flushPendingFramesPaced(streamId);
                    }
                    else
                    {
                        int seq = json.has("seq") ? json.get("seq").getAsInt() : -1;
                        String originCmd = seq > 0 ? mPendingCommands.remove(seq) : null;
                        String error = json.has("error") ? json.get("error").getAsString() : "unknown";
                        handleStartStreamFailure(error, seq, originCmd);
                    }
                }
            }
            catch(Exception e)
            {
                mLog.error("{}Error parsing Zello message: {}", ch(), message, e);
            }
        }
    }
}
