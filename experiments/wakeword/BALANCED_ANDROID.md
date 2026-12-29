# Balanced v6 · Pixel 9 diagnostic trial

Local arm64 debug only. Accepted for a personal debug trial only (1.20): with
**Aktywacja głosem** set in Opcje, a hit starts one Session through the
assistant panel. Release builds have no detector. The [model card](MODEL_CARD.md) reports two false
clips out of 14 negatives. Synthetic parity says nothing about live recall,
false alarms, battery, thermal throttling or long-running capture.

## Reproduce from repository root

Use the local Python environment from [README](README.md), eSpeak NG and
the frozen `samples-wkgr5ejj/comparison-03` under `~/Library/Application Support/OFFKA`.
Only the native preparation step fetches public source files. It checks
the combined SHA-256 of TensorFlow v2.19.1 microfrontend (Apache-2.0)
and KissFFT 131.1.0 (BSD-3-Clause), preserving original headers under
`experiments/wakeword/build/balanced` and packaging the license texts and
copyright notices. Keep the APK and generated files private.

```sh
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
sdkmanager --sdk_root="$ANDROID_HOME" 'ndk;27.2.12479018'
w=experiments/wakeword
"$w/build/env/bin/python" "$w/training/native_balanced.py"
"$w/build/env/bin/python" "$w/training/balanced_assets.py"
./gradlew --offline -PwakeBalanced :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease
python3 "$w/check_listening.py" --balanced
adb -s 54010DLAQ007EW install -r --user 0 app/build/outputs/apk/debug/app-debug.apk
adb -s 54010DLAQ007EW shell am broadcast --user 0 -n app.kusz.offka.debug/app.kusz.offka.voice.BalancedCheck
```

`balanced-v6-assets` under the same private OFFKA directory receives only
the model, checksum, rule and synthetic fixture. Build it with
`training/balanced_v6_assets.py` from the private v6 export. SHA-256 of
`run-v6-ep12/model/offka.tflite`:
`ddd6a503610ec75f0920fe994477b52b03aa4b2b2190280b233e24a432680492`.
Ordinary debug omits the experiment. `-PwakeListening` alone retains DFT;
use `check_listening.py` with no arguments or `--enabled` respectively
after rebuilding debug. The APK output path is shared across builds.

## Signal and evidence

Mono PCM16 at 16 kHz, 480 samples then 160 per frame. TF defaults except
30 ms window, 40 channels and PCAN enabled: 125–7500 Hz, smoothing bits
10, even/odd .025/.06, minimum .05, PCAN .95/80/21, log shift 6.
No context expansion, stride 1, no tail padding, unsigned output divided
by 256 into zero-initialized float32 history `[1,126,40]`. Trigger on
20 consecutive scores ≥0.75; rearm on 50 consecutive scores <0.3.

The DUMP-protected broadcast and pre-capture check use seeded noise,
silence and two synthesized utterances (80,173 samples). Python uses
`compare_models.histories` and `replay.scorer`. Two chunk patterns include
partial hops and reset with a pending tail. Require exact features,
decisions and readiness and score error ≤1/256; broadcast result 1 means pass.
Pixel 9 (Balanced v3): LiteRT 1.4.0 without XNNPACK failed (52/998 scores
differed, max 0.04296875, zero feature or decision differences). With
XNNPACK on for Balanced, same fixture: 499 frames and one hit per pass,
zero differences including scores. About two seconds for both passes
including setup; this is startup overhead, not a live latency measurement.

For Balanced v5 on Pixel 9, XNNPACK gives 499 frames and one hit per pass
with identical features and decisions, but 68/998 intermediate scores
differed by at most 0.05078125 (without XNNPACK: 46/998, max 0.0546875).
The checker therefore requires exact features and decisions and bounds
score drift by 1/16; it does not alter the model or the fixture. A live
trial is still needed to check whether drift affects borderline scores.

## Manual trial only

Follow [collection instructions](COLLECTION.md). The simplified **Trening
OFFKI** screen has only a status, one large **Hej, Offka** marker button,
counters, and start/stop controls; no live graph or scrolling log is shown.
Starting a session records the entire microphone stream locally (up to 30
minutes, including screen-off/background) until stopped or timed out. The
model only supplies diagnostic counts and never starts a command session.
Check the foreground notification and its **Zatrzymaj** action, microphone
indicator, locked-screen operation, fresh consent, and both stop paths with
informed consent. Old recordings remain untouched. No live capture was
performed by the agent for this verification; the synthetic self-check ran
without opening the microphone.

## Debug wake activation (1.20)

`WakeService` is a separate, non-sticky microphone foreground service with
its own **Aktywacja głosem** channel and **Zatrzymaj** action. It starts
only from the visible Opcje screen when the setting is **Tylko przy
ładowaniu** or **Zawsze**, never after a reboot. Each pass loads v6, verifies
the fixture, records until one hit and releases the recorder before
`TurnEvent.Wake` is sent. The panel attaches with `ShowWake` when
**Display over other apps** is granted; otherwise the Session runs headless.
Listening resumes only after the Session has released its resources and the
phrase has cleared (`phraseCleared()`: armed and score <0.3). Three failed
attempts in a row pause listening. Nothing heard is stored or logged. The
training screen is unchanged and refuses to start while listening is on.
