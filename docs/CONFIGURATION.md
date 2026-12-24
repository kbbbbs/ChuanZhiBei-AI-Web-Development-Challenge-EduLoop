# 本地评审配置

从[项目首页](../README.md)的命令启动。这个版本使用 scripts/review.py 创建独立的合成试用数据。旧的开发脚本和普通安装向导有不同用途，请勿混用数据目录。

## 环境与启动

- Java 21+，Maven 3.9，Node.js 22.12+ 或 24，Python 3.10+。前端版本以 [lock 文件](../ai-learning-frontend/package-lock.json) 为准，后端依赖见 [pom.xml](../ai-learning-backend/pom.xml)。
- Python 启动器继承当前终端的环境变量。启动前在同一个终端配置服务，或在本机安全的环境变量管理器中设置。[变量清单](../.env.example) 只作参考。启动器不会读取个人配置文件。
- 如果当前终端用的是系统自带 Java，请确认 JAVA_HOME、mvn -version 和 java -version 一致。
- 数据目录为 ai-learning-backend/data/review-10037，包含本机初始化 SQL、数据库及文档。初始化时仅保存试用密码的 BCrypt 校验值，重启沿用现有数据库。每次启动都重新生成进程级 JWT 签名密钥，重启后重新登录。
- 同一台机器不要同时用两个服务打开同一个 H2 文件。默认端口被占用时，使用 python scripts/review.py --port 18082，并在运行前端的终端把 EDULOOP_DEV_BACKEND 设为 http://127.0.0.1:18082 。前端端口可用 npm run dev -- --config vite.local-test.config.js --port 24689 指定。
- 试用账号共用一个本地密码。仅用于回环地址和合成数据，请勿直接暴露在公网。

## 模型服务

| 用途 | 环境变量 | 检查方法 |
|---|---|---|
| 内容生成 | AI_GENERATION_BASE_URL、AI_GENERATION_MODEL、AI_GENERATION_API_KEY | 在备课里先生成小范围内容，核验结果和引用 |
| 任务规划 | AI_PLANNING_BASE_URL、AI_PLANNING_MODEL、AI_PLANNING_API_KEY | 验证只读查询和需要确认的写操作。可在模型设置中明确选择整组继承生成模型，独立配置时提供完整的一组 |
| 向量检索 | RAG_EMBEDDING_ENABLED、RAG_EMBEDDING_BASE_URL、RAG_EMBEDDING_MODEL、RAG_EMBEDDING_API_KEY | 开启向量化时设置 RAG_EMBEDDING_ENABLED=true，索引完成后用不同措辞检索同一概念 |
| 文档识别 | OCR_BASE_URL、OCR_MODEL、OCR_API_KEY | 选有公式的讲义页，对照原页检查识别结果 |

接入前确认服务支持项目适配器使用的调用协议。为每个服务配置匹配的模型名和凭证。模型调用可能产生费用，请自定限额。上传文件前核对使用许可和隐私范围。仓库内提供的是项目编写的示例材料。

## 验证与故障处理

1. 登录失败时核对终端是否使用评审启动器、端口是否匹配，密码是否为首次初始化时设置的值。浏览器留有其他实例的登录态时，换独立会话重试。
2. 首次启动见不到示例课程时，检查后端是否加载本地 scene.sql，确认角色及账号。管理员、教师和学生看到的栏目不同。
3. 如果模型服务未开通，使用本地教学班、预置考核和课时阅读进行核验。AI 验证需另行配置。可先通过[组件规范](../ai-learning-backend/src/main/resources/learning-content/r19/README.md)检查静态示例。
4. 若需另一套空白实例，使用独立克隆并另设端口，保留原有目录。切勿上传数据库、诊断日志或试用凭证。
