<!-- markdownlint-disable MD033 MD041 -->
<div align="center">

# AI-OJ · 单体智能在线评测平台

**JDK 21 · Spring Boot 3 · MySQL/Redis · Vue 3 · Rust 评测沙箱**

题库、多语言评测、比赛排行、AI 辅助解题与智能出题，单体部署开箱即用。

[![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.13-6DB33F?logo=springboot)](https://spring.io/projects/spring-boot)
[![Vue](https://img.shields.io/badge/Vue-3.5-42B883?logo=vuedotjs)](https://vuejs.org/)
[![Rust](https://img.shields.io/badge/Rust-sandbox-000000?logo=rust)](https://www.rust-lang.org/)
[![Docker](https://img.shields.io/badge/Docker%20Compose-ready-2496ED?logo=docker)](https://docs.docker.com/compose/)
[![License](https://img.shields.io/badge/license-MIT-blue)](./LICENSE)

</div>

---

## 目录

- [项目简介](#项目简介)
- [功能特性](#功能特性)
- [系统架构](#系统架构)
- [技术栈](#技术栈)
- [快速开始](#快速开始)
- [访问入口与默认账号](#访问入口与默认账号)
- [配置项](#配置项)
- [判题沙箱](#判题沙箱)
- [API 文档与鉴权](#api-文档与鉴权)
- [本地开发](#本地开发)
- [目录结构](#目录结构)
- [数据库](#数据库)
- [核心链路](#核心链路)
- [可靠性设计](#可靠性设计)
- [部署到 k3s](#部署到-k3s)
- [测试](#测试)
- [安全说明](#安全说明)
- [许可证](#许可证)

## 项目简介

AI-OJ 是一个面向教学与自学的在线判题系统。`monolith` 分支把原有的多个业务微服务合并为**一个 Spring Boot 应用** `ai-oj-server`，运行时只依赖 **MySQL + Redis**：

- 去掉了 Nacos、RocketMQ、Elasticsearch、MinIO、Seata、Sentinel 以及网关，服务间调用改为进程内调用；
- 文件存储改为本地磁盘 + 短时签名下载；
- 评测统一使用 **isolate 进程隔离**，不再需要 Docker socket 或 DinD；
- 保留 Quartz 集群调度、RBAC、WebSocket 判题进度、业务日志、幂等与 Outbox 机制。

整个系统由五个容器组成：`mysql`、`redis`、`server`、`sandbox`、`frontend`。

## 功能特性

| 模块 | 能力 |
| --- | --- |
| 认证与权限 | 图形验证码、JWT（默认 720 分钟）、刷新与登出黑名单、登录失败 5 次锁定 5 分钟、注册 IP 限流、RBAC 角色/权限 |
| 题库 | 题目标签与分页、详情/列表多级缓存、Excel 导入导出、测试用例管理 |
| 判题 | 7 种语言、编译与运行分离、AC/WA/PE/TLE/MLE/OLE/RE/CE/SE、SPJ、ACM/OI 计分、自测运行 |
| 比赛 | 报名与比赛状态机、封榜快照、排行榜缓存、判题结果事件联动计分 |
| AI | 通义千问对话（SSE 流式）、AI 出题、每用户每分钟限流、多轮上下文 |
| 文件 | 分片上传、断点续传、签名下载、头像公开访问、过期分片清理 |
| 可靠性 | 提交幂等锁、判题进度 Redis 缓存、结果 Outbox 重发、卡死提交扫描、判题死信处理、Quartz 集群调度 |
| 观测 | 登录日志、操作日志（保留 90 天）、统一异常与返回体、Knife4j 接口文档 |

## 系统架构

```text
                    ┌─────────────────────────────┐
  浏览器 / WebSocket │  frontend (nginx:80)        │
                    │  静态资源 + /api /ws /files │
                    └──────────────┬──────────────┘
                                   │
                    ┌──────────────▼──────────────┐
                    │  server (Spring Boot:8080)  │
                    │  认证/RBAC · 题库 · 比赛     │
                    │  判题调度 · AI · 文件 · 日志 │
                    └───────┬──────────┬──────────┘
                            │          │
                 ┌──────────▼──┐   ┌───▼────────────┐
                 │ mysql:3306  │   │ redis:6379     │
                 │ ai_oj_      │   │ 缓存/锁/队列   │
                 │ monolith    │   │ 进度/黑名单    │
                 └─────────────┘   └────────────────┘
                            │
                    ┌───────▼─────────────────────┐
                    │ sandbox (Rust HTTP:8000)    │
                    │ isolate 进程隔离 · 无 socket │
                    └─────────────────────────────┘
```

## 技术栈

| 层次 | 选型 |
| --- | --- |
| 后端 | JDK 21、Spring Boot 3.3.13、Spring MVC、Spring WebSocket、Spring AI Alibaba 1.0.0.4（DashScope 通义千问） |
| 数据访问 | MyBatis-Plus 3.5.7、HikariCP、MySQL 8.0 |
| 中间件 | Redis 7（缓存、Redisson 3.39 分布式锁、验证码、令牌黑名单、判题进度） |
| 调度 | Quartz（JDBC 集群存储，`QRTZ_` 表） |
| 安全 | Spring Security、JJWT 0.12.6、BCrypt、图形验证码 |
| 文档 | Knife4j 4.5.0 / OpenAPI 3 |
| 工具 | Hutool 5.8、EasyExcel 4.0、Lombok |
| 前端 | Vue 3.5.13、Vite 5.4、Element Plus 2.9、Pinia、Vue Router、Monaco Editor、ECharts、markdown-it + KaTeX + Mermaid |
| 沙箱 | Rust（axum）+ isolate 2.7，镜像内预装 GCC/G++、JDK 21、Python 3、Go、Node、Rust |
| 部署 | Docker Compose、k3s + Jenkins（BuildKit 直写 containerd） |

## 快速开始

### 前置条件

- Docker 24+ 与 Docker Compose v2
- 建议 4 核 8G 以上；首次构建需要拉取基础镜像与依赖

### 一键启动

```bash
cd ai-oj

# 1. 准备环境变量（首次）
cp .env.example .env
# 生产环境务必修改数据库/Redis/JWT/沙箱令牌

# 2. 构建并启动五个容器
docker compose up -d --build

# 3. 查看状态（全部为 healthy）
docker compose ps
```

首次启动时 MySQL 会自动执行 `docker/mysql/init/` 下的脚本，创建 `ai_oj_monolith` 数据库、业务表、11 张 `QRTZ_` 表并写入管理员与权限种子数据。

### 常用命令

```bash
docker compose logs -f server    # 服务端日志
docker compose logs -f sandbox   # 沙箱日志
docker compose down              # 停止（保留数据卷）
docker compose down -v           # 停止并清空数据（重新初始化数据库）
```

## 访问入口与默认账号

| 入口 | 地址 |
| --- | --- |
| 前端 | <http://127.0.0.1:18000> |
| 服务端 API | <http://127.0.0.1:28080/api> |
| 接口文档 | <http://127.0.0.1:28080/doc.html> |
| MySQL | `127.0.0.1:13306`（库 `ai_oj_monolith`） |
| Redis | `127.0.0.1:16379` |
| 沙箱 | 仅容器网络内 `sandbox:8000`，不发布宿主端口 |

默认管理员：`admin / admin123`（登录需先获取图形验证码）。登录后请立即修改密码。

> 宿主端口可通过 `.env` 的 `MONOLITH_FRONTEND_PORT`、`MONOLITH_SERVER_PORT`、`MONOLITH_MYSQL_PORT`、`MONOLITH_REDIS_PORT` 调整。

## 配置项

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `MYSQL_ROOT_PASSWORD` | `root123456` | MySQL root 密码 |
| `REDIS_PASSWORD` | `redis123456` | Redis 密码 |
| `JWT_SECRET` | 内置开发密钥 | Base64 编码的 HS256 密钥，生产必须替换 |
| `JWT_EXPIRE_MINUTES` | `720` | 令牌有效期 |
| `FILE_DOWNLOAD_SECRET` | 空 | 下载签名密钥，空则复用 JWT 密钥 |
| `SANDBOX_API_TOKEN` | 开发占位符 | 服务端调用沙箱的令牌 |
| `DASHSCOPE_API_KEY` | 空 | 阿里云百炼 API Key，仅 AI 功能需要 |
| `DASHSCOPE_MODEL` | `qwen-plus` | 对话模型 |
| `DASHSCOPE_GENERATE_MODEL` | `qwen-plus-latest` | 出题模型 |
| `SANDBOX_CORE_PARALLEL` | `2` | 沙箱常驻并发 |
| `SANDBOX_MAX_PARALLEL` | `4` | 沙箱峰值并发，需与 `judge_sandbox.max_parallel` 一致 |
| `SERVER_JAVA_OPTS` | `-Xms256m -Xmx768m` | 服务端 JVM 参数 |

更多服务端参数见 [`application.yml`](ai-oj-server/src/main/resources/application.yml)，环境变量示例见 [`.env.example`](.env.example)。

## 判题沙箱

沙箱是独立的 Rust HTTP 服务（`ai-oj-sandbox/`），提供两个接口：

- `POST /judge`：批量用例评测，返回每例状态、耗时、内存与总分；
- `POST /run`：单次自测运行，不落库。

隔离实现为 **isolate 2.7**：每个用例在独立 box 中编译/运行，通过 cgroup v2 限制 CPU 与内存，`isolate.conf` 中 box 从 UID/GID 60000 起分配。容器不挂载 Docker socket，也不需要 DinD。

| 语言 | 编译 | 时间系数 | 内存系数 |
| --- | --- | --- | --- |
| C / C++ | `gcc -O2` / `g++ -O2` | 1.0 | 1.0 |
| Java | `javac` | 2.0 | 2.0 |
| Python 3 | 解释执行 | 3.0 | 1.0 |
| Go | `go build` | 1.0 | 1.0 |
| JavaScript | Node 解释执行 | 2.0 | 1.0 |
| Rust | `rustc -O` | 1.0 | 1.0 |

> 沙箱以 `privileged` 运行，这是 isolate 管理 namespace/mount/cgroup 的前提。生产环境建议将沙箱放到专用节点，并限制其网络与宿主权限。

## API 文档与鉴权

- Swagger/Knife4j：`/doc.html`，OpenAPI JSON：`/v3/api-docs`
- 白名单接口：验证码、登录、注册、刷新令牌、题目与比赛只读、签名下载、头像、`/ws/**`、文档
- 其余接口需请求头 `Authorization: Bearer <token>`
- 管理接口按 `@PreAuthorize` 校验权限标识，例如 `user:list`、`problem:create`、`judge:submission:rejudge`

登录流程：

```bash
# 1. 获取验证码
curl http://127.0.0.1:28080/api/auth/captcha

# 2. 提交登录（captchaCode 为图片中的字符）
curl -X POST http://127.0.0.1:28080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123","captchaKey":"<key>","captchaCode":"<code>"}'
```

## 本地开发

```bash
# 1. 只启动 MySQL 与 Redis
docker compose up -d mysql redis

# 2. 安装依赖并启动后端（宿主机需 JDK 21 + Maven 3.9）
mvn -pl ai-oj-server -am install -DskipTests
MYSQL_HOST=127.0.0.1 MYSQL_PORT=13306 \
REDIS_HOST=127.0.0.1 REDIS_PORT=16379 \
mvn -pl ai-oj-server spring-boot:run

# 3. 启动前端（Node 20+）
cd ai-oj-frontend
npm install
npm run dev
```

前端 Vite 已将 `/api`、`/ws`、`/files` 代理到 `http://localhost:8080`。判题需要沙箱，建议直接用 `docker compose up -d sandbox` 并保证服务端能访问 `http://sandbox:8000`；在宿主机运行时需相应调整 `judge_sandbox` 的 `base_url`。

## 目录结构

```text
ai-oj/
├── ai-oj-common/          # 公共模块：统一返回体、异常、常量、Redis/Web 配置
│   ├── ai-oj-common-core/
│   └── ai-oj-common-web/
├── ai-oj-api/             # 跨模块 DTO / 契约
├── ai-oj-server/          # 单体服务端：auth/problem/judge/contest/ai/file/log
│   └── src/main/resources/application.yml
├── ai-oj-frontend/        # Vue 3 + Vite + Element Plus
├── ai-oj-sandbox/         # Rust 判题沙箱（isolate）
├── docker/
│   ├── mysql/init/        # 数据库初始化脚本（01~08，种子数据最后执行）
│   ├── maven/settings.xml # 阿里云 Maven 镜像
│   ├── service.Dockerfile # 服务端镜像
│   └── runtime.Dockerfile # 本地 jar 镜像（可选）
├── deploy/k3s/            # 单体版 k3s 清单
├── docker-compose.yml     # 五容器本地/单机部署
├── Jenkinsfile            # 单体版 Jenkins 增量流水线
├── .env.example
└── pom.xml
```

## 数据库

- 独立库名：`ai_oj_monolith`
- 初始化脚本按文件名顺序执行：
  `01-auth` → `02-problem` → `03-judge` → `04-contest` → `05-file` → `06-ai` → `07-log` → `08-seed`
- `08-seed.sql` 写入管理员 `admin`、`ROLE_ADMIN`/`ROLE_USER`、全部权限与角色绑定，并注册沙箱地址 `http://sandbox:8000`
- Quartz 使用同一库中的 `QRTZ_` 表，`initialize-schema: never`，避免重复建表

## 核心链路

```text
提交代码
  → 参数校验 + Redisson 用户/题目锁 + 提交间隔限制
  → 写入 submission（幂等）
  → 服务端组装题目用例，调用 sandbox /judge
  → isolate 逐用例编译、运行、比对（可选 SPJ）
  → 汇总状态与分数，更新数据库
  → WebSocket 推送进度 + Redis 缓存进度（轮询兜底）
  → Outbox 记录结果事件，异步触发比赛计分等下游
```

## 可靠性设计

- **幂等**：提交、注册、重判等接口通过 `@Idempotent` 与 Redis 键控制重复请求。
- **进度兜底**：WebSocket 断线后，前端可轮询 `/api/judge/progress`，优先读 Redis。
- **卡死扫描**：`StuckSubmissionScanJob` 定时扫描超时未完成提交。
- **Outbox 重发**：`ResultOutboxResendJob` 定时重发未确认的结果事件。
- **死信处理**：无法完成的判题进入死信列表，管理员可查询与处理。
- **Quartz 集群**：数据库持久化调度，实例自动竞争触发。

## 部署到 k3s

仓库提供完整的 Jenkins + k3s 流水线，见 [deploy/k3s/README.md](deploy/k3s/README.md)：

- `deploy/k3s/` 包含五容器 k8s 清单、Jenkins RBAC 与 NetworkPolicy；
- 根目录 `Jenkinsfile` 按 `git diff` 增量构建 server/frontend/sandbox；
- 镜像由现有 `ai-oj` 命名空间的 BuildKit 直接写入 k3s containerd，无需私有镜像仓库；
- 前端通过 NodePort `30081` 暴露。

## 测试

```bash
# 后端单元测试
mvn -pl ai-oj-server -am test

# 沙箱单元测试
cd ai-oj-sandbox && cargo test --locked

# 前端生产构建
cd ai-oj-frontend && npm run build
```

## 安全说明

- 仓库中的密码、JWT 密钥、沙箱令牌均为开发默认值，部署前必须替换；`.env` 已被忽略。
- `doc.html` 与 `/v3/api-docs` 默认公开，公网部署时应通过网关或 Nginx 限制访问。
- 沙箱容器的 `privileged` 权限用于 isolate，请勿在其内部运行不可信以外的服务；建议单独节点并限制出网。
- 文件下载使用短时签名，上传大小上限 100MB（分片上传单文件上限 1GB）。
- 判题代码与测试数据不写入 Redis，避免共享缓存泄露用例。

## 许可证

[MIT](./LICENSE)
