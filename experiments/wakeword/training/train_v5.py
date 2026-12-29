"""Train Balanced v5 with one continuous labeled session; fixed tests stay untouched."""
import argparse
import json
import os
from pathlib import Path
import sys
import tempfile
from collections import Counter

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import numpy as np

import samples
import train
from compare_models import CONFIG, augment, histories, metrics, partition, traces
from continuous import RATE, pcm, read_session
from replay import scorer


def read_clip(path, label):
    data = path.read_bytes()
    if len(data) != 96044 or data[:44] != samples.HEADER:
        raise ValueError("invalid canonical clip")
    return dict(source=train.digest(data[44:]), label=label,
                pcm=np.frombuffer(data, "<i2", offset=44))


def clip4(pcm16):
    if len(pcm16) < 4 * RATE * 2:
        return np.pad(pcm16, (0, 4 * RATE * 2 - len(pcm16))).clip(-32768, 32767).astype(np.int16)
    return pcm16


def background_clips(p, count):
    view = read_session(p)
    candidates = []
    for left, right in view["unreviewed_background"]:
        # Non-overlapping four-second clips; keep one second between starts.
        start = left
        while start + 4 * RATE <= right:
            candidates.append((start, start + 4 * RATE))
            start += 5 * RATE
    if len(candidates) > count:
        picks = np.linspace(0, len(candidates) - 1, count).round().astype(int)
        candidates = [candidates[i] for i in dict.fromkeys(picks)]
    out = []
    for start, end in candidates:
        raw = pcm(p, (start, end))
        out.append(dict(source=f"bg:{start}:{end}", label="bg",
                        pcm=np.frombuffer(raw, "<i2").copy()))
    return out, view


def make_dataset(rows, bg_rows, bg_mix, config, bg_weight, seed):
    """Augment clips and sample windows; background rows are already real negative clips."""
    step, copies, cough, _ = config
    rng = np.random.default_rng(seed)
    counts = Counter(r["label"] for r in rows)
    counts["bg"] = len(bg_rows)
    x, y, weights = [], [], []
    first = 30
    def add(pcm16, label, end, copy_index):
        windows = histories(pcm16, step)
        if label == "positive":
            edges = end / 16 + np.r_[np.arange(20, 261, 20), -400, -260, -140]
            targets = [1] * 13 + [0] * 3
            mass = [4 / 13] * 13 + [.5 / 3] * 3
        elif label == "bg":
            peak = np.abs(pcm16.astype(float)).reshape(-1, 320).mean(1).argmax() * 20
            edges = np.r_[np.arange(200, 3201, 200), peak + np.arange(0, 800, 100)]
            targets = [0] * len(edges)
            mass = [bg_weight / len(edges)] * len(edges)
        else:
            peak = np.abs(pcm16.astype(float)).reshape(-1, 320).mean(1).argmax() * 20
            edges = np.r_[np.arange(200, 3201, 200), peak + np.arange(0, 800, 100)]
            targets = [0] * len(edges)
            mass = [(cough if label == "cough" else 1) / len(edges)] * len(edges)
        indices = np.rint((edges - first) / step).astype(int).clip(0, len(windows) - 1)
        x.append(windows[indices]); y.extend(targets)
        weights.extend(np.array(mass) / counts[label])
    for r in rows:
        label = r["label"]
        for i in range(copies):
            if label == "positive":
                clip, end = augment(r["pcm"], rng, i == 0)
                # Mix real ambient background into some augmented positives.
                if bg_mix and i > 0 and rng.random() < .55:
                    bg = bg_mix[int(rng.integers(len(bg_mix)))]["pcm"]
                    src = np.sqrt(np.mean(clip.astype(float) ** 2))
                    amb = np.sqrt(np.mean(bg.astype(float) ** 2))
                    if amb > 5:
                        g = rng.uniform(.15, .9) * src / amb
                        clip = (clip.astype(float) + g * bg[:len(clip)]).clip(-32768, 32767).astype(np.int16)
                add(clip, label, end, i)
            else:
                clip, _ = augment(r["pcm"], rng, i == 0)
                add(clip, label, None, i)
    if bg_rows:
        for r in bg_rows:
            # Two gains expose the model to the same real background at different levels.
            for i in range(2):
                clip = r["pcm"]
                if i:
                    clip = (clip.astype(float) * .55).astype(np.int16)
                add(clip, "bg", None, i)
    return np.concatenate(x), np.array(y, np.float32), np.float32(np.array(weights) / np.mean(weights))


def fit_model(folder, rows, bg_rows, bg_mix, bg_weight, seed, epochs=12):
    import tensorflow as tf
    from microwakeword import inception
    tf.keras.backend.clear_session()
    tf.keras.utils.set_random_seed(seed)
    cfg = CONFIG["balanced"]
    x, y, w = make_dataset(rows, bg_rows, bg_mix, cfg, bg_weight, seed)
    parser = argparse.ArgumentParser()
    inception.model_parameters(parser)
    width = ",".join([str(cfg[-1])] * 2)
    flags = parser.parse_args(["--cnn2_filters1", width, "--cnn2_filters2", width])
    model = inception.model(flags, x.shape[1:], None)
    model.compile("adam", "binary_crossentropy")
    model.fit(x, y, sample_weight=w, epochs=epochs, batch_size=64, verbose=0)
    folder.mkdir()
    model.export(str(folder / "saved"), verbose=False)
    converter = tf.lite.TFLiteConverter.from_saved_model(str(folder / "saved"))
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.representative_dataset = lambda: ([s[None]] for s in x[::10])
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    data = converter.convert()
    path = folder / "offka.tflite"
    path.write_bytes(data)
    path.with_suffix(".sha256").write_text(train.digest(data))
    return path


def safe_eval(rows, path, step=10, rule=(.75, 200)):
    # The fixed benchmark has no background class; count continuous background as noise.
    normalized = [dict(r, label="noise" if r["label"] == "bg" else r["label"]) for r in rows]
    return metrics(traces(normalized, path, step), step, rule)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--continuous", type=Path, required=True)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--bg-weight", type=float, default=1.0)
    ap.add_argument("--seed", type=int, default=1721)
    args = ap.parse_args()
    os.umask(0o077)
    root = samples.external(Path.home() / "Library/Application Support/OFFKA/samples-wkgr5ejj")
    v4 = root.parent / "balanced-v4-lej6ex35"
    groups = partition(samples.load(root / "wake-samples"), json.loads((root / "run-02/split.json").read_text()))
    rows = list(groups["train"])
    # Add v4's 27 training clips only; recent holdout and all fixed test sets stay out.
    v4split = json.loads((v4 / "split.json").read_text())
    added = 0
    for folder, label in [("manual", "positive"), ("HIT", "noise"), ("NEAR", "noise"), ("SOUND", "noise")]:
        for f in sorted((v4 / "clips" / folder).glob("*.wav")):
            r = read_clip(f, label)
            if v4split.get(r["source"]) == "train":
                rows.append(r); added += 1
    if added != 27:
        raise ValueError(f"expected 27 v4 training clips, got {added}")
    cont = read_session(args.continuous)
    sess_pos = [dict(source=f"cont:{a}:{b}", label="positive",
                     pcm=np.frombuffer(pcm(args.continuous, (a, b)), "<i2").copy())
                for a, b in cont["positives"]]
    # Deterministic session split: 5 held-out validation positives, 20 train.
    sess_pos = sorted(sess_pos, key=lambda r: r["source"])
    val_pos = sess_pos[::5]
    train_pos = [r for r in sess_pos if r not in val_pos]
    bg_all, _ = background_clips(args.continuous, 260)
    bg_val = [r for i, r in enumerate(bg_all) if i % 5 == 4]
    bg_train = [r for i, r in enumerate(bg_all) if i % 5 != 4]
    rows.extend(train_pos)
    if len(train_pos) != 20 or len(val_pos) != 5:
        raise ValueError("unexpected continuous positive split")
    out = samples.external(args.out)
    out.mkdir(mode=0o700)
    tempfile.tempdir = os.environ["TMPDIR"] = str(out)
    os.environ["TF_CPP_MIN_LOG_LEVEL"] = "2"
    sys.path.insert(0, str(train.LOCAL / "mww"))
    import tensorflow as tf
    tf.config.threading.set_intra_op_parallelism_threads(4)
    tf.config.threading.set_inter_op_parallelism_threads(1)
    tf.config.experimental.enable_op_determinism()
    path = fit_model(out / "model", rows, bg_train, bg_train, args.bg_weight, args.seed)
    val_old = groups["validation"]
    val_new = val_pos + bg_val
    res = dict(
        training_clips=len(rows), added_v4=added, continuous_positive_train=len(train_pos),
        background_train=len(bg_train), background_validation=len(bg_val),
        model=str(path), sha256=train.digest(path.read_bytes()), rule=[.75, 200],
        validation_old=safe_eval(val_old, path),
        validation_continuous=safe_eval(val_new, path),
    )
    # All locked sets are used only here, after training and without fitting.
    fixed = {
        "original": groups["test"],
        "live": [read_clip(f, f.parent.name) for f in sorted((root.parent / "live-v3-fsv8njvu").glob("*/*.wav"))],
        "recent": [read_clip(f, "positive" if f.parent.name == "manual" else "noise")
                   for f in sorted((v4 / "clips").glob("*/*.wav"))
                   if v4split.get(train.digest(f.read_bytes()[44:])) == "recent"],
    }
    for key, items in fixed.items():
        res["test_" + key] = safe_eval(items, path)
    (out / "result.json").write_text(json.dumps(res, indent=2))
    print(json.dumps({k: v for k, v in res.items() if k != "model"}, indent=2))


if __name__ == "__main__":
    main()
