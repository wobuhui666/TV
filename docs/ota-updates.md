# 应用更新与发布

普通版本不在启动时弹出更新对话框。用户在设置中点检查更新，查看版本说明后再确认下载。云控只用于值得主动提醒的重要版本：提示仍可取消，不会自动下载或强制安装。

## 发布来源与校验

客户端只读取本项目 `wobuhui666/TV` 的发布，TV 清单入口为：

```text
https://github.com/wobuhui666/TV/releases/latest/download/leanback.json
```

客户端并发检查 GitHub、gh-proxy.com 和 ghfast.top 的版本清单，先采用通过格式、包名、模式和 ABI 检查且版本高于本机的清单。如果先收到旧版或同版本清单，会继续等待其他来源。重要版本提醒策略仍按原顺序读取，关闭提醒的有效策略立即生效。

确认更新前，弹窗显示版本、大小和更新说明。确认后，如果安装包至少为 1 MiB，且有多个来源和 SHA-256，客户端会并发读取各线路的前 128 KiB。每条测速请求最多等待 5 秒，首条有效线路可立即开始下载。

- GitHub 线路包括官方直连、gh-proxy.com、gh-proxy.org 及其 v4、v6、cdn 子域、ghfast.top、ghproxy.net、ghfile.geekertao.top 和 gh.jsdelivr.fyi。
- 支持 HF 的清单还会启用 huggingface.co、hf-mirror.com 和 hf-cdn.sufy.com。新增的下载站只提供 APK，不提供更新策略或版本清单。

安装包至少为 16 MiB 且开始下载时已有线路通过 HTTP Range 测试，正式客户端会自动并行下载不同区间，**最多四路**。实际路数取决于可用线路和剩余分段。四路上限只针对 APK 分段传输，前缀测速单独进行。五路仅用于[对照测试](testing/reports/2026-12-26-ota-adaptive/README.md)，客户端不会自动增至五路。弹窗显示当前并行路数或域名、合计速度和进度。每段响应必须返回 206，且 Content-Range 与请求范围和清单大小一致。

新连接可能先慢后快。客户端按每段请求独立计速，至少观察两个完整的 3 秒窗口，再决定是否因速度换线。

- 如果当前速度比上个窗口增加至少 128 KiB/s 且超过上次的 1.5 倍，继续观察。按当前速度预计两秒内能完成的分段也保留原连接。
- 已完成分段的空闲线路若速度超过两个窗口中较高值的 1.5 倍，可接手剩余数据。没有这样的快线时，只有连续两个窗口都低于 768 KiB/s 才尝试备用线路。
- 空闲线路也可提前分担较长分段的尾部，原连接继续下载前面的部分。断流无需等待测速窗口，换线后从已写入的下一字节继续。

若分段线路耗尽或合并后的大小、SHA-256 不匹配，客户端丢弃临时文件并从单一来源重新下载。小包和不支持 Range 的站点仍可使用整包下载，失败后尝试下一条线路。

整包通过完整性校验后，再核对包名、版本、签名和 ABI。任何一项不匹配或文件保存失败都会停止更新。只有全部通过才交给 Android 安装器。取消会停止测速和下载，清理本次临时文件，不会触发安装。

清单里的 GitHub URL 固定到 `build-<run_id>-<run_attempt>`。重新运行工作流使用新的 attempt tag，不覆盖已发布安装包。

标准版（`com.fongmi.android.tv`）读取 `leanback.json`，共存版（`com.wobuhui666.android.tv`）读取 `leanback-coexist.json`，并只下载对应包名和 ABI 的安装包。

部分 Android 9、10 和 13 系统需要 `GET_SIGNATURES` 才会读取下载包的证书。Android 9 及以上查询下载包时同时请求 `GET_SIGNATURES` 和 `GET_SIGNING_CERTIFICATES`，校验时只比较已装应用与下载包的完整当前签名集合。Android 7 和 8 继续使用 `GET_SIGNATURES`。

签名校验分别报告“无法读取当前应用的签名”“无法读取下载的安装包签名”和“签名不同”。前两种表示系统未提供可用的证书，不能据此判断签名不同；三种情况都会停止更新。遇到签名错误，请保留已装应用，并记录当前版本、下载来源、设备型号、Android 版本及完整提示。

ARMv7 共存版签名问题的正式包证书核验、回归与构建结果见 [#158 验证报告](testing/reports/2026-12-21-issue158-ota-signature/README.md)。

清单示例（哈希及大小仅为字段说明）：

```json
{
  "schema": 1,
  "code": 214537600,
  "name": "5.5.5+20261007.120000",
  "desc": "完善遥控操作和更新下载",
  "packageName": "com.fongmi.android.tv",
  "mode": "leanback",
  "assets": {
    "arm64_v8a": {
      "url": "https://github.com/wobuhui666/TV/releases/download/build-37500000000-1/leanback-arm64_v8a.apk",
      "size": 123456,
      "sha256": "<实际文件的 64 位十六进制 SHA-256>"
    },
    "armeabi_v7a": {
      "url": "https://github.com/wobuhui666/TV/releases/download/build-37500000000-1/leanback-armeabi_v7a.apk",
      "size": 123456,
      "sha256": "<实际文件的 64 位十六进制 SHA-256>"
    }
  }
}
```

两个 release workflow 使用同一个按 Git ref 分组的 concurrency，避免自动和手动发布同时覆盖 latest。只有 `ui/apple-tv-redesign` 分支发布为正式 latest；其他分支发布 prerelease，不进入正式 OTA。修改云控文件不会触发自动构建。手动运行 workflow 可填写 `release_notes` 作为应用内更新说明；留空或由 push 触发时，使用当前提交标题。说明经环境变量及带引号的命令参数传入，保留换行和字面内容。

每次发布 job 开始时，`tools/ota-release.py version` 一次性生成两种 ABI 共用的版本：

- `TV_VERSION_CODE`：当前 UTC 秒数减去 2020-01-01 UTC 秒数，再加 `1000000`，限制在 Android 支持的整数范围内。
- `TV_VERSION_NAME`：`5.8.7+YYYYMMDD.HHMMSS`，时间为 UTC。
- 本地未设置上述环境变量时使用与 FongMi 5.8.7 同步的 `587` / `5.8.7`，方便已有开发构建；正式 OTA 生成器会拒绝此默认版本码。

构建后生成器从实际 `output-metadata.json` 读取版本与包名，要求 ARM64、ARMv7 两个 APK 都存在且版本一致，验证 ZIP、二进制 Manifest、DEX 和 native ABI，再计算文件大小和 SHA-256。清单与 APK 先上传到同一个 draft release，全部上传成功后才发布并按分支设置 latest；清单生成或上传失败则停止发布。

上传前，两个工作流都用 Android SDK 的 `apksigner verify --print-certs` 验证每个待发布 APK。证书 SHA-256 必须与 [#158 核验的历史发布证书](testing/reports/2026-12-21-issue158-ota-signature/README.md) 一致。签名无效、缺失或出现其他签名者时，工作流会在上传到 GitHub 和 HF 前停止。

目前 release workflow 只构建 leanback；未来若发布 mobile，应单独生成并上传 `mobile.json`，不能复用 TV 的清单。

## Hugging Face 镜像发布

在 GitHub Actions 仓库变量 `TV_OTA_HF_REPO` 指定公开 Dataset，格式为 `账号/仓库名`。本项目使用 [tvdistribution/tv-ota](https://huggingface.co/datasets/tvdistribution/tv-ota)。将仅有目标仓库写入权限的令牌存入 Actions Secret `TV_OTA_HF_TOKEN`。客户端只发起匿名下载。

两个发布工作流只在正式分支发布时同步，预发布和仅构建产物的任务跳过。发布工具核对已签名 APK 的文件名、GitHub tag、大小、SHA-256、包结构和 ABI，将本次发布的标准版及可用的共存版 APK 一起上传，不重新打包或签名。成功后为清单增加 `hfRepo` 和 `hfRevision`，后者为本次 HF 提交的 40 位哈希。客户端使用 `/datasets/<hfRepo>/resolve/<hfRevision>/<原始 APK 文件名>`，避免新版本覆盖旧下载地址。

未配置、上传失败或旧清单缺少这两个字段时，GitHub 发布和原有更新仍可用。移除 `TV_OTA_HF_REPO` 可关闭后续同步。旧客户端会忽略新增字段。

## 重要版本提醒

配置文件是默认分支上的 [`ota/policy.json`](../ota/policy.json)，客户端入口为：

```text
https://raw.githubusercontent.com/wobuhui666/TV/ui/apple-tv-redesign/ota/policy.json
```

默认配置关闭提示。启用前先发布目标版本并确认 latest 清单可获取，再将 `popup.enabled` 设为 `true`、`popup.code` 设为该清单的实际版本码，同时指定允许提醒的已安装版本范围及有效期：

```json
{
  "schema": 1,
  "popup": {
    "enabled": true,
    "code": 214537600,
    "minCode": 555,
    "maxCode": 214537599,
    "expiresAt": 1791547200
  }
}
```

`expiresAt` 是必填的 UTC Unix 秒时间戳，应设置为未来的短期截止时间。上例仅演示结构，请按实际发布时间调整。只有目标版本与最新清单匹配、设备版本在范围内且策略未过期时才允许提示，`minCode` 或 `maxCode` 为 `0` 时表示该侧不限制。每个目标版本只提示一次，取消不会影响未来版本的提醒。后台自动检查最多每 24 小时一次，手动检查每次重新请求。关闭 `enabled`、策略缺失、格式错误、联网失败或过期都按不提示处理。手动检查不依赖云控提醒开关。

## 本地检查发布工具

```bash
python3 -m unittest discover -s tools/tests -p 'test_ota_release.py'
python3 tools/ota-release.py version --started-at 2026-10-07T12:00:00Z
python3 tools/ota-release.py manifest \
  --apk-root app/build/outputs/apk \
  --repository wobuhui666/TV \
  --tag build-37500000000-1 \
  --mode leanback \
  --output app/build/outputs/ota/leanback.json
```
