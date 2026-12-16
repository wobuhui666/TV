# 夸克、UC 网盘目录与指定文件

2026-12-13 续测已完成两个 X20 Android 用例、原接口本地备份和真实夸克凭据验证；[续测记录](../2026-12-13-x20-exo/README.md)区分合成目录、账号授权和真实视频播放的范围。下文保留 12 月 12 日的构建及当时设备状态。

2026-12-12 检查 [Issue #147](https://github.com/wobuhui666/TV/issues/147)。反馈提到 UC 和夸克视频无法识别，未给出站源返回的数据。此前 DBBOXH3S 从《庆余年》搜索结果进入「观影┃4K」并看到了网盘列表；那次验收到目录入口为止。[搜索验证](../2026-12-06-library-search-source-tabs/README.md)

## 客户端修复

- TMDB 详情的内嵌片源目录原先按站源和 `vod_id` 去重。若两行用同一作品 ID 并各带一个 `vod_play_id`，后一行会丢失。现在两行分别保留，同一文件重复返回时仍只显示一次。进入版本列表优先定位所点文件。指定文件已失效或无法唯一匹配时，页面提示并保留手选。
- 站源声明还有后续页时，当前页只有重复项或没有可显示项，仍能点「更多」。缺少总页数时，遇到没有新增条目的页即停止。加载下一页需要使用者操作。

## 验证环境和范围

基准为 `ea88a21006eef1b1adac45bfb10e61b2d6586ad5` 加工作区改动，包含既有的日历与 CCTV4K 修复。使用 Ubuntu、JDK 21、Android SDK 37.0 及固定 Media3 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`。

两项 Android 界面用例分别从媒体库搜索进入经典站源目录、从 TMDB 详情进入内嵌目录。合成数据包含同一作品的两个文件和独立的 UC 站源。用例检查站源收到的播放 ID，并通过 Exo 视频尺寸及已渲染帧数判断出画。自制静音 H.264 色条在主机完整解码得到 300 帧，160×96、30 秒，SHA-256 为 `b14170ec66205473b5b1e969e3df0a7da69b08d7d95e25c101b6514b80607f1d`。

| 检查 | 结果 |
| --- | --- |
| 目录文件标识、指定文件和显式选集 | 3 个测试类、33 项测试通过，包括同作品多文件、文件重复、指定文件失效及歧义。 |
| TV 目录分页 | 2 项测试通过，覆盖明确总页数下的重复页、空页，以及无总页数时停止加载。 |
| CCTV4K 播放逻辑回归 | `CmgSessionTest`、`H5eDataSourceTest`、`H5eTransformTest` 共 41 项通过。 |
| TV ARM64 Debug | 应用包构建成功；包名、ZIP、v2 签名、ARM64 ABI、CMG 库摘要及新增目录方法均通过核对。 |
| AndroidTest APK | 构建成功，v2 签名证书与应用包一致；包内包含两个目录用例，色条夹具摘要与源文件一致。 |
| Android 界面与在线片源 | 用例已更新，尚未在设备执行；合成接口不能证明真实夸克／UC 授权、目录或直链可用。 |

以上 7 个类合计 76 项测试，零失败、错误或跳过。目录相关源码与测试文件均早于本次成功的测试结果，未在测试后修改。[源码摘要和逐类结果](verification.json)

实际执行的 JVM 回归命令为：

```bash
env ANDROID_HOME=/data/android-sdk ANDROID_SDK_ROOT=/data/android-sdk \
  MEDIA3_SOURCE_DIR=/data/TV/.media3 ./gradlew \
  -I /data/tv-codespace-template/scripts/sdk-compat.init.gradle \
  -Ph5eVerification=true -PtvApplicationId=com.fongmi.android.tv.cctv4kfix \
  -Pkotlin.compiler.execution.strategy=in-process \
  '-Dorg.gradle.jvmargs=-Xmx1456m -XX:MaxMetaspaceSize=520m -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=192m -Dfile.encoding=UTF-8 --add-exports jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED' \
  :app:testLeanbackArm64_v8aDebugUnitTest \
  --tests '*LibraryFolderPageTest' --tests '*LibrarySourceVersionsTest' \
  --tests '*VodPlayIdTest' --tests '*ExplicitEpisodeSelectionTest' \
  --tests '*CmgSessionTest' --tests '*H5e*' \
  --no-daemon --no-parallel --max-workers=1 --build-cache
```

本机约 2 GB 内存，单 worker、Kotlin 进程内编译，回归耗时 39 分 56 秒。SDK init 和 Media3 配置见[本地构建说明](../../../../LOCAL_BUILD_ENV.md)。未运行完整单测或 lint。

完整 Preview 编译因持续内存压力中止，随后复用已经通过回归的 Debug 编译结果。应用包为 `com.fongmi.android.tv.cctv4kfix`，配套测试包为 `com.fongmi.android.tv.cctv4kfix.test`。仓库外 init 脚本将 `LibraryExperienceAndroidTest`、`HomePreviewFixtures`、`RexPreviewFixtures` 的原样副本加入 AndroidTest，并加入 `.github/fixtures` assets。首次临时配置漏带 `RexPreviewFixtures`，应用包已生成，测试包编译失败；补齐后仅重建测试包，3 分钟构建通过。源码副本、init 脚本、APK 大小与 SHA-256 均在校验数据中记录。该结果覆盖 Debug 打包，完整 Preview 构建与 Android 界面运行仍未验收。

最终测试包构建命令为：

```bash
env ANDROID_HOME=/data/android-sdk ANDROID_SDK_ROOT=/data/android-sdk \
  MEDIA3_SOURCE_DIR=/data/TV/.media3 ./gradlew \
  -I /data/tv-codespace-template/scripts/sdk-compat.init.gradle \
  -I /tmp/tv-drive147-debug-verification-20261212/drive147.init.gradle \
  -Ph5eVerification=true -PtvApplicationId=com.fongmi.android.tv.cctv4kfix \
  -Pkotlin.compiler.execution.strategy=in-process \
  '-Dorg.gradle.jvmargs=-Xmx896m -XX:MaxMetaspaceSize=400m -XX:ReservedCodeCacheSize=96m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8 --add-exports jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED' \
  :app:assembleLeanbackArm64_v8aDebugAndroidTest \
  --no-daemon --no-parallel --max-workers=1 --build-cache --console=plain
```

用户再次确认 X20 仍在充电；本次两个既有 ADB 入口均显示离线。待设备可用后，先在已登录夸克的接口内完成备份，再用最新版 TV 测试同一接口。正式版 `5.8.7+20261212.051102` 可用于对照；本页两项客户端修复位于开发工作区。夸克和 UC 在线样本、实际账号授权及真机首帧均待验证。
