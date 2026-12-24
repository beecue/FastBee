"""FastBee Docker 存量升级。先在同镜像、无网络的临时容器恢复和演练，显式 --apply 才修改原库。"""
import argparse
import os
import re
import secrets
import subprocess
import sys
import tempfile
import time
from pathlib import Path


DATA = Path(__file__).resolve().parent
NAME = "fastbee_2.1_update_3.0.0.sql"
SQL = DATA / "mysql" / "upgrade" / NAME
if not SQL.is_file():
    SQL = DATA.parent.parent / "springboot" / "sql" / "3.0.0" / NAME

# 密码仅由容器内的客户端继承。禁止在命令行、备份名或报错中回显认证信息。
CLIENT = ('export MYSQL_PWD="${MYSQL_ROOT_PASSWORD:?}"; '
          'exec "$@"')
OPTIONS = ("--no-defaults", "--protocol=TCP", "--host=127.0.0.1",
           "--user=root", "--default-character-set=utf8mb4")
IDENTITY = """SELECT @@server_uuid, VERSION(), @@lower_case_table_names,
       default_character_set_name, default_collation_name,
       (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()),
       (SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema=DATABASE()) +
       (SELECT COUNT(*) FROM information_schema.views WHERE table_schema=DATABASE()) +
       (SELECT COUNT(*) FROM information_schema.events WHERE event_schema=DATABASE()) +
       (SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE())
FROM information_schema.schemata WHERE schema_name=DATABASE()"""


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def docker(*args, source=None, output=None, env=None):
    run = subprocess.run(["docker", *args], stdin=source or subprocess.DEVNULL,
                         stdout=output or subprocess.PIPE, stderr=subprocess.PIPE,
                         env=env, check=False)
    if run.returncode:
        # 仅显示脚本主动抛出的诊断，其他错误可能包含业务列值。
        message = re.search(rb"ERROR 1644 [^\r\n]+", run.stderr)
        reason = message[0].decode("utf-8", "replace") if message else f"Docker {args[0]} 失败，退出码 {run.returncode}"
        raise RuntimeError(reason)
    return (run.stdout or b"").decode("utf-8").strip()


def mysql(container, query=None, source=None):
    args = ["exec", "-i", container, "sh", "-ec", CLIENT, "sh", "mysql", *OPTIONS,
            "--batch", "--raw", "--skip-column-names", "--skip-reconnect", "--connect-timeout=4", "fastbee"]
    if query:
        args[-1:-1] = ["-e", query]
    return docker(*args, source=source)


def identify(container):
    fields = mysql(container, IDENTITY).split("\t")
    require(len(fields) == 7 and re.fullmatch(r"[a-f0-9-]{36}", fields[0]), "无法确定实例身份")
    require(re.fullmatch(r"5\.7\.35|8\.0\.(?:1[6-9]|[2-9]\d|[1-9]\d{2,})", fields[1]), "实例版本不匹配")
    require(fields[2] in ("0", "1") and all(re.fullmatch("[a-z0-9_]+", s) for s in fields[3:5]),
            "大小写设置或字符集不受支持")
    require(fields[5] in ("63", "70", "74") and fields[6] == "0", "非标准来源、存在未清理的过程或有其他依赖")
    return fields


def dump(container, version, output):
    options = ["--single-transaction", "--hex-blob", "--skip-comments", "--skip-dump-date",
               "--no-tablespaces", "--set-gtid-purged=OFF", "--order-by-primary", "--quick"]
    if version.startswith("8."):
        options.append("--skip-column-statistics")
    docker("exec", container, "sh", "-ec", CLIENT, "sh", "mysqldump", *OPTIONS,
           *options, "fastbee", output=output)
    output.flush()
    require(output.tell() > 0, "备份为空")


def compare_dump(container, version, backup):
    with tempfile.TemporaryFile(dir=backup.parent) as out:
        dump(container, version, out)
        out.seek(0)
        with backup.open("rb") as original:
            while True:
                chunk = original.read(1024 * 1024)
                require(chunk == out.read(1024 * 1024), "备份与复核导出不同，已停止")
                if not chunk:
                    return


def rehearse(image, info, backup, script):
    # 新容器仅通过 docker exec 使用本机回环。数据卷随此临时容器一并释放。
    replica = docker("run", "--rm", "-d", "--network=none", "--env", "MYSQL_ROOT_PASSWORD",
                     "--env", "MYSQL_DATABASE=fastbee", image, "--event-scheduler=OFF",
                     "--skip-log-bin", "--lower-case-table-names=" + info[2],
                     "--character-set-server=" + info[3], "--collation-server=" + info[4],
                     env={**os.environ, "MYSQL_ROOT_PASSWORD": secrets.token_urlsafe(32)})
    require(re.fullmatch("[a-f0-9]{64}", replica), "无法确认临时容器 ID")
    try:
        for _ in range(60):
            try:
                if mysql(replica, "SELECT 1") == "1":
                    break
            except RuntimeError:
                pass
            time.sleep(2)
        else:
            raise RuntimeError("恢复副本启动超时")
        with backup.open("rb") as source:
            mysql(replica, source=source)
        restored = identify(replica)
        require(restored[0] != info[0] and restored[1:] == info[1:], "恢复实例身份或结构不符")
        compare_dump(replica, info[1], backup)
        with script.open("rb") as source:
            result = mysql(replica, source=source)
        require(result.endswith(("\tRECONCILE_WITH_BACKUP", "\tCHECK_ONLY")), "演练结果不完整")
        return result
    finally:
        docker("stop", "--time", "60", replica)


def upgrade(container, destination, apply):
    # 一次解析后始终使用容器和镜像的不可变 ID。已有卷不切换 MySQL 版本。
    template = '{{.Id}} {{.Image}} {{.State.Running}} {{index .Config.Labels "com.docker.compose.service"}}'
    identity = docker("inspect", "--type=container", "--format", template, container).split()
    require(len(identity) == 4 and identity[2:] == ["true", "mysql"]
            and re.fullmatch("[a-f0-9]{64}", identity[0]) and re.fullmatch("sha256:[a-f0-9]{64}", identity[1]),
            "请选择运行中的 FastBee Compose mysql 服务")
    target, image = identity[:2]
    info = identify(target)
    folder = Path(tempfile.mkdtemp(prefix="fastbee-300-", dir=destination))
    backup, script = folder / "fastbee.sql", folder / NAME
    script.write_bytes(SQL.read_bytes())
    print("本次备份和升级文件保留在", folder, flush=True)
    partial = folder / "fastbee.sql.partial"
    with partial.open("xb") as out:
        dump(target, info[1], out)
        os.fsync(out.fileno())
    partial.rename(backup)
    checked_sql = script.read_bytes()
    result = rehearse(image, info, backup, script)
    print("备份恢复、内容比较和副本升级演练通过。")
    if result.endswith("\tCHECK_ONLY"):
        print("结构已完成，无需写入原库。")
        return
    if not apply:
        print("仅演练，未升级原库。")
        return
    require(identify(target) == info, "原库身份或状态变化")
    compare_dump(target, info[1], backup)
    print("开始升级原库。若中断，保留现场并核对恢复点，勿自动重试。", flush=True)
    with script.open("rb") as source:
        require(source.read() == checked_sql, "演练后升级文件发生变化")
        source.seek(0)
        require(mysql(target, source=source) == result, "原库与演练结果不同，请保持停写并核查")
    print("升级完成，请核对业务数据后再启动应用。")


def main():
    parser = argparse.ArgumentParser(description="仅适用于已停写的 FastBee Docker 专用库 fastbee，默认只备份和演练")
    parser.add_argument("--container", required=True, help="原 MySQL 服务的容器名或 ID")
    parser.add_argument("--backup-dir", required=True, type=Path, help="已存在、空间充足且仅管理员可访问的备份目录")
    parser.add_argument("--apply", action="store_true", help="确认已停写并核对目标，演练成功后升级原库")
    args = parser.parse_args()
    if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_.-]*", args.container):
        parser.error("容器名无效")
    if not args.backup_dir.is_dir() or not SQL.is_file():
        parser.error("请检查备份目录和升级 SQL")
    os.umask(0o077)
    try:
        upgrade(args.container, args.backup_dir.resolve(), args.apply)
    except (RuntimeError, OSError) as exc:
        sys.exit(f"升级已停止。{exc}")


if __name__ == "__main__":
    main()
