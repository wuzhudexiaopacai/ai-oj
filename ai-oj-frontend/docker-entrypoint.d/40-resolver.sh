#!/bin/sh
# 按运行环境生成 nginx DNS resolver 与单体上游地址：
#   docker-compose：Docker DNS（通常为 127.0.0.11）+ 服务短名 server
#   k8s：CoreDNS + Service FQDN（避免 nginx 不展开 search 域）
set -eu

NS=$(awk '/^nameserver/ {print $2; exit}' /etc/resolv.conf || true)
[ -n "$NS" ] || NS=127.0.0.11
echo "resolver $NS valid=10s ipv6=off;" > /etc/nginx/conf.d/00-resolver.conf

if [ -n "${KUBERNETES_SERVICE_HOST:-}" ]; then
  SVC_NS=${POD_NAMESPACE:-ai-oj-monolith}
  SERVER="ai-oj-server.${SVC_NS}.svc.cluster.local"
else
  SERVER="server"
fi

# server 上下文 include；变量形式 proxy_pass 保留原始 URI 并支持容器 IP 漂移。
cat > /etc/nginx/conf.d/upstreams.inc <<EOF
set \$upstream_server http://${SERVER}:8080;
EOF

echo "nginx resolver -> $NS, monolith server -> $SERVER"
