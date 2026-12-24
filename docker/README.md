# FastBee 3.0.0 Docker 部署

## 全新安装

使用随 3.0.0 发布的完整 `data` 包，在未部署过 FastBee 的主机上解压到 `/var/data`。核对应用版本、镜像来源、服务端口、证书、数据库和 Redis 凭据，替换样例配置并限制网络访问。请勿将仓库自带的早期示例 JAR 和旧版 Web 产物直接用于 3.0.0。

```sh
cd /var/data
docker compose up -d
```

使用支持 `service_healthy` 的 Compose。默认使用 MySQL 8.0.16 和按摘要固定的 Java 21 运行镜像。需要 5.7.35 时在首次启动前配置 `FASTBEE_MYSQL_VERSION=5.7.35`，后续保持同一配置。可用 `FASTBEE_JAVA21_IMAGE` 指定已核验的 Java 21 镜像。镜像标签用于复现兼容环境，部署前另行评估所选补丁及镜像的支持情况。

- 容器首次初始化 `fastbee` 库时只读挂载 [mysql/initdb/fastbee.sql](data/mysql/initdb/fastbee.sql)。该文件与[权威新装 SQL](../springboot/sql/3.0.0/fastbee_3.0.0.sql)同步。默认使用 MySQL 存储、开启验证码和注册。无需手动导入或填写会话变量。
- Java 等待 MySQL 通过 TCP 健康检查。检查覆盖保护列、辅助过程清理、基础种子、4 张 AI 表和带译文的 14 个 AI 权限标识。使用 `docker compose ps` 查看状态，失败时先用 `docker compose logs mysql` 核实首错，不要删除原卷或重复初始化。数据库就绪后仍须核实前后端及登录。新装管理员为 `admin`，密码为 `iot_admin`，首次登录不强制改密。升级保留原密码。
- 新卷保留 2.1 原始演示数据，包括第三方绑定、OAuth 令牌、设备、媒体服务与调度记录。请在隔离环境导入。对外开放前更换示例凭据并核查账号、注册开关、外部地址、历史绑定与定时任务。原版 SIP 样例的归属问题见[数据库说明](../README.md)。
- 已有库继续使用原 MySQL 镜像及配置。启动检查会拦截常见的 5.7 和 8.0 数据目录混用，无法替代确切补丁核对。升级应用与更换数据库服务端是独立操作。

## 物联网助手（可选）

默认 MySQL 方案共 74 张表，包含 `ai_provider`、`ai_model`、`ai_chat_session` 和 `ai_chat_message`。即使暂不启用对话，也需同步这四张表和配套菜单，才能通过数据库健康检查。

- 启用时，在 `java` 服务的受保护外部配置中提供 `fastbee.ai.master-key`，使用 32 个随机字节的标准 Base64 编码。分发包不含主密钥。请单独备份并在恢复时核对，避免将密钥写进镜像、仓库、SQL 或日志。
- 进入“人工智能 → 模型管理”，配置厂商凭据并启用一个默认聊天模型。按需分别授予对话、本人运行记录和模型管理权限。
- 保留 [Nginx 的流式代理](data/nginx/nginx.conf)对 `/prod-api/ai/chat/send/stream` 的单独配置。上层代理也要关闭该路径的响应缓冲和压缩，核实首段在回答完成前到达。连接中断后先核对运行记录，避免重复发送。

## 存量升级

停写并暂停调度，保留原应用、配置和可恢复的同版备份。先核对来源版本、跨库依赖、现有引用和历史归属。专用库可直接在同一个新连接执行[升级 SQL](../springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql)，分发包内位置为 `mysql/upgrade/fastbee_2.1_update_3.0.0.sql`。无需预设来源或阶段。已有卷不会自动运行新装或升级 SQL。完整的旧版 3.0.0 库也使用该升级文件补齐 AI 表、菜单和译文。已含完整 AI 结构和种子的库仅复核。若发现部分建表或菜单冲突，保留现场并核查恢复点。

标准 Docker 部署也可以使用随包的 [upgrade.py](data/upgrade.py)。适用于 Compose 的 `mysql` 服务、库名 `fastbee` 和 MySQL 存储，要求 Python 3.9+、本机 Docker CLI、容器内可用的 MySQL 管理凭据和充足的临时空间。运行用户需要有权管理目标容器。以下示例要求事先准备受限备份目录。

```sh
# 默认只备份、验证恢复和演练，不修改原库
python3 upgrade.py --container mysql --backup-dir /srv/fastbee-backups

# 确认目标及停写条件后，重新备份、演练并升级
python3 upgrade.py --container mysql --backup-dir /srv/fastbee-backups --apply
```

每次在独立目录保留备份与升级文件。工具用同一镜像创建无外部网络的临时容器，恢复后逐字节比较两次逻辑导出，再运行升级演练。仅在指定 `--apply`、演练成功且原库身份与内容未变时执行增量。已完成的目标跳过写入。任何差异或异常都会停止。不会自动重启后端或替换原卷。

成功后检查账号权限、菜单、配置、设备及历史记录，使用匹配的 3.0.0 应用并重新登录。若中断，保留首错、执行日志和备份，保持停写，核清已提交的结构和数据。需要回退时在独立同版实例恢复一致备份并核实数据，再配套回退应用与配置。不要依赖事务回滚撤销 DDL。

## 制作部署包

下列步骤供维护者在源码根目录执行，普通安装无需运行。

1. 以 `springboot/sql/3.0.0` 为源。新装 SQL 改动后执行 `python3 docker/prepare.py --sync`。执行 `python3 docker/prepare.py` 校验副本，`python3 docker/test_install.py -v` 验证离线用例。
2. 新建独立的 `data` 暂存目录，先放入本次开源构建的 `java/fastbee-admin.jar`、`nginx/vue` 下的 Vue3 产物以及核验过的 Nginx 配置、证书、H5 与 ZLMediaKit 资源。不得包含运行数据、旧 SQL、旧 Compose 或历史备份。
3. 执行 `python3 docker/prepare.py --stage /path/to/stage/data`。工具检查 Java 21、Spring Boot 3、应用版本、内嵌的 `fastbee-ai` 模块、流式代理和 Vue3 入口，写入两份 Compose 配置、客户端配置、唯一新装副本、升级文件和升级工具。已存在的目标文件不会被覆盖。
4. 分别核验 `docker-compose.yml` 和 `docker-compose-fastbee.yml`。后者供安装器的镜像仓库选项使用。发布前必须核实目标仓库的镜像路径、版本、架构及摘要确实可用。确认两个入口的数据库卷、健康检查、Java 及 Redis 配置一致。完成实际安装和升级验收后，再按发布流程制作以 `data/` 为顶层的分发包。修改源码不会更新官网现有下载包。
