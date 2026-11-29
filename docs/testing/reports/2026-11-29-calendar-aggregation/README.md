# 日历三源聚合验证

基于 `82f4d5c8c3232ae360350376413e2143a76befa2` 的日历改动，独立分支 `feat/calendar-aggregation-20261129`。最终测试提交与 GHA 链接在执行后补充。

本地实网验证：Bangumi 官方旧 `/calendar`、官方新 `/p1/calendar`、Kazumi `/p1/calendar` 均返回 200，镜像旧路径 404。TMDB 全部 16 页读取与本地“日本＋动画＋评分 ≥7”筛选，与服务端同条件查询得到同一组 13 部作品。分页期间数据会变动，原始分页出现重复 ID，应用按身份去重。详见 [脱敏结果](live-summary.json)。

本地完整 TV Kotlin／Java 编译曾通过；随后完整测试受 2GB 主机内存及离线 AAPT2 缓存限制，未记作测试通过。改用 GHA 标准构建配置验证，未携带本地临时 `-Xno-optimize` 参数。

GHA 验证待执行：日历专项 JUnit、TV／手机 Debug、隔离 Preview 和 instrumentation 构建、日历范围 lint、API 24／34 的界面回归与截图。Trakt 真实接口无 Client ID，真实账号写入未执行；账号写入使用隔离测试，不能据此宣称真实服务验收。
