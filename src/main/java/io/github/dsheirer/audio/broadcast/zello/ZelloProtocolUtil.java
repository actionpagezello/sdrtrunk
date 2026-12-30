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

import java.util.Base64;
import java.util.Set;

/**
 * Shared Zello Channel API constants and protocol helpers.
 */
public final class ZelloProtocolUtil
{
    public static final int ZELLO_SAMPLE_RATE = 16000;
    public static final int ZELLO_CHANNELS = 1;
    public static final int ZELLO_FRAME_SIZE_MS = 60;
    public static final int ZELLO_FRAME_SIZE_SAMPLES = ZELLO_SAMPLE_RATE * ZELLO_FRAME_SIZE_MS / 1000;
    public static final int OPUS_BITRATE = 28000;

    // codec_header: {sample_rate_hz(16LE), frames_per_packet(8), frame_size_ms(8)}
    public static final byte[] CODEC_HEADER = {(byte)0x80, (byte)0x3E, 0x01, 0x3C};
    public static final String CODEC_HEADER_B64 = Base64.getEncoder().encodeToString(CODEC_HEADER);

    private static final Set<String> TRANSIENT_STREAM_ERRORS = Set.of(
        "channel busy",
        "invalid stream id",
        "failed to stop stream",
        "failed to start stream",
        "failed to start sending message",
        "failed to stop sending message",
        "audio data sent too fast",
        "bad mid"
    );

    /**
     * AP-fork: errors meaning the server had already closed the stream the command referred to.
     *
     * <p>Zello Support confirmed (2026-10-03) that "bad mid" ("mid" = message/stream id, already gone),
     * "invalid stream id" and "failed to stop stream" are all this condition, that there is nothing to
     * retry, and that they must not gate the next start_stream.
     *
     * <p>Dispatched on the error STRING, not the numeric code. ap-15.9.9 dispatched on the origin command
     * instead, reasoning that any error answering a stop_stream is an already-closed stream by
     * definition. The field logs refuted that: the server sends these unsolicited, with no seq -
     * {@code error="failed to stop stream" seq=-1 command=unknown} - so there is no origin command to
     * match and that branch never fired. Zello's caution was against retrying by numeric code, which
     * this does not do; matching the string is what {@link #isTransientStreamError(String)} already does.
     *
     * <p>Note that "bad mid" can ALSO answer a start_stream, where it is a genuine start failure. The
     * origin-command check for start_stream therefore runs before this one.  Zello Support corrected the
     * 2026-10-03 answer for that case on 2026-12-17 - see {@link #BAD_MID_START_RETRY_MS}.
     */
    private static final Set<String> ALREADY_CLOSED_STREAM_ERRORS = Set.of(
        "bad mid",
        "invalid stream id",
        "failed to stop stream",
        "failed to stop sending message"
    );

    /**
     * AP-fork: errors that are NOT transient and must never be retried, even though the server maps them
     * to a bridge code shared with a transient error.
     *
     * <p>Zello Support warned (2026-10-03) that "unable to decrypt" shares a numeric code with "bad mid"
     * but is a session problem rather than a passing one, and that a client must not blanket-retry by
     * code. This fork never dispatched on the numeric code - {@link #isTransientStreamError(String)}
     * matches on the error string and {@link #mapBridgeErrorCode(String)} is display-only - so the
     * behaviour was already correct. Naming the error here makes that deliberate, and stops it being
     * swept into TRANSIENT_STREAM_ERRORS by a later change.
     */
    private static final Set<String> SESSION_ERRORS = Set.of(
        "unable to decrypt"
    );

    /**
     * AP-fork (1.1.0-ap-4): reconnect timing.
     *
     * Zello support (2026-12-17), on connections their own side dropped (WebSocket close 1006, other clients dropped
     * at the same moment): reconnecting automatically is right, and the first reconnect of a dropped channel can be
     * tried after 1 to 3 seconds in place of 15 to 20, keeping the longer backoff for repeat failures and the machine's
     * limit of 9 new connections a minute (ZelloConnectRateLimiter, which every connection attempt passes through).
     *
     * So the first attempt after a working session is quick, and the attempts after it wait 15 s, 30 s, 60 s and then
     * 120 s as before.  A channel gets one quick attempt in any QUICK_RECONNECT_REARM_MS: a channel that connects and
     * drops again at once would otherwise reconnect every 1 to 3 seconds and use the whole machine's budget.
     *
     * Quick attempts against a network that is down would only spend the connection budget the channels need once it
     * returns.  So a quick attempt gives way to the 15 to 20 seconds the fork always waited when there is evidence
     * that this machine can't reach Zello: a connection attempt from this machine failed within
     * QUICK_RECONNECT_FAILURE_WINDOW_MS, or QUICK_RECONNECT_MAX_PENDING attempts are still unanswered (a dead network
     * often doesn't refuse a connection, it leaves it hanging).  Finding that out costs at most
     * QUICK_RECONNECT_MAX_PENDING of the 9 connections a minute.
     *
     * AP-fork (1.1.0-ap-5): 1.1.0-ap-4 judged this by counting drops - more than 3 channels dropped within 30 seconds
     * meant the machine's network.  A drop doesn't say whose fault it was.  On 2026-12-19 at 08:11 Zello dropped
     * channels on Somerville and Cambridge in the same minute, about one a second; the first reconnected in 3 seconds,
     * and the count then held 10 channels back for 16 to 20 seconds with nothing wrong on either machine.  For
     * reference, on the 2026-12-16 logs of Somerville, Paxton, Monson and Cambridge, 68 of 88 drop events were one
     * channel, 17 were 2 to 4 channels, and the three network drops were 7, 17 and 30 channels spread over 19 to 26 s.
     */
    public static final long QUICK_RECONNECT_MIN_MS = 1000;
    public static final long QUICK_RECONNECT_SPREAD_MS = 2000;
    public static final long QUICK_RECONNECT_REARM_MS = 60000;
    public static final long QUICK_RECONNECT_FAILURE_WINDOW_MS = 30000;
    public static final int QUICK_RECONNECT_MAX_PENDING = 3;
    public static final long RECONNECT_INTERVAL_MS = 15000;
    public static final long MAX_RECONNECT_INTERVAL_MS = 120000;

    /**
     * AP-fork: the planned reconnect ahead of Zello's 24-hour limit.
     *
     * Zello closes every Channel API connection, on Zello Work and on the consumer service, when it is 24 hours old
     * (Zello support, 2026-12-29; close code 1006).  The limit is fixed.  119 of 196 drops of known connection age on
     * Bailey UHF, Beauport, Cambridge and Somerville came 0.04 to 1.3 seconds before 24 hours, and a transmission in
     * progress at that moment was cut.  Zello's advice, followed here: when a connection is about 23 hours old, wait
     * for a quiet moment on the channel, close it, and log on again; close the old connection before the new logon,
     * since two sessions with one username can get one of them kicked; spread the channels out and keep to the 9 new
     * connections a minute; and keep the automatic reconnect, since a connection can still close before 24 hours.
     *
     * A connection is renewed between PLANNED_RECONNECT_AGE_MS and that plus PLANNED_RECONNECT_SPREAD_MS, at an age
     * each connection picks for itself so that channels that connected together don't renew together.  From that age
     * it is renewed once the channel has been silent for PLANNED_RECONNECT_QUIET_MS.  A channel too busy for that is
     * renewed from PLANNED_RECONNECT_URGENT_AGE_MS in the first gap between transmissions.  Planned reconnects use at
     * most PLANNED_RECONNECT_MAX_RECENT_CONNECTS of the machine's connections a minute, and leave the rest for
     * channels that dropped; an urgent one may use any that are free.
     */
    public static final long PLANNED_RECONNECT_AGE_MS = 23L * 60 * 60 * 1000;
    public static final long PLANNED_RECONNECT_SPREAD_MS = 20L * 60 * 1000;
    public static final long PLANNED_RECONNECT_URGENT_AGE_MS = PLANNED_RECONNECT_AGE_MS + 50L * 60 * 1000;
    public static final long PLANNED_RECONNECT_QUIET_MS = 30_000;
    public static final int PLANNED_RECONNECT_MAX_RECENT_CONNECTS = 4;
    /**
     * How long the old connection is given to close before the new logon
     */
    public static final long PLANNED_RECONNECT_CLOSE_WAIT_MS = 2000;
    /**
     * How often a connection that is old enough looks for its moment
     */
    public static final long PLANNED_RECONNECT_CHECK_MS = 5000;

    /**
     * AP-fork: true when a connection should be closed and opened again now, ahead of Zello's 24-hour limit - see
     * PLANNED_RECONNECT_AGE_MS.
     *
     * @param ageMs how long the connection has been open
     * @param dueAgeMs age this connection picked for its renewal
     * @param busy true while a transmission is being sent, started or stopped on the channel
     * @param quietMs time since audio was last sent on the channel
     * @param recentConnects new connections this machine made or reserved in the last minute
     * @param maxConnects new connections a minute this machine allows itself
     */
    public static boolean isPlannedReconnectDue(long ageMs, long dueAgeMs, boolean busy, long quietMs,
                                                int recentConnects, int maxConnects)
    {
        if(ageMs < dueAgeMs || busy)
        {
            return false;
        }

        boolean urgent = ageMs >= PLANNED_RECONNECT_URGENT_AGE_MS;

        //A free connection is needed now: the channel is down until its new connection is up
        if(recentConnects >= (urgent ? maxConnects : Math.min(maxConnects, PLANNED_RECONNECT_MAX_RECENT_CONNECTS)))
        {
            return false;
        }

        return urgent || quietMs >= PLANNED_RECONNECT_QUIET_MS;
    }

    /**
     * AP-fork (1.1.0-ap-4): how long to wait before resending a start_stream that the server answered with "bad mid".
     *
     * Zello support corrected their 2026-10-03 answer on 2026-12-17: on a start_stream, "bad mid" means the stream did
     * not start, most likely because of a stream id conflict on their side, and the client should retry once after a
     * short delay.  On a stop_stream it still means the stream was already closed.
     */
    public static final long BAD_MID_START_RETRY_MS = 500;

    /** Minimum backoff when the server rejects start_stream with channel busy. */
    private static final int CHANNEL_BUSY_BACKOFF_MS = 750;

    /** Backoff after the server kills a stream for exceeding real-time audio pacing. */
    private static final int SENT_TOO_FAST_BACKOFF_MS = 1000;

    private ZelloProtocolUtil()
    {
    }

    /**
     * Maps Zello Channel API error strings to Zello Bridge error codes (3001-3009).
     */
    public static int mapBridgeErrorCode(String error)
    {
        if(error == null)
        {
            return 3008;
        }

        switch(error)
        {
            case "not connected":
                return 3001;
            case "invalid credentials":
            case "not authorized":
                return 3002;
            case "channel is not ready":
                return 3003;
            case "failed to start stream":
                return 3006;
            case "invalid stream id":
            case "failed to stop stream":
                return 3007;
            case "kicked":
                return 3009;
            default:
                return 3008;
        }
    }

    public static boolean isTransientStreamError(String errorMsg)
    {
        return errorMsg != null && TRANSIENT_STREAM_ERRORS.contains(errorMsg);
    }

    /**
     * AP-fork (1.1.0-ap-4): true when a reconnect is the quick one: the first attempt since the session last worked,
     * and no quick attempt in the last QUICK_RECONNECT_REARM_MS.
     *
     * @param attempt number of reconnects already scheduled since the session last worked: 0 for the first
     * @param nowMs current time
     * @param lastQuickMs time of this channel's last quick reconnect, or 0 for none
     */
    public static boolean isQuickReconnect(int attempt, long nowMs, long lastQuickMs)
    {
        return attempt <= 0 && (lastQuickMs <= 0 || nowMs - lastQuickMs >= QUICK_RECONNECT_REARM_MS);
    }

    /**
     * AP-fork (1.1.0-ap-4): wait before a reconnect that is not the quick one, without jitter: 15 s for the first two
     * attempts (the first only when it could not be quick), then 30 s, 60 s and 120 s.
     *
     * @param attempt number of reconnects already scheduled since the session last worked: 0 for the first
     */
    public static long getReconnectBaseMs(int attempt)
    {
        int doublings = Math.min(Math.max(attempt - 1, 0), 3);
        return Math.min(RECONNECT_INTERVAL_MS * (1L << doublings), MAX_RECONNECT_INTERVAL_MS);
    }

    /**
     * AP-fork (1.1.0-ap-4): true when a failed start_stream is worth one more try - see BAD_MID_START_RETRY_MS.
     *
     * @param errorMsg error string from the server, or null
     */
    public static boolean isRetryableStartError(String errorMsg)
    {
        return "bad mid".equals(errorMsg);
    }

    /**
     * AP-fork: true for an error that indicates a broken session rather than a passing condition. These
     * must be surfaced and never retried - see {@link #SESSION_ERRORS}.
     *
     * @param errorMsg error string from the server, or null
     * @return true when the error means the session itself is faulted
     */
    public static boolean isSessionError(String errorMsg)
    {
        return errorMsg != null && SESSION_ERRORS.contains(errorMsg);
    }

    /**
     * AP-fork: true for an error meaning the stream the command referred to was already closed server
     * side - see {@link #ALREADY_CLOSED_STREAM_ERRORS}.
     *
     * @param errorMsg error string from the server, or null
     * @return true when there is nothing left to stop
     */
    public static boolean isAlreadyClosedStreamError(String errorMsg)
    {
        return errorMsg != null && ALREADY_CLOSED_STREAM_ERRORS.contains(errorMsg);
    }

    /**
     * Extra pause before retrying after a transient stream error. Configured pause/guard times still apply.
     */
    public static int getStreamRetryBackoffMs(String errorMsg)
    {
        if("channel busy".equals(errorMsg))
        {
            return CHANNEL_BUSY_BACKOFF_MS;
        }

        if("audio data sent too fast".equals(errorMsg))
        {
            return SENT_TOO_FAST_BACKOFF_MS;
        }

        return 0;
    }
}
