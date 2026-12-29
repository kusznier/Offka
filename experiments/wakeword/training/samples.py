"""Explicit offline training and clip-level evaluation of one frozen collection."""
import argparse
import json
import os
from pathlib import Path
import struct
from uuid import UUID

import numpy as np

from replay import replay, scorer
from train import digest, train, FRAME, HISTORY

LABELS = ("positive", "offka", "similar", "cough", "noise")
HEADER = struct.pack("<4sI8sIHHIIHH4sI", b"RIFF", 96036, b"WAVEfmt ", 16,
                     1, 1, 16000, 32000, 2, 16, b"data", 96000)


def external(path):
    root = path.resolve()
    if path.is_symlink() or any((p/".git").exists() for p in (root, *root.parents)):
        raise ValueError("use a private directory outside Git")
    return root


def load(folder):
    root = external(folder)
    if {p.name for p in root.iterdir()} != set(LABELS):
        raise ValueError("expected exactly five label folders")
    ids, seen, rows = set(), set(), []
    for label in LABELS:
        directory = root/label
        if directory.is_symlink() or not directory.is_dir():
            raise ValueError("invalid label directory")
        recordings = []
        for path in directory.iterdir():
            if (path.is_symlink() or not path.is_file() or path.stat().st_nlink != 1
                    or path.name != f"{UUID(path.stem)}.wav" or path.stem in ids):
                raise ValueError("invalid or duplicate recording")
            ids.add(path.stem)
            with path.open("rb") as stream:
                data = stream.read(96045)
            if len(data) != 96044 or data[:44] != HEADER:
                raise ValueError("expected canonical three-second Android WAV")
            source = digest(data[44:])
            if source in seen:
                raise ValueError("duplicate recording contents")
            seen.add(source)
            recordings.append((source, np.frombuffer(data, "<i2", offset=44)))
        if len(recordings) < 2:
            raise ValueError("need at least two recordings per label")
        for i, (source, pcm) in enumerate(sorted(recordings)):
            split = "test" if i < max(1, len(recordings)//5) else "train"
            rows.append(dict(source=source, label=label, pcm=pcm, split=split))
    return rows


def windows(rows):
    length = FRAME * HISTORY
    for r in rows:
        if r["split"] != "train":
            continue
        pcm = r["pcm"]
        positive = r["label"] == "positive"
        # Approximate speech end; taps carry no frame annotation.
        if positive:
            energy = np.abs(pcm.astype(float)).reshape(-1, FRAME).mean(axis=1)
            active = np.flatnonzero(energy > max(10, energy.max() * .1))
            if not len(active):
                raise ValueError("silent positive")
            end = (active[-1] + 1) * FRAME
            edges = range(end + FRAME, end + 11*FRAME, FRAME)
        else:
            edges = range(48000, 0, -1600)
        padded = np.pad(pcm, (length, 11*FRAME))
        rng = np.random.default_rng(int(r["source"][:16], 16))
        for edge in edges:
            clip = padded[edge:edge+length] * rng.uniform(.7, 1.15)
            clip += rng.normal(0, 8, length)
            yield dict(source=r["source"], split="train", speaker="local", synthetic=False,
                       pcm=clip.clip(-32768, 32767).astype(np.int16),
                       end=length-edge+end if positive else None)


def evaluate(rows, score):
    result = {}
    for r in rows:
        if r["split"] == "test":
            hits = sum(hit for _, _, hit in replay(r["pcm"], score, .9375, 7))
            counts = result.setdefault(r["label"], dict(clips=0, clips_with_hit=0, events=0))
            counts["clips"] += 1
            counts["clips_with_hit"] += int(hits > 0)
            counts["events"] += hits
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["check", "train", "evaluate"])
    parser.add_argument("folder", type=Path)
    parser.add_argument("--run", type=Path)
    args = parser.parse_args()
    os.umask(0o077)
    rows = load(args.folder)
    fingerprint = digest(json.dumps([(r["label"], r["source"], r["split"]) for r in rows]).encode())
    print("Single-user exploratory clips:", len(rows), "held out:", sum(r["split"] == "test" for r in rows))
    if args.action == "check":
        return
    if not args.run:
        parser.error("--run required")
    run = external(args.run)
    if run.is_relative_to(args.folder.resolve()):
        parser.error("keep outputs separate")
    marker = run/"collection.sha256"
    if args.action == "train":
        run.mkdir(mode=0o700)
        train(windows(rows), run)
        marker.write_text(fingerprint)
    else:
        if marker.read_text() != fingerprint:
            raise ValueError("collection changed since training")
        print(json.dumps(evaluate(rows, scorer(run/"assets/offka.tflite")), indent=2))


if __name__ == "__main__":
    main()
