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

  # 将控制器写入某 cgroup 的 subtree_control：逐个写入，避免某个控制器不可用导致整体失败。
  # isolate --cg 至少需要 memory（写 memory.max）与 pids（写 pids.max），cpu 尽力而为。
  delegate_controllers() {
    cg=$1
    written=""
    for c in cpu memory pids; do
      if printf '%s\n' "+$c" > "$cg/cgroup.subtree_control" 2>/dev/null; then
        written="$written $c"
      fi
    done
    case "$written" in
      *memory*) ;;
      *)
        echo "无法将 memory 控制器委派到 $cg（subtree_control）；请确认使用 cgroup v2 且沙箱具有所需权限" >&2
        exit 1
        ;;
    esac
  }

  # 私有 cgroup 根组默认包含容器 init 进程；域控制器要求根组无进程，否则委托返回 EIO。
  # 仅当 cgroup namespace 为私有（0::/）时才迁移，宿主命名空间下根组是整机根，迁移会带走全部进程。
  if [ "$(cat /proc/self/cgroup)" = "0::/" ]; then
    CG_INIT=$CG_PARENT/init
    mkdir -p "$CG_INIT"
    while read -r pid; do
      printf '%s\n' "$pid" > "$CG_INIT/cgroup.procs" 2>/dev/null || true
    done < "$CG_PARENT/cgroup.procs"
  else
    echo "cgroup namespace 非私有（$(cat /proc/self/cgroup)），跳过进程迁移" >&2
  fi
  mkdir -p "$CG_ROOT"

  # root 与 CG_ROOT 两层都必须委派：isolate 在 CG_ROOT 下创建 box-N，
  # 只有 CG_ROOT 的 subtree_control 含 memory，box-N 才会出现 memory.max。
  delegate_controllers "$CG_PARENT"
  delegate_controllers "$CG_ROOT"

  # 校验：在 CG_ROOT 下建一个临时子组，确认 memory.max 真实存在（控制器已下发到子层）。
  probe=$CG_ROOT/_probe
  rmdir "$probe" 2>/dev/null || true
  if ! mkdir "$probe" 2>/dev/null || [ ! -e "$probe/memory.max" ]; then
    echo "isolate cgroup 初始化失败：子 cgroup 缺少 memory.max（控制器委派未生效）" >&2
    exit 1
  fi
  rmdir "$probe" 2>/dev/null || true
fi

exec "$@"
