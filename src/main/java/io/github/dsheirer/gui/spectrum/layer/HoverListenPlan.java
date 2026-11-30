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
package io.github.dsheirer.gui.spectrum.layer;

import io.github.dsheirer.controller.channel.Channel;
import io.github.dsheirer.dsp.detect.SignalTypeDetector.SignalType;
import io.github.dsheirer.gui.playlist.radioreference.ModeDecoderType;
import io.github.dsheirer.gui.playlist.radioreference.RadioReferenceChannelFactory;
import io.github.dsheirer.gui.playlist.radioreference.RadioReferenceNarrowband;
import io.github.dsheirer.gui.playlist.radioreference.RadioReferencePlaylistActions;
import io.github.dsheirer.module.decode.DecoderFactory;
import io.github.dsheirer.module.decode.DecoderType;
import io.github.dsheirer.module.decode.config.DecodeConfiguration;
import io.github.dsheirer.module.decode.p25.phase1.DecodeConfigP25Phase1;
import io.github.dsheirer.module.decode.p25.phase1.Modulation;
import io.github.dsheirer.service.radioreference.FrequencyCandidate;
import io.github.dsheirer.source.config.SourceConfigTuner;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * AP-fork (ap-28): what hover listening plays for a frequency: a temporary channel that is never added to the
 * playlist, or the reason there is nothing to play.
 *
 * The decoder comes from the nearest Radio Reference listing sdrtrunk can decode: a conventional frequency as listed
 * (mode, bandwidth and tone), or a trunked system's frequency with the system's voice protocol, which plays whatever
 * call is on that frequency.  A frequency with no listing is played as narrowband FM without a tone.
 * @param channel to start, or null
 * @param title for the hover card
 * @param detail for the hover card: the decoder and where it came from, or why nothing is played
 * @param unlisted true when the frequency has no listing and is played as FM until a digital signal is recognised
 */
public record HoverListenPlan(Channel channel, String title, String detail, boolean unlisted)
{
    public static final String SYSTEM = "Listen";
    /**
     * Unlisted frequencies are tuned to the nearest 1.25 kHz, the step common to the VHF and UHF channel plans
     */
    public static final long UNLISTED_STEP_HERTZ = 1_250;
    /**
     * An unlisted signal can only be tuned when the display is zoomed in enough for the mouse to point at it
     */
    public static final double UNLISTED_MAXIMUM_HERTZ_PER_PIXEL = 2_500;
    private static final List<DecoderType> SITE_VOICE_DECODERS = List.of(DecoderType.P25_PHASE1, DecoderType.DMR,
        DecoderType.NXDN);

    /**
     * Indicates if there is a channel to start
     */
    public boolean canListen()
    {
        return channel != null;
    }

    /**
     * Indicates if the channel is a P25 Phase 1 channel started with C4FM, which is replaced with a simulcast (LSM)
     * channel when a P25 signal on the frequency goes undecoded.  Radio Reference doesn't list the modulation.
     */
    public boolean watchesModulation()
    {
        return channel != null && channel.getDecodeConfiguration() instanceof DecodeConfigP25Phase1 p25 &&
            p25.getModulation() == Modulation.C4FM;
    }

    /**
     * Plan for the same P25 Phase 1 frequency with simulcast (LSM) modulation
     * @param plan with C4FM that didn't decode
     * @return plan, or null when the plan isn't a P25 Phase 1 tuner channel
     */
    public static HoverListenPlan forSimulcast(HoverListenPlan plan)
    {
        if(plan.channel() == null || !(plan.channel().getSourceConfiguration() instanceof SourceConfigTuner tuner) ||
            !(plan.channel().getDecodeConfiguration() instanceof DecodeConfigP25Phase1))
        {
            return null;
        }

        Channel channel = RadioReferenceChannelFactory.conventional(ModeDecoderType.APCO25, tuner.getFrequency(), SYSTEM,
            null, plan.title(), null, true);
        ((DecodeConfigP25Phase1)channel.getDecodeConfiguration()).setModulation(Modulation.CQPSK);
        return new HoverListenPlan(channel, plan.title(), "P25 Phase 1 · LSM (simulcast) · " +
            RadioReferenceLayerText.megahertz(tuner.getFrequency()) + " · C4FM did not decode it", false);
    }

    /**
     * Plans what to play.
     * @param frequency under the mouse in Hertz
     * @param hertzPerPixel of the display
     * @param candidates for the frequency, nearest first (may be empty)
     * @param siteDecoders gives the decoder types of a trunked site candidate, or null when the site isn't known
     * @return plan
     */
    public static HoverListenPlan create(long frequency, double hertzPerPixel, List<FrequencyCandidate> candidates,
                                         Function<FrequencyCandidate,Set<DecoderType>> siteDecoders)
    {
        String unsupported = null;

        for(FrequencyCandidate candidate: candidates)
        {
            String name = candidate.alphaTag() != null ? candidate.alphaTag() : candidate.title();

            if(name == null)
            {
                name = RadioReferenceLayerText.megahertz(candidate.frequencyHz());
            }

            if(candidate.isSiteFrequency())
            {
                Set<DecoderType> decoders = siteDecoders != null ? siteDecoders.apply(candidate) : null;
                DecoderType decoder = null;

                if(decoders != null)
                {
                    for(DecoderType voice: SITE_VOICE_DECODERS)
                    {
                        if(decoders.contains(voice))
                        {
                            decoder = voice;
                            break;
                        }
                    }
                }

                if(decoder == null)
                {
                    if(unsupported == null)
                    {
                        unsupported = name + " is a trunked system frequency that can't be played on its own";
                    }

                    continue;
                }

                Channel channel = new Channel();
                channel.setSystem(SYSTEM);
                channel.setName(name);
                SourceConfigTuner source = new SourceConfigTuner();
                source.setFrequency(candidate.frequencyHz());
                channel.setSourceConfiguration(source);
                DecodeConfiguration configuration = DecoderFactory.getDecodeConfiguration(decoder);

                if(configuration instanceof DecodeConfigP25Phase1 p25)
                {
                    p25.setModulation(Modulation.C4FM);
                }

                channel.setDecodeConfiguration(configuration);
                return new HoverListenPlan(channel, name, decoder + " · " +
                    RadioReferenceLayerText.megahertz(candidate.frequencyHz()) + " · trunked system frequency, plays " +
                    "the call that is on it", false);
            }

            if(RadioReferencePlaylistActions.getDecoderType(candidate) == null)
            {
                if(unsupported == null)
                {
                    unsupported = "sdrtrunk can't decode " + (candidate.mode() != null ? candidate.mode() : "the mode of") +
                        " " + name;
                }

                continue;
            }

            boolean unitedStates = RadioReferenceNarrowband.isUnitedStatesLocation(candidate.latitude(),
                candidate.longitude());
            Channel channel = RadioReferenceChannelFactory.conventional(ModeDecoderType.fromName(candidate.mode()),
                candidate.frequencyHz(), SYSTEM, null, name, candidate.tone(), unitedStates);

            if(channel != null)
            {
                String tone = candidate.tone() != null && !candidate.tone().isBlank() ? " · " + candidate.tone() : "";
                return new HoverListenPlan(channel, name, channel.getDecodeConfiguration().getDecoderType() + " · " +
                    RadioReferenceLayerText.megahertz(candidate.frequencyHz()) + tone, false);
            }
        }

        if(unsupported != null)
        {
            return new HoverListenPlan(null, "Can't listen", unsupported, false);
        }

        if(hertzPerPixel > UNLISTED_MAXIMUM_HERTZ_PER_PIXEL)
        {
            return new HoverListenPlan(null, "Zoom in to listen", "No Radio Reference listing here - zoom in so the " +
                "mouse can point at the signal", false);
        }

        long tuned = Math.round((double)frequency / UNLISTED_STEP_HERTZ) * UNLISTED_STEP_HERTZ;
        String name = RadioReferenceLayerText.megahertz(tuned);
        Channel channel = RadioReferenceChannelFactory.conventional(ModeDecoderType.FMN, tuned, SYSTEM, null, name, null,
            true);
        return new HoverListenPlan(channel, name, "NBFM · no Radio Reference listing, played as narrowband FM unless " +
            "a digital signal is recognised", true);
    }

    /**
     * Plan for a digital signal recognised on an unlisted frequency: the same frequency with the signal's decoder.
     * @param unlisted plan that was playing the frequency as FM
     * @param type recognised
     * @return plan, or null when the unlisted plan has no tuner frequency
     */
    public static HoverListenPlan forRecognised(HoverListenPlan unlisted, SignalType type)
    {
        if(unlisted.channel() == null || !(unlisted.channel().getSourceConfiguration() instanceof SourceConfigTuner tuner))
        {
            return null;
        }

        ModeDecoderType mode = switch(type)
        {
            case P25_PHASE1 -> ModeDecoderType.APCO25;
            case DMR -> ModeDecoderType.DMR;
            case NXDN_9600 -> ModeDecoderType.NXDN96;
            case NXDN_4800 -> ModeDecoderType.NXDN48;
        };

        Channel channel = RadioReferenceChannelFactory.conventional(mode, tuner.getFrequency(), SYSTEM, null,
            unlisted.title(), null, true);
        return new HoverListenPlan(channel, unlisted.title(), type + " · recognised from the signal, no Radio " +
            "Reference listing", false);
    }
}
