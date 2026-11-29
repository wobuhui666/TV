# 未合并与本地改动整合发布

本轮以正式分支 `3d9a1a1882116509552259c790bd24078c70fa3e` 为基线，集中整合后只发布一次，保留 ARM64／ARMv7 标准版与共存版。关联 [PR #140](https://github.com/wobuhui666/TV/pull/140)、[Issue #118](https://github.com/wobuhui666/TV/issues/118)、[#134](https://github.com/wobuhui666/TV/issues/134)、[#138](https://github.com/wobuhui666/TV/issues/138)。

## 整合范围

- PR #139：网页日志、图标修正；PR #137：首页、片库、搜索和 HLS 续播性能；PR #133：4K60 宣传片文档。
- 倍速工具栏、Trakt／Bangumi 手机扫码授权、最新 MPV NV21／裁剪／Mali 渲染／HLS 内容探测修复。
- 主工作区 186 个修改／新文件：网络排队超时、首页分类刷新、播放页重建、Exo／MPV 音浪、下一集预加载容量与时长、相关测试／说明及独立网页样例。
- 保存日历工作树的未提交历史记录，正文继续使用已发布的较新验证结果；完成的 Python／JS／Java 计划进入归档。性能与 R8 对照工具保留；正式 release 的 `minifyEnabled` 仍为 `false`。

核对了 69 个不同的非主线 tip。旧压缩合并分支的有效实现已在正式版，诊断基线、旧架构分支、外部源临时发布及历史备份没有作为新功能覆盖当前实现。两份 stash 是此前已整合版本的备份，继续保留。[分支与快照清单](branch-audit.json)记录处理决定；原文件备份及原始日志在仓库外。

## 合并后验证

生产代码验证提交为 `b62dbb7a2f03a408b6bfc72d689ce7a5536d1f53`；后续 `64675ec4bb40729301a597f25761f621dabfaee6` 只增加隔离测试构建入口、允许该测试包运行预加载回归并归档文档。应用、库和原生源码树哈希相同，实际结果按各次运行记录，不重复累计应用全量单测。

环境：GitHub Actions Ubuntu、JDK 21、Python 3.10、SDK／build-tools 37.0.0、固定 Media3 `342f6590e02ac390e0bd6b4488b8a1bff55747c1` 与配套补丁、双 ARM 原生运行库。模拟器为 x86_64／API 34，使用隔离 preview 包。

| 检查 | 运行 | 结果 |
| --- | --- | --- |
| 全量应用／库单测、TV／mobile debug 构建与 lint 对比 | [46238754937](https://github.com/wobuhui666/TV/actions/runs/46238754937) | 1,725 项单测全部通过（app 1,430、catvod 248、QuickJS 28、WASM 19），无失败／错误／跳过；TV／mobile 及测试包通过；lint 新增错误 0 |
| 网页、扫码、日志、倍速、播放重建、分类刷新与预加载设置 | [46238710058](https://github.com/wobuhui666/TV/actions/runs/46238710058) | 最终 [46240693656](https://github.com/wobuhui666/TV/actions/runs/46240693656)：Chromium 28 项与 Android 31 项全部通过；首两轮失败保留 |
| 首页背景与主题 | [46238711647](https://github.com/wobuhui666/TV/actions/runs/46238711647) | 1,430 项应用单测与 7 项 Android 通过 |
| 首页与媒体库 | [46239381082](https://github.com/wobuhui666/TV/actions/runs/46239381082) | 首页／媒体库 88 项与目录／表单 11 项均通过，合计 99 项 Android |
| 隔离 ARM64 音浪／预加载测试包 | [46240380383](https://github.com/wobuhui666/TV/actions/runs/46240380383) | 构建通过；X20 Android 10／API 29 ARM64：8 项真实音浪、渲染与预加载回归全部通过，73.049 秒 |
| 本机原生与发布工具 | Python 3.12、GCC、ASan／UBSan、JDK 21 | MPV/Media3 同步 5 项、Media3 补丁 10 项、OTA 14 项通过；NV21 映射 11/11、半平面复制 3/3、裁剪 2/2；两 ABI 各保留 23 个 JNI 方法并解析 47 个媒体导入 |

主要 Gradle 任务为 `:app:testLeanbackArm64_v8aDebugUnitTest`、`:app:testLeanbackArm64_v8aPreviewUnitTest`、`:catvod:testDebugUnitTest`、`:quickjs:testDebugUnitTest`、`:wasm:testDebugUnitTest`、TV／mobile debug、TV preview／androidTest 构建和 `:app:lintLeanbackArm64_v8aDebug`，均通过工作流配置 SDK minor 与固定 Media3 composite。lint 与本轮起点比较：Error 108→108，Warning 394→393，Hint 6→6；未宣称完整 lint 零错误。比较器列出的 5 条新增 Warning 含未改动的 Manifest、依赖缓存路径和已不用的日历字符串。详细计数见[构建摘要](build-verification.json)。

首个构建验证因 lint 基线 SHA 输入有误主动取消，随后使用正确基线重启；首个音浪构建在排队期间取消，补齐预加载测试包允许名单后重启。取消运行不计入通过结果。

Android 首轮截图显示 API 34 通知权限弹窗拦截了首页启动，补齐隔离模拟器权限准备；预加载测试在可选行变化后未定位到保留滚动位置的列表行，补充有界真实滚动、当前预加载状态断言及失败截图。没有改动生产实现或放宽原功能断言。[首轮结果](initial-android-summary.json)保留。第二轮首页 3 项通过；预加载失败截图证明设置行已正确绘制、偏好已开启，但 UiAutomator 保留旧虚拟节点。随后沿用项目其他 Compose 用例的 `UiAutomation.clearCache()` 查询方式；[第二轮结果](second-android-summary.json)保留，第三轮 31 项全部通过，包括首页刷新 3 项和预加载设置 2 项。

## 覆盖限制

模拟器使用离线账号与内容夹具，不代表真实 Trakt 授权、全部来源播放或所有实体电视性能。MPV 专项的原 V55i 4K 性能和退出超时仍待该设备复验，本次不关闭 #134。已有 X20 双架构格式矩阵及历史失败见[原生修复报告](../2026-11-29-mpv-format-compatibility/README.md)，不会计作整合提交的再次实测。

本轮模拟器共 137 项 Android 执行通过（首页／媒体库等 99、背景 7、网页关联与播放 31），Chromium 28 项通过。全量 JVM 只计一次 1,725 项；各工作流重复运行的应用单测不重复累计。[界面摘要](ui-verification.json)保留各次实际提交。

![倍速工具栏](images/speed-toolbar.png)

![手机配置 Trakt](images/trakt-phone.png)

![独立预加载设置](images/preload-settings.png)

## X20 整合后播放器验证

隔离 `com.fongmi.android.tv.spectrum`，生产源码与上述验证提交相同；GHA 原包和设备安装包经过签名与 SHA-256 核验，APK 中 FFmpeg／MPV 库与整合源码一致。4 项输出观察器、白色胶囊渲染、Exo 实播、MPV 实播、下一集预加载交接各 1 项，共 8 项通过。真实 MediaController、音浪开关、暂停／seek／释放、下一集容量与时长修改后保留前台播放状态均有断言。

[设备与产物摘要](device-verification.json) · [实际测试输出](android-tests.txt) · [Exo](exo-result.json) · [MPV](mpv-result.json) · [渲染](rendering-result.json)。素材为生成的 FLAC／WAV 与视频，未测试真实远端片源、扬声器声学延迟或 V55i。本轮 MPV 频段相对输出时钟提前约 609 ms，仍不保证音浪严格同步。整合后 Android 合计 145 次通过（137 次模拟器、8 次 X20）；专项用例不代表全设备兼容。

设备原测试包已在替换前备份；结束后恢复原 APK 并核对哈希、恢复休眠配置及清理本轮临时文件。正式应用未覆盖安装，[恢复摘要](device-restoration.json)记录核验结果。

## 正式发布

[统一 PR #140](https://github.com/wobuhui666/TV/pull/140) 已合并为 `67070433983093db5450db3437590673c992bd67`，#133、#137、#139 同时记录为已合并，#138 自动关闭；#118、#134 保持关联。只触发 [46241418857](https://github.com/wobuhui666/TV/actions/runs/46241418857) 一次正式发布构建。

[5.8.7+20261129.081144 统一整合版](https://github.com/wobuhui666/TV/releases/tag/build-46241418857-1) 已正式发布并设为 Latest；版本码 `219103104`。发布 run、tag 和 Release target 均指向 `67070433983093db5450db3437590673c992bd67`。本轮前后发布清单核对确认仅新增这一个 Release。

四个实际下载 APK 全部通过 ZIP、单一 ABI、包名、Android 7.0 最低版本和 v2 签名校验；四包证书均与上一正式版一致，版本统一且高于旧版。两份 OTA 清单和 GitHub 资产的 SHA-256／大小与下载文件一致，URL 固定到本次 tag。FFmpeg、MPV 和 JNI 桥均逐文件匹配整合源码，账号／日志网页、音浪／播放重建类及三语言横幅均存在且与源码匹配。[发布校验摘要](release-verification.json) · [单次发布检查](single-release-check.json)。正式 release APK 未在设备覆盖安装，X20 使用上述同生产源码的隔离 debug 包。

发布任务：`assembleLeanbackArm64_v8aRelease assembleLeanbackArmeabi_v7aRelease --no-daemon --build-cache --max-workers=2`；共存版加 `-PtvApplicationId=com.wobuhui666.android.tv`。验证完成后仅推送文档更新，未再次发包。主工作区同步正式分支，全部 31 个已登记工作树无未提交文件。
