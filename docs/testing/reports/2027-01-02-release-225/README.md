# Release 225 集成验证

2027-01-02，发布提交 `88ee4bf99520685822e7d8697246c61e641aa4de`，基线 `d9117336ccaff6d3e88b320755110dec8a4ab920`。隔离验证快照 `c3fb4b0731e5d3f723a0829258ee1f54f807bd6b` 与发布提交的 Git tree 相同。

## 验证结果

- [ARM64 JVM 单测](https://github.com/wobuhui666/TV/actions/runs/53222824391)通过。
- [完整构建和基线 lint 对比](https://github.com/wobuhui666/TV/actions/runs/53226316126)通过。共享模块与 TV 应用单测、移动端 ARM64 Debug 构建、TV ARM64 应用和 AndroidTest APK 编译、Media3 补丁检查均通过。相对发布前主线的 lint 比较通过。
- [API 34 播放暂停界面回归](https://github.com/wobuhui666/TV/actions/runs/53224368660)通过，包含暂停屏保与播放反馈相关 Android 测试。
- [正式 Release 构建](https://github.com/wobuhui666/TV/actions/runs/53227957912)通过。标准版与共存版均构建 ARM64、ARMv7 APK，生成四个 APK 与两份 OTA 清单，APK 发布证书校验通过，Hugging Face 镜像成功。

## Lint 记录

[完整验证首次运行](https://github.com/wobuhui666/TV/actions/runs/53223782032)因全量 lint 直接失败，报告 111 个错误、408 个警告和 6 个提示，首项是 `MissingLeanbackLauncher`。使用 `d9117336ccaff6d3e88b320755110dec8a4ab920` 作为基线重跑后，差异比较通过。全量 lint 存量问题仍未在本次修复。

## 覆盖范围

Android 暂停界面用例运行在 API 34 模拟器。Release 构建检查了包名、ABI、签名证书与 OTA manifest，没有在实体电视上安装本次 Release APK 做播放验收。

Dolby Vision Profile 7 FEL 路径需要 Android 13 及以上、两路 HEVC Main 10 硬件解码和 P010 图像输出。此次集成没有合格设备验证双解码实播。HDR 切换、基础层播放和合成逻辑已有独立记录，详见 [Exo Dolby Vision FEL 报告](../2027-01-01-exo-dolby-fel/README.md)。社区跳过在 X20 上的 TMDB Java 请求超时限制见[分季与日期报告](../2027-01-01-community-skip-episode-matching/README.md)。
