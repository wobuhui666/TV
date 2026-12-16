# TV 播放与解码验证续测

本报告续接 [12 月 14 日的 TV 解码、播放恢复与界面实测](../2026-12-14-tv-playback-ui/README.md)。最终验证快照为 `836ce3f274bcfb549020dd1de69a4d0bcbd61f61`，Git tree 为 `7174c0e82d05f70f24a597e2f05fe509c4916540`。快照位于隔离分支 `verify/agent-test-5c5bab803290`，主工作分支没有提交或推送。

本轮确认播放器自动重试保留暂停状态，新片源仍自动播放，播放器重建沿用原片源超时时长。设备恢复、解码选择和 ASS 帧缓存测试每台通过 25 项，界面测试每台通过 4 项，字幕实播每台通过 6 项。三组测试用了不同的测试 APK，分别为恢复测试 `cd5303d0...`、界面与字幕 `ecf4d8df...`、最终直播测量 `03bc651f...`。最终测试 APK 上没有重跑前三组回归。

## 构建与自动化验证

验证包使用独立应用 ID `com.fongmi.android.tv.sourceprobe`，保留了两台设备上的原应用。安装前检查了包名和签名，安装后从设备读取 APK 并逐字节核对 SHA-256。设备回归分几次安装测试 APK。界面与字幕测试使用 `ecf4d8df...`，播放恢复、解码选择和 ASS 缓存测试使用 `cd5303d0...`，最终直播采样使用 `03bc651f...`。

| 产物 | SHA-256 |
| --- | --- |
| sourceprobe.apk | `59f5a99744a99deac8a88d985271dc53bd49d947bf79a82e6d9af0af0f09d60f` |
| sourceprobe-test.apk，最终直播采样 | `03bc651fb3cae34720f768ad1f0f48d73fa91fdbc08fa6872d5661f554025044` |

GitHub Actions 单测运行 [49616839229](https://github.com/wobuhui666/TV/actions/runs/49616839229) 在最终 SHA `836ce3f274bcfb549020dd1de69a4d0bcbd61f61` 上通过。下载报告复核为 195 个测试类、1,528 项测试、零失败、零跳过。相同 SHA 的 TV ARM64 Debug APK 编译在 [49618543292](https://github.com/wobuhui666/TV/actions/runs/49618543292) 通过。下载的 `com.fongmi.android.tv.agent` APK 大小为 119,458,206 字节，SHA-256 为 `85324566f3401bfa0b089d14348c04ad2d3be34b911da23fb72f1efc554967c6`，APK v2 签名校验通过。

最终快照的 Android lint 运行 [49621957472](https://github.com/wobuhui666/TV/actions/runs/49621957472) 失败，报告列出 109 个错误、413 个警告和 6 个提示。错误包括 102 条缺译、3 条受限 API 使用，以及 Leanback 启动器类别、隐含触屏硬件、Leanback 支持声明和新 API 检查各 1 条。三条 Leanback 检查定位到 `app/src/leanbackDebug/AndroidManifest.xml` 源清单。使用 `aapt dump badging` 核验最终 APK，确认存在 `HomeActivity` 的 Leanback 启动入口，触屏与 Leanback 功能均声明为可选，因此不能据该源清单报错认定 APK 缺少 TV 启动支持。

12 月 16 日补跑父提交应用代码的 Lint。隔离分支 `verify/lint-baseline-20261216-79ebf40e4f` 的提交为 `e062412138f6b3fed17e4dca615328cb049026c7`，相对父提交 `02d31223dd66f016ad7182cb8105089692c9a4ce` 只移植了最终快照的两份验证工作流，应用、Gradle 配置和依赖源码均保持父提交内容。[基线运行 49815705637](https://github.com/wobuhui666/TV/actions/runs/49815705637) 得到 109 个错误、412 个警告和 6 个提示。使用仓库的 `compare-lint-reports.py` 按检查类型、信息、文件和出现次数比较完整 XML，[差异结果](lint-comparison.json)显示新增错误为 0，新增警告为 1 条 `CalendarPreferences.kt:46` 的 `UseKtx` 建议。独立复查全部 109 条错误的比较键也相同。差异检查通过，全量 Lint 仍因这些已有错误失败。

本地第四版 AndroidTest APK 在 2026-12-15 16:25 构建成功，最终测试包 SHA-256 为 `03bc651f...`，并安装到两台设备用于直播采样。为跳过会移动坐标基准的直播位置检查所做的条件调整已包含在该 APK。之后添加了说明注释，单独本地重编译时 Gradle daemon 意外退出。设备上的最终测试包哈希已复核。

12 月 16 日使用已有的最小双包构建入口，在相同最终源码 SHA 上完成 [GHA 运行 49815702007](https://github.com/wobuhui666/TV/actions/runs/49815702007)，补齐精确对应该源码的应用与 AndroidTest APK。该入口选择 `configuration_dialog=true`，生成独立包名 `com.fongmi.android.tv.sourceprobe.wexdialog`，尚未安装或执行真机测试。两个包签名一致，v2 签名、元数据 SHA-256、测试目标包名、字幕 Provider authority 和所需测试类均已核对。应用内 FFmpeg JNI 与 QuickJS JNI 哈希匹配构建元数据，包含 libass 原生库。

| 12 月 16 日 GHA 产物 | SHA-256 |
| --- | --- |
| sourceprobe.wexdialog-app-debug.apk，119,459,274 字节 | `db66d5982b06ffa5d1d48886b11926519a4f4c7935b42f06c4fd9e3b1cf7d3aa` |
| sourceprobe.wexdialog-test-debug.apk，1,423,199 字节 | `5d5aa537dcb31c7920720bc17c2fae170d984c17fbaf23c0f1c34be8947ea99a` |

## 设备与样片

| 设备 | Android | 硬件标识 |
| --- | --- | --- |
| X20 | 13 / SDK 33 | `ums512_1h10` |
| DBBOXH3S | 11 / SDK 30 | `rk356x_box` |

设备本地样片覆盖 1080p、4K 和 ASS。10 秒采样中，两台设备的 1080p H.264 与 ASS 1080p 均使用硬件 AVC 解码且没有解码器丢帧。DBBOXH3S 的 4K HEVC 两分钟窗口渲染 2,994 帧，零丢帧。X20 的 4K HEVC 首帧在 20 秒内未出现。X20 的两分钟 1080p H.264 窗口渲染 1,307 帧，跳过 1,645 帧，丢帧为零。解码器渲染与跳过计数不能单独证明屏幕呈现情况。

公网固定 1080p HLS 在两台设备上均长时间缓冲。X20 一次 120 秒窗口首帧约 9.1 秒，缓冲累计约 107.4 秒，解码器渲染 605 帧并丢 7 帧。DBBOXH3S 的两分钟窗口首帧约 8.6 秒，缓冲累计约 115.1 秒，解码器渲染 234 帧且丢帧为零。另一次 X20 复测累计缓冲约 102 秒、渲染 430 帧。不同轮次的播放清单和网络条件会变化。

自适应 HLS 复测用的是较早的 `cd5303d0...` 测试 APK。X20 选择 480×270 轨道，窗口内没有渲染帧并跳过 773 帧，因此测试未通过渲染帧门槛。DBBOXH3S 同样选择 480×270，渲染 689 帧，最长帧提交间隔约 53.7 秒，并累计缓冲约 105.3 秒。该次测试因滑动窗口移动播放位置而触发旧的位置推进断言。最终源码已经对直播略过该断言，同时仍要求真实渲染帧，但断线前没有用最终 APK 重跑自适应流。

使用最终测试 APK 做的 DBBOXH3S 30 秒固定直播冒烟测试渲染 1,210 帧、丢帧为零，首帧约 6.0 秒，窗口内缓冲约 5.8 秒。X20 最终 APK 的固定直播 120 秒复测渲染 605 帧并丢 7 帧。SurfaceFlinger 采集没有得到有效呈现时间戳，因此本报告用播放器解码器计数和缓冲指标记录结果，不声称获得显示帧率。

## 结果与覆盖边界

本轮播放恢复、解码选择、ASS 缓存、界面和字幕实播回归均通过。设备样片验证确认 DBBOXH3S 可持续渲染本地 4K HEVC，X20 的高分辨率 HEVC 路径未能在 20 秒内出首帧。公网固定和自适应直播在两台设备上均存在严重缓冲或帧提交停顿。

本机 ADB 隧道后来中断，目标从本机 ADB 列表消失。最后复查时 `adb devices` 为空，`127.0.0.1:15559`、`:15560` 和自动重连使用的 `:15555` 均返回 `Connection refused`。自动重连进程仍在运行，但 SSH 转发尚未建立，因此没有继续自适应 HLS 等真机测试，也没有修改远端授权。屏幕呈现时间戳、真实用户直播频道的切台、长时间稳定性和现场音画同步仍未覆盖。

12 月 16 日恢复连接排查中，原公网 SSH 跳板仍超时。MGV2000 的 Tailscale 节点可达，但拒绝现有 SSH 密钥。另一台 Armbian 可直接 SSH 登录，其 `adb devices` 同样为空，现有路径未能访问测试设备。待连接恢复后，需要用最终源码的配对 APK 重跑恢复、UI、字幕、本地样片、自适应直播及两台设备的固定直播持续测试。
