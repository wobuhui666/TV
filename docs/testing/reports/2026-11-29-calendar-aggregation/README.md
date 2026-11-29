# 日历三源聚合验证

测试提交为 `e969ad2db2eccae2c39ae0125c7f087a5cf68d81`，分支为 `feat/calendar-aggregation-20261129`。GitHub Actions 使用 Ubuntu、Temurin 21、Python 3.10 和 Android SDK 37 构建应用，界面测试在 1920 × 1080 的 x86_64 AOSP 模拟器上运行。[工作流记录](https://github.com/wobuhui666/TV/actions/runs/46282432598) · [结果数据](verification.json)

## 功能与构建

| 检查 | 结果 |
| --- | --- |
| 日历与 TMDB 专项 JUnit | 15 个测试类，153 项通过，无失败或跳过。覆盖镜像回退、中文补全、跨源合并、筛选排序、追剧目标和后台调度。 |
| APK 构建 | TV 与手机 arm64 Debug、TV Preview 和配套 instrumentation APK 均通过。 |
| TV lint | 日历范围通过。相对仓库历史基线无新增 Error，完整报告仍有 108 个 Error。 |
| API 24、34 | 每版通过 28 项界面与性能测试、26 张原生截图检查，覆盖聚合视图、遥控器导航、条件记忆、多目标追剧和深浅色主题。 |

早期回归发现空背景图导致资料复制失败、聚焦后补齐的单集剧照未更新到卡片，以及筛选弹窗的“重置”超出可视范围。这三处已修复，并在最终提交复验。

性能版的 API 24 首次运行在安装阶段超时，单独重跑时，“重置筛选”用例点击后立即读到了旧值。最终用例等弹窗关闭后再读取设置，同时检查其他来源和模式的条件仍然保留。[首次运行和重跑记录](https://github.com/wobuhui666/TV/actions/runs/46272383592)

## 性能

模拟器用例构造三源共 1,500 条输入，合并为 1,000 条作品记录，切换排序方向共计算三次。测试检查合并和排序在后台执行，结果回到主线程后再更新界面。对同一批数据连续提交 100 次状态变化，记录额外计算次数。

| 环境 | 三次后台合并与排序耗时 | 100 次状态更新额外计算 |
| --- | --- | --- |
| API 24 | 214 / 135 / 111 ms | 0 次 |
| API 34 | 1,045 / 909 / 889 ms | 0 次 |

这些耗时只覆盖内存数据的合并和排序。实体电视帧率、网络加载和首屏总耗时未测量。

## 实网抽查与界面截图

- Bangumi 官方旧 `/calendar`、官方新 `/p1/calendar` 和 Kazumi 镜像 `/p1/calendar` 均返回 HTTP 200，各返回 7 天、113 条排期。镜像旧路径返回 404。
- TMDB 当天 16 页共返回 318 条记录，按 ID 去重后有 314 部。筛选“日本、动画、评分至少 7 分”时，本地和服务端命中的 13 个作品 ID 一致。[实网脱敏数据](live-summary.json)
- 环境缺少 Trakt Client ID。Trakt 中文回退及账号写入使用隔离测试，真实 Trakt 服务与真实账号写入未验证。

以下为 API 34 同一提交的原生截图。

| 聚合日历 | 筛选与追剧设置 | 全屏背景 |
| --- | --- | --- |
| [深色](images/calendar-aggregate-dark.png) · [浅色](images/calendar-aggregate-light.png) | [筛选排序](images/calendar-filter-sort.png) · [追剧保存目标](images/calendar-follow-targets.png) | [深色](images/calendar-full-background-dark.png) · [浅色](images/calendar-full-background-light.png) |
