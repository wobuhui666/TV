#!/usr/bin/env python3
"""Rebuild pinned libmpv with the Mali submission and HLS probing corrections."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess

from build_hisi_ffmpeg import ROOT, SOURCES, fetch, sha256

MPV_REF = "cca559b41ceb0bb7731cf6ef2e1f33276cd30c42"
LIBASS_REF = "3087d2b2ffda76602a17f9b09d25cb8addc8d313"
LIBPLACEBO_REF = "b694a21bf2dc176c1e98b8a13c6421a0de5f3da5"


def run(*args, cwd=None, env=None):
    subprocess.run(list(map(str, args)), cwd=cwd, env=env, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument("--abi", choices=["arm64-v8a", "armeabi-v7a"], required=True)
    parser.add_argument("--work", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--jobs", type=int, default=2)
    args = parser.parse_args()
    ndk, work, output = args.ndk.resolve(), args.work.resolve(), args.output.resolve()
    if "29.0.14206865" not in (ndk / "source.properties").read_text():
        raise RuntimeError("NDK r29 is required")
    cache = work / "archives"
    cache.mkdir(parents=True, exist_ok=True)
    producer = work / "producer"
    fetch("producer", cache, producer)
    scripts = producer / "buildscripts"
    for name in SOURCES:
        if name not in ("producer", "dlg"):
            fetch(name, cache, scripts / "deps" / name)
    dlg = scripts / "deps/freetype2/subprojects/dlg"
    if dlg.exists():
        dlg.rmdir()
    fetch("dlg", cache, dlg)
    source = scripts / "deps/mpv"
    run("git", "init", "-q", source)
    run("git", "remote", "add", "origin", "https://github.com/FongMi/mpv", cwd=source)
    run("git", "fetch", "--depth=1", "origin", MPV_REF, cwd=source)
    run("git", "checkout", "--detach", "FETCH_HEAD", cwd=source)
    sdk = scripts / "sdk"
    sdk.mkdir(exist_ok=True)
    (sdk / "android-ndk-r29").symlink_to(ndk, target_is_directory=True)
    env = dict(os.environ, IN_CI="1", LIBASS_GIT_COMMIT=LIBASS_REF,
               LIBPLACEBO_GIT_COMMIT=LIBPLACEBO_REF, cores=str(args.jobs))
    # The pinned producer fixes all release versions; movable git inputs above
    # are immutable. The already verified FFmpeg/dependency archives are reused.
    run("bash", "-e", "-o", "pipefail", "include/download-deps.sh", cwd=scripts, env=env)
    if "'375':" not in (scripts / "deps/libplacebo/meson.build").read_text():
        raise RuntimeError("The bundled renderer requires libplacebo API 375")
    # An explicit `bash script` ignores the script's `#!/bin/bash -e`.
    # Apply errexit to the producer scripts, not configure's intentional failed
    # feature probes (exporting SHELLOPTS to all child shells breaks Autoconf).
    buildall = scripts / "buildall.sh"
    recipe = buildall.read_text()
    invocation = 'bash "$BUILDSCRIPT"'
    if recipe.count(invocation) != 2:
        raise RuntimeError("Unexpected producer script invocations")
    buildall.write_text(recipe.replace(invocation, 'bash -e "$BUILDSCRIPT"'))
    revisions = {}
    for dep in sorted((scripts / "deps").iterdir()):
        if not dep.is_dir():
            continue
        digest = hashlib.sha256()
        for path in sorted(dep.rglob("*")):
            if path.is_file() and ".git" not in path.relative_to(dep).parts:
                digest.update(str(path.relative_to(dep)).encode() + b"\0")
                digest.update(path.read_bytes())
        revisions[dep.name] = digest.hexdigest()
    patches = {"ffmpeg-hisi-nv21.patch": scripts / "deps/ffmpeg",
               "mpv-format-compat.patch": source}
    for name, target in patches.items():
        run("git", "apply", "--check", ROOT / "patches" / name, cwd=target)
        run("git", "apply", ROOT / "patches" / name, cwd=target)
    arch = "arm64" if args.abi == "arm64-v8a" else "armv7l"
    run("bash", "-e", "buildall.sh", "--arch", arch, "mpv", cwd=scripts, env=env)
    output.mkdir(parents=True, exist_ok=True)
    library = output / "libmpv.so"
    shutil.copyfile(scripts / "prefix" / arch / "lib/libmpv.so", library)
    run(ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip", "--strip-unneeded", library)
    build = source / f"_build_{arch}"
    for name in ["config.h", "meson-logs/meson-log.txt", "meson-info/intro-buildoptions.json"]:
        shutil.copyfile(build / name, output / Path(name).name)
    manifest = {"mpvCommit": MPV_REF, "libassCommit": LIBASS_REF,
                "libplaceboCommit": LIBPLACEBO_REF, "abi": args.abi,
                "ndk": "29.0.14206865", "sourceTreesSha256": revisions,
                "patchSha256": sha256(ROOT / "patches/mpv-format-compat.patch"),
                "librarySha256": sha256(library)}
    (output / "provenance.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(json.dumps(manifest, indent=2))


if __name__ == "__main__":
    main()
