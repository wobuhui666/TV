# 播放回退、媒体库反馈与单集循环验证

验证源码为 `972d7ffac04b04508570c64959f0aba3020d1155`，Git tree 为 `44464e7b07441e972dae98dd0cfbe82241fc3db2`，位于 `zhhshss/TV` 的 `verify/agent-test-7b9961822421`。本地整合提交 `2577a68a2cbdc803cf813bdbf47473472a8bf00f` 的文件树与快照完全一致。主工作树保持干净。

以下原有验证对应上述快照。后文的 #152 续测另行记录测试源码与构建运行；续测只增加验证入口，应用修复保持相同。

## 修复范围

- Exo 超时和音轨恢复共享一次自动 MPV 尝试；初始化失败后保留已消耗状态。手动选择引擎优先，播放器重建保留位置、暂停、倍速与循环模式。
- 媒体库保留首次播放原因，区分请求超时、请求失败、无匹配剧集与候选耗尽。自动重试保留失败链，显式播放和取消清理状态；可用原始列表仍能打开。
- 单集循环在片尾和自然结束时重播本集。重播重置片尾与社区跳过的消费状态，保留已获取区间，停止下一集预加载；空播放器重播忽略来源返回的旧进度。原生循环缓冲结束后补跳片头，手动跳集和时移行为保留。
- AGENTS.md 按用户要求取消 subagent 人为数量上限。

## 构建与检查

所有运行都核对了同一提交与分支。

| 检查 | 运行 | 结果 |
| --- | --- | --- |
| ARM64 Debug 单测 | [50643319729](https://github.com/zhhshss/TV/actions/runs/50643319729) | 成功；应用 1,598、catvod 263、quickjs 29，共 1,890 项，零失败、零跳过 |
| TV ARM64 Debug | [50643523221](https://github.com/zhhshss/TV/actions/runs/50643523221) | 成功；下载 APK 的包名、ABI 与签名通过 |
| 手机 ARM64 Debug | [50643523349](https://github.com/zhhshss/TV/actions/runs/50643523349) | 成功；下载 APK 的包名、ABI 与签名通过 |
| TV lint | [50643523322](https://github.com/zhhshss/TV/actions/runs/50643523322) | 全量失败；完整 XML 与基线对照没有新增错误或警告 |
| API 34 Android 场景 | [50643522174](https://github.com/zhhshss/TV/actions/runs/50643522174) | 成功；核心 112 项、目录／源弹窗补充 11 项，共 123 项，零失败、零跳过；含媒体库回调 8 项与真实 Exo 重建循环状态 1 项 |

[Android 摘要](android-summary.json)核对同一 SHA，两个分组分别为 33 项 core 和 79 项 library，补充 11 项目录／源弹窗测试也通过。单测还通过 OEM Gson 与 Python Spider API 检查。下载 XML 确认 `LibrarySelectionFailureTest` 实际执行 17 项，`SoftwareEngineFallbackTest` 9 项，`VodPlaybackControllerTest` 35 项，`CommunitySkipRuntimeTest` 4 项。

执行的 Gradle 任务包括：

```text
:catvod:testDebugUnitTest :quickjs:testDebugUnitTest :app:testLeanbackArm64_v8aDebugUnitTest
:app:assembleLeanbackArm64_v8aDebug
:app:assembleMobileArm64_v8aDebug
:app:lintLeanbackArm64_v8aDebug
```

均通过现有 GHA SDK／隔离调试配置运行，JDK 21、Python 3.10、Android SDK 37.0、Media3 固定提交 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`。两份 APK 使用 `com.fongmi.android.tv.agent`，不含正式签名配置；产物哈希和大小在 [results.json](results.json)。

Lint 基线为 `a9de1c049a6dd54644f94a212df753625c1029d0`，应用源码与上游 `884e6fe6ed4379476cfa782164b53b71ec5d1b11` 相同，仅更新 AGENTS.md。[基线运行 50637907633](https://github.com/zhhshss/TV/actions/runs/50637907633) 有 109 个错误、414 个警告、6 个提示；当前为 109 个错误、413 个警告、6 个提示。[完整对照](lint-comparison.json)按类型、内容、文件与次数比较，新增错误和警告均为 0。沿用仓库既有 lint 配置。

## 本地复核与边界

主 agent 亲自复跑 124 项聚焦 JUnit、三语 aapt2 资源编译及 18 项真实 PlayerManager 源码控制流测试。后者使用受控引擎工厂与调度器，覆盖手动切换、初始化失败、音轨／超时预算、暂停、位置、倍速、循环、平台转交及时移重建；原始 Manager 的 15 项检查有 12 项失败，加入循环保护前的三个新场景也均失败。

本机只有约 1.9 GiB 内存，完整 Gradle 验证使用 GHA。ADB 没有连接到 ARM 设备，未验证真实 MPV 初始化／原生循环、硬件音画输出与长期直播。#152 首次约 29 分钟中断的根因仍需要设备日志；本轮修复播放失败之后的换源与反馈。API 34 x86_64 模拟器验证 UI 与 Exo 控制流，不能替代 ARM 原生播放。

## #152 与 MPV 长播续测

以下记录截至 12 月 20 日。随后在 X20 上进行的设备验证见 [12 月 22 日长播对照](../2026-12-22-playback-ota/README.md)。

[#152 的现场描述](https://github.com/wobuhui666/TV/issues/152#issuecomment-7698422766)是观看约 29 分钟后退出，重新点海报提示找不到对应剧集。Issue 没有首次退出日志、设备型号、站源或影片信息；用户也无法提供这些信息。现有证据不能判断当时是播放页面退出、Java／原生进程崩溃，还是片源请求失败。

本次增加 `NativePlaybackLongRunAndroidTest` 和 `tools/testing/native-playback-longplay.py`。测试默认连续观察 35 分钟，先用 1 分钟冒烟检查；支持 MPV 与 Exo 对照。只允许 ARM 设备上的独立 `p152native` 测试包，MPV 工厂回退至 Exo、引擎变化、首次播放器错误、失去前台焦点，或连续 30 秒进度／画面停滞都判失败。每 10 秒采集进度、播放状态、内存与真实 TextureView 画面校验值，结束后导出诊断日志；短时冒烟不计作长播完成。

样片为本地生成的 45 分钟连续 H.264／AAC MP4，1080p、24 fps、静音，包含移动方块。文件 SHA-256 为 `b2bc741e642d20ee4d2fd2f6095748d67852d88a1d8a79cef6f92e92aa9fabae`，大小 17,481,054 字节，时长 2700.011882 秒。主机解码 18 个时点，确认开头、第 29 分钟及第 35 分钟窗口都有变化画面；这项结果只验证样片。

验证源码为 `3e57ddbf61be1403ace82caa166e48ea05ed5e24`，tree 为 `4f65c87b15e950912751496e8e78d182530b4dae`，分支为 `zhhshss/TV` 的 `verify/agent-native152-4f65c87b15e9`。[ARM64 配对构建 50656010809](https://github.com/zhhshss/TV/actions/runs/50656010809)成功，TV ARM64 应用与 AndroidTest APK 均完成编译和工作流产物校验；没有执行设备测试。包名带运行 ID 和尝试次数，避免覆盖其他测试安装。工作流的 YAML、shell、内嵌 Python 与 actionlint 检查通过；CLI 预演和正式包、缺失配套 APK、无效时长、断开设备四项拒绝检查通过。

主 agent 下载后亲自核对了两份 APK 的 SHA-256、相同签名证书、ARM64 原生 MPV 库哈希、测试目标包和 DEX 中的长播测试类，全部通过。实际包名为 `com.fongmi.android.tv.p152native_50656010809_1`；应用 119,470,246 字节，测试包 1,435,115 字节。使用这对 APK 的 CLI 预演也通过；文件与原生库哈希见 `results.json`。

设备连接仍是阻碍：本机 ADB 列表为空，已知 X20 网络 ADB 目标拒绝连接；另一台可登录的 Armbian 也没有 ADB 设备。没有安装测试 APK，没有执行 MPV／Exo 真机冒烟或 35 分钟长播。原始片源网络路径、首次中断根因、听感音画同步、原生循环与长期直播均不在当前已验证范围内。

长播入口使用调试播放宿主与生产 PlayerManager／MPV，覆盖引擎和真实画面输出。媒体库入口、完整 VideoActivity 与原始站源请求流程需要另行复现。

设备连接后，下载上述运行的 `mpv119-arm64-debug-50656010809` 产物到 `build/native-longplay-apks/`，将 `DEVICE_SERIAL` 替换为 `adb devices -l` 中的设备编号，执行：

```bash
python3 tools/testing/native-playback-longplay.py fixture build/native-longplay-fixture/native-longplay.mp4
python3 tools/testing/native-playback-longplay.py run \
    --serial DEVICE_SERIAL \
    --app build/native-longplay-apks/mpv119-app-arm64-debug.apk \
    --test-apk build/native-longplay-apks/mpv119-test-arm64-debug.apk \
    --fixture build/native-longplay-fixture/native-longplay.mp4 \
    --engine mpv --minutes 1 --output build/native-longplay-smoke
```

冒烟通过后，以 `--minutes 35 --output build/native-longplay-mpv-35m` 重跑，Exo 对照改为 `--engine exo` 并使用独立输出目录。已有样片时跳过生成命令。原始日志、画面与 APK 保存在忽略的 `build/` 目录；报告只提交脱敏摘要。[results.json](results.json) 的 `nativeLongplayFollowup` 区分构建、主机检查与尚未执行的真机播放。
