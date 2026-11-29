> 历史记录：2026-11-07／08 已完成的开发计划，2026-11-29 归档。对应 PR #102、#107 及后续修复已合入；下文保留当时进度与路径，不作为当前待办或操作指令。当前说明见[Python 直播](../../../python-live-upstream.md)和[JS／Java 接口](../../../js-java-upstream-compatibility.md)。

# 新版 JS / Java 爬虫接口与旧版兼容实施计划

## 任务、授权与边界

- 类型：执行实施。用户明确要求补齐“新版 JS 爬虫”和“Java 新接口”，并保留旧版兼容；实施、回归与 GHA 验证已授权，无新增确认步骤。
- 工作树：`/home/ubuntu/.zcf/TV/python-live-upstream-20261107`；在已验证的 Python 直播功能分支上增量修改，不写入或合并 `/home/ubuntu/TV` 主工作树。
- 参考：固定 `FongMi/TV@4512b4c9f82534ff66acfde06ccdd68f35b074f0`，本地参考源码 `/tmp/fongmi-python-upstream-tb_90lrh/source`。
- 保留 Python 3.10、现有 QuickJS JNI、Java JAR 宿主类身份、DRPY/对象/工厂式 JS 与 `.fwd`、网络路由与 DNS、旧请求/缓存/代理返回形状、已有播放器与弹幕生命周期。
- 此次范围不含 Node、动态运行时 profile、可下载 Python/QuickJS 插件或完整上游运行时架构迁移，不修改用户源或 WebDAV 配置。

## 已确认缺口

1. 当前 JS 通过 `default(site)` 工厂加载并调用 `home/homeVod/category/detail/search/play/live/sniffer/isVideo`；上游通过默认导出的 `Spider` 子类构造并调用 `homeContent/homeVideoContent/categoryContent/detailContent/searchContent/playerContent/liveContent/manualVideoCheck/isVideoFormat`。
2. 当前 JS 网络桥缺少 `map/openStream/stream/connect` 与部分文本缓存辅助；原生 Java Net 和 Python SDK 已有对应能力。
3. 当前 QuickJS Spider 未实现实时 `danmaku` 订阅；Java/Python 和播放器已经有安全的 source/view/generation 归属链。
4. Java Spider 缺 `dialog(JSONObject)`、带 `Dialog.Callback` 重载及 `closeDialog()`；只有现有公开 `dialog` 字段。上游 `com.github.catvod.Runtime` 的静态宿主入口缺失，现有 `Init` 已有等价状态。

## 分工与依赖

- `implement_js_network_upstream`：独占 `NetBridge.java` 与所需网络桥新类、`js/lib/net.js`、网络 JS/JVM/native 测试。公布 proxy token 解析/移交接口给 JS Spider 代理。
- `implement_js_spider_upstream`：独占 QuickJS `crawler/Spider.java`、`method/Global.java`、模块解析、`js/lib/spider.js`、新的 `catvod` 模块资产及加载/弹幕 native 测试。不能改 `NetBridge.java` / `net.js`。
- 根代理：Java Spider 的增量包装和 `Runtime` 兼容门面、Java 回归、最终 docs、构建工作流、提交/PR/GHA 结果和 APK。
- 本代理：只维护本计划与只读审查建议，不改其他源码、测试或工作流。

## 实施步骤

1. Java 包装：给现有 Spider 增加与上游完全匹配的重载；保留 `public final Dialog dialog` 字段、旧所有方法和构造器。`Runtime` 委托现有 `Init`，二者共用 context/activity/toast/dialog 状态；不能创建两个分离宿主注册表。公开签名保持 ABI。
2. JS 标准模块：支持 `import {Spider, net, local, js, ...} from 'catvod'`，标准 class/方法/default 构造流程；与旧工厂、对象、`__jsEvalReturn`、`.fwd` 分路处理。旧全局、旧方法名/参数与合法 JSON 字符串返回继续运行。
3. JS 网络：保序且限制并发的 `map`；URL stream/openStream 读取与真正 InputStream 代理透传；async iterable 逐块生成；持续 WS event/send/close/cancel 和二进制 bytes；cache 辅助保持旧语义。源与 session 关闭取消所属工作。
4. JS 实时弹幕：start/stop token 绑定现有 Spider 的 emit/AutoCloseable；停止后拒收回调，destroy/init 失败也释放订阅。使用原有 LiveDanmaku 生命周期，不覆盖 HTTP/XML 或 Logvar 分支。
5. 原生边界验证与 GHA：执行下述测试，修复后针对最终提交运行完整验证，更新 PR 描述与交付包。不能引用前次 Python 分支绿色 run 作为本次新 JS 的证据。

## 关键兼容与资源边界

- 检测现代默认导出应明确基于 Spider class，而非对所有函数尝试 `new`；失败不得吞掉源异常或重复执行旧工厂。
- 方法必须在原始 api 实例上调用，保留 `this`、class 私有字段、继承默认方法；现代 detail 保留 ID list，旧 detail 保留原有单 ID 参数，search 的分页参数保持两类契约。
- 现代 Promise 数据返回序列化在 await 后；旧同步/Promise JSON 字符串与旧 text/array live 返回仍可用。无实现 bool 默认合法，不能因 null cast 破坏旧源。
- `catvod` / `assets` 模块导入与普通相对依赖共存。URL 路径包含 CDN 内嵌 `https://`，不要使用会折叠空路径段的解析器。
- JS 执行器不可同步等待需要同一执行器继续处理的 generator/Promise/socket 回调；消费者读取发生在外部线程，通过异步回调/排队与 JS 线程交换数据。
- stream 不可整流预缓冲。读取大小限制、EOF、空 chunk、TypedArray byteOffset、异常、并发 read、关闭一次、关闭打断阻塞请求和取消 generator pending sleep 都需有行为证据。
- token 代理移交必须有明确所有权：参数/状态/headers 解析失败关闭 body；成功后下游 InputStream.close、源销毁、初始化失败、session.close 均能清理，不能造成 token 泄漏、跨 source/session 使用或重复移交。
- WS 为持续连接，旧 `ws` 等首条消息接口不改。binary content 明确 bytes，async callback 拒绝时停止连接；关闭后晚到事件不得触达已毁 JS context。
- `map` 任意 JS 返回对象留在 JS，不经过 JSON 失去对象身份；保序/并发上限/mapper index/空输入/异常停止派发/session.close 都验证。
- Java `Runtime` 和 `Init` 不分离状态。新增 dialog 方法委托既有 Dialog 安全机制，保留 worker-thread要求、取消和 callback 异常传播。

## 验证清单

### 快速回归

- `node quickjs/src/test/js/net.test.cjs`，并继续 dialog/wasm JS 回归；增加 loader/adapter JS 测试（如适合独立运行）。这些是 host 测试，不声称为真实 QuickJS 证据。
- `:catvod:testDebugUnitTest :quickjs:testDebugUnitTest`；Java Runtime facade 共享状态、dialog 方法签名/取消/回调、旧资源关闭行为。
- Python 已有回归继续运行，避免新公共 Java 行为破坏前次四源。

### 必须实际运行的 QuickJS / JNI native 测试

当前 GHA `python-live-native` 仅运行 `:quickjs:connectedDebugAndroidTest :chaquo:connectedX86_64DebugAndroidTest`。QuickJS library 现有只有 `ScriptsNativeTest` 的 4 项 eval/JNI 测试；`app/QuickJsSpiderApiTest` 和 `SpiderDexCompatibilityTest` 仅构建，当前不会自动执行。应新增 library `SpiderUpstreamNativeTest`（或等价）以复用现有 API29 x86_64 真 JNI 运行路径。

使用 target context 初始化 Asset/Init，loopback fixture 替代外部源：

1. `catvod` 命名模块真实 import，默认 class extends Spider、私有状态、继承默认方法与全部标准点播/直播入口。
2. 原始 legacy factory(site)、object、`.fwd`/`__jsEvalReturn` 加载路径；旧方法参数、同步/Promise JSON 字符串和 binary/base64/text 代理。
3. map 保序、并发上限、对象/tuple 类结果和异常/关闭。
4. openStream HTTP status/headers/bytes，读取小片段即 close，无预缓冲；并发 read 拒绝、EOF、close during blocked read。
5. URL stream 代理和 async generator 代理的 InputStream 内容、TypedArray 子视图、空块、错误、下游关闭一次和 pending timer/request 取消；移交后 source/session 关闭。
6. loopback WS text/binary，多条消息/send/reconnect（如支持）、主动 close/cancel、async callback failure、owner/session close。
7. realtime danmaku source start/emit/stop；stop 幂等，晚到事件拒收，start 未完成时 stop/destroy，stop throws 和源 destroy throws 仍清理。

Java DEX 兼容需要实际加载编译 fixture 来证明新增 `Runtime`/dialog 调用与旧 `Spider.client()`/helper 身份。可在现有 app native 测试实际执行，或新增 library-host DEX fixture；不能只把构建 AndroidTest APK 写成“运行通过”。

### GHA 与交付

- `build-validation.yml` 的 sourceprobe/preview 构建、TV ARM64/ARMv7、mobile ARM64、Python/JS/JVM/app 单测、lint 对本轮起点或原基线比较；`python_live_native=true` 实际执行新增 QuickJS native 与旧 CPython 测试。
- workflow 若增加 host JS loader test，必须显式运行新文件；library Android 新测试在 connected task 自动发现。
- 记录最终 SHA、run URL、全部 job 状态、实际 suite/test 数和失败/跳过数、报告/ APK hash。测试数从最终报告重新统计，不复制前次 1,200 / 13。
- 最终说明具体已支持接口及旧格式回归证据；Node/profile 保持既定范围外，真实外部源账户/逐频道播放另需证据。

## 执行状态

实现和兼容复核完成，新分支 `feat/js-java-upstream-compat-20261108` 基于主线 `17abcd7453`，草稿 PR #107。最新提交 `0cc11fbf4de937e87ae8fca9b1919127e8bebb29`。

- host JS 与重点 Java/QuickJS JVM、原生测试编译通过；旧 DNS 并发测试的本地初次失败已复跑通过。
- CI 前两轮修复了测试 API29/headers/同步问题和实际 QuickJS 模块类身份问题。
- `42456967062` 原生 32 项中 31 项通过，唯一区别是 `.fwd` 样本格式错误；该样本已修正为 JSON hub + 本地真实 HTTP Widget 源。新版 class、流、弹幕、Java 新旧 DEX、Python 原生全部通过。
- 最终 GHA `42458009489` 全部 job 成功，提交 `0cc11fbf4de937e87ae8fca9b1919127e8bebb29`：1,286 项 JVM/application 单测，32 项实际 Android native 测试，均无失败/跳过；host Python/JS、TV ARM64/ARMv7/mobile ARM64 构建和 lint 基线比较通过。
- PR #107 已更新验证结果；APK 及模块内容哈希已核实，主工作树完整保留，功能分支尚未合并。
