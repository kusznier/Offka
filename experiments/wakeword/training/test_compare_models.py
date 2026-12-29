import unittest

import numpy as np

from compare_models import FIXED, augment, dataset, histories, metrics, partition
from samples import LABELS


class ComparisonTest(unittest.TestCase):
    def test_locked_override_and_stratification(self):
        rows = [dict(source=str(i), label=LABELS[i % 5], split="test") for i in range(120)]
        locked = {str(i): "train" if i < 97 else "test" for i in range(120)}
        groups = partition(rows, locked)
        self.assertEqual({r["source"] for r in groups["test"]}, {str(i) for i in range(97, 120)})
        self.assertEqual(sum(map(len, groups.values())), 120)
        self.assertEqual(len({r["source"] for group in groups.values() for r in group}), 120)
        for key in groups:
            self.assertEqual({r["label"] for r in groups[key]}, set(LABELS))
        with self.assertRaises(ValueError):
            dataset(groups["validation"], 10, 4, 1, 16)
        with self.assertRaises(ValueError):
            partition(rows, dict(locked, **{"0": "test"}))
        locked["other"] = locked.pop("0")
        with self.assertRaises(ValueError):
            partition(rows, locked)

    def test_augmentation_and_alignment(self):
        pcm = np.zeros(48000, np.int16)
        pcm[16000:24000] = 30000
        clean, end = augment(pcm, np.random.default_rng(1), True)
        self.assertEqual(end, 24000)
        np.testing.assert_array_equal(clean[:48000], pcm)
        changed, end = augment(pcm, np.random.default_rng(1), False)
        self.assertEqual(changed.dtype, np.int16)
        self.assertNotEqual(end, 24000)
        self.assertLess(abs(np.flatnonzero(changed > 5000)[-1]+1-end), 3)
        np.testing.assert_array_equal(changed, augment(pcm, np.random.default_rng(1), False)[0])

    def test_weighted_windows(self):
        pcm = np.ones(48000, np.int16)*500
        rows = [dict(split="train", label=label, pcm=pcm)
                for label in (*LABELS, "noise")]
        _, y, w = dataset(rows, 20, 1, 2, 16)
        unit = w[16:40].sum()
        self.assertEqual(y.sum(), 13)
        np.testing.assert_allclose([w[:13].sum(), w[13:16].sum(), w[64:88].sum(),
                                    w[88:].sum()], unit*np.array([4, .5, 2, 1]), rtol=1e-6)

    def test_causal_context(self):
        from compare_frontends import fixtures, micro
        pcm = fixtures()[0]
        x = histories(pcm, 10)
        self.assertEqual(x.shape, (298, 126, 40))
        self.assertFalse(x[0, :-1].any())
        np.testing.assert_array_equal(x[125], micro(pcm[:20480])/256)
        self.assertEqual(histories(pcm, 20).shape, (150, 64, 32))

    def test_duration_rearm_reset_and_cost(self):
        for step in (10, 20):
            high = [.9375]*(140//step)
            low = [.29]*(500//step)
            result = metrics([("positive", high+low+high), ("positive", high[:-1]),
                              ("similar", high[:1]), ("cough", high+low[:-1]+high)], step, FIXED)
            self.assertEqual(result, dict(positive=1, similar=0, cough=1, noise=0,
                                          offka=0, duplicates=1, cost=4))
