#!/bin/sh
# Linux 交付入口。固定脚本所在目录，所有路径和参数按独立实参传递。
exec python3 -I -X utf8 - "$0" "$@" <<'FASTBEE_PY'
import fcntl
import json
import os
import re
import secrets
import select
import signal
import subprocess
import sys
from pathlib import Path

APP = 'fastbee-admin.jar'
OPTIONS = ('-Dname=fastbee-admin.jar -Duser.timezone=Asia/Shanghai -Xms512m -Xmx1024m '
           '-XX:MetaspaceSize=128m -XX:MaxMetaspaceSize=512m -XX:+HeapDumpOnOutOfMemoryError '
           '-Xlog:gc -XX:NewRatio=1 -XX:SurvivorRatio=30 -XX:+UseParallelGC').split()


def configure(directory):
    if not hasattr(os, 'pidfd_open') or not hasattr(signal, 'pidfd_send_signal'):
        raise ValueError('需要支持 pidfd 的 Linux 和 Python 3.9+')
    jar = directory / APP
    home = Path(os.environ.get('JAVA_HOME', ''))
    if not home.is_absolute() or not jar.is_file() or jar.is_symlink() or not os.access(jar, os.R_OK):
        raise ValueError('请核对 JAVA_HOME 和交付目录中的 ' + APP)
    java = (home / 'bin/java').resolve(strict=True)
    if not java.is_file() or not os.access(java, os.X_OK) or not re.search(
            r'^JAVA_VERSION="21[.+"]', (home / 'release').read_text(), re.M):
        raise ValueError('JAVA_HOME 需要指向 Java 21')
    # 只验证内核支持，不向任何进程发送探测信号。
    os.close(os.pidfd_open(os.getpid()))
    return java, jar


def command(java, jar, token):
    return [str(java), *OPTIONS, '-Dfastbee.instance=' + token, '-jar', str(jar)]


def processes():
    boot = Path('/proc/sys/kernel/random/boot_id').read_text().strip()
    for folder in Path('/proc').iterdir():
        if not folder.name.isdigit():
            continue
        try:
            # JVM 可修改线程名。可读时还核对可执行文件，不能单凭 comm 排除同包实例。
            if (folder / 'comm').read_text(errors='replace').rstrip() != 'java':
                try:
                    if Path(os.readlink(folder / 'exe')).name != 'java':
                        continue
                except (FileNotFoundError, PermissionError, ProcessLookupError):
                    continue
            data = (folder / 'stat').read_bytes()
            fields = data.rsplit(b')', 1)[1].split()
            if fields[0] == b'Z':
                continue
            birth = boot + ':' + fields[19].decode()
            argv = [os.fsdecode(v) for v in (folder / 'cmdline').read_bytes().split(b'\0')[:-1]]
            exe = os.readlink(folder / 'exe')
            if not argv:
                raise ValueError('无法读取 Java 启动参数')
            yield int(folder.name), birth, exe, argv, folder / 'cwd'
        except (FileNotFoundError, ProcessLookupError):
            if folder.exists():
                raise ValueError('进程已变化，请重新核对')


def identify(java, jar, records, state):
    matches = []
    for pid, birth, exe, argv, cwd in records:
        if '-jar' not in argv:
            if any(arg.startswith('@') for arg in argv[1:]):
                raise ValueError('无法确认参数文件中的 Java 入口')
            continue
        pos = argv.index('-jar') + 1
        if pos == len(argv):
            raise ValueError('无法识别 Java 包')
        path = Path(argv[pos])
        if not path.is_absolute():
            path = cwd.resolve(strict=True) / path
        if path.resolve() == jar:
            matches.append((pid, birth, exe, argv))
    if not matches and state is None:
        return None
    if len(matches) != 1 or not isinstance(state, dict):
        raise ValueError('实例数或归属不明，请核对进程和状态文件')
    pid, birth, exe, argv = matches[0]
    token = state.get('token')
    if (not isinstance(token, str) or not re.fullmatch('[a-f0-9]{32}', token)
            or (pid, birth) != (state.get('pid'), state.get('birth'))
            or exe != str(java) or argv != command(java, jar, token)):
        raise ValueError('实例身份不符，拒绝操作')
    return pid


def launch(argv, directory):
    return subprocess.Popen(argv, cwd=directory, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                            stderr=subprocess.DEVNULL, start_new_session=True).pid


def terminate(pid, confirm):
    # 先固定内核对象，再复核归属。即使 PID 在复核后被复用也不会误发信号。
    handle = os.pidfd_open(pid)
    try:
        if confirm() != pid:
            raise ValueError('停止前实例已变化')
        wait = select.poll()
        wait.register(handle, select.POLLIN)
        signal.pidfd_send_signal(handle, signal.SIGTERM)
        events = wait.poll(30000)
        if not events or not events[0][1] & select.POLLIN:
            raise ValueError('停止超时或等待失败')
    finally:
        os.close(handle)


def control(action, java, jar, statefile):
    state = None
    if statefile.exists():
        state = json.loads(statefile.read_text())
        if not isinstance(state, dict):
            raise ValueError('实例记录无效')

    def current():
        return identify(java, jar, processes(), state)

    pid = current()
    if action == 'status':
        print('进程存在，未检查应用就绪' if pid else '未运行')
        return 0 if pid else 3
    if action in ('stop', 'restart'):
        if not pid:
            print('未运行')
            return 3
        terminate(pid, current)
        statefile.unlink()
        state = None
        print('原进程已退出')
        if action == 'stop':
            return 0
        if configure(jar.parent) != (java, jar):
            raise ValueError('停止后运行环境已变化')
    if action not in ('start', 'restart') or current():
        raise ValueError('操作无效或进程已存在')
    token = secrets.token_hex(16)
    child = launch(command(java, jar, token), jar.parent)
    print('已发起启动，正在核对进程')
    records = list(processes())
    birth = next((v[1] for v in records if v[0] == child), None)
    if not birth:
        raise ValueError('未确认新进程，可能已退出')
    state = dict(pid=child, birth=birth, token=token)
    identify(java, jar, records, state)
    with statefile.open('x') as stream:
        json.dump(state, stream)
    current()
    print('进程存在，未检查应用就绪')
    return 0


def main(args):
    if len(args) != 2 or args[1] not in ('start', 'stop', 'restart', 'status'):
        print('用法: sh fastbee.sh {start|stop|restart|status}', file=sys.stderr)
        return 2
    os.umask(0o077)
    java, jar = configure(Path(args[0]).resolve(strict=True).parent)
    state = jar.with_name('.fastbee-admin.state.json')
    if state.is_symlink():
        raise ValueError('拒绝状态文件链接')
    fd = os.open(jar.with_name('.fastbee-admin.lock'), os.O_CREAT | os.O_RDWR | os.O_NOFOLLOW, 0o600)
    with os.fdopen(fd, 'r+') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        return control(args[1], java, jar, state)


try:
    sys.exit(main(sys.argv[1:]))
except (OSError, ValueError, IndexError) as error:
    print('操作未完成，请核查进程、锁和状态文件:', error, file=sys.stderr)
    sys.exit(1)
FASTBEE_PY
