import unittest
from unittest.mock import patch

import numpy as np

from replay import decisions, evaluate, replay, scorer
from train import features, validate


class Training(unittest.TestCase):
    def test_frozen_rule(self):
        trace = [.9375]*8 + [0.]*24 + [1.]*8 + [0.]*25 + [1.]*7
        events = decisions(((None, p) for p in trace), .9375, 7)
        self.assertEqual([i for i, (_, _, hit) in enumerate(events) if hit], [6, 71])

    def setUp(self):
        self.row = dict(split="test", speaker="one", source="a", synthetic=True,
                        condition="quiet", pcm=np.zeros(320*64, np.int16), end=960)

    def test_invalid(self):
        for pcm in (np.zeros(319, np.int16), np.zeros(320), np.zeros((320, 2), np.int16)):
            with self.assertRaises(ValueError):
                features(pcm)
        with self.assertRaises(ValueError):
            validate([dict(self.row, pcm=self.row["pcm"][:-1])])
        with self.assertRaises(ValueError):
            list(replay(self.row["pcm"], lambda _: float("nan")))

    def test_overlap(self):
        other = dict(self.row, split="train", speaker="two", source="b", pcm=self.row["pcm"]+1)
        validate([self.row, other])
        for key in ("speaker", "source", "pcm"):
            with self.assertRaisesRegex(ValueError, "duplicate" if key == "pcm" else key):
                validate([self.row, {**other, key: self.row[key]}])

    def test_limited(self):
        result = evaluate([self.row], lambda _: 1)
        self.assertTrue(result["exploratory"])
        self.assertEqual((result["detections"], result["duplicates"], result["p95_ms"]), (1, 0, 0))
        self.assertIsNone(result["false_per_hour"])
        result = evaluate([dict(self.row, end=None, synthetic=False)], lambda _: 0)
        self.assertTrue(result["exploratory"])
        self.assertEqual(result["false_per_hour"], 0)
        self.assertIsNone(result["p95_ms"])

    def test_weights(self):
        with patch("replay.MODEL") as model:
            model.read_bytes.return_value = b"corrupt"
            with self.assertRaisesRegex(ValueError, "checksum"):
                scorer()
            model.read_bytes.side_effect = FileNotFoundError
            with self.assertRaises(FileNotFoundError):
                scorer()
