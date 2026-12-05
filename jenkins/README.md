# Gitee + Jenkins + k3s 增量 CI/CD 使用手册

配套文件：仓库根目录 [`Jenkinsfile`](../Jenkinsfile)。

目标：**monorepo 单仓库，只构建发生变更的模块**；公共模块变更自动扩大到下游；首次部署可一键全量。

---

## 1. 前置条件

### Jenkins 节点工具

- JDK 21、Maven 3.9.x、Git、**buildctl**、kubectl
- **不需要 Docker**：镜像由集群内 BuildKit 构建，直接写入 k3s 的 containerd
- Jenkins Pod 能访问 `buildkit.ai-oj.svc.cluster.local:1234` 和 k3s apiserver

### 部署 BuildKit（纯 containerd 构建）

在 k3s 宿主机执行：

```bash
kubectl apply -f k8s/40-buildkit.yaml
kubectl -n ai-oj rollout status deploy/buildkit --timeout=180s
kubectl -n ai-oj exec deploy/buildkit -- \
  buildctl --addr tcp://127.0.0.1:1234 debug workers
```

Jenkins 执行容器还需 Maven、buildctl、kubectl。当前 Jenkins 官方镜像以普通 `jenkins` 用户运行，可全部安装到持久化的 `/var/jenkins_home/tools`，无需 root、无需访问 GitHub：

```bash
# 1) Maven：走阿里云镜像（3.9.9 已下架，用 3.9.16，兼容 JDK 21）
kubectl -n jenkins exec deploy/jenkins -- sh -c '
set -e
TOOLS=/var/jenkins_home/tools
mkdir -p "$TOOLS/bin"
curl -fL -o /tmp/maven.tgz \
  https://mirrors.aliyun.com/apache/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.tar.gz
tar -xzf /tmp/maven.tgz -C "$TOOLS"
# 版本无关的软链接，Jenkinsfile 使用 $TOOLS/maven/bin
ln -sfn "$TOOLS/apache-maven-3.9.16" "$TOOLS/maven"'
```

buildctl 与 kubectl 直接从本机拷贝，避免下载几十 MB：

```bash
# 2) 部署 BuildKit 后，从镜像里取出 buildctl
kubectl apply -f k8s/40-buildkit.yaml
kubectl -n ai-oj rollout status deploy/buildkit --timeout=180s
POD=$(kubectl -n ai-oj get pod -l app=buildkit -o jsonpath='{.items[0].metadata.name}')

kubectl -n jenkins exec deploy/jenkins -- mkdir -p /var/jenkins_home/tools/bin
kubectl -n ai-oj exec $POD -- cat /usr/bin/buildctl \
  | kubectl -n jenkins exec -i deploy/jenkins -- \
      sh -c 'cat > /var/jenkins_home/tools/bin/buildctl && chmod +x /var/jenkins_home/tools/bin/buildctl'

# 3) kubectl 用宿主机的（k3s 已自带）
cp -L /usr/local/bin/kubectl /tmp/kubectl
kubectl -n jenkins cp /tmp/kubectl deploy/jenkins:/var/jenkins_home/tools/bin/kubectl
# 拷贝后需补执行权限，否则报 Permission denied
kubectl -n jenkins exec deploy/jenkins -- chmod +x /var/jenkins_home/tools/bin/kubectl
```

验证：

```bash
kubectl -n jenkins exec deploy/jenkins -- sh -c '
export PATH=/var/jenkins_home/tools/bin:/var/jenkins_home/tools/maven/bin:$PATH
mvn -v; buildctl --version; kubectl version --client'
```

> 如果 Jenkins Home 没有挂持久卷，Pod 重建后工具会丢失，此时应改用自定义 Jenkins 镜像或 Kubernetes 动态 agent。

### Jenkins 插件

- Pipeline、Git、Credentials Binding
- Gitee（Webhook 触发）
- 无需 Kubernetes CLI 插件：流水线使用 `withCredentials` 注入 kubeconfig 文件

### 凭据

| ID | 类型 | 内容 |
|---|---|---|
| `gitee-cred` | Username with password | Gitee 用户名 + 私人令牌（拉代码） |
| `kubeconfig-ai-oj` | Secret file | k3s kubeconfig（建议用专用 ServiceAccount，只授权 `ai-oj` 命名空间） |

建议不要直接把 admin kubeconfig 给 Jenkins。最小权限 RBAC 已写在 [`k8s/45-jenkins-rbac.yaml`](../k8s/45-jenkins-rbac.yaml)，在 k3s 宿主机执行：

```bash
kubectl apply -f k8s/45-jenkins-rbac.yaml
```

生成 kubeconfig（k3s ≥ 1.24 的 ServiceAccount 不再自动创建 Secret，必须用 `create token` 现取令牌）：

```bash
SA=jenkins-deployer
NS=ai-oj
SERVER=https://10.9.26.88:6443

TOKEN=$(kubectl -n $NS create token $SA --duration=8760h)
CA=$(sudo base64 -w0 /var/lib/rancher/k3s/server/tls/server-ca.crt)

cat > /tmp/kubeconfig-ai-oj <<EOF
apiVersion: v1
kind: Config
clusters:
  - name: ai-oj
    cluster:
      server: ${SERVER}
      certificate-authority-data: ${CA}
users:
  - name: ${SA}
    user:
      token: ${TOKEN}
contexts:
  - name: ai-oj
    context:
      cluster: ai-oj
      user: ${SA}
      namespace: ${NS}
current-context: ai-oj
EOF
chmod 600 /tmp/kubeconfig-ai-oj
```

验证权限（期望输出依次为 yes / yes / no）：

```bash
kubectl --kubeconfig=/tmp/kubeconfig-ai-oj auth can-i patch deployments -n ai-oj
kubectl --kubeconfig=/tmp/kubeconfig-ai-oj auth can-i list pods -n ai-oj
kubectl --kubeconfig=/tmp/kubeconfig-ai-oj auth can-i patch deployments -n default
```

在 Jenkins 中：Manage Jenkins → Credentials → System → Global credentials → Add Credentials，Kind 选 **Secret file**，ID 填 `kubeconfig-ai-oj`，File 选择该 kubeconfig 文件。

> `create token --duration=8760h` 的令牌有效期约 1 年，到期后重新生成并更新凭据即可。

---

## 2. 创建 Jenkins Job

1. New Item → **Pipeline**
2. Pipeline → Definition 选 **Pipeline script from SCM**
   - SCM：Git
   - Repository URL：Gitee 仓库地址
   - Credentials：`gitee-cred`
   - Branch：`*/dev`（或发布分支）
   - Script Path：`Jenkinsfile`
3. Build Triggers 勾选 Gitee Webhook，记录生成的 Webhook 地址与密码

Gitee 仓库 → 管理 → WebHooks → 添加：

- URL：Job 页面给出的 Gitee Webhook 地址（形如 `http://jenkins:8080/gitee-project/<Job名>`）
- 触发事件：`Push`
- 分支：`dev`

---

## 3. 首次部署（全量）

第一次需要把中间件、配置、全部应用都部署到 k3s：

1. 按 [`k8s/README.md`](../k8s/README.md) 完成中间件、ConfigMap、Secret、Nacos 配置导入，并应用 `10-apps.yaml`、`20-frontend.yaml`、`30-sandbox.yaml`。
2. Jenkins 手动 **Build with Parameters**：
   - `FORCE_FULL = true`
   - `DEPLOY = true`
   - `IMAGE_TAG` 留空（自动取 git short sha）
3. 流水线会构建全部 10 个镜像并直接写入 k3s containerd，再逐个 `set image` + `rollout status`。
4. 验证：前端 NodePort 30080、`/api/auth/captcha`、`/api/problem/page`。

> 第一次运行如果没有 `GIT_PREVIOUS_SUCCESSFUL_COMMIT`，即使不勾 `FORCE_FULL` 也会自动全量。

---

## 4. 日常增量发布

直接 `git push dev`，Gitee Webhook 触发 Jenkins：

- 默认用 `GIT_PREVIOUS_SUCCESSFUL_COMMIT..HEAD` 计算变更文件
- 只构建命中的模块，未变更模块完全不动
- 无应用代码变更（例如只改 README/docs）时直接成功结束，不构建不部署

### 变更映射规则

| 变更路径 | 构建范围 |
|---|---|
| `ai-oj-judge/**` 等业务服务目录 | 仅该服务 |
| `ai-oj-common/**`、根 `pom.xml`、`docker/runtime.Dockerfile`、`docker/service.Dockerfile`、`docker/maven/**` | 全部 8 个 Java 服务 |
| `ai-oj-api/**` | auth / problem / judge / contest / file / ai |
| `ai-oj-frontend/**` | 仅前端 |
| `ai-oj-sandbox/**` | 仅沙箱 |
| `docker/nacos/**`、`docker/mysql/**`、`k8s/**`、`docker-compose.yml` | 不构建镜像（配置/部署资产，需单独发布） |
| `docs/**`、`*.md`、`Jenkinsfile`、`.github/**`、`.workflow/**` | 不构建 |
| 其他未识别路径 | 保守全量 |

也可手动指定：`MODULE=judge` 只发判题；`MODULE=all` 全量。

---

## 5. 镜像构建方式（BuildKit + containerd）

`Jenkinsfile` 使用 `BUILDKIT_ADDR=tcp://buildkit.ai-oj.svc.cluster.local:1234` 调用 BuildKit：

- Java 服务：`docker/runtime.Dockerfile`，通过 `build-arg:MODULE=ai-oj-xxx` 指定模块
- 前端/沙箱：分别使用各自目录下的 Dockerfile
- `--output type=image,...,push=false` 将镜像直接写入 k3s containerd 的 `k8s.io` namespace
- **没有** `docker build`、`docker save`、`k3s ctr images import` 阶段

构建后可在 k3s 宿主机确认：

```bash
sudo k3s ctr -n k8s.io images ls | grep ai-oj
```

若以后引入 Harbor，可把 BuildKit 输出改为 `push=true` 并配置 registry 凭据，k3s 直接拉取镜像。

---

## 6. 失败回滚

```bash
kubectl -n ai-oj rollout undo deploy/ai-oj-judge
kubectl -n ai-oj rollout status deploy/ai-oj-judge
```

---

## 7. 注意事项

- **Nacos 配置 / Sentinel 规则变更不会自动发布**：只改 `docker/nacos/**` 时不构建镜像，需手动执行 `docker/nacos/import-configs.sh`（或扩展一个独立配置发布 Job）。
- **数据库迁移**：`docker/mysql/migration/*.sql` 需手动或专门 Job 执行，不要在应用流水线里隐式改库。
- **密钥**：`DASHSCOPE_API_KEY`、数据库密码等不要写进 Jenkinsfile；用 Jenkins Credentials 或 k3s Secret。
- 流水线已 `disableConcurrentBuilds()`，避免同一 Job 并发导致镜像 tag/部署互相覆盖。
- 前端没有单测，CI 验证靠 BuildKit 构建内的 `npm run build`；后端测试为纯 Mockito，无需中间件。
