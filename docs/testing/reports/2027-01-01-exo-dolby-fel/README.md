# Exo Dolby Vision Profile 7 FEL 验证

2027-01-01 验证 `09a49e25fb16b6eae6b78235b6e3eee01764397f`，源码树为 `f74f3410603919ec09185a31e5ddef4f9c8106c3`，Media3 基准为 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`。构建、样片生成、单测和模拟器测试在 GitHub Actions 上执行，另在 DBBOXH3S 真机上实播。TV 与手机均为独立 Debug 包，包名为 `com.fongmi.android.tv.agent`。

**已验证双层 HEVC 拆分后每一帧内容一致，增强层残差会改变合成画面。** 两项验证分开执行。DBBOXH3S 实播 1080p 和 4K 的 P7 样片时，Exo 均使用 Rockchip 硬解播放基础层。双路 HEVC Main 10 硬解、4K 长时间播放和 HDR 显示效果仍待真机验证。

## 构建和回归

| Actions 快照 | 范围 | 结果 |
| --- | --- | --- |
| [2b05b7423](https://github.com/wobuhui666/TV/actions/runs/53105213025) | TV ARM64 JVM 单测及共享模块 | app 1,731 项、catvod 263 项、quickjs 29 项，全部通过，无跳过 |
| [37fb01b6d](https://github.com/wobuhui666/TV/actions/runs/53105209168) | TV ARM64、ARMv7 和 Android 14 模拟器 | 两个 APK 构建成功，ARM64 包 34 项测试通过 |
| [7f8f7b21b](https://github.com/wobuhui666/TV/actions/runs/53105211160) | 手机 ARM64 | APK 构建成功，未做手机实播 |
| [d94c009cd](https://github.com/wobuhui666/TV/actions/runs/53105214614) | TV ARM64 lint | 失败。111 个错误、408 个警告、6 个提示，与 [FEL 前的快照](https://github.com/wobuhui666/TV/actions/runs/53070129595) 相同 |

单测、手机和 lint 快照与被测提交源码树相同。TV 快照仅调整验证工作流。三个 APK 均通过签名校验，已核对 ABI 及解码、合成所需的原生库。lint 对照使用 `4a79658f6` 同树快照 `e541255ac`，按严重程度、规则、文件、消息和数量比较，归一化 Gradle 缓存目录和依赖版本更新提示后，新增和消失的条目均为 0。

## 拆分与合成

[双层 HEVC 验证 1a288817a](https://github.com/wobuhui666/TV/actions/runs/53106016528) 使用额外的测试代码和合成样片，播放器实现与被测提交一致。Media3 的 MP4 提取器识别出 `dvhe.07.03`，视频为 BT.2020 PQ、24 fps、8 秒，共 192 帧，含 4 个关键帧。基础层为 1920×1080，增强层为 960×540，使用合成的 P7 RPU。Android 14 模拟器调用生产代码拆分两路码流并解析参数集。Actions 上的 FFmpeg 分别解码拆分结果和原始码流，按顺序比较 10 位 YUV 图像的帧哈希，两路均为 192/192 一致。该样片没有 B 帧。BDMV 拼接路径另有合成单元测试，未实播完整蓝光 ISO。

Android 14 x86_64 模拟器通过 `libndk_translation.so` 运行 ARM64 包。固定基础层，依次提高增强层亮度，读取 SDR 输出中心像素的 RGB 分量之和。

| P010 输入 | 低 | 中 | 高 |
| --- | ---: | ---: | ---: |
| 带行填充的合成图像 | 108 | 249 | 422 |
| 两个 MediaCodec 实例返回的图像 | 110 | 251 | 422 |

模拟器的 HEVC 解码器不提供所需的 P010 图像，第二组使用 VP9 Profile 2 无损关键帧产生图像，覆盖帧配对、纹理上传及合成。直接上传解码器内存时曾在首帧停住，[对照验证](https://github.com/wobuhui666/TV/actions/runs/53103451445) 后改为复用一个平面缓冲区。中心像素变化证明增强层参与了绘制，色彩精度和真实显示链路仍待验证。

## Android 11 模拟器

[Android 11 首次播放 fba9ed634](https://github.com/wobuhui666/TV/actions/runs/53107492605) 使用 x86_64 模拟器和 ARM64 转译。Exo 分别收到普通 HEVC Main 10 和 Dolby Vision P7 输入。两段 1080p24 PQ 样片均选中系统软件解码器 `OMX.google.hevc.decoder`，均在首帧前报 `ERROR_CODE_DECODING_FAILED`。

[重试验证 59c9c1e86](https://github.com/wobuhui666/TV/actions/runs/53109219854) 增加了引擎的错误处理和重建步骤。两次都返回 `DECODE_TRACK`，随后选轨报 `ERROR_CODE_DECODING_FORMAT_UNSUPPORTED`，没有恢复播放。API 30 不会启用 FEL 双硬解，这两次失败均发生在普通 HEVC 播放路径。

[图形环境对照 f45cb65a3](https://github.com/wobuhui666/TV/actions/runs/53110851225) 复用同一对签名 APK 和两段样片，并核对四个文件的 SHA-256。两组均未通过持续播放检查。

- SwiftShader 提供 OpenGL ES 3.0。系统 SoftHEVC 两次均返回 `0x43dd`，FFmpeg 无法创建所需的 GLES 3.1 上下文。
- Mesa llvmpipe 提供 OpenGL ES 3.1。两段视频都选择了 `ffmpegLavc63.3.100-hevc`，FFmpeg 解出了 10 位图像，随后 libplacebo 拒绝使用软件光栅化器，渲染中断。播放器报告的首帧事件不能证明屏幕已经出画。

## DBBOXH3S 真机

DBBOXH3S（Android 11，API 30，ARM64）使用 [59c9c1e86](https://github.com/wobuhui666/TV/actions/runs/53109219854) 的配对 APK 和 1080p 样片。该次 Actions 的模拟器实播失败，APK 构建成功。与被测提交相比，快照仅调整工作流、测试和样片脚本。[8fef1ca08](https://github.com/wobuhui666/TV/actions/runs/53123502952) 另行生成并校验 4K 样片。已核对 APK 签名及四段样片的 SHA-256。

使用 Exo 生产播放引擎，视频解码设为自动，关闭隧道模式和 P7 强制 HEVC 回退。每轮先播放普通 HEVC Main 10，再播放使用相同基础层的 P7。同组两段均为盒子通过本地 HTTP 读取的 8 秒无声 MP4，24 fps、BT.2020 PQ，无 B 帧。首帧后各采样约 5.5 秒。测试要求每段使用硬件 HEVC 解码器，渲染超过 50 帧，播放进度推进超过 3 秒。

四轮共八次实播通过上述检查。每次均使用 `OMX.rk.video_decoder.hevc`，Android 标记为硬件解码器，未发生解码错误、重试或采样期内的缓冲。四次 P7 输入均识别为 `video/dolby-vision`、Profile 7，输出状态均为 `BASE`。API 30 直接播放基础层，未启动 FEL 双解码器。

| 规格与轮次 | 输入 | 首帧（ms） | 进度推进（ms） | 渲染帧数 | 丢帧数 |
| --- | --- | ---: | ---: | ---: | ---: |
| 1080p 第 1 轮 | HEVC Main 10 | 1639 | 5526 | 128 | 5 |
| 1080p 第 1 轮 | P7 `dvhe.07.03` | 838 | 5518 | 133 | 0 |
| 1080p 第 2 轮 | HEVC Main 10 | 3767 | 5534 | 128 | 5 |
| 1080p 第 2 轮 | P7 `dvhe.07.03` | 507 | 5540 | 133 | 0 |
| 4K 第 1 轮 | HEVC Main 10 | 1578 | 5529 | 114 | 18 |
| 4K 第 1 轮 | P7 `dvhe.07.06` | 1329 | 5524 | 133 | 0 |
| 4K 第 2 轮 | HEVC Main 10 | 1590 | 5520 | 116 | 16 |
| 4K 第 2 轮 | P7 `dvhe.07.06` | 602 | 5531 | 132 | 0 |

上述四轮都先播放普通 HEVC。后续实验证明，固定顺序会让丢帧看起来只发生在普通 HEVC 上。

### 普通 HEVC 丢帧排查

**在 H3S 上使用 SurfaceView 时，首次播放 HDR（PQ）和在 SDR、HDR 之间双向切换都会触发丢帧。** 视频图层的呈现延迟超过 1 秒，Exo 短时间内没有提交新帧，恢复后连续丢弃迟到帧以追上播放时钟。保持 PQ 连播时，即使在普通 HEVC 和 P7 基础层之间切换，后续各段也没有丢帧。

[诊断快照 509a0c33a](https://github.com/wobuhui666/TV/actions/runs/53125688443) 在 GitHub Actions 成功构建 TV ARM64 Debug 和配对的 AndroidTest APK，播放器源码与 `09a49e25f` 一致。每组启动独立测试进程，复用同一 Activity 和视频视图，每段重建播放器。丢帧数取自 Exo 解码器计数器，并用相邻帧的显示时间戳（PTS）交叉核对。实播测试通过不代表零丢帧。

#### 只改变普通 HEVC 的传递特性

用同一段 4K HEVC Main 10 做对照。保留 BT.2020 原色、矩阵、图像和时间戳，仅将 HEVC SPS VUI 和 MP4 `nclx` 中的传递特性从 PQ 改为 BT.709。逐字节比对确认整份文件只有两字节不同，另在盒子上校验两份文件的 SHA-256。下表用 H 表示原始 PQ，S 表示 SDR 标记的副本。副本没有做色调映射，仅用于诊断。

诊断快照使用 `playback_profile=h3s` 和 `pipeline=reference`，由项目固定版本的 Media3 `DefaultRenderersFactory` 创建渲染器。测试入口的两个文件槽位分别放入 S（`base.mp4`）和 H（`fel.mp4`），对应 `sequence=ABAB` 和 `sequence=BBAABB` 两组顺序。两份文件均为普通 HEVC，均由 `OMX.rk.video_decoder.hevc` 解码。ACodec 最终配置的 `colorSpace` 均为 2，`eDyncRange` 在 S 时为 0，在 H 时为 1。

| 播放顺序 | 各段丢帧数 | 各段视频图层首条记录的呈现延迟（ms） |
| --- | --- | --- |
| S → H → S → H | 0 / 16 / 16 / 17 | 35.0 / 1129.5 / 1128.2 / 1149.0 |
| H → H → S → S → H → H | 17 / 0 / 17 / 0 / 16 / 0 | 1131.0 / 51.9 / 1144.5 / 52.3 / 1134.1 / 68.9 |

两组共 5 次片间动态范围切换，全部丢了 16 或 17 帧。3 次保持原动态范围重播都没有丢帧。六段连播时，SurfaceFlinger 记录的视频图层色彩空间依次为 `BT2020_ITU_PQ`、`BT2020_ITU`、`BT2020_ITU_PQ`，每种保持两段。

呈现延迟取自 `dumpsys SurfaceFlinger --latency` 中测试视频图层每段首条有效记录的实际呈现时间减去期望呈现时间。该值与从按下播放到首帧的耗时口径不同，也无法测量电视实际出画或确认 HDMI 重新握手。

#### 生产引擎对照

两组分辨率下，逐包剥离 P7 的增强层和 RPU 后，基础层数据、解码配置、PTS、DTS、帧时长和关键帧位置均与同分辨率普通 HEVC 一致，各 192/192 帧。下表中 A 为普通 HEVC，B 为 P7 基础层，均为 PQ。四组全部使用 Rockchip HEVC 硬解。各段均无解码错误、重新缓冲或解码器重建，`decoderSkippedBuffers` 均为 0。

| 分辨率 | 播放顺序 | 各段丢帧数 | 首段最长提交间隔 | 停顿时累计送入 / 渲染 |
| --- | --- | --- | ---: | ---: |
| 1080p | ABBA | 6 / 0 / 0 / 0 | 387 ms | 29 / 21 |
| 1080p | BAAB | 6 / 0 / 0 / 0 | 373 ms | 29 / 21 |
| 4K | ABBA | 17 / 0 / 0 / 0 | 754 ms | 19 / 11 |
| 4K | BAAB | 16 / 0 / 0 / 0 | 700 ms | 19 / 11 |

以 4K ABBA 的第一段为例。第 11 帧提交后，送入、渲染和丢帧计数保持在 19、11、0。播放线程每 35 ms 的心跳仍在运行，14 次栈采样中有 12 次在等待消息。约 754 ms 后提交下一帧，接下来约 100 ms 内丢帧数升到 17。相邻提交帧的 PTS 从 538 ms 跳到 1,288 ms，按 24 fps 正好少了 17 帧。丢弃输入帧、跳到关键帧的计数均为 0。采样期内没有 GC，UI 最长帧间隔约 18 ms。该行为符合 Media3 的迟到帧策略，`MediaCodecVideoRenderer.shouldDropOutputBuffer` 允许丢弃迟到超过 30 ms 的非末帧。

- 同一普通 4K PQ 文件连播两遍，丢帧 17 / 0，视频图层呈现延迟 1136 / 63 ms。将原色、传递特性和矩阵都标为 BT.709 后，连播丢帧 0 / 0，延迟 47 / 59 ms。仅改传递特性的副本单独首播也为 0 帧。
- 在 BT.709 标记的普通 4K 和 PQ 的 P7 基础层之间交替播放，普通 HEVC 先播时丢帧 0 / 17 / 16 / 17，P7 先播时为 18 / 17 / 17 / 17。六次片间切换均复现。
- 旧包绕过 HTTP 直接读文件，普通 4K PQ 首播仍丢 17 帧。诊断包延迟 10 秒开播丢 16 帧，关闭帧率切换提示丢 17 帧。Media3 默认渲染器使用同步和强制异步队列时，各自首播均丢 17 帧，同片重播均为 0 帧。
- 改用 TextureView 后，两次独立首播和一次重播均未计到丢帧，但 UI 帧间隔最高达 83 ms，HDR 色彩是否保留也未验证。保留现有默认渲染方式和丢帧策略。

以上结果将触发条件缩小到这台盒子的动态范围切换和视频呈现链路。现有观测无法区分厂商解码器、硬件合成器和显示输出各自的耗时。结论限于这组短时无声样片，未覆盖带音轨的长片。受屏保干扰的轮次未纳入对照。实测后已卸载独立测试包并移除盒子上的样片。

### H3S 启动时钟修复与回归

[Actions 快照 3b1a6a26b](https://github.com/wobuhui666/TV/actions/runs/53149169213) 通过 TV ARM64 Debug 应用单测并构建配对 APK，新增的 4 项启动策略测试全部通过。核对两份 APK 的 SHA-256 和签名后，复用上述 H3S、样片与测量方法。下表比较 Exo 总丢帧数，包括准备期。

| 播放顺序 | 修复前 | 修复后 |
| --- | --- | --- |
| 普通 4K PQ 连播两遍 | 17 / 0 | 0 / 0 |
| 普通 4K H → H → S → S → H → H | 17 / 0 / 17 / 0 / 16 / 0 | 0 / 0 / 0 / 0 / 0 / 0 |
| 1080p BAAB，P7 先播 | 6 / 0 / 0 / 0 | 0 / 0 / 0 / 0 |
| 4K ABBA，普通 HEVC 先播 | 17 / 0 / 0 / 0 | 0 / 0 / 0 / 0 |

六段切换的修复前数据来自 Media3 默认渲染器，修复后来自生产引擎。其他三组前后均使用生产引擎。16 段都使用 `OMX.rk.video_decoder.hevc`，P7 仍为 `BASE`。各段首帧且就绪后采样约 5.5 秒，渲染 132 或 133 帧。

仅在 DBBOXH3S（API 30）使用已绑定的 SurfaceView、非隧道模式和上述非安全硬解器时启用。渲染器提交第一帧后，若新图层首次显示 PQ，或同一图层在已标记的 SDR 与 PQ 之间切换，最多等 1,150 ms 再允许 Exo 启动播放时钟。相同模式重播不会延长等待期限。未更改解码选择、HDR 标记或迟到帧阈值。

六段实播时，SurfaceFlinger 仍记录到三次约 1.15 秒的首帧呈现延迟（1,145 / 1,162 / 1,151 ms）。对应的第二帧在首帧呈现后约 116–133 ms 出现。三次同模式重播的首帧延迟为 56–68 ms。修复保留了片头帧，盒子的切换耗时仍存在。等待时长取自本机测量，未读取电视端的实时呈现信号。

在同一诊断包中改用 Media3 默认渲染器，普通 4K PQ 连播仍丢 16 / 0 帧。生产引擎另测以下场景，均使用 Rockchip 硬解。

- 暂停后跳到 1 秒再播放，暂停期间进度保持稳定，恢复后约 5.5 秒渲染 133 帧，未丢帧。TextureView 单独首播也未丢帧。
- 为原始 4K PQ 加入 48 kHz 双声道静音 AAC 音轨，两次均启用 `c2.android.aac.decoder`，各渲染 131 帧。丢帧、重缓冲和音频欠载计数均为 0。未测试实际听感、口型同步、长片或播放中途的动态范围变化。

以上 20 次生产引擎实播的总丢帧和跳帧计数均为 0。除主动跳转的用例外，已按相邻帧 PTS 核对帧序列连续。测试结束后已卸载独立包和私有样片。

## 验证范围

验证 [FEL 重建](../../../../third_party/mpv/README.md#exo-profile-7-fel-reconstruction) 需使用 Android 13 及以上、支持两路 HEVC Main 10 硬解并输出 P010 图像的设备。诊断日志中的 `FEL hardware trial` 仅表示开始尝试，需继续核对 `FEL GPU first frame`、`FEL GPU rendered=`、显示输出及掉帧情况。重建输出为 10 位 BT.2020 PQ 或色调映射后的 SDR，不向显示设备直传杜比视界元数据。
