#!/usr/bin/env python3
"""Compile production JSON paths once, then run them with a parent-first OEM Gson."""

import argparse
import hashlib
import importlib.util
import os
from pathlib import Path
import re
import subprocess
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
LEGACY = {
    "2.2.4": "c0328cd07ca9e363a5acd00c1cf4afe8cf554bd6d373834981ba05cebec687fb",
    "2.8.5": "233a0149fc365c9f6edbd683cfe266b19bdc773be98eabdaf6b3c924b48e7d81",
}
TESTS = {
    "catvod": ["com.github.catvod.utils.JsonTest", "com.github.catvod.bean.ResultTest"],
    "app": ["com.fongmi.android.tv.api.rex.RexJsonTest"],
    "quickjs": ["com.fongmi.quickjs.utils.HtmlQueryTest"],
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", help="Compare the original Rex parser at this Git revision")
    parser.add_argument("--check-api", action="store_true", help="Check compiled production calls against Gson 2.2.4")
    parser.add_argument("--cache-dir", type=Path, default=ROOT / "build/gson-compat/dependencies")
    args = parser.parse_args()
    versions = dict(re.findall(r'^([A-Za-z0-9]+) = "([^"]+)"$', (ROOT / "gradle/libs.versions.toml").read_text(), re.M))
    cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"

    def jar(group, name, version):
        files = list((cache / group / name / version).rglob(f"{name}-{version}.jar"))
        if not files:
            raise SystemExit(f"Missing {group}:{name}:{version} in Gradle cache; run the focused Gradle tests first")
        return files[0]

    spec = importlib.util.spec_from_file_location("tv_dev", ROOT / "tools/dev.py")
    dev = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(dev)
    sdk = dev.sdk_dir()
    if sdk is None:
        raise SystemExit("Missing Android SDK; run ./tools/dev.py doctor")
    gson = jar("com.google.code.gson", "gson", versions["gson"])
    dependencies = [gson, jar("org.json", "json", versions["jsonTest"]), sdk / "platforms/android-37.0/android.jar",
                    jar("androidx.annotation", "annotation-jvm", versions["annotation"]),
                    jar("org.jetbrains.kotlin", "kotlin-stdlib", versions["kotlin"]),
                    jar("org.jsoup", "jsoup", versions["jsoup"]),
                    jar("junit", "junit", versions["junit"]), jar("org.hamcrest", "hamcrest-core", "1.3")]
    args.cache_dir.mkdir(parents=True, exist_ok=True)
    systems = {versions["gson"]: gson}
    for version, expected in LEGACY.items():
        target = args.cache_dir / f"gson-{version}.jar"
        if not target.exists():
            with urllib.request.urlopen(f"https://repo.maven.apache.org/maven2/com/google/code/gson/gson/{version}/gson-{version}.jar", timeout=30) as response:
                data = response.read()
            if hashlib.sha256(data).hexdigest() != expected:
                raise SystemExit(f"SHA-256 mismatch for Gson {version}")
            target.write_bytes(data)
        if hashlib.sha256(target.read_bytes()).hexdigest() != expected:
            raise SystemExit(f"SHA-256 mismatch for {target}")
        systems[version] = target

    with tempfile.TemporaryDirectory(prefix="tv-gson-compat-") as temporary:
        work = Path(temporary)
        runner = work / "runner"
        runner.mkdir()
        subprocess.run(["javac", "--release", "21", "-d", str(runner),
                        str(ROOT / "tools/testing/gson/CompatibilityRunner.java")], check=True)
        classpath = os.pathsep.join(map(str, dependencies))
        production = [ROOT / "catvod/src/main/java/com/github/catvod/utils/Json.java",
                      ROOT / "app/src/main/java/com/fongmi/android/tv/api/rex/RexJson.java",
                      ROOT / "quickjs/src/main/java/com/fongmi/quickjs/utils/HtmlQuery.java"]
        production += [ROOT / f"catvod/src/main/java/com/github/catvod/bean/{name}.java"
                       for name in ("Class", "Danmaku", "Filter", "Result", "Sub", "Vod")]
        tests = [ROOT / f"{module}/src/test/java/{name.replace('.', '/')}.java"
                 for module, names in TESTS.items() for name in names]

        def run(label, sources, names, baseline=False):
            classes = work / label
            classes.mkdir()
            subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-cp", classpath,
                            "-d", str(classes), *map(str, sources)], check=True)
            for version, system in systems.items():
                print(f"{label}: Gson {version}", flush=True)
                result = subprocess.run(["java", "-cp", str(runner), "CompatibilityRunner", str(system),
                                         os.pathsep.join(map(str, [classes, *dependencies])), *names], capture_output=True, text=True)
                print(result.stdout, end="", flush=True)
                if result.stderr:
                    print(result.stderr, end="", flush=True)
                expected_failure = baseline and version in LEGACY
                if (result.returncode != 0) != expected_failure:
                    raise SystemExit(f"Unexpected result: {label}, Gson {version}, exit {result.returncode}")
                if expected_failure and ("java.lang.NoSuchMethodError" not in result.stdout or "JsonParser.parseString" not in result.stdout):
                    raise SystemExit(f"Baseline failed without reproducing the reported Gson method conflict: {version}")

        run("fixed", [*production, *tests], [name for names in TESTS.values() for name in names])
        if args.baseline:
            source = "app/src/main/java/com/fongmi/android/tv/api/rex/RexJson.java"
            original = work / "original/RexJson.java"
            original.parent.mkdir()
            original.write_bytes(subprocess.check_output(["git", "show", f"{args.baseline}:{source}"], cwd=ROOT))
            run("baseline", [original, ROOT / "app/src/test/java/com/fongmi/android/tv/api/rex/RexJsonTest.java"],
                TESTS["app"], baseline=True)
    if args.check_api:
        from gson.verify_api import verify
        verify(ROOT, systems["2.2.4"])
    print("Gson compatibility verification passed")


if __name__ == "__main__":
    main()
