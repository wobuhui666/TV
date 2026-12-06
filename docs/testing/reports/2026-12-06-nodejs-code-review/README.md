# Node.js 猫源接入代码审查

审查与修复分支：`feat/nodejs-cat-source`。初次审查提交：`90e707695d8de4405a5c55509171d5685c194531`；功能改动基准：`07d26ddddb`。下列发现和首次复现记录保留修复前的结果。

## 修复与验证

- 初始化失败不缓存 `SpiderNull`；下一次请求可以重试，并销毁初始化失败的实例。
- 待接受的新包失败后恢复已接受版本，记录被拒绝的程序／配置哈希组合，避免反复执行同一坏包；新版本仍可更新。启动或配置读取失败时自动重启旧版，应用层拒绝配置时先恢复磁盘旧版，下一次加载使用旧版。
- Node 请求和异步回调传递请求编号；网页登录恢复原任务的交互权限、页面所有者和取消状态，主线程打开前再次检查。后台、已结束、已取消和页面已退出的回调返回失败。
- Web URL 和 Cookie URL 仅归一化 `127.0.0.1`／`localhost`，保留外部主机和 HTTPS 地址。
- X20 实机发现 IPv6 本机别名 `ip6-localhost` 被 DoH 拒绝。已补充本机别名和 IP 字面量旁路，6 项 DNS 生命周期／地址解析专项通过；设备检查继续验证此修复。

本地已通过：Node.js 原有与新增 29 项 JVM 检查、4 项下载回归、1 项实际 Node 进程异步并发检查。Node.js 最初 27 项通过 Gradle 运行；补充桥接 HTTP 和并发所有者测试后，29 项用同一实际类路径经 `javac`／JUnit4 全部通过。应用 Kotlin 编译已通过；完整应用测试、APK、lint 和设备检查结果待补。

回归源码位于 `NodeLoaderTest`、`NodeClientTest`、`NodeBridgeTest`、`NodeBundleRollbackTest` 和 `nodejs/src/test/js/bootstrap.test.cjs`。`NodeRuntimeAndroidTest` 增加后台／迟到回调拒绝、主动登录和坏包自动回退／再次加载检查。CI 已加入 bootstrap 并发检查。

## 发现

| 优先级 | 问题 | 触发条件与影响 | 代码位置 |
| --- | --- | --- | --- |
| P1 | 网页登录没有关联原请求的交互权限和页面所有者 | 后台请求或已取消的 Node 请求仍可发送 `openInternalWebview`；桥接直接转发，`WebActivity` 使用当前全局 Activity，可能在其他页面打开登录界面。跨 HTTP 的回调线程没有原请求的 `CallTimeout` 和 `Init.activityOwner` 上下文。 | `NodeClient.java:512`、`NodeRuntime.java:116`、`WebActivity.java:39` |
| P2 | 初始化失败的空源被长期缓存 | 首次 `/init` 暂时失败后，`computeIfAbsent` 存入 `SpiderNull`；相同 key 的下一次请求不会重新初始化，即使运行时或网络已恢复。只有清空加载器后才重试。 | `NodeLoader.java:37–48` |
| P2 | 拒绝新包后没有恢复已接受的旧包 | 新包通过哈希校验但启动或配置解析失败后，清理只停止运行时；磁盘上的 `active/.pending` 保留。后续加载优先读取这份有效哈希的新包，继续使用被拒绝的内容，`previous` 无法提供运行失败回退。 | `NodeClient.java:188–190,383–386`、`NodeBundle.java:392–402` |
| P2 | 外部网页登录 URL 被错误改写 | `normalizeInternalUrl` 只比较 HTTP 协议和端口，不核对目标主机。外部 URL 若碰巧使用运行时端口，会被改成 `127.0.0.1`，导致登录页或 Cookie 目标错误。 | `NodeClient.java:556–561` |

对应修复方向：跨进程回调携带请求身份并核对页面／取消状态；初始化失败时不缓存空源；在拒绝待接受更新时恢复上一个已接受版本；URL 归一化明确校验允许改写的主机。

## 复现与结果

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

## 覆盖限制

- 登录问题动态复现到桥接层转发，界面影响来自静态调用链；未在 Android 设备重现后台弹页或页面切换。
- 更新问题使用本地临时包和显式失败通知，不加载原生 Node、不覆盖进程崩溃和断电时的文件恢复。
- 未安装 APK，未执行 Android instrumentation、真实账号登录、真实片源播放或 ARM 原生库兼容性检查。
- 未完成应用专项单测、APK 构建或 lint；已有 CI／设备报告不能替代本次提交的这些检查。
