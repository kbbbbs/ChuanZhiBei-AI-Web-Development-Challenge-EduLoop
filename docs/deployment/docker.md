# Docker 常规安装

此路径用于独立的 MySQL 安装。它不会生成比赛用的 H2 课程。复现演示请使用[本地评审说明](../../README.md)。

需要 Docker Engine、Compose v2 及可拉取依赖的网络。所有命令都从仓库根目录运行。

1. 使用本地密钥管理方式准备两个单行文件 deploy/secrets/managed-db-password 和 deploy/secrets/mysql-root-password。分别使用独立随机值，限制目录读取权限。不要将这些文件提交到仓库。
2. 先检查再启动。默认只将 Web 端口映射到本机 18080。

~~~sh
docker compose -f compose.yaml -f compose.mysql.yaml config --quiet
docker compose -f compose.yaml -f compose.mysql.yaml up -d --build
docker compose -f compose.yaml -f compose.mysql.yaml ps
~~~

3. 打开 http://127.0.0.1:18080 ，首次安装根据向导配置管理员及模型。在可信终端中用下列命令获取本次安装码。请勿截图或分享终端输出。

~~~sh
docker compose -f compose.yaml -f compose.mysql.yaml exec backend java -jar /app/backend.jar --installation-code
~~~

4. 需要停止时使用 docker compose -f compose.yaml -f compose.mysql.yaml stop，保留数据卷。不要删除私有配置、数据库或上传文件卷。
5. 另有独立数据库的部署可以仅用 compose.yaml，由安装向导连接可访问的外部 MySQL。更换域名时一并配置可信来源、反向代理和访问控制。

当前发布验证主要使用本地 H2 路径。Docker、MySQL 和公网可用性需在目标环境另行验证。
