#!/usr/bin/env python3
"""Replace only libmpv in the verified runtime, retaining patched FFmpeg bytes."""
import argparse
import hashlib
import json
from pathlib import Path
import tempfile
import zipfile

from build_compat_mpv import LIBASS_REF, LIBPLACEBO_REF, MPV_REF
from build_hisi_ffmpeg import ROOT, sha256
from verify_bridge import symbols


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--readelf", default="readelf")
    args = parser.parse_args()
    archive = ROOT / "mpv-android-ffmpeg9-native.zip"
    provenance = ROOT / "native-hisi-provenance.json"
    manifest = json.loads(provenance.read_text())
    if sha256(archive) != manifest["archiveSha256"]:
        raise SystemExit("Existing runtime differs from provenance")
    patch = sha256(ROOT / "patches/mpv-format-compat.patch")
    replacements, builds, previous = {}, {}, {}
    for abi in ["arm64-v8a", "armeabi-v7a"]:
        candidates = [p for p in args.input.rglob("provenance.json")
                      if json.loads(p.read_text()).get("abi") == abi]
        if len(candidates) != 1:
            raise SystemExit(f"Expected one {abi} build")
        path = candidates[0]
        data = json.loads(path.read_text())
        library = path.parent / "libmpv.so"
        if (data["mpvCommit"] != MPV_REF or data["libassCommit"] != LIBASS_REF
                or data["libplaceboCommit"] != LIBPLACEBO_REF or data["patchSha256"] != patch
                or data["ndk"] != "29.0.14206865" or sha256(library) != data["librarySha256"]):
            raise SystemExit(f"Mismatched native build: {abi}")
        code = library.read_bytes()
        if b"Mali framebuffer submission synchronization enabled." not in code:
            raise SystemExit(f"Missing compiled renderer correction: {abi}")
        replacements[f"{abi}/libmpv.so"] = code
        builds[abi] = data
    with tempfile.TemporaryDirectory(dir=ROOT) as folder:
        target = Path(folder) / archive.name
        with zipfile.ZipFile(archive) as old:
            for name, code in replacements.items():
                before, after = Path(folder) / "before.so", Path(folder) / "after.so"
                before.write_bytes(old.read(name))
                after.write_bytes(code)
                lost = symbols(args.readelf, before)[1] - symbols(args.readelf, after)[1]
                if lost:
                    raise SystemExit(f"Lost exported ABI: {name}: {sorted(lost)}")
        with zipfile.ZipFile(archive) as old, zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as new:
            for info in old.infolist():
                code = old.read(info.filename)
                if info.filename in replacements:
                    previous[info.filename] = hashlib.sha256(code).hexdigest()
                    code = replacements[info.filename]
                new.writestr(info, code)
        target.replace(archive)
    manifest["archiveSha256"] = sha256(archive)
    manifest["mpvCompatibility"] = {"nativeBuildRun": args.run_id, "patchSha256": patch,
                                    "previousLibraries": previous, "builds": builds}
    provenance.write_text(json.dumps(manifest, indent=2) + "\n")
    print(manifest["archiveSha256"])


if __name__ == "__main__":
    main()
