# FastBee 项目协作说明

## 从 Gitee 同步到 GitHub

本机镜像任务默认只处理 `FastBee`。脚本 `D:\project\github\sync.bat` 调用同目录的 `sync.py`，每次读取 Gitee 远程 `master`。它不切换或提交当前开发分支，未推送的改动、其他分支和标签不会同步。

| 用户要求 | PowerShell 命令 |
| --- | --- |
| 只检查差异 | `& 'D:\project\github\sync.bat' --check FastBee` |
| 获取最新代码到本地镜像，不推送 | `& 'D:\project\github\sync.bat' --pull-only FastBee` |
| 把本项目同步到 GitHub | `& 'D:\project\github\sync.bat' --sync FastBee` |

- 批量操作时将末尾的项目名换成用户点名的列表，如 `FastBee-Edge FastBee-Robot`。只有明确要求全部五个项目时才换成 `--all`。支持 `FastBee`、`FastBee-App`、`FastBee-ESP32`、`FastBee-Edge`、`FastBee-Robot`。
- `--pull-only` 只快进 `D:\project\github\FastBee` 的本地 `master`。用户明确要求同步到 GitHub 时直接执行 `--sync`，它会先获取最新代码，再按需快进、推送并核验。两个选项都不再提示确认。
- 检查 `$LASTEXITCODE`，逐项报告提交 ID、是否推送及跳过或失败原因。保留未提交改动，遇到分叉不强推。详细用法见 `D:\project\github\AGENTS.md`。
