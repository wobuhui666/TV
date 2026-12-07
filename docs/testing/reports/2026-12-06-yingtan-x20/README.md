# 影探点播代理与 X20 实测

2026-12-06，X20（Android 10／API 29，ARM64）通过 TV 的 Python Loader 从 jsdmirror 加载影探，并用同一运行时的 Media3 ExoPlayer 播放《庆余年第二季》第 1 集。镜像与源仓库字节一致，脚本 SHA-256 为 `dd9029e14cec26d1e74e678873037af592a2028963cc0ec2ebd5b69cd25b5ebc`。[固定提交](https://github.com/zhhshss/tv-python-sources/commit/a3b534584c81d81514128328a1dab59eaa549104) · [jsdmirror](<https://cdn.jsdmirror.com/gh/zhhshss/tv-python-sources@a3b534584c81d81514128328a1dab59eaa549104/yingtan.py>)

## 代理与设备验证

附件的代理把短 Range 的尾块放入全块缓存。连续读取 8 字节和 65,536 字节可稳定复现 `IncompleteRead`。修复后缓存对齐的完整块、校验上游 206 区间和总长度，并按请求边界顺序发送。默认 8 路并发，通过 `pump_w` 可在 1–32 路内调整。移除了原脚本的免费代理回退。WEX 通过 `prefer_line=移动云` 将实测出画面的线路排在首位。

- 主机执行 `python3 -m unittest -v test_yingtan`，7 项通过，覆盖线路排序、伪装头偏移、闭区间、开放尾端、后缀、416，以及上游忽略区间、区间错位、编码和截断。
- X20 读到 14 个分类、40 条推荐、20 条电影分类结果和 3 条搜索结果。实际详情返回 3 条线路。
- 设备经本地代理取得 206，先读 8 字节再读 65,536 字节，两次读取的前 8 字节一致，跨块 24 字节与后缀 64 字节读取成功。播放器自然推进至少 3.5 秒后跳转至 120 秒，继续渲染视频帧。

| 线路 | 分集数 | 视频分辨率 | 播放器准备至首帧观测 | 跳转后新增帧 | 结束时播放位置 |
| --- | --- | --- | --- | --- | --- |
| 移动云 | 36 | 3840×2160 | 2178 ms | 12 | 121.58 秒 |
| 联通云 | 36 | 无视频帧 | — | — | — |

联通云的同集 HEVC Main 10 样本使用此前的 [镜像提交](https://github.com/zhhshss/tv-python-sources/commit/befa1a3ccd55ce9f0b0f80e698baa1c6de77688b) 复测。Range 通过，播放位置达到 34.14 秒，视频帧计数为零。表中移动云使用最终配置和镜像，播放窗口为 TV 的调试 PlayerView。离屏探针曾遇到移动云硬件解码器初始化错误，切换至播放窗口后复测通过。

本轮覆盖短时间静音解码和单次跳转。全量剧集、音频输出、MPV 和持续吞吐未测。

## 测试包与配置回读

独立 Gradle 测试包的构建因 daemon 中断而失败。实际验证使用本地已有的 TV 5.8.7 ARM64 debug APK，调整包名和清单标识后签为临时测试包，核对 1,886 项 APK 负载。基底 APK 的 SHA-256 为 `eb40eaea8cdff8a3b139279047f3c4cfcce3da3c2b9d4206402ae7097a538569`，测试包为 `730e3ce06e212adda114ea680a8ad26a5d85cd6a04eb2da3ac741e46fec1b1f9`，轻量探针为 `981cd97b5454fa975e4309b3709e3d9fb789332ec7ee61a36ec0d29b913afb22`。当前应用源码提交与该基底 APK 的对应关系未复核。

坚果云于 `2026-12-06T06:45:31Z` 接受 ETag 条件 PUT（HTTP 204）。GET 回读逐字节一致。点播项新增 `py_yingtan`，更新后有 125 个点播源和 6 项直播配置。配置 SHA-256 为 `663b85a906dcc5ae65eeca486a5ec18af5b888df373388ea5f8bf6f8f1aabefd`。
