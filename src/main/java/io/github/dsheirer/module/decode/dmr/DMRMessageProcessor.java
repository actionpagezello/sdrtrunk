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
package io.github.dsheirer.module.decode.dmr;

import io.github.dsheirer.module.decode.dmr.channel.DMRAbsoluteChannel;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.standard.announcement.AnnounceChannelFrequency;
import io.github.dsheirer.edac.CRCDMR;
import io.github.dsheirer.identifier.ITimeslotDependentIdentifier;
import io.github.dsheirer.identifier.Identifier;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.message.SyncLossMessage;
import io.github.dsheirer.module.decode.dmr.channel.DMRChannel;
import io.github.dsheirer.module.decode.dmr.channel.ITimeslotFrequencyReceiver;
import io.github.dsheirer.module.decode.dmr.channel.TimeslotFrequency;
import io.github.dsheirer.module.decode.dmr.identifier.DMRTalkgroup;
import io.github.dsheirer.module.decode.dmr.message.CACH;
import io.github.dsheirer.module.decode.dmr.message.DMRBurst;
import io.github.dsheirer.module.decode.dmr.message.data.DataMessage;
import io.github.dsheirer.module.decode.dmr.message.data.DataMessageWithLinkControl;
import io.github.dsheirer.module.decode.dmr.message.data.IDLEMessage;
import io.github.dsheirer.module.decode.dmr.message.data.block.DataBlock;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.CSBKMessage;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.motorola.CapacityMaxAdvantageModeVoiceChannelUpdate;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.motorola.CapacityMaxOpenModeVoiceChannelUpdate;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.motorola.ConnectPlusDataChannelGrant;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.motorola.ConnectPlusVoiceChannelUser;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.standard.Aloha;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.standard.Preamble;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.standard.announcement.Announcement;
import io.github.dsheirer.module.decode.dmr.message.data.csbk.standard.grant.ChannelGrant;
import io.github.dsheirer.module.decode.dmr.message.data.header.DataHeader;
import io.github.dsheirer.module.decode.dmr.message.data.header.MBCHeader;
import io.github.dsheirer.module.decode.dmr.message.data.header.PacketSequenceHeader;
import io.github.dsheirer.module.decode.dmr.message.data.header.ProprietaryDataHeader;
import io.github.dsheirer.module.decode.dmr.message.data.header.UDTHeader;
import io.github.dsheirer.module.decode.dmr.message.data.lc.full.FLCAssembler;
import io.github.dsheirer.module.decode.dmr.message.data.lc.full.FullLCMessage;
import io.github.dsheirer.module.decode.dmr.message.data.lc.full.TalkerAliasAssembler;
import io.github.dsheirer.module.decode.dmr.message.data.lc.shorty.SLCAssembler;
import io.github.dsheirer.module.decode.dmr.message.data.lc.shorty.ShortLCMessage;
import io.github.dsheirer.module.decode.dmr.message.data.mbc.MBCAssembler;
import io.github.dsheirer.module.decode.dmr.message.data.mbc.MBCContinuationBlock;
import io.github.dsheirer.module.decode.dmr.message.data.packet.PacketSequenceAssembler;
import io.github.dsheirer.module.decode.dmr.message.data.terminator.Terminator;
import io.github.dsheirer.module.decode.dmr.message.voice.VoiceAMessage;
import io.github.dsheirer.module.decode.dmr.message.voice.VoiceEMBMessage;
import io.github.dsheirer.module.decode.dmr.message.voice.VoiceMessage;
import io.github.dsheirer.module.decode.dmr.message.voice.VoiceSuperFrameProcessor;
import io.github.dsheirer.sample.Listener;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Processes DMR messages and performs re-assembly of link control fragments
 */
public class DMRMessageProcessor implements Listener<IMessage>
{
    private final static Logger mLog = LoggerFactory.getLogger(DMRMessageProcessor.class);
    private final DecodeConfigDMR mConfigDMR;
    private final VoiceSuperFrameProcessor mSuperFrameProcessor1 = new VoiceSuperFrameProcessor();
    private final VoiceSuperFrameProcessor mSuperFrameProcessor2 = new VoiceSuperFrameProcessor();
    private final FLCAssembler mFLCAssemblerTimeslot1;
    private final FLCAssembler mFLCAssemblerTimeslot2;
    private final MBCAssembler mMBCAssembler;
    private final PacketSequenceAssembler mPacketSequenceAssembler;
    private final SLCAssembler mSLCAssembler = new SLCAssembler();
    private final TalkerAliasAssembler mTalkerAliasAssembler = new TalkerAliasAssembler();
    private Listener<IMessage> mMessageListener;
    private final Map<Integer,TimeslotFrequency> mTimeslotFrequencyMap = new TreeMap<>();
    private final DMRCrcMaskManager mCrcMaskManager;

    /**
     * Constructs an instance
     * @param config for the DMR decoder
     * @param crcMaskManager for message error detection and correction.
     */
    public DMRMessageProcessor(DecodeConfigDMR config, DMRCrcMaskManager crcMaskManager)
    {
        mConfigDMR = config;
        mCrcMaskManager = crcMaskManager;
        mMBCAssembler = new MBCAssembler(crcMaskManager.isIgnoreCRCChecksums());
        mFLCAssemblerTimeslot1 = new FLCAssembler(1, crcMaskManager);
        mFLCAssemblerTimeslot2 = new FLCAssembler(2, crcMaskManager);

        for(TimeslotFrequency timeslotFrequency: config.getTimeslotMap())
        {
            mTimeslotFrequencyMap.put(timeslotFrequency.getNumber(), timeslotFrequency);
        }

        mPacketSequenceAssembler = new PacketSequenceAssembler();
    }

    /**
     * Indicates if the message is valid or if the Ignore CRC Checksums feature is enabled.
     *
     * @param message to check
     * @return true if ignore CRC checksums or if the message is valid.
     */
    private boolean isValid(IMessage message)
    {
        return mCrcMaskManager.isIgnoreCRCChecksums() || message.isValid();
    }

    //Color code filter: once 3 consecutive valid data bursts carry the same color code, valid data bursts with a
    //different color code are discarded until 5 consecutive valid data bursts establish a new one.  A repeater uses
    //one color code for both timeslots, and bursts framed from noise often have no timeslot yet (0), so the color code
    //is tracked per channel.
    private static final int COLOR_CODE_ESTABLISH_COUNT = 3;
    private static final int COLOR_CODE_CHANGE_COUNT = 5;
    private boolean mColorCodeFilterEnabled = false;
    private int mEstablishedColorCode = -1;
    private int mCandidateColorCode = -1;
    private int mCandidateColorCodeCount = 0;

    /**
     * Enables the color code filter for conventional and control channels.  The new DMR decoder (upstream #2517) uses
     * lower sync thresholds, so it frames more bursts from noise and about 1 per minute of those passes its CRC by
     * chance (Salem State Police, Audubon: 18 - 23 versus 0 - 3 with 15.10.3 in 12 - 19 minute replays).  Each carries
     * a random color code and produced garbage SMS and data packets, a false emergency group call and false channel
     * grants.  Not used on traffic channels, which follow calls across frequencies.
     * @param enabled true to filter
     */
    public void setColorCodeFilterEnabled(boolean enabled)
    {
        mColorCodeFilterEnabled = enabled;
    }

    /**
     * Applies the color code filter to data bursts.  Only valid data bursts establish the color code.  Once it's
     * established, invalid data bursts with a different color code are discarded too: the packet assembler doesn't
     * check header validity, so CRC-failed headers framed from noise produced a "valid" data packet (Salem State
     * Police, Audubon, 15.10.6 first run: CC 10 headers with CRC errors became a valid defined short data packet).
     * @param message to check
     * @return true if the message should be discarded
     */
    private boolean isColorCodeMismatch(IMessage message)
    {
        if(!mColorCodeFilterEnabled || mCrcMaskManager.isIgnoreCRCChecksums() ||
           !(message instanceof DataMessage dataMessage) || !dataMessage.getSlotType().isValid())
        {
            return false;
        }

        int colorCode = dataMessage.getSlotType().getColorCode();

        if(!dataMessage.isValid())
        {
            return mEstablishedColorCode >= 0 && colorCode != mEstablishedColorCode;
        }

        if(colorCode == mEstablishedColorCode)
        {
            mCandidateColorCode = -1;
            mCandidateColorCodeCount = 0;
            return false;
        }

        if(colorCode == mCandidateColorCode)
        {
            mCandidateColorCodeCount++;
        }
        else
        {
            mCandidateColorCode = colorCode;
            mCandidateColorCodeCount = 1;
        }

        int required = mEstablishedColorCode < 0 ? COLOR_CODE_ESTABLISH_COUNT : COLOR_CODE_CHANGE_COUNT;

        if(mCandidateColorCodeCount >= required)
        {
            mEstablishedColorCode = colorCode;
            mCandidateColorCode = -1;
            mCandidateColorCodeCount = 0;
            return false;
        }

        return mEstablishedColorCode >= 0;
    }

    /**
     * Holds a voice frame A (the first burst of a voice super frame) per timeslot until the next burst on that timeslot
     * confirms it with a voice frame B.  Voice frame A is the only voice burst with a sync pattern and it carries no
     * error detection, so a false sync detection in noise produces a voice frame A that is otherwise indistinguishable
     * from a real one.  Each one started a call with no radio ID (about 2 per minute on Salem State Police, Audubon).
     * A voice frame A that isn't followed by a voice frame B on the same timeslot is discarded.  Indexed by timeslot:
     * 0 (not yet known), 1 and 2.
     */
    private final VoiceAMessage[] mPendingVoiceA = new VoiceAMessage[3];

    /**
     * Primary message processing
     */
    @Override
    public void receive(IMessage message)
    {
        if(message == null)
        {
            return;
        }

        if(isColorCodeMismatch(message))
        {
            return;
        }

        if(message instanceof SyncLossMessage)
        {
            mPendingVoiceA[0] = null;
            mPendingVoiceA[1] = null;
            mPendingVoiceA[2] = null;
        }
        else if(message instanceof DMRBurst burst && burst.getTimeslot() >= 0 && burst.getTimeslot() <= 2)
        {
            int index = burst.getTimeslot();
            VoiceAMessage pending = mPendingVoiceA[index];
            mPendingVoiceA[index] = null;

            //A voice frame A with an unknown timeslot (0) is confirmed by the next burst on either timeslot, since that
            //burst's CACH may establish the timeslot.
            VoiceAMessage pendingUnknown = null;

            if(index != 0)
            {
                pendingUnknown = mPendingVoiceA[0];
                mPendingVoiceA[0] = null;
            }

            if(message instanceof VoiceEMBMessage)
            {
                process(pendingUnknown);
                process(pending);
            }

            if(message instanceof VoiceAMessage voiceA)
            {
                mPendingVoiceA[index] = voiceA;
                return;
            }
        }

        process(message);
    }

    /**
     * Processes the message
     */
    private void process(IMessage message)
    {
        if(message == null)
        {
            return;
        }

        if(message instanceof SyncLossMessage)
        {
            mSLCAssembler.reset();
            mFLCAssemblerTimeslot1.reset();
            mFLCAssemblerTimeslot2.reset();
        }

        //Detect and correct messages employing an alternate CRC mask pattern (ie RAS) when ignore CRC is disabled
        if(message instanceof CSBKMessage csbk && !message.isValid())
        {
            int opcode = csbk.getOpcode().getValue();
            int residual = CRCDMR.calculateResidual(csbk.getMessage(), 0, 80);
            csbk.setValid(mCrcMaskManager.isValidCSBK(opcode, residual, csbk.getTimestamp()));
        }

        //Confirmed packet data blocks carry a CRC-9, checked once the packet sequence header identifies confirmed data
        if(message instanceof DataBlock dataBlock)
        {
            mPacketSequenceAssembler.checkCRC(dataBlock);
        }

        if(message instanceof FullLCMessage flc)
        {
            if(flc.getTimeslot() == 1)
            {
                mSuperFrameProcessor1.process(flc);
            }
            else
            {
                mSuperFrameProcessor2.process(flc);
            }
        }
        else if(message instanceof VoiceMessage voiceMessage)
        {
            if(voiceMessage.getTimeslot() == 1)
            {
                mSuperFrameProcessor1.process(voiceMessage);
            }
            else
            {
                mSuperFrameProcessor2.process(voiceMessage);
            }
        }
        else if(message instanceof DMRBurst dmrBurst && isValid(dmrBurst))
        {
            if(dmrBurst.getTimeslot() == 1)
            {
                mSuperFrameProcessor1.reset();
            }
            else
            {
                mSuperFrameProcessor2.reset();
            }
        }

        //Process data messages carrying a link control payload so that the LC payload can be processed/enriched
        if(message instanceof DataMessageWithLinkControl linkControlCarrier)
        {
            enrich(linkControlCarrier.getLCMessage());
        }

        //Enrich messages that carry DMR Logical Channel Numbers with LCN to frequency mappings
        enrich(message);

        //If this is an AnnounceChannelFrequency MBC CSBK, capture the OTA LCN-to-frequency mapping
        if(message instanceof AnnounceChannelFrequency acf && acf.isValid() && acf.hasAbsoluteChannelParameters())
        {
            updateTimeslotFrequency(acf.getAbsoluteChannelParameters().getChannel());
        }

        //Now that the message has been (potentially) enriched, dispatch it to the modules
        dispatch(message);

        //Extract the Full Link Control message fragment from the Voice with embedded signalling message.  The LCSS is
        //used even when the EMB is flagged invalid: the soft decision best estimate is usually correct and the
        //assembled message is validated by its own BPTC and checksum, while discarding these fragments loses valid
        //FLC messages on weak signals.
        if(message instanceof VoiceEMBMessage voice)
        {
            if(message.getTimeslot() == 1)
            {
                FullLCMessage flco = mFLCAssemblerTimeslot1.process(voice.getEMB().getLCSS(),
                    voice.getFLCFragment(), voice.getFLCFragmentSoftBits(), message.getTimestamp());
                receive(flco);
            }
            else
            {
                FullLCMessage flco = mFLCAssemblerTimeslot2.process(voice.getEMB().getLCSS(),
                    voice.getFLCFragment(), voice.getFLCFragmentSoftBits(), message.getTimestamp());
                receive(flco);
            }

            if(voice.hasCACH())
            {
                CACH cach = voice.getCACH();
                ShortLCMessage slco = mSLCAssembler.process(cach.getLCSS(), cach.getPayload(),
                    cach.getPayloadSoftBits(), message.getTimestamp());
                receive(slco);
            }
        }
        //Extract the Short Link Control message fragment from the DMR burst message when it has one
        else if(message instanceof DMRBurst dmrBurst)
        {
            if(dmrBurst.hasCACH())
            {
                CACH cach = dmrBurst.getCACH();
                ShortLCMessage slco = mSLCAssembler.process(cach.getLCSS(), cach.getPayload(),
                    cach.getPayloadSoftBits(), message.getTimestamp());
                receive(slco);
            }

            //Multi-Block CSBK Reassembly
            if(message instanceof MBCHeader)
            {
                mMBCAssembler.process((MBCHeader)message);
            }
            else if(message instanceof MBCContinuationBlock)
            {
                //Returns either a fully reassembled MultiCSBK or null
                receive(mMBCAssembler.process((MBCContinuationBlock)message));
            }
            else
            {
                mMBCAssembler.reset(message.getTimeslot());
            }

            //Packet Sequence Message Assembly ...
            if(message instanceof Preamble preamble)
            {
                mPacketSequenceAssembler.process(preamble);
            }
            else if(message instanceof PacketSequenceHeader header)
            {
                mPacketSequenceAssembler.process(header);
            }
            else if(message instanceof ProprietaryDataHeader header)
            {
                mPacketSequenceAssembler.process(header);
            }
            else if(message instanceof DataBlock dataBlock)
            {
                mPacketSequenceAssembler.process(dataBlock);
            }
            else if(message instanceof UDTHeader header)
            {
                mPacketSequenceAssembler.process(header);
            }
            //Any other data header (eg response or status) ends the current packet sequence so that the data blocks
            //that follow it are not appended to, or CRC checked as part of, the previous packet.
            else if(message instanceof DataHeader)
            {
                mPacketSequenceAssembler.dispatchPacketSequence(message.getTimeslot());
            }
            else if((message instanceof IDLEMessage || message instanceof Aloha || message instanceof Announcement) &&
                    message.getTimeslot() != 0)
            {
                mPacketSequenceAssembler.dispatchPacketSequence(message.getTimeslot());
            }

            //Reset talker alias assembler on Idle or Terminator
            if(isValid(message) && (message instanceof IDLEMessage || message instanceof Terminator))
            {
                mTalkerAliasAssembler.reset(message.getTimeslot());
            }
        }

        //Assemble Talker Alias from FLC message fragments (header & blocks 1-3)
        if(message instanceof FullLCMessage flc && flc.getOpcode().isTalkerAliasOpcode() && isValid(message))
        {
            dispatch(mTalkerAliasAssembler.process(flc));
        }
    }

    /**
     * Enrich messages that carry DMR Logical Channel Numbers with LCN to frequency mappings
     * @param message to be enriched
     */
    private void enrich(IMessage message)
    {
        if(message instanceof ITimeslotFrequencyReceiver receiver)
        {
            int[] lcns = receiver.getLogicalChannelNumbers();

            List<TimeslotFrequency> timeslotFrequencies = new ArrayList<>();

            for(int lcn: lcns)
            {
                if(mTimeslotFrequencyMap.containsKey(lcn))
                {
                    timeslotFrequencies.add(mTimeslotFrequencyMap.get(lcn));
                }
            }

            if(!timeslotFrequencies.isEmpty())
            {
                receiver.apply(timeslotFrequencies);
            }
        }
    }

    /**
     * Dispatches the non-null message to the registered listener
     */
    private void dispatch(IMessage message)
    {
        if(mMessageListener != null && message != null)
        {
            setIdentifierTimeslots(message);

            //Configure compressed talkgroups for the DMR talkgroup identifiers in the message.
            if(mConfigDMR.isUseCompressedTalkgroups())
            {
                try
                {
                    for(Identifier identifier: message.getIdentifiers())
                    {
                        if(identifier instanceof DMRTalkgroup talkgroup)
                        {
                            talkgroup.setCompressed(true);
                        }
                    }
                }
                catch(Exception e)
                {
                    mLog.error("Error applying compressed talkgroup setting to identifier in message: {} [{}]",
                            message, message.getClass());
                }
            }

            mMessageListener.receive(message);
        }
    }

    /**
     * Sets the timeslot on the message's timeslot dependent identifiers (DMR talkgroups) according to where the
     * identifier is used, so that aliases limited to a timeslot can be matched from the identifier alone.
     *
     * A channel grant is sent on the control channel's timeslot, but its talkgroup is used on the granted channel's
     * timeslot.  A Capacity Max channel update carries a talkgroup for each timeslot of the channel.  Identifiers in
     * all other messages are used on the message's timeslot (0 when the message isn't tied to a timeslot).
     *
     * @param message with identifiers
     */
    static void setIdentifierTimeslots(IMessage message)
    {
        try
        {
            if(message instanceof CapacityMaxOpenModeVoiceChannelUpdate update)
            {
                setTimeslot(update.getTalkgroupTS1(), 1);
                setTimeslot(update.getTalkgroupTS2(), 2);
                return;
            }

            if(message instanceof CapacityMaxAdvantageModeVoiceChannelUpdate update)
            {
                setTimeslot(update.getTalkgroupCH1TS1(), 1);
                setTimeslot(update.getTalkgroupCH1TS2(), 2);
                setTimeslot(update.getTalkgroupCH2TS1(), 1);
                setTimeslot(update.getTalkgroupCH2TS2(), 2);
                return;
            }

            int timeslot = message.getTimeslot();

            if(message instanceof ChannelGrant grant)
            {
                timeslot = getTimeslot(grant.getChannel());
            }
            else if(message instanceof ConnectPlusDataChannelGrant grant)
            {
                timeslot = getTimeslot(grant.getChannel());
            }
            else if(message instanceof ConnectPlusVoiceChannelUser user)
            {
                timeslot = getTimeslot(user.getChannel());
            }

            for(Identifier identifier: message.getIdentifiers())
            {
                setTimeslot(identifier, timeslot);
            }
        }
        catch(Exception e)
        {
            mLog.error("Error setting the timeslot on identifiers in message: {} [{}]", message, message.getClass());
        }
    }

    /**
     * Timeslot of the channel, or 0 when the channel is unknown.
     */
    private static int getTimeslot(DMRChannel channel)
    {
        return channel != null ? channel.getTimeslot() : 0;
    }

    /**
     * Sets the timeslot on the identifier when it's timeslot dependent.
     */
    private static void setTimeslot(Identifier identifier, int timeslot)
    {
        if(identifier instanceof ITimeslotDependentIdentifier timeslotDependentIdentifier)
        {
            timeslotDependentIdentifier.setTimeslot(timeslot);
        }
    }

    /**
     * Prepares for disposal
     */
    public void dispose()
    {
        mMessageListener = null;
    }

    /**
     * Registers the listener to receive messages from this processor
     */
    public void setMessageListener(Listener<IMessage> listener)
    {
        mMessageListener = listener;
        mPacketSequenceAssembler.setMessageListener(listener == null ? null : message ->
        {
            setIdentifierTimeslots(message);
            listener.receive(message);
        });
    }

    /**
     * Removes the listener from receiving messages from this processor
     */
    public void removeMessageListener()
    {
        mMessageListener = null;
        mPacketSequenceAssembler.setMessageListener(null);
    }

    /**
     * Dynamically adds or updates a timeslot frequency mapping discovered over the air (e.g. from an
     * AnnounceChannelFrequency MBC CSBK).  Only adds entries that do not already exist so that user-configured
     * playlist values take precedence over OTA-discovered values.
     *
     * @param channel DMRAbsoluteChannel carrying a known downlink frequency and LCN
     */
    public void updateTimeslotFrequency(DMRAbsoluteChannel channel)
    {
        if(channel == null || channel.getDownlinkFrequency() <= 0)
        {
            return;
        }

        int lcn = channel.getChannelNumber();

        if(!mTimeslotFrequencyMap.containsKey(lcn))
        {
            TimeslotFrequency tf = new TimeslotFrequency();
            tf.setNumber(lcn);
            tf.setDownlinkFrequency(channel.getDownlinkFrequency());
            tf.setUplinkFrequency(channel.getUplinkFrequency());
            mTimeslotFrequencyMap.put(lcn, tf);
            mLog.debug("OTA LCN-to-frequency discovered: LCN={} downlink={}Hz", lcn, channel.getDownlinkFrequency());
        }
    }
}
