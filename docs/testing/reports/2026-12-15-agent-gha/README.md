# Agent GitHub Actions 远程验证

本轮验证 `tools/dev.py gha` 的任务选择、暂存区快照、fork 运行、状态查询与失败重试。使用方式见[构建指南](../../../../LOCAL_BUILD_ENV.md#github-actions-远程验证)。

## 版本与环境

- 本地 HEAD 为 `ea88a21006eef1b1adac45bfb10e61b2d6586ad5`。工具与工作流改动仍在工作区，测试覆盖这些文件的当前内容。
- Ubuntu、Python 3.12.3／3.10.22、Git、GitHub CLI、actionlint 1.7.12。本地 Gradle 任务解析使用 JDK 21、SDK 37.0 和固定 Media3 提交 `342f6590e02ac390e0bd6b4488b8a1bff55747c1`。
- GitHub 当前登录账号为 `zhhshss`，目标仓库为 `zhhshss/TV`。

## 验证结果

| 验证 | 结果与范围 |
| --- | --- |
| `python3 -m unittest discover -s tools/tests` | 工具测试通过。使用临时 Git 仓库和模拟 GitHub 响应，检查快照、原索引保留、fork 选择、运行核对、失败步骤及 JSON 错误 |
| `python3.10 -m unittest discover -s tools/tests` | 同一工具测试在最低支持版本通过 |
| `python3 -m unittest discover -s third_party/media3 -p 'test_*.py'` | 10 项通过 |
| `actionlint` 检查两份工作流 | 通过，检查单项入口、复用调用及原有完整模式 |
| 独立目录 Gradle 离线 `--dry-run` | 单测、Lint、TV ARM64 debug、手机 ARM64 debug 四个任务解析通过。使用远端快照 `48c0f7b842ea6d1788f361f77be867a5084531d6` 的配置步骤，Gradle 返回 `BUILD SUCCESSFUL` |
| GitHub 成功／失败记录查询 | 能按指定 ID 返回仓库、SHA、状态和失败步骤，成功样本为 `40119357868`，失败样本为 `40118338184` |
| 真实触发已上传分支 | 失败，GitHub 返回 HTTP 422。JSON 保留目标仓库、分支、SHA、错误阶段和重试命令 |

临时仓库测试确实向本地 bare remote 推送快照，核对原分支、索引字节、未暂存文件和未跟踪文件保持原样。模拟的 422、502 和推送失败均返回非零。推送成功但触发失败时，重试复用已有分支。

## GitHub 结果与边界

已上传的两个独立分支以公开提交 `02d31223dd66f016ad7182cb8105089692c9a4ce` 为基线。

| 分支 | 提交 | 相对基线的文件 |
| --- | --- | --- |
| `verify/agent-test-8da58c72040f` | `fd46ed65712c90093a52453b9c1ba6d1179dcea7` | `build-validation.yml` |
| `verify/agent-test-b3fb3cab495c` | `48c0f7b842ea6d1788f361f77be867a5084531d6` | `build-validation.yml`、`tv-ui-verify.yml` |

最新分支的 SHA 可在 [GitHub](https://github.com/zhhshss/TV/tree/verify/agent-test-b3fb3cab495c) 核对。2026-12-15 用已有登录重试以下命令，退出码为 1。

```bash
./tools/dev.py gha test --repo zhhshss/TV \
  --ref verify/agent-test-b3fb3cab495c --wait --json
```

GitHub 返回 `Actions has been disabled for this repository. (HTTP 422)`。权限查询同时显示 `enabled=true`，已登记的 `tv-ui-verify.yml` 显示 `active`。按最新提交查询运行记录为零，未取得 run ID 或运行链接。该结果证明失败输出可供 Agent 读取，实际 TV 单测尚未在 GitHub 执行。根因仍需要核对仓库与账号的 Actions 限制。

Gradle 试运行只验证任务和配置解析。未执行 APK 编译、Android 单测、Lint 扫描、设备测试或真实产物下载。当前工作区其他应用改动不在远端快照验证范围内。工具新增的错误处理通过本地测试，未再次推送。
