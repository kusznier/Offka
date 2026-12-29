"""Train Balanced v6 from the two continuous sessions and earlier training pools.

Fixed holdout sets (original/live/recent) are evaluated only after fitting and
never used for training or variant selection.
"""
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
from compare_models import augment, histories, metrics, partition, traces
from continuous import RATE, pcm, read_session
from replay import scorer
from train_v5 import fit_model, read_clip, safe_eval


def clips_from(p, view, max_clips, seed=1726):
    """Contiguous four-second clips on an integer grid; cap deterministically."""
    candidates = []
    for left, right in view["unreviewed_background"]:
        start = left
        while start + 4 * RATE <= right:
            candidates.append((start, start + 4 * RATE))
            start += 4 * RATE
    if len(candidates) > max_clips:
        picks = np.linspace(0, len(candidates) - 1, max_clips).round().astype(int)
        candidates = [candidates[i] for i in dict.fromkeys(picks)]
    out = []
    for start, end in candidates:
        raw = pcm(p, (start, end))
        out.append(dict(source=f"bg:{start}:{end}", label="bg",
                        pcm=np.frombuffer(raw, "<i2").copy()))
    return out


def split_pos(rows, val_every):
    ordered = sorted(rows, key=lambda r: r["source"])
    val = [r for i, r in enumerate(ordered) if i % val_every == val_every - 1]
    train_rows = [r for r in ordered if r not in val]
    return train_rows, val


def load_continuous(p):
    view = read_session(p)
    rows = [dict(source=f"cont:{a}:{b}", label="positive",
                 pcm=np.frombuffer(pcm(p, (a, b)), "<i2").copy())
            for a, b in view["positives"]]
    return view, rows


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--c1", type=Path, required=True)
    ap.add_argument("--c2", type=Path, required=True)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--bg-weight", type=float, default=1.0)
    ap.add_argument("--seed", type=int, default=1721)
    ap.add_argument("--epochs", type=int, default=14)
    args = ap.parse_args()
    os.umask(0o077)
    root = samples.external(Path.home() / "Library/Application Support/OFFKA/samples-wkgr5ejj")
    v4 = root.parent / "balanced-v4-lej6ex35"
    groups = partition(samples.load(root / "wake-samples"), json.loads((root / "run-02/split.json").read_text()))
    rows = list(groups["train"])
    v4split = json.loads((v4 / "split.json").read_text())
    added = 0
    for folder, label in [("manual", "positive"), ("HIT", "noise"), ("NEAR", "noise"), ("SOUND", "noise")]:
        for f in sorted((v4 / "clips" / folder).glob("*.wav")):
            r = read_clip(f, label)
            if v4split.get(r["source"]) == "train":
                rows.append(r)
                added += 1
    if added != 27:
        raise ValueError(f"expected 27 v4 training clips, got {added}")

    view1, pos1 = load_continuous(args.c1)
    view2, pos2 = load_continuous(args.c2)
    p1_train, p1_val = split_pos(pos1, 5)   # 20 train, 5 validation
    p2_val = sorted(pos2, key=lambda r: r["source"])  # latest live session stays validation
    rows.extend(p1_train)
    bg1 = clips_from(args.c1, view1, 300)
    bg2 = clips_from(args.c2, view2, 70)
    bg1_val = [r for i, r in enumerate(bg1) if i % 5 == 4]
    bg1_train = [r for i, r in enumerate(bg1) if i % 5 != 4]
    bg2_val = [r for i, r in enumerate(bg2) if i % 5 == 4]
    bg2_train = [r for i, r in enumerate(bg2) if i % 5 != 4]
    bg_train = bg1_train + bg2_train
    bg_val = bg1_val + bg2_val
    out = samples.external(args.out)
    out.mkdir(mode=0o700)
    tempfile.tempdir = os.environ["TMPDIR"] = str(out)
    os.environ["TF_CPP_MIN_LOG_LEVEL"] = "2"
    sys.path.insert(0, str(train.LOCAL / "mww"))
    import tensorflow as tf
    tf.config.threading.set_intra_op_parallelism_threads(4)
    tf.config.threading.set_inter_op_parallelism_threads(1)
    tf.config.experimental.enable_op_determinism()

    path = fit_model(out / "model", rows, bg_train, bg_train, args.bg_weight,
                     args.seed, epochs=args.epochs)
    res = dict(
        training_clips=len(rows), added_v4=added,
        p1_positive_train=len(p1_train), p1_positive_val=len(p1_val),
        p2_positive_val=len(p2_val), background_train=len(bg_train),
        background_val=len(bg_val), bg_weight=args.bg_weight,
        model=str(path), sha256=train.digest(path.read_bytes()), rule=[.75, 200],
    )
    validation_sets = {
        "old": groups["validation"],
        "p1_pos": p1_val,
        "p2_pos": p2_val,
        "background": bg_val,
    }
    for name, items in validation_sets.items():
        res["validation_" + name] = safe_eval(items, path)
    # The fixed holdouts are reported only; they were never loaded into training.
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
