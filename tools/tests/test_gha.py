"""Exercise GitHub Actions commands using a local bare remote and mocked GitHub responses."""

import base64
from contextlib import redirect_stdout, redirect_stderr
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import dev
import gha
sys.path.pop(0)
REAL_API = gha.api


class GitHubActionsTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="tv gha ")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.remote = self.root / "origin.git"
        self.work = self.root / "work"
        self.work.mkdir()
        self.use(patch.dict(os.environ, {"HOME": str(self.root), "PATH": os.environ["PATH"]}, clear=True))
        self.use(patch.object(gha, "ROOT", self.work))
        self.git = gha.git
        self.git("init", "-q", "-b", "main")
        self.git("config", "user.name", "Test user")
        self.git("config", "user.email", "test@example.invalid")
        self.git("config", "core.hooksPath", str(self.root / "no-hooks"))
        self.git("init", "-q", "--bare", self.remote)
        self.git("remote", "add", "origin", self.remote)
        self.source = self.work / "source"
        self.source.write_text("original\n")
        self.workflow = self.work / gha.WORKFLOW_PATH
        self.workflow.parent.mkdir(parents=True)
        self.workflow.write_bytes((dev.ROOT / gha.WORKFLOW_PATH).read_bytes())
        ui = self.workflow.with_name(gha.UI_WORKFLOW)
        ui.write_bytes((dev.ROOT / ".github/workflows" / gha.UI_WORKFLOW).read_bytes())
        self.git("add", ".")
        self.git("commit", "-qm", "fixture")
        self.git("push", "-qu", "origin", "main")
        self.base = self.git("rev-parse", "HEAD")
        self.repo = self.use(patch.object(gha, "repository", return_value="owner/TV"))
        self.api = self.use(patch.object(gha, "api", side_effect=self.respond))
        self.sleep = self.use(patch.object(gha.time, "sleep"))
        self.sha = self.base
        self.branch = "main"
        self.outcomes = ["success"]
        self.dispatched = None

    def use(self, patcher):
        result = patcher.start()
        self.addCleanup(patcher.stop)
        return result

    def respond(self, repo, path="", payload=None):
        self.assertEqual("owner/TV", repo)
        if not path:
            return {"default_branch": "main"}
        if path == "branches/main":
            return {"commit": {"sha": self.git("rev-parse", "origin/main")}}
        if path.startswith("contents/"):
            return {"content": base64.b64encode(self.workflow.read_bytes())}
        if path == "actions/workflows?per_page=100":
            return {"workflows": [dict(state="active", path=gha.WORKFLOW_PATH)]}
        if path == f"actions/workflows/{gha.WORKFLOW}/dispatches":
            self.dispatched = payload
            self.branch = payload["ref"]
            self.sha = self.git("rev-parse", f"origin/{self.branch}")
            return {"workflow_run_id": 143, "html_url": "https://github.com/owner/TV/actions/runs/143"}
        if path == "actions/runs/143":
            outcome = self.outcomes.pop(0)
            return dict(id=143, status="completed" if outcome else "queued", conclusion=outcome,
                        head_branch=self.branch, head_sha=self.sha, path=gha.WORKFLOW_PATH,
                        event="workflow_dispatch", html_url="https://github.com/owner/TV/actions/runs/143")
        if path == "actions/runs/143/jobs?per_page=100":
            return {"jobs": [dict(name="setup", conclusion="success"),
                             dict(name="build", html_url="job-url", conclusion="failure", steps=[
                                 dict(name="prepare", conclusion="success"), dict(name="compile", conclusion="failure")
                             ])]}
        self.fail(f"unexpected GitHub request {path}")

    def invoke(self, *args, expected=0):
        output = io.StringIO()
        with patch.object(sys, "argv", ["dev.py", "gha", *args, "--json"]), redirect_stdout(output), \
                redirect_stderr(io.StringIO()):
            self.assertEqual(expected, dev.main())
        return json.loads(output.getvalue())

    def stage(self, text="staged\n"):
        self.source.write_text(text)
        self.git("add", "source")

    def test_staged_snapshot_covers_local_commits_excludes_unstaged_and_preserves_index(self):
        self.git("switch", "-qc", "feature")
        (self.work / "before").write_text("from local commit")
        self.git("add", "before")
        self.git("commit", "-qm", "local only")
        head = self.git("rev-parse", "HEAD")
        self.stage()
        self.source.write_text("unstaged\n")
        (self.work / "private").write_text("untracked")
        index = self.work / ".git/index"
        original = index.read_bytes()
        preview = self.invoke("test", "--staged", "--dry-run")
        self.assertEqual(self.base, preview["base_sha"])
        self.assertEqual(["before", "source"], [c["path"] for c in preview["changes"]])
        self.assertIsNone(self.dispatched)
        self.assertEqual("origin/main", self.git("branch", "-r", "--format=%(refname:short)"))
        self.assertEqual(original, index.read_bytes())
        result = self.invoke("test", "--staged", "--expect-tree", preview["tree"])
        self.assertTrue(result["ref"].startswith("verify/agent-test-"))
        self.assertEqual({"ref": result["ref"], "inputs": {
            "validation_task": "test", "expected_sha": result["sha"]}}, self.dispatched)
        self.assertEqual(self.base, self.git("rev-parse", result["sha"] + "^"))
        self.assertEqual(preview["tree"], self.git("rev-parse", result["sha"] + "^{tree}"))
        self.assertEqual("staged", self.git("show", result["sha"] + ":source"))
        self.assertEqual(head, self.git("rev-parse", "HEAD"))
        self.assertEqual("feature", self.git("branch", "--show-current"))
        self.assertEqual(original, index.read_bytes())
        self.assertEqual("unstaged\n", self.source.read_text())
        self.assertEqual("untracked", (self.work / "private").read_text())

    def test_diverged_snapshot_uses_common_ancestor_and_does_not_merge(self):
        self.git("switch", "-qc", "remote-tip")
        (self.work / "remote-only").touch()
        self.git("add", "remote-only")
        self.git("commit", "-qm", "remote")
        self.git("push", "-q", "origin", "HEAD:main")
        self.git("switch", "-q", "main")
        self.stage("local\n")
        self.git("commit", "-qm", "local")
        self.git("rm", "-q", "source")
        result = self.invoke("tv", "--staged", "--dry-run")
        self.assertEqual(self.base, result["base_sha"])
        self.assertEqual([dict(status="D", path="source")], result["changes"])

    def test_snapshot_rejects_empty_changed_or_private_content(self):
        with self.assertRaisesRegex(SystemExit, "没有改动"):
            self.invoke("test", "--staged")
        self.stage()
        tree = self.invoke("test", "--staged", "--dry-run")["tree"]
        self.stage("updated\n")
        with self.assertRaisesRegex(SystemExit, "预览不一致"):
            self.invoke("test", "--staged", "--expect-tree", tree)
        (self.work / "local.properties").write_text("private-value")
        self.git("add", "local.properties")
        self.git("commit", "-qm", "private")
        self.stage()
        with self.assertRaisesRegex(SystemExit, "local.properties") as caught:
            self.invoke("test", "--staged")
        self.assertNotIn("private-value", str(caught.exception))
        self.assertIsNone(self.dispatched)

    def test_staged_uses_workflow_from_index(self):
        self.workflow.write_text("old\n")
        self.git("add", gha.WORKFLOW_PATH)
        self.workflow.write_bytes((dev.ROOT / gha.WORKFLOW_PATH).read_bytes())
        with self.assertRaisesRegex(SystemExit, "缺少单项验证入口"):
            self.invoke("test", "--staged")
        self.assertIsNone(self.dispatched)

    def test_default_requires_clean_pushed_head_but_ref_targets_remote(self):
        self.stage()
        with self.assertRaisesRegex(SystemExit, "未提交"):
            self.invoke("tv")
        self.git("commit", "-qm", "unpublished")
        with self.assertRaisesRegex(SystemExit, "HEAD"):
            self.invoke("tv")
        self.assertEqual(self.base, self.invoke("tv", "--ref", "main", "--dry-run")["sha"])
        self.assertIsNone(self.dispatched)
        result = self.invoke("tv", "--ref", "main")
        self.assertEqual(self.base, result["sha"])
        self.assertEqual("tv", self.dispatched["inputs"]["validation_task"])

    def test_wait_returns_specific_run_and_failure_steps(self):
        self.outcomes = [None, "failure"]
        result = self.invoke("lint", "--wait", expected=1)
        self.assertEqual(143, result["run_id"])
        self.assertEqual("failure", result["conclusion"])
        self.assertEqual([dict(name="build", url="job-url", steps=["compile"])], result["failed_jobs"])
        self.sleep.assert_called_once()

    def test_watch_and_status_work_without_dispatch(self):
        self.outcomes = [None, "cancelled", "success"]
        self.assertEqual("queued", self.invoke("status", "143")["status"])
        self.assertEqual("cancelled", self.invoke("watch", "143", expected=1)["conclusion"])
        self.assertEqual("success", self.invoke("watch", "143")["conclusion"])
        self.assertIsNone(self.dispatched)

    def test_refuses_mismatched_sha_and_missing_dispatch_id(self):
        with patch.object(gha, "dispatch", side_effect=lambda info: info.update(run_id=143)):
            self.sha = "b" * 40
            result = self.invoke("mobile", expected=1)
            self.assertEqual("inspect", result["error"]["phase"])
            self.assertIn("不匹配", result["error"]["message"])
        with patch.object(gha, "api", return_value={}) as api, self.assertRaisesRegex(RuntimeError, "ID"):
            gha.dispatch(dict(repo="owner/TV", workflow=gha.WORKFLOW, task="test", ref="main", sha=self.base))
        api.assert_called_once()

    def test_download_uses_exact_run_and_protects_existing_files(self):
        with patch.object(subprocess, "run") as run:
            result = self.invoke("download", "143", "--name", "agent-lint-143")
            dest = Path(result["directory"])
            self.assertEqual(self.work / "build/gha/143", dest)
            self.assertEqual(["gh", "run", "download", "143", "--repo", "github.com/owner/TV",
                              "--dir", str(dest), "--name", "agent-lint-143"], run.call_args.args[0])
            dest.mkdir(parents=True)
            (dest / "result").touch()
            with self.assertRaisesRegex(SystemExit, "非空"):
                self.invoke("download", "143")
            run.assert_called_once()

    def test_fork_uses_registered_ui_entry_and_does_not_push_to_origin(self):
        def fork_response(repo, path="", payload=None):
            if repo == "owner/TV":
                return self.respond(repo, path, payload)
            self.assertEqual("fork/TV", repo)
            if not path:
                return {"parent": {"full_name": "owner/TV"}}
            if path == "actions/workflows?per_page=100":
                return {"workflows": [dict(state="active", path=".github/workflows/tv-ui-verify.yml")]}
            self.fail(path)

        self.api.side_effect = fork_response
        self.stage()
        with patch.dict(os.environ, {"TV_GHA_REPO": "fork/TV"}):
            preview = self.invoke("test", "--staged", "--dry-run")
            self.assertEqual("fork/TV", preview["repo"])
            self.assertEqual(gha.UI_WORKFLOW, preview["workflow"])
            with patch.object(gha, "push_snapshot", return_value=self.sha) as push, \
                    patch.object(gha, "dispatch") as dispatch, patch.object(gha, "inspect_run", return_value=0):
                self.invoke("test", "--staged")
                self.assertEqual("https://github.com/fork/TV.git", push.call_args.args[1])
                self.assertEqual(gha.UI_WORKFLOW, dispatch.call_args.args[0]["workflow"])
            self.assertEqual("owner/TV", self.invoke("tv", "--repo", "owner/TV", "--staged", "--dry-run")["repo"])

    def test_explicit_repo_can_use_a_separate_validation_repository(self):
        self.stage()
        self.api.side_effect = lambda repo, path="", payload=None: self.respond("owner/TV", path, payload)
        preview = self.invoke("test", "--staged", "--repo", "other/TV", "--dry-run")
        self.assertEqual("other/TV", preview["repo"])
        with patch.object(gha, "push_snapshot", return_value=self.sha) as push, \
                patch.object(gha, "dispatch"), patch.object(gha, "inspect_run", return_value=0):
            self.invoke("test", "--staged", "--repo", "other/TV")
        self.assertEqual("https://github.com/other/TV.git", push.call_args.args[1])

    def test_failed_dispatch_reports_reusable_branch_without_repeating_push(self):
        error = io.StringIO()
        info = dict(repo="fork/TV", workflow=gha.UI_WORKFLOW, ref="verify/agent-test-abc", task="test", sha=self.sha)
        with patch.object(gha, "api", side_effect=subprocess.CalledProcessError(1, "gh")) as api, \
                redirect_stderr(error), self.assertRaises(subprocess.CalledProcessError):
            gha.dispatch(info)
        api.assert_called_once_with("fork/TV", "actions/workflows/tv-ui-verify.yml/dispatches",
                                    dict(ref=info["ref"], inputs=dict(validation_task="test", expected_sha=self.sha)))
        self.assertIn("--repo fork/TV --ref verify/agent-test-abc", error.getvalue())
        self.assertNotIn("--staged", error.getvalue())

    def test_disabled_actions_error_preserves_uploaded_snapshot_in_json(self):
        self.stage()
        index = self.work / ".git/index"
        original = index.read_bytes()
        def disabled(repo, path="", payload=None):
            if path.endswith("/dispatches"):
                raise subprocess.CalledProcessError(1, "gh", stderr=
                    "gh: Actions has been disabled for this repository. (HTTP 422)\n")
            return self.respond(repo, path, payload)
        self.api.side_effect = disabled
        with patch.object(gha, "push_snapshot", wraps=gha.push_snapshot) as push:
            result = self.invoke("test", "--staged", expected=1)
        push.assert_called_once()
        self.assertEqual("error", result["status"])
        self.assertIsNone(result["conclusion"])
        self.assertTrue(result["snapshot_pushed"])
        self.assertEqual(422, result["error"]["http_status"])
        self.assertEqual("dispatch", result["error"]["phase"])
        self.assertEqual(self.git("rev-parse", "origin/" + result["ref"]), result["sha"])
        self.assertIn("--ref " + result["ref"], result["retry_command"])
        self.assertNotIn("--staged", result["retry_command"])
        self.assertEqual(original, index.read_bytes())

    def test_inspection_error_retains_run_id_and_expected_commit(self):
        def broken(repo, path="", payload=None):
            if path == "actions/runs/143":
                raise subprocess.CalledProcessError(1, "gh", stderr="gh: Bad Gateway (HTTP 502)\n")
            return self.respond(repo, path, payload)
        self.api.side_effect = broken
        result = self.invoke("test", expected=1)
        self.assertEqual(143, result["run_id"])
        self.assertEqual(self.base, result["sha"])
        self.assertEqual(502, result["error"]["http_status"])
        self.assertEqual("inspect", result["error"]["phase"])

    def test_push_failure_does_not_dispatch_or_claim_uploaded_snapshot(self):
        self.stage()
        with patch.object(gha, "push_snapshot", side_effect=subprocess.CalledProcessError(1, "git")) as push:
            result = self.invoke("test", "--staged", expected=1)
        push.assert_called_once()
        self.assertIsNone(self.dispatched)
        self.assertFalse(result["snapshot_pushed"])
        self.assertEqual("push", result["error"]["phase"])

    def test_preflight_query_failure_returns_json_before_any_push(self):
        self.stage()
        self.api.side_effect = subprocess.CalledProcessError(1, "gh",
                                                             stderr="gh: Not Found (HTTP 404)\n")
        with patch.object(gha, "push_snapshot") as push:
            result = self.invoke("test", "--staged", expected=1)
        push.assert_not_called()
        self.assertEqual("preflight", result["error"]["phase"])
        self.assertEqual(404, result["error"]["http_status"])
        self.assertEqual("owner/TV", result["repo"])

    def test_api_error_keeps_raw_response_off_standard_output(self):
        output = io.StringIO()
        error = io.StringIO()
        response = subprocess.CompletedProcess(["gh"], 1, '{"private":"value"}',
                                               "gh: Actions disabled (HTTP 422)\n")
        with patch.object(subprocess, "run", return_value=response), \
                redirect_stdout(output), redirect_stderr(error), self.assertRaises(subprocess.CalledProcessError):
            REAL_API("owner/TV", "actions/workflows/build-validation.yml/dispatches", {"ref": "main"})
        self.assertEqual("", output.getvalue())
        self.assertIn("HTTP 422", error.getvalue())
        self.assertNotIn("private", error.getvalue())

    def test_workflow_single_tasks_match_local_gradle_commands(self):
        text = self.workflow.read_text()
        for name, task in dev.TASKS.items():
            tasks = [task]
            if name == "test":
                tasks = [":catvod:testDebugUnitTest", ":quickjs:testDebugUnitTest", task]
            self.assertIn(f"{name}) tasks=({' '.join(tasks)}) ;;", text)
        self.assertIn('./gradlew -I "$RUNNER_TEMP/tv-validation.init.gradle" "${tasks[@]}"', text)
        self.assertIn("default: full", text)
        self.assertIn("github.sha != inputs.expected_sha", text)
        for name in ("TMDB_API_KEY", "ASSRT_API_TOKEN"):
            self.assertIn(f"matrix.package != 'agent' && secrets.{name} || ''", text)


if __name__ == "__main__":
    unittest.main()
