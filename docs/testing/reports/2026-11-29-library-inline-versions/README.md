# 媒体库横排版本卡片验证

当前测试提交：`2a0c098fd88ebbbb419db86db6fda6b76a9cf753`；lint 对照为上一版 `5d39e7a2d47be6931a65e80cd90c05800b355096`。
本次只验证版本选择改动，未包含主工作区同时进行的音浪、日历改动。使用方式见[媒体库说明](../../../media-library.md#遥控器操作)。

版本选择改为一排 240dp × 96dp 小卡：左右切换文件，上方文字标签切线路，细边框标记当前焦点。卡片保留剪辑版／集号，规格只整理片源文件名中的已有文字；下方独立显示完整原名并随焦点更新。卡片按上回线路（单线路回资源卡），按下进入后续资料，再返回时恢复刚浏览的版本。主播放按钮、单项直播放、取消／重试和播放返回继续沿用原逻辑。

| 检查 | 结果 |
| --- | --- |
| [GHA 构建与 lint](https://github.com/wobuhui666/TV/actions/runs/46271647051) | TV ARM64 Debug／AndroidTest、手机 ARM64 Debug 构建成功；应用 1,439 项、catvod 248 项、QuickJS 28 项、WASM 19 项单测通过 |
| [GHA TV 界面](https://github.com/wobuhui666/TV/actions/runs/46271644297) | Preview／AndroidTest 构建、Preview 1,439 项单测通过；API 34 首页／媒体库 100 项，以及目录／源对话框 11 项全部通过 |
| lint 对比 | 无新增错误；错误 108、警告 394、提示 6，数量均与上一版一致；对比工具另列两项未修改 Manifest 的告警，详见 JSON |
| 本地补充 | 修改的 Kotlin／Compose／Java 文件独立编译成功，36 项版本选择与集数导航 JUnit 通过 |
| APK 校验 | ARM64 Preview 应用／测试包已下载，SHA-256 与 GHA 元数据一致；包名 `com.fongmi.android.tv.preview`，可与正式应用共存 |

应用与三个库共 1,734 项单测；Debug 和 Preview 重复执行同一套应用测试，不重复累计。横排修订新增 4 项标题整理测试，检查原名保留、剪辑版／集号区分、未知标签回退，以及不会补出语言／字幕信息。设备回归验证卡片同行且宽度小于屏幕三分之一、左右导航、完整文件名随焦点更新、上下离开／返回、线路切换、120 项横向列表与播放返回；同时覆盖上一版取消、重试、切季等行为。

运行环境为 Ubuntu、JDK 21、Python 3.10、SDK 37.0；界面使用 API 34 x86_64 模拟器，1920×1080、density 320。结果与产物哈希见 [verification.json](verification.json)。真实文件规格仍以播放器为准；未在实体电视或真实片源上验证本次改动，离线播放夹具只检查交接与返回。未更改 TMDB 查询／筛选。

原纵向版本在 `5d39e7a2d` 验证通过（[构建](https://github.com/wobuhui666/TV/actions/runs/46265462559)、[界面](https://github.com/wobuhui666/TV/actions/runs/46265439336)），已由当前横排设计替代。下图均来自当前提交。

![电影版本横排小卡](screenshots/library-inline-versions.png)

![线路标签与横排文件](screenshots/library-inline-lines.png)

![长列表末尾的横向导航](screenshots/library-inline-long-files.png)
