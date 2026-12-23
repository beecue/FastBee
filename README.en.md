## Translations

English | [简体中文](./README.md)

---

#### Disclaimer and Notice: This project is for personal learning and use only. Please comply with cybersecurity regulations, update source code in time to fix vulnerabilities, strengthen server protection, and prevent security incidents. [Reference for vertical privilege escalation fix >>](https://fastbee.cn/doc/relate/bug.html)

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

[![](https://gitee.com/beecue/fastbee-sdk/raw/master/Arduino/FastBeeEsp32/device.png)](https://gitee.com/beecue/FastBee-Arduino)

---

### 3. Quick Start

1. **Prerequisites**: Make sure `Docker` and `Docker Compose` are installed on your server.
2. **Run command**:
   ```bash
   sudo wget -c https://hub.fastbee.cn/resource/install.sh && bash ./install.sh
   ```
   Select the "Open Source Version" as prompted. The script will automatically pull and start all services.
3. **Access system**: After deployment, open `http://your-server-ip:port` in a browser. Default account is `admin` and password is `admin123`.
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

##### Database preparation for 3.0.0

**Keep live installations, upgrades and completed-state checks on hold.** The previous upgrade file included two placement clauses in the column defaults for `sys_user`. It could stop after applying A01. The candidate uses physical column order. If the previous file may have run, isolate the database and stop writes. Preserve the first error, objects, key values, permissions, delivery states, execution history and backups. Identify committed DDL and the recovery point. Restore a consistent backup on the same version and reconcile by key. Never rerun blindly, declare a partial run complete or rely on transaction rollback for DDL.

- **Server and privileges.** The same application and two entry files target official MySQL 5.7.35 and 8.0.16, the minimum for the 8.0 series. Live acceptance is pending separately on both exact versions. Check the Community or Enterprise product identity, actual server and client versions, and Connector/J 8.0.33. Verify InnoDB strict mode, dynamic row format, page size of at least 16 KiB, space for table rebuilds, an utf8mb4 connection and the required SQL modes. Use an approved account with full metadata visibility and privileges for routine creation, execution and removal, temporary tables, table creation and alteration, indexes, references and the required reads and writes. Suspend traffic and scheduling and rehearse recovery first.
- **Write checks.** MySQL 5.7.35 uses extra STORED generated columns that raise a JSON error for invalid combinations. MySQL 8.0.16 enforces CHECK constraints. Temporary tables must reject invalid inserts and updates before business writes. The initial password phase and revision must agree. External delivery is restricted to the selected destination. P requires a null ticket and I and D require 36 characters. Name columns explicitly and omit generated columns. Verify definitions and rejected direct writes after both installation and upgrade. Keep first-change access and external delivery on hold, never retry an unknown outcome and leave unconfigured tasks paused.
- **Container example.** Set `FASTBEE_MYSQL_VERSION` explicitly for the [Compose example](docker/data/docker-compose.yml). Use `5.7.35` and `8.0.16` for the two separate checks. Image tags alone cannot establish the running version or compatibility. Prepare an independent fresh volume and an empty initialization directory per version. Never attach an old volume to a different image or mix legacy dumps and new files. Verify the configuration, mounts and empty schema first. Supply the session variables and run the appropriate entry from a dedicated authorized connection.
- **Fresh installation** requires a dedicated new empty volume and an empty database. Use only `springboot/sql/3.0.0/fastbee_3.0.0.sql`. Check the mount from `/var/data/mysql/initdb` to `/docker-entrypoint-initdb.d`. Exclude the legacy dumps `docker/data/mysql/initdb/fastbee.sql` and `springboot/sql/fastbee.sql` and all other initialization files.
- **Existing 2.1 data** requires a separate review of the incremental script `springboot/sql/3.0.0/fastbee_2.1_update_3.0.0.sql`. First confirm the release tag or maintenance baseline, migration history, a restorable backup and exclusive access with writes suspended. Never run the fresh installation script. After an interruption, reconcile the actual state before any retry. Roll back matching applications and data together. Sign in again after the upgrade.
- **Before execution**, check all prerequisites in the script header. Use a client that supports `DELIMITER` and stops on error. Explicitly supply `@fb_schema`, `@fb_review` and `@fb_store` in the same exclusive session. External storage also requires `@fb_outbox`. For a fresh installation, specify `@fb_captcha` and `@fb_registration`. For upgrades, verify and supply `@fb_origin`, `@fb_stage` and `@fb_dependencies` and set `group_concat_max_len` to at least 16384. Mounting the script alone cannot supply these inputs.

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
- [Quick deployment](https://fastbee.cn/doc/install/docker.html): after installing docker and docker-compose, run `sudo wget -c https://hub.fastbee.cn/resource/install.sh && bash ./install.sh`, then select the open-source version and wait for deployment to finish.

| Air Detector | IoT Dev Board | Air724 Dev Board | Smart Switch | [More >>](https://fastbee.cn/doc/device/) |
|:------------:|:-------------:|:----------------:|:------------:|:------------------------------------------:|
| ![](https://oscimg.oschina.net/oscnet/up-ad98a81677e5e68d660866770e3266ca4cf.png) | ![](https://oscimg.oschina.net/oscnet/up-68caf860d0659444e73f42717a03d2fdf72.png) | ![](https://oscimg.oschina.net/oscnet/up-cf690f6058042dccb567ff382ea9432ebab.png) | ![](https://oscimg.oschina.net/oscnet/up-c4a7971510127324d6566dd6ea95d571483.jpg) | ![](https://oscimg.oschina.net/oscnet/up-4ce09be3599e3ff7ed91fe182572abd258b.jpg) |

---

### 5. More Information

1. **Commercial License**: The open-source edition is licensed under Apache-2.0. Commercial use is permitted.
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
