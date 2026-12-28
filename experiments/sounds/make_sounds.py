"""Makes the proposals for off-ass's "speak now" sound (story 1.14) as WAV files next to this script."""
import math, struct, wave
from pathlib import Path

RATE = 48_000
HERE = Path(__file__).parent

def note(freq, ms, decay=6.0, harmonics=((1, 1.0), (2, .35), (3, .12)), to=None):
    """A struck note that fades out; with [to] its pitch slides there."""
    n, phase, out = int(RATE * ms / 1000), 0.0, []
    for i in range(n):
        x = i / n
        f = freq * ((to / freq) ** x if to else 1)
        phase += 2 * math.pi * f / RATE
        env = min(1, i / (RATE * .004)) * math.exp(-decay * x) * min(1, (n - i) / (RATE * .008))
        out.append(env * sum(a * math.sin(h * phase) for h, a in harmonics))
    return out

def mix(*parts):
    """[parts] are (start in ms, samples)."""
    out = [0.0] * max(int(RATE * at / 1000) + len(s) for at, s in parts)
    for at, s in parts:
        o = int(RATE * at / 1000)
        for i, v in enumerate(s):
            out[o + i] += v
    return out

BELL = ((1, 1.0), (2.76, .4), (5.4, .12))
WOOD = ((1, 1.0), (3.9, .25))
SOUNDS = {
    "1-dwa-w-gore": mix((0, note(659, 110, 4)), (90, note(988, 190, 5))),
    "2-dzwonek": mix((0, note(880, 330, 5, BELL)), (0, note(1319, 330, 6, ((1, .4),)))),
    "3-puk-puk": mix((0, note(523, 80, 6, WOOD)), (110, note(784, 130, 6, WOOD))),
    "4-kropla": mix((0, note(520, 150, 2.5, ((1, 1.0), (2, .2)), to=1250))),
    "5-osiolek": mix((0, note(740, 120, 1.5, ((1, 1.0), (2, .6), (3, .45), (4, .25)), to=1050)),
                     (125, note(620, 170, 2.5, ((1, 1.0), (2, .6), (3, .45), (4, .25)), to=430))),
}

def save(name, samples, gain=None):
    peak = max(map(abs, samples)) or 1
    data = b"".join(struct.pack("<h", int(s / peak * .7 * 32767)) for s in samples)
    with wave.open(str(HERE / f"{name}.wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(data)

if __name__ == "__main__":
    together = [0.0] * (RATE // 2)
    for name, s in SOUNDS.items():
        peak = max(map(abs, s))
        # Silence around it, so that players do not cut it.
        padded = [0.0] * (RATE // 5) + [v / peak for v in s] + [0.0] * (RATE // 3)
        save(name, padded)
        for _ in range(2):
            together += padded + [0.0] * (RATE // 2)
        together += [0.0] * RATE
        print(f"{name}: {len(s) * 1000 // RATE} ms")
    save("0-wszystkie-po-kolei", together)
