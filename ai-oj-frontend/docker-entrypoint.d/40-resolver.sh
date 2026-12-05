#!/bin/sh
# 按运行环境生成 nginx DNS resolver：
#   docker-compose：/etc/resolv.conf 的 nameserver 是 127.0.0.11
#   k8s：           /etc/resolv.conf 的 nameserver 是 CoreDNS 的 ClusterIP
# 由 nginx 官方镜像的 docker-entrypoint.sh 在启动 nginx 前执行。
set -eu

OUT=/etc/nginx/conf.d/00-resolver.conf
NS=$(awk '/^nameserver/ {print $2; exit}' /etc/resolv.conf || true)
[ -n "$NS" ] || NS=127.0.0.11

echo "resolver $NS valid=10s ipv6=off;" > "$OUT"
echo "nginx resolver -> $NS"
