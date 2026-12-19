"""Start the normal Smart Park APK and portal without running the test harness."""

import argparse
import os
import subprocess
import time
import webbrowser
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ANDROID = ROOT / "android"
AVD = "park35"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--no-browser", action="store_true")
    args = parser.parse_args()
    candidates = [
        Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk",
        os.getenv("ANDROID_HOME"),
        os.getenv("ANDROID_SDK_ROOT"),
    ]
    for line in (
        (ANDROID / "local.properties").read_text().splitlines()
        if (ANDROID / "local.properties").exists()
        else []
    ):
        if line.startswith("sdk.dir="):
            candidates.append(
                line.partition("=")[2]
                .replace(chr(92) + ":", ":")
                .replace(chr(92) * 2, chr(92))
            )
    sdk = next(
        (
            Path(p)
            for p in candidates
            if p
            and (Path(p) / "emulator/emulator.exe").is_file()
            and (Path(p) / "platform-tools/adb.exe").is_file()
        ),
        None,
    )
    if not sdk:
        raise SystemExit("Không tìm thấy Android SDK, emulator và ADB.")
    adb = str(sdk / "platform-tools/adb.exe")
    emulator = str(sdk / "emulator/emulator.exe")
    os.environ["ANDROID_HOME"] = str(sdk)
    home = Path.home() / ".android"
    if (home / "avd" / f"{AVD}.ini").is_file():
        os.environ.update(
            ANDROID_AVD_HOME=str(home / "avd"),
            ANDROID_USER_HOME=str(home),
            ANDROID_EMULATOR_HOME=str(home),
        )

    def output(*cmd):
        return subprocess.check_output(
            cmd, text=True, timeout=40, stderr=subprocess.PIPE
        ).strip()

    devices = output(adb, "devices").splitlines()[1:]
    serial = None
    for device in devices:
        if device.startswith("emulator-") and device.endswith("device"):
            name = device.split()[0]
            if output(adb, "-s", name, "emu", "avd", "name").splitlines()[0] == AVD:
                serial = name
                break
    process = None
    if not serial:
        if AVD not in output(emulator, "-list-avds").splitlines():
            raise SystemExit(
                "Hãy tạo máy ảo park35 trong Device Manager của Android Studio."
            )
        serial = "emulator-5580"
        if any(d.startswith(serial) for d in devices):
            raise SystemExit("Cổng 5580 đang được một máy khác sử dụng.")
        log = ROOT / "android/build/emulator.log"
        log.parent.mkdir(parents=True, exist_ok=True)
        process = subprocess.Popen(
            [
                emulator,
                "-avd",
                AVD,
                "-port",
                "5580",
                "-no-snapshot",
                "-no-audio",
                "-no-boot-anim",
            ],
            stdout=log.open("w"),
            stderr=subprocess.STDOUT,
            creationflags=subprocess.CREATE_NO_WINDOW,
        )
    subprocess.run(
        [str(ANDROID / "gradlew.bat"), ":app:assembleDebug"], cwd=ANDROID, check=True
    )
    target = [adb, "-s", serial]
    for _ in range(120):
        if process and process.poll() is not None:
            raise SystemExit("Máy ảo park35 đã dừng. Xem android/build/emulator.log.")
        try:
            if output(*target, "shell", "getprop", "sys.boot_completed") == "1":
                break
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            pass
        time.sleep(2)
    else:
        raise SystemExit("Quá thời gian chờ park35.")
    if output(*target, "emu", "avd", "name").splitlines()[0] != AVD:
        raise SystemExit("Không đúng máy ảo park35.")
    apk = ANDROID / "app/build/outputs/apk/debug/app-debug.apk"
    subprocess.run([*target, "install", "-r", str(apk)], check=True, timeout=150)
    subprocess.run(
        [*target, "shell", "input", "keyevent", "KEYCODE_WAKEUP"], check=True
    )
    subprocess.run([*target, "shell", "wm", "dismiss-keyguard"], check=True)
    result = output(
        *target, "shell", "am", "start", "-W", "-n", "vn.atbm.park/.MainActivity"
    )
    if "Status: ok" not in result:
        raise SystemExit(result)
    print("Smart Park Android ·", serial)
    if not args.no_browser:
        webbrowser.open("https://localhost/")


if __name__ == "__main__":
    main()
