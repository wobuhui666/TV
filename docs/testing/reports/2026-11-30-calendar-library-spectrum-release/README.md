# 日历、媒体库与播放音浪整合发布

正式提交为 `9e1f4974bb76beff352394c7e8c862198f12cab1`。在已包含 X20 宣传片更新的发布分支上，合并三源追更日历与横排选版，并加入播放音浪的 85% 不透明度和深浅主题适配。[源码](https://github.com/wobuhui666/TV/commit/9e1f4974bb76beff352394c7e8c862198f12cab1)

## 合并后验证

GitHub Actions 使用 Ubuntu、Temurin 21、Python 3.10、Android SDK 37.0 和仓库固定的 Media3 源码。界面回归使用 x86_64 模拟器及独立 Preview 包。

| 检查 | 结果 |
| --- | --- |
| 应用 JVM | `:app:testLeanbackArm64_v8aPreviewUnitTest` 1,464 项全部通过。日历和 TMDB 专项在 API 24、34 两个作业各通过 153 项，包含在全量范围内。[全量运行](https://github.com/wobuhui666/TV/actions/runs/46457865085/attempts/1) |
| 构建与 lint | TV 和手机 ARM64 Debug、TV Preview 及 AndroidTest 构建通过。TV lint 相对基线无新增错误，仍有 108 个既有错误。[日历运行](https://github.com/wobuhui666/TV/actions/runs/46457864976) |
| 日历 / 追剧 | API 24、34 各通过 28 项 Android 测试，覆盖聚合、筛选、遥控器和媒体库追剧。[日历运行](https://github.com/wobuhui666/TV/actions/runs/46457864976) |
| 首页 / 媒体库 | 同一提交复跑，100 项首页与媒体库回归及 11 项目录与来源对话框回归全部通过。[复跑](https://github.com/wobuhui666/TV/actions/runs/46457865085/attempts/2) |

首页与媒体库首轮 100 项完成、97 项通过。三项失败分别涉及默认集数初始化期间的断言、4K 筛选后的焦点转移和过期的 UiAutomator 节点。复跑使用相同提交及用例，三项均通过。[首轮](https://github.com/wobuhui666/TV/actions/runs/46457865085/attempts/1)

本机 Gradle daemon 在 ARM64 Debug 单测前退出。上述全量单测来自同一提交的 CI Preview 构建。

TMDB 实网抽查使用亚洲上海时区的 2026-12-01 排期。21 页返回 413 条记录和 413 个不同作品。以日本动画、评分至少 7 分且有投票为条件，本地筛选与 TMDB 服务端返回完全相同的 6 个作品 ID，并核对了详情图片、别名、类型与产地字段。结果只覆盖当日排期和这组条件。真实 Trakt 授权与账号写入未复测。

## 正式包

[5.8.7+20261130.161239](https://github.com/wobuhui666/TV/releases/tag/build-46459160387-1) 已设为 Latest，版本码 `219218359`。本次新增一个 GitHub Release。[签名构建](https://github.com/wobuhui666/TV/actions/runs/46459160387)

四个实际下载的 APK 均通过包名、ABI、Android 7.0 最低版本、ZIP、v2 签名和上一正式版证书对比。两份 OTA 清单的地址、大小和 SHA-256 与 GitHub 资产一致，更新说明与发布页一致。APK 中确认包含日历、媒体库选版及音浪类，MPV／FFmpeg 原生库与发布源码一致。[产物校验](release-verification.json)

本次未在实体电视安装正式 APK。此前独立构建的 X20 测试与覆盖范围见[媒体库横排选版](../2026-11-29-library-inline-versions/README.md)和[音浪深浅主题](../2026-11-29-mpv-spectrum/README.md#透明度与深浅主题)。
