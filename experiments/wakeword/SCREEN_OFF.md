# Screen-off diagnostics (1.18, unverified on hardware)

Use the local assets generated in [README.md](README.md) and a trusted build:

```sh
ANDROID_HOME=/opt/homebrew/share/android-commandlinetools ./gradlew -PwakeListening :app:assembleDebug
```

Only the four generated files belong under `training/local/assets`. The
rejected model runs its synthetic check before `VOICE_RECOGNITION` capture.
There is no session action. Do not distribute this APK. Check licensing
before redistribution. The normal debug and release builds omit the trial.

On API 33 and Pixel 9 API 37, check fresh install, upgrade and process restart:
no automatic prompt or capture. In Opcje enable **Aktywacja głosem: Hej, Offka**,
tap **Uruchom nasłuch**, grant access and tap again. Verify notification and
advancing LiteRT counters (~16,000 samples and 50 windows per second).
Lock, speak the phrase, unlock and compare hits; expect no commands.
Check **Zatrzymaj** in both surfaces, denied permissions, blocked channel,
foreground-start refusal, revocation, microphone privacy, competing capture,
call, AARE, headset and phone turns (including follow-ups), force stop,
missing/corrupt weights. Expect no ongoing diagnostic mic use, stale counts
or automatic restart. Confirm manual controls and clean logs each time.
Check Android's microphone indicator and privacy history independently.

## Score diagnostics (`-PwakeListening` only)

While the service is running, read the current snapshot with:

```sh
adb shell dumpsys activity service app.kusz.offka.debug/app.kusz.offka.voice.ListeningService
```

In Opcje, the graph shows the last 30 seconds of processed audio at 20 ms
resolution. Times are milliseconds of processed input since the last reset;
attempt times mark onset. “Maks.” is the peak; “7 ramek” is the largest
minimum across seven consecutive frames within the estimate. The detector
itself runs continuously across estimates. After a hit it requires 25 frames
below 0.3 to rearm. Moving the slider right lowers the diagnostic threshold
(0.3125–1, default 0.9375). On release the next input chunk starts a fresh
model context, decision, graph and history. Capture gaps and new capture
also reset these. Session counters span threshold changes.

Energy above an adaptive noise floor for at least three frames counts as
an estimated attempt; 500 ms of quiet ends it, including that tail for delayed
scores. Continuous activity is capped at eight seconds. A hit is retained
even without qualifying energy. Noise may register, quiet voices may be
missed and close attempts may merge. The newest 20 completed estimates
and one pending estimate are in RAM only. No audio or transcript is dumped.

## Paired battery trial

1. Use one device/build, same battery range, thermal status, radios,
   background workload and repeatable acoustic exposure. Disable ambient
   display and accidental wakes. Unplug, settle and leave disconnected.
2. A: stop monitoring and wait for microphone release. B: start and confirm
   advancing windows. In either condition tap **Zmierz zużycie przy zgaszonym
   ekranie**. Turn the display off and leave it off for at least 60 minutes
   by an external clock. Use one scheduled manual screen-on at the end.
   The receiver samples at screen transitions; no display wake, scheduled
   alarm or idle wake lock. B includes a partial wake lock in its cost.
3. Before repeating, copy both readings: elapsed realtime ms, µAh, percent,
   thermal status, mode, samples, windows, gaps and hits. Use differences
   of cumulative counts. Record power, radios and workload separately.
   Discard missing/deferred broadcasts, process loss, interruptions, charging,
   mismatched duration/workload, invalid/nondecreasing charge, thermal drift,
   any gaps, stale counters (>2 s), or >1% deviation from expected sample
   or window counts. Cached idle broadcasts may arrive late. Counter resolution,
   screen transitions and sub-second interruptions limit precision.
4. Alternate AB, BA, AB or more valid pairs. For each interval compute
   `(start_uAh - end_uAh) * 3600 / elapsed_ms` mA. Report median and range
   of paired B minus A. Repeat with matched 24-hour runs and compare battery
   percentage point losses before assessing <3 points/day. Inadequate
    resolution or unmatched runs are inconclusive. No measured result yet.

## 1.19 · Session handoff (hardware blocked)

The APK has only a counting detector. Its hit count cannot authorize a turn.
Only unit tests implement `CommandDetector`. A future approved detector must
explicitly establish phrase clearance from new windows after every session
or gap. Silence inferred from a timer or unchanged hit count is insufficient.
The foreground service waits for recorder release and model reset/close
before requesting the ordinary phone path. MAIN is a presentation choice;
no Activity needs to be visible. A simultaneous phone start adopts the cue;
a different route cancels the phone work before acquiring its own microphone.
External interruption requires manual rearming. Eligibility is sampled at
250 ms during a turn; Android focus callbacks also interrupt it.

Host simulations passed using fake adapters. No ADB or device was used.

| Scenario | Expected physical check | Host simulation |
|---|---|---|
| Armed, display off | Say “Hej, Offka”, wait for one cue, ask “Która godzina?”; one spoken answer, resume after clearance | Synthetic PCM, fake command and speech; check answer, cleanup and held phrase |
| Locked | Ask for a protected call; no contact disclosure | NO_PERSONAL with car exception enabled; expect unlock refusal |
| Concurrent button | Try both orders; one cue and recorder | Both orders, manual ownership and no replay |
| Speech or confirmation | Repeat phrase during prompt and reply window; no confirmation | Prepared microphone retained; no call |
| Call, AARE, headset | Switch routes, check actual input and release | Simulated focus loss and car/headset entry |
| Stop | Stop in notification during release and listening; no stale command | Cancel pending and active requests; late hit ignored |
| Missing Marmalade, busy mic, denied focus | Check feedback and subsequent manual use | Inject adapter failures; expect terminal fault or sound-in-use |

Repeat on API 33 and Pixel 9 API 37 only after model approval, power evidence
and updated notification wording. Record phrase-end to first audible cue
separately from inference latency and verify Marmalade receives only post-cue
speech. No live recognition, hardware release, lock-screen, audio routing,
latency or power results are available. Current devices should only be used
for the counting checks above.
