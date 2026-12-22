# ARMv7 共存版 OTA 签名校验

关联 [#158](https://github.com/wobuhui666/TV/issues/158)：`leanback-armeabi_v7a-coexist.apk` 在线升级提示签名错误。

最近三个正式版的 ARMv7 共存包使用相同证书，清单也指向正确的共存包。客户端原先把签名数据缺失归为签名不同；修复分别报告当前应用和下载包的签名读取失败，保留完整签名集合比较及拒绝安装行为。APK 内容检查改用 ZIP 枚举，避免调用 Android API 26 才提供的 `ZipFile.stream()`。

## 版本与环境

- 本地修复提交：`3d9a4cdcb985b77065b66b1a82e2a6d5418b39a3`，分支 `fix/issue158-coexist-ota-signature`。
- 修复文件树：`c26646690ba6732d313d965e2dab0f5d6eaff32b`，基线 `884e6fe6ed4379476cfa782164b53b71ec5d1b11`。
- 远程验证快照：`fc5166c54c40b33e10f3b184ee6d7d8e85cbd2de`，分支 `verify/agent-test-2530dbe11095`，文件树 `c0bd41b082945d966b25de648c89b8c19beed911`。该快照包含修复、快照发送规则调整和验证报告初稿，生产源码与上述本地修复逐字节一致。
- Ubuntu、JDK 21、JUnit 4.13.2、SDK 37.0、Python 3.10、固定 Media3 提交 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`；本机约 2GB RAM、2GB swap。

## 正式发布包核验

以下包均通过 `apksigner verify --verbose --print-certs`，使用 v2 签名。证书 SHA-256 均为 `d02c97644246b64be6d3971c7a6604f95b06232d7c33a4333f9b00660a8f7d28`。`aapt dump badging` 确认包名为 `com.wobuhui666.android.tv`、ABI 为 `armeabi-v7a`、最低 API 为 24。

| 发布 tag | 版本码 | APK SHA-256 |
| --- | --- | --- |
| [build-48934761880-1](https://github.com/wobuhui666/TV/releases/tag/build-48934761880-1) | 220215462 | `471457d063db615ecfad512e89c0b233babc54f6b3e2c2ebae896b8712f1b2b5` |
| [build-50330897118-1](https://github.com/wobuhui666/TV/releases/tag/build-50330897118-1) | 220772212 | `4b4c47342e7bbd65825d38c7daee72bf8b6b155bf974cc12aeed59aa2b300425` |
| [build-50493792213-2](https://github.com/wobuhui666/TV/releases/tag/build-50493792213-2) | 220910261 | `32c070ae68bb2c2afb39f30fd190cf41e131a5e0137fbd3d0742726284fb8001` |

三份 APK 的大小与 SHA-256 均匹配各自的 `leanback-coexist.json` 及 GitHub 资产摘要；当前生产 `UpdateManifest.parse` 与 `UpdateApkValidator.validateContents` 也通过三份实际文件的验证。

## 回归结果

| 检查 | 结果 |
| --- | --- |
| 更新模块独立 JVM 回归 | 71 项通过，覆盖六个 `*Test` 类 |
| `python3 -m unittest discover -s tools/tests -p test_ota_release.py` | 14 项通过 |
| `:app:testLeanbackArm64_v8aDebugUnitTest` | 1,542 项通过，零失败、错误或跳过；其中更新模块 71 项 |
| `:catvod:testDebugUnitTest`、`:quickjs:testDebugUnitTest` | 分别 263、29 项通过，零失败、错误或跳过 |
| Gson 与 Python Spider API | Gson 2.2.4／2.8.5／2.14.0 各 22 项通过；2,303 个生产类的方法引用检查通过；Python 12 项通过 |
| TV ARM64 Debug、手机 ARM64 Debug | 构建成功，下载 APK 的签名、包名和 ABI 核对通过 |
| `:app:lintLeanbackArm64_v8aDebug` | 与基线相比零新增 Error、零新增 Warning；Error 从 109 降到 108，消除 `ZipFile.stream()` 的 API 26 调用 |
| TV ARMv7／ARM64 标准版与共存版签名 Release | 四包构建成功；ZIP、包名、ABI、最低 API 24、版本与 v2 签名核对通过，证书与上一正式版一致 |

独立 JVM 回归用 `javac --release 21` 编译当前九个生产类和六个测试类，使用 Gradle 生成的 ARM64 Debug `BuildConfig`、SDK 37.0 API、生产 OkHttp 5.5.0 与测试 JSON 20250517。覆盖完整签名集合、顺序差异、重复证书去重、证书不同、缺失／空／异常集合、两种 ABI、缺失 Manifest／DEX、损坏 ZIP，以及签名读取失败后的下载停止和临时文件清理。它未调用 Android 系统的 `PackageManager`。

完整变体本地构建曾遇到未缓存依赖、堆空间不足和持续换页，未生成 JUnit XML；2026-12-22 的完整单测和 APK 结果来自 GitHub Actions，已读取实际 JUnit XML。

运行链接：[单测与兼容检查](https://github.com/wobuhui666/TV/actions/runs/51089505830)、[TV Debug](https://github.com/wobuhui666/TV/actions/runs/51089836397)、[手机 Debug](https://github.com/wobuhui666/TV/actions/runs/51089843300)、[Lint](https://github.com/wobuhui666/TV/actions/runs/51089847047)、[四包签名构建](https://github.com/wobuhui666/TV/actions/runs/51090374887)。单测、两个 Debug 构建和签名构建均为 `completed / success`，源码 SHA 均为上述快照。

当前 Lint 和[基线 Lint](https://github.com/wobuhui666/TV/actions/runs/51092203042) 均因既有问题返回 `failure`。基线为 `884e6fe6ed4379476cfa782164b53b71ec5d1b11`；使用 `.github/scripts/compare-lint-reports.py` 对照两份完整 XML，零新增错误或警告，414 个 Warning 与 6 个 Hint 数量不变。完整 Lint 尚未清零。

两份 Debug APK 均为独立包名 `com.fongmi.android.tv.agent`，版本 `5.8.7 / 587`、ABI `arm64-v8a`，仅用于验证。

| Debug APK | SHA-256 |
| --- | --- |
| TV | `f6ac75f8f25ab987c5f92e172453cdfff02213e7acc40eb4cac0f8ed4801aa5b` |
| 手机 | `8aaec6de9048418c40e408bf25698b396cce6ca8f8db99a052fffa7cec5764fb` |

## 签名安装包

[下载四包构建产物](https://github.com/wobuhui666/TV/actions/runs/51090374887/artifacts/17561393465)，版本 `5.8.7+20261222.150427 / 221115067`。该次构建使用 `artifact_only=true`，APK 保留 14 天，未更新正式 OTA；解压后可取得 ARMv7 共存包 `leanback-armeabi_v7a-coexist.apk`。

| 文件 | SHA-256 |
| --- | --- |
| `leanback-arm64_v8a.apk` | `04f4c6a252f81d62277c8465cce6c27cc0b0c54fd84195d48d12cc8869327753` |
| `leanback-armeabi_v7a.apk` | `98578ca23267976768f8b23609a8f345bf15621d155eb07e5df540a3249b3de5` |
| `leanback-arm64_v8a-coexist.apk` | `a84cba2d211991f32bf71d73dea7b4d23b14f07cb91cb58a72abccc9b0165a3d` |
| `leanback-armeabi_v7a-coexist.apk` | `56713da8d70387ff83978b0937a1b52f851f0086729ebd46d49cb58356f66b37` |

四包的证书 SHA-256 均与上述正式版一致，DEX 内包含新错误分类。校验摘要见 [verification.json](verification.json)。

## 覆盖限制

未连接 Android 设备，尚不能确认报告者已装版本的证书，或复现其系统返回的签名数据。正式包证书一致只能排除上述三个版本之间的换签，不能证明设备上的安装包来自这些发布。修复解决错误分类和 API 24 的内容检查兼容性；不据此宣称该设备的在线升级已经恢复。

使用方式及完整错误提示见[应用更新说明](../../../ota-updates.md)。原始构建日志、依赖和 APK 保留在文档目录外。
