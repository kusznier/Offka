"""Build only public code, independently of private model preparation."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import os
import hashlib
import subprocess

root = Path(__file__).resolve().parents[1]
build = root / "build/balanced"
lib = "tensorflow/lite/experimental/microfrontend/lib"
tf = "https://raw.githubusercontent.com/tensorflow/tensorflow/v2.19.1/"
kiss = "https://raw.githubusercontent.com/mborgerding/kissfft/131.1.0/"
files = ["bits.h", "log_lut.h", "log_lut.c"]
for name in "fft frontend filterbank log_scale noise_reduction pcan_gain_control window".split():
    for suffix in ("", "_util"):
        files.extend([name+suffix+".h", name+suffix+(".cc" if name == "fft" else ".c")])


def fetch(path):
    dest = build/path
    if dest.exists():
        return
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_name(dest.name+".part")
    url = tf+path if path.startswith("tensorflow/") else kiss+path
    if path == "tensorflow/LICENSE":
        url = tf+"LICENSE"
    subprocess.run(["curl", "--retry", "3", "-fsSL", url, "-o", tmp], check=True)
    tmp.replace(dest)


sources = [lib+"/"+x for x in files] + [
    "tensorflow/LICENSE", "COPYING", "LICENSES/BSD-3-Clause",
    "kiss_fft.c", "kiss_fft.h", "_kiss_fft_guts.h", "kiss_fftr.c", "kiss_fftr.h", "kiss_fft_log.h"]
with ThreadPoolExecutor(8) as pool:
    list(pool.map(fetch, sources))
checksum = hashlib.sha256(b"".join(p.read_bytes() for p in sorted(build/s for s in sources)))
if checksum.hexdigest() != "793aa0acbb22b96418214b41703710d1a848710479e6a783133f95bd8305fc5f":
    raise ValueError("unexpected upstream source or license")

ndk = Path(os.environ["ANDROID_HOME"])/"ndk/27.2.12479018/toolchains/llvm/prebuilt/darwin-x86_64/bin"
notices = build/"notices"
notices.mkdir(exist_ok=True)
(notices/"balanced-licenses.txt").write_text("Copyright The TensorFlow Authors\n" +
    "\n".join((build/p).read_text() for p in ["tensorflow/LICENSE", "COPYING", "LICENSES/BSD-3-Clause"]))
cc = ndk/"aarch64-linux-android33-clang"
out = build/"jni/arm64-v8a"
out.mkdir(parents=True, exist_ok=True)
objects = []
for src in [build/lib/x for x in files if not x.endswith(".h")] + [
        build/"kiss_fft.c", build/"kiss_fftr.c", root/"training/balanced.c"]:
    obj = build/(src.name+".o")
    subprocess.run([cc, "-O2", "-fPIC", "-fwrapv", "-DFIXED_POINT=16", "-I", build,
                    "-c", src, "-o", obj], check=True)
    objects.append(obj)
subprocess.run([cc, "-shared", "-Wl,-z,max-page-size=16384", "-Wl,--no-undefined",
                *objects, "-lm", "-o", out/"libbalanced.so"], check=True)
