# 日历默认页面验证

对应 [Issue #148](https://github.com/wobuhui666/TV/issues/148)。验证基于 `ea88a21006eef1b1adac45bfb10e61b2d6586ad5` 加本次工作区改动；功能用法见[追更日历](../../../native-discovery.md#追更日历)。

功能已通过 [PR #149](https://github.com/wobuhui666/TV/pull/149) 合并，发布源码为 `731be71e4c1d8123f992f7ccdb29cf855d349b77`。上述本地回归源码与发布源码的应用代码一致；基准间的其他差异为文档。

环境为 Ubuntu、JDK 21、Python 3.10.22、Android SDK 37.0，以及固定 Media3 提交 `342f6590e02ac390e0bd6b4488b8a1bff55747c1` 和仓库配套补丁。主机约 2 GB 内存，回归与打包使用 1280 MB Gradle 堆、Kotlin 进程内编译和一个 worker。完整 lint 因内存压力及长时间源码分析中断；最终资源检查使用 1280 MB 堆、768 MB metaspace 和 128 MB code cache。在独立 init 脚本的 `finalizeDsl` 中设置 `dsl.lint.ignoreTestSources = true` 和 `dsl.lint.checkOnly.addAll(['MissingTranslation', 'ExtraTranslation'])`。

| 检查 | 结果 |
| --- | --- |
| 日历 JVM 回归 | 14 个测试类、133 项测试通过，零失败、错误或跳过。 |
| TV ARM64 Debug | `:app:assembleLeanbackArm64_v8aDebug` 通过，生成 APK，`apksigner verify` 通过。 |
| 正式发布 | [5.8.7+20261210.160255](https://github.com/wobuhui666/TV/releases/tag/build-48587680089-1) 已设为 Latest，版本码 `220081775`，包含 ARM64／ARMv7 标准版及共存版。 |
| 发布产物 | 四个 APK 的 ZIP、包名、ABI、最低 API 24、v2 签名与上一正式版证书、大小／SHA-256 和两份 OTA 清单均通过；确认每包包含新增日历偏好。[校验数据](release-verification.json) |
| X20 手工验证 | 默认公开排期、保存我的追更、重新打开日历、临时切换不修改默认、强制停止应用后从首页打开仍进入我的追更，五项场景通过。 |
| 资源 lint | 日历资源零问题，日历范围相对历史基线零新增错误。任务因其他功能的 102 项缺失翻译失败；完整源码 lint 未完成。 |
| 文案与差异检查 | 英文、简体及繁体资源 XML 可解析；`git diff --check` 通过。 |

实际运行的 Gradle 任务为：

```bash
./gradlew -I "$TV_SDK_INIT" :app:testLeanbackArm64_v8aDebugUnitTest \
  --tests 'com.fongmi.android.tv.calendar.*' --no-daemon --build-cache --max-workers=1 \
  '-Dorg.gradle.jvmargs=-Xmx1280m -Dfile.encoding=UTF-8 --add-exports jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED' \
  -Pkotlin.compiler.execution.strategy=in-process
./gradlew -I "$TV_SDK_INIT" :app:assembleLeanbackArm64_v8aDebug :app:lintLeanbackArm64_v8aDebug \
  --no-daemon --build-cache --max-workers=1 \
  '-Dorg.gradle.jvmargs=-Xmx1280m -Dfile.encoding=UTF-8 --add-exports jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED' \
  -Pkotlin.compiler.execution.strategy=in-process
./gradlew -I "$TV_LINT_INIT" :app:lintLeanbackArm64_v8aDebug \
  --no-daemon --build-cache --max-workers=1 \
  '-Dorg.gradle.jvmargs=-Xmx1280m -XX:MaxMetaspaceSize=768m -XX:ReservedCodeCacheSize=128m -Dfile.encoding=UTF-8 --add-exports jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED' \
  -Pkotlin.compiler.execution.strategy=in-process
```

SDK init 脚本及 `ANDROID_HOME`、`MEDIA3_SOURCE_DIR` 的配置沿用[本地构建说明](../../../../LOCAL_BUILD_ENV.md)。资源检查相对历史 lint 基线多出一项 `library_search_status_detail` 的缺失翻译，该字符串在本次基准提交已存在，所属文件未修改。资源检查不能代表完整源码 lint 通过。

X20 为 Android 10／API 29、ARM64、1920 × 1200。测试使用独立包名 `com.fongmi.android.tv.calendar148`：临时包仅修改已通过构建的 Debug APK 的 Manifest 隔离标识并重签，38 个 DEX 与原包逐一比对一致。通过触摸操作和本机偏好读取核对以上场景；测试包不用于正式发布。未在设备安装正式签名包，带 `savedInstanceState` 的配置重建仍只完成代码核对；完整源码 lint 未完成。

| 设置入口 | 默认我的追更 | 重启后从首页打开 |
| --- | --- | --- |
| ![设置入口](images/calendar-default-setting.png) | ![默认我的追更](images/calendar-default-following.png) | ![重启后的个人日历](images/calendar-default-after-restart.png) |
