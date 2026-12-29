"""Generate local debug assets from the frozen export and synthetic PCM only."""
from pathlib import Path
import json
import os
import struct
import numpy as np
from compare_models import histories
from replay import scorer
from train import digest, synth

os.umask(0o077)
base = Path.home()/"Library/Application Support/OFFKA"
run = base/"samples-wkgr5ejj/comparison-03"
model = run/"balanced/offka.tflite"
data = model.read_bytes()
freeze = json.loads((run/"freeze.json").read_text())
rule = freeze["validation"]["balanced"]
sha = "050360cd3d809a7a0b5057574cca7c2dffa66b69b9af6da77575f5939c855359"
if not (freeze["selected"] == "balanced" and rule["rule"] == [.75, 200]
        and digest(data) == rule["sha256"] == sha):
    raise ValueError("unexpected frozen candidate")

score = scorer(model)
rng = np.random.default_rng(20261229)
pcm = np.zeros(80173, np.int16)
pcm[4000:12000] = rng.normal(0, 800, 8000)
for start, voice in [(16000, "m3"), (48000, "f3")]:
    speech = synth(voice, 175, "hej, Offka")
    pcm[start:start+len(speech)] = speech
fixture = bytearray(pcm.astype(">i2").tobytes())
high = low = hits = 0
armed = True
scores = []
for history in histories(pcm, 10):
    value = score(history)
    scores.append(value)
    high = high+1 if value >= .75 else 0
    low = low+1 if value < .3 else 0
    hit = armed and high >= 20
    if hit:
        hits += 1
        armed = False
    elif low >= 50:
        armed = True
    fixture.extend((history[-1]*256).astype(">u2").tobytes())
    fixture.extend(struct.pack(">f??", value, hit, armed))
print(len(scores), max(scores), hits)
out = base/"balanced-v3-assets"
out.mkdir(exist_ok=True)
for suffix, payload in {"tflite": data, "sha256": sha.encode(), "rule": struct.pack(">fi", .75, 20),
                        "check": fixture}.items():
    (out/("offka."+suffix)).write_bytes(payload)
