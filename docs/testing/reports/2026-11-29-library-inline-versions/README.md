# 媒体库页内版本选择验证

测试提交：`5d39e7a2d47be6931a65e80cd90c05800b355096`；基准：`82f4d5c8c3232ae360350376413e2143a76befa2`。
本次在独立分支验证，未包含主工作区同时进行的音浪、日历改动。使用方式见[媒体库说明](../../../media-library.md#遥控器操作)。

资源卡有多条线路或多个文件时在详情页内展开，单个明确可播项直接播放；主播放按钮继续自动选择。线路和文件使用原始名称，支持取消、原地重试、切源、切季清理及播放返回定位。

| 检查 | 结果 |
| --- | --- |
| [GHA 构建与 lint](https://github.com/wobuhui666/TV/actions/runs/46265462559) | TV ARM64 Debug／AndroidTest、手机 ARM64 Debug 构建成功；应用 1,435 项、catvod 248 项、QuickJS 28 项、WASM 19 项单测通过 |
| [GHA TV 界面](https://github.com/wobuhui666/TV/actions/runs/46265439336) | Preview／AndroidTest 构建成功，Preview 1,435 项单测通过；API 34 首页／媒体库 100 项，以及目录／源对话框 11 项全部通过 |
| lint 对比 | 无新增错误；基准和当前均为 108 项既有错误。警告总数 393 → 394；本次移除弹窗使 `library_original_episodes` 成为未使用字符串，对比另列两项未修改 Manifest 的告警 |
| 本地补充 | 使用 Gradle 解析的依赖单独编译修改的 Kotlin／Compose／Java 文件，并运行版本选择和集数导航 32 项 JUnit，全部通过 |
| APK 校验 | ARM64 Preview 应用／测试包已下载，SHA-256 与 GHA 元数据一致；包名 `com.fongmi.android.tv.preview`，不覆盖正式应用 |

两种应用变体重复执行同一套 1,435 项单测，不重复累计；应用与三个库共 1,730 项。新增 5 项版本快照单测和 12 项 Android 用例已包含在上述结果中。

新增用例覆盖预加载仍保留手选、历史文件定位、单项无法匹配当前集、多个版本／线路、取消迟到响应、快速换源、空列表和失败重试、120 项列表滚动、外观刷新、播放失败返回、主按钮自动播放及切季清理。运行环境为 Ubuntu、JDK 21、Python 3.10、SDK 37.0；界面使用 API 34 x86_64 模拟器，1920×1080、density 320。详细结果及产物哈希见 [verification.json](verification.json)。

本机完整 Gradle 构建受 2 GB 内存和并行任务影响而中断，不计作通过。未在实体电视验证本次改动，播放用离线夹具检查交接与返回，不代表真实来源的解码、网络和账号兼容性。没有更改 TMDB 查询／筛选。

![电影版本在详情页内选择](screenshots/library-inline-versions.png)

![切换线路与文件焦点](screenshots/library-inline-lines.png)

![长列表末尾导航](screenshots/library-inline-long-files.png)
