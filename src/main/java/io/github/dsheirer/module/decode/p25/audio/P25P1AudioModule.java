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
package io.github.dsheirer.module.decode.p25.audio;

import io.github.dsheirer.alias.AliasList;
import io.github.dsheirer.audio.AudioSegment;
import io.github.dsheirer.audio.codec.mbe.ImbeAudioModule;
import io.github.dsheirer.audio.squelch.SquelchState;
import io.github.dsheirer.audio.squelch.SquelchStateEvent;
import io.github.dsheirer.dsp.filter.equalizer.GraphicEqualizer;
import io.github.dsheirer.dsp.gain.NonClippingGain;
import io.github.dsheirer.identifier.Form;
import io.github.dsheirer.identifier.Identifier;
import io.github.dsheirer.identifier.IdentifierClass;
import io.github.dsheirer.identifier.Role;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.module.decode.config.AccessCodeFilter;
import io.github.dsheirer.module.decode.p25.phase1.P25P1DataUnitID;
import io.github.dsheirer.module.decode.p25.phase1.P25P1NacGate;
import io.github.dsheirer.module.decode.p25.phase1.message.P25P1Message;
import io.github.dsheirer.module.decode.p25.phase1.message.hdu.HDUMessage;
import io.github.dsheirer.module.decode.p25.phase1.message.lc.LinkControlWord;
import io.github.dsheirer.module.decode.p25.phase1.message.ldu.EncryptionSyncParameters;
import io.github.dsheirer.module.decode.p25.phase1.message.ldu.LDU1Message;
import io.github.dsheirer.module.decode.p25.phase1.message.ldu.LDU2Message;
import io.github.dsheirer.module.decode.p25.phase1.message.ldu.LDUMessage;
import io.github.dsheirer.module.decode.p25.reference.Encryption;
import io.github.dsheirer.settings.Settings;
import io.github.dsheirer.sample.Listener;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import jmbe.frame.CorrectedIMBEFrame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class P25P1AudioModule extends ImbeAudioModule
{
    private final static Logger mLog = LoggerFactory.getLogger(P25P1AudioModule.class);
    private boolean mEncryptedCall = false;
    private boolean mEncryptedCallStateEstablished = false;
    //AP-fork (ap-17): an unknown algorithm ID mutes the call only once the same ID arrives twice in a row
    private int mPendingUnknownAlgorithmId = -1;
    private int mUnknownAlgorithmLdu2Count = 0;
    static final int UNKNOWN_ALGORITHM_GIVE_UP_LDU2 = 3;
    private Object mTalker;

    private SquelchStateListener mSquelchStateListener = new SquelchStateListener();
    private NonClippingGain mGain = new NonClippingGain(5.0f, 0.95f);
    private volatile GraphicEqualizer mGraphicEQ;
    private List<LDUMessage> mCachedLDUMessages = new ArrayList<>();
    private P25P1NacGate mNacGate = new P25P1NacGate(null);

    /**
     * AP-fork (1.1.0-ap-8): filler frames that are held until the next voice frame or the end of the transmission
     * decides them.  A radio that is unkeyed part way through a voice data unit sends the rest of it as filler (see
     * P25P1VoiceFiller), which the codec played as up to 60 ms of the last sound repeated and then noise, at the end
     * of about one transmission in three.  Filler that ends a transmission is now dropped: it is not synthesized and
     * is not counted in the voice frame errors.  Filler that voice follows is a lost frame in the middle of speech
     * and is synthesized as before, in its place, so the timing of the speech is unchanged.  Touched from the
     * same calls as the cached LDU messages.
     */
    private final List<HeldFrame> mHeldFillerFrames = new ArrayList<>();

    /**
     * AP-fork (1.1.0-ap-8): the most filler frames to hold, 1 second.  Held frames are released by the next voice
     * frame, a terminator, a header, a talker change, the squelch or the idle close.  This bounds the list on a
     * channel that sends filler without any of those; the oldest frames are dropped.
     */
    static final int MAXIMUM_HELD_FILLER_FRAMES = 50;

    private record HeldFrame(byte[] frame, CorrectedIMBEFrame correctedFrame) {}

    /**
     * AP-fork: algorithm IDs already reported by warnIfUnknownAlgorithm(), so a fully encrypted talkgroup
     * logs one line rather than one per call.  Touched only from the message-processing thread.
     */
    private final Set<Integer> mReportedUnknownAlgorithms = new HashSet<>();

    /**
     * AP-fork: milliseconds without IMBE audio after which a call is closed here rather than waiting for the channel
     * state to end it.  A P25 Phase 1 call ends when the channel state leaves CALL, which needs a decoded HDU, LDU1
     * link control or LDU2 encryption sync to have put it there.  This module decodes voice from LDUs regardless, so
     * a weak transmission whose voice survives but whose signalling does not opens a segment that nothing closes
     * until a later call on the channel ends - and that later call's audio goes into it.
     *
     * Somerville 2026-10-19..21: 58 calls closed 20 s to 9.4 h after their audio ended (Medford, Watertown, Chelsea,
     * Winthrop, Revere, Arlington, Malden Police - all P25 Phase 1 conventional).  Audubon 2026-10-20: 14, including
     * Woburn Police open from 22:34 to 06:51 with every transmission of the night merged into one 321 s recording.
     * Medford 10-20 11:32:45: a 0.5 s fragment held its Zello stream open until the watchdog stopped it, then took the
     * first second of the next transmission, which the Zello vault does not have.
     *
     * Voice arrives every 180 ms while a radio is keyed, and a normal call is closed by the 1.2 s channel fade, so
     * 2 s without audio (plus any configured audio hangtime) only fires on calls the channel state did not end.
     */
    private static final long IDLE_CLOSE_MS = 2000;

    /**
     * AP-fork: true while the channel state has this call open (UNSQUELCH seen, SQUELCH not yet), for the idle-close
     * log line.  Written by the squelch listener, read by the idle close.
     */
    private volatile boolean mCallStateOpen = false;

    /**
     * AP-fork: set by the idle close, consumed on the message-processing thread.  The call-end that normally resets
     * the encryption state and the LDU cache never came, so the next transmission must establish its own.
     */
    private volatile boolean mResetCallStatePending = false;

    /**
     * AP-fork (ap-15.9.31): measurement only.  Conventional P25 channels have gone silent for hours while the
     * signal was strong and decodable (Daly Methuen Police, Salisbury NH State Police, 2026-10-25) and nothing was
     * logged.  Every HEALTH_INTERVAL_MINUTES each P25 Phase 1 audio module logs what reached it and what it did
     * with it, so a silent stretch shows whether messages stopped arriving, voice frames arrived but were dropped
     * (encrypted / never established), or the channel held a call open.
     */
    private static final long HEALTH_INTERVAL_MINUTES = 10;
    private final AtomicLong mHealthMessages = new AtomicLong();
    private final AtomicLong mHealthHdu = new AtomicLong();
    private final AtomicLong mHealthLdu1 = new AtomicLong();
    private final AtomicLong mHealthLdu2 = new AtomicLong();
    private final AtomicLong mHealthOther = new AtomicLong();
    private final AtomicLong mHealthLduPlayed = new AtomicLong();
    private final AtomicLong mHealthLduEncrypted = new AtomicLong();
    private final AtomicLong mHealthLduCached = new AtomicLong();
    private final AtomicLong mHealthFillerDropped = new AtomicLong();
    private final AtomicLong mHealthFillerPlayed = new AtomicLong();
    private final AtomicLong mHealthCallsEncrypted = new AtomicLong();
    private final AtomicLong mHealthUnsquelch = new AtomicLong();
    private final AtomicLong mHealthSquelch = new AtomicLong();
    private volatile long mHealthLastMessageMs;
    private volatile long mHealthLastLduMs;
    private volatile long mHealthLastSquelchEventMs;
    private volatile int mHealthLastAlgorithm = -1;
    private volatile ScheduledFuture<?> mHealthLog;
    private volatile String mHealthChannel;

    public P25P1AudioModule(Settings settings, AliasList aliasList)
    {
        super(settings, aliasList);
        setIdleCloseMs(IDLE_CLOSE_MS);
    }

    /**
     * AP-fork: logs a call closed for lack of audio and asks the message thread to reset the per-call state.
     */
    @Override
    protected void onIdleClose(AudioSegment segment, long openMs, long idleMs, long audioMs)
    {
        mResetCallStatePending = true;

        Identifier channel = null;
        Identifier to = null;

        try
        {
            channel = getIdentifierCollection().getIdentifier(IdentifierClass.CONFIGURATION, Form.CHANNEL, Role.ANY);
            to = segment.getIdentifierCollection() != null ? segment.getIdentifierCollection().getToIdentifier() : null;
        }
        catch(Exception e)
        {
            //Identifiers are for the log line only
        }

        //AP-fork (1.0.0-ap-7): DEBUG - per-call detail, written when its Diagnostics category is on
        mLog.debug("P25 Phase 1 call on [{}] to [{}] closed after {} ms without audio - {} - open {} ms with {} ms of " +
                "audio", channel, to, idleMs, mCallStateOpen ? "the channel had the call open but had not ended it" :
                "the channel never registered the call (no decoded header, link control or encryption sync)",
                openMs, audioMs);
    }

    /**
     * Configures the 10-band graphic equalizer for this audio module.
     *
     * @param enabled true to enable the EQ
     * @param bandGains array of 10 gain values in dB (-12 to +12)
     */
    public void setGraphicEQ(boolean enabled, double[] bandGains)
    {
        // IMBE audio is decoded at 8 kHz
        mGraphicEQ = new GraphicEqualizer(8000.0);
        mGraphicEQ.setEnabled(enabled);

        if(bandGains != null)
        {
            mGraphicEQ.setBandGains(bandGains);
        }

        mLog.debug("P25P1AudioModule graphic EQ configured: enabled={} gains={}",
            enabled, bandGains != null ? java.util.Arrays.toString(bandGains) : "null");
    }

    /**
     * Sets the Network Access Code (NAC) filter for the audio path.  The audio module receives the decoded message
     * stream in parallel with the decoder state, so the decoder state's NAC filter does not gate audio: without this
     * filter, voice frames from a co-channel transmitter with a different NAC would be decoded into the call audio.
     * @param nacFilter to apply, or null to pass all audio.
     */
    public void setNacFilter(AccessCodeFilter nacFilter)
    {
        mNacGate = new P25P1NacGate(nacFilter);
    }

    @Override
    protected int getTimeslot()
    {
        return 0;
    }

    @Override
    public Listener<SquelchStateEvent> getSquelchStateListener()
    {
        return mSquelchStateListener;
    }

    @Override
    public void reset()
    {
        endTransmission();
        getIdentifierCollection().clear();
        mNacGate.reset();
    }

    @Override
    public void start()
    {
        if(mHealthLog == null)
        {
            mHealthLog = io.github.dsheirer.util.ThreadPool.SCHEDULED.scheduleAtFixedRate(this::logHealth,
                HEALTH_INTERVAL_MINUTES, HEALTH_INTERVAL_MINUTES, TimeUnit.MINUTES);
        }
    }

    @Override
    public void stop()
    {
        ScheduledFuture<?> healthLog = mHealthLog;

        if(healthLog != null)
        {
            healthLog.cancel(false);
            mHealthLog = null;
        }

        super.stop();
    }

    /**
     * AP-fork (ap-15.9.31): one line per interval describing what this channel received and did.  Measurement only.
     */
    private void logHealth()
    {
        try
        {
            long now = System.currentTimeMillis();
            Identifier channel = getIdentifierCollection().getIdentifier(IdentifierClass.CONFIGURATION, Form.CHANNEL,
                Role.ANY);
            Identifier frequency = getIdentifierCollection().getIdentifier(IdentifierClass.CONFIGURATION,
                Form.CHANNEL_FREQUENCY, Role.ANY);

            //The identifier collection is cleared on reset - keep the last name seen so every line is attributable
            if(channel != null)
            {
                mHealthChannel = channel + (frequency != null ? " " + frequency : "");
            }

            Object label = mHealthChannel != null ? mHealthChannel : "channel " + System.identityHashCode(this);

            mLog.info("P25 Phase 1 health on [{}] last {} min: messages={} (HDU {}, LDU1 {}, LDU2 {}, other {}); " +
                    "voice LDUs played={} dropped-encrypted={} held-awaiting-encryption-state={}; filler frames " +
                    "dropped={} played={}; calls marked " +
                    "encrypted={}{}; call starts={} ends={}; now: call open={}, encryption state {}{}, {} LDUs held; " +
                    "last message {}, last LDU {}, last call start/end {}",
                label, HEALTH_INTERVAL_MINUTES, mHealthMessages.getAndSet(0), mHealthHdu.getAndSet(0),
                mHealthLdu1.getAndSet(0), mHealthLdu2.getAndSet(0), mHealthOther.getAndSet(0),
                mHealthLduPlayed.getAndSet(0), mHealthLduEncrypted.getAndSet(0), mHealthLduCached.getAndSet(0),
                mHealthFillerDropped.getAndSet(0), mHealthFillerPlayed.getAndSet(0),
                mHealthCallsEncrypted.getAndSet(0),
                mHealthLastAlgorithm >= 0 ? " (last algorithm 0x" + String.format("%02X", mHealthLastAlgorithm) + ")" : "",
                mHealthUnsquelch.getAndSet(0), mHealthSquelch.getAndSet(0), mCallStateOpen,
                mEncryptedCallStateEstablished ? "ESTABLISHED" : "not established",
                mEncryptedCallStateEstablished ? (mEncryptedCall ? " as ENCRYPTED" : " as clear") : "",
                mCachedLDUMessages.size(), ago(now, mHealthLastMessageMs), ago(now, mHealthLastLduMs),
                ago(now, mHealthLastSquelchEventMs));
        }
        catch(Exception e)
        {
            mLog.debug("P25 health log failed", e);
        }
    }

    private static String ago(long now, long then)
    {
        return then <= 0 ? "never" : ((now - then) / 1000) + " s ago";
    }

    /**
     * Processes call header (HDU) and voice frame (LDU1/LDU2) messages to decode audio and to determine the
     * encrypted audio status of each transmission. Only the HDU and LDU2 messages convey encrypted audio status, and
     * the most recent one decides. If an LDU1 message is received before the encrypted audio status is known (ie
     * without the HDU), then the LDU1 message is cached until the next LDU2 message determines the status. Both the
     * LDU1 and the LDU2 message are then processed for audio if the transmission is unencrypted.
     *
     * A transmission ends with a terminator (TDU or TDULC), with an HDU that starts the next transmission, or with a
     * different talking radio in the LDU1 link control, so that a missed terminator doesn't carry the encrypted audio
     * status over to the next transmission.
     */
    public void receive(IMessage message)
    {
        //NAC filter: drop header and voice frames from co-channel transmitters with a non-matching NAC
        if(message instanceof P25P1Message && !mNacGate.passes(message))
        {
            return;
        }

        //AP-fork (ap-15.9.31): health counters - measurement only
        mHealthMessages.incrementAndGet();
        mHealthLastMessageMs = System.currentTimeMillis();

        if(message instanceof HDUMessage)
        {
            mHealthHdu.incrementAndGet();
        }
        else if(message instanceof LDU1Message)
        {
            mHealthLdu1.incrementAndGet();
            mHealthLastLduMs = mHealthLastMessageMs;
        }
        else if(message instanceof LDU2Message)
        {
            mHealthLdu2.incrementAndGet();
            mHealthLastLduMs = mHealthLastMessageMs;
        }
        else
        {
            mHealthOther.incrementAndGet();
        }

        if(mResetCallStatePending)
        {
            mResetCallStatePending = false;
            mEncryptedCallStateEstablished = false;
            mEncryptedCall = false;
            mPendingUnknownAlgorithmId = -1;
            mUnknownAlgorithmLdu2Count = 0;
            mCachedLDUMessages.clear();
            dropHeldFillerFrames();
            mTalker = null;
        }

        if(hasAudioCodec())
        {
            if(message instanceof HDUMessage hdu)
            {
                if(hdu.isValid())
                {
                    endTransmission();
                    mEncryptedCallStateEstablished = true;
                    mEncryptedCall = hdu.getHeaderData().isEncryptedAudio();
                    countEncryption(hdu.getHeaderData().getAlgorithmId());
                    warnIfUnknownAlgorithm(hdu.getHeaderData().getEncryption(),
                        hdu.getHeaderData().getAlgorithmId(), "HDU");
                }
            }
            else if(message instanceof LDU1Message ldu1)
            {
                updateTalker(ldu1.getLinkControlWord());

                if(mEncryptedCallStateEstablished)
                {
                    processAudio(ldu1);
                }
                else
                {
                    //Cache the LDU1 until the next LDU2 determines the encrypted audio status
                    mCachedLDUMessages.add(ldu1);
                    mHealthLduCached.incrementAndGet();
                }
            }
            else if(message instanceof LDU2Message ldu2)
            {
                EncryptionSyncParameters esp = ldu2.getEncryptionSyncParameters();

                if(esp != null && esp.isValid())
                {
                    int algorithmId = esp.getAlgorithmId();

                    //AP-fork (ap-17): an unknown algorithm ID takes effect only once it repeats.  Upstream #2866 reads
                    //every LDU2 of a transmission, so this also keeps a single mis-decoded LDU2 from muting the
                    //middle of a clear transmission.
                    if(acceptEncryptionState(Encryption.fromValue(algorithmId), algorithmId))
                    {
                        boolean changed = !mEncryptedCallStateEstablished || mEncryptedCall != esp.isEncryptedAudio();
                        mEncryptedCallStateEstablished = true;
                        mEncryptedCall = esp.isEncryptedAudio();

                        if(changed)
                        {
                            countEncryption(algorithmId);
                        }

                        warnIfUnknownAlgorithm(Encryption.fromValue(algorithmId), algorithmId, "LDU2");
                    }
                }

                if(mEncryptedCallStateEstablished)
                {
                    for(LDUMessage cachedLdu : mCachedLDUMessages)
                    {
                        processAudio(cachedLdu);
                    }

                    mCachedLDUMessages.clear();
                    processAudio(ldu2);
                }
                else
                {
                    mCachedLDUMessages.add(ldu2);
                    mHealthLduCached.incrementAndGet();
                }
            }
            else if(message instanceof P25P1Message p1 &&
                    (p1.getDUID() == P25P1DataUnitID.TERMINATOR_DATA_UNIT ||
                     p1.getDUID() == P25P1DataUnitID.TERMINATOR_DATA_UNIT_LINK_CONTROL))
            {
                endTransmission();
            }
        }
    }

    /**
     * AP-fork (ap-17): decides whether an LDU2's encryption parameters set the call's encryption state.  A known
     * algorithm (or unencrypted) always does.  An unknown algorithm ID only does once the same ID arrives in two
     * LDU2s in a row - a real encrypted talkgroup repeats its ID in every LDU2, while a bit error produces a one-off
     * value.  Denmark 2026-11-21 21:15, talkgroup 711 on 171.975 MHz: one LDU2 decoded as algorithm ID 8, unknown
     * (unencrypted is 0x80), and muted part of a clear call.  A call whose first LDU2s keep giving unknown IDs that
     * don't repeat is treated as encrypted after UNKNOWN_ALGORITHM_GIVE_UP_LDU2 of them, so the cached voice frames
     * aren't held indefinitely.
     * @return true when the LDU2 sets the call's encryption state
     */
    private boolean acceptEncryptionState(Encryption encryption, int algorithmId)
    {
        if(encryption != Encryption.UNKNOWN)
        {
            mPendingUnknownAlgorithmId = -1;
            mUnknownAlgorithmLdu2Count = 0;
            return true;
        }

        mUnknownAlgorithmLdu2Count++;

        if(mPendingUnknownAlgorithmId == algorithmId || mUnknownAlgorithmLdu2Count >= UNKNOWN_ALGORITHM_GIVE_UP_LDU2)
        {
            return true;
        }

        mPendingUnknownAlgorithmId = algorithmId;
        mLog.info("P25 Phase 1 LDU2 carries unknown encryption algorithm ID {} (0x{}) once - not muting until it " +
            "repeats (likely a bit error).  Talkgroup(s): {}", algorithmId, String.format("%02X", algorithmId & 0xFF),
            getIdentifierCollection().getIdentifiers());
        return false;
    }

    /**
     * AP-fork: reports an algorithm ID that does not map onto a known {@link Encryption} entry.
     *
     * Encryption.fromValue() collapses every unrecognised 8-bit algorithm ID to Encryption.UNKNOWN, and
     * isEncryptedAudio() treats UNKNOWN as encrypted, so processAudio() drops every IMBE frame for the call.
     * Muting on an ID we cannot identify is the right default - decoding an actually-encrypted call would
     * produce noise - but until now the mute left no trace at all: a channel would simply go silent with
     * nothing in the log saying why, and there was no way to tell a genuinely encrypted talkgroup from a
     * mis-decoded header.
     *
     * The two cases look different in the log.  A real encrypted system repeats one ID, call after call, on
     * the same talkgroups.  A decode error produces scattered one-off values - and a talkgroup that reports
     * several different unknown IDs is almost certainly a marginal signal rather than an encrypted one.
     *
     * Logged at WARN once per distinct algorithm ID per audio module, so a fully encrypted talkgroup costs
     * one line rather than one per call.
     *
     * @param encryption as resolved from the algorithm ID
     * @param algorithmId raw 8-bit value carried in the message
     * @param source message type the value came from, for the log line
     */
    private void warnIfUnknownAlgorithm(Encryption encryption, int algorithmId, String source)
    {
        if(encryption == Encryption.UNKNOWN && mReportedUnknownAlgorithms.add(algorithmId))
        {
            mLog.warn("P25 Phase 1 {} carries unknown encryption algorithm ID {} (0x{}) - audio is muted for " +
                "this call because an unrecognised algorithm is assumed encrypted.  A repeating ID on the same " +
                "talkgroup is a real encrypted system; scattered one-off IDs indicate a marginal signal and a " +
                "mis-decoded header. Talkgroup(s): {}", source, algorithmId,
                String.format("%02X", algorithmId & 0xFF), getIdentifierCollection().getIdentifiers());
        }
    }

    /**
     * Ends the current transmission when the link control identifies a different talking radio.  The new talker's
     * audio then waits for its first valid LDU2 encryption sync, as for any transmission without an HDU.
     * @param lcw from an LDU1, or null
     */
    private void updateTalker(LinkControlWord lcw)
    {
        Identifier radio = lcw != null ? lcw.getChannelUserRadio() : null;

        if(radio != null)
        {
            if(mTalker != null && !mTalker.equals(radio.getValue()))
            {
                endTransmission();
            }

            mTalker = radio.getValue();
        }
    }

    /**
     * Ends the current transmission: closes the audio segment and resets the encrypted audio status for the next
     * transmission.
     */
    private void endTransmission()
    {
        dropHeldFillerFrames();
        closeAudioSegment();
        mEncryptedCallStateEstablished = false;
        mEncryptedCall = false;
        mPendingUnknownAlgorithmId = -1;
        mUnknownAlgorithmLdu2Count = 0;
        mCachedLDUMessages.clear();
        mTalker = null;
    }

    /**
     * Processes an audio packet by decoding the IMBE audio frames and rebroadcasting them as PCM audio packets.
     */
    private void countEncryption(int algorithmId)
    {
        if(mEncryptedCall)
        {
            mHealthCallsEncrypted.incrementAndGet();
            mHealthLastAlgorithm = algorithmId & 0xFF;
        }
    }

    private void processAudio(LDUMessage ldu)
    {
        if(mEncryptedCall)
        {
            mHealthLduEncrypted.incrementAndGet();
        }
        else
        {
            mHealthLduPlayed.incrementAndGet();
        }

        if(!mEncryptedCall)
        {
            List<byte[]> frames = ldu.getIMBEFrames();

            //Frames are error corrected for the voice quality measure.  A JMBE library (version 3+) also synthesizes
            //audio from the corrected frames.
            List<CorrectedIMBEFrame> correctedFrames = ldu.getCorrectedIMBEFrames();

            for(int x = 0; x < frames.size(); x++)
            {
                if(P25P1VoiceFiller.isFiller(frames.get(x)))
                {
                    //AP-fork (1.1.0-ap-8): held until the next voice frame or the end of the transmission decides it
                    if(mHeldFillerFrames.size() >= MAXIMUM_HELD_FILLER_FRAMES)
                    {
                        mHeldFillerFrames.remove(0);
                        mHealthFillerDropped.incrementAndGet();
                    }

                    mHeldFillerFrames.add(new HeldFrame(frames.get(x), correctedFrames.get(x)));
                }
                else
                {
                    //Voice follows the held filler: the filler is lost frames within speech, played as before
                    for(HeldFrame held : mHeldFillerFrames)
                    {
                        processFrame(held.frame(), held.correctedFrame());
                        mHealthFillerPlayed.incrementAndGet();
                    }

                    mHeldFillerFrames.clear();
                    processFrame(frames.get(x), correctedFrames.get(x));
                }
            }
        }
        else
        {
            //Encrypted audio processing not implemented
        }
    }

    /**
     * Synthesizes the voice frame and adds the audio and the frame's bit errors to the audio segment.
     */
    private void processFrame(byte[] frame, CorrectedIMBEFrame correctedFrame)
    {
        float[] audio = getAudio(frame, correctedFrame);

        //JMBE 2.x applies its own AGC - the legacy 5x gain on top of it clips (upstream #2489)
        if(!hasLibraryGainControl())
        {
            audio = mGain.apply(audio);
        }

        GraphicEqualizer eq = mGraphicEQ;
        if(eq != null && eq.isEnabled())
        {
            eq.process(audio);
        }

        addAudio(audio);
        addVoiceFrameErrors(correctedFrame.getErrors()[0]);
    }

    /**
     * AP-fork (1.1.0-ap-8): drops the held filler frames at the end of a transmission.
     */
    private void dropHeldFillerFrames()
    {
        if(!mHeldFillerFrames.isEmpty())
        {
            mHealthFillerDropped.addAndGet(mHeldFillerFrames.size());
            mHeldFillerFrames.clear();
        }
    }

    /**
     * Wrapper for squelch state to process end of call actions.  At call end the encrypted call state established
     * flag is reset so that the encrypted audio state for the next call can be properly detected and we send an
     * END audio packet so that downstream processors like the audio recorder can properly close out a call sequence.
     */
    public class SquelchStateListener implements Listener<SquelchStateEvent>
    {
        @Override
        public void receive(SquelchStateEvent event)
        {
            mHealthLastSquelchEventMs = System.currentTimeMillis();

            if(event.getSquelchState() == SquelchState.UNSQUELCH)
            {
                mHealthUnsquelch.incrementAndGet();
                mCallStateOpen = true;
            }
            else if(event.getSquelchState() == SquelchState.SQUELCH)
            {
                mHealthSquelch.incrementAndGet();
                mCallStateOpen = false;
                endTransmission();
            }
        }
    }
}