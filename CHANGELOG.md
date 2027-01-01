# Changelog

All notable changes to the SDRTrunk AP fork, 1.0.0 series (branch `ap-1.0`).

Versions are `<upstream version>-ap-<n>`: the upstream SDRTrunk release the build is based on, then the fork's own
counter. The 0.6.2 series (ap-15.x, ap-16.x and the `edacs` test builds 1-25) is in `CHANGELOG-0.6.2.md`.

## [1.1.0-ap-14] - 2026-12-31

Patch calls reach every streamed talkgroup in the patch, Zello channels reconnect ahead of Zello's 24-hour limit,
Gain Check no longer knocks control channels off frequency, and Hover Listen puts the tuner back.  Upstream sync to
`d122b04c` (14 commits, #3003 to #3129).  Builds on 1.1.0-ap-13.

### Fixed
- **Streaming: a patch call streamed as its talkgroups left out the talkgroup the patch is carried under.**  With
  User Preferences > Call Management > "Stream a patch group call as" set to Individual Talkgroups, a patch of 9005
  with 9006 joined was streamed for 9006 only, and a patch of 9005 with a talkgroup that isn't streamed was not
  streamed at all.  The patch's own talkgroup is now one of its talkgroups: the first is streamed for both, the
  second for 9005.  A patch with nothing joined is streamed as the patch group, as before.  Patch Group mode is
  unchanged.

  Chicago, 2026-12-31, Illinois State Police on STARCOM21, Code 3 Stream: about 167 calls in a day were filed
  under one side of a patch only, and 11 were not uploaded.  **Not yet seen at Chicago.**
- **Gain Check: control channels on the tuner lost lock and hunted while the check ran.**  The check changes the
  gain, a multi-frequency channel sees its control channel fade and moves to its next frequency.  Channels on the
  tuner now stay on their frequency during the check and for 5 seconds after the setting is back.  Chicago,
  2026-12-29.
- **Gain Check: "no control channel on the air" for a control channel at the tuner's center frequency.**  The
  signal level can't be measured there.  The check now names the channel and says why it wasn't used.
- **Hover Listen left the tuner on a new center frequency.**  Hovering near the edge of the display retunes the
  tuner to fit the temporary channel, and nothing tuned it back.  10 seconds after the hover ends the tuner goes
  back to where it was, when every running channel still fits.  North Hampton, 2026-12-29: a hover moved RTL
  50719417 from 151.4125 to 152.0125 MHz and it overloaded for nine hours.
- **Overload warning and Gain Check named the wrong signal.**  The strongest signal is now read while samples are
  at full scale, and a channel is only called the cause when it is strong enough to be.  A trace of overload says
  no change is needed; a tuner at its lowest gain is told a filter or attenuator is the cure.  No recommendation
  changes.  Denmark, 2026-12-27.

### Added
- **Zello: planned reconnect.**  Zello closes every channel connection at 24 hours.  Each channel now reconnects
  by itself between 23 h and 23 h 20 min (spread, so channels don't go together), when it has carried no audio for
  30 seconds and few other channels are connecting; by 23 h 50 min it goes regardless.  The old connection is
  closed before the new logon, as Zello support asked, and the automatic reconnect stays.  The incident log records
  `planned_reconnect`.  **Not yet run against Zello.**

### Changed
- **DCS: the channel detector takes upstream's shared-stream rule** (#3003): codes that share a bit stream are
  treated as one, with the normal code preferred.  **Not yet seen on a DCS channel.**

### Upstream
- #3003 DCS inverted codes match, and 526/645 channels open.
- #3004 P25 Phase 2: a DUID with two bit errors decodes by soft symbols or not at all.
- #3005 P25 Phase 2: L3Harris talker alias length.
- #3128 P25 Phase 2 Motorola TDMA data channel decoding.
- #3101, #3110, #3114, #3126 OpenSky: RadioReference import, patch groups, frequency bands, message and decoder
  updates.
- #3122 Airspy: "Packing" checkbox in the tuner editor (off by default), about a quarter less USB bandwidth.
- #2259 Column widths saved and restored in all tables.
- #3116 Signal Analyzer and Survey no longer report a neighbor site as the current site.
- #3020 NXDN channel editor loads and saves the talker alias encoding.
- #3021 Web server Aliases tab uses Category instead of Group.
- #3024 JavaFX texture limit raised from 4096 px.

## [1.1.0-ap-13] - 2026-12-27

Gain Check keeps the setting when the overload is only a trace, and is plainer about what it can't know.  Builds on
1.1.0-ap-12.  Nothing from upstream: the fork is level with `ed2c18fb`.

### Changed
- **Gain Check: a trace of overload keeps the setting.**  When the tuner overloaded at its setting by less than
  0.1% of samples over the history, with a peak no more than 2 dB over full scale, the check keeps the setting
  unless it measured that a lower one does as well.  No higher setting is considered.  At 0.1% and above it goes
  down as before.

  Denmark, 2026-12-27, HydraSDR RF One 35933AC7, overloaded by Oxford County Fire, one of its own channels.  At
  Linearity 13 (7 to 10% of samples) all 20 calls on Saco Valley Fire fell inside an Oxford County Fire
  transmission and 17 were under a second: overload products, not traffic.  At 10 (0.03 to 0.05%) there were none
  in 54 transmissions, and calls on the other channels were no shorter in the periods with clipping than in those
  without.  The check still recommended 8, at a cost of 3 to 4 dB on every channel; now it keeps 10.

  This does not settle a tuner with no clean setting (the two RTLs at Audubon).  They are under 0.1% about half
  the time, and a check run in a bad half hour still steps them down.

### Fixed
- **Gain Check messages.**  After an overload the reduction is given as the least needed ("needs at least"), with
  the reason - samples at full scale hide how far over the signal went - and what to do if the overload continues:
  when lower gain doesn't cure it, a filter or attenuator ahead of the tuner does.  A history shorter than 25
  minutes with no overload is said to be thin, and under 5 minutes the check says it can't tell whether the tuner
  overloads.  A tuner already at its lowest setting is told so, in place of "every lower setting overloaded".

## [1.1.0-ap-12] - 2026-12-27

Two Gain Check fixes from Denmark, and an upstream sync to `ed2c18fb` (16 commits, #2859 to #3100).  Builds on
1.1.0-ap-11.

### Fixed
- **Gain Check: a transmission during the check pushed the recommendation too low.**  After an overload the check
  works out how far down each lower setting is, and it did that from the peaks of the two settings.  A strong
  transmitter on the air while the lower settings were measured made them read louder than the tuner's own setting;
  they were passed over and a much lower one was chosen.  When a lower setting's peak is no lower, the check now
  compares the noise floor instead, and says so.

  Denmark, 2026-12-27, HydraSDR RF One 35933AC7 at Linearity 13, clipping in every 5 minute period: recommended 7;
  now 10, where that transmitter peaked 3.9 dB below full scale.  At 10 the tuner went from 26 of 26 periods
  clipped to 5 of 15 with a trace (0.11% of samples at most).
- **Gain Check: a strong control channel had its gain lowered against the measurements.**  When a control channel
  decodes fully over a range of settings, decoding can't tell them apart and the noise floor rule chose within the
  range, at its low end.  Where decoding is full at the tuner's own setting, the recommendation now goes down only
  as far as the measured signal-to-noise ratio stays within 1.5 dB of the tuner's own setting's.  It is never
  raised above the tuner's setting by this, and nothing changes when the ratio wasn't measured.

  Denmark, HydraSDR RF One 356539C7 at Linearity 8, never at full scale: recommended 4 in three checks, where the
  control channel was 5.4 dB closer to the noise; now 8.

  The older recorded checks from the fleet are recommended as before.  Not changed yet: a tuner that overloads only
  in short bursts and has no clean setting is still stepped down each time the check is run (the two RTLs at
  Audubon); a check run just after a restart has no history to judge by.

### From upstream
- **HydraSDR: Packing** (#2981).  A checkbox in the HydraSDR tuner editor, off by default.  The tuner packs its
  12-bit samples for USB and uses about a quarter less USB bandwidth.  The sample stream stops and restarts when it
  is changed.
- **P25 Phase 2:** after a patched call, the next call on the same timeslot is no longer labelled with the old
  supergroup in the call event, the channel display, the recording and the stream (#2966).  Motorola group regroup
  add and delete messages are read at their real length, so the message after one in the same packet is no longer
  dropped or misread (#2964).  An unknown message type no longer has the bytes after it acted on as a second
  message (#2963).
- **DMR:** a data header with an uncorrectable block is invalid (#2960); a multi-block CSBK is valid only when its
  header and last block pass their checks (#2961); the PF bit of a Full LC is the Protect Flag and no longer marks
  a call encrypted (#2962); data grant HI_RATE, the Announce/Withdraw TSCC flag and B4 compressed talkgroups
  (#2965).
- **Alias editor:** selecting an alias list shortly after startup no longer throws an error or shows a corrupted
  list while channels are still building their alias lists (#2932).
- **Radio Reference import** sets an alias's Stream As talkgroup instead of adding it as a second identifier
  (#2937).
- **PlutoSDR** (Analog Devices ADALM-PLUTO) tuner support (#2859), and a bladeRF fix (#2986).  The fleet has
  neither.
- **Survey:** an optional inventory of unknown and proprietary opcodes when run against recordings (#3099), and
  optimizations (#3100).  The README lists OpenSky (#3096).
- **Motorola Type II background noise reduction** (#2884) is the fork's own feature, merged upstream on 12-27.
  The fork already had it, so that commit adds nothing here.

### Fitting the fork
- `FrequencyController` is now upstream's file: upstream made its processor list copy-on-write, as the fork had.
  `FrequencyControllerTest` holds upstream's test and the fork's.
- `TalkerAliasAutoAdderTest` is upstream's file: #2932 made the same change the fork made in ap-9.
- `DecodeConfigMotorolaTypeII` has its fields and methods in upstream's order.
- Upstream's build now runs every JavaFX test without a display.

## [1.1.0-ap-11] - 2026-12-27

Gain Check no longer goes lower than an overload needs.  Builds on 1.1.0-ap-10.

### Fixed
- **Gain Check went far too low after an overload on a tuner with no steady signal.**  When a tuner has overloaded
  at its setting, the check works out how far down the gain has to go to clear it.  On a tuner with no control
  channel and no steady signal at that setting, it then followed the noise floor rule and went much lower.  It now
  recommends the setting the overload needs, and goes lower only when a steady signal measured at that setting
  shows a lower one does as well.  Nothing changes on a tuner that has not overloaded at its setting.

  North Hampton, 2026-12-24, HydraSDR RF One at Linearity 13: the overload needed 11 and the check recommended 4,
  where Raymond Police played no voice at all (all 729 voice frames at 11).  That recorded check now gives 11.
  Every other recorded check from the fleet is recommended as before.

  Not changed yet: a tuner that overloads only in short bursts and has no clean setting (the two RTLs at Audubon).
  The check still steps such a tuner down each time it is run, so don't run it on those two.

### Tests
- The simulated tuner test starts the JavaFX toolkit headless, like the other tests that start it.

## [1.1.0-ap-10] - 2026-12-26

The tuner's gain in the log, and the fork brought closer to upstream.  Builds on 1.1.0-ap-9.

### Added
- **Each tuner's gain setting is written to the log.**  About 30 seconds after a tuner starts
  (`Tuner [RTL-2832/R820T 66061443] gain: 16.6 dB`), whenever the setting changes (`gain changed from 16.6 dB to
  15.7 dB`), and at the end of the five-minute signal level and overload lines (`..., gain 16.6 dB`).  A change is
  logged however it was made: in the tuner panel, by the Gain Check or from the saved settings.  Nothing is logged
  while a Gain Check steps through the settings; the setting it leaves is.
  - RTL: the gain in dB, or automatic.
  - HydraSDR and Airspy: the setting with its stages, `Linearity 11 (LNA 6, mixer 1, IF 10)` or
    `Custom (LNA 9, mixer 0, IF 4)`.
  - SDRplay RSP: `LNA state 3, IF gain reduction 40 dB, IF AGC off`.
  - Other tuners: their gain step as the tuner panel shows it.

  Why: the Audubon and North Hampton logs of 12-24 to 12-26 could not say what gain a tuner had run at, and a
  day's log file often has no start-up in it.

### Closer to upstream (no change in behaviour)
- The EDACS alias formats are listed once in the radio ID and talkgroup editors; four editor files are upstream's.
- Nine files that had Windows line endings where upstream's have Unix ones now match upstream's.
- `RadioFormat`, `TalkgroupFormat` and `NXDNConfigurationEditor` are upstream's.
- The CTCSS and DCS code is in upstream's folders (`module/decode/squelch/ctcss` and `.../squelch/dcs`).  Eight
  files became the same as upstream's.  The fork's tone detectors, its CTCSS code names (the ones playlists store)
  and the NBFM tone gate are unchanged: 749 seconds of Swampscott Police audio and a made-up DCS signal gave the
  same detector output before and after the move.

### Tests
- The Gain Check timing test's limit is 23.0 s, midway between the 21.2 s the check takes by design and the 24.0 s
  it would take with the fault the test looks for.  It was 22.0 s, which left the Windows build PC 0.3 s.

## [1.1.0-ap-9] - 2026-12-26

Upstream sync to `48250402` (ten commits, #3068 to #3093).  No fork feature is changed.  Builds on 1.1.0-ap-8.

### From upstream
- **P25 HVD** (Harris High Velocity Data): a decoder, a channel type, a viewer and a Signal Analyzer detector
  (#3068), the data channel a Harris control channel announces and its content (#3072), and data call events with
  IP packet details (#3093).  This is data, not voice.
- **A Harris P25 system that announces an HVD channel now uses one traffic channel for it.**  The control channel
  announces the HVD frequency all the time, whether or not HVD is on the air, so a traffic channel is started
  there to find out.  It stops after 5 seconds with nothing decoded and is started again at the next
  announcement; when HVD is on the air it stays.  **Ignore Data Calls** on the P25 channel turns this off.
- **EDACS:** Standard and Networked addressing next to Extended Addressing, narrowband (4800 baud) control
  channels, data calls, an EDACS message viewer and a Signal Analyzer candidate that tells the kinds apart (#3070).
  The EDACS channel editor has two new settings, **Addressing** and **Control Channel**.  They can't be detected
  and default to Extended and Wideband, which is what every EDACS channel was before, so existing channels are
  unchanged.  The fork's call limit and ignore unaliased talkgroups settings follow them in the editor.
- **OpenSky:** a Signal Analyzer detector (#3076) and a decoder with its channel type, aliases and viewer (#3087).
- **Signal Analyzer:** an iDEN detector (#3074); P25 traffic channels that carry both Phase 1 and Phase 2
  transmissions are identified (#3085).
- **Thinline Radio Core** stream type (#2627): announces each call as it starts so a Thinline Radio server can
  pick the best copy across sites, then uploads the selected call.  It is a second Thinline type next to
  "Thinline Radio"; the fork's own stream type, Code 3 Stream, is unchanged.
- **Windows launch script** (#3091): when the program stops with an error and was started without arguments, the
  console window now waits for a key press so the error can be read.  Started with any argument (as `--headless`)
  it does not wait.  A machine that starts SDRTrunk from a script which restarts it after it exits will wait at
  that prompt.

### Fitting the fork
- Conflicts were resolved by hand in `DecoderFactory`, `EDACSConfigurationEditor`, `RadioReferenceDecoder`,
  `EDACSTrafficChannelManager`, `EDACSChannelFilterTest`, the four stream type files (`BroadcastConfiguration`,
  `BroadcastFactory`, `BroadcastModel`, `BroadcastServerType`), `ChannelProcessingManager`, `ChannelMetadataView`,
  `P25TrafficChannelManager` and `P25P1DecoderState`.  In each the fork's code and upstream's are both kept.
- The fork's stream types set their state on the JavaFX thread, so upstream's Thinline Radio Core tests start the
  toolkit and wait for the state before they check it.
- `TalkerAliasAutoAdderTest` no longer depends on the order the test classes run in.  It passed only while no
  earlier class had started the JavaFX toolkit; with this sync's new test classes the order changed on the Windows
  build PC and 15 of its 23 tests failed (12-26).  Each decode in the test now waits for the alias updates.  The
  program is unchanged.

### Gain Check test
- `GainSweepDecodeTest`'s time limit for a check whose call ends is 22.0 s in place of 21.5 s.  The check itself is
  unchanged: on the Windows build PC it ran 21,505 ms against the 21,500 ms limit, twice (12-24).

## [1.1.0-ap-8] - 2026-12-24

Two P25 Phase 1 fixes, each found by measuring baseband recordings.  Builds on 1.1.0-ap-7.  No new upstream commits
are merged (upstream master is one commit ahead, `522c8430`, #3068 P25 HVD decoder).

### P25 simulcast (LSM) channels: clipped beginnings
- A carrier with no modulation on a simulcast channel no longer costs the start of the next transmission.  The
  simulcast demodulator tracks the channel's frequency offset; a strong unmodulated carrier moved that offset and it
  stayed moved through the silence that followed, so the next transmission was 0.9 s old before it decoded.
- Measured on Rockingham County Sheriff East, 2026-12-22: a 4.6 s carrier (33 dB over the noise) left the decoder
  712 Hz off; 134 s later the next transmission lost its header and five voice blocks.  Medford Police has the same
  4.6 s carrier (12-23 23:33).
- Now the offset is remembered each time the decoder confirms it with a decoded message, and put back when a signal
  ends that the decoder never confirmed, if that signal moved it by more than 150 Hz or changed the search range.
  After 15 s of unconfirmed signal the search carries on as before, in case the offset really changed.
- Replayed, old against new: with a 1 or 2 s gap after the carrier the header is decoded and the first voice block
  is complete after 320 ms in place of 860 ms.  Sheriff East 58 headers / 804 voice blocks become 59 / 809; Sheriff
  West 40 / 431 become 41 / 432.  A weak control channel recording (CLMRN Litchfield South) is unchanged, message
  for message; CoMIRS South has the same count.
- Limits: a decoder that has not yet decoded anything on the channel has nothing to put back.  C4FM channels were
  not affected and are not changed.  The demodulator is shared with P25 Phase 2, which was not replayed.

### P25 Phase 1: noise at the end of a transmission
- When a radio is unkeyed part way through a voice block, it sends the rest of the block (3 or 6 frames, 60 or
  120 ms) as a fixed bit pattern that is not a valid voice frame.  The codec played each as a lost frame: the last
  sound repeated three times, then noise.  These frames are now dropped at the end of a transmission and are not
  counted in the call's voice quality.
- Two patterns are recognised.  The first is on Rockingham County Sheriff East and West, Portsmouth Police and
  Fire, Lowell, Chelsea and Revere Police (Chelsea is a Motorola system); 26 of 61 transmissions on Sheriff East
  ended with it.  The second, alternating bits, is on Malden Police.  Burlington Police sent neither.
- The same frames in the middle of a transmission, with voice after them, are left to the codec as before, in
  their place, so the timing of speech does not change.  (6 of about 115 filler runs were followed by more voice.)
- A frame counts as filler within 24 bits of a pattern.  In 39,114 recorded voice frames the filler was at most
  24 bits off and the nearest real frame 48 bits away.
- Replayed through the audio path with a stand-in for the codec: Sheriff East 117 frames dropped (2.3 s over 60
  calls) and 4 played as before; Sheriff West 77 and 3; Lowell 6; Chelsea 3 and 2; Malden 9; Revere 21; Burlington
  0.  No voice frame was dropped.  A transmission that is only filler makes no call.
- The 10-minute `P25 Phase 1 health` log line has a new item, `filler frames dropped=N played=N`.
- **Not heard** - the workspace has no JMBE library.  P25 Phase 2 and ProVoice are not changed.
- This corrects the note under 1.1.0-ap-7: the frames are transmitted by the radio, not made up by the decoder.
  Every such voice block was received at full length.

### Tests
- 15 new tests (3 for the demodulator, 12 for the filler).  Workspace suite: 2,358 tests, 0 failures, 17 skipped.

### Measured on 2026-12-23 and not changed in this build
- Portsmouth Fire and Police fade at North Hampton because the signal leaves Portsmouth as two or more components:
  recorded at North Hampton and Salisbury at once, the fades are opposite (correlation -0.53 to -0.72).  Voice
  frames clean at North Hampton / Salisbury / the better of the two: Fire 81.4% / 86.7% / 98.7%; Police 94.3% /
  76.4% / 99.2%.  Choosing between two sites is on hold.
- The HydraSDR overload figure is right (the library's samples are half amplitude and the program doubles them).
  North Hampton's Hydra does clip, peaks 0.7 to 5.6 dB over full scale; the gain is to be lowered.
- Zello closes a connection at 24 hours: 119 of 196 drops of known age on four machines came 0.04 to 1.3 s before
  the 24-hour mark, code 1006; four were in the middle of a call.  Asked of Zello support 12-23.

## [1.1.0-ap-7] - 2026-12-22

Upstream sync to `839b0431`, which moves the program to the JMBE 3.3.0 voice codec interface.  Builds on 1.1.0-ap-6.
No change to the fork's own features.

### Voice codec (JMBE)
- **Each machine has to create the JMBE 3.3.0 library once after installing this build** (Settings, audio codec
  page).  The status bar shows a JMBE item when a newer library than the installed one exists; clicking it opens
  that page.  A new library is loaded without a restart and each channel keeps its JMBE settings (upstream #3055).
- Why it matters: JMBE 2.0 to 3.1.0 started every call with random phases on the voice harmonics, and the offset
  lasted the whole call.  Upstream's issue (jmbe #77) describes P25 audio as thin and digitized next to 1.0.9;
  fixed in JMBE 3.2.0 (jmbe #85).  3.2.0 also corrects three IMBE tables (gain level 17, the synthesis window, the
  starting pitch); those errors are in 1.0.9 too.  The fleet ran 3.0.0 / 3.1.0 from about 2026-11-29.
  **Not heard or measured here** - the workspace has no JMBE library.
- In the field: North Hampton created and loaded `jmbe-3.3.0.jar` on 2026-12-22 19:08.  Armen that evening: the
  audio is better but not perfect; Sheriff East is clear.
- The fork's codec defaults (gain control on, default tone and comfort noise gains) are still given to a newly loaded
  codec, now before the channel's own settings and without being recorded as the channel's settings, so a library
  loaded later gets both again in the same order.

### Upstream (8 commits, `a4cc2781` to `839b0431`, all of 2026-12-22)
- #3048 D-STAR and DGPS decoders, more signal analyzer detectors; #3051 TETRAPOL decoder; #3046 APRS decoder;
  #3047 M17 decoder; #3057 DGPS and HDLC cleanup (DGPS becomes a primary decoder).
- #3053 YSF acquires narrow and under-deviated signals.
- #3055 JMBE 3.2.0 interface, D-STAR audio, the JMBE update check; #3059 JMBE 3.3.0 interface, TETRAPOL audio
  (experimental).
- Conflicts resolved by hand: `DecoderType.java` (the fork's CTCSS auxiliary decoder is kept, upstream's second
  CTCSS entry is not added), `DecoderFactory.java` (imports, and the fork's `highPassFilter`),
  `JmbeAudioModule.java` (above), `README.md` (upstream's).
- Hover Listen plays a D-STAR listing with the D-STAR decoder now that there is one; its test uses a USB listing
  as the mode that can't be played.
- None of the new decoders has been run by the fork.

### Found on 2026-12-22 and not changed in this build
- When a P25 Phase 1 transmission stops partway through a voice block, the block is completed with what follows
  (the terminator, then noise) and all nine voice frames go to the codec.  On five recorded channels, 2 of 13 to 25
  of 61 transmissions ended with 3 or 6 such frames (1 or 2 on a weak channel).  The same in upstream's code.
  (Corrected in 1.1.0-ap-8: the blocks are received at full length; the frames are filler that the radio sends.)
- Gain Check on a tuner that carries only conventional channels can stop too low: the North Hampton Airspy was
  given 8 where about 13 was right.

## [1.1.0-ap-6] - 2026-12-21

NBFM channels use upstream's channel filter, which stops a signal on the neighbouring channel opening the squelch.
Builds on 1.1.0-ap-5.  No new upstream commits: master is still `d7fb611`.

### NBFM
- The channel filter and the squelch's noise measurement are now upstream's (their #2556).  The filter that the fork
  had kept had a response spike on a 7.5 kHz channel, -6 dB at 12.0 kHz and +8 dB at 12.5 kHz from the channel
  center, so a signal on the next channel came straight through.  On North Hampton, Portsmouth Fire Ch 3
  (155.6175 MHz) opened on every transmission of a P25 station on 155.6025 MHz.  12.5 and 25 kHz channels had no
  spike and their filter is unchanged.
- Squelch settings are unchanged.  On baseband recordings the calls are the same with both filters (Somerville
  Police, Everett Police, Lawrence Fire, Oxford Fire); a weak Brookline Fire recording has 38.7 s of calls against
  29.6 s.  The noise reading of an idle channel is now about 0.27 to 0.30 on every machine; with the old filter it
  was 0.31 on Somerville and about 0.50 on North Hampton, Daly and Denmark, because the spike added whatever was
  12.5 kHz away.
- The TDMA/DMR veto and the tone gate are unchanged.
- The filter is offered to the channel source, as upstream does, only on a channel with the noise blanker off: the
  blanker works on the samples ahead of the filter.  With the polyphase channelizer this changes nothing.

### Gain Check
- A conventional digital channel that happens to be in a call when the check starts is no longer counted for the
  whole check.  It is dropped once it has decoded nothing at two settings in a row, and the remaining settings
  take 3.5 seconds each again.  Control channels by their decoder are never dropped.  (Somerville RTL 00000002 on
  12-20: Malden Police was in a call and the check took 4.5 minutes instead of 1.5.  The recommendation was right.)

## [1.1.0-ap-5] - 2026-12-20

Gain Check measures decoding, upstream master `d7fb611` (six commits after ap-4, with the new Survey tab), and a
narrower rule for when a Zello reconnect waits.  Builds on 1.1.0-ap-4.

### New from upstream
- Survey tab: sweeps a frequency range on a tuner and lists the signals it finds, with what each one is.  A tuner
  that a survey is using is reserved: channels are not started on it until the survey releases it.  Right-click a
  signal to listen (FM only) (#3038, #3040).
- Baseband recordings can be written and read in more file formats (#3030).
- Signal Analyzer: recognises more protocols, Bell 202 and V.34 modem signals, and TETRAPOL (#3035, #3037, #3042).
- `Dispatcher`: upstream's lossless mode (the Survey uses it) is added beside the fork's bounded queue.  The fork's
  queue limits are unchanged.

### Gain Check
- Decoding is measured.  When a tuner carries a control channel - or any channel that decodes continuously - the
  check counts the valid messages each such channel decodes at every setting and recommends a setting where all of
  them decode fully (within 8% of the best).  Inside that range it takes the noise floor setting; outside it, the
  nearest setting of the range, one setting in from where decoding falls off.  This replaces the control channel
  signal-to-noise rule on those tuners: the comparison test of 12-16/17 showed that reading near 0 dB on channels
  that decoded perfectly.
- The table has a **Decoding** column: the weakest counted channel's share of its own best message rate.
- A sudden rise of the noise floor is overload.  When the noise floor rises 7 dB or more in one setting, 5 dB more
  than the gain did, and stays up, that setting and everything above it is out, shown as **Overload (noise jump)**.
  Three tuners in the test lost decoding at such a jump with no sample at full scale (Summit 800 Airspy 10 to 11,
  Paxton RSP1B LNA 5 to LNA 4, Monson RTL 16531039 16.6 to 19.7 dB).
- A check that counts decoding takes about 10 seconds a setting (5 minutes on an RTL with 29 settings), against
  3.5 seconds before.  Tuners with conventional channels only are not counted, take as long as before and get the
  same recommendation as in ap-4.
- Gain Check is not offered on a tuner that a survey has reserved.
- The log line of a check lists the message rates per setting.

### Zello
- The quick reconnect (1 to 3 seconds) is held back only when this machine may not be reaching Zello: a connection
  attempt failed in the last 30 seconds, or 3 attempts are still waiting for an answer.  ap-4 held it back when
  more than 3 channels had dropped within 30 seconds, which also caught drops on Zello's side: on 12-19 08:11 ten
  channels waited 16 to 20 seconds while the machines' networks were fine.

## [1.1.0-ap-4] - 2026-12-17

The Channels page save prompt, three Zello changes from Zello support's answers of 2026-12-17, and upstream master
`0fa951b` (three commits after ap-3).  Builds on 1.1.0-ap-3.

### New from upstream
- Web interface: the To and From search boxes on the Calls and Events pages also match alias names, and Calls has a
  Talker alias box (#2996).
- Signal Analyzer: tells BPSK, QPSK, 8PSK, pi/4 QPSK and MSK apart and measures the carrier frequency of a PSK signal
  to a fraction of a Hertz (#3015).  Hover Listen plays the same things as before.
- Motorola Type II digital voice: upstream merged the fork's own feature (#2883).  The one difference is taken: a
  traffic channel now carries the site number of its control channel.

### Zello
- A command could be lost without a trace.  Java's WebSocket refuses a send that begins while the previous one is
  still going out, and the fork did not check.  A stop_stream lost this way leaves the stream open, and the next
  transmission on the channel is refused with "channel busy".  Every command and audio packet now waits for the send
  before it, on both Zello Work and Friends & Family, and with the shared WebSocket pool.
- A send that fails is logged: `Zello send failed - stop_stream seq=1550 stream_id=... was not sent: <reason>`, with a
  `ZELLO INCIDENT ... event=send_failed` line.  Failed audio packets are counted and logged at most every 5 seconds.
- When a connection stalls, audio that waited more than half a second is dropped, not sent in a burst when the
  connection recovers (`event=audio_discarded`).  Commands are never dropped.
- The first reconnect of a dropped channel is tried after 1 to 3 seconds (was 15 to 20).  Later attempts wait 15, 30,
  60 and 120 seconds as before, and the machine's limit of 9 new connections a minute still applies.  A channel gets
  one quick reconnect a minute.  When more than 3 channels of the machine dropped within 30 seconds it is the
  machine's network, and those channels wait the 15 to 20 seconds they always did.
- One disconnect no longer counts as two reconnect attempts.  The close and the error of the same socket each asked
  for a reconnect, and the second replaced the first with the next, longer wait.
- A start_stream answered with "bad mid" is sent once more after half a second.  Before, the rest of that
  transmission was not streamed.  A second "bad mid" gives up as before.

### Fixes
- Channels page: the editor asked "Do you want to save these changes?" for a channel nobody had changed.  It happened
  after an alias list was added while a channel with an alias list was open, for example by creating channels on the
  Radio Reference page and then selecting a channel.  Answering Yes or No changed nothing.  The Alias List box now
  counts as edited only when a different alias list is chosen.
- NBFM channel editor: clicking into a number box beside an audio slider (gain, cutoff, squelch and the others) and
  then clicking away asked to save as well, and moved the slider to the rounded number shown in the box.  A number
  box is now applied only when its text was changed.

## [1.1.0-ap-3] - 2026-12-15

Upstream master `4fbc0c6` (eight commits after ap-2, with the Signal Analyzer), Hover Listen rebuilt on the Signal
Analyzer, three fixes and two new settings.  Builds on 1.1.0-ap-2.  **Install on one machine first.**

### New from upstream
- **Signal Analyzer (#2991).**  Right-click a signal in the spectrum or waterfall and choose Analyze.  A panel shows
  what the signal is and offers to play it or add it as a channel.  In the fork its CTCSS and DCS detection use the
  fork's own detectors.
- NXDN: better decoding of badly adjusted repeaters (#2972), call events (#2974), event tracking and the
  encryption field (#2990).
- MPT-1327: new decoder (#2980).  Message Recording Viewer opens .wav and .iq files and has an MPT-1327 tab (#2975).
- Database: compacted after a restore; old pre-restore backups age off (#2969).  Web server fix (#2979).

### Hover Listen uses the Signal Analyzer
- Unchanged: rest the mouse on a signal to hear it.  It plays at once from the Radio Reference listing, nearest
  first, or as narrowband FM when there is no listing.  The tone, DCS code, NAC, color code or RAN of the
  transmission names the listing.
- New: the Signal Analyzer runs behind it when the frequency has no listing, or when the listed decoder has not
  decoded the transmission after 1.5 seconds.  When it identifies P25 Phase 1 (C4FM or LSM), DMR, NXDN, dPMR or YSF
  and that is not what is playing, the channel changes to it.  The hover card shows a "Signal Analyzer:" line with
  what it found.  A trunked control channel is named on the card but not played.
- A result centered more than 6.25 kHz from the frequency is a neighbouring signal and is not used; the card says so.
- Removed: the fork's own recognition of P25, DMR and NXDN, and its one-time change from C4FM to LSM.
- Hover Listen and a right-click Analyze can each run an analysis at the same time.

### Fixes
- Baseband recorder: a sample above full scale is recorded at full scale.  It was wrapped to the opposite sign, so
  a recording of a strong signal could not be decoded afterwards.
- Streaming tab: the error in the log at start-up (ConcurrentModificationException, seen once at Monson).
- Motorola Type II control channel: a log line every ten minutes, e.g.
  `Motorola Type II [System/Site/Channel] reception: 25,708 of about 25,715 OSWs decoded in 10 minutes - 0.0% lost`.

### New settings
- **Settings > General > Start-up: "Start sdrtrunk when I sign in to Windows".**  Shown on an installed copy on
  Windows.  It belongs to the version it is switched on in: switch it on again in a new version.
- **Settings > Database > Backups: "Copy each backup to".**  Every automatic and Back Up Now backup is also copied
  to the folder chosen (another disk, a network share, a Google Drive or OneDrive folder).  The same number of
  backups is kept there.

### Not in this build
- Preferring the cleaner copy of a duplicate call.  The choice between copies is made as the second copy starts,
  while the first is already playing and streaming, so it needs a rule from Armen first.
- Sample packing (dropped).  Calls with Listen off are still deleted after 1 hour.

### Measured in the workspace (ap-2 against this build, same recordings)
- State Police Type II control, two Monson recordings: the same number of valid words (21,449 / 31,054).
- P25 control, two Monson recordings: identical message counts by type.
- 1,961 unit tests pass.  The application was started once on Linux: database created, window opened.
- Not tested: Hover Listen with a live tuner, the start at sign-in switch (Windows only), the two settings rows on
  screen.

## [1.1.0-ap-2] - 2026-12-12

The fork on upstream master `23af7ae` (21 commits after release 1.1.0), with the Radio Reference agency list fix.
Builds on 1.1.0-ap-1.  **Install on one machine first.**  The playlist moves into a database on first start.

### The playlist is now in a database (upstream #2821)
- On first start the playlist file and its companion (`default.xml` and `default.ap.xml`) are read together and
  stored in `SDRTrunk\db`.  Zello and Code 3 Stream streams, CTCSS and NAC alias identifiers, and Type II, EDACS and
  TETRA channels come across with everything else.
- **The playlist files are left as they were and are no longer updated.**  A change made in this build is in the
  database only.  Going back to 1.1.0-ap-1 gives the playlist as it was at the moment of the upgrade.
- Playlists are managed in the application (create, copy, rename, import, export).  An export writes the two files
  again, so an exported playlist opens in 1.1.0-ap-1 and in upstream SDRTrunk.
- A backup of a machine now has to include `SDRTrunk\db`, or an exported playlist.  The database also keeps its own
  daily backups (seven by default).
- The fork's protection for the playlist file (blocked saving after a failed read, dated history copies, the
  save log line) is gone with the file.  The one-time conversions still run when a playlist file is read: Type II
  channels of ap-37 and earlier, CTCSS/DCS from upstream squelch settings, JMBE comfort noise gain.

### New from upstream
- **Calls tab and call database (#2821, #2943).**  Each call is stored with its recording, if it has one.  Calls
  tagged Duplicate or Do Not Monitor are shown.
- **Stream Activity (#2821).**  One row per call and stream: sent, duplicate, aged off, error.  Code 3 Stream and
  Zello report here too.
- **Web page and API (#2821).**  Off by default, and when on it listens on this computer only (127.0.0.1) unless
  changed.  `--headless` runs without the window.
- **Talkgroup hold and replay** in audio playback (#2821).
- **Tuner gain optimizer (#2938).**  A button in the gain section of each tuner.  It needs a running channel with a
  steady signal, such as a control channel.  The fork's Gain Check is still there beside it.
- **Radio Reference frequency markers (#2941)** at the bottom of the spectral display, for frequencies downloaded
  with a premium account that are not in the playlist.
- **New decoders: Yaesu System Fusion (#2950) and dPMR (#2954).**  Callsign alias identifier.
- DMR talkgroup alias by timeslot (#2846).  Do Not Follow in the multiple alias editor and the alias table (#2894,
  #2926).
- P25: SNDCP data channel announcement, telephone interconnect calls shown as TEL: (#2911).  P25 Phase 2: a release
  with another color code does not end the call (#2909); Motorola extended function command (#2934).
- DMR: #2918, #2933, #2935.
- Type II low-speed data filter (#2880) and site number (#2881) are the fork's own, now merged upstream.

### Changed in the fork
- **Record All Calls is off unless turned on.**  Upstream turns it on by default and deletes nothing until a
  retention rule is turned on, which would fill the disk of an unattended machine.  As before, a call is recorded
  when its alias has Record on.  Settings > Recording to change it; Settings > Database for the retention rules.
- **A silent call leaves no recording** (edacs-23), now in the new call recorder.
- **Radio Reference: the agency list has a divider.**  Drag it to give the list or the frequencies more height.
  The right column scrolls when it is short of room.  The list was squeezed since ap-39.
- "Talkgroup To Assign" still replaces the decoded talkgroup on P25 Phase 1 call activity, ahead of upstream's new
  call target clean-up (#2911).
- A request to the API with a field name it does not know is refused, as upstream intends.  The fork's playlist
  classes otherwise keep fields they do not recognise.
- Zello: the derived WebSocket address is no longer written into the playlist.

### Measured in the workspace (ap-40 against this build, same recordings)
- MBTA EDACS control, two recordings: the same number of valid messages in each (42,055 / 40,475).
- State Police Type II control, two recordings: the same number of valid words in each (62,824 / 62,041).
- 1,930 unit tests pass.
- The application was started once on Linux with a fork playlist and its companion: the database was created, the
  playlist was stored complete (3 fork-only streams, 1 Type II channel, 1 NAC identifier), and the window opened.

### Not tested
- No tuner, no audio device, no stream and no Windows in the workspace.  The Calls tab, Stream Activity, the web
  page, talkgroup hold and the gain optimizer were not operated.
- How fast `SDRTrunk\db` grows on a busy machine is not measured.  Decode events are kept 30 days by default and
  calls are kept until the age rule is turned on.

## [1.1.0-ap-1] - 2026-12-10

The fork on upstream release 1.1.0 (tag `v1.1.0`, `45401e9`).  Builds on 1.0.0-ap-40.  Upstream #2821 (database, API
and web page), which came after the release, is not included.

### Changed by upstream 1.1.0
- **P25 Phase 1: each transmission gets its own encryption state (#2866).**  A clear talker after an encrypted one on
  the same channel is now heard.  A transmission ends at its terminator, at the next header, or when the talking
  radio changes, and the audio segment closes there.
- **Recording follows the current talkgroup (#2905).**  A call is recorded when an alias of one of its current
  identifiers has Record on, not when any alias it ever held did.
- **Frequency rotation tells the decoder the new sample rate (#2914)** when a multi-frequency channel moves to a
  tuner with a different channel rate.
- **RTL-SDR frequency limits can be widened again (#2924).**  Upstream's fix replaces the fork's own (ap-16.1, ap-20),
  which did the same.
- **EDACS and TETRA can skip their channel filter when the tuner has applied it (#2892).**  Only with the overlap-save
  channelizer.  On Polyphase the decoders filter as before.  Motorola Type II always uses its own filter.
- Radio Reference import no longer corrupts the alias editor views (#2893).  TLS for Icecast servers (#2927).  TETRA
  decoder state (#2921).  P25P1 NAC filter with $F7E or $F7F passes all traffic (#2888).  Bundled icons load with a
  null context class loader (#2887).
- P25 message fixes: #2901, #2902, #2903, #2904, #2906, #2910, #2912.  DMR fixes: #2896, #2907, #2908, #2917.

### Kept from the fork where upstream changed the same code
- **P25 Phase 1 unknown algorithm ID (ap-17).**  Upstream now reads the encryption sync of every LDU2.  The fork's
  rule is applied to each of them: an unknown algorithm ID mutes only once it repeats, so one mis-decoded LDU2 in the
  middle of a clear transmission does not mute the audio module.
- Health counters, idle close, equalizer and "Talkgroup To Assign" in the P25 Phase 1 audio module and decoder state.
- Frequency rotation: the fork's check that the channel was not stopped meanwhile.  The new sample rate notice is
  sent inside it.
- Thinline Radio streaming is upstream's, unchanged.  Code 3 Stream is unchanged.

### Measured in the workspace (ap-40 against this build, same recordings)
- MBTA EDACS control, four recordings: the same number of valid messages in each (1,418 / 40,475 / 42,062 / 16,549).
- MBTA ProVoice traffic, eight recordings: the same number of voice frames in each.
- State Police Type II control, three recordings: the same number of valid words in each (66,517 / 87,457 / 53,501).
- 1,590 unit tests pass.

### Not tested
- The application itself was not run.  Machines stay on Polyphase; the overlap-save channelizer is still unread.

## [1.0.0-ap-40] - 2026-12-07

Upstream master taken up to `e3d4428`, and a log line for the AM noise reduction.  Builds on ap-39.

### Added
- **AM noise reduction: a log line when a channel starts with it on**, for example
  `AM noise reduction [STRONG] is on for channel [Boston Tower East]`.  Until now a log did not show the setting.

### Upstream changes taken (master `e3d4428`)
- #2879 Now Playing: no error when the selected channel stops together with others.  The fork already had the same
  fix; the fork's comment is replaced by upstream's.
- #2872 no ConcurrentModificationException when a channel's modules are read while they change (#2794).
- #2868 P25: protected (encrypted) trunking messages and Phase 2 MAC messages are no longer parsed or acted on.
- #2851 LTR, LTR-Net, MPT1327 and Passport: 12.5 or 25 kHz channel bandwidth.
- #2840 channel filters: NXDN 4800 edges, and checked filter designs for NXDN and the FM demodulator.
- #2864 sync detectors build their sync pattern in the constructor.  #2869 comment fixes.

### Measured in the workspace
- The FM demodulator's channel filter after #2840 is tap for tap the same as in ap-39 at the rates it is applied at
  for a 12.5 kHz channel (25, 25.6, 31.25 and 37.5 kHz).
- 1,434 unit tests pass.

### Not tested
- The application itself was not run.  The overlap-save channelizer is still unread; machines stay on Polyphase.

## [1.0.0-ap-39] - 2026-12-06

Noise reduction for AM channels (aircraft), and upstream master taken up to `cdeff95`.  Builds on ap-38.

### Added
- **AM decoder: Noise Reduction (Off / Gentle / Strong), per channel, off by default.**  Turns down the receiver
  hiss of weak transmissions, by up to 9 dB (Gentle) or 18 dB (Strong).  AM audio is levelled to the carrier, so every
  transmission has its own level of hiss: a strong tower has almost none and a weak aircraft has a lot.  The level is
  worked out for each transmission from the noise of the channel, measured while it is idle, and the carrier
  strength, so a strong transmission is left alone.  The audio is delayed by 48 ms when it is on.
  - A transmission too weak to carry a voice (carrier a few dB above the noise) is turned down whole.
  - Only receiver hiss is reduced.  Noise that the transmitter sends (cockpit, room) stays.
  - The setting is an extra attribute of the AM channel in the playlist, which upstream ignores.

### Upstream changes taken (master `cdeff95`)
- #2833 overlap-save channelizer as a third channelizer type (User Preferences > Tuner).  **The default stays
  Polyphase; leave the machines on it.**  The overlap-save code has not been read through or run on a machine.
- #2898 polyphase channelizer: no phase jump when a frequency correction is applied.
- #2900 P25 Phase 1: a sync loss no longer resets the equalizer.
- #2848 MDC-1200: CRC check, error correction and tolerance for sync bit errors.
- #2849 Radio Reference import: alias list and alias assignments at import.  The fork's "Import Site ID" stays.

### Measured in the workspace
- AM noise reduction, Logan Tower West 128.800 (Somerville, 12-06 10:52, 44 transmissions), Strong: the quiet parts
  of a transmission 13.6 dB quieter (median), the loud parts 0.7 dB quieter (median).  The two strong tower
  transmissions: quiet parts 2 to 3 dB quieter, loud parts 0.0 dB.
- The same with clean tower speech mixed with the channel's own noise at set levels, voice level change at Gentle /
  Strong: carrier 45 dB above the noise 0.0 / 0.0 dB, 27 dB -0.4 / -0.5 dB, 14 dB -2.4 / -3.1 dB.  A carrier with
  nobody talking: -9.0 / -18.0 dB.
- Looked at and not built: synchronous AM detection (no gain above a 14 dB carrier, +0.6 dB at 6 dB, on the 6 kHz
  channel), a 300 to 3000 Hz voice filter (+0.5 dB), the Type II noise reducer as it is (one learned level for the
  whole channel either spoils the strong transmissions or does nothing for the weak ones).
- 1,411 unit tests pass.

### Not tested
- The application itself: the AM channel editor with the new setting was not opened, and no live AM channel was run.
- The overlap-save channelizer on a machine.

## [1.0.0-ap-38] - 2026-12-06

Motorola Type II and EDACS move onto upstream's decoders, with the fork's settings kept, and upstream master is taken
up to `b6ecee0`.  Builds on ap-37.  **Install on one machine first.**

### Changed
- **Motorola Type II uses upstream's decoder** (upstream #2650, #2878).  The fork's own decoder is removed.  On top of
  upstream's decoder are the four additions that are open as upstream pull requests (low-speed data filter #2880,
  site number #2881, P25 digital voice #2883, noise reduction Off / Gentle / Strong #2884) and, from the fork: call
  limit, ignore unaliased talkgroups, graphic equalizer, audio hangtime.
- **EDACS uses upstream's decoder** (upstream #2648, #2876), which decodes the MBTA control channel as well as or
  better than the fork's did at every site (see ap-37 "After release").  From the fork: call limit, ignore unaliased
  talkgroups, graphic equalizer (ProVoice and analog), audio hangtime, and a ProVoice transmission that is silence
  from start to finish is not recorded or streamed.
- **Existing playlists are converted when they are read.**  A Type II channel keeps its band plan, traffic channel
  count, call limit, ignore unaliased, site, noise reduction, equalizer and hangtime.  An EDACS channel keeps its LCN
  frequencies, traffic channel count, call limit, ignore unaliased, system key (now the ESK switch), equalizer and
  hangtime.  Type II talkgroup and radio aliases keep their numbers.  The first time, the playlist as it was is copied
  beside it as `<name>.before-ap-38.xml` and `<name>.before-ap-38.ap.xml`.
  - **ap-37 and earlier cannot read a playlist once ap-38 has saved it.**  To go back, use those two copies.
- A converted Type II channel has **Analog De-emphasis set to None**, so its audio is what it was.  A Type II channel
  made new in ap-38 gets upstream's default (US 150).
- A talkgroup alias set to **Do Not Follow** is honoured on Type II and EDACS.
- The channel editors are upstream's, with the fork's settings added: "Ignore Unaliased Talkgroups", "Call Limit
  Seconds" and the equalizer pane.  New on Type II from upstream: 900 MHz, international and other-band (OBT) band
  plans.  New on EDACS from upstream: Voice Mode (Auto / ProVoice / Analog), ProVoice Voice Marker, ESK switch.
- Type II, EDACS and TETRA channels and their alias identifiers stay in the companion playlist file only, as before
  for Type II and EDACS: a released upstream version rejects a whole playlist with a channel type it does not know.

### Different from ap-37
- **Call end.**  The fork's decoders ended a call when the control channel stopped announcing it.  Upstream's end an
  analog call when the squelch closes and a digital call when the voice frames stop.  The call limit (default 180
  seconds) releases a voice channel that stays open.
- **EDACS ProVoice needs JMBE 3.0.0 or later** (its ProVoice codec).  The fork's decoder converted the frames so that
  an older library could play them.  A machine on JMBE 2.x plays no EDACS audio.
- The fork's ProVoice decoder played a damaged frame as silence.  Upstream error-corrects each frame and hands it to
  the JMBE library with its error counts.  Not compared by ear.
- The diagnostics lines of the fork's two decoders are gone.  The "Motorola Type II decoder" category now covers
  upstream's decoder package.
- Type II traffic channel count is limited to 20 (upstream allows 16).

### Fixed while moving
- With digital voice and noise reduction both present, the noise reduction setting did not reach the voice channel
  (each call now gets its own configuration and the setting was not copied to it).  Affects the two upstream pull
  requests when both are merged.
- Copying a Type II channel dropped its site number (upstream PR #2881 has the same gap).
- The analog voice channel of both systems would have run with the fork's settings for a conventional NBFM channel
  (7.5 kHz, low-pass, hiss reduction, gain): 3 to 6 dB louder with clipping.  It is a plain 12.5 kHz channel.

### Upstream changes taken (master `b6ecee0`)
- #2862 TETRA decoder, #2650 and #2878 Motorola Type II, #2648 and #2876 EDACS, #2854 P25 Reed-Solomon erasures,
  #2638 Do Not Follow alias setting, #2640 channel signal level in dB, #2789 broadcast channels found per audio
  segment, #2831 FFT with the Vector API, #2832 decoders can skip a filter the channel source already applied (not
  used by any source yet; the fork's NBFM and DMR decoders keep their own filters).  #2874 (README) not taken.

### Measured in the workspace (recordings of 12-02 and 12-03)
- EDACS control channel, three MBTA recordings: message counts identical to upstream (418, 1,418 and 40,475).
- Type II control channel, three MSP recordings: identical to upstream (53,116 / 49,015 / 53,501 words).
- ProVoice, ten MBTA voice channel recordings: voice frames identical to upstream.  Audio of 24 recordings against
  ap-37: level -18.7 against -18.5 dBFS and -18.6 against -18.6, same band balance, 1 to 2% shorter (frames without
  the voice marker are not played).
- Type II analog voice, four recordings against ap-37: level within 0.3 dB, band balance within 0.3 dB up to 3 kHz,
  duration within 0.4 s.  Noise reduction against ap-37: Gentle on Central MA pauses -8.7 dB / speech -0.1 dB (ap-37
  -8.7 / -0.1); Strong on Saugus -17.0 / -2.3 (ap-37 -17.1 / -2.4).
- Type II digital voice, ten Central MA recordings: 164 voice frames, 29.5 s, as measured for the upstream PR.
- Playlist: a playlist written by ap-37 with Type II and EDACS channels and aliases converts with every setting
  (unit test with the two files as ap-37 wrote them).
- 1,347 unit tests pass.

### Not tested
- The application itself: no screen was opened, and no live channel was run.  The editors, the live call following
  and the audio to Zello need a machine.
- EDACS analog voice (no recording of an analog EDACS call).

## [1.0.0-ap-37] - 2026-12-03

The Type II background noise reduction gets a strength, and one upstream fix.  Builds on ap-36.

### Changed
- **Background noise reduction is now Off / Gentle / Strong** in the Type II channel editor, in place of the on/off
  switch.  Gentle turns the background down by up to 9 dB and Strong by up to 18 dB; Strong is what "on" was in ap-36.
  A channel saved with the switch on by ap-36 opens as Strong, and off as Off.  The setting belongs to the control
  channel, so it covers every analog call of that site; it is not per talkgroup.  P25 digital calls are not touched.
- Why both: on clean calls Armen preferred Strong (two calls, 12-03: pauses 15.8 and 7.5 dB quieter, against 8.7 and
  5.8 dB for Gentle).  On a call whose own background changes while it plays (BAPERN C, 12-02 21:30:35) every
  version sounded slightly pixelated and Gentle was the least bad.  A site with a lot of such audio can be set to
  Gentle.
- Note: a playlist saved by ap-37 and opened again in ap-36 comes up with the noise reduction off.

### Upstream fix taken
- **#2858** Sample drop monitor: a tuner that stops its sample stream between calls and starts it again within two
  seconds no longer has the stopped time counted as dropped samples.  The fork's monitor differs from upstream's, so
  the change was fitted by hand: `SampleDropMonitor.reset()`, called when a tuner's first listener is added.

### After release (2026-12-03)
- Not installed on any machine yet.
- The four Type II additions went upstream as separate PRs against Dennis's rebuilt decoder: #2880 low-speed data
  filter, #2881 site number, #2883 P25 digital voice, #2884 background noise reduction.  #2707 was closed.
- EDACS: upstream's merged decoder (#2648, rewritten in #2876) decodes the MBTA control channel as well as or better
  than the fork's on every recording, and much better on a weak signal (70% against 15%) and next to other signals
  (97% against 59%).  The fork's EDACS PR #2706 was closed.  ap-38 will move the fork onto upstream's Type II and
  EDACS decoders.

## [1.0.0-ap-36] - 2026-12-02

Background noise reduction for Motorola Type II analog voice (off by default), the memory report moved behind a
switch (off by default), and two upstream fixes.  Builds on ap-35.

### Added
- **Background noise reduction on Type II analog voice channels.**  A switch in the Type II channel editor, off by
  default.  When on, the fork learns the site's steady background sound (the low-speed data that reaches into the
  voice band, transmitter hum, hiss) from the ends of calls, where the transmitter is still up and nobody is
  talking, and turns that sound down by up to 18 dB wherever the voice is not louder than it.
  - It learns per site and keeps learning.  The first calls after the channel starts are not changed: two call
    endings of at least half a second have to be learned first (call 3 to 6 in the recordings below).
  - An ending more than 6 dB from the learned level is not learned (static, or a voice that ran to the end).  Five
    such endings in a row start the learning again.
  - P25 digital calls on the same system are not touched.  The audio is delayed by 64 ms.
  - The equalizer comes after it, so a treble lift set there is not undone.
- **Measured** on 132 calls recorded on 2026-12-02, replayed in order through the code of this build: the pauses
  came out 11.6 dB quieter on Metro Boston (Summit 800, 64 calls processed), 16.1 dB on Central MA (Summit 800, 19)
  and 14.8 dB on Boston (Cambridge, 38), and the speech level changed by 0.02, 0.23 and 0.07 dB (worst single call
  2.7 dB, on Central MA).  A transmission with nobody talking matches the background and is turned down whole (two
  such calls, 14 and 18 dB).
- **Listened to** by Armen as files made by a prototype with the same method: preferred to the unprocessed audio
  on Metro Boston, Central MA and Boston.  An earlier test that learned from a 0.14 second ending on Central MA
  gave a faint broken-up, digital sound in the background; the half-second rule is there for that.  Not yet heard
  live from this build.

### Changed
- **The memory report is off unless switched on.**  ap-34 and ap-35 logged the heap contents every 30 minutes on
  every machine.  It is now a switch, Settings > Diagnostics (Logging) > Memory > Memory report, off by default.
  Off, nothing is scheduled, nothing is collected and nothing is logged.  Switching it on takes effect at once (first
  report 5 minutes later, then every 30 minutes) and switching it off stops it at once; no restart.  "All
  subsystems" on that page does not change it.
- Monson on ap-35 with JMBE 3.1.0 ran 8 hours 51 minutes on 2026-12-02 with no leak: 207 MB in use after a full
  collection at the start, 351 MB at the end, of which 80 MB arrived at once when the playlist editor was opened,
  and about 1 MB an hour over the last three hours.  The leak of ap-27 (about 570 MB an hour) was with JMBE 2.1.1.

### Upstream fixes taken
- **#2852** P25: the TSBK and PDU header checksum corrects every single-bit error.
- **#2853** DMR: the CRC-CCITT check applies the inversion and checks the data type mask exactly.

### After release (2026-12-03)
- Summit 800, Metro Boston, noise reduction on: 42 live calls measured the same as 38 calls replayed through this
  build (speech-to-pause range 38.3 against 38.4 dB; 31.8 dB with it off).  Morning pauses came out about 6 dB
  quieter, less than the 12 dB of the evening recordings.
- Known limit: a call whose own background changes while it plays (one BAPERN C call, talkgroup 40624) comes out
  slightly pixelated in the background.  A 9 dB limit was the least bad on it.  ap-37 will offer Off / Gentle / Strong.
- Monson ran a second night on ap-35 with JMBE 3.1.0 with no leak (256.5 to 263.4 MB over 7.5 hours).

### Not changed
- The low-speed data filter.  A sharper one (everything below 285 Hz removed, full level by 335 Hz) took 15 to 20 dB
  more off the tones at 250 to 272 Hz in the pauses; Armen heard no difference, so it was left as it is.

## [1.0.0-ap-35] - 2026-12-02

Makes the ap-34 memory diagnostic work in the release build.  No other change.

### Fixed
- **The memory diagnostic logged nothing on Monson.**  ap-34 started there at 08:45 and at 08:50 logged
  `Memory diagnostic unavailable ... javax.management.ReflectionException`.  The release runtime image is linked
  from a fixed module list that did not include `jdk.jfr`, and without that module the JVM's diagnostic command
  interface offers a single command (`jfrConfigure`) and not the class histogram.  A full JDK has the module, which
  is why the unit test passed on the development PC and in the workspace.  Reproduced by linking a runtime with the
  release module list: one command without `jdk.jfr`, 54 with it.  `jdk.jfr` is now in the list (about 1 MB).

### Changed
- The diagnostic checks at start-up whether the command is offered and says so in its first log line
  ("enabled and available", or "unavailable" with what the runtime offers), so a run that can't report is known in
  the first minute instead of after five.
- A failure is logged with its causes.
- Not tried on a machine.  The linked-runtime check was done on Linux, the release image is Windows.

## [1.0.0-ap-34] - 2026-12-01

Diagnostic build to find a memory leak on Monson.  Builds on ap-33.  No change to decoding, audio or streaming.

### Why
- Monson ran out of memory on ap-27 (2026-11-29): memory in use after each collection rose by about 570 MB an hour
  from the start at 14:11, the first `OutOfMemoryError: Java heap space` came at 20:55 with the heap at its 4 GB
  limit, and the application then logged nothing for 44 hours 38 minutes without exiting.  The same machine was flat
  on ap-9 and ap-14 before and after.
- Not seen elsewhere: Cambridge on ap-26 was flat for 57 hours (about 63,000 calls a day), Audubon on ap-33 flat for
  38 hours (about 130 calls a day), Denmark on ap-26 flat for 2 hours 40 minutes.
- The ap-27 change itself holds no data.  What leaks was not found from the logs.  Monson differs from the clean
  machines in the JMBE library (2.1.1), LTR channels, FM channels beside Type II trunking, audio to a Virtual Audio
  Cable line, and Code 3 Stream uploads.

### Added
- **Memory diagnostic in the application log.**  Five minutes after start and then every 30 minutes, a
  `MemoryHistogramLogger` entry lists what is in memory after a full collection: the 20 classes using the most
  memory, the 20 that grew the most since the previous report, and the 25 sdrtrunk classes with the most instances,
  each with its change since the previous report.
- Taking the report pauses the application for the length of a full collection (logged as "took N ms").  It is meant
  for the machine under test, not for the fleet.  It is always on in this build and is to be removed or put behind a
  setting once the leak is found.
- Not tried on a machine.

## [1.0.0-ap-33] - 2026-11-30

Hover Listen fixes from the Audubon log of 2026-11-29 (89 hovers on ap-32).  Builds on ap-32.

### Confirmed on Audubon (ap-32)
- Medford PD with a DMR user on the frequency: recognised as DMR in half a second, twice, color code 7.
- LSM fallback on Lowell PD three times (NAC 366).  Reading PD stayed P25 and NAC 944 picked it out of two listings.
- Tone matched to the listing on Salem FD (146.2), Beverly FD (131.8) and Ashland PD (123.0).
- NEMLEC 3 (FM listing) carrying P25 switched to the BAPERN NW TAC listing four times, NAC 537.
- First real signals for the DMR color code (BC Dining, CC 7) and the NXDN RAN (RAN 1 on 472.2625).
- Not seen yet: Medford Police itself transmitting, and any DCS channel.

### Fixed
- **A hover a few kHz off a signal missed its listing.**  The mouse had to be within 3 kHz of the listed frequency
  and five hovers rested 3.75 to 5 kHz off (beside Medford PD, Lowell PD, Salem FD, NEMLEC 3 and Beverly FD), so
  they were played as unlisted FM tuned off the signal.  The distance is now 6.25 kHz, half a 12.5 kHz channel.
  That can reach two neighbouring channels (482.6500 and 482.6625 from 482.6550), so only the listings of the
  nearest frequency are used.
- **A tone that wandered.**  The off-centre hover beside Beverly FD showed 136.5, 131.8 and 127.3 PL in turn,
  eight changes in six seconds; the real tone is 131.8.  A tone or DCS code that a listing on the frequency has is
  still shown as soon as it is detected.  Any other must stay the detected one for 1.25 seconds of carrier first.
- **A false 67.0 PL on a P25 signal.**  NEMLEC 3 showed "67.0 PL - not among the listings here" for a quarter of a
  second before the signal was recognised as P25.  The same 1.25 second rule covers it: the channel has been
  replaced by then.
- Not tried on a machine when written.  On Audubon 11-30 00:19-00:23: tones that match a listing still appear in
  about 0.3 seconds (Concord PD 146.2, Everett PD, MBTA Transit PD1 and Braintree PD 131.8), 123.0 PL picked
  Westboro PD out of the two listings on 482.3625, and nothing wandered or showed a false tone.  No hover in that
  log rested a few kHz off a listing, so the wider reach is not yet seen working.

### Upstream
- Hover Listen as of ap-33 was sent upstream as **PR #2861** (2026-11-30).  The PR version reads the FM tone with
  upstream's CTCSS detector and DCS decoder; the rest is the same code.  The fork keeps its own version until the
  PR is merged.

## [1.0.0-ap-32] - 2026-11-29

Hover Listen recognises another user's digital signal on a frequency that is listed as digital.  Builds on ap-31.

### Fixed
- **Hover Listen played nothing when the signal wasn't what the listing says** (Medford Police on Audubon,
  2026-11-29 22:15).  The frequency is listed as P25, a DMR user was transmitting on it, and the P25 channel that
  Hover Listen started decoded nothing.  Hovering a few kHz to the side, where there is no listing, recognised the
  same signal as DMR in half a second.  The check for a digital signal ran only on a channel started as FM.  It now
  runs on every Hover Listen channel: a P25, DMR or NXDN signal that the channel's own decoder doesn't handle
  replaces the channel with one that does, and the hover card says "recognised from the signal, not what the
  listings here say".  When the listed user transmits again the channel goes back, by the same check.
- Not tried on a machine.

## [1.0.0-ap-31] - 2026-11-29

Hover Listen tells apart several listings on one frequency by the transmission's own tone, NAC, color code or RAN.
Builds on ap-30.

### Changed
- **Hover Listen plays whoever transmits.**  The temporary channel no longer takes the nearest listing's tone or NAC
  as a filter, so a transmission from any user of the frequency is heard.  Before, a second department on the same
  frequency with a different tone or NAC was silent.
- **The transmission names its listing.**  While it plays, the channel reads what identifies the transmission: the
  CTCSS tone or DCS code of an FM signal, the NAC of P25, the color code of DMR, the RAN of NXDN.  The hover card
  shows it, takes the name of the listing that has it ("Listening: Fryeburg Fire · 131.8 PL · the listing with that
  tone"), or says it isn't among the listings here, and lists the other listings on the frequency.  The card follows
  the next transmission if it is a different listing's.
- **A listed FM frequency is watched for a digital signal too**, as an unlisted one already was.  When P25, DMR or
  NXDN is recognised the channel changes to that decoder and takes the name of the listing of that kind, if there
  is one.
- **Measured on recordings, with this code:** FM tones Wenham Police 118.8 Hz, Newton Police 131.8 Hz, Swampscott
  Police 131.8 Hz and Bridgton Police 225.7 Hz, each the tone measured separately in the recording, with none
  reported between calls or on the Bridgton Fire carriers; NAC from Waltham Police (C4FM) and Medford Police (LSM).
  The FM tone is read with the fork's CTCSS and DCS detectors, given every code, and only while a carrier is
  present: on noise alone they reported 67.0 Hz now and then (Newton).
- **Not tried on a recording:** DCS, and the color code and RAN paths (the decoders supply them; the DMR and NXDN
  decoders weren't run here).  **Not tried on a machine:** any of it.

## [1.0.0-ap-30] - 2026-11-29

Hover Listen plays simulcast (LSM) P25 systems.  Builds on ap-29.

### Fixed
- **Hover Listen played nothing on a P25 LSM system** (Medford Police on Audubon, 2026-11-29).  Radio Reference
  lists a frequency as P25 without saying C4FM or LSM, and Hover Listen started every P25 channel as C4FM.  A P25
  channel is still started as C4FM, and when a P25 signal has been on the frequency for 0.75 seconds without the
  decoder producing a single message, the channel is replaced with an LSM one.  The hover card then reads "P25 Phase
  1 · LSM (simulcast) · ... · C4FM did not decode it", which is also the setting to use if the channel is added to
  the playlist.  It changes once and doesn't change back.  This covers listed P25 frequencies, P25 trunked system
  frequencies and P25 recognised on an unlisted frequency.
- Measured on recordings with the fork's decoders: Medford Police, C4FM decoded nothing in 647 s and LSM decoded 93
  voice frames, and the change happens 0.8 s after the transmission is recognised (about 1.5 s of it is lost); Waltham and Burlington Police and CCSO
  South decode as C4FM and are never changed.  Woburn Police is changed to LSM during an 18 second P25-like signal
  that C4FM doesn't decode, and decodes the same in either setting (111 and 115 voice frames).
- Not tried on a machine.

## [1.0.0-ap-29] - 2026-11-29

Hover listening, second stage: a digital signal with no Radio Reference listing is recognised and played with its
own decoder.  Builds on ap-28.

### Added
- **Hover Listen recognises P25, DMR and NXDN.**  A frequency with no Radio Reference listing is still started as
  narrowband FM, and while it plays the channel is watched for the frame pattern each digital protocol repeats.
  When one is recognised the FM channel is replaced with a channel for that decoder on the same frequency, and the
  hover card says, for example, "DMR · recognised from the signal".  A listed frequency is played as listed and is
  not watched.
- **How it decides.**  Three matches of a protocol's pattern, each a whole number of that protocol's frames from the
  first, within a second; when more than one protocol qualifies, the one with the most.  A stray burst or two from
  another user of the frequency doesn't count.
- **Measured on recordings from Audubon (2026-11-29), with this code:** NXDN 9600 (Georgetown control and voice),
  DMR (OneVoice Boston, Medford Tier 3 and Connect Plus voice) recognised at the first check, 0.55 s; P25 (Burlington,
  Woburn and Waltham Police) recognised when a call starts; analog FM (Wenham and Marblehead Police) and the steady
  carriers on Bridgton Fire never recognised as digital.  Brief DMR and P25 transmissions from other users of the
  same frequency are recognised as what they are (Waltham, Swampscott, Newton, Salem State).
- **Not tried on a recording:** NXDN 4800 and DMR between radios with no repeater, which use the published patterns
  and pass on generated signals only.
- **Not tried on a machine:** replacing the FM channel with the digital one while the mouse rests.  Expect a moment
  of digital noise from the FM channel before the change.

## [1.0.0-ap-28] - 2026-11-29

Hover listening, first stage.  Builds on ap-27.

### Added
- **Hover Listen.**  A new switch in the spectrum and waterfall settings panel, under "Listen", off by default.
  With it on, resting the mouse on a signal for about half a second plays it on the speakers, and moving the mouse
  off the signal or out of the display stops it.  It is played by a temporary channel that is never added to the
  playlist, has no alias list, streams nowhere and records nothing; it shows in Now Playing under the system
  "Listen" while it runs.
- **What it plays.**  The decoder comes from the nearest Radio Reference listing: a conventional frequency is
  played as listed (FM, P25, DMR or NXDN, with its tone), and a P25 Phase 1, DMR or NXDN trunked system frequency
  with that protocol, which plays whatever call is on the frequency.  A frequency with no listing is played as
  narrowband FM with no tone, tuned to the nearest 1.25 kHz, and only when the display is zoomed in to 2.5 kHz a
  pixel or closer.  A frequency a running channel already decodes is left to that channel.
- **Hover card.**  While listening, the Channels card lists "Listening: <name>" with the decoder and, once the
  decoder has them, its state and the To and From identifiers.
- Not in this stage: working out the protocol of an unlisted digital signal (it is played as FM), and showing a
  detected CTCSS or DCS tone.
- Not tried on a machine: the mouse handling and the choice of decoder are covered by tests, but starting and
  stopping the temporary channel on a real tuner has only been compiled and started here.

## [1.0.0-ap-27] - 2026-11-29

The graphic equalizer's 20 bands now run from 280 Hz to 3 kHz, and it removes the audio outside them.  Builds on
ap-26.

### Changed
- **Graphic equalizer: 20 bands from 280 Hz to 3 kHz.**  The bands were 170 Hz to 3.5 kHz.  They are now 280, 320,
  360, 410, 460, 520, 590, 670, 760, 860, 980, 1100, 1250, 1400, 1600, 1800, 2050, 2350, 2650 and 3000 Hz, about a
  sixth of an octave apart, each -12 to +12 dB as before.
- **The equalizer removes audio below 280 Hz and above 3 kHz.**  Whenever a channel's equalizer is enabled, with
  every band at 0 dB as well.  Measured: 1 dB down at 280 Hz, 0.4 dB down at 3 kHz, 18 dB down at 200 Hz, 29 dB
  down at 170 Hz, 27 dB down at 3.4 kHz and 40 dB down at 3.5 kHz.  A channel with the equalizer switched off is
  not changed.  The equalizer is applied to the decoded audio itself, so the change is heard on the speakers and in
  the streams and recordings.
- **Existing settings are converted.**  Each new band takes the gain the earlier setting had at its frequency, to
  the nearest half dB.  Settings on the earlier 170, 200 and 240 Hz and 3.2 and 3.5 kHz bands have no band now, since
  that audio is removed.  The playlist still carries the settings in the earlier forms, so it opens in ap-26 and
  earlier with an approximation of them.

## [1.0.0-ap-26] - 2026-11-29

Unmute now takes effect on the call in progress, and a fault in ap-24 and ap-25 that left "Mute channel" and audio
device routing without effect on the speakers is fixed.  Builds on ap-25.

### Fixed
- **"Mute channel" did not mute in ap-24 and ap-25.**  A channel with no alias that was muted from the right-click
  menu kept playing on the speakers.  **Audio routed to an alias's own audio device also played on the speakers.**
  Both worked by marking the call's monitor priority, which the speaker player stopped reading in ap-24 when it
  began asking the call's aliases for their current Listen setting.  Both now mark the call directly and the player
  honours it.  Found while adding the change below, not reported from a machine.  Streaming and recording were not
  affected.

### Changed
- **Unmute brings the audio back straight away.**  In ap-24 and ap-25 a call that was muted was thrown away by the
  speaker player, so after Unmute the channel stayed silent until its next transmission (seen on Somerville
  2026-11-29).  A muted call is now held until it ends, and Unmute resumes it with the audio from the moment of
  unmuting.  The alias editor's Listen toggle behaves the same way.  Streaming is unchanged: it never looked at the
  mute.

## [1.0.0-ap-25] - 2026-11-29

Everything on upstream master as of 2026-11-29 08:50 except the two CTCSS detector commits, including the move to
the JMBE 3 codec interface and upstream's access code filters in place of the fork's NAC filter.  No change to
NBFM decoding, the TDMA detector, Gain Check or right-click Mute.  Builds on ap-24.

### Changed
- **JMBE 3 codec interface (#2741).**  The program now builds against JMBE 3.  An installed JMBE 2.1.1 library is
  still loaded and used as before; the Audio Codec settings page offers JMBE 3 as an update.  With a JMBE 3 library
  the voice frames are error corrected in the program and the library synthesizes from the corrected frames.  The
  fork's own ProVoice decoding is unchanged.  **Not tested with any JMBE library** - the workspace has none - so
  check digital audio on one machine before the rest.
- **P25 NAC filter is upstream's (#2727).**  The fork's own filter is removed.  Upstream's has include and exclude
  modes, hex or decimal entry, and also filters the audio (the fork's only filtered the decoder state, so a
  co-channel transmitter's voice could still reach a call).  The same filter exists for DMR colour code and NXDN
  RAN.
  - **Existing NAC filters are converted when the playlist loads**: the same NACs, include mode, on or off as they
    were.  The playlist is then saved in the new form, so a playlist saved by ap-25 loses its NAC filters if it is
    opened by ap-24 or earlier.  Keep a copy of the playlist before the first run.
  - On the P25 Phase 1 channel editor the NAC filter has its own row; Talkgroup To Assign and Ignore Unaliased TGs
    moved to the row below it.
- **Radio Reference import (#2763, #2764, #2842).**  Upstream's import now sets the CTCSS or DCS tone, NAC, colour
  code or RAN from the frequency's tone field, replacing the fork's own code for tones and NAC.  Tones are stored
  the fork's way (channel tone filters).

### Added (upstream)
- **#2829** Pager (POCSAG and FLEX) and Morse station ID auxiliary decoders for NBFM channels; pager capcodes can be
  aliased.  Not tried on a real signal with the fork's NBFM decoder.
- **#2625** Voice quality measure for P25 and DMR calls from voice frame bit errors.
- **#2787** Broadcastify Calls node health reports.

### Upstream fixes
- **#2844** P25 Phase 1 data channel grant events include the service options.
- **#2845** Alias list rename and delete when a channel or alias has no alias list.
- **#2855** Clearer labels on the playlist editor's create-alias-list buttons.
- **#2857** Compact mode window border padding.
- **#2838** A test timing fix.

### Not taken
- **#2765, #2841 CTCSS fine tone resolution.**  They change upstream's CTCSS detector, which the fork does not
  have.  Both detectors were run on the same six recordings (56 transmissions, 4 to 64 dB above the noise): each
  opened on every transmission the other did, neither opened on a neighbouring tone, and neither opened on noise.
  Upstream's opens about 130 ms sooner (256 against 384 ms); on the fluttering Brookline Fire signal the fork's
  dropped out once against upstream's three.  With fine resolution on, upstream's dropped out nine times on
  Lawrence Fire and opened once on noise.  The fork's detector also carries the TDMA check, tone notch and
  holdover that upstream's NBFM decoder does not have.

## [1.0.0-ap-24] - 2026-11-29

Right-click Mute reworked to the version agreed with upstream, the Now Playing sort fixed, and thirteen upstream
fixes.  No change to NBFM decoding, the TDMA detector or Gain Check.  Builds on ap-23.

### Changed
- **Right-click Mute/Unmute.**  For a channel with an alias the menu now reads "Mute <alias name>" or "Unmute
  <alias name>" and changes that alias's Listen setting, as before.  This is the version sent upstream as PR #2771.
  - It works on an idle channel: an NBFM or AM channel uses the alias of its configured talkgroup, a digital channel
    the alias of its last call since the program started.
  - Mute silences a call that is already playing.  Unmute takes effect from the next transmission.
  - The alias editor's own Listen toggle now also takes effect on a call in progress.
  - An alias editor that is open on the alias follows the menu.
- **A channel with no alias** keeps the fork's own mute, shown as "Mute channel" / "Unmute channel".  Upstream
  declined this part, so it stays fork-only.  "Unmute channel" is also offered whenever that mute is set, so a
  channel muted before it was given an alias can always be unmuted.
- The menu item no longer has a tooltip: its text says what it changes.

### Fixed
- **Now Playing sort.**  With a sort column stored from the last session the rows came up in channel start order,
  and it took three clicks on the header to get them sorted.  Rows were only sorted at the moment they were added,
  which is before a channel's name and other details arrive.  A row is now sorted again whenever its details
  change.  Sorting by a column that changes during calls (To, From) therefore moves rows as calls come and go.

### Upstream
- **#2762** Radio Reference import creates narrowband channels on the bands that require them.
- **#2811, #2817, #2824** DMR: the encryption indication was read from the wrong field of the embedded signalling;
  slot type validity and four-error detection; encryption state is reset at call end.
- **#2812, #2819, #2820, #2822, #2825, #2826** P25: Motorola talker alias length, two link control fields, the
  status field order (user, then unit), a CRC check on multi-block data packets, and header words that could not
  be corrected are reported as such.
- **#2814, #2827** P25 Phase 2: grant updates use each group's own channel; time and date announcement.
- **#2837** Calibration Manager logging cleanup.
- Not taken yet: #2829 (pager and Morse ID decoders), #2763 (Radio Reference import applies tones), #2727 (access
  code filters, to replace the fork's NAC filter).  Not planned: #2765 (CTCSS fine tone resolution - it changes
  upstream's CTCSS detector, which the fork does not use).

## [1.0.0-ap-23] - 2026-11-26

Upstream from 2026-11-26 and one start-up error from the Somerville log.  No change to NBFM decoding, the TDMA
detector or Gain Check.  Builds on ap-22.

### Fixed
- **Start-up error in the streaming status.**  Somerville logged one uncaught `ConcurrentModificationException`
  from the status bar's Streaming item while the playlist was still adding its streams (2026-11-25 19:25, ap-22).
  The item now tries again when the stream list changes under it.  The error left nothing broken: the next change
  redrew the item.

### Changed
- **Show in Waterfall is upstream's.**  Upstream merged the fork's Now Playing right-click fix and Show in Waterfall
  as #2770, so the fork's copy is removed and upstream's is used.  The menu reads and works the same.  Mute/Unmute
  stays the fork's and sits in the same menu.

### Upstream
- **#2761** the audio filters work on a copy of the demodulated audio, so the MDC-1200, Fleetsync and DCS decoders
  on an analog channel get unfiltered audio while the squelch is open.
- **#2770** Now Playing: the channel right-click menu opens, and Show in Waterfall.
- **#2801** P25 Motorola group regroup: empty radio addresses in the terminator are ignored.
- **#2803** the talker alias is cleared when the calling radio changes.
- **#2807** DMR: full link control messages that passed error correction were marked invalid, and failed ones
  valid.
- **#2808, #2810, #2815** P25 Phase 2: wrong lengths for three answer-request messages and for paging messages,
  which made the message after them parse at the wrong position; several fields read one bit too many, which gave
  wrong fully qualified radio and group IDs and a wrong frequency in one unit-to-unit channel grant.
- **#2818** P25 Phase 2: a priority page event showed only "PRIORITY" in its details.

## [1.0.0-ap-22] - 2026-11-25

Voice calls cut as "DMR/TDMA interference", two Gain Check faults from the Denmark RF One, and upstream from
2026-11-25.  Builds on ap-21.

### Fixed
- **Voice calls were ended in mid-sentence as "DMR/TDMA interference".**  On 2026-11-24 Somerville lost the middle
  of 22 calls this way, Daly 17 and Denmark 4, each followed by five or six empty calls 50-100 ms apart and the
  rest of the transmission as a second call.  The basebands recorded at two of the cuts (Denmark, Oxford County
  Fire 154.070; Daly, Lawrence Fire 154.445) are clean speech on a strong signal: nothing digital is on the air.
  Speech meets the TDMA detection rule for a single 0.3 s window about once in 20 to 50 minutes of talk, and one
  window was enough to end the call.  A call that is already open is now ended only when the detector sees a
  second detection window while it is latched; a closed tone gate is still kept closed by one window, as before.
  Replaying the Denmark baseband through the decoder at 400 window alignments, ap-21 cut the call in 8 (47 call
  ends, 39 of them empty) and this build in none.  Cost: digital interference that lands on a call in progress is
  cut about 0.3 s later than before, and a burst shorter than about 0.6 s is heard in the call instead of
  splitting it.
- **Empty calls after a TDMA call end.**  The tone kept confirming while the detector held the gate closed, so the
  gate opened and closed again every 50-100 ms.  It now stays closed until the detector lets go, and the
  transmission resumes as one call.
- **Gain Check compared settings measured on different signals.**  Denmark RF One 35933AC7 carries only NBFM
  channels, and Oxford County Fire was transmitting during Linearity 1-7 of the check and not during 8-11, so 7
  read 27 dB better than the tuner's own setting of 9 and was recommended.  A jump of more than 6 dB between
  neighbouring settings now marks a transmission starting or stopping, and only the settings measured on the same
  signals as the tuner's own are compared.  When there are none, the check recommends keeping the setting and
  running it again.
- **A tuner peaking above 0 dBFS was not reported as overloaded.**  Airspy and HydraSDR tuners clip at their
  converter, and the conversion to I/Q spreads the clipped samples, so "samples at full scale" stays near zero
  (Denmark RF One: +3.4 dBFS with 0.000%).  A peak above 0 dBFS now counts as overload in the 5-minute log warning,
  the tuner panel status, each Gain Check step and the history the check reads.

### Upstream
- **#2702, #2791** MDC-1200 IDs are radio IDs, not talkgroups.  Alias IDs of the old kind are converted when the
  playlist loads; a converted playlist still loads in ap-21, where the alias keeps its name but no longer matches
  MDC-1200 IDs.  #2791 also gives every traffic channel manager the parent channel's preferred tuner; the fork's
  EDACS and Type II managers are unchanged.
- **#2760** crash in the activity summary of the DCS decoder.
- **#2793** NXDN inbound calls, and call events started from audio.
- **#2796** menus tidied and an optional toolbar under the menu bar.
- **#2798** status bar: CPU is the program's own load, one memory bar, storage limits of 2 GB and more.

## [1.0.0-ap-21] - 2026-11-24

Upstream from 2026-11-24 and two fixes from the Summit 800 log.  Builds on ap-20.

### Upstream
- **#2782** calibration cleanup: calibrations for unused code removed, stale calibration settings pruned, the startup
  calibration dialog's Calibrate button starts calibrating.  The fork's Diagnostics (Logging) page stays in Settings.
- **#2781** noise squelch always sends the close.  The fork has sent it since 2026-09 (Baker, Audubon); upstream also
  fixes the transition search behind it, so the fork's version of that line is now upstream's.
- **#2767** no hover flicker in the Events history table with the dark theme.
- **#2651** P25 Phase 1 doesn't mark a call encrypted on the link control encryption flag until the algorithm ID
  confirms it.
- **#2685** frequencies are written with a dot decimal on every locale.
- **#2695** bladeRF 1.0 starts at its default frequency.
- **#2785** an unused interface removed.
- **#2710** multi-frequency channels inherit the parent's preferred tuner.
- **#2701** channel SNR in the channel spectral display was already in the fork since ap-11; the merged version is
  identical.

### Fixed
- A traffic channel being shut down could get one more sample buffer after its FM demodulator was released (Summit
  800, Type II traffic channel: an error in the log, no effect on calls).
- The tuner list could ask a tuner for its channel count as it shut down (Summit 800, closing for an update).

## [1.0.0-ap-20] - 2026-11-23

Fixes from the first ap-19 run on Denmark.  Builds on ap-19.

### Fixed
- **RTL-SDR frequency limits could only be narrowed.**  The tuner panel checked a new minimum or maximum against the
  limits already set instead of the tuner's own range, so Denmark's RTL 24711130, set to 800-900 MHz, couldn't be
  set back to 450 MHz ("below the tuner's lowest frequency of 800 MHz") and a VHF channel found no tuner.  The
  controller side was fixed in ap-16.1; the RTL tuner panel now uses it.
- **Gain Check allowed higher settings with no headroom left.**  With the RF One at 11 and a peak of 0.1 dBFS over
  30 minutes, the steady signals happened to measure Linearity 15 below 11, so settings up to 15 were allowed and
  12 was recommended.  A higher setting's gain is now the largest of its estimates (noise floor, peak, steady
  signals), never below 0, and with no headroom no higher setting is considered.  A lower setting estimated at no
  less gain is skipped when sizing an overload reduction.

### Upstream
- **#2744** keeps the column editor window on the screen.

## [1.0.0-ap-19] - 2026-11-23

Gain Check judges by signal-to-noise instead of the noise floor, no tone blips at the start of NBFM transmissions.
Builds on ap-18.

### Gain Check (fork)
- **Signal-to-noise rule.**  Every channel on a tuner gains or loses signal-to-noise with the setting the same way, so
  the steady signals the check can see stand in for the weak channels it can't.  It now recommends the lowest
  allowed setting whose steady signals are within 1.5 dB of the best, never below the noise floor setting.  The
  noise floor rule alone picked far too little gain on the HydraSDR/Airspy and RSP tuners: Denmark's RF One was
  sent to Linearity 4, where the signals were 16.8 dB above the noise against 28 dB at 11, and Bridgton Police
  turned hissy.  A signal counts as steady when it is at least 10 dB above the noise, varied no more than 2 dB
  within its step and shows at a neighbouring setting too, so a transmission passing during one step doesn't count.
- **Overload goes down only as far as needed.**  When the tuner clipped at your setting, the check now estimates how
  much less gain the history's peak needs (3 dB of headroom below full scale) and stops there, instead of allowing
  every lower setting.  Denmark's RF One at 12 (peaks 6.4 dBFS): 9, not 4.
- **Your setting is kept when it has plenty of headroom** (history peaks at or below -10 dBFS) and nothing measured
  says a lower one does as well.  Daly's RSP1B at LNA 4 (peaks -24 dBFS) was lowered to LNA 5 by ap-18; ap-19
  recommends LNA 3.
- **Says when a strong signal is what holds the gain down:** when more gain would still improve the signals but the
  peaks leave no room, the explanation says so and suggests moving the strongest signals to another tuner or a notch
  filter.

### NBFM (fork)
- **No squelch tone blip at the start of a transmission.**  The CTCSS/DCS notch settles on each newly keyed tone in
  about 50-70 ms and let it through meanwhile (Denmark, Bridgton Police 225.7 Hz: blips 18-27 dB below the call level
  at the start of 5 of 6 calls).  The first 120 ms of each transmission now fade in; the blips are 41-47 dB below.

### Fixed
- Streaming status view: an error at start-up while the streams were being added (once per start).

## [1.0.0-ap-18] - 2026-11-22

Upstream Settings dialog, two NBFM resume windows and Gain Check fixes for RSP tuners.  Builds on ap-17.

### Upstream
- **#2753 Settings replaces User Preferences** (menu: Settings, Ctrl/Cmd-comma).  The dialog is redesigned with
  grouped pages, search and reset-to-default.  Settings carry over: upstream reads the same stored values.
- The fork's **Diagnostics (Logging)** page is now a page of the Settings dialog (General group), with a switch for
  each subsystem and one for all of them.  The fork's Now Playing muted channels and event filters, debug logging
  switches, column layouts and table sort orders keep the values stored by earlier builds.

### NBFM: two resume windows (fork)
- **Carrier dropped: 0.5 s** (as before ap-17).  The next transmission on a channel can follow within a second, so
  a carrier drop no longer waits 1.5 s.
- **Tone or DCS code lost while the carrier stays up: 1.5 s**, with the audio held and released into the call when
  the tone comes back (ap-17 behaviour).  The same transmitter is still keyed, so it is the same call.
- The `Call ended` and `Call continues` lines name the window that applied.

### Gain Check (fork) - Daly, RSP1B 24050F5260 left at LNA 9 with VHF silent
- A setting whose noise floor couldn't be measured (the -200 dBFS "no estimate" value) is shown as "not measured",
  is never recommended and no longer counts as the tuner's own noise.  At Daly two such settings made LNA 9 look
  99 dB above the noise and LNA 9 was recommended again.
- The tuner's own noise comes from the lowest settings that were measured, and the noise floor rule starts at the
  quietest setting: a low setting that reads noisier than the ones above it is not taken as the point where gain
  starts amplifying noise.
- **RSP LNA states (and Airspy/HydraSDR steps) can now climb more than one setting.**  They have no dB values, so a
  higher setting was allowed only one step at a time.  The check now estimates each setting's gain from its own
  measurements (the rise in noise floor, signals and peak, whichever is largest) and allows the settings that fit
  the headroom left by the history's peak, less 3 dB.

### Now Playing
- Channels without their own talkgroup list (NBFM, AM, ...) show **Calls by Talkgroup** in the same section and
  table layout as P25, EDACS and Type II channels, instead of the old free-text list.

## [1.0.0-ap-17] - 2026-11-22

NBFM paging calls no longer split, call end reasons in the log, own-channel overload advice and upstream fixes.
Builds on ap-16.

### Fixed in the fork: NBFM calls split mid-transmission (Denmark, Oxford County Fire 154.0700, 2026-11-22 09:51)
- **Cause: the DMR/TDMA interference veto tripped on a paging tone.**  The detector looks for the 33.3 Hz slot
  cadence in the audio envelope, but its 2 ms envelope aliased a steady tone's ripple onto that cadence: a 768 Hz
  tone (the page's A tone) tripped it, as did 483.3 and 766.7 Hz.  The veto closed the tone gate at once - no
  squelch tail - and the gate only reopened after the detector released and the CTCSS tone re-confirmed, about
  825 ms later, as a new call.  A window may now only trip the veto when the slot cadence also modulates a properly
  filtered envelope by at least 2%.  Steady tones from 280 Hz to 2.2 kHz no longer trip it (0 of every window, with
  CTCSS and noise); TDMA-like bursts trip it as often as in ap-16 (186, 186 and 148 of 200 buffers).
- **Resume window.**  If a tone-filtered NBFM call ends and the same channel comes back within 1.5 s (was 0.5 s),
  it continues the same call.  This now also covers the CTCSS/DCS tone being lost while the carrier stays up, and
  the audio received during the gap is held and released into the call, so nothing is lost (a 0.8 s tone dropout in
  a test keeps all its audio).  The call (and its recording) is kept open through the window.  Calls on these
  channels therefore end 1.5 s after the carrier drops instead of 0.5 s.
- **Call end reasons at INFO.**  One line per call end: `Call ended - carrier dropped`, `CTCSS tone lost with the
  carrier still up`, `wrong CTCSS tone ...`, `DMR/TDMA interference on the channel`, `tone not confirmed after the
  carrier came back`, each with the call length and how many times it continued; and `Call continues - ... resumed
  within the 1.5s window (N ms of held audio released into the call)`.
- The delay before audio returned was the detector release plus tone confirmation; with the resume window that
  audio is held and kept instead of starting a new call.

### Overload
- When the strongest signal on an overloaded tuner is one of its own channels, the overload warning names the
  channel and Gain Check adds a note: lowering the gain costs that channel nothing, and the weaker channels decide
  how low to go.  The tuner's channel list is refreshed once a minute.

### Also fixed in the fork
- **Unknown P25 encryption IDs** mute the call only when the same ID arrives in two LDU2s in a row (a real
  encrypted talkgroup repeats it every LDU2).  A one-off ID from a bit error (Denmark: ID 8 on talkgroup 711) is
  logged and the call keeps playing.
- **Stream settings** text fields grow up to 420 px instead of the whole window width.

### From upstream
- **#2755** fix for the 11-tap 256-bit vector half-band decimation filter: taps 8-10 multiplied the wrong samples on
  machines that pick the 256-bit implementation (every fleet CPU reports 256-bit SIMD).
- **#2749** P25 Phase 1 data packets longer than 5 blocks, **#2647** Now Playing alias names refresh when the alias
  list arrives after the call identifiers, **#2751** old settings classes removed, **#2748** Gradle 9.9.2.
- Not taken yet: **#2753** Settings dialog redesign (renames every preference class; 261 files) - in a later build.

## [1.0.0-ap-16] - 2026-11-21

Upstream's full JavaFX application, the Gain Check fixes from the Daly day logs and better overload logging.  Builds
on ap-15.

### From upstream
- **#2725 Full JavaFX application.**  The main window, Now Playing, audio panel, streaming status and spectrum are
  JavaFX; Swing, FlatLaf, JIDE and MigLayout are gone.  The spectrum and waterfall can be hidden (View menu,
  Ctrl+Shift+S), which frees its processing and memory.  The audio panel is a playback display at the top of the
  window with per-channel mute.
- **#2732** audio panel spacing, **#2735** baseband recorder labels show .wav and .iq, **#2736** DMR decoder resets
  its sync mode after inactivity, **#2739** master mute turns off the channel level meters, **#2743** auto-added
  talker alias radios show their identifier.
- **#2737** every decoder's Now Playing details use one column-aligned layout in a monospace font.
- Not taken: #2741 (JMBE 3.0 ProVoice codec) - the fork keeps its own ProVoice decoding.

### Kept from the fork in the new JavaFX window
- Now Playing "Show in Waterfall" still zooms to the channel (now on the new main spectral display).
- Now Playing event and message filters and history sizes are still kept between sessions.
- The P25 "Calls by Talkgroup" list (talkgroup, alias, calls) and the NBFM tone filter details use the new layout.
- The fork's Swing table sorter for the old channel table is removed; the table is JavaFX.

### Gain Check (after ap-15 sent a Daly RSP1B to LNA 9 and its VHF channels went silent for 16 hours)
- **Only real control channels are the reference.**  EDACS, Type II, MPT-1327, LTR-Net and Passport control
  channels, and P25 Phase 1 channels that decoded a control channel status broadcast in the last two minutes.  A
  conventional P25 channel (Salem Police on Daly) is no longer used; P25 Phase 2, DMR and NXDN tuners follow the noise
  floor.
- **Never below the noise floor setting.**  The control channel can be strong at every setting while the tuner's
  other channels are weak; the recommendation no longer goes below the setting where the noise floor rises 3 dB above
  the tuner's own noise.
- **Mild overload, small step.**  When only the tuner reported overload (RSP events) and no sample reached full
  scale, the recommendation goes down two settings at most.
- **Not receiving.**  A tuner with no channels isn't streaming: the signal level section says so and Gain Check
  explains instead of measuring blank values.
- **Put Back** button after Apply restores the previous setting; the log records both settings.

### Logging
- **Overload warnings name the strongest signal** in the tuner's bandwidth, e.g. `strongest signal 164.2125 MHz,
  48 dB above the noise`, so the transmitter causing it can be found.  A peak above 0 dBFS (possible only on Airspy
  and HydraSDR, whose converter is real, not I/Q) is marked as the converter clipping.
- **Channels per tuner.**  A line lists each tuner's channels with frequencies when it first carries channels and
  whenever the list changes (standard channels only; traffic channels come and go with every call).

### Fixed in the fork
- Hotplug polling skips the tuners already running before reading their USB serial, so ap-15's two "Access to USB
  tuner denied" errors at startup on Denmark are gone.
- The Tuners tab no longer throws an error for a tuner that is shutting down when the program closes.

## [1.0.0-ap-15] - 2026-11-21

Fix for HydraSDR RFOne tuners that wouldn't start (Denmark).  Builds on ap-14.

### Fixed in the fork
- **Earlier HydraSDR RFOne units are started as HydraSDR tuners.**  These units use the Airspy USB ids (1d50:60a1)
  and only differ from an Airspy in their USB serial string (`HYDRASDR SN:...`).  The 0.6.2 builds drove them with
  the old Airspy code, which didn't check the serial string, so they ran as Airspy tuners.  The 1.0.0 builds use
  libairspy, which only opens devices whose serial starts with `AIRSPY SN:`, so they failed with
  `airspy_open_sn failed: AIRSPY_ERROR_NOT_FOUND (-5)`.  Tuner discovery now reads the serial string of each
  Airspy-id device and starts an RFOne as a HydraSDR tuner; libhydrasdr supports the RFOne on both its own
  (38af:0001) and the Airspy USB ids.  The log names each RFOne found this way.  An RFOne set up under the old
  build as an Airspy keeps its channels, but its tuner settings (gain, sample rate, PPM) start from the HydraSDR
  defaults and need to be set again in the Tuners tab.

## [1.0.0-ap-14] - 2026-11-20

Upstream's six changes of 20 November, including the new JavaFX Tuners tab, with the fork's gain tools moved onto
it.  Builds on ap-13.

### Added from upstream
- **New Tuners tab** (#2720): a tuner list with status pills and configurable columns, an Add Tuner menu, and a
  sectioned editor - header with status, enable switch, spectrum/record/restart; Tuning; Gain; Options; Frequency
  Correction; collapsible Frequency Limits.  Every tuner editor rebuilt in JavaFX.  **New frequency control**: hover
  a digit and scroll, or click its upper or lower half, to step it; or type a frequency (e.g. 851.0125) and press
  Enter.  Upstream fixes in the same change: RSPdx saved the FM notch as the DAB notch and never applied the HDR
  bandwidth; RSP2 external reference output and network tuner PPM weren't saved; FCD Pro gain/phase correction loaded
  swapped; Airspy/HydraSDR gain mode changes now apply the mode's gains.
- **Waterfall contrast for weak signals** (#2712): the waterfall's colours follow the noise floor, so weak signals
  stand out the same at any gain, sample rate or FFT size.
- **App branding, icons and a startup splash screen** (#2718, #2721).  The splash shows the fork's version.
- Test and README fixes (#2713, #2715).

### Changed in the fork
- **Signal level meter and Gain Check moved to the new Tuners tab.**  They are now a "Signal Level" section after the
  Gain section of the RTL-SDR, Airspy, HydraSDR and RSP editors, and the Gain Check window is a JavaFX window.  How
  they measure and recommend is unchanged from ap-13 (control channel or noise floor, 30-minute overload history).
- The fork's RSP recovery (re-finding an RSP the SDRplay API reported as removed and restarting its channels) and the
  logging of uncaught exceptions carried over unchanged.

### Checks
- Tests: 673, all pass, including upstream's new frequency control and tuner info tests and the gain check on a
  simulated tuner (its gain settings now applied on the JavaFX thread).

## [1.0.0-ap-13] - 2026-11-19

Gain Check measures against the tuner's control channel.  Builds on ap-12.

### Changed in the fork
- **Gain Check uses the control channel when the tuner has one.**  It finds the control channels running on the
  tuner (P25, DMR, NXDN, EDACS, Type II and other trunking decoders; a multi-frequency one on its current frequency)
  and, before changing anything, keeps the one that is on the air continuously: at least 10 dB above the noise in
  each of 4 measurements and steady to within 3 dB.  At each gain setting it measures that channel's
  signal-to-noise ratio, and recommends the lowest setting within 1 dB of the best.  A control channel is on the air
  the whole time and is a signal you decode, so every setting is measured against the same thing.
- **Without a control channel, the noise floor decides** (conventional channels): the setting where the noise floor
  has risen 3 dB above the tuner's own noise.  The "strongest signals in the band" reading is still shown but no
  longer decides: on a busy band it measured whatever happened to be transmitting.
- The 30-minute overload history from ap-12 still limits how high either rule can go.
- The window has a Control Channel column and says which rule it used; the log names the control channel.

### Checks
- Tests: 649, all pass, including a full Gain Check on a simulated tuner with a control channel (picked, measured at
  each setting, recommendation before overload) and the noise floor rule ignoring a passing transmission.

## [1.0.0-ap-12] - 2026-11-19

Gain Check fixes after the first day of ap-11, and the EDACS System Key option.  Builds on ap-11.

### Fixed in the fork
- **Gain Check no longer recommends a gain that overloads a while later.**  On Somerville, ap-11 sent an RTL from
  32.8 to 42.1 dB, where it then overloaded most of the time: a strong transmitter that keys up now and then happened
  to be off during that setting's 2-second measurement.  Gain Check now also uses how the tuner did at its own setting
  over the last 30 minutes (kept for each tuner; changing the gain starts a new history):
  - overload at your setting in that time: only lower settings are recommended;
  - no overload: a higher setting only as far as the highest peak in that time leaves room for, keeping 3 dB of
    headroom (RTL-SDR); one setting higher at most, and only with peaks at or below -6 dBFS (Airspy, HydraSDR, RSP);
  - less than 5 minutes at your setting: nothing higher.  Run it after the tuner has been at one setting a while.
- **When traffic comes and goes, the noise floor decides.**  Each setting's strongest signals are now measured twice.
  When they were steady (a control channel), the recommendation is as before: the lowest setting within 1 dB of the
  best signals.  When they weren't, it is the setting where the noise floor has risen 3 dB above the tuner's own noise
  - past that, more gain mostly amplifies noise.  The window and the log say which rule was used.
- **The 5-minute overload warning ignores Gain Check's own test settings.**  ap-11 logged one false overload warning
  right after every check.

Replayed on ap-11's three Gain Check results: Summit 800's Airspy stays at 10; the Somerville RTL that went to 42.1 dB
gets 28.0 dB; the one that overloaded at 15.7 dB gets a lower setting.

### Added in the fork
- **EDACS System Key (ESK)** switch in the EDACS channel editor (off by default): for systems that XOR the control
  channel messages with 0xA0.  Not tested on the air (MBTA doesn't use it).  Also added to the upstream EDACS pull
  request (#2706) after a reviewer asked for it.

### Checked, no change needed
- **EDACS encryption:** 4,088 MBTA ProVoice transmissions recorded on Cambridge (2026-11-19 15:21-20:08, 24
  talkgroups) all decode as speech, and no header carries an unexplained flag - MBTA doesn't appear to use encryption,
  so no encrypted-call handling was added.  2% of calls had more than 30% of their voice frames damaged, spread evenly
  over all 13 voice channels: reception, not one channel.

### Checks
- Tests: 647, all pass, including the three ap-11 Gain Check tables replayed against the new recommendation, history
  kept per setting, and test settings kept out of the history and the log.

## [1.0.0-ap-11] - 2026-11-19

Upstream's channel signal meter (taken from its branch before it is merged), a 20-band graphic equalizer, and new
tools for setting tuner gain: overload warnings in the log, a signal level meter in each tuner panel and a Gain Check
that recommends a setting.  Builds on ap-10.

### Added from upstream (branch `2646-channel-snr`, not yet in upstream master)
- **Channel signal strength and SNR readout** (#2646): the channel spectrum view (Now Playing, Channel Spectrum tab)
  shows the selected channel's power in dBFS and its signal-to-noise ratio, below the channel bandwidth label.  The
  noise floor is measured from the tuner's own samples near the channel, so it works on every tuner type.  The
  measurement runs only while a channel spectrum is open and stops a few seconds after it closes; otherwise it costs
  nothing.  Useful for setting tuner gain: raise gain while the SNR improves, back off when it stops improving or the
  noise floor rises with it.
- Because it comes from an unmerged branch, upstream may still change it before release; the fork will follow.

### Changed in the fork
- **Graphic equalizer: 20 bands instead of 10** (P25, EDACS and Type II channels), 170 Hz to 3.5 kHz about a quarter
  octave apart, for finer control.  The ten earlier frequencies are still there as every other band.  The editor now
  shows one vertical slider per band, like a hardware equalizer, with a Flat button; double-click a slider for 0 dB.
- **Existing settings carry over.**  Each earlier band keeps its gain, the new band between two earlier ones gets their
  average, and the new 170 Hz band starts flat.  The sound is close to before but not identical (narrower bands), so
  listen to equalized channels once.  The playlist still saves the 10-band settings as well, so going back to ap-10
  keeps them (approximately).

### Added in the fork: setting tuner gain
- **Overload warnings in the log.**  Every tuner's samples are checked four times a second for samples at the top of
  the tuner's range (clipping), where strong signals create false signals and raise the noise floor.  When 0.01% or
  more were at full scale over 5 minutes, or an RSP reported an overload itself, the log says so: `Tuner [name] overload
  over the last 5 minutes: 0.120% of samples at full scale, peak 0.0 dBFS - reduce the gain`.  Nothing is logged
  otherwise.  Costs a fraction of a millisecond a second per tuner.
- **Signal level meter in the tuner panel** (RTL-SDR, Airspy, HydraSDR, RSP; Tuners tab, below the gain controls):
  green OK, amber "Little headroom" (peak above -3 dBFS), red "Overload - reduce gain"; peak level, share of samples
  at full scale, noise floor, and how far the strongest signals are above it.  Updates once a second while shown.
- **Gain Check button** next to the meter: steps the gain through every setting (RTL gain list, Airspy/HydraSDR
  Linearity or Sensitivity gain, RSP LNA state), about 3 seconds each, measures each one, shows a table, puts your
  setting back and recommends one: the lowest gain without overload whose strongest signals are within 1 dB of the
  best.  Apply Recommended sets and saves it.  The tuner's channels hear the gain changes while it runs (1-2 minutes;
  an RTL-SDR has about 29 settings, an Airspy 22, an RSP about 10).  Run it while a busy channel, best a control channel, is on the tuner.  Results go to the
  log too.  Not available with AGC on (RTL) or the Custom gain mode (Airspy/HydraSDR).

### Checks
- Tests: 639, all pass, including upstream's new noise floor estimator and signal meter tests, new tests for the
  equalizer bands, the conversion of 10-band settings and reading and writing both forms in a playlist, and for
  overload detection, the gain check's measurements and recommendation, and a full gain check on a simulated tuner.

## [1.0.0-ap-10] - 2026-11-19

Upstream's four changes of 19 November.  Builds on ap-9.

### Added from upstream
- **Copy rows with Ctrl-C** (#2691): in the Now Playing Events and Messages tabs several rows can be selected and
  copied, one line per row with the visible columns separated by tabs, as the old Swing tables allowed.
- **Talker aliases** (#2697): when a system sends both a radio's short ID and its fully qualified ID, the automatic
  talker-alias feature creates one alias for both instead of two.
- **"Group" renamed "Category"** in the alias editors (#2696), so it isn't read as a talkgroup.  Screen labels only;
  playlists are unchanged.
- **No misleading warning before SIMD calibration** (#2698): the signal-processing factories treat "not calibrated
  yet" as a normal state and use the standard code without logging an "unrecognized implementation" warning.

### Fixed in the fork
- **Error when a channel stops during a tuner sample rate change** (upstream race, `ConcurrentModificationException`
  in FrequencyController, seen once each on Paxton and Monson on 18 November and on Paxton on ap-2).  Stopping a
  channel removed it from the list being notified of the change; the other channels on that tuner could miss the
  notification.  The list is now copy-on-write, so each notification walks a snapshot.
- **Dropped-sample warnings only for sustained loss.**  Since ap-9 counts RSP samples correctly, Daly's two RSP1Bs
  warned about single 20-40 ms gaps every 15-90 minutes (0.00% of the stream).  A drop summary is now a warning only
  when at least 0.01% of the stream was lost over the summarized period (Monson's 1.3-1.8% and Paxton's 0.04% still
  warn); isolated short gaps go to the debug log.  Detection itself is unchanged.

### Checks
- Tests: 611, all pass, including upstream's new history-table copy and talker-alias tests, a test that a channel
  removing itself during a broadcast no longer fails (fails on ap-9), and the warning threshold checked against the
  18 November drop summaries.

## [1.0.0-ap-9] - 2026-11-18

Upstream's channelizer buffer change (#2672) of 18 November, on its own because it affects how samples flow from
every tuner.  Builds on ap-8.

### Changed from upstream, merged with the fork's own queue fix
- **The queue between a tuner and its channels is sized by time, not by buffer count.**  It held 500 buffers, which
  is about 85 ms at an RSP's buffer size but about 6.8 s at an RTL-SDR's, so a short processing stall dropped
  samples on RSP tuners.  The queue now holds 2 seconds of samples on every tuner (upstream uses 1 second; the fork
  keeps the 2 seconds it has run with since ap-15.9.1).
- **Until a tuner reports its sample rate, the queue starts with a generous provisional size** (2 seconds at
  10 MSPS), as the fork did since ap-15.9.1.  Upstream sizes it from the rate when it is still zero, which would
  start the queue at a single sample - the cause of the RSP1B sample starvation fixed in ap-15.9.1.
- **RSP tuners reported twice the samples they delivered** (upstream fix).  This corrects upstream's sample drop
  monitor on RSP1B machines (Daly, Somerville, Audubon) and the spectral display's buffer handling.
- **Channels copy only their own samples** out of the channelizer's output (upstream), so a slow channel queues only
  its own data and the shared sample arrays go back to the channelizer straight away.
- Queue overflow warnings still name the tuner and report the bound, now in samples.

### Checks
- Tests: 600, all pass, including upstream's queue and channel batch tests and a fork test for changing the queue
  bound while running (provisional bound to real bound).
- The replays feed decoders directly, so they don't exercise this change; it needs a trial on tuners - an RSP1B
  machine (Daly or Somerville) and Cambridge (RTL-SDR and RSP).

## [1.0.0-ap-8] - 2026-11-18

Upstream's four changes of 18 November (02:12-03:47) other than the channelizer change, which is ap-9.

### Added from upstream
- **New Map tab** (#2681): rebuilt in JavaFX like the other new screens, replacing the old Swing map viewer.
  OpenStreetMap tiles with a memory and disk cache (up to 512 MB, filled only when the Map tab is used), radio tracks,
  the Radio Reference tower pins with their hover card and right-click menu, your location, and the map controls.
  Map settings are kept in Java preferences, not the playlist, so build 25 and ap-7 still load the playlist.
- **NXDN Type-D audio** (#2688): audio of new and late-joined calls handled correctly; call responses read correctly
  on multi-system networks.
- **Talker aliases** (#2689): the automatic talker-alias renaming (ap-5) only touches aliases in its own Talker Alias
  group; aliases you made yourself are left alone, without duplicates.
- **Display theme** (#2673): the font size preference works together with the display theme.

### Checks
- Tests: 595, all pass.
- Replays identical to ap-5: DMR (Salem State Police, OneVoice Boston) and NXDN (Georgetown).  These recordings hold
  no NXDN call responses, the message #2688 changes.

## [1.0.0-ap-7] - 2026-11-17

### Status
- Applied, tested (`.\gradlew test`), built (`sdrtrunk-ap-versions\v1.0.0-ap-7`) and pushed 2026-11-17 22:05.
  Running on Somerville, Summit 800, Cambridge and Audubon from about 22:20, with every Diagnostics box off.
  Rollout to Daly (first), Baker, SDR22, Monson and Paxton once the overnight logs are checked; build 25 stays the
  fallback for a week.

### Not added
- **Noise reduction for Motorola Type II and EDACS analog voice** (the Boston SmartZone background).  A noise gate
  (`1.0.0-ap-8`, never applied) left the noise audible at the start of each call and pumping with the voice.  Also
  tried on three Boston calls and rejected by ear: spectral noise reduction (removes 15-30 dB between words but sounds
  tinny and "gargles" under the voice), fixed filters like the NBFM chain (low-pass, hiss shelf, notch: smooth but no
  better), and RNNoise (erases narrowband speech).  The noise is broadband hiss across the voice band about 25 dB
  under speech; it is left as is.  The analog voice path keeps only its high-pass filter.  The gate is on the
  workspace branch `ap-8-noise-gate-rejected` only.
- **NBFM channel filter:** upstream's filter (#2556) and the fork's give the same trade-off once their thresholds are
  matched (Somerville Police, 24.2 s of tone: fork at 0.16 passes 15.5 s with 7.0 s of other audio; upstream at 0.22
  passes 15.0 s with 9.0 s).  The fork's filter stays; raising Somerville Police to 0.16/0.16 and Everett Police to
  0.16/0.25 on Now Playing > Channel is an option.

### Changed
- **The log keeps only what is needed; per-call detail moves behind the Diagnostics tick boxes.**  Now DEBUG, written
  when the category is on:
  - Zello stream started / stopped (Zello streaming, on by default): ~17,000 lines in 5 hours on Somerville.
  - EDACS call summary, "voice channel open ... audio ... damaged frames" (EDACS / ProVoice decoder).
  - Motorola Type II call summary (Motorola Type II decoder).
  - ProVoice "silence throughout - not recorded" (EDACS / ProVoice decoder).
  - NBFM "Tone coverage (measurement only)", one per call (CTCSS / DCS squelch codes).
  - P25 Phase 1 "call closed after ... without audio" (P25 decoder).
  Still INFO: call lines (who, when, streams), warnings and errors, the 10-minute P25 health and sync summaries,
  tuner frequency error, start-up and shutdown.  `tools/fleetcheck.py` needs Zello streaming on to check for wedged
  Zello streams (it is on unless turned off).
- **The log lists the Diagnostics categories that are on and off** after the storage directories at start-up.  They
  are applied before the log file opens, so the log didn't show them.

## [1.0.0-ap-6] - 2026-11-17

### Fixed
- **False "dropping samples" warnings on RTL-SDR tuners that only carry traffic channels** (Cambridge, RTL-2832/R828D
  20260003: 141 warnings in 4.8 hours, 36 ms to 2.9 s each).  The fork keeps an RTL tuner's stream running while it
  has no channels and discards those samples on arrival (edacs-10, the Monson crash fix).  Upstream's sample drop
  monitor (#2662) counts only the samples passed on to channels, so each idle gap of under 2 seconds between traffic
  channels was reported as samples lost on the USB bus.  The discarded samples are now counted too.  A real USB
  drop still shows, as a shortfall in the samples arriving.

### Trial of ap-5
- Somerville, Summit 800, Cambridge and Audubon from about 10:45 on 2026-11-17, 4.7-4.9 hours each: no uncaught
  exceptions, no decoder errors; Audubon closed twice on ap-5 (10:55, 15:10) with no errors.  Audubon DMR (OneVoice
  Haverhill, Salem State) and NXDN (Georgetown) calls decode with audio; Georgetown recordings at normal level.

## [1.0.0-ap-5] - 2026-11-17

Upstream's four changes of 17 November (02:25-06:51) and two shutdown fixes.

### Added from upstream
- **Waterfall right-click on a signal** (#2671): Radio Reference options; the pop-up card lists matching channels,
  playlist channels first (enabled ones first), then Radio Reference ones by distance from your location.
- **Alias list tracks a Radio Reference system** (#2676), optional, with automatic talkgroup alias updates and a new
  preferences page.  Alias list names stay sorted, as in the fork.  Stored in the playlist as `alias_list`; older
  builds ignore it, so build 25 still loads the playlist.
- **Talker aliases added to the alias list automatically** (#2680), per channel, for P25, DMR and NXDN.  Channels
  already in a playlist keep it off; new channels have it on.  Nothing changes in an alias list until it is
  turned on for a channel.
- **Alias List column in Now Playing** (#2683); sorts like the other text columns.
- README.

### Fixed
- **Error in Now Playing when channels close** (Somerville and Audubon, 2026-11-16): the table's selection could land
  on a row whose channel had already gone; also wrong in upstream.
- **Error stopping a multi-frequency channel while it hunts** (OneVoice Confirmed LCN, Audubon): a frequency rotation
  and the stop could both take the same tuner channel source.  The swap is now locked, and a source that arrives after
  the stop is handed back to the tuner.

### Checks
- Tests: 579, all pass.
- Replays identical to ap-4: P25 Phase 1 (5 Summit Central recordings), EDACS (MBTA), Motorola Type II (Monson),
  ProVoice, DMR (Salem State Police, OneVoice Boston) and NXDN (Georgetown).

### Trial of ap-3 and ap-4
- Somerville and Summit 800 on ap-4 from 22:15 on 2026-11-16; Cambridge on ap-2.  Overnight to 07:31: no uncaught
  exceptions, no decoder errors, memory flat; Summit 800 Airspy 0 dropped samples in 451 minutes; three Zello
  disconnects (server side), each back on the first attempt.  Second night for ap-2: Watertown 56 -> 135, Cambridge
  Fire Ch 5 EMS 53 -> 128, Pro EMS 120 -> 231 Zello transmissions, so the first night's lower counts were traffic.

## [1.0.0-ap-4] - 2026-11-16

### Fixed
- **Right-click on a Now Playing channel did nothing** (Somerville and Summit 800, first minutes of ap-3).  Upstream's
  new channel table (#2660) builds the menu as it opens, but JavaFX doesn't open a menu that is empty, so the menu
  never opened and was never built.  The menu is now built when the row is right-clicked, before it opens.  Also wrong
  in upstream.  Checked under a virtual display: the old way opens nothing, the new way opens the menu.

## [1.0.0-ap-3] - 2026-11-16

Upstream's 15 changes after the 1.0.0 release (13-16 November), with the fork carried over where they meet, and the
two editor fixes from the ap-2 trial.

### Added from upstream
- **P25 "Ignore Encrypted Calls"** (#1045): Phase 1 and Phase 2 editors.  A control channel doesn't take a traffic
  channel for a grant marked encrypted.  On the Phase 2 editor it sits where upstream put it; the fork's "Ignore
  Unaliased TGs" moves one place right.
- **New spectrum and waterfall** (#736), JavaFX, for tuners and the Now Playing channel tab.  The fork's "Show in
  Waterfall" still zooms 16x on the channel.
- **Radio Reference on the map and spectrum** (#2641), with a premium subscription.  The fork's EDACS site
  configuration and the tone/NAC filter from a frequency's tone field are kept.
- **DMR:** voice frames need at least one CRC-valid audio frame (#2652); Hamming and BPTC error correction (#2656,
  #2658); corrected EMB QR(16,7,6) table (#2645).  The fork's own EMB decoder rule (edacs builds) is replaced by
  upstream's: it made up for EMB words that were always two bits from a valid word (Salem State Police), and the wrong
  table was the cause.  Not replayed: no DMR recording in the workspace.
- **NXDN audio** uses the codec's gain control only (#2654).  With JMBE 2.1.1 the fork already skipped the old 5x gain,
  so audio is unchanged.  NonClippingGain is kept for P25 Phase 1 and ProVoice with an older JMBE library.
- **Network tuners, rtl_tcp** (#2471).
- **Now Playing rebuilt in JavaFX** (#2660): Talker column, column chooser; Tuner column (#315); System and Site
  columns, hidden by default (#2669).  Talker alias handling reworked in the P25, DMR and NXDN decoders.
- **Sample drop monitor** (#2662): logs a tuner that delivers fewer samples than its sample rate.  Off for Airspy and
  HydraSDR, whose drivers count dropped samples exactly and whose count the fork already logs once a minute
  (WidebandStreamMonitor).  RTL-SDR and SDRplay tuners gain it; the fork had nothing for them.
- Headless start fix (#2620); README.

### Carried over to the new Now Playing
- Right-click **Mute / Unmute** (alias Listen toggle, or this channel only when it has no alias; tooltip says which),
  the alias of the channel's last call, and the mute of a channel without an alias re-applied when it restarts.
- Right-click **Show in Waterfall**.
- **Sortable columns**, text without regard to case; the sort is kept between sessions for every Now Playing table.
- **Details tab:** channel configuration header (decoder, frequencies, alias list) and calls by talkgroup.
- **Events and Messages:** filter choices and history size kept between sessions (message history size is new).
- P25 Phase 1 "Talkgroup To Assign" still replaces the talkgroup on calls.

### Changed
- **P25 Phase 1 editor: the "Talkgroup To Assign" box is the same width as the NAC box** (120).  Upstream's voice
  codec controls make its grid column grow, so the box stretched across the editor.
- **Voice codec sliders (comfort noise and tone volume) have a fixed width** (200) on the DMR, NXDN and P25 Phase 1
  and Phase 2 editors.  Upstream lets them stretch; the value and reset button now sit beside the slider.

### Checks
- Tests: 558, all pass (in the workspace under a virtual display; upstream's JavaFX table tests need one).
- Replays against ap-2, identical output: P25 Phase 1, 5 Summit Central recordings, 820 messages; EDACS (MBTA),
  30,651 messages; Motorola Type II (Monson), 5,033 messages; ProVoice, 40 recordings, 1,621 messages.
- Not seen on screen: the new Now Playing, spectrum, map and editors.

### Trial of ap-2
- `1.0.0-ap-2` on Somerville, Cambridge, Monson, Summit 800 and Paxton (from 10:18 on 2026-11-16): no uncaught
  exceptions, memory steady, Code 3 Stream uploads all accepted (Paxton 1,699 of 1,699).  Paxton and Monson both
  sign in to the Zello accounts for C-PTL-1 and C-PTL-3 and kick each other off; a playlist matter, left as it is.
  Somerville and Cambridge Zello counts lower on the first night: night traffic.

## [1.0.0-ap-2] - 2026-11-15

### Fixed
- **Background noise on digital Motorola Type II and ProVoice calls** (Cambridge, first hour of 1.0.0-ap-1: "slight
  background rumble in the SmartZone channels"). Build 25 gave every voice codec its settings when the codec was
  loaded - gain control on, comfort noise at the default 0.05. Upstream's codec module, taken in ap-1, only sets them
  from a channel's own JMBE settings, and these two kinds of voice channel have none, so they ran on the library's
  defaults. The build 25 defaults are applied again when the codec loads; a channel's own settings still replace them.
  Not confirmed by replay: the workspace has no JMBE library, so the codec's audio cannot be compared there.
- Windows package made from the installed JDK (the pinned download no longer matched it).
- The versions folder only receives the zip of the version being built (v1.0.0-ap-2 had also received the ap-1 zip,
  left in the build folder by the earlier build). Build script only; the program is unchanged.

### Trial
- `1.0.0-ap-1` ran on Somerville from 18:13 and Cambridge from 18:09 on 2026-11-15; `1.0.0-ap-2` replaced it on both
  at about 19:35. First-hour logs of ap-1: no uncaught exceptions, playlists complete, Zello 29 of 29 logged on at
  Somerville (722 transmissions started in 46 min against 710 in the 46 min before on build 25), Cambridge 43 Type
  II and 159 EDACS calls with none lost at start, no tuner unavailable.
- The background heard on the Boston SmartZone analog calls at Cambridge is in the transmissions themselves (see
  SESSION-STATUS.md); not changed by this build.

## [1.0.0-ap-1] - 2026-11-15

The fork moved onto upstream SDRTrunk 1.0.0 (`v1.0.0`, `73d32386`). Everything the fork had in `edacs` build 25 is
carried across; `MIGRATION-1.0.md` has the inventory, the departures from it and the checks.

### New to the fork (comes with 1.0.0)
- Dark theme and the Appearance preference page; accessibility labels on the editors.
- LimeSDR tuner support; MotoTRBO LRRP additions; duplicate-library check at start-up.
- Upstream's JMBE controls on the DMR, NXDN and P25 channel editors (comfort noise, tone gain, AGC, legacy tone
  levels). They replace the fork's own JMBE pane.
- Java 27 (was 25).

### Changed
- **Code 3 Stream.** The stream type the fork called "ThinLine Radio" is now "Code 3 Stream". The upload format is
  unchanged. A stream saved under the old name loads as a Code 3 Stream with its settings. The Diagnostics tick box
  keeps its saved state under the new label.
- **Thinline Radio.** Upstream's own stream type (#2626, added after the 1.0.0 release) is included beside it. It is
  an Rdio Scanner upload under its own name and gets the fork's upload logging and no-response fix. Upload log lines
  now start with the service name (Rdio Scanner, Thinline Radio).
- `tools/fleetcheck.py` recognises the upload log lines of all three services.
- Version comes from `gradle.properties` as before (`projectVersion`), overriding upstream's git-tag version.

### Fixed
- C4FM symbol processor: the balance and deviation calculations keep their range inside the sample buffer. An
  optimized sync offset close to the start of the buffer gave index -1 (Monson 2026-11-15, a DMR channel, once in an
  hour; the buffer was lost). The fault is upstream's and is in stock 1.0.0.

### Carried unchanged from `edacs` build 25
Zello Work and Friends & Family; NBFM tone filtering, bleed rejection, audio options, tail removal and watchdog;
P25 NAC filter, talkgroup override and decoder fixes; DMR colour code filter and call-start confirmation; RSP
recovery, rate-sized sample queue, frequency error handling; EDACS Extended Addressing and ProVoice; Motorola
Type II / SmartZone; ignore unaliased talkgroups; silent transmissions not saved or streamed; Details tab call
lists; Now Playing mute; one playlist for both programs; Diagnostics preferences; 4 GB heap.

### Not taken from upstream
- The NBFM channel filter and noise correction of #2556. Replayed on Somerville recordings they lost weak calls at
  the fleet's thresholds (see `MIGRATION-1.0.md` section 9). A later build, with a threshold conversion.
- Upstream's CTCSS/DCS classes: its tone names differ from the names the fork's playlists store.
- The stop-streaming step in the RTL tuner controller (removed on purpose in edacs build 10).
- The nightly and release GitHub workflows.

### Checked before delivery
NBFM, P25, Type II control, EDACS control and ProVoice recordings decode identically to build 25; the Somerville and
Cambridge playlists load to identical settings; 430 tests, 429 pass (one needs a display). Nothing on screen has been
seen, and the Windows package has not been built.
