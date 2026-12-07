# 媒体库搜索站源横排验证

测试代码为 `7e52e39317c5a80e7993183470f7d05fd75a5ca4`。GitHub Actions 使用 JDK 21 构建签名的 ARM64 release 测试包，应用 ID 为 `com.fongmi.android.tv.perf`。安装前核对包名、签名和 SHA-256，传到电视后再次核对 APK 散列。[构建产物](https://github.com/wobuhui666/TV/actions/runs/47588234728/artifacts/15961811427)

APK SHA-256 为 `983f48ed5c827e83abd66c365ec792fb06c0805528a65c6de5b794effd1c6a00`。

## 真机

在 DBBOXH3S（Android 11／API 30，ARM64，1920×1080）用现有 aiwex 配置搜《庆余年》。按下从 TMDB 海报进入站源条，右移选「观影┃4K」，补充区显示第一季和第二季两张海报。向下进入海报，向右到第二季并确认，目录返回夸克、百度、迅雷和光鸭网盘。返回后，选中的站源和第二季海报焦点均恢复，再向上选择「全部」可切回分组结果。

![真机选中观影后聚焦第二季海报](screenshots/guanying-season-two-arm64.png)

切回「全部」后向下翻，遥控器切换两排海报时，站源标签距结果区上沿保持 16 px。真机验证覆盖搜索、站源筛选、固定位置和目录入口。

![真机向下浏览全部片源时固定站源条](screenshots/all-sources-pinned-arm64.png)

## GitHub Actions

API 34 模拟器通过首页和媒体库 104 项回归、目录和来源弹窗 11 项回归。TV 预览包编译和 JVM 单测通过。站源切换用例核对焦点和纵向位置，迟到的 TMDB 响应合并后仍停在原海报。切站复用已返回的结果，请求记录保持一致。目录用例核对原始站源 ID、返回焦点和显式账号操作。[回归](https://github.com/wobuhui666/TV/actions/runs/47588234795) · [截图与结果](https://github.com/wobuhui666/TV/actions/runs/47588234795/artifacts/15961798903)

| 深色 | 浅色 |
| --- | --- |
| ![深色站源条](screenshots/library-search-source-bar-dark.png) | ![浅色站源条](screenshots/library-search-source-bar-light.png) |

首轮发现 TMDB 首排按上会跳到下方站源条，滚动用例也在卡片回收时失败。第二轮焦点正确，迟到结果使海报位置偏移 10 px。最终修正后，站源切换、焦点和滚动位置用例均通过。[首轮回归](https://github.com/wobuhui666/TV/actions/runs/47584990883) · [第二轮回归](https://github.com/wobuhui666/TV/actions/runs/47586710588)

## TMDB 在线接口

基于整合提交 `41e5b02ceb`，在本地主机使用应用的 `search/multi` 路径和中文语言参数访问 TMDB。2026-12-06 查询《庆余年》第一页得到 4 条剧集。《Dune》第一页有 8 条电影和 4 条剧集，第二页有 3 条电影，两页也包含人物条目。结果记录覆盖在线响应的媒体类型和分页。电视端呈现、焦点和目录操作由上述界面回归和真机测试覆盖。

## 初始焦点与进入位置

本轮基于 `db9f08f32b22a162c41b07b169fd86508b900fda` 的未提交改动，使用 JDK 21、SDK 37.0、固定 Media3 `342f659` 构建。在 X20（Android 10／API 29，ARM64）运行独立包 `com.fongmi.android.tv.searchfocus.preview`，使用离线 TMDB、片源和图片夹具。[源码摘要、APK 摘要和用例结果](initial-focus-results.json)

最终 8 项界面回归全部通过：片源先返回时保持初始定位待完成，TMDB 返回后聚焦首张海报并对齐顶部；空结果和错误响应均能聚焦已有片源卡片。用户先浏览补充区时，迟到作品保留原焦点和纵向位置。首排按上、站源切换、目录与账号操作、返回恢复和深浅主题也通过。首次回归为 7／8，发现首张作品虽已聚焦，顶部仍从 16 px 滚到 −221 px；停止首次焦点恢复时的自动滚动并重新对齐后，复测为 8／8。

| 片源已返回，TMDB 等待中 | TMDB 返回后的初始焦点 |
| --- | --- |
| ![等待 TMDB 的片源结果](screenshots/library-search-before-catalog-focus-x20.png) | ![首张 TMDB 海报聚焦并对齐顶部](screenshots/library-search-initial-catalog-focus-x20.png) |

执行的 Gradle 任务为 `:app:testLeanbackArm64_v8aPreviewUnitTest`、`:app:assembleLeanbackArm64_v8aPreview` 和 `:app:assembleLeanbackArm64_v8aPreviewAndroidTest`，使用 `-PtvPreview`；独立包构建另加 `-PtvApplicationId=com.fongmi.android.tv.searchfocus`。本机约 2 GB 内存，采用单进程 Kotlin 编译、单 worker、SDK minor API init 脚本并分开构建。应用与测试 APK 构建成功，安装前校验文件摘要。已有 Preview 签名不同，因此保留原包及数据，用独立包验证。

搜索相关 41 项 JVM 单测通过；全量 1,484 项中 1,483 项通过，`UpdateDownloaderTest.localFinalizationFailureDoesNotRetryAnotherSourceEvenWithoutHash` 失败，未抛出预期的 `IOException`。本轮界面覆盖仅限 X20 API 29 的离线夹具，未重跑 API 24／34、lint 或在线片源性能测试。
