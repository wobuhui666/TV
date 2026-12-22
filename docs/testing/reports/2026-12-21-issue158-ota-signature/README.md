# ARMv7 共存版 OTA 签名校验

[#158](https://github.com/wobuhui666/TV/issues/158) 反馈 `leanback-armeabi_v7a-coexist.apk` 在线升级提示签名错误。

核验的三个正式版 ARMv7 共存包使用相同证书。在部分 Android 9、10 和 13 系统上，查询下载包时仅传入 `GET_SIGNING_CERTIFICATES` 会导致系统跳过证书收集。修复后，API 28 及以上查询下载包时同时传入 `GET_SIGNATURES` 和 `GET_SIGNING_CERTIFICATES`，只比较已装应用与下载包的完整当前签名集合。API 24 至 27 继续使用 `GET_SIGNATURES`。

客户端分别提示当前应用签名不可读、下载包签名不可读和签名不同，三种情况都会停止更新。APK 内容检查改用 ZIP 枚举，兼容 Android 7。

## 版本与环境

- 测试提交 `22c7a5f78bfb23b1e9227f8aaa18e24fd027034e`，分支 `fix/issue158-coexist-ota-signature`。
- 文件树 `6868b4c2ee05db147e711c07579392dc35e2392c`，基线 `884e6fe6ed4379476cfa782164b53b71ec5d1b11`。
- Ubuntu、JDK 21、JUnit 4.13.2、SDK 37.0、Python 3.10、固定 Media3 提交 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`。本机约有 2 GB 内存和 2 GB 交换空间。

## 正式发布包核验

以下包均通过 `apksigner verify --verbose --print-certs`，使用 v2 签名。证书 SHA-256 均为 `d02c97644246b64be6d3971c7a6604f95b06232d7c33a4333f9b00660a8f7d28`。`aapt dump badging` 确认包名为 `com.wobuhui666.android.tv`、ABI 为 `armeabi-v7a`、最低 API 为 24。

| 发布 tag | 版本码 | APK SHA-256 |
| --- | --- | --- |
| [build-48934761880-1](https://github.com/wobuhui666/TV/releases/tag/build-48934761880-1) | 220215462 | `471457d063db615ecfad512e89c0b233babc54f6b3e2c2ebae896b8712f1b2b5` |
| [build-50330897118-1](https://github.com/wobuhui666/TV/releases/tag/build-50330897118-1) | 220772212 | `4b4c47342e7bbd65825d38c7daee72bf8b6b155bf974cc12aeed59aa2b300425` |
| [build-50493792213-2](https://github.com/wobuhui666/TV/releases/tag/build-50493792213-2) | 220910261 | `32c070ae68bb2c2afb39f30fd190cf41e131a5e0137fbd3d0742726284fb8001` |

三份 APK 的大小与 SHA-256 均匹配各自的 `leanback-coexist.json` 及 GitHub 资产摘要。三份清单和 APK 也分别通过了 `UpdateManifest.parse` 和 `UpdateApkValidator.validateContents` 校验。

## 下载包签名查询对照

使用上述三个正式 APK 和本次签名包，按版本码依次组成三组升级。在 JVM 中分别运行修复前（`dc57de98d`）和修复后（`22c7a5f78`）的 `UpdateApkValidator.validate`，使用 AOSP 对应版本的 `getPackageArchiveInfo` 及签名字段填充逻辑。包名与版本取自 `aapt`，证书由 SDK 的 `apksig` 读取。其余系统接口由测试替身提供。

| AOSP 版本 | 修复前 | 修复后 |
| --- | --- | --- |
| 7.0.0_r1、8.1.0_r1 | 通过 | 通过 |
| [9.0.0_r61](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-9.0.0_r61/core/java/android/content/pm/PackageManager.java#L4812)、[10.0.0_r47](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-10.0.0_r47/core/java/android/content/pm/PackageManager.java#L5588)、[13.0.0_r1](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-13.0.0_r1/core/java/android/content/pm/PackageManager.java#L8068) | 未收集证书，报 `APK_SIGNATURE_UNAVAILABLE` | 通过 |
| [13.0.0_r74](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-13.0.0_r74/core/java/android/content/pm/PackageManager.java#L8068) | 通过 | 通过 |

修复后 18 组模拟校验全部通过。在 API 28 及以上的模拟中，下载包只有旧签名字段时，12 次均报告下载包签名不可读。当前签名不一致时，12 次均报告签名不同并停止更新。

## 回归结果

| 检查 | 结果 |
| --- | --- |
| 更新模块独立 JVM 回归 | 73 项通过，覆盖六个 `*Test` 类 |
| `python3 -m unittest discover -s tools/tests -p test_ota_release.py` | 14 项通过 |
| `:app:testLeanbackArm64_v8aDebugUnitTest` | 1,544 项全部通过，含更新模块 73 项，无跳过 |
| `:catvod:testDebugUnitTest`、`:quickjs:testDebugUnitTest` | 分别 263、29 项通过，零失败、错误或跳过 |
| Gson 与 Python Spider API | Gson 2.2.4／2.8.5／2.14.0 各 22 项通过，2,303 个生产类的方法引用检查通过，Python 12 项通过 |
| TV ARM64 Debug、手机 ARM64 Debug | 构建成功，下载 APK 的签名、包名和 ABI 核对通过 |
| `:app:lintLeanbackArm64_v8aDebug` | 移除了需要 API 26 的 `ZipFile.stream()` 调用，错误数从 109 降到 108，无新增错误或警告 |
| TV ARMv7／ARM64 标准版与共存版签名 Release | 四包构建成功，ZIP、包名、ABI、最低 API 24、版本与 v2 签名核对通过，证书与上一正式版一致 |

独立 JVM 回归用 `javac --release 21` 编译当前九个生产类和六个测试类，使用 Gradle 生成的 ARM64 Debug `BuildConfig`、SDK 37.0 API、生产 OkHttp 5.5.0 与测试 JSON 20250517。覆盖新旧系统的下载包查询标志、完整签名集合、顺序差异、重复证书去重、证书不同、缺失／空／异常集合、两种 ABI、缺失 Manifest／DEX、损坏 ZIP，以及签名读取失败后的下载停止和临时文件清理。

完整变体本地构建曾遇到未缓存依赖、堆空间不足和持续换页，未生成 JUnit XML。2026-12-22 的完整单测和 APK 结果来自 GitHub Actions，已读取实际 JUnit XML。

GitHub Actions 运行记录包括[单测与兼容检查](https://github.com/wobuhui666/TV/actions/runs/51105555319)、[TV Debug](https://github.com/wobuhui666/TV/actions/runs/51105730658)、[手机 Debug](https://github.com/wobuhui666/TV/actions/runs/51105744598)、[Lint](https://github.com/wobuhui666/TV/actions/runs/51105716650)、[四包签名构建](https://github.com/wobuhui666/TV/actions/runs/51105939938)。五项任务均使用上述测试提交，除 Lint 外均成功。

当前 Lint 和[基线 Lint](https://github.com/wobuhui666/TV/actions/runs/51092203042) 均因既有问题返回 `failure`。使用 `.github/scripts/compare-lint-reports.py` 对照两份完整 XML，未发现新增错误或警告，仍有 414 个 Warning 和 6 个 Hint。

两份 Debug APK 均为独立包名 `com.fongmi.android.tv.agent`，版本 `5.8.7 / 587`、ABI `arm64-v8a`，仅用于验证。

| Debug APK | SHA-256 |
| --- | --- |
| TV | `d15175ace5f06e2cffc54a3000bccdeb70e50ee77d00958679d862bee263bea6` |
| 手机 | `a90bc25f36de73f455dcc746c84f4a9c0a23a15fea0104bd7f12d5842418b1e4` |

## 签名安装包

[下载四包构建产物](https://github.com/wobuhui666/TV/actions/runs/51105939938/artifacts/17567282006)，版本 `5.8.7+20261222.161214 / 221119134`。本次构建使用 `artifact_only=true`，未更新正式 OTA。GitHub 标记的产物到期时间为 2026-12-23 16:11 UTC。解压后可取得 ARMv7 共存包 `leanback-armeabi_v7a-coexist.apk`。

下载包由已安装的客户端校验。如果旧版因上述问题无法在线更新，可从可信来源下载包名、ABI 和签名均与当前安装匹配的新版 APK，手动覆盖安装一次。请保留原应用和数据。

| 文件 | SHA-256 |
| --- | --- |
| `leanback-arm64_v8a.apk` | `db7dab2b7747fc85521143c58584201c8c7690a0f05ddd6b3356a4ff3d3aeaa9` |
| `leanback-armeabi_v7a.apk` | `6bc83b29d7608823c2e2c4fb4acb8c5b01205cfdfa9668b13563b573ab0f6aee` |
| `leanback-arm64_v8a-coexist.apk` | `0948ae8562548b93ac01cda6396cb2ab8e9a7e1e246ba009e82d68a6469b08cc` |
| `leanback-armeabi_v7a-coexist.apk` | `760d28d9855342c45d570c9d100582a54bc8860961a96a040a4075c9bc688d54` |

四包的证书 SHA-256 均与上述正式版一致。用 `dexdump` 确认四包均在查询下载包前加入了 `GET_SIGNATURES`，且包含新的错误分类。校验摘要见 [verification.json](verification.json)。

## 覆盖限制

未连接 Android 设备，尚不能确认报告者已装版本的证书，或复现其系统返回的签名数据。正式包证书一致只能排除上述三个版本之间的换签，不能证明设备上的安装包来自这些发布。上述模拟未执行系统安装流程，报告者设备能否在线升级仍待实测。

使用方式及完整错误提示见[应用更新说明](../../../ota-updates.md)。原始构建日志、依赖和 APK 保留在文档目录外。
