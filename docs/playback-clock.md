# 播放时钟

在 TV 版的「设置 → 播放 → 播放时钟」选择右上角当前时间的显示方式。此设置适用于点播、直播和投屏。

| 选项 | 显示时机 |
| --- | --- |
| 关闭 | 始终隐藏。新安装默认选择此项。 |
| 常显 | 控制栏收起后仍然显示。 |
| 仅随控制栏显示 | 打开底部播放控制栏时显示，收起时隐藏。单独出现的暂停或快进提示不会触发时钟。 |

![播放时钟的三个选项](images/playback-clock/options.png)

选择保存在本机，返回播放页面后生效。升级时，原来开启的用户继续常显，原来关闭的用户继续隐藏。

时间采用 24 小时制 `HH:mm`，跟随设备的时间和时区。时钟不占用遥控器焦点。暂停屏保会盖住时钟，退出屏保后按当前设置恢复显示。

## 三档设置验证

针对 [issue #113 的建议](https://github.com/wobuhui666/TV/issues/113#issuecomment-8058814201)，验证版本 `6f424c7b1d5a` 通过了 [TV 和共享模块的 1,910 项单元测试](https://github.com/wobuhui666/TV/actions/runs/51820820502)及 [Mobile ARM64 调试包构建](https://github.com/wobuhui666/TV/actions/runs/51820852343)。

[Android API 34 模拟器验证](https://github.com/wobuhui666/TV/actions/runs/51821687207)通过了 3 项时钟测试和 2 项暂停屏保测试。时钟测试用空媒体请求打开点播、直播和投屏页面，覆盖三档显示、旧设置兼容及修改后返回播放页。屏保测试使用本地视频样片。

X20（Android 13）实测中，用方向键和确认键选择「仅随控制栏显示」，重新打开弹窗后仍选中该项。投屏页使用空媒体请求，分别检查了三档在按菜单键前、控制栏展开时和自动收起后的显示状态，结果均符合上表。

## 初版验证记录

初版使用[播放时钟开关](images/playback-clock/settings.png)。开启后，[暂停时](images/playback-clock/paused.png)和[打开弹幕面板时](images/playback-clock/danmaku-drawer.png)均可看到时钟。

2026-11-10 的[构建验证](https://github.com/wobuhui666/TV/actions/runs/42834628962)通过 TV ARM64 和 Mobile ARM64 调试包构建、1,036 项 TV 单元测试及共享模块测试。完整 lint 与基线相比没有新增错误。

[Android API 34 界面验证](https://github.com/wobuhui666/TV/actions/runs/42838193669)通过 3 项测试，覆盖默认隐藏、遥控器开启设置、时区更新和焦点行为。[与 issue #112 的联合验证](https://github.com/wobuhui666/TV/actions/runs/42842338881)确认「字幕 · 音轨 · 弹幕」面板标题与常显时钟可以同时显示。
