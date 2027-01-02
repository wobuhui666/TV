# 验证报告

[如何构建和运行源／播放器测试](source-validation.md)描述操作方式；下表保存实际执行结果。报告内的成功、失败、未覆盖项均保留，不能把历史测试结果推广到所有设备或后续提交。

| 日期 | 报告 | 主要范围与限制 |
| --- | --- | --- |
| 2027-01-02 | [Release 225 集成验证](reports/2027-01-02-release-225/README.md) | ARM64 JVM、TV／手机 Debug 构建、AndroidTest 编译、API 34 暂停界面回归和基线 lint 对比通过；四 APK、两份 OTA 清单验签并发布。FEL 双 HEVC／P010 真机路径未覆盖 |
| 2027-01-02 | [社区片头片尾的分季、播出日期与 AniSkip 后备](reports/2027-01-01-community-skip-episode-matching/README.md) | AniSkip 严格 TMDB／TVDB／ani.zip 交叉映射；2,052 项 GHA 单测与 OEM Gson 兼容检查通过。青之箱 MAL 第 1 集无区间、第 6 集有 OP／ED、第 12 集有 OP；新增 APK 和 X20 网络播放未验 |
| 2026-12-27 | [Bangumi 日历跳转](reports/2026-12-27-calendar-bangumi-tmdb/README.md) | 114 条公开排期中 86 条匹配唯一 TMDB 作品，28 条回退搜索。个人追更使用模拟记录，未验证真机点击 |
| 2026-12-26～27 | [应用更新并行下载](reports/2026-12-26-ota-adaptive/README.md) | X20 独立测试包下载 ARM64 标准版和共存版，峰值四路，验签通过。本地验证慢速换线与断流续传，未覆盖 ARMv7 真机 |
| 2026-12-25 | [经典模式选集、全屏标题与推荐页筛选](reports/2026-12-25-tv-episode-ui/README.md) | X20 使用本地样片验证选集和连播。推荐页使用 API 34 模拟器和固定数据 |
| 2026-12-23 | [Exo 与 mpv 播放恢复](reports/2026-12-23-exo-mpv-recovery/README.md) | X20 验证换核、续播、超时、偏移与音轨重选。未覆盖外部片源长播 |
| 2026-12-22 | [播放恢复、媒体库筛选与 OTA](reports/2026-12-22-playback-ota/README.md) | X20 的 MPV／Exo 长播对照、快速筛选与签名四包验证。#152 原始网络片源和 #158 报告者的系统安装路径仍待验证 |
| 2026-12-21～22 | [ARMv7 共存版 OTA 签名校验](reports/2026-12-21-issue158-ota-signature/README.md) | 三个历史版本的签名、系统查询标志与升级模拟，含 #160 构建和验证记录 |
| 2026-12-20 | [播放回退、媒体库反馈与单集循环](reports/2026-12-20-playback-recovery/README.md) | 同一 SHA 的 1,890 项 JVM、123 项 API 34 Android 检查与 TV／手机 ARM64 Debug 构建通过；lint 无新增错误，全量仍有 109 个旧错误；原生 MPV 与 #152 首次中断仍需真机日志 |
| 2026-12-15 | [Agent GitHub Actions 远程验证](reports/2026-12-15-agent-gha/README.md) | 快照、fork 选择、运行核对和失败 JSON 通过本地测试。四个 Gradle 任务解析通过，真实触发被 GitHub 422 阻挡 |
| 2026-12-15～16 | [TV 播放与解码验证续测](reports/2026-12-15-tv-playback-followup/README.md) | GHA TV APK、配对测试 APK 与 1,528 项单测通过；父提交 Lint 对照新增错误为 0，全量仍有 109 个错误；已有双设备回归通过，直播持续性未通过，ADB 中断后的最终包复测待完成 |
| 2026-12-14 | [TV 解码、播放恢复与界面实测](reports/2026-12-14-tv-playback-ui/README.md) | 140 项专项单测通过，X20 与 DBBOXH3S 各 35 项通过。平板单路 4K 软解掉帧，两台固定 1080p 公网直播均有停顿 |
| 2026-12-13 | [X20 Exo 1080p 卡顿与接口备份](reports/2026-12-13-x20-exo/README.md) | 1080p 修正实播约 25 fps，11 项聚焦回归与 14 项 Exo 设备检查通过；夸克真实视频首帧及备份通过。真 4K 观察 30 分钟完成但稳定性失败，回切出画约 7.15 秒 |
| 2026-12-12 | [夸克、UC 网盘目录与指定文件](reports/2026-12-12-drive-folders/README.md) | 目录回归 35 项、播放逻辑 41 项通过，Debug 与测试 APK 校验通过；Android 界面和在线接口待测 |
| 2026-12-12 | [CCTV4K 长播验收进度](reports/2026-12-12-cctv4k-longplay/README.md) | 复查旧实播的首帧、掉帧与音频欠载，核对四个正式包。X20 本轮离线，长播与切台待测 |
| 2026-12-10 | [CCTV4K Exo 黑屏修复](reports/2026-12-10-cctv4k-exo/README.md) | X20 Exo 画质优先实际出画 3840×2160；CMG 分片 125 帧零错误，41 项测试通过，四个正式 APK 与两份 OTA 清单校验通过 |
| 2026-12-10 | [日历默认页面](reports/2026-12-10-calendar-default-page/README.md) | Issue #148；133 项回归、X20 临时包五项场景、四个正式 APK 与 OTA 校验通过；完整源码 lint 未完成 |
| 2026-12-07 | [片库与 X20 实播](reports/2026-12-07-pianku-x20/README.md) | 25 个细分类、32 项脚本回归、站内解析及三线路 X20 播放与跳转、坚果云回读 |
| 2026-12-06 | [影探与 X20 实播](reports/2026-12-06-yingtan-x20/README.md) | jsdmirror 加载、代理 Range 回归、实际视频和跳转、坚果云配置回读 |
| 2026-12-06 | [媒体库搜索站源横排](reports/2026-12-06-library-search-source-tabs/README.md) | X20 初始焦点与进入位置 8 项通过、搜索单测 41 项通过；全量单测另有 1 项更新下载失败。此前 115 项 API 34 回归及 DBBOXH3S 筛选、固定站源条与返回验证见报告 |
| 2026-12-05 | [DBBOXH3S 的 4K 播放](reports/2026-12-05-dbboxh3s-4k-playback/README.md) | H.264 4K60 和 HEVC Main 10 PQ 4K24 本地实播，比较 Exo／MPV，并核对 Rockchip 硬解能力申报 |
| 2026-12-03 | [媒体库线路标签](reports/2026-12-03-library-version-line-tabs/README.md) | API 34 模拟器核对标签居中及遥控切线路，重跑 111 项 Android 回归通过 |
| 2026-12-03 | [媒体库播放按钮居中](reports/2026-12-03-library-play-button-centering/README.md) | API 34 测量播放图标与文字的垂直偏移，111 项 Android 回归和 1,464 项单测通过 |
| 2026-11-30 | [日历、媒体库与播放音浪整合发布](reports/2026-11-30-calendar-library-spectrum-release/README.md) | 合并后 Android 与 JVM 回归、TMDB 实网筛选、四 APK 与 OTA 验证 |
| 2026-11-29 | [日历三源聚合](reports/2026-11-29-calendar-aggregation/README.md) | Bangumi／TMDB 实网读取与筛选一致性；GHA 单测、构建及 API 24／34 界面验证结果见报告 |
| 2026-11-29 | [媒体库横排版本卡片](reports/2026-11-29-library-inline-versions/README.md) | 横排小卡／完整文件名；GHA：TV／手机构建、1,734 项 JVM、111 项 API 34 回归通过；lint 无新增错误。11-30 X20 瓜子剧集和电影实播、返回焦点通过，蜡笔电影两个版本均要求夸克登录 |
| 2026-11-29 | [R2 宣传片在线播放](reports/2026-11-29-promo-r2/README.md) | 公网自动播放、清晰度切换、移动尺寸、分段读取和完整文件哈希验证 |
| 2026-11-29 | [未合并与本地改动整合发布](reports/2026-11-29-unified-release/README.md) | 5.8.7+20261129.081144 单次正式发布；1,725 项 JVM、28 项网页、145 项 Android 通过，四 APK 与 OTA 校验通过 |
| 2026-11-29 | [FongMi 三项稳定性适配](reports/2026-11-29-fongmi-stability/README.md) | 网络排队超时、首页分类刷新和播放页重建；构建与设备覆盖以报告为准 |
| 2026-11-29 | [Exo／MPV 控制栏真实音浪](reports/2026-11-29-mpv-spectrum/README.md) | 新增 85% 不透明度与深浅主题前景色适配；TV Kotlin 编译、X20 原生 14 帧及上游 Canvas 对照通过。此前开关、播放与音频验证保留，范围和限制见报告 |
| 2026-11-29 | [X20 MPV 格式兼容与根因修复](reports/2026-11-29-mpv-format-compatibility/README.md) | Mali framebuffer 提交与 HLS 内容探测修复；52 项单测，两 ARM 各 43 项矩阵、20 次连续播放／跳播通过；保留旧缺陷及 ARM64 熄屏中断证据，X20 不替代 V55i |
| 2026-11-28 | [Trakt / Bangumi 手机扫码连接](reports/2026-11-28-bangumi-phone/README.md) | GHA：28 项网页、40 项专项与 1,389 项完整应用单测、24 项 API 34 检查及 Preview 构建通过；含 Trakt 官网授权／手机 Client ID，真实账号未覆盖 |
| 2026-11-28 | [MPV 海思偏色与卡顿](reports/2026-11-28-mpv-hisi-color/README.md) | NV21／裁剪修复、39 项回归及新版共存 APK 通过；X20 运动片段未复现持续欠载，4K 回退软解；两个 ARM 包配置入口通过；11-29 V55i 确认 720p 颜色正常，原 4K 未验收；退出超时与 HDR 实际 480p 分别追踪，HLS 误识别修正已由 GHA、44 单测与 X20 4 项设备回归通过，发布 `.6` 共存包 |
| 2026-11-28 | [WEX 自建源迁移与 X20 实测](reports/2026-11-28-wex-x20/README.md) | 16 个点播源、3 个电视直播源；Kazumi Android 10／API 9 与上游同步、MP4 并发及双向拖动、斗鱼直连对照、哔哩 4K 抽测及直播帧证据；18 处引用迁至 zhhshss、9 处解析地址替换；Wex 官方入口同步、旧 JAR 清理和 MyPan 分类验证；23 处 jsdmirror 引用、自建 JAR 改后缀与 X20 加载验证；不覆盖全部频道与 MPV |
| 2026-11-28 | [TV 播放器倍速工具栏](reports/2026-11-28-playback-speed/README.md) | GHA：Preview 构建、1,373 项单测与 API 34 六种布局／主题组合通过；含触摸、遥控确认和截图，未验证真实播放或实体电视 |
| 2026-11-28 | [R8 混淆对照构建](reports/2026-11-28-r8-comparison/README.md) | GHA／API34 启动与 X20 对照；WEX 自动弹幕停顿 6.65–6.68 秒降至 0.62–0.67 秒，修复 MPV JNI 混淆崩溃；源媒体 NXDOMAIN，未验证真实视频弹幕显示 |
| 2026-11-28 | [网页日志与图标对齐](reports/2026-11-28-web-logs/README.md) | GHA：18 项网页、10 项专项与 1,373 项完整应用单测、17 项 API34 回归及 Preview 构建通过；含真实 logcat → HTTP |
| 2026-11-27 | [X20 页面与真实续播性能](reports/2026-11-27-x20-performance/README.md) | 同签名 release 型包实机比较，覆盖冷启动、海报焦点、片库、搜索、日历和 MPV 续播 |
| 2026-11-24 | [日历账号、栏目筛选、媒体库提速与按钮居中合并发布](reports/2026-11-24-integrated-release/README.md) | 合并后 1656 项单测、API 24／34 日历与追剧各 23 项、API 34 首页／媒体库 88 项（首次 87，重跑通过）及推送页通过；按钮居中有修复前后截图；未在实体电视安装，海报墙界面回归未重跑 |
| 2026-11-22 | [媒体库选集与选源性能](reports/2026-11-22-media-library-performance/README.md) | 本机 274 项专项 JVM 与微基准（选源 17.1→3.9 ms、标题匹配 38.2→0.68 ms）；GitHub Actions 单测 1564 项、API 34 模拟器 88/88、lint 无新增错误，对照运行确认修改前每个片源被搜索两次；实体电视与真实片源未测 |
| 2026-11-22 | [首页栏目完整筛选](reports/2026-11-22-home-wall-filters/README.md) | 25 次真实 TMDB 请求通过；GHA 上 TV 变体 1,352 项单测、Debug／androidTest APK、lint 无新增错误、API 34 模拟器 11 项海报墙界面通过；未在实体设备安装 |
| 2026-11-22 | [追更日历账号与浅色模式](reports/2026-11-22-calendar-accounts-light/README.md) | 主题刷新信号宿主、账号对话框浅色／深色像素与焦点；API 24、34 各 23 项界面通过，API 24 焦点偶发丢失未定位；Bangumi 真实账号脚本对照（导入、一次追剧与搁置写入），修正写入请求被 415 拒绝等三处；应用内真实连接与 Trakt 未实测 |
| 2026-11-21 | [本地功能统一发布](reports/2026-11-21-all-local-release/README.md) | 1557 项全量 JVM、API24／34 日历追剧、API34 首页／媒体库与真实 Parcel 交接通过；lint 新增 Error 0、Warning 3，真实片源和实体电视范围保留 |
| 2026-11-21 | [桌面横幅与源弹窗联合发布](reports/2026-11-21-combined-release/README.md) | 同提交 1481 项单测、API24／34 横幅 4 项、API34 两尺寸 52 项回归通过；lint 零新增问题，实体电视与真实源限制保留 |
| 2026-11-21 | [连续集数与社区跳过](reports/2026-11-14-community-skip/README.md) | Vercel 东京与两端共享缓存部署、91 项中间层测试及真实搜索／图片缓存命中；此前客户端验证见报告，本次未构建 APK |
| 2026-11-20 | [追更日历悬浮日期栏](reports/2026-11-20-calendar-floating-dates/README.md) | 43 项专项 JVM、API 24／34 各 16 项交互与 18 张截图通过；同行布局及焦点反色验证，完整 lint 仍有 121 项既有错误 |
| 2026-11-19 | [aiwex 配置弹窗回归](reports/2026-11-19-aiwex-config-dialog/README.md) | 最终同代码提交：真实 Guard 双入口弹出与返回键关闭、52 项 Android 与 13 项集中 JVM 回归通过；仅安装独立 debug 包 |
| 2026-11-19 | [媒体库片源兼容性](reports/2026-11-19-library-source-compatibility/README.md) | 100源搜索／媒体对照、瓜子剧集与电影正片、126项回归通过；最终画质APK现场复测受下载限制 |
| 2026-11-19 | [媒体库首页大卡与新剧数据](reports/2026-11-19-library-home/README.md) | 首版 60 项变体检查；后续移除筛选／调整海报顺序的 20 项检查、Java 编译及新包校验通过；Android 界面／Preview／lint 未执行 |
| 2026-11-19 | [追更日历界面重排](reports/2026-11-19-calendar-redesign/README.md) | 43 项专项 JVM、API 24／34 各 16 项交互与 18 张截图通过；完整 lint 121 项既有错误，日历范围无新增 |
| 2026-11-18 | [TV 桌面横幅](reports/2026-11-18-launcher-banner/README.md) | API24/API34 标准桌面接口各2项、1481项单测及lint零新增问题；灵动桌面版本与实体电视待实测 |
| 2026-11-18 | [追更日历与媒体库追剧](reports/2026-11-18-airing-calendar/README.md) | 32 项专项 JUnit、API 24／34 各 12 项交互与 9 张截图通过；完整 lint 仍有 121 项工作区错误，改动范围无新增 |
| 2026-11-17 | [统一发布验证](reports/2026-11-17-unified-release/README.md) | 最终同提交 app 1190 与共享模块、API31 89 项、API34 44 次执行通过；lint 零新增 Error，实体电视与真实片源限制保留 |
| 2026-11-16 | [首页精选与模式选择](reports/2026-11-16-home-modes/README.md) | 39 项专项 JVM、23 项首页／模式／触摸与 1 项模式兼容回归通过；真实首页、下载与源扩展 ABI、lint 限制见报告 |
| 2026-11-16 | [媒体库详情对齐与原生稳定性](reports/2026-11-16-library-alignment-stability/README.md) | 详情/TLS 阶段 12 项单测、2 项离线、4 项交互、10 次详情及两组各 34 次连接／1536 个副本压力通过；分别运行于三个进程，旧失败和实体电视限制保留 |
| 2026-11-16 | [#119 MPV 重播、刷新与字幕返回](reports/2026-11-16-issue119-mpv/README.md) | 重播、连续刷新、EOF、Exo→MPV 与字幕 Surface 重建；记录最终提交及设备结果，保留历史失败和 MT5873／真实 Vulkan 的覆盖限制 |
| 2026-11-16 | [首页精选与模式选择](reports/2026-11-16-home-modes/README.md) | 39 项专项 JVM、24 项最终 Android 回归通过；保留初期焦点失败及修订证据，主包交付核验与 lint 限制见报告 |
| 2026-11-16 | [媒体库详情对齐与原生稳定性](reports/2026-11-16-library-alignment-stability/README.md) | 当前 12 项单测、2 项离线、4 项交互、十轮详情与两组证书压力有限回归通过；最终三张画面及完整下载校验通过，旧失败与硬件限制保留 |
| 2026-11-15 | [代理配置解析](reports/2026-11-15-proxy-parsing/README.md) | 基线 3 项失败、修复后 4 项 JVM 回归通过；Android 初始化与在线实测未完成 |
| 2026-11-15 | [Exo 声音与弹幕停顿](reports/2026-11-14-playback-stutter/README.md) | 最终1058项JUnit、36项Android及5组功能实播；三轮性能实验与撤回原因保留，MT5873实机未验证 |
| 2026-11-15 | [Issue #119 界面修复](reports/2026-11-15-issue119-ui/README.md) | 直播完整线路列表、TV 包触摸浏览位置与源配置弹窗；两种尺寸的 Android 窗口、焦点和表单回归 |
| 2026-11-15 | [Compose TV 媒体库详情重做](reports/2026-11-15-library-detail-redesign/README.md) | 46 项 JVM、48 项 Android 与 3 项既有方法复测通过；最终主包模拟器掉帧及原生退出保留，性能与稳定性验收未通过 |
| 2026-11-15 | [媒体库与全屏播放器打磨](reports/2026-11-15-library-polish/README.md) | aiwex 实播、海报尺寸、全屏选集、换源与遥控器回归；结果和限制见报告 |
| 2026-11-15 | [Instabox Android 安装与界面](reports/2026-11-15-instabox-android/README.md) | 现有 ARM64 APK 经实例 ARM 转译安装，首页、我的、设置与方向键返回通过；未验证最新工作树或片源播放 |
| 2026-11-15 | [直播线路与首页触摸滚动](reports/2026-11-15-live-lines-touch-scroll/README.md) | 1170 项应用单测、12 项模拟器 UI 与 TV／手机 APK 通过；实体设备及真实直播流未覆盖 |
| 2026-11-14 | [媒体库搜索与界面](reports/2026-11-14-library-search/README.md) | 搜索后台解析／关联、卡片回收、主题与滚动；本轮 Android 和 lint 结果见报告 |
| 2026-11-14 | [aiwex 实际配置](reports/2026-11-14-aiwex-live/README.md) | 用户指定在线配置的导入、Guard、搜索与返回；实测范围和架构限制见报告 |
| 2026-11-14 | [连续集数与社区跳过](reports/2026-11-14-community-skip/README.md) | Groq / Workers AI 两端部署、29 项历史中间层测试、82 项独立 PR JVM 测试及真实季集匹配；未构建新 APK 或电视实测 |
| 2026-11-01 | [社区片头片尾、播放与界面](reports/2026-11-01-community-skip/README.md) | 779 项单测、实际 Exo 区间跳转、99 源配置加载与设置截图；GHA 抽测源未返回内容，未验证本轮真实片源播放 |
| 2026-11-01 | [海报墙、推荐筛选、字幕与表单](reports/2026-11-01-tv-polish/README.md) | 实际 Android 筛选、字幕标签、长表单滚动提示；示例内容，不代表 ARM 实机性能 |
| 2026-10-31 | [流畅度与稳定性](reports/2026-10-31-responsiveness/README.md) | 离屏释放、晚到分页、解析取消与帧时间对比；纯 ARM 隔离包单独验证受保护来源 |
| 2026-10-06 | [同步、Kazumi 与最终安装](reports/2026-10-06-sync-kazumi/README.md) | Syncplay 实际 Exo、WebDAV Room 与坚果云并发、希番双引擎双集、WEX 和最终发布；保留双真机及外站限制 |
| 2026-10-06 | [Cloudflare ECH 补全](reports/2026-10-06-cloudflare-ech/README.md) | 目标没有自身 ECH 配置时的生产路径；区分 DNS 配置获取和真实加密握手 |
| 2026-10-06 | [DoH 崩溃与 WEX](reports/2026-10-06-doh/README.md) | 主线程切换崩溃、连接释放、旧源迁移；部分源故障没有恢复 |
| 2026-10-06 | [新旧源接口兼容](reports/2026-10-06-spider-compatibility/README.md) | Java/QuickJS/Python，含后续 CI5 旧源回归；Sorani 设备 TCP 超时、腾讯分类为空等限制保留 |
| 2026-10-06 | [源发布与 CDN](reports/2026-10-06-ciallo-publishing/README.md) | 新源加入 WEX、条件写入及 JAR 下载验证；不代表站点播放网络恢复 |
| 2026-10-06 | [Girigiri 加载与搜索](reports/2026-10-06-girigiri-loading/README.md) | 同设备初始化、缓存与分页测量；仅一轮样本，本轮未重新验证媒体解码 |
| 2026-10-06 | [Logo 轮廓](../ui-redesign/tmdb-logo/README.md) | 生产算法离线渲染、完整构建与安装；效果图不是设备详情页截图 |
| 2026-10-05 | [ECH 初版](reports/2026-10-05-ech/README.md) | 发布自身 ECH 配置的目标、共享客户端及认证代理；不包含后来的 CF 配置补全 |
| 2026-10-05 | [红果与 TV 播放](reports/2026-10-05-hongguo/README.md) | 源功能、Exo/MPV、字幕、预加载、暂停弹幕；长查询和模型下载失败仍明确保留 |

UI 历史验收见 [UI 改版](../ui-redesign/README.md)，复杂字幕等内核证据见 [播放器同步说明](../player-core-sync.md)。Cloudflare 优选和触屏研究位于 [研究目录](../research/README.md)，不计为完整验收通过。

每份导出报告的 JSON、文本证据与所需图片位于同目录。原 `SHA256SUMS` 是历史原件清单，可能包含未上传的 APK；整理后文件的哈希以 [导入清单](../archive/local-notes-20261006/IMPORTS.json)为准。私有配置、访问票据及原始私有日志没有复制进来。
