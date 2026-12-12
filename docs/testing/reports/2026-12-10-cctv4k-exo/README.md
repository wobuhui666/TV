# CCTV4K 央视频 Exo 播放修复验证

2026-12-10 开始排查，2026-12-11 继续修复。用户要求在 X20 上保留
CCTV4K「画质优先」，解决 Exo 有声音、没有画面的问题。

## 环境

- 基准 TV 提交：`ea88a21006eef1b1adac45bfb10e61b2d6586ad5`，本次修复为未提交工作区变更。
- Media3：固定 composite 源码，版本 1.11.0；构建使用 JDK 21、SDK 37.0。
- X20：Android 10 / API 29、ARM64、Mali-G52。
- 原应用：`com.fongmi.android.tv`，版本 `5.8.7+20261206.063045`，APK SHA-256：
  `d16248d9f9f60995df81a435672464f6be8c3de89e4827b3f2acb40b50fa3773`。
- FFmpeg / ffprobe：`6.1.1-3ubuntu5`。
- WebDAV 配置、完整 URL、请求头、广播分片和原始日志仅保存在仓库外。
  未更新远程配置，也未替换原应用。

## 根因与分片验证

原应用 `/media` 确认节目 CCTV4K，原始请求为 `pid=600002264`、
`cnlid=2029810301`、`quality=high`、`defn=fhd`。X20 Python 代理在本次
画质优先选线中返回 `web` 分支，仍保留 `quality=high`；清单、分片均为 HTTP 200。

实际分片为 1,589,540 字节，SHA-256：
`5eff4082f84e2720248a23721be6410cc0d516545704c6ddbf3be07f756ddfd7`。
视频为 H.264 High、1920×1080、25fps、yuv420p，音频为 AAC LC。
频道名称和选线名称不代表本次取得了 3840×2160 媒体。

| 检查 | 结果 |
| --- | --- |
| 原视频 | 125 个 SPS 的保留位标记为 1；FFmpeg 视频解码产生 164 行错误 |
| 原音频 | 完整解码零错误 |
| 已有 H5E 变换 | 仍有 180 行视频错误，不能靠扩大 URL 匹配修复 |
| CMG，错误会话地址 | 配置、初始化、NAL 返回成功，视频仍有 164–188 行错误 |
| CMG，央视频网页会话地址 | 同一份分片视频解码 125 帧、1920×1080、零错误 |
| 5.9.1 配套 ARM64 库复核 | API 2，125 次状态和 125 次视频调用成功；FFmpeg 125 帧、零错误 |

正确会话地址为 `https://www.yangshipin.cn/tv/home?pid=600002264`。
代理 URI 和 CDN URI 不能代替这个地址。原生接口返回成功本身不是解码通过的证据。
先前错误地址探针的失败结论已被正确地址的实际解码结果更新。

## 实现

- 每个媒体项从 `cmg=1` 标记或央视频域名 HLS 地址创建独立会话，解析
  `proxy://` 后的编码参数，使用数字 PID 生成网页会话地址。
- CMG 分片在缓存读取之后转换；复用现有 TS/PES 重组、请求范围和取消逻辑。CMG 上限为 64 MiB，旧 H5E 上限保持 16 MiB。
- 按视频 PID 保存加密 SPS，串行调用进程全局原生运行时；预加载切换会话后恢复 SPS。
- 保留原始音轨、画质优先请求和 Exo 引擎。普通 TS 不加载原生库、不改变字节。
- 原生库来自公开 FongMi/Release 5.9.1 的 ARM64 / ARMv7 APK，未修改二进制。
  [来源与哈希](../../../../third_party/cmg/provenance.json)随构建校验。

## 验证结果

发布整理基于 `c8e1119e59daf2eeba313ca643b68ffcf2def931`。逐文件核对确认，
其全部 `app/src/` 内容与此前 X20 测试工作区一致；已发布的日历改动保留在基准中。

最终聚焦测试通过 **41 项**：CMG 17、H5E 变换 9、数据源 15，失败和错误均为 0。
覆盖会话地址、预加载后的 SPS 恢复、PID 隔离、原生失败、短输出重组、范围读取、
取消加载、普通 HEVC 字节不变、超过 16 MiB 的 CMG 读取及 64 MiB 上限拒绝。

X20 的实际 H264 分片测试通过：Exo 渲染 53 帧，尺寸 1920×1080，音视频轨均被选择。
普通 App 分片对照保持字节不变。设备内转换 TS 导出后，FFmpeg 完整解码得到
125 帧、视频错误 0。修复前后音轨 PCM 均为 880,640 字节，SHA-256 均为
`e7e2682701e116d3074625da1600961d6264702a347d3ee05cc1ee3d0b84464e`。
完整应用的网页端 `quality=high` 也显示了 CCTV4K 测试画面。

第一次原始 `auto/high` 检查在 45 秒内没有首帧。经桥接宿主读取电视端完整分片
出现 `IncompleteRead`，不能单凭该结果认定 CDN 不可用。后续响应为 HTTP 200，
长度 19,571,740 字节，超过旧 16 MiB 上限；媒体前缀确认 HEVC Main 10、
3840×2160、50fps、HLG / BT.2020。因此增加 CMG 的 64 MiB 上限。

最终在正常 `LiveActivity` 验收：

- 独立测试包 `com.fongmi.android.tv.cctv4kfix` 已安装，导入用户配置的本地副本，选择「央视频｜Python」。
- 节目为 CCTV4K，原始请求保持 `type=auto`、`quality=high`、`pid=600002264`。
- `/media` 最终返回播放状态 3；没有用网页端固定请求代替此次最终验收。
- Exo 实际输出尺寸 **3840×2160**，记录到 `renderedFirstFrame`。
  输入为 `video/hevc`、`hvc1.2.4.H153.B0`、10 位 HLG / BT.2020，轨道能力为 `supported=YES`。
- 私有短录屏确认正常直播页显示 CCTV4K 测试画面；图像及广播媒体未加入文档。
- 出画前曾有一次 `BehindLiveWindowException`，应用恢复后记录到上述 4K 首帧和播放状态。
  此次检查不是长时间稳定性测试。

APK SHA-256：`cd887a0e54b5994a35414acdf9cc8b09ccd9d891adb63bdb4565d3444f7ccee1`。
包内仅包含 ARM64 ABI；CMG 库哈希与 provenance 一致。原应用和远程配置未修改。

最终构建采用 JDK 21、SDK 37.0 和固定 Media3 composite。2 GiB 构建机使用
单进程 Kotlin、1536 MiB 堆、512 MiB metaspace、256 MiB code cache、一级 JIT、单 worker。
命令为：

```bash
ANDROID_HOME=/data/android-sdk ANDROID_SDK_ROOT=/data/android-sdk \
MEDIA3_SOURCE_DIR=/data/TV/.media3 ./gradlew \
  -I /data/tv-codespace-template/scripts/sdk-compat.init.gradle \
  -Ph5eVerification=true -PtvApplicationId=com.fongmi.android.tv.cctv4kfix \
  -Pkotlin.compiler.execution.strategy=in-process \
  '-Dorg.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=512m -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=256m -Dfile.encoding=UTF-8 --add-exports=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED' \
  :app:testLeanbackArm64_v8aDebugUnitTest --tests '*CmgSessionTest' --tests '*H5e*' \
  :app:assembleLeanbackArm64_v8aDebug :h5e-verification:assembleDebugAndroidTest \
  --no-daemon --no-parallel --max-workers=1
```

结果为 `BUILD SUCCESSFUL`。

## 正式发布

已通过 [PR #150](https://github.com/wobuhui666/TV/pull/150) 合并到正式分支。
发布源码为 `c6306b3c16d606671dc0e7a59e1d0e42b9f08aab`；
[构建 #48934761880](https://github.com/wobuhui666/TV/actions/runs/48934761880) 成功。

[5.8.7+20261212.051102](https://github.com/wobuhui666/TV/releases/tag/build-48934761880-1)
已发布为 Latest，版本码为 `220215462`。包含 ARM64 / ARMv7 的标准版及共存版，
以及 `leanback.json`、`leanback-coexist.json` 两份 OTA 清单。

下载全部发布资产后核对：四个 APK 的 ZIP、包名、最低 API 24、版本、ABI、v2 签名、
文件大小和 SHA-256 均通过；签名与上一正式版一致。每包 CMG 库哈希与 provenance
一致，JNI 与会话类存在，调试播放活动和私有配置／广播分片未打包。
两份 OTA 清单与实际 APK 的版本、URL、大小和 SHA-256 一致。
详见 [发布校验数据](release-verification.json)。正式签名包未另行安装到 X20；
设备出画结论来自上述应用源码一致的独立 Debug 包。

## 覆盖边界

先前宿主的 App 路径取得普通 1080p，电视端最高档位则遇到 CDN DNS / 403 问题。
这些取流结果不能替代 X20 的实际 CMG 分片，也没有用于降低用户的清晰度请求。
本次不提供 SM4 解密，不改变 Python 的取流策略。

另一任务此前使用 `com.fongmi.android.tv.calendar148`，曾反复切走直播前台。
本次设备测试使用独立测试活动，并核对解码首帧和渲染帧数。
已确认真 4K 实机出画。ARMv7 实机、长时间播放、声音听感、
实际渲染帧率和 HDR 显示色准尚未验收。
