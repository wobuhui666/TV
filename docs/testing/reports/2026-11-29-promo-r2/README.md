# R2 宣传片在线播放验证

入口：https://ciallo0d000721.cc.cd/ 。宣传片为 `v2.1-apple` 的 64 秒版本，1080p60 与 4K60 原文件直接上传 R2；公开播放器源码在 [docs/media/player](../../../media/player/)。

验证基于 `b418f09a541dcb9c7a681d7e2d9ec7dc62c47dcc` 加本轮播放器与文档修改，[源码 SHA-256](source-sha256.json)固定实际文件。环境：Ubuntu、Python 3.12、Playwright Chromium；公网 HTTPS，Cloudflare R2 APAC，域名所有权与 SSL 均为 active。

| 检查 | 结果 |
| --- | --- |
| 首页与 HTTPS | 根路径重写到 `index.html`，返回 HTML；HTTP 跳转 HTTPS |
| 默认播放 | 1080p60 自动静音播放，视频时钟推进；点击开启声音成功 |
| 画质切换 | 暂停在 20 秒切至 4K 保持位置和暂停状态；播放中切回 1080p 保持进度及声音状态 |
| 窄屏 | 320／375／768 像素宽度无水平溢出；移动触摸模拟中自动播放与开启声音通过 |
| 播放失败 | 阻断媒体请求后显示失败提示并保留 MP4 入口；修复了初始 `<source>` 错误不向 `<video>` 冒泡时没有提示的问题 |
| 视频分段读取 | 两个 MP4 分别校验头部、中间和尾部，共 6 次 HTTP 206；Content-Range 与原文件字节一致，MIME 为 video/mp4、Disposition 为 inline |
| 完整文件 | 两视频、封面、CSS、JS 完整下载 SHA-256 与上传内容一致；HTML 去除账户原有 Cloudflare Analytics 自动注入后与源码一致 |
| 文件格式 | 两 MP4 均为 H.264／AAC、64 秒、60 fps，moov 位于 mdat 前，支持渐进播放 |

[浏览器结果](public-browser-verification.json) · [手机与错误处理](mobile-error-verification.json) · [分段读取](public-range-verification.json) · [完整下载校验](public-hash-verification.json)。

本机服务器不支持 Range，最初本地 seek 校验不能代表正式播放；最终使用 R2 公网服务验证。刚启用根域名时，Cloudflare／Google 公共 DNS 均返回有效地址，本机构建机上游 DNS 曾保留创建前的空记录。最终复测在请求进程中采用公共 DNS 返回地址，保留原域名、SNI 与 TLS 校验；此前普通解析下也已完成一次浏览器播放。未修改系统 DNS 配置。

移动验证为 Chromium 触摸模拟，未在实体 iPhone／Android 浏览器上复测。自动播放受浏览器策略影响，受限时显示播放按钮；自动播放默认静音，需要用户操作后开启声音。

![桌面播放页](desktop-public.png)

![手机尺寸播放页](mobile-public.png)
