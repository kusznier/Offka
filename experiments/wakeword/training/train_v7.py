"""Train Balanced v7: v6's data plus a continuous mouse-click session as background.

v6 fired at .996 on quiet mouse clicks (26 events in 9m42s). The first click
session goes into training as four-second background clips; a second,
separately recorded click session is never trained on and is replayed whole as
a stream to count detector events. All v6 validation and fixed holdout sets are
reported unchanged, so v7 can be compared with v6 directly.
"""
import argparse
import json
import os
from pathlib import Path
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import numpy as np

import samples
import train
from compare_models import histories, partition
from continuous import RATE, read_session
from replay import scorer
from train_v5 import fit_model, read_clip, safe_eval
from train_v6 import clips_from, load_continuous, split_pos


def stream_events(directory, path, step=10, rule=(.75, 200)):
    """Detector events over a whole session, with the app's rearm rule."""
    threshold, duration = rule
    pcm16 = np.frombuffer((directory / "audio.pcm").read_bytes(), "<i2").copy()
    score = scorer(path)
    high = low = 0
    armed = True
    events = []
    for i, window in enumerate(histories(pcm16, step)):
        value = score(window)
        high = high + step if value >= threshold else 0
        low = low + step if value < .3 else 0
        if armed and high >= duration:
            armed = False
            events.append(round(i * step / 1000, 2))
        elif low >= 500:
            armed = True
    minutes = len(pcm16) / RATE / 60
    return dict(minutes=round(minutes, 2), events=len(events), per_hour=round(len(events) / minutes * 60, 1),
                at_seconds=events)


V6 = Path.home() / "Library/Application Support/OFFKA/continuous-onr4j35d/run-v6-ep12/model/offka.tflite"


def v6_events(directory):
    return stream_events(directory, V6)["at_seconds"]


def hard_clips(directory, events):
    """Four-second clips ending 0.6 s after each place where v6 fired."""
    pcm16 = np.frombuffer((directory / "audio.pcm").read_bytes(), "<i2")
    out = []
    for t in events:
        end = min(int((t + .6) * RATE), len(pcm16))
        start = end - 4 * RATE
        if start >= 0:
            out.append(dict(source=f"hard:{start}:{end}", label="click", pcm=pcm16[start:end].copy()))
    return out


def click_windows(clips, step, weight):
    """Dense negative windows every 100 ms, at three gains; total mass [weight] before normalization."""
    x = []
    for r in clips:
        for gain in (1, 2, .5):
            pcm16 = (r["pcm"].astype(float) * gain).clip(-32768, 32767).astype(np.int16)
            windows = histories(pcm16, step)
            x.append(windows[np.arange(0, len(windows), max(1, 100 // step))])
    x = np.concatenate(x)
    return x, np.zeros(len(x), np.float32), np.full(len(x), weight / len(x), np.float32)


def fit_with_clicks(folder, rows, bg_rows, clicks, click_weight, bg_weight, seed, epochs):
    """train_v5.fit_model, with click windows added to the dataset as their own weighted group."""
    import tensorflow as tf
    from microwakeword import inception
    from train_v5 import CONFIG, make_dataset
    tf.keras.backend.clear_session()
    tf.keras.utils.set_random_seed(seed)
    cfg = CONFIG["balanced"]
    x, y, w = make_dataset(rows, bg_rows, bg_rows, cfg, bg_weight, seed)
    # Positive targets carry a mass of 4 in make_dataset; [click_weight] is measured on the same scale.
    cx, cy, cw = click_windows(clicks, cfg[0], click_weight * w[y == 1].sum() / 4)
    x, y, w = np.concatenate([x, cx]), np.concatenate([y, cy]), np.concatenate([w, cw])
    w = np.float32(w / w.mean())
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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--c1", type=Path, required=True)
    ap.add_argument("--c2", type=Path, required=True)
    ap.add_argument("--clicks", type=Path, required=True, help="click session used for training")
    ap.add_argument("--clicks-test", type=Path, required=True, help="click session never trained on")
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--bg-weight", type=float, default=2.0)
    ap.add_argument("--click-weight", type=float, default=2.0)
    ap.add_argument("--seed", type=int, default=1721)
    ap.add_argument("--epochs", type=int, default=12)
    args = ap.parse_args()
    if read_session(args.clicks)["taps"] or read_session(args.clicks_test)["taps"]:
        raise ValueError("click sessions must have no taps")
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
    p1_train, p1_val = split_pos(pos1, 5)
    p2_val = sorted(pos2, key=lambda r: r["source"])
    rows.extend(p1_train)
    bg1 = clips_from(args.c1, view1, 300)
    bg2 = clips_from(args.c2, view2, 70)
    bg_val = [r for i, r in enumerate(bg1 + bg2) if i % 5 == 4]
    bg_train = [r for i, r in enumerate(bg1) if i % 5 != 4] + [r for i, r in enumerate(bg2) if i % 5 != 4]
    clicks = clips_from(args.clicks, read_session(args.clicks), 200)
    # v7a mixed clicks under positives and diluted them inside the fixed background budget: 12 test events.
    # Clicks now stay out of the positive mixes and get their own weight, densely sampled, with the windows
    # where v6 fired and three gains, since the clicks are very quiet.
    out = samples.external(args.out)
    out.mkdir(mode=0o700)
    tempfile.tempdir = os.environ["TMPDIR"] = str(out)
    os.environ["TF_CPP_MIN_LOG_LEVEL"] = "2"
    sys.path.insert(0, str(train.LOCAL / "mww"))
    import tensorflow as tf
    tf.config.threading.set_intra_op_parallelism_threads(4)
    tf.config.threading.set_inter_op_parallelism_threads(1)
    tf.config.experimental.enable_op_determinism()
    hard = hard_clips(args.clicks, v6_events(args.clicks))

    path = fit_with_clicks(out / "model", rows, bg_train, clicks + hard, args.click_weight, args.bg_weight,
                           args.seed, args.epochs)
    res = dict(
        training_clips=len(rows), click_clips=len(clicks), hard_clips=len(hard), click_weight=args.click_weight,
        background_train=len(bg_train),
        background_val=len(bg_val), bg_weight=args.bg_weight, epochs=args.epochs,
        model=str(path), sha256=train.digest(path.read_bytes()), rule=[.75, 200],
    )
    for name, items in {"old": groups["validation"], "p1_pos": p1_val, "p2_pos": p2_val,
                        "background": bg_val}.items():
        res["validation_" + name] = safe_eval(items, path)
    res["clicks_test"] = stream_events(args.clicks_test, path)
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
