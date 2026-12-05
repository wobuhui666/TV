# 媒体库播放按钮居中验证

验证提交为 `168fe622a0fbad81c0be42a380717fe3d0c18e36`，截图对照为 `9e1f4974bb76beff352394c7e8c862198f12cab1`。环境为 GitHub Actions、JDK 21、Android API 34 x86_64 模拟器，1920×1080、density 320。

详情页的白色播放按钮固定高度，原布局把内容行放在可用区顶部。内容行现在填满内区，播放图标和文字按按钮中线对齐。下方换源、收藏和信息图标也通过垂直对齐检查。

| 测量项 | 修改前 | 修改后 |
| --- | --- | --- |
| 三角图标相对按钮中心 | 偏上 12.5 px | 0 px |
| “播放”相对按钮中心 | 偏上 12.5 px | 偏下 0.5 px |

截图左侧为修改前，右侧为修改后。

![播放按钮居中前后对照](screenshots/before-after.png)

| 验证 | 结果 |
| --- | --- |
| [API 34 回归](https://github.com/wobuhui666/TV/actions/runs/47124545390/attempts/2) | 首页与媒体库 100 项、目录与片源对话框 11 项通过。包含四个按钮的像素检查，以及遥控确认起播和返回焦点。 |
| [TV／手机构建与 lint](https://github.com/wobuhui666/TV/actions/runs/47132971588) | TV／手机 ARM64 Debug 构建通过。应用 1,464 项、catvod 248 项、QuickJS 28 项、WASM 19 项单测通过。TV Preview 重跑同一套应用单测。lint 无新增错误。 |
| [ARM64 独立测试包](https://github.com/wobuhui666/TV/actions/runs/47132971588/artifacts/15738111672) | `com.fongmi.android.tv.preview`，APK 校验为 `d7d591e0e476a4ccd09c0419584658e89cef1908ad70570ee149ef9e3ed52c59`（SHA-256）。 |

首轮 API 34 检查中，4K 筛选后的焦点跳转用例失败，同一提交重跑通过。此前版本已记录过同样的单项失败。本轮截图来自模拟器，X20 未连接。
