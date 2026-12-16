#!/usr/bin/env python3
"""TV 本地开发与远程验证工具。环境与工作树配置见 LOCAL_BUILD_ENV.md。"""

import argparse
import os
from pathlib import Path
import re
import runpy
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
MEDIA3_REF = runpy.run_path(str(ROOT / "third_party/media3/apply_patches.py"))["BASE_COMMIT"]
SETTINGS = ROOT / ".github/media3-composite-settings.gradle.kts"
TASKS = {
    "test": ":app:testLeanbackArm64_v8aDebugUnitTest",
    "lint": ":app:lintLeanbackArm64_v8aDebug",
    "tv": ":app:assembleLeanbackArm64_v8aDebug",
    "mobile": ":app:assembleMobileArm64_v8aDebug",
}


def sdk_dir():
    properties = ROOT / "local.properties"
    if properties.is_file():
        for line in properties.read_text(encoding="utf-8", errors="replace").splitlines():
            match = re.match(r"^\s*sdk\.dir\s*[=:]\s*(.+?)\s*$", line)
            if match:
                path = re.sub(r"\\([ :\\])", r"\1", match[1])
                return (ROOT / path).resolve()
    for variable in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(variable):
            return Path(os.environ[variable]).resolve()
    for name in ("Android/Sdk", "android-sdk", "Library/Android/sdk"):
        path = Path.home() / name
        if (path / "platforms/android-37.0/android.jar").is_file():
            return path.resolve()
    return None


def media_dir():
    return Path(os.environ.get("MEDIA3_SOURCE_DIR") or ROOT / ".media3").resolve()


def sdk_init():
    return Path(os.environ.get("TV_SDK_INIT") or ROOT / "gradle/sdk-compat.init.gradle").resolve()


def media_error(directory):
    if not (directory / ".git").exists():
        return "缺少 Media3 检出目录。可运行 ./tools/dev.py media3"
    result = subprocess.run(["git", "-C", directory, "rev-parse", "--verify", "HEAD"],
                            capture_output=True, text=True)
    if result.returncode:
        return "无法读取 Media3 HEAD，请检查现有检出目录"
    head = result.stdout.strip()
    if head != MEDIA3_REF:
        return f"Media3 HEAD 为 {head}，需要 {MEDIA3_REF}"
    settings = directory / "settings.gradle.kts"
    if not settings.is_file() or settings.read_bytes() != SETTINGS.read_bytes():
        return "请核对 Media3 的 settings.gradle.kts 与 .github/media3-composite-settings.gradle.kts"
    stubs = directory.parent / ".github/media3-stubs"
    for module in ("lib-inspector", "test-data", "test-utils", "test-utils-robolectric"):
        if not (stubs / module / "build.gradle").is_file():
            return f"Media3 父目录缺少 .github/media3-stubs/{module}/build.gradle"
    return None


def prepare_media(source):
    target = ROOT / ".media3"
    if media_dir() != target.resolve():
        sys.exit("MEDIA3_SOURCE_DIR 指向其他目录。请先核对或取消该变量再初始化当前工作树。")
    if target.exists() or target.is_symlink():
        error = media_error(target.resolve())
        if error:
            sys.exit(f"{error}。已保留现有 .media3")
        print("已配置 .media3，保留现有文件。")
        return
    if source and not source.is_dir():
        sys.exit("--from 需要一个本地 Media3 Git 仓库目录")
    remote = str(source.resolve()) if source else "https://github.com/wobuhui666/media.git"
    # Prepare a separate checkout so an interrupted fetch cannot leave a partial .media3.
    with tempfile.TemporaryDirectory(dir=ROOT, prefix=".media3-init-") as temp:
        checkout = Path(temp) / "media"
        subprocess.run(["git", "init", "--quiet", checkout], check=True)
        git = ["git", "-C", checkout]
        subprocess.run([*git, "remote", "add", "origin", remote], check=True)
        subprocess.run([*git, "fetch", "--quiet", "--depth=1", "origin", MEDIA3_REF], check=True)
        subprocess.run([*git, "checkout", "--quiet", "--detach", MEDIA3_REF], check=True)
        shutil.copyfile(SETTINGS, checkout / "settings.gradle.kts")
        checkout.rename(target)
    print(f"已初始化 .media3 @ {MEDIA3_REF}")


def version_matches(command, pattern):
    try:
        result = subprocess.run([command, "--version"], text=True, capture_output=True)
    except OSError:
        return False
    return result.returncode == 0 and re.search(pattern, result.stdout + result.stderr) is not None


def doctor():
    java_home = os.environ.get("JAVA_HOME")
    java = Path(java_home) / "bin" if java_home else Path()
    checks = {
        "Gradle Wrapper（./gradlew）": os.access(ROOT / "gradlew", os.X_OK),
        "SDK 兼容脚本（TV_SDK_INIT 或 gradle/sdk-compat.init.gradle）": sdk_init().is_file(),
        "JDK 21（JAVA_HOME 或 PATH）": all(
            version_matches(str(java / name), r"\b(?:openjdk|java|javac) 21(?:\.|\s)") for name in ("java", "javac")
        ),
        "JDK keytool": shutil.which(str(java / "keytool")) is not None,
        "Python 3.10（PATH 中的 python3.10）": version_matches("python3.10", r"Python 3\.10\."),
    }
    sdk = sdk_dir()
    checks["Android SDK（sdk.dir 或 ANDROID_HOME）"] = sdk is not None and sdk.is_dir()
    if sdk:
        for variable in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
            if os.environ.get(variable):
                checks[f"{variable} 与所选 SDK 一致"] = Path(os.environ[variable]).resolve() == sdk
        for component in ("platforms/android-37.0/android.jar", "build-tools/37.0.0/aapt2",
                          "platform-tools/adb", "ndk/29.0.14206865/ndk-build", "cmake/3.22.1/bin/cmake"):
            checks[component] = (sdk / component).is_file()
    checks["Git"] = shutil.which("git") is not None
    if checks["Git"]:
        error = media_error(media_dir())
        checks[error or f"Media3 {MEDIA3_REF[:12]} 与 composite settings"] = not error
    for label, passed in checks.items():
        print("[通过]" if passed else "[缺失或不匹配]", label)
    if not all(checks.values()):
        print("配置步骤见 LOCAL_BUILD_ENV.md")
        return 1
    return 0


def gradle(command, args):
    env = os.environ.copy()
    sdk = sdk_dir()
    if sdk and not (env.get("ANDROID_HOME") or env.get("ANDROID_SDK_ROOT")):
        env["ANDROID_HOME"] = str(sdk)
    media = media_dir()
    if not media.is_dir():
        sys.exit("缺少 Media3 源码，请运行 ./tools/dev.py doctor")
    env["MEDIA3_SOURCE_DIR"] = str(media)
    tasks = [TASKS[command]] if command in TASKS else []
    if not any(arg == "--max-workers" or arg.startswith("--max-workers=") for arg in args):
        args = ["--max-workers=2", *args]
    return subprocess.run([ROOT / "gradlew", "-I", sdk_init(), *tasks, *args], cwd=ROOT, env=env).returncode


def excluded_path(name):
    return Path(name).name.lower() == "local.properties" or name.lower().endswith((".apk", ".jks", ".keystore"))


def review(staged):
    git = ["git", "--no-optional-locks", "--no-pager", "-C", ROOT]
    if staged:
        subprocess.run([*git, "diff", "--cached", "--stat"], check=True)
    else:
        subprocess.run([*git, "status", "--short", "--branch"], check=True)
    paths = subprocess.check_output([*git, "diff", "--cached", "--name-only", "--diff-filter=d", "-z"])
    failed = False
    if subprocess.check_output([*git, "ls-files", "--unmerged", "-z"]):
        print("仍有未解决的合并冲突", file=sys.stderr)
        failed = True
    for path in paths.split(b"\0"):
        name = os.fsdecode(path)
        if excluded_path(name):
            print(f"请移出暂存区 {name!r}", file=sys.stderr)
            failed = True
    scopes = [["--cached"]] if staged else [["--cached"], []]
    for options in scopes:
        result = subprocess.run([*git, "diff", *options, "--check", "--no-color"], stdout=subprocess.PIPE)
        if result.returncode:
            # git diff --check also prints source lines, which may contain private values.
            print("暂存区检查失败" if options else "工作区检查失败", file=sys.stderr)
            for line in result.stdout.splitlines():
                if not line.startswith(b"+") and re.search(rb":\d+: ", line):
                    print(os.fsdecode(line), file=sys.stderr)
            failed = True
    if failed:
        return 1
    if staged and not paths and not subprocess.run([*git, "diff", "--cached", "--quiet"]).returncode:
        print("暂存区没有改动。")
    else:
        print("Git 检查通过。")
    return 0


def add_gha_commands(commands):
    gha = commands.add_parser("gha", help="通过 GitHub Actions 验证代码或查看结果", allow_abbrev=False)
    actions = gha.add_subparsers(dest="action", required=True)
    options = {**TASKS, "status": "查看运行状态和失败步骤", "watch": "等待指定运行结束", "download": "下载指定运行的产物"}
    for action, help_text in options.items():
        command = actions.add_parser(action, help=help_text, allow_abbrev=False)
        command.add_argument("--repo", metavar="OWNER/REPO", default=os.environ.get("TV_GHA_REPO"),
                             help="GitHub 目标仓库，默认使用 TV_GHA_REPO 或 origin")
        command.add_argument("--json", action="store_true", help="向标准输出写入 JSON")
        if action in TASKS:
            mode = command.add_mutually_exclusive_group()
            mode.add_argument("--ref", metavar="BRANCH", help="仅验证目标仓库指定分支，忽略本地改动")
            mode.add_argument("--staged", action="store_true", help="把暂存区快照推送到独立验证分支")
            command.add_argument("--dry-run", action="store_true", help="只预览目标与快照差异，不推送或触发工作流")
            command.add_argument("--expect-tree", metavar="TREE", help="仅在 --staged 快照与预览的 tree 一致时发送")
            command.add_argument("--wait", action="store_true", help="等到验证结束，失败时返回非零")
        else:
            command.add_argument("run_id", type=int, metavar="RUN_ID")
            if action == "download":
                command.add_argument("--dir", type=Path, help="下载到空目录（默认 build/gha/RUN_ID）")
                command.add_argument("--name", help="仅下载指定名称的产物")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("doctor", help="只读检查本地工具链和 Media3")
    media = commands.add_parser("media3", help="为当前工作树初始化 .media3，保留已有目录")
    media.add_argument("--from", dest="source", type=Path, help="从已有 Media3 Git 仓库离线获取固定提交")
    check = commands.add_parser("review", help="查看 Git 状态，检查空白错误和暂存的本地文件")
    check.add_argument("--staged", action="store_true", help="仅检查暂存区")
    add_gha_commands(commands)
    for command, task in {**TASKS, "gradle": "自选 Gradle 任务"}.items():
        commands.add_parser(command, help=task, add_help=False)
    args, extra = parser.parse_known_args()
    if args.command in TASKS or args.command == "gradle":
        return gradle(args.command, extra)
    if extra:
        parser.error(f"无法识别参数 {' '.join(extra)}")
    if args.command == "doctor":
        return doctor()
    if args.command == "media3":
        return prepare_media(args.source)
    if args.command == "gha":
        if getattr(args, "expect_tree", None) is not None and not args.staged:
            parser.error("--expect-tree 需要 --staged")
        from gha import run
        return run(args, excluded_path)
    return review(args.staged)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except subprocess.CalledProcessError as error:
        sys.exit(error.returncode)
    except OSError as error:
        sys.exit(str(error))
