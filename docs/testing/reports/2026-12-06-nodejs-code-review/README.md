# Node.js 猫源接入代码审查

审查与修复分支：`feat/nodejs-cat-source`。初次审查提交：`90e707695d8de4405a5c55509171d5685c194531`；功能改动基准：`07d26ddddb`。下列发现和首次复现记录保留修复前的结果。

## 修复与验证

- 初始化失败不缓存 `SpiderNull`；下一次请求可以重试，并销毁初始化失败的实例。
- 待接受的新包失败后恢复已接受版本，记录被拒绝的程序／配置哈希组合，避免反复执行同一坏包；新版本仍可更新。启动或配置读取失败时自动重启旧版，应用层拒绝配置时先恢复磁盘旧版，下一次加载使用旧版。
- Node 请求和异步回调传递请求编号；网页登录恢复原任务的交互权限、页面所有者和取消状态，主线程打开前再次检查。后台、已结束、已取消和页面已退出的回调返回失败。
- Web URL 和 Cookie URL 仅归一化 `127.0.0.1`／`localhost`，保留外部主机和 HTTPS 地址。
- X20 实机发现 IPv6 本机别名 `ip6-localhost` 被 DoH 拒绝。已补充本机别名和 IP 字面量旁路，6 项 DNS 生命周期／地址解析专项及实机加载通过。

最终验证提交：`6560ae629ec70f4ac56412cd7bdf0080081e5b65`。完整结果与 APK 校验值见 [verification.json](verification.json)。

| 检查 | 结果 | 证据与范围 |
| --- | --- | --- |
| 本地专项 | Node.js 29、下载 4、应用 9、DNS 6 项及 JS 并发 1 项通过 | JDK 21、Gradle 9.1.0；应用改用 in-process 编译与 1536 MiB heap 后通过 |
| 完整 JVM 回归 | 1,822 项通过，失败／错误／跳过均为 0 | app 1,493、catvod 253、QuickJS 28、WASM 19、Node.js 29；[完整 CI](https://github.com/wobuhui666/TV/actions/runs/47656501689) |
| TV／手机构建 | 两个 ARM64 Debug 变体与 TV 测试 APK 构建通过 | 同一完整 CI；Node JNI 与固定 Media3 校验通过 |
| TV lint 比较 | 新增 Error 0；基准与当前均为 Error 109、Warning 411、Hint 6 | 基准 `90e707695d8de4405a5c55509171d5685c194531`；比较器另记录 4 条 Warning 指纹，含缓存 JAR 路径和现有 Manifest 条目，不表示全仓库 lint 清零 |
| X20 集成 | `OK (1 test)`，17.802 秒 | Android 10／API 29、ARM64；[隔离包构建](https://github.com/wobuhui666/TV/actions/runs/47656695574)，设备 APK SHA-256 与 CI 完全一致 |
| X20 当前应用与原猫源 | 更新后配置、首页、分类及海报加载通过 | `com.fongmi.android.tv.sourceprobe`；原数据 5 个文件恢复前后 SHA-256 一致；设备安装 APK 与完整 CI 产物一致 |

实机检查使用真实 Node 子进程和 HTTP 桥接，覆盖配置加载、首页／详情／播放 URL、后台及迟到网页登录拒绝、主动网页登录、新包启动失败自动恢复旧版、重复加载已拒绝更新及切到非 Node 配置后进程退出。使用合成来源和登录页；真实账号授权、实际媒体解码／长播、手机实机界面、ARMv7 和断电恢复未覆盖。

首次设备运行被厂商锁屏清理强制停止；唤醒后发现 IPv6 本机别名解析问题，修复后整项通过。验证结束已卸载两个隔离测试包、移除设备上的临时传输文件，并恢复原显示／电源设置。原始日志保存在本机临时目录，未提交。

用户随后报告当前应用仍报错，检查确认其打开的 `com.fongmi.android.tv.sourceprobe` 仍是旧 APK，隔离验证没有更新该包。实际堆栈为 `SecurityException: getFileStore`，旧 APK 缺少已有的下载可用空间兼容修复。因新旧调试签名不同，先停止应用并备份数据库、文件和偏好设置，再替换同一包并在首次启动前恢复；5 个原数据文件的 SHA-256 全部一致，私有备份和旧 APK 保留在本机用于回退。

更新使用完整 CI 提交 `6560ae629e` 的官方 APK，安装后的 SHA-256 为 `a3bd5f837a707dd32fb5b4148a0a6ee09ee198d6f76677d7e7e181a2960e2b54`。保持原猫源配置，真实 Node 子进程成功启动，`/config`、源初始化和首页均返回 200；首页解析出 7 个分类、20 条内容。通过应用片库界面验证分类请求返回 200，分类响应含 20 条内容，图片代理返回 200，列表与海报正常显示。更新后未再观察到 `getFileStore` 异常，应用保留安装并停留在片库页面；本次未改显示／电源设置，传输临时文件已清理。

源未提供的可选 `homeVod`／`homeVideo` 路由返回 404，应用仍正常使用首页和分类内容。未配置直播源的后台初始化记录了空 URL 异常，未显示点播配置错误；直播、真实账号授权和实际视频播放不在这次当前应用检查范围内。原始配置、URL、日志和截图均留在本机私有临时目录，未提交。

回归源码位于 `NodeLoaderTest`、`NodeClientTest`、`NodeBridgeTest`、`NodeBundleRollbackTest` 和 `nodejs/src/test/js/bootstrap.test.cjs`。`NodeRuntimeAndroidTest` 增加后台／迟到回调拒绝、主动登录和坏包自动回退／再次加载检查。CI 已加入 bootstrap 并发检查。

## 修复前的发现

| 优先级 | 问题 | 触发条件与影响 | 代码位置 |
| --- | --- | --- | --- |
| P1 | 网页登录没有关联原请求的交互权限和页面所有者 | 后台请求或已取消的 Node 请求仍可发送 `openInternalWebview`；桥接直接转发，`WebActivity` 使用当前全局 Activity，可能在其他页面打开登录界面。跨 HTTP 的回调线程没有原请求的 `CallTimeout` 和 `Init.activityOwner` 上下文。 | `NodeClient.java:512`、`NodeRuntime.java:116`、`WebActivity.java:39` |
| P2 | 初始化失败的空源被长期缓存 | 首次 `/init` 暂时失败后，`computeIfAbsent` 存入 `SpiderNull`；相同 key 的下一次请求不会重新初始化，即使运行时或网络已恢复。只有清空加载器后才重试。 | `NodeLoader.java:37–48` |
| P2 | 拒绝新包后没有恢复已接受的旧包 | 新包通过哈希校验但启动或配置解析失败后，清理只停止运行时；磁盘上的 `active/.pending` 保留。后续加载优先读取这份有效哈希的新包，继续使用被拒绝的内容，`previous` 无法提供运行失败回退。 | `NodeClient.java:188–190,383–386`、`NodeBundle.java:392–402` |
| P2 | 外部网页登录 URL 被错误改写 | `normalizeInternalUrl` 只比较 HTTP 协议和端口，不核对目标主机。外部 URL 若碰巧使用运行时端口，会被改成 `127.0.0.1`，导致登录页或 Cookie 目标错误。 | `NodeClient.java:556–561` |

## 修复前的复现与结果

环境：Ubuntu、JDK 21、Gradle 9.1.0、Android SDK 37.0、仓库固定 Media3 composite。机器约 2 GiB 内存、2 GiB swap。测试依赖仓库实际编译出的 Node.js 和 CatVod 类及 Android mockable JAR。

| 检查 | 结果 | 验证范围 |
| --- | --- | --- |
| 原有 `:nodejs:testDebugUnitTest` | 14 项通过 | 原有配置、路由、签名及动作转换测试 |
| 临时 Node.js 复现用例 | 3 项失败，均为预期行为断言失败 | 后台禁交互作用域仍转发网页登录；外部主机被改成 localhost；显式 `fail(LoadedConfig)` 后重新准备包仍返回被拒绝的新内容 |
| 临时 `NodeLoaderReviewTest` | 1 项失败，符合审查发现 | 首次初始化抛出临时 IOException，第二次返回缓存的 `SpiderNull`，未创建恢复后的源 |
| 应用专项 Gradle 测试 | 未执行到测试阶段 | `:app:compileLeanbackArm64_v8aDebugKotlin` 因内存不足失败；不能计为通过 |

Node.js 加入临时用例后共执行 17 项：14 通过、3 失败、0 错误、0 跳过。加载器另外执行 1 项，断言失败。新增用例的失败用于复现缺陷，不是修复后的回归通过。

复现用例和原始构建输出位于本机 `/tmp/tv-nodejs-review-tests/`，未写入生产测试源集。Node.js 测试通过临时 init 脚本添加用例：

```sh
ANDROID_HOME=/data/android-sdk \
ANDROID_SDK_ROOT=/data/android-sdk \
MEDIA3_SOURCE_DIR=/data/TV/.media3 \
./gradlew \
    -I /data/tv-codespace-template/scripts/sdk-compat.init.gradle \
    -I /tmp/tv-nodejs-review-tests/review.init.gradle \
    :nodejs:testDebugUnitTest --no-daemon --max-workers=1 \
    '-Dorg.gradle.jvmargs=-Xmx768m -Dfile.encoding=UTF-8'
```

加载器复现用 `javac` 编译仓库原始 `NodeLoader.java`，用实际 CatVod 类运行 JUnit4；仅用 `App.get()` 返回 null、未使用的默认 `NodeRuntime` 入口替身解除完整应用编译依赖，源工厂和初始化由测试用例控制。该检查验证缓存逻辑，不验证 Android Application 初始化。

## 首次审查的覆盖限制

- 登录问题动态复现到桥接层转发，界面影响来自静态调用链；未在 Android 设备重现后台弹页或页面切换。
- 更新问题使用本地临时包和显式失败通知，不加载原生 Node、不覆盖进程崩溃和断电时的文件恢复。
- 未安装 APK，未执行 Android instrumentation、真实账号登录、真实片源播放或 ARM 原生库兼容性检查。
- 未完成应用专项单测、APK 构建或 lint；已有 CI／设备报告不能替代本次提交的这些检查。
