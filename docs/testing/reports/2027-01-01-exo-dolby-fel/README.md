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

两种分辨率下，普通 HEVC 均出现丢帧，P7 的采样期内均未丢帧。每轮重新安装独立测试包且播放顺序固定，无法排除首次启动的影响，也无法据此比较两种输入的流畅度。帧数取自 Exo 解码器计数器，未测量 HDMI 实际呈现。实测后已卸载测试包并移除样片。

## 验证范围

验证 [FEL 重建](../../../../third_party/mpv/README.md#exo-profile-7-fel-reconstruction) 需使用 Android 13 及以上、支持两路 HEVC Main 10 硬解并输出 P010 图像的设备。诊断日志中的 `FEL hardware trial` 仅表示开始尝试，需继续核对 `FEL GPU first frame`、`FEL GPU rendered=`、显示输出及掉帧情况。重建输出为 10 位 BT.2020 PQ 或色调映射后的 SDR，不向显示设备直传杜比视界元数据。
