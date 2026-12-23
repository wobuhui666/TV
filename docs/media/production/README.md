# X20 实机宣传片制作

当前工程包含两支独立成片。`src/video.tsx` 是 68 秒的 v3.0 线性叙事，`src/orbit.tsx` 是本次新增的 64 秒 Orbit 版。Orbit 版用轨道节点、分屏卡片和连续动势串起发现、详情、播放、追更与深浅主题，保留 X20 上未修改的正式共存版画面。

两支成片都使用 1920×1080 逻辑画布和 60 fps 合成。原始录屏为 1920×1080 可变帧率；4K 输出放大实录画面，不做运动插帧。

## 复现

使用 Node.js 22、Python 3.12、NumPy 和 FFmpeg。媒体、字体和生成文件位于被忽略的 `public/`、`out/`，不要提交到源码目录。

```sh
npm ci
python3 scripts/fetch_assets.py
npm run check
npm run render
# Orbit 版的本机预览
npm run render:orbit
# 4K 输出
npx remotion render src/index.ts JetStream out/TV-JetStream-X20-4K60.mp4 --scale=2 --codec=h264 --crf=16 --pixel-format=yuv420p --color-space=bt709
```

`scripts/fetch_assets.py` 根据 `assets.json` 下载并校验制作素材包。包内只包含审查后的应用镜头、字体及配乐。原始录屏、设备状态和部署凭据保存在仓库外。

配乐可重新生成；成片采用约 -16 LUFS、真峰值低于 -1.5 dBTP 的立体声母带：

```sh
python3 scripts/score.py score-unmastered.wav
ffmpeg -i score-unmastered.wav -af loudnorm=I=-16:TP=-1.5:LRA=9 -ar 48000 public/score.wav
```

[v3.0 渲染工作流](../../../.github/workflows/promo-x20-render.yml)与 [Orbit 渲染工作流](../../../.github/workflows/promo-x20-orbit-render.yml)均分八段生成 4K 视频，合并后输出 1080p，并验证完整解码；不构建或发布 APK。最终文件通过 R2 发布，见[媒体入口](../README.md)。

## 录制约定

- 使用正式签名 APK，以独立共存包安装；不改已有应用的数据。
- 横屏 1920×1080，`immersive.full` 隐藏系统栏，检查 `NavigationBar0` 的 `shown=false`。
- 仅录应用，使用自建演示片库和公开影片；TMDB 请求通过临时转发读取真实响应。
- 等待图片加载，逐镜头检查两侧和底边；设置、键盘、配置地址和系统桌面不进入制作素材包。
- 录制后恢复分辨率、密度、旋转、超时和沉浸设置，卸载此次新装的共存包，清理临时文件及 ADB 映射。

日历段使用实录中的完整画面定格；播放段剪掉原演示电影的黑场转场。两者不重绘应用界面。

v3.0 各段时长为开场 8 秒、片库 9 秒、详情 8 秒、播放 11 秒、日历 8 秒、外观 8 秒、片尾 16 秒。Orbit 版依次为开场 6 秒、发现 8 秒、详情 8 秒、播放 12 秒、追更 8 秒、主题 7 秒、片库轨道 7 秒、片尾 8 秒。素材许可见[署名](../CREDITS.md)。
