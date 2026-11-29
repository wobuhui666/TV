> 历史记录：2026-11-07／08 已完成的开发计划，2026-11-29 归档。对应 PR #102、#107 及后续修复已合入；下文保留当时进度与路径，不作为当前待办或操作指令。当前说明见[Python 直播](../../../python-live-upstream.md)和[JS／Java 接口](../../../js-java-upstream-compatibility.md)。

# Python 直播与上游 Spider SDK 补齐计划

## 任务与约束

- 类型：执行实施。用户已明确要求实施、GitHub 托管 Python、沿用 `gh-proxy.com` CDN 反代、追加坚果云配置、检查 FongMi 上游这一块 SDK 并补齐、用 GitHub Actions 验证；本计划不产生新的确认步骤。
- 实现工作树：`/home/ubuntu/.zcf/TV/python-live-upstream-20261107`；基线：`b29d32634462a1fd8ab067bf20f17fc5bedf20ee`。
- 主工作树 `/home/ubuntu/TV` 存在他人未提交工作，禁止写入、重置、清理或迁移其改动。
- 固定审计上游：`FongMi/TV@4512b4c9f82534ff66acfde06ccdd68f35b074f0`。公开源码位于 `/tmp/fongmi-python-upstream-tb_90lrh/source`，树与选择列表为同目录 `tree.json`、`upstream.json`。不能用浮动上游 HEAD 作为验收依据。
- 保留当前 Chaquopy Python 3.10、旧 JAR 的类名/方法签名/构造器及 requests 型 `fetch`、`post`、缓存辅助方法。采用增量兼容，不能整替上游独立 runtime/plugin 装载架构。
- 原始源只读：`/tmp/wex-live-python-ztbz18of/package/live/{cctv.py,gdtv.py,yangshipin.py,cctv.json,yangshipin.json}`、`package/vod/{game_live.py,game_live_protocol.py,game_live_stream.py,game_live_yy.py}`、`package/config.json`。
- 秘钥、WebDAV 凭据、签名文件、`local.properties`、APK 均不提交；外部配置变更只包含追加项，不覆盖现有 `sites`、`lives`、`spider` 等内容。

## 目标与已知基线

三个电视直播源原始代码直接使用 `proxyUrl` 与 `proxy`；当前 SDK 只有 Python `getProxyUrl` 与 `localProxy`。旧审计仅给源副本追加别名后，央视 20 频道、广东合成 3 频道/4 分组、央视频 73 频道/2 分组目录通过，央视频流式播放仍失败。游戏直播原始源包含斗鱼、虎牙、YY，三个 helper 能由现有 `getDependence/loadModule` 加载，但调用 `net.map`、`net.openStream/stream`、`net.connect`、`js.eval`、`danmakuUrl` 时失败。

交付结果应包含：可由设备获取的 GitHub/CDN Python 与 helper/JSON；支持其实际使用协议的 SDK；坚果云配置追加项；执行提交 SHA 对应的 GHA 构建结果与可复现离线/Android 验证。目录通过、代码能编译、真实服务能播放是三个不同验收层次，报告分别记录证据。

## 上游差异清单与处理决定

| 能力 | 当前状态 / 上游证据 | 实施要求 | 责任 |
| --- | --- | --- | --- |
| Python `proxyUrl(params=None, local=True)` | 缺失，上游 `base/spider.py` 有带 `siteKey` 的参数编码 | 新名称增量加入；保留 `getProxyUrl()`、显式 `getProxyUrl(bool)` 旧行为；新参数验证、保留参数拒绝与 local/LAN 语义 | B |
| Python `proxy` / `localProxy` 分派 | `app.localProxy` 只调旧名称 | 现代源 `proxy` 与旧源 `localProxy` 都可用；按真正的覆写方法选择，避免基类默认方法遮盖、互调递归与吞掉源异常 | B |
| Java Spider `proxyUrl` | 只有 `getProxyUrl` | 新旧 Java 名称/重载共存，继续 siteKey 路由；旧 JAR 运行路径保留 | 根 |
| 按索引并发映射 `net.map` | Java/Python 均缺，上游 `Net.Mapper`、`NetMap`、`runtime/net.py` | 保持输入顺序，支持 Python 任意返回对象，限制并发，空输入不建工作；异常与取消会停止剩余任务；继承当前 `CallTimeout` | A、B |
| 网络 `openStream`、URL 型 `stream` | 上游 `Net.requestStreamAsync`、Chaquo `Streams/StreamReader`；当前无实现 | HTTP 状态/headers/contentType 同真实 body 关联；读小块、EOF 返回 None、只读所需字节；关闭取消请求并释放 ResponseBody；支持长流 `callTimeout=0` | A、B |
| 生成器型 `net.stream` | 上游 `_StreamBody`、`ProxyBody`；游戏 FLV 必需 | `stream(iterable)` 返回含 Java InputStream 的响应对象；仅逐块消费，不整流缓冲；处理空块、bytes/bytearray/memoryview、迭代异常和关闭 | B |
| Java InputStream 透传 | 当前 `chaquo/Spider.getStream` 会转成文本 | 真实 Java InputStream 原对象透传；同时保留文本、Python bytes、旧 base64 代理形状；无效状态/头解析时关闭已创建流 | B |
| Proxy body 所有权 | 当前关闭依赖普通网络响应；上游 `Streams.Scope` 跟踪嵌套请求与 reader | 下游客户端断开、代理关闭、Python destroy、初始化失败都关闭原始/生成器流；关闭不能等待正在阻塞的 read 获取同一把锁 | A、B |
| `net.connect` 长连接 | 只有等待首条消息的 `net.ws`；上游 `NetSocket` | 单独追加持续 WebSocket；保留首消息 `ws` 接口；open/message/closing/closed/error 事件、text/bytes、send/close/cancel、ping/idle/reconnect、site owner 关闭 | A、B |
| Python `self.js.eval(source, options)` | 没有 `js`；上游 `JsAdapter` + `catvod/utils/Js` | 注入 `globals`，结果 JSON 还原，生命周期与超时/取消可控；斗鱼调用内置 `md5X` 构造 `CryptoJS.MD5`，离线签名必须实测 | 根、B |
| `danmakuUrl` 与 Spider 订阅 | Java/Python 无接口；上游 `Spider.danmakuUrl`、`danmaku`、Chaquo Emitter | 新增 `spider://<siteKey>/<escaped id>` URL 与 stop/AutoCloseable 订阅；幂等停止、停止后丢弃事件、异常/销毁关闭 | 根、B |
| 播放器实时弹幕 | 当前没有 `player/LiveDanmaku`；上游由 `SiteApi.danmaku` 路由，普通 `DanmakuApi` 只搜索 | 增量加入 `LiveDanmaku` 与 `SiteApi.danmaku`，在当前 PlaybackActivity/PlayerView 生命周期中分派 spider scheme；换源/隐藏/解绑/退出关闭并拒收旧 generation 事件 | 根 |
| 央视频 pywasm | 当前 requirements 缺，上游固定 `pywasm==1.0.8` | 钉 `pywasm==1.0.8` 和 `numpy==1.26.2`，保留 Python3.10；不要无版本安装现代 pywasm | B |
| Python 模块/实例隔离 | 当前 cache/py/<basename>、SourceFileLoader 全局同名、基类 `_instance` 从父类继承；上游 site+source+generation namespace | 最小增量：按 site/source 隔离目录、模块名；依赖相对主源URL解析；helper 与 loadSpider 继承宿主 net/local/js/dialog；销毁释放本次加载引用；保留旧Loader和loadModule/loadSpider入口 | B |
| 默认返回/布尔包装 | 当前基类多处 `pass`，app 缺 isVideoFormat/manualVideoCheck 包装；上游有稳定空形状与布尔判断 | 补齐遗漏包装，基类无实现时返回合法空形状/False；避免 `.toBoolean()` 遇到 None；旧源覆写行为保持 | B |
| JSON 与 awaitable 结果 | 上游 `sync_result` 支持 awaitable，encode_json 接受合法 JSON文本；当前无 | 加入统一结果编码/同步桥接时必须验证 dict/list/字符串不会二次编码；兼容已有返回字典和旧字符串；如采用 awaitable，仅限源方法桥接，不引入新runtime | B |
| `page(items,pg,limit,total=None)` | 当前无 total 重载；上游含远端分页 total | 增量加入可选 total；保留有效旧调用结果，明确空页 pagecount 与旧非法参数兼容选择并测试；`link` 已有，无需重造 | B |
| Local.get 默认值与 cachedText | 上游 Python `LocalAdapter.get(key,default)`、`cachedText`；当前仅 JSON helper | 增量支持 default、cachedText，保留 clear 和现有 callable缓存签名；缓存 loader 异常保留 Python原错误，必要时引入 CacheException桥接 | A、B |
| `invalidateCache(key,expected)` | 上游原生有比较后失效，当前无 | 增量支持原生比较失效，测试并发新值不被旧失败结果清掉；Python可同步暴露 | A、B |
| download options `maxBytes/size/threads` | 上游 NetOptions/Download 支持，当前单一下载 | 同模块缺口；补齐可验证的大小上限、期望大小与有限并发，保留现有相对缓存路径、签名及错误处理；不得覆盖完整现有下载后才失败 | A |
| 原生 parts/batchParts 与响应 buffer=3 | 当前 Java已有，Python经 JSON也能还原bytes | Python可转用已有 parts 避免大字节 JSON扩张；必须保留 buffer0..3、binary ws、旧 req/get/post 返回形状；不以重写替代回归 | B |
| 上游 RuntimePlugin/Node、编辑器、format/yapf | 架构或独立产品功能；不是四源运行依赖 | 不整体移植新plugin/Node/网页编辑器；明确为范围外，现有 diagnostics/dialog/WASM 接口继续使用 | 根复核 |

`DanmakuApi` 的现有普通弹幕搜索与 Logvar 分支必须保留。实时订阅的上游入口是 `SiteApi`，不应整体移植上游 `DanmakuApi` 或覆盖本地逻辑。

## 实现边界与先后顺序

### A：原生 Net 执行代理（已启动）

拥有 `catvod/src/main/java/com/github/catvod/net/` 及 `catvod/src/test/java/com/github/catvod/net/`。必要的新文件：`NetMap.java`、`NetSocket.java`，新增/增量 download helper。只增量更新现有 `Net.java`、`NetOptions.java`、`NetCache.java`/`NetStore.java`，保留当前 DOH、Cookie、trace、超时及 quickjs 依赖接口。

1. 建立 `requestStreamAsync` / `StreamResult` API与关闭所有权。
2. 加入 NetMap 与 Mapper，再接长连接 NetSocket、ping/idle/reconnect。
3. 补齐 cache/default/download 同模块差异，保持原 API。
4. 先跑 closest catvod 测试；把 Java公开签名与事件形状发给 B 和根代理。

跨代理接口建议沿用上游：`requestStreamAsync(String, NetOptions)` 返回 `CompletableFuture<Net.StreamResult>`；`connect(String,String,NetSocket.Listener)`；Listener `accept(socket,event)`，Event.parts 为 `{type,binary,...}` JSON metadata + 内容；`map(List,Mapper,int)`；StreamResult 是 InputStream，并可提供 metadata/readAsync。不让 B 猜测 Java方法名。

### B：Chaquo/Python 执行代理

独占 `chaquo/`，包括 Python SDK与测试、Java Spider/Loader/Streams、requirements。不得修改 catvod Spider、Js或 app 播放器。

1. 先补 Python代理新旧名称、默认包装、pywasm/numpy和 baseline回归。
2. 协同 A 的签名落地 Python map/socket/stream adapters；stream生成器与Java InputStream透传及关闭scope。
3. `app.bind` 增量增加 streams/js（保持旧参数可调用），注入Python JsAdapter；增加 app.danmaku、Emitter和stop lifecycle。
4. 处理 module/cache/site隔离、依赖相对URL、host属性传播，必要的同模块 helper差异。
5. 扩充 host Python测试与真实Chaquopy instrumentation，先验证原始四源+helpers离线fixture。

需要根代理提供 `js` 的 Java对象与 `danmaku` 的 Spider基类签名；B可以先用最小stub独立开发。

### 根代理：SDK公共桥接、播放器、发布与整体验证

独占 `catvod/crawler/{Spider,SpiderRuntime}`、`catvod/utils/Js.java`、必要的 QuickJS eval桥接、app SiteApi/LiveDanmaku/PlaybackActivity与相关app测试、托管资源、docs与GHA。

1. 公共 Spider增加 `js`、proxyUrl别名、danmakuUrl/订阅接口；在SpiderRuntime关闭js并保持现有wasm/dialog/net关闭。
2. 在当前 QuickJS引擎提供无独立runtime依赖的 eval，注入 globals，内置 `md5X`。沿用现有引擎线程/超时，不额外创建无法取消的全局引擎。
3. 新增 `SiteApi.danmaku`严格解析siteKey/id并路由BaseLoader；移植/适配 LiveDanmaku generation机制；当前PlaybackActivity持有实时订阅，普通HTTP/XML弹幕继续现有PlayerView路径。先检查固定Media3是否有注入实时item API；只在缺失时增加小的可复现Media3补丁，不升级浮动依赖。
4. 托管原始Python/JSON/helpers到GitHub独立目录，记录SHA256；API/JSON/helper保持相邻目录便于相对解析。CDN反代格式从当前配置继承，不自行换域名。
5. 坚果云配置先下载备份并计算hash，再基于原数组追加3个lives和1个site；不要把package/config.json整体覆盖现有配置。新key碰撞时使用新稳定key保留旧项。提交后检查直链/CDN/helper读取并再读回配置对比。
6. 汇总所有同模块差异处置，跑完整离线和GHA；只在结果通过后完成可交付提交与配置发布。

## 必须通过的测试

### host Python（快速回归）

- 保持 `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s chaquo/src/test/python -v`；当前 Spider API基线12项通过，dialog/diagnostics已有覆盖也继续跑。
- 新旧代理组合：只覆写proxy、只覆写localProxy、同时覆写、基类默认；reserved参数、siteKey隔离、UTF-8/空值、显式local bool旧调用。
- map：保序、limit、任意Python对象/tuple、空输入、Python mapper异常、取消；socket callback的二进制bytes、不再回调关闭订阅。
- generator stream：延迟开始、碎片/空块、EOF、非法块与异常、close调用一次；read尺寸边界；通过native stub验证不把InputStream字符串化。
- JS globals与结果编码；默认方法返回/布尔包装、合法JSON字符串不重复编码；Local默认值/cachedText/page(total)。
- 同名源不同site、helper同名、相对helper URL、loadSpider宿主属性传播；销毁一个site不影响另一个。
- 原始 `cctv/gdtv/yangshipin` 经 app.bind/init/liveContent/proxy离线fixture；游戏home/filter/map、Huya player/danmakuUrl、斗鱼MD5签名、协议fragmented packets、FLVfragmented header/tags。真实网络需和离线fixture明确分开。

### pywasm 证据与Android依赖

已完成只读审计：`/tmp/python-live-pywasm-audit-20261107/result.json`。宿主Python3.12用原始央视频 `_Keygen` 与合成WASM确认 pywasm1.0.8 的 `load`、`runtime.machine.module.export_list`、`exported.value`、`machine.store.memory_list`、`memory.data`、`runtime.exec`、`token_random`、`signature` 全部匹配。该版本Python>=3.6，仅sdist，未钉numpy依赖，所以 requirements同时钉numpy1.26.2。Android Python3.10与两个ABI打包仍需验证。

### Java、Android与协议所有权

- `./gradlew :catvod:testDebugUnitTest :quickjs:testDebugUnitTest :app:testLeanbackArm64_v8aDebugUnitTest`；沿用既有MockWebServer/fixture，测试stream状态/headers/read/EOF与关闭、拒绝整段预缓冲、close打断阻塞读、map异常/取消、socket text/binary/reconnect/cancel、JS globals/MD5。
- 扩充 `SpiderJavaPythonApiTest`（真实Chaquopy+loopback NanoHTTPD）：原始现代proxy及legacy代理、JavaInputStream内容与identity/close、生成器流、stream读少量即关闭、JS、弹幕stop一次且晚到事件被丢弃、destroy/init失败关闭资源。
- `LiveDanmaku` 生命周期验证：A→B换源、关闭/启用、view解绑和退出、订阅正在建立时换源、error后清理；A延迟事件不能出现在B；普通HTTP/XML/Logvar行为仍通过。
- 手工/设备检查在有可用设备时验证目录、EPG、媒体probe和实际播放；GHA fixture不证明真实服务取址、账户注册、授权或播放稳定性。央视频原始源拒绝SM4/enschema，SDK补齐不改变此源行为。

## GitHub Actions 验证方案

优先复用现有 `build-validation.yml`；`workflow_dispatch` 唯一输入 `lint_baseline_ref`，已含 JDK21、Python3.10、SDK37、固定Media3 SHA、Python测试、catvod/quickjs/wasm/app测试、mobile/TV ARM64 Debug与AndroidTest APK构建、TV lint对基线报告。

```bash
gh workflow run build-validation.yml \
  --repo wobuhui666/TV \
  --ref <implementation-branch> \
  -f lint_baseline_ref=b29d32634462a1fd8ab067bf20f17fc5bedf20ee
```

- CI host Python测试依赖额外安装 `pywasm==1.0.8 numpy==1.26.2`（Android由Chaquopy requirements安装）。
- 增加/执行 TV ARMv7 Debug assemble，确认numpy/pywasm与Chaquopy两ABI解析、旧native库打包无回归。ARM64 mobile已经构建，必要时只补新增未覆盖任务。
- 当前 validation只构建 instrumentation，不能把它写成测试已执行。可复用 `guarded-source-verify.yml` 的ARM64安装/native bridge前置检查执行精确测试：

```bash
adb shell am instrument -w -r \
  -e class com.fongmi.android.tv.test.SpiderJavaPythonApiTest \
  com.fongmi.android.tv.sourceprobe.test/androidx.test.runner.AndroidJUnitRunner
```

- `build-release.yml`/`main.yml`会发布公开Release，构建验证不误触发布；用户要求构建验证可先完整执行validation。
- 记录run URL、run id、head SHA、各job结论、测试计数、artifact/SHA256与lint比较；失败必须修复并重跑对应提交，不能只以绿色旧commit代替。

## 发布验收与完成状态

- GitHub原始文件、CDN代理文件的内容hash一致，四源依赖与JSON都可下载；设备实际解析后的api/ext仍指向可读地址。
- 追加前后坚果云配置结构对比证明既有项逐项保留，新3个lives+1个site存在且key唯一；顶层配置和既有SDK/JAR地址不变；上传后读回hash/JSON验证。
- 四源原始文件无需末尾alias适配也通过SDK桥接；若必须修改源，将修改另存副本并列出具体原因/hash，不改原package。
- 旧JAR dex兼容、requests型Python、普通弹幕搜索Logvar、既有DOH/WASM/dialog/diagnostics测试继续通过。
- GHA对应提交构建/单测/lint完成；Androidinstrumentation执行与是否有真实播放证据分别列出，不能混为全通过。

状态：实施与交付完成。应用提交 `3cdec26785926d885a58ff839648fe4349d531c5`，草稿 PR https://github.com/wobuhui666/TV/pull/102；独立功能分支尚未合并到主分支。

- GHA https://github.com/wobuhui666/TV/actions/runs/42399944559 三个 job 全部成功；1,200 项 JVM 单测、13 项实际 Android 原生测试（9 CPython、4 QuickJS）通过，失败/跳过均为 0；TV ARM64、TV ARMv7、mobile ARM64 构建及基线 lint 比较通过。
- 原始 10 文件保持字节不变，GitHub 固定提交 `25ff7031e94b14c94ce7e8894394f04f3c1a0907` 的 raw/CDN 共 20 个下载均为 HTTP 200，SHA256 与长度一致。
- 坚果云已条件追加三项直播与一项游戏直播站点；PUT 204、GET 200、回读字节/JSON 一致，既有条目与其他配置完整保留。
- 原始源离线 fixture 与 SDK/协议验证通过；未逐频道实播，也未进行实体设备播放验证。
- 验证记录：`/tmp/wex-live-python-ztbz18of/gha-test-summary.json`、`cdn-delivery-verification.json`、`preview-apk-verification.json`。

## 参考证据

- `/tmp/wex-live-audit-HTRnHV/REPORT.md`、`adapted-results.json`：三源代理、EPG、stream与pywasm基线。
- `/tmp/wex-game-live-audit-uyv_u8zj/report.json`：游戏源helpers、map/connect/js/danmaku缺口、协议与FLV离线结果。
- `/tmp/fongmi-python-upstream-tb_90lrh/source/chaquo/src/main/python/base/spider.py`、`runtime/net.py`、`runtime/loader.py`、`app.py`。
- 同目录 `chaquo/src/main/java/com/fongmi/chaquo/{Spider,Streams,StreamReader,ProxyBody}.java`、`catvod/.../net/{Net,NetMap,NetSocket,NetOptions}.java`、`catvod/.../utils/Js.java`、`app/.../api/SiteApi.java`、`app/.../player/LiveDanmaku.java`。
- `docs/spider-api-compatibility.md`、`docs/spider-dialogs.md`、`docs/spider-wasm.md` 与 `.github/workflows/build-validation.yml`：现有回归边界和执行环境。
