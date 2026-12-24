"""Start a localhost-only EduLoop review with reproducible synthetic data."""
import argparse
import getpass
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys

import bcrypt

from competition.unified import seed
from competition.unified.assessment import generate


BACKEND = Path(__file__).resolve().parents[1] / "ai-learning-backend"
PROFILE = BACKEND / "data" / "review-10037"


def seed_file(directory, ask):
    """Keep one seed per local database. Never reset an existing evaluation."""
    directory.mkdir(parents=True, exist_ok=True)
    result = directory / "scene.sql"
    if result.is_file():
        return result
    if (directory / "academy.mv.db").exists():
        raise ValueError("已有评审库但缺少初始化文件，请先核对本地目录。")
    chosen = ask()
    if len(chosen) < 12 or len(chosen.encode()) > 72:
        raise ValueError("请使用至少 12 个字符且不超过 72 字节的独立试用密码。")
    verifier = bcrypt.hashpw(chosen.encode(), bcrypt.gensalt(rounds=10, prefix=b"2a")).decode()
    base = (seed.RES / "contest-demo-seed.sql").read_text(encoding="utf-8")
    # The December scenario provides its own teacher and students.
    base = "\n".join(line for line in base.splitlines()
                     if not (line.startswith("INSERT INTO `t_user") and re.search(r"SELECT [23],", line)))
    scene = "\n".join((base, seed.build(), generate.build(), ""))
    if scene.count("!LOCAL_SETUP_REQUIRED!") != 18:
        raise ValueError("示例账号数量异常，未写入数据库。")
    with result.open("x", encoding="utf-8", newline="\n") as stream:
        stream.write(scene.replace("!LOCAL_SETUP_REQUIRED!", verifier))
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8082)
    args = parser.parse_args()
    jar = BACKEND / "target" / "ai-learning-backend-0.0.1-SNAPSHOT.jar"
    if not jar.is_file():
        sys.exit("请先在 ai-learning-backend 目录运行 mvn -DskipTests package。")
    if not 1024 <= args.port <= 65535:
        sys.exit("请选择 1024 至 65535 之间的端口。")
    try:
        seed_file(PROFILE, lambda: getpass.getpass("首次运行，请为本地评审账号设置独立试用密码（至少12个字符）: "))
    except ValueError as ex:
        sys.exit(str(ex))
    java = "java.exe" if os.name == "nt" else "java"
    if os.environ.get("JAVA_HOME"):
        java = str(Path(os.environ["JAVA_HOME"]) / "bin" / java)
    env = dict(os.environ, JWT_SECRET=secrets.token_urlsafe(48))
    print(f"本地评审后端 http://127.0.0.1:{args.port} ，等待 Spring Boot 完成启动。", flush=True)
    cmd = [java, "-jar", str(jar), "--spring.profiles.active=contest-demo",
           "--server.address=127.0.0.1", f"--server.port={args.port}",
           "--spring.datasource.url=jdbc:h2:file:./data/review-10037/academy;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE",
           "--spring.sql.init.data-locations=file:./data/review-10037/scene.sql",
           "--rag.storage-path=./data/review-10037/documents"]
    try:
        return subprocess.call(cmd, env=env, cwd=BACKEND)
    except KeyboardInterrupt:
        return 130


if __name__ == "__main__":
    sys.exit(main())

