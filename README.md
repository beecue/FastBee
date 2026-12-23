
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


[![](https://gitee.com/beecue/fastbee-sdk/raw/master/Arduino/FastBeeEsp32/device.png)](https://gitee.com/beecue/FastBee-Arduino)

---

### 三、快速开始

1. **环境准备**：确保服务器已安装 `Docker` 和 `Docker Compose`。
2. **执行命令**：
   ```bash
   sudo wget -c https://hub.fastbee.cn/resource/install.sh && bash ./install.sh
   ```
   根据提示选择“开源版本”，脚本将自动完成所有服务的拉取与启动。
3. **访问系统**：部署完成后，通过浏览器访问 `http://你的服务器IP:端口`，默认账号为 `admin`，密码为 `admin123`。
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

##### 3.0.0 数据库准备

**暂停实库安装、存量升级与完成态复核。** 旧增量文件把两处列定位语句算进了 `sys_user` 默认值，可能在 A01 改表之后停止。本候选已按物理列序修订。若旧文件可能已执行，立即停写并隔离，保全首错、对象、主键、权限、待投递状态、执行流水和备份。查清已提交的 DDL 和恢复点，按同版本一致性备份恢复并逐键核回。禁止直接重跑、伪报完成或靠事务回滚撤销 DDL。

- **版本与环境。** 同一套应用及下方两个入口针对官方 MySQL 5.7.35 和 8.0.16（8.0 系列最低版本），两版实库验收均待完成。其他补丁不能代替这两次验证。核准社区版或企业版产品标识、实际服务端与客户端版本及 Connector/J 8.0.33。先确认 InnoDB 严格模式、动态行格式、页大小至少 16 KiB、足够建表空间、utf8mb4 连接与脚本要求的 SQL 模式。仅限可查看全部元数据且已核准的专用账号，需要例程创建、执行和删除、临时表、建表、改表、索引、引用及相关表读写权限。关闭业务写入与调度，先验证备份可恢复。
- **写入保护。** 5.7.35 通过额外的 STORED 生成列在非法组合上触发 JSON 错误，8.0.16 使用强制 CHECK。两版须在业务写入前通过临时表的非法新增与更新检查。首次改密阶段和修订必须匹配。外置目标只允许已选的存储，P 不能有票据，I 和 D 要有 36 字符票据。业务写入须显式列名，不能写生成列。新增与升级后要分别核对约束定义及直接写入拒绝，保持首次改密暂停、外置冻结、未知结果不重投和缺任务暂停。
- **容器样例。** [Compose](docker/data/docker-compose.yml) 需显式提供 `FASTBEE_MYSQL_VERSION`，两个验证目标分别为 `5.7.35` 和 `8.0.16`。镜像标签不证明实际版本或兼容性。按版本分别准备新空卷和空初始化目录，禁止换镜像复用旧卷，禁止把历史转储和新脚本一起挂入。先检查实际配置、挂载与空库，再从单独受控连接提供变量并手动执行相应入口。
- **全新安装**使用独占的新空卷和空库，唯一入口为 `springboot/sql/3.0.0/fastbee_3.0.0.sql`。核对宿主目录 `/var/data/mysql/initdb` 到 `/docker-entrypoint-initdb.d` 的挂载，排除旧转储 `docker/data/mysql/initdb/fastbee.sql`、`springboot/sql/fastbee.sql` 和其他初始化文件。
- **已有 2.1 数据**先核清正式标签或维护版、执行记录、可恢复备份及停写条件，再单独评审增量脚本 `springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql`。不要执行新装脚本。中断后先核对实际状态，禁止直接重跑。回退须匹配应用和数据。旧会话重新登录。
- **执行前**逐项核对脚本头的前提。用支持 `DELIMITER` 且遇错即停的客户端，在同一独占连接中显式提供 `@fb_schema`、`@fb_review`、`@fb_store`，外置存储还需 `@fb_outbox`。新装须指定 `@fb_captcha` 和 `@fb_registration`。升级须核实 `@fb_origin`、`@fb_stage`、`@fb_dependencies` 并设置 `group_concat_max_len` 至少为 16384。仅挂载脚本无法提供这些输入。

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
- [快速部署](https://fastbee.cn/doc/install/docker.html)：安装好docker和docker-compose后执行命令 `  sudo wget -c https://hub.fastbee.cn/resource/install.sh && bash ./install.sh  ` 然后选择开源版本，等待完成部署

|空气检测仪|   物联网开发板 |  Air724开发板 |  智能开关| [查看更多>>](https://fastbee.cn/doc/device/)  |
|  :----:  | :----------:  |:----------:  |:----------:  |:----------:  |
| ![](https://oscimg.oschina.net/oscnet/up-ad98a81677e5e68d660866770e3266ca4cf.png) | ![](https://oscimg.oschina.net/oscnet/up-68caf860d0659444e73f42717a03d2fdf72.png) | ![](https://oscimg.oschina.net/oscnet/up-cf690f6058042dccb567ff382ea9432ebab.png) |![](https://oscimg.oschina.net/oscnet/up-c4a7971510127324d6566dd6ea95d571483.jpg) | ![](https://oscimg.oschina.net/oscnet/up-4ce09be3599e3ff7ed91fe182572abd258b.jpg) | 

---

### 五、其他

1. **商用授权**：开源版本采用 Apache-2.0 协议，可直接商用。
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