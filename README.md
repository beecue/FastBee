
[English](./README.en.md) | 简体中文


FastBee 是一款面向中小企业与个人开发者的**轻量**、**易用**、**全栈**开源物联网平台。

---

### 一、项目介绍

FastBee 集设备管理、数据监控、多端应用于一体，支持[一键容器化部署](https://fastbee.cn/doc/install/docker.html)，适用于智能家居、智慧办公、智慧社区、农业监测、水利监测、工业控制等多种场景。平台基于 Spring Boot 开发，<b>内置 MQTT 服务端，无需额外部署 EMQX 或其他 MQTT 服务端</b>，前端采用 Vue 与 ElementUI，移动端支持微信小程序、Android、iOS 及 H5，设备端兼容 ESP32、ESP8266、树莓派、合宙等常见硬件。

---

### 二、系统功能

| 系统功能    | 功能说明                                                                       |
|---------|----------------------------------------------------------------------------|
| 产品管理    | 创建产品、定义物模型、设置设备认证方式、管理产品分类及固件版本                                            |
| 设备管理    | 设备注册、分组、实时状态监测、远程控制、操作日志追溯及设备分享功能                                          |
| 物模型管理   | 提供标准化的属性、功能和事件定义，实现设备与平台的数据语义统一                                            |
| 规则脚本    | 对设备上报和平台下发的原始数据进行处理，转发后匹配设备交互格式                                            |
| MQTT 接入 | 内置基于 Netty 开发的 MQTT Broker，无需额外部署第三方服务                                  |
| 视频监控接入  | 支持 GB/T 28181 国家标准协议，实现视频直播与设备管理                                           |
| 权限管理    | 基于成熟的若依权限框架，实现用户、角色、部门、岗位及操作日志的精细化管控                                       |
| 多数据源    | 支持 MySQL、PostgreSQL、MSSQL 等关系型数据库                                          |
| 时序数据库   | 支持 TDengine、ioTDB、influxDB 等时序数据库                                          |
| 硬件 SDK  | 提供 ESP-IDF、Arduino、树莓派、合宙等常见硬件平台的接入示例与 SDK                                 |
| 多端应用支持 | 保留原 Web 入口、微信小程序、Android/iOS App 及 H5。3.0.0 控制台待独立发布验收 |
| 一键部署    | 推荐使用 Docker 容器化部署，支持[快速搭建](https://fastbee.cn/doc/install/docker.html)完整环境 |


[![](https://gitee.com/beecue/fastbee-sdk/raw/master/Arduino/FastBeeEsp32/device.png)](https://gitee.com/beecue/fastbee-esp32)

---

### 三、快速开始

1. **环境准备**：确保服务器已安装 `Docker` 和 `Docker Compose`。
2. **执行命令**：
   ```bash
   sudo wget -c https://hub.fastbee.cn/resource/install.sh && bash ./install.sh
   ```
   根据提示选择“开源版本”，脚本将自动完成所有服务的拉取与启动。
3. **访问系统**：部署完成后，通过浏览器访问 `http://你的服务器IP:端口`，3.0.0 新装使用 `admin` 和 `iot_admin` 登录，首次登录不强制改密。升级后请使用原账号和密码。
4. **详细步骤**：请查阅 [官方安装文档](https://fastbee.cn/doc/install/docker.html)。

---


### 四、技术栈
##### 服务端
- 3.0.0 后端候选使用 Java 21、Spring Boot、Sa-Token 和 MyBatis。数据库版本及方言需分别核实。
- 开发工具：IDEA
- 从 `springboot` 构建 `fastbee-admin.jar`，使用经验证的 Java 21 运行环境。仓内示例包和镜像不作为发布依据。

##### 3.0.0 候选启动脚本

- 交付时将 [fastbee.sh](springboot/fastbee.sh) 或 [fastbee.bat](springboot/fastbee.bat) 与已核验的 `fastbee-admin.jar` 放在同一本机专用目录。将 `JAVA_HOME` 设为含 `release` 文件的 Java 21 绝对目录。使用独占账号、可写且仅受信人员可修改的目录，确保能查看全部候选 Java 进程。不要通过目录别名、参数文件、手工命令或另一个服务管理器混用同一包。
- Linux 交付副本使用 UTF-8 无 BOM、LF 和 `/bin/sh`，复制后复核换行。需要 Python 3.9+、可见的 `/proc` 和支持 pidfd 的内核及运行环境。调用示例为 `sh "/opt/FastBee Service/fastbee.sh" status`。停止只对复核后的进程句柄发送 TERM。
- Windows 使用本地盘、Windows PowerShell 5.1、CIM 和允许本地编译的 Add-Type。调用示例为 `"D:\FastBee Service\fastbee.bat" status`，不带参数显示菜单。交付运行 `javaw.exe`。停止会强制终止已核准的单个进程，须先按业务流程停流并确认可中断。开发时从源码树运行 [bin/run.bat](springboot/bin/run.bat)，保留上级 `fastbee.bat`，仅以前台 `java.exe` 运行 `springboot/fastbee-admin/target/fastbee-admin.jar`，返回子进程退出码。
- 交付命令为 `start`、`status`、`stop`、`restart`。停止最多等待 30 秒，重启要求原实例确已退出。状态、停止或重启遇未运行返回 3，参数错误、重复启动、锁冲突、归属不明或其他失败返回非零。启动发起后还要确认进程存在，成功返回 0 仍须另验应用就绪。目录内 `.fastbee-admin.lock` 和 `.fastbee-admin.state.json` 供脚本独占与核对实例。异常退出、旧版本实例、记录缺失或不符时先核对进程、包路径及启动记录，保留现场，确认无存活实例后再人工归档失效记录。禁止删锁绕过检查或按名称强停。

##### Web端
- 3.0.0 候选使用 Vue 3、TypeScript 和 Vite。保留 `vue` 作为原生产入口，未授权前不切换。
- 开发工具：Visual Studio Code
- 在 `vue3` 按锁文件构建并复核 `dist` 清单、主站与 H5 深链接、API 和 MQTT。切换时只启用一套主站。

##### 3.0.0 数据库安装与升级

在 DBX、Navicat 或 MySQL 命令行选中目标库，用**同一条新连接一次执行对应的完整文件**。默认使用 MySQL 存储，无须先执行查询、设置会话变量或编辑 SQL。客户端需支持 `DELIMITER`，开启自动提交、外键和唯一性检查，关闭“出错后继续”。禁止 `--force`。

| 使用场景 | 选择文件 | 脚本行为 |
| --- | --- | --- |
| 新建专用空库 | [fastbee_3.0.0.sql](springboot/sql/3.0.0/fastbee_3.0.0.sql) | 默认开启验证码和注册。MySQL 存储共 74 张表，保留 2.1 正式版的组织、账号、角色、菜单授权、配置、协议及样例数据。新装仅更换管理员密码，并补充多语言目录、数据中心与 AI 功能 |
| 升级原有 2.1 库 | [fastbee_2.1_update_3.0.0.sql](springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql) | 先停写、暂停调度并验证备份可恢复。自动识别正式标签 63 表或维护版 70 表，按字段、默认值、索引、外键及存量引用逐项校验。保留原记录、账号及配置 |
| 已完整安装或升级到 3.0.0，尚无 AI 表 | [同一升级文件](springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql) | 同样先停写、暂停调度并验证备份。核对原结构、基础数据及完成状态后，补齐 4 张 AI 表和 15 项菜单、按钮及其译文。已有部分 AI 表或菜单冲突时停下核查，勿用新装文件补库 |
| 已有旧版 3.0.0 菜单 | [同一升级文件](springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql) | 停写并核验备份后执行。将“智能助手”更名为“人工智能”，保留视频中心和数据可视化，其余一级菜单移至“物联网”。仅为原有相关角色补充无业务权限的父目录。配套更新 Vue3 并重新登录 |

**演示数据与上线准备**

新装保留 2.1 的第三方绑定、OAuth 令牌、Quartz 调度记录、设备和媒体配置。请在隔离环境导入。对外开放前更换默认密码与示例凭据，核查其他账号、注册开关、登录绑定、外部地址及任务，避免连接历史服务或设备。

升级只补缺少的内置目录、译文和新功能，不给原角色追加权限。2.1 原样例含 5 条缺设备的 SIP 登记与 2 条归属不一致的通道。脚本核对整组样例及设备绑定后原样保留，返回 `ORIGINAL_DEMO_PRESERVED`，不推断归属。其他冲突会停止升级。使用视频功能前需独立确认实际归属。

- 使用官方 MySQL 5.7.35 或 8.0.16（8.0 系列最低目标）。使用能看全元数据且有例程、临时表、建表、改表、索引、引用和读写权限的账号。确保 InnoDB 严格模式、动态行格式、页大小至少 16 KiB 及足够的建表空间。脚本使用 utf8mb4，自动处理严格 SQL 模式及结构检查的会话长度。5.7 通过 STORED 生成列校验，8.0 另用命名 CHECK。业务写入须显式列名并排除生成列。
- 正常执行后无脚本辅助过程。目录完整的库重复执行时只核对业务数据，返回 `CHECK_ONLY`。若上版新装仅留下三个辅助过程，脚本会核对空库、定义、创建者及安全类型。无法确认归属、出现不支持的结构或部分迁移时会停止。遇错保留首错和备份并断开连接，不要跳过检查或手工删对象。DDL 已提交时要按一致恢复点恢复同版本数据库及配套应用，事务回滚无法撤销已提交的 DDL。
- 特殊部署可在同一连接指定 `@fb_store` 为 `taos`、`iotdb` 或 `influx`，并指定 `@fb_outbox = 'SCHEMA_ONLY'`，在业务库额外创建待投递表，共 75 张表。新装可用小写字符串 `'true'` 或 `'false'` 覆盖 `@fb_captcha` 和 `@fb_registration`。外置投递仍冻结，未知结果不得重投，缺任务定义时暂停相关功能。升级前另核跨库依赖和历史业务归属，SQL 无法确认库外备份。
- **Docker 新部署**使用配齐 3.0.0 前后端产物的[部署包](docker/README.md)。新卷首次启动只导入一个新装副本，Java 等待数据库结构和基础数据就绪。已有卷不会自动升级。不要混用旧转储 `springboot/sql/fastbee.sql`，不要在旧卷上切换 MySQL 版本。

##### 3.0.0 物联网助手（可选）

- 新装和升级都包含厂商、模型、会话和消息表。脚本不预置模型凭据，也不自动给普通用户授权。未配置模型时可继续使用原有 IoT 功能。
- 启用前，通过后端外部配置注入 `fastbee.ai.master-key`，值为 32 个随机字节的标准 Base64 编码。主密钥与数据库分开保管和备份。恢复时需使用匹配的主密钥，否则无法读取已有厂商凭据。
- 在“人工智能 → 模型管理”先配置并启用厂商，再选择一个启用的默认聊天模型。支持 OpenAI 兼容接口和 DashScope 文本模型。厂商类型和地址不变时，编辑留空可保留原密钥。变更类型或地址时须重新输入。
- 对话仅支持多轮文字问答，不能读取平台数据或控制设备。提问需 `ai:chat:add`。从本人历史恢复还需 `ai:chatRecord:list` 和 `ai:chatRecord:query`。删除记录、维护模型和厂商须分别授权。

##### 移动端（微信小程序 / Android / Ios / H5）
- 相关技术：uniapp、[uView](https://www.uviewui.com/)、[uChart](https://www.ucharts.cn/)
- 开发工具：HBuilder
- 源码地址：[https://gitee.com/beecue/fastbee-app](https://gitee.com/beecue/fastbee-app) 

##### 硬件端
- 相关技术： ESP-IDF、Arduino、FreeRTOS、Python、Lua等
- 开发工具：Visual Studio Code 和 Arduino等
- 源码地址：[https://gitee.com/beecue/fastbee-sdk](https://gitee.com/beecue/fastbee-sdk)

##### 部署与运维
- 相关技术：docker、docker-compose、shell
- [Docker 一键部署与存量升级](docker/README.md)适用于 3.0.0 配套分发包。官网安装器实际下载的版本请以对应发布包为准。

|空气检测仪|   物联网开发板 |  Air724开发板 |  智能开关| [查看更多>>](https://fastbee.cn/doc/device/)  |
|  :----:  | :----------:  |:----------:  |:----------:  |:----------:  |
| ![](https://oscimg.oschina.net/oscnet/up-ad98a81677e5e68d660866770e3266ca4cf.png) | ![](https://oscimg.oschina.net/oscnet/up-68caf860d0659444e73f42717a03d2fdf72.png) | ![](https://oscimg.oschina.net/oscnet/up-cf690f6058042dccb567ff382ea9432ebab.png) |![](https://oscimg.oschina.net/oscnet/up-c4a7971510127324d6566dd6ea95d571483.jpg) | ![](https://oscimg.oschina.net/oscnet/up-4ce09be3599e3ff7ed91fe182572abd258b.jpg) | 

---

### 五、其他

1. **商用授权**
   - **社区版**采用 [Apache-2.0](./LICENSE) 协议，允许商用。使用时须遵守协议，并保留相关版权和许可声明。
   - **专业版**和**集群版**均为闭源商业版本，使用时须取得相应版本的商业授权。
   - **FastBee-ESP32 固件**独立采用 AGPLv3 协议，允许在遵守协议的前提下[商用](https://www.fastbee.cn/doc/device/v2/dev/commercial-license.html)。
2. **在线演示**：[商业版本演示地址](https://iot.fastbee.cn/)（开源版本暂仅支持 MQTT 协议）。
3. **系统文档**：[https://fastbee.cn/doc/](https://fastbee.cn/doc/)
4. **QQ 交流群**：720136372、946029159、1073236354

---

### 六、部分图片

![部分功能截图](https://oscimg.oschina.net/oscnet/up-972dea7b54eca705dcc8bf2fe0680b12c09.png)
![部分功能截图](https://oscimg.oschina.net/oscnet/up-6d89f1558797a9becf07c20f92c1407a13a.png)

<table>
    <tr>
        <td><img src="https://oscimg.oschina.net/oscnet/up-19ef5b528bb044253848722118b694bef47.png"/></td>
        <td><img src="https://oscimg.oschina.net/oscnet/up-8b4c24353bc2340b8362438b87ceac27a9d.png"></td>
    </tr>
    <tr>
        <td><img src="https://oscimg.oschina.net/oscnet/up-a0c864679be6c4f9bb5547244aeb19657b4.png"/></td>
        <td><img src="https://oscimg.oschina.net/oscnet/up-9cc3bc5abe8dd95cb3924e5f7b6864a0342.png"/></td>
    </tr>
    <tr>
        <td><img src="https://oscimg.oschina.net/oscnet/up-ec8c6251884d81f234487d3e25d459ce302.png"/></td>
        <td><img src="https://oscimg.oschina.net/oscnet/up-e5e7ef5027723051e97d6861d4296c08da5.png"/></td>
    </tr>
    <tr>
        <td><img src="https://oscimg.oschina.net/oscnet/up-3ae8cef86db794ff37d9186e83b12b88958.png"/></td>
        <td><img src="https://oscimg.oschina.net/oscnet/up-e20900a12e3781467d05163665ca04645fa.png"/></td>
    </tr>
    <tr>
        <td><img src="https://oscimg.oschina.net/oscnet/up-5c755895fc1a7ba02d487b75cf493ffb0df.png"/></td>
        <td><img src="https://oscimg.oschina.net/oscnet/up-4e279e657c6f8b6af2d58fa215ab7fae02d.jpg"></td>
    </tr>
</table>

---

FastBee 项目代码完全开源，覆盖设备 SDK、后端服务、前端应用和移动端，兼顾成熟度、性能与开发效率，适合中小企业快速构建物联网业务，也便于开发者进行二次开发与学习研究。