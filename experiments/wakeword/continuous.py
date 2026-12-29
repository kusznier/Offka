"""Print private, half-open sample ranges for one exported session."""
import json
import sys
from pathlib import Path

RATE = 16000


def read_session(directory):
    size = (directory / "audio.pcm").stat().st_size
    end = None
    taps, pending = [], []
    finished = False
    with (directory / "index.tsv").open("rb") as index:
        for line in index:
            if finished:
                raise ValueError("data after end")
            if not line.endswith(b"\n"):
                break
            kind, number = line[:-1].split(b"\t")
            if not number.isdigit():
                raise ValueError("bad sample index")
            value = int(number)
            if not (end or 0) <= value <= RATE * 1800:
                raise ValueError("invalid timeline")
            if kind == b"tap":
                if value < 3 * RATE or value <= (pending or taps or [-1])[-1]:
                    raise ValueError("invalid marker")
                pending.append(value)
            elif kind in (b"sync", b"end"):
                if value * 2 > size or (pending and pending[-1] > value):
                    raise ValueError("truncated PCM or misplaced marker")
                taps.extend(pending)
                pending.clear()
                end = value
                finished = kind == b"end"
            else:
                raise ValueError("unknown record")
    if end is None or (finished and size != 2 * end):
        raise ValueError("no valid checkpoint or invalid final size")
    positives = [(tap - 3 * RATE, tap) for tap in taps]
    background = []
    start = 0
    for left, right in positives:
        if start < left - 5 * RATE:
            background.append((start, left - 5 * RATE))
        start = right + 5 * RATE
    # A tap after the last checkpoint could cover the preceding eight seconds.
    safe_end = end if finished else max(0, end - 8 * RATE)
    if start < safe_end:
        background.append((start, safe_end))
    return dict(samples=end, finalized=finished, taps=taps, positives=positives,
                unreviewed_background=background)


def pcm(directory, interval):
    left, right = interval
    if not 0 <= left < right <= read_session(directory)["samples"]:
        raise ValueError("outside session")
    with (directory / "audio.pcm").open("rb") as source:
        source.seek(2 * left)
        data = source.read(2 * (right - left))
        if len(data) != 2 * (right - left):
            raise ValueError("short read")
        return data


if __name__ == "__main__":
    print(json.dumps(read_session(Path(sys.argv[1]))))
