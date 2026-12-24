-- FastBee 3.0.0 新装。选中专用空库，直接执行整个文件。已初始化库只核对，不重建。
-- 默认 MySQL 存储、开启验证码、关闭注册。可在同一连接预设 @fb_captcha、@fb_registration 为 'true' 或 'false'。
-- 不创建组织、用户、角色或授权。首次改密、缺失任务和外置投递仍受限。
-- 仅用全新独占连接，客户端须支持 DELIMITER 且遇错即停。禁用“出错后继续”和 --force。
-- 目标为官方 MySQL 5.7.35、8.0.16 及支持相同特性的 8.0 后续补丁。使用完整元数据可见性和 DDL 权限。
-- 外置存储需显式选择 @fb_store = 'taos'、'iotdb' 或 'influx' 及 @fb_outbox = 'SCHEMA_ONLY'。
-- DDL 隐式提交。中断后先核实首错与已提交对象，部分完成须按一致恢复点恢复，禁止跳过检查续跑。

SET NAMES utf8mb4;
SET @fb300_database = DATABASE(), @fb300_old_length = @@SESSION.group_concat_max_len;
SET @fb_store = COALESCE(@fb_store, 'mysql');
SET @fb_captcha = COALESCE(@fb_captcha, 'true'),
    @fb_registration = COALESCE(@fb_registration, 'false');

-- 两个入口共用同一库锁，避免并发替换辅助过程。前置检查先于任何持久 DDL。
SET @fb300_lock = CONCAT('fastbee.300.', SHA1(LOWER(@fb300_database)));
SET @fb300_acquired = GET_LOCK(@fb300_lock, 0);
-- 只承认上一版新装遗留的三个完整过程。兼容客户端剥离整行注释，以及 5.7 元数据还原引号、换行等转义的表示。
-- 同名但内容、所属账号、安全类型或库内状态不符时，保留原对象并停止。
SET @fb300_legacy = (
    SELECT COUNT(*) = 3 AND COUNT(CASE
        WHEN routine_type = 'PROCEDURE' AND security_type = 'INVOKER'
         AND BINARY definer = BINARY CURRENT_USER() AND COALESCE(routine_comment, '') = ''
         AND CASE BINARY routine_name
              WHEN 'fb300_server' THEN SHA2(REPLACE(routine_definition, CHAR(13), ''), 256) IN (
                  '978cdd9a6977caf91ba3018fcdecfe21f5acb2b16b5c9fd7a0a58df78781537b')
              WHEN 'fb300_guards' THEN SHA2(REPLACE(routine_definition, CHAR(13), ''), 256) IN (
                  '0d6350f0d80658a5eb09e9c7c10371aa7b10b311652a10795d6e5b0a2094a1a2',
                  'f2dab3f9ac599b01ccda41e91261f1d9bcad4e7ffc070cbc06dd5afad3816289',
                  '825cc215181b0c5b0fdd7ff945526f2dbd32b11a9f6501974b26e8766e7b8285',
                  '626c50770535eac5e09a36c48181b5510e8ca15cf55331324517d2bfa6331190')
              WHEN 'fb300_install_empty' THEN SHA2(REPLACE(routine_definition, CHAR(13), ''), 256) IN (
                  '4346ae5bf53a330eacf2fb6b0fc5cba776596afdc750993151475ee7314f2695',
                  '252854b65fdfe3fcf9bb2eaed86174f35b916a967fd40bba2a12a93aeb94846a',
                  '43acd29948825f719371b171981f112a4e8d66dbb88ddfc7027464286139d6e0',
                  'd3841b133ebda2d7be8b75cf1db1d9bc15d09c3855a9c570f87aa37885c7ca9d')
              ELSE FALSE END
        THEN 1 END) = 3
    FROM information_schema.routines WHERE routine_schema = DATABASE()
) AND NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE())
  AND NOT EXISTS (SELECT 1 FROM information_schema.events WHERE event_schema = DATABASE())
  AND NOT EXISTS (SELECT 1 FROM information_schema.triggers WHERE trigger_schema = DATABASE());
SET @fb300_stop = CASE
    WHEN @fb300_database IS NULL OR LOWER(@fb300_database) IN ('mysql','sys','information_schema','performance_schema')
        THEN 'STOP: select a FastBee database'
    WHEN @fb_schema IS NOT NULL AND BINARY @fb_schema <> BINARY @fb300_database
        THEN 'STOP: database does not match explicit target'
    WHEN NOT (@fb300_acquired <=> 1) THEN 'STOP: concurrent FastBee installation or upgrade'
    WHEN EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE())
         AND (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
              AND table_name = 'sys_user' AND column_name IN ('bootstrap_phase','bootstrap_revision','fb_bootstrap_valid')) <> 3
        THEN 'STOP: nonempty database, check backup or use the 2.1 upgrade'
    WHEN @@autocommit <> 1 OR @@foreign_key_checks <> 1 OR @@unique_checks <> 1
        THEN 'STOP: enable autocommit, foreign_key_checks and unique_checks'
    WHEN FIND_IN_SET('NO_BACKSLASH_ESCAPES', @@sql_mode) OR FIND_IN_SET('PAD_CHAR_TO_FULL_LENGTH', @@sql_mode)
        THEN 'STOP: unsupported session SQL mode'
    WHEN NOT @fb300_legacy AND EXISTS (
        SELECT 1 FROM information_schema.routines WHERE routine_schema = DATABASE()
          AND NOT (routine_type = 'PROCEDURE' AND BINARY routine_name IN ('fb300_server','fb300_guards','fb300_ai','fb300_check_shape','fb300_install_empty')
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

DROP PROCEDURE IF EXISTS fb300_install_empty;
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
       OR p_mode IS NULL OR p_mode NOT IN ('preflight','create','seed','verify') THEN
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
    (1, 0, 'M', 'ai', NULL, '', '智能助手', 'AI', 'chat'),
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

CREATE PROCEDURE fb300_install_empty()
COMMENT 'FastBee 3.0.0 migration helper'
SQL SECURITY INVOKER
install_empty: BEGIN
    DECLARE v_external BOOLEAN;
    DECLARE v_parent_1 BIGINT;
    DECLARE v_parent_2 BIGINT;
    DECLARE v_parent_3 BIGINT;
    DECLARE v_parent_4 BIGINT;
    DECLARE v_parent_5 BIGINT;
    DECLARE v_parent_6 BIGINT;
    DECLARE v_parent_7 BIGINT;
    DECLARE v_parent_8 BIGINT;
    DECLARE v_parent_9 BIGINT;
    DECLARE v_parent_10 BIGINT;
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
    IF EXISTS (SELECT 1 FROM information_schema.routines
                   WHERE routine_schema = DATABASE() AND routine_name NOT IN ('fb300_install_empty','fb300_ai','fb300_check_shape','fb300_server','fb300_guards'))
       OR COALESCE(BINARY @fb_captcha, '') NOT IN ('true','false')
       OR COALESCE(BINARY @fb_registration, '') NOT IN ('true','false') THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: unexpected routine or invalid captcha / registration option';
    END IF;

    -- 只读识别已初始化目标。空库以外的分支永远不执行建表、补种或修改账号。
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE()) THEN
        -- 新装与维护版完成态的结构相同。逐列、逐索引、逐约束验证，拒绝部分建表。
        CALL fb300_check_shape(FALSE, TRUE, v_external);
        IF NOT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE()
                       AND table_name = 'ai_chat_session') THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'D10: use the upgrade file for an existing 3.0.0 database';
        END IF;
        CALL fb300_ai('verify');
        -- 最后一批种子在同一事务提交。允许业务已增加行，绝不以默认策略覆盖存量。
        IF (SELECT COUNT(*) FROM sys_config WHERE BINARY config_key = 'sys.account.captchaEnabled') <> 1
           OR (SELECT COUNT(*) FROM sys_config WHERE BINARY config_key = 'sys.account.registerUser') <> 1
           OR (SELECT COUNT(DISTINCT language) FROM app_language WHERE language IN ('zh-CN','en-US')) <> 2
           OR (SELECT COUNT(*) FROM sys_dict_type x JOIN sys_dict_type_translate t ON x.dict_id = t.id) < 23
           OR (SELECT COUNT(*) FROM sys_dict_data x JOIN sys_dict_data_translate t ON x.dict_code = t.id) < 83
           OR (SELECT COUNT(*) FROM sys_menu x JOIN sys_menu_translate t ON x.menu_id = t.id) < 33 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: partial installation or missing seed data, verify backup before recovery';
        END IF;
        SELECT 'ALREADY_INSTALLED' AS installation, 'CHECK_ONLY' AS verification;
        LEAVE install_empty;
    END IF;
    CALL fb300_guards('probe', TRUE, v_external);

-- 先创建被引用表，保持外键检查开启。表级历史水位和样例行均不迁入。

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

CREATE TABLE `gen_table` (
  `table_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '编号',
  `table_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '表名称',
  `data_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '数据源名称',
  `table_comment` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '表描述',
  `sub_table_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '关联子表的表名',
  `sub_table_fk_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '子表关联的外键名',
  `class_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '实体类名称',
  `tpl_category` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT 'crud' COMMENT '使用的模板（crud单表操作 tree树表操作）',
  `package_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '生成包路径',
  `module_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '生成模块名',
  `business_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '生成业务名',
  `function_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '生成功能名',
  `function_author` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '生成功能作者',
  `gen_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '生成代码方式（0zip压缩包 1自定义路径）',
  `gen_path` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '/' COMMENT '生成路径（不填默认项目路径）',
  `options` varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '其它生成选项',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`table_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '代码生成业务表';

CREATE TABLE `gen_table_column` (
  `column_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '编号',
  `table_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '归属表编号',
  `column_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '列名称',
  `column_comment` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '列描述',
  `column_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '列类型',
  `java_type` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'JAVA类型',
  `java_field` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'JAVA字段名',
  `is_pk` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否主键（1是）',
  `is_increment` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否自增（1是）',
  `is_required` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否必填（1是）',
  `is_insert` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否为插入字段（1是）',
  `is_edit` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否编辑字段（1是）',
  `is_list` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否列表字段（1是）',
  `is_query` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否查询字段（1是）',
  `query_type` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT 'EQ' COMMENT '查询方式（等于、不等于、大于、小于、范围）',
  `html_type` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '显示类型（文本框、文本域、下拉框、复选框、单选框、日期控件）',
  `dict_type` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '字典类型',
  `sort` int(11) NULL DEFAULT NULL COMMENT '排序',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`column_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '代码生成业务表字段';

CREATE TABLE `iot_category` (
  `category_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '产品分类ID',
  `category_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '产品分类名称',
  `tenant_id` bigint(20) NOT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '租户名称',
  `is_sys` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否系统通用（0-否，1-是）',
  `parent_id` bigint(20) NULL DEFAULT NULL COMMENT '父级ID',
  `order_num` int(4) NULL DEFAULT NULL COMMENT '显示顺序',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`category_id`) USING BTREE,
  INDEX `iot_category_index_tenant_id`(`tenant_id`) USING BTREE,
  INDEX `iot_category_index_parent_id`(`parent_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '产品分类';

CREATE TABLE `iot_device` (
  `device_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '设备ID',
  `device_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '设备名称',
  `product_id` bigint(20) NOT NULL COMMENT '产品ID',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '产品名称',
  `user_id` bigint(20) NOT NULL COMMENT '用户ID',
  `user_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '用户昵称',
  `tenant_id` bigint(20) NOT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '租户名称',
  `serial_number` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '设备编号',
  `gw_dev_code` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '子设备网关编号',
  `firmware_version` float(11, 2) NOT NULL COMMENT '固件版本',
  `status` tinyint(1) NOT NULL DEFAULT 1 COMMENT '设备状态（1-未激活，2-禁用，3-在线，4-离线）',
  `rssi` tinyint(11) NULL DEFAULT NULL COMMENT '信号强度（\r\n信号极好4格[-55— 0]，\r\n信号好3格[-70— -55]，\r\n信号一般2格[-85— -70]，\r\n信号差1格[-100— -85]）',
  `is_shadow` tinyint(1) NULL DEFAULT NULL COMMENT '是否启用设备影子(0=禁用，1=启用)',
  `location_way` tinyint(1) NULL DEFAULT NULL COMMENT '定位方式(1=ip自动定位，2=设备定位，3=自定义)',
  `things_model_value` json NULL COMMENT '物模型值',
  `network_address` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '设备所在地址',
  `network_ip` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '设备入网IP',
  `longitude` double(11, 6) NULL DEFAULT NULL COMMENT '设备经度',
  `latitude` double(11, 6) NULL DEFAULT NULL COMMENT '设备纬度',
  `active_time` datetime NULL DEFAULT NULL COMMENT '激活时间',
  `summary` json NULL COMMENT '设备摘要，格式[{\"name\":\"device\"},{\"chip\":\"esp8266\"}]',
  `img_url` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '图片地址',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  `is_simulate` tinyint(1) UNSIGNED ZEROFILL NULL DEFAULT 0 COMMENT '是否是模拟设备',
  `slave_id` int(10) NULL DEFAULT NULL COMMENT '从机id',
  PRIMARY KEY (`device_id`) USING BTREE,
  UNIQUE INDEX `iot_device_index_serial_number`(`serial_number`) USING BTREE,
  INDEX `iot_device_index_product_id`(`product_id`) USING BTREE,
  INDEX `iot_device_index_tanant_id`(`tenant_id`) USING BTREE,
  INDEX `iot_device_index_user_id`(`user_id`) USING BTREE,
  INDEX `iot_device_index_create_time`(`create_time`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '设备';

CREATE TABLE `iot_device_group` (
  `device_id` bigint(20) NOT NULL COMMENT '设备ID',
  `group_id` bigint(20) NOT NULL COMMENT '分组ID',
  PRIMARY KEY (`device_id`, `group_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '设备分组';

CREATE TABLE `iot_device_job` (
  `job_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '任务ID',
  `job_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '任务名称',
  `job_group` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'DEFAULT' COMMENT '任务组名',
  `cron_expression` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT 'cron执行表达式',
  `misfire_policy` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '3' COMMENT '计划执行错误策略（1立即执行 2执行一次 3放弃执行）',
  `concurrent` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '1' COMMENT '是否并发执行（0允许 1禁止）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '状态（0正常 1暂停）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '备注信息',
  `device_id` bigint(20) NULL DEFAULT NULL COMMENT '设备ID',
  `serial_number` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '设备编号',
  `device_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '设备名称',
  `is_advance` tinyint(1) NULL DEFAULT NULL COMMENT '是否详细corn表达式（1=是，0=否）',
  `actions` json NULL COMMENT '执行的动作集合',
  `job_type` tinyint(1) NULL DEFAULT NULL COMMENT '任务类型（1=设备定时，2=设备告警，3=场景联动）',
  `product_id` bigint(20) NULL DEFAULT NULL COMMENT '产品ID',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '产品名称',
  `scene_id` bigint(20) NULL DEFAULT NULL COMMENT '场景联动ID',
  `alert_id` bigint(20) NULL DEFAULT NULL COMMENT '告警ID',
  `alert_trigger` json NULL COMMENT '定时告警触发器',
  PRIMARY KEY (`job_id`, `job_name`, `job_group`) USING BTREE,
  INDEX `iot_device_job_index_device_id`(`device_id`) USING BTREE,
  INDEX `iot_device_job_index_product_id`(`product_id`) USING BTREE,
  INDEX `iot_device_job_index_scene_id`(`scene_id`) USING BTREE,
  INDEX `iot_device_job_index_alert_id`(`alert_id`) USING BTREE,
  INDEX `iot_device_job_index_serial_number`(`serial_number`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '设备定时';

CREATE TABLE `iot_device_log` (
  `log_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '设备监测信息ID',
  `identify` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '标识符',
  `model_name` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '物模型名称',
  `log_type` tinyint(1) NOT NULL COMMENT '类型（1=属性上报，2=调用功能，3=事件上报，4=设备升级，5=设备上线，6=设备离线）',
  `log_value` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '日志值',
  `device_id` bigint(20) NULL DEFAULT NULL COMMENT '设备ID',
  `device_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '设备名称',
  `serial_number` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '设备编号',
  `is_monitor` tinyint(1) UNSIGNED ZEROFILL NOT NULL DEFAULT 0 COMMENT '是否监测数据（1=是，0=否）',
  `mode` tinyint(1) UNSIGNED ZEROFILL NOT NULL DEFAULT 0 COMMENT '模式(1=影子模式，2=在线模式，3=其他)',
  `user_id` bigint(20) NULL DEFAULT NULL COMMENT '用户ID',
  `user_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '用户昵称',
  `tenant_id` bigint(20) NULL DEFAULT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '租户名称',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `remark` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`log_id`) USING BTREE,
  INDEX `iot_device_log_index_serial_number`(`serial_number`) USING BTREE,
  INDEX `iot_device_log_index_tenant_id`(`tenant_id`) USING BTREE,
  INDEX `iot_device_log_index_user_id`(`user_id`) USING BTREE,
  INDEX `iot_device_log_index_device_id`(`device_id`) USING BTREE,
  INDEX `index_serialNumber_createTime`(`serial_number`, `create_time`) USING BTREE,
  INDEX `index_isMonitor_serialNumber_createTime`(`serial_number`, `is_monitor`, `create_time`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '设备日志';

CREATE TABLE `iot_device_template` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '自增id',
  `product_id` bigint(20) NULL DEFAULT NULL COMMENT '产品id',
  `template_id` bigint(20) NULL DEFAULT NULL COMMENT '采集点模板id',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_unicode_ci COMMENT = '设备采集点模板关联对象';

CREATE TABLE `iot_device_user` (
  `device_id` bigint(20) NOT NULL COMMENT '设备ID',
  `user_id` bigint(20) NOT NULL COMMENT '用户ID',
  `tenant_id` bigint(20) NOT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '租户名称',
  `device_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '设备名称',
  `phonenumber` varchar(11) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '手机号码',
  `user_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '用户昵称',
  `is_owner` tinyint(11) NOT NULL COMMENT '是否为设备所有者（0=否，1=是）',
  `perms` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '用户物模型权限，多个以英文逗号分隔',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`device_id`, `user_id`) USING BTREE,
  INDEX `iot_device_user_index_user_id`(`user_id`) USING BTREE,
  INDEX `iot_device_user_index_tenant_id`(`tenant_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '设备用户';

CREATE TABLE `iot_event_log` (
  `log_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '设备事件日志ID',
  `identify` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '标识符',
  `model_name` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '物模型名称',
  `log_type` tinyint(1) NOT NULL COMMENT '类型（3=事件上报，5=设备上线，6=设备离线）',
  `log_value` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '日志值',
  `device_id` bigint(20) NULL DEFAULT NULL COMMENT '设备ID',
  `device_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '设备名称',
  `serial_number` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '设备编号',
  `is_monitor` tinyint(1) UNSIGNED ZEROFILL NOT NULL DEFAULT 0 COMMENT '是否监测数据（1=是，0=否）',
  `mode` tinyint(1) UNSIGNED ZEROFILL NOT NULL DEFAULT 0 COMMENT '模式(1=影子模式，2=在线模式，3=其他)',
  `user_id` bigint(20) NULL DEFAULT NULL COMMENT '用户ID',
  `user_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '用户昵称',
  `tenant_id` bigint(20) NULL DEFAULT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '租户名称',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `remark` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`log_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '事件日志';

CREATE TABLE `iot_function_log` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '设备功能日志ID',
  `identify` varchar(64) CHARACTER SET utf8 COLLATE utf8_unicode_ci NOT NULL COMMENT '标识符',
  `fun_type` int(2) NOT NULL COMMENT '1==服务下发，2=属性获取，3.OTA升级',
  `fun_value` varchar(64) CHARACTER SET utf8 COLLATE utf8_unicode_ci NOT NULL COMMENT '日志值',
  `message_id` varchar(64) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '消息id',
  `device_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '设备名称',
  `serial_number` varchar(64) CHARACTER SET utf8 COLLATE utf8_unicode_ci NOT NULL COMMENT '设备编号',
  `mode` int(2) NULL DEFAULT NULL COMMENT '模式(1=影子模式，2=在线模式，3=其他)',
  `user_id` bigint(20) NULL DEFAULT NULL COMMENT '用户id',
  `result_msg` varchar(128) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '下发结果描述',
  `result_code` int(3) NULL DEFAULT NULL COMMENT '下发结果代码',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `remark` varchar(128) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '备注',
  `show_value` varchar(255) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '显示值',
  `model_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_unicode_ci NULL DEFAULT NULL COMMENT '物模型名称',
  `reply_time` datetime NULL DEFAULT NULL COMMENT '设备回复时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `iot_function_log_id_uindex`(`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_unicode_ci COMMENT = '设备服务下发日志';

CREATE TABLE `iot_group` (
  `group_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '分组ID',
  `group_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '分组名称',
  `group_order` tinyint(11) NOT NULL DEFAULT 0 COMMENT '分组排序',
  `user_id` bigint(20) NOT NULL COMMENT '用户ID',
  `user_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '用户昵称',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`group_id`) USING BTREE,
  INDEX `iot_group_index_user_id`(`user_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '设备分组';

CREATE TABLE `iot_product` (
  `product_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '产品ID',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '产品名称',
  `protocol_code` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '协议编号',
  `category_id` bigint(20) NOT NULL COMMENT '产品分类ID',
  `category_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '产品分类名称',
  `tenant_id` bigint(20) NOT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '租户名称',
  `is_sys` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否系统通用（0-否，1-是）',
  `is_authorize` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否启用授权码（0-否，1-是）',
  `mqtt_account` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'mqtt账号',
  `mqtt_password` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'mqtt密码',
  `mqtt_secret` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '产品秘钥',
  `status` tinyint(1) NULL DEFAULT NULL COMMENT '状态（1-未发布，2-已发布）',
  `things_models_json` json NULL COMMENT '物模型JSON（属性、功能、事件）',
  `device_type` tinyint(1) NULL DEFAULT 1 COMMENT '设备类型（1-直连设备、2-网关设备、3-监控设备）',
  `network_method` tinyint(1) NULL DEFAULT 1 COMMENT '联网方式（1=wifi、2=蜂窝(2G/3G/4G/5G)、3=以太网、4=其他）',
  `vertificate_method` tinyint(1) NULL DEFAULT 1 COMMENT '认证方式（1-简单认证、2-加密认证、3-简单+加密）',
  `img_url` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '图片地址',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  `transport` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '产品支持的传输协议',
  PRIMARY KEY (`product_id`) USING BTREE,
  INDEX `iot_product_index_category_id`(`category_id`) USING BTREE,
  INDEX `iot_product_index_tenant_id`(`tenant_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '产品';

CREATE TABLE `iot_product_authorize` (
  `authorize_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '授权码ID',
  `authorize_code` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '授权码',
  `product_id` bigint(20) NOT NULL COMMENT '产品ID',
  `device_id` bigint(20) NULL DEFAULT NULL COMMENT '设备ID',
  `serial_number` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '设备编号',
  `user_id` bigint(20) NULL DEFAULT NULL COMMENT '用户ID',
  `user_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '用户名称',
  `status` tinyint(1) NULL DEFAULT NULL COMMENT '状态（1-未使用，2-使用中）',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`authorize_id`) USING BTREE,
  INDEX `iot_product_authorize_index_product_id`(`product_id`) USING BTREE,
  INDEX `iot_product_authorize_index_device_id`(`device_id`) USING BTREE,
  INDEX `iot_product_authorize_index_serial_number`(`serial_number`) USING BTREE,
  INDEX `iot_product_authorize_index_user_id`(`user_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '产品授权码表';

CREATE TABLE `iot_protocol` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '自增id',
  `protocol_code` varchar(60) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '协议编码',
  `protocol_name` varchar(60) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '协议名称',
  `protocol_file_url` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '协议jar包,js包，c程序上传地址',
  `protocol_type` int(11) NOT NULL DEFAULT 0 COMMENT '协议类型 0:未知 1:jar，2.js,3.c',
  `jar_sign` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '协议文件摘要(文件的md5)',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `protocol_status` int(11) NOT NULL DEFAULT 0 COMMENT '0:草稿 1:启用 2:停用',
  `del_flag` int(11) NOT NULL DEFAULT 0 COMMENT '0:正常 1:删除',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE INDEX `UNIQUE_CODE`(`protocol_code`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '协议表';

CREATE TABLE `iot_scene` (
  `scene_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '场景ID',
  `scene_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '场景名称',
  `chain_name` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '规则名称',
  `enable` tinyint(1) NULL DEFAULT NULL COMMENT '场景状态（1-启动，2-停止）',
  `user_id` bigint(20) NOT NULL COMMENT '用户ID',
  `user_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '用户名称',
  `silent_period` int(20) NULL DEFAULT NULL COMMENT '静默周期（分钟）',
  `cond` tinyint(2) NULL DEFAULT NULL COMMENT '执行条件（1=或、任意条件，2=且、所有条件，3=非，不满足）',
  `execute_mode` tinyint(1) NULL DEFAULT NULL COMMENT '执行方式（1=串行，顺序执行，2=并行，同时执行）',
  `execute_delay` int(10) NULL DEFAULT NULL COMMENT '延时执行（秒钟）',
  `has_alert` tinyint(1) NULL DEFAULT 0 COMMENT '是否包含告警推送（1=包含，2=不包含）',
  `application_name` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '应用名称',
  `el_data` text CHARACTER SET utf8 COLLATE utf8_general_ci NULL COMMENT '规则数据',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`scene_id`) USING BTREE,
  INDEX `iot_scene_index_user_id`(`user_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '场景联动';

CREATE TABLE `iot_scene_script` (
  `script_id` varchar(32) CHARACTER SET utf8 COLLATE utf8_unicode_ci NOT NULL COMMENT '脚本ID',
  `scene_id` bigint(20) NOT NULL COMMENT '场景ID',
  `source` tinyint(1) NOT NULL COMMENT '触发源（1=设备触发，2=定时触发，3=产品触发,4=告警执行）',
  `script_purpose` tinyint(1) NOT NULL COMMENT '脚本用途(1=数据流，2=触发器，3=执行动作)',
  `product_id` bigint(20) NULL DEFAULT NULL COMMENT '产品ID（用于获取对应物模型）',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '产品名称',
  `id` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '物模型标识符',
  `name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '物模型名称',
  `value` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '物模型值',
  `operator` varchar(16) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '操作符',
  `type` tinyint(1) NULL DEFAULT NULL COMMENT '物模型类别（1=属性，2=功能，3=事件，4=设备升级，5=设备上线，6=设备下线）',
  `device_count` int(20) NULL DEFAULT NULL COMMENT '设备数量',
  `job_id` bigint(20) NULL DEFAULT NULL COMMENT '任务ID',
  `cron_expression` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT 'cron执行表达式',
  `is_advance` tinyint(1) NULL DEFAULT NULL COMMENT '是否详细corn表达式（1=是，0=否）',
  `parent_id` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '父物模id',
  `parent_name` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '父物模名称',
  `array_index` varchar(20) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '数组索引',
  `array_index_name` varchar(20) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '数组索引名称',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`script_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_unicode_ci COMMENT = '场景脚本';

CREATE TABLE `iot_script` (
  `script_id` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '脚本ID',
  `user_id` bigint(20) NOT NULL COMMENT '用户ID',
  `user_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '用户昵称',
  `scene_id` bigint(64) NOT NULL DEFAULT 0 COMMENT '关联场景ID',
  `product_id` bigint(20) NULL DEFAULT NULL COMMENT '产品ID',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '产品名称',
  `script_event` tinyint(1) NOT NULL COMMENT '脚本事件(1=设备上报，2=平台下发，3=设备上线，4=设备离线)',
  `script_action` tinyint(1) NOT NULL COMMENT '脚本动作(1=消息重发，2=消息通知，3=Http推送，4=Mqtt桥接，5=数据库存储)',
  `script_purpose` tinyint(1) NOT NULL COMMENT '脚本用途(1=数据流，2=触发器，3=执行动作)',
  `script_order` tinyint(1) NOT NULL DEFAULT 0 COMMENT '脚本执行顺序，值越大优先级越高',
  `application_name` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '应用名，后端、规则和脚本要统一',
  `script_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '脚本名',
  `script_data` text CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '脚本数据',
  `script_type` char(16) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '脚本类型：\r\nscript=普通脚本，\r\nswitch_script=选择脚本，\r\nif_script=条件脚本，\r\nfor_script=数量循环脚本，\r\nwhile_script=条件循环，\r\nbreak_script=退出循环脚本',
  `script_language` varchar(16) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '脚本语言（groovy | qlexpress | js | python | lua | aviator | java）',
  `enable` tinyint(1) NOT NULL DEFAULT 1 COMMENT '是否生效（0-不生效，1-生效）',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`script_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '规则引擎脚本';

CREATE TABLE `iot_social_platform` (
  `social_platform_id` int(11) NOT NULL AUTO_INCREMENT COMMENT '第三方登录平台主键',
  `platform` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '第三方登录平台',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '0' COMMENT ' 0:启用 ,1:禁用',
  `client_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '第三方平台申请Id',
  `secret_key` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '第三方平台密钥',
  `redirect_uri` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '用户认证后跳转地址',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '0' COMMENT '删除标记位(0代表存在，1代表删除)',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '创建者',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '更新者',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  `bind_uri` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '绑定注册登录uri,http://localhost/login?bindId=',
  `redirect_login_uri` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '跳转登录uri,http://localhost/login?loginId=',
  `error_msg_uri` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '错误提示uri,http://localhost/login?errorId=',
  PRIMARY KEY (`social_platform_id`) USING BTREE,
  UNIQUE INDEX `iot_social_platform_platform_uindex`(`platform`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '第三方登录平台控制';

CREATE TABLE `iot_social_user` (
  `social_user_id` int(11) NOT NULL AUTO_INCREMENT COMMENT '第三方系统用户表主键',
  `uuid` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '第三方系统的唯一ID',
  `source` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '第三方用户来源',
  `access_token` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '用户的授权令牌',
  `expire_in` int(11) NULL DEFAULT NULL COMMENT '第三方用户的授权令牌的有效期（部分平台可能没有）',
  `refresh_token` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '刷新令牌(部分平台可能没有)',
  `open_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '第三方用户的 open id（部分平台可能没有）',
  `uid` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '第三方用户的 ID(部分平台可能没有)',
  `access_code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '个别平台的授权信息（部分平台可能没有）',
  `union_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '第三方用户的 union id(部分平台可能没有)',
  `scope` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '第三方用户授予的权限(部分平台可能没有)',
  `token_type` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '个别平台的授权信息（部分平台可能没有）',
  `id_token` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'id token（部分平台可能没有）',
  `mac_algorithm` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '小米平台用户的附带属性（部分平台可能没有）',
  `mac_key` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '小米平台用户的附带属性(部分平台可能没有)',
  `code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '用户的授权code（部分平台可能没有）',
  `oauth_token` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'Twitter平台用户的附带属性(部分平台可能没有)',
  `oauth_token_secret` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'Twitter平台用户的附带属性(部分平台可能没有)',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '创建者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '更新者',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '0' COMMENT '删除标记位(0代表存在,2代表删除)',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '0' COMMENT '绑定状态(0:未绑定,1:绑定)',
  `sys_user_id` int(11) NULL DEFAULT NULL COMMENT '用户ID',
  `username` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '用户名',
  `nickname` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '用户昵称',
  `avatar` varchar(256) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '用户头像',
  `gender` tinyint(4) NULL DEFAULT NULL COMMENT '用户性别',
  `source_client` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '第三方用户来源客户端（web、app、小程序）',
  PRIMARY KEY (`social_user_id`) USING BTREE,
  UNIQUE INDEX `iot_social_user_pk`(`social_user_id`) USING BTREE,
  UNIQUE INDEX `iot_social_user_unique_key`(`uuid`, `source`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '第三方登录用户';

CREATE TABLE `iot_things_model` (
  `model_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '物模型ID',
  `model_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '物模型名称',
  `product_id` bigint(20) NOT NULL COMMENT '产品ID',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '产品名称',
  `tenant_id` bigint(20) NOT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '租户名称',
  `identifier` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '标识符，产品下唯一',
  `type` tinyint(1) NOT NULL COMMENT '模型类别（1-属性，2-功能，3-事件）',
  `datatype` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '数据类型（integer、decimal、string、bool、array、enum）',
  `specs` json NULL COMMENT '数据定义',
  `is_chart` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否图表展示（0-否，1-是）',
  `is_monitor` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否实时监测（0-否，1-是）',
  `is_history` tinyint(1) NULL DEFAULT 0 COMMENT '是否历史存储（0-否，1-是）',
  `is_readonly` tinyint(1) NULL DEFAULT 0 COMMENT '是否只读数据(0-否，1-是)',
  `is_share_perm` tinyint(1) NULL DEFAULT 0 COMMENT '是否设备分享权限(0-否，1-是)',
  `model_order` int(10) NULL DEFAULT 0 COMMENT '排序，值越大，排序越靠前',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  `temp_slave_id` bigint(20) NULL DEFAULT NULL COMMENT '从机id',
  `formula` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '计算公式',
  `reverse_formula` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '控制公式',
  `reg_addr` int(255) NULL DEFAULT NULL COMMENT '寄存器地址值',
  `bit_option` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '位定义选项',
  `value_type` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '解析类型 1.数值 2.选项',
  `is_params` int(1) NULL DEFAULT NULL COMMENT '是否是计算参数',
  `quantity` int(2) NULL DEFAULT NULL COMMENT '读取寄存器数量',
  `code` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'modbus功能码',
  `parse_type` varchar(20) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'modbus解析类型',
  PRIMARY KEY (`model_id`) USING BTREE,
  INDEX `iot_things_model_index_product_id`(`product_id`) USING BTREE,
  INDEX `iot_things_model_index_tenant_id`(`tenant_id`) USING BTREE,
  INDEX `iot_things_model_index_model_order`(`model_order`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '物模型';

CREATE TABLE `iot_things_model_template` (
  `template_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '物模型ID',
  `template_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '物模型名称',
  `tenant_id` bigint(20) NOT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '租户名称',
  `identifier` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '标识符，产品下唯一',
  `type` tinyint(1) NOT NULL COMMENT '模型类别（1-属性，2-功能，3-事件）',
  `datatype` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '数据类型（integer、decimal、string、bool、array、enum）',
  `specs` json NULL COMMENT '数据定义',
  `is_sys` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否系统通用（0-否，1-是）',
  `is_chart` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否图表展示（0-否，1-是）',
  `is_monitor` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否实时监测（0-否，1-是）',
  `is_history` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否历史存储 (0-否，1-是）',
  `is_readonly` tinyint(1) NULL DEFAULT 0 COMMENT '是否只读数据(0-否，1-是)',
  `is_share_perm` tinyint(1) NULL DEFAULT 0 COMMENT '是否设备分享权限(0-否，1-是)',
  `model_order` int(10) NULL DEFAULT 0 COMMENT '排序，值越大，排序越靠前',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  `temp_slave_id` varchar(20) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '从机id',
  `formula` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '计算公式',
  `reverse_formula` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '控制公式',
  `reg_addr` int(255) NULL DEFAULT NULL COMMENT '寄存器地址值',
  `bit_option` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '位定义选项',
  `value_type` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '解析类型 1.数值 2.选项',
  `is_params` int(1) UNSIGNED ZEROFILL NULL DEFAULT NULL COMMENT '是否是计算参数,默认否 0=否，1=是',
  `quantity` int(2) NULL DEFAULT NULL COMMENT '读取寄存器数量',
  `code` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'modbus功能码',
  `old_identifier` varchar(10) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '旧的标识符',
  `old_temp_slave_id` varchar(10) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '旧的从机id',
  `parse_type` varchar(20) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'modbus解析类型',
  PRIMARY KEY (`template_id`) USING BTREE,
  INDEX `iot_things_model_template_index_tenant_id`(`tenant_id`) USING BTREE,
  INDEX `iot_things_model_template_index_model_order`(`model_order`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '物模型模板';

CREATE TABLE `iot_things_model_template_translate` (
  `id` bigint(20) NOT NULL COMMENT 'ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en_US',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '物模型模板翻译表';

CREATE TABLE `iot_things_model_translate` (
  `id` bigint(20) NOT NULL COMMENT 'ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en_US',
  `product_id` bigint(20) NULL DEFAULT NULL COMMENT '产品ID',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '物模型翻译表';

CREATE TABLE `media_server` (
  `id` bigint(64) NOT NULL AUTO_INCREMENT COMMENT '流媒体配置ID',
  `server_id` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '服务器标识',
  `tenant_id` bigint(20) NOT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '租户名称',
  `enabled` tinyint(1) NULL DEFAULT NULL COMMENT '使能开关',
  `protocol` varchar(10) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '默认播放协议',
  `ip` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '服务器ip',
  `domain` varchar(128) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '服务器域名',
  `hookurl` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '回调服务器地址',
  `secret` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '流媒体密钥',
  `port_http` int(11) NOT NULL DEFAULT 0 COMMENT 'http端口',
  `port_https` int(11) NOT NULL DEFAULT 0 COMMENT 'https端口',
  `port_rtmp` int(11) NOT NULL DEFAULT 0 COMMENT 'rtmp端口',
  `port_rtsp` int(11) NOT NULL DEFAULT 0 COMMENT 'rtsp端口',
  `rtp_proxy_port` int(11) NOT NULL DEFAULT 0 COMMENT 'RTP收流端口',
  `rtp_enable` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否使用多端口模式',
  `rtp_port_range` varchar(255) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT 'rtp端口范围',
  `record_port` int(11) NOT NULL DEFAULT 0 COMMENT '录像服务端口',
  `auto_config` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否自动同步配置ZLM',
  `status` tinyint(1) NOT NULL DEFAULT 0 COMMENT '状态',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  `port_ws` int(11) NULL DEFAULT NULL COMMENT 'ws端口',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '流媒体服务器配置';

CREATE TABLE `news` (
  `news_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '新闻ID',
  `title` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '标题',
  `content` text CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '内容',
  `img_url` varchar(128) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '封面',
  `is_top` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否置顶(0-置顶 1-置顶)',
  `is_banner` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否banner(0-是banner 1-不是banner)',
  `category_id` bigint(20) NOT NULL COMMENT '分类ID',
  `category_name` varchar(32) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '分类名称',
  `status` tinyint(1) NOT NULL DEFAULT 0 COMMENT '新闻状态（0-未发布，1-已发布）',
  `author` varchar(50) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '作者',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`news_id`) USING BTREE,
  INDEX `news_index_category_id`(`category_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '新闻资讯';

CREATE TABLE `news_category` (
  `category_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '分类ID',
  `category_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '分类名称',
  `order_num` int(2) NOT NULL COMMENT '显示顺序',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`category_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '新闻分类';

CREATE TABLE `oauth_access_token` (
  `token_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `token` blob NULL,
  `authentication_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `user_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `client_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `authentication` blob NULL,
  `refresh_token` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE `oauth_approvals` (
  `userId` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `clientId` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `scope` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `status` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `expiresAt` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `lastModifiedAt` timestamp NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE `oauth_client_details` (
  `client_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '客户端ID',
  `resource_ids` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '客户端所能访问的资源id集合,多个资源时用逗号(,)分隔',
  `client_secret` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '客户端秘钥',
  `scope` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '权限范围,可选值包括read,write,trust;若有多个权限范围用逗号(,)分隔',
  `authorized_grant_types` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '授权模式，可选值包括authorization_code,password,refresh_token,implicit,client_credentials, 若支持多个grant_type用逗号(,)分隔',
  `web_server_redirect_uri` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '回调地址',
  `authorities` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '权限',
  `access_token_validity` int(11) NULL DEFAULT NULL COMMENT '设定客户端的access_token的有效时间值(单位:秒)',
  `refresh_token_validity` int(11) NULL DEFAULT NULL COMMENT '设定客户端的refresh_token的有效时间值(单位:秒)',
  `additional_information` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL COMMENT '预留的字段,在Oauth的流程中没有实际的使用,可选,但若设置值,必须是JSON格式的数据',
  `autoapprove` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '设置用户是否自动Approval操作, 默认值为 \'false\', 可选值包括 \'true\',\'false\', \'read\',\'write\'. \n该字段只适用于grant_type=\"authorization_code\"的情况,当用户登录成功后,若该值为\'true\'或支持的scope值,则会跳过用户Approve的页面, 直接授权. ',
  `type` tinyint(1) NULL DEFAULT NULL COMMENT '1=小度(DuerOS),2=天猫精灵(ALiGenie),3=小米小爱',
  PRIMARY KEY (`client_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE `oauth_client_token` (
  `token_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `token` blob NULL,
  `authentication_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `user_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `client_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE `oauth_code` (
  `code` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `authentication` blob NULL
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE `oauth_refresh_token` (
  `token_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
  `token` blob NULL,
  `authentication` blob NULL
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci;

CREATE TABLE `qrtz_job_details` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `job_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务名称',
  `job_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务组名',
  `description` varchar(250) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '相关介绍',
  `job_class_name` varchar(250) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '执行任务类名称',
  `is_durable` varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '是否持久化',
  `is_nonconcurrent` varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '是否并发',
  `is_update_data` varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '是否更新数据',
  `requests_recovery` varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '是否接受恢复执行',
  `job_data` blob NULL COMMENT '存放持久化job对象',
  PRIMARY KEY (`sched_name`, `job_name`, `job_group`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '任务详细信息表';

CREATE TABLE `qrtz_triggers` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `trigger_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '触发器的名字',
  `trigger_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '触发器所属组的名字',
  `job_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_job_details表job_name的外键',
  `job_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_job_details表job_group的外键',
  `description` varchar(250) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '相关介绍',
  `next_fire_time` bigint(13) NULL DEFAULT NULL COMMENT '上一次触发时间（毫秒）',
  `prev_fire_time` bigint(13) NULL DEFAULT NULL COMMENT '下一次触发时间（默认为-1表示不触发）',
  `priority` int(11) NULL DEFAULT NULL COMMENT '优先级',
  `trigger_state` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '触发器状态',
  `trigger_type` varchar(8) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '触发器的类型',
  `start_time` bigint(13) NOT NULL COMMENT '开始时间',
  `end_time` bigint(13) NULL DEFAULT NULL COMMENT '结束时间',
  `calendar_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '日程表名称',
  `misfire_instr` smallint(2) NULL DEFAULT NULL COMMENT '补偿执行的策略',
  `job_data` blob NULL COMMENT '存放持久化job对象',
  PRIMARY KEY (`sched_name`, `trigger_name`, `trigger_group`) USING BTREE,
  INDEX `sched_name`(`sched_name`, `job_name`, `job_group`) USING BTREE,
  CONSTRAINT `QRTZ_TRIGGERS_ibfk_1` FOREIGN KEY (`sched_name`, `job_name`, `job_group`) REFERENCES `qrtz_job_details` (`sched_name`, `job_name`, `job_group`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '触发器详细信息表';

CREATE TABLE `qrtz_blob_triggers` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `trigger_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_name的外键',
  `trigger_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_group的外键',
  `blob_data` blob NULL COMMENT '存放持久化Trigger对象',
  PRIMARY KEY (`sched_name`, `trigger_name`, `trigger_group`) USING BTREE,
  CONSTRAINT `QRTZ_BLOB_TRIGGERS_ibfk_1` FOREIGN KEY (`sched_name`, `trigger_name`, `trigger_group`) REFERENCES `qrtz_triggers` (`sched_name`, `trigger_name`, `trigger_group`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = 'Blob类型的触发器表';

CREATE TABLE `qrtz_calendars` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `calendar_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '日历名称',
  `calendar` blob NOT NULL COMMENT '存放持久化calendar对象',
  PRIMARY KEY (`sched_name`, `calendar_name`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '日历信息表';

CREATE TABLE `qrtz_cron_triggers` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `trigger_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_name的外键',
  `trigger_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_group的外键',
  `cron_expression` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'cron表达式',
  `time_zone_id` varchar(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '时区',
  PRIMARY KEY (`sched_name`, `trigger_name`, `trigger_group`) USING BTREE,
  CONSTRAINT `QRTZ_CRON_TRIGGERS_ibfk_1` FOREIGN KEY (`sched_name`, `trigger_name`, `trigger_group`) REFERENCES `qrtz_triggers` (`sched_name`, `trigger_name`, `trigger_group`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = 'Cron类型的触发器表';

CREATE TABLE `qrtz_fired_triggers` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `entry_id` varchar(95) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度器实例id',
  `trigger_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_name的外键',
  `trigger_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_group的外键',
  `instance_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度器实例名',
  `fired_time` bigint(13) NOT NULL COMMENT '触发的时间',
  `sched_time` bigint(13) NOT NULL COMMENT '定时器制定的时间',
  `priority` int(11) NOT NULL COMMENT '优先级',
  `state` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '状态',
  `job_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '任务名称',
  `job_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '任务组名',
  `is_nonconcurrent` varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否并发',
  `requests_recovery` varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '是否接受恢复执行',
  PRIMARY KEY (`sched_name`, `entry_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '已触发的触发器表';

CREATE TABLE `qrtz_locks` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `lock_name` varchar(40) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '悲观锁名称',
  PRIMARY KEY (`sched_name`, `lock_name`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '存储的悲观锁信息表';

CREATE TABLE `qrtz_paused_trigger_grps` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `trigger_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_group的外键',
  PRIMARY KEY (`sched_name`, `trigger_group`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '暂停的触发器表';

CREATE TABLE `qrtz_scheduler_state` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `instance_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '实例名称',
  `last_checkin_time` bigint(13) NOT NULL COMMENT '上次检查时间',
  `checkin_interval` bigint(13) NOT NULL COMMENT '检查间隔时间',
  PRIMARY KEY (`sched_name`, `instance_name`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '调度器状态表';

CREATE TABLE `qrtz_simple_triggers` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `trigger_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_name的外键',
  `trigger_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_group的外键',
  `repeat_count` bigint(7) NOT NULL COMMENT '重复的次数统计',
  `repeat_interval` bigint(12) NOT NULL COMMENT '重复的间隔时间',
  `times_triggered` bigint(10) NOT NULL COMMENT '已经触发的次数',
  PRIMARY KEY (`sched_name`, `trigger_name`, `trigger_group`) USING BTREE,
  CONSTRAINT `QRTZ_SIMPLE_TRIGGERS_ibfk_1` FOREIGN KEY (`sched_name`, `trigger_name`, `trigger_group`) REFERENCES `qrtz_triggers` (`sched_name`, `trigger_name`, `trigger_group`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '简单触发器的信息表';

CREATE TABLE `qrtz_simprop_triggers` (
  `sched_name` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调度名称',
  `trigger_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_name的外键',
  `trigger_group` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'qrtz_triggers表trigger_group的外键',
  `str_prop_1` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'String类型的trigger的第一个参数',
  `str_prop_2` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'String类型的trigger的第二个参数',
  `str_prop_3` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'String类型的trigger的第三个参数',
  `int_prop_1` int(11) NULL DEFAULT NULL COMMENT 'int类型的trigger的第一个参数',
  `int_prop_2` int(11) NULL DEFAULT NULL COMMENT 'int类型的trigger的第二个参数',
  `long_prop_1` bigint(20) NULL DEFAULT NULL COMMENT 'long类型的trigger的第一个参数',
  `long_prop_2` bigint(20) NULL DEFAULT NULL COMMENT 'long类型的trigger的第二个参数',
  `dec_prop_1` decimal(13, 4) NULL DEFAULT NULL COMMENT 'decimal类型的trigger的第一个参数',
  `dec_prop_2` decimal(13, 4) NULL DEFAULT NULL COMMENT 'decimal类型的trigger的第二个参数',
  `bool_prop_1` varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'Boolean类型的trigger的第一个参数',
  `bool_prop_2` varchar(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'Boolean类型的trigger的第二个参数',
  PRIMARY KEY (`sched_name`, `trigger_name`, `trigger_group`) USING BTREE,
  CONSTRAINT `QRTZ_SIMPROP_TRIGGERS_ibfk_1` FOREIGN KEY (`sched_name`, `trigger_name`, `trigger_group`) REFERENCES `qrtz_triggers` (`sched_name`, `trigger_name`, `trigger_group`) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '同步机制的行锁表';

CREATE TABLE `sip_config` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `product_id` bigint(20) NOT NULL COMMENT '产品ID',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '产品名称',
  `enabled` tinyint(1) NULL DEFAULT NULL COMMENT '使能开关',
  `isdefault` tinyint(1) NULL DEFAULT NULL COMMENT '系统默认配置',
  `seniorSdp` tinyint(1) NULL DEFAULT NULL COMMENT '拓展sdp',
  `domain_alias` varchar(10) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '服务器域',
  `server_sipid` varchar(20) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '服务器sipid',
  `password` varchar(20) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT 'sip认证密码',
  `ip` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT 'sip接入IP',
  `port` bigint(10) NULL DEFAULT NULL COMMENT 'sip接入端口号',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = 'sip系统配置';

CREATE TABLE `sip_device` (
  `device_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '设备ID',
  `product_id` bigint(20) NOT NULL DEFAULT 0 COMMENT '产品ID',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '产品名称',
  `device_sip_id` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '设备SipID',
  `device_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '设备名称',
  `manufacturer` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '厂商名称',
  `model` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '产品型号',
  `firmware` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '固件版本',
  `transport` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT 'UDP' COMMENT '传输模式',
  `stream_mode` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT 'UDP' COMMENT '流模式',
  `online` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '在线状态',
  `register_time` datetime NOT NULL COMMENT '注册时间',
  `last_connect_time` datetime NULL DEFAULT NULL COMMENT '最后上线时间',
  `active_time` datetime NULL DEFAULT NULL COMMENT '激活时间',
  `ip` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '设备入网IP',
  `port` bigint(10) NULL DEFAULT NULL COMMENT '设备接入端口号',
  `host_address` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '设备地址',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`device_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '监控设备';

CREATE TABLE `sip_device_channel` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `tenant_id` bigint(20) NOT NULL COMMENT '租户ID',
  `tenant_name` varchar(30) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '租户名称',
  `product_id` bigint(20) NOT NULL DEFAULT 0 COMMENT '产品ID',
  `product_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '产品名称',
  `user_id` bigint(20) NOT NULL DEFAULT 0 COMMENT '产品ID',
  `user_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '产品名称',
  `device_sip_id` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '设备SipID',
  `channel_sip_id` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '通道SipID',
  `channel_name` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '通道名称',
  `register_time` datetime NULL DEFAULT NULL COMMENT '注册时间',
  `device_type` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '设备类型',
  `channel_type` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '通道类型',
  `city_code` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '城市编码',
  `civil_code` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '行政区域',
  `manufacture` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '厂商名称',
  `model` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '产品型号',
  `owner` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '设备归属',
  `block` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '警区',
  `address` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '安装地址',
  `parent_id` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '父级id',
  `ip_address` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '设备入网IP',
  `port` bigint(10) NULL DEFAULT 0 COMMENT '设备接入端口号',
  `password` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '密码',
  `ptz_type` bigint(20) NOT NULL DEFAULT 0 COMMENT 'PTZ类型',
  `ptz_type_text` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT 'PTZ类型描述字符串',
  `status` tinyint(1) NOT NULL DEFAULT 1 COMMENT '设备状态（1-未激活，2-禁用，3-在线，4-离线）',
  `longitude` double(11, 6) NULL DEFAULT NULL COMMENT '设备经度',
  `latitude` double(11, 6) NULL DEFAULT NULL COMMENT '设备纬度',
  `stream_id` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '流媒体ID',
  `sub_count` bigint(20) NOT NULL DEFAULT 0 COMMENT '子设备数',
  `parental` tinyint(1) NOT NULL DEFAULT 1 COMMENT '是否有子设备（1-有, 0-没有）',
  `has_audio` tinyint(1) NOT NULL DEFAULT 1 COMMENT '是否含有音频（1-有, 0-没有）',
  `del_flag` char(1) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`id`, `device_sip_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '监控设备通道信息';

CREATE TABLE `sys_auth_user` (
  `auth_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '授权ID',
  `uuid` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '第三方平台用户唯一ID',
  `user_id` bigint(20) NOT NULL COMMENT '系统用户ID',
  `login_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '登录账号',
  `user_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '用户昵称',
  `avatar` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '头像地址',
  `email` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '用户邮箱',
  `source` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '用户来源',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`auth_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '第三方授权表';

CREATE TABLE `sys_config` (
  `config_id` int(5) NOT NULL AUTO_INCREMENT COMMENT '参数主键',
  `config_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '参数名称',
  `config_key` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '参数键名',
  `config_value` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '参数键值',
  `config_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT 'N' COMMENT '系统内置（Y是 N否）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`config_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '参数配置表';

CREATE TABLE `sys_dept` (
  `dept_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '部门id',
  `parent_id` bigint(20) NULL DEFAULT 0 COMMENT '父部门id',
  `ancestors` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '祖级列表',
  `dept_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '部门名称',
  `order_num` int(4) NULL DEFAULT 0 COMMENT '显示顺序',
  `leader` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '负责人',
  `phone` varchar(11) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '联系电话',
  `email` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '邮箱',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '部门状态（0正常 1停用）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`dept_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '部门表';

CREATE TABLE `sys_dict_data` (
  `dict_code` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '字典编码',
  `dict_sort` int(4) NULL DEFAULT 0 COMMENT '字典排序',
  `dict_label` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '字典标签',
  `dict_value` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '字典键值',
  `dict_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '字典类型',
  `css_class` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '样式属性（其他样式扩展）',
  `list_class` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '表格回显样式',
  `is_default` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT 'N' COMMENT '是否默认（Y是 N否）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '状态（0正常 1停用）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`dict_code`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '字典数据表';

CREATE TABLE `sys_dict_data_translate` (
  `id` bigint(20) NOT NULL COMMENT 'ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en_US',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '字典数据翻译表';

CREATE TABLE `sys_dict_type` (
  `dict_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '字典主键',
  `dict_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '字典名称',
  `dict_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '字典类型',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '状态（0正常 1停用）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`dict_id`) USING BTREE,
  UNIQUE INDEX `dict_type`(`dict_type`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '字典类型表';

CREATE TABLE `sys_dict_type_translate` (
  `id` bigint(20) NOT NULL COMMENT 'ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en_US',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '字典类型翻译表';

CREATE TABLE `sys_job` (
  `job_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '任务ID',
  `job_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '任务名称',
  `job_group` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'DEFAULT' COMMENT '任务组名',
  `invoke_target` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调用目标字符串',
  `cron_expression` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT 'cron执行表达式',
  `misfire_policy` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '3' COMMENT '计划执行错误策略（1立即执行 2执行一次 3放弃执行）',
  `concurrent` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '1' COMMENT '是否并发执行（0允许 1禁止）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '状态（0正常 1暂停）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '备注信息',
  PRIMARY KEY (`job_id`, `job_name`, `job_group`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '定时任务调度表';

CREATE TABLE `sys_job_log` (
  `job_log_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '任务日志ID',
  `job_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务名称',
  `job_group` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务组名',
  `invoke_target` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '调用目标字符串',
  `job_message` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '日志信息',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '执行状态（0正常 1失败）',
  `exception_info` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '异常信息',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`job_log_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '定时任务调度日志表';

CREATE TABLE `sys_logininfor` (
  `info_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '访问ID',
  `user_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '用户账号',
  `ipaddr` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '登录IP地址',
  `login_location` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '登录地点',
  `browser` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '浏览器类型',
  `os` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '操作系统',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '登录状态（0成功 1失败）',
  `msg` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '提示消息',
  `login_time` datetime NULL DEFAULT NULL COMMENT '访问时间',
  PRIMARY KEY (`info_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '系统访问记录';

CREATE TABLE `sys_menu` (
  `menu_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '菜单ID',
  `menu_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '菜单名称',
  `parent_id` bigint(20) NULL DEFAULT 0 COMMENT '父菜单ID',
  `order_num` int(4) NULL DEFAULT 0 COMMENT '显示顺序',
  `path` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '路由地址',
  `component` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '组件路径',
  `query` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '路由参数',
  `is_frame` int(1) NULL DEFAULT 1 COMMENT '是否为外链（0是 1否）',
  `is_cache` int(1) NULL DEFAULT 0 COMMENT '是否缓存（0缓存 1不缓存）',
  `menu_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '菜单类型（M目录 C菜单 F按钮）',
  `visible` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '菜单状态（0显示 1隐藏）',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '菜单状态（0正常 1停用）',
  `perms` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '权限标识',
  `icon` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '#' COMMENT '菜单图标',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`menu_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '菜单权限表';

CREATE TABLE `sys_menu_translate` (
  `id` bigint(20) NOT NULL COMMENT '菜单ID',
  `zh_cn` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'zh_CN菜单名称',
  `en_us` varchar(200) CHARACTER SET utf8 COLLATE utf8_general_ci NULL DEFAULT NULL COMMENT 'en菜单名称',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8 COLLATE = utf8_general_ci COMMENT = '菜单名称翻译表';

CREATE TABLE `sys_notice` (
  `notice_id` int(4) NOT NULL AUTO_INCREMENT COMMENT '公告ID',
  `notice_title` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '公告标题',
  `notice_type` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '公告类型（1通知 2公告）',
  `notice_content` longblob NULL COMMENT '公告内容',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '公告状态（0正常 1关闭）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`notice_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '通知公告表';

CREATE TABLE `sys_oper_log` (
  `oper_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '操作日志ID',
  `title` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '模块标题',
  `business_type` int(2) NULL DEFAULT 0 COMMENT '业务类型（0其它 1新增 2修改 3删除）',
  `method` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '方法名称',
  `request_method` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '请求方式',
  `operator_type` int(1) NULL DEFAULT 0 COMMENT '操作类别（0其它 1后台用户 2手机端用户）',
  `oper_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '操作人员',
  `dept_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '部门名称',
  `oper_url` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '请求URL',
  `oper_ip` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '主机地址',
  `oper_location` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '操作地点',
  `oper_param` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '请求参数',
  `json_result` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '返回参数',
  `status` int(1) NULL DEFAULT 0 COMMENT '操作状态（0正常 1异常）',
  `error_msg` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '错误消息',
  `oper_time` datetime NULL DEFAULT NULL COMMENT '操作时间',
  `cost_time` bigint(20) NULL DEFAULT 0 COMMENT '消耗时间',
  PRIMARY KEY (`oper_id`) USING BTREE,
  INDEX `idx_sys_oper_log_bt`(`business_type`) USING BTREE,
  INDEX `idx_sys_oper_log_s`(`status`) USING BTREE,
  INDEX `idx_sys_oper_log_ot`(`oper_time`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '操作日志记录';

CREATE TABLE `sys_post` (
  `post_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '岗位ID',
  `post_code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '岗位编码',
  `post_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '岗位名称',
  `post_sort` int(4) NOT NULL COMMENT '显示顺序',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '状态（0正常 1停用）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`post_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '岗位信息表';

CREATE TABLE `sys_role` (
  `role_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '角色ID',
  `role_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '角色名称',
  `role_key` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '角色权限字符串',
  `role_sort` int(4) NOT NULL COMMENT '显示顺序',
  `data_scope` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '1' COMMENT '数据范围（1：全部数据权限 2：自定数据权限 3：本部门数据权限 4：本部门及以下数据权限）',
  `menu_check_strictly` tinyint(1) NULL DEFAULT 1 COMMENT '菜单树选择项是否关联显示',
  `dept_check_strictly` tinyint(1) NULL DEFAULT 1 COMMENT '部门树选择项是否关联显示',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '角色状态（0正常 1停用）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`role_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '角色信息表';

CREATE TABLE `sys_role_dept` (
  `role_id` bigint(20) NOT NULL COMMENT '角色ID',
  `dept_id` bigint(20) NOT NULL COMMENT '部门ID',
  PRIMARY KEY (`role_id`, `dept_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '角色和部门关联表';

CREATE TABLE `sys_role_menu` (
  `role_id` bigint(20) NOT NULL COMMENT '角色ID',
  `menu_id` bigint(20) NOT NULL COMMENT '菜单ID',
  PRIMARY KEY (`role_id`, `menu_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '角色和菜单关联表';

CREATE TABLE `sys_user` (
  `user_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `dept_id` bigint(20) NULL DEFAULT NULL COMMENT '部门ID',
  `user_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '用户账号',
  `nick_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '用户昵称',
  `user_type` varchar(2) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '00' COMMENT '用户类型（00系统用户）',
  `email` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '用户邮箱',
  `phonenumber` varchar(11) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '手机号码',
  `sex` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '用户性别（0男 1女 2未知）',
  `avatar` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '头像地址',
  `password` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '密码',
  `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '帐号状态（0正常 1停用）',
  `del_flag` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0' COMMENT '删除标志（0代表存在 2代表删除）',
  `login_ip` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '最后登录IP',
  `login_date` datetime NULL DEFAULT NULL COMMENT '最后登录时间',
  `create_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NULL DEFAULT NULL COMMENT '创建时间',
  `update_by` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NULL DEFAULT NULL COMMENT '更新时间',
  `remark` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL COMMENT '备注',
  PRIMARY KEY (`user_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '用户信息表';

CREATE TABLE `sys_user_post` (
  `user_id` bigint(20) NOT NULL COMMENT '用户ID',
  `post_id` bigint(20) NOT NULL COMMENT '岗位ID',
  PRIMARY KEY (`user_id`, `post_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '用户与岗位关联表';

CREATE TABLE `sys_user_role` (
  `user_id` bigint(20) NOT NULL COMMENT '用户ID',
  `role_id` bigint(20) NOT NULL COMMENT '角色ID',
  PRIMARY KEY (`user_id`, `role_id`) USING BTREE
) ENGINE = InnoDB CHARACTER SET = utf8mb4 COLLATE = utf8mb4_general_ci COMMENT = '用户和角色关联表';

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

    CALL fb300_ai('create');
    CALL fb300_guards('install', TRUE, v_external);
    CALL fb300_check_shape(FALSE, TRUE, v_external);
    IF (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()
          AND table_type = 'BASE TABLE' AND engine = 'InnoDB') <> 74 + v_external
       OR (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()) <>
          923 + 14 * v_external
       OR (SELECT COUNT(*) FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE()) <> 5 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: verify physical schema and enforced constraints';
    END IF;

    -- sip_gen_status 只建立类别，缺少核准的枚举，不自行赋值。
    -- 只在结构完成后一次性提交经核准的目录数据。中文未设置时区。
    START TRANSACTION;
    INSERT INTO `app_language` (`language`, `lang_name`, `country`, `time_zone`) VALUES
    ('zh-CN', '简体中文', '中国', NULL),
    ('en-US', 'English', '欧美', 'UTC');

    CREATE TEMPORARY TABLE fb_sys_dict_type (
        `dict_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL,
        `dict_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0',
        en_us VARCHAR(200) NOT NULL,
        PRIMARY KEY (`dict_type`)
    ) ENGINE = InnoDB CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
    INSERT INTO fb_sys_dict_type (`dict_type`, `dict_name`, `status`, `en_us`) VALUES
    ('sys_user_sex', '用户性别', '0', 'User gender'),
    ('sys_normal_disable', '系统开关', '0', 'System switches'),
    ('sys_job_status', '任务状态', '0', 'Task status'),
    ('sys_job_group', '任务分组', '0', 'Task grouping'),
    ('sys_yes_no', '系统是否', '0', 'Whether the system is'),
    ('sys_notice_type', '通知类型', '0', 'Notification type'),
    ('sys_notice_status', '通知状态', '0', 'Notification status'),
    ('sys_oper_type', '操作类型', '0', 'The type of operation'),
    ('sys_common_status', '系统状态', '0', 'System status'),
    ('iot_things_type', '物模型类别', '0', 'TSL model category'),
    ('iot_data_type', '数据类型', '0', 'data type'),
    ('iot_yes_no', '是否', '0', 'Whether'),
    ('iot_product_status', '产品状态', '0', 'Product status'),
    ('iot_device_type', '设备类型', '0', 'Device type'),
    ('iot_network_method', '联网方式', '0', 'Networking'),
    ('iot_vertificate_method', '认证方式', '0', 'Authentication method'),
    ('iot_device_status', '设备状态', '0', 'Device status'),
    ('iot_location_way', '设备定位方式', '0', 'How the device is located'),
    ('sip_gen_status', 'SipID状态', '0', 'SipID status'),
    ('video_type', '监控设备类型', '0', 'Monitor device types'),
    ('channel_type', '通道类型', '0', 'Channel type'),
    ('iot_event_type', '设备事件类型', '0', 'Device event type'),
    ('iot_function_type', '指令下发类型', '0', 'The type of command delivery');

    INSERT INTO sys_dict_type (`dict_type`, `dict_name`, `status`)
    SELECT `dict_type`, `dict_name`, `status` FROM fb_sys_dict_type;
    INSERT INTO sys_dict_type_translate (id, zh_cn, en_us)
    SELECT p.dict_id, p.dict_name, s.en_us
      FROM fb_sys_dict_type s JOIN sys_dict_type p ON s.dict_type = p.dict_type;
    IF ROW_COUNT() <> 23 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'sys_dict_type: translation mismatch';
    END IF;
    DROP TEMPORARY TABLE fb_sys_dict_type;

    CREATE TEMPORARY TABLE fb_sys_dict_data (
        `dict_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL,
        `dict_value` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL,
        `dict_label` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '',
        `dict_sort` int(4) NULL DEFAULT 0,
        `css_class` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
        `list_class` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT NULL,
        `is_default` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT 'N',
        `status` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NULL DEFAULT '0',
        en_us VARCHAR(200) NOT NULL,
        PRIMARY KEY (`dict_type`, `dict_value`)
    ) ENGINE = InnoDB CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
    INSERT INTO fb_sys_dict_data (`dict_type`, `dict_value`, `dict_label`, `dict_sort`, `css_class`, `list_class`, `is_default`, `status`, `en_us`) VALUES
    ('sys_user_sex', '0', '男', '1', '', '', 'Y', '0', 'man'),
    ('sys_user_sex', '1', '女', '2', '', '', 'N', '0', 'woman'),
    ('sys_user_sex', '2', '未知', '3', '', '', 'N', '0', 'Unknown'),
    ('sys_normal_disable', '0', '正常', '1', '', 'primary', 'Y', '0', 'normal'),
    ('sys_normal_disable', '1', '停用', '2', '', 'danger', 'N', '0', 'Deactivated'),
    ('sys_job_status', '0', '正常', '1', '', 'primary', 'Y', '0', 'normal'),
    ('sys_job_status', '1', '暂停', '2', '', 'danger', 'N', '0', 'Time out'),
    ('sys_job_group', 'DEFAULT', '默认', '1', '', '', 'Y', '0', 'default'),
    ('sys_job_group', 'SYSTEM', '系统', '2', '', '', 'N', '0', 'system'),
    ('sys_yes_no', 'Y', '是', '1', '', 'primary', 'Y', '0', 'be'),
    ('sys_yes_no', 'N', '否', '2', '', 'danger', 'N', '0', 'not'),
    ('sys_notice_type', '1', '通知', '1', '', 'warning', 'Y', '0', 'notice'),
    ('sys_notice_type', '2', '公告', '2', '', 'success', 'N', '0', 'announcement'),
    ('sys_notice_status', '0', '正常', '1', '', 'primary', 'Y', '0', 'normal'),
    ('sys_notice_status', '1', '关闭', '2', '', 'danger', 'N', '0', 'Shut down'),
    ('sys_oper_type', '1', '新增', '1', '', 'info', 'N', '0', 'New'),
    ('sys_oper_type', '2', '修改', '2', '', 'info', 'N', '0', 'revise'),
    ('sys_oper_type', '3', '删除', '3', '', 'danger', 'N', '0', 'Delete'),
    ('sys_oper_type', '4', '授权', '4', '', 'primary', 'N', '0', 'authorization'),
    ('sys_oper_type', '5', '导出', '5', '', 'warning', 'N', '0', 'Export'),
    ('sys_oper_type', '6', '导入', '6', '', 'warning', 'N', '0', 'Import'),
    ('sys_oper_type', '7', '强退', '7', '', 'danger', 'N', '0', 'Forced retreat'),
    ('sys_oper_type', '8', '生成代码', '8', '', 'warning', 'N', '0', 'Generate code'),
    ('sys_oper_type', '9', '清空数据', '9', '', 'danger', 'N', '0', 'Clear the data'),
    ('sys_common_status', '0', '成功', '1', '', 'primary', 'N', '0', 'succeed'),
    ('sys_common_status', '1', '失败', '2', '', 'danger', 'N', '0', 'fail'),
    ('iot_things_type', '1', '属性', '1', '', 'primary', 'Y', '0', 'attribute'),
    ('iot_things_type', '2', '功能', '2', '', 'success', 'Y', '0', 'function'),
    ('iot_things_type', '3', '事件', '3', NULL, 'warning', 'Y', '0', 'event'),
    ('iot_data_type', 'integer', '整数', '1', '', '', 'Y', '0', 'integer'),
    ('iot_data_type', 'decimal', '小数', '2', NULL, 'default', 'Y', '0', 'decimal fraction'),
    ('iot_data_type', 'bool', '布尔', '3', NULL, 'default', 'Y', '0', 'Boolean'),
    ('iot_data_type', 'enum', '枚举', '4', NULL, 'default', 'Y', '0', 'enumerate'),
    ('iot_data_type', 'string', '字符串', '5', NULL, 'default', 'Y', '0', 'string'),
    ('iot_yes_no', '1', '是', '1', '', 'default', 'Y', '0', 'be'),
    ('iot_yes_no', '0', '否', '2', '', 'default', 'Y', '0', 'not'),
    ('iot_data_type', 'array', '数组', '6', NULL, 'default', 'Y', '0', 'array'),
    ('iot_product_status', '1', '未发布', '1', NULL, 'info', 'N', '0', 'Unpublished'),
    ('iot_product_status', '2', '已发布', '2', NULL, 'success', 'N', '0', 'Published'),
    ('iot_device_type', '1', '直连设备', '1', NULL, 'default', 'N', '0', 'Directly connected devices'),
    ('iot_device_type', '2', '网关设备', '2', NULL, 'default', 'N', '0', 'Gateway devices'),
    ('iot_network_method', '1', 'WIFI', '1', NULL, 'default', 'N', '0', 'WIFI'),
    ('iot_network_method', '2', '蜂窝(2G/3G/4G/5G)', '2', NULL, 'default', 'N', '0', 'Cellular (2G/3G/4G/5G)'),
    ('iot_network_method', '3', '以太网', '3', NULL, 'default', 'N', '0', 'Ethernet'),
    ('iot_vertificate_method', '1', '简单认证', '1', NULL, 'default', 'N', '0', 'Simple authentication'),
    ('iot_vertificate_method', '2', '加密认证', '2', NULL, 'default', 'N', '0', 'Cryptographic authentication'),
    ('iot_device_status', '1', '未激活', '0', NULL, 'warning', 'N', '0', 'Not activated'),
    ('iot_device_status', '2', '禁用', '0', NULL, 'danger', 'N', '0', 'disable'),
    ('iot_device_status', '3', '在线', '0', NULL, 'success', 'N', '0', 'online'),
    ('iot_device_status', '4', '离线', '0', NULL, 'info', 'N', '0', 'offline'),
    ('iot_network_method', '4', '其他', '4', NULL, 'default', 'N', '0', 'other'),
    ('iot_location_way', '1', '自动定位', '1', NULL, 'success', 'N', '0', 'Auto-target'),
    ('iot_location_way', '2', '设备定位', '2', NULL, 'warning', 'N', '0', 'Device positioning'),
    ('iot_location_way', '3', '自定义位置', '3', NULL, 'primary', 'N', '0', 'Custom location'),
    ('iot_vertificate_method', '3', '简单+加密', '3', NULL, 'default', 'N', '0', 'Simple + Encrypted'),
    ('iot_data_type', 'object', '对象', '7', NULL, 'default', 'N', '0', 'object'),
    ('iot_device_type', '3', '监控设备', '3', NULL, 'default', 'N', '0', 'Monitor the device'),
    ('video_type', '111', 'DVR', '0', NULL, 'default', 'N', '0', 'DVR'),
    ('video_type', '118', 'NVR', '1', NULL, 'default', 'N', '0', 'NVR'),
    ('video_type', '117', '报警控制器', '2', NULL, 'default', 'N', '0', 'Alarm controller'),
    ('video_type', '131', '摄像机', '4', NULL, 'default', 'N', '0', 'camera'),
    ('video_type', '132', 'IPC', '5', NULL, 'default', 'N', '0', 'IPC'),
    ('video_type', '133', '显示器', '6', NULL, 'default', 'N', '0', 'display'),
    ('video_type', '134', '报警输入设备', '7', NULL, 'default', 'N', '0', 'Alarm input device'),
    ('video_type', '135', '报警输出设备', '8', NULL, 'default', 'N', '0', 'Alarm output device'),
    ('video_type', '136', '语音输入设备', '9', NULL, 'default', 'N', '0', 'Voice input devices'),
    ('video_type', '137', '语音输出设备', '10', NULL, 'default', 'N', '0', 'Voice output devices'),
    ('video_type', '138', '移动传输设备', '11', NULL, 'default', 'N', '0', 'Mobile Transmission Devices'),
    ('channel_type', '117', '报警控制器', '0', NULL, 'default', 'N', '0', 'Alarm controller'),
    ('channel_type', '131', '摄像机', '1', NULL, 'default', 'N', '0', 'camera'),
    ('channel_type', '132', 'IPC', '2', NULL, 'default', 'N', '0', 'IPC'),
    ('channel_type', '133', '显示器', '3', NULL, 'default', 'N', '0', 'display'),
    ('channel_type', '134', '报警输入设备', '5', NULL, 'default', 'N', '0', 'Alarm input device'),
    ('channel_type', '135', '报警输出设备', '6', NULL, 'default', 'N', '0', 'Alarm output device'),
    ('channel_type', '136', '语音输入设备', '7', NULL, 'default', 'N', '0', 'Voice input devices'),
    ('channel_type', '137', '语音输出设备', '8', NULL, 'default', 'N', '0', 'Voice output devices'),
    ('channel_type', '138', '移动传输设备', '9', NULL, 'default', 'N', '0', 'Mobile Transmission Devices'),
    ('sys_oper_type', '0', '其他', '99', '', 'info', 'N', '0', 'other'),
    ('iot_event_type', '3', '事件上报', '0', NULL, 'danger', 'N', '0', 'Event escalation'),
    ('iot_event_type', '5', '设备上线', '0', NULL, 'success', 'N', '0', 'The device goes online'),
    ('iot_event_type', '6', '设备离线', '0', NULL, 'info', 'N', '0', 'The device is offline'),
    ('iot_function_type', '1', '服务下发', '0', NULL, 'primary', 'N', '0', 'Service delivery'),
    ('iot_function_type', '2', '属性获取', '0', NULL, 'success', 'N', '0', 'Attribute acquisition');

    INSERT INTO sys_dict_data (`dict_type`, `dict_value`, `dict_label`, `dict_sort`, `css_class`, `list_class`, `is_default`, `status`)
    SELECT `dict_type`, `dict_value`, `dict_label`, `dict_sort`, `css_class`, `list_class`, `is_default`, `status` FROM fb_sys_dict_data;
    INSERT INTO sys_dict_data_translate (id, zh_cn, en_us)
    SELECT p.dict_code, p.dict_label, s.en_us
      FROM fb_sys_dict_data s JOIN sys_dict_data p ON s.dict_type = p.dict_type AND s.dict_value = p.dict_value;
    IF ROW_COUNT() <> 83 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'sys_dict_data: translation mismatch';
    END IF;
    DROP TEMPORARY TABLE fb_sys_dict_data;

    -- 两棵菜单按根、页面、操作建立，仅使用刚分配的主键。未授权任何角色。

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('系统管理', 0, '4', 'system', NULL, '', '1', '0', 'M', '0', '0', '', 'system');
    SET v_parent_1 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '系统管理', 'system management');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('设备管理', 0, '0', 'iot', NULL, NULL, '1', '0', 'M', '0', '0', '', 'iot');
    SET v_parent_2 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '设备管理', 'device management');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('用户管理', v_parent_1, '1', 'user', 'system/user/index', '', '1', '0', 'C', '0', '0', 'system:user:list', 'user');
    SET v_parent_3 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '用户管理', 'user management ');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('角色管理', v_parent_1, '2', 'role', 'system/role/index', '', '1', '0', 'C', '0', '0', 'system:role:list', 'peoples');
    SET v_parent_4 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '角色管理', 'Role management');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('菜单管理', v_parent_1, '3', 'menu', 'system/menu/index', '', '1', '0', 'C', '0', '0', 'system:menu:list', 'tree-table');
    SET v_parent_5 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '菜单管理', 'Menu management');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('字典管理', v_parent_1, '6', 'dict', 'system/dict/index', '', '1', '0', 'C', '0', '0', 'system:dict:list', 'dict');
    SET v_parent_6 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '字典管理', 'Dictionary management');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('参数设置', v_parent_1, '7', 'config', 'system/config/index', '', '1', '0', 'C', '0', '0', 'system:config:list', 'edit');
    SET v_parent_7 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '参数设置', 'Parameter settings');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('产品分类', v_parent_2, '2', 'category', 'iot/category/index', NULL, '1', '0', 'C', '0', '0', 'iot:category:list', 'category');
    SET v_parent_8 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '产品分类', 'Product classification');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('设备管理', v_parent_2, '5', 'device', 'iot/device/index', NULL, '1', '0', 'C', '0', '0', 'iot:device:list', 'device');
    SET v_parent_9 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '设备管理', 'device management');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('产品管理', v_parent_2, '3', 'product', 'iot/product/index', NULL, '1', '0', 'C', '0', '0', 'iot:product:list', 'product');
    SET v_parent_10 = LAST_INSERT_ID();
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '产品管理', 'product management ');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('用户查询', v_parent_3, '1', '', '', '', '1', '0', 'F', '0', '0', 'system:user:query', '#');
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '用户查询', 'User query');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('角色查询', v_parent_4, '1', '', '', '', '1', '0', 'F', '0', '0', 'system:role:query', '#');
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '角色查询', 'Role query');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('菜单查询', v_parent_5, '1', '', '', '', '1', '0', 'F', '0', '0', 'system:menu:query', '#');
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '菜单查询', 'Menu query');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('字典查询', v_parent_6, '1', '#', '', '', '1', '0', 'F', '0', '0', 'system:dict:query', '#');
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '字典查询', 'Dictionary query');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('参数查询', v_parent_7, '1', '#', '', '', '1', '0', 'F', '0', '0', 'system:config:query', '#');
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '参数查询', 'Parameter query');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('产品分类查询', v_parent_8, '1', '#', '', NULL, '1', '0', 'F', '0', '0', 'iot:category:query', '#');
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '产品分类查询', 'Product classification query');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('设备查询', v_parent_9, '1', '#', '', NULL, '1', '0', 'F', '0', '0', 'iot:device:query', '#');
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '设备查询', 'Equipment inquiry');

    INSERT INTO sys_menu (`menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`)
    VALUES ('产品查询', v_parent_10, '1', '#', '', NULL, '1', '0', 'F', '0', '0', 'iot:product:query', '#');
    INSERT INTO sys_menu_translate (id, zh_cn, en_us) VALUES (LAST_INSERT_ID(), '产品查询', 'Product inquiry');

    INSERT INTO sys_config (config_key, config_name, config_value, config_type) VALUES
    ('sys.account.captchaEnabled', '账号自助-验证码开关', @fb_captcha, 'Y'),
    ('sys.account.registerUser', '账号自助-是否开启用户注册功能', @fb_registration, 'Y');

    CALL fb300_ai('seed');
    IF (SELECT COUNT(*) FROM app_language) <> 2
       OR (SELECT COUNT(*) FROM sys_dict_type) <> 23
       OR (SELECT COUNT(*) FROM sys_dict_type_translate) <> 23
       OR (SELECT COUNT(*) FROM sys_dict_data) <> 83
       OR (SELECT COUNT(*) FROM sys_dict_data_translate) <> 83
       OR (SELECT COUNT(*) FROM sys_menu) <> 33
       OR (SELECT COUNT(*) FROM sys_menu_translate) <> 33
       OR (SELECT COUNT(*) FROM sys_config) <> 2
       OR (SELECT COUNT(*) FROM sys_user) <> 0
       OR (SELECT COUNT(*) FROM sys_user_role) <> 0
       OR (SELECT COUNT(*) FROM sys_role_menu) <> 0
       OR EXISTS (SELECT 1 FROM sys_menu m LEFT JOIN sys_menu p ON p.menu_id = m.parent_id
                   WHERE m.parent_id <> 0 AND p.menu_id IS NULL)
       OR EXISTS (SELECT 1 FROM sys_menu m LEFT JOIN sys_menu_translate t ON t.id = m.menu_id
                   WHERE t.id IS NULL OR NOT (BINARY m.menu_name <=> BINARY t.zh_cn))
       OR EXISTS (SELECT 1 FROM sys_dict_data d LEFT JOIN sys_dict_type t ON t.dict_type = d.dict_type
                   WHERE t.dict_id IS NULL) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'STOP: incomplete seed or unexpected grant';
    END IF;
    COMMIT;

    -- 停在此处。新根组织、角色、唯一保留用户 1、用户角色关系及首次改密需另行核准。
    -- 不向 sys_user 写入口令，不提供导入初始密码，不代建协议或任何调度任务。
    SELECT 'FIRST_CHANGE_HOLD' AS bootstrap_gate, 'SCHEDULE_REVIEW_REQUIRED' AS schedule_gate,
           IF(v_external, 'DELIVERY_FROZEN_NO_RETRY', 'MYSQL') AS event_gate;
END$$
DELIMITER ;

SET SESSION sql_mode = @fb300_old_mode;
CALL fb300_install_empty();
DROP PROCEDURE fb300_install_empty;
DROP PROCEDURE fb300_ai;
DROP PROCEDURE fb300_check_shape;
DROP PROCEDURE fb300_guards;
DROP PROCEDURE fb300_server;
SET SESSION group_concat_max_len = CAST(@fb300_old_length AS UNSIGNED);
SET @fb300_released = RELEASE_LOCK(@fb300_lock);
SET @fb300_database = NULL, @fb300_lock = NULL, @fb300_acquired = NULL, @fb300_old_length = NULL, @fb300_old_mode = NULL;
