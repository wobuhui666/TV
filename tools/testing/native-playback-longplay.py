#!/usr/bin/env python3
"""Generate a continuous fixture and collect a real ARM playback run in an isolated APK."""

import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[2]
TEST = "com.fongmi.android.tv.player.mpv.NativePlaybackLongRunAndroidTest"
PACKAGE = re.compile(r"com\.fongmi\.android\.tv\.p152native(?:_[0-9]+_[0-9]+)?")


def command(args, timeout=30, check=True):
    result = subprocess.run([str(arg) for arg in args], capture_output=True, text=True, timeout=timeout)
    if check and result.returncode:
        raise RuntimeError(result.stderr.strip() or result.stdout.strip() or f"Command failed: {args[0]}")
    return result


def digest(path):
    result = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(chunk)
    return result.hexdigest()


def fixture(output):
    output = Path(output).resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.exists():
        raise RuntimeError("Fixture output already exists")
    seed = output.with_suffix(".seed.mp4")
    if seed.exists():
        raise RuntimeError("Fixture seed output already exists")
    try:
        command(["ffmpeg", "-hide_banner", "-loglevel", "error", "-nostdin", "-f", "lavfi", "-i",
                 "smptebars=size=1920x1080:rate=24", "-f", "lavfi", "-i", "color=white:size=160x160:rate=24",
                 "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo", "-filter_complex_threads", "1",
                 "-filter_complex", "[0:v][1:v]overlay=x=mod(t*90\\,1700):y=400:eval=frame[v]",
                 "-map", "[v]", "-map", "2:a", "-t", "60", "-c:v", "libx264", "-threads", "2",
                 "-preset", "ultrafast", "-crf", "30", "-g", "48", "-pix_fmt", "yuv420p",
                 "-c:a", "aac", "-b:a", "32k", "-shortest", seed], timeout=300)
        command(["ffmpeg", "-hide_banner", "-loglevel", "error", "-nostdin", "-stream_loop", "44",
                 "-i", seed, "-t", "2700", "-c", "copy", "-movflags", "+faststart", output], timeout=300)
    except Exception:
        output.unlink(missing_ok=True)
        raise
    finally:
        seed.unlink(missing_ok=True)
    data = json.loads(command(["ffprobe", "-v", "error", "-show_format", "-show_streams", "-of", "json", output]).stdout)
    metadata = {"file": output.name, "bytes": output.stat().st_size, "sha256": digest(output),
                "durationSeconds": float(data["format"]["duration"]),
                "streams": [{key: stream.get(key) for key in ("codec_type", "codec_name", "width", "height", "r_frame_rate", "sample_rate")}
                            for stream in data["streams"]],
                "scope": "45 minute continuous synthetic H.264/AAC file with silent audio"}
    assert metadata["durationSeconds"] >= 2699
    output.with_suffix(".json").write_text(json.dumps(metadata, indent=2) + "\n")
    print(json.dumps(metadata, indent=2))


def apk_package(apk):
    candidates = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"), str(Path.home() / "android-sdk")]
    aapt = next((Path(root) / "build-tools/37.0.0/aapt" for root in candidates
                 if root and (Path(root) / "build-tools/37.0.0/aapt").is_file()), None)
    if aapt is None:
        raise RuntimeError("Android SDK aapt is required to validate APK package names")
    badging = command([aapt, "dump", "badging", apk]).stdout
    match = re.search(r"^package: name='([^']+)'", badging, re.M)
    if not match:
        raise RuntimeError("APK package name was not found")
    return match.group(1)


def run(args):
    if not 1 <= args.minutes <= 35:
        raise RuntimeError("Minutes must be between 1 (smoke) and 35 (long run)")
    package = args.application_id
    if bool(args.app) != bool(args.test_apk):
        raise RuntimeError("Supply both the app and instrumentation APK")
    if args.app:
        actual = apk_package(args.app)
        if package and package != actual:
            raise RuntimeError("Application ID and APK package do not match")
        package = actual
        if apk_package(args.test_apk) != package + ".test":
            raise RuntimeError("Instrumentation APK package does not match the application")
    if not package or not PACKAGE.fullmatch(package):
        raise RuntimeError("Use the isolated p152native APK pair or its explicit application ID")
    media = Path(args.fixture).resolve()
    if not media.is_file():
        raise RuntimeError("The generated continuous fixture is required")
    output = Path(args.output).resolve()
    plan = {"applicationId": package, "engine": args.engine, "minutes": args.minutes,
            "longRunRequested": args.minutes == 35, "fixtureSha256": digest(media),
            "output": str(output), "testClass": TEST, "requiresConnectedArmDevice": True}
    if args.dry_run:
        print(json.dumps(plan, indent=2))
        return
    if output.exists():
        raise RuntimeError("Output directory already exists")
    adb = [shutil.which("adb") or "adb", "-s", args.serial]
    if command([*adb, "get-state"]).stdout.strip() != "device":
        raise RuntimeError("An authorized connected ARM device is required")
    abi = command([*adb, "shell", "getprop", "ro.product.cpu.abilist"]).stdout.strip()
    if "arm" not in abi:
        raise RuntimeError("This run requires an ARM device")
    if command([*adb, "shell", "getprop", "ro.kernel.qemu"]).stdout.strip() == "1":
        raise RuntimeError("An ARM emulator cannot count as a physical device")
    output.mkdir(parents=True)
    plan["deviceAbi"] = abi
    (output / "plan.json").write_text(json.dumps(plan, indent=2) + "\n")
    if args.app:
        command([*adb, "install", "-r", args.app], timeout=300)
        command([*adb, "install", "-r", args.test_apk], timeout=300)
    temporary_media = "/data/local/tmp/native-longplay-" + package + ".mp4"
    command([*adb, "push", media, temporary_media], timeout=600)
    command([*adb, "shell", "chmod", "644", temporary_media])
    command([*adb, "shell", "run-as", package, "mkdir", "-p", "files"])
    command([*adb, "shell", "run-as", package, "cp", temporary_media, "files/native-longplay.mp4"])
    command([*adb, "shell", "run-as", package, "chmod", "600", "files/native-longplay.mp4"])
    command([*adb, "shell", "rm", temporary_media])
    remote = "files/native-longplay-" + args.engine
    command([*adb, "shell", "am", "force-stop", package])
    # Previous smoke results must never satisfy a later run after startup fails.
    command([*adb, "shell", "run-as", package, "rm", "-rf", remote])
    instrument = [*adb, "shell", "am", "instrument", "-w", "-r", "-e", "class", TEST,
                  "-e", "native_longplay_ms", str(args.minutes * 60_000), "-e", "native_longplay_engine", args.engine,
                  package + ".test/androidx.test.runner.AndroidJUnitRunner"]
    began = time.monotonic()
    log = (output / "instrumentation.private.txt").open("w")
    process = subprocess.Popen(instrument, stdout=log, stderr=subprocess.STDOUT, text=True)
    last_sample = -1
    last_update = time.monotonic()
    try:
        while process.poll() is None:
            elapsed = int(time.monotonic() - began)
            if elapsed > (args.minutes + 5) * 60:
                raise RuntimeError("Instrumentation exceeded the observation deadline")
            snapshot = command([*adb, "exec-out", "run-as", package, "cat", remote + "/samples.jsonl"], check=False)
            lines = snapshot.stdout.splitlines() if snapshot.returncode == 0 else []
            row = None
            for line in reversed(lines[-2:]):
                try:
                    row = json.loads(line)
                    break
                except json.JSONDecodeError:
                    continue
            if row is not None:
                if row.get("elapsedMs", -1) > last_sample:
                    last_sample = row["elapsedMs"]
                    last_update = time.monotonic()
                print(json.dumps({key: row.get(key) for key in ("elapsedMs", "positionMs", "engine", "state", "pssKiB")}), flush=True)
                (output / "samples.jsonl").write_text(snapshot.stdout)
            else:
                print(f"Preparing native playback; elapsed {elapsed}s", flush=True)
            if time.monotonic() - last_update > 120:
                raise RuntimeError("Native playback stopped producing samples for two minutes")
            time.sleep(30)
    except BaseException as error:
        (output / "run-error.private.txt").write_text(str(error) + "\n")
        raise
    finally:
        if process.poll() is None:
            try:
                command([*adb, "shell", "am", "force-stop", package], check=False)
            except (OSError, subprocess.TimeoutExpired):
                pass
            process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)
        log.close()
        for name in ("result.json", "diagnostics.zip", "samples.jsonl"):
            try:
                data = subprocess.run([*adb, "exec-out", "run-as", package, "cat", remote + "/" + name], capture_output=True, timeout=30)
                if data.returncode == 0:
                    (output / name).write_bytes(data.stdout)
                else:
                    (output / (name + ".unavailable.txt")).write_text("The app did not provide this result.\n")
            except (OSError, subprocess.TimeoutExpired):
                (output / (name + ".unavailable.txt")).write_text("ADB transport timed out during collection.\n")
        if not (output / "diagnostics.zip").is_file():
            try:
                data = subprocess.run([*adb, "exec-out", "run-as", package, "tar", "-cf", "-", "files/diagnostics"],
                                      capture_output=True, timeout=30)
                if data.returncode == 0:
                    (output / "diagnostics.private.tar").write_bytes(data.stdout)
            except (OSError, subprocess.TimeoutExpired):
                (output / "diagnostics.unavailable.txt").write_text("ADB collection unavailable.\n")
        for buffer in ("crash", "main"):
            try:
                collected = command([*adb, "logcat", "-b", buffer, "-d"], check=False)
                (output / ("logcat-" + buffer + ".private.txt")).write_text(collected.stdout)
            except (OSError, subprocess.TimeoutExpired):
                (output / ("logcat-" + buffer + ".unavailable.txt")).write_text("ADB collection unavailable.\n")
        try:
            exit_info = command([*adb, "shell", "dumpsys", "activity", "exit-info", package], check=False)
            (output / "exit-info.private.txt").write_text(exit_info.stdout)
        except (OSError, subprocess.TimeoutExpired):
            (output / "exit-info.unavailable.txt").write_text("ADB collection unavailable.\n")
    if not (output / "result.json").is_file():
        raise RuntimeError("The app exited without a final result; inspect instrumentation and crash logs")
    result = json.loads((output / "result.json").read_text())
    if process.returncode != 0 or not result.get("passed") or args.minutes == 35 and not result.get("longRunComplete"):
        raise RuntimeError("Native playback did not pass; inspect the private logs and result.json")
    if not (output / "diagnostics.zip").is_file():
        raise RuntimeError("Playback passed but diagnostic collection is incomplete")
    print(json.dumps({"passed": True, "engine": args.engine, "longRunComplete": result["longRunComplete"],
                      "observedMs": result["observedMs"], "positionAdvanceMs": result["positionAdvanceMs"]}, indent=2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    generate = sub.add_parser("fixture")
    generate.add_argument("output", type=Path)
    execute = sub.add_parser("run")
    execute.add_argument("--serial", required=True)
    execute.add_argument("--application-id")
    execute.add_argument("--app", type=Path)
    execute.add_argument("--test-apk", type=Path)
    execute.add_argument("--fixture", type=Path, required=True)
    execute.add_argument("--engine", choices=("mpv", "exo"), default="mpv")
    execute.add_argument("--minutes", type=int, default=35)
    execute.add_argument("--output", type=Path, default=ROOT / "build/native-longplay" / datetime.datetime.now().strftime("%Y%m%d-%H%M%S"))
    execute.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    try:
        fixture(args.output) if args.action == "fixture" else run(args)
    except (RuntimeError, subprocess.TimeoutExpired, OSError, ValueError) as error:
        print(str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
