#!/bin/sh
set -eu

mkdir -p /work /var/local/lib/isolate /run/isolate/locks

if [ "${SANDBOX_ISOLATE_USE_CGROUP:-true}" = "true" ]; then
  CG_PARENT=/sys/fs/cgroup
  CG_ROOT=$CG_PARENT/isolate

  if [ ! -f "$CG_PARENT/cgroup.controllers" ]; then
    echo "isolate 需要 cgroup v2：未找到 $CG_PARENT/cgroup.controllers" >&2
    exit 1
  fi

  # 私有 cgroup 根组默认包含容器 init 进程；域控制器要求根组无进程，否则委托返回 EIO。
  # 仅当 cgroup namespace 为私有（0::/）时才迁移，宿主命名空间下根组是整机根，迁移会带走全部进程。
  if [ "$(cat /proc/self/cgroup)" = "0::/" ]; then
    CG_INIT=$CG_PARENT/init
    mkdir -p "$CG_INIT" "$CG_ROOT"
    while read -r pid; do
      printf '%s\n' "$pid" > "$CG_INIT/cgroup.procs"
    done < "$CG_PARENT/cgroup.procs"
  else
    echo "cgroup namespace 非私有（$(cat /proc/self/cgroup)），跳过进程迁移" >&2
    mkdir -p "$CG_ROOT"
  fi

  # isolate 在 CG_ROOT 下创建 box-N；父组必须向下委托 CPU 与内存控制器。
  # 使用容器私有 cgroup namespace，不挂载或修改宿主机其他 cgroup。
  if ! printf '%s\n' '+cpu +memory' > "$CG_PARENT/cgroup.subtree_control"; then
    echo "无法委托 cpu/memory cgroup 控制器；请确认 Docker Desktop/Linux 使用 cgroup v2 且沙箱具有所需权限" >&2
    exit 1
  fi

  for controller in memory.max memory.events cpu.stat cgroup.procs; do
    if [ ! -e "$CG_ROOT/$controller" ]; then
      echo "isolate cgroup 初始化失败：$CG_ROOT/$controller 不可用" >&2
      exit 1
    fi
  done
fi

exec "$@"
