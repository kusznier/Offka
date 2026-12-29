"""Verify local APK isolation. Run with --enabled after the opt-in build."""
import os
from pathlib import Path
import subprocess
import sys
import zipfile

root = Path(__file__).resolve().parents[2]
assets = root / "experiments/wakeword/training/local/assets"
balanced = "--balanced" in sys.argv
if balanced:
    assets = Path.home() / "Library/Application Support/OFFKA/balanced-v7b-assets"
aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0/aapt"
for variant in ("debug", "release"):
    enabled = variant == "debug" and (balanced or "--enabled" in sys.argv)
    apk, = (root / "app/build/outputs/apk" / variant).glob("*.apk")
    manifest = subprocess.check_output([aapt, "dump", "xmltree", apk, "AndroidManifest.xml"])
    assert b"android.permission.INTERNET" not in manifest
    for marker in (b"ListeningService", b"POST_NOTIFICATIONS", b"WAKE_LOCK",
                   b'FOREGROUND_SERVICE"', b"FOREGROUND_SERVICE_MICROPHONE"):
        assert (marker in manifest) == enabled, (apk, marker)
    with zipfile.ZipFile(apk) as bundle:
        names = bundle.namelist()
        assert ("lib/arm64-v8a/libbalanced.so" in names) == (balanced and enabled)
        if balanced and enabled:
            assert {n for n in names if n.startswith("assets/")} == {
                "assets/balanced-licenses.txt", "assets/offka.check", "assets/offka.rule",
                "assets/offka.sha256", "assets/offka.tflite"}
        assert any("tensorflowlite" in n for n in names) == enabled
        dex = b"".join(bundle.read(n) for n in names if n.endswith(".dex"))
        assert b"SyntheticCommandDetector" not in dex
        for marker in (b"kusz/wakeprobe/Detector;", b"tensorflow/lite/Interpreter;",
                       b"ListeningService;", b"Hej, Offka"):
            assert (marker in dex) == enabled, (apk, marker)
        for suffix in ("check", "rule", "sha256", "tflite"):
            name = "offka." + suffix
            assert ("assets/" + name in names) == enabled
            if enabled:
                assert bundle.read("assets/" + name) == (assets / name).read_bytes()
    print(variant, "diagnostics" if enabled else "isolated")
