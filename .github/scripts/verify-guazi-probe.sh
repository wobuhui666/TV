#!/usr/bin/env bash
set -euo pipefail
umask 077

probe="$(mktemp -d "${RUNNER_TEMP:-/tmp}/guazi.XXXXXX")"
out=artifacts/guarded-source
mkdir -p "$out"
pkg=com.fongmi.android.tv.sourceprobe
runner="$pkg.test/androidx.test.runner.AndroidJUnitRunner"
config_url=https://9280.kstore.vip/aiwex.json
older_spider='http://oss4liview.moji.com/thd_file/2026/11/27/0213f017ffc1b0ffc289883771ca2c5a.jpg;md5;231915407140da7d4319728bf4266174'
export config_url older_spider
curl -fsSL --max-time 30 --retry 2 "$config_url" -o "$probe/original.json"

python3 - "$probe" "$out" <<'PY'
import copy
import hashlib
import json
import os
from pathlib import Path
import sys

probe, out = map(Path, sys.argv[1:])
original = (probe / "original.json").read_bytes()
config = json.loads(original.decode("utf-8-sig"))
site = next(item for item in config["sites"] if item["key"] == "WexAiGuaZi")
config["sites"] = [site]
config.pop("lives", None)
config.pop("wallpaper", None)
summary = {"officialConfigSHA256": hashlib.sha256(original).hexdigest()}
for name in ("current", "older"):
    fixture = copy.deepcopy(config)
    if name == "older":
        fixture["spider"] = os.environ["older_spider"]
        fixture["sites"][0].pop("jar", None)
    jar = fixture["sites"][0].get("jar") or fixture["spider"]
    summary[name] = {"jarMd5": jar.split(";")[-1], "api": site["api"]}
    (probe / f"{name}.json").write_text(json.dumps(fixture, ensure_ascii=False))
(out / "configuration.json").write_text(json.dumps(summary, indent=2))
PY

python3 -m http.server 18763 --bind 127.0.0.1 --directory "$probe" > "$probe/http.log" 2>&1 &
server=$!
trap 'adb reverse --remove tcp:18763 >/dev/null 2>&1 || true; kill "$server" 2>/dev/null || true' EXIT
adb reverse tcp:18763 tcp:18763
adb shell getprop ro.product.cpu.abilist > "$out/device-abis.txt"
adb shell getprop ro.dalvik.vm.native.bridge > "$out/native-bridge.txt"
app_apks=(app/build/outputs/apk/leanbackArm64_v8a/debug/*.apk)
test_apks=(app/build/outputs/apk/androidTest/leanbackArm64_v8a/debug/*.apk)
adb install --abi arm64-v8a -r "${app_apks[0]}"
adb install --abi arm64-v8a -r "${test_apks[0]}"

run_case() {
    local version="$1" title="$2" movie="$3" episode="$4" mode="$5" clock="$6"
    local url="http://127.0.0.1:18763/$version.json"
    if [[ "$version" == official ]]; then url="$config_url"; fi
    local label="$version-$movie-$mode" resolve=false
    local exit_code=0
    if [[ "$mode" == resolve ]]; then resolve=true; fi
    adb shell pm clear "$pkg" >/dev/null
    adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
    adb logcat -c
    timeout 210s adb shell am instrument -w -r \
        -e class com.fongmi.android.tv.test.LibrarySourcePlaybackAndroidTest \
        -e source_playback true -e source_config_url "$url" \
        -e source_title "$title" -e source_movie "$movie" -e source_episode "$episode" \
        -e source_run "$label" -e source_resolve_only "$resolve" -e source_seek_ms "$clock" \
        "$runner" > "$probe/$label.instrument" 2>&1 || exit_code=$?
    adb pull "/sdcard/Android/data/$pkg/files/library-source-playback/$label.json" "$probe/$label.json" >/dev/null 2>&1 || true
    adb logcat -b all -d -v brief > "$probe/$label.logcat" 2>&1 || true
    python3 - "$probe" "$out" "$label" "$exit_code" <<'PY'
import json
from pathlib import Path
import re
import sys

probe, out = map(Path, sys.argv[1:3])
label, exit_code = sys.argv[3:]
result = {"run": label, "instrumentExit": int(exit_code)}
file = probe / f"{label}.json"
if file.is_file():
    info = json.loads(file.read_text())
    public_fields = ("movie", "episode", "stage", "sourceSearchItems", "libraryMatch", "libraryAutomatic", "failureType",
                     "hasPlaybackUrl", "parse", "jx", "sourceMessageType", "mediaHttpStatus", "mediaHasBytes", "mediaHls",
                     "decodedPlaybackVerified", "decodedVideoVerified", "preparedDetailTokenAttached", "sampledPositionAdvanceMs",
                     "naturalObservationMs", "seekApplied")
    result.update({key: info[key] for key in public_fields if key in info})
    samples = info.get("playbackSamples", [])
    result["renderedBuffers"] = max((s.get("renderedOutputBuffers", 0) for s in samples), default=0)
    result["playerErrors"] = sorted({s["errorCode"] for s in samples if "errorCode" in s})
private = (probe / f"{label}.logcat").read_text(errors="replace") + (probe / f"{label}.instrument").read_text(errors="replace")
result["failureClasses"] = [name for name in ("UnsatisfiedLinkError", "UnknownHostException", "SocketTimeoutException",
    "ConnectException", "SSLHandshakeException", "FileNotFoundException", "NoClassDefFoundError", "VerifyError",
    "NoSuchMethodError", "JSONException", "ExecutionException", "TimeoutException") if name in private]
result["guardDiagnostic"] = {"wrongElfAbi": ("EM_AARCH64" in private and "EM_X86_64" in private),
    "nativeCrash": bool(re.search(r"Fatal signal \d+", private))}
(out / f"{label}.json").write_text(json.dumps(result, indent=2) + "\n")
print(json.dumps(result))
PY
}

run_case official 庆余年 false 2 resolve 0
run_case older 庆余年 false 2 resolve 0
run_case official 流浪地球 true 1 resolve 0
run_case older 流浪地球 true 1 resolve 0
run_case official 庆余年 false 2 play 0
run_case official 流浪地球 true 1 play 60000
run_case older 庆余年 false 2 play 0
run_case older 流浪地球 true 1 play 60000
