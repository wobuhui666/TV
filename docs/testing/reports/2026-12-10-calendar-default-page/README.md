# 日历默认页面验证

对应 [Issue #148](https://github.com/wobuhui666/TV/issues/148)。验证基于 `ea88a21006eef1b1adac45bfb10e61b2d6586ad5` 加本次工作区改动；功能用法见[追更日历](../../../native-discovery.md#追更日历)。

环境为 Ubuntu、JDK 21、Python 3.10.22、Android SDK 37.0，以及固定 Media3 提交 `342f6590e02ac390e0bd6b4488b8a1bff55747c1` 和仓库配套补丁。主机约 2 GB 内存，回归与打包使用 1280 MB Gradle 堆、Kotlin 进程内编译和一个 worker。完整 lint 因内存压力及长时间源码分析中断；最终资源检查使用 1280 MB 堆、768 MB metaspace 和 128 MB code cache。在独立 init 脚本的 `finalizeDsl` 中设置 `dsl.lint.ignoreTestSources = true` 和 `dsl.lint.checkOnly.addAll(['MissingTranslation', 'ExtraTranslation'])`。

| 检查 | 结果 |
| --- | --- |
| 日历 JVM 回归 | 14 个测试类、133 项测试通过，零失败、错误或跳过。 |
| TV ARM64 Debug | `:app:assembleLeanbackArm64_v8aDebug` 通过，生成 APK，`apksigner verify` 通过。 |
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

单测覆盖既有日历逻辑，不覆盖 Android 偏好持久化、默认页面弹窗或 Activity 状态恢复；这些路径仅完成代码核对。X20 的 ADB 通道在验证期间中断，本次没有完成设备安装、遥控操作、重开页面或重启应用验证。
