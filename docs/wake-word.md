# Epic 1 · “Hej, Offka” — offline phone activation

**In review, post-MVP.** 1.17 → 1.18 → 1.19 → 1.20. The car trial (1.8) stays independent. Balanced v6 ([model card](../experiments/wakeword/MODEL_CARD.md)) is accepted for a personal debug trial only; it does not meet the release targets below. 1.20 lets v6 start Sessions in debug builds through the assistant panel (AD-15), with the setting Wyłączona / Tylko przy ładowaniu / Zawsze. Release builds stay without the detector. The gesture, phone button, AARE and headset controls must work without it.

The [Pixel 9 probe](../experiments/wakeword/README.md) found no public enrollment path on GrapheneOS 17. It captured 16 kHz audio in the foreground. Two separate five-minute intervals each consumed 30 mAh with the screen on. Neither ran inference. Screen-off cost is unknown.

## 1.17 · Detect “Hej, Offka” offline

**Deliverable:** a reproducible model evaluation in `experiments/wakeword/`, with a model card and an explicit proceed/retrain/stop decision. No production microphone changes.

1. Train a Polish [microWakeWord](https://github.com/kahrendt/microWakeWord) streaming candidate. Start with licensed synthetic examples and consenting speakers. Keep personal recordings outside Git. Separate speakers and source clips across training, tuning and test sets. Include near misses (“hej”, “Offka”, “hej, owca”), Polish conversation, radio, music and road noise.
2. Record training revision, data rights, runtime and model licenses, checksum, preprocessing parameters, score threshold, consecutive-window rule and rearm condition. Verify redistribution rights before bundling any weights or dependencies.
3. Run a local quantized TFLite candidate without Play services or downloads. Match the training frontend, including feature scaling and streaming state. Compare fixed PCM fixtures against reference features and decisions. Feed silence, partial frames and irregular chunks including 100 ms chunks from `SpeechRecorder.kt`. Reset state on interruption.
4. Measure on Pixel 9 using the production `VOICE_RECOGNITION` source as well as the probe's `MIC`. Report results separately. The probe must explicitly distinguish real inference from sample counting.

**Acceptance:** Given a frozen model and threshold, replay at least 200 unseen utterances across speakers, distances and noise levels and 72 hours of negative material. Report detections/attempts by condition, duplicate triggers, false activations per monitored hour and p95 phrase-end-to-detection latency. Confirm the result with live Polish speech on the phone. A held phrase must produce one event. Missing or corrupt weights must disable detection safely.

**Proposed targets:** ≥95% recall, <1 false activation per 24 hours of negative audio, p95 detection <300 ms. Report actual exposure and raw counts, including zero events. Disclose uncertainty. If a target is missed or evidence is insufficient, document the gap and require a decision before advancing.

## 1.18 · Control screen-off listening

**Depends on:** a viable 1.17 model. Build behind a development flag. The detector can count hits here; session activation belongs to 1.19.

- In `core/.../port/`, define `WakeWordDetector` for streamed mono PCM16 at 16 kHz, reset and close. Keep Android and inference libraries in `app/.../voice/`. Wire one instance in `OffkaApplication.kt`. Reuse `PhoneMicrophone` / `recordSpeech` via `AudioSink`. Bound memory and processing time; reset on dropped data. Do not retain, log or forward idle speech.
- In `Options.kt`, `DataStoreOptions.kt`, `OptionsSetup.kt`, `OptionsText.kt` and `OptionsScreen.kt`, expose **„Aktywacja głosem: Hej, Offka”**, off by default. Separate preference from live state. Explain microphone use, battery cost and local processing before activation. Show **„Nasłuch aktywny”**, **„Wstrzymano”** or **„Wyłączono”** with a reason and recovery action if unavailable.
- Declare a non-exported microphone foreground service and the required foreground-service permissions in `AndroidManifest.xml`. Start only from a visible user action with `RECORD_AUDIO` and a visible notification with **„Zatrzymaj”**. Handle notification denial, blocked channel and foreground-start rejection without capture. No network permission, privileged API, boot receiver or sticky restart.
- Use a single capture coordinator shared with normal sessions before enabling continuous monitoring. Stop and await recorder release before granting a competing owner. Suspend for calls, other active capture, car or headset sessions, and OFFKA speech. Recheck eligibility before resuming; if Android requires a visible restart, prompt the user. Stop overrides any pending restart.

**Acceptance:** Given a fresh install or upgrade, opening OFFKA does not start capture or request new permissions. Given active monitoring, screen lock leaves detection functional. Stop, revoked permission, microphone privacy toggle, service termination and model failure release capture and invalidate queued events. A fresh process requires explicit rearming. Verify on API 33 and Pixel 9 API 37, including a denied start. No application log contains PCM, features, transcripts or personal content.

**Power trial:** Compare monitoring off against full preprocessing and inference on, with identical screen-off, unplugged conditions, radios, sound exposure and thermal state. Alternate order for at least three matched pairs of at least one hour per interval. Record charge counters, duration, processed frames, gaps, hits and device state without waking the display. Reject charging, invalid counters, unmatched workloads or suspended inference. Report median and range of paired incremental mA. Validate the proposed <3 percentage points of battery per day against matched 24-hour runs before claiming it. Mark inconclusive data explicitly.

## 1.19 · Start a phone session by voice

**Depends on:** 1.18 lifecycle and power evidence. Deliver a normal Polish conversation from an armed, idle phone.

1. In `TurnTransition.kt`, `TurnState.kt` and `TurnMachine.kt`, introduce a wake event tied to the active monitoring generation. Handle it without assuming a visible `Screen` or forcing a background activity launch. Discard stale events and duplicates. Manual entry wins a concurrent start. A wake event can only request a session; it cannot confirm a pending action.
2. Suspend detection, drain and release its recorder, clear model state and discard pre-cue audio. On release failure abort safely. Use existing audio focus, first-listening sound and `MarmaladeSpeechRecognition` via `MarmaladeConnector`. Pass only the command after the cue. Preserve 1.16 follow-up behavior, including the prepared microphone, and normal lock-screen restrictions. The phrase never authenticates the speaker.
3. Keep detection suspended throughout speech, follow-ups and cancellation. Resume only after all session resources are released, the current generation remains armed and the phrase has cleared. Preserve `CarMicrophone` and `SystemHeadset` routing. Document opt-in, notification, limitations and stop behavior in both usage guides before release.

**Verification:** Add deterministic `core/src/test` transition tests, `app/src/test` adapter tests and on-device trials. Run `./gradlew :core:test :app:testDebugUnitTest` and the probe tests. Record each scenario, expected result and actual result:

| Given | When | Then |
|---|---|---|
| Armed and screen off | “Hej, Offka”, cue, “Która godzina?” | One cue, one answer, return to monitoring; report phrase-to-cue latency separately |
| Locked phone | Request a protected personal action | Existing lock policy applies; no disclosure or bypass |
| Detector hit and manual button together | Events arrive in either order | One session, one microphone owner, no delayed second start |
| Speaking or waiting for confirmation | OFFKA or a bystander repeats the phrase | No re-entry or implicit confirmation |
| Call, AARE or headset takes priority | Route changes or focus is lost | Detector yields; existing controls and microphone selection work |
| User stops during handoff | Late hit or completion arrives | No restart, residual capture or stale command |
| Marmalade missing, focus denied or microphone busy | Activation is attempted | Bounded failure, clear feedback, no retry loop; manual controls remain usable |

**Out of scope:** custom phrases, voice identity, always-on transcription, DSP enrollment, car/headset wake detection and automatic listening after reboot.

## 1.20 · Wake OFFKA like the assistant gesture

**Depends on:** 1.19 handoff; Balanced v6 accepted for a debug trial only. Acceptance criteria: [epics](../_bmad-output/planning-artifacts/epics.md#story-120-wake-offka-like-the-assistant-gesture). A detection sends `Wake`; the bottom panel attaches to that Session without a second start (AD-15). Setting „Aktywacja głosem”: Wyłączona (default) / Tylko przy ładowaniu / Zawsze. Opcje show activations since start. Training stays separate and never starts Sessions.
