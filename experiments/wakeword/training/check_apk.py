"""Verify the assembled debug artifact without a phone or microphone."""
import json
import struct
import zipfile

import numpy as np

from replay import parity, scorer
from train import LOCAL, MODEL, ROOT, digest


def main():
    apk = ROOT.parent/"build/outputs/apk/debug/wakeword-debug.apk"
    checksum, threshold, consecutive = json.loads((LOCAL/"frozen.json").read_text())
    with zipfile.ZipFile(apk) as archive:
        archive.getinfo("lib/arm64-v8a/libtensorflowlite_jni.so")
        for suffix in ("tflite", "sha256", "check", "rule"):
            asset = MODEL.with_suffix("."+suffix)
            if archive.read("assets/"+asset.name) != asset.read_bytes():
                raise ValueError(f"stale asset: {asset.name}")
        if digest(archive.read("assets/offka.tflite")) != checksum:
            raise ValueError("unfrozen model")
        if struct.unpack(">fi", archive.read("assets/offka.rule")) != (threshold, consecutive):
            raise ValueError("decision rule changed")
        fixture = archive.read("assets/offka.check")
        size = struct.unpack_from(">i", fixture)[0]
        pcm = np.frombuffer(fixture, dtype=">i2", count=size, offset=4).astype(np.int16)
        if parity(pcm, scorer(), threshold, consecutive) != fixture:
            raise ValueError("reference mismatch")
    print("Verified debug assets and reference replay:", checksum)


if __name__ == "__main__":
    main()
