## Translations

English | [简体中文](./README.md)

---

#### Security Notice

Please comply with cybersecurity regulations, update source code in time to fix vulnerabilities, strengthen server protection, and prevent security incidents. [Reference for vertical privilege escalation fix >>](https://fastbee.cn/doc/relate/bug.html)

<br /><br />

FastBee is a **lightweight**, **easy-to-use**, and **full-stack** open-source IoT platform for SMEs and individual developers.

---

### 1. Project Introduction

FastBee integrates device management, data monitoring, and multi-end applications. It supports [one-click containerized deployment](https://fastbee.cn/doc/install/docker.html) and is suitable for smart home, smart office, smart community, agricultural monitoring, water conservancy monitoring, industrial control, and many other scenarios. The platform is built on Spring Boot, and **comes with a built-in MQTT server, so no extra EMQX or other MQTT server is required**. The frontend uses Vue + ElementUI. The mobile side supports WeChat Mini Program, Android, iOS, and H5. Device-side access is compatible with common hardware such as ESP32, ESP8266, Raspberry Pi, and AirM2M.

---

### 2. System Features

| Feature | Description |
|---------|-------------|
| Product Management | Create products, define device models, configure authentication methods, and manage categories and firmware versions |
| Device Management | Device registration, grouping, real-time status monitoring, remote control, operation log tracing, and device sharing |
| Device Model Management | Standardized definition of properties, functions, and events to unify data semantics between devices and platform |
| Rule Scripts | Process raw device uplink/platform downlink data and forward it after matching interaction formats |
| MQTT Access | Built-in MQTT Broker developed on Netty, no third-party deployment required |
| Video Monitoring Access | Supports GB/T 28181 national standard protocol for live video and device management |
| Permission Management | Based on mature RuoYi permission framework for fine-grained control of users, roles, departments, posts, and operation logs |
| Multi Data Sources | Supports relational databases such as MySQL, PostgreSQL, and MSSQL |
| Time-Series Databases | Supports TDengine, ioTDB, influxDB, and more |
| Hardware SDK | Provides SDKs and access examples for ESP-IDF, Arduino, Raspberry Pi, AirM2M, and other common hardware platforms |
| Clients | The existing Web entry, mobile apps, mini program and H5 remain in place. The 3.0.0 console awaits release approval. |
| One-Click Deployment | Docker containerized deployment is recommended for [quick setup](https://fastbee.cn/doc/install/docker.html) |

[![](https://gitee.com/beecue/fastbee-sdk/raw/master/Arduino/FastBeeEsp32/device.png)](https://gitee.com/beecue/fastbee-esp32)

---

### 3. Quick Start

1. **Prerequisites**: Make sure `Docker` and `Docker Compose` are installed on your server.
2. **Run command**:
   ```bash
   sudo wget -c https://hub.fastbee.cn/resource/install.sh && bash ./install.sh
   ```
   Select the "Open Source Version" as prompted. The script will automatically pull and start all services.
3. **Access system**: After deployment, open `http://your-server-ip:port` in a browser. A new 3.0.0 installation uses `admin` and `iot_admin` without a required password change at first login. Upgrades keep existing credentials.
4. **Detailed guide**: Please refer to the [official installation documentation](https://fastbee.cn/doc/install/docker.html).

---

### 4. Tech Stack
##### Backend
- The 3.0.0 backend targets Java 21, Spring Boot, Sa-Token and MyBatis. Verify each database product and version separately.
- Development tool: IDEA
- Build `fastbee-admin.jar` from `springboot`. Verify the Java 21 runtime and the package. Treat the bundled archive and image as examples.

##### Candidate launch scripts for 3.0.0

- Put [fastbee.sh](springboot/fastbee.sh) or [fastbee.bat](springboot/fastbee.bat) beside the verified `fastbee-admin.jar` in a private, writable local directory. Set `JAVA_HOME` to an absolute Java 21 installation with a `release` file. Use a dedicated account with visibility into all candidate Java processes. Restrict write access to trusted operators. Avoid directory aliases, argument files, manual launches and other supervisors for the same package.
- On Linux, verify that the deployed copy uses UTF-8 without a BOM, LF and `/bin/sh`. Python 3.9+, readable `/proc` and kernel and runtime support for pidfd are required. Example invocation is `sh "/opt/FastBee Service/fastbee.sh" status`. Stop sends TERM only through the verified process handle.
- On Windows, use a local drive and Windows PowerShell 5.1 with CIM and local Add-Type compilation enabled. Run `"D:\FastBee Service\fastbee.bat" status` or omit the argument for the menu. The release script uses `javaw.exe`. Stop forcibly terminates the single verified process. Drain traffic and confirm that interruption is safe first. For development, keep the parent `fastbee.bat` and run [bin/run.bat](springboot/bin/run.bat) from the source tree. It runs only `springboot/fastbee-admin/target/fastbee-admin.jar` in the foreground with `java.exe` and returns its exit code.
- Release commands are `start`, `status`, `stop` and `restart`. Stop waits up to 30 seconds. Restart requires a confirmed exit. Status, stop and restart return 3 for an absent instance. Invalid input, duplicate starts, lock conflicts, uncertain ownership and failures return nonzero. A launch request is followed by a process check. A successful return of 0 still requires a separate readiness check. The scripts use `.fastbee-admin.lock` and `.fastbee-admin.state.json` for exclusion and ownership. After a crash, a legacy launch or a missing or inconsistent record, preserve the evidence and verify the process, package path and start details. Archive stale records manually only after confirming there is no live instance. Never bypass the lock or kill by name.

##### Web
- The 3.0.0 candidate uses Vue 3, TypeScript and Vite. Keep `vue` as the existing Web entry until an approved cutover.
- Development tool: Visual Studio Code
- Build `vue3` from its lockfile. Verify `dist`, main and H5 deep links, API and MQTT. Publish one main entry only.

##### Database installation and upgrade for 3.0.0

Select the target database in DBX, Navicat or the MySQL CLI. Run **one complete file on one fresh connection**. The default MySQL setup needs no preliminary queries, session variables or edits. Use a client supporting `DELIMITER`. Keep autocommit, foreign key checks and unique checks enabled. Stop at the first error and never use `--force`.

| Scenario | File | Behavior |
| --- | --- | --- |
| New empty database | [fastbee_3.0.0.sql](springboot/sql/3.0.0/fastbee_3.0.0.sql) | Creates 74 MySQL tables and includes the 2.1 release data, organizations, accounts, roles, menus, grants, device examples and protocols. CAPTCHA and registration are enabled by default. The installer sets a new admin password and adds translations, Data Center and AI features |
| Existing 2.1 database | [fastbee_2.1_update_3.0.0.sql](springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql) | Suspend writes and scheduling and verify a restorable backup first. The script detects the 63-table release or 70-table maintenance schema and checks columns, defaults, indexes, foreign keys and historical references. Existing records, accounts and settings are preserved |
| Complete 3.0.0 installation or upgrade without AI tables | [Same upgrade file](springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql) | Suspend writes and scheduling and verify recovery first. After checking the schema, seeds and completion state, the script adds 4 AI tables and 15 menu and action entries with translations. Stop and investigate partial AI schemas or menu conflicts. Never use the installer to repair an existing database |
| Existing 3.0.0 menu layout | [Same upgrade file](springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql) | Stop writes and verify the backup first. The script renames AI to Artificial Intelligence and groups all other top-level entries except Video center and Data visualization under Internet of Things. Only roles with a moved entry receive its parent directory, which grants no business permissions. Update Vue 3 and sign in again. |

- Target official MySQL 5.7.35 or 8.0.16, the minimum for 8.0. Use full metadata visibility and privileges for routines, temporary tables, DDL, indexes, references and reads and writes. Confirm InnoDB strict mode, dynamic row format, at least 16 KiB pages and adequate space. The script selects utf8mb4 and handles strict SQL mode and the metadata comparison limit. Both versions use STORED generated columns. MySQL 8.0 also enforces named CHECK constraints. Specify writable columns explicitly.
**Demo data and deployment**

The installer includes historical third-party links, OAuth tokens, scheduler state, device settings and media endpoints. Import into an isolated environment. Before exposing the service, change the default password and demo credentials, review all accounts and registration settings, and verify bindings, external endpoints and scheduled jobs.

The upgrade preserves role grants and fills missing built-in catalog entries and translations. It retains five unlinked SIP registrations and two mismatched channels only when the entire original sample and the linked device match. The result `ORIGINAL_DEMO_PRESERVED` indicates that ownership still needs review before video use. Other ownership conflicts stop the upgrade.

- A successful run removes the helper procedures. Running the same file on a completed database with a full catalog checks business data without changing it and returns `CHECK_ONLY`. In an empty database, the installer recognizes the three previous helpers only if their bodies, owner and security mode match. Unknown objects and incomplete migrations stop the import. Preserve the first error and backup, disconnect and reconcile committed DDL before recovery. Restore the matching application and a consistent backup on the same MySQL version. A transaction rollback cannot undo committed DDL.
- External storage requires `@fb_store` set to `taos`, `iotdb` or `influx` and `@fb_outbox = 'SCHEMA_ONLY'` on the same connection. The outbox adds one table to the application database, bringing the total to 75. Optional fresh-install settings `@fb_captcha` and `@fb_registration` accept lowercase strings `'true'` and `'false'`. Keep external delivery suspended, avoid retries on unknown outcomes and pause tasks without definitions. Check cross-database dependencies and historical ownership separately. SQL cannot verify an external backup.
- **Docker** requires a [3.0.0 deployment bundle](docker/README.md) with matching application and Web artifacts. A new volume imports the install file once. Java waits for the database schema and seeds. Upgrade existing volumes explicitly. Do not load the historic `springboot/sql/fastbee.sql` dump or change MySQL versions on an existing volume.

##### Optional IoT assistant in 3.0.0

- Both database paths include provider, model, session and message tables. No model credentials or automatic grants to regular users are included. Existing IoT features remain available without a model.
- Before enabling the assistant, set `fastbee.ai.master-key` in the backend’s external configuration. Use standard Base64 encoding of 32 random bytes. Store and back up the master key separately from the database. Restore the matching key to read existing provider credentials.
- In **Artificial Intelligence → Model management**, configure and enable a provider, then select one enabled chat model as the default. OpenAI-compatible and DashScope text models are supported. Leave the API key blank to retain it when editing the same provider type and endpoint. Enter it again if either changes.
- The assistant supports multi-turn text chat only. It cannot read platform data or control devices. Sending requires `ai:chat:add`. Resuming your own history also requires `ai:chatRecord:list` and `ai:chatRecord:query`. Grant deletion, model management and provider management separately.

##### Mobile (WeChat Mini Program / Android / iOS / H5)
- Technologies: uniapp, [uView](https://www.uviewui.com/), [uChart](https://www.ucharts.cn/)
- Development tool: HBuilder
- Source repository: [https://gitee.com/beecue/fastbee-app](https://gitee.com/beecue/fastbee-app)

##### Hardware
- Technologies: ESP-IDF, Arduino, FreeRTOS, Python, Lua, etc.
- Development tools: Visual Studio Code and Arduino, etc.
- Source repository: [https://gitee.com/beecue/fastbee-sdk](https://gitee.com/beecue/fastbee-sdk)

##### Deployment and O&M
- Technologies: docker, docker-compose, shell
- [Docker installation and upgrades](docker/README.md) require the matching 3.0.0 distribution. Verify the actual release supplied by the public installer.

| Air Detector | IoT Dev Board | Air724 Dev Board | Smart Switch | [More >>](https://fastbee.cn/doc/device/) |
|:------------:|:-------------:|:----------------:|:------------:|:------------------------------------------:|
| ![](https://oscimg.oschina.net/oscnet/up-ad98a81677e5e68d660866770e3266ca4cf.png) | ![](https://oscimg.oschina.net/oscnet/up-68caf860d0659444e73f42717a03d2fdf72.png) | ![](https://oscimg.oschina.net/oscnet/up-cf690f6058042dccb567ff382ea9432ebab.png) | ![](https://oscimg.oschina.net/oscnet/up-c4a7971510127324d6566dd6ea95d571483.jpg) | ![](https://oscimg.oschina.net/oscnet/up-4ce09be3599e3ff7ed91fe182572abd258b.jpg) |

---

### 5. More Information

1. **Licensing and Commercial Use**
   - The **Community Edition** is licensed under [Apache-2.0](./LICENSE). You may use it commercially if you comply with the license and retain the applicable copyright and license notices.
   - The **Professional Edition** and **Cluster Edition** are closed-source commercial products. Each requires a commercial license for that edition.
   - The **FastBee-ESP32 firmware** is licensed separately under AGPLv3, which permits [commercial use](https://www.fastbee.cn/doc/device/v2/dev/commercial-license.html) subject to its terms.
2. **Online Demo**: [Commercial version demo](https://iot.fastbee.cn/) (open-source version currently supports MQTT protocol only).
3. **Documentation**: [https://fastbee.cn/doc/](https://fastbee.cn/doc/)
4. **QQ Groups**: 720136372, 946029159, 1073236354

---

### 6. Screenshots

![Feature Screenshot](https://oscimg.oschina.net/oscnet/up-972dea7b54eca705dcc8bf2fe0680b12c09.png)
![Feature Screenshot](https://oscimg.oschina.net/oscnet/up-6d89f1558797a9becf07c20f92c1407a13a.png)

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

FastBee is fully open source across device SDK, backend services, web frontend, and mobile applications. It balances maturity, performance, and development efficiency, making it suitable for SMEs to quickly build IoT businesses and for developers to customize, learn, and research.
