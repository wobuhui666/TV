# Issue #134：海思 MPV 偏色与卡顿排查

2026-11-28，初查基线 `4044b4c6b`，修复分支 `fix/issue134-mpv-hisi` 从
`10d60c80866af4b16c7905d1d61aa477b4167607` 创建。原生构建源码提交
`2fa70ab0de4287db8a2f5ab78a0977b1c88f4828`。其他预加载／UI 改动未带入测试分支。

结论：找到与现场蓝／橙颜色变化相符的 **NV21 被当作 NV12** 的格式映射冲突，
并用固定版本的 FFmpeg 原函数复现。补丁已由 GHA 完整重编两个 ARM ABI，
打入本分支原生库，并同步 Media3 的共享 FFmpeg。
**11-29 V55i 反馈 720p 颜色正常，日志确认海思 NV21 copy 解码；原 4K 颜色和卡顿仍未验收。
另发现偶发销毁超时和 HLS 误当 PNG；格式修正与退出／选轨诊断随 `.6` 发布。
最新 `.7` 已补齐 X20 Mali 黑屏和 HLS 内容识别根因修复，详见[格式回归报告](../2026-11-29-mpv-format-compatibility/README.md#根因修复)。**

## 现场证据

- 设备：issue 作者报告华为智慧屏 V55i，EXO 同片正常。
- [日志附件](https://github.com/wobuhui666/TV/issues/134#issuecomment-7240008778)：
  `OMX.hisi.video.decoder.hevc` 启动失败，最终为
  `hwdec=mediacodec-copy format=nv12 size=3840x2160`；
  `vo=gpu context=android`，Vulkan／gpu-next 关闭；
  BT.709／BT.1886，未检测到 Dolby Vision。
- [第一张照片](https://github.com/wobuhui666/TV/issues/134#issuecomment-7240054674)
  与[后补的“原图”](https://github.com/wobuhui666/TV/issues/134#issuecomment-7240136294)
  展示同一场景与字幕，分别呈橙／蓝色。结合日志分析，不把照片作为另一次未知播放而丢弃。
- [新增卡顿反馈](https://github.com/wobuhui666/TV/issues/134#issuecomment-7240067913)
  与日志中的反复 AudioTrack 欠载和音画失步一致。

日志中的播放地址、来源参数和完整现场照片保留在仓库外；此处只收录公开链接、
裁切后的屏幕对照及必要的格式信息。

## 格式映射冲突

公开海思 SDK `HiSTBLinuxV100R005C00SPC050` 的固定提交
`fd20f78ab02934e71474dbb1d933c6ec911b01c9`：

1. [omx_drv_ctx.c:466](https://github.com/JasonFreeLab/HiSTBLinuxV100R005C00SPC050/blob/fd20f78ab02934e71474dbb1d933c6ec911b01c9/source/msp/api/omx/omx_vdec/omx_vdec_v2.0/normal/omx_drv_ctx.c#L466)
   默认 `cfg_color_format = HI_DRV_PIX_FMT_NV21`。
2. [omx_vdec.c:3205](https://github.com/JasonFreeLab/HiSTBLinuxV100R005C00SPC050/blob/fd20f78ab02934e71474dbb1d933c6ec911b01c9/source/msp/api/omx/omx_vdec/omx_vdec_v2.0/normal/omx_vdec.c#L3205)
   在非 native buffer 输出下，把 NV21 报为 `OMX_QCOM_COLOR_FormatYVU420SemiPlanar`。
3. [OMX_IVCommon.h:121](https://github.com/JasonFreeLab/HiSTBLinuxV100R005C00SPC050/blob/fd20f78ab02934e71474dbb1d933c6ec911b01c9/source/msp/api/omx/include/OMX_IVCommon.h#L121)
   该值是 `0x7FA30C00`，十进制 `2141391872`。

初查参考 FFmpeg 头文件提交
`03d9533176e98bb9fbf569c1f34968e73e948dd9` 的
[mediacodecdec_common.c:196](https://github.com/FongMi/FFmpeg/blob/03d9533176e98bb9fbf569c1f34968e73e948dd9/libavcodec/mediacodecdec_common.c#L196)
把同一值命名为 `COLOR_QCOM_FormatYUV420SemiPlanar`，统一映射到 `AV_PIX_FMT_NV12`。
后续半平面复制函数直接保留源字节，没有 VU→UV 交换。
因此当上述海思格式出现时，V 被当成 U、U 被当成 V，画面保持完整但颜色改变。

NV12 的色度顺序是 UV，NV21 是 VU。它们字节数和行跨度相同，
只看 `nv12`、3840×2160、BT.709 并不能发现错误。
EXO 的 Surface 输出不经过 FFmpeg 这条字节缓冲映射，可解释其表现不同。

公开 SDK 并不等于 V55i 的实际固件；现有日志没有原始 `color-format`，
因此这是一处已复现的代码兼容冲突和现场问题的强候选，尚非 V55i 上的闭环证明。
随后从 Media3 的 `native-dependencies.properties` 找到原二进制的确切 FFmpeg 提交
`04482c8d13ac27b2a9fe93f5d388929eef8af5f4`，该版本也存在同一映射。最终补丁、
原函数回归和完整重编均使用此提交；MPV 本体与扩展 JNI 桥保持原二进制。

## 照片对照

![现场、色度交换示意与原图](chroma-comparison.jpg)

两张电视屏幕先作透视校正，再以 SIFT／RANSAC 对齐；408 个匹配中 363 个为内点。
在 462,091 个有效彩色像素上比较不同转换，统一使用一个亮度增益和偏移
补偿两次拍摄曝光差异。BT.709 的 U/V 交换平均通道误差约 15.5/255，
仅替换 BT.601／BT.709 矩阵约 63.5/255，RGB 红蓝交换约 19.2/255。
详情见 [photo-comparison.json](photo-comparison.json)。

这验证 U/V 交换与现场变化相符，不能单靠照片排除 RGB 通道错误、相机白平衡
或电视图像处理；照片也不是解码帧的像素级颜色标准。中间图是变换示意，
不是修复版 APK 的实拍。

## 初始化失败和卡顿

- 应用切 EXO→MPV 时先 `old.release()`，MPV 在有效 Surface 绑定后才 loadfile。
  现场日志没有支持“未绑定显示 Surface 就开始播放”的证据。
- `Both surface and native_window are NULL` 出现在直接硬解失败之后。
  MPV 的 copy 分支创建无 Surface 的 MediaCodec device；FFmpeg 的
  `hwcontext_mediacodec.c` 明确允许这种 dummy context，之后
  `mediacodec_surface.c` 会记录这行并继续走字节缓冲。
  该行本身不是显示 Surface 丢失的证明。
- copy 分支每帧把 MediaCodec 输出复制到 FFmpeg 帧，再由 GPU 使用。
  3840×2160 的 8 位 4:2:0 可见数据每帧约 11.9 MiB；
  若为 24 fps，仅可见帧数据就约 285 MiB/s，尚未计填充、读写双向流量和 GPU 传输。
  日志没有帧率和耗时，不能用这个估算认定欠载唯一原因。
- 海思直接硬解的 `start failed` 仍可能涉及驱动对 AImageReader 输出的支持、
  输出缓冲分配或资源条件。现有 X20 为 Unisoc，不能替代 V55i；
  日志的通用异常码没有给出厂商内部原因。

## 初查验证（完整重编前）

- 应用保留 H.264／HEVC 的 `Output MediaFormat changed to` 和
  `Output crop parameters`。原先 `all=warn` 加 Java 回调过滤丢弃了这些信息。
  现在仅对 `ffmpeg/video` 提升到 verbose，并用消息白名单收集配置事件，
  没有启用逐帧 debug／trace。
- [原生补丁](../../../../third_party/mpv/patches/ffmpeg-hisi-nv21.patch)
  仅针对无 Surface、解码器名以 `OMX.hisi.video.decoder.` 开头且
  `color-format=0x7fa30c00` 的情况返回 NV21。标准 NV12、其他厂商和直接 Surface
  输出保留原有映射；不增加每帧 CPU 交换／重拷贝。
- [回归脚本](../../../../third_party/mpv/verify_hisi_nv21.py)
  校验固定源文件 SHA-256，提取并编译原映射函数和半平面复制函数，
  以最小类型定义运行 AddressSanitizer／UndefinedBehaviorSanitizer 检查。
  补丁前 9/11 映射通过，两项海思 NV21 失败；补丁后 11/11 通过。
  源行填充、分片高度、非零缓冲偏移、左侧裁剪和 3 种目标行跨度均保持 VU 字节。
  [实际输出](native-mapping-regression.txt)。
- NDK r29、Android API 24：补丁后的 `mediacodecdec_common.o` 与
  `mediacodec_sw_buffer.o` 在 arm64-v8a 和 armeabi-v7a 均编译通过。
  这是对象编译，不是完整 FFmpeg 链接／打包。
- OpenJDK 21、JUnit 4.13.2：`MpvVideoPathTest` **7/7 通过**，
  覆盖格式事件准入和逐帧／无关消息排除。
- 尝试
  `:app:testLeanbackArm64_v8aDebugUnitTest --tests com.fongmi.android.tv.player.mpv.MpvVideoPathTest`：
  配好 SDK 后进入 Kotlin 编译，但编译 daemon 连接 EOF，回退编译未完成，
  已停止本次构建。**不记为 Gradle variant 通过**。
- 独立 ARM64 标准色条 probe APK 已在仓库外构建；X20 经 ADB 隧道传输／安装反复超时，
  没有安装成功或取得播放结果，不能报告设备色彩／性能验证通过。

原生源回归可重复运行：

```bash
python3 third_party/mpv/verify_hisi_nv21.py
```

## 首次完整重编与测试包

用户随后授权将修复编入 APK 并通过 GHA 发布专项共存测试版。

- [原生 GHA 46156228021](https://github.com/wobuhui666/TV/actions/runs/46156228021)：
  ARM64／ARMv7 均成功，保留原生产构建的 mbedTLS、dav1d、libxml2、ARIB 字幕和 AV3A 等特性。
- 新运行库 SHA-256：`4ac7c853a706851cdbd56363a9f3be481e4c00ebccf8ea7294959d67abb22eee`。
  每个源码压缩包、补丁、产物哈希见[构建清单](../../../../third_party/mpv/native-hisi-provenance.json)。
- 两 ABI 的七个 FFmpeg 库均保留原导出 ABI；全部带版本号的媒体符号可解析。
  扩展 JNI 的 23 个入口及 47 个媒体导入均通过检查。两个 codec 均包含实际编译的修正标记。
- 日志回归 10/10 通过；共享库同步、幂等、拒绝未知本地修改和符号链接的 4/4 测试通过。
- 原生补丁记录解码器名、原始格式和 Surface／copy 输出；Java 记录设备、App／内核版本、
  回退、音频缓冲容量及限频性能采样。常见凭据字段在独立日志入口亦进行脱敏。
- 测试 APK 使用独立包名 `com.wobuhui666.android.tv.mpv134`，桌面名“TV MPV 测试”。
  APK GHA 校验包名、签名、ABI 及实际打包的七个 FFmpeg 库哈希后才发布预发布附件。
  V55i 本身未连接本次构建环境，不能据此宣布颜色或性能已通过实机验证。

## 首次 GHA APK 发布与交付

[应用 GHA 46157742392](https://github.com/wobuhui666/TV/actions/runs/46157742392)
成功，构建提交 `02aaae3d1818f482723dcac7d541649991aa0ffd`：

- `:app:testLeanbackArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.player.mpv.*'`：
  **6 个测试类、33 项通过，0 失败／错误／跳过**，见 [gha-tests.json](gha-tests.json)。
- `:app:assembleLeanbackArm64_v8aRelease :app:assembleLeanbackArmeabi_v7aRelease` 成功。
- 版本 `5.8.7-mpv134.2`，两个 APK 的独立包名、桌面名称、正式签名、ABI 和
  七个共享 FFmpeg 库哈希全部检查通过；MPV 与扩展 JNI 二进制未被替换。
- [预发布页面](https://github.com/wobuhui666/TV/releases/tag/mpv134-test-46157742392-1)，
  [ARM64 APK](https://github.com/wobuhui666/TV/releases/download/mpv134-test-46157742392-1/TV-MPV134-arm64-v8a-coexist.apk)，
  [ARMv7 APK](https://github.com/wobuhui666/TV/releases/download/mpv134-test-46157742392-1/TV-MPV134-armeabi-v7a-coexist.apk)。
  已用不带 GitHub 认证的 curl 完整下载两个 APK，复核 SHA-256、签名、包名与库哈希。
- [构建校验清单](build-verification.json)记录文件大小、SHA-256、签名证书和源码提交。
- 已按用户授权在 [#134 留言](https://github.com/wobuhui666/TV/issues/134#issuecomment-7241420201)，
  包含直接下载地址、同片 MPV／EXO 颜色对照和日志导出步骤。等待 V55i 现场反馈。

首次 APK 工作流因测试名称的 Manifest 合并冲突失败，改为资源覆盖后通过。
随后为兼容本机 SDK 37 的不同证书输出格式补强了校验脚本；它没有改变 APK 源码，
因此已取消自动触发的重复构建，保留上述通过验证的交付包。

## 追加复查与修复

继续复查同一条播放路径，确认并修复以下问题：

- `mediacodec_sw_buffer.c` 的 4:2:0 半平面复制把顶部裁剪的亮度行数直接用作
  色度行数，可能读错颜色或越界；另外，左侧裁剪后按完整 stride 连续复制会越过
  最后一个色度行。固定版本原函数的两个合法裁剪输入分别复现 ASAN
  `stack-buffer-overflow`，补丁后均通过。裁剪补丁提交为 `0a9989556`。
  这两处属于已有缺陷，不是 NV21 格式补丁引入；尚不确定 V55i 片源是否触发。
- `MpvPlayer` 原先把总时长填入已缓存位置，造成缓存条看似已缓存整片。
  现使用 `demuxer-cache-duration` 估算前向缓存，拖动／新播放／属性不可用时清除旧值，
  已知片长时限制上界。新增六项单测覆盖有限／无效缓存、直播、跳转和溢出。
- 正常退出先 `stop()` 清除状态，随后 `release()` 无法记录最后一份性能快照。
  现于 stop、清空列表及 END_FILE 重置前采样，并记录进入／退出缓存等待。
  不依赖播放时钟继续前进才能发现缓存停顿。
- Media3 库同步允许从清单里已验证的上一版补丁升级，避免本地增量构建把旧补丁
  当成未知修改；仍在写入前拒绝未知库。同步回归现为五项。

[原生 GHA 46163185605](https://github.com/wobuhui666/TV/actions/runs/46163185605)
在 `0a9989556c0cae05bfb727661830f9fecfbe4dcd` 上重编两个 ABI，均成功。
新运行库 SHA-256 为
`1ae1a5e55e3e96e3047cf37d3c464852ee8c0ceb2922e59d063a575b07a47022`。
主机复核：11/11 格式映射、3/3 原有复制场景及 2/2 新裁剪场景通过
ASAN／UBSAN；两 ABI 的原导出符号、23 个 JNI 入口和 47 个媒体导入检查通过；
六项缓存单测和五项共享库同步测试通过。当前输出见
[native-mapping-regression.txt](native-mapping-regression.txt)。

### 新版 APK 与交付

[应用 GHA 46164248943](https://github.com/wobuhui666/TV/actions/runs/46164248943)
在提交 `ed0b9460fe9155c5e646239db6d408fe291cdfc0` 上成功：

- `:app:testLeanbackArm64_v8aDebugUnitTest --tests 'com.fongmi.android.tv.player.mpv.*'`：
  **7 个测试类、39 项通过，0 失败／错误／跳过**，见 [回归清单](review-gha-tests.json)。
- `:app:assembleLeanbackArm64_v8aRelease :app:assembleLeanbackArmeabi_v7aRelease`
  成功；版本为 `5.8.7-mpv134.4`，保留独立测试包名和原签名，可覆盖上一版测试包。
- [新版 ARM64 APK](https://github.com/wobuhui666/TV/releases/download/mpv134-test-46164248943-1/TV-MPV134-arm64-v8a-coexist.apk)、
  [新版 ARMv7 APK](https://github.com/wobuhui666/TV/releases/download/mpv134-test-46164248943-1/TV-MPV134-armeabi-v7a-coexist.apk)
  均以无认证请求完整下载，HTTP 200；本地再次核验大小、SHA-256、包名、版本、
  桌面名称、签名、ABI、七个 FFmpeg 库及 MPV／JNI 二进制。
  见 [新版构建校验清单](review-build-verification.json)。
- 已更新 [#134 原测试留言](https://github.com/wobuhui666/TV/issues/134#issuecomment-7241420201)
  的版本、直链和修复说明。首次版本的构建清单仍保留在上节，供追溯。

### ARM 设备补充验证

X20（Unisoc `ums512`、Android 10／API 29）使用独立原生测试程序，载入本次运行库，
以 OpenGL／`vo=gpu` 播放合成 HEVC 色条。每种模式约 10 秒，采集 TextureView
实际画面、解码路径和性能属性；测试程序音量为零。

| 请求模式 | 实际解码 | 首帧采样 | 渲染／解码掉帧 | 音频欠载次数 |
| --- | --- | --- | --- | --- |
| 720p copy 硬解 | `mediacodec-copy`／NV12 | 732 ms | 0／0 | 1 |
| 720p 软解 | `no`／YUV420P | 600 ms | 0／0 | 0 |
| 720p 直接硬解 | `mediacodec` | 761 ms | 0／0 | 0 |
| 4K copy 硬解 | 初始化失败，回退软解 | 895 ms | 0／0 | 1 |
| 4K 软解 | `no`／YUV420P | 816 ms | 0／0 | 1 |

首帧由 500 ms 定时采样判定，仅供本轮参考。720p copy 与软解的完整 RGB 截图逐字节
一致。直接硬解的图像与软解有差异；重新安装前版运行库进行同场景对照，确认前后两版
直接硬解截图也逐字节一致，差异并非此次裁剪补丁引入。

![新运行库的软解、copy 与直接硬解对照](device-color-bars.jpg)

[设备摘要](device-smoke-summary.json)记录运行库、测试 APK、源码与片段哈希，以及实际采样。
这是原生程序验证，未覆盖完整应用的缓存 UI 和停止日志；顶部／左侧裁剪仍只由主机回归覆盖。
X20 的 4K `OMX.sprd.hevc.decoder` 配置失败，故本轮没有取得 4K copy 硬解性能数据。
短色条、静音和掉帧计数不能证明真实片源长期流畅，也不能替代音频听感或 V55i 验证。
V55i 的偏色是否恢复、直接硬解启动失败和卡顿仍待现场反馈。

### 卡顿专项补查

重新统计原日志：在 `21:07:14.530–21:07:33.391` 的 **18.861 秒内有 26 次音频欠载**，
相邻告警间隔中位数 614 ms，并出现音画不同步告警。它发生在海思直接硬解失败、转入
4K copy 解码之后，但旧日志缺少缓存、帧率、码率、音频布局及阶段耗时，无法区分
供流不足、解码／复制阻塞或渲染负担。记录的播放地址是电视本机代理地址，不能在本环境
用该地址取得原片参数。

按运行库标识对应的 MPV
[`cca559b41`](https://github.com/FongMi/mpv/tree/cca559b41ceb0bb7731cf6ef2e1f33276cd30c42)
检查：[默认 `audio-buffer=0.2`](https://github.com/FongMi/mpv/blob/cca559b41ceb0bb7731cf6ef2e1f33276cd30c42/audio/out/ao.c#L150)；
[AudioTrack 请求缓冲限制为 75–150 ms](https://github.com/FongMi/mpv/blob/cca559b41ceb0bb7731cf6ef2e1f33276cd30c42/audio/out/ao_audiotrack.c#L739)，实际驱动容量
另行回读，软件缓冲取实际设备容量与配置值的较大者。应用已经预设 `profile=fast`，
但用户配置仍可能改变实际选项。FFmpeg copy 路径确实复制每帧完整图像；现有证据没有
证明把音频缓冲调大就能解决现场持续欠载。

使用同一修复运行库，在 X20 上新增 45 秒 **1920×1080、30 fps HEVC 运动画面**，
配 48 kHz 立体声 AAC；本地文件总码率约 768 kbit/s。每组运行约 30 秒，读取每 5 秒
的缓存／掉帧／欠载采样，统计进程 CPU 及 3 秒后的 TextureView 更新间隔。

| 模式 | 音频缓冲 | 稳定阶段进程 CPU¹ | 渲染／解码掉帧 | 欠载总数／5 秒后新增 | 画面更新 P95 |
| --- | --- | --- | --- | --- | --- |
| copy 硬解 | 200 ms | 32.4% | 0／0 | 1／0 | 35 ms |
| 直接硬解 | 200 ms | 26.2% | 0／0 | 1／0 | 35 ms |
| copy 硬解 | 500 ms | 35.2% | 0／0 | 0／0 | 35 ms |
| 软解 | 200 ms | 72.2% | 0／0 | 1／0 | 35 ms |
| 仅音频 | 200 ms | 1.4% | 不适用 | 1／0 | 不适用 |
| copy 硬解复测 | 200 ms | 34.0% | 0／0 | 1／0 | 35 ms |

¹ 约第 5–30 秒的进程 CPU 时间除以墙钟时间，100% 等价于占满一个 CPU 核；
不包含解码硬件／GPU 的总负载。原始时间序列、片段／测试程序哈希和边界见
[卡顿对照摘要](stutter-analysis.json)。这些短测没有复现持续欠载。500 ms 缓冲只在本轮
消除了启动阶段的单次告警，默认缓冲的仅音频测试也出现同类单次告警；不能把它和
V55i 的 26 次连续欠载等同，也不能据此修改所有设备的播放默认值。

源码还确认，内核内置 [`mediacodec_embed`](https://github.com/FongMi/mpv/blob/cca559b41ceb0bb7731cf6ef2e1f33276cd30c42/video/out/vo_mediacodec_embed.c#L71)
可直接向 Android Surface 输出，但该版本要求额外的 OSD Surface；
[本项目 JNI](../../../../third_party/mpv/bridge/render.cpp) 目前只绑定视频 Surface。直接改 `vo` 配置会因
缺少 OSD Surface 而初始化失败，接入这条路径需要同时处理字幕、Surface 生命周期和回退，
尚未验证它能解决 V55i 的问题。

本轮不覆盖完整应用 UI、网络／源代理、自定义配置、真实 4K copy 性能或长时负载。
下一份 V55i 新版日志应先关联欠载时的 `hwdec-current`、缓存时长／速度、
`paused-for-cache`、掉帧及 `avsync`：缓存耗尽与缓存充足但处理跟不上的后续排查路径不同。

## 点播配置入口反馈

反馈者在 [21:42 UTC](https://github.com/wobuhui666/TV/issues/134#issuecomment-7246218405)
表示“资源加不上”，随后补充[“按点播没反应”](https://github.com/wobuhui666/TV/issues/134#issuecomment-7246226302)。
这两条没有附照片或新日志，不能算偏色／卡顿测试结果。

在 X20／API 29 上从发布直链下载并安装同一 `5.8.7-mpv134.4`，设备端完整 SHA-256
与发布清单一致；实际验证完整应用，而非此前的原生播放 probe：

- ARM64 首次安装、空配置，从「我的 → 设置 → 来源」进入，遥控器确认、Enter 和
  触屏均打开点播 `ConfigDialog`；网页发送测试 URL 后，电视输入框更新，遥控器确认
  成功加载本地一站点配置，设置行显示测试配置名称。
- 使用同签名 ARMv7 包覆盖该测试应用，系统 `primaryCpuAbi=armeabi-v7a`；
  原测试配置保留，遥控器确认和长按均能打开配置框，再次推送并保存测试配置成功。
- “首页／历史”是点播行右侧的独立按钮。网页设置消息只填充已打开的配置弹窗，
  不会在弹窗缺失时自动打开或保存，故不能作为该无响应问题的绕过办法。

![点播按钮及配置弹窗，局域网地址和二维码已遮挡](config-entry-dialog.jpg)

[校验摘要](config-entry-verification.json)记录精确包哈希、设备、输入方式和限制。
X20 尚未复现报告者的无响应；ARMv7 是保留数据的覆盖测试，没有清空后重测。
本轮没有修改应用或发布新 APK。当时请求 V55i 停住时的完整画面、所装架构以及长按是否有
响应，以区分焦点、遥控器事件和弹窗问题；原播放问题仍未验收。
已在 [#134 回复](https://github.com/wobuhui666/TV/issues/134#issuecomment-7247364715)
附上已验证的操作路径和脱敏截图，并请求上述定位信息。

2026-11-29 00:30 UTC，反馈者回复[“可以了”](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248161449)，
未附新日志或画面。结合前文暂按配置入口阻塞解除记录，尚未确认偏色或卡顿是否改善，
也未查明入口此前无响应的原因。已[请其继续原片播放测试](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248177468)，
分别反馈颜色、卡顿并导出新版日志；issue 保持打开，自动监控继续运行。

## MPV 切换失败与 480p 新证据（2026-11-29）

[“没法切换 mpv”](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248218587)
之后，收到 [08:43:44 导出日志](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248326646)。
附件 SHA-256 为 `3b6000d901fb2d1f3b1d6e1a0d4698a353ee4ab165705c7e828259b410b1982a`；
完整文件仍放仓库外。设备标识 HUAWEI `HEGE-550B`／`honghu8xx`／API 29，
确认为 `5.8.7-mpv134.4` 独立测试包。下列时间沿用电视日志：

- 08:26:50 MPV 初始化成功；08:26:55 海思 H.264 直接硬解失败后使用 copy，
  明确记录 `color-format=0x7fa30c00 output=nv21`，解码尺寸 **852×480**。
  修正分支已在现场触发，但没有同帧颜色对照，不能据此验收颜色。
- 08:26:58 出现一次音频欠载；对应渲染掉帧 7、解码掉帧 0、缓存约 150.6 秒。
  仅短时 480p 数据，不能与原 4K 持续欠载直接比较，也不能说“卡顿已好”。
- 08:27:03 退出并开始异步销毁；08:27:08 记录 `destroy 超时, MPV 保持不可用`。
  后续八次 EXO→MPV 请求直到 08:37:02 均没有新 MPV 初始化。源码的
  `DESTROYING` 保护会使工厂继续选择 EXO，与现场一致；原日志不能区分卡在
  JNI 事件线程退出、MPV core 终止或其下游解码／网络资源释放。

X20 上实际安装同一 ARMv7 发布包，设置 EXO→MPV、HEVC 1080p 画面、播放中
MPV→EXO→MPV 均成功，销毁约 78 ms，未复现 V55i 超时。测试使用本任务合成的
HTTP 视频；前期未就绪的 HTTP 服务及不支持 Range 的夹具失败不算产品回归。
V55i 的超时保护不能直接清掉，否则旧 native 尚存时再 create 会破坏生命周期。
同一已发布 ARMv7 包又完成 4K MP4 和含 480p／4K 两档的合成 DASH 实播：
均输出 `3840×2160`，DASH 的低清条目排在前面仍自动选择 4K；X20 因硬解配置失败
回退软解，MP4 退出销毁约 73 ms。这覆盖完整应用的实际解码尺寸和默认选轨，
不代表 V55i 或 B 站账号／代理路径已验证，见[发布包验证摘要](engine-switch-verification.json)。
已[解释日志并提供系统“强行停止”后重开的临时恢复步骤](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248385727)。

### 清晰度异常仍单独跟进

此次选择的是 B 站“真彩 HDR”（请求档位 125），实际 H.264 480p 与所选档位不符。
原 4K 日志来自夸克线路；两份不是同源同片对照。对本次 `ep_id=836727`、
`avid=113367389834585`、`cid=26520061287` 做不带 Cookie 的接口读取：
`pgc/player/web/playurl` 请求 `qn=125` 返回 `quality=32`；`accept_quality` 仍含
125／120，但 `dash.video` 最高仅 852×480，另有 640×360；`x/player/playurl`
同样只提供这些视频，尽管其顶层 `quality=64`。因此应看实际 DASH 视频条目，
不能用档位名称或顶层 quality 作为真实分辨率。见[脱敏接口摘要](bili-quality-evidence.json)。

这复现了不经本应用也会发生的上游降档条件；没有读取 V55i 的真实播放清单或账号状态，
不能直接断定其现场原因。独立应用不继承原包登录数据，已请反馈者核对源账号状态，
不请求凭据。修复分支与起点的选轨逻辑相同，两个 ABI 的 libmpv 字节相同；
本轮 FFmpeg 补丁仅处理色度格式及裁剪，不改变源请求清晰度。新诊断将记录
可用视频轨的尺寸、编码、码率和选中状态，以区分“仅提供低清流”和“选错了已有高分轨”。

### V55i 720p 颜色确认及 HLS 误识别

随后收到 [08:57:34 新日志](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248547061)，
SHA-256 `aab8bd006b718a499d4b3dcc4fab414fa5a12c61729d2970b3e1b34bcf8962a0`，
以及[“颜色正常”反馈](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248549453)，
随后补充[“带不动4K”](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248559400)：

- 拼图线路实际 H.264 `1280×720`、30 fps、`mediacodec-copy`、NV21；海思直接硬解仍失败，
  修正分支触发。文件加载到停止约 8.8 秒，已记录采样中的欠载／掉帧为 0，实际媒体时钟
  只从约 816.29 到 819.42 秒，含加载定位等待，不能当作长时性能通过。
- 08:57:00 释放约 104 ms 完成；之后两次重新创建／释放也成功。本轮没有销毁超时，
  不能抹掉上一份日志中的超时证据，也不能称其已修复。
- 后面的“摆烂一线[4K]”在播放前明确传入 `format=application/x-mpegURL`，但 MPV
  未使用 `MediaItem` 的 MIME。FFmpeg 拒绝以不标准扩展名／响应 MIME 自动识别 HLS，
  随后 PNG 解码器报 `Invalid PNG signature 0x234558544D33550A`；该签名就是
  `#EXTM3U\n`。两次加载均失败，没有视频编码／尺寸，不能把这条当成 4K 验证。

已在 X20 的已发布 `.4` ARMv7 应用复现相同错误：HTTP `.php` 返回真正的 HLS 清单，
但响应头为 `image/png`。新增修正只对源明确声明的 HLS／DASH，通过 `loadfile`
的文件级 `demuxer=lavf`／`demuxer-lavf-format` 选项传递；无声明、普通 MP4 和未知 MIME
仍自动识别，不全局放宽扩展名或协议。换文件时选项应恢复，设备回归会检查 HLS 的真实
像素、媒体时钟及同一 native 实例随后播放 MP4。主机 `MpvLoadFileTest` 7 项通过。使用同一实际运行库和修正后的命令辅助函数，
独立 ARM64 probe 已在 X20 对上述错误 MIME 的 HLS 输出 `1920×1080` 直接硬解画面；
约 8 秒观察内有 136 次 Texture 更新，媒体时钟到 4.6 秒、掉帧为 0。该 probe 仅验证
原生命令有效；同一 probe 显式 DASH 格式也能在 480p／4K 清单中输出 3840×2160
（X20 回退软解，146 次 Texture 更新），见[原生命令摘要](manifest-format-native-probe.json)。
完整应用中格式传递和随后 MP4 的隔离仍由
下述 instrumentation 核验。

仅含诊断的 GHA `46209057778` 在新证据到达后取消（MPV 单测步骤已通过，未发布）；
新的 HLS 修正与诊断一起构建，避免交付中间版本。已[回复现场结果及待修复项](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248599955)。

### 新版格式修正和退出诊断交付

增加 native 销毁阶段 `wake-event-thread`、`join-event-thread`、`terminate-core`、
`complete`；进程级观察者只写日志，释放播放器后仍能导出。超时记录阶段／耗时，
再次选 MPV 不成功时提示稍后重试或到系统设置强行停止后重开；不更改销毁顺序、
解码策略或保护状态。另记录进程 ABI 和可用视频轨，避免只凭设备支持 ABI 推断实际包。
两个 ABI 桥已用固定 NDK r29 编译，23 JNI 入口／47 媒体导入校验通过，
`MpvVideoPathTest` 主机 JUnit 12 项通过。[GHA 46209969001](https://github.com/wobuhui666/TV/actions/runs/46209969001) 已全部通过，
源码 `912ae9ada51605c886b34c94622df3b37864aca8`，发布版 `5.8.7-mpv134.6`：

- TV ARM64 variant 的 MPV 单测 **7 类、44 项，0 失败／错误／跳过**，
  见 [JUnit 汇总](lifecycle-gha-tests.json)。两个 ARM Release 和独立 ARM64 Debug／
  instrumentation APK 均编译成功。
- 两个发布 APK 均通过签名、独立包名／桌面名、ABI、全部打包原生库校验；
  从公开直链不带 GitHub 认证再次完整下载，大小、SHA-256、签名和库字节均一致。
  见[新版构建清单](lifecycle-build-verification.json)。
- X20 ARM64 的 [MpvCacheLeaseTest](lifecycle-instrumentation.txt) **3/3 通过**，
  覆盖失败的第二次创建、重复 release、重新创建时每阶段日志恰好一次、模拟销毁超时
  后继续保留所有权／不可用状态，以及结束销毁后恢复。人为阻塞诊断回调只检查保护和
  诊断，不代表重现或修复海思驱动超时。
- [MpvManifestFormatTest](manifest-instrumentation.txt) **1/1 通过**：无格式声明时
  同一错误 MIME 的 HLS 失败，带 HLS 声明时真实 1080p 画面和媒体时钟通过，
  同一实例随后播放 MP4 仍能正确自动识别、输出画面。使用生产 PlaySpec／MediaItem／
  MpvPlayer，但宿主是 debug Activity；覆盖边界见[设备摘要](lifecycle-device-verification.json)。

[新版测试页](https://github.com/wobuhui666/TV/releases/tag/mpv134-test-46209969001-1)：
[ARM64 直链](https://github.com/wobuhui666/TV/releases/download/mpv134-test-46209969001-1/TV-MPV134-arm64-v8a-coexist.apk)、
[ARMv7 直链](https://github.com/wobuhui666/TV/releases/download/mpv134-test-46209969001-1/TV-MPV134-armeabi-v7a-coexist.apk)。
另将公开直链 ARMv7 `.6` 包覆盖安装到专用测试应用，系统确认 `armeabi-v7a`，
HEVC 1080p 直接硬解画面、进度推进和视频轨日志正常，退出约 8 ms 完成，四阶段日志齐全。

![发布 ARMv7 包的 1080p 实际画面](release-v6-v7-playback.jpg)

已更新 [#134 原测试留言](https://github.com/wobuhui666/TV/issues/134#issuecomment-7241420201)
的直链、结果边界和操作步骤，并[发送交付通知](https://github.com/wobuhui666/TV/issues/134#issuecomment-7248867757)。
本轮修复的是已复现的格式声明遗漏；退出超时只增强诊断和提示，V55i 的真实 4K
颜色、流畅度及偶发超时根因仍待新包现场日志。

后续 [X20 格式扩测](../2026-11-29-mpv-format-compatibility/README.md)在两个 ARM 架构
各覆盖 41 个场景，发现 10 位 HEVC 默认渲染黑画面、ARMv7 换流 GL 崩溃，以及图片
后缀清单的提前拒绝等边界。随后已修复 Mali framebuffer 提交与 HLS 内容探测，
`.7` 的 52 项单测、两架构各 43 项矩阵及各 20 次连续播放／跳播通过；签名 ARMv7
完整界面 4 项 MPV 实播通过。[最新测试版与直链](../2026-11-29-mpv-format-compatibility/README.md#测试包交付)
取代上述 `.6` 交付，旧记录保留。这些仍是 X20 结果，不代表 V55i 的原 4K 或偶发
销毁超时已解决。

## 下一次 V55i 验证

2026-11-28 补查现成实现：FFmpeg master
[`67240ca40f83`](https://github.com/FFmpeg/FFmpeg/blob/67240ca40f83da4a0160cce250bebb6adae4955c/libavcodec/mediacodecdec_common.c#L208)
和 FongMi `release-9.0-fongmi`
[`bdf17191d55d`](https://github.com/FongMi/FFmpeg/blob/bdf17191d55d78984ea742fe858fbf9b9aaa5775/libavcodec/mediacodecdec_common.c#L361)
均仍把该值映射为 NV12，没有海思 NV21 分支。可获取的 Aryan447 AAR 最新版本仍为
项目已使用的 v0.0.3。未找到可直接替换且明确修复该问题的成品库；
现成的 `swapuv` 滤镜可以先做可逆色彩对照，不必先重建原生库。

记录同片 MPV copy 解码的原始格式：若是 `2141391872`，则与候选补丁条件直接一致。
用原包／补丁包的同帧色彩或标准色条作对照，并确认 EXO 与标准 NV12 输出没有回归。
两个 ABI 的完整重编、共享库同步及 JNI 校验已完成；剩余重点是 V55i 现场颜色和性能对照。

若先在现有包做短时色彩对照，可临时在 MPV 配置末尾添加：

```ini
vf-add=lavfi=[format=pix_fmts=yuv420p,swapuv]
```

退出播放后重新进入，比较同一场景颜色，再删除该行恢复。这只验证 U/V 顺序，
不是长期性能修复；格式转换会增加复制开销，也会使本来正确的片源偏色。
主机 FFmpeg 已验证 NV12→planar→swapuv→swapuv→NV12 往返逐字节一致，
仓库自带 libavfilter 含 swapuv；**此配置尚未在 Android 包上验证**。
