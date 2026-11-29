# FongMi 三项稳定性适配验证

基准提交：`10d60c80866af4b16c7905d1d61aa477b4167607`，加当前工作区适配。
上游参考：`e296b5905ddb2ba34914f55c205b8cfb92279bc6`；移植范围为
`3a74b0a55`、`cd4475f4e`、`4cf3a25b0`。

验证使用独立源码副本、JDK 21、Gradle 9.1.0、Android SDK 37.0，以及固定
Media3 `342f6590e02ac390e0bd6b4488b8a1bff55747c1` 与仓库补丁。
主工作区另有未提交改动；结果针对本次副本，不能视作基准提交本身的测试结果。

| 验证 | 结果 |
| --- | --- |
| `:catvod:testDebugUnitTest`，筛选 `NetDeadlineTest`、`NetStreamingTest`、`NetTest` | 20/20 通过 |
| `:app:testLeanbackArm64_v8aDebugUnitTest`，筛选 `PlaybackRestoreTest`、`VodPlaybackControllerTest`、`LivePlaybackLineSelectionTest`、`HomeContentEventTest`、`HomeSourceStateTest` | 23/23 通过 |
| `:app:assembleLeanbackArm64_v8aPreview`、`:app:assembleLeanbackArm64_v8aPreviewAndroidTest` | 通过；使用独立 `com.fongmi.android.tv.fongmi20261129.preview` 包名 |
| `:app:assembleMobileArm64_v8aDebug` | 通过 |
| X20，Android 10 / API 29 / ARM64：`PlaybackRecreationAndroidTest`、`HomeContentRefreshAndroidTest`、`PlaybackOwnershipAndroidTest` | 15/15 通过，24.802 秒 |
| 同设备：`FolderFilterNavigationTest` | 6/6 通过 |
| 同设备：`SourceActionDialogTest` | 10/10 通过，85.608 秒 |

网络测试覆盖普通／流式请求排队超时、0 超时、显式取消、父来源取消、已打开流的
正文期限，以及原有请求和流式行为。播放单测检查点播／直播恢复界面时不重复请求、
停止或启动媒体，并拒绝不完整和其他影片的状态。分类单测检查订阅／来源隔离。

首轮应用测试有一项 JVM 夹具因 Android `TextUtils` 桩对空描述的处理失败；
夹具补充有效的描述和图片后，原断言保留，23 项重跑通过。
主工作区的首次 Gradle 尝试因另一个构建占用 execution-history 锁失败；后续使用
独立目录。低内存造成的中断和重跑不计作通过结果。
来源对话框套件首次因测试写死默认 Preview 包名而在 setup 阶段拒绝运行；改为校验
debug 构建与 `.preview` 后缀，仍限制在隔离包内，10 项行为断言重跑全部通过。

播放重建用例通过真实 `PlaybackActivity`、`PlaybackService`、MediaController 与 Exo
播放本地 WAV；连续两次 `recreate()` 后验证播放器和服务实例相同、暂停位置约 12 秒、
倍速 1.5、不重新调用开始播放，以及退出最后一个页面后服务关闭。点播／直播控制器的
界面恢复另由 JVM 测试检查。没有验证进程终止恢复、MPV 重建或真实 DLNA 发送设备。

首页用例执行真实 Action 路由、SiteViewModel 和 TV 首页／分类页，通过固定 HTTP
响应检查分类替换、筛选缓存、失败保留、空列表及切源后丢弃旧响应。目录测试覆盖
嵌套返回栈、后台保存状态、界面重建和筛选继承；没有操作真实来源账号。
手机端完成编译与 APK 打包，未进行手机界面交互验证；本轮未运行完整 lint。

最终合计：43 项 JVM 专项测试、31 项 Android 回归通过。来源对话框覆盖真实窗口归属、
迟到回调、重复触发、退出关闭及连续表单；六项目录回归在首次运行已通过，没有重复计数。

构建均使用 `sdk-compat.init.gradle`、`MEDIA3_SOURCE_DIR`、`--max-workers=1` 和
`-Pkotlin.compiler.execution.strategy=in-process`；Preview 加 `-PtvPreview` 与
`-PtvApplicationId=com.fongmi.android.tv.fongmi20261129`。离线构建因手机依赖未缓存失败后，
已联网补齐并完成手机构建。

本次任务文件的 [SHA-256 清单](source-sha256.json) 和 [测试／APK 摘要](results.json)
用于核对未提交工作区与验证副本；APK 和原始设备日志保留在文档目录之外。

功能边界见[适配说明](../../../upstream-5.8.7-review.md#2026-11-29-三项稳定性适配)。
