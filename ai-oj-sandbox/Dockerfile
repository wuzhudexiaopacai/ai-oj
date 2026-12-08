# 固定 isolate 版本与源码摘要，避免浮动下载导致不可重复构建。
FROM gcc:13-bookworm AS isolate-builder
ARG ISOLATE_VERSION=2.7
ARG ISOLATE_SHA256=2a2102aaf10efdb1d2eedcaaafe343a838407e2e21bca8594f8d74cf22915628
RUN set -eux; \
    for sources in /etc/apt/sources.list /etc/apt/sources.list.d/debian.sources; do \
      if [ -f "$sources" ]; then \
        sed -i -e 's|https\?://deb.debian.org/debian-security|https://mirrors.aliyun.com/debian-security|g' \
               -e 's|https\?://deb.debian.org/debian|https://mirrors.aliyun.com/debian|g' \
               "$sources"; \
      fi; \
    done
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
       ca-certificates curl pkg-config libcap-dev libseccomp-dev \
    && curl --http1.1 -fsSL "https://ghfast.top/https://github.com/ioi/isolate/archive/refs/tags/v${ISOLATE_VERSION}.tar.gz" \
       -o /tmp/isolate.tar.gz \
    && echo "${ISOLATE_SHA256}  /tmp/isolate.tar.gz" | sha256sum -c - \
    && tar -xzf /tmp/isolate.tar.gz -C /tmp \
    && make -C "/tmp/isolate-${ISOLATE_VERSION}" -j"$(nproc)" isolate \
    && install -m 4755 "/tmp/isolate-${ISOLATE_VERSION}/isolate" /usr/local/bin/isolate \
    && rm -rf /var/lib/apt/lists/* /tmp/isolate.tar.gz

# Rust 沙箱服务构建。Cargo.lock 一并复制并使用 --locked 固定依赖图。
FROM rust:1.90-slim-bookworm AS rust-builder
WORKDIR /app
COPY cargo-config.toml /usr/local/cargo/config.toml
COPY Cargo.toml Cargo.lock ./
COPY src ./src
RUN --mount=type=cache,target=/usr/local/cargo/registry,sharing=shared \
    --mount=type=cache,target=/usr/local/cargo/git,sharing=shared \
    cargo build --release --locked

# 复用本地 JDK 21 镜像，同时包含 isolate 与全部受支持语言的工具链。
FROM eclipse-temurin:21-jdk
RUN set -eux; \
    for sources in /etc/apt/sources.list /etc/apt/sources.list.d/ubuntu.sources; do \
      if [ -f "$sources" ]; then \
        sed -i -e 's|https\?://archive.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
               -e 's|https\?://security.ubuntu.com/ubuntu|https://mirrors.aliyun.com/ubuntu|g' \
               "$sources"; \
      fi; \
    done
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
       ca-certificates libcap2 libseccomp2 \
       gcc g++ python3 golang nodejs rustc \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY --from=rust-builder /app/target/release/ai-oj-sandbox /app/ai-oj-sandbox
COPY --from=isolate-builder /usr/local/bin/isolate /usr/local/bin/isolate
COPY isolate.conf /usr/local/etc/isolate
COPY config.toml languages.toml docker-entrypoint.sh /app/

# isolate 设计为 setuid root；沙箱服务本身也需 root 来管理 namespace/cgroup。
RUN chmod 4755 /usr/local/bin/isolate \
    && chmod +x /app/docker-entrypoint.sh \
    && mkdir -p /work /var/local/lib/isolate /run/isolate/locks \
    && isolate --version \
    && gcc --version \
    && g++ --version \
    && javac -version \
    && python3 --version \
    && go version \
    && node --version \
    && rustc --version

VOLUME ["/work"]
EXPOSE 8000
ENTRYPOINT ["/app/docker-entrypoint.sh"]
CMD ["/app/ai-oj-sandbox"]
