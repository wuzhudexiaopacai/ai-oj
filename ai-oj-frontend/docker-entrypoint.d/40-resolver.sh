#!/bin/sh
# 按运行环境生成 nginx DNS resolver 与上游地址：
#   docker-compose：nameserver 是 127.0.0.11，上游用短名
#   k8s：           nameserver 是 CoreDNS ClusterIP，上游必须用 FQDN
#                   （nginx 内置 resolver 不展开 resolv.conf 的 search 域）
# 由 nginx 官方镜像的 docker-entrypoint.sh 在启动 nginx 前执行。
set -eu

NS=$(awk '/^nameserver/ {print $2; exit}' /etc/resolv.conf || true)
[ -n "$NS" ] || NS=127.0.0.11
echo "resolver $NS valid=10s ipv6=off;" > /etc/nginx/conf.d/00-resolver.conf

if [ -n "${KUBERNETES_SERVICE_HOST:-}" ]; then
  SVC_NS=${POD_NAMESPACE:-ai-oj}
  GW="ai-oj-gateway.${SVC_NS}.svc.cluster.local"
  MINIO="ai-oj-minio.${SVC_NS}.svc.cluster.local"
else
  GW="ai-oj-gateway"
  MINIO="ai-oj-minio"
fi

# server 上下文 include，变量供各 location 的 proxy_pass 使用
cat > /etc/nginx/conf.d/upstreams.inc <<EOF
set \$upstream_gateway http://${GW}:8080;
set \$upstream_ws      http://${GW}:8080;
set \$upstream_minio   http://${MINIO}:9000;
EOF

echo "nginx resolver -> $NS, gateway -> $GW"
