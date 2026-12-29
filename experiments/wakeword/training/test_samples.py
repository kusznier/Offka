import tempfile
import unittest
from pathlib import Path
from uuid import uuid4

import numpy as np

from samples import LABELS, HEADER, load, windows, evaluate
from compare_frontends import fixtures, micro, features


class SampleTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        rng = np.random.default_rng(4)
        for label in LABELS:
            (self.root/label).mkdir()
            for _ in range(3):
                self.path = self.root/label/f"{uuid4()}.wav"
                self.path.write_bytes(HEADER + rng.integers(-300, 300, 48000, dtype="<i2").tobytes())

    def test_partition(self):
        rows = load(self.root)
        held = {r["source"] for r in rows if r["split"] == "test"}
        augmented = list(windows(rows))
        self.assertEqual(len(held), 5)
        self.assertEqual(len(augmented), 260)
        self.assertFalse(held.intersection(r["source"] for r in augmented))
        self.assertTrue(all(len(r["pcm"]) == 20480 for r in augmented))
        result = evaluate(rows, lambda _: 1.)
        self.assertEqual(set(result), set(LABELS))
        self.assertTrue(all(v["events"] == v["clips"] == 1 for v in result.values()))

    def test_bad_inputs(self):
        original = self.path.read_bytes()
        for data in (original[:-1], original+b"x", original[:22]+b"\2"+original[23:],
                     next((self.root/"positive").iterdir()).read_bytes()):
            self.path.write_bytes(data)
            with self.assertRaises(ValueError):
                load(self.root)
        self.path.unlink()
        self.path.symlink_to(next((self.root/"positive").iterdir()))
        with self.assertRaises(ValueError):
            load(self.root)
        self.path.unlink()
        (self.root/"wrong").mkdir()
        with self.assertRaises(ValueError):
            load(self.root)

    def test_frontends(self):
        for pcm in fixtures():
            self.assertEqual(features(pcm).shape, (150, 32))
            self.assertEqual(micro(pcm).shape, (298, 40))
