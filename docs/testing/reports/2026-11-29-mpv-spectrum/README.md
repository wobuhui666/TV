# Exo／MPV 控制栏真实音浪验证

## 透明度与深浅主题

音浪跟随片名的主题前景色，以 85% 不透明度（alpha 217/255）绘制：深色主题
为柔白 `#F2F2F2`，浅色主题为深灰 `#1A2030`。控制栏重组时传入新颜色，
原生 View 立即重绘；不因换色重置弹簧或重新启用采集。颜色与透明度直接通过
Paint 生效，无额外 View 透明图层。28 × 24 dp 尺寸和开关行为沿用上一版。
这是用户后续指定的视觉调整，与上游不透明白色有意不同。

验证基于本节 [源码指纹](opacity/source-sha256.json) 所列提交和工作区。
`:app:compileLeanbackArm64_v8aDebugKotlin` 通过；新编译的原生 View 和既有
`AlwaveRenderingAndroidTest` 通过独立 `app_process` 在 X20 上执行，
同一个 View 顺序绑定深、浅颜色，各 7 帧（播放、收缩、暂停）通过颜色混合、
透明度及可见性断言。上游 Canvas 指定相同颜色／alpha 的 14 帧画面对照通过。
抗锯齿和混色取整仍有细微差异，不作逐像素一致保证。本轮只检查绘制，
未重装完整 APK，未重跑音频算法、实际播放或完整页面的主题切换。

[明暗效果对比](opacity/themes.png) 使用设备绘制的胶囊帧，加上相应主题色
标题排版展示，并非完整应用截图。
证据：[原生检查输出](opacity/native-check.txt)、[深色原生结果](opacity/dark-native.json)、
[浅色原生结果](opacity/light-native.json)、[深色对照](opacity/dark-comparison.json)、
[浅色对照](opacity/light-comparison.json)。复现绘制回归使用
`AlwaveRenderingAndroidTest`，再分别把 `alwave-frames/` 和
`alwave-frames/light/` 传给 `tools/testing/compare-alwave-rendering.py`。

## 音浪开关

TV「设置 → 播放 → 播放音浪」新增持久化开关，默认开启，Exo／MPV 共用。
关闭后移除胶囊和片名前的间距，View 释放会停止频谱采集；开启后根据当前
可见性和播放状态恢复。控制栏附着时读取偏好，并监听设置变化，离开时解除监听。
不重建播放器。英文、简体中文、繁体中文设置名称均已提供。

本轮基于 `10d60c80866af4b16c7905d1d61aa477b4167607` 加工作区改动，
JDK 21／SDK 37.0、X20 Android 10 / API 29 ARM64、独立包
`com.fongmi.android.tv.spectrum`。应用及 androidTest 完整构建通过。
现有 Exo／MPV 播放用例补充开关检查，均最终通过：

- Exo：默认开启；遥控器聚焦设置行后确认关闭，返回播放页仍关闭；播放中开启
  后恢复 PCM 数据，再关闭时 View 消失、频谱读取停止；控件重新附着仍保持关闭。
  开关前后是同一播放器，声音播放状态继续；原有静音、seek、暂停和重建回归通过。
- MPV：控制栏可见时关闭会移除分析滤镜，重新开启恢复真实频段；开关过程不重建
  播放器，原有播放回归通过。
- 设置页、开启和关闭后的控制栏截图已检查，关闭后标题前不再保留音浪间距。
  设置截图记录开关位置，采于切换动画期间；关闭状态由播放截图及断言确认。
- 首次测试被设备锁屏清理终止；唤醒后 MPV 通过，Exo 的坐标点击夹具未切换开关。
  将夹具改为等待具体设置行获得遥控焦点再按确认键，Exo 完整用例通过，耗时
  35.728 秒。该修正只重建测试 APK，复用已验证的应用产物。

证据：[设置位置](setting/settings.png)、[开启](setting/controls-enabled.png)、
[关闭](setting/controls-disabled.png)、[Exo 通过输出](setting/exo-android-tests.txt)、
[初轮输出（含 MPV 通过与点击夹具失败）](setting/initial-android-tests.txt)、
[Exo 结果](setting/exo-playback-result.json)、[MPV 结果](setting/mpv-playback-result.json)、
[源码及 APK 指纹](setting/source-sha256.json)。

构建任务为 `:app:assembleLeanbackArm64_v8aDebug` 与
`:app:assembleLeanbackArm64_v8aDebugAndroidTest`，使用
`-PtvApplicationId=com.fongmi.android.tv.spectrum`。设备运行既有
`ExoSpectrumAndroidTest`、`MpvSpectrumAndroidTest`；Exo 夹具生成方法见下节。
本轮未重复未改动的音频算法单测，也未运行全量测试、lint 或其他设备；
点播、直播、投屏共用已验证的控制栏，未分别启动三类真实内容页面。

## Exo 输出 PCM 接入

本轮沿用下方基准提交和环境；验证期间有其他任务并行修改工作区，
本报告仅覆盖音浪改动，不代表所有未提交内容均已验证。新增 Exo 输出观察器：只读取 `AudioOutput.write`
实际接收的字节，将多声道混合为单声道有界历史；后台按输出播放头选择 2048
个采样，移植原项目六频段 FFT 与 attack 参数。白色、28 × 24 dp、8 dp
标题间距及胶囊弹簧保持不变。

实际页面的播放器是 `MediaController`，不能通过类型转换取得底层频谱。
本轮给点播、投屏、直播控制栏显式绑定当前 `PlayerManager` 的频谱源；
Exo 重建时替换并释放旧源，MPV 使用同一入口。之前的 MPV 设备夹具直接
绑定原始播放器，没有覆盖这一层；本轮补充 Exo 真实 MediaController
和 MPV 包装播放器的回归。

新增验证覆盖原项目 TypeScript 直接生成的 120 帧 FFT／动态响应，
包括五种采样率、六段纯音、静音、脉冲、重置和不同时间步；以及 PCM
整数／浮点读取、通道混合、缓冲区不变、历史淘汰、缺口和播放头对齐。
设备输出夹具覆盖部分写入、未来音频不提前显示、输出代际、暂停、
flush、释放及编码／offload／tunnel 配置原样透传。

最终结果：

- 完整 Gradle ARM64 应用／androidTest 构建通过；15 项专项 JUnit 全部通过。
- X20 Android 10 / API 29 ARM64：4 项输出观察器测试、MPV 实播、白色原生渲染均通过。
- Exo 通过实际 `PlayerManager`、`MediaSession`、`MediaController` 和 AudioTrack 播放
  48 kHz 单声道 FLAC（系统 `c2.android.flac.decoder` → PCM16）。六频段、静音、
  seek、暂停恢复、隐藏、View GONE、播放器重建、旧源释放和直通偏好保留均通过。
  隐藏后 1.3 秒检查没有存活的 `exo-spectrum` 线程。
- Exo 频段切换相对播放器时钟滞后 59 ms（一次采样）；输出是静音的，未测扬声器
  声学延迟。MPV 本轮仍提前 586 ms，不能把两个内核的时钟表现等同。
- Exo 同屏分析关闭／开启各 4 秒的进程 CPU 为 1389／1443 ms，增量约 54 ms。
  这是一次短窗口的整进程观察，不能外推视频解码、环绕声或其他设备的性能。
- 初版 WAV 用例多次停在媒体 BUFFERING、没有发布轨道，尚未进入解码。
  此 Media3 分支在发布 PCM WAV 轨道前执行 DTS-CD 探测；具体阻塞根因未定位。
  同内容无损 FLAC 用例通过，应用实现未因此改动。WAV 实播仍列为本轮覆盖缺口。

证据：[15 项单测](exo/unit-tests.json)、[首轮设备输出（6 通过、1 WAV 超时）](exo/android-initial.txt)、
[Exo FLAC 通过输出](exo/exo-android-tests.txt)、[Exo 频段／时钟／CPU](exo/exo-playback-result.json)、
[Exo 当前控制栏](exo/exo-controls.png)、[MPV 回归数据](exo/mpv-playback-result.json)、
[MPV 控制栏](exo/mpv-controls.png)、[源码与构建指纹](exo/source-sha256.json)。

复现 Exo 设备夹具（生成文件放在仓库外）：

```bash
python3 tools/testing/generate-exo-spectrum-fixture.py /tmp/exo-spectrum-tones.flac
adb push /tmp/exo-spectrum-tones.flac /data/local/tmp/exo-spectrum-tones.flac
adb shell run-as com.fongmi.android.tv.spectrum cp /data/local/tmp/exo-spectrum-tones.flac files/exo-spectrum-tones.flac
adb shell am instrument -w -r \
  -e class com.fongmi.android.tv.player.exo.SpectrumAudioOutputAndroidTest,com.fongmi.android.tv.player.exo.ExoSpectrumAndroidTest \
  com.fongmi.android.tv.spectrum.test/androidx.test.runner.AndroidJUnitRunner
```

构建使用与下文相同的 arm64 debug 任务及独立包名；JUnit 限定
`AlwaveAnalyzerTest`、`PcmSpectrumBufferTest`、`AlwaveCapsulesTest` 和
`MpvSpectrumFilterTest`。首次完整构建通过后，FLAC 夹具重建因其他并行任务
占用共享缓存锁超时；最后只重建 androidTest，关闭构建缓存并复用已验证的
应用编译产物。未跑全量测试、lint、ARMv7、真实 HDMI 编码直通、硬件 offload／
tunnel、AI 大缓冲实播或高负载视频；输出夹具覆盖相应配置透传和未来 PCM 对齐。

边界：Exo 从声音输出端观察 PCM，不新增录音权限，也不为了音浪改变直通、
硬解、offload 或 tunnel 配置。没有 PCM 的输出保持静止。隐藏时不保留 PCM；
首次显示需等待新采集到的音频抵达播放头，AI 字幕的大缓冲可能延长等待。
Exo 的 FFT 目标与 MPV 的 RMS 频段并不相同；后台采样节奏和抗锯齿也会造成
端到端差异，不能据此宣称任意歌曲／设备逐帧 100% 相同。

## 控制栏尺寸收紧

按用户反馈将控件从 44 × 36 dp 调整为 28 × 24 dp，与片名间距由
12 dp 缩至 8 dp。原来的 44 × 36 参考形状整体等比缩放并居中，
胶囊宽度、间距、圆角和最高高度一起缩小，弹簧和采集逻辑保持一致。
实际胶囊尺寸约为上一版的 64%，满幅高度约 20.6 dp，低于 24 sp 片名。
ARM64 应用和 androidTest APK 构建通过；X20 两项既有渲染／播放回归通过，
耗时 29.11 秒。七帧等比缩放对照通过：四帧逐像素相同，其他帧存在边缘
抗锯齿差异，最大轮廓差异率 0.0485%。本轮未重复运行未改动的算法单测。

证据：[大小对比](compact/size-comparison.png)、[当前控制栏](compact/controls.png)、
[缩放后暂停圆点对照](compact/comparison-paused.png)、[逐帧数据](compact/comparison.json)、
[原生帧状态](compact/native-render-result.json)、[播放回归](compact/playback-result.json)、
[Android 输出](compact/android-tests.txt)、[本轮源码指纹](compact/source-sha256.json)。
下节保留上一版尺寸的对照证据；两版均使用相同基准提交和工具链。

## 上游纯白渲染移植

后续按用户指定的纯白版本，移植 `kmgcc/apple-like-waves`
`a9599c679a7e29429a1fcc556285d9e80b4f77a1` 的胶囊几何与弹簧方程。
柱宽 4、间距 3、最高高度 90%、宽度随高度扩张 14.5%；播放参数
0.325 s / 0.83，暂停收缩 0.60 s / 1.0。显示改为屏幕帧回调，保留上游
1/30 s 帧间隔钳制与 1/120 s 子步进，使用 44 × 36 dp 控件。

原版 TypeScript 直接生成参考数据；独立 JVM 对照已通过 540 帧动画、
288 个胶囊矩形和 28 个阻尼计算案例，容差 `1e-12`。
覆盖 30/60/120 Hz、暂停恢复、长帧、零／负时间步和高度边界。
参考源码及 MIT 许可证见 [第三方来源](../../../../third_party/apple-like-waves/NOTICE.md)。

这一轮只对齐白色渲染。音频输入仍为 MPV RMS 频段，并非上游 PCM FFT；
相同音乐的驱动值可能不同，不能由渲染方程一致推导端到端完全一致。

最终验证通过：

- Gradle 8 项专项 JUnit（4 项上游渲染对照 + 4 项频谱策略），ARM64 应用和 androidTest APK 构建通过。
- X20 的 `AlwaveRenderingAndroidTest` 与既有 `MpvSpectrumAndroidTest` 两项通过，耗时 31.571 秒；含白色像素、暂停圆点、真实频段、暂停恢复、隐藏释放和直通配置切换。
- 用相同输入、时间步和逻辑尺寸对照 X20 原生 View 与 Chromium 156 的上游 Canvas 渲染器，取第 0、5、12、59、65、72、120 帧。每帧 301,568 像素，阈值 128 的轮廓差异均为 0；两帧逐像素相同，其他帧分别有 41、3、8、1、4 个轻微抗锯齿差异像素，最大单帧差异率 0.0136%。这些是 8 倍放大的离屏绘制对照，不等于所有设备／GPU 的逐像素保证。
- 当前白色版仍测得播放时钟提前量，见 [播放结果](white/playback-result.json)。同屏分析关闭／开启的 4 秒 CPU 为 1467 / 1587 ms，仅为一次短窗口观察；改用显示帧回调后不能沿用初版 30 fps 的性能结论。

证据：[控制栏截图](white/controls.png)、[播放阶段对照](white/comparison-playing.png)、
[收缩阶段对照](white/comparison-pausing.png)、[暂停圆点对照](white/comparison-paused.png)、
[逐帧差异数据](white/comparison.json)、[原生帧状态](white/native-render-result.json)、
[Android 测试输出](white/android-tests.txt)、[当前源码指纹](white/source-sha256.json)。

参考数据可用 `ALWAVE_TSC=/path/to/tsc node tools/testing/generate-alwave-reference.mjs`
重新生成；拉取独立测试包的 `files/alwave-frames` 后，使用
`tools/testing/compare-alwave-rendering.py <native-frames> <output>` 比较。
需要 TypeScript、Python Playwright/Chromium 和 Pillow。

未验证 ARMv7、其他 Android 版本、全量单测或 lint。初版采集证据保留如下，
其中的旧控件尺寸、帧率和截图不代表当前白色版。

## 初版采集与设备验证

测试基于 `10d60c80866af4b16c7905d1d61aa477b4167607` 加当前工作区改动，
Media3 为 `342f6590e02ac390e0bd6b4488b8a1bff55747c1` 及仓库固定补丁。
工作区还有此前未提交的修改，因此结果不代表原始 HEAD。

环境：Ubuntu 24.04、JDK 21、Android SDK 37.0、FFmpeg 6.1.1。
Android 验证使用独立包 `com.fongmi.android.tv.spectrum`，不覆盖主包。

已完成的主机验证：

- 生产 `MpvSpectrumFilter` 编译后，由 `tools/testing/verify-mpv-spectrum.py` 调用。
- 单声道、立体声、5.1、5.1(side)、7.1 × 16/32 位整数、32/64 位浮点，20 组输出 PCM 与不加滤镜的输出逐字节一致。
- 80、200、500、1250、3150、8000 Hz 六组纯音分别对应正确的最强频段；静音时六个频段均归零。
- 核心 Kotlin 采集适配器独立编译通过。

X20 Android 10 / API 29 ARM64 原生探测：

- 使用设备已有独立测试包中的同版 `libmpv.so`，SHA-256 与本仓库打包文件相同：`b1f2061e4868731236d407fdb7ac494a472d937fa9ce909f982cec82f9b96802`。
- 六组纯音、静音、滤镜加载和移除通过；保留原始 `s16` 输出格式。
- 初次探测发现 `lavfi` 的 `o` 参数需要 `o=[threads=1]`，修正后原生调用返回成功。
- 两组约 9 秒的原生 CPU 对照：无频谱 228.8 / 237.7 ms，有频谱 633.8 / 638.0 ms；增量约 0.40 秒 CPU，约为单核的 4–5%。只代表这段单声道 PCM 与 `ao=null` 场景，不含 JNI、UI、真实声卡或视频解码。
- 音频输出使用 `ao=null`，仍观察到 underrun 日志；这项探测不作为无卡顿或声音连续性的证明。频段变化领先输出时钟数百毫秒，未实现严格的播放时钟对齐。

保留的脱敏数据：[主机 PCM 与频段](host-audio.json)、[原生频段结果](native-summary.json)、[原生 CPU 对照](native-cpu.json)。

最终 Kotlin / Java 编译、ARM64 debug 应用与 androidTest APK 构建、
`MpvSpectrumFilterTest` 的 4 项 JUnit 检查通过。

X20 应用内检查连续两轮通过，最终轮 28.284 秒：

- 实际 MPV / AudioTrack 播放自动生成的本地 WAV，六段纯音与静音匹配。
- 暂停、隐藏控制栏、View 变为 GONE、播放器释放均移除分析滤镜；恢复后重新获得频段。
- 将 `audio-spdif` 设为 `ac3,dts` 时停用分析；恢复原设置后重新启用，测试没有接 HDMI 接收器或播放编码直通音轨。
- 频段切换领先播放器时钟 585 / 594 ms。测试静音输出，未测声学延迟；目前不能宣称画面与实际声音严格同步。
- 最终轮：隐藏时 4 秒进程 CPU 466 ms，首次显示 1720 ms。保持控制栏可见后的分析关闭／开启为 1075 / 1084 ms；窗口很短、顺序固定，包含其他应用任务，只作为有限观察，不作稳定性能指标。
- [最终 Android 结果](android-result.json)、[JUnit runner 输出](android-test.txt)、[控制栏截图](controls.png)。截图为 X20 当前竖屏测试宿主布局，未覆盖横屏视频画面。

测试夹具第一轮错误使用 Java `File.toURI()` 的 `file:/` 格式导致媒体未打开，
改为 Android `Uri.fromFile()` 后上述两轮通过。应用逻辑未因此改变。
原始构建还遇到内存压力和缺少缓存依赖；增加本机交换空间并从 Google Maven
补齐 `concurrent-futures-ktx` 后完成。最终源码指纹见 [source-sha256.json](source-sha256.json)。

边界：主机样本验证滤镜计算与通道保真，不等于设备输出格式、扬声器延迟或
所有视频负载的性能验证。未跑全量单测、lint、ARMv7／其他 Android 版本，
也未验证高码率视频下的声音连续性。配置音频直通或自定义音频滤镜时停用频谱；
未知布局、原生滤镜不可用时保持静止。数据来自解码端，尚不保证采样级声音同步。

构建与测试命令（JDK 21、SDK 37.0 与 `MEDIA3_SOURCE_DIR` 按根目录构建指南配置）：

```bash
./gradlew -I /data/tv-codespace-template/scripts/sdk-compat.init.gradle \
  :app:testLeanbackArm64_v8aDebugUnitTest \
  --tests com.fongmi.android.tv.player.mpv.MpvSpectrumFilterTest \
  :app:assembleLeanbackArm64_v8aDebug \
  :app:assembleLeanbackArm64_v8aDebugAndroidTest \
  -PtvApplicationId=com.fongmi.android.tv.spectrum --max-workers=1
adb shell am instrument -w -r \
  -e class com.fongmi.android.tv.player.mpv.MpvSpectrumAndroidTest \
  com.fongmi.android.tv.spectrum.test/androidx.test.runner.AndroidJUnitRunner
```

复现主机检查：

```bash
python3 tools/testing/verify-mpv-spectrum.py
```

Android 用例：`com.fongmi.android.tv.player.mpv.MpvSpectrumAndroidTest`。
用例只允许独立测试包，使用自动生成的本地 WAV，不读取真实片源或账号。
