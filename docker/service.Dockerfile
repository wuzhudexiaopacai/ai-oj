# AI-OJ 单体服务完整构建镜像：Maven 编译 + JRE 运行，无需宿主机预先生成 jar。
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build

COPY docker/maven/settings.xml /root/.m2/settings.xml

# 先复制 reactor 所需的全部 POM，再复制源码以利用 Docker 层缓存。
COPY pom.xml ./
COPY ai-oj-common/pom.xml ai-oj-common/pom.xml
COPY ai-oj-common/ai-oj-common-core/pom.xml ai-oj-common/ai-oj-common-core/pom.xml
COPY ai-oj-common/ai-oj-common-web/pom.xml ai-oj-common/ai-oj-common-web/pom.xml
COPY ai-oj-api/pom.xml ai-oj-api/pom.xml
COPY ai-oj-server/pom.xml ai-oj-server/pom.xml

COPY ai-oj-common/ ./ai-oj-common/
COPY ai-oj-api/ ./ai-oj-api/
COPY ai-oj-server/ ./ai-oj-server/

RUN --mount=type=cache,target=/root/.m2/repository,sharing=shared \
    mvn -q -B -Dmaven.artifact.threads=16 -pl ai-oj-server -am package -DskipTests

FROM eclipse-temurin:21-jre
RUN set -eux; \
    if [ -f /etc/apt/sources.list.d/ubuntu.sources ]; then \
      sed -i -e 's|https\?://archive.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
             -e 's|https\?://security.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
             /etc/apt/sources.list.d/ubuntu.sources; \
    fi; \
    if [ -f /etc/apt/sources.list ]; then \
      sed -i -e 's|https\?://archive.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
             -e 's|https\?://security.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
             /etc/apt/sources.list; \
    fi
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p /app/data/files
WORKDIR /app
COPY --from=build /build/ai-oj-server/target/ai-oj-server.jar app.jar
ENV JAVA_OPTS="-Xms256m -Xmx768m"
ENV FILE_STORAGE_ROOT=/app/data/files
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
