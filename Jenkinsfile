#!/usr/bin/env groovy
/*
 * AI-OJ 单体版 CI/CD（Gitee + Jenkins + k3s）
 *
 * 核心行为：
 *  - 按「上次成功构建 .. 当前 HEAD」的 git diff 计算变更服务，只构建/部署变更部分
 *  - FORCE_FULL=true 或 MODULE=all 用于首次部署/全量重建
 *  - 第一次运行（没有历史可比对）自动全量并应用清单
 *
 * 流程：
 *   1. 变更检测（server / frontend / sandbox）
 *   2. 服务端执行 Maven 单元测试
 *   3. BuildKit 构建镜像并直写 k3s containerd（push=false，无需镜像仓库）
 *   4. 清单变更时更新 mysql-init ConfigMap 并 apply deploy/k3s
 *   5. 对变更服务执行 kubectl set image + rollout status，最后做一次接口冒烟
 *
 * Jenkins 节点需要：JDK 21、Maven 3.9、git、buildctl、kubectl（不需要 Docker）。
 * 工具默认安装在 /var/jenkins_home/tools/{bin,maven/bin}，与旧流水线保持一致。
 * 凭据：kubeconfig-ai-oj-monolith（Secret file，内容为 k3s kubeconfig）。
 */
pipeline {
    agent any

    options {
        timestamps()
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '30', artifactNumToKeepStr: '10'))
        timeout(time: 60, unit: 'MINUTES')
    }

    parameters {
        booleanParam(name: 'FORCE_FULL', defaultValue: false,
                description: '首次部署或全量重建：构建并发布 server、frontend、sandbox')
        choice(name: 'MODULE', choices: ['auto', 'all', 'server', 'frontend', 'sandbox', 'config'],
                description: 'auto=按 git diff 增量；all=全量构建；config=只应用 k8s 清单')
        booleanParam(name: 'DEPLOY', defaultValue: true,
                description: '构建完成后是否滚动更新 k3s')
        string(name: 'IMAGE_TAG', defaultValue: '',
                description: '镜像 tag，默认取本次提交短 SHA')
    }

    environment {
        NS = 'ai-oj-monolith'
        PATH = "/var/jenkins_home/tools/bin:/var/jenkins_home/tools/maven/bin:${env.PATH}"
        // 复用旧微服务命名空间中的 BuildKit，避免重复运行构建守护进程。
        BUILDKIT_ADDR = 'tcp://buildkit.ai-oj.svc.cluster.local:1234'
        KUBECONFIG_CREDENTIAL = 'kubeconfig-ai-oj-monolith'
        // TAG / CHANGED / CONFIG_ONLY 在 Checkout & Detect 中运行时写入，
        // 不能在此预声明，否则 Declarative Pipeline 会在阶段边界覆盖运行时赋值。
    }

    stages {
        stage('Checkout & Detect') {
            steps {
                checkout scm
                script {
                    env.TAG = params.IMAGE_TAG?.trim() ?: sh(returnStdout: true, script: 'git rev-parse --short=8 HEAD').trim()

                    def all = ['server', 'frontend', 'sandbox']
                    def services = [] as Set
                    def configOnly = false
                    def module = (params.MODULE ?: 'auto').toString().trim()
                    echo "构建参数：FORCE_FULL=${params.FORCE_FULL}，MODULE=${module}，DEPLOY=${params.DEPLOY}"

                    if (params.FORCE_FULL) {
                        services.addAll(all)
                        configOnly = true
                        echo '全量模式：构建全部服务'
                    } else if (module == 'all') {
                        services.addAll(all)
                        echo '全量模式：构建全部服务'
                    } else if (module == 'config') {
                        configOnly = true
                        echo '仅应用 k8s 清单'
                    } else if (module in all) {
                        services << module
                        echo "指定服务模式：${module}"
                    } else {
                        def base = env.GIT_PREVIOUS_SUCCESSFUL_COMMIT?.trim()
                        if (!base) {
                            boolean hasPrev = sh(returnStatus: true, script: 'git rev-parse --verify -q HEAD~1 > /dev/null') == 0
                            base = hasPrev ? 'HEAD~1' : ''
                        }

                        if (!base) {
                            echo '没有可比对的历史提交（通常为第一次运行），按全量处理'
                            services.addAll(all)
                            configOnly = true
                        } else {
                            echo "增量检测范围：${base}..HEAD"
                            def files = sh(returnStdout: true, script: "git diff --name-only ${base} HEAD")
                                    .trim().readLines().findAll { it }

                            if (matchesAny(files, ['ai-oj-server/', 'ai-oj-common/', 'ai-oj-api/', 'pom.xml',
                                                   'docker/service.Dockerfile', 'docker/runtime.Dockerfile', 'docker/maven/'])) {
                                services << 'server'
                            }
                            if (matchesAny(files, ['ai-oj-frontend/'])) {
                                services << 'frontend'
                            }
                            if (matchesAny(files, ['ai-oj-sandbox/'])) {
                                services << 'sandbox'
                            }
                            if (matchesAny(files, ['deploy/k3s/', 'docker/mysql/', 'docker-compose.yml'])) {
                                configOnly = true
                            }
                            if (services.isEmpty() && !configOnly) {
                                def relevant = files.findAll { !isIgnored(it) }
                                if (!relevant.isEmpty()) {
                                    // 未命中映射的改动按全量处理，避免漏发。
                                    services.addAll(all)
                                }
                            }
                        }
                    }

                    env.CHANGED = services.join(',')
                    env.CONFIG_ONLY = configOnly ? 'true' : 'false'
                    echo "镜像 tag=${env.TAG}，待构建服务=[${env.CHANGED}]，清单变更=${env.CONFIG_ONLY}"
                }
            }
        }

        stage('Test Server') {
            when { expression { hasService('server') } }
            steps {
                sh 'mvn -B -q -pl ai-oj-server -am test'
            }
        }

        stage('Build Images') {
            when { expression { env.CHANGED?.trim() } }
            steps {
                script {
                    def jobs = [:]
                    ['server', 'frontend', 'sandbox'].each { svc ->
                        if (hasService(svc)) {
                            jobs[svc] = { buildImage(svc) }
                        }
                    }
                    parallel jobs
                }
            }
        }

        stage('Publish Manifests') {
            when { expression { env.CONFIG_ONLY == 'true' } }
            steps {
                withCredentials([file(credentialsId: env.KUBECONFIG_CREDENTIAL, variable: 'KUBECONFIG')]) {
                    sh '''
                        set -e
                        kubectl -n "$NS" create configmap mysql-init \
                          --from-file=docker/mysql/init/ \
                          --dry-run=client -o yaml | kubectl apply -f -
                        kubectl apply -k deploy/k3s
                        kubectl -n "$NS" rollout status deploy/mysql --timeout=300s
                        kubectl -n "$NS" rollout status deploy/redis --timeout=180s
                        kubectl -n "$NS" rollout status deploy/ai-oj-sandbox --timeout=300s
                    '''
                }
            }
        }

        stage('Deploy') {
            when { expression { params.DEPLOY && env.CHANGED?.trim() } }
            steps {
                withCredentials([file(credentialsId: env.KUBECONFIG_CREDENTIAL, variable: 'KUBECONFIG')]) {
                    script {
                        if (hasService('sandbox')) {
                            setImageAndWait('ai-oj-sandbox', 'sandbox', "docker.io/library/ai-oj-monolith-sandbox:${env.TAG}", 600)
                        }
                        if (hasService('server')) {
                            setImageAndWait('ai-oj-server', 'server', "docker.io/library/ai-oj-monolith-server:${env.TAG}", 600)
                        }
                        if (hasService('frontend')) {
                            setImageAndWait('ai-oj-frontend', 'frontend', "docker.io/library/ai-oj-monolith-frontend:${env.TAG}", 300)
                        }
                    }
                }
            }
        }

        stage('Smoke Test') {
            when { expression { params.DEPLOY && (env.CHANGED?.trim() || env.CONFIG_ONLY == 'true') } }
            steps {
                withCredentials([file(credentialsId: env.KUBECONFIG_CREDENTIAL, variable: 'KUBECONFIG')]) {
                    sh '''
                        set -e
                        kubectl -n "$NS" get pods
                        curl -fsS --retry 12 --retry-delay 5 --retry-connrefused \
                          http://ai-oj-frontend."$NS".svc.cluster.local/api/problem/tags | head -c 300
                    '''
                }
            }
        }
    }

    post {
        failure {
            echo "构建失败。排查：kubectl -n ${env.NS} get pods；kubectl -n ${env.NS} describe pod <pod>；kubectl -n ${env.NS} logs deploy/<name> --tail=200"
        }
    }
}

/** 判断某服务是否在本次变更集合中。 */
def hasService(String service) {
    return (env.CHANGED ?: '').split(',').contains(service)
}

/** 判断文件列表是否命中任一前缀或完整路径。 */
def matchesAny(List files, List paths) {
    return files.any { f -> paths.any { p -> f == p || f.startsWith(p) } }
}

/** 与镜像无关的路径，忽略后不触发全量构建。 */
def isIgnored(String path) {
    return path.startsWith('docs/') || path.startsWith('.github/') || path.startsWith('.workflow/') ||
            path.startsWith('.idea/') || path.startsWith('.vscode/') || path.endsWith('.md')
}

/** 用 BuildKit 构建单个服务，同时打提交 tag 与 latest，直接写入 k3s containerd。 */
def buildImage(String service) {
    def contexts = [server: '.', frontend: 'ai-oj-frontend', sandbox: 'ai-oj-sandbox']
    def dockerfileDirs = [server: 'docker', frontend: 'ai-oj-frontend', sandbox: 'ai-oj-sandbox']
    def dockerfileNames = [server: 'service.Dockerfile', frontend: 'Dockerfile', sandbox: 'Dockerfile']
    // 必须带 docker.io/library/ 前缀：kubelet 会把裸名归一化成这个形式，
    // 只有 containerd 里存的名字与之一致，CRI 才能命中本地镜像（IfNotPresent 才不会去远程拉）。
    def image = "docker.io/library/ai-oj-monolith-${service}"

    sh """
        set -e
        buildctl --addr ${env.BUILDKIT_ADDR} build \
          --frontend dockerfile.v0 \
          --local context=${contexts[service]} \
          --local dockerfile=${dockerfileDirs[service]} \
          --opt filename=${dockerfileNames[service]} \
          --output 'type=image,"name=${image}:${env.TAG},${image}:latest",push=false'
    """
}

/** 更新镜像并等待滚动完成。 */
def setImageAndWait(String deployment, String container, String image, int timeoutSeconds) {
    sh """
        set -e
        kubectl -n ${env.NS} set image deploy/${deployment} ${container}=${image}
        kubectl -n ${env.NS} rollout status deploy/${deployment} --timeout=${timeoutSeconds}s
    """
}
