# 界面宣传素材

中英文 README 展示 **Apple 风格宣传片 v2.1**：64 秒，3840×2160，60 fps，H.264／AAC。界面由 GitHub Actions Android 模拟器实录，放慢动画后加速还原并取真实帧，不做运动插帧；画面代表录制时的版本。

- [在线观看](https://ciallo0d000721.cc.cd/)：默认 1080p 静音播放，点「开启声音」听配乐；支持切换 4K、拖动进度、全屏和下载。
- [4K60 MP4](https://ciallo0d000721.cc.cd/v2.1/TV-JetStream-Promo-4K60.mp4) · [1080p60 MP4](https://ciallo0d000721.cc.cd/v2.1/TV-JetStream-Promo-1080p60.mp4) · [GitHub 备用下载](https://github.com/5q68fs6b86-netizen/TV-JetStream-Promo/releases/tag/v2.1-apple)
- [封面](TV-promo-cover-4k60.jpg) · [素材来源与署名](CREDITS.md) · [制作工程](https://github.com/5q68fs6b86-netizen/TV-JetStream-Promo)

此前的 60 秒在线版、90 秒本地版及其封面、分镜、署名和校验文件统一保存在[旧版宣传片归档](../archive/promotional-videos/README.md)。

## 播放页维护

静态源码位于 [player/](player/)。Cloudflare R2 桶 `tv-jetstream-promo` 绑定根域名 `ciallo0d000721.cc.cd`，仅匹配该主机根路径的 URL Rewrite 将 `/` 映射到 `/index.html`。没有应用服务器或 Worker。

发布时将 `player/` 内三个文件上传到桶根目录；原始视频和封面放在 `v2.1/`，文件名与 GitHub 发布资产一致。MP4 使用 `Content-Type: video/mp4` 和 `Content-Disposition: inline`，保留 faststart 和 Range 请求。版本化媒体缓存一年，页面／CSS／JS 缓存五分钟；后续替换视频应使用新版本目录。

部署凭据放在仓库外的临时配置或环境变量中。公开域名的自动播放、切换、拖动及文件校验见[验证记录](../testing/reports/2026-11-29-promo-r2/README.md)。
