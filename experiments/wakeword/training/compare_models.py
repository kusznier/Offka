"""Offline, single-collection comparison; only aggregate counts go to stdout."""
import argparse
from collections import Counter
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

import numpy as np

import samples
import train
from replay import scorer

FIXED = (.9375, 140)
# frontend step (ms), copies, cough multiplier, branch filters
CONFIG = {"balanced": (10, 4, 1, 16), "cough": (10, 4, 2, 16),
          "wide": (10, 6, 1, 24), "dft": (20, 4, 1, 16)}


def partition(rows, locked):
    if (len(rows) != 120 or set(locked) != {r["source"] for r in rows}
            or Counter(locked.values()) != {"train": 97, "test": 23}):
        raise ValueError("invalid frozen split")
    result = {key: [] for key in ("train", "validation", "test")}
    for label in samples.LABELS:
        group = [r for r in rows if r["label"] == label]
        pool = sorted((r for r in group if locked[r["source"]] == "train"),
                      key=lambda r: r["source"])
        if len(pool) < 2:
            raise ValueError("insufficient development examples")
        n = max(1, len(pool)//5)
        result["validation"].extend(pool[:n])
        result["train"].extend(pool[n:])
        result["test"].extend(r for r in group if locked[r["source"]] == "test")
    return {key: [dict(r, split=key) for r in group] for key, group in result.items()}


def augment(pcm, rng, clean):
    energy = np.abs(pcm.astype(float)).reshape(-1, 320).mean(1)
    active = np.flatnonzero(energy > max(10, energy.max()*.12))
    end = (active[-1]+1)*320 if active.size else 24000
    rate = 1 if clean else rng.uniform(.87, 1.14)
    shift = 0 if clean else rng.integers(-3200, 3201)
    # Keep the entire utterance and room for trailing positive windows.
    shift = max(shift, 0 if not active.size else -int(active[0]*320/rate))
    x = np.interp((np.arange(64000)-shift)*rate, np.arange(len(pcm)), pcm,
                  left=0, right=0)
    if not clean:
        x *= rng.uniform(.35, 1.45)
        noise = rng.normal(size=len(x))
        if rng.random() < .5:
            noise = np.convolve(noise, np.ones(64)/8, "same")
        x += noise*rng.choice([5, 30, 80, 180])
    return x.clip(-32768, 32767).astype(np.int16), round(end/rate+shift)


def histories(pcm, step):
    if step == 10:
        from compare_frontends import micro
        x = micro(pcm)/256
        length = 126
    else:
        x = train.features(pcm)
        length = 64
    padded = np.pad(x.astype(np.float32), ((length-1, 0), (0, 0)))
    return np.lib.stride_tricks.sliding_window_view(padded, length, axis=0).swapaxes(1, 2)


def dataset(rows, step, copies, cough, filters):
    rng = np.random.default_rng(1721)
    counts = Counter(r["label"] for r in rows)
    x, y, weights = [], [], []
    for r in rows:
        if r["split"] != "train":
            raise ValueError("development split leak")
        label = r["label"]
        for i in range(copies):
            pcm, end = augment(r["pcm"], rng, i == 0)
            windows = histories(pcm, step)
            first = 30 if step == 10 else 20
            if label == "positive":
                edges = end/16 + np.r_[np.arange(20, 261, 20), -400, -260, -140]
                targets = [1]*13 + [0]*3
                mass = [4/13]*13 + [.5/3]*3
            else:
                # Combine uniform coverage with windows around loud transients.
                peak = np.abs(pcm.astype(float)).reshape(-1, 320).mean(1).argmax()*20
                edges = np.r_[np.arange(200, 3201, 200), peak + np.arange(0, 800, 100)]
                targets = [0]*len(edges)
                mass = [(cough if label == "cough" else 1)/len(edges)]*len(edges)
            indices = np.rint((edges-first)/step).astype(int).clip(0, len(windows)-1)
            x.append(windows[indices])
            y.extend(targets)
            weights.extend(np.array(mass)/counts[label])
    return np.concatenate(x), np.array(y, np.float32), np.float32(weights/np.mean(weights))


def fit(folder, rows, config):
    import tensorflow as tf
    from microwakeword import inception
    tf.keras.backend.clear_session()
    tf.keras.utils.set_random_seed(1721)
    x, y, w = dataset(rows, *config)
    parser = argparse.ArgumentParser()
    inception.model_parameters(parser)
    width = ",".join([str(config[-1])]*2)
    flags = parser.parse_args(["--cnn2_filters1", width, "--cnn2_filters2", width])
    model = inception.model(flags, x.shape[1:], None)
    model.compile("adam", "binary_crossentropy")
    model.fit(x, y, sample_weight=w, epochs=12, batch_size=64, verbose=0)
    folder.mkdir()
    model.export(str(folder/"saved"), verbose=False)
    converter = tf.lite.TFLiteConverter.from_saved_model(str(folder/"saved"))
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.representative_dataset = lambda: ([s[None]] for s in x[::10])
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    data = converter.convert()
    path = folder/"offka.tflite"
    path.write_bytes(data)
    path.with_suffix(".sha256").write_text(train.digest(data))
    return path


def traces(rows, path, step):
    score = scorer(path)
    return [(r["label"], [score(x) for x in histories(r["pcm"], step)]) for r in rows]


def metrics(tracks, step, rule):
    threshold, duration = rule
    hits = dict.fromkeys(samples.LABELS, 0)
    duplicates = misses = 0
    for label, scores in tracks:
        high = low = events = 0
        armed = True
        for value in scores:
            high = high+step if value >= threshold else 0
            low = low+step if value < .3 else 0
            if armed and high >= duration:
                events += 1
                armed = False
            elif low >= 500:
                armed = True
        hits[label] += int(events > 0)
        misses += int(label == "positive" and not events)
        duplicates += max(events-1, 0)
    cost = misses + 2*(sum(hits.values())-hits["positive"]) + duplicates
    return dict(**hits, duplicates=duplicates, cost=cost)


def compare(run, groups, old):
    paths = {}
    validation = {}
    grid = [(t, d) for t in (.5, .75, .875, .9375, .96875) for d in (80, 140, 200)]
    for name, config in CONFIG.items():
        print("Training", name, flush=True)
        path = fit(run/name, groups["train"], config)
        step = config[0]
        paths[name] = (path, step)
        tracks = traces(groups["validation"], path, step)
        results = {rule: metrics(tracks, step, rule) for rule in grid}
        best = min(grid, key=lambda rule: (results[rule]["cost"], rule != FIXED, rule))
        validation[name] = dict(rule=best, tuned=results[best], fixed=results[FIXED],
                                sha256=train.digest(path.read_bytes()))
    winner = min(validation, key=lambda name: validation[name]["tuned"]["cost"])
    freeze = dict(selected=winner, validation=validation)
    (run/"freeze.json").write_text(json.dumps(freeze, indent=2))
    print("Selected", winner, flush=True)
    test = {}
    for name, (path, step) in {**paths, **old}.items():
        tracks = traces(groups["test"], path, step)
        test[name] = dict(fixed=metrics(tracks, step, FIXED))
        if name in validation:
            test[name]["tuned"] = metrics(tracks, step, validation[name]["rule"])
    (run/"test.json").write_text(json.dumps(test, indent=2))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("collection", type=Path)
    parser.add_argument("v1", type=Path)
    parser.add_argument("run")
    args = parser.parse_args()
    os.umask(0o077)
    root = samples.external(args.collection)
    if Path(args.run).name != args.run or args.run in ("", ".", ".."):
        parser.error("provide a new directory name")
    upstream = train.LOCAL/"mww"
    if subprocess.check_output(["git", "-C", upstream, "rev-parse", "HEAD"]).decode().strip() != train.REV:
        raise ValueError("unexpected upstream revision")
    sys.path.insert(0, str(upstream))
    groups = partition(samples.load(root/"wake-samples"),
                       json.loads((root/"run-02/split.json").read_text()))
    run = root/args.run
    run.mkdir(mode=0o700)
    tempfile.tempdir = os.environ["TMPDIR"] = str(run)
    # Suppress TensorFlow's SavedModel path logging before importing TensorFlow.
    os.environ["TF_CPP_MIN_LOG_LEVEL"] = "2"
    (run/"split.json").write_text(json.dumps({r["source"]: key for key, rows in groups.items()
                                             for r in rows}))
    import tensorflow as tf
    tf.config.threading.set_intra_op_parallelism_threads(4)
    tf.config.threading.set_inter_op_parallelism_threads(1)
    tf.config.experimental.enable_op_determinism()
    old = {"v1": (args.v1, 20), "v2": (root/"run-02/assets/offka.tflite", 20)}
    for path, _ in old.values():
        scorer(path)
    compare(run, groups, old)


if __name__ == "__main__":
    main()
