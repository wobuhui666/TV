"""Local workflow tests using temporary Git repositories and a stand-in Gradle wrapper."""

from contextlib import redirect_stdout
import importlib.util
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / "dev.py"
SPEC = importlib.util.spec_from_file_location("dev", SCRIPT)
DEV = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(DEV)


class LocalWorkflowTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="tv dev ")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.enter_patch(patch.object(DEV, "ROOT", self.root))
        self.enter_patch(patch.dict(os.environ, {"PATH": os.environ["PATH"], "HOME": str(self.root)}, clear=True))
        self.git("init", "-q")
        self.git("config", "user.name", "TV test")
        self.git("config", "user.email", "test@example.invalid")
        self.git("config", "core.hooksPath", str(self.root / "no-hooks"))
        (self.root / "source").write_text("original\n")
        self.git("add", "source")
        self.git("commit", "-qm", "fixture")

    def enter_patch(self, patcher):
        patcher.start()
        self.addCleanup(patcher.stop)

    def git(self, *args):
        return subprocess.check_output(["git", "-C", self.root, *args], text=True).strip()

    def review(self, *args):
        return subprocess.run([sys.executable, SCRIPT, "review", *args], text=True, capture_output=True,
                              env=dict(os.environ, GIT_DIR=str(self.root / ".git"), GIT_WORK_TREE=str(self.root)))

    def test_staged_scope_ignores_unstaged_whitespace_and_preserves_index(self):
        source = self.root / "source"
        source.write_text("staged\n")
        self.git("add", "source")
        index = self.git("write-tree")
        source.write_text("pending   \n")
        self.assertEqual(0, self.review("--staged").returncode)
        result = self.review()
        self.assertEqual(1, result.returncode)
        self.assertIn("source:1:", result.stderr)
        self.assertEqual(index, self.git("write-tree"))
        self.assertEqual("pending   \n", source.read_text())

    def test_private_files_and_apks_fail_without_printing_contents(self):
        for name in ("local.properties", "test key.jks", "app.apk", "sign.keystore"):
            (self.root / name).write_text("personal-value   \n")
            self.git("add", "-f", name)
        self.git("config", "color.ui", "always")
        result = self.review("--staged")
        self.assertEqual(1, result.returncode)
        self.assertNotIn("personal-value", result.stdout + result.stderr)
        for name in ("local.properties", "test key.jks", "app.apk", "sign.keystore"):
            self.assertIn(name, result.stderr)

    def test_sdk_resolution_prefers_local_properties_and_supports_empty_environments(self):
        self.assertIsNone(DEV.sdk_dir())
        sdk = self.root / "android-sdk"
        jar = sdk / "platforms/android-37.0/android.jar"
        jar.parent.mkdir(parents=True)
        jar.touch()
        self.assertEqual(sdk, DEV.sdk_dir())
        os.environ["ANDROID_HOME"] = str(self.root / "explicit")
        self.assertEqual(self.root / "explicit", DEV.sdk_dir())
        (self.root / "local.properties").write_text("other=value\nsdk.dir = local\\ sdk\n")
        self.assertEqual(self.root / "local sdk", DEV.sdk_dir())

    def test_wrapper_passes_arguments_and_status_and_respects_overrides(self):
        wrapper = self.root / "gradlew"
        wrapper.write_text(
            "#!/usr/bin/env python3\n"
            "import json, os, sys\n"
            "with open('invocation', 'w') as output:\n"
            "    json.dump([sys.argv[1:], os.environ['MEDIA3_SOURCE_DIR'], os.environ['ANDROID_HOME']], output)\n"
            "sys.exit(7)\n"
        )
        wrapper.chmod(0o755)
        (self.root / ".media3").mkdir()
        os.environ["ANDROID_HOME"] = str(self.root / "SDK")
        for name, task in DEV.TASKS.items():
            with self.subTest(name=name), patch.object(sys, "argv", ["dev.py", name, "--offline"]):
                self.assertEqual(7, DEV.main())
                args, media, sdk = json.loads((self.root / "invocation").read_text())
                self.assertEqual(["-I", str(self.root / "gradle/sdk-compat.init.gradle"),
                                  task, "--max-workers=2", "--offline"], args)
                self.assertEqual(str(self.root / ".media3"), media)
                self.assertEqual(os.environ["ANDROID_HOME"], sdk)
        os.environ["MEDIA3_SOURCE_DIR"] = str(self.root)
        os.environ["TV_SDK_INIT"] = str(self.root / "custom.gradle")
        extra = [":app:testLeanbackArm64_v8aDebugUnitTest", "--tests", "*MyTest", "--max-workers", "1"]
        with patch.object(sys, "argv", ["dev.py", "gradle", *extra]):
            self.assertEqual(7, DEV.main())
        args, media, _ = json.loads((self.root / "invocation").read_text())
        self.assertEqual(["-I", os.environ["TV_SDK_INIT"], *extra], args)
        self.assertEqual(str(self.root), media)

    def test_offline_media_checkout_preserves_existing_changes_and_rejects_mismatches(self):
        for module in ("test-data", "test-utils", "test-utils-robolectric", "lib-inspector"):
            stub = self.root / ".github/media3-stubs" / module
            stub.mkdir(parents=True)
            (stub / "build.gradle").touch()
        target = self.root / ".media3"
        with patch.object(DEV, "MEDIA3_REF", self.git("rev-parse", "HEAD")), redirect_stdout(io.StringIO()):
            DEV.prepare_media(self.root)
            self.assertIsNone(DEV.media_error(target))
            (target / "source").write_text("pending\n")
            DEV.prepare_media(self.root)
            self.assertEqual("pending\n", (target / "source").read_text())
            settings = target / "settings.gradle.kts"
            settings.write_text("user settings\n")
            with self.assertRaises(SystemExit):
                DEV.prepare_media(self.root)
            self.assertEqual("user settings\n", settings.read_text())
        with self.assertRaisesRegex(SystemExit, "Media3 HEAD"):
            DEV.prepare_media(self.root)

    def test_failed_fetch_leaves_no_partial_checkout(self):
        failure = subprocess.CalledProcessError(128, "git fetch")
        with patch.object(subprocess, "run", side_effect=[None, None, failure]), \
                self.assertRaises(subprocess.CalledProcessError):
            DEV.prepare_media(self.root)
        self.assertFalse((self.root / ".media3").exists())
        self.assertEqual([], list(self.root.glob(".media3-init-*")))

    def test_external_media_override_does_not_initialize_another_checkout(self):
        os.environ["MEDIA3_SOURCE_DIR"] = str(self.root / "other")
        with self.assertRaisesRegex(SystemExit, "MEDIA3_SOURCE_DIR"):
            DEV.prepare_media(self.root)
        self.assertFalse((self.root / ".media3").exists())

    def test_doctor_reports_missing_components_and_sdk_conflicts_without_private_values(self):
        (self.root / "local.properties").write_text("sdk.dir=local-sdk\nsecret=personal-value\n")
        os.environ["ANDROID_HOME"] = str(self.root / "other-sdk")
        output = io.StringIO()
        with patch.object(DEV, "version_matches", return_value=True), redirect_stdout(output):
            self.assertEqual(1, DEV.doctor())
        self.assertIn("ANDROID_HOME 与所选 SDK 一致", output.getvalue())
        self.assertIn("ndk/29.0.14206865", output.getvalue())
        self.assertIn("Media3", output.getvalue())
        self.assertNotIn("personal-value", output.getvalue())

    def test_review_fails_when_branch_is_behind_upstream_unless_allowed(self):
        origin = self.root.parent / f"{self.root.name}-origin.git"
        self.addCleanup(lambda: subprocess.run(["rm", "-rf", str(origin)], check=False))
        subprocess.run(["git", "init", "-q", "--bare", str(origin)], check=True)
        self.git("branch", "-M", DEV.PRIMARY_BRANCH)
        self.git("remote", "add", "origin", str(origin))
        self.git("push", "-q", "-u", "origin", DEV.PRIMARY_BRANCH)
        # Advance origin from a second clone so local branch lags behind upstream.
        peer = self.root.parent / f"{self.root.name}-peer"
        self.addCleanup(lambda: subprocess.run(["rm", "-rf", str(peer)], check=False))
        subprocess.run(["git", "clone", "-q", "-b", DEV.PRIMARY_BRANCH, str(origin), str(peer)], check=True)
        subprocess.run(["git", "-C", str(peer), "config", "user.name", "TV test"], check=True)
        subprocess.run(["git", "-C", str(peer), "config", "user.email", "test@example.invalid"], check=True)
        (peer / "source").write_text("upstream update\n")
        subprocess.run(["git", "-C", str(peer), "commit", "-qam", "upstream"], check=True)
        subprocess.run(["git", "-C", str(peer), "push", "-q", "origin", DEV.PRIMARY_BRANCH], check=True)
        self.git("fetch", "-q", "origin")

        blocked = self.review()
        self.assertEqual(1, blocked.returncode)
        self.assertIn("落后上游 1 个提交", blocked.stderr)
        allowed = self.review("--allow-behind")
        self.assertEqual(0, allowed.returncode)

    def test_wt_new_list_and_prune_isolate_worktree_and_media3(self):
        origin = self.root.parent / f"{self.root.name}-wt-origin.git"
        target = self.root.parent / f"{self.root.name}-wt-feature"
        self.addCleanup(lambda: subprocess.run(["rm", "-rf", str(origin), str(target)], check=False))
        subprocess.run(["git", "init", "-q", "--bare", str(origin)], check=True)
        (self.root / ".gitignore").write_text("local.properties\n")
        self.git("add", ".gitignore")
        self.git("commit", "-qm", "ignore local properties")
        self.git("branch", "-M", DEV.PRIMARY_BRANCH)
        self.git("remote", "add", "origin", str(origin))
        self.git("push", "-q", "-u", "origin", DEV.PRIMARY_BRANCH)
        (self.root / "local.properties").write_text("sdk.dir=/fake/sdk\nsecret=personal-value\n")
        os.environ["MEDIA3_SOURCE_DIR"] = "/should/not/leak"

        output = io.StringIO()
        with redirect_stdout(output):
            self.assertEqual(0, DEV.wt_new("fix/sample-task", target=target, fetch=True, skip_media3=True))
        self.assertTrue((target / ".git").is_file())
        self.assertEqual("sdk.dir=/fake/sdk\nsecret=personal-value\n", (target / "local.properties").read_text())
        self.assertNotIn("personal-value", output.getvalue())
        self.assertEqual("fix/sample-task",
                         subprocess.check_output(["git", "-C", str(target), "branch", "--show-current"], text=True).strip())

        listed = io.StringIO()
        with redirect_stdout(listed):
            self.assertEqual(0, DEV.wt_list())
        self.assertIn("[fix/sample-task]", listed.getvalue())
        self.assertIn("clean", listed.getvalue())
        self.assertIn("merged-into-origin/ui/apple-tv-redesign", listed.getvalue())

        pruned = io.StringIO()
        with redirect_stdout(pruned):
            self.assertEqual(0, DEV.wt_prune())
        self.assertIn(f"git worktree remove {target}", pruned.getvalue())

        with self.assertRaisesRegex(SystemExit, "已存在"):
            DEV.wt_new("fix/another-task", target=target, fetch=False, skip_media3=True)


if __name__ == "__main__":
    unittest.main()
