# 研究与进行中设计

这些材料用于保留已调查的事实、取舍和待验证项，不代表功能已经完整交付。

| 主题 | 材料 | 归档时状态 |
| --- | --- | --- |
| Cloudflare 优选域名 | [核心设计](2026-10-06-cf-preferred/core-design.md) · [设置页方案](2026-10-06-cf-preferred/ui-plan.md) | 正在另一个会话中开发；原文包含不同阶段的状态，不能据此认定代码未修改或功能已全部验收 |
| TV 页面触屏 | [静态审计](2026-10-06-tablet-touch/static-touch-audit.md) | 未实现适配，未做平板实测；保留遥控焦点和触摸混用风险 |
| Girigiri 加载方案 | [初期分析](../testing/reports/2026-10-06-girigiri-loading/loading-audit.md) | 历史分析；其中的并发建议没有用于最终交付，最终采用逐字段核对的筛选定义和有界缓存，见[最终报告](../testing/reports/2026-10-06-girigiri-loading/README.md) |

上表的历史材料按[导入清单](../archive/local-notes-20261006/IMPORTS.json)记录读取时间。

## 2026-12-12 · Android TV 网盘目录和直播恢复

12 月 12 日复查三个仓库均未归档。MarcoMovie 默认分支最近提交为 `7806882d88ea3dee152f3efd02dbc621060d8858`（12 月 12 日），OpenList 为 `b3061d87af4a3d1c0cf35f93f1634cd5e5c55f12`（12 月 8 日），Jellyfin Android TV 为 `492e53a2532d3a0604fc6168eeddbb17ae265b7e`（12 月 12 日）。下表固定到具体源码或提交，近期提交只能说明维护活动，不能代替功能验收。

| 项目 | 核对到的实现 | 本项目的用法 |
| --- | --- | --- |
| MarcoMovie | Android TV 的 AList 适配器把目录标为 `vod_tag=folder`，视频可以隐藏扩展名并保留原路径 ID。12 月 12 日的直播恢复改动以单调时钟跟踪起播和连续缓冲，主动暂停时挂起计时。[目录转换](https://github.com/Pilipala9919/MarcoMovie/blob/39ab7538c80d69b34f86c90df4ad7c741d70806a/android-tv/src/main/java/com/pilipala/marcomovie/AlistEngine.java#L878-L905) · [直播恢复提交](https://github.com/Pilipala9919/MarcoMovie/commit/f15471575fe7e45f4b96fad86f383ef1677fdc81) | TV 根据站源的目录标记和播放 ID 打开文件。直播验收分开计时起播、重缓冲及切台后的新首帧。 |
| OpenList | 夸克／UC 驱动按原始文件属性区分目录和视频，并按服务端总数翻页。11 月 28 日另有维护者修复 139 驱动的直链过期处理。[夸克／UC 分页](https://github.com/OpenListTeam/OpenList/blob/b3061d87af4a3d1c0cf35f93f1634cd5e5c55f12/drivers/quark_uc/util.go#L83-L107) · [近期维护提交](https://github.com/OpenListTeam/OpenList/commit/ef02ff04f740cbf2811d25698e5442d9ddf8d105) | 两端的接口不同。TV 从片源收到明确总页数时，中间页经过筛选或去重后即使为空，也应保留「更多」入口。 |
| Jellyfin Android TV | 12 月 6 日修复了退出时旧播放器可能继续运行的问题，覆盖当时已暂停或正在缓冲的情况。12 月 12 日合入了媒体库偏好的异步读取。[播放器退出修复](https://github.com/jellyfin/jellyfin-androidtv/commit/016feda766cbb94991f8fb1db9f4c4926c96f3c8) · [媒体库提交](https://github.com/jellyfin/jellyfin-androidtv/commit/492e53a2532d3a0604fc6168eeddbb17ae265b7e) | 回到 CCTV4K 后，以新播放会话自己的画面和首帧事件判断恢复。旧频道缓冲期间的退出也值得单独验证。 |

MarcoMovie 的 Android 备份导入还会校验文件格式、版本和记录字段，再按备份来自 TV 或手机说明会恢复哪些内容。恢复界面明确写出网盘授权留在本机。本项目的应用备份包含站源配置、偏好、收藏和历史；X20 上已登录夸克的接口有自己的备份入口，升级前需要在那个入口确认备份成功。后续可借鉴的是在恢复页列出实际包含的数据类别。[MarcoMovie 备份实现](https://github.com/Pilipala9919/MarcoMovie/blob/39ab7538c80d69b34f86c90df4ad7c741d70806a/android-mobile/src/main/java/com/pilipala/marcomovie/BackupManager.java#L197-L249) · [TV 备份内容](../../app/src/main/java/com/fongmi/android/tv/bean/Backup.java)

当前已将文件标识和明确总页数用于[目录修复](../testing/reports/2026-12-12-drive-folders/README.md)，本地回归通过，在线接口待 X20 可用后验证。[CCTV4K 长播](../testing/reports/2026-12-12-cctv4k-longplay/README.md)仍需真实设备连续观察，暂不据此调整自动恢复阈值。TV 已具备 WebDAV 同步、诊断日志和来源状态检查；后续小改动可优先考虑恢复前展示备份范围与条目数，避免重复添加已有功能。

另核对了两个近期活跃项目：FongMi/TV 默认分支最近提交为 `e31a664b0fe55dcce2a60de711247c4599d6168d`（12 月 10 日），其[音频翻译修复](https://github.com/FongMi/TV/commit/84152e0818766423097a1ecefe6d6d222f9f6732)调整从字幕配置继承凭据时的默认启用状态，可作为后续功能调研入口。Kazumi 最近提交为 `6548699923eb276879834b2a2fc888e55e484172`（12 月 12 日），[无头 Linux WebView 改动](https://github.com/Predidit/Kazumi/commit/6548699923eb276879834b2a2fc888e55e484172)更换实现并保留各 frame 的脚本注入；可继续观察延迟播放器页面的嗅探行为，尚未在 TV 的 Android WebView 验证。takagen99/Box 默认分支最近提交停在 2026 年 2 月 27 日，本次未作为近期活跃项目展开。
