# 追更日历、账号同步与浅色模式验证

关联 [Issue #118](https://github.com/wobuhui666/TV/issues/118)。使用与账号配置见[追更日历](../../../native-discovery.md#追更日历)。

- 验证提交：`09349f3964da58ae9f0581149eb4ef6a260de940`，分支 `feat/issue118-calendar-accounts-light`。
- [GitHub Actions 验证](https://github.com/wobuhui666/TV/actions/runs/44980800455)：Ubuntu runner、JDK 21、Python 3.10、Android SDK 37.0；Media3 固定提交 `342f6590e02ac390e0bd6b4488b8a1bff55747c1` 与仓库固定补丁。
- Android 界面使用隔离的 `com.fongmi.android.tv.preview`、x86_64 / API 24、34 模拟器，1920×1080 / density 320。

| 检查 | 结果 |
| --- | --- |
| 日历、账号与 TMDB 接口专项 JVM | 两个任务各 115 项通过，无失败或跳过 |
| TV ARM64 debug、preview 与测试 APK | 两个任务均构建通过 |
| Android lint 日历范围 | 两个任务均通过新增错误门槛；完整 lint 的既有问题保留 |
| Android 日历、追剧与新数据源界面 | 结果待收集 |

执行任务：`:app:testLeanbackArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.calendar.*' --tests com.fongmi.android.tv.api.TmdbLibraryApiTest`、`:app:assembleLeanbackArm64_v8aDebug`、`:app:assembleLeanbackArm64_v8aPreview`、`:app:assembleLeanbackArm64_v8aPreviewAndroidTest -PtvPreview`、`:app:lintLeanbackArm64_v8aDebug`。SDK 37.0 init 脚本与完整参数保存在该次 GHA 的公开产物中。

专项 JVM 覆盖 UTC 换日、原生服务身份、逐集合并、分页完整性、失败时保留账号快照、取消后的迟到响应、私有请求缓存隔离、限流、授权数据解析及收藏状态更新规则。界面回归覆盖既有日历和本地追剧、新数据源与账号入口、忙碌时避免重复操作、数据源切换、浅色／深色背景和文字、日期焦点反色。

公开 Bangumi 接口实测返回 HTTP 200、7 个星期分组、112 个动画条目；一个公开条目的单集接口也返回 HTTP 200。仅保留[脱敏摘要](bangumi-live-summary.json)。未使用真实 Trakt Client ID 或用户账号令牌，不把接口合同及隔离界面测试视为真实账号授权、刷新或远端写入实测。播放器内核、实体电视及真实片源播放不在本次 x86_64 界面验证范围。

首轮 GHA 在测试编译阶段发现两个 Bangumi 测试文件的字符串续行错误，后续界面回归发现焦点像素取样落在触摸区域边缘；均已修正。本机 2 GB 内存环境未完成 Gradle 编译，本报告以云端同提交结果为依据。
