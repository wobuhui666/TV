# 媒体库线路标签验证

测试提交为 `1dbed1bdc97765bf2880a64e1786ff6cc0f19293`，对照截图来自 `168fe622a0fbad81c0be42a380717fe3d0c18e36`。运行环境为 GitHub Actions、JDK 21、Android API 34 x86_64 模拟器，1920×1080、density 320。

当前线路用淡底圆角标签标记，遥控焦点使用反色。按左右移动焦点，按确认切换线路，再按下进入该线路的文件卡。旧截图中，短线中心在「线路二」字形中心左侧 18.5 px。新版截图中，选中态和焦点态的字形中心距圆角底色中心均为水平 0.5 px、垂直 0 px。

![线路标签前后对照，左为修改前，右为修改后](screenshots/before-after.png)

![线路一保持选中，遥控焦点位于线路二](screenshots/focused.png)

| 验证 | 结果 |
| --- | --- |
| [API 34 首轮回归](https://github.com/wobuhui666/TV/actions/runs/47137513769/attempts/1) | 首页与媒体库 98／100，目录与片源对话框 11／11。线路用例通过，覆盖焦点移动、确认切换、文件焦点恢复和返回资源卡。两项单线路用例未找到完整文件名控件。 |
| [API 34 重跑](https://github.com/wobuhui666/TV/actions/runs/47137513769/attempts/2) | 同一提交的首页与媒体库 100 项、目录与片源对话框 11 项全部通过。两项文件名用例均通过。 |
| [构建与 lint](https://github.com/wobuhui666/TV/actions/runs/47137621936) | TV／手机 ARM64 Debug 构建通过，应用和三个库共 1,759 项单测通过，lint 无新增错误。 |
| [ARM64 独立测试包](https://github.com/wobuhui666/TV/actions/runs/47137621936/artifacts/15741275484) | `com.fongmi.android.tv.preview`，SHA-256 为 `7f2c5f4b24bfa54dbd92a4080c400fb81e39873969374fdbcdbaa7e077d7b228`。 |

截图与遥控验证使用模拟器夹具，X20 本轮未连接。
