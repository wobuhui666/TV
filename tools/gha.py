"""Run the repository's debug validation workflow via GitHub CLI."""

import base64
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import time
from urllib.parse import quote
import uuid

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW = "build-validation.yml"
WORKFLOW_PATH = f".github/workflows/{WORKFLOW}"
UI_WORKFLOW = "tv-ui-verify.yml"


def git(*args, env=None):
    return subprocess.check_output(["git", "--no-optional-locks", *args], cwd=ROOT, env=env,
                                   text=True, errors="surrogateescape").rstrip("\n")


def repository(push=False):
    # Keep gh and git on the same repository, even for forks with a different gh default.
    url = git("remote", "get-url", "origin")
    match = re.fullmatch(r"(?:https://github\.com/|git@github\.com:|ssh://git@github\.com/)"
                         r"([\w.-]+/[\w.-]+?)(?:\.git)?/?", url)
    if not match:
        sys.exit("请使用 github.com 的 HTTPS 或 SSH origin。")
    if push and git("remote", "get-url", "--push", "--all", "origin") != url:
        sys.exit("origin 的推送地址与拉取地址不一致，已停止发送快照。")
    return match[1]


def api(repo, path="", payload=None):
    # This API version returns the actual dispatched run ID, even for concurrent requests.
    cmd = ["gh", "api", "--hostname", "github.com", "-H", "X-GitHub-Api-Version: 2026-03-10",
           f"repos/{repo}/{path}".rstrip("/")]
    if payload is not None:
        cmd.extend(["--method", "POST", "--input", "-"])
    result = subprocess.run(cmd, cwd=ROOT, text=True, capture_output=True,
                            input=json.dumps(payload) if payload is not None else None)
    if result.returncode:
        print(result.stderr.strip(), file=sys.stderr)
        raise subprocess.CalledProcessError(result.returncode, cmd, result.stdout, result.stderr)
    return json.loads(result.stdout) if result.stdout.strip() else {}


def branch_sha(repo, branch):
    if branch.startswith("-") or subprocess.run(
        ["git", "check-ref-format", f"refs/heads/{branch}"], cwd=ROOT
    ).returncode:
        sys.exit("请指定有效的远端分支名。")
    return api(repo, f"branches/{quote(branch, safe='')}")["commit"]["sha"]


def index_tree():
    # write-tree can update the cache-tree extension. Keep even these writes off the user's index.
    index = git("rev-parse", "--path-format=absolute", "--git-path", "index")
    with tempfile.TemporaryDirectory() as temp:
        copy = Path(temp) / "index"
        shutil.copyfile(index, copy)
        return git("write-tree", env=dict(os.environ, GIT_INDEX_FILE=str(copy)))


def snapshot(repo, excluded_path):
    if git("ls-files", "--unmerged", "-z"):
        sys.exit("暂存区有未解决的合并冲突。")
    head = git("rev-parse", "HEAD")
    tree = index_tree()
    if tree == git("rev-parse", f"{head}^{{tree}}"):
        sys.exit("暂存区没有改动，请先按路径暂存待验证的文件。")

    upstream = git("for-each-ref", "--format=%(upstream)", git("rev-parse", "--symbolic-full-name", "HEAD"))
    branch = upstream.removeprefix("refs/remotes/origin/") if upstream.startswith("refs/remotes/origin/") else None
    if not branch:
        branch = api(repo)["default_branch"]
    remote = branch_sha(repo, branch)
    try:
        base = git("merge-base", head, remote)
    except subprocess.CalledProcessError:
        sys.exit(f"无法确定与 origin/{branch} 的共同基线，请先运行 git fetch origin 并核对历史。")
    paths = git("diff", "--no-renames", "--name-status", "-z", base, tree, "--").split("\0")
    changes = []
    for status, path in zip(paths[::2], paths[1::2]):
        if status != "D" and excluded_path(path):
            sys.exit(f"快照包含本地配置、签名库或 APK，已停止发送 {path!r}")
        changes.append({"status": status, "path": path})
    if not changes:
        sys.exit("快照与远端共同基线没有差异。")
    return dict(base_ref=branch, base_sha=base, tree=tree, changes=changes)


def push_snapshot(info, destination):
    # A single synthetic commit on a published parent avoids sending local commit history.
    identity = {"NAME": "TV validation", "EMAIL": "validation@example.invalid"}
    env = {f"GIT_{role}_{key}": value for role in ("AUTHOR", "COMMITTER") for key, value in identity.items()}
    sha = git("commit-tree", info["tree"], "-p", info["base_sha"], "-m", "Validate staged TV snapshot",
              env=dict(os.environ, **env))
    ref = f"refs/heads/{info['ref']}"
    git("push", "--no-follow-tags", "--recurse-submodules=no", f"--force-with-lease={ref}:", destination, f"{sha}:{ref}")
    print(f"已发送 {info['repo']} {info['ref']} @ {sha}", file=sys.stderr, flush=True)
    return sha


def workflow_for(repo):
    workflows = api(repo, "actions/workflows?per_page=100")["workflows"]
    active = {w["path"] for w in workflows if w["state"] == "active"}
    for name in (WORKFLOW, UI_WORKFLOW):
        if f".github/workflows/{name}" in active:
            return name
    sys.exit(f"{repo} 未启用 {WORKFLOW} 或 {UI_WORKFLOW}，请检查仓库 Actions 设置。")


def target(args, repo, origin, excluded_path):
    info = dict(repo=repo, task=args.action)
    if args.staged:
        info.update(snapshot(origin, excluded_path))
        if args.expect_tree is not None and info["tree"] != args.expect_tree:
            sys.exit("暂存区快照与预览不一致，请重新运行 --dry-run 并检查差异。")
        info["ref"] = f"verify/agent-{args.action}-{uuid.uuid4().hex[:12]}"
    else:
        if not args.ref and git("status", "--porcelain", "--untracked-files=normal"):
            sys.exit("有未提交的改动。用 --staged 验证暂存区，或用 --ref 明确只验证远端分支。")
        branch = args.ref or git("branch", "--show-current")
        if not branch:
            sys.exit("当前没有分支，请用 --ref 明确指定远端分支。")
        sha = branch_sha(repo, branch)
        if not args.ref and git("rev-parse", "HEAD") != sha:
            sys.exit(f"HEAD 与 {repo} 的 {branch} 不同。用 --ref {branch} 可明确只验证远端版本。")
        info.update(ref=branch, sha=sha)
    info["workflow"] = workflow_for(repo)
    for filename in dict.fromkeys((WORKFLOW, info["workflow"])):
        path = f".github/workflows/{filename}"
        if args.staged:
            workflow = git("show", f"{info['tree']}:{path}")
        else:
            data = api(repo, f"contents/{path}?ref={info['sha']}")
            workflow = base64.b64decode(data["content"]).decode()
        if "validation_task:" not in workflow or "expected_sha:" not in workflow:
            sys.exit(f"目标版本缺少单项验证入口。请先将 {path} 的更新纳入待测版本。")
    return info


def dispatch(info):
    payload = {"ref": info["ref"], "inputs": {"validation_task": info["task"], "expected_sha": info["sha"]}}
    info["retry_command"] = shlex.join(["./tools/dev.py", "gha", info["task"], "--repo", info["repo"],
                                      "--ref", info["ref"], "--wait", "--json"])
    try:
        response = api(info["repo"], f"actions/workflows/{info['workflow']}/dispatches", payload)
    except subprocess.CalledProcessError:
        print(f"请检查 https://github.com/{info['repo']}/actions 是否已有本次运行。"
              f"确认未触发且仓库可用后可重试\n{info['retry_command']}", file=sys.stderr)
        raise
    run_id = response.get("workflow_run_id")
    if not run_id:
        raise RuntimeError("GitHub 未返回运行 ID。请在 Actions 中核对这次请求，避免重复触发。")
    del info["retry_command"]
    info.update(run_id=run_id, url=response["html_url"])
    print(f"Run {run_id}  {info['url']}  预期提交 {info['sha']}", file=sys.stderr, flush=True)


def inspect_run(info, wait):
    repo = info["repo"]
    path = f"actions/runs/{info['run_id']}"
    previous = None
    while True:
        data = api(repo, path)
        if "task" in info and (data["id"] != info["run_id"] or data["head_sha"] != info["sha"]
                               or data["head_branch"] != info["ref"]
                               or data["path"] != f".github/workflows/{info['workflow']}"
                               or data["event"] != "workflow_dispatch"):
            raise RuntimeError(f"运行与请求不匹配，请核对 {data['html_url']} @ {data['head_sha']}")
        info.update(ref=data["head_branch"], sha=data["head_sha"], url=data["html_url"],
                    status=data["status"], conclusion=data["conclusion"])
        if not wait or data["status"] == "completed":
            break
        if data["status"] != previous:
            previous = data["status"]
            print(f"Run {info['run_id']}  {previous}  {info['url']}", file=sys.stderr, flush=True)
        time.sleep(15)
    info["failed_jobs"] = []
    if info["conclusion"] not in (None, "success"):
        for job in api(repo, f"{path}/jobs?per_page=100")["jobs"]:
            if job["conclusion"] in (None, "success", "skipped", "neutral"):
                continue
            steps = [step["name"] for step in job.get("steps", [])
                     if step["conclusion"] in ("failure", "timed_out", "cancelled")]
            info["failed_jobs"].append(dict(name=job["name"], steps=steps, url=job["html_url"]))
    return int(info["status"] == "completed" and info["conclusion"] != "success")


def download(repo, args):
    dest = (args.dir or ROOT / "build/gha" / str(args.run_id)).resolve()
    if dest.exists() and (not dest.is_dir() or any(dest.iterdir())):
        sys.exit("下载目录非空，请用 --dir 指定新的目录。")
    cmd = ["gh", "run", "download", str(args.run_id), "--repo", f"github.com/{repo}", "--dir", str(dest)]
    if args.name:
        cmd.extend(["--name", args.name])
    subprocess.run(cmd, cwd=ROOT, check=True, stdout=sys.stderr)
    return dict(repo=repo, run_id=args.run_id, directory=str(dest))


def report(info, as_json):
    if as_json:
        print(json.dumps(info))
        return
    if "error" in info:
        print(info["repo"], info.get("ref", ""), info.get("sha", ""))
        print(info["error"]["phase"], info["error"]["message"])
        if "retry_command" in info:
            print(info["retry_command"])
        return
    if "directory" in info:
        print(f"Run {info['run_id']}  {info['directory']}")
        return
    print(info["repo"], info.get("task", ""), info["ref"], info.get("sha", info.get("tree")))
    if "workflow" in info:
        print(info["workflow"])
    if "base_sha" in info:
        print(f"共同基线 origin/{info['base_ref']}  {info['base_sha']}")
        for change in info["changes"]:
            print(change["status"], repr(change["path"]))
    if "run_id" in info:
        print(f"Run {info['run_id']}  {info['conclusion'] or info['status']}  {info['url']}")
        for job in info["failed_jobs"]:
            print(job["name"], " / ".join(job["steps"]), job["url"])
    else:
        print("仅预览，未发送代码或触发工作流。")


def report_error(info, phase, error, as_json):
    details = dict(phase=phase, message=str(error))
    if isinstance(error, subprocess.CalledProcessError):
        details["message"] = "命令执行失败，请检查标准错误输出。"
        if error.stderr:
            match = re.search(r"^gh: (.+) \(HTTP (\d+)\)", error.stderr, re.MULTILINE)
            if match:
                details.update(message=match[1], http_status=int(match[2]))
    info.update(status="error", conclusion=None, error=details)
    report(info, as_json)
    return 1


def run(args, excluded_path):
    if getattr(args, "run_id", 1) <= 0:
        sys.exit("RUN_ID 必须是正整数。")
    origin = repository(push=getattr(args, "staged", False) and args.repo is None)
    if args.repo is not None and not re.fullmatch(r"[A-Za-z0-9-]+/[A-Za-z0-9_.-]+", args.repo):
        sys.exit("--repo 需要 OWNER/REPO 格式的 GitHub 仓库名。")
    repo = args.repo or origin
    if args.action == "download":
        try:
            result = download(repo, args)
        except (subprocess.CalledProcessError, OSError) as error:
            return report_error(dict(repo=repo, run_id=args.run_id), "download", error, args.json)
        report(result, args.json)
        return 0
    if args.action in ("status", "watch"):
        info = dict(repo=repo, run_id=args.run_id)
        wait = args.action == "watch"
    else:
        try:
            info = target(args, repo, origin, excluded_path)
        except (subprocess.CalledProcessError, OSError, RuntimeError) as error:
            return report_error(dict(repo=repo, task=args.action), "preflight", error, args.json)
        if args.dry_run:
            report(info, args.json)
            return 0
        wait = args.wait
    phase = "inspect"
    try:
        if args.action not in ("status", "watch"):
            if args.staged:
                phase = "push"
                destination = f"https://github.com/{repo}.git" if args.repo else "origin"
                info["snapshot_pushed"] = False
                info["sha"] = push_snapshot(info, destination)
                info["snapshot_pushed"] = True
            phase = "dispatch"
            dispatch(info)
        phase = "inspect"
        result = inspect_run(info, wait)
    except (subprocess.CalledProcessError, OSError, RuntimeError) as error:
        return report_error(info, phase, error, args.json)
    report(info, args.json)
    return result
