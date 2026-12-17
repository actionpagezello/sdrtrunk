# SDRTrunk AP Features - Session Status (1.0.0 series)

> `CLAUDE.md` (repo root, gitignored) is the primary session context file. This file tracks build state at a glance.
> The 0.6.2 series status (ap-15.x, ap-16.x, `edacs` builds 1-25) is in `SESSION-STATUS-0.6.2.md`.

## 2026-12-16 23:55 - `1.1.0-ap-3-gaintest-2` delivered: per-channel ratios logged, three faults of gaintest-1 fixed (TEMPORARY)

- **Patch:** `logs\ap-1.1.0-ap-3-gaintest-2.patch`, 2 commits on the `gaintest` branch (`6c3f3da`).  Still temporary.
- **gaintest-1 results, 12-16, 30 sweeps on Summit 800, Cambridge, Paxton, Monson, Somerville** (logs in the chat,
  re-scored from the raw tables):
  - 12 tuners carry steady control channels.  On 8 decoding is flat over a wide range of settings.  The four where
    the setting matters: **Paxton RSP1B** at LNA 4 decoded 49% (RISCON East 19 of 40 msg/s, Cambridge Simulcast 12 of
    19), whole only at LNA 5; **Summit 800 Airspy** good only from 7 to 10 (best 8, his 10 = 94%, collapse at 11);
    **Monson `16531039`** at 0.0 dB 87%, full from 0.9 dB; **Monson `23140980`** 47% of samples at full scale at 0.0 dB
    and up to 100% above, P25 controls decode only at 0.0 dB - no gain setting fixes it (attenuator or filter).
  - **Optimizer rule: no pick on 22 of 30** (16 conventional-only tuners, 6 with control channels: an idle or weak
    channel is its worst channel).  Where it picked it was never wrong by decoding, and at Paxton it alone was right
    (LNA 5; Gain Check LNA 6 = 82%).  **Gain Check always picked**, fine on the 8 easy tuners.
  - **Front end overload without clipping:** Summit 10 to 11 noise +18.1 dB with signals +2.3 dB, Paxton RSP1B LNA 5 to
    LNA 4 +12.9 dB with +6.5 dB; decoding collapses there with 0% of samples at full scale.  Neither tool tests it.
  - Our rule 4 is the optimizer's method on one channel: on the logged control channel column it gives LNA 6 at
    Paxton and 9 at Summit, the Gain Check's picks.  His accuracy comes from following the worst of all channels.
- **Faults of gaintest-1:** Combined fell to the lowest gain when no setting passed every test (Summit: 1, 0%);
  the 97% decoding bar failed good settings (8 second counts vary a few percent); conventional channels with
  traffic during the sweep were counted and scored 0%.
- **gaintest-2:**
  - Each setting's log line has every channel's (S+N)/N: `ratios [853.4500*=12.3 ...]`, `*` = counted control
    channel.  Purpose: replay the optimizer's rule on a filtered channel list offline.
  - Counted channels: control channels by decoder (`GainCheckReference.find`) plus channels whose median message
    rate over the settings without overload is 5 a second or more and 60% or more of their best.
  - `frontEndOverloadIndex`: noise floor up 7 dB or more in one setting and 5 dB or more beyond the rise of the
    strongest signals; that setting and all above count as overload (`OVERLOAD (noise floor jump)`).
  - Decoding pick: the window around the best-decoding setting within 92% of it; the noise floor setting when it is
    inside, else the nearer edge.  LOSS below 90% of best.
  - Combined: the optimizer's rule on the counted control channels only (`controlChoice`), raised to the noise
    floor setting; the noise floor setting when there is no control channel or no choice; never at an overloaded
    setting, never above the history's ceiling; lowest gain only when every allowed setting overloads.  Decoding
    plays no part in it, so decoding scores it.
  - Replayed the 30 logged sweeps through the new rules (without control names or per-channel ratios, which
    gaintest-1 did not log): Paxton RSP1B jump at LNA 4, decoding pick LNA 5; Summit jump at 11, decoding pick 7.
- **Open:** whether Combined's control-channel rule beats both tools - needs gaintest-2 sweeps.  Suggested first
  check: Paxton RSP1B LNA 4 to LNA 5 and watch RISCON East / Cambridge Simulcast.

## 2026-12-16 12:20 - `1.1.0-ap-3-gaintest` delivered: Gain Check and Optimize Gain compared on one sweep (TEMPORARY)

- **Temporary test build on its own branch `gaintest` (base `015fc6d0`), not part of `ap-1.0`.**  To be removed once
  the data is in (Armen, 12-16).  It does not contain the ap-4 save prompt fix (`logs\ap-1.1.0-ap-4.patch`, still
  unapplied, still on `015fc6d0`).  Patch: `logs\ap-1.1.0-ap-3-gaintest.patch`.
- **Why:** control channel rows fade on several systems (Monson 12-13: P25 control channels sharing a clipped RTL
  with the MSP carrier).  Neither gain tool measures decoding.  Armen wants to know which of the two is more accurate
  and whether combining them is better.
- **What:** tuner editor, Signal Level section, button "Compare (test)..." beside Peak.  One sweep of every gain
  setting, 1.5 s settle + 8 s measured.  The first two noise floor estimates of each setting make the Gain Check's
  `StepResult` and the optimizer's `StepMeasurement` as each makes them alone; the whole 8 s gives samples at full
  scale, peak and valid messages a second for each standard channel on the tuner (sync loss, dropped sample, stuff
  bit and empty timeslot messages not counted).  Channel rotation and the centre frequency are held, as Optimize
  Gain does.
- **Four picks, each scored (overload, decoding as a share of the channel's best rate, settings below the noise
  floor setting):** Gain Check (`GainSweep.recommend`, unchanged); Optimizer rule (`GainOptimizer.choose` through
  `gain.GainOptimizerRule`, his file untouched - it sees every setting and does not re-measure a noisy choice);
  Decoding (highest setting without overload where every counted channel is at 97% or more of its best rate; a
  channel is counted at 5 messages a second or more at its best setting); Combined (optimizer's choice, raised to
  the noise floor setting, capped by overload, decoding and the 30-minute history; says "NO SETTING SATISFIES BOTH"
  when the floor is above the cap).
- **Nothing is applied by the sweep.**  "Apply Selected Setting" applies the selected row and logs who picked it.
- **Log:** lines start `Gain comparison [<tuner>]:` - started, the table with one line a setting, the four picks
  with scores, applied / put back.
- **Files:** new `source/tuner/ui/GainComparison.java`, `GainComparisonWindow.java`,
  `source/tuner/gain/GainOptimizerRule.java`, test `GainComparisonTest` (18); touched `GainCheckSection` (button),
  `GainSweep.chooseReference` (package-private), `ProcessingChain.addMessageListener/removeMessageListener`.
  To remove: delete the three new files and the test, revert the three touched files.
- **Not tested:** on Windows, with a real tuner, or with real decoders.  Tested on a simulated tuner only.
- **Scoring afterwards (point 3, weak channels):** from the log at the setting he ran - calls and signal on the weak
  channels; the sweep cannot see them.
- **Same day:** #2883 merged upstream (`b0caa32d`); #2884 rebased as `logs\pr-typeii-noise-reduction-v3.patch` (tree
  `ac6c1dc8...`, adds `config.setNoiseReduction(...)` to `getTrafficDecodeConfiguration()`), not yet applied;
  Dennis answered "Sounds good!" to the #2861 rework plan; upstream #2996 (web alias search) not taken yet.

## 2026-12-15 10:05 - `1.1.0-ap-3` applied, built and pushed (`6dbe6050`): upstream to `4fbc0c6`, Hover Listen on the Signal Analyzer

- **State 12-15 10:01:** applied on the dev PC (tree `6f48df3a1db5d35da972196745d58ce9b3dfade0`), `gradlew test` passed,
  zip built in `sdrtrunk-ap-versions\v1.1.0-ap-3`, pushed `39e6279c..6dbe6050` on `ap-1.0`.  Not yet installed on any
  machine: the fleet is on ap-2.  First install on one PC and check Hover Listen, Analyze, start at sign-in, the
  backup copy and the Type II reception line.
- **Open:** Armen's rule for the cleaner copy of a duplicate call (keep the copy with fewer voice errors for
  recordings and uploads only / prefer the site with the better control channel, live audio included / leave as is).
- On `44f02667` (1.1.0-ap-2).  Armen, 12-15: "you can delete sample packing. Listen off retention can remain at 1
  hour. Let's build everything else".
- Upstream `942706b1` (#2969) to `4fbc0c69` (#2991), cherry-picked with `-x`, original subjects.  Only #2991
  conflicted: `TunerSpectralDisplay` carries both the Hover Listen and the Signal Analysis layers;
  `module/analyze/CTCSSCandidate` and the DCS candidate in `CandidateFactory` use the fork's
  `module.decode.nbfm.CTCSSDetector` and `module.decode.dcs` (the fork has no `module.decode.squelch`); upstream's
  `DCSDecoderTest` and its `DCSDecoder` change are not taken.
- Hover Listen: `HoverListenAnalysis` (reads an `AnalysisSnapshot`: identified at 0.8, playable protocols,
  6.25 kHz offset limit, card line); `HoverListenLayer` starts `LiveSignalAnalysis` (20 s) once per hover - at once
  when unlisted, after 1.5 s when the listed decoder has not confirmed - and replaces the channel through
  `HoverListenPlan.forAnalyzed`.  Removed `SignalTypeDetector`, `SignalTypeProbe`, `P25ModulationProbe`.
  `SignalIdentifierProbe` stays (it names the listing).
- Fixes: `ConversionUtils.convertToSigned16BitSamples(ComplexSamples)` limits; `StreamingView.updateStreamChoices`
  retries on a start-up `ConcurrentModificationException`; `MotorolaTypeIISymbolProcessor` reception line, enabled
  by `DecoderFactory` for control channels only (the analyzer's decoder does not log).
- New: `util.StartAtSignIn` (HKCU Run entry, value `SDRTrunk`, through `reg.exe`) with a switch on the General
  settings page; `BackupManager.copyBackup` and `DatabaseSettings.getBackupCopyDirectory()` with a row on the
  Database settings page.
- Not built: cleaner copy of a duplicate call (needs a rule; `DuplicateCallDetector` flags the later copy within
  25 ms of its start, live).
- Workspace: fork branch `ap3-work`; ap-2 classes for comparison in `/home/claude/w/verify/build`.
- Next: the same Hover Listen rework rebased onto upstream master as the new #2861.

## 2026-12-12 16:15 - `1.1.0-ap-2` delivered as `logs\ap-1.1.0-ap-2.patch`: the fork on upstream master `23af7ae`, database included

- On `7ca7b6fa` (1.1.0-ap-1).  Armen, 12-12: "take the rest of the upstream. fix hover listen and the radio reference
  fix", and for #2821: "Everything, including the database".  Sample packing is on hold until North Hampton is
  tested on site.
- Upstream commits `384184df` (#2821) to `23af7aef` as "Upstream: <subject>".  Three are not commits here because
  nothing was left of them: the two README commits (the fork has its own README) and #2880 (the fork's own, already
  in).  #2881 adds one test.
- #2821, 13 conflicted files.  `PlaylistManager` is upstream's database-backed one plus the RSP recovery hook; the
  fork's file handling moved to `PlaylistCodec` (read: playlist + companion, conversions; write: two files).
  `PlaylistStore` takes the backup of an older version's playlist only when the playlist itself can't be read.
  `AudioPlaybackManager` rebuilt from upstream's with the fork's muted-segment hand-back and audio routing.
  `AudioStreamingManager` keeps real-time Zello forwarding and the call log, with upstream's activity rows.
  Broadcastify, OpenMHz and Rdio Scanner broadcasters are upstream's.  `AliasList` keeps the fork's fully-qualified
  fallbacks.
- Fitted afterwards: Code 3 Stream and Zello use `AudioRecording.setStatus(broadcaster, status, detail)` (a final
  status releases the recording; `removePendingReplay()` is gone); `CallRecorder.Recording.complete()` deletes the
  partial file of a silent segment; `PlaylistJson` (API) ignores the fork's catch-all accessors so unknown fields
  are refused; `RecordSettings.DEFAULT_RECORD_ALL_CALLS` false.
- #2938: the optimizer row and the fork's Gain Check section are both in the Airspy, HydraSDR, RTL and RSP editors;
  `TunerNoiseFloorEstimator.Estimate` carries both the peak and the timestamp.
- #2911: `P25P1DecoderState.updateChannelUserIdentifiers` applies the talkgroup override, then
  `removeReplacedCallTarget`, then the update.
- Radio Reference: `AgencyEditor` uses a vertical `SplitPane`; `AgencyFrequencyEditor` wraps the right column in a
  `ScrollPane`.  Checked with a screenshot at 420 and 700 pixels of height.
- Tests fitted: playlist file comparisons leave out `apSaveId`; `TalkgroupHoldTest` uses `suppressLocalPlayback()`
  (the fork's do-not-monitor comes from the aliases).  New: `ForkPlaylistDatabaseTest`.
- Upstream on 12-12: #2880 and #2881 merged; #2883 and #2884 rebased on `23af7aef` and pushed (`48a2596d`,
  `6333addd`), "Rebased onto master." posted on both.  Hover Listen (#2861) re-fitted as
  `logs\pr-hover-listen-v2.patch`, not yet confirmed applied.  Whichever of #2883/#2884 merges second needs
  `config.setNoiseReduction(...)` in `getTrafficDecodeConfiguration()`.
- Workspace: fork branch `ap2-work`; classpath for harnesses `/tmp/cp_ap2.txt`.

## 2026-12-10 08:10 - `1.1.0-ap-1` delivered as `logs\ap-1.1.0-ap-1.patch`: the fork on upstream release 1.1.0

- On `e29f6723` (ap-40, tree `aaef2e5a`).  25 commits: the 22 upstream commits from `e3d4428` to tag `v1.1.0`
  (`45401e9`) as "Upstream: <subject>", two test commits and the version commit.  #2821 is after the tag and is not
  taken.
- Five conflicts: `P25P1AudioModule` (#2866; the fork's unknown-algorithm rule now applies to every LDU2),
  `DecodeConfigMotorolaTypeII` (#2892, comment only), `AudioSegment` (#2905), `MultiFrequencyTunerChannelSource`
  (#2914; the serialized listener's lock is taken before the source lock), and the RTL-SDR controller and editor
  (#2924; upstream's fix taken, the fork's own removed).
- `EDACSChannelFilterTest` fitted: the fork's NBFM configuration offers no channel filter, so an analog EDACS traffic
  channel offers none.
- Channel filter question (Armen, 12-10): the EDACS decoder file was identical to upstream's before #2892; the filter
  design does not change, and on Polyphase the decoder applies it as before.  Decode counts on the MBTA and State
  Police recordings are identical to ap-40.
- North Hampton (12-08): HydraSDR recording has about 90 stream discontinuities a second with no drops reported by the
  driver, so the loss is below the driver (USB or hardware).  A remote test list for Gemini was given; no result yet.
- Radio Reference agency list is squeezed since ap-39 (#2849 layout); Armen will wait on a fix.
- Upstream PRs on 12-10: #2883 and #2884 conflict in `DecodeConfigMotorolaTypeII.java` after #2892; #2771 conflicts
  in five files; #2861, #2880, #2881 merge; no comments on any.
- Workspace: fork branch `ap-1.1.0-work`; ap-40 worktree at `/home/claude/w/ap40` for comparisons.

## 2026-12-07 19:25 - `1.0.0-ap-40` delivered as `logs\ap-1.0.0-ap-40.patch`: upstream `e3d4428`, AM noise reduction log line

- On `e23d98ce` (ap-39, tree `1e774f21`).  10 commits: seven upstream commits as "Upstream: <subject>" (#2840,
  #2851, #2864, #2868, #2869, #2872, #2879), a test fitted to the fork's `ChannelMetadataView` constructor, the AM
  log line in `DecoderFactory.processAM()`, and the version commit.
- Two conflicts: an import block in `FMDemodulatorModule` (the fork's equalizer and noise reducer imports kept) and
  a comment in `ChannelMetadataView` (upstream's taken; the code was already the same).
- ap-39 ran on Somerville on 12-06 with Noise Reduction Strong on the two Logan Tower channels: no exceptions, Armen
  found the audio much easier to understand.  Summit 800 and Cambridge are still on ap-38.
- Somerville airband (12-06): tuner gain was 0.9 / 2.7 dB; at 20.7 to 28.0 dB Tower East has half its transmissions
  30 dB or more above the noise.  RTL `20261206` is weak whichever channel it carries (same antenna through a
  splitter); Armen will swap the cables to see whether it is the dongle or its feed.
- Summit 800 (12-06, 11:08 to 21:41): Boston control decodes 87.2% of its words (Metro Boston 98.2%).  Boston and
  Metro Boston share 15 talkgroups, 63 call segments at the same moment; no call kept twice.  Boston stays on
  Cambridge, so those shared talkgroups should stream from one machine only.
- Upstream on 12-07: no answer on #2771 (last comment is Armen's; conflicts in `ChannelMetadataView.java` and
  `AliasItemEditor.java`), no comments on #2861, #2880, #2881, #2883, #2884 (all merge on `e3d4428`) or issue #2886.
  Issue #2768 has a "BUMP!" from another user.
- Open: prefer the cleaner copy of a duplicate call (code not read yet); start-at-sign-in switch (can wait);
  Zello sign-in change of 2027-01-31.
- Workspace: fork branch `ap-40-work`; upstream clone at `e3d4428` (`up-master-1207`).

## 2026-12-06 12:50 - `1.0.0-ap-39` delivered as `logs\ap-1.0.0-ap-39.patch`: AM noise reduction, upstream `cdeff95`

- On `029fdbe2` (ap-38, tree `58773d00`).  9 commits: five upstream commits as "Upstream: <subject>" (#2833, #2898,
  #2900, #2848, #2849), "Tests: fit two overlap-save channelizer tests to the fork", a cleanup commit, "AM: noise
  reduction for the hiss of weak transmissions", and the version commit.
- AM noise reduction: `dsp/am/AmNoiseFloor` (noise of the idle channel), `dsp/am/AmNoiseReducer` (the Type II
  reducer's gain rule with a worked-out noise level), hooks in `SquelchingAMDemodulator`, `AmAudioNormalizer`,
  `AMDecoder`; setting `noise_reduction` on `DecodeConfigAM`; combo box in `AMConfigurationEditor`.
- **Not run on a machine.**  To try: Somerville, the two Logan Tower channels, Noise Reduction = Strong.
- ap-38 on Summit 800 and Cambridge (12-06 morning): logs clean.  The "data sound" heard on Summit 800 was
  interference on Central MA 859.3625 MHz as received there, over a normal analog call; the same call on Metro Boston
  856.9625 was clean.  Not a decoder fault.  Digital SmartZone calls (854.7375, 857.2375) were followed and decode.
- Type II control channel on a weak signal (Summit 800, Boston 854.3625, 12-02, 34 min): ap-37 25.9% of the words,
  ap-38 75.9%.  Strong signal (Metro Boston): 99.5% and 99.8%.
- Somerville East 132.225 (12-06 10:52): the channel noise rises about 26 dB over 50 s and drops back in one step,
  opening the squelch twice for 18 s.  Cause not looked into.
- Machines stay on the Polyphase channelizer.
- Waiting on Dennis: #2771, #2861, #2880, #2881 (re-fitted on master as `a944651f`), #2883, #2884, issue #2886.
- Zello: sign-in changes on 2027-01-31; nothing to change until Zello says what a Work account must send.
- Workspace: fork branch `am-nr-work` (on `ap-39-work`); AM harnesses in `/home/claude/h/am` and `/home/claude/h/amj`.

## 2026-12-06 00:30 - `1.0.0-ap-38` delivered as `logs\ap-1.0.0-ap-38.patch`: Type II and EDACS on upstream's decoders

- On `2061981c` (ap-37 plus the 12-04 docs commit, tree `dc8b41dd`).  19 commits:
  - 11 upstream commits, each as "Upstream: <subject>" with its author: #2862, #2650, #2854, #2648, #2876, #2878,
    #2638, #2640, #2789, #2831, #2832 (master `b6ecee0`).  The fork's EDACS decoder files went in the #2648 commit.
  - "Tests: fit two upstream tests to the fork".
  - The four upstream PR commits as posted (#2880, #2881, #2883, #2884), re-fitted on each other.
  - "Motorola Type II and EDACS: the fork's settings on the upstream decoders; the fork's own Type II decoder is
    removed": `TrunkedVoiceDecodeConfiguration` (call limit, ignore unaliased, equalizer; base class of both decode
    configurations), `TrunkedVoiceSettingsEditor`, `CallLimit`, `GraphicEqualizerAudioFilter`, playlist conversion in
    `PlaylistCompatibility.convertLegacyTypeII()` and the legacy setters of the two configurations.
  - "Type II and EDACS analog voice: a plain 12.5 kHz NBFM channel for the traffic channel".
  - The version commit.
- **Not run on a machine.**  No screen was opened and no live channel was run.  Install on ONE machine first, and keep
  the `.before-ap-38` playlist copies: ap-37 and earlier cannot read a playlist saved by ap-38.
- EDACS ProVoice needs JMBE 3.0.0 or later.  The fleet is on 3.0.0 / 3.1.0 per the 12-02 notes; check the machine.
- What to look at on the first machine: the Type II and EDACS channels open in the editor with their settings; calls
  are followed and end; audio level on Zello is what it was; "Ignore Unaliased Talkgroups" still holds; the log line
  "Playlist: converted N Motorola Type II channel(s) and alias identifier(s)" appears once per start until the
  playlist is saved.
- Found while moving, for the open upstream PRs: (1) #2883 + #2884 together lose the noise reduction setting on the
  voice channel (the traffic configuration is built per call and does not copy it); (2) #2881 does not copy the site
  number when a channel is copied (`DecoderFactory.copy`).  Both are fixed in the fork.  Not yet raised upstream.
- Waiting on Dennis: #2771 (hold-in / hold-out answer; then "Listen On" / "Listen Off" and a re-fit on master),
  #2861, #2880, #2881, #2883, #2884, issue #2886.  Others' #2892 (TETRA/EDACS skip the channel filter) is open.
- Workspace: fork branch `ap-38-work`; harnesses for this build in `/home/claude/h/ap38`, for ap-37 in
  `/home/claude/h/ap37` (classes from the worktree `/home/claude/w/ap37`).

## 2026-12-04 01:00 - End of 12-03: four Type II PRs open upstream, EDACS compared and #2706 closed, ap-38 planned

- `ap-1.0` = `b0b6cb11` (ap-37), applied, built and pushed 12-03.  **ap-37 is not installed on any machine.**  This
  entry is a docs-only commit on top.
- **Upstream PRs opened 12-03, all on upstream `220a5d3`, waiting on Dennis:**
  - #2880 low-speed data filter (branch `pr-typeii-lsd-filter`, tree `179a1946`)
  - #2881 site number, with "Import Site ID" on RadioReference import (`pr-typeii-site`, tree `e02aba25`)
  - #2883 P25 digital voice on digital grants (`pr-typeii-p25-voice`, tree `9219fca1`)
  - #2884 background noise reduction, Off / Gentle / Strong (`pr-typeii-noise-reduction`, tree `7853b2b7`)
  - #2707 (the original Type II PR) closed 12-03 with a comment listing the four.  #2883 and #2884 change the same
    three files; whichever merges second needs a re-fit.
  - Each has its patch and description in `C:\Users\Admin\projects\logs` and a worktree beside the repo
    (`sdrtrunk-pr-site`, `sdrtrunk-pr-p25-voice`, `sdrtrunk-pr-noise-reduction`).
- **EDACS, fork against upstream `220a5d3`** (control channel frames with both words decoded, full recordings of
  12-03): Summit 800 morning 86.2 / 87.2%, Summit 800 night 71.1 / 75.8%, Summit 800 with the gain turned down
  15.0 / 70.4%, Paxton 59.2 / 96.6%, Cambridge 99.4 / 99.4%, Audubon equal at 99.0 to 99.6%.  ProVoice voice frames
  on 24 Summit 800 calls: 7,033 / 6,972.  Upstream is equal or better on the control channel everywhere.
  - Why the fork loses: it has no channel filter (Paxton has other signals 12.5 kHz either side) and it slices hard
    bits; upstream filters to about 5.5 kHz, uses soft symbols and corrects up to two bit errors per word.
  - The fork passes a frame on when its first word decodes; upstream needs both.  The fork's earlier figures (89.3%,
    67.0%, 78.3%) counted first-word frames and are not comparable.
  - **#2706 (the fork's EDACS PR) closed 12-03** as covered by the merged decoder.  Two corrections were posted on it
    after Claude misreported one figure and then compared the two decoders by different rules.  The thread now
    states that the merged decoder is equal or better at every site.
  - Tried on upstream's decoder and dropped: a wider channel filter (helps Summit 800 morning 87 -> 95%, but loses
    8 points on the low-gain recording and fails on added noise); a limit on the demodulated samples (1 to 5 points
    on poor signals only, not worth a PR).
  - Issue #2886 asks Dennis how the shared FM demodulator handles large phase steps (it uses atan, not atan2).
- **Decided for ap-38:** move the fork onto upstream's Type II decoder AND upstream's EDACS decoder, keeping the
  fork's additions.  Check upstream for overnight changes first.  Existing Type II channels must keep de-emphasis
  off.  Not scoped yet.
- **Recordings on the dev PC** (`C:\Users\Admin\projects\logs`): `edacs` (Summit 800 and Cambridge, 12-03 morning),
  `audubon-2`, `paxton`, `summit800` (night), `summit8000` (gain turned down), `pr3-digital-voice`,
  `pr4-noise-reduction`.

## 2026-12-03 10:50 - `1.0.0-ap-37` delivered as `logs\ap-1.0.0-ap-37.patch` (applied and pushed 12-03 as `b0b6cb11`)

- On `9e1c7039` (ap-36 plus the docs commit).  Three commits: upstream #2858 fitted by hand, the noise reduction
  strength, the version commit.  1122 tests in the workspace.
- Noise reduction: `NoiseReduction` enum (Off / Gentle 9 dB / Strong 18 dB), playlist attribute `noise_reduction`;
  ap-36's `background_noise_reduction="true"` is read as Strong and no longer written.
- Not yet run on a machine.  Summit 800's Metro Boston channel should open as Strong after the update.

## 2026-12-03 10:30 - ap-36 running on Summit 800; waiting on Dennis; ap-37 list started

- `ap-1.0` = `ce6345d5` (ap-36), applied, built and pushed 12-02 22:39.  This entry is a docs-only commit on top.
- **Summit 800** runs ap-36 with Background Noise Reduction on for Metro Boston.  Live recordings match the replay
  (speech-to-pause range 38.3 dB live against 38.4 replayed, 31.8 with it off).  Daytime pauses about 6 dB quieter,
  evening about 12 dB.  One call (BAPERN C, talkgroup 40624, 12-02 21:30:35) comes out slightly pixelated: its own
  background is unsteady.  A gentler limit was the least bad on it; no automatic rule found yet.
- **Monson** ran ap-35 with JMBE 3.1.0 for about 10 h 50 min overnight, 256.5 to 263.4 MB after a full collection.
  The leak is closed; it needed JMBE 2.1.1.
- **Upstream is at `220a5d3`**: #2878 (Dennis rebuilt the Type II control channel receiver), #2648 and #2876 (EDACS
  Extended Addressing with ProVoice merged and improved), #2858.  None taken yet.
- **Type II control channel, fork against upstream `220a5d3`** (% of words): Metro Boston 99.8 / 99.8 and 99.5 / 99.8,
  Central MA 92.0 / 92.6, Saugus 70.1 / 81.7, Boston 25.9 / 75.9, Boston site 1 on the "Upper Cape" channel
  21.8 / 73.3.  Upstream now corrects several bit errors per word (soft-decision Viterbi, capped at 6 or 10 bits);
  switching that off alone takes Boston from 75.9 to 34.3.  The fork corrects one isolated error.
- **Decided:** move the fork onto upstream's Type II decoder, keeping the fork's additions.  Existing channels must
  keep de-emphasis off.  Not scoped yet.
- **Reply sent to Dennis on #2707** (12-03): four things the fork has that the merged decoder lacks - P25 digital voice
  on digital grants, the site number, the low-speed data filter, background noise reduction - offered as small
  follow-up PRs.  Close #2707 once he answers.
- **Follow-up PR 1 (low-speed data filter) is built and held**: `logs\pr-typeii-lsd-filter.patch` on upstream
  `220a5d3`, tree `179a1946`, with `logs\pr-typeii-lsd-filter-body.md`.  PR 2 (site number) and PR 3 (P25 digital
  voice) not started.  PR 4 (noise reduction) after ap-37.
- **ap-37 so far:** noise reduction strength Off / Gentle / Strong per Type II channel; upstream #2858.
- **Still open:** Dennis's EDACS question on #2706 needs the fork's EDACS decoder compared with the merged one.

## 2026-12-02 22:30 - `1.0.0-ap-36` delivered as `logs\ap-1.0.0-ap-36.patch` (not yet applied when written)

- On ap-35 (`0b86e13b`, tree `39d05e41`).  Four commits: upstream #2852, upstream #2853, the noise reduction and
  memory switch, and the version commit.
- **Background noise reduction** (Type II analog voice, switch in the channel editor, off by default):
  `BackgroundNoiseProfile` (one per system/site/channel name, shared by the site's voice channels) and
  `BackgroundNoiseReducer` (in `FMDemodulatorModule` after the low-speed data filter, before the equalizer).
  Figures in CHANGELOG.  Not yet run on a machine: turn it on for Metro Boston on Summit 800 first and listen.
- **Memory report** is now Settings > Diagnostics (Logging) > Memory, off by default.
- **What led here (2026-12-02):** the background "whirl" on MSP analog Type II calls is at 350 to 500 Hz and is in
  the transmitted signal: a Motorola MX800 on the same system has it too, with the same tones (272, 328, 360, 480,
  720 Hz).  It does not repeat and cannot be predicted from the data, so it cannot be cancelled; a filter that
  removes it (stop 400 / pass 500 Hz) makes the voice tinny.  Armen's choices by ear: the current filter for voice,
  +4 dB of treble above 1.5 kHz (set in the equalizer: 1100 +0.5, 1250 +1, 1400 +1.5, 1600 +2.5, 1800 +3, 2050
  +3.5, 2350 to 3000 +4), and the noise reduction at its strong setting.
- **Still open:** reply to Dennis on #2707 (drafted, not posted); TETRA, #2650 and #2854 not taken.

## 2026-12-02 09:30 - `1.0.0-ap-35` delivered as `logs\ap-1.0.0-ap-35.patch` (not yet applied when written)

- On ap-34 (`639e5736`, tree `d3fc5d24`).  Fixes the diagnostic, nothing else.
- **Monson ap-34 run 12-02:** started 08:43, restarted 08:45:02, `Memory diagnostic unavailable` at 08:50:41
  (`javax.management.ReflectionException`), stopped 09:12:27.  No report was logged.  27 minutes is too short to read
  the leak from the heap figure: lowest use per 5 minutes went 12% to 16% of 2 GB, against 14% to about 24% over the
  same span on 11-29.
- **Cause, reproduced in the workspace:** `jlink` with the release module list gives a runtime whose
  `com.sun.management:type=DiagnosticCommand` MBean has 1 operation (`jfrConfigure`); adding `jdk.jfr` gives 54
  including `gcClassHistogram`.  Tried and no help: `jdk.management.agent`, `jdk.jcmd`, `jdk.attach`, `java.naming`,
  `java.rmi`, `java.sql`, `java.security.jgss`.  Plain `gradlew runtime` builds a different image (default modules);
  the release list is only applied by the `runtimeZip*` tasks, so test with `jlink` directly.
- **Upstream 12-02:** master `44e5992d` = TETRA + #2650 Motorola Type II decoder (farewell-ladmin, analog voice only,
  package `module/decode/moto`, `MOTOROLA_TYPE_II`, `decodeConfigMotorolaTypeII`) + #2852 + #2853 + #2854.  None
  taken.  Onto `ap-1.0`: #2650 conflicts in 8 files, #2854 in 1 (`HDUMessage.java`), #2852/#2853 clean.  Dennis
  commented on #2707 asking Armen to evaluate #2650 against his decoder and send a follow-up PR with what his adds.
- **Type II comparison (source only, nothing run):** the fork adds P25 digital voice on digital grants, a site
  number per channel, the low-speed data filter and a call time limit; upstream has about 50 message types, more
  band plans (900 MHz, international, other-band), Radio Reference import, selectable de-emphasis, 13 test classes.
  Demodulators differ (fork: Gardner timing recovery; upstream: five fixed phases).  Armen wants testing before any
  reply: ap-33 on Summit 800 and Cambridge with baseband recording of the Type II control and traffic channels,
  distant SmartZone sites added for weak-signal recordings, then an upstream build replayed over the same files.
  No digital grants in the Cambridge 12-01 or Summit 800 11-26 logs.

## 2026-12-01 22:00 - `1.0.0-ap-34` delivered as `logs\ap-1.0.0-ap-34.patch` (not yet applied when written)

- On ap-33 plus the docs commit (`566e34f3`, tree `0e884918`).  Diagnostic build for Monson only.
- **Monson memory leak (ap-27, 11-29).**  Measured from the heap figure on every log line: lowest use per 20 minutes
  rose from 14% of 2 GB at 14:11 to 96% of 4 GB at 20:40, about 570 MB an hour and steady while the hourly call count
  doubled and halved.  22 `OutOfMemoryError` from 20:55:22, last log line 20:57:02, nothing until the restart on 12-01
  17:35.  Rolled back to ap-14 at 17:40 on 12-01 (channels started by hand at 18:21); flat since.  Sample drops, queue
  overflows and "unable to allocate new tuner channel" all began after 90% and are effects.
- **Clean elsewhere:** Cambridge ap-26 11-29 11:59 to 12-01 21:23 at 11-12% of 1 GB; Audubon ap-33 11-30 07:15 to
  12-01 21:21 at 12-19% of 1 GB (few calls); Denmark ap-26 16-19% of 2 GB over 2 h 40 min.
- **Ruled out:** the ap-27 patch (equalizer bands and fixed filters only); Code 3 Stream backlog (queue depth never
  above 2, 943 of 943 uploads accepted).  Not ruled out: JMBE 2.1.1 under the JMBE 3 interface, LTR, FM beside
  Type II, Virtual Audio Cable output, anything else between ap-15 and ap-26 that only Monson's playlist exercises.
- **ap-34:** `monitor/MemoryHistogramLogger` (the JVM's `gcClassHistogram` diagnostic command through the platform
  MBean server, first report at 5 minutes, then every 30), started and stopped in `SDRTrunk`.  The runtime image
  already contains `jdk.management` (ResourceMonitor uses `com.sun.management`), which provides the command.
- **Next:** run ap-34 on Monson for about two hours with the playlist folder backed up, send the log, read the
  "GREW THE MOST" section of the last report, then put Monson back on ap-14.
- Upstream 12-01: master still `5a98ab4c` (TETRA, #2862), not taken.  PRs #2861 and #2771 no response.  New open
  PRs from Matthew Kaufman: #2864, #2866, #2868, #2869.  #2706 and #2707 conflict with master.
- Workspace this session: `/home/claude/w/sdrtrunk`, JDK from
  `https://download.bell-sw.com/java/27.0.1+11/bellsoft-jdk27.0.1+11-linux-amd64-full.tar.gz` at `/home/claude/jdk27`,
  `/home/claude/gw.sh`.  Scripts and harnesses from the session before are in `logs\workspace-handoff`.

## 2026-11-30 07:10 - end of session: ap-33 on Audubon, Hover Listen upstream as PR #2861

- **Fork:** `ap-1.0` = `c4919b33` (ap-33, tree `48c9de78`, 1077 tests), applied, built and pushed.  Audubon runs
  ap-33.  Daly, Denmark, Somerville, Summit 800 and Cambridge are still on ap-26.
- **Upstream:** Hover Listen posted as **PR #2861** (DSheirer/sdrtrunk) from `origin/hover-listen`, one commit on
  upstream `750e5536`, tree `95006330`, 843 tests.  It differs from the fork only in `SignalIdentifierProbe`, which
  uses upstream's CTCSS detector and DCS decoder on the NBFM decoder's demodulated audio.  The PR build ran on
  Audubon 11-30 01:15-01:20 (tones, LSM, FM listings carrying P25, NAC matching all good).  PR #2771 (Mute) still
  awaits review.
- **Decided:** Hover Listen stays off by default.
- **Open, Hover Listen:** Watertown FD and EssexHOC 2 switched to LSM and then decoded nothing (the transmission
  may have ended).  If it recurs: alternate back to C4FM when LSM decodes nothing while P25 is still recognised;
  fork first, then a follow-up commit on the PR.  Not seen on a machine: Medford Police itself (LSM), any DCS
  channel, DMR direct mode, an off-centre hover snapping to its listing.  Offered and not asked for: log every
  "can't listen" with its reason.
- **Open, before ap-33 goes to the rest of the fleet:** nobody has listened to the ap-27 equalizer (20 bands
  280-3000 Hz, cut outside) yet.  Try it on one machine that uses the graphic EQ, with the playlist backed up
  first; going back to ap-26 with a playlist saved by ap-27 or later is untested.
- **Open, other:** Bridgton Fire interference (needs a long baseband recording with a real call, plus the Denmark
  log); tone-coverage rule for the Naples Fire TDMA false cut (undecided); MASCO 464.6000 protocol; CCSO South to
  C4FM on Denmark; Denmark RF One back to Linearity 9; Paxton stalled tuner; upstream PRs #2852, #2853, #2854,
  #2789, #2858 to take once merged.
- Upstream `runtimeZipWindows` fails on the dev PC (jlink build mismatch); on an upstream branch use
  `.\gradlew runtimeZipCurrent`, zip in `build\image\`.  `gh` is installed and logged in on the dev PC.

## 2026-11-30 00:15 - `1.0.0-ap-33` delivered as `logs\ap-1.0.0-ap-33.patch` (not yet applied when written)

- On ap-32 (`3fa256be`, tree `64cca145`, applied, built, pushed and running on Audubon 11-29 22:32).  1077 tests.
- Audubon log 11-29 (in the session uploads, not on the PC): ap-32 confirmed for Medford PD/DMR, Lowell LSM, Reading
  PD NAC, FM tones, NEMLEC 3 to BAPERN NW TAC, DMR color code and NXDN RAN.  See CHANGELOG for the list.
- ap-33: listing lookup distance 3 kHz to 6.25 kHz with `HoverListenPlan.nearestFrequency()`; `SignalIdentifierProbe`
  holds a tone no listing has for `UNLISTED_TONE_SECONDS` (1.25).
- Still unseen on a machine: Medford Police itself (P25 LSM) transmitting, any DCS channel.
- Armen thought Audubon had more log files than it does; not followed up at his request.  sdrtrunk keeps 10 days
  (`ApplicationLog.APPLICATION_LOG_MAX_HISTORY`, upstream), older days are `yyyyMMdd_sdrtrunk_app.log`.

## 2026-11-29 22:35 - `1.0.0-ap-32` delivered as `logs\ap-1.0.0-ap-32.patch` (not yet applied when written)

- On ap-31 (`adf39e27`, tree `a3e0bfe3`, applied, built, pushed and running on Audubon 11-29 22:15).  1074 tests.
- Armen: Medford Police not playing on ap-31.  Audubon "Hover listen:" log lines: `playing [Medford PD] P25 Phase 1
  · 470.58750 MHz` three times with no LSM line and no NAC line, and between them `playing [470.58375 MHz] NBFM`
  then `recognised DMR` 0.55 s later.  So a DMR user was on Medford's frequency and the P25-listed channel had no
  signal type check.  The same log shows the ap-30 LSM fallback working on Lowell PD at 21:51.
- Fix: `SignalTypeProbe` takes the signal types the channel expects and is added to every hover channel;
  `HoverListenPlan.expectedSignalTypes()`.

## 2026-11-29 22:20 - `1.0.0-ap-31` delivered as `logs\ap-1.0.0-ap-31.patch` (not yet applied when written)

- On ap-30 (`7c939f8a`, built and pushed 11-29 21:39 with the 0.75 s C4FM-to-LSM wait, tree `b5bd8629` expected -
  Armen pasted only the build and push; he reported "everything appears to be working").  1072 tests.
- **Armen 11-29: "Can't it detect the NAC if two P25 departments are on the same frequency.  Same should happen for
  CTCSS and DCS" - "yes build 31".**  `dsp/detect/SignalIdentifierProbe` (NAC, color code and RAN from decoded
  messages, three alike in a row; FM tone from the baseband through the fork's `CTCSSDetector` and `DCSDetector`
  with every code as a target, 8 kHz audio by averaging, gated on a carrier: RMS phase step under 1.0 rad),
  `HoverListenPlan.listings` / `match()` / `watchesSignalType()`, `HoverListenLayer.identified()` and the card.
  Identifiers are `RadioReferenceTone` records so they compare directly with `RadioReferenceTone.parse(listing.tone())`.
- Hover channels are now always created with no tone or access code filter.
- Harness, not in the repo: `/tmp/det/IdRun.java` (FM, C4FM or LSM).

## 2026-11-29 21:20 - `1.0.0-ap-30` delivered as `logs\ap-1.0.0-ap-30.patch` (not yet applied when written)

- On ap-29 (`35565b4c`, tree `568998ea`, applied, built and pushed 11-29 20:29; Armen: "seems to be working on
  Audubon").  1068 tests.
- **P25 C4FM to LSM fallback for Hover Listen.**  `dsp/detect/P25ModulationProbe` (baseband to `SignalTypeDetector`,
  decoded messages through `IMessageListener`; reports once when P25 has been recognised for 0.75 s with no valid
  `P25P1Message` - 1.5 s at first, shortened at Armen's request before he applied it), `HoverListenPlan.watchesModulation()` and `forSimulcast()`, `HoverListenLayer.undecoded()`.
- Harnesses, not in the repo: `/tmp/p25h/P25Compare.java` (C4FM v LSM frame counts), `/tmp/det/ModRun.java` (probe
  with the C4FM decoder).  Medford Police baseband `logs\20261129_204712_470587500_...Medford-Police_3_baseband.wav`
  is the only true LSM recording.
- Marshfield 463.91875 (OneVoice, Audubon) is NXDN 4800: recognised by the ap-29 detector in 72% of checks, the
  first real recording of that type.  BearCom RDC Trunk 471.2250 had no usable signal.  Only DMR direct mode is
  still untried on a recording.
- Woburn Police 482.8125 at 215-233 s carries a P25-patterned signal (about 61 matches a second) that neither
  decoder turns into messages - not identified.

## 2026-11-29 20:10 - `1.0.0-ap-29` delivered as `logs\ap-1.0.0-ap-29.patch` (not yet applied when written)

- On ap-28 (`a9b6275f`, tree `cb98cbba`), whose Hover Listen stage 1 Armen confirmed on Somerville 11-29 (plays on
  hover, stops on leaving, sweep starts nothing, nothing saved).  1064 tests.
- **Hover Listen stage 2.**  `dsp/detect/SignalTypeDetector` (low pass 5.5 kHz, FM demodulate, ten timings a
  symbol, normalised correlation with the P25, DMR base/mobile and NXDN sync patterns at 0.90 / 0.97, three matches
  whole frames apart - units 36, 144 and 192 symbols - most aligned wins), `SignalTypeProbe` (channel module added
  to the running FM chain with `ProcessingChain.addModule`), `HoverListenPlan.unlisted` and `forRecognised`,
  `HoverListenLayer.recognised` (stops the FM channel, starts the digital one).
- **Lessons from building it.**  Without its own low pass the detector matched P25 on idle FM noise hundreds of
  times (Newton) - the Python measurement had filtered first.  Two matches were not enough (stray co-channel DMR
  bursts on Newton).  P25 before DMR in a fixed order was wrong (repeating DMR bursts resemble P25 at a spacing that
  is a multiple of 36 symbols).
- Validation harness (not in the repo): `/tmp/det/DetRun.java` over the Audubon basebands in `logs` and
  `logs\audubon`.  T-band channels at Audubon carry co-channel DMR: Waltham Police (P25), Swampscott Police (NBFM),
  Newton Police (FM) and Salem State (DMR, with a brief P25) all show it.
- CCSO South (Denmark P25): C4FM decodes 22% more voice frames than LSM on his recording.
- Still open: Bridgton Fire carriers (waiting for a baseband with a real call plus the Denmark log), the Naples
  Fire TDMA false cut (tone-coverage rule proposed), MASCO 464.6000 (DMR bursts found, playlist says NXDN),
  Medford T3 939.2875 mostly idle.

## 2026-11-29 16:50 - `1.0.0-ap-28` delivered as `logs\ap-1.0.0-ap-28.patch` (not yet applied when written)

- On ap-27 (`e325391f`, tree `af8988a8`, applied, built and pushed 11-29 13:45; not yet reported on a machine).
  1056 tests.
- **Hover Listen, stage 1** (Armen 11-29: "start now").  `HoverListenLayer` (spectrum layer, polls the display
  cursor every 150 ms), `HoverListenTracker` (rest 600 ms, hold within 6 pixels or 6.25 kHz), `HoverListenPlan`
  (temporary `Channel` from the Radio Reference candidate, or NBFM for an unlisted frequency).  Started and stopped
  with `ChannelProcessingManager.start/stop` off the JavaFX thread; never added to the `ChannelModel`.  Setting
  `listen.hover`, default off.  NOT run against a tuner here: the first on-screen try is the real test.
- **Stage 2, not started**: detect the protocol of an unlisted signal.  Audubon samples are in `logs\audubon`
  (6 control channel basebands 420-718 MB, too big to stage whole - cut one-minute slices; Georgetown and Medford
  traffic basebands with MP3s).  Still need from Armen: which protocol each Audubon system is.
- **Gain Check, closed.**  The run that recommended 7 on Denmark RF One 35933AC7 was 11-24 10:47 and was the fault
  fixed in ap-22 (settings measured on different signals).  Re-run 11-29 14:52 on ap-26 at Linearity 9:
  "Recommended: 9 ... Transmissions started or stopped during the check, so only the settings measured on the same
  signals as yours were compared."  Gain Check on the Denmark RTLs is no longer on hold.  Armen raised that tuner to
  11 at 15:41 to test a distant channel.
- **Denmark log 11-29 (ap-23 to 12:02, ap-26 after): clean**, JMBE 3.0.0 loaded and P25 calls flowing.  Findings:
  - Bridgton Fire 154.2350 squelch is open all day: three steady unmodulated carriers at +1220, +15 and +760 Hz,
    about 7 dB above the channel noise in total (baseband `20261129_152104_154235000...`, no call in it).  Armen
    hears the noise under Bridgton Fire calls, and says Bridgton Police has it too (the 11-26 Police slice shows one
    weak carrier at +4045 Hz).  The machine is remote: no antenna test possible.  Proposed, not built: narrow notches
    ahead of the demodulator.  Waiting for basebands with calls on both channels (recorded at Linearity 11).
  - Naples Fire Primary 09:09:27: a 28.8 s call ended as DMR/TDMA interference with the target tone confirmed
    100% - a real call cut, like Brookline Fire on Somerville.  The logged "60% rule would KEEP" covers both.
    Proposed: turn that rule on after checking it against the Somerville DMR recordings.  Not decided.

## 2026-11-29 13:30 - `1.0.0-ap-27` delivered as `ap-1.0.0-ap-27.patch` (not yet applied when written)

- On ap-26 (`4ef0d122`, tree `407a8d3a`), which is running on Daly, Denmark, Somerville, Summit 800 and Cambridge.
  1047 tests.
- **Graphic equalizer** (`GraphicEqualizer`): 20 bands 280 Hz - 3 kHz (were 170 Hz - 3.5 kHz), Q 8 (was 6), plus an
  8th order Butterworth high pass (corner 257 Hz) and low pass (corner 3130 Hz) that run whenever the equalizer is
  enabled.  Requested by Armen 11-29 ("20 bands from 280 - 3000, cut off everything below 280 and above 3000").
- **Playlist form.**  New element `graphic_eq_band_gains_280_3000` with `gain_db` items.  The item name must differ
  from `band_gain` of `graphic_eq_band_gains_20`: Jackson keys the property on the item name and refused two getters
  with the same one.  `graphic_eq_band_gains_20` (ap-11 to ap-26 bands) and `graphic_eq_band_gains_200_3500` (10
  bands) are still written, converted back, and are read only when the newer element is missing, in any element
  order (`mGraphicEQBandGainsSource` 0-3 in `DecodeConfigP25`, `DecodeConfigEDACS`, `DecodeConfigSmartNet`).
- Not heard on a machine yet.  The response was measured with tones in `GraphicEqualizerTest`, and the editor was
  rendered off screen to check the labels.
- Also 11-29: Radio Reference hover candidates confirmed working on Somerville.  Armen's idea, agreed but NOT
  started: hover over a waterfall signal to listen (temporary channel, nothing saved or streamed, decoder from the
  Radio Reference candidate, then detection for unknown signals), showing what the decoder finds in the hover card.
  He offered baseband samples from Audubon (DMR, NXDN) for the detection stage.
- Open upstream PRs worth taking once merged: #2852, #2853, #2854 (P25/DMR error correction), #2789 (stream
  channel filtering), #2858 (RTL sample drop monitor).  Armen chose to wait.

## 2026-11-29 13:00 - `1.0.0-ap-26` delivered as `ap-1.0.0-ap-26.patch` (not yet applied when written)

- On ap-25 (`1cdf7f28`, tree `51cac945`): unmute resumes a call in progress; fix for the ap-24/25 fork mute and
  audio device routing; version and docs.  1042 tests.
- **The ap-24 regression and its lesson.**  ap-24 changed `AudioSegment.isDoNotMonitor()` to ask the aliases and
  stop reading `monitorPriorityProperty()`.  Upstream never sets that property to DO_NOT_MONITOR, so the PR is
  sound there, but the FORK did in three places (`AbstractAudioModule` x2 for the no-alias channel mute,
  `AudioSegmentRouter` for audio device routing) and no test covered them.  When a method stops reading a field,
  grep the fork for writers of that field.  `suppressLocalPlayback()` + `LocalPlaybackSuppressionTest` now cover it.
- **Resume design:** `AudioChannel` hands a muted in-progress segment to a queue (`pollMutedAudioSegment`) instead of
  disposing it; `AudioPlaybackManager.processMutedAudioSegments()` collects those and any that arrive muted, releases
  them when complete, and on unmute sets `AudioSegment.setPlaybackStartIndex(count - 1)` and re-queues.  The manager
  loop itself has no unit test (it needs an audio output); the channel side and the helpers do
  (`MutedAudioSegmentTest`).
- **PR #2771** branch gets a second commit with the same change (`pr-2771-unmute-resume.patch`, on `0de58034`,
  expected tree `38c4ffe5`).  Alias Mute was confirmed on screen on Somerville 11-29 (ap-25): mutes idle and mid-call.
- **Paxton 11-29:** not a freeze.  RSP1B stopped delivering samples at 01:20 (three Motorola Type II control channels
  lost at once, no error logged); at 03:24 all nine RTLs dropped off USB and re-enumerated, only two carried signal
  afterwards, conventional channels never restarted; no calls 03:24 to the 08:59 restart.  Two program gaps to
  reproduce before fixing: a tuner that stops delivering samples is not noticed; tuners and channels are not
  brought back after a USB re-plug.  Paxton's build is unknown (not in the logs).

## 2026-11-29 11:30 - `1.0.0-ap-25` delivered as `ap-1.0.0-ap-25.patch` (not yet applied when written)

- On ap-24 (`9bf77c6c`, tree `2f856272`): upstream #2741 (JMBE 3), #2829, #2727, #2763, #2855, #2857, #2625, #2764,
  #2787, #2838, #2842, #2844, #2845; version and docs.  1033 tests.  **The fork now has every upstream commit up to
  `750e5536` except #2765 and #2841.**
- **Untested here, in order of risk:** (1) digital audio with a real JMBE library - 2.1.1 is expected to load through
  upstream's fallback, never run; (2) the P25 Phase 1 editor layout (NAC filter row, then Talkgroup To Assign /
  Ignore Unaliased TGs); (3) pager and Morse decoders behind the fork's NBFM decoder; (4) the Radio Reference
  import paths.
- **NAC filter conversion:** `DecodeConfigP25.setLegacyNacFilterEnabled` / `setLegacyAllowedNACs` (write-only) call
  `legacyNacFilter()`, which `DecodeConfigP25Phase1` overrides to build the `AccessCodeFilter`.  `LegacyNacFilterTest`
  covers enabled, disabled, empty, element order, save-in-new-form and Phase 2.  One-way: an ap-25 playlist opened
  by an older build has no NAC filters.
- **Fork differences kept in the merged code:** Radio Reference tones go to `ChannelToneFilter` (upstream uses
  `SquelchDecoderConfig`, which the fork lacks; test looks codes up by frequency because the fork's `CTCSSCode`
  names differ); P25 audio modules keep the equaliser, `NonClippingGain` and health counters;
  `DMRTrafficChannelManager` keeps ignore-unaliased; `P25P2AudioModule` converted from CRLF to LF (35 other fork
  files are still CRLF and conflict whole-file when upstream touches them).
- `git cherry-pick --continue` with a no-op editor drops a subject line that starts with `#` (it is read as a
  comment) - two subjects were restored by the message filter.  Check subjects after any conflicted pick.
- **CTCSS detector comparison** (harness in the workspace `/tmp/ct`, not kept): audio-level, both detectors fed
  512-sample blocks at 8 kHz while the carrier is up, reset at carrier drop.  Result in the CHANGELOG.  It compares
  the detectors only, not the two NBFM decoders.

## 2026-11-29 09:00 - `1.0.0-ap-24` delivered as `ap-1.0.0-ap-24.patch` (not yet applied when written)

- On ap-23 (`66ea7af7`, tree `cce3b910`): the Now Playing sort fix; 13 upstream commits (#2762, #2811, #2812,
  #2814, #2817, #2819, #2820, #2822, #2824, #2825, #2826, #2827, #2837); the Mute rework; a test adaptation; version
  and docs.  906 tests.
- **PR #2771** was force-pushed 11-29 as one commit on upstream `d559b524` (`pr-nowplaying-mute` = `0de58034`, tree
  `5999b74a`): alias version only, as Dennis accepted 11-28.  He declined a mute on the channel itself ("aliases
  control muting") and suggested an automatically created alias; Armen replied 11-29 that he had considered and
  rejected that (each muted channel needs its own talkgroup value and an alias list, and the alias is left behind
  when a test channel is deleted) and that the fork keeps its own mute for unaliased channels.  The PR was pushed
  before any on-screen check - ap-24 carries the same code so it can be seen working.
- **Fork Mute layout now:** `AliasMuteAction` (identical to the PR), `AudioSegment.isDoNotMonitor()` checks the
  aliases' current setting, `AliasItemEditor` listens to the edited alias's priority property.  Removed:
  `AliasPriorityChangedEvent`, the fork's alias lookup rules (FROM alias, only-alias-in-list), the audio-module
  flag for alias mutes.  `ChannelAudioActions` is the no-alias channel mute only (settings store + audio modules).
- **Upstream is on JMBE 3 (#2741), the fork is not.**  #2824's test overrides a JMBE 3 method; the fork's copy uses a
  stub codec.  Check new upstream audio-module commits for this before calling them clean.
- **Not in ap-24:** #2829 pager/Morse (7 files of list conflicts), #2763 RR tones (1 file), #2727 access code
  filters - to replace the fork's NAC filter, needs conversion of `allowedNACs` / `nacFilterEnabled` to upstream's
  `nac_access_filter`.  #2765 skipped by decision.
- **Denmark HydraSDR 35933AC7: Linearity 9.**  Bridgton Police 154.95 measured from baseband 11-27: 9.0 dB above
  noise at 7, 15.6 at 9, 16.4 at 11 (clipping at 11).  At 9 Bridgton Fire's squelch sat open on noise ~10 min of an
  afternoon with no calls in that window - still to check from a log.  **Gain Check recommended 7 for this tuner
  on 11-24 and was wrong by 6.6 dB on a weak channel - not yet investigated; don't run it on the Denmark RTLs until
  it is.**  Slices: `logs\denmark_BridgtonPolice_gain9_slice.wav`, `..._gain11_slice.wav`.
- ap-23 full day 11-26: TDMA call ends Daly 0, Denmark 0, Somerville 3 (two real DMR on Massport Fire UHF 453.9000,
  one noise tail after a Winthrop Fire transmission).  False cuts closed.  Cambridge's log that day was a copy of
  Denmark's - Cambridge on ap-23 not yet seen.

## 2026-11-26 11:30 - `1.0.0-ap-23` delivered as `ap-1.0.0-ap-23.patch` (not yet applied when written)

- Eleven commits on ap-22 (`5e05e840` on the fork, tree `f12640b3`): upstream #2761, #2801, #2803, #2807, #2808,
  #2815, #2810, #2818, #2770 (`133f7c73..86de0ff2`, all of upstream master on 2026-11-26); the streaming status
  fix; version and docs.  842 tests.
- **#2770 merge.**  Upstream's `ShowInWaterfallAction`, `TunerEvent` centre frequency and `MainSpectralDisplay.zoomTo`
  replace the fork's copies (those files now equal upstream's).  `ChannelAudioActions` keeps only Mute/Unmute and no
  longer takes a `TunerManager`; `ChannelMetadataView` still takes the `PlaylistManager` (Mute needs the alias
  model), which is the one line `NowPlayingView` differs from upstream by.
- **Streaming status fix is not reproduced by a test**: `BroadcastModel` starts a scheduled monitor and touches the
  recordings folder in its constructor.  The fix catches the exception at the list copy and schedules the update
  again.
- **ap-22 overnight 11-25 19:30 to 11-26 09:30** (CTCSS / DCS box on): calls ended as TDMA - Daly 0 (ap-21: 7),
  Denmark 0 (10), Somerville 1 (16); one-window triggers left alone 6 / 11 / 18; no empty calls.
- **The one Somerville cut was not DMR.**  Brookline Fire 483.4375, 23:14:24, slice kept as
  `logs\reference\somerville_BrooklineFire_2314_slice.wav` (cut about 120 s in).  One narrow FM carrier, 4-15 dB
  above the noise, amplitude swinging 10-15 dB at a steady 32.5 Hz for about 1.5 s; no wide digital signal on or
  beside the channel.  The noise burst in each dip gave the detector two windows (28.6, 29.5).  Lost: about 0.5 s
  at the end of a 2.6 s call and about 1 s at the start of the next.  Cause of the flutter not established.  No
  detector change on one case; if it repeats, require DMR's hard slot edges, with this slice as the test.
- **Open:** Denmark RTL 97350833 (Cornish Control 172.5) and 43819678 report overload - Gain Check each.  Daly
  RSP1B gaps every 15 min unidentified.  "CTCSS holdover" measurement lines are at WARN with the Diagnostics boxes
  off (Somerville, 56 on 11-25).  Cambridge is on ap-21.  PR #2771 (Mute) declined as written; redesign and reply
  to Dennis under discussion.

## 2026-11-25 15:30 - `1.0.0-ap-22` delivered as `ap-1.0.0-ap-22.patch` (not yet applied when written)

- Nine commits on `4168ebf3` (ap-21 + the 11-24 docs commit): upstream #2702, #2791, #2760, #2793, #2796, #2798
  (`71116f8f..133f7c73`, all of upstream master on 2026-11-25); the TDMA open-call fix; the two Gain Check fixes;
  version and docs.  831 tests.
- **TDMA cuts, what was measured.** ap-21 logs 11-24: calls ended "DMR/TDMA interference" after 1 s or more -
  Somerville 22, Daly 17, Denmark 4.  Basebands 11-25 (Denmark Oxford County Fire cut 06:27:13, Daly Lawrence Fire
  cut 07:21:31): clean speech, 64 dB and 36 dB above the noise.  Detector alone over the speech in both, every
  alignment: 10 one-window latches in 16,380 s, none with a second window.  Somerville log 11-25 10:21-14:33 with
  the CTCSS / DCS box on: 9 calls cut, the window after each scored 1-6; 118 triggers on Winthrop EMA/Harbormaster
  453.8625, all with the gate closed.  Whole decoder on the Denmark baseband, 400 alignments: ap-21 8 cuts,
  ap-22 none.
- **Not tested:** real DMR on a call that is already open (no recording of one).  Synthetic 50% duty burst over a
  CTCSS call: 1 s and 2 s bursts end the call 0.8-1.0 s into the burst (ap-21: 0.5-0.9 s); 0.2-0.6 s bursts no
  longer end it.  "Two windows in a row" was tried first and took up to 1.8 s, so the rule is a second window
  within the latch.
- **Gate-closed single windows are unchanged**: a one-window latch at the start of a transmission still holds the
  gate for about 0.45 s and that audio is dropped.  Not measured how often; look at it if call starts are clipped.
- The Diagnostics box for the detector's lines is **CTCSS / DCS squelch codes** ("NBFM / audio output" is the
  audio path only).
- Workspace tools (not in the repo): `/home/claude/replay/Replay.java` + `sweep.sh` feed a 50 kHz I/Q baseband
  WAV through `NBFMDecoder` with a tone filter and count call ends by reason; start the replay inside the
  transmission and step the start by 20 samples to vary the detector's window alignment.  `cut-baseband.ps1` in
  the logs folder cuts a few minutes out of a multi-GB baseband recording (staging limit 400 MB a file).
- Seen on a virtual display: the program starts with upstream's toolbar and status bar, no exception.  Not seen:
  any fork screen with a tuner or channel running.

## 2026-11-24 12:50 - HANDOFF: `1.0.0-ap-21` pushed and running fleet-wide; start the next session here

**State of play**
- `ap-1.0` on GitHub = `81db2214`, tree `d28a751b5843cd772aa082b2c8009b44bd74facc`, version `1.0.0-ap-21`, 809 tests.
  Running on Cambridge, Somerville, Denmark, Daly, Summit 800 (installed 2026-11-24 ~09:30). Builds ap-11..ap-21 are
  summarised in `CHANGELOG.md` and `SESSION-STATUS.md`.
- Upstream (`DSheirer/sdrtrunk` master) fully taken through `71116f8f` (2026-11-24 05:51). Not taken on purpose:
  #2741 (JMBE 3 API check). #2701 (channel SNR) was already in the fork, identical.
- Patch workflow unchanged: `git format-patch --binary` -> `C:\Users\Admin\projects\sdrtrunk-ap\logs\` -> he runs
  `git am --keep-cr --3way`, checks `git rev-parse "HEAD^{tree}"`, `.\gradlew test`, `.\gradlew runtimeZipWindows`,
  `git push origin ap-1.0`. git only on his PC. Workspace tests: xvfb-run + JDK 27.
- Logs folder `C:\Users\Admin\projects\logs` cleared 2026-11-24 (kept `reference\` and two ActionPage Media
  screenshots); `sdrtrunk-ap\logs\` emptied.

**Waiting on him (per machine, after ap-21 has run a while)**
- Logs from all five. Check: calibration dialog (ap-21 takes upstream #2782; first start may ask to calibrate),
  settings carried over, Gain Check results.
- Denmark: HydraSDR RF One 36B463DC-35933AC7 was clipping at Linearity 12 (ap-19 Gain Check bug, fixed in ap-20) -
  advised 9, then Gain Check; RTL 24711130 limits back from 800-900 MHz; West Paris Fire 154.980 tone filter on at
  CTCSS 156.7 (only the notch was on; Falmouth ME Fire 107.2 is the strong co-channel station); CTCSS/DCS auxiliary
  decoders being tried for "who is on this channel" (untested with the fork's NBFM audio path).
- Daly: RSP1B 24050F5260 at LNA 1 since 2026-11-23 19:45 (Gain Check), VHF healthy.
- Summit 800: Airspy kept at Linearity 8 by Gain Check (Metro Boston Control 47 dB above noise).
- Cambridge: version unknown in the 11-23/24 logs (no restart) - should now be ap-21.

**Upstream PRs and issues (his, on DSheirer/sdrtrunk)**
- #2706 EDACS, #2707 Type II: Dennis asked about overlap with #2648/#2650; his replies posted 11-21/22; no answer yet.
- #2770 Show in Waterfall, #2771 Mute/Unmute (opened 11-23 on master 8cd8d0c2; both start with the right-click menu
  fix commit); #2769 closed in favour of issue #2772 (right-click menu never opens). CI has not run on #2770/#2771
  (needs maintainer approval); the #2769 run failed on a workflow-file problem upstream, not the code.
- #2768 issue: RTL-SDR frequency limits can only be narrowed since #2590. Fork fix in ap-20
  (RTL2832TunerEditor uses the controller's tunable range). **When Dennis fixes #2768 or #2772, take his fix and
  remove the fork's.**
- Descriptions: keep them simple - what it does and how to use it, no implementation detail.

**Open / parked**
- NBFM: if Oxford County Fire (154.07, Denmark) is cut again as "DMR/TDMA interference", get a baseband and stop the
  rapid reopen after a TDMA end (5 x 0.0 s calls 50 ms apart on 11-23 05:58 during RF One clipping; none since).
- Longer CTCSS check (idea from upstream PR #2765) only if a tone-squelched channel sounds choppy.
- Automatic gain backoff: parked - GainSteps only exist in the tuner editors.
- CTCSS/DCS auxiliary decoder summary in the ActivitySummary table layout: after his test.
- Gain Check design (ap-19..ap-20): steady-signal SNR rule (>= 10 dB, spread <= 2, neighbour within 6 dB, lowest
  within 1.5 dB of best, floor = noise rule), overload reduction sized by history peak + 3 dB, keep a setting with
  history peaks <= -10 dBFS, `estimatedGainUp` = max of estimates >= 0, no higher setting with zero headroom.
  Bridgton Police (Denmark RF One) is the weak channel that showed the old noise-floor rule went too low.

## Current state 2026-11-24: `1.0.0-ap-21` built in the workspace

**ap-21** pushed (81db2214) and installed on Cambridge, Somerville, Denmark, Daly and Summit 800 on 2026-11-24.
ap-21 = upstream through 71116f8f (#2782, #2781, #2767,
#2651, #2685, #2695, #2785, #2710; #2701 already in), FMDemodulatorModule disposed-buffer guard, TunerView channel
count race.  Open: #2768, #2772 (fork fixes until upstream), #2706/#2707/#2770/#2771 awaiting review.

## Current state 2026-11-23 morning: `1.0.0-ap-20` built in the workspace

**ap-19** (947d54b6) on Denmark and Daly.  **ap-20** = RTL2832TunerEditor min/max tunable from the controller's
hardware range (frequency limits could only be narrowed); GainSweep.estimatedGainUp (max of estimates, >= 0) and
no higher setting with zero headroom; lower settings with no estimated reduction skipped.

## Current state 2026-11-23: `1.0.0-ap-19` built in the workspace

**ap-18** (b36b9261) on Daly; Denmark still ap-17.  **ap-19** = Gain Check signal-to-noise rule (steady signals,
within 1.5 dB of best, floor at the noise setting), overload reduction sized by the history peak, keep a quiet
setting, strong-signal note; NBFM 120 ms fade-in at each transmission start (tone notch settling); BroadcastStatusView
CME at start-up.  Deferred: automatic gain backoff (needs gain control outside the tuner editor).

## Current state 2026-11-22 evening: `1.0.0-ap-18` built in the workspace

**ap-17** (220975b5) on Denmark and Daly.  **ap-18** = upstream #2753 Settings dialog (preference -> settings
rename; fork Diagnostics page ported, fork-only settings keep their old preference nodes); NBFM resume windows split
(carrier drop 0.5 s, tone/DCS loss with carrier up 1.5 s); Gain Check: -200 dBFS steps ignored, own noise from
measured steps, noise rule from the quietest step, RSP/Airspy steps estimated from measurements so more than one
step up is possible; Calls by Talkgroup in the activity summary layout.  Upstream is fully merged except #2741 (JMBE 3).

## Current state 2026-11-22: `1.0.0-ap-17` built in the workspace

**ap-16** (f634a2cf) on Denmark.  **ap-17** = NBFM: TDMA veto gated on filtered-envelope modulation depth (paging
tones split calls), 1.5 s resume window incl. tone loss with held audio, call end reasons at INFO; own-channel
strongest-signal note; unknown encryption ID must repeat; stream field width 420 px; upstream #2748 #2749 #2751
#2647 #2755.  Upstream #2753 Settings redesign deferred.

## Current state 2026-11-21 evening: `1.0.0-ap-16` built in the workspace

**ap-15** (c9213b5b) running on Denmark (RFOnes as HydraSDR).  **ap-16** = upstream #2725 full JavaFX app plus
#2732/#2735/#2736/#2737/#2739/#2743 (not #2741 JMBE 3), Gain Check fixes (real control channels only, noise floor
setting is the minimum, mild overload two steps at most, Not receiving, Put Back), overload warning names the
strongest signal, channels-per-tuner log, hotplug and Tuners tab fixes.  Upstream PRs: Dennis asked on #2706/#2707
whether they can be synchronized with #2648/#2650; replies posted offering to close and contribute the differences.

## Current state 2026-11-21 10:00: `1.0.0-ap-15` built in the workspace

**ap-14** (d3c57c59) running on Cambridge, Daly, Somerville, Summit 800 and now Denmark.  Denmark's two HydraSDR
RFOne tuners use the Airspy USB ids and failed to start under 1.0.0 (libairspy NOT_FOUND).  **ap-15** = discovery
starts those as HydraSDR tuners.  Gain Check fixes from the 11-20 day review (Daly RSP1B sent to LNA 9 using a
conventional P25 channel as reference) are held for the next build.

## Current state 2026-11-20 07:00: `1.0.0-ap-14` built in the workspace

**ap-13** (73627f51) pushed.  **ap-14** = upstream #2712, #2714, #2716, #2719, #2722 and #2720 (JavaFX Tuners tab)
+ the fork's Signal Level section and Gain Check window rebuilt in JavaFX on the new editors (RTL, Airspy, HydraSDR,
RSP).  RSP recovery merged unchanged.  Next: install on Cambridge, Summit 800, Somerville; test the new Tuners tab
and Gain Check.

## Current state 2026-11-19 23:30: `1.0.0-ap-13` built in the workspace

**ap-12** (1405553a) built and pushed.  **ap-13** = Gain Check measures the tuner's control channel SNR (steady,
>=10 dB, picked before the sweep) when it has one, otherwise the noise floor rule; ap-12 history limits still apply.
Next: install ap-13 on Cambridge, Summit 800, Somerville and test Gain Check on each tuner type.

## Current state 2026-11-19 22:45: `1.0.0-ap-12` built in the workspace

**ap-11** (42871ed6) running on Cambridge, Summit 800, Somerville.  First-day findings: Summit 800 Airspy Gain Check
recommended 10 (correct); Somerville RTL 65089485 sent 32.8 -> 42.1 dB by Gain Check and then overloaded (set back);
Somerville RTLs 14095505, 70339484, 00000001, 65089485 overloaded most of the time (gain too high, pre-existing);
Cambridge RSP1B ~2,800 tuner overload events in 4.5 h.  **ap-12** = Gain Check with 30-minute history per setting and
noise-floor rule + ESK.  MBTA encryption scan: none in 4,088 transmissions.  Upstream PR #2706 has the ESK commit.

## Current state 2026-11-19 11:40: `1.0.0-ap-11` built in the workspace

**ap-10** (9ccbdb76) = upstream batch of 19 November + FrequencyController race fix + sustained-loss-only drop
warnings; cleared for the fleet.  **ap-11** = ap-10 + upstream branch `2646-channel-snr` (channel power and SNR in
the channel spectrum view, for setting gain), taken before upstream merges it, + 20-band graphic equalizer
(170 Hz - 3.5 kHz, Q 6, 10-band settings converted, both saved).  + gain tools: TunerSignalMonitor overload log (0.01% at
full scale / RSP events, 5 min), tuner panel signal meter, Gain Check sweep with recommendation.  Now Playing PR branches
(`pr-nowplaying-waterfall`, `pr-nowplaying-mute`) pushed to the fork, not opened.

## Current state 2026-11-19 07:20: `1.0.0-ap-10` built in the workspace

**ap-9 trial (to about 21:45 on 11-18):** no channelizer queue overflow on any machine; queue sizes correct
(2 s of samples per tuner, provisional limit first).  Summit 800 gain 15 -> 10 fixed the hunting (1-16 an hour).
Cambridge, Somerville clean.  Daly RSP1Bs: single 20-40 ms gaps every 15-90 minutes now reported (0.00%; hidden
before by the RSP double count).  Monson and Paxton went ap-2 -> ap-9, their first run with the sample drop monitor:
Monson RTL 00009103 and 16531039 lost 1.3-1.8% from 12:44 to about 19:40 (11 RTLs, mostly on hubs); Monson channel
queues overflow (also on ap-2 - CPU).  Paxton RISCON East Simulcast "No Tuner Available" since 13:00 on ap-2, an RTL
failed to start at 20:18 (EEPROM read).  Upstream race in FrequencyController (one error each, Paxton and Monson).

**ap-10** = upstream #2691 (Ctrl-C copy), #2697 (talker alias), #2696 (Category label), #2698 (SIMD warning), plus
fork fixes: FrequencyController race (copy-on-write processor list) and dropped-sample warnings only at 0.01% of the
stream or more (isolated RSP gaps to DEBUG).
Upstream branch `2646-channel-snr` (channel signal meter) not merged yet.

## Current state 2026-11-18 10:15: `1.0.0-ap-8` and `1.0.0-ap-9` built in the workspace

**ap-7 trial (overnight to 09:12, every Diagnostics box off from 22:30):** Cambridge sample-drop warnings 225 on ap-5
-> 0 on ap-7 (ap-6 fix confirmed); "Diagnostics on / off" logged at start-up and every box change logged, no debug
lines after unticking; overnight logs Somerville 4.4 MB (was 263 MB/day), Cambridge 5.3, Summit 800 3.9,
Audubon 0.4; no exceptions; clean closes.  Summit 800 control-channel hunting jumped to 50-150 an hour after its
22:19 restart (Nashua P25, EDACS, Type II on the one Airspy) - Armen had been adjusting the Airspy gain; Cambridge,
same build, had none.  To set the gain back (Linearity 10) and send an hour of log.  EDACS will run on Cambridge;
Nashua is the Summit 800 concern.

**ap-8** (4 upstream commits of 18 Nov + version): JavaFX map redesign (#2681), NXDN Type-D audio (#2688), talker
alias keeps user aliases (#2689), theme font scaling (#2673).  595 tests.
**ap-9** (#2672 channelizer queue sized by samples, merged with the fork's ap-15.9.1 provisional bound; 2 s backlog;
RSP sample count fix).  600 tests.  Needs a tuner trial: an RSP1B machine and Cambridge.

**Rollout:** ap-7 to the fleet was cleared (Summit 800 hunting was the gain, not the build).  ap-9 is the next trial.

**Open**
- Stoneham (older build): every county stream (Middlesex, Essex, Norfolk County) MISSING since at least 11-16 -
  aliases point to streams that don't exist; the 17XXX Middlesex talkgroups seen in Code 3 Stream match Stoneham.
  Startup report + cleanup button for dead stream names: parked by Armen.
- Stuck-call watchdog on tone-gated channels - recheck on 1.0.0 logs; DCS notch needs a DCS recording; Baker's 7
  muted aliases; optional NBFM thresholds Somerville Police 0.16/0.16, Everett 0.16/0.25.

## Current state 2026-11-17 22:40: `1.0.0-ap-7` running on four machines

**Running:** ap-7 on Somerville, Summit 800, Cambridge and Audubon from about 22:20, every Diagnostics box off (the
production setting).  Build 25 on Daly, Baker, SDR22; ap-2 on Monson and Paxton.

**Branch:** `ap-1.0` pushed at `fdb289a0` (ap-7, tree `1a157a56`) + this docs commit.  Zip:
`sdrtrunk-ap-versions\v1.0.0-ap-7\sdr-trunk-windows-x86_64-v1.0.0-ap-7.zip`.  Upstream master is `c46b80b0`, all
taken; nothing newer.

**Builds today:** ap-5 (upstream 17 Nov batch, shutdown fixes; trial clean on all four), ap-6 (RTL discarded samples
counted by the sample drop monitor: Cambridge false warnings), ap-7 (log trimmed, Diagnostics state logged at
start-up).  ap-8 (noise gate) withdrawn, never applied: every noise-reduction approach for Type II/EDACS analog
voice was rejected by ear (see CHANGELOG ap-7 "Not added"); the audio stays as is.  The next build is still ap-8.

**To check in the overnight logs**
- Cambridge: no sample-drop warnings for RTL-2832/R828D `20260003` (the ap-6 fix).
- All four: "Diagnostics on / off" after the storage directories; much shorter logs; no errors at a normal close.
- Somerville: NBFM "Tone coverage" lines only while the NBFM box is ticked.

**Rollout once ap-7 checks out:** back up `C:\Users\Admin\SDRTrunk` (playlist) on each machine first; Daly first
(RSP1B, never on 1.0.0), then Baker, SDR22, Monson, Paxton; one log from each after the first day.  Build 25 stays
the fallback for a week.

**Open**
- Stuck-call watchdog trips on tone-gated channels (Danvers Fire, Salem Fire Ch 2, Essex Police, Manchester BTS
  Fire) - recheck on 1.0.0 logs.
- DCS tone notch unmeasured - needs a DCS channel recording (Lynn Fire FG 3, Boxford Police).
- Baker's 7 muted aliases - Armen to review.
- Optional: NBFM thresholds Somerville Police 0.16/0.16, Everett Police 0.16/0.25 (Now Playing > Channel).
- Upstream branch `2672-dispatcher-time-adaptive-buffer-sizing` not merged yet; look at it when it is.

## Update 2026-11-17 09:30: `1.0.0-ap-5` built in the workspace: `1.0.0-ap-5` built in the workspace

**Running:** ap-4 on Somerville and Summit 800 (clean overnight); ap-2 on Cambridge, Monson, Paxton; build 25 on Daly,
Baker, SDR22.  Audubon runs ap-4 for DMR/NXDN tests (logs still to come; the first copy was Summit 800's).

**ap-5** = ap-4 + upstream `feeedb7c`..`c46b80b0` (17 November: waterfall Radio Reference right-click, alias list
Radio Reference tracking, talker alias auto-add, Now Playing Alias List column, README) + shutdown fixes (Now Playing
selection, multi-frequency source swap).  Delivered as `logs\ap-1.0.0-ap-5.patch` (7 commits on ap-4).

**Upstream not merged:** branch `2672-dispatcher-time-adaptive-buffer-sizing` (Dispatcher queue sized by sample
duration); the fork keeps its own Dispatcher - look at it when merged.

## Update 2026-11-16 22:10: `1.0.0-ap-4`

Right-click on Now Playing channels didn't open in ap-3 (upstream bug in the new JavaFX table: an empty ContextMenu
never shows, so its onShowing never ran).  ap-4 builds the menu from a right-click event filter on the row.

## Current state 2026-11-16 17:30: `1.0.0-ap-3` built in the workspace, ap-2 on five machines

**ap-3** = ap-2 + upstream's 15 changes after 1.0.0 (`73fc85aa`..`6dd06288`, cherry-picked in order; each commit
names its upstream hash and the fork's adjustments) + talkgroup box and codec slider widths + sample drop monitor
off for Airspy/HydraSDR + these documents.  Delivered as `logs\ap-1.0.0-ap-3.patch` (18 commits),
applied and pushed 2026-11-16 21:50 (`f91b64aa`).  Running on Somerville and Summit 800 from about 21:55.
Biggest change: upstream rebuilt Now Playing in JavaFX and deleted the Swing panels; the fork's Now Playing features
were ported to the new views (see CHANGELOG).  Tests 558 pass; P25/EDACS/Type II/ProVoice replays identical to ap-2.

**ap-2 running:** Somerville, Cambridge, Monson, Summit 800, Paxton.  Daly, Baker, SDR22 still on build 25.

**To check on screen in ap-3:** Now Playing (right-click Mute/Unmute with its tooltip, Show in Waterfall, sorting,
column chooser, Details header, event/message filters kept after restart); the new waterfall; P25 editors (talkgroup
box, sliders, Ignore Encrypted Calls).  DMR changes not replayed (no DMR recording).

## Current state 2026-11-15 19:40: `1.0.0-ap-2` running on Somerville and Cambridge

**Branches:** `ap-1.0` = upstream `v1.0.0` (`73d32386`) + the fork, version `1.0.0-ap-2`, pushed. `edacs` = build 25
(`15d2d2a2`), frozen as the fallback; Summit 800, Paxton and Monson run it. `master` = ap-16.1.

**Commits on `ap-1.0` (on top of `v1.0.0`):** base; NBFM; streaming; NBFM filter kept (after the replay); P25, DMR,
NXDN, tuners, EDACS, Type II, playlist, screens; documents; Windows package from the installed JDK; `1.0.0-ap-2`
(voice codec defaults); archive only the current version's zip; these documents. Armen applies each patch with
`git am --keep-cr --3way`, so his commit hashes differ from the workspace's - compare tree hashes.

**Build PC:** BellSoft Liberica Full JDK 27.0.1.0.3+5 (Windows MSI). Gradle 9.9.0 (wrapper). `.\gradlew test` passes on
Windows; `.\gradlew runtimeZipWindows` puts the zip in `sdrtrunk-ap-versions\v<version>`. The zip carries the
installed JDK, not upstream's pinned 27+36 (jlink refuses a different build).

**Trial so far (Somerville and Cambridge)**
- `1.0.0-ap-1` from 18:09 (Cambridge) and 18:13 (Somerville); `1.0.0-ap-2` from about 19:35 on both.
- Somerville, ap-1, 18:13-18:59, against build 25 17:27-18:11: Zello transmissions started 722 / 710; Zello
  reconnects 0 / 4; "audio data sent too fast" 0 / 0; digital-bleed vetoes 32 / 36; all 29 Zello connections logged on
  (25 Work, 4 Friends & Family); playlist 47 channels, 53 aliases, 34 streams (all 34 from the companion); 0 uncaught
  exceptions; 1 error (sound card has no master gain control - harmless, also on build 25).
- Cambridge, ap-1, 18:09-18:24: 43 Type II and 159 EDACS calls, none with "voice channel open 0.0 s"; tuner
  unavailable 0; 0 uncaught exceptions; JMBE 2.1.1 loaded.
- Not looked at on screen yet: P25 Phase 1 editor (NAC row moved above the AMBE/IMBE audio row), the JMBE controls
  on the DMR / NXDN / P25 Phase 2 editors, Appearance and Diagnostics pages, Code 3 Stream and Thinline Radio editors.

**Next:** overnight logs from both machines; then Summit 800, Paxton and Monson from build 25 to ap-2; then the rest.

**Findings this evening**
- **Boston SmartZone background (Cambridge, analog calls):** Armen heard a "slight background rumble". Measured on 9
  baseband recordings of `T-Boston-Control`: build 25 and ap-1 give identical audio; nothing below 250 Hz (-60 to -79
  dB); the background sits about 24 dB under speech and is broadband noise whose level flutters 6-12 times a second,
  plus a faint wandering component near 2,086 Hz. It is in the transmission: the same background (in FM deviation)
  is on the MSP analog calls recorded at Monson, where the carrier is 17 dB stronger. Boston talkers deviate about a
  quarter as much as Monson's, which is why it stands out there. Not filterable (it is in the voice band). A noise
  gate with head trim for Type II analog voice would silence the keyed-up pauses - parked by Armen.
- **Voice codec defaults (fixed in ap-2):** upstream's `JmbeAudioModule` sets codec features only from a channel's
  JMBE settings; digital Type II and ProVoice calls have none. Build 25 set AGC on, tone gain 1.0, comfort noise
  0.05 on every codec. Restored in ap-2. Not measurable in the workspace (no JMBE library).
- **Everett Police data in the background (Somerville):** no P25 found in a 5.5-minute recording; two tone-less
  signals 2.6 and 4.0 kHz off centre. Armen: sounds like a distant co-channel station bleeding in. Software cannot
  separate a co-channel signal under Everett's; it is an antenna matter.
- **NBFM squelch thresholds** are per channel, set on Now Playing > Channel tab ("Audio Squelch" panel), not in the
  channel editor. Somerville uses three settings: open/close 0.1/0.19, hysteresis 4/6 (19 channels - defaults);
  0.1/0.1, 5/10 (17); 0.1/0.25, 5/10 (1). The "Noise Floor" spinner on that tab only changes the spectrum display.
- **Archive step:** the versions folder received older zips too (fixed in the build script; delete stray zips from
  `v1.0.0-ap-2`).

**Open**
- Upstream's NBFM channel filter (#2556) as its own build, with the three threshold settings converted from the
  Somerville recordings (`logs\2026111516*baseband.wav`). Build 25's filter delivers about a third of the
  tone-present seconds on Somerville Police and Everett Police.
- Noise gate and head trim for Type II analog voice (parked).
- DMR has no reference recording.
- Deferred by Armen, unchanged: log trimming; minimum segment length before streaming.

**Workspace recipe (cloud session; nothing persists between chats)**
- `git clone --branch ap-1.0 https://github.com/actionpagezello/sdrtrunk.git` (and `edacs` for comparisons); upstream
  tag: `git fetch https://github.com/DSheirer/sdrtrunk.git tag v1.0.0`.
- BellSoft Liberica **Full** JDK 27 (has JavaFX): get the URL from
  `https://api.bell-sw.com/v1/liberica/releases?version-feature=27&os=linux&arch=x86&bitness=64&package-type=tar.gz&bundle-type=jdk-full&version-modifier=latest`.
  Build 25 needs the Full JDK 25 (`https://download.bell-sw.com/java/25.0.1+11/bellsoft-jdk25.0.1+11-linux-amd64-full.tar.gz`).
- `./gradlew --no-daemon -Porg.gradle.java.installations.paths=<jdk> -Porg.gradle.java.installations.auto-download=false -Porg.gradle.java.installations.auto-detect=false test`
- Compare with the old series: `git diff -w --ignore-cr-at-eol edacs ap-1.0 -- <path>` (the fork has CRLF files).
- Replay: `installDist` both builds, then a small harness on the class path that feeds a 50 kHz 16-bit I/Q wav to a
  decoder (`NBFMDecoder` with the channel's `decode_configuration` from the playlist; `P25P1DecoderC4FM`,
  `EDACSDecoder`, `ProVoiceDecoder`, `SmartNetDecoder` with their no-argument constructors) and writes every message
  or the audio to a file; compare the two builds' files. NBFM call counts need real-time pacing; squelch events and
  audio do not.
- Ground truth for NBFM without either build: FM-demodulate the recording and measure the channel's CTCSS tone in
  0.5 s windows; count the tone-present seconds that fall inside a call.
