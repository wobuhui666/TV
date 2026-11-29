# X20 宣传片录制与发布验证

录制日期：2026-11-29。应用源码：`67070433983093db5450db3437590673c992bd67`；正式版本：`5.8.7+20261129.081144`，versionCode `219103104`。制作工程：`8ac566443b9c9ade7968ae6aaa1e6bc7d2d93f55`。

使用正式 ARM64 共存版，APK SHA-256：`d09c405a7c36bdbe187b28edf8e2cf37e5ca0656fbc692b9fdc45f32edaa27ae`。本次仅制作和发布宣传片，没有新增应用发行版。

## 实机与素材

X20，Unisoc `ums512_1h10`，Android 10／API 29。录制时横屏 1920×1080、density 320，`policy_control=immersive.full=com.wobuhui666.android.tv`；检查 `NavigationBar0` 的 `shown=false`、`isVisible=false`。画面不裁掉应用边缘；片中的圆角和透视由合成工程添加。

| 镜头 | 原始时长 | 原始平均帧率 | 处理 |
| --- | --- | --- | --- |
| 首页 | 16.401 秒 | 21.28 | 原速实录 |
| 片库 | 16.062 秒 | 14.32 | 原速实录 |
| 详情 | 15.245 秒 | 16.79 | 原速实录 |
| 播放 | 18.946 秒 | 48.93 | 拼接 0–1.6 秒、6.5 秒至结尾，去掉演示电影自身的黑场 |
| 日历 | 14.156 秒 | 17.02 | 使用 0.6 秒处的完整实录画面定格 |
| 深色／浅色 | 13.162／13.197 秒 | 12.46／12.73 | 相同片库位置的两段实录 |

原始帧率为可变帧率。成片 60 fps 用于排版、转场和时间轴，重复真实录屏帧，不进行运动插帧。4K 输出放大 1080p 实录，不代表原生 4K60 采集。

日历中后续出现部分占位图，因此只使用图像完整的实录帧；没有重绘或补造界面。首页与日历读取真实 TMDB 响应，临时代理仅解决设备网络通路。演示影片 Sintel 先放入此次新装应用的专用目录，播放后再录制；没有在合成阶段用电影文件替换播放器画面。

完整素材哈希、时间与探测数据见 [capture-provenance.json](capture-provenance.json)。制作素材包校验见 [assets.json](../../../media/production/assets.json)。原始录屏、失败试拍和私人运行日志存放在仓库外。

## 设备恢复

录制后卸载此次新装的共存包，移除其专用演示文件与 `/data/local/tmp/tv-promo-x20/`。恢复物理分辨率 1200×1920、原覆盖密度 275、自动旋转 1、用户旋转 0、息屏超时 300000 ms；删除临时沉浸设置，移除此次 ADB 转发／反向转发，并熄屏。恢复值已读回核对。

## 验证记录

- TypeScript、播放器 JavaScript 与工作流 YAML 检查通过。
- 每个使用镜头均检查画面边缘，没有 Android 返回／主页／最近任务三键。
- 分镜预览检查标题、卡片、播放控制、主题对照和片尾，修正播放画面与下方标题的间距。片尾仅保留品牌和署名，不显示播放站点域名。
- [最终分段渲染](https://github.com/wobuhui666/TV/actions/runs/46257981930)：七段成功；第 6 段两次触发字体等待超时，复用[上一轮成功产物](https://github.com/wobuhui666/TV/actions/runs/46256951890)的同一段。两轮源码差异仅为 Intro 的片头品牌淡出，第 6 段（3060–3569 帧）内容一致。合并后重新生成两种清晰度；各段来源与哈希见 [render-parts.json](render-parts.json)。
- 制作工程改为组件生命周期内等待字体，避免模块级等待句柄残留；在曾失败的第 3510 帧重新渲染预览通过。工作流保留手动触发。

音频母带复测：约 -15.75 LUFS，真峰值 -2.25 dBTP。两种输出均为 68 秒、4080 帧、AAC 48 kHz 双声道，moov 位于 mdat 前，可边下边播。

最终两份文件均完整解码通过，无解码错误；[输出规格与 SHA-256](final-specs.json)、[校验清单](SHA256SUMS.txt)。片尾抽帧再次确认无播放域名：

![片尾](ending.jpg)

[公开播放页](https://ciallo0d000721.cc.cd/)已经切换为 v3.0。Chromium 实播通过：默认 1080p 静音自动播放、开启声音、暂停时在 20 秒切到 4K 并保留暂停状态、播放中切回 1080p、零音量恢复声音；320／375／768 px 布局无水平溢出，页面 JavaScript 错误为零。

公开下载的两份 MP4、封面、CSS 和 JavaScript 与本地 SHA-256 一致；HTML 剔除 Cloudflare 原有自动注入的统计脚本后与源码一致。两份 MP4 均返回 `video/mp4`、`Content-Disposition: inline` 和 HTTP 206，抽取区间内容与本地一致。

- [浏览器结果](public-browser-verification.json) · [实际解码与 30／65 秒跳转](public-decoded-frame-verification.json) · [下载校验](public-hash-verification.json) · [Range 校验](public-range-verification.json)
- [桌面截图](desktop-public.png) · [手机截图](mobile-public.png) · [设备恢复读回值](device-restored.json)

验证从当前云端网络进行。因本机 DNS 曾保留旧缓存，浏览器验证使用公共 DNS 返回的 Cloudflare IP，保持原域名、TLS 验证和 SNI；未修改系统 DNS。未覆盖所有浏览器、地区网络或每种终端解码能力。
