import argparse
import json
import struct
import subprocess
import tempfile
from pathlib import Path

import numpy as np

from train import FRAME, HISTORY, WIDTH, MODEL, ROOT, LOCAL, corpus, features, validate, digest


def scorer(model=None):
    import tensorflow as tf
    if model is None:
        model = MODEL
    data = model.read_bytes()
    if digest(data) != model.with_suffix(".sha256").read_text():
        raise ValueError("model checksum")
    lite = tf.lite.Interpreter(model_content=data, experimental_op_resolver_type=
                               tf.lite.experimental.OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES)
    lite.allocate_tensors()
    source, target = lite.get_input_details()[0], lite.get_output_details()[0]

    def score(window):
        lite.set_tensor(source["index"], window[None])
        lite.invoke()
        return float(lite.get_tensor(target["index"])[0, 0])
    return score


def scores(pcm, score):
    history = np.zeros((HISTORY, WIDTH), np.float32)
    for row in features(pcm):
        history[:-1] = history[1:]
        history[-1] = row
        yield row, score(history)


def replay(pcm, score, threshold=.8, consecutive=3):
    return decisions(scores(pcm, score), threshold, consecutive)


def decisions(trace, threshold, consecutive):
    high = low = 0
    armed = True
    for row, p in trace:
        if not 0 <= p <= 1:
            raise ValueError("invalid score")
        high = high + 1 if p >= threshold else 0
        low = low + 1 if p < .3 else 0
        hit = armed and high >= consecutive
        if hit:
            armed = False
        if low >= 25:
            armed = True
        yield row, p, hit


def evaluate(rows, score, threshold=.8, consecutive=3, split="test", traces=None):
    validate(rows)
    attempts = detections = duplicates = false = early = frames = 0
    delays, conditions = [], {}
    for r in rows:
        if r["split"] != split:
            continue
        if traces is None:
            stream = replay(r["pcm"], score, threshold, consecutive)
        else:
            stream = decisions(traces[id(r)], threshold, consecutive)
        events = [i*FRAME for i, (_, _, hit) in enumerate(stream, 1) if hit]
        if r["end"] is None:
            frames += len(r["pcm"]) // FRAME
            false += len(events)
            continue
        attempts += 1
        counts = conditions.setdefault(r["condition"], [0, 0])
        counts[1] += 1
        valid = [t for t in events if t >= r["end"]]
        early += len(events) - len(valid)
        duplicates += max(0, len(events)-1)
        if valid:
            detections += 1
            counts[0] += 1
            delays.append((valid[0]-r["end"])/16)
    hours = frames*FRAME/16000/3600
    limited = split != "test" or attempts < 200 or hours < 72 or any(
        r["synthetic"] for r in rows if r["split"] == split)
    return dict(exploratory=limited, attempts=attempts, detections=detections,
                recall=detections/attempts if attempts else None, conditions=conditions,
                duplicates=duplicates, early=early, false=false, hours=hours,
                false_per_hour=false/hours if hours else None,
                p95_ms=float(np.percentile(delays, 95)) if delays else None)


def parity(pcm, score, threshold, consecutive):
    path = ROOT.parent/"detector/java/app/kusz/wakeprobe/Stream.java"
    with tempfile.TemporaryDirectory() as tmp:
        fixture = Path(tmp)/"fixture"
        with fixture.open("wb") as f:
            f.write(struct.pack(">i", len(pcm)))
            f.write(pcm.astype(">i2").tobytes())
            for row, p, hit in replay(pcm, score, threshold, consecutive):
                f.write((row*256).astype(">i2").tobytes())
                f.write(struct.pack(">f?", p, hit))
        subprocess.run(["javac", "-d", tmp, path, ROOT/"Parity.java"], check=True)
        subprocess.run(["java", "-ea", "-cp", tmp, "app.kusz.wakeprobe.Parity", fixture,
                        str(threshold), str(consecutive)], check=True)
        return fixture.read_bytes()


def tune():
    rows = list(corpus("tune"))
    validate(rows)
    score = scorer()
    traces = {id(r): list(scores(r["pcm"], score)) for r in rows}
    grid = []
    for threshold in (.5, .65, .75, .8, .875, .9375, .96875, .984375, .9921875):
        for consecutive in range(2, 9):
            result = evaluate(rows, None, threshold, consecutive, "tune", traces)
            loss = (result["attempts"] - result["detections"] + 2*result["false"]
                    + result["duplicates"] + result["early"])
            grid.append((loss, result["p95_ms"] or 1000, threshold, consecutive, result))
    best = min(grid)
    print(json.dumps(best, indent=2))
    (LOCAL/"grid.json").write_text(json.dumps(grid))
    (LOCAL/"frozen.json").write_text(json.dumps([digest(MODEL.read_bytes()), *best[2:4]]))


def test():
    checksum, threshold, consecutive = json.loads((LOCAL/"frozen.json").read_text())
    if checksum != digest(MODEL.read_bytes()):
        raise ValueError("candidate changed since tuning")
    rows = [r for s in ("train", "tune", "test") for r in corpus(s)]
    validate(rows)
    score = scorer()
    result = evaluate(rows, score, threshold, consecutive)
    print(json.dumps(result, indent=2))
    (LOCAL/"test.json").write_text(json.dumps(result))
    sample = next(r["pcm"] for r in rows if r["split"] == "tune" and r["end"]
                  and any(hit for _, _, hit in replay(r["pcm"], score, threshold, consecutive)))
    fixture = parity(np.concatenate([np.zeros(16000, np.int16), sample, np.zeros(16173, np.int16)]),
                     score, threshold, consecutive)
    MODEL.with_suffix(".check").write_bytes(fixture)
    MODEL.with_suffix(".rule").write_bytes(struct.pack(">fi", threshold, consecutive))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("stage", choices=["tune", "test"])
    (tune if parser.parse_args().stage == "tune" else test)()
