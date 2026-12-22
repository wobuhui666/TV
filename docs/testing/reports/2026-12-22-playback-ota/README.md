# 播放恢复、媒体库筛选与 OTA 验证

2026-12-22 在 X20 上对照 MPV 和 Exo 的连续播放，并用 GitHub Actions 检查电视端媒体库、播放控制和签名安装包。用户在 [#152](https://github.com/wobuhui666/TV/issues/152#issuecomment-7698422766) 报告的首次退出没有原始日志或可重放的站源，原因仍未确定。

## 改动与范围

- 同一次播放中，Exo 超时和音轨恢复合计只自动尝试一次 MPV。手动切换引擎优先。DRM、SMB 和 content URI 继续使用 Exo。
- 单集循环在片尾或自然结束后重播本集，重置跳过状态并停止预加载下一集。点播播放器停止后重播会重新取链接，忽略来源返回的旧进度。播放中重播直接定位，时移保留回到直播的行为。
- 媒体库在自动换源时保留首次错误，区分超时、请求失败和无匹配剧集。确认清晰度后立即按下，焦点应进入新筛选出的资源卡。
- 纳入 [#160](https://github.com/wobuhui666/TV/pull/160) 的证书查询兼容修复。无法读取证书或证书不一致时均终止更新。详见 [#158 的历史包对照](../2026-12-21-issue158-ota-signature/README.md)。

## 源码与构建

基线为 `884e6fe6ed4379476cfa782164b53b71ec5d1b11`。以下运行均在 `wobuhui666/TV`，使用 JDK 21、Python 3.10、Android SDK 37.0 和 Media3 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`。不同快照按文件差异区分覆盖范围。

| 验证提交 | 对应内容 |
| --- | --- |
| `448c550ed83fade4430cf94fdf9c4cecd01daf96` | 单测、模拟器、签名四包。与集成提交 `158617281` 具有相同 Git tree `6d15fd2a5496a7e059e913ddd51639298d6e5cdb` |
| `de11264cfca4b14324ee8d4fa6193d66fc6f7207` | 双端 Debug 与 lint。与签名快照只差 `LibraryExperienceAndroidTest.java` 和 `tools/tests/test_gha.py` |
| `77f828fa894de878f99c2749d85b7e045c5e36f6` | [X20 配对构建](https://github.com/wobuhui666/TV/actions/runs/51107510901)。比签名快照少了媒体库清晰度焦点修复及两处测试变更。播放器、更新模块、真机测试代码一致 |

| 范围 | GitHub Actions 与结果 |
| --- | --- |
| JVM 单测 | [51129666665](https://github.com/wobuhui666/TV/actions/runs/51129666665) 通过。XML 共 1,903 项，app 1,611、catvod 263、quickjs 29，零失败、错误或跳过。含更新模块 73 项、点播控制器 38 项和媒体库失败分类 17 项 |
| API 34 模拟器 | [51132621994](https://github.com/wobuhui666/TV/actions/runs/51132621994) 通过。核心 35、媒体库 79、目录与源弹窗 11，共 125 项，含清晰度快速切换、Exo 重建和系统签名查询 |
| API 34 播放与选集 | [51133874227](https://github.com/wobuhui666/TV/actions/runs/51133874227) 的 13 个测试类、95 项检查均通过，含选集、播放页切换、按键、时移和弹幕。与上一组重叠 6 项目录筛选 |
| TV 与手机 ARM64 Debug | [TV](https://github.com/wobuhui666/TV/actions/runs/51125548622) 和[手机](https://github.com/wobuhui666/TV/actions/runs/51125549935) 构建通过。下载后核对了独立包名、ABI、原生库、DEX、ZIP 和 v2 签名 |
| TV ARM64 Debug lint | [全量失败](https://github.com/wobuhui666/TV/actions/runs/51125549042)。与[基线](https://github.com/wobuhui666/TV/actions/runs/51092203042)的完整 XML 对照，错误 109 → 108，警告 414 → 413，提示均为 6，无新增错误或警告 |
| TV 签名构建 | [51129900220](https://github.com/wobuhui666/TV/actions/runs/51129900220) 通过。仅上传构建产物，跳过 OTA 清单、草稿和发布步骤 |

## 清晰度筛选

[原始运行](https://github.com/wobuhui666/TV/actions/runs/51107511113)在选择 4K 后按下未到达资源卡，[原提交重跑](https://github.com/wobuhui666/TV/actions/runs/51122107638)通过。为覆盖两次按键之间还没重绘的情况，回归测试在同一次主线程调用中确认 1080P 并立即按下。

1. [旧代码加回归测试](https://github.com/wobuhui666/TV/actions/runs/51123485749)（`c15137ad1b37cb5d09ad4b658c11960a57cd538c`）明确失败，焦点没有进入 1080P 资源卡。
2. 确认清晰度时立即提交筛选结果，方向键读取当前状态。[首次修复验证](https://github.com/wobuhui666/TV/actions/runs/51124599783)中组件已报告目标焦点，但 UiAutomator 找不到重新出现的卡片，该轮仍判失败。
3. API 33 及以上查询前清理 UiAutomation 缓存，同时要求目标节点实际获得焦点、原节点消失、向上返回选中清晰度，并确认没有触发播放。两次切换均不补发按键。[首次运行](https://github.com/wobuhui666/TV/actions/runs/51129674616)在 SDK 解压系统镜像时失败，未执行设备测试。
4. [同一提交重跑](https://github.com/wobuhui666/TV/actions/runs/51132621994)通过。下图为旧代码与新代码在相同按键序列后的界面。右图左下角的 1080P 资源卡出现焦点框。

| 修复前 | 修复后 |
| --- | --- |
| ![焦点回到播放按钮](focus-before.webp) | ![焦点进入 1080P 资源卡](focus-1080p.webp) |

## X20 实机对照

X20 使用 Android 13（API 33）、UMS512、ARM64。安装独立的 `p152native` 调试包与测试包，核验 APK 哈希、两包签名和原生库。调试播放页面调用生产 PlayerManager，每 10 秒采集一次 TextureView 画面。[长播测试工具](../../../../tools/testing/native-playback-longplay.py)生成的样片为 45 分钟 1080p、24 fps H.264／AAC 静音移动画面。

首次 MPV 长播在等待前台窗口和纹理时超时，尚未创建播放器。续测在传完样片后唤醒设备并确认已解锁，随后执行相同的 instrumentation。每轮独立收集结果、采样和诊断归档。1 分钟的短测单独记录。

| 引擎与窗口 | 观察时间 | 进度推进 | 播放、就绪且有焦点 | 相邻画面变化 | PSS 范围（KiB） |
| --- | ---: | ---: | ---: | ---: | ---: |
| MPV 1 分钟 | 60.187 秒 | 60.195 秒 | 6/6 | 5/5 | 221,586–235,153 |
| MPV 35 分钟 | 2106.784 秒 | 2106.792 秒 | 210/210 | 209/209 | 220,629–232,528 |
| Exo 1 分钟 | 60.248 秒 | 60.027 秒 | 6/6 | 5/5 | 207,322–221,094 |
| Exo 35 分钟 | 2107.504 秒 | 2107.298 秒 | 210/210 | 209/209 | 206,344–220,331 |

两轮 35 分钟长播均跨过第 29 分钟，引擎未改变，未记录播放器或回调错误。每轮的相邻采样位置均递增，画面校验值均有变化。采样不能排除两次读数之间的短暂卡顿。

另有 22 项 X20 检查通过。首组 3 项检查系统证书查询、仅支持 Exo 的来源和重建恢复。补充测试包括 2 项播放器检查和 17 项时移检查。Exo 在暂停后重建音频或解码管线时保留 1.5 倍速、暂停和单集循环状态。MPV 重试后保持暂停，切换到新项目时自动播放。时移测试使用本机回环 HTTP 服务和受控时钟，覆盖时移窗口、回到直播、请求取消和失败恢复。

首次补测通过 18/19 项。系统日志显示屏幕因超时关闭，MPV 测试页面启动后立即进入停止状态，未开始播放。在设备空闲且屏幕已唤醒时，同一组 19 项全部通过。测试后已移除独立包与临时样片。

本地文件测试不经过原站源、完整媒体库入口或网络续播，不能证明 #152 现场问题已消失。静音样片也不能验证听感同步、直播连续性或原生循环到结尾的行为。

## 安装包和签名

[四包构建产物](https://github.com/wobuhui666/TV/actions/runs/51129900220/artifacts/17579250647)版本为 `5.8.7+20261222.175924`，版本码 `221125564`，GitHub 标记到期时间为 2026-12-23 17:59 UTC。四包最低 API 24，v2 签名均通过，证书与历史正式包一致。标准版包名为 `com.fongmi.android.tv`，共存版为 `com.wobuhui666.android.tv`。同包名同证书安装会更新原应用。

| 文件 | SHA-256 |
| --- | --- |
| `leanback-arm64_v8a-coexist.apk` | `861955a66ab3b43a55f682311566dfa194e9a5899ec2f18fb6ce58d3b7961b61` |
| `leanback-arm64_v8a.apk` | `cef302b6b09d26089986121489324db378463f140f853370ad81fde38522d342` |
| `leanback-armeabi_v7a-coexist.apk` | `304dd74acf1c0a0537ae47b52c7658b906744e79d5783feba8e7d3d0af16a259` |
| `leanback-armeabi_v7a.apk` | `8ec600c804693453be104d96d97d6cf11e329c6aa8e60186b29299661dc032e8` |

下载两种 ABI 的共存 APK 后，用真实 ZIP 内容与模拟 PackageManager 元数据跑过 API 24、25、27、28、29、30、31、33、34 的 201 项条件检查。独立复跑更新模块 JUnit 73 项通过，与 GHA 单测有重叠。X20 使用系统 PackageManager 读取已装测试包及其 APK 的当前签名集合并比较通过。未在报告者设备上执行 OTA，也没有证据确认其原安装包来自测试构建。

## 本地补充

工具测试 50 项、Python Spider API 12 项通过。播放控制及跳过逻辑的专项 JUnit 87 项、回退与音轨恢复 23 项均通过。另用受控引擎验证 PlayerManager 的 23 项中通过 22 项。绕过点播控制器直接调用 `PlayerManager.stop()` 再调 `replay()` 会停在 IDLE。TV 和手机的重播入口都经过 `VodPlaybackController`。用实际控制器和 PlayerManager 配合受控引擎复测该入口，通过了停止、清空、重新请求本集链接、从设定的片头结束位置（第 10 秒）开始的检查，未沿用来源给出的 42,345 ms 旧进度。

[验证摘要](verification.json)记录各快照的测试统计、APK 和样片哈希、真机采样及第 29 分钟前后的进度与画面校验值。
