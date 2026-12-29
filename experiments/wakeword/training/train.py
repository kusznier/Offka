import argparse
import hashlib
import io
from pathlib import Path
import subprocess
import sys
import wave
from concurrent.futures import ThreadPoolExecutor

import numpy as np

ROOT = Path(__file__).resolve().parent
LOCAL = ROOT / "local"
REV = "4665173cd35f1cff9a61e06fc427f124766c488e"
MODEL = LOCAL / "assets/offka.tflite"
SEED = 1718
FRAME, WIDTH, HISTORY = 320, 32, 64


def digest(data):
    return hashlib.sha256(data).hexdigest()


phase = np.outer(np.arange(FRAME), np.arange(1, WIDTH + 1)) * (2*np.pi*4/FRAME)
basis = np.rint(256*np.stack([np.cos(phase), np.sin(phase)], axis=-1))


def features(pcm):
    if pcm.ndim != 1 or pcm.dtype != np.int16 or len(pcm) < FRAME:
        raise ValueError("need mono PCM16 and at least one frame")
    frames = pcm[:len(pcm)//FRAME*FRAME].reshape(-1, FRAME)
    magnitude = np.abs(frames @ basis.reshape(FRAME, -1)).reshape(-1, WIDTH, 2).sum(2)
    log = np.frexp(magnitude)[1].astype(np.float32)
    return (log - log.mean(axis=1, keepdims=True))/8


def synth(voice, speed, text):
    data = subprocess.check_output(["espeak-ng", "--stdout", "-v", "pl+"+voice,
                                    "-s", str(speed), "-z", text])
    with wave.open(io.BytesIO(data)) as w:
        raw = np.frombuffer(w.readframes(w.getnframes()), "<i2")
        x = np.interp(np.arange(0, len(raw), w.getframerate()/16000), np.arange(len(raw)), raw)
    return x[:np.flatnonzero(abs(x) > 100)[-1]+1].astype(np.int16)


POS = ("hej, Offka", "hej Offka", "hej Ofka!")
NEG = ("hej", "Offka", "hej, owca", "hej Ola", "jak się masz", "hej Olek",
       "hej, kawa", "hej, owsianka", "hej, ławka", "hej, główka", "hej, Olka",
       "hej, oferta", "hej, powiedz", "hej, okno", "hej, owoc", "hej, Ola wraca",
       "wyłącz radio", "prowadź do domu", "która godzina", "skręć w prawo",
       "jutro będzie padać", "włącz światło", "zadzwoń do mamy", "dzień dobry")
SPLITS = {
    "train": ("m1 m2 m4 f2 f3 f4 adam Alicia benjamin linda shelby Alex ed Gene Lee Max",
              (143, 156, 169, 182, 195, 208)),
    "tune": ("Andrea edward", (148, 166, 184, 202)),
    "test": ("Annie boris david belinda", (145, 154, 163, 172, 181, 190, 199, 205)),
}


def corpus(split):
    rng = np.random.default_rng(SEED + list(SPLITS).index(split))
    voices, speeds = SPLITS[split]
    training = split == "train"
    length = FRAME*HISTORY if training else 48000
    jobs = [(v, s, t) for v in voices.split() for s in speeds for t in POS+NEG]
    sources = set()
    with ThreadPoolExecutor(4) as pool:
        for (voice, speed, text), raw in zip(jobs, pool.map(lambda job: synth(*job), jobs)):
            source = digest(raw.tobytes())
            if source in sources:
                continue
            sources.add(source)
            target = text in POS
            offsets = [0]
            if training:
                # Window right edge relative to the annotated phrase end, in samples.
                offsets = (list(rng.integers(160, 3520, 14)) +
                           list(-rng.integers(1280, max(1281, len(raw)*3//4), 6)) +
                           list(rng.integers(9600, 19200, 3)) if target else
                           [rng.integers(-len(raw)//2, 0), rng.integers(0, 4800), rng.integers(4800, 18500)])
            for offset in offsets:
                end = length-int(offset) if training else int(rng.integers(27000, 34000))
                noise = int(rng.choice([0, 12, 45, 120, 250]))
                x = rng.normal(0, noise, length)
                start = end-len(raw)
                a, b = max(0, start), min(length, end)
                x[a:b] += raw[a-start:b-start]*rng.uniform(.25, 1.2)
                yield dict(split=split, speaker=voice, source=source,
                           condition=f"{voice}/noise{noise}", synthetic=True,
                           pcm=x.clip(-32768, 32767).astype(np.int16),
                           end=end if target and 0 <= offset < 4800 else None)
    for j in range(240 if training else 20):
        x = rng.normal(0, rng.uniform(5, 800), length)
        if j == 0 and training:
            x.fill(0)
        elif j % 2:
            x = np.convolve(x, np.ones(12)/4, "same")
        pcm = x.astype(np.int16)
        yield dict(split=split, speaker=split+"-noise", source=digest(pcm.tobytes()),
                   condition="noise", synthetic=True, pcm=pcm, end=None)


def validate(rows):
    owners = {}
    seen = set()
    for r in rows:
        pcm, end = r["pcm"], r["end"]
        if (r["split"] not in ("train", "tune", "test") or pcm.dtype != np.int16
                or pcm.ndim != 1 or len(pcm) < FRAME*HISTORY
                or end is not None and not 0 < end <= len(pcm)):
            raise ValueError("invalid or short recording")
        for key in ("speaker", "source"):
            value = r[key]
            if not value or owners.setdefault((key, value), r["split"]) != r["split"]:
                raise ValueError(f"missing or overlapping {key}")
        clip = digest(pcm.tobytes())
        if clip in seen:
            raise ValueError("duplicate clip")
        seen.add(clip)


def train(extra=(), output=LOCAL):
    upstream = LOCAL / "mww"
    if subprocess.check_output(["git", "-C", upstream, "rev-parse", "HEAD"]).decode().strip() != REV:
        raise ValueError("wrong upstream revision")
    sys.path.insert(0, str(upstream))
    import tensorflow as tf
    from microwakeword import inception
    tf.keras.utils.set_random_seed(SEED)
    tf.config.experimental.enable_op_determinism()
    rows = list(corpus("train"))
    rows.extend(extra)
    validate(rows)
    train_rows = [r for r in rows if r["split"] == "train"]
    x = np.stack([features(r["pcm"]) for r in train_rows])
    y = np.array([r["end"] is not None for r in train_rows], np.float32)
    parser = argparse.ArgumentParser()
    inception.model_parameters(parser)
    flags = parser.parse_args(["--cnn2_filters1", "16,16", "--cnn2_filters2", "16,16"])
    model = inception.model(flags, (HISTORY, WIDTH), None)
    model.compile("adam", "binary_crossentropy", metrics=["accuracy"])
    print("windows", len(y), "positive", y.sum(), flush=True)
    model.fit(x, y, epochs=16, batch_size=64, verbose=2, class_weight={0: 1., 1: 2.5})
    model.export(str(output/"saved"))
    converter = tf.lite.TFLiteConverter.from_saved_model(str(output/"saved"))
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.representative_dataset = lambda: ([sample[None]] for sample in x[::10])
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    data = converter.convert()
    target = output/"assets/offka.tflite"
    target.parent.mkdir(exist_ok=True)
    target.with_suffix(".check").unlink(missing_ok=True)
    target.write_bytes(data)
    target.with_suffix(".sha256").write_text(digest(data))
    print(digest(data))


if __name__ == "__main__":
    train()
