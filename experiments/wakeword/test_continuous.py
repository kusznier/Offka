import tempfile
import unittest
from pathlib import Path
from continuous import pcm, read_session, RATE


class Sessions(unittest.TestCase):
    def test_ranges_recovery_and_damage(self):
        with tempfile.TemporaryDirectory() as tmp:
            session = Path(tmp)
            audio = session / "audio.pcm"
            audio.write_bytes(b"\x01\xff" * RATE * 30)
            index = session / "index.tsv"
            prefix = b"tap\t160000\ntap\t176000\nsync\t480000\n"
            index.write_bytes(prefix + b"end\t480000\n")
            view = read_session(session)
            self.assertEqual(view["positives"], [(112000, 160000), (128000, 176000)])
            self.assertEqual(view["unreviewed_background"], [(0, 32000), (256000, 480000)])
            self.assertEqual(pcm(session, (1, 2)), b"\x01\xff")
            index.write_bytes(prefix + b"tap\t480000\nend\t48")
            recovered = read_session(session)
            self.assertFalse(recovered["finalized"])
            self.assertEqual(recovered["unreviewed_background"][-1], (256000, 352000))
            for bad in (b"sync\t480001\n", b"tap\t480001\nend\t480000\n", b"sync\t1\n", b"gap\t480000\n"):
                index.write_bytes(prefix + bad)
                with self.assertRaises(ValueError):
                    read_session(session)


if __name__ == "__main__":
    unittest.main()
