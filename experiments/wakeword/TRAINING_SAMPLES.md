# Offline personal experiment

Use the existing pinned environment and upstream checkout in [README.md](README.md)
and the private folder from [COLLECTION.md](COLLECTION.md). Run from
`experiments/wakeword`. Keep the machine offline, with a private, unsynced
directory outside Git. Set `clips` to the extracted `wake-samples` directory
and `run` to a new sibling path. Treat model outputs as sensitive too.

```sh
build/env/bin/python training/samples.py check "$clips"
build/env/bin/python training/samples.py train "$clips" --run "$run"
build/env/bin/python training/samples.py evaluate "$clips" --run "$run"
```

No automatic import, device access or publication. Import reads in memory.
Only the five exact folder names and canonical UUID WAVs with the Android
header and 48,000 samples are accepted. Links, duplicate IDs and repeated
PCM are rejected. At least two originals per label are required. Freeze the
collection before starting: sorting by PCM SHA-256 reserves the first fifth
(minimum one) per category before augmentation. The run checks a fingerprint
of labels, sources and splits. Adding recordings can reshuffle partitions;
never reuse these tests as fresh evidence across changed collections.

Training adds local windows to the original eSpeak and procedural training
corpus, using the existing architecture, optimizer and TFLite calibration.
Positive alignment estimates the last energetic 20 ms frame, then uses ten
window ends through +200 ms. Background sound can corrupt this estimate.
Negatives use 100 ms spacing including zero-padded starts. Gain and noise
augmentation apply only to training. Outputs go to `saved/` and `assets/`
inside the new run; no APK asset update. Do not distribute or activate.

Evaluation resets per untouched clip and counts events and clips with any
hit by class at 0.9375 for seven frames, rearming after 25 below 0.3.
Hits on any negative are false alarms. Positive clips lack end annotations;
early events can inflate detection. This is a correlated single-user check,
with no speaker independence, latency or continuous field-rate evidence.
Reserve new speakers, sessions and long background runs before any decision.

## Frontend comparison

```sh
build/env/bin/python -m unittest discover -s training
build/env/bin/python training/compare_frontends.py
```

At microWakeWord `4665173cd35f1cff9a61e06fc427f124766c488e`,
`microwakeword/audio/audio_utils.py:28–84` defaults to the `pymicro_features`
C wrapper feeding 160 samples per call. Its alternate TensorFlow path takes
`step_ms` (default 20). We explicitly select 10 ms and reproduce that branch's
operator call with TensorFlow 2.19.1 CPU: 30 ms window, 40 channels, 125–7500 Hz,
noise reduction with 0.05 minimum remaining signal and PCAN gain control.
This uses the actual TF experimental microfrontend. The wrapper, webrtcvad
and scipy were unavailable locally; C implementation parity is unverified.

Seed 1718, three seconds of 600 Hz tone. Relative L2 change from each
frontend's own baseline on this host:

| Frontend | frames × bands | gain ×0.2 | low-pass noise | brief noise burst |
|---|---:|---:|---:|---:|
| current DFT | 150 × 32 | 0.1614 | 0.9644 | 0.4254 |
| TF microfrontend | 298 × 40 | 0.6519 | 1.6900 | 1.6437 |

Different scaling, centering and state make these descriptive only. The
synthetic perturbations do not measure real cough/wind rejection. Switching
requires retraining with roughly 126 frames for 1.28 s, recalibrating timing
and thresholds, and testing persistent noise/gain state across chunks and
resets. Next verify C parity and licensing, prototype native Android streaming,
measure CPU and power at double cadence, then compare independently trained
candidates on identical fresh held-out recordings. No deployed changes.

## Balanced personal comparison

From `experiments/wakeword`, use the original private collection parent
`$collection` containing `wake-samples/` and `run-02/`, and the earlier
personal model `$v1` with its adjacent checksum:

```sh
build/env/bin/python -m unittest discover -s training
build/env/bin/python training/compare_frontends.py
build/env/bin/python training/compare_models.py "$collection" "$v1" comparison-03
```

Use a new directory name for each run. Keep `split.json`, `freeze.json`,
`test.json`, SavedModels and TFLite files private. The old 23 tests override
the default partition. Within each remaining label reserve the first fifth
by PCM digest (floor, minimum one): 79 train, 18 validation (7 positive,
2 offka, 3 similar, 5 cough, 1 noise). No synthesis or validation calibration.

Seed 1721, upstream Inception with two 16-filter blocks, Adam, 12 epochs,
batch 64. Use one clean and three perturbed copies including speed, shift,
gain and white or smoothed noise. Preserve state across each clip; zero-pad
history on reset. Use 126 × 40 microfrontend frames scaled by 1/256 or
64 × 32 existing DFT frames. The first micro frame ends at 30 ms, then
every 10 ms. The synthetic prefix test verifies causal context. Android
still expects DFT inputs and timing; native streaming parity, state/reset,
CPU, licensing and device tests remain open.

Each label has equal mass per original within class. Total positive mass 4
across 13 ends 20–260 ms after estimated activity; partial prefixes add
0.5 negative mass. Other labels have mass 1 each across uniform and peak
windows. `cough` doubles cough mass; `wide` uses 24 filters per block and
six copies; `dft` matches `balanced` except for frontend and cadence.
Calibrate integer kernels on every tenth training window, float I/O.

Use exported TFLite validation scores to minimize missed positive clips +
twice negative clips with events + all events beyond the first per clip.
Grid: 0.5/0.75/0.875/0.9375/0.96875 × 80/140/200 ms consecutive;
rearm after 500 ms below 0.3. Ties prefer fixed 0.9375 × 140 ms
(14 micro or 7 DFT frames), then lower threshold, shorter duration,
then model order balanced, cough, wide, dft for equal minimum cost.
Freeze model checksums, rules and winner before test replay. Historical
models are fixed references only.
