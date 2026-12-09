# AI-OJ 单体版：Jenkins + k3s CI/CD

本目录是 `monolith` 分支的 k3s 部署清单，目标是**一个服务端 + 一个前端 + 一个沙箱 + MySQL + Redis**；流水线为仓库根目录 [Jenkinsfile](../../Jenkinsfile)。

## 1. 运行时拓扑

| 资源 | 名称 | 说明 |
| --- | --- | --- |
| Namespace | `ai-oj-monolith` | 与旧微服务版 `ai-oj` 完全隔离 |
| Deployment | `mysql` | `ai_oj_monolith` 独立库，数据挂 `mysql-data` |
| Deployment | `redis` | 验证码、令牌黑名单、判题队列，挂 `redis-data` |
| Deployment | `ai-oj-server` | 单体服务端，Service 固定为 `ai-oj-server:8080` |
| Deployment | `ai-oj-frontend` | Nginx + `/api` `/ws` `/files` 代理，NodePort `30081` |
| Deployment | `ai-oj-sandbox` | isolate 进程隔离判题，Service 固定为 `sandbox:8000` |
| BuildKit | `buildkit.ai-oj` | 复用旧微服务命名空间的现有实例，直写 k3s containerd |

`docker/mysql/init/08-seed.sql` 中 `judge_sandbox.base_url` 为 `http://sandbox:8000`，因此沙箱 Service 必须叫 `sandbox`；前端入口脚本通过 `POD_NAMESPACE` 解析 `ai-oj-server.<ns>.svc.cluster.local`，因此服务端 Service 必须叫 `ai-oj-server`。

## 2. 前置条件

- k3s（内置 `local-path` StorageClass 与 NetworkPolicy 控制器），节点使用 **cgroup v2**。
- Jenkins 可访问集群内现有 `buildkit.ai-oj.svc.cluster.local:1234`。
- Jenkins 节点具备：`git`、JDK 21、Maven 3.9、`kubectl`、`buildctl`。
- 已按宿主机需要配置 Docker Hub 镜像加速（`/etc/rancher/k3s/registries.yaml`），与现有 BuildKit 的 mirrors 保持一致。

## 3. 首次部署（管理员一次性操作）

```bash
# 1. 命名空间
kubectl apply -f deploy/k3s/00-namespace.yaml

# 2. 替换 01-secrets.yaml 中的数据库/Redis/JWT/沙箱令牌后应用
kubectl apply -f deploy/k3s/01-secrets.yaml

# 3. Jenkins 发布权限（ServiceAccount + Role + RoleBinding）
kubectl apply -f deploy/k3s/45-jenkins-rbac.yaml

# 4. 验证复用的 BuildKit
kubectl -n ai-oj rollout status deploy/buildkit --timeout=300s
# 若 ai-oj 中没有 BuildKit，可部署独立实例：
# kubectl apply -f deploy/k3s/40-buildkit.yaml
# kubectl -n ai-oj-monolith rollout status deploy/buildkit --timeout=300s
# 同时把 Jenkinsfile 的 BUILDKIT_ADDR 改为 buildkit.ai-oj-monolith.svc.cluster.local:1234。
```

生成 Jenkins 使用的 kubeconfig（只具备该命名空间发布权限）：

```bash
kubectl -n ai-oj-monolith create token jenkins-deployer --duration=8760h
```

把输出写入一个 kubeconfig 文件（server 地址使用集群内 API 地址），在 Jenkins 中保存为 **Secret file** 凭据，ID 为 `kubeconfig-ai-oj-monolith`。

## 4. Jenkins 任务配置

1. 新建 Pipeline 任务，SCM 指向本仓库 `monolith` 分支。
2. **Script Path** 填 `Jenkinsfile`（仓库根目录）。
3. 首次运行选择 `FORCE_FULL = true`、`DEPLOY = true`：
   - 流水线会用 `docker/mysql/init/` 生成 `mysql-init` ConfigMap；
   - `kubectl apply -k deploy/k3s` 创建全部工作负载；
   - 构建并发布三个应用镜像。
4. 访问 `http://<节点IP>:30081`。

> 注意：`mysql-init` 只在 MySQL 数据目录为空时执行。若需要重新初始化，先删除 `mysql` Deployment 与 `mysql-data` PVC 再重新发布。

## 5. 日常发布

流水线默认 `MODULE = auto`，按 `git diff HEAD~1` 自动判定：

| 改动路径 | 行为 |
| --- | --- |
| `ai-oj-server/**`、`ai-oj-common/**`、`ai-oj-api/**`、`pom.xml`、`docker/service.Dockerfile` | 构建并发布 server |
| `ai-oj-frontend/**` | 构建并发布 frontend |
| `ai-oj-sandbox/**` | 构建并发布 sandbox |
| `deploy/k3s/**`、`docker/mysql/**`、`docker-compose.yml` | 只应用清单，不构建镜像 |
| 文档、`.github/`、`.vscode/` 等 | 不发布 |
| 其他未识别路径 | 按全量处理，避免漏发 |

镜像同时打两个 tag：`ai-oj-monolith-<service>:<commit>` 与 `:latest`，`imagePullPolicy: IfNotPresent`，无需镜像仓库。

## 6. 回滚

```bash
kubectl -n ai-oj-monolith rollout undo deploy/ai-oj-server
kubectl -n ai-oj-monolith rollout status deploy/ai-oj-server
```

也可以指定历史 tag 重新发布：

```bash
kubectl -n ai-oj-monolith set image deploy/ai-oj-server server=ai-oj-monolith-server:<old-tag>
```

## 7. 部署后验证

```bash
# 五个业务 Pod（BuildKit 复用 ai-oj 命名空间）
kubectl -n ai-oj-monolith get pods

# 数据库与种子数据
kubectl -n ai-oj-monolith exec deploy/mysql -- \
  mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e "SHOW DATABASES; SELECT id,username FROM ai_oj_monolith.sys_user;"

# 接口（经前端代理）
curl -fsS http://<节点IP>:30081/api/problem/tags

# 沙箱健康
kubectl -n ai-oj-monolith exec deploy/ai-oj-server -- \
  curl -fsS -H "X-Sandbox-Token: $SANDBOX_API_TOKEN" http://sandbox:8000/health
```

判题端到端验证：登录后提交一道 C 语言题目，或直接在沙箱 Pod 内调用 `/run`、`/judge`，覆盖 AC、WA、TLE、MLE。

## 8. 注意事项

- **沙箱必须 privileged**：isolate 需要 namespace、mount 与 cgroup v2 管理权限；不挂载 Docker socket、不使用 DinD。生产环境建议把沙箱单独放到专用节点池，并配合 RuntimeClass / gVisor 进一步降权。
- **cgroup 命名空间**：入口脚本仅在私有 cgroup namespace（`0::/`）下迁移 init 进程并委托 `cpu`/`memory`；若运行时使用 host 命名空间，会跳过迁移并打印提示。
- **构建安全**：BuildKit gRPC 端口未启用鉴权，仅建议内网/实验环境；对外暴露时应加 TLS 与网络策略。
- **多副本**：服务端内置 Quartz 集群配置，但本清单默认单副本；扩容前需确认 Quartz 表与 Outbox 的并发行为。
- **镜像仓库**：如需推送到 Harbor，把 `buildImage` 的 `--output` 改为 `push=true` 并在 `40-buildkit.yaml` 配置 registry 凭据。
