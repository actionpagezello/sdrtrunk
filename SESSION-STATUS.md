# SDRTrunk AP Features - Session Status (1.0.0 series)

> `CLAUDE.md` (repo root, gitignored) is the primary session context file. This file tracks build state at a glance.
> The 0.6.2 series status (ap-15.x, ap-16.x, `edacs` builds 1-25) is in `SESSION-STATUS-0.6.2.md`.

## 2026-12-31 23:27 - Gain Check on an RSP: no false front end overload, LNA state kept - delivered as `logs\ap-15-rsp-gain-check.patch`

- **Not applied or pushed when written.**  Two commits on `6cfc345f` (1.1.0-ap-14, pushed 20:38): the change and
  this entry.  No version change; toward ap-15.  ap-14 is installed on Summit VHF/UHF (12-31).
- **What went wrong.**  Audubon 12-30 16:56, RSP1B 24040A4460 at LNA state 2 (IF gain reduction 51 dB, IF AGC off),
  450 to 460 MHz, conventional channels only.  Gain Check: "the tuner's front end overloads from LNA 8 up ...
  Recommended: LNA 9".  On an RSP a higher LNA state is less gain, so that is LNA 8 down to LNA 0 ruled out and the
  least gain recommended - what silenced Daly's RSP1B VHF channels on 11-20.
  - The noise floor jump rule compares the noise rise with the gain rise.  With no dB on the labels it used the rise
    of the strongest signals as the gain: noise +25.2 dB, "signals" +5.9 dB, so 19 dB unexplained.  Nothing steady
    was on the air; at LNA 9 the strongest bins (21.6 dB over a -123.1 dBFS floor) were not antenna signals.
  - LNA 9 to LNA 8 is 19 dB by SDRplay's table.  Peak at LNA 8 was -39.2 dBFS.  The tuner works daily at LNA 2.
  - With the jump out of the way the steady signals rule would have said LNA 3: a transmission read steady there
    (24.7 dB) and varied 2.4 dB at LNA 2 (27.6 dB), so LNA 2 was not compared.
- **Changes.**
  1. `frontEndOverloadIndex`: settings not labelled in dB (RSP, Airspy, HydraSDR) are judged only when a control
     channel or counted decoding was measured at both settings.  Summit 800, Paxton and Monson (the cases the rule
     was built on) all had one and are unchanged.  RTL-SDR (dB labels) unchanged.
  2. `GainSteps.gainDb(index)` (default NaN), `StepResult.gainDb`, `IControlRsp.getLnaGainReduction(lnaState)`:
     RSP1A and RSP1B LNA states carry the figure from the SDRplay API Specification v3.15 section 5 for the tuned
     band.  Used wherever the check had a dB label or an estimate: how far down an overload needs, how far up the
     headroom allows, the jump rule.  Other RSP models have no table here and behave as before.
  3. An RSP (label "LNA n") with enough history and no overload in it keeps its LNA state unless a lower one was
     measured on the same steady signals as its own and does as well.  Decoding and control channel rules are
     unchanged and can still recommend lower.
  4. Wording: "overloads at LNA 8 and at every setting with more gain (LNA 8 to LNA 0)".
- **Known and not changed.**
  - The table alone would not have cleared Audubon: 25.2 dB measured against 19 dB is still over the 5 dB margin.
    Three-second noise readings on a busy conventional band are rough (Audubon read 75.9 dB from LNA 9 to LNA 0,
    the table says 64; Paxton read 8.7 dB for the same 19 dB step).
  - With the table the headroom rule lets an RSP go up as far as the half hour's peak allows (Audubon: peak
    -17.0 dBFS, "room for 14.0 dB", so up to LNA 0 was allowed, where before it was one setting).  The history
    is only 30 minutes; at LNA 2 this tuner has reported overload at busy times (peaks to -2.2 dBFS on 12-29).
  - The same gap as in 3 exists for other tuners: a lower setting can be chosen on steady signals when the
    tuner's own setting was not measured on them.  Left alone.
  - SDRplay's advice is IF AGC on with RF gain as the control; the fleet's RSP1Bs run IF AGC off.  A one day trial
    on one machine was suggested, not started.
- **Tests in the workspace:** full suite, 2,845 tests, 0 failed (7 new).  **Not run on an RSP.**

## 2026-12-31 20:30 - `1.1.0-ap-14` version and changelog - delivered as `logs\ap-14-version.patch`

- **Not applied, built or pushed when written.**  One commit on `89350889` (pushed 20:22, tree `5eeeef0a`,
  full suite passed on the Windows PC): `gradle.properties` 1.1.0-ap-13 -> 1.1.0-ap-14, `CHANGELOG.md` entry for
  everything since ap-13, this entry.  No code change.
- ap-14 is the first build with: the patch talkgroup fix (for Chicago), Zello planned reconnect, Gain Check
  control channel hold, Hover Listen return to center, the DCS shared-stream rule, and upstream to `d122b04c`.
  None of these has run on a machine.  Things to look for after installing:
  - Chicago: a patch of 9005 with 9006 arrives on the server under both; `patches` stays empty.
  - Any Zello machine: `planned_reconnect` in the incident log at about 23 h, and no 1006 close at 24 h.
  - Chicago: control channels hold during a Gain Check.
  - North Hampton: Atlantic Ambulance 5 (DCS) still opens.

## 2026-12-31 20:10 - Upstream sync to `d122b04c`; patch calls streamed as talkgroups include the patch's own talkgroup - delivered as `logs\ap-14-upstream-sync-3.patch`

- **Not applied or pushed when written.**  Five commits on `a8741f99`: three upstream commits by
  `git cherry-pick -x`, all clean; the streaming fix; this entry.  Fork is then level with upstream master
  `d122b04c`.  No version change; still no ap-14 version or zip.
  - `bfa33508` #3126/#3127 OpenSky decoder enhancements (51 files).
  - `830a51b0` Airspy: add sample packing option (#3122).
  - `d122b04c` #3128/#3129 P25 Phase 2 Motorola TDMA data channel decoding.
- **Patch calls in "Individual Talkgroups" mode left out the talkgroup the patch is carried under.**  Chicago
  (Illinois State Police, STARCOM21), Code 3 Stream uploads.  A patch there is carried under the number of one of its
  talkgroups: `P:9005 [9006]` is 9005 with 9006 joined.  `AudioStreamingManager` streamed the call once for each
  joined talkgroup and never for 9005 itself.  From the 12-30 17:30 restart to the 12-31 log, about 167 calls were
  filed under one side only: 9005 with 9006, 87 calls, all as 9006; 9005 with 9013, 21, as 9013; 9013 with 9005, 18,
  as 9005; 9005 with 9014 (9014 not streamed), 11, **not uploaded at all**; 9005 with 9099, 9; others 21.
  - Fix: the patch's own talkgroup (`PatchGroup.getPatchGroup()`) is streamed as one of the patch's talkgroups.
    9005 with 9006 uploads as both when both are streamed; 9005 with 9014 uploads as 9005.  The Streaming tab's
    "Selected by" column names it "Patch group <talkgroup>"; joined talkgroups stay "Patched <talkgroup>".
  - Unchanged: a patch with nothing joined is streamed as the patch group; "Patch Group" mode; the `patches`
    field is still empty in uploads made in Individual Talkgroups mode.
  - Two upstream tests in `AudioStreamingManagerTest` expected the old behaviour (2 recordings, the patch alias's
    stream suppressed) and are changed to the new one (3 recordings, that stream pending).  **Expect a conflict
    here if upstream touches these tests.**  Two tests added; three of the file's tests fail without the fix.
  - Earlier on 12-30 in "Patch Group" mode the server showed talkgroups 9002, 9005, 9006 and 9112 that weren't
    streamed: those were patches with streamed 9008 joined, uploaded under the patch's number.  Working as built.
  - **Not seen at Chicago.**  Needs a build installed there.
- **Tests in the workspace:** full suite, 2,838 tests, 0 failed.
- **Sites, 12-31 (nothing changed in the code for these):**
  - Stoneham (SDR-7): RTL 64853939 (center 482.525 MHz, 12 channels, Wilmington Police and Melrose Fire among
    them) stopped delivering samples 12-29 18:51:03 with no error in the log; SDRTrunk ran on for 41 hours.
    Restart on AP 13 at 12-31 12:05 brought every channel back.  Open: whether AP 13 warns when a tuner goes
    silent.
  - Stoneham: every Code 3 Stream upload (692, all talkgroup 9110) is refused with HTTP 500 "internal error".
    Server side.
  - Chicago: Zello "Chicago Fire" closed by Zello at 23 h 59 m 59 s (12-31 17:30:42, code 1006), as Zello support
    described.  The planned reconnect in `bd8d30b8` is not installed anywhere yet.
  - Audubon RSP1B: Gain Check recommended "LNA 9" while on LNA state 2.  Not understood yet; leave the RSP1B alone
    until the Gain Check code for it is read.

## 2026-12-30 16:30 - Upstream sync to `f0e2caa5` delivered as `logs\ap-14-upstream-sync-2.patch`

- **Not applied or pushed when written.**  Three commits on `f5120652` (pushed 16:06: `5abadbf8`, Hover Listen
  return to center): two upstream commits by `git cherry-pick -x`, and this entry.  No version change.
  - `046de8af` #2259/#3118 Save and restore column widths across all tables (26 files, new
    `TableColumnWidthMonitor`).  **Conflicts** in two files.  `TableColumnMonitor`: upstream moved the width
    handling out to the new class; the fork's sort memory (`restoreSort`, `storeSort`) is kept and upstream's
    `TableColumnWidthMonitor.monitor(...)` call added ahead of it; the unused `getWidthKey` is gone, as upstream.
    `StreamingEditor`: both imports and both lines kept (the fork's 300 px "Last Error" column and upstream's
    width monitor).
  - `f0e2caa5` #3116 Signal Analyzer and Survey no longer report a neighbor site as the current site.  Clean.
  - Workflow note: a conflicted cherry-pick of a commit whose subject starts with `#` loses its subject when it is
    continued with the default message cleanup (the line is taken for a comment).  Commit it with
    `--cleanup=verbatim` and the original message.
- **Tests in the workspace:** full suite, 2,774 tests, 0 failed.

## 2026-12-30 08:35 - Upstream `5abadbf8` synced; Hover Listen returns the tuner to its center frequency - delivered as `logs\ap-14-hover-return.patch`

- **Not applied or pushed when written.**  Three commits on `bd8d30b8`: upstream `5abadbf8` (#3114/#3115 OpenSky
  message and parser updates, 39 files, all OpenSky) by `git cherry-pick -x`, clean; the Hover Listen change; this
  entry.  Fork is then level with upstream master `5abadbf8`.  No version change; still no ap-14 version or zip.
- **Hover Listen moved a tuner and left it there.**  North Hampton 12-29 22:45: a hover at 152.5775 MHz, at the edge
  of RTL 50719417's display, retuned it from 151.4125 to 152.0125 MHz to fit the temporary channel (the channel
  source manager retunes for any channel, and nothing tunes back).  The transmitters on 152.5875 and 152.6125 MHz
  were then well inside the span: 17-58% of samples at full scale in every period from 22:51 until the log ended at
  07:51.  This explains the "unexplained" 54-84% spell of 12-29 12:07 to 18:02 as well in all likelihood (Hover
  Listen was in use 12:03 to 12:06, each restart ended it), though that day's log has no center frequency line.
  **Fix:** `HoverListenHome` notes the displayed tuner's center when hovering starts and calls
  `Tuner.returnToCenterFrequency` 10 s after the last hover ends; the tuner is retuned only when it carries
  channels and all fit there, and not while its frequency is held.  Log line "Hover listen: tuner [...] is back on
  its center frequency".  Only the displayed tuner is returned.  The Signal Analyzer started from the Survey and
  Signal Analysis displays can also retune a tuner and is not covered.
- **Tests in the workspace:** full suite, 2,764 tests, 0 failed.
- **Audubon, 8.7 dB trial read (Tue 12-29 vs Mon 12-28 at 12.5 dB, 09:00-20:00):** RTL 66061443 periods with 1% or
  more at full scale 60% -> 32%, typical period 2.3% -> 0.06%, FM calls under 1 s 20.8% -> 7.8% (control 58337120
  at 16.6 dB: 73% -> 88%, 25.3% -> 17.5%).  P25 sync losses no worse.  Keep 8.7.  Beverly Police calls of 1 s or
  more fell 720 -> 262, within the control's day-to-day spread but worth watching.  **Armen lowered 58337120 from
  16.6 to 12.5 dB on 12-30 about 08:00** - read after a weekday at that setting.
- **North Hampton:** HydraSDR 3339ADC7 back on LNA 10 / mixer 0 / IF 4 since 12-29 22:30 (no overload in 113
  periods, highest peak -3.3 dBFS; the gain log still calls it "Linearity 9").  RTL 50719417: 29.7 dB is right at
  151.4125 MHz; restart SDRTrunk to put it back there until the build with this fix is installed.

## 2026-12-29 23:05 - Gain Check holds control channels; Zello reconnects before 24 hours - delivered as `logs\ap-14-gaincheck-zello.patch`

- **Not applied or pushed when written.**  Three commits on `e495f18e`.  No version change; still no ap-14 version
  or zip.  Upstream checked 22:42: still `76cf737f`, nothing to sync.
- **Gain Check, control channels hunted during a check.**  Chicago 12-29, HydraSDR 332B9BC7, checks at 14:43 and
  22:06: at the low settings the control channels stopped decoding, hunted through their other frequencies and
  took 68 to 107 s to get back, and they were counted on the wrong frequency meanwhile.  `GainSweep` now sets the
  tuner's channel rotation hold (`TunerController.setChannelRotationHeld`, the one Optimize Gain uses) before the
  first setting and releases it 5 s after the original setting is back.  The frequency hold is not set.
- **Gain Check, "no control channel on the air" and then it counted Cook South Control.**  Chicago, 33729CC7 at
  10 MSPS centred on 770.4438 MHz, Cook South Control on 770.4688.  The estimator leaves out the bins around the
  centre (25 kHz bins, offsets -1, 0, +1), so the channel has no level reading and was never picked.  The
  recommendation was right (decoding decided).  Only the log line changed: it names the channel and says it is
  next to the tuner's centre frequency.  `TunerNoiseFloorEstimator.isAtCenter`, `GainSweep.referenceNote`.  The
  result text for a tuner with no continuously decoding channel still says "no control channel on the air".
- **Zello's answer on the 24-hour close (Antwan, 12-29):** automatic, every Channel API connection, Work and
  consumer, fixed, close code 1006; all seven examples are in their logs.  Rockport MA Police was about 3 minutes
  later on their side - check that computer's clock.  Their advice: at about 23 hours wait for a quiet moment,
  close, log on again; close the old connection before the new logon; spread the channels and keep to 9 new
  connections a minute; keep the automatic reconnect.
- **Zello planned reconnect** (`AbstractZelloBroadcaster.plannedReconnectIfDue`, rules in
  `ZelloProtocolUtil.isPlannedReconnectDue`): each connection picks an age between 23 h and 23 h 20 min; from then,
  checked every 5 s, it is renewed once the channel has had no audio for 30 s; from 23 h 50 min in the first gap
  between transmissions.  The old socket gets a close, 2 s, then `abort()`, then the new connection.  At most 4 of
  the 9 connections a minute go to planned reconnects (any free one when urgent), and none is started without a
  free slot, since the channel is down until the new connection is up (about 3 s).  A close or error of the retired
  socket is ignored.  Log: "Zello connection is ... old - reconnecting now", `ZELLO INCIDENT planned_reconnect`,
  then the usual `reconnected` line.  A transmission that starts in the gap is not streamed, as in any reconnect.
  Per-channel connections only: the shared pool (its checkbox is disabled in the editor) is unchanged.
  **Not run against Zello** - unit tests only; the first real ones will be on machines 23 hours after they start
  the build with this in it.
- **Tests in the workspace:** full suite, 2,735 tests, 0 failed.
- **Fleet, read 12-29:** North Hampton Strafford County Police North/South fixed by LSM.  After a power failure
  North Hampton's tuners came up on other settings: HydraSDR 3339ADC7 Linearity 9 (was Custom LNA 10 / mixer 0 /
  IF 4, not set back), 31460DC7 Linearity 12, RTLs 32.8 dB.  RTL 50719417 (new, the 151 MHz channels) read 54-84%
  of samples at full scale from 12:07 to 18:02 at 32.8 dB, 5-7% before and 0.1-0.8% after a restart, unexplained;
  now 29.7 dB by Gain Check, traces only (worst 0.109%).  The LNA 10 trial (12-28 11:29 to 19:47): no overload in
  100 periods, peaks to -0.3 dBFS, no harm measured, benefit not shown.  Chicago (new, four HydraSDRs): 800 and
  700 MHz healthy; 332B9BC7 Linearity 15, 33729CC7 13 by Gain Check; 357D35C7 overloaded at 22, lowered to 16,
  unread since; UHF needs its own Gain Check.  Audubon 8.7 dB trial still unread.

## 2026-12-29 07:55 - Upstream sync to `76cf737f` delivered as `logs\ap-14-upstream-sync.patch`; DCS channels on inverted codes and 526/645 now open

- **Not applied or pushed when written.**  Ten commits on `19dae38e`: eight upstream commits by
  `git cherry-pick -x` in order, one fork follow-up after the first, and this entry.  No version change; still no
  ap-14 version or zip.
  - `d9c31dcd` #3006 DCS: inverted codes match, and 526/645 channels open.  **Conflict.**  Taken: `DCSCode` (each
    inverted value is now the complement of the normal value; `getEquivalentCodes()`), `AliasList`, `DCSCodeTest`.
    Not taken, as on 12-26: upstream's `DCSDecoder` change and its `DCSDecoderTest` (the fork keeps its own
    decoder, which the NBFM gate's `nbfm/DCSDetector` wraps).
  - Fork follow-up, **DCS: the channel detector takes upstream's shared-stream rule.**  Measured first with a
    generated code stream on the unchanged fork: a channel set to 023 inverted never opened (the detector
    rejected it as 047 normal), and a channel on 526 or 645 never opened (the stream holds both values, so the
    two-in-a-row confirmation never completed).  Upstream's table change alone did not cure either, because the
    fork matches codes in `DCSDetector`.  Now a received code counts as the configured code that shares its
    stream and is reported as that code; a wrong 526/645 stream is rejected as one code.  Normal codes behave as
    before.  New `DCSDetectorTest` (5 tests; 3 of them fail on `19dae38e`).  **Not seen on a real DCS channel** -
    there is still no DCS recording on hand.  Not changed: Hover Listen names a code by its normal number (023
    inverted shows as 047), so a listing written as an inverted code, or as 645 when 526 is named, is not matched
    to the detected code.
  - `5b214d7f` #3007 P25P2 DUID with two bit errors; `1a7e48b9` #3102 Radio Reference import of OpenSky systems;
    `e5554ec2` #3008 P25P2 L3Harris talker alias length; `97e9f748` #3025 NXDN editor talker alias encoding;
    `892bb168` #3033 web server Aliases tab uses Category; `76cf737f` #3111 OpenSky message and parser updates.
    All clean.
  - `2a4a2d89` #3024 JavaFX texture limit.  **Conflict** in `build.gradle`: `-Dprism.maxTextureSize=16384` added
    to the Windows and Linux JVM arguments ahead of the fork's own.
- **Tests in the workspace:** full suite, 2,728 tests, 0 failed.
- **Since the entry below (not yet written up in full):** Denmark day-long trial read 12-28 evening - both HydraSDRs
  better on Sensitivity (35933AC7 at 8, 356539C7 at 7); recommendation to keep them, Armen has not answered.
  Audubon 12.5 dB trial inconclusive (Monday 3-5x busier); RTL 66061443 changed again about 12-28 22:17 (value
  taken to be 8.7 dB, not confirmed), control 58337120 at 16.6.  North Hampton HydraSDR 3339ADC7 at Custom LNA 10 /
  mixer 0 / IF 4 since 12-28 11:26, unread.  Read Audubon and North Hampton from logs sent after 20:00 on 12-29.
  Upstream threads read 12-28: #2948 no reply; #2861 no reply since the rebase; #2771 waits on the "Listen On /
  Listen Off" rename, not yet pushed to `pr-nowplaying-mute`.

## 2026-12-27 22:45 - END OF SESSION.  Wording fixes pushed (`9a555806`); three gain trials running.  Start the next session here.

- **State:** `ap-1.0` = `9a555806` on GitHub (tree `7548f2d56e42337babd72f6cb3d7cc9a738b2c85`): 1.1.0-ap-13 plus the
  wording fixes of the entry below, applied, Windows tests passed, pushed 12-27 21:02.  No ap-14 version or zip yet;
  Armen will take the fixes with the next build.  This entry is a notes-only commit on top
  (`logs\ap-14-docs.patch`).  Level with upstream master `ed2c18fb` as of 12-27 17:28; not checked since.
- **Trials running, all three to be read from logs sent after 20:00 on 12-28.  No Gain Check on these tuners and
  no restarts until then.**
  - **Audubon** (user SDR12, on ap-13 since 12-27 20:09): RTL 66061443 at 12.5 dB since 20:09 (was 15.7), RTL
    58337120 left at 16.6 dB as the control.  Compare with 12-26 / 12-27: overload by tuner, short calls inside
    other channels' transmissions, call counts of the weakest channels.  3 dB may not show against day-to-day
    variation; if unclear, a second day or 8.7 dB.
  - **Denmark** (user "SDR 10", ap-13): HydraSDR 356539C7 at Sensitivity 7 since about 22:40 (was Linearity 8;
    Sensitivity 8 from 21:33).  HydraSDR 35933AC7 at Sensitivity 8 since about 22:40 (was Linearity 9); panel read
    OK, peak -13.7 dBFS.  Compare 35933AC7 with 12-27 at Linearity 9: overload, Saco Valley Fire's short calls
    inside Oxford County Fire transmissions, call counts of its weakest channels.
- **Sensitivity against Linearity, measured on Denmark 356539C7 (two sweeps on 12-27, 18:43 and 22:00, Denmark
  Control):** Linearity 8 (LNA 1, mixer 2, IF 10) 56.8 dB above the noise, sweep peak -10.3 dBFS, 5 minute peaks
  -4.3; Linearity 10 63.0 dB at -2.0, the best clean Linearity setting.  Sensitivity 7 64.3 dB at -13.1; Sensitivity
  8 (LNA 8, mixer 3, IF 4) 65.6 dB at -8.6, 5 minute peaks -2.7, no overload in 27 minutes; 9 and 10 add 0.3 dB;
  overload above 10 on both ladders.  On the Linearity ladder IF 7 to IF 9 bought 0.2 dB and 6 dB of headroom;
  each LNA step bought signal nearly dB for dB.  "First stage up, last stage down" (part 3) is the manufacturer's
  Sensitivity ladder: no table is rewritten, and Gain Check already steps it when the tuner is in that mode.  North
  Hampton's Custom LNA 9 / mixer 0 / IF 4 sits between Sensitivity 8 and 9.  Not tested: a high LNA setting against
  a very strong transmitter (Oxford County Fire, 60 dB, on 35933AC7).  Nothing is changed in the code.
- **Seen in those logs, not fixed:** (1) switching the HydraSDR panel to Custom sets the stages and leaves the
  controller's gain mode as it was, so the gain log wrote "Linearity 1 (LNA 9, mixer 0, IF 4)" for North Hampton's
  Custom setting; (2) a mode change sets the stages one after another, and Denmark peaked at 5.2 dBFS for a moment
  at 21:33 (LNA 8 with IF 10).
- **North Hampton 12-27:** HydraSDR 3339ADC7 was at LNA 0 / mixer 0 / IF 0 from 18:44 to 19:35 (peaks -47 to -49
  dBFS, about 35 dB under its normal level) after the Gain Check attempt of 18:36; back at LNA 9 / mixer 0 / IF 4
  since 19:35 and clean to 22:15.
- **Upstream #2948:** Armen posted the correction withdrawing the noise floor idea, in his own wording, about
  21:17.  Pull requests to the gain optimizer wait for the trial results.
- **Open, in order:** (1) read the three trials; (2) decide from them what Gain Check should do with a tuner in a
  bad half hour, and whether it should try the Sensitivity ladder on HydraSDR / Airspy; (3) the two HydraSDR
  faults above; (4) ap-14 version and build; (5) pull requests to upstream's gain optimizer; (6) fleet rollout,
  Ignore Data Calls first where wanted.
- **Waiting on others:** Dennis on #2861, #2771, #2948; Antwan at Zello Support.

## 2026-12-27 20:35 - ap-13 read on Denmark and North Hampton; wording fixes delivered as `logs\ap-14-gain-wording.patch`

- **State:** `ap-1.0` = `315ba1c6` on GitHub (1.1.0-ap-13 plus the end-of-session notes, tree
  `f7f3a4faffd68252032897fb28cb8fc480f12bc2`).  This patch is one commit on top, toward ap-14; the version is not
  bumped.  Delivered, not yet applied.
- **Denmark under ap-13 (17:33 to 19:22), five checks 58 minutes or more after the start, none applied:** RTL
  97350833 at 0.0 dB told it is at the lowest gain and needs a filter or attenuator (overloaded in 21 of 21 five
  minute periods, 0.2 to 1.1%); HydraSDR 356539C7 keep 8; HydraSDR 35933AC7 recommended 9 (clean in 21 of 21, worst
  peak -1.3 dBFS); RTL 24711130 keep 0.0 dB (peak -1.8 dBFS at its lowest gain, nothing at full scale); RTL
  43819678, now at 465.5875 MHz with one channel, 22.9 dB from 3.7 by the noise floor.  All as expected.  The noise
  floor ceiling fix of ap-12 still has not met its case on a real tuner.
- **North Hampton under ap-13 (from 17:36):** clean start, six tuners, JMBE 3.3.0, no exceptions, no dropped
  samples; HydraSDR 3339ADC7 on Custom LNA 9 / mixer 0 / IF 4 clean in 12 of 12 periods.  Armen switched it to
  Linearity 1 at 18:36 to run a check ("keep 1", transmissions came and went) and has put it back to Custom.  P25
  audio not judged.
- **The transmitter that overloads RTL 97350833 is on 173.7875 MHz,** 49 to 55 dB above the noise.  The log names
  the centre of a 25 kHz bin: 173.7906 with the tuner at 172.83 MHz, and 173.7444 with it at 173.795 MHz, where
  173.7875 falls in the three centre bins the estimator skips.  The earlier "173.7444" was that, not a second
  signal.  Armen: RadioReference lists 173.7875 as Border Patrol Rangeley, NAC 300; not decoded here.
- **Audubon, 12-24 to 12-27 (logs in `logs\audubon_*`):** not shown to be a tuner with no clean setting.  RTL
  66061443: half hours at 1% or more 93% at 22.9 dB (12-24), 25% at 16.6 / 15.7 (12-26, 12-27); the control RTL
  58337120 40% to 25% over the same days (its 12-24 gain was not logged).  16.6 to 15.7 is 0.9 dB and showed
  nothing; nothing below 15.7 was ever tried.  Peaks in the periods counted clean: median -2.2 and -2.8 dBFS, one
  in ten at full scale.  Overload is daytime (25 to 67% of periods 09:00 to 20:00) and comes from many
  transmitters inside each tuner's own band, several of them its own channels at 42 to 57 dB above the noise, so a
  filter can't help there.  **Trial running:** RTL 66061443 at 12.5 dB since 12-27 20:09 (Armen chose 12.5 over
  8.7), RTL 58337120 left at 16.6 as the control, Audubon on ap-13 from the same moment.  Read the log after 12-28
  20:00: overload by tuner, short calls inside other channels' transmissions, call counts of the weakest channels.
- **This patch, four wording faults (Armen approved the text 20:17).**  No recommendation changes.
  - Five minute warning: a trace (under 0.1% in the period, peak at or below 2.0 dBFS, no tuner events) ends "a
    trace: no need to reduce the gain for this alone"; anything more ends "reduce the gain if it can go lower
    (Gain Check in the tuner panel finds a setting); at the lowest gain a filter or attenuator ahead of the tuner
    is the cure".  The trace test moved to `TunerSignalMonitor.Reading.isTrace`; the gain check uses the same one.
  - Strongest signal: read while samples are at full scale (and for 1.5 s after) and the strongest of the period
    kept, for the warning ("strongest signal while overloaded ...") and in the 30 minute history for the check.
    Until now one second was read as the line was written: 20 of 21 Denmark warnings named Cornish Control at 11
    dB.  A channel is said to lose nothing from less gain only when the signal is at least as strong as all of the
    tuner's noise together (`StrongestSignal.canOverload`, 10 log10 of the usable bins: about 20 dB on an RTL, 25
    dB on a HydraSDR at 10 MSPS).  The check names a strong signal that is not one of the tuner's channels too,
    and says nothing about lowering the gain at the lowest setting.
  - "a strong signal is overloading this tuner" is kept for a tuner that overloaded; a clean one with no headroom
    is told its highest peak, and one with under 5 minutes of history that more history is needed.
  - Decoding: the range that decodes fully is given over every setting without overload and the allowed part of
    it separately ("from 0.0 dB to 25.4 dB; the limit above allows only 0.0 dB").
- **Tests:** eight new, from the Denmark lines and sweeps of 12-27 18:32 and 18:37; one expectation changed
  (Denmark 356539C7: "from 1 to 10; the limit above allows 1 to 8").
- **Not run on a real tuner:** all of it.  First check on a machine: an overload warning on Denmark RTL 97350833
  should name about 173.79 MHz in most periods, not Cornish Control.
- **Still open, in order:** the Audubon trial result; upstream #2948 correction, then PRs to the optimizer;
  HydraSDR / Airspy first stage up, last stage down; fleet rollout.

## 2026-12-27 18:00 - End of the first session of 12-27.  `1.1.0-ap-13` built and pushed, running on Denmark and North Hampton.

- **State:** `ap-1.0` = `85301fec` on GitHub (1.1.0-ap-13, tree `ae7ca02c57fee0b4bb999d1468234cab4bdb1130`),
  applied, tested on the Windows PC, zip built 17:32 in `sdrtrunk-ap-versions\v1.1.0-ap-13`.  This entry is a
  notes-only commit on top (`logs\ap-13-docs.patch`).  The fork is level with upstream master `ed2c18fb`
  (checked 12-27 17:28).  Shared files that differ from upstream: 187 with tests, 163 under `src/main`.
- **Builds of 12-27:** ap-10 pushed 08:10 (tuner gain in the log).  ap-11: Gain Check no lower than the overload
  needs.  ap-12: a transmission during the check no longer pushes the ceiling down; full decoding no longer
  lowers a gain that measures better; upstream sync `48250402..ed2c18fb` (16 commits; #2884, the fork's own
  Type II noise reduction, was merged upstream that morning and adds nothing here).  ap-13: a trace of overload
  (under 0.1% of samples, peak at or below 2.0 dBFS) keeps the setting; "needs at least"; thin history is said;
  the lowest setting is told so.
- **Where each machine is:** Denmark on ap-13 since about 17:34 (ap-11 from 09:49, ap-10 10:41 to 11:41 for
  comparison, ap-12 from 16:09).  North Hampton on ap-13 since about 17:37 (ap-10 before).  Audubon on ap-10.
  Somerville still on ap-6 with JMBE 3.1.0 as far as known.  The rest not moved this session; Armen will move
  other systems after the Denmark test.
- **Denmark settings at the end:** HydraSDR 35933AC7 Linearity 9 (was 15 in the morning, then 13, 10); clean at
  9 (0 of 11 five minute periods).  HydraSDR 356539C7 Linearity 8, never clipped, carries Denmark Control and
  Waterboro Control.  RTL 24711130 0.0 dB (Woodstock Control).  RTL 97350833 0.0 dB at 172.83 MHz (Cornish
  Control): clips in every period from 173.7444 MHz, 54 dB above the noise, which Armen needs for MSCommNet; an
  attenuator may follow.  RTL 43819678 3.7 dB.
- **Proven on a real tuner:** part 1 (Denmark 10:31: 13 where the ap-10 logic gives 4) and the decoding fix
  (Denmark 16:57 on ap-12: keep 8).  **Not yet run on a real tuner:** the noise floor ceiling fix (no overload
  since) and everything in ap-13.  First thing to read next session: Gain Check runs on Denmark under ap-13,
  taken 30 minutes or more after its start - RTL 97350833 should be told it is at the lowest gain; 356539C7
  keep 8; 35933AC7 stay at 9.
- **North Hampton:** its working HydraSDR is on Custom gain (LNA 9, mixer 0, IF 4; 0 of 240 periods clipped on
  ap-10), and Gain Check does not run in Custom mode.  Read its log for a clean start after the sync (two
  HydraSDR files changed upstream, #2981) and for P25 audio as before.
- **Open, in the order I would take them:** (1) a tuner with no clean setting - the two RTLs at Audubon are under
  0.1% about half the time and a check in a bad half hour still steps them down; idea: watch the noise floor
  continuously, or remember how the previous setting did; not started, not asked for.  Until then no Gain Check
  on those two.  (2) The 5 minute log line still ends "reduce the gain" for a trace.  (3) Upstream: a short
  correction on #2948 withdrawing the noise floor idea, text for Armen to approve; then PRs to upstream's gain
  optimizer; removing the fork's Gain Check is the long-term goal.  (4) Part 3 of the 12-27 plan (HydraSDR /
  Airspy first stage up, last stage down) - Denmark's Linearity 13 is LNA 9 / mixer 0, 10 is LNA 5 / mixer 0, 9
  is LNA 3 / mixer 0; not started.  (5) Fleet rollout of ap-13; set Ignore Data Calls on P25 trunked channels
  first where a traffic channel for Harris data is not wanted.
- **Waiting on others:** Dennis on #2861 (Hover Listen), #2771 (Mute/Unmute), #2948; Antwan at Zello Support.
- **Not looked at:** Audubon's two "No Tuner Available" channels (Wilmington Fire 154.2875, Atlantic Amb 4
  152.2850); North Hampton's second HydraSDR at Linearity 14 with no channels; whether a fork change made the
  FADE label appear more often; the options PR to upstream; #2627 best-copy.

## 2026-12-27 17:35 - `1.1.0-ap-13` delivered as `logs\ap-1.1.0-ap-13.patch`: version and notes

- **State:** `ap-1.0` = `fe0f8f1c` on GitHub (ap-12 plus Gain Check part 2 of the entry below, applied, tested on
  the Windows PC and pushed 12-27 17:23; tree `4b47bcbe7e9d2deeb91ba428064e6b2276ede0f5`).  This patch is one
  commit on top: `projectVersion=1.1.0-ap-13`, the CHANGELOG entry and this entry.  Delivered, not yet applied; no
  ap-13 zip exists yet.  Upstream master is still `ed2c18fb` (checked 17:28), so nothing to sync.
- **ap-12 on Denmark (from 16:09), checks at 16:34 to 17:04:** HydraSDR 356539C7 at 8 was told to keep 8, with the
  new sentence (51.4 dB at 4 against 56.3 dB at 8) - the decoding fix works on a real tuner.  HydraSDR 35933AC7,
  which Armen set to 9: recommended 9; 0 of 11 five minute periods clipped, peaks about -7 dBFS.  The ceiling fix
  was not exercised (no overload).  RTL 24711130: keep 0.0 dB.
- **Denmark RTL 97350833 at 0.0 dB, 172.83 MHz, Cornish Control:** clips in every period since the frequency
  changes (0.3 to 11% of samples) from a transmitter at 173.7444 MHz, about 54 dB above the noise; Cornish
  Control drops from 23 messages a second to 7 to 16 while it is keyed.  Armen needs 173.74 for MSCommNet, so it
  stays in the passband; he may add an attenuator.  Gain can't fix it.

## 2026-12-27 17:05 - ap-12 built and on Denmark; Gain Check part 2 delivered as `logs\ap-13-gain-trace.patch`

- **State:** `ap-1.0` = `f4f3d39c` on GitHub (1.1.0-ap-12, tree `2238d6112654a6731072ff3e333486e023dde44b`): the
  17 commits of the entry below applied, Windows tests passed, zip built and pushed 12-27 16:04.  ap-12 has run on
  Denmark since about 16:10.  This patch is one commit on top, toward ap-13; the version is not bumped.
  Delivered, not yet applied.
- **Measured first (Armen approved 0.1% after seeing it):** share of samples at full scale over any 30 minutes.
  Where lower gain helped: Denmark 35933AC7 at 15 typically 21%, at 13 10%; Audubon RTL 66061443 at 22.9 7%;
  North Hampton HydraSDR at 13 1.2%.  Where it didn't or wasn't tried: Audubon RTLs at 16.6 and 15.7 typically
  0.01 to 0.09% but 2.6 to 8% in their worst half hour; Denmark 35933AC7 at 10 0.03 to 0.05%; Denmark RTL
  24711130 at 0.0 dB at most 0.10%.
- **What the overload did at Denmark:** the transmitter is Oxford County Fire (154.0700), one of 35933AC7's own
  channels, 60 dB above the noise.  At 13 all 20 Saco Valley Fire calls fell inside an Oxford County Fire
  transmission and 17 were under a second (at 15: 4 of 6) - overload products.  At 10: none in 54 transmissions,
  and the other channels' calls were no shorter in the 5 periods with clipping (1 of 32 under a second) than in
  the 10 without (4 of 64).  Analog channels only; nothing measured between 0.05% and 1%.
- **The change (`GainSweep.isTraceOverload`):** overload in the history under 0.1% of samples, with a peak at or
  below 2.0 dBFS and no overload reported by the tuner itself, is a trace.  The tuner's own setting stays the
  highest allowed and is kept unless the check measured that a lower one does as well.  The peak limit is there
  because a clipping HydraSDR or Airspy converter can show 0.000% (ap-22); the harmless peaks were 0.3 to 1.8.
  Also: "needs at least" in place of "needs about", with a sentence that the peak was cut off and what to do
  if the overload continues; a history under 25 minutes without overload is said to be thin, and under 5 minutes
  the check says it can't tell; the lowest setting is no longer told that every lower setting overloaded.
- **Recorded checks that moved:** Denmark 35933AC7 at 10 (14:38): 8 becomes keep 10.  Denmark 2026-11-23 07:23
  (peak 0.1 dBFS, 0.000%): 10 becomes keep 11.  No other.  Workspace: 2,690 tests, 0 failed.
- **What it doesn't do:** a tuner with no clean setting (Audubon) is under 0.1% about half the time; a check run
  in a bad half hour still steps it down.  One check can't tell a burst that lower gain cures from one too strong
  for any setting.  Idea for that, not started: watch the noise floor continuously (a rise when a transmitter
  keys, at low gain, means the overload is ahead of the tuner), or remember how the previous setting did.
- **Not changed:** the 5 minute log line still ends "reduce the gain" for a trace.

## 2026-12-27 16:15 - `1.1.0-ap-12` delivered as `logs\ap-1.1.0-ap-12.patch`: upstream sync to `ed2c18fb` and version

- **State:** `ap-1.0` = `817333f7` on GitHub (ap-11 plus both Gain Check fixes, applied, tested on the Windows PC
  and pushed 12-27 15:25; tree `236e9c19f57e122a57e2411a7d2073abf30e15e0`).  This patch is 17 commits on top: 15
  upstream commits in order with their authors kept, one fork commit (Type II settings in upstream's order) and
  the version commit.  Delivered, not yet applied; no ap-12 zip exists yet.
- **Upstream:** `48250402..ed2c18fb`, 16 commits, all dated 12-27.  Fifteen are applied.  #2884 (Type II noise
  reduction, the fork's own feature merged upstream) adds nothing: every line it adds was already in the fork.
  Its automatic merge duplicated the noise reduction setting in `DecodeConfigMotorolaTypeII`; that file was put
  back and the commit skipped.
- **Resolved by hand:** #2859 `FrequencyController` (upstream's copy-on-write list; file now identical to
  upstream) and `FrequencyControllerTest` (both sides added a class of that name; upstream's plus the fork's
  test); #2932 `TalkerAliasAutoAdderTest` (upstream's version; same fix as the fork's).  The rest merged without
  conflict.  Every file upstream changed that the fork had also changed was compared with upstream before and
  after: none moved further from upstream.
- **Checks:** workspace full suite 2,685 tests, 0 failed (131 more than before, upstream's).  Shared files that
  differ from upstream: 187 before and after (this count includes tests; 163 under `src/main`).
- **Not looked at:** upstream's own test for the Type II noise reduction setting and the fork's equivalent both
  stay as they are; `NoiseReduction`'s comment keeps the fork's wording (the fork also uses it for AM).
- **Denmark next:** install ap-12, let it run 30 minutes or more, run Gain Check on both HydraSDRs.  Expected from
  the recorded sweeps: 356539C7 keeps 8; 35933AC7 depends on what is on the air.

## 2026-12-27 15:25 - Gain Check: full decoding no longer lowers a gain that measures better; `logs\ap-12-gain-decode-snr.patch`

- **State:** `ap-1.0` = `92988016` on GitHub (ap-11 plus the ceiling fix of the entry below, applied, tested on the
  Windows PC and pushed 12-27 14:48; tree `fdaa7fcbb8796db083bbee97dfb0800071700d09`).  This patch is one commit
  on top, toward ap-12; the version is not bumped.  Delivered, not yet applied.  Denmark runs ap-11.
- **Denmark since the entry below:** HydraSDR 35933AC7 at 10 from 13:27: 5 of 15 five minute periods with a trace
  of clipping (worst 0.11% of samples, peaks to 1.8 dBFS; typical peak -3.5), none over 1%, against 26 of 26 at
  13.  The 14:38 check (ap-11, a quiet sweep) said 8: the peak needs 4.5 dB less, 9 is 3.3 dB down and 8 is 7.5.
  The ceiling fix doesn't change that one.  Suggested 9 to Armen as the middle; his choice.  HydraSDR 356539C7 at
  8: 0 of 41 periods clipped, and a third check said 4.
- **Fault fixed here:** with a control channel that decodes fully over a range of settings, decoding can't tell
  them apart and the noise floor rule chose within the range - on 356539C7, 4, though the check measured the
  control channel 56.8 dB above the noise at 8 and 51.3 to 51.4 dB at 4 in three checks.  Now, where decoding is
  full at the tuner's own setting and the noise floor setting is below it, the recommendation goes down only as
  far as the measured signal-to-noise ratio stays within 1.5 dB of the tuner's own setting's
  (`GainSweep.lowestAsGoodAsOwn`; the control channel's ratio, or the steady signals' when both settings measured
  the same ones; with neither measured, nothing changes).  It never raises a recommendation above the tuner's
  setting.  Both recorded 356539C7 sweeps now give 8.
- **Recorded sweeps that moved:** none of the older ones.  Summit 800 stays 8 (8 is 1.5 dB short of 10, inside the
  tolerance), Cambridge stays 28.0 dB (0.8 dB short of 29.7), Paxton and Monson don't reach the rule (own setting
  overloaded; recommendation above own).  Workspace: 2,554 tests, 0 failed.
- **History to keep in mind:** 1.1.0-ap-4 let the control channel's signal-to-noise ratio pick the setting and it
  took Cambridge to 36.4 dB, near full scale; ap-5 put the noise floor in charge inside the decoding range.  This
  change does not bring ap-4 back: it only limits how far *below* the tuner's own setting the choice goes.
- **Still open:** a clipped history peak gives only the least reduction needed; no warning of thin history after
  a restart; wrong sentence at the lowest RTL setting; part 2 (occasional overload - Audubon, and now 35933AC7 at
  10); upstream sync (master `dbd2ded8`).

## 2026-12-27 13:50 - Denmark on ap-11; Gain Check ceiling fix delivered as `logs\ap-12-gain-ceiling-noise.patch`

- **State:** `ap-1.0` = `464c7081` on GitHub (1.1.0-ap-11, tree `ff451f13c89d97c77695d4434d7185358298febe`), zip built.
  This patch is one commit on top, toward ap-12; the version is not bumped.  Delivered, not yet applied.
- **Denmark, 12-27 (ap-11, then ap-10 from 10:41, ap-11 again from 11:41):** HydraSDR 35933AC7 has no control
  channel and overloads in bursts.  At Linearity 15 all 8 five minute periods clipped (8.5% to 35.7% of samples at
  full scale); at 13, all 26 (typically 7%).  Checks: at 15 with 30 minutes of history ap-11 said 13 (the ap-10
  logic on the same sweep: 4); at 15 just after a restart ap-10 said keep 15 (no history); at 13 ap-10 said 4 and
  ap-11 said 7.  Armen set it to 10 at about 13:25.  HydraSDR 356539C7 (Denmark Control, Waterboro Control) at 8:
  0 of 26 periods clipped; both versions said 4.  RTL 24711130 (Woodstock Control) at 0.0 dB: keep.
- **Fault fixed here:** how far down a setting is was taken from the peaks of the two sweep steps.  A transmitter
  59 dB above the noise was on the air while 8 to 12 were measured and off at 13, so those read louder than 13,
  were passed over as flukes, and the first setting far enough down was 7.  Now, when a lower setting's peak is no
  lower, the noise floor is compared instead (not for a setting that overloaded during the check).  The two
  Denmark sweeps at 13 give 10; with that transmitter on the air 10 peaked 3.9 and 4.1 dB below full scale.  The
  10:31 sweep still gives 13, and every older recorded sweep is unchanged.  Workspace: 2,552 tests, 0 failed.
- **Known and not changed:** when the converter clipped, the history's peak is a floor on the true peak, so the
  setting found is the least reduction needed (15 to 13 was not enough).  On 356539C7 the check says 4 where its
  own table has the control channel 56.8 dB above the noise at 8 and 50.9 dB at 4: decoding is full from 1 to 8,
  so the noise floor rule decides.  That is the next fault to look at, with Armen's go-ahead.  A check just after
  a restart has no history and says so only in passing.  The RTL message "every lower setting overloaded" is
  wrong at the lowest setting.
- **Upstream:** master is `dbd2ded8` (six commits since `48250402`, all 12-27).  #2884 (Type II noise reduction)
  was merged 12-27 08:47; Dennis thanked Armen by email, no reply needed.  Sync waits until the Denmark work is
  done.

## 2026-12-27 09:50 - `1.1.0-ap-11` delivered as `logs\ap-1.1.0-ap-11.patch`: version and notes

- **State:** `ap-1.0` = `746cc590` on GitHub (tree `d1c24186eb319afeaf4dc5f46dce8b4f1f6ceb21`): ap-10 plus the
  Gain Check change of the entry below, applied, tested on the Windows PC and pushed 12-27 09:35.  This patch is
  one commit on top: `projectVersion=1.1.0-ap-11`, the CHANGELOG entry and this entry.  Delivered and not yet
  applied; no ap-11 zip exists yet.  Audubon and North Hampton run ap-10.
- **Why now and not after part 2 (Armen asked):** part 1 stands alone, and Denmark is about to be set up, where
  the old logic sent the HydraSDR too low once before.  Part 2 goes in a later build.  Until it exists, don't run
  Gain Check on the two Audubon RTLs.
- **Plan for Denmark (agreed in outline 12-27):** note the HydraSDR's gain as it is; install ap-11; let it run half
  an hour or more; run a Gain Check on the HydraSDR; do not apply the result; send the log.  This is the first
  live run of the new rule, and a second recorded sweep to replay.

## 2026-12-27 09:40 - ap-10 running on Audubon and North Hampton; first Gain Check change toward ap-11 delivered as `logs\ap-11-gain-ceiling.patch`

- **State:** `ap-1.0` = `beba66a8` on GitHub (1.1.0-ap-10, tree `eef2558402d0bfcec0e342f4366fc971d58924bb`), zip in
  `sdrtrunk-ap-versions\v1.1.0-ap-10`.  Running on Audubon since 12-26 20:21:33 and North Hampton since 12-26
  20:26:28.  The gain log works on real tuners: `gain:` lines 32 to 35 s after start for both RTLs, the RSP1B and
  the HydraSDR, and `, gain ...` on the five-minute lines.  North Hampton has a second HydraSDR
  `36B463DC-31460DC7` at Linearity 14 that carries no channels.  This patch is one commit on `beba66a8`,
  delivered and not yet applied; the version is still 1.1.0-ap-10.
- **Gain Check, part 1 of 3 (Armen 12-27: "start part 1"):** when overload at the tuner's own setting set the
  highest setting allowed, `GainSweep.recommend` no longer goes below it on the noise floor rule alone.  It
  recommends that ceiling unless a steady signal was measured at the ceiling too (then the signal-to-noise rule
  decides, as before).  One block before the quiet-history rule, flag `overloadCeiling`.  Without overload history
  nothing changes.
  - Evidence: North Hampton 12-24 11:28, HydraSDR `3339ADC7` at Linearity 13 (7.4% at full scale, peak 2.3 dBFS):
    ceiling 11, steady signals at 2 to 6 only, old logic 4 (Raymond Police played nothing), new logic 11 (729 of
    729 LDUs at 11 by hand).  The sweep table is in the log after the recommendation line and is now the fixture
    `NORTH_HAMPTON_RF_ONE` in `GainSweepTest`, replayed: old 4, new 11.
  - No other recorded sweep changes: the 40 existing Gain Check tests (Summit, Paxton, Monson, Somerville,
    Cambridge, Daly, Denmark) pass unchanged.  Full suite 2,548, 0 failed.
  - Also in `GainSweepTest`: `sweepOnASimulatedTunerFindsTheSettingBeforeOverload` sets `glass.platform` to
    Headless before starting the toolkit, like the other tests.  Without it, on a machine with no display, the
    test failed when it was the first to start the toolkit and the rest of the run hung (seen in the workspace
    when Gradle ran the class first).  The Windows PC has a display and was never affected.
- **Parts 2 and 3, not started:** (2) say so and hold the setting when the overload is occasional bursts with no
  clean setting - Audubon; needs a threshold set from the Audubon logs and shown to Armen first.  (3) HydraSDR /
  Airspy first stage up, last stage down - wait for a second site (Denmark, by hand).  After part 1 is proven on
  a machine: a short correction on upstream #2948 withdrawing the noise floor idea, text for Armen to approve.
- **Trial results read 12-27 (logs through 07:43):**
  - Audubon RTL `66061443`, 15.7 against 16.6: no measurable difference.  Overnight windows with any clipping 29%
    -> 17%, over 1% 4% -> 9%; the unchanged RTL `58337120` moved the same way (25% -> 17%, 1% -> 7%).  Swampscott
    short calls 2 of 21 against 2 of 22.  Use an unchanged tuner as the control in any gain trial.
  - North Hampton HydraSDR at Custom LNA 9 / mixer 0 / IF 4: 0 clipped windows of 240 since 12-26 11:32,
    including 07:00-07:43 on 12-27 where setting 11 clipped 3 of 8 on 12-26.  Voice LDUs played with none dropped.
- **P25 sync loss and FADE, settled 12-27:** the fork's `sync losses` counter counts every end of transmission on
  a conventional channel, so it does not measure fades; per-thousand-syncs comparisons made from it are withdrawn
  (Newmarket Police).  The FADE state in the channel list is a timer - 1.2 s with nothing decoded on a
  conventional channel - and follows every transmission; it does not tell a terminator from a lost signal.
  Estimate from North Hampton's radio IDs: the same radio back within 1 s of its last call in 70 of 6,124 calls
  (1.1%, Portsmouth Police 2.6%), an upper limit for recovered mid-call breaks.  Armen: not worth pursuing unless
  fade can be reduced; counting terminators against cut-off transmissions was offered and not taken up.

## 2026-12-26 18:55 - `1.1.0-ap-10` delivered as `logs\ap-1.1.0-ap-10.patch`: version and notes; gain trials running

- **State:** `ap-1.0` = `f5d1fae2` on GitHub (tree `22a69e34d9b21bc19f2a0c077b0174a65bb827eb`): ap-9 plus the seven
  ap-10 commits listed in the entry below, each applied, tested on the Windows PC and pushed on 12-26.  This patch
  is one commit on top: `projectVersion=1.1.0-ap-10`, the CHANGELOG entry and this entry.  Delivered and not yet
  applied; no ap-10 zip exists yet.  ap-9 was built but never installed on a machine.
- **ap-10 in one line each:** EDACS alias formats listed once; line endings as upstream's; `RadioFormat`,
  `TalkgroupFormat`, `NXDNConfigurationEditor` as upstream's; tone squelch code in upstream's packages; tuner gain
  in the log; Gain Check timing test limit 23.0 s.  Only the gain log is visible at a site.
- **First check of ap-10 on a machine:** a `Tuner [...] gain: ...` line for every tuner within a minute of start,
  and `, gain ...` at the end of the five-minute `TunerSignalMonitor` lines.  The gain log has not run against a
  real tuner.  Turn on Ignore Data Calls on P25 trunked channels first (ap-9's HVD traffic channel).
- **Trials running, logs wanted 12-27 evening:**
  - Audubon RTL `66061443` at 15.7 since 12-26 17:47 (was 16.6 since 12-25).  Compare with 12-26 at 16.6: 43% of
    five-minute windows with any clipping, 14% over 1%, worst 15.5%; Swampscott Police 117 calls, 27 under 1 s,
    all 27 in clipped windows; and per-channel call counts for a weak channel losing traffic.  At 22.9 (12-24):
    94% of windows clipped, 77% over 1%, worst 34.3%; Swampscott 913 calls, 330 under 1 s.  The second RTL
    `58337120` is also at 16.6 and barely improved (16% of windows over 1%).
  - North Hampton HydraSDR at Custom LNA 9 / mixer 0 / IF 4 since 12-26 11:32: 0 of 70 windows clipped, typical
    peak -14.1 dBFS (setting 11: 4 of 92, -15.2; LNA 9 / IF 8: 11 of 45, worst 25.1%, -5.0), Raymond Police 1,960
    voice LDUs played and none dropped.  Afternoon only: a morning (07:00-11:30) is needed to compare with 11.
- **Corrections of 12-26:** 16.6 at Audubon is not clean over a day (the 12-25 claim came from a few minutes of
  recording); its setting survived the restart, there is no start-up bug.  Judge a gain setting on a full day of
  five-minute lines.
- **On hold until those logs:** any change to Gain Check itself (highest setting that clears the overload when no
  steady signal; lowering HydraSDR/Airspy by the IF stage first; declining on thin evidence), then the follow-up
  on upstream #2948 and PRs to upstream's gain optimizer.
- **Differences from upstream master `48250402`:** 160 shared files, all real fork features or the four tone files
  kept on purpose (`CTCSSCode`, `DCSDecoder`, `DCSMessage`, `CTCSSMessage`).

## 2026-12-26 15:10 - ap-9 pushed as `b09f02d6`; first two tidy commits toward ap-10 delivered as `logs\ap-10-tidy-1.patch`

- **State:** `ap-1.0` = `b09f02d6` on GitHub: 1.1.0-ap-9, applied 12-26 12:52, with `ap-1.1.0-ap-9a.patch` (the talker
  alias test) on top; Windows `.\gradlew test` and `.\gradlew runtimeZipWindows` both successful; zip archived in
  `sdrtrunk-ap-versions\v1.1.0-ap-9`.  Not installed on a machine yet.  The entry below was written before that and
  says "delivered and not yet applied".
- **For the machines:** Armen starts SDRTrunk by hand, so the launch script pause only keeps an error on screen.
  MSCommNet (Maine) is a Harris system; Denmark and North Hampton will follow it later, and Ignore Data Calls goes
  on that control channel when it is added.  Nashua (Summit 800) is P25 Phase I with WACN BEE00, maker not
  confirmed.  MBTA is EDACS and is not touched by the HVD change.
- **Toward ap-10, asked for by Armen 12-26 14:35, two commits, no version change yet:**
  (1) the four alias identifier editors no longer list EDACS formats twice (the second pair was left from the
  fork's own EDACS decoder and was never reached); the four files are now upstream's.
  (2) Unix line endings on `Alias`, `BroadcastConfiguration`, `BroadcastFactory`, `BroadcastServerType`,
  `ChannelMetadataModel`, `IIRBiQuadraticFilter`, `CSBKMessageFactory`, `NBFMDecoderState` and `ComplexSamples`,
  which upstream keeps with Unix line endings; a stray carriage return at the end of `IIRBiQuadraticFilter` and
  of `P25TrafficChannelManager` removed.  Checked byte for byte: nothing else changes.  `gradlew.bat` is CRLF
  upstream too and is left.  24 fork-only files with CRLF have no upstream copy and are left.
- **Result:** the fork differs from upstream master `48250402` in 164 shared files, down from 169.
- **Pushed 12-26 14:57 as `80df692d`** (tree `5803f46be56bad5119e31bde06e9ba054fb9d20c`, Windows tests passed).
- **Three more leftovers, 12-26 15:15, `logs\ap-10-tidy-2.patch`:** `RadioFormat` and `TalkgroupFormat` had the EDACS
  case of their protocol switch in a different place from upstream's (each case returns, so the order has no
  effect); `NXDNConfigurationEditor` imported `DecodeConfigJMBE` without using it.  All three are now upstream's.
  Shared files that differ from upstream: 161.
- **Tidy 2 pushed 12-26 15:27 as `8b8bb86b`** (tree `a4c3fd42859cf3380c8cb5003819b4177c79219b`, Windows tests passed).
- **Tone squelch code moved to upstream's packages, 12-26 17:10, `logs\ap-10-tone-packages.patch`** (Armen: "yes write
  the move as planned").  `module/decode/ctcss` -> `module/decode/squelch/ctcss` (`CTCSSAuxDecoder`, `CTCSSCode`,
  `CTCSSDecoderState`, `CTCSSMessage`) and `module/decode/dcs` -> `module/decode/squelch/dcs` (`DCSCode`, `DCSDecoder`,
  `DCSDecoderState`, `DCSMessage`, `DCSMessageFilter`).  Twenty other program files and two tests change import
  lines only; `CandidateFactory`'s two DCS imports sit where upstream has them.  No logic line changed.
  - Now the same as upstream's: `DCSCode`, `DCSDecoderState`, `DCSMessageFilter` (its copyright year taken), `Dcs`,
    `DcsEditor`, `RadioReferenceTone`, `CTCSSIdentifier`, `DCSIdentifier`.
  - Same path as upstream's, still the fork's own, on purpose: `CTCSSCode` (the fork's code names - `TONE_3B` for
    131.8 Hz, upstream `TONE_1318` - are what playlists store; an older build reading upstream's name would drop the
    tone filter silently), `DCSDecoder` (upstream's pre-#2425 decoder, which the NBFM gate's `DCSDetector` wraps;
    upstream's has twice the slope threshold and its own muting), `DCSMessage`, `CTCSSMessage`.  Armen, 12-26: keep
    the fork's names and detectors.  The fork's `nbfm/CTCSSDetector` and `nbfm/DCSDetector` did not move; upstream's
    `squelch/ctcss/CTCSSDetector`, `SquelchDecoderConfig`, `SquelchCodeState` and `DCSEncode` are still not in the fork.
  - Shared files that differ from upstream: 160 (five fewer by imports, four more because the four files above now
    have an upstream file at the same path).
  - Checked: full tests 2,529, 0 failed.  Replay before and after through a temporary test (kept outside the repo,
    `TmpToneReplayTest`): 749 s of Swampscott Police audio (PL 131.8, demodulated from the 12-25 recording) through
    the CTCSS detector with target 131.8, target 100.0 and all codes, and through `CTCSSAuxDecoder`; a made-up DCS
    signal (023, 754, inverted 023, 411) through `DCSDecoder` and `DCSDetector`.  6,618 output lines, the same before
    and after apart from the package in 123 class names.  There is no real DCS recording on hand.
- **Tone package move pushed 12-26 17:18 as `7307ee0a`** (tree `b0db2ccbd077ef49d7cb11869355a7d45e8b8c28`, Windows tests passed).
- **Each tuner's gain in the log, 12-26 18:25, `logs\ap-10-gain-log.patch`** (Armen: yes).  Why: the Audubon and
  North Hampton logs of 12-24 to 12-26 could not say what gain a tuner ran at, and a day's file often has no
  start-up in it.
  - `TunerController.getGainDescription()`: the gain ladder's current step by default; own wording in
    `RTL2832TunerController` (`16.6 dB`, `automatic (tuner AGC)`), `HydraSdrTunerController` and
    `AirspyTunerController` (`Linearity 11 (LNA 6, mixer 1, IF 10)`, `Custom (LNA 9, mixer 0, IF 4)`),
    `RspTunerController` (`LNA state 3, IF gain reduction 40 dB, IF AGC off`) and `AirspyHfTunerController`.
  - `manager/TunerGainLog`, started and stopped by `TunerManager` beside `TunerChannelLog`: every 30 s reads each
    running tuner's description, logs `Tuner [name] gain: ...` the first time and `gain changed from ... to ...`
    after, and hands it to the tuner's `TunerSignalMonitor`.  Skipped while a Gain Check is stepping
    (`isIntensive()`), so only the setting it leaves is logged.  Polling catches every way a gain can change.
  - `TunerSignalMonitor`: both five-minute lines (DEBUG signal level, WARN overload) now end the reading with
    `, gain <description>` (before ` - reduce the gain`).  The monitor uses the string it was handed and never
    asks the tuner from the sample thread.
  - RSP: `ControlRsp` remembers the IF AGC mode it applied (`getAppliedAgcMode()`, default null in `IControlRsp`);
    the existing `getAgcMode()` reads the device and is not used by the log.
  - Tests: 17 new (`TunerGainLogTest`, `RtlGainDescriptionTest`, `HydraSdrGainDescriptionTest`,
    `AirspyGainDescriptionTest`, `RspGainDescriptionTest`, one in `TunerSignalMonitorTest`); full suite 2,546, 0
    failed.  Not run against a real tuner: first check on a fleet PC is the `gain:` line within a minute of start.
  - Log scripts that parse the five-minute lines must allow the new `, gain ...` part.
- **Gain log pushed 12-26 18:17 as `6e7c1dad`** (tree `3d2a27bfdd5f011f8409d7dbd33cdafe51410b78`, Windows tests passed).
- **Gain Check timing test limit 22.0 s -> 23.0 s, 12-26 18:30, `logs\ap-10-test-limit.patch`** (Armen: "fix the test
  limit").  Test only; Gain Check itself is unchanged and its redesign still waits for the North Hampton and
  Audubon logs.  Phases timed three times in the workspace, within 50 ms of each other: 1.5 s finding the channels
  to count, three counted settings of 4.5 s, two uncounted of 3.0 s, 0.2 s around the check = 21.3 s (21.2 by
  design).  The Windows PC measures 21.5 to 21.7 because each 100 ms wait overshoots.  With the call still counted
  the test would take 24.0 s, so the limit sits midway.  Nothing in Gain Check is slow.

## 2026-12-26 12:40 - `1.1.0-ap-9` delivered as `logs\ap-1.1.0-ap-9.patch`: upstream sync to `48250402`; ap-8 in the field; overload and gain findings

- **State:** `ap-1.0` = `51cb8751` on GitHub (1.1.0-ap-8, pushed 12-24 00:45).  ap-8 runs on North Hampton since
  12-24 07:18 and on Audubon since 12-24 23:37; no errors from it in either log.  Somerville is still on ap-6 with
  JMBE 3.1.0.  ap-9 is a patch of 12 commits on `51cb8751`, delivered and not yet applied, built or run anywhere.
- **ap-9 contents:** the Gain Check test limit (22.0 s for 21.5 s in `GainSweepDecodeTest`, queued 12-24); ten
  upstream commits by `git cherry-pick -x` in order: `522c8430` #3068 P25 HVD decoder, `b212ac70` #3070 EDACS
  Standard / Networked addressing and narrowband, `33db3234` #3072 HVD channel grants, `00a5e99a` #3074 iDEN
  detector, `c0d5cdcc` #3076 OpenSky detector, `0f03d5fe` #3085 dual-use P25 traffic channels, `e37387eb` #3087
  OpenSky decoder, `84b04900` #3091 Windows launch script pause, `224c1d0b` #2627 Thinline Radio Core stream,
  `48250402` #3093 HVD enhancements; then the version and notes commit.
- **Conflicts, all resolved keeping both sides:** `DecoderFactory` (imports, the fork's `highPassFilter`, the EDACS
  copy of trunked voice settings); `EDACSConfigurationEditor` (upstream's Addressing and Control Channel rows are 4
  and 5, the fork's trunked voice settings start at row 6); `RadioReferenceDecoder` (import);
  `EDACSTrafficChannelManager` (the fork's `getIgnoreReason`, upstream's `processDataCall` / `endDataCall`);
  `EDACSChannelFilterTest` (the fork's null filter for analog traffic, upstream's `getChannelFilter(SignalRate)`);
  `BroadcastConfiguration`, `BroadcastFactory`, `BroadcastServerType`, `BroadcastModel` (Code 3 Stream kept next to
  `THINLINE_RADIO_CORE`); `ChannelProcessingManager` (the fork's `getProcessingChains`, upstream's health report
  methods); `ChannelMetadataView` (imports); `P25TrafficChannelManager` (field); `P25P1DecoderState` (imports).
- **Line endings:** `BroadcastConfiguration`, `BroadcastFactory` and `BroadcastServerType` are CRLF in the fork and
  LF upstream, so #2627 and #3093 were picked with `-Xignore-space-at-eol`; the three files are still all CRLF.
- **Fitted in the version commit:** `ThinlineRadioCoreBroadcasterTest` starts the JavaFX toolkit (headless) and
  waits for queued state changes, because the fork's `AbstractAudioBroadcaster.setBroadcastState` runs on the
  JavaFX thread; without it 4 of its 6 tests fail with "Toolkit not initialized".  #2627 made
  `ChannelProcessingManager.getProcessingChain` package private and #3093 made it public again, so the fork's
  four callers are as they were.
- **Checked in the workspace:** `./gradlew test` 2,529 tests, 0 failed, 26 skipped (tests that need recordings or
  a database that is not there); the patch applied to a clean `51cb8751` with `git am --keep-cr --3way`.  The
  Windows package and its launch script were not built here.
- **Applied on the PC 12-26 12:52, tree `3adbfbb0aedd94a5ca4359d65d8b040f4ef34e90` matched; `.\gradlew test` there: 2,527
  completed, 15 failed, 34 skipped.**  All 15 in upstream's `TalkerAliasAutoAdderTest`: it expects the alias model to
  be updated on the calling thread, which is so only while the JavaFX toolkit is not running.  On the PC
  `GainSweepDecodeTest` (which starts the toolkit) ran just before it; in the workspace the order was different and
  it passed.  Reproduced in the workspace by starting the toolkit first (16 of 23 failed), fixed in the test (each
  decode waits for updates queued on the JavaFX thread), then the whole suite run with the toolkit started first
  and the classes in name order: 0 failed.  Delivered as `logs\ap-1.1.0-ap-9a.patch`, one commit on the ap-9 patch.
  In the same run `GainSweepDecodeTest.aCallThatEndsIsDroppedAndTheRestOfTheCheckIsQuick` took 21,698 ms against the
  new 22,000 ms limit: it passed, with 0.3 s to spare.
- **Behaviour to know about, all from upstream:** (1) a Harris P25 control channel that announces an HVD channel
  makes the traffic channel manager start a traffic channel on it; it stops after 5 s with nothing decoded and is
  started again at the next announcement, there is no back-off; Ignore Data Calls on the P25 channel turns it
  off.  No fleet machine has been checked for this.  (2) The Windows launch script waits for a key press after an
  error when started without arguments.  (3) EDACS channels load as Extended Addressing, Wideband, as before.
- **Left alone:** the alias editors list EDACS talkgroup and radio formats twice (upstream's block and the
  fork's); it was so before this sync.
- **ap-8 in the field, North Hampton 12-24 (ap-7 to 07:18, ap-8 after):** filler frames dropped 6,748 (135 s):
  Sheriff West 3,115, Sheriff East 2,585, Portsmouth Police 687, Portsmouth Fire 361; header-at-start on the two
  simulcast channels 94 / 95% before, 99 / 100% after.  Armen has not yet said how it sounds.
- **Overload, measured 12-25 on Audubon** (RTL-2832/R820T `66061443`, centre 471.5625 MHz, gain 22.9): the "data"
  on Swampscott Police 472.3375 (PL 131.8) decodes as DMR Connect Plus, colour code 9, and is not on that
  frequency: it is the OneVoice site 69 control channel on 472.0500, 52 dB over the noise, appearing as a product
  of the overdriven tuner.  At 22.9 the tuner clipped 2.6 to 8.6% of samples per 5 minutes and a wideband
  recording showed 4 splashes of 12 or more channels (up to 102) in 28 key-ups; at 19.7 clipping was 0 to 1.3%;
  at 16.6 and 15.7 none and no splash in 28 and 26 key-ups.  Swampscott short calls: 16 of 22 between 09:00 and
  10:00, 0 of 5 after 10:30.  Set to 16.6 by hand; the log after that is still to come.  Not proven by the
  3-to-1 slope: no recording at two gains caught the same kind of splash.
- **RTL gain labels are nominal:** 22.9 to 16.6 measured 7.0 dB (label 6.3), to 15.7 measured 8.4 dB (7.2).  The
  R820T table in librtlsdr 1.4.0 steps the LNA and the mixer alternately; the labels are the sums of its steps.
- **Gain Check on a conventional-only HydraSDR, traced (North Hampton, 12-24 11:28):** the overload history put
  the ceiling at Linearity 11 (correct); with no steady signal the choice fell to the noise floor rule, which took
  the lowest setting 3 dB above the tuner's own noise, Linearity 4; Raymond Police then played 0 of its frames
  until the gain was set to 11 by hand (12-25 21:09), after which 729 of 729.  The Linearity table (the
  manufacturer's, the same in libhydrasdr 1.1.4 and libairspy) has the LNA at 0 for settings 1 to 7, so a rising
  noise floor there is the IF stage amplifying the tuner's own noise.  The same happened on Denmark's RF One
  11-22.  Nothing is changed in the code yet.
- **Stage test on that HydraSDR, running:** Linearity 11 (LNA 6, mixer 1, IF 10) 00:00 to 07:40 on 12-26: clipping
  in 4 of 92 five-minute windows, worst 1.4%.  Custom LNA 9 / mixer 0 / IF 8, 07:46 to 11:26: about 10 dB more
  total gain than 11, clipping in 12 of 45 windows, worst 25%, Raymond 472 of 472.  Custom LNA 9 / mixer 0 / IF 4
  set about 11:45 for a like-for-like run against 11.
- **Decided by Armen 12-26:** the manufacturer's gain tables are not rewritten; Gain Check is improved, and the
  aim is to offer the proven parts to upstream's gain optimizer and remove Gain Check once the optimizer does the
  job.  Upstream issue #2948 has no reply (Backlog label); the noise floor idea in our comment of 12-17 is to be
  withdrawn there before any pull request.
- **Open, in order:** (1) apply, test, build and push ap-9; (2) North Hampton log at LNA 9 / 0 / IF 4 and Audubon
  log at 16.6; (3) decide the Gain Check change for tuners without a steady signal (ceiling from the overload
  history, stage order on HydraSDR and Airspy, RSP LNA states in dB from the SDRplay table, tuner gain written to
  the log at start and on change); (4) the second Audubon RTL `58337120` also clips, up to 2.6%; (5) read #2627
  for whether its best-copy selection could serve the fleet (voting between sites is on hold since 12-23);
  (6) tone gate items of 12-24, none approved; (7) Somerville to ap-8 or ap-9 with JMBE 3.3.0.

## 2026-12-24 01:00 - `1.1.0-ap-8` delivered as `logs\ap-1.1.0-ap-8.patch`: two P25 Phase 1 fixes; Portsmouth, Zello, Hydra measured

- **State:** `ap-1.0` = `0fd75ff9` on GitHub (1.1.0-ap-7 and its notes).  ap-8 is a patch of 3 commits on that,
  delivered and not yet applied, built or run anywhere.  ap-7 runs on North Hampton only; Somerville is on ap-6
  with JMBE 3.1.0.
- **ap-8, fix 1 - clipped beginnings on simulcast (LSM):** `DQPSKDifferentialDemodulator` records the estimator
  offset and search range at each `offsetVerified()` and restores them when a signal ends without one, if the
  search range changed or the estimate moved more than pi/16 per symbol (150 Hz); after 72,000 unverified symbols
  (15 s) the search continues from where it is.  Cause measured on Sheriff East 12-22: 4.6 s unmodulated carrier at
  1453.8 s, 33 dB over noise, estimator -488 Hz and search step +1 (712 Hz off), held 134 s; the transmission at
  1593.6 s lost its header and 5 voice blocks.  A first version that always restored lost 22 messages (0.6%) of the
  weak CLMRN control channel recording; with the 150 Hz condition CLMRN is byte-identical.  C4FM starts were all
  clean before (Portsmouth Police 92 of 92, Fire 22 of 22).
- **ap-8, fix 2 - filler at the end of a transmission:** `P25P1VoiceFiller.isFiller` (within 24 bits of
  `6fce96bb1522e013049fa54a318090704114` or of 18 bytes of `aa`); `P25P1AudioModule.processAudio` holds filler
  frames and plays them only when a voice frame follows; `endTransmission`, the idle-close reset and a 50-frame
  limit drop them.  The first pattern corrects to errors 3,3,3,3,1,1,1 (total 15): not a valid frame and not a
  silence frame.  TIA-102.BAAA-A and BABA (in `logs\reference\standards`) do not define it.
- **Filler counts (transmissions ending with it / transmissions):** Sheriff East 26 / 61, Sheriff West 14 / 42,
  Portsmouth Police at North Hampton 33 / 95, at Salisbury 29 / 118, Portsmouth Fire 4 / 22, Lowell Police 1 / 8,
  Chelsea Police 1 / 3 (plus 2 frames mid-transmission), Revere Police 3 / 5 (one a whole block of filler after a
  terminator), Malden Police 2 / 4 with the second pattern, Burlington Police 0 / 9.  Chelsea carries
  `MotorolaGroupRegroupAddCommand`.  Armen: Lowell, Medford and both Sheriff channels are LSM.
- **Recordings of 12-23 23:08 and 23:29 (in `logs\reference`):** Tewksbury Police and Fire had no signal in 18
  minutes; Medford Police had no voice, idle bursts of 0.17 s every 5 to 10 s and one 4.6 s unmodulated carrier
  at 244.7 s (77% of its power within 50 Hz), the same thing as Sheriff East.  A daytime Medford recording would
  test fix 1 on a second system.
- **Tests in the workspace:** 2,358 tests, 0 failures, 17 skipped, with both fixes.  Not heard (no JMBE library);
  P25 Phase 2 not replayed; Portsmouth not re-run through the changed audio path; no Windows build.
- **Portsmouth Fire and Police: the 12-23 conclusion below is withdrawn.**  Two-site recordings 12-23 16:23 to
  17:10, North Hampton and Salisbury, aligned to the millisecond on the demodulated frequency: the 1 ms power
  envelopes are anti-correlated, Fire -0.53 to -0.59 (8 transmissions of 3 s or more, 88 s), Police -0.56 to
  -0.72 in 31 of 33 (212 s; two faded together, not looked into).  Both 10 dB down together: 0.00% of the time
  against 0.63% by chance.  So the signal leaves Portsmouth as two or more components and each site sees a
  different sum.  Single-site, 12-22: dips of 10 dB or more 18 a second on Fire, 12.5 on Police; the noise outside
  the channel does not dip (-67.9 dB), so it is not receiver gain; Durham Police 155.5275, found in the Exeter
  Police recording, is steady (0 dips), so it is not North Hampton's equipment.  Voice frames clean / with 4 or more errors: Fire North
  Hampton 81.4% / 3.29%, Salisbury 86.7% / 1.16%, better of the two 98.7% / 0.00%; Police North Hampton 94.3% /
  0.49%, Salisbury 76.4% / 11.58%, better of the two 99.2% / 0.19%.  Armen is thinking about it; choosing
  between sites ("voting") is on hold for the foreseeable future.
- **HydraSDR overload, closed:** libhydrasdr's float samples are half amplitude and the program's
  `SAMPLE_SCALE = 2.0f` is right (a full-scale tone reads 0.0 dBFS).  North Hampton 12-23: 115 of 220 periods
  flagged, peaks +0.7 to +5.6 dBFS, 152.6025 MHz named in 65 warnings; the noise floor on the Fire and Police
  channels rises together in about 2% of seconds.  No code change; Armen lowers the gain.
- **Zello closes at 24 hours:** 119 of 196 drops of known connection age on Bailey UHF (12), Beauport (16),
  Cambridge (48) and Somerville (43) came 0.04 to 1.3 s before 24 h, close code 1006; 107 on the Work network, 12
  on consumer channels; four in the middle of a call.  Offline about 2.5 s on ap-4 and later, about 18 s on older
  builds.  The fork has no 24-hour timer.  Armen wrote to Antwan 12-23 with the list
  (`logs\zello-24h-disconnects.csv`); Antwan wants the facts in the message, not log files.  No answer yet.
- **Somerville 12-21 to 12-23 (ap-6):** the disk filled from 12-21 19:51 with baseband recording on nine
  channels; the call database then failed (11,600 errors on 12-22; the 12-23 02:55 backup succeeded with 43,884
  calls) and temporary stream MP3s could not be written.  Armen deleted the recordings, turned recording off and
  restarted: "no issues" (not checked in a log).  Zello 12-21: 21,884 streams, 13 drops, three `invalid request`
  on a start, seven stop acks late.  RTL 00000002 still overloads (up to 48.6%).
- **Upstream 12-23:** sdrtrunk master `522c8430`, one commit past ap-7: #3068 P25 HVD decoder (Harris data, no
  audio).  Not merged; next routine merge.  Open: #3070 (more EDACS decoders, touches files the fork changed),
  #3061, #3062, #3063.  jmbe still 3.3.0.
- **Decided by Armen:** no low-disk guard (the machines are remote); voting on hold; the measuring items one at a
  time.
- **Open:** quick keyups (which channels to count, from Armen); data breaking through on analog channels (which
  systems and channels, from Armen); Gain Check on a conventional-only tuner (a Gain Check log from North
  Hampton); a proactive Zello reconnect before 24 h (after Zello answers); ap-8 on North Hampton first, then ap-7
  or ap-8 and JMBE 3.3.0 on the other machines.
- **PC clean-up 12-23:** 17.3 GB deleted by two scripts (finished recordings, applied patches, old builds and
  jars).  Left for Armen to decide: 24 old build zips (`v1.0.0-ap-17` to `ap-38`) with no copy in
  `sdrtrunk-ap-versions`.
- **Waiting on others:** Zello support (24-hour close); Dennis on #2948, #2884, #2861, #2771.

## 2026-12-23 05:15 - `1.1.0-ap-7` pushed as `eab4c095` and running on North Hampton with JMBE 3.3.0; open items

- **State:** `ap-1.0` = `eab4c095` on GitHub (1.1.0-ap-7, tree `b7c6bcf7df785ef94d31ca677139e165377902d6`).  Applied
  12-22 19:00, Windows `.\gradlew test` BUILD SUCCESSFUL in 6m 12s, zip archived in
  `sdrtrunk-ap-versions\v1.1.0-ap-7`, pushed `4513f65b..eab4c095`.  This entry is a notes-only commit on top.
  ap-7 runs on North Hampton only; Somerville is on ap-6, Cambridge and Summit 800 on ap-5, Georgetown on ap-3,
  Beauport on build 39.
- **Upstream at 05:09:** sdrtrunk master still `839b0431`, jmbe still 3.3.0 (`7f4ca6a`).  Open and not merged:
  sdrtrunk #3061 (fix for #3060: Survey shows a P25 site without its RFSS and can show a neighbour's; one file,
  54 lines, applies cleanly to ap-7) and jmbe #82 (half-rate silence frames; P25 Phase 2 and DMR, not Phase 1).
  Armen: wait for what upstream releases before taking either.
- **North Hampton on ap-7:** `jmbe-3.3.0.jar` created and loaded 12-22 19:08:39.  Armen: better, not perfect;
  Sheriff East clear but beginnings clipped at times; Exeter Police a slight gargle and short transmissions.
- **Log 19:08 to 21:09 (transmissions / started with a decoded header / voice blocks received / played):** Sheriff
  West 218 / 211 / 2,516 / 2,502; Sheriff East 139 / 134 / 1,809 / 1,808; Portsmouth Fire 108 / 108 / 1,832 /
  1,832; Exeter Police 89 / 85 / 1,086 / 1,086; Portsmouth Police 29 / 29 / 353 / 351.  None dropped as encrypted.
  Exeter Police's transmissions are short on the air (mostly 0.5 to 2 s).  No new errors.  The Hydra still warns
  of overload (6 times in two hours, 7 to 11% of samples) and dropped 1.6% of its samples once, in the first
  minute after the start.
- **Start of a transmission, from the 12-22 afternoon recordings:** the first voice block is complete 0.31 to
  0.34 s after the carrier comes up (31 of 41 on Sheriff West, 4 more with the carrier already up; 13 of 13 on
  Portsmouth Police), with a header decoded on all but one.  Sheriff East's carrier stays up between
  transmissions.  So the decoder catches the starts; the 3 to 5% without a header can lose up to the first voice
  block.  A first syllable lost before it is transmitted can't be measured here.
- **End of a transmission, read in the code (wrong, corrected 12-24: the blocks arrive at full length and the
  frames are filler that the radio sends):** a voice block is a fixed 1,728 bits.  When the terminator's sync
  arrives before the block is full, `P25P1MessageAssembler.forceCompletion` returns the unreceived bit count and
  the block is dispatched at full size; the unreceived positions are zeros (plus the start of the terminator), and
  `P25P1AudioModule.processAudio` gives all nine frames to the codec.  That the transmitter stops partway is read
  from the pattern (exactly the last 3 or 6 frames at the error ceiling, then a terminator), not from the bits.
  Not reported upstream as far as the recently updated issues show.
- **Portsmouth Fire 154.340 at North Hampton (withdrawn 12-24: measured from two sites, see the 12-24 entry).**  Licence
  KCB207 lists 154.340 at five fixed sites in Portsmouth (the P25 emission 8K10F1E only at Junkins Ave).  From the
  North Hampton site they are 5.2 to 9.0 miles away on bearings 24 to 46 degrees (four of them within 38 to 46),
  and a power-and-distance estimate puts all five within about 4.5 dB.  No one site dominates and a Yagi can't
  separate them.  The machine can't be moved.  A receive site north or east of Portsmouth would be the test.
- **How the P25 complaint was found, for next time:** find which stage is at fault before naming a cause (signal,
  decoder, error correction, voice codec, audio processing, playback); clean frames with bad audio means the
  codec or later, so check `DSheirer/jmbe` and the library version each machine loads straight away; when
  comparing versions include one from before the complaint could have started (2.1.1 against 3.1.0 would have
  shown nothing, both had the defect); don't read a log counter as quality until the code that counts it is read.
- **Open, in the order agreed 12-23 (measure and propose before any code):**
  1. Data breaking through on analog channels.  Somerville 12-21 on ap-6, seconds open without the channel's tone:
     Massport Fire UHF 2,018, Chelsea Fire Tac 2 1,452, Brookline Fire 1,221, Brookline Police 802, Boston Fire 2
     Pri FG 714.  Some of that is voice from radios with no tone.  First step: replay the Somerville slices through
     ap-7 and classify each opening as voice, data or noise.  Waiting for Armen to say which channels he hears it on.
  2. Quick keyups being streamed (about 2,450 calls under 1 s a day at Somerville).
  3. P25 frames that were never sent, played at the end of a transmission.
  4. P25 beginnings clipped at times.
  5. Gain Check stops too low on a tuner with only conventional channels.
  6. The Hydra's overload figure.
  7. ap-7 and JMBE 3.3.0 on the other machines (Georgetown first: Zello fix, Gain Check for its clipping RTLs).
- **Waiting on others:** Dennis on #2948, #2884, #2861, #2771.  Zello is closed.

## 2026-12-22 19:10 - `1.1.0-ap-7` delivered as `logs\ap-1.1.0-ap-7.patch` (applied and pushed since as `eab4c095`): upstream sync to `839b0431`, JMBE 3.3.0

- **State:** `ap-1.0` = `4513f65b` on GitHub (1.1.0-ap-6, tree `7ba0e237597cb685eb0dc811a4ac3c332707fda6`), applied,
  tested, built and pushed on 12-21.  ap-6 runs on Somerville (12-21 07:52) and North Hampton (07:56).  ap-7 is a
  patch of 9 commits on that, delivered and not yet applied, built or run anywhere.
- **ap-6 in the field, Somerville 08:15 to 24:00, Thu 12-17 / Fri 12-18 / Mon 12-21 (ap-6):** calls 14,956 /
  17,558 / 15,023; call seconds 79,297 / 86,653 / 82,079; squelch open without the channel's tone 19,053 / 19,776 /
  8,997 s; TDMA detections 1,194 / 894 / 194 (132 of the 194 on Massport Fire UHF, which has DMR on its
  frequency).  Winthrop EMA 4,840 / 3,719 / 0 s, MetroFire North 3,431 / 3,088 / 44 s, MetroFire Central 2,010 /
  2,684 / 10 s.  Up: Boston Fire 2 Pri FG 111 / 130 / 714 s.  The TDMA veto stays.
- **P25 audio complaint (Armen, 12-21/22: gargle, muffled, digitized, through whole calls, every P25 channel):**
  the cause found is the JMBE library, 2.0 to 3.1.0 (jmbe #77, fixed in 3.2.0 on 12-22).  Checked in the jmbe
  source at each tag: the random start phase is absent in 1.0.9, present in 2.0.2, 2.1.1, 3.0.0, 3.1.0, gone in
  3.2.0.  Not confirmed by ear.  After ap-7 each machine creates JMBE 3.3.0.
- **Measured on baseband recordings of 12-22 (replayed through the ap-6 decoder, voice frame errors from
  `CorrectedIMBEFrame`), mid-call frames clean / with 4 or more bit errors:** Portsmouth Police 98.5% / 0.0%
  (43 dB S/N); Sheriff East LSM 97.1% / 0.3%; Sheriff West LSM 94.5% / 1.0% (39 dB); Portsmouth Fire 154.340
  80.9% / 5.3% (41 dB, level dips of 10 dB or more 15 to 19 times a second, errors follow the dips; Portsmouth
  Police dips about 6 times a second and decodes clean); Manchester BTS Police on Beauport (build 39, RTL) 84.9% /
  2.2% (13 dB S/N, steady; 0% at 14.5 dB, 29% at 10.4 dB).  Exeter Police had no traffic.  The LSM decoder on the
  two C4FM channels is no better.
- **The P25 sync-loss count in the health log follows the number of transmission ends** (0.3 to 0.8 losses per
  transmission), so it is not a signal quality measure.  A reading of "marginal signal" made from it on 12-22 was
  wrong.
- **North Hampton:** ZX60-P103LN LNA with a Nooelec FM filter ahead of it at the antenna, 100 ft of Bolton 400,
  Anzac 4- or 8-way splitter, six SDRs.  Airspy (154.955, gain 13 since 12-21 15:11) disabled 12-22 08:37; HydraSDR
  RFOne since then (154.925, linearity 14, then 13 by Gain Check 08:58).  P25 sync figures the same on both.  The
  Hydra reports 5 to 24% of samples at full scale in many 5-minute periods (Airspy 0.000%); decoding is not worse,
  so the overload monitor's scaling for the Hydra has to be read before that figure is trusted.  Portsmouth Fire
  Ch 3 (155.6175, 12.5 kHz) still gets short bursts on the Hydra (10 since 10:16), so they are not an image made
  in the Airspy.  Raymond Police moved to Georgetown for streaming 12-22 (sync figures the same at both sites).
- **Georgetown** is on 1.1.0-ap-3; three RTLs report clipping (the 483 MHz one up to 22% of samples).  **Beauport**
  is on build 39; Manchester BTS Police is received 438 Hz off and at 13 dB S/N.
- **Zello (Antwan Dandy, 12-22):** 500 ms before the "bad mid" retry is fine, retry once and move on - what the
  fork does.  He still sees "bad mid" from the machines on older builds and asks for the update to be rolled out.
- **Upstream PRs:** #2884, #2861, #2771 open, no change seen.  #2948 no reply.
- **Tests in the workspace:** 2,342 tests, 17 skipped; one failure, `HoverListenTest.unsupportedListingIsSkippedFor
  TheNextOne`, whose example of an undecodable mode was D-STAR.  The test now uses USB and checks that D-STAR gets
  its decoder; its class of 15 tests passes.  The full suite was not run again after that one test file changed.
- **Next:** apply, test, build and push ap-7; create JMBE 3.3.0 on one machine and listen; then roll out (Georgetown
  first: Zello fix and Gain Check).  Candidates for ap-8, not approved: do not play voice frames that were never
  sent at the end of a P25 transmission; Gain Check rule for conventional-only tuners; read the Hydra overload
  scaling.  Portsmouth Fire's fading needs an antenna change.

## 2026-12-21 07:45 - `1.1.0-ap-6` delivered as `logs\ap-1.1.0-ap-6.patch`: upstream's NBFM channel filter, Gain Check drops a call

- **State:** `ap-1.0` = `00fbaf3f` on GitHub (1.1.0-ap-5 and its docs).  ap-6 is a patch of 2 commits on that,
  delivered and not yet applied, built or run anywhere.
- **ap-5 in the field (12-20 20:16 on, Somerville and Cambridge; Summit 800 from 21:20):** no new errors.  Gain
  Checks run on 12 tuners; every recommendation matched the per-setting message rates in the log.  Applied:
  Summit 800 Airspy 10 to 9, Cambridge RTL 20260002 29.7 to 25.4 dB, RTL 20260004 32.8 to 28.0 dB, RSP1B LNA 3 to
  LNA 4, Somerville RTL 65089485 20.7 to 16.6 dB, RTL 00000122 15.7 to 19.7 dB.  Recommended and not applied:
  Somerville RTL 00000002 20.7 to 16.6 dB (6.5% of samples at full scale over 30 minutes), RTL 00000001 14.4 to
  8.7 dB.  Summit's noise jump was between 12 and 13 (between 10 and 11 on 12-16).  Survey tab opens and its
  right-click works; Armen finds the menu hard to read (screenshot asked for).  Zello: one single-channel drop on
  each machine 21:01:02, back in 2.7 s and 2.4 s; the several-channel case has not happened on ap-5 yet (it did on
  ap-4, 12-20 12:50, 18 channels held 16 to 20 s).
- **The NBFM filter:** found from a North Hampton baseband recording of Portsmouth Fire Ch 3 (155.6175, 7.5 kHz,
  no tone) that opened on a P25 Phase 1 station (NAC 607) on 155.6025.  Measured response of the fork's 7.5 kHz
  filter at 25 kHz: -47 dB from 4 to 11 kHz, -6 dB at 12.0 kHz, +8 dB at 12.5 kHz.  Upstream's
  `ChannelFilterDesigner` filter: -91 dB there.  Without upstream's noise correction the idle noise reading drops
  to 0.11 and the squelch never closes, so the filter and the correction go together.
- **Recordings replayed through both filters** (`C:\Users\Admin\projects\logs\reference`): Portsmouth (5
  openings on the P25 station against none), `daly_LawrenceFire`, `denmark_OxfordFire`,
  `somerville_BrooklineFire`, and three of 12-20 23:28, 17 minutes each, all with CTCSS 131.8: Somerville Police
  (5 calls 28.1 s, both), Everett Police (8 real calls the same; blips of 0.3 s or less differ), Somerville Fire
  Ch 2 (silent).  All three Somerville squelch settings were tried (0.10/0.19, 0.10/0.10, 0.10/0.25); at 0.10/0.25
  upstream's let three extra blips of 0.1 to 0.2 s through on Somerville Police.
- **Not shown yet:** that the spike is how the DMR data bursts reach Somerville Fire.  No burst was recorded.
  Baseline for the TDMA veto, Somerville 12-19 on the old filter: 245 "interference detected", 36 "sustained".
  Plan agreed with Armen: run ap-6 two or three days on Somerville, count the same lines; near zero means try the
  veto off on Somerville for a week, then remove it; channels that still fire have a digital signal on their own
  frequency and keep it.  The tone gate fixes of August stay either way.
- **Left for later, by Armen's choice:** telling a control channel from a call by its message types (P25 Phase 2,
  DMR, NXDN) in the Gain Check.
- **Waiting on:** Zello support (delay for the "bad mid" retry); Dennis on #2948, #2884, #2861 (both still merge
  cleanly with master) and #2771.  Upstream has a new unmerged branch `3043-rretrapol-decoder`.

## 2026-12-20 17:10 - `1.1.0-ap-5` applied, built and pushed (`8ee6c6f4`); not installed on a machine yet

- **State:** `ap-1.0` = `8ee6c6f4` on GitHub, version `1.1.0-ap-5`, tree `2ff8e9123b3d69a465074f63210b1d036d526aac`.
  Armen applied `logs\ap-1.1.0-ap-5.patch` (8 commits on `38449c6e`) on 12-20 16:36: tree matched, `.\gradlew test`
  BUILD SUCCESSFUL (5m 3s), `.\gradlew runtimeZipWindows` archived
  `C:\Users\Admin\projects\sdrtrunk-ap-versions\v1.1.0-ap-5\sdr-trunk-windows-x86_64-v1.1.0-ap-5.zip`, pushed
  `38449c6e..8ee6c6f4`.
- **Running:** nothing runs ap-5 yet.  Somerville and Cambridge run ap-4, Georgetown ap-3.  Install on Somerville
  and Cambridge first.
- **ap-4 in the field, 12-17 18:45 to 12-19 12:50 (Somerville and Cambridge):** about 53,000 streams, no unanswered
  start, no ghost stream, no `send_failed`, no `audio_discarded`; 25 starts within 12 ms of a keepalive were all
  answered within 48 ms.  Three `stop_ack_timeout` (Somerville MA Police 12-18 13:47:53; MIT Police 10:22:31 and
  14:06:52), none near a keepalive, the next starts fine.  Reconnects 1.3 to 3.3 s, except ten channels held 16 to
  20 s by the several-channels rule during a Zello-side drop on both machines 12-19 08:11 to 08:13.  No "bad mid".
- **ap-5 contains:**
  - Upstream master `d7fb611`: #3030, #3035, #3037, #3038 (Survey), #3040, #3042, cherry-picked in order.  One
    conflict, `util/Dispatcher.java` and its test: the fork's bounded queue is kept and upstream's lossless path
    (thread-local flag, `queueLossless`, `enqueueLossless`) added beside it.
  - Zello: `ZelloConnectRateLimiter.connectStarted/connectFinished/getQuickReconnectHold` replace the drop count.
    A quick reconnect is held only after a failed connect in the last 30 s or with 3 connects unanswered
    (incident `reason=network_suspect detail=connect_failed_<n>s_ago` or `<n>_connects_unanswered`).
  - Gain Check by decoding (`source/tuner/ui/GainSweep.java`): `MessageSource`, `MessageCounter`,
    `StepResult.messageRates`, a 4 s count of every standard channel on the tuner before the sweep
    (`chooseCounted`), 8 s per setting when a channel is a control channel by its decoder or decodes 5 messages a
    second; `frontEndOverloadIndex`, `countedChannels`, `decodeShare`, `recommendByDecoding`; a five-argument
    `recommend` with the control channel names.  `ProcessingChain.addMessageListener/removeMessageListener` and
    `GainCheckReference.findMessageSources` feed it.  Window: Decoding column, "Overload (noise jump)".
- **Checked in the workspace:** the 30 sweeps logged by the comparison build replayed through ap-4's and ap-5's
  rules with a 30 minute history.  26 picks are the same, among them all 19 tuners with nothing to count.
  Changed: Summit 800 Airspy 9 to 8, Cambridge RTL 20260002 36.4 to 28.0 dB, Cambridge RTL 20260004 32.8 to
  28.0 dB, Paxton RSP1B LNA 6 to LNA 5.  The Gain Check window itself was not opened: no display here.
- **To check on a machine:** a Gain Check on a trunked tuner (Decoding column filled, about 10 s a setting, the
  setting put back, channels decode again afterwards) and on a conventional tuner (as before); the Survey tab; a
  Zello drop of several channels at once reconnecting in 1 to 3 s.
- **Waiting on:** Zello support (delay for the "bad mid" retry, asked 12-18); Dennis on #2948, #2884, #2861 and
  #2771 (#2771 conflicts with master and is not to be rebased until he answers).  `gaintest` is still on GitHub and
  can be deleted once ap-5's Gain Check is confirmed.

## 2026-12-18 09:05 - `1.1.0-ap-4` applied, built and pushed (`2f38425f`); running on Somerville and Cambridge; first night read

- **State:** `ap-1.0` = `2f38425f` on GitHub, version `1.1.0-ap-4`, tree `b9b5af314d65a25bf9e1e00abd8da38b2b4fc0be`.
  Armen applied `logs\ap-1.1.0-ap-4-v3.patch` (8 commits on `015fc6d0`) on 12-17 18:25: tree matched,
  `.\gradlew test` BUILD SUCCESSFUL, zip
  `C:\Users\Admin\projects\sdrtrunk-ap-versions\v1.1.0-ap-4\sdr-trunk-windows-x86_64-v1.1.0-ap-4.zip`, pushed
  `015fc6d0..2f38425f`.  `logs\ap-1.1.0-ap-4.patch` and `-v2.patch` are superseded; do not apply them.
- **Running ap-4:** Somerville since 12-17 18:44:57 and Cambridge since 18:47:13, both with the Zello Diagnostics
  box ticked at 18:47 (that is what makes streams countable in the log).  Georgetown is on ap-3.  The rest of the
  fleet has not been moved.
- **ap-4 contains:** the Channels page save-prompt fix (alias list); the NBFM number-box fix; Zello sends one at a
  time with failed sends logged, first reconnect after 1 to 3 s, one disconnect no longer two reconnect attempts,
  one retry of a start answered "bad mid"; upstream master `0fa951b` (#2996, #3015, and #2883 as merged).  Details
  in the three 12-15 and 12-17 entries below.
- **First night on ap-4 (12-17 18:45 to 12-18 08:05, 13.3 h each; logs read 12-18):**
  - Reconnect, time offline per drop: Somerville 15.4-20.3 s on ap-3 (45 drops, 12-17 daytime) against 1.2-3.1 s on
    ap-4 (17 drops); Cambridge 15.5-20.0 s (24) against 2.3-2.9 s (2).  All 19 quick reconnects succeeded on the
    first try.  No drop of more than 3 channels, so the several-channels rule was not exercised.
  - Lost commands on ap-3, measured: Somerville 12-17 had 11 `start_stream unanswered after 3000 ms - retrying
    once` (10 on Boston MA EMS, 1 on Chelsea MA Police), and every one was sent at that connection's keepalive tick
    (connect time plus a multiple of 30 s; the offset drifts about 12.5 ms an hour against the wall clock and all
    points lie on that line).  Streams are started by `AudioStreamingManager`'s 250 ms timer and the keepalive by
    its own 30 s timer, both on `ThreadPool.SCHEDULED`; when a connection's keepalive lands on the 250 ms beat the
    two sends leave at the same instant and Java refuses one ("Send pending").  A lost start costs about 3 s of
    delay and the first second or so of the call.  The unanswered starts in the 12-16 logs (Somerville 17:06 to
    18:17, Paxton, Monson C-PTL-1) are at random offsets: those belong to the 12-16 network trouble and the kicked
    account, not to this fault.
  - ap-4: 9,198 streams on Somerville and 3,076 on Cambridge with no unanswered start, no `stop_ack_timeout`, no
    `send_failed`, no `audio_discarded`; every stop was acknowledged.  15 starts fell within 30 ms of a keepalive
    tick and all were answered in 40 to 48 ms.  The log cannot show whether any were at the exact same instant, so
    **one night is not proof**: wait for a few days with no "unanswered" warning.
  - Not exercised: Zello sent no "bad mid" and no "channel busy" in either period.  ap-3 had 9 `stop_ack_timeout` on
    12-17, 6 of them between 16:58 and 17:16 on three channels (looks like one network or Zello event), so their
    absence overnight is not credited to ap-4; the daytime log is the fair comparison.
  - No exceptions and no new errors on either machine.
- **Zello support:** Antwan's answers of 12-17 are in the 12-17 17:30 entry.  Armen replied 12-18 08:35 with the
  results above and one question: how long the "bad mid" retry delay should be (the fork uses 500 ms,
  `ZelloProtocolUtil.BAD_MID_START_RETRY_MS`).  Waiting for the answer.  The January 31, 2027 sign-in change is
  settled: Armen says it has been answered and streaming from sdrtrunk is not affected.
- **Upstream (checked 12-18 08:40):** master is still `0fa951b`, and the fork is level with it.  Open and waiting on
  Dennis: #2884 Type II noise reduction (rebased 12-17, `d9e30141`, 5 of 5 checks), #2861 Hover Listen (reworked
  onto the Signal Analyzer 12-17, `835aa95c`, 5 of 5 checks), #2771 Mute/Unmute (Armen offered "Listen On" /
  "Listen Off" wording and asked which way to go on the playback manager change, about two weeks ago), and issue
  #2948 (data comment posted 12-17 12:05: Gain Check and the gain optimizer on one sweep, offer to merge).
- **Gain Check, decided 12-17:** present Gain Check to Dennis with the test data and offer to merge it into his
  optimizer; do not plan the fork's decode-based Gain Check until he answers.  If #2948 has no reply by Monday
  12-21, build decode counting and the noise-floor-jump overload test into the fork's Gain Check as separate pieces
  that could move into his optimizer later.  Armen does not want days of testing for the conventional-only tuners;
  that idea stays untested in the comment.
- **Gain comparison test (temporary):** branch `gaintest` on GitHub (`53455cb4`, builds `1.1.0-ap-3-gaintest` and
  `-gaintest-2`), not part of `ap-1.0`; to be removed once the data is in.  Results from 30 sweeps on 5 machines:
  the optimizer's rule gave no result on 22 of 30 tuners (16 conventional-only, 6 with control channels whose
  measured (S+N)/N stayed under 6 dB while decoding fully); on 7 control-channel tuners Gain Check was right on 6,
  the optimizer's rule on 4, counting decoded messages on all 7; on an Airspy and an RSP1B decoding collapsed where
  the noise floor jumped 13 to 18 dB in one step with no clipping.  Settings suggested to Armen and not confirmed
  as changed: Paxton RSP1B LNA 4 to LNA 5, Paxton RTL `13332334` 0.0 to 1.4 dB, Summit 800 Airspy 10 to 9, Monson
  RTL `16531039` 0.0 to 0.9 dB or higher; Monson RTL `23140980` needs an attenuator or filter.
- **Open, in order:** (1) daytime ap-4 logs from Somerville or Cambridge for the lost-command comparison in busy
  hours; (2) on-screen check of the two save-prompt fixes: NBFM channel, click into the gain box, click another
  channel; and create channels on the Radio Reference page, then select one - neither should ask to save; (3)
  Antwan's answer on the delay; (4) Dennis on #2948, #2884, #2861, #2771; (5) decode-based Gain Check per the 12-21
  rule; (6) remove the `gaintest` branch's test feature when done; (7) moving the rest of the fleet to ap-4 is
  Armen's call.  Carried over from 12-15 and still unanswered: which rule for the cleaner copy of a duplicate call.

## 2026-12-17 18:00 - `1.1.0-ap-4` extended again: upstream to `0fa951b` and the NBFM number boxes; `logs\ap-1.1.0-ap-4-v3.patch` (applied 12-17 18:25, see 12-18)

- **State:** `logs\ap-1.1.0-ap-4-v3.patch` (8 commits on `015fc6d0`) replaces `-v2` and the first ap-4 patch: the
  same three commits plus the five below.  Armen asked for these to be added (12-17 17:17); still not to be built
  until he says.  `ap-1.0` is still `015fc6d0`.
- **Upstream, now content of master `0fa951b`:** `060fd54` (#2996 web alias search) and `0fa951b` (#3015 analyzer
  power lines) cherry-picked, no conflicts.  `b0caa32` (#2883, the fork's own digital voice PR as merged) was compared
  file by file with the fork's copy: the only differences that are not fork additions are
  `config.setSite(mDecodeConfig.getSite())` in `MotorolaTypeIITrafficChannelManager.getTrafficDecodeConfiguration()`,
  its test line and one comment.  Those are taken in a fork commit.  The traffic channel's site number is read by
  nothing (only the control channel's decoder state uses it), so this changes no behaviour.
- **#3015 and the fork:** it changes only private methods of `SignalHeuristics` and adds `PowerLineDetector`.  Hover
  Listen reads the best protocol and the FINGERPRINT and VOICE results; its PLAYABLE protocols get no new PSK score
  (the pi/4 pair that LSM makes is deliberately not scored, C4FM makes it too).  Gain Check uses none of it.
- **NBFM number boxes (`NumberBoxEdits`, new):** `commitTextFieldToSlider` ran on every focus loss and Enter, set the
  slider to the parsed (rounded) text and marked the channel modified.  A box is now applied only when its text
  differs from what it showed when the cursor entered it, or since it was last applied or loaded.  The gain box has
  its own two listeners and gets the same check.  `NumberBoxEditsTest` (5) tests the rule; the editor itself is not
  built in a test (it needs a PlaylistManager and TunerManager), so **not seen on screen**.

## 2026-12-17 17:30 - `1.1.0-ap-4` extended with three Zello changes; delivered as `logs\ap-1.1.0-ap-4-v2.patch` (superseded by `-v3`, see 12-18)

- **State:** `logs\ap-1.1.0-ap-4-v2.patch` (3 commits on `015fc6d0`) replaces `logs\ap-1.1.0-ap-4.patch`: the same
  two commits plus one Zello commit.  Armen asked for the changes to be made but not built yet.  `ap-1.0` is still
  `015fc6d0`.
- **Source:** Zello support (Antwan) answered the Nov 5 email on 12-17.  A, B, C: drops on Zello's side (other
  customers' connections dropped at the same moments, probably their load balancer); reconnect sooner, 1 to 3 s for a
  single dropped channel, keep the 9 per minute cap and the longer backoff.  D: network drop at the machine, 18
  channels, all reconnected.  E "channel busy": the client logged stop_stream seq 1550 and Zello never received it;
  make each send complete before the next and log send failures.  F "bad mid": corrects their 10-03 answer - on a
  start_stream it means the stream did not start (probably a stream id conflict on their side), retry once after a
  short delay; on a stop_stream still "already closed".  G "failed to stop stream": the reply to stop seq 3292, sent
  without a seq; that connection stalled about 18 s; treat as closed (the fork already does).
- **1. Sends one at a time (`ZelloSendQueue`, new).**  The fork called `sendText`/`sendBinary` and ignored the
  returned future.  JDK `WebSocketImpl` fails a text or binary send with `IllegalStateException("Send pending")` when
  the previous one has not completed (read in the JDK 27 source).  Measured with a real `java.net.http.WebSocket`
  against a local server (`/home/claude/h/zello/live`, not in the repo): server stalled 3 s, 400 large packets then a
  stop_stream - sent directly, 314 packets and the stop_stream were refused and the server never got the stop;
  through the queue, 0 refused, the stop arrived, 314 stale packets discarded.  On a healthy connection, two threads
  sending 20,000 messages each as fast as they could: 3,066 audio and 3,243 commands refused.  **Not proven** that
  this is what lost seq 1550: real audio packets are about 100 bytes, so a stall has to last tens of seconds before a
  send stays pending, and the two-thread case is a narrow window at real rates.  The new `send_failed` log line is
  what will show whether sends fail in the field.
- **2. Reconnect (`ZelloProtocolUtil.isQuickReconnect`, `getReconnectBaseMs`).**  First attempt 1 to 3 s, then 15, 30,
  60, 120 s.  One quick attempt per channel per minute.  Measured on the 12-16 logs of Somerville, Paxton, Monson and
  Cambridge: 68 of 88 drop events were one channel, 17 were 2 to 4 channels, three were network drops of 7, 17 and 30
  channels spread over 19 to 26 s.  So a quick attempt gives way to the usual wait when more than 3 channels dropped
  in 30 s (`ZelloConnectRateLimiter.noteDisconnect`), or quick attempts against a dead network would spend the 9 per
  minute budget.  Same logs: a second `reconnect_scheduled` within 1 s of the first on 20 disconnects (Monson 14 of
  19) - the second call replaced the first with the next backoff.  A reconnect that is already waiting is now left
  alone.
- **3. "bad mid" on start (`handleStartStreamFailure`).**  One retry after `BAD_MID_START_RETRY_MS` (500 ms, my choice
  of "short delay"; Zello gave no figure).  The stream stays active meanwhile so audio is held (up to 30 frames).  A
  segment that ends before the retry cancels it and is not counted as a ghost stream.
- **Tests:** `ZelloSendQueueTest` (9), `ZelloStartRetryTest` (5), additions to `ZelloProtocolUtilTest` and
  `ZelloConnectRateLimiterTest`.  `ZelloBroadcasterTimingTest` now sets `glass.platform=Headless` like the other
  JavaFX tests (it failed when run without a display).
- **Not tested:** against Zello's servers, or in the running app.
- **Also 12-17:** comment posted on upstream #2948 (Gain Check vs gain optimizer data, offer to merge); #2861 and
  #2884 rebased, 5 of 5 checks passed, waiting on Dennis; upstream `0fa951b` (#3015 analyzer power lines) changes
  nothing the fork's Hover Listen or Gain Check call.  The `gaintest` branch is still temporary.

## 2026-12-15 12:30 - `1.1.0-ap-4` delivered: the Channels page no longer asks to save an unchanged channel

- **State:** delivered as `logs\ap-1.1.0-ap-4.patch` (2 commits on `015fc6d0`), not yet applied.  ap-3 runs on
  Cambridge, Somerville and Georgetown (Armen, 12-15 10:29): Hover Listen and right-click Analyze work there.
- **Bug (Armen, 12-15):** on an NBFM channel, he created channels on the Radio Reference page, went back to Channels,
  selected a new channel and was asked to save changes he had not made.
- **Cause, measured:** `AliasModel.addAliasList` adds the name and sorts `aliasListNames()` (the sort is the fork's;
  upstream only adds).  The sort makes the channel editor's alias list combo box set its value to null and back,
  firing two actions, and `ChannelConfigurationEditor` marked the channel modified on any action.  Test combo box on
  the JavaFX of JDK 27: modified in 12 of 12 cases with add + sort, 0 of 12 with add only, 0 of 4 with no selection.
- **Fix:** `ChannelConfigurationEditor.isAliasListEdit(selected, current)` - an action is an edit only when a name is
  selected and it differs from the channel's alias list.  Test `ChannelAliasListEditTest` (fails on the old rule).
- **Not changed, fork code, same symptom by another route:** the NBFM editor's number boxes beside the audio sliders
  (`commitTextFieldToSlider`) mark the channel modified when the cursor leaves the box, value changed or not, and
  round the slider to the displayed digits.  Armen had not touched them when he saw the prompt.
- **Not for upstream:** upstream does not sort the list, so its combo box does not do this.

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
