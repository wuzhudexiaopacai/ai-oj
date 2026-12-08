# 单体运行时镜像：使用宿主机 mvn -pl ai-oj-server -am package 生成的 jar。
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
COPY ai-oj-server/target/ai-oj-server.jar app.jar
ENV JAVA_OPTS="-Xms256m -Xmx768m"
ENV FILE_STORAGE_ROOT=/app/data/files
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
