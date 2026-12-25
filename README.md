> 2026-11-24 重装迁移快照：请先阅读 [重装恢复说明](docs/重装恢复说明.md)。本分支的密钥通过环境变量提供；正文中的旧环境说明需以迁移说明为准。完整数据备份另存于 MOVESPEED 硬盘。

<div align="center">

**智能简历分析、岗位匹配、知识库问答系统**

- 基于 Spring Boot 与 Vue 的智能简历分析系统的设计与实现（毕业设计）

[![Java](https://img.shields.io/badge/Java-25-orange?logo=openjdk)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.10-green?logo=springboot)](https://spring.io/projects/spring-boot)
[![Vue](https://img.shields.io/badge/Vue-3.5-42b883?logo=vuedotjs)](https://vuejs.org/)
[![Vite](https://img.shields.io/badge/Vite-7.3-646cff?logo=vite)](https://vitejs.dev/)
[![MySQL](https://img.shields.io/badge/MySQL-9.6.0-4479a1?logo=mysql)](https://www.mysql.com/)
[![Redis](https://img.shields.io/badge/Redis%20Stack-Stream%20%2B%20Vector-dc382d?logo=redis)](https://redis.io/)

</div>

---

## 项目介绍

ResumeAnalyzer 是一个面向求职者、招聘方和平台管理员的智能简历分析系统。系统围绕“简历上传解析、AI 简历评估、岗位智能匹配、企业简历投递、知识库问答、PDF 报告导出、后台运维管理”等场景展开，使用大语言模型完成简历总结、评分与建议生成，使用 Embedding + Redis Stack 向量索引支持知识库问答和岗位召回，并通过 Redis Stream 将 AI 分析、知识库向量化、PDF 导出等耗时任务异步化。

项目后端采用 Spring Boot，前端采用 Vue 3 + Element Plus。文件存储使用 MinIO，业务数据存储在 MySQL，缓存、异步任务和向量检索能力由 Redis / Redis Stack 承担。

## 系统架构

```text
┌────────────────────┐
│      Vue 前端       │
│  用户端 / 企业端 / 管理端 │
└─────────┬──────────┘
          │ HTTP / SSE
┌─────────▼──────────┐
│   Spring Boot 后端  │
│ Controller / Service │
└─────┬──────┬───────┘
      │      │
      │      ├──────────────┐
      │                     │
┌─────▼─────┐        ┌──────▼──────┐
│  MySQL    │        │    MinIO    │
│ 业务数据   │        │ 简历/知识库/PDF │
└───────────┘        └─────────────┘
      │
      │
┌─────▼────────────────────────────┐
│ Redis / Redis Stack               │
│ 缓存、Redis Stream、RediSearch 向量索引 │
└─────┬────────────────────────────┘
      │
      │ 异步消费
┌─────▼────────────────────────────┐
│ Stream Consumer                   │
│ 简历分析 / 知识库向量化 / PDF 导出      │
└─────┬────────────────────────────┘
      │
┌─────▼────────────────────────────┐
│ DeepSeek / OpenAI 兼容 Embedding API │
│ 简历分析、岗位匹配、RAG 问答            │
└──────────────────────────────────┘
```

## 技术栈

### 后端技术

| 技术 | 版本 | 说明 |
| --- | --- | --- |
| Spring Boot | 3.5.10 | 后端应用框架 |
| Java | 25 | 后端开发语言 |
| Maven | Wrapper | 后端构建工具 |
| Spring MVC | - | REST API 与 SSE 流式接口 |
| MyBatis-Plus | 3.5.15 | CRUD、复杂查询、分页与统计 |
| MyBatis-Plus | 3.5.15 | 复杂查询、分页与统计 |
| MySQL Connector | Runtime | MySQL 数据库连接 |
| Spring Data Redis | - | Redis 缓存与 Redis Stream |
| Jedis | 5.2.0 | Redis Stack / RediSearch 向量检索 |
| Apache Tika | 2.9.2 | PDF、DOC、DOCX、TXT、Markdown 文档解析 |
| Apache PDFBox | 2.0.30 | PDF 文本解析兜底 |
| Apache POI | 5.2.5 | Office 文档处理 |
| iText pdfHTML | 6.3.1 | HTML 模板转 PDF 报告 |
| Thymeleaf | - | PDF 报告 HTML 模板渲染 |
| MinIO Java SDK | 8.6.0 | S3 兼容对象存储 |
| OkHttp | 4.12.0 | DeepSeek、Embedding API HTTP 调用 |
| Spring Security | - | 安全框架，目前配置为开发阶段全接口放行 |

技术选型说明：

1. 数据库选择 MySQL，负责用户、简历、岗位、分析结果、知识库文档、消息等业务数据。
2. Redis 不只用于缓存，还用于 Redis Stream 异步任务队列，承接简历分析、PDF 导出、知识库向量化等耗时任务。
3. 知识库和岗位匹配的向量检索依赖 Redis Stack 的 RediSearch 能力，因此如果要完整运行 RAG 和岗位向量召回，建议使用 Redis Stack，而不是普通 Redis。
4. 文件不直接存入数据库，简历、知识库文档和 PDF 报告统一存储到 MinIO，数据库只保存对象路径和业务元数据。
5. AI 能力使用 OpenAI 兼容调用方式，当前配置包含 DeepSeek 聊天模型和智谱 Embedding 接口，可按需替换为其他兼容服务。

### 前端技术

| 技术 | 版本 | 说明 |
| --- | --- | --- |
| Vue | 3.5.25 | 前端 UI 框架 |
| Vite | 7.3.1 | 前端构建工具 |
| Element Plus | 2.13.2 | UI 组件库 |
| Vue Router | 5.0.3 | 路由管理 |
| Axios | 1.13.5 | HTTP 请求 |
| ECharts | 6.0.0 | 简历评分、统计图表 |
| html2canvas / jsPDF / html2pdf.js | - | 前端辅助导出与截图能力 |

## 功能特性

### 用户与权限模块

- **用户注册登录**：支持普通用户、企业用户和管理员相关页面入口。
- **个人资料维护**：支持用户信息更新、头像上传和账号删除。
- **管理后台**：支持用户管理、岗位管理、分析记录管理、系统统计和维护状态确认。

### 简历管理模块

- **多格式上传解析**：支持 PDF、DOC、DOCX、TXT 等简历文件解析，结合 Tika、PDFBox 和文本清洗逻辑提取正文。
- **文件去重**：基于 SHA-256 文件哈希识别重复上传，避免同一用户重复分析同一份有效简历。
- **对象存储**：简历原文件上传到 MinIO，业务库保存文件路径、预览地址和解析后的正文。
- **异步分析状态**：简历上传后进入 PENDING / PROCESSING / COMPLETED / FAILED 状态，前端可轮询任务进度。

### AI 简历分析模块

- **结构化分析结果**：调用 AI 生成简历摘要、亮点、五维评分、总分和分级优化建议。
- **提示词模板管理**：分析提示词位于 `src/main/resources/prompts/`，便于维护输出格式和评估口径。
- **失败重试机制**：基于 Redis Stream 自动重试失败任务，达到最大次数后记录失败原因。
- **结果查询**：支持按简历 ID 查询最新分析结果，并向前端返回结构化建议数据。

### 岗位智能匹配模块

- **岗位管理**：后台支持岗位列表、分页、新增、编辑和删除。
- **候选岗位召回**：综合文本规则、技能匹配、硬性条件和 Embedding 向量召回筛选候选岗位。
- **AI 匹配评分**：调用模型生成岗位匹配解释、分数和建议。
- **异步运行状态**：支持对单份简历触发匹配任务，并查询匹配运行状态。

### 知识库与 RAG 问答模块

- **知识库上传**：支持 PDF、DOC、DOCX、Markdown、TXT 文档上传。
- **异步向量化**：文档上传后通过 Redis Stream 触发后台分块、Embedding 和向量写入。
- **Redis Stack 向量索引**：使用 RediSearch HNSW 索引保存知识库分块向量。
- **混合检索**：RAG 查询时结合向量检索和关键词召回，提升回答命中率。
- **SSE 流式响应**：问答接口使用 `text/event-stream` 返回流式 AI 回复。

### PDF 报告导出模块

- **异步导出任务**：前端提交导出任务后立即返回 `taskId`，后台生成 PDF。
- **报告模板渲染**：使用 Thymeleaf + iText pdfHTML 将简历分析结果渲染为 PDF。
- **中文字体支持**：内置 `ZhuqueFangsong-Regular.ttf`，降低中文 PDF 乱码风险。
- **MinIO 下载链接**：PDF 生成后上传到 MinIO，并通过预签名 URL 返回下载地址。

### 企业沟通与投递模块

- **简历投递**：用户可向岗位提交简历申请。
- **企业端查看**：企业管理员可查看收到的简历投递。
- **消息中心**：支持询问消息、回复、已读、未读统计、同意和拒绝操作。
- **企业信息维护**：支持企业基础信息保存与查询。

### Redis Stream 异步任务

项目内置三条主要 Stream：

| 场景 | Stream Key | 生产者 | 消费者 |
| --- | --- | --- | --- |
| 简历 AI 分析 | `resume:analysis` | `ResumeAnalysisTaskService` | `ResumeAnalysisStreamConsumer` |
| PDF 导出 | `pdf:export` | `PdfExportService` | `PdfExportStreamConsumer` |
| 知识库向量化 | `knowledgebase:vectorize:stream` | `KnowledgeVectorizeTaskService` | `KnowledgeVectorizeStreamConsumer` |

处理策略：

- 使用 Consumer Group 支持多实例消费。
- 消息处理成功后 ACK。
- 处理失败后 ACK 原消息并重新入队，避免 pending 消息堆积。
- 使用 `stream-maxlen` 近似裁剪旧消息，控制 Redis Stream 长度。
- 任务状态落到业务表或 Redis Hash，前端通过状态接口轮询。

## 项目结构

```text
ResumeAnalyzer/
├── src/main/java/com/resume/analyzer/
│   ├── ResumeAnalyzerApplication.java      # 后端启动类
│   ├── common/                             # 统一返回、常量、异步任务状态
│   ├── config/                             # Redis、MinIO、CORS、Security、MyBatis 配置
│   ├── controller/                         # REST API 控制器
│   ├── dto/                                # 请求与响应 DTO
│   ├── entity/                             # MyBatis-Plus 数据实体
│   ├── mapper/                             # MyBatis-Plus 数据访问接口
│   ├── service/                            # 核心业务逻辑
│   └── utils/                              # PDF、分块、文档解析等工具类
│
├── src/main/resources/
│   ├── application.properties              # 应用配置
│   ├── prompts/                            # AI Prompt 模板
│   ├── templates/pdf/                      # PDF 报告模板
│   ├── fonts/                              # PDF 中文字体
│   └── static/                             # 静态资源
│
├── frontend/
│   ├── src/
│   │   ├── api/                            # Axios 请求封装与接口
│   │   ├── assets/                         # 前端资源
│   │   ├── components/                     # Vue 公共组件
│   │   ├── pages/                          # 用户端、企业端、后台页面
│   │   ├── utils/                          # 前端工具函数
│   │   ├── App.vue
│   │   └── main.js
│   ├── package.json
│   └── vite.config.js
│
├── pom.xml                                 # Maven 后端依赖
├── mvnw / mvnw.cmd                         # Maven Wrapper
└── README.md
```

## 快速开始

环境要求：

| 依赖 | 建议版本 | 必需 | 说明 |
| --- | --- | --- | --- |
| JDK | 25 | 是 | 与 `pom.xml` 中 `java.version=25` 保持一致 |
| Maven Wrapper | 项目内置 | 是 | 使用 `./mvnw` 即可 |
| Node.js | 20+ | 是 | 前端 Vite 开发环境 |
| npm | 10+ | 是 | 当前前端使用 `package-lock.json` |
| MySQL | 8.x | 是 | 业务数据库 |
| Redis Stack | 7.x | 推荐 | Redis Stream + RediSearch 向量检索 |
| MinIO | 8.x | 是 | 对象存储 |

> 如果只运行普通缓存和异步任务，普通 Redis 可以启动后端；如果要使用知识库向量检索和岗位向量召回，需要 Redis Stack。

### 1. 克隆项目

```bash
git clone <your-repository-url>
cd ResumeAnalyzer
```

### 2. 准备基础服务

请提前启动：

- MySQL：默认配置连接 `jdbc:mysql://localhost:3307/resume`
- Redis / Redis Stack：默认 `127.0.0.1:6379`
- MinIO：当前配置为 `http://localhost:9001`，bucket 为 `resume-bucket`；实际运行时请填写你的 MinIO S3 API endpoint

对应配置位于：

```text
src/main/resources/application.properties
```

数据库初始化：

```properties
spring.sql.init.mode=always
```

首次启动时，Spring Boot 执行 `src/main/resources/schema.sql` 创建缺失表结构。生产环境建议使用版本化数据库迁移工具管理 schema。

### 3. 配置本地环境

首次配置时，在项目根目录执行：

```bash
install -m 600 .env.example .env
```

在 `.env` 中填写 MySQL、MinIO、DeepSeek 和 Embedding 的实际凭据。本地 Redis Stack 默认无密码，`REDIS_PASSWORD` 留空即可。MinIO 的 `MINIO_ENDPOINT` 使用 S3 API 地址，默认是 `http://localhost:9001`。

Spring Boot 和 Docker Compose 共用项目根目录的 `.env`。文件使用与 Java Properties 兼容的 `KEY=value` 格式，值两侧无需加引号。IDEA 的运行配置应将 Working directory 设为包含 `pom.xml` 的项目根目录。

### 4. 启动后端

```bash
./mvnw spring-boot:run
```

后端默认启动于：

```text
http://localhost:8080
```

健康检查接口示例：

```text
GET /hello
GET /redis/health
GET /minio/health
```

### 5. 启动前端

```bash
cd frontend
npm install
npm run dev
```

前端默认启动于：

```text
http://localhost:5173
```

## 常用接口

| 模块 | 接口示例 | 说明 |
| --- | --- | --- |
| 用户 | `POST /user/register` | 用户注册 |
| 用户 | `POST /user/login` | 用户登录 |
| 简历 | `POST /resume/upload` | 上传简历并触发异步分析 |
| 简历 | `GET /resume/list` | 查询用户简历列表 |
| 分析 | `GET /analysis/task/{resumeId}` | 查询简历分析任务状态 |
| 分析 | `GET /analysis/resume/{id}` | 查询简历分析结果 |
| 匹配 | `POST /match/resume/{resumeId}/run` | 触发岗位匹配 |
| 匹配 | `GET /match/resume/{resumeId}` | 查询匹配结果 |
| PDF | `POST /pdf/export` | 创建 PDF 导出任务 |
| PDF | `GET /pdf/task/{taskId}` | 查询 PDF 导出状态 |
| 知识库 | `POST /knowledge/upload` | 上传知识库文档 |
| 知识库 | `POST /knowledge/force-reindex` | 重新向量化 |
| 问答 | `POST /qa/stream` | RAG 流式问答 |
| 管理 | `GET /admin/stats` | 后台统计 |

## Redis Stream 运维命令

```bash
# 查看 Stream 长度
redis-cli XLEN resume:analysis
redis-cli XLEN pdf:export
redis-cli XLEN knowledgebase:vectorize:stream

# 查看消费者组
redis-cli XINFO GROUPS resume:analysis
redis-cli XINFO GROUPS pdf:export
redis-cli XINFO GROUPS knowledgebase:vectorize:stream

# 查看 pending 消息
redis-cli XPENDING resume:analysis resume-analysis-group
redis-cli XPENDING pdf:export pdf-export-group
redis-cli XPENDING knowledgebase:vectorize:stream vectorize-group

# 查看消息内容
redis-cli XRANGE resume:analysis - + COUNT 10
```

## 常见问题

### Q: 简历上传成功，但一直显示 PENDING 或 PROCESSING？

检查 Redis 是否可连接、`ResumeAnalysisStreamConsumer` 是否启动、DeepSeek API Key 是否有效。也可以使用 `XINFO GROUPS resume:analysis` 和 `XPENDING resume:analysis resume-analysis-group` 查看 Stream 消费状态。

### Q: 知识库问答没有检索到文档？

先确认文档状态是否为 `completed`，再检查 Embedding API 是否可用、Redis Stack 是否包含 RediSearch 模块。普通 Redis 不支持当前项目使用的向量索引能力。

### Q: PDF 导出失败？

检查对应简历是否已经有分析结果，确认 MinIO bucket 存在且账号密码正确。中文显示异常时，确认字体文件存在：

```text
src/main/resources/fonts/ZhuqueFangsong-Regular.ttf
```

### Q: MySQL 表结构没有生成？

确认数据库 `resume` 已创建，连接端口、用户名和密码与 `application.properties` 一致。项目统一使用 MyBatis-Plus，表结构由 `src/main/resources/schema.sql` 初始化。

### Q: 前端请求后端失败？

检查后端是否运行在 `8080` 端口，前端请求封装位于：

```text
frontend/src/api/
```

如后端端口或代理配置发生变化，需要同步修改前端 API 配置。

## 使用场景

| 用户角色 | 使用场景 |
| --- | --- |
| 求职者 | 上传简历、查看 AI 分析报告、获取优化建议、匹配岗位 |
| 企业用户 | 发布岗位、查看收到的简历、处理投递和咨询 |
| 平台管理员 | 管理用户、岗位、分析记录、系统维护和统计数据 |

## TODO

- [x] 简历上传、解析、去重与 MinIO 存储
- [x] Redis Stream 异步简历分析
- [x] AI 结构化简历评分与优化建议
- [x] PDF 分析报告异步导出
- [x] 知识库上传、分块、Embedding 与向量化
- [x] RAG 知识库流式问答
- [x] 岗位管理与智能匹配
- [x] 企业消息、简历投递与后台管理
- [ ] 将敏感配置迁移为环境变量或配置中心注入
- [ ] 增加接口鉴权与角色级访问控制
- [ ] 补充 Docker Compose，统一启动 MySQL、Redis Stack、MinIO
- [ ] 增加核心 Service 与 Stream Consumer 的自动化测试
- [ ] 增加接口文档或 OpenAPI 配置

## 许可证

本项目用于学习、课程设计和毕业设计实践。若用于公开发布或商业部署，请自行补充许可证、鉴权、安全配置和生产环境部署规范。
