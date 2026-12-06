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
