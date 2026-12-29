import contextlib
import io
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import probe


class Device:
    holder = probe.OWNER
    installed = False
    failure = ""

    def __call__(self, action, command, *args):
        if action == "install":
            assert not self.installed and command == "-R"
            self.installed = True
            return "Success"
        if action == "uninstall":
            assert command == probe.PACKAGE
            if self.failure == "disconnect":
                raise ConnectionError
            self.installed = False
            return "Success"
        assert action == "shell"
        if command.startswith("cmd role add"):
            if self.failure == "denied":
                raise PermissionError
            self.holder = command.split()[-1]
            return ""
        if command.startswith("cmd role get"):
            return self.holder
        if command.startswith("pm list packages"):
            return probe.PACKAGE if self.installed else ""
        if command.startswith("dumpsys activity"):
            if self.failure == "interrupt":
                raise KeyboardInterrupt
            return ("WakeProbe ready=true\nRECORD_AUDIO granted=false\n"
                    "Visible enrollment handlers=0\nAlwaysOnHotwordDetector unavailable")
        if command == "dumpsys voiceinteraction":
            if self.holder == probe.OWNER:
                return "(No active implementation)"
            return "" if self.failure == "unbound" else "mComponent=" + probe.PACKAGE + "/.Probe"
        return {
            "getprop ro.product.device": "tokay",
            "getprop ro.build.version.sdk": "37",
            "am get-current-user": "0",
            "pm list users": "UserInfo{0:test}",
            "settings --user 0 get secure assistant": probe.BASE[1],
            "settings --user 0 get secure voice_interaction_service": "",
            "service list | grep -i soundtrigger": "HAL",
        }[command]


class TestProbe(unittest.TestCase):
    def test_detector(self):
        java = Path(__file__).parent / "detector/java/app/kusz/wakeprobe/Stream.java"
        with tempfile.TemporaryDirectory() as tmp:
            test = Path(tmp) / "Check.java"
            test.write_text("""package app.kusz.wakeprobe;
class Check {
    public static void main(String[] args) throws Exception {
        String hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        Stream.verify("abc".getBytes(), hash);
        for (byte[] bytes : new byte[][]{new byte[0], "abd".getBytes()}) {
            try {
                Stream.verify(bytes, hash);
                throw new AssertionError();
            } catch (java.io.IOException expected) {}
        }
        float[] p = {1};
        Stream s = new Stream(input -> p[0], .8f, 3);
        short[] pcm = new short[320*100];
        s.feed(pcm, pcm.length);
        assert s.hits == 1;
        assert !s.phraseCleared();
        p[0] = 0;
        s.feed(pcm, 320*24);
        assert !s.phraseCleared();
        s.feed(pcm, 320);
        assert s.phraseCleared();
        p[0] = .5f;
        s.feed(pcm, 320);
        assert !s.phraseCleared();
        p[0] = .3f;
        s.feed(pcm, 320);
        assert !s.phraseCleared();
        p[0] = 1;
        s.feed(pcm, 960);
        assert s.hits == 2;
        s.feed(pcm, 319);
        s.reset();
        s.feed(pcm, 959);
        assert s.hits == 0 && s.windows == 2;
        s.feed(pcm, 1);
        assert s.hits == 1;
        p[0] = Float.NaN;
        try {
            s.feed(pcm, 320);
            throw new AssertionError();
        } catch (IllegalStateException expected) {}
    }
}""")
            subprocess.run(["javac", "-d", tmp, java, test], check=True)
            subprocess.run(["java", "-ea", "-cp", tmp, "app.kusz.wakeprobe.Check"], check=True)

    def test_role_and_cleanup(self):
        for failure, error in [("", None), ("denied", PermissionError),
                               ("unbound", RuntimeError), ("interrupt", KeyboardInterrupt),
                               ("disconnect", ConnectionError)]:
            device = Device()
            device.failure = failure
            output = io.StringIO()
            with self.subTest(failure=failure), patch("probe.time.sleep"), contextlib.redirect_stdout(output):
                if error:
                    with self.assertRaises(error):
                        probe.run(device, "fake")
                else:
                    probe.run(device, "fake")
                self.assertEqual(device.holder, probe.OWNER)
                self.assertEqual(device.installed, failure == "disconnect")
                if failure == "disconnect":
                    self.assertIn("RECOVERY REQUIRED", output.getvalue())
                    self.assertIn("adb -s fake shell cmd role", output.getvalue())
                elif error:
                    self.assertIn("inconclusive", output.getvalue())
                else:
                    for field in ("granted=false", "handlers=0", "Detector unavailable"):
                        self.assertIn(field, output.getvalue())

    def test_existing_package(self):
        device = Device()
        device.installed = True
        with self.assertRaises(RuntimeError):
            probe.run(device, "fake")
        self.assertTrue(device.installed)

    def test_measurement(self):
        java = Path(__file__).parent / "src/main/java/app/kusz/wakeprobe/Measurement.java"
        with tempfile.TemporaryDirectory() as tmp:
            test = Path(tmp) / "Check.java"
            test.write_text("""package app.kusz.wakeprobe;
class Check {
    public static void main(String[] args) {
        assert Measurement.invalid(false, false, 0);
        assert Measurement.invalid(true, true, 0);
        assert Measurement.invalid(true, false, 2000);
        assert !Measurement.invalid(true, false, 10);
        Measurement m = new Measurement(0, 100000);
        assert m.current(300000, 90000) == 120;
        assert Double.isNaN(m.current(300000, Integer.MIN_VALUE));
        assert Double.isNaN(m.current(30000, 90000));
        m.observe(false, true);
        m.observe(true, true);
        assert Double.isNaN(m.current(300000, 90000));
        m = new Measurement(0, 100000);
        m.observe(true, false);
        assert Double.isNaN(m.current(300000, 90000));
    }
}""")
            subprocess.run(["javac", "-d", tmp, java, test], check=True)
            subprocess.run(["java", "-ea", "-cp", tmp, "app.kusz.wakeprobe.Check"], check=True)


if __name__ == "__main__":
    unittest.main()
