"""Generate local debug assets for Balanced v5 from private weights and synthetic PCM."""
from pathlib import Path
import os
import struct

import numpy as np

from compare_models import histories
from replay import scorer
from train import digest, synth

os.umask(0o077)
base = Path.home() / "Library/Application Support/OFFKA"
model = base / "continuous-onr4j35d/run-v5-w2/model/offka.tflite"
data = model.read_bytes()
sha = "d94992664031764f92081fc04857bd33fc152e97be96b1f3b05f321db5b5bf11"
if digest(data) != sha:
    raise ValueError("unexpected v5 candidate")

score = scorer(model)
rng = np.random.default_rng(20261229)
pcm = np.zeros(80173, np.int16)
pcm[4000:12000] = rng.normal(0, 800, 8000)
for start, voice in [(16000, "m3"), (48000, "f3")]:
    speech = synth(voice, 175, "hej, Offka")
    pcm[start:start + len(speech)] = speech
fixture = bytearray(pcm.astype(">i2").tobytes())
high = low = hits = 0
armed = True
scores = []
for history in histories(pcm, 10):
    value = score(history)
    scores.append(value)
    high = high + 1 if value >= .75 else 0
    low = low + 1 if value < .3 else 0
    hit = armed and high >= 20
    if hit:
        hits += 1
        armed = False
    elif low >= 50:
        armed = True
    fixture.extend((history[-1] * 256).astype(">u2").tobytes())
    fixture.extend(struct.pack(">f??", value, hit, armed))
print("frames", len(scores), "max", max(scores), "hits", hits)
out = base / "balanced-v5-assets"
out.mkdir(exist_ok=True)
for suffix, payload in {
    "tflite": data,
    "sha256": sha.encode(),
    "rule": struct.pack(">fi", .75, 20),
    "check": fixture,
}.items():
    (out / ("offka." + suffix)).write_bytes(payload)
