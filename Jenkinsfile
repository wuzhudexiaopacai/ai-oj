/*
 * AI-OJ monorepo 增量 CI/CD（Gitee + Jenkins + k3s）
 *
 * 核心行为：
 *  - 默认按「上次成功构建 .. 当前 HEAD」的 git diff 计算变更模块，只构建/部署变更模块
 *  - 公共模块变更会自动扩大到依赖它的下游服务（见 detect 阶段的映射）
 *  - FORCE_FULL=true 或 MODULE=all 用于首次部署/全量重建
 *  - 第一次运行（没有上次成功构建）自动全量
 *
 * Jenkins 节点需要：JDK 21、Maven 3.9.x、buildctl、kubectl、git（不需要 Docker）。
 * 凭据：kubeconfig-ai-oj（Secret file，内容为 k3s kubeconfig）。
 * 镜像构建：调用 k3s 集群内的 BuildKit（k8s/40-buildkit.yaml），镜像直接写入
 *           k3s 的 containerd（namespace=k8s.io），无需 docker save/import。
 */
pipeline {
  agent any

  options {
    timestamps()
    disableConcurrentBuilds()
    buildDiscarder(logRotator(numToKeepStr: '30'))
  }

  parameters {
    booleanParam(name: 'FORCE_FULL', defaultValue: false,
      description: '全量构建 8 个 Java 服务 + 前端 + 沙箱（首次部署勾选）')
    choice(name: 'MODULE',
      choices: ['auto', 'all', 'gateway', 'auth', 'problem', 'judge', 'contest', 'file', 'ai', 'log', 'frontend', 'sandbox'],
      description: 'auto=按 git diff 增量；all=全量；其余=只构建指定模块')
    booleanParam(name: 'DEPLOY', defaultValue: true, description: '构建后是否滚动更新 k3s')
    string(name: 'IMAGE_TAG', defaultValue: '', description: '镜像 tag，默认取 git short sha')
  }

  environment {
    REGISTRY = 'docker.io/ai-oj'
    NS = 'ai-oj'
    // 工具安装在 Jenkins Home（普通 jenkins 用户可写，且随持久卷保留）
    TOOL_HOME = '/var/jenkins_home/tools'
    PATH = "/var/jenkins_home/tools/bin:/var/jenkins_home/tools/maven/bin:${env.PATH}"
    // BuildKit Service（见 k8s/40-buildkit.yaml）；镜像直接写入 k3s containerd
    BUILDKIT_ADDR = 'tcp://buildkit.ai-oj.svc.cluster.local:1234'
  }

  stages {
    stage('Checkout & Detect') {
      steps {
        checkout scm
        script {
          env.IMAGE_TAG = params.IMAGE_TAG?.trim() ?: sh(script: 'git rev-parse --short HEAD', returnStdout: true).trim()

          def ALL = ['gateway', 'auth', 'problem', 'judge', 'contest', 'file', 'ai', 'log', 'frontend', 'sandbox']
          def JAVA = ALL - ['frontend', 'sandbox']
          // 依赖 ai-oj-api 的下游服务；ai-oj-common/common-web 变更保守按全部 Java 服务处理
          def API_DEPENDENTS = ['auth', 'problem', 'judge', 'contest', 'file', 'ai']
          def selected = [] as Set

          if (params.FORCE_FULL || params.MODULE == 'all') {
            selected.addAll(ALL)
            echo '全量模式：构建全部模块'
          } else if (params.MODULE != 'auto') {
            selected.add(params.MODULE)
            echo "指定模块模式：${params.MODULE}"
          } else {
            def base = env.GIT_PREVIOUS_SUCCESSFUL_COMMIT
            if (!base) {
              echo '没有上次成功构建记录（通常为第一次运行），按全量处理'
              selected.addAll(ALL)
            } else {
              echo "增量检测范围：${base}..HEAD"
              def diff = sh(script: "git diff --name-only ${base} HEAD", returnStdout: true).trim()
              def files = diff ? diff.split('\n') : []
              files.each { raw ->
                def f = raw.trim()
                if (!f) { return }
                if (f == 'pom.xml' || f.startsWith('ai-oj-common/')
                    || f in ['docker/service.Dockerfile', 'docker/runtime.Dockerfile']
                    || f.startsWith('docker/maven/')) {
                  // 根 POM / 公共模块 / 后端镜像构建方式变化：所有 Java 服务都可能受影响
                  selected.addAll(JAVA)
                } else if (f.startsWith('ai-oj-api/')) {
                  selected.addAll(API_DEPENDENTS)
                } else if (f.startsWith('ai-oj-frontend/')) {
                  selected.add('frontend')
                } else if (f.startsWith('ai-oj-sandbox/')) {
                  selected.add('sandbox')
                } else {
                  def m = (f =~ /^ai-oj-(gateway|auth|problem|judge|contest|file|ai|log)\//)
                  if (m.find()) {
                    selected.add(m.group(1))
                  } else if (f.startsWith('k8s/') || f.startsWith('docker/') || f == 'docker-compose.yml') {
                    // Nacos 配置、SQL、k8s 清单：不构建应用镜像，需要时单独发布配置/迁移
                    echo "配置/部署资产变更（不构建镜像）：${f}"
                  } else if (f.startsWith('docs/') || f.endsWith('.md') || f == 'Jenkinsfile'
                      || f.startsWith('.github/') || f.startsWith('.workflow/') || f == '.gitignore') {
                    // 文档与流水线自身：不触发构建
                  } else {
                    echo "未识别路径，保守全量：${f}"
                    selected.addAll(ALL)
                  }
                }
              }
            }
          }

          env.CHANGED_SERVICES = selected.join(',')
          env.JAVA_SERVICES = selected.findAll { it in JAVA }.join(',')
          env.JAVA_MODULES = selected.findAll { it in JAVA }.collect { "ai-oj-${it}" }.join(',')
          echo "本次构建服务：${env.CHANGED_SERVICES ?: '无变更，跳过'}"
          echo "镜像 tag：${env.IMAGE_TAG}"
        }
      }
    }

    stage('Test (changed Java only)') {
      when { expression { env.JAVA_MODULES } }
      steps {
        // 纯 Mockito 单测，不需要 MySQL/Redis/RocketMQ
        sh "mvn -q -B -pl ${env.JAVA_MODULES} -am test"
      }
    }

    stage('Package Java') {
      when { expression { env.JAVA_MODULES } }
      steps {
        // 单次 reactor 打包所有变更 Java 模块：共享上游只构建一次，避免并行 mvn 争抢 ~/.m2
        sh "mvn -q -B -pl ${env.JAVA_MODULES} -am -DskipTests package"
      }
    }

    stage('Build Images (BuildKit)') {
      when { expression { env.CHANGED_SERVICES } }
      steps {
        script {
          def jobs = [:]
          env.CHANGED_SERVICES.split(',').each { svc ->
            if (svc in ['frontend', 'sandbox']) {
              jobs[svc] = {
                sh """
                  buildctl --addr ${BUILDKIT_ADDR} build \\
                    --frontend dockerfile.v0 \\
                    --local context=ai-oj-${svc} \\
                    --local dockerfile=ai-oj-${svc} \\
                    --opt filename=Dockerfile \\
                    --output type=image,name=${REGISTRY}/${svc}:${IMAGE_TAG},push=false
                """
              }
            } else {
              jobs[svc] = {
                sh """
                  buildctl --addr ${BUILDKIT_ADDR} build \\
                    --frontend dockerfile.v0 \\
                    --local context=. \\
                    --local dockerfile=docker \\
                    --opt filename=runtime.Dockerfile \\
                    --opt build-arg:MODULE=ai-oj-${svc} \\
                    --output type=image,name=${REGISTRY}/${svc}:${IMAGE_TAG},push=false
                """
              }
            }
          }
          parallel jobs
        }
      }
    }

    stage('Deploy to k3s') {
      when { expression { env.CHANGED_SERVICES && params.DEPLOY } }
      steps {
        withCredentials([file(credentialsId: 'kubeconfig-ai-oj', variable: 'KUBECONFIG_FILE')]) {
          script {
            env.CHANGED_SERVICES.split(',').each { svc ->
              def img = "${REGISTRY}/${svc}:${IMAGE_TAG}"
              // Deployment 名为 ai-oj-<svc>，容器名为短名 <svc>（与 k8s/*.yaml 一致）
              // \$ 转义：交给 shell 读取环境变量，避免 Groovy 插值把凭据路径打进日志
              sh """
                kubectl --kubeconfig="\$KUBECONFIG_FILE" -n ${NS} set image deploy/ai-oj-${svc} ${svc}=${img}
                kubectl --kubeconfig="\$KUBECONFIG_FILE" -n ${NS} rollout status deploy/ai-oj-${svc} --timeout=180s
              """
            }
          }
        }
      }
    }
  }

  post {
    success { echo "完成。已处理服务：${env.CHANGED_SERVICES ?: '无'}" }
    failure { echo '失败回滚：kubectl -n ai-oj rollout undo deploy/ai-oj-<svc>' }
  }
}
