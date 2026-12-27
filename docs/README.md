# 文档导航

这里汇总使用说明、实现约束、验证报告和历史记录。实测结论以各报告标注的日期、提交、设备与限制为准；历史交付记录不等同于当前版本全部通过。

## 使用与配置

| 主题 | 文档 |
| --- | --- |
| 配置字段与示例 | [CONFIG](CONFIG.md) |
| 原生海报墙、追更日历、搜索过滤与海报选源 | [使用说明](native-discovery.md) |
| Trakt / Bangumi 账号数据与断开连接 | [账号隐私说明](calendar-account-privacy.md) |
| TV 媒体库详情与遥控器操作 | [使用说明](media-library.md) |
| 诊断、缓存与播放工具 | [使用说明](practical-improvements.md) |
| OTA 更新与云控 | [使用说明](ota-updates.md) |
| 直播与节目单 | [LIVE](LIVE.md) |
| 直播时移与回看 | [源配置、播放与控制](live-timeshift.md) |
| 本地服务与接口 | [LOCAL](LOCAL.md) |
| 手机网页、遥控与应用日志 | [大屏伴侣网页](web-companion.md) |
| 爬虫接口 | [SPIDER](SPIDER.md) · [新旧接口兼容](spider-api-compatibility.md) |
| WASM 来源 | [模块调用、内存、导入函数及资源生命周期](spider-wasm.md) |
| 源登录与交互表单 | [弹窗接口与任务生命周期](spider-dialogs.md) |
| 社区片头片尾跳过 | [三服务接口、匹配与手动优先](community-skip.md) |
| 播放时钟 | [显示方式和设置](playback-clock.md) |
| 播放规格胶囊 | [展示内容、动效与元数据规则](playback-specs-capsule.md) |
| TV 界面 | [UI 改版与验收](ui-redesign/README.md) |
| 一起看 | [Syncplay 服务端、房间、TLS 与同步行为](syncplay.md) |
| 多设备同步 | [WebDAV 收藏、观看进度与冲突处理](webdav-sync.md) |
| 本地开发与协作 | [环境配置与常用命令](../LOCAL_BUILD_ENV.md) · [GitHub Actions 远程验证](../LOCAL_BUILD_ENV.md#github-actions-远程验证) · [提交前检查](../LOCAL_BUILD_ENV.md#分支协作与提交前检查) · [PR 模板](../.github/pull_request_template.md) |
| 宣传素材 | [在线观看](https://ciallo0d000721.cc.cd/) · [X20 视频、封面与来源](media/README.md) · [旧版归档](archive/promotional-videos/README.md) · [X20 录制与发布验证](testing/reports/2026-11-29-promo-x20/README.md) |

## 实现与验证

| 主题 | 从这里开始 |
| --- | --- |
| 追更日历中的 Bangumi 动画 | [TMDB 匹配与搜索回退验证](testing/reports/2026-12-27-calendar-bangumi-tmdb/README.md) |
| 应用更新并行下载 | [X20 四路下载、慢速换线与断流续传验证](testing/reports/2026-12-26-ota-adaptive/README.md) |
| 经典模式选集与推荐页 | [长集名、全屏标题和筛选按钮验证](testing/reports/2026-12-25-tv-episode-ui/README.md) |
| Exo 与 mpv 播放恢复 | [X20 换核、续播、超时与音轨验证](testing/reports/2026-12-23-exo-mpv-recovery/README.md) |
| 播放恢复、媒体库筛选与应用更新 | [X20 长播、清晰度焦点与签名四包](testing/reports/2026-12-22-playback-ota/README.md) · [#158 共存版签名查询](testing/reports/2026-12-21-issue158-ota-signature/README.md) |
| 播放回退、媒体库反馈与单集循环 | [同一快照的单测、123 项 Android 检查、双端 APK 与 lint 对照](testing/reports/2026-12-20-playback-recovery/README.md) |
| Agent 远程构建 | [快照、fork、失败重试与 GitHub 422 验证范围](testing/reports/2026-12-15-agent-gha/README.md) |
| 网盘目录与指定文件 | [夸克、UC 的文件标识、分页回归及真机验证范围](testing/reports/2026-12-12-drive-folders/README.md) |
| X20 Exo 1080p 卡顿 | [Android 13 硬解修正、夸克实播与真 4K 长播结果](testing/reports/2026-12-13-x20-exo/README.md) |
| CCTV4K Exo 播放 | [X20 真 4K 出画与分片验证](testing/reports/2026-12-10-cctv4k-exo/README.md) · [长播验收、掉帧及音频欠载](testing/reports/2026-12-12-cctv4k-longplay/README.md) |
| 日历默认页面 | [Issue #148 的 X20 截图、回归与四包发布校验](testing/reports/2026-12-10-calendar-default-page/README.md) |
| DBBOXH3S 的 4K 播放 | [Exo、MPV 实播及 Rockchip 解码能力](testing/reports/2026-12-05-dbboxh3s-4k-playback/README.md) |
| 媒体库线路标签 | [选中与焦点截图、遥控器验证](testing/reports/2026-12-03-library-version-line-tabs/README.md) |
| 媒体库播放按钮居中 | [前后截图与 Android 验证](testing/reports/2026-12-03-library-play-button-centering/README.md) |
| 2026-11-30 整合发布 | [三源日历、媒体库选版、播放音浪与正式包验证](testing/reports/2026-11-30-calendar-library-spectrum-release/README.md) |
| 2026-11-29 统一发布 | [未合并分支、本地改动与合并后验证](testing/reports/2026-11-29-unified-release/README.md) |
| 片库点播源 | [细分类、站内解析、WARP 与 X20 实播](testing/reports/2026-12-07-pianku-x20/README.md) |
| 影探点播源 | [jsdmirror 发布、Range 修复与 X20 实播](testing/reports/2026-12-06-yingtan-x20/README.md) |
| WEX 自建源迁移与 X20 实测 | [19 个源、Wex 入口与 CDN 迁移、自建 JAR 改后缀及 X20 验证](testing/reports/2026-11-28-wex-x20/README.md) |
| TV 播放器倍速工具栏 | [GHA 构建、1,373 项单测、六种布局与主题组合及截图](testing/reports/2026-11-28-playback-speed/README.md) |
| R8 混淆对照 | [ARM64 release、MPV JNI 与 X20 自动弹幕停顿对照](testing/reports/2026-11-28-r8-comparison/README.md) |
| 网页日志与图标对齐 | [2026-11-28 验证、浏览器截图与覆盖限制](testing/reports/2026-11-28-web-logs/README.md) |
| 日历三源聚合 | [反代、中文补全、筛选排序与多目标追剧验证](testing/reports/2026-11-29-calendar-aggregation/README.md) |
| Trakt / Bangumi 手机扫码连接 | [官网设备码授权、手机配置与令牌提交验证](testing/reports/2026-11-28-bangumi-phone/README.md) |
| 合并发布与按钮居中 | [Release 195 合并后验证、固定尺寸按钮内容居中的前后对照](testing/reports/2026-11-24-integrated-release/README.md) |
| 媒体库横排版本选择 | [横排小卡、遥控器焦点、GHA 与 X20 真实片源](testing/reports/2026-11-29-library-inline-versions/README.md) |
| 媒体库选集与选源性能 | [焦点重绘、按需列表、后台匹配、搜索复用与计算基准](testing/reports/2026-11-22-media-library-performance/README.md) |
| 首页栏目完整筛选 | [完整片库、综艺／节目性质与 TMDB 真实内容验证](testing/reports/2026-11-22-home-wall-filters/README.md) |
| 追更日历账号与浅色模式 | [主题刷新信号、账号页浅色像素与焦点、未实测范围](testing/reports/2026-11-22-calendar-accounts-light/README.md) |
| 媒体库片源兼容性 | [100源对照、瓜子实播与字段／选集修复](testing/reports/2026-11-19-library-source-compatibility/README.md) |
| 媒体库首页大卡与新剧数据 | [Rex 当前榜单、栏目导航与回退验证](testing/reports/2026-11-19-library-home/README.md) |
| Instabox Android | [ARM64 APK 安装、界面导航与实例兼容范围](testing/reports/2026-11-15-instabox-android/README.md) |
| 直播线路与首页触摸滚动 | [专项测试、构建结果与设备覆盖限制](testing/reports/2026-11-15-live-lines-touch-scroll/README.md) |
| 追更日历与媒体库追剧 | [悬浮日期栏、GHA 验证与真实截图](testing/reports/2026-11-20-calendar-floating-dates/README.md) |
| aiwex 实际配置 | [在线加载、片源与搜索验证](testing/reports/2026-11-14-aiwex-live/README.md) |
| aiwex 配置弹窗回归 | [页面保留修复、真实源双入口验收与回归](testing/reports/2026-11-19-aiwex-config-dialog/README.md) |
| 播放器、字幕与预加载 | [内核同步说明](player-core-sync.md) |
| Exo／MPV 控制栏音浪 | [行为与支持范围](player-core-sync.md#control-bar-spectrum) · [开关、深浅主题渲染、Exo FFT 与 MPV 频段验证](testing/reports/2026-11-29-mpv-spectrum/README.md) |
| 媒体库搜索与界面 | [站源横排、初始焦点、深浅主题和真机验证](testing/reports/2026-12-06-library-search-source-tabs/README.md) · [后台关联与卡片回收](testing/reports/2026-11-14-library-search/README.md) |
| 首页精选与模式预览 | [真实首页、24 项回归与覆盖限制](testing/reports/2026-11-16-home-modes/README.md) |
| 媒体库与全屏播放器打磨 | [真实片源、画面与遥控器验证](testing/reports/2026-11-15-library-polish/README.md) |
| 媒体库详情对齐与原生稳定性 | [详情/TLS 阶段的有限回归与历史失败](testing/reports/2026-11-16-library-alignment-stability/README.md) |
| Compose TV 媒体库详情 | [详情重做、验证结果与性能限制](testing/reports/2026-11-15-library-detail-redesign/README.md) |
| MPV 重播、刷新与字幕返回 | [进度与 Surface 生命周期](mpv-hls-seeking.md) · [#119 验证记录](testing/reports/2026-11-16-issue119-mpv/README.md) |
| MPV 海思偏色与卡顿 | [#134 NV21、HLS 误识别、销毁超时与清晰度诊断](testing/reports/2026-11-28-mpv-hisi-color/README.md) |
| MPV 视频格式兼容 | [X20 格式矩阵、Mali 黑屏与 HLS 内容探测修复](testing/reports/2026-11-29-mpv-format-compatibility/README.md) |
| Exo 声音与弹幕停顿 | [解码回退修复与 GHA 验证](testing/reports/2026-11-14-playback-stutter/README.md) |
| ECH 与 DoH | [当前行为和验证边界](ech-validation.md) |
| TV 桌面应用卡片 | [本地化横幅、资源回退与验证范围](testing/reports/2026-11-18-launcher-banner/README.md) |
| 统一发布验收 | [本地功能统一发布验证](testing/reports/2026-11-21-all-local-release/README.md) · [横幅与源弹窗发布记录](testing/reports/2026-11-21-combined-release/README.md) |
| 源、播放器及设备回归 | [验证报告目录](testing/README.md) · [测试运行方法](testing/source-validation.md) |
| 代理配置解析 | [运行时缓存排除与 JVM 对照](testing/reports/2026-11-15-proxy-parsing/README.md) |
| 近期功能与界面 | [社区跳过与播放回归](testing/reports/2026-11-01-community-skip/README.md) · [海报墙、字幕和表单](testing/reports/2026-11-01-tv-polish/README.md) |
| 连续集数的社区跳过匹配 | [名称处理中间层部署、专项测试与网络检查](testing/reports/2026-11-14-community-skip/README.md) |
| Issue #119 第 4、5、7 项 | [直播选线、首页触摸滚动与配置弹窗](testing/reports/2026-11-15-issue119-ui/README.md) |
| X20 真机性能 | [页面卡顿、真实续播和遥控器操作](testing/reports/2026-11-27-x20-performance/README.md) |
| 流畅度和稳定性 | [真实配置、生命周期与对比结果](testing/reports/2026-10-31-responsiveness/README.md) |
| TMDB 透明 Logo 轮廓 | [实现、预览和安装验证](ui-redesign/tmdb-logo/README.md) |
| Girigiri 加载优化 | [优化前后同设备测量](testing/reports/2026-10-06-girigiri-loading/README.md) |
| 两个动漫源的发布与 CDN | [发布和 WEX 更新记录](testing/reports/2026-10-06-ciallo-publishing/README.md) |

## 研究与历史

- [研究目录](research/README.md)收录 MarcoMovie、OpenList、Jellyfin Android TV 的网盘与直播实现对照，以及 Cloudflare 路由和触屏审计。
- [构建耗时核对](process/build-time-audit-20261006.md)：对应指定旧对话快照，不是持续更新的性能指标。
- [历史记录与来源清单](archive/local-notes-20261006/README.md)：旧 UI 方案、接续记录、调查与重复文档的去向。
- [归档索引](archive/README.md)：旧 AISkip 实现、已完成的 Python／JS／Java 接口计划及历史源码参考。
- [FongMi 5.8.5 历史评估](upstream-5.8.5-review.md)：保留当时建议，并补充实际合入状态；不是待办清单。
- [FongMi 5.8.7 稳定性适配](upstream-5.8.7-review.md)：5.9.0 复查，以及 2026-11-29 的网络排队超时、首页分类刷新和播放页重建适配；[验证结果](testing/reports/2026-11-29-fongmi-stability/README.md)。
- [完整备份分支](https://github.com/wobuhui666/TV/tree/docs/local-notes-backup-20261006)：保留早先未整理快照，供追溯原路径。

本次归档覆盖已有备份、五个本机导出实测目录的更新，以及 `/data` 下五个 TV 相关目录。仅收录文档、公开验证摘要和经过查看的说明图片；APK、私有配置、凭据及原始私有日志不放入文档目录。来源、读取时间、脱敏记录、校验值和未收录链接见 [IMPORTS.json](archive/local-notes-20261006/IMPORTS.json)。

2026-11-01 的新增整理补充最近的功能说明、公开验证与截图，已完成的会话笔记移入历史目录，本地重复产物按 [开发目录维护](workspace-maintenance.md) 清理。

## 维护说明

`docs/` 不再整体忽略，新增文档可正常出现在 `git status` 中，并通过 `git add -- docs/明确的文件路径` 纳入版本控制。新增或移动文档时同步更新本索引及相关链接；提交前逐项检查内容，只保留公开说明、验证摘要和必要图片，设备配置、凭据、APK 及原始私有日志留在仓库外。
