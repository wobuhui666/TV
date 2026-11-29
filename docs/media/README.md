# 界面宣传素材

当前展示 **X20 实机宣传片 v3.0**：68 秒，原创排版、转场与合成配乐。应用画面取自 X20 上的正式共存版；三键导航栏在录制前隐藏，完整保留应用的 16:9 画面。

- [在线观看](https://ciallo0d000721.cc.cd/)：默认 1080p 静音播放，点「开启声音」听配乐；支持 4K 切换、拖动、全屏和下载。
- [4K60 MP4](https://ciallo0d000721.cc.cd/v3.0-x20/TV-JetStream-X20-4K60.mp4) · [1080p60 MP4](https://ciallo0d000721.cc.cd/v3.0-x20/TV-JetStream-X20-1080p60.mp4)
- [封面](TV-promo-cover-4k60.jpg) · [素材署名](CREDITS.md) · [制作工程](production/README.md) · [录制与发布验证](../testing/reports/2026-11-29-promo-x20/README.md)

原始录屏为 1920×1080 可变帧率。1080p60／4K60 指成片输出，4K 版本放大实录画面；不做运动插帧。画面代表录制时的界面和演示片库。

v2.1 模拟器版及更早的 60／90 秒版保留在[旧版宣传片归档](../archive/promotional-videos/README.md)。

## 播放页维护

静态源码位于 [player/](player/)。Cloudflare R2 桶 `tv-jetstream-promo` 绑定 `ciallo0d000721.cc.cd`，仅匹配该主机根路径的 URL Rewrite 将 `/` 映射到 `/index.html`。

发布时将 `player/` 内三个文件上传到桶根目录。当前视频与封面位于 `v3.0-x20/`；`v2.1/` 保留历史视频及独立播放页。MP4 使用 `video/mp4`、`Content-Disposition: inline`、faststart 和 Range。版本化媒体缓存一年，页面／CSS／JS 缓存五分钟。

凭据保存在仓库外。后续替换视频使用新目录，先验证媒体，再更新默认播放页。
