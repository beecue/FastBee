"""仅离线验证安装入口。Compose 只解析配置，所有容器读写都用测试替身。"""
import contextlib
import io
import json
import os
import re
import shutil
import sqlite3
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from zipfile import ZipFile

import prepare
from data import upgrade


class InstallationTest(unittest.TestCase):
    def setUp(self):
        self.sql = prepare.INSTALL.read_text(encoding="utf-8")
        self.up = prepare.UPGRADE.read_text(encoding="utf-8")

    def test_direct_files(self):
        for sql in (self.sql, self.up):
            with self.subTest(install=sql == self.sql):
                before, procedures, after = re.split(r"(?m)^DELIMITER (?:\$\$|;)$", sql)
                self.assertIn("SET NAMES utf8mb4;", before)
                self.assertIn("@fb300_database = DATABASE()", before)
                self.assertIn("COALESCE(@fb_store, 'mysql')", before)
                self.assertNotRegex(sql, r"@fb_(review|dependencies)|EXCLUSIVE_BACKUP_VERIFIED")
                self.assertNotRegex(sql, r"(?im)^\s*(?:USE |DROP TABLE |TRUNCATE |DELETE FROM |SET FOREIGN_KEY_CHECKS)")
                self.assertNotRegex(sql, r"(?im)^\s*(?:SOURCE |\\\.)")
                self.assertLess(before.index("GET_LOCK("), before.index("DROP PROCEDURE"))
                self.assertLess(before.index("INSERT INTO fb300_entry_guard"), before.index("DROP PROCEDURE"))
                self.assertIn("BINARY definer = BINARY CURRENT_USER()", before)
                self.assertIn("GREATEST(@fb300_old_length, 16384)", before)
                self.assertIn("SET SESSION sql_mode = @fb300_old_mode", after)
                self.assertIn("RELEASE_LOCK(@fb300_lock)", after)
                names = re.findall(r"(?m)^CREATE PROCEDURE (\w+)", procedures)
                self.assertEqual(len(names), 5)
                self.assertEqual(procedures.count("END$$"), 5)
                self.assertEqual(procedures.count("SQL SECURITY INVOKER"), 5)
                self.assertEqual(procedures.count("COMMENT 'FastBee 3.0.0 migration helper'"), 5)
                self.assertEqual(re.findall(r"DROP PROCEDURE IF EXISTS (\w+)", before), names[::-1])
                self.assertEqual(re.findall(r"DROP PROCEDURE (\w+)", after), names[::-1])
                self.assertEqual(re.findall(r"CALL (\w+)\(\);", after), names[-1:])
                self.assertIn("IS_USED_LOCK(@fb300_lock) <=> CONNECTION_ID()", procedures)
                self.assertIn("DECLARE CONTINUE HANDLER FOR 3141", procedures)
                self.assertIn("DECLARE CONTINUE HANDLER FOR 3819", procedures)

    def test_same_physical_checks(self):
        for name in ("fb300_server", "fb300_guards", "fb300_check_shape", "fb300_ai"):
            def body(sql):
                return sql.split("CREATE PROCEDURE " + name, 1)[1].split("END$$", 1)[0]
            self.assertEqual(body(self.sql), body(self.up))

    def test_ai_menu_assignment_guard(self):
        # 2.1 的历史空缺 ID 应保留，后续自增区间内的旧授权仍须在建表前拦截。
        ai = self.up.split("CREATE PROCEDURE fb300_ai(", 1)[1].split("END$$", 1)[0]
        guard = re.search(r"SELECT 1 FROM sys_role_menu r\s+WHERE .*?(?=\n    \)\) THEN)", ai, re.S)
        self.assertIsNotNone(guard)
        with contextlib.closing(sqlite3.connect(":memory:")) as db:
            db.executescript("CREATE TABLE sys_menu(menu_id INTEGER PRIMARY KEY);"
                             "CREATE TABLE sys_role_menu(menu_id INTEGER);")
            for current, assigned, blocked in ((None, 1, True), (3061, 2172, False),
                                               (3061, 3061, False), (3061, 3062, True),
                                               (3061, 3090, True)):
                with self.subTest(current=current, assigned=assigned):
                    db.execute("DELETE FROM sys_menu")
                    db.execute("DELETE FROM sys_role_menu")
                    if current is not None:
                        db.execute("INSERT INTO sys_menu VALUES (?)", (current,))
                    db.execute("INSERT INTO sys_role_menu VALUES (?)", (assigned,))
                    self.assertEqual(bool(db.execute(guard.group()).fetchone()), blocked)
        self.assertRegex(ai, r"SET v_id = LAST_INSERT_ID\(\);\s+"
                             r"IF EXISTS \(SELECT 1 FROM sys_role_menu WHERE menu_id = v_id\) THEN\s+"
                             r"SIGNAL SQLSTATE '45000'")

    def test_new_and_repeat(self):
        self.assertIn("COALESCE(@fb_captcha, 'true')", self.sql)
        self.assertIn("COALESCE(@fb_registration, 'true')", self.sql)
        self.assertIn("WHEN NOT @fb300_legacy AND EXISTS", self.sql)
        self.assertIn("SHA2(REPLACE(routine_definition", self.sql)
        repeat = self.sql.split("CREATE PROCEDURE fb300_install_empty()", 1)[1].split("LEAVE install_empty;")[0]
        self.assertIn("CALL fb300_check_shape(FALSE, TRUE, v_external)", repeat)
        self.assertIn("'ALREADY_INSTALLED'", repeat)
        self.assertNotRegex(repeat, r"(?im)^\s*(?:INSERT |UPDATE |DELETE |ALTER |CREATE TABLE )")
        self.assertTrue("INSERT INTO `sys_user`" in self.sql)

    def test_full_installation_data(self):
        # 逐行统计显式列名的种子语句。不要在测试失败时回显示例账号、绑定和令牌。
        seed = self.sql.split("    -- 2.1 正式标签", 1)[1].split("    -- 3.0.0 补齐", 1)[0]
        rows = {}
        for table, values in re.findall(r"(?ms)^    INSERT INTO \x60(\w+)\x60 \([^\n]+\) VALUES\n(.*?);$", seed):
            self.assertNotIn(table, rows)
            rows[table] = len(re.findall(r"(?m)^        \(", values))
        self.assertEqual((42, 1270), (len(rows), sum(rows.values())))
        for table, count in {"sys_dept": 10, "sys_user": 12, "sys_role": 5, "sys_user_role": 6,
                             "sys_role_menu": 305, "sys_menu": 166, "sys_config": 5,
                             "sys_dict_type": 48, "sys_dict_data": 309, "iot_protocol": 5,
                             "iot_product": 5, "iot_device": 7, "iot_things_model_template": 46,
                             "sip_device": 6, "sip_device_channel": 2, "iot_social_user": 210,
                             "sys_job": 3, "qrtz_job_details": 5, "qrtz_triggers": 5}.items():
            self.assertEqual(count, rows.get(table), table)
        self.assertEqual(1, seed.count("(1, 103, 'admin',"))
        self.assertFalse("iot_admin" in seed)
        self.assertTrue("u.bootstrap_phase = 'N' AND u.bootstrap_revision IS NULL" in self.sql)
        self.assertTrue("r.role_id = 1 AND r.role_key = 'admin'" in self.sql)
        self.assertTrue("'ADMIN_READY' AS bootstrap_gate" in self.sql)
        self.assertEqual(prepare.INSTALL.read_bytes(), (prepare.DATA / "mysql/initdb/fastbee.sql").read_bytes())

    def test_legacy_sip_scope(self):
        checks = self.up.split("SET v_sample_devices =", 1)[1].split("-- 标签才生成", 1)[0]
        # 更名前后的样例必须使用同一对完整摘要，例外仍受原始设备与产品归属约束。
        digests = re.findall(r"<=> '([0-9a-f]{64})'", checks)
        self.assertEqual(4, len(digests))
        self.assertEqual(digests[:2], digests[2:])
        self.assertIn("v_sample_devices AND v_sample_channels", checks)
        self.assertIn("s.device_id = 19 AND d.device_id = 140 AND d.product_id = 88", checks)
        self.assertIn("NOT (v_tag_samples AND s.device_id IN (9,12,13,16,18))", checks)
        self.assertEqual(3, checks.count("NOT (v_tag_samples AND c.id IN (84,102))"))
        self.assertIn("D12/D13/T01: ambiguous", checks)
        self.assertNotRegex(self.up, r"(?im)^\s*(?:UPDATE|DELETE FROM|INSERT INTO) \x60?sip_device(?:_channel)?\b")

    def test_catalog_increment_and_result(self):
        fragments = []
        for sql in (self.sql, self.up):
            block = sql.split("    -- 3.0 数据中心", 1)[1].split("    CALL fb300_ai('seed');", 1)[0]
            fragments.append(block.split("    IF NOT v_has_ai THEN")[0].strip())
            self.assertEqual(3, block.count("IF v_delta = 0 THEN"))
            self.assertEqual(3, block.count("FROM sys_role_menu WHERE menu_id = v_item"))
            self.assertEqual(3, block.count("NOT EXISTS (SELECT 1 FROM sys_menu_translate"))
            for perm in ("dataCenter:analysis:list", "dataCenter:history:list"):
                self.assertTrue(perm in block)
        self.assertEqual(*fragments)
        # Docker 升级器按最后一列判断演练结果。
        self.assertTrue("'CHECK_ONLY', 'RECONCILE_WITH_BACKUP') AS verification;\nEND$$" in self.up)
        self.assertNotRegex(self.up, r"(?im)^\s*(?:INSERT INTO|UPDATE|DELETE FROM|REPLACE INTO) \x60?sys_(?:user_role|user_post)\b")

    def test_top_level_directories(self):
        blocks = []
        for sql in (self.sql, self.up):
            self.assertIn("'人工智能', 'Artificial Intelligence', 'chat'", sql)
            block = sql.split("    -- 顶栏按一级目录分组", 1)[1]
            block = block.split("    COMMIT;", 1)[0].split("    IF (SELECT COUNT(*) FROM ", 1)[0]
            blocks.append(block.rstrip())
            self.assertIn("IF v_iot = 0 THEN", block)
            self.assertIn("VALUES ('物联网', 0, 0, 'iot-platform', NULL, 'M', '', 'iot')", block)
            self.assertIn("FROM sys_role_menu WHERE menu_id = v_iot", block)
            self.assertIn("SELECT v_iot, '物联网', 'Internet of Things'", block)
            self.assertEqual(["INSERT INTO"] * (2 if sql == self.sql else 1), re.findall(
                r"(?im)^\s*(INSERT INTO|UPDATE|DELETE FROM|REPLACE INTO) \x60?sys_role_menu\b", sql))
            # 演算实际角色补父及移动语句。只授予空权限目录，不恢复空缺角色，不扩大子树。
            statements = block[block.index("INSERT INTO sys_role_menu"):block.index("SET v_catalog_changed")]
            with sqlite3.connect(":memory:") as db:
                db.executescript("""
                    CREATE TABLE sys_role(role_id INT PRIMARY KEY);
                    CREATE TABLE sys_role_menu(role_id INT, menu_id INT, PRIMARY KEY(role_id,menu_id));
                    CREATE TABLE sys_menu(menu_id INT PRIMARY KEY, parent_id INT, menu_type TEXT, path TEXT);
                    INSERT INTO sys_role VALUES (1),(2),(3),(4);
                    INSERT INTO sys_menu VALUES (1,0,'M','iot'), (2,0,'M','system'), (3,1,'C','device'),
                        (4,0,'M','video'), (5,0,'M','ai'), (6,0,'M','screen'), (7,0,'C','custom'),
                        (8,0,'F','#'), (9,0,'M','iot-platform');
                    INSERT INTO sys_role_menu VALUES (1,1),(1,2),(2,4),(2,5),(2,6),(3,7),(4,8),(5,1);
                """)
                db.executescript(statements.replace("v_iot", "9"))
                self.assertEqual([(1,), (3,)], db.execute(
                    "SELECT role_id FROM sys_role_menu WHERE menu_id=9 ORDER BY role_id").fetchall())
                self.assertEqual([(1,), (2,), (7,)], db.execute(
                    "SELECT menu_id FROM sys_menu WHERE parent_id=9 ORDER BY menu_id").fetchall())
                self.assertEqual(1, db.execute("SELECT parent_id FROM sys_menu WHERE menu_id=3").fetchone()[0])
        self.assertEqual(*blocks)
        self.assertIn("CALL fb300_ai('legacy')", self.up)
        self.assertIn("AND BINARY t.zh_cn = '智能助手' AND BINARY t.en_us = 'AI'", self.up)
        self.assertIn("UPDATE fb_ref_3 SET parent_id = v_iot", self.up)

    def test_upgrade_routing(self):
        entry = self.up.split("CREATE PROCEDURE fb300_upgrade()", 1)[1]
        self.assertIn("column_name = 'tenant_id'", entry)
        self.assertIn("v_protection_columns NOT IN (0,3)", entry)
        self.assertIn("SET v_done = (v_protection_columns = 3)", entry)
        self.assertIn("IF (@fb_origin IS NOT NULL", entry)
        self.assertIn("@fb_stage IS NOT NULL", entry)
        self.assertIn("IF(v_done AND v_has_ai AND NOT v_catalog_changed, 'CHECK_ONLY', 'RECONCILE_WITH_BACKUP')", entry)
        self.assertLess(entry.index("CALL fb300_check_shape(v_tag, v_done"), entry.index("ALTER TABLE"))
        self.assertIn("CALL fb300_check_shape(v_tag, TRUE", entry)
        self.assertNotRegex(entry, r"(?im)^\s*(?:INSERT INTO|UPDATE|REPLACE INTO) \x60?sys_(?:user|config|role)\b")

    def test_ai_permission_tokens(self):
        # 只按两个入口的实际表达式构造离线样本，不连接 MySQL。
        for sql in (self.sql, self.up):
            body = sql.split("CREATE PROCEDURE fb300_ai", 1)[1].split("END$$", 1)[0]
            preflight, completed = body.split("WHILE v_seq <= 15 DO")
            self.assertIn("p_mode IN ('preflight','seed')", preflight)
            self.assertIn("s.seq IS NULL", completed)
            self.assertRegex(preflight, r"FROM sys_role_menu r\s+WHERE r\.menu_id > \(SELECT COALESCE\(MAX\(menu_id\), 0\) FROM sys_menu\)")
            self.assertIn("FROM sys_role_menu WHERE menu_id = v_id", completed)
            self.assertNotRegex(body, r"(?i)(?:UPDATE|INSERT INTO|DELETE FROM) sys_role_menu")
            self.assertNotRegex(body, r"(?i)(?:UPDATE|DELETE FROM) sys_menu\b")
            for phase in (preflight, completed):
                for value in ("ai:chat:add", "ai:chat:add,x", "x,ai:chat:add,y", "x,ai:chat:add",
                              "x, \tai:chat:add", "x,AI:chat:add", "x,,ai:chatRecord:list"):
                    self.assertTrue(self.ai_matches(phase, value), value)
                for value in ("", "iot:ai:chat:add", "x,custom:ai:chat:add", "x,aid:chat:add", "x,aiX:chat:add"):
                    self.assertFalse(self.ai_matches(phase, value), value)

    @staticmethod
    def ai_matches(text, value):
        pattern, = re.findall(r"LOWER\(m\.perms\) REGEXP '([^']+)'", text)
        return re.search(pattern.replace("[:space:][:cntrl:]", r"\s\x00-\x1f\x7f"), value.lower()) is not None

    def test_existing_role_and_ai_completion(self):
        # 旧角色仍指向原菜单。只演算权限表达式，并核对 SQL 在冲突分支先拒绝、无授权 DML。
        role_menu = {(8, 701), (9, 702)}
        custom = {701: "iot:product:list,custom:ai:chat:add", 702: "iot:device:list"}
        for sql in (self.sql, self.up):
            body = sql.split("CREATE PROCEDURE fb300_ai", 1)[1].split("END$$", 1)[0]
            before, after = body.split("WHILE v_seq <= 15 DO")
            permissions = set(re.findall(r"'(ai:\w+:\w+)'", before))
            self.assertEqual(14, len(permissions))
            self.assertIn("SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: conflicting AI menu", before)
            self.assertIn("SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: unexpected AI menu", after)
            self.assertNotIn("INSERT INTO sys_menu ", before)
            self.assertNotRegex(body, r"(?i)(?:UPDATE|INSERT INTO|REPLACE INTO|DELETE FROM) sys_role(?:_menu)?\b")
            self.assertTrue(all(menu in custom for _, menu in role_menu))
            for phase in (before, after):
                self.assertFalse(any(self.ai_matches(phase, text) for text in custom.values()))
                for permission in permissions:
                    for perms in (permission, permission + ",x", "x," + permission + ",y", "x," + permission):
                        existing = {**custom, 701: perms}
                        # 按平台对角色菜单的实际拆分方式，旧关联已经包含新增操作。
                        grants = {token for role, menu in role_menu if role == 8
                                  for token in existing[menu].strip().split(",")}
                        self.assertIn(permission, grants)
                        self.assertTrue(self.ai_matches(phase, existing[701]))
        # 升级入口保留四表形状比对、旧完整库补建、完成态只核验。部分表不能当成无 AI 的历史库。
        entry = self.up.split("CREATE PROCEDURE fb300_upgrade()", 1)[1]
        self.assertLess(entry.index("CALL fb300_check_shape(v_tag, v_done"), entry.index("SET v_has_ai ="))
        self.assertIn("CALL fb300_ai(IF(v_has_ai, 'verify', 'preflight'))", entry)
        for mode in ("create", "seed"):
            self.assertIn(f"IF NOT v_has_ai THEN\n        CALL fb300_ai('{mode}')", entry)
        self.assertIn("table_name IN ('ai_provider','ai_model','ai_chat_session','ai_chat_message')", self.up)
        self.assertIn("unexpected table set for 2.1 source or partial migration", self.up)
        self.assertIn("CALL fb300_ai('verify')", self.sql)

    def test_ai_exact_readiness(self):
        config = (prepare.DATA / "docker-compose.yml").read_text(encoding="utf-8")
        check = config.split("healthcheck:", 1)[1].split("interval:", 1)[0]
        self.assertIn("SELECT 'ready' FROM DUAL WHERE", check)
        self.assertIn("COUNT(*)=14 AND COUNT(DISTINCT CASE WHEN t.id IS NOT NULL AND BINARY m.perms IN", check)
        self.assertIn("THEN BINARY m.perms END)=14", check)
        self.assertIn("LEFT JOIN sys_menu_translate", check)
        required = set(re.findall(r"'(ai:\w+:\w+)'", check))
        self.assertEqual(len(required), 14)
        self.assertEqual(required, set(re.findall(r"'(ai:\w+:\w+)'", self.sql)))
        root = prepare.SOURCE.parents[1] / "fastbee-ai/src/main/java/com/fastbee/ai"
        operations = [p for f in root.rglob("*Controller.java")
                      for p in re.findall(r'@SaCheckPermission\("([^"]+)"\)', f.read_text(encoding="utf-8"))]
        self.assertCountEqual(operations, required)

        def ready(rows):
            ai = [(perm, translated) for perm, translated in rows if self.ai_matches(check, perm)]
            return len(ai) == 14 and {p for p, ok in ai if ok and p in required} == required

        normal = [(p, True) for p in sorted(required)]
        self.assertTrue(ready(normal + [("iot:ai:chat:add,custom:edit", True)]))
        self.assertFalse(ready(normal + [normal[0]]))
        for substitute in ("ai:other:list", normal[1][0], "x," + normal[0][0], normal[0][0].upper()):
            self.assertFalse(ready([(substitute, True)] + normal[1:]))
        self.assertFalse(ready([(normal[0][0], False)] + normal[1:]))
        self.assertFalse(ready(normal + [("x,ai:chat:add", False)]))

    def test_compose(self):
        self.assertEqual(prepare.INSTALL.read_bytes(), (prepare.DATA / prepare.COPY).read_bytes())
        for patch_version in ("", "5.7.35"):
            self.check_compose(prepare.DATA / "docker-compose.yml", patch_version)

    def check_compose(self, path, version="", mirror=False):
        env = {k: v for k, v in os.environ.items() if not k.startswith(("FASTBEE_", "COMPOSE_"))}
        env["FASTBEE_MYSQL_VERSION"] = version
        proc = subprocess.run(["docker", "compose", "-f", str(path), "config", "--format", "json"],
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=env, check=True)
        services = json.loads(proc.stdout)["services"]
        db, java = services["mysql"], services["java"]
        prefix = "hub.fastbee.cn/" if mirror else ""
        self.assertEqual(db["image"], prefix + "mysql:" + (version or "8.0.16"))
        self.assertTrue(java["image"].startswith(prefix + "eclipse-temurin:21-jre-jammy@sha256:"))
        files = [v for v in db["volumes"] if v["target"].startswith("/docker-entrypoint-initdb.d")]
        self.assertEqual(len(files), 1)
        self.assertTrue(files[0]["read_only"])
        self.assertEqual(Path(files[0]["source"]).read_bytes(), prepare.INSTALL.read_bytes())
        self.assertIn("docker-entrypoint.sh", db["entrypoint"][2])
        self.assertIn("mysql/user.frm", db["entrypoint"][2])
        self.assertIn("mysql.ibd", db["entrypoint"][2])
        self.assertEqual(java["depends_on"]["mysql"]["condition"], "service_healthy")
        check = db["healthcheck"]["test"][1]
        for expected in ("--protocol=TCP", "fb_bootstrap_valid", "fb300_upgrade", "sys_menu_translate", "grep -qx ready"):
            self.assertIn(expected, check)
        self.assertTrue(java["environment"]["SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_PASSWORD"]
                        == db["environment"]["MYSQL_ROOT_PASSWORD"])
        self.assertTrue(java["environment"]["SPRING_DATA_REDIS_PASSWORD"] == services["redis"]["command"][2])

    def test_volume_version_and_readiness(self):
        shell = shutil.which("sh")
        if os.name == "nt":
            git = Path(shutil.which("git")).resolve().parents[1] / "bin/sh.exe"
            shell = str(git) if git.is_file() else None
        if not shell:
            self.skipTest("需要本地 POSIX shell")
        config = json.loads(subprocess.check_output(
            ["docker", "compose", "-f", str(prepare.DATA / "docker-compose.yml"), "config", "--format", "json"],
            stderr=subprocess.PIPE))["services"]["mysql"]
        # 仅在合成目录运行版本判断。用固定输出替换两个镜像命令，不调用任何服务或客户端。
        script = config["entrypoint"][2].replace("$$", "$").replace("datadir=/var/lib/mysql", "datadir=volume")
        script = script.replace("mysqld --version", 'printf "%s" "$MOCK_VERSION"')
        script = script.replace('exec docker-entrypoint.sh "$@"', 'printf "%s" "$*"')
        self.assertNotIn("mysqld", script)
        self.assertNotIn("exec ", script)
        check = config["healthcheck"]["test"][1].replace("$$", "$")
        subprocess.run([shell, "-n", "-c", check], check=True)
        with tempfile.TemporaryDirectory() as tmp:
            for name, files in (("fresh", ()), ("old", ("mysql/user.frm",)), ("new", ("mysql.ibd",)),
                                ("partial", ("mysql/other",)), ("mixed", ("mysql/user.frm", "mysql.ibd"))):
                cwd = Path(tmp) / name
                cwd.mkdir()
                if files:
                    (cwd / "volume/mysql").mkdir(parents=True)
                for item in files:
                    (cwd / "volume" / item).touch()
                for version, supported in (("5.7.35", "old"), ("8.0.16", "new")):
                    env = {**os.environ, "MOCK_VERSION": "mock Ver " + version}
                    run = subprocess.run([shell, "-ec", script, "test", "argument", "option"], cwd=cwd,
                                         capture_output=True, env=env)
                    self.assertEqual(run.returncode == 0, name in ("fresh", supported))
                    self.assertEqual(run.stdout, b"argument option" if not run.returncode else b"")

    def test_package_requires_new_app(self):
        with tempfile.TemporaryDirectory() as tmp:
            data = Path(tmp) / "data"
            (data / "java").mkdir(parents=True)
            (data / "nginx/vue/assets").mkdir(parents=True)
            (data / "nginx/vue/index.html").write_text('<script type="module" src="/assets/test.js"></script>', encoding="utf-8")
            (data / "nginx/vue/assets/test.js").write_bytes(b"// mock")
            (data / "nginx/nginx.conf").write_bytes((prepare.DATA / "nginx/nginx.conf").read_bytes())
            for major in (52, 65):
                with ZipFile(data / "java/fastbee-admin.jar", "w") as jar:
                    jar.writestr("BOOT-INF/lib/fastbee-ai-3.0.0.jar", b"mock")
                    jar.writestr("META-INF/MANIFEST.MF", "Start-Class: com.fastbee.FastBeeApplication\nSpring-Boot-Version: 3.5.11\n")
                    jar.writestr("BOOT-INF/classes/application.yml", "fastbee:\n  version: 3.0.0\n")
                    jar.writestr("BOOT-INF/classes/com/fastbee/FastBeeApplication.class", bytes.fromhex("cafebabe000000") + bytes([major]))
                if major == 52:
                    with self.assertRaises(ValueError):
                        prepare.prepare(data)
            with contextlib.redirect_stdout(io.StringIO()):
                prepare.prepare(data)
            self.check_compose(data / "docker-compose.yml")
            self.check_compose(data / "docker-compose-fastbee.yml", mirror=True)
            self.assertEqual((data / "mysql/upgrade" / upgrade.NAME).read_bytes(), prepare.UPGRADE.read_bytes())
            with self.assertRaises(ValueError):
                prepare.prepare(data)


class UpgradeTest(unittest.TestCase):
    def simulate(self, apply=False, fault="", version="8.0.16"):
        target, replica, image = "1" * 64, "2" * 64, "sha256:" + "3" * 64
        actions = []
        result = "maint70\tFIRST_CHANGE_HOLD\tSCHEDULE_REVIEW_REQUIRED\tMYSQL\tNO_TENANT_DEFAULT\t"
        result += "CHECK_ONLY" if fault == "done" else "RECONCILE_WITH_BACKUP"

        def fake(*args, source=None, output=None, env=None):
            if args[0] == "inspect":
                return f"{target} {image} true mysql"
            if args[0] == "run":
                self.assertIn("--network=none", args)
                self.assertIn("--rm", args)
                self.assertIn(image, args)
                self.assertNotIn(env["MYSQL_ROOT_PASSWORD"], args)
                actions.append("start")
                return replica
            if args[0] == "stop":
                self.assertEqual(args[-1], replica)
                actions.append("stop")
                return ""
            self.assertEqual(args[0], "exec")
            copy = replica in args
            self.assertTrue(copy or target in args)
            if "mysqldump" in args:
                self.assertEqual("--skip-column-statistics" in args, version.startswith("8"))
                mismatch = (copy and fault == "restore") or (not copy and fault == "drift" and "stop" in actions)
                output.write(b"changed" if mismatch else b"dump")
                actions.append("dump")
                return ""
            if "SELECT 1" in args:
                return "1"
            if upgrade.IDENTITY in args:
                uuid = ("b" if copy and fault != "identity" else "a") * 36
                return f"{uuid}\t{version}\t1\tutf8mb4\tutf8mb4_general_ci\t70\t0"
            data = source.read()
            if data == b"dump":
                self.assertTrue(copy)
                actions.append("restore")
                return ""
            self.assertEqual(data, prepare.UPGRADE.read_bytes())
            if copy:
                actions.append("rehearse")
                if fault == "error":
                    raise RuntimeError("演练停止")
                if fault == "tamper":
                    Path(source.name).write_bytes(b"unexpected")
            else:
                actions.append("apply")
            return result

        with tempfile.TemporaryDirectory() as tmp, patch.object(upgrade, "docker", fake), \
                patch.object(subprocess, "run", side_effect=AssertionError("unexpected command")), \
                contextlib.redirect_stdout(io.StringIO()):
            if fault and fault != "done":
                with self.assertRaises(RuntimeError):
                    upgrade.upgrade("mysql", Path(tmp), apply)
            else:
                upgrade.upgrade("mysql", Path(tmp), apply)
            self.assertEqual(next(Path(tmp).glob("*/fastbee.sql")).read_bytes(), b"dump")
        self.assertIn("stop", actions)
        return actions

    def test_dry_run(self):
        self.assertEqual(self.simulate(), ["dump", "start", "restore", "dump", "rehearse", "stop"])

    def test_apply_after_verified_restore(self):
        for version in ("5.7.35", "8.0.16"):
            self.assertEqual(self.simulate(True, version=version),
                             ["dump", "start", "restore", "dump", "rehearse", "stop", "dump", "apply"])

    def test_refuse_unsafe_or_duplicate_apply(self):
        for fault in ("identity", "restore", "drift", "error", "tamper", "done"):
            with self.subTest(fault=fault):
                self.assertNotIn("apply", self.simulate(True, fault))


if __name__ == "__main__":
    unittest.main()
