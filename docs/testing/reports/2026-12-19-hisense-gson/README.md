# 海信 Gson 兼容性验证

关联 [#156](https://github.com/wobuhui666/TV/issues/156)：海信 Android 9 的系统框架优先加载旧版 Gson，`RexJson.parse` 调用缺失的 `JsonParser.parseString` 导致首页崩溃。修复统一使用兼容解析入口，并替换生产代码中旧版缺失的泛型、复制和集合方法；严格 JSON 校验保留 BOM、嵌套深度和标准语法，备份恢复保留数值原文。

## 版本与环境

- 修复提交：`d9433a609f5e453c18a098aff305fd9406540d31`，分支 `fix/issue156-hisense-gson`。
- GHA 测试快照：`606e2e45caa495f87ec11568b29a10b00ccb451b`，分支 `verify/agent-test-dad66a32efad`。
- 两者文件树相同：`5e1b1a9d0ec3b315631298f3054fbcae1a2f8049`；基线为 `88841ffa1213ad91ba6933ebf781688352baf02a`。本报告为后续文档提交。
- 上游 `wobuhui666/TV` 的 Ubuntu GHA runner，JDK 21、Python 3.10.22、SDK 37.0、NDK 29.0.14206865、固定 Media3 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`。fork 返回 HTTP 422，未启动运行；最终结果均来自上游。

## 结果

三个 GHA 任务均为 `completed / success`，并核对了相同的测试 SHA。

| 验证 | 结果 |
| --- | --- |
| `:app:testLeanbackArm64_v8aDebugUnitTest` | 1534 项通过，零失败、错误或跳过 |
| `:catvod:testDebugUnitTest` | 263 项通过，零失败、错误或跳过 |
| `:quickjs:testDebugUnitTest` | 29 项通过，零失败、错误或跳过 |
| 父加载器 Gson 兼容回归 | 2.2.4、2.8.5、2.14.0 各 22 项通过，共 66 次；子加载器仍包含生产 Gson |
| Gson 方法引用检查 | 检查 app / catvod / quickjs / chaquo 共 2303 个生产类，未发现旧版缺失的方法调用 |
| Python Spider API | 12 项通过 |
| TV ARM64 Debug | 构建成功并下载核对 APK |
| 手机 ARM64 Debug | 构建成功并下载核对 APK |

运行链接：[单测与兼容检查](https://github.com/wobuhui666/TV/actions/runs/50485251636)、[TV 构建](https://github.com/wobuhui666/TV/actions/runs/50485864731)、[手机构建](https://github.com/wobuhui666/TV/actions/runs/50485866227)。远程单测实际执行了上述三个 Gradle 任务、`python3 tools/testing/verify-gson-compat.py --check-api` 和 Python Spider API 单测。入口见[构建指南](../../../../LOCAL_BUILD_ENV.md#github-actions-远程验证)。

本地使用 `python3 tools/testing/verify-gson-compat.py --baseline 88841ffa1213ad91ba6933ebf781688352baf02a` 对照原始 Rex 解析器：生产 Gson 下 4 项通过，两个旧版本各 4 项均复现相同的 `NoSuchMethodError`；修复后的三版本回归全部通过。

## APK 核对与范围

两份 APK 的包名均为 `com.fongmi.android.tv.agent`，版本为 `5.8.7 / 587`、目标 SDK 37，仅包含 `arm64-v8a`。使用 `aapt2 dump badging` 和 SHA-256 核对下载产物。

| APK | SHA-256 |
| --- | --- |
| `app-leanback-arm64_v8a-debug.apk` | `c40d11ec27c2d516dd9d499f8d2c36a2a8d0e1d715c032c6db07cea0fcda894a` |
| `app-mobile-arm64_v8a-debug.apk` | `6fccc9444c9ce86e27bf293113de3aeb41a987405e07f6eb904a9e84a0bebe03` |

已读取下载的 JUnit XML，原始日志和生成 APK 保存在文档目录之外。Gson 回归使用真实历史 JAR 和 JVM 父加载器，覆盖 Rex 容错、模型筛选、严格语法、BOM、255 层嵌套、深复制与备份数值；方法检查覆盖上述四个模块的生产类。

未在海信实机安装运行，未验证厂商框架的其他差异、外部 Spider JAR、ARMv7 或签名 Release 包。本轮不涉及 UI 布局修改。
