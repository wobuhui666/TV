# ARMv7 共存版 OTA 签名校验

关联 [#158](https://github.com/wobuhui666/TV/issues/158)：`leanback-armeabi_v7a-coexist.apk` 在线升级提示签名错误。

最近三个正式版的 ARMv7 共存包使用相同证书，清单也指向正确的共存包。客户端原先把签名数据缺失归为签名不同；修复分别报告当前应用和下载包的签名读取失败，保留完整签名集合比较及拒绝安装行为。APK 内容检查改用 ZIP 枚举，避免调用 Android API 26 才提供的 `ZipFile.stream()`。

## 版本与环境

- 本地修复提交：`3d9a4cdcb985b77065b66b1a82e2a6d5418b39a3`，分支 `fix/issue158-coexist-ota-signature`。
- 修复文件树：`c26646690ba6732d313d965e2dab0f5d6eaff32b`，基线 `884e6fe6ed4379476cfa782164b53b71ec5d1b11`。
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
| TV ARM64 Debug 变体更新单测 | 未完成；本地编译停在主应用 Kotlin，未生成 JUnit XML |
| TV ARMv7 共存 Debug、手机 ARM64 共存 Debug | 未完成；任务配置检查进程退出 143，未取得构建结果 |
| TV ARMv7 共存 Debug lint | 未完成；同一任务配置检查未取得结果 |

独立 JVM 回归用 `javac --release 21` 编译当前九个生产类和六个测试类，使用 Gradle 生成的 ARM64 Debug `BuildConfig`、SDK 37.0 API、生产 OkHttp 5.5.0 与测试 JSON 20250517。覆盖完整签名集合、顺序差异、重复证书去重、证书不同、缺失／空／异常集合、两种 ABI、缺失 Manifest／DEX、损坏 ZIP，以及签名读取失败后的下载停止和临时文件清理。它未调用 Android 系统的 `PackageManager`。

完整变体构建先后遇到未缓存依赖、堆空间不足和持续换页。本地尝试在编译停滞后停止，独立 JVM 回归与正式包核验通过。2026-12-22 继续用隔离快照执行 GitHub Actions 验证，完整 Android 单测、APK 构建和 lint 结果将在本报告记录。

## 覆盖限制

未连接 Android 设备，尚不能确认报告者已装版本的证书，或复现其系统返回的签名数据。正式包证书一致只能排除上述三个版本之间的换签，不能证明设备上的安装包来自这些发布。修复解决错误分类和 API 24 的内容检查兼容性；不据此宣称该设备的在线升级已经恢复。

使用方式及完整错误提示见[应用更新说明](../../../ota-updates.md)。原始构建日志、依赖和 APK 保留在文档目录外。
