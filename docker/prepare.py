"""校验 Docker 新装副本，或将已核对的 SQL 和 Compose 写入尚未部署的 3.0.0 分发目录。"""
import argparse
import re
import shutil
import sys
from pathlib import Path
from zipfile import BadZipFile, ZipFile


DATA = Path(__file__).resolve().parent / "data"
SOURCE = DATA.parent.parent / "springboot" / "sql" / "3.0.0"
INSTALL = SOURCE / "fastbee_3.0.0.sql"
UPGRADE = SOURCE / "fastbee_2.1_update_3.0.0.sql"
COPY = Path("mysql/initdb/fastbee.sql")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def verify_app(stage):
    # 仓库中保留了早期示例产物，严禁把它们当作本次构建交付。
    with ZipFile(stage / "java/fastbee-admin.jar") as jar:
        manifest = jar.read("META-INF/MANIFEST.MF").decode("utf-8")
        config = jar.read("BOOT-INF/classes/application.yml").decode("utf-8")
        header = jar.read("BOOT-INF/classes/com/fastbee/FastBeeApplication.class")[:8]
        require("BOOT-INF/lib/fastbee-ai-3.0.0.jar" in jar.namelist(), "启动包缺少 fastbee-ai 模块")
        require("Start-Class: com.fastbee.FastBeeApplication" in manifest
                and "Spring-Boot-Version: 3." in manifest and header[:4] == b"\xca\xfe\xba\xbe"
                and int.from_bytes(header[6:], "big") == 65 and re.search(r"(?m)^  version: +3\.0\.0\s", config),
                "请使用开源版 3.0.0 的 Java 21 构建产物")
    proxy = (stage / "nginx/nginx.conf").read_text(encoding="utf-8")
    stream = re.search(r"location\s+=\s+/prod-api/ai/chat/send/stream\s*\{([^}]*)}", proxy)
    require(stream and "proxy_buffering off;" in stream[1], "Nginx 缺少助手流式代理或尚未关闭缓冲")
    web = stage / "nginx/vue"
    index = (web / "index.html").read_text(encoding="utf-8")
    entry = re.search(r'<script\b[^>]*type="module"[^>]*src="/(assets/[a-zA-Z0-9_.-]+\.js)"', index)
    require(entry and (web / entry[1]).is_file(), "缺少 Vue3 构建入口或对应资源")


def prepare(stage):
    stage = stage.resolve(strict=True)
    require(stage != DATA and stage.name == "data" and not (stage / "mysql/mysql").exists(),
            "请选择未部署的独立 data 暂存目录，不得直接修改源码样例或运行卷")
    verify_app(stage)
    require(not any((stage / COPY.parent).glob("*")), "暂存目录的 mysql/initdb 必须为空")
    compose = (DATA / "docker-compose.yml").read_text(encoding="utf-8")
    # 官网安装器的镜像仓库分支使用不同文件名，挂载和就绪条件始终来自同一份配置。
    mirror = re.sub(r'(?m)^(    image: )("?)((?:mysql|redis|nginx|zlmediakit/zlmediakit):)',
                    r'\1\2hub.fastbee.cn/\3', compose)
    mirror = mirror.replace(":-eclipse-temurin:", ":-hub.fastbee.cn/eclipse-temurin:")
    require(mirror.count("hub.fastbee.cn/") == 5, "镜像清单已变化，请核对仓库映射")
    files = {
        COPY: INSTALL.read_bytes(),
        Path("mysql/upgrade") / UPGRADE.name: UPGRADE.read_bytes(),
        Path("mysql/mysql.cnf"): (DATA / "mysql/mysql.cnf").read_bytes(),
        Path("upgrade.py"): (DATA / "upgrade.py").read_bytes(),
        Path("docker-compose.yml"): compose.encode("utf-8"),
        Path("docker-compose-fastbee.yml"): mirror.encode("utf-8"),
    }
    for path in files:
        target = stage / path
        require(target.resolve() == target and not target.exists(), f"请移走已有文件或符号链接 {path}")
    for path, content in files.items():
        target = stage / path
        target.parent.mkdir(parents=True, exist_ok=True)
        with target.open("xb") as out:
            out.write(content)
    print("已生成两个 Compose 入口及配套脚本。发布前还需核实镜像仓库、应用配置及其他部署资源。")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--sync", action="store_true", help="按权威新装文件刷新源码中的 Docker 副本")
    mode.add_argument("--stage", type=Path, help="只向独立的分发暂存目录写入首次交付文件")
    args = parser.parse_args()
    try:
        target = DATA / COPY
        if args.sync:
            require(target.resolve() == target, "Docker 副本路径异常")
            shutil.copyfile(INSTALL, target)
        require(target.read_bytes() == INSTALL.read_bytes(), "新装副本不一致，请先运行 python docker/prepare.py --sync")
        if args.stage:
            prepare(args.stage)
        else:
            print("Docker 新装副本与权威 SQL 一致。")
    except (OSError, ValueError, KeyError, BadZipFile) as exc:
        sys.exit(f"准备失败。{exc}")


if __name__ == "__main__":
    main()
