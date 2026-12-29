import os
from pathlib import Path
import re
import signal
import subprocess
import sys
import time

PACKAGE = "app.kusz.wakeprobe"
OWNER = "app.kusz.offka"
BASE = (OWNER, OWNER + "/.surface.AssistActivity", "")
ROLE = "android.app.role.ASSISTANT"
APK = Path(__file__).parent / "build/outputs/apk/debug/wakeword-debug.apk"


def baseline(shell):
    return (shell("cmd role get-role-holders --user 0 " + ROLE),
            shell("settings --user 0 get secure assistant"),
            shell("settings --user 0 get secure voice_interaction_service"))


def present(shell):
    for user in re.findall(r"UserInfo\{(\d+):", users := shell("pm list users")):
        result = shell(f"pm list packages -u --user {user} {PACKAGE}")
        if result:
            return True
    if "UserInfo{0:" not in users:
        raise RuntimeError("Cannot verify users")
    return False


def wait_for(check):
    for _ in range(12):
        if check():
            return True
        time.sleep(.5)
    return False


def run(adb, serial, manual=False):
    def shell(command):
        return adb("shell", command)

    def role(package):
        shell("cmd role add-role-holder --user 0 " + ROLE + " " + package)

    if (shell("getprop ro.product.device") != "tokay" or
            shell("getprop ro.build.version.sdk") != "37" or
            shell("am get-current-user") != "0" or present(shell)):
        raise RuntimeError("Unexpected device, user or existing package")
    original = baseline(shell)
    print("Baseline:", serial, original, flush=True)
    if original != BASE:
        raise RuntimeError("Unexpected assistant baseline")
    print(shell("service list | grep -i soundtrigger"))
    print("Recovery on same device: adb -s", serial,
          "shell cmd role add-role-holder --user 0", ROLE, OWNER,
          "then see README for verification and removal", flush=True)
    installed = False
    try:
        if "Success" not in adb("install", "-R", "--user", "0", str(APK)):
            raise RuntimeError("Install unconfirmed")
        installed = True
        role(PACKAGE)

        def ready():
            if baseline(shell)[0] != PACKAGE:
                return False
            dump = shell("dumpsys voiceinteraction")
            if "mComponent=" + PACKAGE + "/.Probe" not in dump:
                return False
            report = shell("dumpsys activity service " + PACKAGE + "/.Probe")
            if "WakeProbe ready=true" not in report:
                return False
            print("Bound:", PACKAGE + "/.Probe")
            print(report)
            return True

        if not wait_for(ready):
            raise RuntimeError("No confirmed binding")
        if manual:
            shell("am start --user 0 -n " + PACKAGE + "/.Listen")
            input("Use on-device controls. Enter after measurement for cleanup: ")
    except BaseException:
        print("Incomplete run; unconfirmed role checks inconclusive")
        raise
    finally:
        try:
            if installed:
                try:
                    if baseline(shell) != original:
                        role(OWNER)
                        wait_for(lambda: baseline(shell) == original)
                finally:
                    adb("uninstall", PACKAGE)
            if (not wait_for(lambda: baseline(shell) == original) or present(shell)
                    or "(No active implementation)" not in shell("dumpsys voiceinteraction")):
                raise RuntimeError("Baseline verification failed")
            print("Verified original assistant and probe absent")
        except BaseException:
            print("RECOVERY REQUIRED: reconnect", serial, "and follow README")
            raise


def main():
    if len(sys.argv) not in (2, 3) or sys.argv[2:] not in ([], ["--manual"]):
        sys.exit("Usage: probe.sh SERIAL [--manual]")
    serial = sys.argv[1]
    sdk = Path(os.environ["ANDROID_HOME"])
    aapt = sdk / "build-tools/37.0.0/aapt2"
    info = subprocess.check_output([aapt, "dump", "badging", APK], text=True)
    if not info.startswith(f"package: name='{PACKAGE}'"):
        sys.exit("Unexpected APK")

    def adb(*args):
        return subprocess.check_output(["adb", "-s", serial, *args], text=True, timeout=30).strip()

    def interrupt(*_):
        raise KeyboardInterrupt

    for sig in (signal.SIGHUP, signal.SIGTERM):
        signal.signal(sig, interrupt)
    run(adb, serial, len(sys.argv) == 3)


if __name__ == "__main__":
    main()
