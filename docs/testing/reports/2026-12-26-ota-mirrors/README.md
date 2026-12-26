# OTA 选线、签名和更新弹窗验证

2026-12-26 在 Ubuntu、JDK 21、Python 3.10、Android SDK 37.0 和 X20（Android 13、ARM64）上验证。实现提交为 [`1e67c2779ebfa44ff2c6cf59c51925a15c30dee2`](https://github.com/wobuhui666/TV/commit/1e67c2779ebfa44ff2c6cf59c51925a15c30dee2)，对照版本为 `4aa23e85f8c5441ba4a81efba76919d6ee3d4c21`。配置和回退规则见[应用更新与发布](../../../ota-updates.md)。

## 选线和下载

在同一台机器上用三个本地 HTTP 地址提供 107,221,056 字节的标准版 ARM64 正式包。第一个地址在发送响应头前延迟指定时间，第二个返回 503，第三个立即响应。两个可用地址均支持 Range。预热后交替运行新旧下载器，每组各五次。下表给出从开始下载到校验完成并落盘的中位耗时。每次结果均与原始文件逐字节一致。

| 首个地址延迟 | 原版顺序下载 | 并发测速后下载 |
| --- | ---: | ---: |
| 2,500 ms | 3,446 ms | 1,603 ms |
| 0 ms | 1,606 ms | 1,610 ms |

公网测试下载了 [build-51872081623-1](https://github.com/wobuhui666/TV/releases/tag/build-51872081623-1) 的两个包。该版清单未启用 HF。用新客户端的 JVM 下载器做单次采样，耗时包含测速、下载、大小、SHA-256 和 APK 内容校验，不含检查版本的时间。

| 版本 | 首选地址 | 选线 | 到落盘 |
| --- | --- | ---: | ---: |
| 标准 ARM64 | gh-proxy.com | 306 ms | 5,731 ms |
| 共存 ARMv7 | github.com | 218 ms | 2,480 ms |

对标准 ARM64 包另做并发请求，GitHub、gh-proxy.com、gh-proxy.org、v4、v6、cdn、ghproxy.net、ghfile.geekertao.top 均返回 206，前 128 KiB 与原包一致。ghfast.top 本次未能解析。测速以首段有效数据到达时间为准，无法保证后续整包吞吐量。

## 验证范围

| 检查 | 结果 |
| --- | --- |
| [JVM 单测](https://github.com/wobuhui666/TV/actions/runs/51900849796) | 读取 JUnit XML，app 1,639（含 OTA 79）、catvod 263、quickjs 29，均通过，无跳过 |
| ARM64 Debug | [TV](https://github.com/wobuhui666/TV/actions/runs/51900847467) 和[手机](https://github.com/wobuhui666/TV/actions/runs/51900747253)均构建成功 |
| X20 测试 | [TV 测试双包](https://github.com/wobuhui666/TV/actions/runs/51898598872)的签名查询、选线、切换线路、进度重置、校验和取消焦点共 2 项通过 |
| 发布工具 | Python 3.10 的 `test_ota_release.py` 共 19 项通过。两个发布工作流通过 actionlint 检查 |
| 证书检查 | 现有正式版两个包名、两种 ABI 共 4 个 APK 均匹配 [#158 的证书](../2026-12-21-issue158-ota-signature/README.md)，使用独立调试签名的预览包被拒绝 |

单测与两个 Debug 构建使用隔离快照 `509981fb8a0066814a1b1a22ac0219ac7a64ce82`，其 `app/src` 与实现提交相同。X20 仪器测试用的是调整窄屏换行和说明焦点前的快照 `05493fabd4c58228b8920f467629b7fee207db0a`，该快照的[单测](https://github.com/wobuhui666/TV/actions/runs/51898571701)和[手机构建](https://github.com/wobuhui666/TV/actions/runs/51898602847)也通过。签名查询对比独立测试应用的已安装证书及自身 APK 证书，未覆盖安装用户应用。测试包均已卸载。

## 签名构建

[签名构建](https://github.com/wobuhui666/TV/actions/runs/51901114350)使用实现提交和 `artifact_only=true`。标准版和共存版的 ARM64、ARMv7 四包版本均为 `5.8.7+20261226.051033`（221425033）。下载后核对了 GitHub 产物摘要，并用 SDK 37.0.0 的 apksigner 和 aapt 验证四包的历史证书、包名、版本、最低 API 24 和 ABI。详见[文件大小、证书和 SHA-256](verification.json)。

用这四个 APK 在本地模拟 HF 提交成功的清单。分别让 hf-mirror.com、hf-cdn.sufy.com、huggingface.co 和 v6.gh-proxy.org 中的一个地址提供文件，其余 11 个返回 503。四次客户端都选中了唯一可用的地址，落盘文件与签名包逐字节一致。

## 弹窗预览和 HF 限制

X20 上用独立预览程序加载最终的弹窗代码和布局，模拟下载进度、速度和手机 360 dp 窗宽。另检查了浅色模式及长更新说明。截图仅裁去外围空白和系统栏，TV 图上下分别为确认和下载状态。

[TV 更新与下载](tv.png) · [手机窄屏下载](mobile.png)

HF 官方和两个镜像按提交读取同一份仓库文件，复测均返回 200 且内容一致。hf-cdn.sufy.com 曾返回 503。使用 huggingface_hub 1.3.4 在本地拦截提交，核对四个 APK 的文件名和每个文件的 SHA-256。没有向 HF 上传现有正式版，没有触发正式发布。真实 HF 大文件上传与镜像下载需在首次正式同步后验证。
