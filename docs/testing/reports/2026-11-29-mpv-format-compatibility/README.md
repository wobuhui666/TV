# X20 MPV 格式兼容验证

2026-11-29，对 #134 的 `.6` 格式修正补充更广范围的 X20 验证。生产代码来自
`912ae9ada51605c886b34c94622df3b37864aca8`，测试夹具构建提交
`604c2c574a24ebe9a438a541c3f141a1ba465994`。本轮新增测试和夹具，未改生产播放器。
海思 V55i 的颜色、原 4K 卡顿和销毁超时仍以 [#134 现场报告](../2026-11-28-mpv-hisi-color/README.md)为准。

## 测试方法

- 设备：X20／Unisoc `ums512_1h10`，Android 10／API 29。分别测试 ARM64 与 ARMv7。
- 主矩阵使用生产 `PlayerManager → PlaySpec → MediaItem → MpvPlayer → libmpv`，
  在独立 debug 宿主中绑定真实 TextureView；同一播放器连续加载不同格式，检查真实
  分辨率、两次画面的像素变化、媒体时钟推进、8 秒跳播及音频输出初始化。每条保留结果，
  单独记录预期拒绝和观察兼容边界的输入，不能把“没有崩溃”当播放通过。
- 素材来自 FFmpeg `testsrc2`／合成音频，18 秒，720p 或 360p。最终结果使用设备内
  loopback HTTP，支持 Range、重定向及指定错误 MIME；此前经 `adb reverse` 的执行
  及其网络限制见下文。音量为零，只检查音频输出初始化，不验证听感或连续出声。
- 41 条输入包括 33 个预期播放、3 个无效输入拒绝、5 个边界探查；后者需按实际结果
  描述，不能因为脚本允许探查就记为播放通过。
- 另使用公开发布的 ARMv7 `5.8.7-mpv134.6` 完整 VideoActivity 做 8 项视频播放核对，
  APK SHA-256 `1e26ad2d6d8c5a63a81bb75ddd749af169b6e762d295c58b7c5619585ebcf56d`。
  这些片段去掉音轨，覆盖 MP4 H.264／HEVC／AV1、MKV、TS、FLV、AVI MPEG4、WebM VP9；
  原生解码路径和画面均通过，AV1 实际为软解。

![已发布 ARMv7 包的八种视频画面](release-formats.jpg)

[发布包摘要](release-smoke.json) · [输入场景](cases.json) · [生成文件编码](fixture-streams.json) · [素材哈希](fixture-hashes.json)

## 结果

| 检查 | ARM64 | ARMv7 |
| --- | --- | --- |
| 33 项预期播放（画面、时钟、音频初始化、跳播） | 32 通过，10 位 HEVC 黑画面失败 | 32 通过，10 位 HEVC 黑画面失败 |
| 真实图片／HTML／404 | 3 项均拒绝 | 3 项均拒绝 |
| 5 项异常声明／地址探查 | 图片后缀 TS 分片通过，其余 4 项失败 | 同 ARM64 |
| 连续错误后正常 MP4 | 画面与跳播恢复 | 画面与跳播恢复 |
| 执行完整性 | 单进程完整跑完 41 项 | 第 6 项黑画面后换流崩溃；新进程跑完其余 35 项 |

因此不能写为“82 项全通过”。所有 41 个场景在两个 ABI 都有结果，但 10 位输出是
明确缺陷，探查中的失败也不能被 instrumentation 的预期放行掩盖。
[总体清单](verification.json)记录逐条容器、编码、音轨、解码路径和错误。
[构建校验](build-verification.json)记录 APK 哈希及 49 项单测结果。

正常播放范围包括 MP4（普通／碎片化）、MOV、MKV、TS、FLV、AVI、MPEG-PS、WebM；
H.264、HEVC 8 位、MPEG4 Part 2、MPEG2、VP8、VP9、AV1，及 AAC、MP2／MP3、AC3、
EAC3、Opus、Vorbis、FLAC 音轨初始化。HEVC 10 位的 FLAC 音频已初始化，但视频失败，
故该整项仍记失败。HLS TS／fMP4／AES-128／多清晰度清单、DASH、无扩展名、HTTP
重定向，以及源明确声明 HLS／DASH 后响应头错误的场景通过。MPEG2、AV1 在该设备
实际走软解，不把它们写成硬解通过。

[ARM64 instrumentation](arm64-instrumentation.txt) 因黑画面测试最终报 1 项失败；
[ARMv7 首段](armv7-crashed-instrumentation.txt)报进程崩溃；
[ARMv7 余下 35 项](armv7-rest-instrumentation.txt)预期结果通过。

## 已确认的问题

- **HEVC 10 位软件解码 + 默认 `vo=gpu` 在 X20 黑画面。** 不是无视频轨：native
  报 1280×720、`yuv420p10`、`hwdec=no`，时钟推进、Texture 持续更新，但截图全黑。
  同一运行库、同一素材、独立 ARM64／ARMv7 probe 改为 `vo=gpu-next` 后均实际显示色条；
  libplacebo 记录 r16u 不支持线性采样后降级，仍输出画面。此对照只支持这台 X20 的
  这段 SDR 片，不自动改变其他设备或 HDR 的默认输出。
- **ARMv7 黑画面后换流出现 OpenGL 崩溃。** 该架构先通过前五条，10 位 HEVC
  黑画面后切 TS，系统 `RenderThread` 报 `GL error: Out of memory` 并在
  `SkiaOpenGLPipeline::swapBuffers` abort。后续从新进程继续测，保留原崩溃；
  不能把本轮写成“两架构整组无错误”。
- **显式 HLS 清单的图片后缀仍被应用提前拒绝。** `/playlist.png` 提供真实 HLS，
  `PlaySpec.format=application/x-mpegURL`，但 `MediaUrlGuard` 仍按 `.png` 拒绝。
  上一轮 `.6` 修正解决的是清单进入 MPV 后的错误 MIME，此处尚未进入 MPV。
- **源未声明格式或声明错误仍有兼容限制。** `.php` 地址下 HLS 内容配 `image/png`
  或 `text/plain` 且没有源 MIME 时失败；真正 MP4 被源声明成 HLS 也失败。
  带正确 HLS／DASH 声明的错误响应 MIME、重定向均通过。真实图片、HTML、404 拒绝
  后再播放正常 MP4 能恢复。图片后缀的 TS 分片本轮通过，不能和清单地址拒绝混为一谈。

![同一 X20 的 10 位 HEVC 输出对照](hevc10-renderers.jpg)

上图是 ARM64 默认 `gpu` 与 `gpu-next` 对照；[ARMv7 的 `gpu-next` 实际画面](hevc10-gpu-next-v7.jpg)
也通过同一素材核对。两架构的 probe 均记录过音频 underrun，因此本对照只证明画面恢复，
不能证明持续音画流畅或切流崩溃已经解决。

[原生渲染对照](hevc10-renderer-comparison.json) · [ARM64 全矩阵](arm64-results.json) ·
[ARMv7 首段含黑画面结果](armv7-first-results.json) · [ARMv7 余项](armv7-rest-results.json) · [渲染崩溃摘录](armv7-renderer-crash.txt)

## 执行记录

[GHA 46217811178](https://github.com/wobuhui666/TV/actions/runs/46217811178) 成功，
49 项 MPV／媒体地址守卫单测无失败，两个 ABI 的 app／instrumentation APK 均通过签名
检查，实际打包原生库与 `.6` 相同。首次 workflow 因 init 脚本 heredoc 缺少结束行失败，
修正后重跑；这不是产品测试失败。

首轮 ARM64 矩阵在第二条前被另一个正在运行的 AndroidX instrumentation 清理了宿主
Activity，日志明确记录 `MonitoringInstr: Finishing activity`、STOPPED／DESTROYED 和
Surface 分离。后续无画面／超时无效，主动停止该轮、保留记录，再在前台完整重跑。
未停止或修改其他测试应用。该中断不计入格式失败或通过数量。

经 ADB reverse 的第二轮在 DASH 清单处出现缓存耗尽，随后停止／换流未继续请求，
为排除跨机转发瓶颈，后续将同一哈希的素材和 HTTP 服务移到设备 loopback。
该轮已经通过的容器／音轨测试保留；失败以设备本地供流复测为准，不用重试覆盖原记录。
设备端素材 ZIP 完整 SHA-256 为 `d49955efc183eb2998d66f34808385ea8562b5f22bb86d16073d035fc0463383`；
HTTP 实现在 [MpvFormatServer.java](../../../../tools/testing/MpvFormatServer.java)，只监听 loopback。
设备本地再次校验清单、MP4 完整响应和 Range 字节与主机文件一致；之后 TS 跳播和
DASH 均通过，保留跨机转发轮的缓冲／停流问题，未归因为格式不支持。

测试结束后卸载本轮专用验证／probe 应用、停止夹具 HTTP 服务并移除专用 ADB 映射，
恢复屏幕旋转及休眠设置；公开 `.6` 测试包保留安装，清除本轮合成片源配置。
#134 自动跟进定时器继续运行。

## 复现入口

使用 [夹具脚本](../../../../tools/testing/mpv-format-fixture.py)生成媒体与 `cases.json`，
生成目录放仓库外。FFmpeg 需要 H.264、HEVC、VP8／VP9、AV1、AAC、MP3、AC3、EAC3、
Opus、Vorbis 和 FLAC 编码器。

```bash
python3 tools/testing/mpv-format-fixture.py generate --root /tmp/mpv-formats
python3 tools/testing/mpv-format-fixture.py serve --root /tmp/mpv-formats --port 19985
adb reverse tcp:19985 tcp:19985
adb shell am instrument -w -r \
  -e class com.fongmi.android.tv.player.mpv.MpvFormatMatrixTest \
  -e mpv_format_origin http://127.0.0.1:19985 \
  com.wobuhui666.android.tv.mpv134verify.test/androidx.test.runner.AndroidJUnitRunner
```

[专用 GHA](../../../../.github/workflows/mpv-format-regression.yml)只构建测试 APK，
不发布新 Release。测试只允许专用包名和 loopback 夹具。执行前唤醒设备、固定横屏并
保持屏幕常亮；需要重测子集时使用 `mpv_format_cases`，逗号分隔 case ID。
结果和采样 JPEG 写入专用包 `files/`，每条完成后更新 `mpv-format-matrix.json`。

若跨机 ADB 转发不能稳定供流，使用本轮最终执行的设备内 HTTP 方式。以下假设
`ANDROID_SDK_ROOT` 指向装有 API 37.0／build-tools 37.0.0 的 SDK，媒体已生成到
`/tmp/mpv-formats`，设备目标目录尚不存在：

```bash
mkdir -p /tmp/mpv-format-server/classes /tmp/mpv-format-server/dex
javac --release 8 -d /tmp/mpv-format-server/classes tools/testing/MpvFormatServer.java
jar cf /tmp/mpv-format-server/server.jar -C /tmp/mpv-format-server/classes .
"$ANDROID_SDK_ROOT/build-tools/37.0.0/d8" --min-api 26 \
  --lib "$ANDROID_SDK_ROOT/platforms/android-37.0/android.jar" \
  --output /tmp/mpv-format-server/dex /tmp/mpv-format-server/server.jar
adb push /tmp/mpv-formats /data/local/tmp/mpv134-formats-media
adb push /tmp/mpv-format-server/dex/classes.dex /data/local/tmp/mpv134-format-server.dex
adb shell 'CLASSPATH=/data/local/tmp/mpv134-format-server.dex app_process /system/bin MpvFormatServer /data/local/tmp/mpv134-formats-media 19986'
```

保持服务运行，在另一终端执行上面的 instrumentation 命令，将 `mpv_format_origin`
改为 `http://127.0.0.1:19986`；此时不需要 ADB reverse。多设备时所有 ADB 命令指定同一序列号。

## 覆盖边界

本轮验证文件格式、声明传递、播放／跳播及失败后的恢复，不证明高码率、长时稳定性、
HDR 色彩、杜比视界、音轨直通、DRM、真实网站账号、RTSP／RTMP 或海思驱动兼容。
嵌入 SRT／ASS 只确认其容器能正常播放，未检查所有字幕特效与选轨交互。
