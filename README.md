# 智教云环 · EduLoop

第九届传智杯 AI WEB 网页开发挑战赛（10037）参赛作品 · [赛道说明](https://www.boxuegu.com/matchTrack/detail/?id=10037)

同一门课开了两个教学班。一班准备上机，二班还在推导公式。教师可以从同一套讲义生成不同的课件草稿，按班发布完整版本。学生在课时里先预测、再动手验证，教师可以回看哪一步出现了误解。

## 参赛团队

- 学校：中国石油大学（北京）克拉玛依校区
- 成员：商凯博、孙铭远、孙诠羽

## 在本机体验《人工智能基础》

准备 JDK 21 或更高版本、Maven 3.9、Node.js 22.12+ 或 24、npm、Python 3.10+ 和 Git。请将 JAVA_HOME 指向 JDK，确认 mvn -version 使用的是同一个 JDK。首次安装需要下载依赖。示例库只监听本机，使用独立 H2 数据目录，无需预先安装 MySQL。

~~~sh
git clone https://github.com/kbbbbs/ChuanZhiBei-AI-Web-Development-Challenge-EduLoop.git
cd ChuanZhiBei-AI-Web-Development-Challenge-EduLoop
python -m pip install -r scripts/requirements-review.txt
mvn -f ai-learning-backend/pom.xml -DskipTests package
python scripts/review.py
~~~

首次启动时，在终端按提示设置一个专用于本地合成账号的密码。输入时不回显，至少 12 个字符，最多 72 字节。建议使用新的 Python 虚拟环境。后端默认地址为 http://127.0.0.1:8082 。在仓库根目录另开一个终端运行前端。

~~~sh
cd ai-learning-frontend
npm ci
npm run dev -- --config vite.local-test.config.js
~~~

打开 [本地登录页](http://127.0.0.1:24679/login)。以下账号共用你刚刚设置的试用密码。切换身份时请退出原账号，或使用独立浏览器会话。

| 身份 | 登录名 | 建议体验 |
|---|---|---|
| 教师 | teacher | 工作台选择《人工智能基础》，查看两个教学班、作业考试及学情 |
| 一班学生 | student1 至 student8 | 进入「课程学习 → 我的课程」，阅读第四章并查看自己的学习记录 |
| 二班学生 | student9 至 student16 | 对照本班与一班的教学内容和作答记录 |
| 管理员 | admin | 查看平台设置与模型服务配置，使用自己的服务凭证 |

**首次运行生成的是录制前的合成场景。** 它包含 8 章、16 课时、两个教学班、合成作业和考试记录。第 4.2 节从“学习率与收敛 · 实验导读”开始。视频中的上传、模型生成、发布和作答需要在本机完成，仓库不包含在线实例的数据库或模型凭证。

## 复现视频里的教学过程

1. **准备知识库。** 教师进入知识库，选择课程，将 [预置讲义和幻灯片](examples/course/preloaded) 加入课程，再上传 [两页教学大纲](examples/course/live/人工智能基础_本学期教学大纲.pdf)。核对原页和解析结果，按需要设置学生访问范围。
2. **验证资料与工具调用。** 在智能助手中询问“人工智能基础有几章、多少个课时”，对照课程目录。也可以要求打开学情分析。对会改变课程的操作，先核对待确认内容。
3. **生成并审核。** 在智能备课中选择相关讲义，要求在学习率小节加入预测和调参实验。以损失函数 f(x)=x² 为例，起点 −4、学习率 0.75 时，两次更新应为 −4 → 2 → −1，损失为 16 → 4 → 1。确认草稿内容及章节完整性。
4. **按班发布。** 进入教学班管理，为一班选定完整课件版本并发布，二班保留原有版本。分别以两个班的学生身份查看课时。
5. **回看学情。** 学生先预测再调参，教师按班查看学习记录，结合历史答卷核对实际错误。互动学习记录与正式考试分数分开。

没有配置模型时仍可试用登录、课程、教学班和预置数据。生成、语义检索和 OCR 等依赖对应服务。参见 [模型配置与本地数据边界](docs/CONFIGURATION.md)。常规安装可参考 [Docker 与 MySQL](docs/deployment/docker.md)。

## 代码与架构

| 模块 | 关键实现 |
|---|---|
| Web 前端 | Vue 3、Vite、Pinia、Element Plus、ECharts。[路由与权限入口](ai-learning-frontend/src/router)、[按角色导航](ai-learning-frontend/src/layout/navigation.js)、[课时渲染与互动](ai-learning-frontend/src/components/learning) |
| 教学服务 | Java 21、Spring Boot、MyBatis-Plus。[智能备课](ai-learning-backend/src/main/java/com/cupk/aiacademy/preparation)、[互动发布与学习记录](ai-learning-backend/src/main/java/com/cupk/aiacademy/learning)、[学情分析](ai-learning-backend/src/main/java/com/cupk/aiacademy/analysis) |
| 课程资料与教学助手 | [原生 RAG](ai-learning-backend/src/main/java/com/cupk/aiacademy/rag) 保存页和段落的定位信息，组合检索并核验授权。[Agent](ai-learning-backend/src/main/java/com/cupk/aiacademy/agent) 选择业务工具并在执行前核对权限 |
| 互动协议 | [组件目录、Schema 和样例](ai-learning-backend/src/main/resources/learning-content/r19) 约束七类活动。浏览器本地计算实验结果，服务端校验配置、课件版本及作答归属 |
| 存储与演示场景 | [数据库迁移](ai-learning-backend/src/main/resources/db/migration)、[课程与考核生成器](scripts/competition/unified)、[本机启动入口](scripts/review.py) |

## 验证

在仓库根目录运行下列检查。后端测试需要在后端目录运行，个别真实服务测试依赖额外环境和资料。前端命令假设已执行 npm ci。

~~~sh
python -B scripts/test_review.py
python -B -m unittest discover -s scripts/competition/unified -p test_seed.py
python scripts/competition/validate_r19_interactive_contract.py
cd ai-learning-backend
mvn test
cd ../ai-learning-frontend
npm run build
~~~

[版本来源与验证范围](docs/RELEASE.md) 说明了公开 Git 历史、示例数据和测试边界。请勿将本机数据库、上传资料或模型凭证推送到公开仓库。
