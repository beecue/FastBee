-- FastBee 2.1 → 3.0.0 增量及无 AI 的完整 3.0.0 补齐。停写并验证同版备份可恢复后，在原业务库直接执行整个文件。
-- 自动区分正式标签 63 表与维护版 70 表，逐项比对实际结构。补齐缺少的目录与译文，不重置用户、密码、授权或已有配置。
-- 核对跨库依赖、历史归属及业务写入方。D10、D12、D13、T01 的未决归属不可从当前设备或默认值推断。
-- SQL 无法证明库外备份及业务归属。Docker 升级工具先对备份做隔离恢复和逐表比较。
-- 仅用全新独占连接，客户端须支持 DELIMITER 且遇错即停。禁用“出错后继续”和 --force。
-- 目标为官方 MySQL 5.7.35、8.0.16 及支持相同特性的 8.0 后续补丁。使用完整元数据可见性和 DDL 权限。
-- 外置存储需显式选择 @fb_store = 'taos'、'iotdb' 或 'influx' 及 @fb_outbox = 'SCHEMA_ONLY'。
-- DDL 隐式提交。中断后先核实首错与已提交对象，部分完成须按一致恢复点恢复，禁止跳过检查续跑。

SET NAMES utf8mb4;
SET @fb300_database = DATABASE(), @fb300_old_length = @@SESSION.group_concat_max_len;
SET @fb_store = COALESCE(@fb_store, 'mysql');
-- 两个入口共用同一库锁，避免并发替换辅助过程。前置检查先于任何持久 DDL。
SET @fb300_lock = CONCAT('fastbee.300.', SHA1(LOWER(@fb300_database)));
SET @fb300_acquired = GET_LOCK(@fb300_lock, 0);
SET @fb300_stop = CASE
    WHEN @fb300_database IS NULL OR LOWER(@fb300_database) IN ('mysql','sys','information_schema','performance_schema')
        THEN 'STOP: select a FastBee database'
    WHEN @fb_schema IS NOT NULL AND BINARY @fb_schema <> BINARY @fb300_database
        THEN 'STOP: database does not match explicit target'
    WHEN NOT (@fb300_acquired <=> 1) THEN 'STOP: concurrent FastBee installation or upgrade'
    WHEN NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE())
        THEN 'STOP: empty database, use fastbee_3.0.0.sql'
    WHEN @@autocommit <> 1 OR @@foreign_key_checks <> 1 OR @@unique_checks <> 1
        THEN 'STOP: enable autocommit, foreign_key_checks and unique_checks'
    WHEN FIND_IN_SET('NO_BACKSLASH_ESCAPES', @@sql_mode) OR FIND_IN_SET('PAD_CHAR_TO_FULL_LENGTH', @@sql_mode)
        THEN 'STOP: unsupported session SQL mode'
    WHEN EXISTS (
        SELECT 1 FROM information_schema.routines WHERE routine_schema = DATABASE()
          AND NOT (routine_type = 'PROCEDURE' AND BINARY routine_name IN ('fb300_server','fb300_guards','fb300_ai','fb300_check_shape','fb300_upgrade')
                   AND security_type = 'INVOKER' AND BINARY definer = BINARY CURRENT_USER()
                   AND (BINARY routine_comment <=> 'FastBee 3.0.0 migration helper'))
    ) THEN 'STOP: unknown routine or interrupted migration, check ownership'
END;
-- 两版均不支持在过程外写 IF ... SIGNAL。仅拒绝时让临时表报告带原因的重复键。
SET @fb300_released = IF(@fb300_stop IS NOT NULL AND @fb300_acquired = 1, RELEASE_LOCK(@fb300_lock), 0);
CREATE TEMPORARY TABLE fb300_entry_guard (reason VARCHAR(96) CHARACTER SET ascii PRIMARY KEY);
INSERT INTO fb300_entry_guard (reason)
    SELECT @fb300_stop FROM (SELECT 1 UNION ALL SELECT 2) AS blocked WHERE @fb300_stop IS NOT NULL;
DROP TEMPORARY TABLE fb300_entry_guard;

DROP PROCEDURE IF EXISTS fb300_upgrade;
DROP PROCEDURE IF EXISTS fb300_ai;
DROP PROCEDURE IF EXISTS fb300_check_shape;
DROP PROCEDURE IF EXISTS fb300_guards;
DROP PROCEDURE IF EXISTS fb300_server;
SET SESSION group_concat_max_len = CAST(GREATEST(@fb300_old_length, 16384) AS UNSIGNED);
-- 过程按创建时的 SQL 模式运行。只在缺少严格模式时补足，不放宽现有校验。
SET @fb300_old_mode = @@SESSION.sql_mode;
SET SESSION sql_mode = IF(FIND_IN_SET('STRICT_ALL_TABLES', @fb300_old_mode)
                       OR FIND_IN_SET('STRICT_TRANS_TABLES', @fb300_old_mode),
                       @fb300_old_mode, CONCAT_WS(',', NULLIF(@fb300_old_mode, ''), 'STRICT_ALL_TABLES'));
DELIMITER $$

-- 只接受已识别的官方产品和补丁。先核对元数据能力，再解析对应版本的动态语句。
CREATE PROCEDURE fb300_server()
COMMENT 'FastBee 3.0.0 migration helper'
SQL SECURITY INVOKER
BEGIN
    DECLARE v_visible INT;
    DECLARE v_enforced INT;
    DECLARE v_clause INT;
    IF BINARY @@version_comment NOT IN ('MySQL Community Server (GPL)', 'MySQL Enterprise Server - Commercial')
       AND NOT (BINARY @@version_comment = 'MySQL Community Server - GPL'
                AND BINARY LEFT(VERSION(), 4) = '8.0.') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unverified MySQL product';
    END IF;
    IF VERSION() NOT REGEXP '^(5[.]7[.]35|8[.]0[.](1[6-9]|[2-9][0-9]|[1-9][0-9]{2,}))(-commercial)?(-log)?$'
       OR LOWER(CONCAT(VERSION(), ' ', @@version_comment)) REGEXP 'mariadb|percona|tidb|aurora'
       OR @@innodb_strict_mode <> 1 OR @@innodb_page_size < 16384
       OR @@innodb_default_row_format <> 'dynamic'
       OR FIND_IN_SET('PAD_CHAR_TO_FULL_LENGTH', @@sql_mode) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unsupported server, SQL mode or InnoDB settings';
    END IF;
    SELECT COUNT(*) INTO v_visible FROM information_schema.columns
     WHERE table_schema = 'information_schema' AND table_name = 'STATISTICS' AND column_name = 'IS_VISIBLE';
    SELECT COUNT(*) INTO v_enforced FROM information_schema.columns
     WHERE table_schema = 'information_schema' AND table_name = 'TABLE_CONSTRAINTS' AND column_name = 'ENFORCED';
    SELECT COUNT(*) INTO v_clause FROM information_schema.columns
     WHERE table_schema = 'information_schema' AND table_name = 'CHECK_CONSTRAINTS' AND column_name = 'CHECK_CLAUSE';
    IF v_visible <> (VERSION() LIKE '8.0.%') OR v_enforced <> v_visible OR v_clause <> v_visible
       OR (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = 'information_schema'
              AND table_name = 'COLUMNS' AND column_name = 'GENERATION_EXPRESSION') <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unexpected constraint metadata';
    END IF;
END$$

-- 仅拼装下列固定片段，不拼接会话传入的数据库名、目标名或 SQL。
-- 模式 probe 只操作临时表。install 在独占写入期间添加保护。verify 只核对完整定义。
CREATE PROCEDURE fb300_guards(IN p_mode VARCHAR(8), IN p_done BOOLEAN, IN p_ext BOOLEAN)
COMMENT 'FastBee 3.0.0 migration helper'
SQL SECURITY INVOKER
BEGIN
    DECLARE v57 BOOLEAN DEFAULT FALSE;
    DECLARE v_i INT DEFAULT 1;
    DECLARE v_table VARCHAR(40);
    DECLARE v_name VARCHAR(40);
    DECLARE v_check VARCHAR(40);
    DECLARE v_test VARCHAR(512);
    DECLARE v_expr VARCHAR(640);
    DECLARE v_part VARCHAR(800);
    DECLARE v_bad INT DEFAULT 0;
    DECLARE v_match INT;
    SET v57 = VERSION() LIKE '5.7.%';
    IF p_mode NOT IN ('probe','install','verify') OR p_mode IS NULL OR p_done IS NULL OR p_ext IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: invalid guard mode';
    END IF;

    IF p_mode = 'probe' THEN
        CREATE TEMPORARY TABLE fb300_probe (
            bootstrap_phase CHAR(1) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            bootstrap_revision TINYINT UNSIGNED NULL,
            destination VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            phase CHAR(1) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            ticket VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL
        ) ENGINE = InnoDB;
    ELSEIF p_mode = 'verify' THEN
        IF (SELECT COUNT(*) FROM information_schema.columns
             WHERE table_schema = DATABASE() AND generation_expression <> '') <>
             IF(p_done, 1 + 2 * p_ext, 0)
           OR (SELECT COUNT(*) FROM information_schema.table_constraints
             WHERE constraint_schema = DATABASE() AND constraint_type = 'CHECK') <>
             IF(NOT v57 AND p_done, 1 + 2 * p_ext, 0)
           OR EXISTS (SELECT 1 FROM information_schema.triggers WHERE trigger_schema = DATABASE()) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: missing or unexpected guards';
        END IF;
    END IF;

    WHILE p_done AND v_i <= 1 + 2 * p_ext DO
        -- FIELD 对空值返回 0。修订号范围 0..255，票据最长 36，256 和 37 专指 NULL。
        -- N/P 为空，R 为 1 或 2，C 为 1。使用 ASCII 码避免大小写或排序规则折叠。
        IF v_i = 1 THEN
            SET v_table = 'sys_user';
            SET v_name = 'fb_bootstrap_valid';
            SET v_check = 'ck_sys_user_bootstrap';
            SET v_test = 'if(field(ascii(bootstrap_phase),78,80),field(ifnull(bootstrap_revision,256),256),if(field(ascii(bootstrap_phase),82),field(bootstrap_revision,1,2),if(field(ascii(bootstrap_phase),67),field(bootstrap_revision,1),0)))';
        ELSEIF v_i = 2 THEN
            SET v_table = 'iot_sip_online_outbox';
            SET v_name = 'fb_destination_valid';
            SET v_check = 'ck_sip_destination';
            -- ascii_bin 比较会忽略尾部空格。先核实 VARCHAR 的字节数，再按大小写敏感的列规则比较内容。
            SET v_test = CASE BINARY @fb_store
                WHEN 'taos' THEN 'if(field(length(destination),4),field(destination,char(116,97,111,115)),0)'
                WHEN 'iotdb' THEN 'if(field(length(destination),5),field(destination,char(105,111,116,100,98)),0)'
                WHEN 'influx' THEN 'if(field(length(destination),6),field(destination,char(105,110,102,108,117,120)),0)'
                ELSE NULL END;
            IF v_test IS NULL THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'X01: invalid destination';
            END IF;
        ELSE
            SET v_name = 'fb_delivery_valid';
            SET v_check = 'ck_sip_delivery';
            -- P 无票据，I 和 D 的票据必须为 36 个字符。
            SET v_test = 'if(field(ascii(phase),80),field(ifnull(char_length(ticket),37),37),if(field(ascii(phase),73,68),field(char_length(ticket),36),0))';
        END IF;

        IF v57 THEN
            -- 5.7 不依赖被忽略的 CHECK。合法行计算空数组长度，非法行触发 JSON 文档错误。
            SET v_expr = CONCAT('json_length(if(', v_test, ',_ascii''[]'',_ascii''!''))');
        ELSE
            -- MySQL 8.0.16 的多列 CHECK 可能漏检单列 UPDATE（Bug #95189）。
            -- 任一依赖变化都会重算保护列，CHECK 只引用此列。NULL 也归入非法分支。
            SET v_expr = CONCAT('if(', v_test, ',1,0)');
        END IF;
        SET v_part = CONCAT(' ADD COLUMN ', v_name, ' TINYINT GENERATED ALWAYS AS (', v_expr, ') STORED');
        IF NOT v57 THEN
            SET v_part = CONCAT(v_part, ', ADD CONSTRAINT ',
                IF(p_mode = 'probe', CONCAT('fb300_test_',v_i),v_check), ' CHECK (', v_name, '=1) ENFORCED');
        END IF;

        IF p_mode IN ('probe','install') THEN
            SET @fb_guard_sql = CONCAT('ALTER TABLE ', IF(p_mode = 'probe','fb300_probe',v_table), v_part);
            PREPARE fb300_guard_stmt FROM @fb_guard_sql;
            EXECUTE fb300_guard_stmt;
            DEALLOCATE PREPARE fb300_guard_stmt;
            SET @fb_guard_sql = NULL;
        ELSEIF p_mode = 'verify' THEN
            SELECT COUNT(*) INTO v_match FROM information_schema.columns
             WHERE table_schema = DATABASE() AND BINARY table_name = BINARY v_table
               AND BINARY column_name = BINARY v_name AND data_type = 'tinyint'
               AND extra = 'STORED GENERATED' AND is_nullable = 'YES' AND column_default IS NULL
               AND ordinal_position = ELT(v_i,22,13,14)
               AND BINARY LOWER(REPLACE(REPLACE(generation_expression,'`',''),' ','')) = BINARY v_expr;
            IF NOT (v_match <=> 1) THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: generated guard definition or position mismatch';
            END IF;
            IF NOT v57 THEN
                -- 5.7 无 ENFORCED 或 CHECK_CONSTRAINTS。仅 8.0 在运行时解析这段元数据查询。
                SET @fb_guard_table = v_table, @fb_guard_name = v_check, @fb_guard_expr = CONCAT(v_name,'=1'), @fb_matches = NULL;
                SET @fb_guard_sql = CONCAT(
                    'SELECT COUNT(*) INTO @fb_matches ',
                    'FROM information_schema.table_constraints t ',
                    'JOIN information_schema.check_constraints c ',
                    'ON c.constraint_schema = t.constraint_schema AND c.constraint_name = t.constraint_name ',
                    'WHERE t.constraint_schema = DATABASE() AND BINARY t.table_name = BINARY @fb_guard_table ',
                    'AND BINARY t.constraint_name = BINARY @fb_guard_name AND t.constraint_type = ''CHECK'' ',
                    'AND t.enforced = ''YES'' ',
                    'AND BINARY LOWER(REPLACE(REPLACE(c.check_clause,''`'',''''),'' '','''')) ',
                    'IN (BINARY @fb_guard_expr, BINARY CONCAT(''('',@fb_guard_expr,'')'')) ');
                PREPARE fb300_guard_stmt FROM @fb_guard_sql;
                EXECUTE fb300_guard_stmt;
                DEALLOCATE PREPARE fb300_guard_stmt;
                SET v_match = @fb_matches;
                SET @fb_guard_sql = NULL, @fb_guard_table = NULL, @fb_guard_name = NULL, @fb_guard_expr = NULL, @fb_matches = NULL;
                IF NOT (v_match <=> 1) THEN
                    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: guard definition, position or enforcement mismatch';
                END IF;
            END IF;
        END IF;
        SET v_i = v_i + 1;
    END WHILE;

    IF p_mode = 'probe' THEN
        -- 在任何业务写入前实测本连接是否拒绝非法新增和更新。只捕获所选版本的预期错误。
        INSERT INTO fb300_probe (bootstrap_phase, destination, phase) VALUES ('N', @fb_store, 'P');
        BEGIN
            DECLARE CONTINUE HANDLER FOR 3141 SET v_bad = v_bad + IF(v57,1,0);
            DECLARE CONTINUE HANDLER FOR 3819 SET v_bad = v_bad + IF(v57,0,1);
            INSERT INTO fb300_probe (bootstrap_phase, destination, phase) VALUES ('C', @fb_store, 'P');
            UPDATE fb300_probe SET bootstrap_revision = 1;
            IF p_ext THEN
                INSERT INTO fb300_probe (bootstrap_phase, destination, phase) VALUES ('N', 'mysql', 'P');
                UPDATE fb300_probe SET destination = 'mysql';
                -- 合法值多一个空格时，INSERT 和 UPDATE 也必须各自失败。
                INSERT INTO fb300_probe (bootstrap_phase, destination, phase) VALUES ('N', CONCAT(@fb_store, ' '), 'P');
                UPDATE fb300_probe SET destination = CONCAT(@fb_store, ' ');
                INSERT INTO fb300_probe (bootstrap_phase, destination, phase) VALUES ('N', @fb_store, 'I');
                UPDATE fb300_probe SET phase = 'D';
            END IF;
        END;
        IF v_bad <> 2 + 6 * p_ext OR (SELECT COUNT(*) FROM fb300_probe) <> 1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unexpected guard result count';
        END IF;
        -- 单独检查保留行，同一条语句只引用一次临时表。
        IF NOT EXISTS (SELECT 1 FROM fb300_probe WHERE BINARY destination = BINARY @fb_store
                       AND bootstrap_phase = 'N' AND bootstrap_revision IS NULL AND phase = 'P' AND ticket IS NULL) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: INSERT/UPDATE guards not effective';
        END IF;
        DROP TEMPORARY TABLE fb300_probe;
    END IF;
END$$

-- 本文件临时提高结构比对所需的 group_concat_max_len，在完成或异常退出时恢复。

-- 精确来源检查。分支位依次为标签、完成、外置。0 表示否，1 表示是。
-- 列按物理序号连接，索引按二进制名称和位置连接，分隔符分别为 | 和分号。
-- 归一 utf8mb3 别名、整数展示宽度和默认时间表达式。保留 tinyint(1)、ZEROFILL 和自增属性。
-- 每一项都来自已核的开源定义，不含记录值。全量 SHOW CREATE、行格式和检查表达式仍须独立复核。
CREATE PROCEDURE fb300_check_shape(IN p_tag BOOLEAN, IN p_done BOOLEAN, IN p_external BOOLEAN)
COMMENT 'FastBee 3.0.0 migration helper'
SQL SECURITY INVOKER
BEGIN
    DECLARE v_branch CHAR(3) CHARACTER SET ascii COLLATE ascii_bin;
    DECLARE v_ext BOOLEAN;
    SET v_branch = CONCAT(p_tag, p_done, p_external);
    SET v_ext = p_done AND p_external;
    CREATE TEMPORARY TABLE fb_shape (
        tbl VARCHAR(64), coll VARCHAR(64), col_sha CHAR(64), idx_sha CHAR(64), branches VARCHAR(31)
    ) ENGINE = InnoDB CHARACTER SET ascii COLLATE ascii_bin;
    INSERT INTO fb_shape (tbl, coll, col_sha, idx_sha, branches) VALUES
    ('app_language', 'utf8_unicode_ci', 'c23a0ef4c0fe35c7267cb6210f35f14468b59d543995f1eecf54f56888c18abb', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,110,111'),
    ('app_preferences', 'utf8_unicode_ci', 'd12e8af5e06c656098d7fbe9470ab0db22c1d2b87f80625cf2e4baa5ababeb72', 'b072b5b0a8eb0fa3d3d5ee46863b1a67a5742eb6bb16b5325801339b22175db7', '000,001,010,011,110,111'),
    ('gen_table', 'utf8mb4_general_ci', '256965088da4aeef2b16779b3cdf2740fedd5b4dcfc46dd0040c60eea48232a6', 'a5e12f6fea0f5cea9cc875aa92c0eab2fadb920f1d34cf8fbb0a8436c225db8b', '000,001,010,011,110,111'),
    ('gen_table', 'utf8mb4_general_ci', '389fba98a35ea178b38dd2ecca05c7c789d41985c7c1903decc04ee00175a83b', 'a5e12f6fea0f5cea9cc875aa92c0eab2fadb920f1d34cf8fbb0a8436c225db8b', '100,101'),
    ('gen_table_column', 'utf8mb4_general_ci', '64de340a43c1c16a106df0a018bdfa4b3a774fc1b0d9c29b2224d8cf13ec854a', '410d5f3ee471265fa56f30d13c06b1de4005c2dd6abab81e24f73264684d48d8', '000,001,010,011,100,101,110,111'),
    ('iot_category', 'utf8_general_ci', 'c55f888568ecb11adcb21a1375a39c7e195979dda64fac857417fc7e89b7d276', '9b156b3eefd784e7b280ac36a0f4415fc334a217a4a5581ae91dc414a4aed9a6', '000,001,010,011,100,101,110,111'),
    ('iot_device', 'utf8_general_ci', '7d551e170f571a1f33258dd55744b11c5e7c13d2bba12d0ee60226edd0c68bf9', '30b9714594691cc8d7e5963a6bd7d00c26e78c292ce19b9d37a76007441ed316', '000,001,010,011,100,101,110,111'),
    ('iot_device_group', 'utf8_general_ci', 'c0132b76cba27e2e72bc6390d38c4687c511288b82443e03953ea9e14d0b520c', '3cde877db29526d51e3b69713ff3ab6cb45e8c5fe922d8a57a8c33a3eece9e3c', '000,001,010,011,100,101,110,111'),
    ('iot_device_job', 'utf8mb4_general_ci', '17594aa25300ee1525016a8653a58b4b723dc49d1e1288a0dc5367192e962c63', 'a40f2622ba60a4e0c70edb556b2160ed867f9a5c0ff63bb5ae4da2a2fde6ffe5', '000,001,010,011,100,101,110,111'),
    ('iot_device_log', 'utf8_general_ci', '0c5da8d33703b5880427ac211059e3426cfa312d0ac6533ff7c66dc6ca76c18c', '16d4baff92b9107d512b90b31736b339a1db80117baf0a0e900141ad6d71bf52', '000,001,010,011,110,111'),
    ('iot_device_log', 'utf8_general_ci', '48585c33b75b84faf9a2b4c90abfebe73b1149857b2ac45ab8657649da6f87d9', '16d4baff92b9107d512b90b31736b339a1db80117baf0a0e900141ad6d71bf52', '100,101'),
    ('iot_device_template', 'utf8_unicode_ci', '77e4e7408d61c076699e3d7d32e3cb22c4c82317316c4796bc47385de454be76', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,100,101,110,111'),
    ('iot_device_user', 'utf8_general_ci', '55ffbb3791bb5a352ace184b19bf59818a2f234c83bb274a0585dc33eae2d2c0', 'dd997228bdc9e4f3aea51e7c81e5f9dd9239edc1af1f6b9f133ba0d75a700ea8', '000,001,010,011,100,101,110,111'),
    ('iot_event_log', 'utf8_general_ci', '0c5da8d33703b5880427ac211059e3426cfa312d0ac6533ff7c66dc6ca76c18c', 'da2daacfbea5e7b6cb1a269209c53076d5bff64f47bf6c6e3d149df3c014359f', '000,001,010,011,110,111'),
    ('iot_event_log', 'utf8_general_ci', '48585c33b75b84faf9a2b4c90abfebe73b1149857b2ac45ab8657649da6f87d9', 'da2daacfbea5e7b6cb1a269209c53076d5bff64f47bf6c6e3d149df3c014359f', '100,101'),
    ('iot_function_log', 'utf8_unicode_ci', '5cd76b94f9faa7da97a07d615687221be7f5ce2b5fdb9876138c1572ecc81b38', '461828ec6a09aedeaa7c5ec219b129baa279899c9151eff3ed455002519b4356', '000,001,010,011,100,101,110,111'),
    ('iot_group', 'utf8_general_ci', 'd7ff3be9bc4d54644918c680d5f3e68b7df6846184657e23354159281a1d902e', '633f7506982674a9bf3fea8ee1fe9ba9b1d19a3a8cc531313276a1c92c0c66d9', '000,001,010,011,100,101,110,111'),
    ('iot_product', 'utf8_general_ci', '4a4c06e3028e043b933a7b53e2bf5fb9a6ef05442ff873d6d3c4bccfd2e1ccb4', 'f05e5e8facf8284e85cb09fd284b090434550d56cbfe32df2827ff7b95860241', '000,001,010,011,100,101,110,111'),
    ('iot_product_authorize', 'utf8mb4_general_ci', '75a6712fa1f65e88c0c6ff45d24830c564e902787bfbfa1f7487b5a7298f3b09', 'ed2db961d4c7725cde906b7caf7175a61f7638f56e6ad2c8603ee43798b0321c', '000,001,010,011,100,101,110,111'),
    ('iot_protocol', 'utf8mb4_general_ci', '85ea70d44ee93663901ab29dd84e57c54abeb5f7e56566dd0ab87be048bba92f', '6ae2bed29012b20eda3428b32b58c720c4264f260dec6c6ca290c4f1928e664d', '000,001,010,011,100,101,110,111'),
    ('iot_scene', 'utf8mb4_general_ci', '5b83506ab6bdbf1e15287a6dfa9ff7ab1e177d52bcf990be8d983f7167ad1f6d', 'e5ae93752199da88936180143c62a9e7e629fbe5f2abb0529226a7a265989503', '000,001,010,011,100,101,110,111'),
    ('iot_scene_script', 'utf8_unicode_ci', '7a2cdaa1ff88709752c5d6856500dfd9671c2587b3f34889f6058ff2ab72fb91', '4576b30effb3c4efd4b01286be9eaee6d7aa0cc74053dd99ad29f438e796b1ec', '000,001,010,011,100,101,110,111'),
    ('iot_script', 'utf8_general_ci', 'e6044ebf379b9656def518e93e1484f87d067bcc6dba381e533a2080ca18e961', '4576b30effb3c4efd4b01286be9eaee6d7aa0cc74053dd99ad29f438e796b1ec', '000,001,010,011,100,101,110,111'),
    ('iot_sip_online_outbox', 'utf8_general_ci', '7c4b75d78573102b1f1dc12ef4b9fece69ab9b7028bc3e253c885c8633693f07', 'f5f74b47c2008fd7317d5ed89b24b4a899c722d2e2845a55ea93bcac793c36e5', '011,111'),
    ('iot_social_platform', 'utf8mb4_general_ci', '90c9baec1df20ede721c0d2a70f5d7a1bd630350109ce2455a32a5566b4a3b8b', '3cd612e988a5849fa3d48c59aa03c990edb7d5c14939f0088db1050700803c8e', '000,001,010,011,100,101,110,111'),
    ('iot_social_user', 'utf8mb4_general_ci', '61bb62a5f109ca02e72fcc54df7d982d672cd9045cdd199e7d3b2fa4e5056e48', '570ef27de491fb3e30716b225d1da63fdd1a89ec29afbdd8655a616ce22583db', '000,001,010,011,100,101,110,111'),
    ('iot_things_model', 'utf8_general_ci', 'cf667a078f44c262d917ee816ba0faa0feb2bf4b73f0aae1ac3a13ccdc14579c', '2d65c64d29067cc1d848785dc66f471eac7426481a91799e0152655ed232f787', '000,001,010,011,100,101,110,111'),
    ('iot_things_model_template', 'utf8_general_ci', '32a6a654cccc5fe01b990927fafcbd2d66aefb072be9093d16c4b87fcd9d7944', '99253b78f301cd1d2e334401b36fa0c7eea1514976be71b0c511ab47829a5976', '000,001,010,011,100,101,110,111'),
    ('iot_things_model_template_translate', 'utf8_general_ci', 'a283607340dcdae4b762d432fb7bc7e19973f0d2176b1a7be95d2539333b013f', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,110,111'),
    ('iot_things_model_translate', 'utf8_general_ci', 'a9acf3b353c3d05fbf22f7bfad27fce22e679f07a8c068ed890cdb112579f649', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,110,111'),
    ('media_server', 'utf8_general_ci', 'c1e4f26c67b31a166bcdfbe39109b768300b7b6e07bb31ff9dc6cf34251d209b', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,100,101,110,111'),
    ('news', 'utf8_general_ci', 'b0add2d13f160eafa05ce8575edfa73addab31255a3535147789c68ec8241d27', '59f1931509107a64e8467f881a02f7ad722fbff73e0adc733b67cdb98a1b720c', '000,001,010,011,100,101,110,111'),
    ('news_category', 'utf8mb4_general_ci', '6b3abebf54709d59a563f6ac7cf7c4085ec70e5fa8c4a07b67788abb0e2373ed', 'b6f2485fab44e56f90362d3bb227177558b18998733ef51fa0ecad91b1a8bd0f', '000,001,010,011,100,101,110,111'),
    ('oauth_access_token', 'utf8mb4_general_ci', '93fe237dfb4e47da6a40395a7a06105be8716c26dabf2050dd503de7fea69680', 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', '000,001,010,011,100,101,110,111'),
    ('oauth_approvals', 'utf8mb4_general_ci', 'fc144c6e508a8c2521be8c035764fa6f4359cc76ecff6fe8c2b6b9fad36b8f56', 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', '000,001,010,011,100,101,110,111'),
    ('oauth_client_details', 'utf8mb4_general_ci', '0e252003a1899687e2b6ea1641f3e118e7251fa689b6c8596087bf6eda5e897f', 'a0c3584f2f731341e531e15465438c1c1c60a495843d4bf70b015c7b9588f53b', '000,001,010,011,100,101,110,111'),
    ('oauth_client_token', 'utf8mb4_general_ci', '5e47493275cad3cf6c1e68dd19f437839b46cf9cae4d2da795de39a4a447436b', 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', '000,001,010,011,100,101,110,111'),
    ('oauth_code', 'utf8mb4_general_ci', '14e8bec09a0d6cee820af4c851464d16ac46dce313bc0a66706cc39240849874', 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', '000,001,010,011,100,101,110,111'),
    ('oauth_refresh_token', 'utf8mb4_general_ci', '872f25bc365cd4f77dffcaf74ce8406c2f1dcce87c962114815d28b580c8b4fb', 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', '000,001,010,011,100,101,110,111'),
    ('qrtz_blob_triggers', 'utf8mb4_general_ci', '6366bf5ed73be8cebd096489f25fc36ac575f00eeee73f5889cf3ed66a1d5f78', '6671acdcde08d4ee480b68f1b3fe75c54b35a3e89be6caf877cba085d07d6055', '000,001,010,011,100,101,110,111'),
    ('qrtz_calendars', 'utf8mb4_general_ci', '78bd2b0dd023974e0e7baa682f39a9e37d3870e48385f6024337869b79a80f1f', '3fde8e04d975b255469dcd7e2861637030a2c02dfbce9f4be8bbb029a78eb998', '000,001,010,011,100,101,110,111'),
    ('qrtz_cron_triggers', 'utf8mb4_general_ci', '6dc8a3e8087546da4701744d6b085dfe1bba859cc6f3c70cbc67a5b2c356a5a7', '6671acdcde08d4ee480b68f1b3fe75c54b35a3e89be6caf877cba085d07d6055', '000,001,010,011,100,101,110,111'),
    ('qrtz_fired_triggers', 'utf8mb4_general_ci', 'c9d1e58c793eb87823dbbe32f22a596128ed256b1a17effe7df34a4bdde571ca', '6ee299945627c79d70e011dbcae937608c1cb0cc1732568f4ce0915254dc8bdc', '000,001,010,011,100,101,110,111'),
    ('qrtz_job_details', 'utf8mb4_general_ci', 'fc19fc2f47ee509b0411d3bd3c59f2abc089455b244c01884d3353d1092e737d', 'c9933eb3bfbbc05d2511cbfe29cb001e4084c5859316f80dd2e1b94ad25c7b82', '000,001,010,011,100,101,110,111'),
    ('qrtz_locks', 'utf8mb4_general_ci', 'af2afbfbb0a5dd7af72d4ca668b7e5df3b49df110e5c56e6262819238d36704f', 'f7b391f4e43900a8fc53cf756bc29278c4c02577930adbde3826bbf4a3b7f444', '000,001,010,011,100,101,110,111'),
    ('qrtz_paused_trigger_grps', 'utf8mb4_general_ci', '8a3a6498db8cbbddc002c24962547fe54b9312ad03b762864e6e0b60a50d637d', '5cf4f90e9a7ff184d9d488b25fa240e434f260f273f3909928c8cb84f14ddbbd', '000,001,010,011,100,101,110,111'),
    ('qrtz_scheduler_state', 'utf8mb4_general_ci', '74fd1b950f2d2f1153da11ae0af75889648cce95045c2f478ba250a6d408050c', '0fa5e5f8f2740d9e1294d891e763faf06bc8bb9a7f2a0224c678e20b3b2ae8df', '000,001,010,011,100,101,110,111'),
    ('qrtz_simple_triggers', 'utf8mb4_general_ci', '2f0e6a821006b1bbe189d60cd035f7e931d200b4e03f64611c7514589f82176f', '6671acdcde08d4ee480b68f1b3fe75c54b35a3e89be6caf877cba085d07d6055', '000,001,010,011,100,101,110,111'),
    ('qrtz_simprop_triggers', 'utf8mb4_general_ci', '3dbe02bf9bac8a2fec79d83c79151e69c364acb86ab966b24d66914c42add507', '6671acdcde08d4ee480b68f1b3fe75c54b35a3e89be6caf877cba085d07d6055', '000,001,010,011,100,101,110,111'),
    ('qrtz_triggers', 'utf8mb4_general_ci', '2fc6b2b90109ac29b46d2b7a362f4fb8d7fbce3e22d699ae2ca65eeb0b799e4f', '409ca504080dca6996f8c57f030e89271a8f04d57927f38f717e62bee92b15f2', '000,001,010,011,100,101,110,111'),
    ('sip_config', 'utf8_general_ci', '746be75a8e4185b41aa0f3f5e6d56ec81c18cf8c3ea4073f492892eec2ba9a8e', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '100,101'),
    ('sip_config', 'utf8_general_ci', '97cad2b5bf36fa5f673d616c1f33c9ba7eddd53d867e431776cfda24054d14ee', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,110,111'),
    ('sip_device', 'utf8_general_ci', '1fe3e813ec2b98919875ad0d063e49b0dcefd8d61acbfa556d32e801cbae1d1d', '9aace1ba1fd233df6bf0dde6fb3154beb2c1d869d311f82f2f3b709508be0725', '000,001,010,011,110,111'),
    ('sip_device', 'utf8_general_ci', '2b1625073911ff77fcc0f1c283f7d88faecde0fce82f8dcf9b44d70e73528b2e', '9aace1ba1fd233df6bf0dde6fb3154beb2c1d869d311f82f2f3b709508be0725', '100,101'),
    ('sip_device_channel', 'utf8_general_ci', '276089b790854024ef7ade381b1102579333eaeb188b77b8d05d8f76e864aa4a', 'e433e281d68496406c83ae078a3ad96cc246a0ac53c34185850c5bfe94434c20', '100,101'),
    ('sip_device_channel', 'utf8_general_ci', 'b4f40eec2536d44c318741232173be8e830f3734f7c32d36db56821599fba77a', 'e433e281d68496406c83ae078a3ad96cc246a0ac53c34185850c5bfe94434c20', '110,111'),
    ('sip_device_channel', 'utf8_general_ci', 'cf6c4ced50c82ab1bcb0aeed46e8fe9d556e00c25b275315f6edcfec6263e950', 'e433e281d68496406c83ae078a3ad96cc246a0ac53c34185850c5bfe94434c20', '000,001,010,011'),
    ('sys_auth_user', 'utf8mb4_general_ci', 'f4ea4ae0ae60bb92b1ede8a86b8aafec64a45f50df9770d48a5d952b94b91380', '06020336011bf7f5008ab04260f2536d042ab4fffd6079c53d82b4040753a6f1', '000,001,010,011,100,101,110,111'),
    ('sys_config', 'utf8mb4_general_ci', '1af0d3e63cb8c3b7ca9c0dc90a0534900be6c03c3ec725831dac10586c684cac', '6a0f26eae7b469a99fe223d1b70f622a8fe9fbe35868f945aa07b7181eacb21a', '000,001,010,011,100,101,110,111'),
    ('sys_dept', 'utf8mb4_general_ci', '3e48223476cab5beaeb137f5fea585aae5dd3fb71d1fe5582b1ef64944eab550', '7bda49d40797305a7c63549856465ff15b31975854173b80237330a1e3cdf805', '000,001,010,011,100,101,110,111'),
    ('sys_dict_data', 'utf8mb4_general_ci', '33171a526c33829eedf6d1bf5b50729c1a003b3fc3ca244d83a1b93866feb9c2', '8c1ce4725f4325d1fd3dba45286304344a9c4601def4fc1440f67593ca62d2cf', '000,001,010,011,100,101,110,111'),
    ('sys_dict_data_translate', 'utf8_general_ci', 'a283607340dcdae4b762d432fb7bc7e19973f0d2176b1a7be95d2539333b013f', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,110,111'),
    ('sys_dict_type', 'utf8mb4_general_ci', '3495ee5dd83cbb75c96f3aa5c0a340844b10faffbb616dfe2ef444141f8b8d65', '19a0d445f0ec2ac398209f89b62c81ada79d44bd59242d376bb871cd8ef07d22', '000,001,010,011,100,101,110,111'),
    ('sys_dict_type_translate', 'utf8_general_ci', 'a283607340dcdae4b762d432fb7bc7e19973f0d2176b1a7be95d2539333b013f', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,110,111'),
    ('sys_job', 'utf8mb4_general_ci', '05a7f91a66e302047a818d25e268a59a30a61e033cfa8cdc88f1ad398db5357d', '9408f93c785673cbf25570c2851f7ff58710e2d59136c65ec65d17ebbabd240a', '000,001,010,011,100,101,110,111'),
    ('sys_job_log', 'utf8mb4_general_ci', '47e797b126a11bf18595d8e018192e4d481ee312cb4c40d3404bdbc9cf6202b9', 'a273b6c9fa4c2a4782b088162ecd40c07f220728a0a4c6da0b268ef653794f06', '000,001,010,011,100,101,110,111'),
    ('sys_logininfor', 'utf8mb4_general_ci', '4b9b3ce89426585ccb2fc93d3b91cbe4735ca77bef1cf6a52f4caea9849313e2', '4731610415325107071215c456f981914c8cb5707165c75ec19a32df23e591b4', '000,001,010,011,100,101,110,111'),
    ('sys_menu', 'utf8mb4_general_ci', 'fbdcc386d7e23bb35c83a9b86de168f0820cc7c2284247fabea2c6b48bea1a6d', 'f870441a5d78048196ed6e522445bde348556e546cd986326c1a89e39d38dea0', '000,001,010,011,100,101,110,111'),
    ('sys_menu_translate', 'utf8_general_ci', 'a283607340dcdae4b762d432fb7bc7e19973f0d2176b1a7be95d2539333b013f', '0788ddaf5b136cd6b26c784c30f8ac4104595dfeb471dfbcc3f9700c061711f8', '000,001,010,011,110,111'),
    ('sys_notice', 'utf8mb4_general_ci', 'cff89c0b7a5c606c05706f5b91cfe89435eff290569c883b9a1ce0d6d52fadff', '96b5d13d7c2d7e87f82b7c050112bcdbe5b39355795d7937e312d46ab467cf0f', '000,001,010,011,100,101,110,111'),
    ('sys_oper_log', 'utf8mb4_general_ci', '906985de9ca961bc1c292f4e096b4ef6bd5db02136d6582b8d1d61c2ac66a158', '648c0108df62f4c157db7aae5c09452a4ef3856a6561257b97a3a066ff02b411', '000,001,010,011,110,111'),
    ('sys_oper_log', 'utf8mb4_general_ci', 'd1e204daa608e9a264ecca786cf553ab338d321e8c9ff6ead070540b3aec250b', '523c8cffd6f012d81be5d1da696ac8bd17b220a09733ab7cdb2995d38f7487d1', '100,101'),
    ('sys_post', 'utf8mb4_general_ci', '9fbf3439ab96d425fc45a0ba2703f3880169b7412711c3309a4c36dc038aafa0', 'a15b36d6bbfda8c601d92cdd492f7fa1d8eaf3f8d9847a3cbe737dd37a8b91f2', '000,001,010,011,100,101,110,111'),
    ('sys_role', 'utf8mb4_general_ci', '5e213a8140346556efc54885d2ad95bc106e8ff5fac08856baae639be2ee58c4', 'e209a8620c72eeb639afa0ca5df7cb9e7dc6b4dbbc8e8c85dc6eebe9681a255b', '000,001,010,011,100,101,110,111'),
    ('sys_role_dept', 'utf8mb4_general_ci', '915de69b81a5202c2b13682961fcc562fda77545dc8eadc6c7595b96842ff06b', '52ebc31517bcb046e322dd76e765cbffd0331e7390f5a84d4cc80c125cdd0464', '000,001,010,011,100,101,110,111'),
    ('sys_role_menu', 'utf8mb4_general_ci', '77eebb7ec84816707d9326f1bf7cbe18d1d872a8279521b64f5f876b3a472382', '94600d867fb291e27ceb04a2c6f1efefd901198b82a56949358f9966521adc2e', '000,001,010,011,100,101,110,111'),
    ('sys_user', 'utf8mb4_general_ci', 'beacaa58eaf3ed5e9cda16ca31b9d684bcb679c5c24e8f109a6e8bcb737a0faf', '749eab260fce46f04095112c56d077797bf964e5996a0a6268eacc23f1bf275c', '010,011,110,111'),
    ('sys_user', 'utf8mb4_general_ci', '661c4d10322da7a45d437b2f166b9e150b2974ff41a25eeff5baa7baa9e5b834', '749eab260fce46f04095112c56d077797bf964e5996a0a6268eacc23f1bf275c', '000,001,100,101'),
    ('sys_user_post', 'utf8mb4_general_ci', 'baf04770e5e331f198535ed34eac0e71f20dc9ca629f46b500d3879f2b701a37', 'b1af7d3bad49deb52526d215569cfe9eb4a63c0addc64311e70435f3319da1d9', '000,001,010,011,100,101,110,111'),
    ('sys_user_role', 'utf8mb4_general_ci', 'f381c3b3c5769a4b8bd72dd02707e2ca68a4d3956feee6ff2625b7fbf682a3a5', '8f570e00230d2337d03dbadd5a87771716eae61268d91251c4f5607db3dca1ab', '000,001,010,011,100,101,110,111');

    -- 两版在业务列末追加同名同序的保护列，表达式和强制约束由 fb300_guards 逐一核对。
    IF p_done THEN
        UPDATE fb_shape SET col_sha = '68a8a2f7f0ec56fc45ab3059ff1da239fe26c9f8d91e9f32ae13d351ecb55823'
         WHERE tbl = 'sys_user' AND FIND_IN_SET(v_branch, branches);
        IF p_external THEN
            UPDATE fb_shape SET col_sha = '88df16ee99299162843815d200b7397b0b3e919630946a34a6e361f67b443075'
             WHERE tbl = 'iot_sip_online_outbox' AND FIND_IN_SET(v_branch, branches);
        END IF;
    END IF;

    -- 完成态有无 AI 分别核对。部分建表或多出未知表时，表集及完整指纹必须拒绝。
    IF p_done AND EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE()
                            AND table_name IN ('ai_provider','ai_model','ai_chat_session','ai_chat_message')) THEN
        INSERT INTO fb_shape (tbl, coll, col_sha, idx_sha, branches) VALUES
        ('ai_provider', 'utf8mb4_general_ci', '825aa30fb4926c5c307275c9bc0ef14f74410239db0abcaa75537f96f22e3c28', 'c24623455ff462dd3d60f765a3af3e68d214aae27498980eccc66df3ef006051', '010,011,110,111'),
        ('ai_model', 'utf8mb4_general_ci', '97cedc8500af24cd46a594c8547419de07bfb6f177b7430e9cb3dc86e5848e5e', '5880e906bc02f91f1d9d4d12e8a658b001efb0e50e7a7fcbef1a047b730d8fe4', '010,011,110,111'),
        ('ai_chat_session', 'utf8mb4_general_ci', '241b22c4a0ceda26d37dde3dcb79ef54de00d8edbdc3fac7ce5e96463b201376', '9494c2f2f43231298ae49cbf8e2b11fe9882f69ad2bd423593853b6e28ed14cd', '010,011,110,111'),
        ('ai_chat_message', 'utf8mb4_general_ci', '9348b0677e15d53c911c9c5318e45ba03daa637c6d7949063f7c4a93b3b41cd9', '80a64ac018630521801f81c633e7986bab0e000549b03ba2300fc17df47e3a19', '010,011,110,111');
    END IF;

    -- T01 按实际默认定义识别来源。默认 1 不能作为任何通道的归属证据。
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = DATABASE() AND table_name = 'sip_device_channel'
           AND column_name = 'tenant_id' AND data_type = 'bigint' AND is_nullable = 'NO'
           AND ((p_tag AND column_default = '1') OR (NOT p_tag AND column_default IS NULL))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'T01: tenant default does not match expected source';
    END IF;
    IF (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE())
         <> (SELECT COUNT(*) FROM fb_shape WHERE FIND_IN_SET(v_branch, branches)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unexpected table set for 2.1 source or partial migration';
    END IF;
    IF EXISTS (
        SELECT 1 FROM fb_shape s
        LEFT JOIN information_schema.tables t ON t.table_schema = DATABASE() AND BINARY t.table_name = BINARY s.tbl
        LEFT JOIN (
            SELECT table_name,
                   SHA2(GROUP_CONCAT(CONCAT_WS('|', column_name,
                       CASE WHEN data_type IN ('tinyint','smallint','mediumint','int','bigint')
                                  AND column_type NOT LIKE '%zerofill%' AND column_type NOT LIKE 'tinyint(1)%'
                            THEN CONCAT(data_type, IF(column_type LIKE '%unsigned%', ' unsigned', ''))
                            ELSE LOWER(REPLACE(column_type, ', ', ',')) END,
                       is_nullable, fb_default,
                       IFNULL(REPLACE(collation_name, 'utf8mb3_', 'utf8_'), '-'),
                       CASE WHEN data_type IN ('datetime','timestamp') AND datetime_precision = 0
                                 AND BINARY fb_extra IN ('on update current_timestamp','on update current_timestamp()','on update current_timestamp(0)')
                            THEN 'on update current_timestamp'
                            ELSE fb_extra END)
                       ORDER BY ordinal_position SEPARATOR ';'), 256) AS col_sha
              FROM (
                  -- 只分离 8.0 时间函数默认值的 DEFAULT_GENERATED，保留自增、生成列和其他属性。
                  SELECT f.*,
                         CASE WHEN VERSION() LIKE '8.0.%' AND data_type IN ('datetime','timestamp')
                                    AND BINARY fb_default = BINARY CONCAT('CURRENT_TIMESTAMP',
                                        IF(datetime_precision = 0, '', CONCAT('(', datetime_precision, ')')))
                              THEN CASE WHEN BINARY LOWER(extra) = 'default_generated' THEN ''
                                        WHEN BINARY LEFT(LOWER(extra), 18) = 'default_generated ' THEN SUBSTRING(LOWER(extra), 19)
                                        ELSE '<missing default_generated>' END
                              ELSE LOWER(extra) END AS fb_extra
                    FROM (
                        -- 零精度统一不带括号。显式小数秒精度必须和列精度相符。
                        SELECT table_name, column_name, column_type, data_type, datetime_precision,
                               ordinal_position, is_nullable, collation_name, extra,
                               CASE WHEN data_type IN ('datetime','timestamp') AND datetime_precision = 0
                                          AND BINARY UPPER(column_default) IN ('CURRENT_TIMESTAMP','CURRENT_TIMESTAMP()','CURRENT_TIMESTAMP(0)')
                                    THEN 'CURRENT_TIMESTAMP'
                                    WHEN data_type IN ('datetime','timestamp') AND datetime_precision BETWEEN 1 AND 6
                                          AND BINARY UPPER(column_default) = BINARY CONCAT('CURRENT_TIMESTAMP(', datetime_precision, ')')
                                    THEN UPPER(column_default)
                                    ELSE IFNULL(column_default, '<null>') END AS fb_default
                          FROM information_schema.columns WHERE table_schema = DATABASE()
                    ) f
              ) normalized_columns
             GROUP BY table_name
        ) c ON c.table_name = t.table_name
        LEFT JOIN (
            SELECT table_name,
                   SHA2(GROUP_CONCAT(CONCAT_WS('|', index_name, non_unique, seq_in_index, column_name,
                                               index_type, collation)
                       ORDER BY BINARY index_name, seq_in_index SEPARATOR ';'), 256) AS idx_sha
              FROM information_schema.statistics WHERE table_schema = DATABASE() GROUP BY table_name
        ) i ON i.table_name = t.table_name
        WHERE FIND_IN_SET(v_branch, s.branches) AND
              (t.table_name IS NULL OR t.table_type <> 'BASE TABLE' OR t.engine <> 'InnoDB'
               OR BINARY REPLACE(t.table_collation, 'utf8mb3_', 'utf8_') <> BINARY s.coll
               OR NOT (BINARY c.col_sha <=> BINARY s.col_sha)
               OR BINARY IFNULL(i.idx_sha, SHA2('', 256)) <> BINARY s.idx_sha)
    ) OR EXISTS (
        SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE()
          AND (sub_part IS NOT NULL OR column_name IS NULL /*!80016 OR is_visible <> 'YES' */)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unknown tables, columns, defaults, keys or partial migration';
    END IF;
    DROP TEMPORARY TABLE fb_shape;
    IF (SELECT COUNT(*) FROM information_schema.referential_constraints
         WHERE constraint_schema = DATABASE()) <> 5
       OR (SELECT COUNT(*) FROM information_schema.referential_constraints
            WHERE constraint_schema = DATABASE() AND unique_constraint_schema = DATABASE()
              AND delete_rule IN ('RESTRICT','NO ACTION') AND update_rule IN ('RESTRICT','NO ACTION')
              AND constraint_name = CONCAT(UPPER(table_name), '_ibfk_1')
              AND ((table_name = 'qrtz_triggers' AND referenced_table_name = 'qrtz_job_details')
                OR (table_name IN ('qrtz_cron_triggers','qrtz_blob_triggers','qrtz_simple_triggers','qrtz_simprop_triggers')
                    AND referenced_table_name = 'qrtz_triggers'))) <> 5
       OR (SELECT COUNT(*) FROM information_schema.key_column_usage
            WHERE table_schema = DATABASE() AND referenced_table_schema = DATABASE()
              AND column_name = referenced_column_name AND ordinal_position = position_in_unique_constraint
              AND column_name = ELT(ordinal_position, 'sched_name',
                  IF(table_name = 'qrtz_triggers', 'job_name', 'trigger_name'),
                  IF(table_name = 'qrtz_triggers', 'job_group', 'trigger_group'))) <> 15 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: foreign keys differ';
    END IF;
    CALL fb300_guards('verify', p_done, v_ext);
END$$

-- D10 由调用方控制 DDL 和目录事务。只使用自增主键，不沿用商业版 ID 或增加授权。
CREATE PROCEDURE fb300_ai(IN p_mode VARCHAR(12))
COMMENT 'FastBee 3.0.0 migration helper'
SQL SECURITY INVOKER
ai: BEGIN
    DECLARE v_seq INT DEFAULT 1;
    DECLARE v_parent INT;
    DECLARE v_parent_id BIGINT;
    DECLARE v_id BIGINT;
    DECLARE v_matches INT;
    IF NOT (IS_USED_LOCK(@fb300_lock) <=> CONNECTION_ID()) OR NOT (BINARY DATABASE() <=> BINARY @fb300_database)
       OR p_mode IS NULL OR p_mode NOT IN ('preflight','create','seed','verify','legacy') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: invalid AI migration session';
    END IF;
    IF p_mode = 'create' THEN
        CREATE TABLE ai_provider (
            provider_id bigint NOT NULL AUTO_INCREMENT,
            code varchar(64) NOT NULL,
            name varchar(100) NOT NULL,
            adapter varchar(20) NOT NULL,
            endpoint varchar(512) NOT NULL,
            credential varchar(2048) NOT NULL,
            enabled tinyint NOT NULL,
            created_by bigint NOT NULL,
            created_at datetime(3) NOT NULL,
            updated_by bigint NOT NULL,
            updated_at datetime(3) NOT NULL,
            PRIMARY KEY (provider_id),
            UNIQUE KEY uk_provider_code (code)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

        CREATE TABLE ai_model (
            model_id bigint NOT NULL AUTO_INCREMENT,
            provider_id bigint NOT NULL,
            code varchar(128) NOT NULL,
            name varchar(100) NOT NULL,
            model_type varchar(12) NOT NULL DEFAULT 'CHAT',
            context_length int NOT NULL,
            max_tokens int NOT NULL,
            temperature decimal(4,3) NOT NULL,
            top_p decimal(4,3) NOT NULL,
            enabled tinyint NOT NULL,
            default_slot tinyint NULL COMMENT '仅默认模型为 1，其余为 NULL',
            created_by bigint NOT NULL,
            created_at datetime(3) NOT NULL,
            updated_by bigint NOT NULL,
            updated_at datetime(3) NOT NULL,
            PRIMARY KEY (model_id),
            UNIQUE KEY uk_provider_model (provider_id, code),
            UNIQUE KEY uk_default_chat (default_slot)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

        CREATE TABLE ai_chat_session (
            session_id char(36) NOT NULL,
            user_id bigint NOT NULL,
            title varchar(100) NOT NULL,
            status varchar(16) NOT NULL,
            turn_no int NOT NULL,
            created_at datetime(3) NOT NULL,
            last_message_at datetime(3) NOT NULL,
            PRIMARY KEY (session_id),
            KEY idx_session_user_time (user_id, last_message_at, session_id)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

        CREATE TABLE ai_chat_message (
            message_id bigint NOT NULL AUTO_INCREMENT,
            session_id char(36) NOT NULL,
            user_id bigint NOT NULL,
            turn_no int NOT NULL,
            request_id char(36) NOT NULL,
            role varchar(12) NOT NULL,
            content mediumtext NOT NULL,
            provider_code varchar(64) NOT NULL,
            model_code varchar(128) NOT NULL,
            status varchar(16) NOT NULL,
            error_code varchar(48) NULL,
            elapsed_ms bigint NULL,
            input_tokens int NULL,
            output_tokens int NULL,
            created_at datetime(3) NOT NULL,
            PRIMARY KEY (message_id),
            UNIQUE KEY uk_user_request_role (user_id, request_id, role),
            UNIQUE KEY uk_session_turn_role (session_id, turn_no, role),
            KEY idx_session_message (session_id, message_id)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
        LEAVE ai;
    END IF;

    CREATE TEMPORARY TABLE fb_ai_menu (
        seq INT PRIMARY KEY, parent_seq INT NOT NULL, kind CHAR(1), route_path VARCHAR(64),
        component VARCHAR(128), perm VARCHAR(100), zh VARCHAR(50), en VARCHAR(100), icon VARCHAR(64),
        actual_id BIGINT NULL UNIQUE
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
    INSERT INTO fb_ai_menu (seq, parent_seq, kind, route_path, component, perm, zh, en, icon) VALUES
    (1, 0, 'M', 'ai', NULL, '', '人工智能', 'Artificial Intelligence', 'chat'),
    (2, 1, 'C', 'chat', 'ai/chat/index', 'ai:chat:add', '物联网助手', 'IoT assistant', 'message'),
    (3, 1, 'C', 'chatRecord', 'ai/chatRecord/index', 'ai:chatRecord:list', '运行记录', 'Run history', 'list'),
    (4, 1, 'C', 'modelService', 'ai/modelService/index', 'ai:model:list', '模型管理', 'Model management', 'system'),
    (5, 3, 'F', '#', '', 'ai:chatRecord:query', '运行记录详情', 'View conversation', '#'),
    (6, 3, 'F', '#', '', 'ai:chatRecord:remove', '删除运行记录', 'Delete conversation', '#'),
    (7, 4, 'F', '#', '', 'ai:provider:list', '厂商列表', 'List providers', '#'),
    (8, 4, 'F', '#', '', 'ai:provider:query', '查询厂商', 'View provider', '#'),
    (9, 4, 'F', '#', '', 'ai:provider:add', '新增厂商', 'Add provider', '#'),
    (10, 4, 'F', '#', '', 'ai:provider:edit', '编辑厂商', 'Edit provider', '#'),
    (11, 4, 'F', '#', '', 'ai:provider:remove', '删除厂商', 'Delete provider', '#'),
    (12, 4, 'F', '#', '', 'ai:model:query', '查询模型', 'View model', '#'),
    (13, 4, 'F', '#', '', 'ai:model:add', '新增模型', 'Add model', '#'),
    (14, 4, 'F', '#', '', 'ai:model:edit', '编辑模型', 'Edit model', '#'),
    (15, 4, 'F', '#', '', 'ai:model:remove', '删除模型', 'Delete model', '#');

    -- 旧 3.0.0 只能按变更前的整套菜单和译文通过校验，随后在目录事务中更名。
    IF p_mode = 'legacy' THEN
        UPDATE fb_ai_menu SET zh = '智能助手', en = 'AI' WHERE seq = 1;
    END IF;

    -- 用户和角色权限均按逗号拆分。逐项检查保留的 ai: 前缀，避免旧角色因新增接口意外获权。
    -- 2.1 存在指向历史空缺 ID 的角色关联。保留原记录，仅拦截可能被自增分配的 ID。
    -- 写入后仍逐个检查 LAST_INSERT_ID()，防止新菜单激活旧授权。
    IF p_mode IN ('preflight','seed') AND (EXISTS (
        SELECT 1 FROM sys_menu m WHERE LOWER(TRIM(m.component)) LIKE 'ai/%'
            OR LOWER(m.perms) REGEXP '(^|,)[[:space:][:cntrl:]]*ai:' OR (m.parent_id = 0 AND LOWER(TRIM(m.path)) = 'ai')
            OR EXISTS (SELECT 1 FROM fb_ai_menu s WHERE TRIM(m.menu_name) = s.zh)
    ) OR EXISTS (
        SELECT 1 FROM sys_role_menu r
         WHERE r.menu_id > (SELECT COALESCE(MAX(menu_id), 0) FROM sys_menu)
    )) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: conflicting AI menu or orphaned role assignment';
    END IF;
    IF p_mode = 'preflight' THEN
        DROP TEMPORARY TABLE fb_ai_menu;
        LEAVE ai;
    END IF;

    WHILE v_seq <= 15 DO
        SELECT parent_seq INTO v_parent FROM fb_ai_menu WHERE seq = v_seq;
        SET v_parent_id = 0;
        IF v_parent > 0 THEN
            SELECT actual_id INTO v_parent_id FROM fb_ai_menu WHERE seq = v_parent;
        END IF;
        IF p_mode = 'seed' THEN
            INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, is_frame, is_cache,
                                  menu_type, visible, status, perms, icon)
            SELECT zh, v_parent_id, seq, route_path, component, '1', '1', kind, '0', '0', perm, icon
              FROM fb_ai_menu WHERE seq = v_seq;
            SET v_id = LAST_INSERT_ID();
            IF EXISTS (SELECT 1 FROM sys_role_menu WHERE menu_id = v_id) THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: existing role assignment uses new menu id';
            END IF;
            INSERT INTO sys_menu_translate (id, zh_cn, en_us)
            SELECT v_id, zh, en FROM fb_ai_menu WHERE seq = v_seq;
        END IF;
        SELECT COUNT(*), MAX(m.menu_id) INTO v_matches, v_id
          FROM fb_ai_menu s JOIN sys_menu m ON m.parent_id = v_parent_id AND BINARY m.menu_type = BINARY s.kind
           AND BINARY m.path = BINARY s.route_path AND (BINARY m.component <=> BINARY s.component)
           AND BINARY m.perms = BINARY s.perm AND BINARY m.menu_name = BINARY s.zh
           AND m.is_frame = '1' AND COALESCE(m.`query`, '') = ''
          JOIN sys_menu_translate t ON t.id = m.menu_id AND BINARY t.zh_cn = BINARY s.zh AND BINARY t.en_us = BINARY s.en
         WHERE s.seq = v_seq;
        IF v_matches <> 1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: missing, duplicate or mismatched AI menu or translation';
        END IF;
        UPDATE fb_ai_menu SET actual_id = v_id WHERE seq = v_seq;
        SET v_seq = v_seq + 1;
    END WHILE;
    IF EXISTS (SELECT 1 FROM sys_menu m LEFT JOIN fb_ai_menu s ON s.actual_id = m.menu_id
               WHERE s.seq IS NULL AND (LOWER(TRIM(m.component)) LIKE 'ai/%' OR LOWER(m.perms) REGEXP '(^|,)[[:space:][:cntrl:]]*ai:'
                     OR (m.parent_id = 0 AND LOWER(TRIM(m.path)) = 'ai'))) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: unexpected AI menu or permission';
    END IF;
    DROP TEMPORARY TABLE fb_ai_menu;
END$$

CREATE PROCEDURE fb300_upgrade()
COMMENT 'FastBee 3.0.0 migration helper'
SQL SECURITY INVOKER
BEGIN
    DECLARE v_external BOOLEAN;
    DECLARE v_tag BOOLEAN;
    DECLARE v_done BOOLEAN;
    DECLARE v_has_ai BOOLEAN;
    DECLARE v_legacy_ai BOOLEAN;
    DECLARE v_seq INT DEFAULT 1;
    DECLARE v_parent BIGINT;
    DECLARE v_fresh BOOLEAN;
    DECLARE v_protection_columns INT;
    DECLARE v_delta BIGINT;
    DECLARE v_sample_devices BOOLEAN;
    DECLARE v_sample_channels BOOLEAN;
    DECLARE v_tag_samples BOOLEAN;
    DECLARE v_iot BIGINT DEFAULT 0;
    DECLARE v_center BIGINT;
    DECLARE v_item BIGINT;
    DECLARE v_catalog_changed BOOLEAN DEFAULT FALSE;
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        SET SESSION group_concat_max_len = CAST(@fb300_old_length AS UNSIGNED);
        SET @fb300_released = RELEASE_LOCK(@fb300_lock);
        RESIGNAL;
    END;

    IF @fb300_stop IS NOT NULL OR DATABASE() IS NULL OR NOT (BINARY DATABASE() <=> BINARY @fb300_database)
       OR NOT (IS_USED_LOCK(@fb300_lock) <=> CONNECTION_ID())
       OR LOWER(DATABASE()) IN ('mysql','sys','information_schema','performance_schema') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: target database or session changed';
    END IF;
    IF COALESCE(BINARY @fb_store, '') NOT IN ('mysql','taos','iotdb','influx') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unknown storage, expected mysql, taos, iotdb or influx';
    END IF;
    IF @@autocommit <> 1 OR @@foreign_key_checks <> 1 OR @@unique_checks <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: enable autocommit, foreign_key_checks and unique_checks';
    END IF;
    IF @@character_set_client <> 'utf8mb4' OR @@character_set_connection <> 'utf8mb4'
       OR NOT (FIND_IN_SET('STRICT_ALL_TABLES', @@sql_mode) OR FIND_IN_SET('STRICT_TRANS_TABLES', @@sql_mode))
       OR FIND_IN_SET('NO_BACKSLASH_ESCAPES', @@sql_mode) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: require utf8mb4, strict mode and backslash escapes';
    END IF;
    CALL fb300_server();
    SET v_external = BINARY @fb_store <> 'mysql';
    IF v_external AND NOT (BINARY @fb_outbox <=> 'SCHEMA_ONLY') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'X01: external storage not approved';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.triggers WHERE trigger_schema = DATABASE())
       OR EXISTS (SELECT 1 FROM information_schema.events WHERE event_schema = DATABASE())
       OR EXISTS (SELECT 1 FROM information_schema.views WHERE table_schema = DATABASE()) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unexpected triggers, events or views';
    END IF;
    IF @@group_concat_max_len < 16384
       OR EXISTS (SELECT 1 FROM information_schema.routines WHERE routine_schema = DATABASE()
            AND routine_name NOT IN ('fb300_upgrade','fb300_ai','fb300_check_shape','fb300_server','fb300_guards')) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: invalid session limit or unexpected routine';
    END IF;
    -- T01 的列默认值在两条升级路径中均保留，只用于选取候选结构。
    -- 后面的全表指纹、外键、数据及译文检查必须通过，不能仅凭版本号、表数或标志列执行增量。
    SELECT MAX(CASE WHEN column_default = '1' THEN TRUE WHEN column_default IS NULL THEN FALSE ELSE NULL END)
      INTO v_tag FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'sip_device_channel'
       AND column_name = 'tenant_id' AND data_type = 'bigint' AND is_nullable = 'NO';
    SELECT COUNT(*) INTO v_protection_columns FROM information_schema.columns
     WHERE table_schema = DATABASE() AND table_name = 'sys_user'
       AND column_name IN ('bootstrap_phase','bootstrap_revision','fb_bootstrap_valid');
    IF v_tag IS NULL OR v_protection_columns NOT IN (0,3) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unknown 2.1 source or partial migration, inspect the original backup';
    END IF;
    SET v_done = (v_protection_columns = 3);
    IF (@fb_origin IS NOT NULL AND BINARY @fb_origin <> IF(v_tag, 'tag63', 'maint70'))
       OR (@fb_stage IS NOT NULL AND BINARY @fb_stage <> IF(v_done, 'complete', 'base')) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: explicit source or stage conflicts with actual schema';
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.key_column_usage
                WHERE referenced_table_schema = DATABASE() AND table_schema <> DATABASE()) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: external schema depends on this database';
    END IF;
    CALL fb300_check_shape(v_tag, v_done, v_external);
    CALL fb300_guards('probe', TRUE, v_external);

    -- 只有完整旧库允许执行补齐。四表、列、索引、菜单和译文必须共同成立。
    SET v_has_ai = EXISTS (SELECT 1 FROM information_schema.tables
                           WHERE table_schema = DATABASE() AND table_name = 'ai_chat_session');
    SET v_legacy_ai = v_has_ai AND EXISTS (
        SELECT 1 FROM sys_menu WHERE parent_id = 0 AND BINARY path = 'ai' AND BINARY menu_name = '智能助手'
    );
    IF v_legacy_ai THEN
        CALL fb300_ai('legacy');
    ELSE
        CALL fb300_ai(IF(v_has_ai, 'verify', 'preflight'));
    END IF;

    -- 物联网使用新目录，原 iot 路由继续指向设备管理。冲突时须在持久业务 DDL 前停下。
    SELECT COUNT(*), COALESCE(MIN(menu_id), 0) INTO v_delta, v_iot FROM sys_menu
     WHERE parent_id = 0 AND (path = 'iot-platform' OR menu_name = '物联网');
    IF v_delta > 1 OR (v_delta = 1 AND NOT EXISTS (
        SELECT 1 FROM sys_menu WHERE menu_id = v_iot AND v_iot > 0 AND BINARY path = 'iot-platform'
           AND BINARY menu_name = '物联网' AND menu_type = 'M' AND component IS NULL
           AND is_frame = 1 AND COALESCE(perms, '') = '' AND COALESCE(`query`, '') = ''
    )) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: ambiguous IoT directory';
    END IF;

    -- 旧新装只含两个内置开关。再按业务键和实际父链验证全套 23 类、83 值、18 菜单和译文。
    SET v_fresh = v_done AND NOT v_tag
        AND EXISTS (SELECT 1 FROM sys_config WHERE BINARY config_key = 'sys.account.captchaEnabled'
                    AND BINARY config_name = '账号自助-验证码开关' AND config_type = 'Y')
        AND EXISTS (SELECT 1 FROM sys_config WHERE BINARY config_key = 'sys.account.registerUser'
                    AND BINARY config_name = '账号自助-是否开启用户注册功能' AND config_type = 'Y')
        AND EXISTS (SELECT 1 FROM sys_menu WHERE menu_id <> 100 AND perms = 'system:user:list'
                    AND component = 'system/user/index')
        AND NOT EXISTS (SELECT 1 FROM sys_config WHERE LOWER(TRIM(config_key)) IN
                        ('sys.index.skinname','sys.index.sidetheme','sys.user.initpassword'));

    -- 已完成库的阶段记录和外置目标须与核准部署一致。I 可能已送达，停在人工对账。
    IF v_done THEN
        IF EXISTS (
            SELECT 1 FROM sys_user WHERE NOT (
               (bootstrap_phase IN ('N','P') AND bootstrap_revision IS NULL)
               OR (bootstrap_phase = 'R' AND bootstrap_revision IS NOT NULL AND bootstrap_revision IN (1,2))
               OR (bootstrap_phase = 'C' AND bootstrap_revision IS NOT NULL AND bootstrap_revision = 1))
        ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'A01: inconsistent bootstrap phase and revision';
        END IF;
        IF v_external THEN
            IF EXISTS (SELECT 1 FROM iot_sip_online_outbox
                        WHERE BINARY destination <> BINARY @fb_store OR phase NOT IN ('P','D')
                           OR (phase = 'P' AND ticket IS NOT NULL)
                           OR (phase = 'D' AND (ticket IS NULL OR CHAR_LENGTH(ticket) <> 36))) THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'X01: reconcile destination, delivery state or unknown outcome; no retry';
            END IF;
        END IF;
    END IF;

    -- 工作区的旧目录、权限、身份、设备凭据、任务和偏好不作为任何存量写入来源。
    -- 配置按业务键核对，键名和大小写必须准确。存量值始终保留。
    IF EXISTS (
        SELECT 1 FROM (
            SELECT 'sys.account.captchaEnabled' AS k UNION ALL SELECT 'sys.account.registerUser'
            UNION ALL SELECT 'sys.index.skinName' UNION ALL SELECT 'sys.index.sideTheme'
            UNION ALL SELECT 'sys.user.initPassword'
        ) s LEFT JOIN sys_config c ON BINARY LOWER(TRIM(c.config_key)) = BINARY LOWER(s.k)
        WHERE NOT v_fresh OR s.k IN ('sys.account.captchaEnabled','sys.account.registerUser')
        GROUP BY s.k HAVING COUNT(c.config_id) <> 1 OR SUM(BINARY c.config_key = BINARY s.k) <> 1
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: missing, renamed or duplicate configuration';
    END IF;

    -- D12 / D13 / T01 只承认唯一且可复核的历史引用，不纠正、删除或改绑既有记录。
    -- 2.1 标签自带 5 条无对应设备的登记和 2 条冲突通道。仅保留原样，不据此推断归属。
    -- 按物理列顺序区分 NULL、空串和二进制值，核实整组样例以及唯一的平台设备绑定。
    IF v_tag AND NOT v_done THEN
        SET v_sample_devices = ((SELECT IF(COUNT(*) = 6, SHA2(GROUP_CONCAT(
            SHA2(CONCAT_WS('|',
                IFNULL(HEX(CAST(`device_id` AS BINARY)), '-'), IFNULL(HEX(CAST(`product_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`product_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`device_sip_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`device_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`manufacturer` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`model` AS BINARY)), '-'), IFNULL(HEX(CAST(`firmware` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`transport` AS BINARY)), '-'), IFNULL(HEX(CAST(`streamMode` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`online` AS BINARY)), '-'), IFNULL(HEX(CAST(`registerTime` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`lastConnectTime` AS BINARY)), '-'), IFNULL(HEX(CAST(`active_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`ip` AS BINARY)), '-'), IFNULL(HEX(CAST(`port` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`hostAddress` AS BINARY)), '-'), IFNULL(HEX(CAST(`del_flag` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`create_by` AS BINARY)), '-'), IFNULL(HEX(CAST(`create_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`update_by` AS BINARY)), '-'), IFNULL(HEX(CAST(`update_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`remark` AS BINARY)), '-')), 256)
            ORDER BY `device_id` SEPARATOR ','), 256), NULL)
        FROM sip_device WHERE `device_id` IN (9,12,13,16,18,19)) <=> '44344bc30fd6c073f445f05abc4e9ee06f114a773ecb2cf3db81315e0a2fbad1');
        SET v_sample_channels = ((SELECT IF(COUNT(*) = 2, SHA2(GROUP_CONCAT(
            SHA2(CONCAT_WS('|',
                IFNULL(HEX(CAST(`id` AS BINARY)), '-'), IFNULL(HEX(CAST(`tenant_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`tenant_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`product_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`product_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`user_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`user_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`device_sip_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`channel_sip_id` AS BINARY)), '-'), IFNULL(HEX(CAST(`channel_name` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`register_time` AS BINARY)), '-'), IFNULL(HEX(CAST(`device_type` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`channel_type` AS BINARY)), '-'), IFNULL(HEX(CAST(`cityCode` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`civilCode` AS BINARY)), '-'), IFNULL(HEX(CAST(`manufacture` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`model` AS BINARY)), '-'), IFNULL(HEX(CAST(`owner` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`block` AS BINARY)), '-'), IFNULL(HEX(CAST(`address` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`parentId` AS BINARY)), '-'), IFNULL(HEX(CAST(`ipAddress` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`port` AS BINARY)), '-'), IFNULL(HEX(CAST(`password` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`PTZType` AS BINARY)), '-'), IFNULL(HEX(CAST(`PTZTypeText` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`status` AS BINARY)), '-'), IFNULL(HEX(CAST(`longitude` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`latitude` AS BINARY)), '-'), IFNULL(HEX(CAST(`streamId` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`subCount` AS BINARY)), '-'), IFNULL(HEX(CAST(`parental` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`hasAudio` AS BINARY)), '-'), IFNULL(HEX(CAST(`del_flag` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`create_by` AS BINARY)), '-'), IFNULL(HEX(CAST(`create_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`update_by` AS BINARY)), '-'), IFNULL(HEX(CAST(`update_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`remark` AS BINARY)), '-')), 256)
            ORDER BY `id` SEPARATOR ','), 256), NULL)
        FROM sip_device_channel WHERE `id` IN (84,102)) <=> '8be1bb0b1cabcdaefdbfa4b03ee8c76d3c0533945158201bab938023aa8f067c');
    ELSE
        SET v_sample_devices = ((SELECT IF(COUNT(*) = 6, SHA2(GROUP_CONCAT(
            SHA2(CONCAT_WS('|',
                IFNULL(HEX(CAST(`device_id` AS BINARY)), '-'), IFNULL(HEX(CAST(`product_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`product_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`device_sip_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`device_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`manufacturer` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`model` AS BINARY)), '-'), IFNULL(HEX(CAST(`firmware` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`transport` AS BINARY)), '-'), IFNULL(HEX(CAST(`stream_mode` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`online` AS BINARY)), '-'), IFNULL(HEX(CAST(`register_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`last_connect_time` AS BINARY)), '-'), IFNULL(HEX(CAST(`active_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`ip` AS BINARY)), '-'), IFNULL(HEX(CAST(`port` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`host_address` AS BINARY)), '-'), IFNULL(HEX(CAST(`del_flag` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`create_by` AS BINARY)), '-'), IFNULL(HEX(CAST(`create_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`update_by` AS BINARY)), '-'), IFNULL(HEX(CAST(`update_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`remark` AS BINARY)), '-')), 256)
            ORDER BY `device_id` SEPARATOR ','), 256), NULL)
        FROM sip_device WHERE `device_id` IN (9,12,13,16,18,19)) <=> '44344bc30fd6c073f445f05abc4e9ee06f114a773ecb2cf3db81315e0a2fbad1');
        SET v_sample_channels = ((SELECT IF(COUNT(*) = 2, SHA2(GROUP_CONCAT(
            SHA2(CONCAT_WS('|',
                IFNULL(HEX(CAST(`id` AS BINARY)), '-'), IFNULL(HEX(CAST(`tenant_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`tenant_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`product_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`product_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`user_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`user_name` AS BINARY)), '-'), IFNULL(HEX(CAST(`device_sip_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`channel_sip_id` AS BINARY)), '-'), IFNULL(HEX(CAST(`channel_name` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`register_time` AS BINARY)), '-'), IFNULL(HEX(CAST(`device_type` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`channel_type` AS BINARY)), '-'), IFNULL(HEX(CAST(`city_code` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`civil_code` AS BINARY)), '-'), IFNULL(HEX(CAST(`manufacture` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`model` AS BINARY)), '-'), IFNULL(HEX(CAST(`owner` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`block` AS BINARY)), '-'), IFNULL(HEX(CAST(`address` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`parent_id` AS BINARY)), '-'), IFNULL(HEX(CAST(`ip_address` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`port` AS BINARY)), '-'), IFNULL(HEX(CAST(`password` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`ptz_type` AS BINARY)), '-'), IFNULL(HEX(CAST(`ptz_type_text` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`status` AS BINARY)), '-'), IFNULL(HEX(CAST(`longitude` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`latitude` AS BINARY)), '-'), IFNULL(HEX(CAST(`stream_id` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`sub_count` AS BINARY)), '-'), IFNULL(HEX(CAST(`parental` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`has_audio` AS BINARY)), '-'), IFNULL(HEX(CAST(`del_flag` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`create_by` AS BINARY)), '-'), IFNULL(HEX(CAST(`create_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`update_by` AS BINARY)), '-'), IFNULL(HEX(CAST(`update_time` AS BINARY)), '-'),
                IFNULL(HEX(CAST(`remark` AS BINARY)), '-')), 256)
            ORDER BY `id` SEPARATOR ','), 256), NULL)
        FROM sip_device_channel WHERE `id` IN (84,102)) <=> '8be1bb0b1cabcdaefdbfa4b03ee8c76d3c0533945158201bab938023aa8f067c');
    END IF;
    SET v_tag_samples = v_sample_devices AND v_sample_channels
        AND (SELECT COUNT(*) FROM sip_device s JOIN iot_device d ON d.serial_number = s.device_sip_id
             WHERE s.device_id IN (9,12,13,16,18,19)) = 1
        AND EXISTS (SELECT 1 FROM sip_device s JOIN iot_device d ON BINARY d.serial_number = BINARY s.device_sip_id
                    JOIN iot_product p ON p.product_id = d.product_id
                    WHERE s.device_id = 19 AND d.device_id = 140 AND d.product_id = 88 AND d.user_id = 1
                      AND d.tenant_id = 1 AND p.tenant_id = 1 AND p.device_type = 3);
    IF EXISTS (SELECT 1 FROM sip_device GROUP BY device_sip_id HAVING COUNT(*) > 1)
       OR EXISTS (SELECT 1 FROM sip_device_channel GROUP BY device_sip_id, channel_sip_id HAVING COUNT(*) > 1)
       OR EXISTS (
            SELECT 1 FROM sip_device s
            LEFT JOIN iot_device d ON d.serial_number = s.device_sip_id
            LEFT JOIN iot_product p ON p.product_id = d.product_id
            WHERE NOT (v_tag_samples AND s.device_id IN (9,12,13,16,18))
              AND (d.device_id IS NULL OR p.product_id IS NULL OR TRIM(s.device_sip_id) = ''
               OR BINARY s.device_sip_id <> BINARY d.serial_number
               OR (COALESCE(s.product_id, 0) <> 0 AND s.product_id <> p.product_id)
               OR p.device_type IS NULL OR p.device_type <> 3 OR d.tenant_id IS NULL
               OR NOT (d.tenant_id <=> p.tenant_id))
       ) OR EXISTS (
            SELECT 1 FROM sip_device_channel c
            LEFT JOIN sip_device s ON s.device_sip_id = c.device_sip_id
            LEFT JOIN iot_device d ON d.serial_number = c.device_sip_id
            LEFT JOIN sys_user u ON u.user_id = c.user_id
            WHERE NOT (v_tag_samples AND c.id IN (84,102))
              AND (s.device_id IS NULL OR d.device_id IS NULL OR u.user_id IS NULL
               OR BINARY c.device_sip_id <> BINARY d.serial_number OR COALESCE(TRIM(c.channel_sip_id), '') = ''
               OR NOT (c.product_id <=> d.product_id) OR NOT (c.user_id <=> d.user_id)
               OR NOT (c.tenant_id <=> d.tenant_id))
       ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D12/D13/T01: ambiguous devices, products, owners or channel identifiers';
    END IF;

    IF v_tag AND NOT v_done THEN
        IF EXISTS (SELECT 1 FROM sip_device_channel c
               WHERE NOT (v_tag_samples AND c.id IN (84,102)) AND COALESCE(c.`parentId`, '') <> ''
                AND BINARY c.`parentId` <> BINARY c.device_sip_id
                AND (BINARY c.`parentId` = BINARY c.channel_sip_id OR NOT EXISTS (
                    SELECT 1 FROM sip_device_channel p WHERE BINARY p.device_sip_id = BINARY c.device_sip_id
                        AND BINARY p.channel_sip_id = BINARY c.`parentId` AND p.tenant_id = c.tenant_id
                        AND p.product_id = c.product_id))) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D13: old channel parent conflict';
        END IF;
    ELSE
        IF EXISTS (SELECT 1 FROM sip_device_channel c
               WHERE NOT (v_tag_samples AND c.id IN (84,102)) AND COALESCE(c.parent_id, '') <> ''
                AND BINARY c.parent_id <> BINARY c.device_sip_id
                AND (BINARY c.parent_id = BINARY c.channel_sip_id OR NOT EXISTS (
                    SELECT 1 FROM sip_device_channel p WHERE BINARY p.device_sip_id = BINARY c.device_sip_id
                        AND BINARY p.channel_sip_id = BINARY c.parent_id AND p.tenant_id = c.tenant_id
                        AND p.product_id = c.product_id))) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D13: existing channel parent conflict';
        END IF;
    END IF;

    -- 标签才生成补缺集合。维护版只读核必要的 23 类、83 值和 18 个菜单，保留自定义文本。
    -- 临时目录里的 ref_id 用于识别同号异义，译文绑定的是匹配成功的实际主键。
    -- 正式标签补全所有原始目录译文。部门菜单 103 使用部门管理译文。
    -- 先整批核业务键、原文、状态和父链，任何冲突都在业务 DDL 前停止。

    -- S01  核对 sys_dict_type
    CREATE TEMPORARY TABLE fb_ref_1 (
        ref_id BIGINT PRIMARY KEY, required_item TINYINT NOT NULL,
        `dict_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `dict_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0',
        en_us VARCHAR(200)
    ) ENGINE = InnoDB CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
    INSERT INTO fb_ref_1 (`ref_id`, `required_item`, `dict_type`, `dict_name`, `status`, `en_us`) VALUES
    ('1', '1', 'sys_user_sex', '用户性别', '0', 'User gender'),
    ('2', '0', 'sys_show_hide', '菜单状态', '0', 'Menu status'),
    ('3', '1', 'sys_normal_disable', '系统开关', '0', 'System switches'),
    ('4', '1', 'sys_job_status', '任务状态', '0', 'Task status'),
    ('5', '1', 'sys_job_group', '任务分组', '0', 'Task grouping'),
    ('6', '1', 'sys_yes_no', '系统是否', '0', 'Whether the system is'),
    ('7', '1', 'sys_notice_type', '通知类型', '0', 'Notification type'),
    ('8', '1', 'sys_notice_status', '通知状态', '0', 'Notification status'),
    ('9', '1', 'sys_oper_type', '操作类型', '0', 'The type of operation'),
    ('10', '1', 'sys_common_status', '系统状态', '0', 'System status'),
    ('100', '1', 'iot_things_type', '物模型类别', '0', 'TSL model category'),
    ('101', '1', 'iot_data_type', '数据类型', '0', 'data type'),
    ('102', '1', 'iot_yes_no', '是否', '0', 'Whether'),
    ('103', '1', 'iot_product_status', '产品状态', '0', 'Product status'),
    ('104', '1', 'iot_device_type', '设备类型', '0', 'Device type'),
    ('105', '1', 'iot_network_method', '联网方式', '0', 'Networking'),
    ('106', '1', 'iot_vertificate_method', '认证方式', '0', 'Authentication method'),
    ('107', '0', 'iot_device_chip', '设备芯片', '0', 'Device chips'),
    ('109', '1', 'iot_device_status', '设备状态', '0', 'Device status'),
    ('110', '0', 'iot_is_enable', '是否启用', '0', 'Whether it is enabled'),
    ('111', '0', 'iot_alert_level', '告警类型', '0', 'Alarm type'),
    ('112', '0', 'iot_process_status', '处理状态', '0', 'Processing status'),
    ('113', '0', 'iot_device_log_type', '设备日志类型', '0', 'Device log type'),
    ('114', '0', 'oauth_platform', 'Oauth开放平台', '0', 'OAuth Open Platform'),
    ('115', '0', 'iot_social_platform', '第三方登录平台', '0', 'Third-party login platform'),
    ('116', '0', 'iot_social_platform_status', '第三方登录平台状态', '0', 'Third-party login platform status'),
    ('117', '1', 'iot_location_way', '设备定位方式', '0', 'How the device is located'),
    ('118', '0', 'iot_auth_status', '授权码状态', '0', 'Authorization code status'),
    ('119', '1', 'sip_gen_status', 'SipID状态', '0', 'SipID status'),
    ('120', '1', 'video_type', '监控设备类型', '0', 'Monitor device types'),
    ('121', '1', 'channel_type', '通道类型', '0', 'Channel type'),
    ('122', '0', 'data_collect_type', '轮询方式', '0', 'Polling method'),
    ('123', '0', 'iot_modbus_poll_time', '批量采集时间', '0', 'Batch collection time'),
    ('124', '0', 'iot_modbus_status_code', '寄存器功能码', '0', 'Register function code'),
    ('125', '0', 'iot_transport_type', '传输协议类型', '0', 'The type of transport protocol'),
    ('126', '1', 'iot_event_type', '设备事件类型', '0', 'Device event type'),
    ('127', '1', 'iot_function_type', '指令下发类型', '0', 'The type of command delivery'),
    ('128', '0', 'iot_data_read_write', '读写类型', '0', 'Read and write type'),
    ('129', '0', 'oat_update_limit', '升级范围', '0', 'Scope of upgrade'),
    ('130', '0', 'oss_platform_type', '云存储平台类型', '0', 'The type of cloud storage platform'),
    ('131', '0', 'iot_modbus_data_type', 'modbus数据类型', '0', 'Modbus data type'),
    ('198', '0', 'rule_script_type', '规则脚本类型', '0', 'The type of rule script'),
    ('199', '0', 'rule_script_language', '规则脚本语言', '0', 'Rule scripting language'),
    ('204', '0', 'rule_script_event', '规则脚本事件', '0', 'Rule script events'),
    ('205', '0', 'rule_script_purpose', '规则脚本用途', '0', 'Rule script usage'),
    ('206', '0', 'rule_script_action', '规则脚本动作', '0', 'Rule script actions'),
    ('132', '0', 'dueros_related_device', '小度音箱关联设备', '0', 'DuerOS devices'),
    ('133', '0', 'dueros_operate_type', '小度音箱操作类型', '0', 'DuerOS operations');

    IF EXISTS (
        SELECT 1 FROM fb_ref_1 s
        LEFT JOIN sys_dict_type p ON p.`dict_type` <=> s.`dict_type`
        WHERE v_tag OR s.required_item = 1
        GROUP BY s.ref_id HAVING COUNT(p.dict_id) <> 1
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S01: missing or duplicate business key';
    END IF;
    IF EXISTS (
        SELECT 1 FROM fb_ref_1 s
        JOIN sys_dict_type p ON p.`dict_type` <=> s.`dict_type`
        LEFT JOIN sys_dict_type old_key ON old_key.dict_id = s.ref_id
        WHERE (v_tag OR s.required_item = 1)
          AND (NOT ((BINARY p.`dict_type` <=> BINARY s.`dict_type`)
               AND (BINARY p.`dict_name` <=> BINARY s.`dict_name`)
               AND (BINARY p.`status` <=> BINARY s.`status`))
               OR (v_tag AND old_key.dict_id IS NOT NULL AND old_key.dict_id <> p.dict_id)
               OR (v_tag AND p.dict_id <> s.ref_id AND p.dict_id IN (1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 100, 101, 102, 103, 104, 105, 106, 107, 109, 110, 111, 112, 113, 114, 115, 116, 117, 118, 119, 120, 121, 122, 123, 124, 125, 126, 127, 128, 129, 130, 131, 132, 133, 198, 199, 204, 205, 206)))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S01: ambiguous key, source, status, ancestor or reused id';
    END IF;
    CREATE TEMPORARY TABLE fb_map_1 (
        id BIGINT PRIMARY KEY, zh_cn VARCHAR(200) NOT NULL, en_us VARCHAR(200) NOT NULL
    ) ENGINE = InnoDB CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
    INSERT INTO fb_map_1 (id, zh_cn, en_us)
    SELECT p.dict_id, s.dict_name, s.en_us
      FROM fb_ref_1 s JOIN sys_dict_type p ON p.`dict_type` <=> s.`dict_type`
     WHERE (v_tag OR s.required_item = 1) AND s.en_us IS NOT NULL;
    DROP TEMPORARY TABLE fb_ref_1;

    -- S02  核对 sys_dict_data
    CREATE TEMPORARY TABLE fb_ref_2 (
        ref_id BIGINT PRIMARY KEY, required_item TINYINT NOT NULL,
        `dict_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `dict_value` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `dict_label` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0',
        en_us VARCHAR(200)
    ) ENGINE = InnoDB CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
    INSERT INTO fb_ref_2 (`ref_id`, `required_item`, `dict_type`, `dict_value`, `dict_label`, `status`, `en_us`) VALUES
    ('1', '1', 'sys_user_sex', '0', '男', '0', 'man'),
    ('2', '1', 'sys_user_sex', '1', '女', '0', 'woman'),
    ('3', '1', 'sys_user_sex', '2', '未知', '0', 'Unknown'),
    ('4', '0', 'sys_show_hide', '0', '显示', '0', 'display'),
    ('5', '0', 'sys_show_hide', '1', '隐藏', '0', 'hide'),
    ('6', '1', 'sys_normal_disable', '0', '正常', '0', 'normal'),
    ('7', '1', 'sys_normal_disable', '1', '停用', '0', 'Deactivated'),
    ('8', '1', 'sys_job_status', '0', '正常', '0', 'normal'),
    ('9', '1', 'sys_job_status', '1', '暂停', '0', 'Time out'),
    ('10', '1', 'sys_job_group', 'DEFAULT', '默认', '0', 'default'),
    ('11', '1', 'sys_job_group', 'SYSTEM', '系统', '0', 'system'),
    ('12', '1', 'sys_yes_no', 'Y', '是', '0', 'be'),
    ('13', '1', 'sys_yes_no', 'N', '否', '0', 'not'),
    ('14', '1', 'sys_notice_type', '1', '通知', '0', 'notice'),
    ('15', '1', 'sys_notice_type', '2', '公告', '0', 'announcement'),
    ('16', '1', 'sys_notice_status', '0', '正常', '0', 'normal'),
    ('17', '1', 'sys_notice_status', '1', '关闭', '0', 'Shut down'),
    ('18', '1', 'sys_oper_type', '1', '新增', '0', 'New'),
    ('19', '1', 'sys_oper_type', '2', '修改', '0', 'revise'),
    ('20', '1', 'sys_oper_type', '3', '删除', '0', 'Delete'),
    ('21', '1', 'sys_oper_type', '4', '授权', '0', 'authorization'),
    ('22', '1', 'sys_oper_type', '5', '导出', '0', 'Export'),
    ('23', '1', 'sys_oper_type', '6', '导入', '0', 'Import'),
    ('24', '1', 'sys_oper_type', '7', '强退', '0', 'Forced retreat'),
    ('25', '1', 'sys_oper_type', '8', '生成代码', '0', 'Generate code'),
    ('26', '1', 'sys_oper_type', '9', '清空数据', '0', 'Clear the data'),
    ('27', '1', 'sys_common_status', '0', '成功', '0', 'succeed'),
    ('28', '1', 'sys_common_status', '1', '失败', '0', 'fail'),
    ('100', '1', 'iot_things_type', '1', '属性', '0', 'attribute'),
    ('101', '1', 'iot_things_type', '2', '功能', '0', 'function'),
    ('102', '1', 'iot_things_type', '3', '事件', '0', 'event'),
    ('103', '1', 'iot_data_type', 'integer', '整数', '0', 'integer'),
    ('104', '1', 'iot_data_type', 'decimal', '小数', '0', 'decimal fraction'),
    ('105', '1', 'iot_data_type', 'bool', '布尔', '0', 'Boolean'),
    ('106', '1', 'iot_data_type', 'enum', '枚举', '0', 'enumerate'),
    ('107', '1', 'iot_data_type', 'string', '字符串', '0', 'string'),
    ('108', '1', 'iot_yes_no', '1', '是', '0', 'be'),
    ('109', '1', 'iot_yes_no', '0', '否', '0', 'not'),
    ('110', '1', 'iot_data_type', 'array', '数组', '0', 'array'),
    ('111', '1', 'iot_product_status', '1', '未发布', '0', 'Unpublished'),
    ('112', '1', 'iot_product_status', '2', '已发布', '0', 'Published'),
    ('113', '1', 'iot_device_type', '1', '直连设备', '0', 'Directly connected devices'),
    ('114', '1', 'iot_device_type', '2', '网关设备', '0', 'Gateway devices'),
    ('116', '1', 'iot_network_method', '1', 'WIFI', '0', 'WIFI'),
    ('117', '1', 'iot_network_method', '2', '蜂窝(2G/3G/4G/5G)', '0', 'Cellular (2G/3G/4G/5G)'),
    ('118', '1', 'iot_network_method', '3', '以太网', '0', 'Ethernet'),
    ('119', '1', 'iot_vertificate_method', '1', '简单认证', '0', 'Simple authentication'),
    ('120', '1', 'iot_vertificate_method', '2', '加密认证', '0', 'Cryptographic authentication'),
    ('122', '0', 'iot_device_chip', '1', 'ESP8266/Arduino', '0', 'ESP8266/Arduino'),
    ('123', '0', 'iot_device_chip', '2', 'ESP32/Arduino', '0', 'ESP32/Arduino'),
    ('124', '0', 'iot_device_chip', '3', 'ESP8266/RTOS', '0', 'ESP8266/RTOS'),
    ('127', '0', 'iot_device_chip', '4', 'ESP32/ESP-IDF', '0', 'ESP32/ESP-IDF'),
    ('128', '0', 'iot_device_chip', '5', '树莓派/Python', '0', 'Raspberry Pi/Python'),
    ('129', '1', 'iot_device_status', '1', '未激活', '0', 'Not activated'),
    ('130', '1', 'iot_device_status', '2', '禁用', '0', 'disable'),
    ('131', '1', 'iot_device_status', '3', '在线', '0', 'online'),
    ('132', '1', 'iot_device_status', '4', '离线', '0', 'offline'),
    ('133', '0', 'iot_is_enable', '1', '启用', '0', 'enable'),
    ('134', '0', 'iot_is_enable', '0', '禁用', '0', 'disable'),
    ('135', '0', 'iot_alert_level', '1', '提醒通知', '0', 'Reminder notifications'),
    ('136', '0', 'iot_alert_level', '2', '轻微问题', '0', 'Minor issues'),
    ('137', '0', 'iot_alert_level', '3', '严重警告', '0', 'Serious warning'),
    ('138', '0', 'iot_process_status', '1', '不需要处理', '0', 'No processing is required'),
    ('139', '0', 'iot_process_status', '2', '未处理', '0', 'Not processed'),
    ('140', '0', 'iot_process_status', '3', '已处理', '0', 'Processed'),
    ('141', '0', 'iot_device_log_type', '1', '属性上报', '0', 'Attribute escalation'),
    ('142', '0', 'iot_device_log_type', '3', '事件上报', '0', 'Event escalation'),
    ('143', '0', 'iot_device_log_type', '2', '功能调用', '0', 'Function calls'),
    ('144', '0', 'iot_device_log_type', '4', '设备升级', '0', 'Equipment upgrades'),
    ('145', '0', 'iot_device_log_type', '5', '设备上线', '0', 'The device goes online'),
    ('146', '0', 'iot_device_log_type', '6', '设备离线', '0', 'The device is offline'),
    ('147', '1', 'iot_network_method', '4', '其他', '0', 'other'),
    ('148', '0', 'iot_device_chip', '6', '安卓/Android', '0', 'Android/Android'),
    ('149', '0', 'iot_device_chip', '7', '其他', '0', 'other'),
    ('150', '0', 'oauth_platform', '1', '小度平台', '0', 'Small platform'),
    ('151', '0', 'oauth_platform', '2', '天猫精灵', '0', 'Tmall Genie'),
    ('152', '0', 'oauth_platform', '3', '小米小爱', '0', 'Xiaomi Xiaoai'),
    ('153', '0', 'oauth_platform', '4', '其他平台', '0', 'Other platforms'),
    ('154', '0', 'iot_social_platform', 'WECHAT', '微信登录', '0', 'WeChat login'),
    ('155', '0', 'iot_social_platform', 'QQ', 'QQ登录', '0', 'QQ login'),
    ('156', '0', 'iot_social_platform_status', '0', '启用', '0', 'enable'),
    ('157', '0', 'iot_social_platform_status', '1', '未启用', '0', 'Not enabled'),
    ('158', '0', 'iot_social_platform', 'ALIPAY', '支付宝', '0', 'Alipay'),
    ('159', '1', 'iot_location_way', '1', '自动定位', '0', 'Auto-target'),
    ('160', '1', 'iot_location_way', '2', '设备定位', '0', 'Device positioning'),
    ('161', '1', 'iot_location_way', '3', '自定义位置', '0', 'Custom location'),
    ('162', '1', 'iot_vertificate_method', '3', '简单+加密', '0', 'Simple + Encrypted'),
    ('163', '0', 'iot_auth_status', '1', '未使用', '0', 'Unused'),
    ('164', '0', 'iot_auth_status', '2', '已使用', '0', 'Used'),
    ('165', '1', 'iot_data_type', 'object', '对象', '0', 'object'),
    ('166', '1', 'iot_device_type', '3', '监控设备', '0', 'Monitor the device'),
    ('169', '1', 'video_type', '111', 'DVR', '0', 'DVR'),
    ('170', '1', 'video_type', '118', 'NVR', '0', 'NVR'),
    ('171', '1', 'video_type', '117', '报警控制器', '0', 'Alarm controller'),
    ('172', '1', 'video_type', '131', '摄像机', '0', 'camera'),
    ('173', '1', 'video_type', '132', 'IPC', '0', 'IPC'),
    ('174', '1', 'video_type', '133', '显示器', '0', 'display'),
    ('175', '1', 'video_type', '134', '报警输入设备', '0', 'Alarm input device'),
    ('176', '1', 'video_type', '135', '报警输出设备', '0', 'Alarm output device'),
    ('177', '1', 'video_type', '136', '语音输入设备', '0', 'Voice input devices'),
    ('178', '1', 'video_type', '137', '语音输出设备', '0', 'Voice output devices'),
    ('179', '1', 'video_type', '138', '移动传输设备', '0', 'Mobile Transmission Devices'),
    ('180', '1', 'channel_type', '117', '报警控制器', '0', 'Alarm controller'),
    ('181', '1', 'channel_type', '131', '摄像机', '0', 'camera'),
    ('182', '1', 'channel_type', '132', 'IPC', '0', 'IPC'),
    ('183', '1', 'channel_type', '133', '显示器', '0', 'display'),
    ('184', '1', 'channel_type', '134', '报警输入设备', '0', 'Alarm input device'),
    ('185', '1', 'channel_type', '135', '报警输出设备', '0', 'Alarm output device'),
    ('186', '1', 'channel_type', '136', '语音输入设备', '0', 'Voice input devices'),
    ('187', '1', 'channel_type', '137', '语音输出设备', '0', 'Voice output devices'),
    ('188', '1', 'channel_type', '138', '移动传输设备', '0', 'Mobile Transmission Devices'),
    ('198', '0', 'iot_transport_type', 'MQTT', 'MQTT', '0', 'MQTT'),
    ('230', '1', 'sys_oper_type', '0', '其他', '0', 'other'),
    ('231', '1', 'iot_event_type', '3', '事件上报', '0', 'Event escalation'),
    ('232', '1', 'iot_event_type', '5', '设备上线', '0', 'The device goes online'),
    ('233', '1', 'iot_event_type', '6', '设备离线', '0', 'The device is offline'),
    ('234', '1', 'iot_function_type', '1', '服务下发', '0', 'Service delivery'),
    ('235', '1', 'iot_function_type', '2', '属性获取', '0', 'Attribute acquisition'),
    ('237', '0', 'iot_data_read_write', '0', '读写', '0', 'Read and write'),
    ('238', '0', 'iot_data_read_write', '1', '只读', '0', 'read only'),
    ('239', '0', 'oat_update_limit', '1', '全部设备', '0', 'All equipment'),
    ('240', '0', 'oat_update_limit', '2', '指定设备', '0', 'Specify the device'),
    ('241', '0', 'iot_transport_type', 'GB28181', 'GB28181', '0', 'GB28181'),
    ('242', '0', 'iot_modbus_status_code', '2', '02(读离散量输入)', '0', '02 (Read Discrete Input)'),
    ('243', '0', 'iot_modbus_status_code', '4', '04(读输入寄存器)', '0', '04 (Read Input Register)'),
    ('247', '0', 'iot_social_platform', 'wechat_open_web', '微信开放平台网站应用', '0', 'WeChat open platform website application'),
    ('248', '0', 'iot_social_platform', 'wechat_open_mobile', '微信开放平台移动应用', '0', 'WeChat open platform mobile application'),
    ('249', '0', 'iot_social_platform', 'wechat_open_mini_program', '微信开放平台小程序', '0', 'WeChat Open Platform Mini Program'),
    ('408', '0', 'iot_social_platform', 'wechat_open_web_bind', '微信开放平台网站应用个人中心绑定', '0', 'WeChat open platform website application personal center binding'),
    ('250', '0', 'iot_modbus_data_type', 'ushort', '16位 无符号', '0', '16-bit unsigned'),
    ('251', '0', 'iot_modbus_data_type', 'short', '16位 有符号', '0', '16-bit signed'),
    ('252', '0', 'iot_modbus_data_type', 'long-ABCD', '32位 有符号(ABCD)', '0', '32-bit Signed (ABCD)'),
    ('253', '0', 'iot_modbus_data_type', 'long-CDAB', '32位 有符号(CDAB)', '0', '32-bit Signed (CDAB)'),
    ('254', '0', 'iot_modbus_data_type', 'ulong-ABCD', '32位 无符号(ABCD)', '0', '32-bit Unsigned (ABCD)'),
    ('255', '0', 'iot_modbus_data_type', 'ulong-CDAB', '32位 无符号(CDAB)', '0', '32-bit Unsigned (CDAB)'),
    ('256', '0', 'iot_modbus_data_type', 'float-ABCD', '32位 浮点数(ABCD)', '0', '32-bit floating-point (ABCD)'),
    ('257', '0', 'iot_modbus_data_type', 'float-CDAB', '32位 浮点数(CDAB)', '0', '32-bit Floating-Point (CDAB)'),
    ('749', '0', 'rule_script_language', 'java', 'Java脚本引擎', '0', 'Java Scripting Engine'),
    ('750', '0', 'rule_script_language', 'js', 'JavaScript脚本引擎', '0', 'JavaScript scripting engine'),
    ('751', '0', 'rule_script_type', 'script', '普通脚本节点', '0', 'Normal script nodes'),
    ('752', '0', 'rule_script_type', 'switch_script', '选择脚本节点 (switch)', '0', 'Selecting a Script Node (switch)'),
    ('753', '0', 'rule_script_type', 'if_script', '条件脚本节点 (if)', '0', 'Conditional Script Node (if)'),
    ('754', '0', 'rule_script_type', 'for_script', '数量循环节点 (for)', '0', 'Quantity Cycle Node (for)'),
    ('755', '0', 'rule_script_type', 'while_script', '条件循环节点 (while)', '0', 'Conditional Loop Node (while)'),
    ('756', '0', 'rule_script_type', 'break_script', '退出循环节点 (break)', '0', 'Exit Loop Node (Break)'),
    ('757', '0', 'rule_script_language', 'groovy', 'groovy脚本引擎', '0', 'Groovy scripting engine'),
    ('767', '0', 'rule_script_event', '1', '设备上报', '0', 'The device is escalated'),
    ('768', '0', 'rule_script_event', '2', '平台下发', '0', 'Distributed by the platform'),
    ('769', '0', 'rule_script_event', '3', '设备上线', '0', 'The device goes online'),
    ('770', '0', 'rule_script_event', '4', '设备离线', '0', 'The device is offline'),
    ('771', '0', 'rule_script_purpose', '1', '数据流', '0', 'data stream'),
    ('772', '0', 'rule_script_purpose', '2', '触发器', '0', 'trigger'),
    ('773', '0', 'rule_script_purpose', '3', '执行动作', '0', 'Perform the action'),
    ('774', '0', 'rule_script_action', '1', '消息重发', '0', 'The message is retransmitted'),
    ('775', '0', 'rule_script_action', '2', '消息通知', '0', 'Message notifications'),
    ('776', '0', 'rule_script_action', '3', 'Http推送', '0', 'HTTP push'),
    ('777', '0', 'rule_script_action', '4', 'Mqtt桥接', '0', 'MQTT bridging'),
    ('199', '0', 'iot_transport_type', 'TCP', 'TCP', '0', 'TCP'),
    ('201', '0', 'iot_transport_type', 'UDP', 'UDP', '0', 'UDP'),
    ('258', '0', 'iot_modbus_data_type', 'bit', '位', '0', 'Bit'),
    ('259', '0', 'dueros_related_device', 'LIGHT', '电灯', '0', 'Light'),
    ('260', '0', 'dueros_related_device', 'AIR_CONDITION', '空调', '0', 'Air conditioner'),
    ('261', '0', 'dueros_related_device', 'CURTAIN', '窗帘', '0', 'Curtain'),
    ('262', '0', 'dueros_related_device', 'CURT_SIMP', '窗纱', '0', 'Sheer curtain'),
    ('263', '0', 'dueros_related_device', 'SOCKET', '插座', '0', 'Socket'),
    ('264', '0', 'dueros_related_device', 'SWITCH', '开关', '0', 'Switch'),
    ('265', '0', 'dueros_related_device', 'FRIDGE', '冰箱', '0', 'Fridge'),
    ('266', '0', 'dueros_related_device', 'WATER_PURIFIER', '净水器', '0', 'Water purifier'),
    ('267', '0', 'dueros_related_device', 'HUMIDIFIER', '加湿器', '0', 'Humidifier'),
    ('268', '0', 'dueros_related_device', 'DEHUMIDIFIER', '除湿器', '0', 'Dehumidifier'),
    ('269', '0', 'dueros_related_device', 'INDUCTION_COOKER', '电磁炉', '0', 'Induction cooker'),
    ('270', '0', 'dueros_related_device', 'AIR_PURIFIER', '空气净化器', '0', 'Air purifier'),
    ('271', '0', 'dueros_related_device', 'WASHING_MACHINE', '洗衣机', '0', 'Washing machine'),
    ('272', '0', 'dueros_related_device', 'WATER_HEATER', '热水器', '0', 'Water heater'),
    ('273', '0', 'dueros_related_device', 'GAS_STOVE', '燃气灶', '0', 'Gas stove'),
    ('274', '0', 'dueros_related_device', 'TV_SET', '电视机', '0', 'TV'),
    ('275', '0', 'dueros_related_device', 'OTT_BOX', '网络盒子', '0', 'OTT box'),
    ('276', '0', 'dueros_related_device', 'RANGE_HOOD', '油烟机', '0', 'Range hood'),
    ('277', '0', 'dueros_related_device', 'FAN', '电风扇', '0', 'Fan'),
    ('278', '0', 'dueros_related_device', 'PROJECTOR', '投影仪', '0', 'Projector'),
    ('279', '0', 'dueros_related_device', 'SWEEPING_ROBOT', '扫地机器人', '0', 'Sweeping robot'),
    ('280', '0', 'dueros_related_device', 'KETTLE', '热水壶', '0', 'Kettle'),
    ('281', '0', 'dueros_related_device', 'MICROWAVE_OVEN', '微波炉', '0', 'Microwave oven'),
    ('282', '0', 'dueros_related_device', 'PRESSURE_COOKER', '压力锅', '0', 'Pressure cooker'),
    ('283', '0', 'dueros_related_device', 'RICE_COOKER', '电饭煲', '0', 'Rice cooker'),
    ('284', '0', 'dueros_related_device', 'HIGH_SPEED_BLENDER', '破壁机', '0', 'High speed blender'),
    ('285', '0', 'dueros_related_device', 'AIR_FRESHER', '新风机', '0', 'Fresh air system'),
    ('286', '0', 'dueros_related_device', 'CLOTHES_RACK', '晾衣架', '0', 'Clothes rack'),
    ('287', '0', 'dueros_related_device', 'OVEN', '烤箱设备', '0', 'Oven'),
    ('288', '0', 'dueros_related_device', 'STEAM_OVEN', '蒸烤箱', '0', 'Steam oven'),
    ('289', '0', 'dueros_related_device', 'STEAM_BOX', '蒸箱', '0', 'Steam box'),
    ('290', '0', 'dueros_related_device', 'HEATER', '电暖器', '0', 'Heater'),
    ('291', '0', 'dueros_related_device', 'WINDOW_OPENER', '开窗器', '0', 'Window opener'),
    ('292', '0', 'dueros_related_device', 'WEBCAM', '摄像头', '0', 'Webcam'),
    ('293', '0', 'dueros_related_device', 'CAMERA', '相机', '0', 'Camera'),
    ('294', '0', 'dueros_related_device', 'ROBOT', '机器人', '0', 'Robot'),
    ('295', '0', 'dueros_related_device', 'PRINTER', '打印机', '0', 'Printer'),
    ('296', '0', 'dueros_related_device', 'WATER_COOLER', '饮水机', '0', 'Water cooler'),
    ('297', '0', 'dueros_related_device', 'FISH_TANK', '鱼缸', '0', 'Fish tank'),
    ('298', '0', 'dueros_related_device', 'WATERING_DEVICE', '浇花器', '0', 'Watering device'),
    ('299', '0', 'dueros_related_device', 'SET_TOP_BOX', '机顶盒', '0', 'Set top box'),
    ('300', '0', 'dueros_related_device', 'AROMATHERAPY_MACHINE', '香薰机', '0', 'Aromatherapy machine'),
    ('301', '0', 'dueros_related_device', 'DVD', 'DVD', '0', 'DVD player'),
    ('302', '0', 'dueros_related_device', 'SHOE_CABINET', '鞋柜', '0', 'Shoe cabinet'),
    ('303', '0', 'dueros_related_device', 'WALKING_MACHINE', '走步机', '0', 'Walking pad'),
    ('304', '0', 'dueros_related_device', 'TREADMILL', '跑步机', '0', 'Treadmill'),
    ('305', '0', 'dueros_related_device', 'BED', '床', '0', 'Bed'),
    ('306', '0', 'dueros_related_device', 'YUBA', '浴霸', '0', 'Bathroom heater'),
    ('307', '0', 'dueros_related_device', 'SHOWER', '花洒', '0', 'Shower'),
    ('308', '0', 'dueros_related_device', 'BATHTUB', '浴缸', '0', 'Bathtub'),
    ('309', '0', 'dueros_related_device', 'DISINFECTION_CABINET', '消毒柜', '0', 'Disinfection cabinet'),
    ('310', '0', 'dueros_related_device', 'DISHWASHER', '洗碗机', '0', 'Dishwasher'),
    ('311', '0', 'dueros_related_device', 'SOFA', '沙发品类', '0', 'Sofa'),
    ('312', '0', 'dueros_related_device', 'DOOR_BELL', '门铃', '0', 'Door bell'),
    ('313', '0', 'dueros_related_device', 'ELEVATOR', '电梯', '0', 'Elevator'),
    ('314', '0', 'dueros_related_device', 'WEIGHT_SCALE', '体重秤', '0', 'Weight scale'),
    ('315', '0', 'dueros_related_device', 'BODY_FAT_SCALE', '体脂秤', '0', 'Body fat scale'),
    ('316', '0', 'dueros_related_device', 'WALL_HUNG_GAS_BOILER', '壁挂炉', '0', 'Wall hung gas boiler'),
    ('317', '0', 'dueros_related_device', 'SCENE_TRIGGER', '特定设备的组合场景', '0', 'Scene trigger'),
    ('318', '0', 'dueros_related_device', 'ACTIVITY_TRIGGER', '特定设备的组合场景', '0', 'Activity trigger'),
    ('319', '0', 'dueros_operate_type', 'turnOn', '打开', '0', 'Turn on'),
    ('320', '0', 'dueros_operate_type', 'turnOff', '关闭', '0', 'Turn off'),
    ('321', '0', 'dueros_operate_type', 'timingTurnOn', '定时打开', '0', 'Schedule power on'),
    ('322', '0', 'dueros_operate_type', 'timingTurnOff', '定时关闭', '0', 'Schedule power off'),
    ('323', '0', 'dueros_operate_type', 'pause', '暂停', '0', 'Pause'),
    ('324', '0', 'dueros_operate_type', 'continue', '继续', '0', 'Continue'),
    ('325', '0', 'dueros_operate_type', 'setColor', '设置颜色', '0', 'Set color'),
    ('326', '0', 'dueros_operate_type', 'setColorTemperature', '设置灯光色温', '0', 'Set color temperature'),
    ('327', '0', 'dueros_operate_type', 'incrementColorTemperature', '增高灯光色温', '0', 'Increment color temperature'),
    ('328', '0', 'dueros_operate_type', 'decrementColorTemperature', '降低灯光色温', '0', 'Decrement color temperature'),
    ('329', '0', 'dueros_operate_type', 'setBrightnessPercentage', '设置灯光亮度', '0', 'Set brightness percentage'),
    ('330', '0', 'dueros_operate_type', 'incrementBrightnessPercentage', '调亮灯光', '0', 'Increment brightness percentage'),
    ('331', '0', 'dueros_operate_type', 'decrementBrightnessPercentage', '调暗灯光', '0', 'Decrement brightness percentage'),
    ('332', '0', 'dueros_operate_type', 'setPower', '设置功率', '0', 'Set power'),
    ('333', '0', 'dueros_operate_type', 'incrementPower', '增大功率', '0', 'Increment power'),
    ('334', '0', 'dueros_operate_type', 'decrementPower', '减小功率', '0', 'Decrement power'),
    ('335', '0', 'dueros_operate_type', 'incrementTemperature', '升高温度', '0', 'Increment temperature'),
    ('336', '0', 'dueros_operate_type', 'decrementTemperature', '降低温度', '0', 'Decrement temperature'),
    ('337', '0', 'dueros_operate_type', 'setTemperature', '设置温度', '0', 'Set temperature'),
    ('338', '0', 'dueros_operate_type', 'incrementFanSpeed', '增加风速', '0', 'Increment fan speed'),
    ('339', '0', 'dueros_operate_type', 'decrementFanSpeed', '减小风速', '0', 'Decrement fan speed'),
    ('340', '0', 'dueros_operate_type', 'setFanSpeed', '设置风速', '0', 'Set fan speed'),
    ('341', '0', 'dueros_operate_type', 'setGear', '设置档位', '0', 'Set gear'),
    ('342', '0', 'dueros_operate_type', 'setMode', '设置模式', '0', 'Set mode'),
    ('343', '0', 'dueros_operate_type', 'unSetMode', '取消设置的模式', '0', 'Cancel mode'),
    ('344', '0', 'dueros_operate_type', 'timingSetMode', '定时设置模式', '0', 'Timing set mode'),
    ('345', '0', 'dueros_operate_type', 'timingUnsetMode', '定时取消设置的模式', '0', 'Timing unset mode'),
    ('346', '0', 'dueros_operate_type', 'incrementVolume', '调高音量', '0', 'Increment volume'),
    ('347', '0', 'dueros_operate_type', 'decrementVolume', '调低音量', '0', 'Decrement volume'),
    ('348', '0', 'dueros_operate_type', 'setVolume', '设置音量', '0', 'Set volume'),
    ('349', '0', 'dueros_operate_type', 'setVolumeMute', '设置静音状态', '0', 'Mute or unmute'),
    ('350', '0', 'dueros_operate_type', 'decrementTVChannel', '上一个频道', '0', 'Previous TV channel'),
    ('351', '0', 'dueros_operate_type', 'incrementTVChannel', '下一个频道', '0', 'Next TV channel'),
    ('352', '0', 'dueros_operate_type', 'setTVChannel', '设置频道', '0', 'Set TV channel'),
    ('353', '0', 'dueros_operate_type', 'returnTVChannel', '返回上个频道', '0', 'Return to previous TV channel'),
    ('354', '0', 'dueros_operate_type', 'chargeTurnOn', '开始充电', '0', 'Charge turn on'),
    ('355', '0', 'dueros_operate_type', 'chargeTurnOff', '停止充电', '0', 'Charge turn off'),
    ('356', '0', 'dueros_operate_type', 'getTurnOnState', '查询开关状态', '0', 'Get turn on state'),
    ('357', '0', 'dueros_operate_type', 'getOilCapacity', '查询油量', '0', 'Get oil capacity'),
    ('358', '0', 'dueros_operate_type', 'getElectricityCapacity', '查询电量', '0', 'Get electricity capacity'),
    ('359', '0', 'dueros_operate_type', 'setLockState', '上锁/解锁', '0', 'Lock or unlock'),
    ('360', '0', 'dueros_operate_type', 'getLockState', '查询锁状态', '0', 'Get lock state'),
    ('361', '0', 'dueros_operate_type', 'setSuction', '设置吸力', '0', 'Set suction'),
    ('362', '0', 'dueros_operate_type', 'setWaterLevel', '设置水量', '0', 'Set water level'),
    ('363', '0', 'dueros_operate_type', 'setCleaningLocation', '设置清扫位置', '0', 'Set cleaning location'),
    ('364', '0', 'dueros_operate_type', 'setComplexActions', '执行自定义复杂动作', '0', 'Set complex actions'),
    ('365', '0', 'dueros_operate_type', 'setDirection', '设置移动方向', '0', 'Set direction'),
    ('366', '0', 'dueros_operate_type', 'submitPrint', '打印', '0', 'Submit print'),
    ('367', '0', 'dueros_operate_type', 'getAirPM25', '查询PM2.5', '0', 'Get PM2.5 level'),
    ('368', '0', 'dueros_operate_type', 'getAirPM10', '查询PM10', '0', 'Get PM10 level'),
    ('369', '0', 'dueros_operate_type', 'getCO2Quantity', '查询二氧化碳含量', '0', 'Get CO2 level'),
    ('370', '0', 'dueros_operate_type', 'getAirQualityIndex', '查询空气质量', '0', 'Get air quality index'),
    ('371', '0', 'dueros_operate_type', 'getTemperature', '查询温度（当前温度和目标温度）', '0', 'Get temperature'),
    ('372', '0', 'dueros_operate_type', 'getTemperatureReading', '查询当前温度', '0', 'Get temperature reading'),
    ('373', '0', 'dueros_operate_type', 'getTargetTemperature', '查询目标温度', '0', 'Get target temperature'),
    ('374', '0', 'dueros_operate_type', 'getHumidity', '查询湿度', '0', 'Get humidity'),
    ('375', '0', 'dueros_operate_type', 'getTargetHumidity', '查询目标湿度', '0', 'Get target humidity'),
    ('376', '0', 'dueros_operate_type', 'getWaterQuality', '查询水质', '0', 'Get water quality'),
    ('377', '0', 'dueros_operate_type', 'getState', '查询设备所有状态', '0', 'Get state'),
    ('378', '0', 'dueros_operate_type', 'getTimeLeft', '查询剩余时间', '0', 'Get time left'),
    ('379', '0', 'dueros_operate_type', 'getRunningStatus', '查询运行状态', '0', 'Get running status'),
    ('380', '0', 'dueros_operate_type', 'getRunningTime', '查询运行时间', '0', 'Get running time'),
    ('381', '0', 'dueros_operate_type', 'getLocation', '查询设备所在位置', '0', 'Get location'),
    ('382', '0', 'dueros_operate_type', 'setTimer', '设备定时', '0', 'Set timer'),
    ('383', '0', 'dueros_operate_type', 'timingCancel', '取消设备定时', '0', 'Cancel timer'),
    ('384', '0', 'dueros_operate_type', 'reset', '设备复位', '0', 'Reset'),
    ('385', '0', 'dueros_operate_type', 'incrementHeight', '升高高度', '0', 'Increment height'),
    ('386', '0', 'dueros_operate_type', 'decrementHeight', '降低高度', '0', 'Decrement height'),
    ('387', '0', 'dueros_operate_type', 'setSwingAngle', '设置摆风角度', '0', 'Set swing angle'),
    ('388', '0', 'dueros_operate_type', 'getFanSpeed', '查询风速', '0', 'Get fan speed'),
    ('389', '0', 'dueros_operate_type', 'setHumidity', '设置湿度模式', '0', 'Set humidity'),
    ('390', '0', 'dueros_operate_type', 'incrementHumidity', '增大湿度', '0', 'Increment humidity'),
    ('391', '0', 'dueros_operate_type', 'decrementHumidity', '降低湿度', '0', 'Decrement humidity'),
    ('392', '0', 'dueros_operate_type', 'incrementMist', '增大雾量', '0', 'Increment mist'),
    ('393', '0', 'dueros_operate_type', 'decrementMist', '见效雾量', '0', 'Decrement mist'),
    ('394', '0', 'dueros_operate_type', 'setMist', '设置雾量', '0', 'Set mist'),
    ('395', '0', 'dueros_operate_type', 'startUp', '设备启动', '0', 'Start up'),
    ('396', '0', 'dueros_operate_type', 'setFloor', '设置电梯楼层', '0', 'Set floor'),
    ('397', '0', 'dueros_operate_type', 'decrementFloor', '电梯按下', '0', 'Decrement floor'),
    ('398', '0', 'dueros_operate_type', 'incrementFloor', '电梯按上', '0', 'Increment floor'),
    ('399', '0', 'dueros_operate_type', 'incrementSpeed', '增加速度', '0', 'Increment speed'),
    ('400', '0', 'dueros_operate_type', 'decrementSpeed', '降低速度', '0', 'Decrement speed'),
    ('401', '0', 'dueros_operate_type', 'setSpeed', '设置速度', '0', 'Set speed'),
    ('402', '0', 'dueros_operate_type', 'getSpeed', '获取速度', '0', 'Get speed'),
    ('403', '0', 'dueros_operate_type', 'getMotionInfo', '获取跑步信息', '0', 'Get motion info'),
    ('404', '0', 'dueros_operate_type', 'turnOnBurner', '打开灶眼', '0', 'Turn on burner'),
    ('405', '0', 'dueros_operate_type', 'turnOffBurner', '关闭灶眼', '0', 'Turn off burner'),
    ('406', '0', 'dueros_operate_type', 'timingTurnOnBurner', '定时打开灶眼', '0', 'Timing turn on burner'),
    ('407', '0', 'dueros_operate_type', 'timingTurnOffBurner', '定时关闭灶眼', '0', 'Timing turn off burner');

    IF EXISTS (
        SELECT 1 FROM fb_ref_2 s
        LEFT JOIN sys_dict_data p ON p.`dict_type` <=> s.`dict_type` AND p.`dict_value` <=> s.`dict_value`
        WHERE v_tag OR s.required_item = 1
        GROUP BY s.ref_id HAVING COUNT(p.dict_code) <> 1
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S02: missing or duplicate business key';
    END IF;
    IF EXISTS (
        SELECT 1 FROM fb_ref_2 s
        JOIN sys_dict_data p ON p.`dict_type` <=> s.`dict_type` AND p.`dict_value` <=> s.`dict_value`
        LEFT JOIN sys_dict_data old_key ON old_key.dict_code = s.ref_id
        WHERE (v_tag OR s.required_item = 1)
          AND (NOT ((BINARY p.`dict_type` <=> BINARY s.`dict_type`)
               AND (BINARY p.`dict_value` <=> BINARY s.`dict_value`)
               AND (BINARY p.`dict_label` <=> BINARY s.`dict_label`)
               AND (BINARY p.`status` <=> BINARY s.`status`))
               OR (v_tag AND old_key.dict_code IS NOT NULL AND old_key.dict_code <> p.dict_code)
               OR (v_tag AND p.dict_code <> s.ref_id AND p.dict_code IN (1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 100, 101, 102, 103, 104, 105, 106, 107, 108, 109, 110, 111, 112, 113, 114, 116, 117, 118, 119, 120, 122, 123, 124, 127, 128, 129, 130, 131, 132, 133, 134, 135, 136, 137, 138, 139, 140, 141, 142, 143, 144, 145, 146, 147, 148, 149, 150, 151, 152, 153, 154, 155, 156, 157, 158, 159, 160, 161, 162, 163, 164, 165, 166, 169, 170, 171, 172, 173, 174, 175, 176, 177, 178, 179, 180, 181, 182, 183, 184, 185, 186, 187, 188, 198, 199, 201, 230, 231, 232, 233, 234, 235, 237, 238, 239, 240, 241, 242, 243, 247, 248, 249, 250, 251, 252, 253, 254, 255, 256, 257, 258, 259, 260, 261, 262, 263, 264, 265, 266, 267, 268, 269, 270, 271, 272, 273, 274, 275, 276, 277, 278, 279, 280, 281, 282, 283, 284, 285, 286, 287, 288, 289, 290, 291, 292, 293, 294, 295, 296, 297, 298, 299, 300, 301, 302, 303, 304, 305, 306, 307, 308, 309, 310, 311, 312, 313, 314, 315, 316, 317, 318, 319, 320, 321, 322, 323, 324, 325, 326, 327, 328, 329, 330, 331, 332, 333, 334, 335, 336, 337, 338, 339, 340, 341, 342, 343, 344, 345, 346, 347, 348, 349, 350, 351, 352, 353, 354, 355, 356, 357, 358, 359, 360, 361, 362, 363, 364, 365, 366, 367, 368, 369, 370, 371, 372, 373, 374, 375, 376, 377, 378, 379, 380, 381, 382, 383, 384, 385, 386, 387, 388, 389, 390, 391, 392, 393, 394, 395, 396, 397, 398, 399, 400, 401, 402, 403, 404, 405, 406, 407, 408, 749, 750, 751, 752, 753, 754, 755, 756, 757, 767, 768, 769, 770, 771, 772, 773, 774, 775, 776, 777)))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S02: ambiguous key, source, status, ancestor or reused id';
    END IF;
    CREATE TEMPORARY TABLE fb_map_2 (
        id BIGINT PRIMARY KEY, zh_cn VARCHAR(200) NOT NULL, en_us VARCHAR(200) NOT NULL
    ) ENGINE = InnoDB CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
    INSERT INTO fb_map_2 (id, zh_cn, en_us)
    SELECT p.dict_code, s.dict_label, s.en_us
      FROM fb_ref_2 s JOIN sys_dict_data p ON p.`dict_type` <=> s.`dict_type` AND p.`dict_value` <=> s.`dict_value`
     WHERE (v_tag OR s.required_item = 1) AND s.en_us IS NOT NULL;
    DROP TEMPORARY TABLE fb_ref_2;

    -- S03  核对 sys_menu
    CREATE TEMPORARY TABLE fb_ref_3 (
        ref_id BIGINT PRIMARY KEY, required_item TINYINT NOT NULL,
        `parent_id` bigint(20) NULL DEFAULT 0,
        `menu_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `path` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `component` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
        `perms` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
        `query` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
        `menu_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL,
        `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0',
        en_us VARCHAR(200)
    ) ENGINE = InnoDB CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
    INSERT INTO fb_ref_3 (`ref_id`, `required_item`, `parent_id`, `menu_type`, `path`, `component`, `perms`, `query`, `menu_name`, `status`, `en_us`) VALUES
    ('1', '1', '0', 'M', 'system', NULL, '', '', '系统管理', '0', 'system management'),
    ('2', '0', '0', 'M', 'monitor', NULL, '', '', '系统监控', '0', 'System monitoring'),
    ('3', '0', '0', 'M', 'tool', NULL, '', '', '系统工具', '0', 'System Tools'),
    ('100', '1', '1', 'C', 'user', 'system/user/index', 'system:user:list', '', '用户管理', '0', 'user management '),
    ('101', '1', '1', 'C', 'role', 'system/role/index', 'system:role:list', '', '角色管理', '0', 'Role management'),
    ('102', '1', '1', 'C', 'menu', 'system/menu/index', 'system:menu:list', '', '菜单管理', '0', 'Menu management'),
    ('104', '0', '1', 'C', 'post', 'system/post/index', 'system:post:list', '', '岗位管理', '0', 'Job management'),
    ('105', '1', '1', 'C', 'dict', 'system/dict/index', 'system:dict:list', '', '字典管理', '0', 'Dictionary management'),
    ('106', '1', '1', 'C', 'config', 'system/config/index', 'system:config:list', '', '参数设置', '0', 'Parameter settings'),
    ('107', '0', '1', 'C', 'notice', 'system/notice/index', 'system:notice:list', '', '通知公告', '0', 'Notice Announcement'),
    ('108', '0', '1', 'M', 'log', '', '', '', '日志管理', '0', 'Log management'),
    ('109', '0', '2', 'C', 'online', 'monitor/online/index', 'monitor:online:list', '', '在线用户', '0', 'Online users'),
    ('110', '0', '2', 'C', 'job', 'monitor/job/index', 'monitor:job:list', '', '定时任务', '0', 'Scheduled tasks'),
    ('111', '0', '2', 'C', 'druid', 'monitor/druid/index', 'monitor:druid:list', '', '数据监控', '0', 'Data monitoring'),
    ('112', '0', '2', 'C', 'server', 'monitor/server/index', 'monitor:server:list', '', '服务监控', '0', 'Service monitoring'),
    ('113', '0', '2', 'C', 'cache', 'monitor/cache/index', 'monitor:cache:list', '', '缓存监控', '0', 'Cache monitoring'),
    ('114', '0', '3', 'C', 'build', 'tool/build/index', 'tool:build:list', '', '表单构建', '0', 'Form construction'),
    ('115', '0', '3', 'C', 'gen', 'tool/gen/index', 'tool:gen:list', '', '代码生成', '0', 'code generation'),
    ('116', '0', '3', 'C', 'swagger', 'tool/swagger/index', 'tool:swagger:list', '', '系统接口', '0', 'system interface '),
    ('124', '0', '2', 'C', 'cacheList', 'monitor/cache/list', 'monitor:cache:list', '', '缓存列表', '0', 'Cache List'),
    ('500', '0', '108', 'C', 'operlog', 'monitor/operlog/index', 'monitor:operlog:list', '', '操作日志', '0', 'Operation log'),
    ('501', '0', '108', 'C', 'logininfor', 'monitor/logininfor/index', 'monitor:logininfor:list', '', '登录日志', '0', 'Login log'),
    ('1001', '1', '100', 'F', '', '', 'system:user:query', '', '用户查询', '0', 'User query'),
    ('1002', '0', '100', 'F', '', '', 'system:user:add', '', '用户新增', '0', 'User addition'),
    ('1003', '0', '100', 'F', '', '', 'system:user:edit', '', '用户修改', '0', 'User modification'),
    ('1004', '0', '100', 'F', '', '', 'system:user:remove', '', '用户删除', '0', 'User deletion'),
    ('1005', '0', '100', 'F', '', '', 'system:user:export', '', '用户导出', '0', 'User export'),
    ('1006', '0', '100', 'F', '', '', 'system:user:import', '', '用户导入', '0', 'User import'),
    ('1007', '0', '100', 'F', '', '', 'system:user:resetPwd', '', '重置密码', '0', 'reset password '),
    ('1008', '1', '101', 'F', '', '', 'system:role:query', '', '角色查询', '0', 'Role query'),
    ('1009', '0', '101', 'F', '', '', 'system:role:add', '', '角色新增', '0', 'New role addition'),
    ('1010', '0', '101', 'F', '', '', 'system:role:edit', '', '角色修改', '0', 'Role modification'),
    ('1011', '0', '101', 'F', '', '', 'system:role:remove', '', '角色删除', '0', 'Role deletion'),
    ('1012', '0', '101', 'F', '', '', 'system:role:export', '', '角色导出', '0', 'Character export'),
    ('1013', '1', '102', 'F', '', '', 'system:menu:query', '', '菜单查询', '0', 'Menu query'),
    ('1014', '0', '102', 'F', '', '', 'system:menu:add', '', '菜单新增', '0', 'Menu addition'),
    ('1015', '0', '102', 'F', '', '', 'system:menu:edit', '', '菜单修改', '0', 'Menu modification'),
    ('1016', '0', '102', 'F', '', '', 'system:menu:remove', '', '菜单删除', '0', 'Menu deletion'),
    ('1017', '0', '103', 'F', '', '', 'system:dept:query', '', '部门查询', '0', 'Departmental inquiry'),
    ('1018', '0', '103', 'F', '', '', 'system:dept:add', '', '部门新增', '0', 'Department addition'),
    ('1019', '0', '103', 'F', '', '', 'system:dept:edit', '', '部门修改', '0', 'Department modification'),
    ('1020', '0', '103', 'F', '', '', 'system:dept:remove', '', '部门删除', '0', 'Department deletion'),
    ('1021', '0', '104', 'F', '', '', 'system:post:query', '', '岗位查询', '0', 'Job Search'),
    ('1022', '0', '104', 'F', '', '', 'system:post:add', '', '岗位新增', '0', 'Job addition'),
    ('1023', '0', '104', 'F', '', '', 'system:post:edit', '', '岗位修改', '0', 'Position modification'),
    ('1024', '0', '104', 'F', '', '', 'system:post:remove', '', '岗位删除', '0', 'Position deletion'),
    ('1025', '0', '104', 'F', '', '', 'system:post:export', '', '岗位导出', '0', 'Job export'),
    ('1026', '1', '105', 'F', '#', '', 'system:dict:query', '', '字典查询', '0', 'Dictionary query'),
    ('1027', '0', '105', 'F', '#', '', 'system:dict:add', '', '字典新增', '0', 'Dictionary addition'),
    ('1028', '0', '105', 'F', '#', '', 'system:dict:edit', '', '字典修改', '0', 'Dictionary modification'),
    ('1029', '0', '105', 'F', '#', '', 'system:dict:remove', '', '字典删除', '0', 'Dictionary deletion'),
    ('1030', '0', '105', 'F', '#', '', 'system:dict:export', '', '字典导出', '0', 'Dictionary export'),
    ('1031', '1', '106', 'F', '#', '', 'system:config:query', '', '参数查询', '0', 'Parameter query'),
    ('1032', '0', '106', 'F', '#', '', 'system:config:add', '', '参数新增', '0', 'Parameter addition'),
    ('1033', '0', '106', 'F', '#', '', 'system:config:edit', '', '参数修改', '0', 'Parameter modification'),
    ('1034', '0', '106', 'F', '#', '', 'system:config:remove', '', '参数删除', '0', 'Parameter deletion'),
    ('1035', '0', '106', 'F', '#', '', 'system:config:export', '', '参数导出', '0', 'Parameter export'),
    ('1036', '0', '107', 'F', '#', '', 'system:notice:query', '', '公告查询', '0', 'Announcement inquiry'),
    ('1037', '0', '107', 'F', '#', '', 'system:notice:add', '', '公告新增', '0', 'Announcement added'),
    ('1038', '0', '107', 'F', '#', '', 'system:notice:edit', '', '公告修改', '0', 'Announcement modification'),
    ('1039', '0', '107', 'F', '#', '', 'system:notice:remove', '', '公告删除', '0', 'Announcement deletion'),
    ('1040', '0', '500', 'F', '#', '', 'monitor:operlog:query', '', '操作查询', '0', 'Operation query'),
    ('1041', '0', '500', 'F', '#', '', 'monitor:operlog:remove', '', '操作删除', '0', 'Operation deletion'),
    ('1042', '0', '500', 'F', '#', '', 'monitor:operlog:export', '', '日志导出', '0', 'Log export'),
    ('1043', '0', '501', 'F', '#', '', 'monitor:logininfor:query', '', '登录查询', '0', 'Login query'),
    ('1044', '0', '501', 'F', '#', '', 'monitor:logininfor:remove', '', '登录删除', '0', 'Login Delete'),
    ('1045', '0', '501', 'F', '#', '', 'monitor:logininfor:export', '', '日志导出', '0', 'Log export'),
    ('1046', '0', '109', 'F', '#', '', 'monitor:online:query', '', '在线查询', '0', 'Online inquiry'),
    ('1047', '0', '109', 'F', '#', '', 'monitor:online:batchLogout', '', '批量强退', '0', 'Batch forced refunds'),
    ('1048', '0', '109', 'F', '#', '', 'monitor:online:forceLogout', '', '单条强退', '0', 'Single strong refund'),
    ('1049', '0', '110', 'F', '#', '', 'monitor:job:query', '', '任务查询', '0', 'Task query'),
    ('1050', '0', '110', 'F', '#', '', 'monitor:job:add', '', '任务新增', '0', 'Task addition'),
    ('1051', '0', '110', 'F', '#', '', 'monitor:job:edit', '', '任务修改', '0', 'Task modification'),
    ('1052', '0', '110', 'F', '#', '', 'monitor:job:remove', '', '任务删除', '0', 'Task deletion'),
    ('1053', '0', '110', 'F', '#', '', 'monitor:job:changeStatus', '', '状态修改', '0', 'Status modification'),
    ('1054', '0', '110', 'F', '#', '', 'monitor:job:export', '', '任务导出', '0', 'Task export'),
    ('1055', '0', '115', 'F', '#', '', 'tool:gen:query', '', '生成查询', '0', 'Generate query'),
    ('1056', '0', '115', 'F', '#', '', 'tool:gen:edit', '', '生成修改', '0', 'Generate modifications'),
    ('1057', '0', '115', 'F', '#', '', 'tool:gen:remove', '', '生成删除', '0', 'Generate Delete'),
    ('1058', '0', '115', 'F', '#', '', 'tool:gen:import', '', '导入代码', '0', 'Import code'),
    ('1059', '0', '115', 'F', '#', '', 'tool:gen:preview', '', '预览代码', '0', 'Preview code'),
    ('1060', '0', '115', 'F', '#', '', 'tool:gen:code', '', '生成代码', '0', 'Generate code'),
    ('1065', '0', '501', 'F', '#', '', 'monitor:logininfor:unlock', '', '账户解锁', '0', 'Account unlocking'),
    ('2000', '1', '0', 'M', 'iot', NULL, '', NULL, '设备管理', '0', 'device management'),
    ('2001', '1', '2000', 'C', 'category', 'iot/category/index', 'iot:category:list', NULL, '产品分类', '0', 'Product classification'),
    ('2002', '1', '2001', 'F', '#', '', 'iot:category:query', NULL, '产品分类查询', '0', 'Product classification query'),
    ('2003', '0', '2001', 'F', '#', '', 'iot:category:add', NULL, '产品分类新增', '0', 'Product classification added'),
    ('2004', '0', '2001', 'F', '#', '', 'iot:category:edit', NULL, '产品分类修改', '0', 'Product classification modification'),
    ('2005', '0', '2001', 'F', '#', '', 'iot:category:remove', NULL, '产品分类删除', '0', 'Delete product category'),
    ('2006', '0', '2001', 'F', '#', '', 'iot:category:export', NULL, '产品分类导出', '0', 'Product classification export'),
    ('2007', '1', '2000', 'C', 'device', 'iot/device/index', 'iot:device:list', NULL, '设备管理', '0', 'device management'),
    ('2008', '1', '2007', 'F', '#', '', 'iot:device:query', NULL, '设备查询', '0', 'Equipment inquiry'),
    ('2009', '0', '2007', 'F', '#', '', 'iot:device:add', NULL, '设备新增', '0', 'Equipment addition'),
    ('2010', '0', '2007', 'F', '#', '', 'iot:device:edit', NULL, '设备修改', '0', 'Equipment modification'),
    ('2011', '0', '2007', 'F', '#', '', 'iot:device:remove', NULL, '设备删除', '0', 'Device deletion'),
    ('2012', '0', '2007', 'F', '#', '', 'iot:device:export', NULL, '设备导出', '0', 'Device export'),
    ('2019', '0', '2000', 'C', 'group', 'iot/group/index', 'iot:group:list', NULL, '设备分组', '0', 'Equipment grouping'),
    ('2020', '0', '2019', 'F', '#', '', 'iot:group:query', NULL, '设备分组查询', '0', 'Equipment grouping query'),
    ('2021', '0', '2019', 'F', '#', '', 'iot:group:add', NULL, '设备分组新增', '0', 'New equipment grouping'),
    ('2022', '0', '2019', 'F', '#', '', 'iot:group:edit', NULL, '设备分组修改', '0', 'Equipment grouping modification'),
    ('2023', '0', '2019', 'F', '#', '', 'iot:group:remove', NULL, '设备分组删除', '0', 'Device group deletion'),
    ('2024', '0', '2019', 'F', '#', '', 'iot:group:export', NULL, '设备分组导出', '0', 'Equipment group export'),
    ('2043', '1', '2000', 'C', 'product', 'iot/product/index', 'iot:product:list', NULL, '产品管理', '0', 'product management '),
    ('2044', '1', '2043', 'F', '#', '', 'iot:product:query', NULL, '产品查询', '0', 'Product inquiry'),
    ('2045', '0', '2043', 'F', '#', '', 'iot:product:add', NULL, '产品新增', '0', 'Product addition'),
    ('2046', '0', '2043', 'F', '#', '', 'iot:product:edit', NULL, '产品修改', '0', 'Product modification'),
    ('2047', '0', '2043', 'F', '#', '', 'iot:product:remove', NULL, '产品删除', '0', 'Product deletion'),
    ('2048', '0', '2043', 'F', '#', '', 'iot:product:export', NULL, '产品导出', '0', 'Product export'),
    ('2049', '0', '2000', 'C', 'template', 'iot/template/index', 'iot:template:list', NULL, '通用物模型', '0', 'Universal object model'),
    ('2050', '0', '2049', 'F', '#', '', 'iot:template:query', NULL, '通用物模型查询', '0', 'General object model query'),
    ('2051', '0', '2049', 'F', '#', '', 'iot:template:add', NULL, '通用物模型新增', '0', 'Addition of Universal Object Model'),
    ('2052', '0', '2049', 'F', '#', '', 'iot:template:edit', NULL, '通用物模型修改', '0', 'Modification of Universal Object Model'),
    ('2053', '0', '2049', 'F', '#', '', 'iot:template:remove', NULL, '通用物模型删除', '0', 'Universal object model deletion'),
    ('2054', '0', '2049', 'F', '#', '', 'iot:template:export', NULL, '通用物模型导出', '0', 'Export of Universal Object Model'),
    ('2123', '0', '1', 'C', 'newsCategory', 'iot/newsCategory/index', 'iot:newsCategory:list', NULL, '新闻分类', '0', 'News classification'),
    ('2124', '0', '2123', 'F', '#', '', 'iot:newsCategory:query', NULL, '新闻分类查询', '0', 'News classification query'),
    ('2125', '0', '2123', 'F', '#', '', 'iot:newsCategory:add', NULL, '新闻分类新增', '0', 'New news category added'),
    ('2126', '0', '2123', 'F', '#', '', 'iot:newsCategory:edit', NULL, '新闻分类修改', '0', 'News classification modification'),
    ('2127', '0', '2123', 'F', '#', '', 'iot:newsCategory:remove', NULL, '新闻分类删除', '0', 'Delete news category'),
    ('2128', '0', '2123', 'F', '#', '', 'iot:newsCategory:export', NULL, '新闻分类导出', '0', 'Export news categories'),
    ('2129', '0', '1', 'C', 'news', 'iot/news/index', 'iot:news:list', NULL, '新闻资讯', '0', 'News and Information'),
    ('2130', '0', '2129', 'F', '#', '', 'iot:news:query', NULL, '新闻资讯查询', '0', 'News and Information Inquiry'),
    ('2131', '0', '2129', 'F', '#', '', 'iot:news:add', NULL, '新闻资讯新增', '0', 'New news and information added'),
    ('2132', '0', '2129', 'F', '#', '', 'iot:news:edit', NULL, '新闻资讯修改', '0', 'News and Information Modification'),
    ('2133', '0', '2129', 'F', '#', '', 'iot:news:remove', NULL, '新闻资讯删除', '0', 'Delete news and information'),
    ('2134', '0', '2129', 'F', '#', '', 'iot:news:export', NULL, '新闻资讯导出', '0', 'Export news and information'),
    ('2136', '0', '2043', 'F', '#', '', 'iot:authorize:query', NULL, '产品授权码查询', '0', 'Product authorization code query'),
    ('2137', '0', '2043', 'F', '#', '', 'iot:authorize:add', NULL, '产品授权码新增', '0', 'Product authorization code added'),
    ('2138', '0', '2043', 'F', '#', '', 'iot:authorize:edit', NULL, '产品授权码修改', '0', 'Product authorization code modification'),
    ('2139', '0', '2043', 'F', '#', '', 'iot:authorize:remove', NULL, '产品授权码删除', '0', 'Product authorization code deletion'),
    ('2140', '0', '2043', 'F', '#', '', 'iot:authorize:export', NULL, '产品授权码导出', '0', 'Export of Product Authorization Code'),
    ('2141', '0', '1', 'C', 'platform', 'iot/platform/index', 'iot:platform:list', NULL, '三方登录', '0', 'Three party login'),
    ('2148', '0', '2007', 'F', '', NULL, 'iot:device:timer', NULL, '设备定时', '0', 'Equipment timing'),
    ('3031', '0', '0', 'M', 'netty', NULL, '', NULL, 'Netty管理', '0', 'Netty Management'),
    ('3032', '0', '3031', 'C', 'client', 'iot/netty/clients', 'monitor:server:list', NULL, '客户端', '0', 'client'),
    ('3033', '0', '2000', 'F', 'log', 'iot/log/index', 'iot:event:list', NULL, '事件日志', '0', 'Event log'),
    ('3034', '0', '3033', 'F', '#', '', 'iot:event:query', NULL, '事件日志查询', '0', 'Event log query'),
    ('3035', '0', '3033', 'F', '#', '', 'iot:event:add', NULL, '事件日志新增', '0', 'Event log addition'),
    ('3036', '0', '3033', 'F', '#', '', 'iot:event:edit', NULL, '事件日志修改', '0', 'Event log modification'),
    ('3037', '0', '3033', 'F', '#', '', 'iot:event:remove', NULL, '事件日志删除', '0', 'Event log deletion'),
    ('3038', '0', '3033', 'F', '#', '', 'iot:event:export', NULL, '事件日志导出', '0', 'Event log export'),
    ('103', '0', '1', 'C', 'dept', 'system/dept/index', 'system:dept:list', '', '部门管理', '0', 'Department management'),
    ('4', '0', 0, 'M', 'http://fastbee.cn', NULL, '', '', '蜂信物联', '0', 'FastBee'),
    ('2104', '0', 0, 'M', 'http://81.71.97.58:18083/', NULL, '', NULL, 'EMQ管理', '0', 'EMQ management'),
    ('2142', '0', 2142, 'F', '', NULL, 'iot:platform:query', NULL, '平台查询', '0', 'Query platforms'),
    ('2147', '0', 2007, 'F', '', NULL, 'iot:device:share', NULL, '设备分享', '0', 'Share device'),
    ('2149', '0', 3047, 'M', 'https://iot.fastbee.cn/bigScreen', NULL, '', NULL, '大屏展示', '0', 'Dashboard'),
    ('3007', '0', 2000, 'C', 'protocol', 'iot/protocol/index', 'iot:protocol:list', NULL, '协议管理', '0', 'Protocols'),
    ('3008', '0', 3007, 'F', '#', '', 'iot:protocol:query', NULL, '协议查询', '0', 'Query protocols'),
    ('3009', '0', 3007, 'F', '#', '', 'iot:protocol:add', NULL, '协议新增', '0', 'Add protocol'),
    ('3010', '0', 3007, 'F', '#', '', 'iot:protocol:edit', NULL, '协议修改', '0', 'Edit protocol'),
    ('3011', '0', 3007, 'F', '#', '', 'iot:protocol:remove', NULL, '协议删除', '0', 'Delete protocol'),
    ('3012', '0', 3007, 'F', '#', '', 'iot:protocol:export', NULL, '协议导出', '0', 'Export protocols'),
    ('3047', '0', 0, 'M', 'screen', NULL, '', NULL, '数据可视化', '0', 'Data visualization'),
    ('3048', '0', 3031, 'C', 'mqtt', 'iot/netty/mqtt', 'monitor:server:list', NULL, 'Mqtt统计', '0', 'MQTT statistics'),
    ('3050', '0', 0, 'M', 'ruleengine', NULL, NULL, NULL, '规则引擎', '0', 'Rule engine'),
    ('3051', '0', 3050, 'C', 'script', 'iot/scene/script', 'iot:script:list', NULL, '规则脚本', '0', 'Rule scripts'),
    ('3052', '0', 3051, 'F', '', NULL, 'iot:script:query', NULL, '规则脚本查询', '0', 'Query scripts'),
    ('3053', '0', 3051, 'F', '', NULL, 'iot:script:add', NULL, '规则脚本新增', '0', 'Add script'),
    ('3054', '0', 3051, 'F', '', NULL, 'iot:script:edit', NULL, '规则脚本修改', '0', 'Edit script'),
    ('3056', '0', 3051, 'F', '', NULL, 'iot:script:export', NULL, '规则脚本导出', '0', 'Export scripts'),
    ('3057', '0', 3051, 'F', '', NULL, 'iot:script:remove', NULL, '规则脚本删除', '0', 'Delete scripts'),
    ('3058', '0', 0, 'M', 'video', NULL, NULL, NULL, '视频中心', '0', 'Video center'),
    ('3059', '0', 3058, 'C', 'sip', 'iot/sip/index', 'iot:video:list', NULL, '通道管理', '0', 'Channels'),
    ('3060', '0', 3058, 'C', 'mediaServer', 'iot/sip/mediaServer', NULL, NULL, '视频配置', '0', 'Video settings'),
    ('3061', '0', 3050, 'C', 'alert', 'iot/alert/index', 'iot:alert:list', NULL, '告警配置', '0', 'Alert settings');

    -- 重跑时按实际目录定位 2.1 根节点，其他菜单仍按原父链核对。
    IF v_iot <> 0 THEN
        UPDATE fb_ref_3 SET parent_id = v_iot WHERE parent_id = 0 AND path NOT IN ('video', 'screen');
    END IF;

    -- 新装菜单的主键由本库产生，先解析参考父节点，再核实每个子节点的实际父链。
    IF v_fresh THEN
        CREATE TEMPORARY TABLE fb_fresh_menu (ref_id BIGINT PRIMARY KEY, actual_id BIGINT NOT NULL UNIQUE);
        INSERT INTO fb_fresh_menu (ref_id, actual_id)
        SELECT s.ref_id, p.menu_id FROM fb_ref_3 s JOIN sys_menu p
          ON p.menu_type = s.menu_type AND p.path = s.path AND p.component <=> s.component
             AND p.perms = s.perms AND p.menu_name = s.menu_name
         WHERE s.required_item = 1;
        IF ROW_COUNT() <> 18 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S03: incomplete 3.0.0 installation catalog';
        END IF;
        UPDATE fb_ref_3 s JOIN fb_fresh_menu p ON s.parent_id = p.ref_id
           SET s.parent_id = p.actual_id WHERE s.required_item = 1;
        DROP TEMPORARY TABLE fb_fresh_menu;
    END IF;

    IF EXISTS (
        SELECT 1 FROM fb_ref_3 s
        LEFT JOIN sys_menu p ON p.`parent_id` <=> s.`parent_id` AND p.`menu_type` <=> s.`menu_type` AND p.`path` <=> s.`path` AND p.`component` <=> s.`component` AND p.`perms` <=> s.`perms` AND p.`query` <=> s.`query`
        WHERE v_tag OR s.required_item = 1
        GROUP BY s.ref_id HAVING COUNT(p.menu_id) <> 1
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S03: missing or duplicate business key';
    END IF;
    IF EXISTS (
        SELECT 1 FROM fb_ref_3 s
        JOIN sys_menu p ON p.`parent_id` <=> s.`parent_id` AND p.`menu_type` <=> s.`menu_type` AND p.`path` <=> s.`path` AND p.`component` <=> s.`component` AND p.`perms` <=> s.`perms` AND p.`query` <=> s.`query`
        LEFT JOIN sys_menu old_key ON old_key.menu_id = s.ref_id
        WHERE (v_tag OR s.required_item = 1)
          AND (NOT ((BINARY p.`parent_id` <=> BINARY s.`parent_id`)
               AND (BINARY p.`menu_type` <=> BINARY s.`menu_type`)
               AND (BINARY p.`path` <=> BINARY s.`path`)
               AND (BINARY p.`component` <=> BINARY s.`component`)
               AND (BINARY p.`perms` <=> BINARY s.`perms`)
               AND (BINARY p.`query` <=> BINARY s.`query`)
               AND (BINARY p.`menu_name` <=> BINARY s.`menu_name`)
               AND (BINARY p.`status` <=> BINARY s.`status`))
               OR (v_tag AND old_key.menu_id IS NOT NULL AND old_key.menu_id <> p.menu_id) OR (NOT v_fresh AND p.menu_id <> s.ref_id))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S03: ambiguous key, source, status, ancestor or reused id';
    END IF;
    CREATE TEMPORARY TABLE fb_map_3 (
        id BIGINT PRIMARY KEY, zh_cn VARCHAR(200) NOT NULL, en_us VARCHAR(200) NOT NULL
    ) ENGINE = InnoDB CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
    INSERT INTO fb_map_3 (id, zh_cn, en_us)
    SELECT p.menu_id, s.menu_name, s.en_us
      FROM fb_ref_3 s JOIN sys_menu p ON p.`parent_id` <=> s.`parent_id` AND p.`menu_type` <=> s.`menu_type` AND p.`path` <=> s.`path` AND p.`component` <=> s.`component` AND p.`perms` <=> s.`perms` AND p.`query` <=> s.`query`
     WHERE (v_tag OR s.required_item = 1) AND s.en_us IS NOT NULL;
    DROP TEMPORARY TABLE fb_ref_3;

    -- 维护版和已完成库保留既有语言、时区、偏好及译文，缺少的内置译文随目录事务补齐。
    IF NOT v_tag OR v_done THEN
        IF EXISTS (SELECT 1 FROM app_language
               WHERE language IS NULL OR TRIM(language) = ''
                  OR (LOWER(TRIM(language)) IN ('zh-cn','en-us') AND BINARY language NOT IN ('zh-CN','en-US')))
           OR EXISTS (SELECT 1 FROM app_language GROUP BY LOWER(TRIM(language)) HAVING COUNT(*) > 1)
           OR (SELECT COUNT(*) FROM app_language WHERE BINARY language IN ('zh-CN','en-US')) <> 2 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'L01/L02: missing or ambiguous language codes';
        END IF;
        IF EXISTS (
            SELECT 1 FROM fb_map_1 m JOIN sys_dict_type_translate t ON t.id = m.id
             WHERE NOT (BINARY t.zh_cn <=> BINARY m.zh_cn) OR NOT (BINARY t.en_us <=> BINARY m.en_us)
        ) OR EXISTS (
            SELECT 1 FROM sys_dict_type_translate t LEFT JOIN sys_dict_type p ON p.dict_id = t.id WHERE p.dict_id IS NULL
        ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S01: missing, orphaned or conflicting translation';
        END IF;
        IF EXISTS (
            SELECT 1 FROM fb_map_2 m JOIN sys_dict_data_translate t ON t.id = m.id
             WHERE NOT (BINARY t.zh_cn <=> BINARY m.zh_cn) OR NOT (BINARY t.en_us <=> BINARY m.en_us)
        ) OR EXISTS (
            SELECT 1 FROM sys_dict_data_translate t LEFT JOIN sys_dict_data p ON p.dict_code = t.id WHERE p.dict_code IS NULL
        ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S02: missing, orphaned or conflicting translation';
        END IF;
        IF EXISTS (
            SELECT 1 FROM fb_map_3 m JOIN sys_menu_translate t ON t.id = m.id
             WHERE NOT (BINARY t.zh_cn <=> BINARY m.zh_cn) OR NOT (BINARY t.en_us <=> BINARY m.en_us)
        ) OR EXISTS (
            SELECT 1 FROM sys_menu_translate t LEFT JOIN sys_menu p ON p.menu_id = t.id WHERE p.menu_id IS NULL
        ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S03: missing, orphaned or conflicting translation';
        END IF;
    END IF;

    IF v_tag AND NOT v_done THEN
        -- 只在完整标签前态建立会话内快照。保留日志的全部列，不按编号检索或补造归属。
        -- 主键逐一校验，临时表不作为恢复介质。禁止导出结果值。

        CREATE TEMPORARY TABLE fb_keep_d09 ENGINE = InnoDB AS
        SELECT `log_id`, `identity`, `model_name`, `log_type`, `log_value`, `device_id`, `device_name`, `serial_number`, `is_monitor`, `mode`, `user_id`, `user_name`, `tenant_id`, `tenant_name`, `create_by`, `create_time`, `remark` FROM iot_device_log;

        CREATE TEMPORARY TABLE fb_keep_d10 ENGINE = InnoDB AS
        SELECT `log_id`, `identity`, `model_name`, `log_type`, `log_value`, `device_id`, `device_name`, `serial_number`, `is_monitor`, `mode`, `user_id`, `user_name`, `tenant_id`, `tenant_name`, `create_by`, `create_time`, `remark` FROM iot_event_log;

        CREATE TEMPORARY TABLE fb_keep_d11 ENGINE = InnoDB AS
        SELECT `id`, `product_id`, `product_name`, `enabled`, `isdefault`, `seniorSdp`, `domain`, `server_sipid`, `ip`, `port`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`, `remark` FROM sip_config;

        CREATE TEMPORARY TABLE fb_keep_d12 ENGINE = InnoDB AS
        SELECT `device_id`, `product_id`, `product_name`, `device_sip_id`, `device_name`, `manufacturer`, `model`, `firmware`, `transport`, `streamMode`, `online`, `registerTime`, `lastConnectTime`, `active_time`, `ip`, `port`, `hostAddress`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`, `remark` FROM sip_device;

        CREATE TEMPORARY TABLE fb_keep_d13 ENGINE = InnoDB AS
        SELECT `id`, `tenant_id`, `tenant_name`, `product_id`, `product_name`, `user_id`, `user_name`, `device_sip_id`, `channel_sip_id`, `channel_name`, `register_time`, `device_type`, `channel_type`, `cityCode`, `civilCode`, `manufacture`, `model`, `owner`, `block`, `address`, `parentId`, `ipAddress`, `port`, `PTZType`, `PTZTypeText`, `status`, `longitude`, `latitude`, `streamId`, `subCount`, `parental`, `hasAudio`, `del_flag`, `create_by`, `create_time`, `update_by`, `update_time`, `remark` FROM sip_device_channel;

-- D01  仅正式标签缺少此表。
CREATE TABLE `app_language` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `language` varchar(20) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '语言',
  `country` varchar(20) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '国家',
  `time_zone` varchar(20) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '时区',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `lang_name` varchar(20) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '语言名称',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_unicode_ci COMMENT = 'app语言';

-- D02  仅正式标签缺少此表。
CREATE TABLE `app_preferences` (
                                    `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键id',
                                    `user_id` bigint(20) NULL DEFAULT NULL COMMENT '用户',
                                    `language` varchar(20) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '语言',
                                    `time_zone` varchar(20) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '时区',
                                    `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '创建者',
                                    `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
                                    `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '更新者',
                                    `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
                                    `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
                                    PRIMARY KEY (`id`) USING BTREE,
                                    UNIQUE INDEX `PRIAMRK_USER_LANG`(`user_id`, `language`) USING BTREE COMMENT '用户语言唯一'
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_unicode_ci COMMENT = 'APP用户偏好设置';

-- D03  仅正式标签缺少此表。
CREATE TABLE `iot_things_model_template_translate` (
  `id` bigint(20) NOT NULL COMMENT 'ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en_US',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '物模型模板翻译表';

-- D04  仅正式标签缺少此表。
CREATE TABLE `iot_things_model_translate` (
  `id` bigint(20) NOT NULL COMMENT 'ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en_US',
  `product_id` bigint(20) NULL DEFAULT NULL COMMENT '产品ID',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '物模型翻译表';

-- D05  仅正式标签缺少此表。
CREATE TABLE `sys_dict_data_translate` (
  `id` bigint(20) NOT NULL COMMENT 'ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en_US',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '字典数据翻译表';

-- D06  仅正式标签缺少此表。
CREATE TABLE `sys_dict_type_translate` (
  `id` bigint(20) NOT NULL COMMENT 'ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en_US',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '字典类型翻译表';

-- D07  仅正式标签缺少此表。
CREATE TABLE `sys_menu_translate` (
  `id` bigint(20) NOT NULL COMMENT '菜单ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN菜单名称',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en菜单名称',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '菜单名称翻译表';

        -- D08  新增生成器数据名
        ALTER TABLE `gen_table`
            ADD COLUMN `data_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '数据源名称' AFTER `table_name`;

        -- D09  设备日志
        ALTER TABLE `iot_device_log`
            CHANGE COLUMN `identity` `identify` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '标识符';

        IF (SELECT COUNT(*) FROM fb_keep_d09) <> (SELECT COUNT(*) FROM iot_device_log) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D09: row count changed';
        END IF;
        IF EXISTS (
                SELECT 1 FROM fb_keep_d09 a LEFT JOIN iot_device_log b ON a.`log_id` = b.`log_id`
                 WHERE b.`log_id` IS NULL
                    OR NOT (BINARY a.`log_id` <=> BINARY b.`log_id`)
                    OR NOT (BINARY a.`identity` <=> BINARY b.`identify`)
                    OR NOT (BINARY a.`model_name` <=> BINARY b.`model_name`)
                    OR NOT (BINARY a.`log_type` <=> BINARY b.`log_type`)
                    OR NOT (BINARY a.`log_value` <=> BINARY b.`log_value`)
                    OR NOT (BINARY a.`device_id` <=> BINARY b.`device_id`)
                    OR NOT (BINARY a.`device_name` <=> BINARY b.`device_name`)
                    OR NOT (BINARY a.`serial_number` <=> BINARY b.`serial_number`)
                    OR NOT (BINARY a.`is_monitor` <=> BINARY b.`is_monitor`)
                    OR NOT (BINARY a.`mode` <=> BINARY b.`mode`)
                    OR NOT (BINARY a.`user_id` <=> BINARY b.`user_id`)
                    OR NOT (BINARY a.`user_name` <=> BINARY b.`user_name`)
                    OR NOT (BINARY a.`tenant_id` <=> BINARY b.`tenant_id`)
                    OR NOT (BINARY a.`tenant_name` <=> BINARY b.`tenant_name`)
                    OR NOT (BINARY a.`create_by` <=> BINARY b.`create_by`)
                    OR NOT (BINARY a.`create_time` <=> BINARY b.`create_time`)
                    OR NOT (BINARY a.`remark` <=> BINARY b.`remark`)
           ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D09: row, key or value changed; stop and reconcile';
        END IF;
        DROP TEMPORARY TABLE fb_keep_d09;

        -- D10  历史事件只更名，不按设备或用户回填
        ALTER TABLE `iot_event_log`
            CHANGE COLUMN `identity` `identify` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '标识符';

        IF (SELECT COUNT(*) FROM fb_keep_d10) <> (SELECT COUNT(*) FROM iot_event_log) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: row count changed';
        END IF;
        IF EXISTS (
                SELECT 1 FROM fb_keep_d10 a LEFT JOIN iot_event_log b ON a.`log_id` = b.`log_id`
                 WHERE b.`log_id` IS NULL
                    OR NOT (BINARY a.`log_id` <=> BINARY b.`log_id`)
                    OR NOT (BINARY a.`identity` <=> BINARY b.`identify`)
                    OR NOT (BINARY a.`model_name` <=> BINARY b.`model_name`)
                    OR NOT (BINARY a.`log_type` <=> BINARY b.`log_type`)
                    OR NOT (BINARY a.`log_value` <=> BINARY b.`log_value`)
                    OR NOT (BINARY a.`device_id` <=> BINARY b.`device_id`)
                    OR NOT (BINARY a.`device_name` <=> BINARY b.`device_name`)
                    OR NOT (BINARY a.`serial_number` <=> BINARY b.`serial_number`)
                    OR NOT (BINARY a.`is_monitor` <=> BINARY b.`is_monitor`)
                    OR NOT (BINARY a.`mode` <=> BINARY b.`mode`)
                    OR NOT (BINARY a.`user_id` <=> BINARY b.`user_id`)
                    OR NOT (BINARY a.`user_name` <=> BINARY b.`user_name`)
                    OR NOT (BINARY a.`tenant_id` <=> BINARY b.`tenant_id`)
                    OR NOT (BINARY a.`tenant_name` <=> BINARY b.`tenant_name`)
                    OR NOT (BINARY a.`create_by` <=> BINARY b.`create_by`)
                    OR NOT (BINARY a.`create_time` <=> BINARY b.`create_time`)
                    OR NOT (BINARY a.`remark` <=> BINARY b.`remark`)
           ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: row, key or value changed; stop and reconcile';
        END IF;
        DROP TEMPORARY TABLE fb_keep_d10;

        -- D11  SIP 域
        ALTER TABLE `sip_config`
            CHANGE COLUMN `domain` `domain_alias` varchar(10) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '服务器域';

        IF (SELECT COUNT(*) FROM fb_keep_d11) <> (SELECT COUNT(*) FROM sip_config) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: row count changed';
        END IF;
        IF EXISTS (
                SELECT 1 FROM fb_keep_d11 a LEFT JOIN sip_config b ON a.`id` = b.`id`
                 WHERE b.`id` IS NULL
                    OR NOT (BINARY a.`id` <=> BINARY b.`id`)
                    OR NOT (BINARY a.`product_id` <=> BINARY b.`product_id`)
                    OR NOT (BINARY a.`product_name` <=> BINARY b.`product_name`)
                    OR NOT (BINARY a.`enabled` <=> BINARY b.`enabled`)
                    OR NOT (BINARY a.`isdefault` <=> BINARY b.`isdefault`)
                    OR NOT (BINARY a.`seniorSdp` <=> BINARY b.`seniorSdp`)
                    OR NOT (BINARY a.`domain` <=> BINARY b.`domain_alias`)
                    OR NOT (BINARY a.`server_sipid` <=> BINARY b.`server_sipid`)
                    OR NOT (BINARY a.`ip` <=> BINARY b.`ip`)
                    OR NOT (BINARY a.`port` <=> BINARY b.`port`)
                    OR NOT (BINARY a.`del_flag` <=> BINARY b.`del_flag`)
                    OR NOT (BINARY a.`create_by` <=> BINARY b.`create_by`)
                    OR NOT (BINARY a.`create_time` <=> BINARY b.`create_time`)
                    OR NOT (BINARY a.`update_by` <=> BINARY b.`update_by`)
                    OR NOT (BINARY a.`update_time` <=> BINARY b.`update_time`)
                    OR NOT (BINARY a.`remark` <=> BINARY b.`remark`)
           ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: row, key or value changed; stop and reconcile';
        END IF;
        DROP TEMPORARY TABLE fb_keep_d11;

        -- D12  设备四列同批更名
        ALTER TABLE `sip_device`
            CHANGE COLUMN `streamMode` `stream_mode` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT 'UDP' COMMENT '流模式',
            CHANGE COLUMN `registerTime` `register_time` datetime NOT NULL COMMENT '注册时间',
            CHANGE COLUMN `lastConnectTime` `last_connect_time` datetime NULL DEFAULT NULL COMMENT '最后上线时间',
            CHANGE COLUMN `hostAddress` `host_address` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '设备地址';

        IF (SELECT COUNT(*) FROM fb_keep_d12) <> (SELECT COUNT(*) FROM sip_device) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D12: row count changed';
        END IF;
        IF EXISTS (
                SELECT 1 FROM fb_keep_d12 a LEFT JOIN sip_device b ON a.`device_id` = b.`device_id`
                 WHERE b.`device_id` IS NULL
                    OR NOT (BINARY a.`device_id` <=> BINARY b.`device_id`)
                    OR NOT (BINARY a.`product_id` <=> BINARY b.`product_id`)
                    OR NOT (BINARY a.`product_name` <=> BINARY b.`product_name`)
                    OR NOT (BINARY a.`device_sip_id` <=> BINARY b.`device_sip_id`)
                    OR NOT (BINARY a.`device_name` <=> BINARY b.`device_name`)
                    OR NOT (BINARY a.`manufacturer` <=> BINARY b.`manufacturer`)
                    OR NOT (BINARY a.`model` <=> BINARY b.`model`)
                    OR NOT (BINARY a.`firmware` <=> BINARY b.`firmware`)
                    OR NOT (BINARY a.`transport` <=> BINARY b.`transport`)
                    OR NOT (BINARY a.`streamMode` <=> BINARY b.`stream_mode`)
                    OR NOT (BINARY a.`online` <=> BINARY b.`online`)
                    OR NOT (BINARY a.`registerTime` <=> BINARY b.`register_time`)
                    OR NOT (BINARY a.`lastConnectTime` <=> BINARY b.`last_connect_time`)
                    OR NOT (BINARY a.`active_time` <=> BINARY b.`active_time`)
                    OR NOT (BINARY a.`ip` <=> BINARY b.`ip`)
                    OR NOT (BINARY a.`port` <=> BINARY b.`port`)
                    OR NOT (BINARY a.`hostAddress` <=> BINARY b.`host_address`)
                    OR NOT (BINARY a.`del_flag` <=> BINARY b.`del_flag`)
                    OR NOT (BINARY a.`create_by` <=> BINARY b.`create_by`)
                    OR NOT (BINARY a.`create_time` <=> BINARY b.`create_time`)
                    OR NOT (BINARY a.`update_by` <=> BINARY b.`update_by`)
                    OR NOT (BINARY a.`update_time` <=> BINARY b.`update_time`)
                    OR NOT (BINARY a.`remark` <=> BINARY b.`remark`)
           ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D12: row, key or value changed; stop and reconcile';
        END IF;
        DROP TEMPORARY TABLE fb_keep_d12;

        -- D13  通道九列同批更名，保留历史租户默认定义
        ALTER TABLE `sip_device_channel`
            CHANGE COLUMN `cityCode` `city_code` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '城市编码',
            CHANGE COLUMN `civilCode` `civil_code` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '行政区域',
            CHANGE COLUMN `parentId` `parent_id` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '父级id',
            CHANGE COLUMN `ipAddress` `ip_address` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '设备入网IP',
            CHANGE COLUMN `PTZType` `ptz_type` bigint(20) NOT NULL DEFAULT 0 COMMENT 'PTZ类型',
            CHANGE COLUMN `PTZTypeText` `ptz_type_text` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT 'PTZ类型描述字符串',
            CHANGE COLUMN `streamId` `stream_id` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '流媒体ID',
            CHANGE COLUMN `subCount` `sub_count` bigint(20) NOT NULL DEFAULT 0 COMMENT '子设备数',
            CHANGE COLUMN `hasAudio` `has_audio` tinyint(1) NOT NULL DEFAULT 1 COMMENT '是否含有音频（1-有, 0-没有）';

        IF (SELECT COUNT(*) FROM fb_keep_d13) <> (SELECT COUNT(*) FROM sip_device_channel) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D13: row count changed';
        END IF;
        IF EXISTS (
                SELECT 1 FROM fb_keep_d13 a LEFT JOIN sip_device_channel b ON a.`id` = b.`id` AND a.`device_sip_id` = b.`device_sip_id`
                 WHERE b.`id` IS NULL
                    OR NOT (BINARY a.`id` <=> BINARY b.`id`)
                    OR NOT (BINARY a.`tenant_id` <=> BINARY b.`tenant_id`)
                    OR NOT (BINARY a.`tenant_name` <=> BINARY b.`tenant_name`)
                    OR NOT (BINARY a.`product_id` <=> BINARY b.`product_id`)
                    OR NOT (BINARY a.`product_name` <=> BINARY b.`product_name`)
                    OR NOT (BINARY a.`user_id` <=> BINARY b.`user_id`)
                    OR NOT (BINARY a.`user_name` <=> BINARY b.`user_name`)
                    OR NOT (BINARY a.`device_sip_id` <=> BINARY b.`device_sip_id`)
                    OR NOT (BINARY a.`channel_sip_id` <=> BINARY b.`channel_sip_id`)
                    OR NOT (BINARY a.`channel_name` <=> BINARY b.`channel_name`)
                    OR NOT (BINARY a.`register_time` <=> BINARY b.`register_time`)
                    OR NOT (BINARY a.`device_type` <=> BINARY b.`device_type`)
                    OR NOT (BINARY a.`channel_type` <=> BINARY b.`channel_type`)
                    OR NOT (BINARY a.`cityCode` <=> BINARY b.`city_code`)
                    OR NOT (BINARY a.`civilCode` <=> BINARY b.`civil_code`)
                    OR NOT (BINARY a.`manufacture` <=> BINARY b.`manufacture`)
                    OR NOT (BINARY a.`model` <=> BINARY b.`model`)
                    OR NOT (BINARY a.`owner` <=> BINARY b.`owner`)
                    OR NOT (BINARY a.`block` <=> BINARY b.`block`)
                    OR NOT (BINARY a.`address` <=> BINARY b.`address`)
                    OR NOT (BINARY a.`parentId` <=> BINARY b.`parent_id`)
                    OR NOT (BINARY a.`ipAddress` <=> BINARY b.`ip_address`)
                    OR NOT (BINARY a.`port` <=> BINARY b.`port`)
                    OR NOT (BINARY a.`PTZType` <=> BINARY b.`ptz_type`)
                    OR NOT (BINARY a.`PTZTypeText` <=> BINARY b.`ptz_type_text`)
                    OR NOT (BINARY a.`status` <=> BINARY b.`status`)
                    OR NOT (BINARY a.`longitude` <=> BINARY b.`longitude`)
                    OR NOT (BINARY a.`latitude` <=> BINARY b.`latitude`)
                    OR NOT (BINARY a.`streamId` <=> BINARY b.`stream_id`)
                    OR NOT (BINARY a.`subCount` <=> BINARY b.`sub_count`)
                    OR NOT (BINARY a.`parental` <=> BINARY b.`parental`)
                    OR NOT (BINARY a.`hasAudio` <=> BINARY b.`has_audio`)
                    OR NOT (BINARY a.`del_flag` <=> BINARY b.`del_flag`)
                    OR NOT (BINARY a.`create_by` <=> BINARY b.`create_by`)
                    OR NOT (BINARY a.`create_time` <=> BINARY b.`create_time`)
                    OR NOT (BINARY a.`update_by` <=> BINARY b.`update_by`)
                    OR NOT (BINARY a.`update_time` <=> BINARY b.`update_time`)
                    OR NOT (BINARY a.`remark` <=> BINARY b.`remark`)
           ) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D13: row, key or value changed; stop and reconcile';
        END IF;
        DROP TEMPORARY TABLE fb_keep_d13;

        -- D14  新增耗时和三个索引，历史零值不代表实测耗时
        ALTER TABLE `sys_oper_log`
            ADD COLUMN `cost_time` bigint(20) NULL DEFAULT 0 COMMENT '消耗时间' AFTER `oper_time`,
            ADD INDEX `idx_sys_oper_log_bt`(`business_type`) USING BTREE,
            ADD INDEX `idx_sys_oper_log_s`(`status`) USING BTREE,
            ADD INDEX `idx_sys_oper_log_ot`(`oper_time`) USING BTREE;

    END IF;

    -- T01 在此停止租户定义变更。标签仍保留原默认 1，维护版无默认，不执行补数或改默认。
    -- 未取得所有写入方、历史归属与遗漏租户行为的验证证据前禁止切换。
    IF NOT v_done THEN
-- A01 普通存量用户保持 N 和空修订。禁止从密码、用户名或角色反推阶段。
ALTER TABLE `sys_user`
  ADD COLUMN `bootstrap_phase` char(1) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'N' AFTER `remark`,
  ADD COLUMN `bootstrap_revision` tinyint unsigned NULL DEFAULT NULL AFTER `bootstrap_phase`;

    -- X01 仅为外置日志预留同库待投递记录。该表不表示外置服务已经接通。
    IF v_external THEN
CREATE TABLE `iot_sip_online_outbox` (
  `delivery_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `destination` varchar(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  `phase` char(1) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'P',
  `ticket` varchar(36) CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL,
  `device_id` bigint(20) NOT NULL,
  `device_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL,
  `serial_number` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL,
  `user_id` bigint(20) NOT NULL,
  `user_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL,
  `tenant_id` bigint(20) NOT NULL,
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL,
  `occurred_at` datetime(3) NOT NULL,
  PRIMARY KEY (`delivery_id`) USING BTREE,
  UNIQUE INDEX `uk_sip_ticket`(`ticket`) USING BTREE,
  INDEX `idx_sip_pending`(`destination`,`phase`,`delivery_id`) USING BTREE,
  INDEX `idx_sip_pending_device`(`destination`,`phase`,`device_id`,`delivery_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci;
    END IF;
        CALL fb300_guards('install', TRUE, v_external);
        CALL fb300_check_shape(v_tag, TRUE, v_external);
        IF EXISTS (SELECT 1 FROM sys_user WHERE bootstrap_phase <> 'N' OR bootstrap_revision IS NOT NULL) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'A01: unexpected bootstrap migration';
        END IF;
    END IF;

    IF NOT v_has_ai THEN
        CALL fb300_ai('create');
        CALL fb300_check_shape(v_tag, TRUE, v_external);
    END IF;
    START TRANSACTION;
    IF v_tag AND NOT v_done THEN
        -- L01 / L02 只有完整标签新建的目录可写，目标表必须仍为空。
        IF EXISTS (SELECT 1 FROM app_language) OR EXISTS (SELECT 1 FROM sys_dict_type_translate)
           OR EXISTS (SELECT 1 FROM sys_dict_data_translate) OR EXISTS (SELECT 1 FROM sys_menu_translate) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unexpected catalog rows after DDL';
        END IF;
        INSERT INTO `app_language` (`language`, `lang_name`, `country`, `time_zone`) VALUES
        ('zh-CN', '简体中文', '中国', NULL),
        ('en-US', 'English', '欧美', 'UTC');
        IF ROW_COUNT() <> 2 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'L01/L02: unexpected language delta';
        END IF;

    END IF;

    -- S01  只写本次核定缺集，禁止覆盖。
    SELECT COUNT(*) INTO v_delta FROM fb_map_1 m
      LEFT JOIN sys_dict_type_translate t ON t.id = m.id WHERE t.id IS NULL;
    INSERT INTO sys_dict_type_translate (id, zh_cn, en_us)
    SELECT m.id, m.zh_cn, m.en_us FROM fb_map_1 m
      LEFT JOIN sys_dict_type_translate t ON t.id = m.id WHERE t.id IS NULL;
    IF ROW_COUNT() <> v_delta THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S01: unexpected translation delta';
    END IF;
    IF v_delta > 0 THEN SET v_catalog_changed = TRUE; END IF;

    -- S02  只写本次核定缺集，禁止覆盖。
    SELECT COUNT(*) INTO v_delta FROM fb_map_2 m
      LEFT JOIN sys_dict_data_translate t ON t.id = m.id WHERE t.id IS NULL;
    INSERT INTO sys_dict_data_translate (id, zh_cn, en_us)
    SELECT m.id, m.zh_cn, m.en_us FROM fb_map_2 m
      LEFT JOIN sys_dict_data_translate t ON t.id = m.id WHERE t.id IS NULL;
    IF ROW_COUNT() <> v_delta THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S02: unexpected translation delta';
    END IF;
    IF v_delta > 0 THEN SET v_catalog_changed = TRUE; END IF;

    -- S03  只写本次核定缺集，禁止覆盖。
    SELECT COUNT(*) INTO v_delta FROM fb_map_3 m
      LEFT JOIN sys_menu_translate t ON t.id = m.id WHERE t.id IS NULL;
    INSERT INTO sys_menu_translate (id, zh_cn, en_us)
    SELECT m.id, m.zh_cn, m.en_us FROM fb_map_3 m
      LEFT JOIN sys_menu_translate t ON t.id = m.id WHERE t.id IS NULL;
    IF ROW_COUNT() <> v_delta THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S03: unexpected translation delta';
    END IF;
    IF v_delta > 0 THEN SET v_catalog_changed = TRUE; END IF;

    IF EXISTS (SELECT 1 FROM app_language
           WHERE language IS NULL OR TRIM(language) = ''
              OR (LOWER(TRIM(language)) IN ('zh-cn','en-us') AND BINARY language NOT IN ('zh-CN','en-US')))
       OR EXISTS (SELECT 1 FROM app_language GROUP BY LOWER(TRIM(language)) HAVING COUNT(*) > 1)
       OR (SELECT COUNT(*) FROM app_language WHERE BINARY language IN ('zh-CN','en-US')) <> 2 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'L01/L02: missing or ambiguous language codes';
    END IF;
    IF EXISTS (
        SELECT 1 FROM fb_map_1 m LEFT JOIN sys_dict_type_translate t ON t.id = m.id
         WHERE t.id IS NULL OR NOT (BINARY t.zh_cn <=> BINARY m.zh_cn) OR NOT (BINARY t.en_us <=> BINARY m.en_us)
    ) OR EXISTS (
        SELECT 1 FROM sys_dict_type_translate t LEFT JOIN sys_dict_type p ON p.dict_id = t.id WHERE p.dict_id IS NULL
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S01: missing, orphaned or conflicting translation';
    END IF;
    IF EXISTS (
        SELECT 1 FROM fb_map_2 m LEFT JOIN sys_dict_data_translate t ON t.id = m.id
         WHERE t.id IS NULL OR NOT (BINARY t.zh_cn <=> BINARY m.zh_cn) OR NOT (BINARY t.en_us <=> BINARY m.en_us)
    ) OR EXISTS (
        SELECT 1 FROM sys_dict_data_translate t LEFT JOIN sys_dict_data p ON p.dict_code = t.id WHERE p.dict_code IS NULL
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S02: missing, orphaned or conflicting translation';
    END IF;
    IF EXISTS (
        SELECT 1 FROM fb_map_3 m LEFT JOIN sys_menu_translate t ON t.id = m.id
         WHERE t.id IS NULL OR NOT (BINARY t.zh_cn <=> BINARY m.zh_cn) OR NOT (BINARY t.en_us <=> BINARY m.en_us)
    ) OR EXISTS (
        SELECT 1 FROM sys_menu_translate t LEFT JOIN sys_menu p ON p.menu_id = t.id WHERE p.menu_id IS NULL
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'S03: missing, orphaned or conflicting translation';
    END IF;

    -- 3.0 数据中心按路由与权限补齐，不占用旧菜单主键，不向角色分配新权限。
    SELECT COUNT(*), MIN(menu_id) INTO v_delta, v_item FROM sys_menu
     WHERE parent_id = v_iot AND (path = 'dataCenter' OR menu_name = '数据中心');
    IF v_delta = 0 THEN
        INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, menu_type, perms, icon)
        VALUES ('数据中心', v_iot, 5, 'dataCenter', NULL, 'M', '', 'bar_chart');
        SET v_item = LAST_INSERT_ID();
        IF EXISTS (SELECT 1 FROM sys_role_menu WHERE menu_id = v_item)
           OR EXISTS (SELECT 1 FROM sys_menu_translate WHERE id = v_item) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: new data center menu collides with an old grant or translation';
        END IF;
        SET v_catalog_changed = TRUE;
    ELSEIF v_delta <> 1 OR NOT EXISTS (
        SELECT 1 FROM sys_menu WHERE menu_id = v_item AND parent_id = v_iot
          AND BINARY path = 'dataCenter' AND menu_type = 'M'
          AND BINARY component <=> NULL AND BINARY perms <=> ''
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: ambiguous data center route or permission';
    END IF;
    INSERT INTO sys_menu_translate (id, zh_cn, en_us)
    SELECT menu_id, menu_name, 'Data Center' FROM sys_menu m
     WHERE menu_id = v_item AND NOT EXISTS (SELECT 1 FROM sys_menu_translate t WHERE t.id = m.menu_id);
    IF ROW_COUNT() > 0 THEN SET v_catalog_changed = TRUE; END IF;
    SET v_center = v_item;
    SELECT COUNT(*), MIN(menu_id) INTO v_delta, v_item FROM sys_menu
     WHERE (parent_id = v_center AND path = 'analysis')
        OR component = 'dataCenter/analysis' OR LOWER(perms) REGEXP '(^|,)[[:space:][:cntrl:]]*datacenter:analysis:list[[:space:][:cntrl:]]*(,|$)';
    IF v_delta = 0 THEN
        INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, menu_type, perms, icon)
        VALUES ('数据分析', v_center, 2, 'analysis', 'dataCenter/analysis', 'C', 'dataCenter:analysis:list', 'custom');
        SET v_item = LAST_INSERT_ID();
        IF EXISTS (SELECT 1 FROM sys_role_menu WHERE menu_id = v_item)
           OR EXISTS (SELECT 1 FROM sys_menu_translate WHERE id = v_item) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: new data center menu collides with an old grant or translation';
        END IF;
        SET v_catalog_changed = TRUE;
    ELSEIF v_delta <> 1 OR NOT EXISTS (
        SELECT 1 FROM sys_menu WHERE menu_id = v_item AND parent_id = v_center
          AND BINARY path = 'analysis' AND menu_type = 'C'
          AND BINARY component <=> 'dataCenter/analysis' AND BINARY perms <=> 'dataCenter:analysis:list'
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: ambiguous data center route or permission';
    END IF;
    INSERT INTO sys_menu_translate (id, zh_cn, en_us)
    SELECT menu_id, menu_name, 'Data analysis' FROM sys_menu m
     WHERE menu_id = v_item AND NOT EXISTS (SELECT 1 FROM sys_menu_translate t WHERE t.id = m.menu_id);
    IF ROW_COUNT() > 0 THEN SET v_catalog_changed = TRUE; END IF;
    SELECT COUNT(*), MIN(menu_id) INTO v_delta, v_item FROM sys_menu
     WHERE (parent_id = v_center AND path = 'history')
        OR component = 'dataCenter/history' OR LOWER(perms) REGEXP '(^|,)[[:space:][:cntrl:]]*datacenter:history:list[[:space:][:cntrl:]]*(,|$)';
    IF v_delta = 0 THEN
        INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, menu_type, perms, icon)
        VALUES ('历史记录', v_center, 1, 'history', 'dataCenter/history', 'C', 'dataCenter:history:list', 'excel');
        SET v_item = LAST_INSERT_ID();
        IF EXISTS (SELECT 1 FROM sys_role_menu WHERE menu_id = v_item)
           OR EXISTS (SELECT 1 FROM sys_menu_translate WHERE id = v_item) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: new data center menu collides with an old grant or translation';
        END IF;
        SET v_catalog_changed = TRUE;
    ELSEIF v_delta <> 1 OR NOT EXISTS (
        SELECT 1 FROM sys_menu WHERE menu_id = v_item AND parent_id = v_center
          AND BINARY path = 'history' AND menu_type = 'C'
          AND BINARY component <=> 'dataCenter/history' AND BINARY perms <=> 'dataCenter:history:list'
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: ambiguous data center route or permission';
    END IF;
    INSERT INTO sys_menu_translate (id, zh_cn, en_us)
    SELECT menu_id, menu_name, 'Historical records' FROM sys_menu m
     WHERE menu_id = v_item AND NOT EXISTS (SELECT 1 FROM sys_menu_translate t WHERE t.id = m.menu_id);
    IF ROW_COUNT() > 0 THEN SET v_catalog_changed = TRUE; END IF;

    IF NOT v_has_ai THEN
        CALL fb300_ai('seed');
    ELSEIF v_legacy_ai THEN
        UPDATE sys_menu m JOIN sys_menu_translate t ON t.id = m.menu_id
           SET m.menu_name = '人工智能', t.zh_cn = '人工智能', t.en_us = 'Artificial Intelligence'
         WHERE m.parent_id = 0 AND BINARY m.path = 'ai' AND BINARY m.menu_name = '智能助手'
           AND BINARY t.zh_cn = '智能助手' AND BINARY t.en_us = 'AI';
        CALL fb300_ai('verify');
        SET v_catalog_changed = TRUE;
    END IF;

    -- 早期精简安装可能缺少视频和大屏。只按父链与路径补缺，不复用旧主键或推断角色授权。
    IF NOT v_tag THEN
        CREATE TEMPORARY TABLE fb_nav_seed (
            seq INT PRIMARY KEY, parent_seq INT, kind CHAR(1), route_path VARCHAR(200), component VARCHAR(255),
            perm VARCHAR(100), zh VARCHAR(50), en VARCHAR(100), icon VARCHAR(64), sort_no INT, frame INT,
            actual_id BIGINT NULL UNIQUE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
        INSERT INTO fb_nav_seed (seq, parent_seq, kind, route_path, component, perm, zh, en, icon, sort_no, frame) VALUES
        (1, 0, 'M', 'video', NULL, NULL, '视频中心', 'Video center', 'live', 2, 1),
        (2, 0, 'M', 'screen', NULL, '', '数据可视化', 'Data visualization', 'monitor-a', 7, 1),
        (3, 1, 'C', 'sip', 'iot/sip/index', 'iot:video:list', '通道管理', 'Channels', 'swagger', 1, 1),
        (4, 1, 'C', 'mediaServer', 'iot/sip/mediaServer', NULL, '视频配置', 'Video settings', 'edit', 2, 1),
        (5, 2, 'M', 'https://iot.fastbee.cn/bigScreen', NULL, '', '大屏展示', 'Dashboard', 'monitor-a', 5, 0);
        WHILE v_seq <= 5 DO
            SELECT parent_seq INTO v_parent FROM fb_nav_seed WHERE seq = v_seq;
            IF v_parent > 0 THEN
                SELECT actual_id INTO v_parent FROM fb_nav_seed WHERE seq = v_parent;
            END IF;
            SELECT COUNT(*), MIN(m.menu_id) INTO v_delta, v_item
              FROM fb_nav_seed s JOIN sys_menu m ON m.parent_id = v_parent
               AND (m.path = s.route_path OR m.menu_name = s.zh)
             WHERE s.seq = v_seq;
            IF v_delta = 0 THEN
                INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, menu_type, perms, icon, is_frame)
                SELECT zh, v_parent, sort_no, route_path, component, kind, perm, icon, frame FROM fb_nav_seed WHERE seq = v_seq;
                SET v_item = LAST_INSERT_ID();
                IF EXISTS (SELECT 1 FROM sys_role_menu WHERE menu_id = v_item)
                   OR EXISTS (SELECT 1 FROM sys_menu_translate WHERE id = v_item) THEN
                    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: video or screen id collides with an old grant or translation';
                END IF;
                SET v_catalog_changed = TRUE;
            ELSEIF v_delta <> 1 OR NOT EXISTS (
                SELECT 1 FROM fb_nav_seed s JOIN sys_menu m ON m.menu_id = v_item WHERE s.seq = v_seq
                   AND BINARY m.path = BINARY s.route_path AND BINARY m.menu_name = BINARY s.zh
                   AND m.menu_type = s.kind AND m.is_frame = s.frame AND (BINARY m.component <=> BINARY s.component)
                   AND BINARY COALESCE(m.perms, '') = BINARY COALESCE(s.perm, '')
            ) THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: ambiguous video or screen menu';
            END IF;
            INSERT INTO sys_menu_translate (id, zh_cn, en_us)
            SELECT v_item, zh, en FROM fb_nav_seed WHERE seq = v_seq
               AND NOT EXISTS (SELECT 1 FROM sys_menu_translate WHERE id = v_item);
            IF ROW_COUNT() > 0 THEN SET v_catalog_changed = TRUE; END IF;
            UPDATE fb_nav_seed SET actual_id = v_item WHERE seq = v_seq;
            SET v_seq = v_seq + 1;
        END WHILE;
        DROP TEMPORARY TABLE fb_nav_seed;
    END IF;

    -- 顶栏按一级目录分组。保留各业务路由、外链、菜单主键和已有角色关系。
    -- iot 已由设备管理使用，独立目录仅负责导航，不配置业务权限。
    IF v_iot = 0 THEN
        INSERT INTO sys_menu (menu_name, parent_id, order_num, path, component, menu_type, perms, icon)
        VALUES ('物联网', 0, 0, 'iot-platform', NULL, 'M', '', 'iot');
        SET v_iot = LAST_INSERT_ID();
        IF EXISTS (SELECT 1 FROM sys_role_menu WHERE menu_id = v_iot)
           OR EXISTS (SELECT 1 FROM sys_menu_translate WHERE id = v_iot) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: IoT directory id collides with an old grant or translation';
        END IF;

        -- 先限定原一级菜单，再仅为拥有这些菜单的角色补上无权限的父目录。
        -- 只在创建目录时执行，避免复跑恢复人工撤销的授权或移动后加的自定义目录。
        INSERT INTO sys_role_menu (role_id, menu_id)
        SELECT DISTINCT rm.role_id, v_iot
          FROM sys_role_menu rm JOIN sys_role r ON r.role_id = rm.role_id
          JOIN sys_menu m ON m.menu_id = rm.menu_id
         WHERE m.parent_id = 0 AND m.menu_type IN ('M', 'C') AND m.menu_id <> v_iot
           AND COALESCE(m.path, '') NOT IN ('ai', 'video', 'screen');
        UPDATE sys_menu SET parent_id = v_iot
         WHERE parent_id = 0 AND menu_type IN ('M', 'C') AND menu_id <> v_iot
           AND COALESCE(path, '') NOT IN ('ai', 'video', 'screen');
        SET v_catalog_changed = TRUE;
    END IF;
    INSERT INTO sys_menu_translate (id, zh_cn, en_us)
    SELECT v_iot, '物联网', 'Internet of Things' FROM DUAL
     WHERE NOT EXISTS (SELECT 1 FROM sys_menu_translate WHERE id = v_iot);
    IF ROW_COUNT() > 0 THEN SET v_catalog_changed = TRUE; END IF;
    IF NOT EXISTS (SELECT 1 FROM sys_menu_translate WHERE id = v_iot
                   AND BINARY zh_cn = '物联网' AND BINARY en_us = 'Internet of Things')
       OR (SELECT COUNT(*) FROM sys_menu WHERE parent_id = 0 AND menu_type = 'M'
           AND path IN ('iot-platform', 'ai', 'video', 'screen')) <> 4 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D11: incomplete top-level directories or conflicting translation';
    END IF;
    COMMIT;

    DROP TEMPORARY TABLE fb_map_1;
    DROP TEMPORARY TABLE fb_map_2;
    DROP TEMPORARY TABLE fb_map_3;

    SELECT IF(v_fresh, 'install70', IF(v_tag, 'tag63', 'maint70')) AS detected_source,
           'FIRST_CHANGE_HOLD' AS bootstrap_gate, 'SCHEDULE_REVIEW_REQUIRED' AS schedule_gate,
           IF(v_external, 'DELIVERY_FROZEN_NO_RETRY', 'MYSQL') AS event_gate,
           IF(v_tag, 'T01_HOLD_DEFAULT_RETAINED', 'NO_TENANT_DEFAULT') AS tenant_gate,
           IF(v_tag_samples, 'ORIGINAL_DEMO_PRESERVED', 'VALIDATED') AS sip_data,
           IF(v_done AND v_has_ai AND NOT v_catalog_changed, 'CHECK_ONLY', 'RECONCILE_WITH_BACKUP') AS verification;
END$$
DELIMITER ;

SET SESSION sql_mode = @fb300_old_mode;
CALL fb300_upgrade();
DROP PROCEDURE fb300_upgrade;
DROP PROCEDURE fb300_ai;
DROP PROCEDURE fb300_check_shape;
DROP PROCEDURE fb300_guards;
DROP PROCEDURE fb300_server;
SET SESSION group_concat_max_len = CAST(@fb300_old_length AS UNSIGNED);
SET @fb300_released = RELEASE_LOCK(@fb300_lock);
SET @fb300_database = NULL, @fb300_lock = NULL, @fb300_acquired = NULL, @fb300_old_length = NULL, @fb300_old_mode = NULL;
