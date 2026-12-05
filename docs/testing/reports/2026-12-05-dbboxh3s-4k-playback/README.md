# DBBOXH3S 的 4K 播放验证

2026-12-05 在 DBBOXH3S（Rockchip RK356x，Android 11／API 30）上使用 ARM64 签名包 `5.8.7+20261205.054321`。TV 提交为 `f14ac8c00268b64b83e6dfb37409250621b471f0`，Media3 基准为 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`。[GitHub Actions 构建](https://github.com/wobuhui666/TV/actions/runs/47485243449)

两套引擎都请求硬解，从片头打开盒子存储中的同一批 MP4。每个引擎使用独立文件名以隔离续播进度。应用诊断记录实际解码器、播放状态、缓冲和掉帧数据。盒子当时输出 1920×1080／60 Hz。

| 素材 | 规格 | 时长 |
| --- | --- | --- |
| H.264 | 3840×2160／60 fps，8 位 High Level 5.2，约 22.46 Mbit/s，AAC 立体声 | 24.28 秒 |
| HEVC | 3840×2160／24 fps，Main 10 Level 5，BT.2020／PQ，约 6.26 Mbit/s，无音轨 | 12.00 秒 |

## 实播结果

| 素材 | Exo | MPV |
| --- | --- | --- |
| 4K60 H.264 | FFmpeg 软解。退出时统计渲染 89 帧、丢弃 21 帧，观察期间未到达正常片尾。 | `OMX.rk.video_decoder.avc` 硬解并播到片尾。20.19 秒处累计输出掉帧 20、解码掉帧 0，音频欠载计数 2。 |
| 4K24 HEVC 10 位 PQ | FFmpeg 软解。退出时统计渲染 37 帧、丢弃 81 帧，最多连续丢弃 42 帧，观察期间未到达正常片尾。 | `OMX.rk.video_decoder.hevc` 硬解并播到片尾。5.20 和 10.25 秒处的输出和解码掉帧计数均为 0。 |

MPV 两段均在接近素材时长时正常结束，播放状态采样没有发现中途缓冲。第一轮 Exo 使用相同素材，也观察到软解和掉帧，两段分别记录 32 和 138 帧丢弃。第一轮 MPV 继承了续播位置，本表采用独立文件名的复测。

MPV 掉帧取自播放中的最后一次采样，片尾事件不再提供帧计数。盒子未提供可用的视频呈现时间戳，本次未测 HDMI 逐帧输出、HDR 显示效果或音频听感。测试覆盖两段短的本地素材。完成后恢复 Exo 为默认播放引擎并关闭临时诊断记录。

## Exo 选中软解的原因

- H.264 的 Rockchip 解码器对 High 申报到 Level 5.1，并申报 4K30 性能点。素材的 High Level 5.2 无法通过 Media3 的 profile／level 检查，4K60 也没有受覆盖的性能点。
- HEVC 的 Rockchip 解码器申报了 Main 10 和 4K60 性能点。Media3 将 Main 10 的 PQ 轨识别为 `HEVCProfileMain10HDR10`，盒子返回的 profile 列表里缺少该项。两段在 Media3 中均由 FFmpeg 视频渲染器接手。同时，Android 对两个测试格式的 `CodecCapabilities.isFormatSupported` 均返回 `false`。

能力数据用 Android `MediaCodecList` 在盒子上读取。Media3 需要平台解码器通过上述检查，才会优先将轨道交给 MediaCodec。MPV 对同样的轨道实际使用了这两个 Rockchip 解码器。

## Exo 兼容修复复测

`238b61439e` 在 DBBOXH3S 的 Android 11 固件上，为上述 UHD AVC High 5.2 与 HEVC HDR10 格式优先尝试对应的 Rockchip 硬解。规则只处理平台渲染器报告超出能力的非 DRM 轨道。手动软解、视频软解优先和隧道播放使用原有路径，硬解报错仍由已有视频轨回退逻辑处理。

安装了 `5.8.7+20261205.100906` 的 ARM64 同签名主包，并核对安装后 APK 的 SHA-256。使用独立文件名从片头重新测试相同两段素材。[签名构建](https://github.com/wobuhui666/TV/actions/runs/47507851013)

| Exo 复测 | 实际解码器 | 渲染／丢弃 | 结果 |
| --- | --- | --- | --- |
| 4K60 H.264 | `OMX.rk.video_decoder.avc` | 1,454／0 | 正常播到片尾 |
| 4K24 HEVC 10 位 PQ | `OMX.rk.video_decoder.hevc` | 272／16 | 正常播到片尾。全屏后取得 7.45 秒的画面呈现时间戳，最大间隔约 80 毫秒 |
| 4K24 HEVC 10 位 PQ，保持播放窗口 | `OMX.rk.video_decoder.hevc` | 288／0 | 正常播到片尾 |

HDR 的两轮分别在播放中切到全屏和保持播放窗口。保持窗口的复测没有出现掉帧，切换全屏一轮的 16 帧丢弃原因尚未单独定位。完成后关闭临时诊断记录。

TV ARM64 Debug 的 `:app:testLeanbackArm64_v8aDebugUnitTest` 通过 8 项专项 JUnit，覆盖格式白名单、设备范围及已有音视频单轨回退。真机复测均未触发硬解错误，因此自动回退由 JUnit 覆盖。

## 通用 HDR10 能力漏报策略

`c8677d8b18` 保留 DBBOXH3S 的 4K 例外并优先命中已验证的规则。通用试播覆盖 Android 10 及以上、默认显示设备申报 HDR10、使用 Exo 硬解的非加密直连 MP4／MKV／MOV。只有平台判定超出能力、首选解码器是硬件、缺少 HDR10 档次，同时已申报足够的 Main 10 档次、尺寸、帧率及已知码率时才试播。解码器接收原视频格式和色彩信息。

试播在实际播放阶段检查视频输入和持续出帧。暂停、跳播、显示表面变化和缓冲不足会重置观察窗口。硬解错误或持续输出不足沿已有视频单轨回退从当前进度恢复。成功规格按固件、解码器和视频参数保存在本机，再次播放仍检查出帧。失败规格在 24 小时内使用常规选解码逻辑。

新增对照素材从前述 HDR 片段转码到 1920×1080、24 fps、HEVC Main 10 Level 4.1 PQ，时长 12 秒。盒子通过 `MediaCodecList` 返回该尺寸和帧率受支持，同时缺少 HDR10 profile。安装通用包前，用 `5.8.7+20261205.100906` 从片头测得 FFmpeg 软解，渲染 68 帧、丢弃 83 帧。

安装 ARM64 签名主包 `5.8.7+20261205.130435` 后，核对安装包 SHA-256 为 `a90486957f0a25ae6808bcb123c5d77d4cf5860ce120ca56e840217d7128d2af`。保持播放窗口，从片头连续播放以下五次。[签名构建](https://github.com/wobuhui666/TV/actions/runs/47522968189)

| 复测 | 解码器 | 渲染／丢弃 | 片尾 |
| --- | --- | --- | --- |
| 1080p24 HEVC 10 位 PQ，首次 | `OMX.rk.video_decoder.hevc` | 288／0 | 正常结束 |
| 1080p24 HEVC 10 位 PQ，同一素材的新文件名 | `OMX.rk.video_decoder.hevc` | 288／0 | 正常结束 |
| 4K60 H.264 High 5.2 | `OMX.rk.video_decoder.avc` | 1,454／0 | 正常结束 |
| 4K24 HEVC 10 位 PQ | `OMX.rk.video_decoder.hevc` | 288／0 | 正常结束 |
| 普通 H.264 160×90／15 fps | `OMX.rk.video_decoder.avc` | 150／0 | 正常结束 |

首次 1080p HDR10 记录 `hdr10TrialVerified cached=false`，第二次记录 `cached=true`。两次 4K 使用既有机型适配。TV ARM64 Debug 的 `:app:testLeanbackArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.player.exo.*'` 通过 70 项 Exo 测试。试播失败和播放中断边界由单测覆盖，实机覆盖当前盒子的成功路径和常规解码回归。实机输出为 1080p60，诊断记录已关闭。
