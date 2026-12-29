# Pixel 9 offline wake probe

## Observed on GrapheneOS Android 17 (tokay, API 37), 2026-12-29

* `service list` included `android.hardware.soundtrigger3.ISoundTriggerHw/default`,
  `soundtrigger` and `soundtrigger_middleware`. This establishes registration only.
* Without recognition metadata the role controller rejected the service. With
  the private, always-error recognition stub, `cmd role` granted ASSISTANT,
  `dumpsys voiceinteraction` showed `mComponent=app.kusz.wakeprobe/.Probe`,
  and `onReady` ran. Before any microphone request, `checkSelfPermission`
  returned denied for RECORD_AUDIO, CAPTURE_AUDIO_HOTWORD, MANAGE_SOUND_TRIGGER
  and MANAGE_VOICE_KEYPHRASES. RECORD_AUDIO can be requested separately.
* Public 37.1 stubs contain neither `AlwaysOnHotwordDetector` nor its factory
  on `VoiceInteractionService`. Verify with
  `javap -classpath "$ANDROID_HOME/platforms/android-37.1/android.jar" android.service.voice.VoiceInteractionService android.service.voice.AlwaysOnHotwordDetector`
  (expected class-not-found for the second class).
  Both the bound app and `adb shell cmd package query-activities --brief -a com.android.intent.action.MANAGE_VOICE_KEYPHRASES`
  found zero enrollment handlers. No enrolled models appeared in the initial
  voice dump. No enrollment was launched or changed. There is no demonstrated
  public path here to enroll or recognize “Hej, Offka”; vendor capabilities
  and phrase accuracy remain unknown.
* Role, assistant component, empty interaction setting, absence of an active
  implementation and probe removal verified after the test. The original
  Marmalade recognition setting was unchanged.
* The role test did not use the microphone. After restoring OFFKA, we ran
  the standalone Listen activity with user permission and the screen on.
  No matching wake model was supplied or bundled.

### Standalone measurements

| Interval | Duration (ms) | Charge (µAh) | Samples | Mean device current |
|---|---:|---|---:|---:|
| Idle | 300096 | 4282500 → 4252500 | 0 | 359.885 mA |
| Microphone | 300064 | 4252500 → 4222500 | 4798078 | 359.923 mA |

Both intervals timed out normally. AppOps reported 300.020 s of microphone
use. USB was reconnected between intervals and the app reported no paired
comparison. These are separate readings. Both consumed 30 mAh; the apparent
0.038 mA difference comes entirely from the 32 ms duration difference.
This single comparison cannot resolve microphone overhead. Screen-off use,
background capture, classifier accuracy and inference power remain untested.

## 1.17 · Reproduce the local model trial

See [MODEL_CARD.md](MODEL_CARD.md) for the frozen result and decision.
On arm64 macOS with uv, Python 3.11, JDK 17+, Git and eSpeak NG 1.52.0
with Polish data, start at repository root:

```sh
cd experiments/wakeword
uv venv --python 3.11 build/env
uv pip install --python build/env/bin/python -r training/requirements.txt
git clone https://github.com/kahrendt/microWakeWord training/local/mww
git -C training/local/mww checkout --detach 4665173cd35f1cff9a61e06fc427f124766c488e
build/env/bin/python training/train.py
build/env/bin/python -m unittest discover -s training
build/env/bin/python training/replay.py tune
build/env/bin/python training/replay.py test
cd ../..
python3 experiments/wakeword/test_probe.py
ANDROID_HOME=/opt/homebrew/share/android-commandlinetools ./gradlew -PwakeProbe :wakeword:assembleDebug
experiments/wakeword/build/env/bin/python experiments/wakeword/training/check_apk.py
```

Clone once. Training replaces the local candidate; preserve any previous
experiment separately before rerunning. The initial local snapshot is in
`training/local/v1/`. Tuning saves `grid.json` and `frozen.json` under
`training/local/`. Test checks source separation, writes `test.json` and checks
Java parity before writing the synthetic preflight fixture. The entire
ignored `training/local/assets/` directory goes into the debug APK; reserve
it for these generated files. Keep personal material outside the repository.
Gradle clean removes the virtual environment under `build/`.

### Reuse in a later opt-in debug build

**Rejected for commands.** Only isolated diagnostic counters are authorized.
Never connect hits to session activation, authentication or actions. Keep
the feature disabled by default. No app or core changes are required to
build this probe. For a future explicitly gated debug source set, use:

* Java root `experiments/wakeword/detector/java/`, containing only
  `app/kusz/wakeprobe/{Detector,Stream}.java`. Exclude the probe activity,
  services and manifest.
* Assets root `experiments/wakeword/training/local/assets/` containing
  `offka.tflite`, `offka.sha256`, `offka.rule` (big-endian float and int)
  and `offka.check` (synthetic fixture). Generate locally as above.
* Dependency `debugImplementation("com.google.ai.edge.litert:litert:1.4.0")`
  under the same opt-in flag. Keep sources, dependency and assets out of release.
* Construct `app.kusz.wakeprobe.Detector(context)` on a single worker thread
  before capture. It requires a debuggable process and runs a synthetic
  self-test. Call `feed(short[] pcm, int count)` for 16 kHz mono PCM16.
  Read `windows()`, `score()` and `hits()` on that thread; `reset()` on
  discontinuities and `close()` on stop. Treat initialization or inference
  failure as disabled; release capture. The class owns no microphone,
  permissions, storage, network access or command callbacks.

### Pixel trial without role changes

Use an authorized Pixel 9. Check `adb -s SERIAL shell pm list packages -u app.kusz.wakeprobe`
first; stop if already present. Do **not** run `probe.sh` for this trial.

```sh
adb -s SERIAL install -R experiments/wakeword/build/outputs/apk/debug/wakeword-debug.apk
adb -s SERIAL shell am start -n app.kusz.wakeprobe/.Listen
```

Select **MIC • Hej, Offka**, tap Start, grant permission and tap Start
again when ready. Model integrity and synthetic parity must pass before
capture. Watch windows (~50/s), latest score and cumulative hits. Speak
the phrase, sustain it, pause, try near misses and tap Stop. Record counts,
attempts, distance, noise and interruptions separately for each run. Repeat
with **VOICE_RECOGNITION • Hej, Offka**. Stop, backgrounding, loss of access,
silencing, two seconds without signal or five minutes ends the stream.
No live audio is saved. Uninstall only the fresh trial package with
`adb -s SERIAL uninstall app.kusz.wakeprobe`.

## Historical role and PCM probe · run from repository root

Set `ANDROID_HOME` to the SDK with platform 37.1 and build tools 37.0.0.
Use a trusted local debug build. Keep user 0 active and avoid concurrent
package or role changes. The launcher accepts only the observed OFFKA baseline.

```sh
./gradlew -PwakeProbe :wakeword:assembleDebug
python3 experiments/wakeword/test_probe.py
adb devices -l
experiments/wakeword/probe.sh SERIAL
```

Default mode never starts capture. For manual testing append `--manual`.
The launcher waits for Enter; keep it open. Grant microphone permission by
tapping Start, then tap Start again only when ready to record. Stop, leaving
the activity, lost access, silencing, two seconds without signal, or the
five-minute timeout ends capture. In **MIC • PCM only**, in-memory PCM is processed: 16 kHz
mono 16-bit, reads up to 320 samples, nonzero check and sample count. No
network, speech engine, inference, saved audio or wake decisions.

## Matched measurement

After permission setup, unplug all power, let temperature settle and keep
the same foreground screen, brightness, radios, ambient sound and background
load. Tap Measure idle, note the result, then Start and let both runs time
out without switching apps. Reconnect USB **before** pressing Enter for cleanup.
The screen stays on in both intervals. Record elapsed ms and start/end µAh;
expect roughly 4.8 million samples for listening. Discard interrupted runs,
missed audio, power transitions, screen changes or invalid counters. The app
samples power and screen state about once a second; brief changes can escape
detection. It uses `(start − end) × 3600 / elapsed_ms` mA and subtracts
idle from listening for consecutive valid 300–301 s intervals.
Repeat at least three pairs and report median and range. Counter quantization,
thermal drift and unrelated system activity can dominate short runs. This
measures foreground PCM overhead only. No daily extrapolation.

## Recovery after disconnect or interrupted cleanup

Reconnect the same Pixel, replace SERIAL with the recorded serial, confirm
user 0, and compare with the printed baseline. Only remove the package if it
was newly installed by this run. If installation was interrupted, first verify
its identity. Restore through the role manager and repeat the checks after
the role settles:

```sh
adb -s SERIAL shell am get-current-user
adb -s SERIAL shell cmd role add-role-holder --user 0 android.app.role.ASSISTANT app.kusz.offka
adb -s SERIAL uninstall app.kusz.wakeprobe
adb -s SERIAL shell cmd role get-role-holders --user 0 android.app.role.ASSISTANT
adb -s SERIAL shell settings --user 0 get secure assistant
adb -s SERIAL shell settings --user 0 get secure voice_interaction_service
adb -s SERIAL shell dumpsys voiceinteraction
adb -s SERIAL shell pm list packages -u app.kusz.wakeprobe
```

Expect `app.kusz.offka`, `app.kusz.offka/.surface.AssistActivity`, empty
interaction service, `(No active implementation)` and no package. If the
component differs, reselect OFFKA in Default apps → Digital assistant and
verify again. Do not edit secure settings directly.
