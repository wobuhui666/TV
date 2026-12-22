# 本地构建与验证

以 Ubuntu 24.04 和 Bash 为例，在 TV 仓库根目录运行下列命令。首次构建需要联网下载 Gradle、Maven 依赖和 Python 包。

## 日常开发

[本地工具](tools/dev.py) 只依赖 Python 3 标准库和 Git。已有环境可以从这里开始。首次安装工具链见[手动配置](#手动配置)。

```bash
./tools/dev.py doctor
./tools/dev.py media3                   # 缺少 .media3 时初始化一次
./tools/dev.py test --tests '*VodPlayIdTest'
./tools/dev.py tv
```

| 任务 | 命令 |
| --- | --- |
| 检查 JDK、Python、SDK 组件、Media3 提交及 composite settings | `./tools/dev.py doctor` |
| TV ARM64 Debug 单测 | `./tools/dev.py test` |
| TV ARM64 Debug Lint | `./tools/dev.py lint` |
| TV 或手机 ARM64 Debug APK | `./tools/dev.py tv` 或 `./tools/dev.py mobile` |
| 共享模块单测 | `./tools/dev.py gradle :catvod:testDebugUnitTest :quickjs:testDebugUnitTest :wasm:testDebugUnitTest` |
| 本地脚本测试，无需 Android SDK | `python3 -m unittest discover -s tools/tests` |

构建命令从仓库根目录运行 Gradle Wrapper，默认用两个 worker，原样传递 `--offline`、`--tests`、`--max-workers=1` 等参数。默认加载仓库内的 [SDK 兼容脚本](gradle/sdk-compat.init.gradle) 和当前工作树的 `.media3/`。已有 `TV_SDK_INIT` 和 `MEDIA3_SOURCE_DIR` 可覆盖默认值。SDK 优先读取 `local.properties` 的 `sdk.dir` 和 SDK 环境变量。都未设置时依次尝试 `~/Android/Sdk`、`~/android-sdk`、`~/Library/Android/sdk` 中带 37.0 平台的目录。工具只给子进程配置环境。

`doctor` 在缺少组件时返回非零，不下载依赖、不运行 Gradle。正式构建仍由 Gradle 检查依赖、补丁、原生库和签名。

## 分支协作与提交前检查

- **主工作树保持干净**：主工作树（`ui/apple-tv-redesign`）只用于同步远端（`git pull --ff-only`），不在主工作树中混堆多个并行任务的未提交改动。
- **一键创建隔离工作树**：开始新任务或并行开发时，运行 `./tools/dev.py wt new <branch>`。它会自动 `git fetch origin`、基于最新 `origin/ui/apple-tv-redesign` 新建同级工作树与分支、复制 `local.properties`，并从当前 `.media3` 离线初始化独立的 `.media3`（自动清除旧的 `MEDIA3_SOURCE_DIR` / `TV_SDK_INIT` 影响）。可用 `./tools/dev.py wt list` 查看所有工作树状态，用 `./tools/dev.py wt prune` 清理失效元数据并列出已合入可手动移除的干净工作树。
- **避免报告总表冲突**：并行分支只在 `docs/testing/reports/YYYY-MM-DD-topic/` 新增独立报告目录，合并前再统一更新 `docs/README.md` 和 `docs/testing/README.md`，避免多个分支改同一行导致冲突或误覆盖。
- 开始前用 `./tools/dev.py review` 查看分支、相对上游的进度和未提交文件。需要刷新远端进度时运行 `git fetch origin`。若当前分支落后上游（`behind > 0`），`review` 会直接报错拦截（确需跳过可加 `--allow-behind`）。
- 手动建工作树时，新工作树不继承旧工作树的 `.media3` 或 `local.properties`；可在原工作树运行 `env -u MEDIA3_SOURCE_DIR ../TV-calendar/tools/dev.py media3 --from "$PWD/.media3"`，进入新目录后取消旧的 `MEDIA3_SOURCE_DIR` 和 `TV_SDK_INIT`。
- 先跑与改动最接近的测试。共享逻辑涉及两个界面时，补跑 TV 和手机构建。UI 改动附截图或录屏。按路径或用 `git add -p` 暂存本次改动，再用 `./tools/dev.py review --staged` 和 `git diff --cached` 核对内容。
- `review` 用 Git 检查上游滞后、合并冲突及已跟踪文件的空白错误，并按文件名检查暂存的 `local.properties`、签名库和 APK。发现问题返回非零。`--staged` 只检查暂存区。两种模式都不会修改文件、暂存、提交或联网。未跟踪文件只在状态里列出，代码和日志内的凭据仍需人工检查。
- [PR 模板](.github/pull_request_template.md) 也可用于本地交接。写清用户可见变化、关联问题、实际执行的命令和结果、未覆盖场景。分享日志和截图前移除私有地址、设备信息和凭据。

## GitHub Actions 远程验证

本机缺少 SDK、内存或编译时间时，使用 `./tools/dev.py gha`。本地只需要 Python 3.10+、Git 和已登录 github.com 的 [GitHub CLI](https://cli.github.com/)。通过 `gh auth status` 核对账号。目标仓库依次取 `--repo OWNER/REPO`、`TV_GHA_REPO`、`origin`。运行额度归目标仓库所有者，触发需要 Actions 写权限，发送快照还需要 Git 推送权限。

工具优先使用目标仓库已登记且启用的 [build-validation.yml](.github/workflows/build-validation.yml)。fork 只登记了 [tv-ui-verify.yml](.github/workflows/tv-ui-verify.yml) 时，使用其单项入口调用同一套验证任务。待测版本需要包含所用工作流的 `validation_task` 和 `expected_sha` 输入。首次使用快照时，将更新后的对应工作流一并暂存。当前 `zhhshss/TV` 需要这两份文件，完整 UI 模式继续使用默认的 `ui` 选项。

```bash
./tools/dev.py gha test --wait --json           # 当前分支须干净，HEAD 和 origin 同名分支一致
./tools/dev.py gha tv --ref ui/apple-tv-redesign # 只构建远端指定分支，立即返回运行 ID
./tools/dev.py gha status "$RUN_ID" --json      # 查看进度或失败步骤
./tools/dev.py gha watch "$RUN_ID" --json       # 等待同一次运行完成
./tools/dev.py gha download "$RUN_ID"           # 默认下载到 build/gha/<RUN_ID>/
```

`test`、`lint`、`tv`、`mobile` 分别执行上表同名单项任务。单项模式使用独立包名 `com.fongmi.android.tv.agent` 和调试签名，跳过 TMDB、ASSRT 凭据及设备测试。报告或 APK 保留 7 天。下载支持 `--name` 指定产物，`--dir` 指定新的空目录。需要 TV 和 instrumentation 双包时见[完整验证模式](docs/testing/source-validation.md#没有本地构建资源时)。

远程 `test` 还执行 `catvod`、`quickjs` 单测、Python Spider API 回归及 OEM Gson 检查。Gson 检查让父加载器优先加载 2.2.4／2.8.5，验证应用仍能解析 JSON，并检查已编译生产代码是否调用旧版缺失的方法。本地可在 Gradle 单测后运行 `python3 tools/testing/verify-gson-compat.py --check-api`；加 `--baseline <提交>` 可对照原始 Rex 解析器。历史 Gson JAR 从 Maven Central 下载并核对固定 SHA-256，保存在忽略的 `build/gson-compat/`。

使用 `zhhshss` 名下的仓库时，在当前终端设置目标。后续查询和下载也需要使用同一目标仓库。

```bash
export TV_GHA_REPO=zhhshss/TV
./tools/dev.py gha test --staged --dry-run --json
./tools/dev.py gha status "$RUN_ID" --json
./tools/dev.py gha download "$RUN_ID"
```

`--repo` 可以覆盖环境变量，例如 `./tools/dev.py gha test --repo zhhshss/TV --ref "$SNAPSHOT_BRANCH" --wait --json`。目标可以是 fork 或专用验证仓库。快照的共同基线仍从 `origin` 确定，发送目标不会改变本地 Git remote 配置。

### 验证暂存区

先按路径暂存，再检查发送范围。以下预览会读取 GitHub 分支和工作流状态，不会推送或触发任务。

```bash
./tools/dev.py review --staged
./tools/dev.py gha test --staged --dry-run --json
git diff <base_sha> <tree>     # 将两个占位符换成预览中的哈希
```

快照对应暂存区的完整文件树。预览的 `changes` 列出相对远端共同祖先的全部差异，**包含本地未推送提交留下的文件变化**，排除未暂存和未跟踪内容。优先使用当前分支的 origin 上游，缺少时使用 origin 默认分支。找不到共同祖先时先 `git fetch origin` 并检查分支历史。工具会拦截新增或修改的 `local.properties`、签名库和 APK。发送前仍需检查其他文件中的隐私、凭据和无关改动。

检查差异并排除敏感文件和无关改动后，将预览的 `tree` 填入以下命令。常规验证快照可直接推送到独立验证分支，无需另行确认。若暂存内容已变，`--expect-tree` 会阻止发送。

```bash
./tools/dev.py gha test --staged --expect-tree "$TREE" --wait --json
```

工具以共同祖先为父提交创建一次快照，推送到目标仓库的新 `verify/agent-<任务>-<随机值>` 分支，保持本地分支、暂存区和工作区原样。快照分支保留在远端，核对仓库、分支和 SHA 后可清理，例如 `git push https://github.com/zhhshss/TV.git --delete "$SNAPSHOT_BRANCH"`。推送成功后若触发失败，可用返回的 `retry_command` 复用该分支。

### Agent 读取结果

`--json` 将结构化结果写入标准输出，进度写入标准错误。以 GitHub 返回的 `run_id` 跟踪本次运行，并核对 `sha`、`ref` 和 `url`。省略 `--wait` 时可能只取得排队状态，只有 `status=completed` 且 `conclusion=success` 才表示验证通过。失败或取消时返回非零，`failed_jobs` 提供任务链接和可用的失败步骤。交接时记录实际验证的提交和运行链接，明确未覆盖的本地修改。

推送、触发或查询失败时，返回非零并输出 `status=error`、`error.phase` 和错误信息。触发失败的结果保留目标仓库、分支、SHA 和 `retry_command`，HTTP 错误还包含 `error.http_status`。`snapshot_pushed=true` 只表示代码已上传。先检查 Actions 中是否已有这次运行，确认没有后再重试，避免重复消耗额度。

若 GitHub 返回 HTTP 422 并提示 `Actions has been disabled for this repository`，检查目标仓库的 Actions 状态和账号限制。权限查询显示 `enabled=true` 也不能证明实际可运行。验证范围和现有阻碍见[远程验证记录](docs/testing/reports/2026-12-15-agent-gha/README.md)。

## 必要组件

| 组件 | 当前要求 |
| --- | --- |
| JDK | 完整 JDK 21，包含 `java`、`javac` 和 `keytool` |
| Python | `python3.10` 可从 `PATH` 调用，供 Chaquopy 17 使用 |
| Android SDK | `platform-tools`、`platforms;android-37.0`、`build-tools;37.0.0` |
| 原生工具链 | QuickJS 的 JNI 模块使用 `ndk;29.0.14206865` 和 `cmake;3.22.1` |
| Android Gradle Plugin | 仓库固定为 9.0.1 |
| Gradle | 使用 `./gradlew`，仓库固定为 9.1.0，无需另装系统 Gradle |
| Media3 | 公开仓库 `wobuhui666/media` 的固定提交 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`、本仓库配套的 composite settings 与固定补丁 |
| APK 目标 | Android 7.0 / API 24 起；`arm64-v8a` 或 `armeabi-v7a` |

建议准备 4 核、16 GB 内存和至少 64 GB 磁盘；同时运行模拟器会增加资源占用。MPV、FFmpeg、libass 等原生库已经随仓库提供。修改 MPV 桥时按 [MPV 原生桥说明](third_party/mpv/README.md) 使用固定 NDK r29 重编。

## 使用公开 Codespace 模板

[tv-codespace-template](https://github.com/zhhshss/tv-codespace-template) 提供 JDK、Python、SDK、Media3 和模拟器的安装脚本。通过该仓库创建 Codespace，等初始化完成后，在模板目录执行：

```bash
source scripts/env.sh
scripts/build-tv.sh :app:assembleLeanbackArm64_v8aDebug --max-workers=2
```

模板默认构建 `$TV_UI_DIR` 对应的 `ui/apple-tv-redesign` 工作树；路径可以通过模板 `.env` 调整。已有 Ubuntu 主机的安装入口及参数见模板 README。模板保留已有工作树，因此更新模板后仍需自行确认 TV 和 Media3 的检出版本。

`scripts/build-tv.sh` 已加载 SDK 37.0 兼容 init 脚本。以下手动配置步骤提供同样的做法。

## 手动配置

### 1. 检出 TV，准备 JDK 与 Python

已有仓库可直接进入根目录；新检出示例：

```bash
git clone --branch ui/apple-tv-redesign https://github.com/wobuhui666/TV.git TV
cd TV
export TV_PROJECT_DIR="$PWD"
chmod +x ./gradlew ./tools/dev.py
```

Ubuntu 安装工具链：

```bash
sudo apt-get update
sudo apt-get install -y openjdk-21-jdk curl unzip git
TV_JAVAC="$(update-alternatives --list javac | awk '/java-21-/ {print; exit}')"
test -n "$TV_JAVAC"
export JAVA_HOME="${TV_JAVAC%/bin/javac}"
export PATH="$JAVA_HOME/bin:$HOME/.local/bin:$PATH"
java -version
javac -version
```

其他发行版可使用自己的 JDK 21 安装路径设置 `JAVA_HOME`。`java` 与 `javac` 都应显示 21；仅安装 JRE 不够。

如果尚无 Python 3.10，可用 [uv](https://docs.astral.sh/uv/) 安装：

```bash
curl -LsSf https://astral.sh/uv/install.sh | sh
export PATH="$HOME/.local/bin:$PATH"
uv python install 3.10
python3.10 --version
```

### 2. 安装 Android SDK

下面使用用户目录，也可将 `ANDROID_HOME` 换成已有 SDK 的绝对路径。两个 SDK 环境变量应指向同一位置。

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"

if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
    TV_SDK_DOWNLOAD="$(mktemp -d)"
    curl -fL --retry 3 \
      https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip \
      -o "$TV_SDK_DOWNLOAD/cmdline-tools.zip"
    unzip -q "$TV_SDK_DOWNLOAD/cmdline-tools.zip" -d "$TV_SDK_DOWNLOAD"
    mkdir -p "$ANDROID_HOME/cmdline-tools"
    mv "$TV_SDK_DOWNLOAD/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
fi

sdkmanager --sdk_root="$ANDROID_HOME" --licenses
sdkmanager --sdk_root="$ANDROID_HOME" \
  "platform-tools" "platforms;android-37.0" "build-tools;37.0.0" \
  "ndk;29.0.14206865" "cmake;3.22.1"
sdkmanager --sdk_root="$ANDROID_HOME" --list_installed
```

按提示阅读并接受 SDK 许可。若根目录已有 `local.properties`，其 `sdk.dir` 也应与所选 SDK 一致。

### 3. 配置 SDK 37.0 的 minor API

仓库使用 `compileSdk=37`。配套 init 脚本为应用、库及 Media3 的 Android 模块补上 `compileSdkMinor=0`，选中 `platforms;android-37.0`。使用 `tools/dev.py` 时会自动加载。直接调用 Gradle 时先设置脚本路径。

```bash
export TV_SDK_INIT="$TV_PROJECT_DIR/gradle/sdk-compat.init.gradle"
```

若报 `Failed to find target with hash string 'android-37'`，先检查 SDK 安装和 `-I` 参数。无需给 SDK 创建 `android-37` 软链接、移动平台目录或修改 `package.xml`。

### 4. 准备配套 Media3 源码

当前播放器依赖该 fork 的接口与修复，构建时必须启用源码替换。仅下载 Maven 中的同版本 Media3 不能替代此步骤。

```bash
cd "$TV_PROJECT_DIR"
./tools/dev.py media3
./tools/dev.py doctor
export MEDIA3_SOURCE_DIR="$TV_PROJECT_DIR/.media3"  # 直接使用 ./gradlew 时设置
git rev-parse HEAD
git -C "$MEDIA3_SOURCE_DIR" rev-parse HEAD
./gradlew -I "$TV_SDK_INIT" --version
```

`media3` 从公开仓库获取补丁脚本指定的提交并复制 composite settings。已有目录时只核对配置，遇到不匹配会退出并保留现有文件。可用 `git -C .media3 status --short` 和 `git -C .media3 rev-parse HEAD` 核对修改与版本。该 settings 从 Media3 的父目录查找 `.github/media3-stubs`，推荐每个 TV 工作树使用自己的 `.media3/`。

根目录 `settings.gradle` 在加载 `MEDIA3_SOURCE_DIR` composite 前，统一调用 [固定补丁脚本](third_party/media3/apply_patches.py)。脚本需 `python3` 和 Git 位于 PATH；先校验固定 HEAD、每份补丁的 SHA-256 和目标文件的完整 blob ID，再应用暂停弹幕开关与弹幕时间索引修复。首次应用与重复构建均可通过；不匹配的 HEAD、部分应用、目标文件额外改动或不兼容补丁会明确失败，不自动 checkout/reset。其他文件（包括 composite settings）的本地改动会保留。补丁基准、SHA 及更新约束见 [Media3 补丁说明](third_party/media3/README.md)。

下文给出等价的原生 Gradle 命令。新终端直接使用这些命令时记得重新设置环境变量。记录 TV 提交、固定 Media3 提交及补丁 SHA，才能复现相同源码。

## 构建 APK

Debug 使用 Android 默认调试签名，不需要配置 release keystore：

```bash
./gradlew -I "$TV_SDK_INIT" \
  :app:assembleLeanbackArm64_v8aDebug \
  --no-daemon --build-cache --max-workers=2
```

其他变体可替换任务名：

```bash
./gradlew -I "$TV_SDK_INIT" :app:assembleLeanbackArmeabi_v7aDebug --max-workers=2
./gradlew -I "$TV_SDK_INIT" :app:assembleMobileArm64_v8aDebug --max-workers=2
```

默认 APK 路径如下，均相对于仓库根目录。Release 构建完成后还会将 release APK 复制到 `Release/apk/`；debug APK 保留在下表的输出目录：

| 变体 | APK |
| --- | --- |
| TV ARM64 debug | `app/build/outputs/apk/leanbackArm64_v8a/debug/app-leanback-arm64_v8a-debug.apk` |
| TV ARMv7 debug | `app/build/outputs/apk/leanbackArmeabi_v7a/debug/app-leanback-armeabi_v7a-debug.apk` |
| Mobile ARM64 debug | `app/build/outputs/apk/mobileArm64_v8a/debug/app-mobile-arm64_v8a-debug.apk` |
| TV ARM64 release | `app/build/outputs/apk/leanbackArm64_v8a/release/leanback-arm64_v8a.apk` |
| TV ARMv7 release | `app/build/outputs/apk/leanbackArmeabi_v7a/release/leanback-armeabi_v7a.apk` |

### Release 签名

`app/build.gradle` 从根目录 `local.properties` 读取签名配置。使用已有发布密钥，或为本地验证单独创建测试密钥；下面的命令交互式询问密码，不把密码放进命令历史：

```bash
mkdir -p "$HOME/.local/share/tv-build"
keytool -genkeypair -v -storetype JKS \
  -keystore "$HOME/.local/share/tv-build/local-release.jks" \
  -alias local -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Local Build, O=TV, C=US"
```

在 `local.properties` 中填写以下字段，保留文件已有配置。示例值需替换为自己的绝对路径和密码，properties 文件不会展开 `$HOME`：

```properties
storeFile=/absolute/path/to/local-release.jks
keyAlias=local
storePassword=填写密钥库密码
keyPassword=填写密钥密码
```

`storeFile` 也支持相对路径，但基准是 `app/`，例如 `../release.jks` 指向仓库根目录。未填写 `keyPassword` 时会使用 `storePassword`。`local.properties` 和 `*.jks` 已被忽略，不应提交；持续更新同一个安装包需要保留相同签名密钥。

TMDB 配置是可选项：`tmdbApiKey` / `tmdbLogoSize`，或环境变量 `TMDB_API_KEY` / `TMDB_LOGO_SIZE`；logo 尺寸默认 `w500`。它们不属于签名配置。

Trakt 日历与账号授权需要开发者应用 Client ID，可通过 `local.properties` 的 `traktClientId` 或环境变量 `TRAKT_CLIENT_ID` 预置；两条发布工作流均读取同名 GitHub Actions Variable／Secret。未预置时可从电视账号入口用手机扫码填写，再打开官网授权；开发应用 Redirect URI 设为 `urn:ietf:wg:oauth:2.0:oob`，无需 Client Secret。Bangumi 使用个人访问令牌，可在同一局域网的手机扫码粘贴或在电视输入；不需要 OAuth 应用凭据，也不将账号令牌写入构建配置。注册步骤、接口和操作范围见[追更日历](docs/native-discovery.md#追更日历)。

```bash
./gradlew -I "$TV_SDK_INIT" \
  :app:assembleLeanbackArm64_v8aRelease \
  :app:assembleLeanbackArmeabi_v7aRelease \
  --no-daemon --build-cache --max-workers=2
```

## 测试与安装

### 单元测试和静态检查

沿用相同的 Media3 与 SDK 环境，无需连接设备：

```bash
./gradlew -I "$TV_SDK_INIT" \
  :app:testLeanbackArm64_v8aDebugUnitTest \
  :app:lintLeanbackArm64_v8aDebug --max-workers=2
```

报告分别位于 `app/build/reports/tests/testLeanbackArm64_v8aDebugUnitTest/` 和 `app/build/reports/lint-results-leanbackArm64_v8aDebug.html`。

### ARM 播放器回归

选择专用 ARM64 Android 测试设备，打开调试并授权 adb。以下命令使用默认应用 ID `com.fongmi.android.tv`；测试会修改部分播放器偏好，已有安装应先备份数据。设备已有不同签名的同包名应用时，需要自行处理签名冲突。

```bash
export DEVICE_SERIAL="替换为 adb devices 中的设备序列号"
adb devices
adb -s "$DEVICE_SERIAL" shell getprop ro.product.cpu.abilist
./gradlew -I "$TV_SDK_INIT" \
  :app:assembleLeanbackArm64_v8aDebug \
  :app:assembleLeanbackArm64_v8aDebugAndroidTest --max-workers=2
adb -s "$DEVICE_SERIAL" install -r \
  app/build/outputs/apk/leanbackArm64_v8a/debug/app-leanback-arm64_v8a-debug.apk
adb -s "$DEVICE_SERIAL" install -r \
  app/build/outputs/apk/androidTest/leanbackArm64_v8a/debug/app-leanback-arm64_v8a-debug-androidTest.apk
```

完整播放器测试还需要素材。下面在仓库外生成合成视频，并下载脚本中固定 SHA-256 的公开字幕回归样本，再交给设备内的 loopback HTTP 服务；服务保留 Range 和每个视频独立请求头的检查。

```bash
sudo apt-get install -y ffmpeg fonts-dejavu-core
export TV_FIXTURES="$(mktemp -d)"
CORE_REAL_SAMPLES=1 bash tools/player-core-fixtures.sh "$TV_FIXTURES"
tar -czf "$TV_FIXTURES.tar.gz" -C "$TV_FIXTURES" .
adb -s "$DEVICE_SERIAL" push "$TV_FIXTURES.tar.gz" /data/local/tmp/core-fixtures.tar.gz
adb -s "$DEVICE_SERIAL" shell 'run-as com.fongmi.android.tv mkdir -p files/core-fixtures'
adb -s "$DEVICE_SERIAL" shell 'cat /data/local/tmp/core-fixtures.tar.gz | run-as com.fongmi.android.tv tar -xz -C files/core-fixtures'
adb -s "$DEVICE_SERIAL" shell am instrument -w -r \
  -e core_fixture_root core-fixtures \
  -e class com.fongmi.android.tv.test.PlayerCoreTest,com.fongmi.android.tv.player.exo.NextMediaPreloadTest,com.fongmi.android.tv.test.ArmNativeSmokeTest \
  com.fongmi.android.tv.test/androidx.test.runner.AndroidJUnitRunner
```

`PlayerCoreTest` 覆盖 Exo 字幕与音效，`NextMediaPreloadTest` 覆盖预加载，`ArmNativeSmokeTest` 覆盖实际 MPV、扩展 JNI 与 Python 原生模块。服务仅在传入测试参数时开启，并在各测试类结束后关闭。详细场景和验证边界见 [播放器核心说明](docs/player-core-sync.md)。

### x86 模拟器的边界

当前 Gradle 只提供 ARM64 与 ARMv7 两种 ABI。模板的 x86_64 / API 24 模拟器不能直接安装原始 ARM64 APK；其 `prepare-ui-apk.sh` 会另制 UI 测试包，调整原生库并跳过 Python 初始化。该产物仅用于界面联调，不用于发布，也不能替代 ARM 包的 MPV、Python 或硬件解码验证。模拟器的安装与启动命令见 [模板 README](https://github.com/zhhshss/tv-codespace-template#模拟器-ui-验证)。
