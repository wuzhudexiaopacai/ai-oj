//! isolate 执行后端：进程级沙箱（namespace + rlimit），不依赖 Docker
//!
//! 与 Docker 后端的差异：
//! - 编译器/运行时使用沙箱镜像内安装的工具链（box 内只读挂载 /usr、/bin 等），
//!   不再按语言拉取镜像，ExecRequest.image 被忽略；
//! - 内存默认用 rlimit（--mem）限制；Java 等虚拟地址空间预留较大的语言建议开启
//!   isolate_use_cgroup，改用 cgroup（--cg-mem）限制，此时统计取 cg-mem；
//! - 时间/内存统计来自 isolate meta 文件，executor 的 TLE/MLE/OLE 判定逻辑不变；
//! - box 内可写点仅任务目录（/work，rw 挂载）与 isolate 默认提供的 /tmp，
//!   RunLimits.readonly_rootfs/tmpfs_tmp_size 由 isolate 自身的目录规则保证，无需映射。
//!
//! 前置条件：镜像内安装 isolate、沙箱进程以 root 运行（namespace/cgroup 需要）。

use std::collections::HashMap;
use std::os::unix::fs::PermissionsExt;
use std::process::Stdio;
use std::sync::atomic::{AtomicU32, Ordering};
use std::sync::Mutex;
use std::time::Duration;

use tokio::io::AsyncReadExt;
use tokio::process::Command;
use tracing::{info, warn};

use crate::backend::{
    validate_task_id, BackendFuture, ContainerResult, ExecRequest, SandboxBackend,
};
use crate::config::AppConfig;
use crate::error::SandboxError;

/// box 内只读挂载的宿主目录：提供编译器、运行时与动态链接库（debian usrmerge 兼容）
// /opt 必挂：Java 工具链在 /opt/java/openjdk；其余工具链（gcc/python3/go/rustc/node）均在 /usr 下
const READONLY_DIRS: &[&str] = &["/usr", "/opt", "/bin", "/sbin", "/lib", "/lib64", "/etc"];
/// box 内任务目录挂载点（与 Docker 后端一致）
const BOX_WORK_DIR: &str = "/work";
/// box id 上限：超出后回绕复用（init 前总会先 cleanup，复用安全）
const MAX_BOX_ID: u32 = 1000;
/// 外层兜底超时在 req.timeout 之上的余量：留给 isolate 自身收尾
const GRACE_SECS: u64 = 5;
/// 日志读取上限（与 Docker 后端 64KB 口径一致）
const MAX_LOG_BYTES: u64 = 64 * 1024;

pub struct IsolateBackend {
    binary: String,
    root: String,
    use_cgroup: bool,
    work_dir: String,
    next_box: AtomicU32,
    /// name -> box id，用于 remove_container 定位
    boxes: Mutex<HashMap<String, u32>>,
}

impl IsolateBackend {
    /// 构造并校验 isolate 可用（isolate --version 必须能执行成功）
    pub fn new(config: &AppConfig) -> Result<Self, SandboxError> {
        let output = std::process::Command::new(&config.isolate_binary)
            .arg("--version")
            .output()
            .map_err(|e| {
                SandboxError::Config(format!(
                    "isolate 后端启用失败：无法执行 {}（请在镜像内安装 isolate 并以 root 运行）: {e}",
                    config.isolate_binary
                ))
            })?;
        if !output.status.success() {
            return Err(SandboxError::Config(format!(
                "isolate --version 执行失败: {}",
                String::from_utf8_lossy(&output.stderr)
            )));
        }
        Ok(Self {
            binary: config.isolate_binary.clone(),
            root: config.isolate_root.clone(),
            use_cgroup: config.isolate_use_cgroup,
            work_dir: config.work_dir.clone(),
            next_box: AtomicU32::new(0),
            boxes: Mutex::new(HashMap::new()),
        })
    }

    fn alloc_box(&self) -> u32 {
        self.next_box.fetch_add(1, Ordering::Relaxed) % MAX_BOX_ID
    }

    fn base_args(&self, id: u32) -> Vec<String> {
        let mut args = vec![format!("--box-id={id}")];
        if self.use_cgroup {
            args.push("--cg".to_string());
        }
        args
    }

    /// init 前总是先 cleanup：残留/回绕复用都能安全初始化
    async fn init_box(&self, id: u32) -> Result<(), SandboxError> {
        self.cleanup_box(id).await;
        let status = Command::new(&self.binary)
            .args(self.base_args(id))
            .arg("--init")
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status()
            .await?;
        if status.success() {
            Ok(())
        } else {
            Err(SandboxError::Internal(format!(
                "isolate --init 失败(box {id}): {status}"
            )))
        }
    }

    async fn cleanup_box(&self, id: u32) {
        let _ = Command::new(&self.binary)
            .args(self.base_args(id))
            .arg("--cleanup")
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .status()
            .await;
    }

    async fn run(&self, req: ExecRequest<'_>) -> Result<ContainerResult, SandboxError> {
        validate_task_id(req.task_id)?;
        let box_id = self.alloc_box();
        if let Ok(mut map) = self.boxes.lock() {
            map.insert(req.name.to_string(), box_id);
        }
        let result = self.run_in_box(box_id, &req).await;
        if let Ok(mut map) = self.boxes.lock() {
            map.remove(req.name);
        }
        self.cleanup_box(box_id).await;
        result
    }

    async fn run_in_box(
        &self,
        box_id: u32,
        req: &ExecRequest<'_>,
    ) -> Result<ContainerResult, SandboxError> {
        self.init_box(box_id).await?;
        let host_task_dir = format!("{}/{}", self.work_dir, req.task_id);
        let meta_path = format!("{host_task_dir}/.isolate.meta");
        // 被测程序 stdout/stderr 落盘到宿主任务目录；isolate 在 box 内用 /work/... 打开（见 build_run_args）
        let out_path = format!("{host_task_dir}/.isolate.out");
        let err_path = format!("{host_task_dir}/.isolate.err");
        // 预创建为 0666：compile 与 run 共享同一任务目录，isolate 以不同 box uid（first_uid+box_id）
        // 以 O_TRUNC 打开这些文件；若上一步创建的文件为 0644 且属主是另一个 uid，本步会 EACCES。
        ensure_writable_file(&out_path)?;
        ensure_writable_file(&err_path)?;
        // isolate 自身诊断信息（区别于被测程序 stderr）单独落盘，避免被 Stdio::null 吞掉
        let iso_err_path = format!("{host_task_dir}/.isolate.isostderr");
        let iso_err = std::fs::File::create(&iso_err_path)?;
        let args = build_run_args(box_id, req, &host_task_dir, &meta_path, self.use_cgroup);

        let mut child = Command::new(&self.binary)
            .args(args)
            .stdout(Stdio::null())
            .stderr(Stdio::from(iso_err))
            .kill_on_drop(true)
            .spawn()?;
        // 兜底：isolate 自身 --wall-time 之外再留收尾余量
        let wait = tokio::time::timeout(
            req.timeout + Duration::from_secs(GRACE_SECS),
            child.wait(),
        )
        .await;
        let forced_timeout = match wait {
            Ok(status) => {
                let status = status?;
                if !status.success() {
                    // 被测程序异常由 meta 表达；isolate 非 0 时仍尝试从 meta 还原结果
                    let iso_err = read_log(&iso_err_path).await;
                    warn!(box_id, iso_err = %iso_err, "isolate 执行返回非 0: {status}，尝试从 meta 还原结果");
                }
                false
            }
            Err(_) => {
                warn!(box_id, "isolate 兜底超时，强杀");
                let _ = child.kill().await;
                true
            }
        };

        let meta = match tokio::fs::read_to_string(&meta_path).await {
            Ok(text) => parse_meta(&text),
            Err(_) if forced_timeout => IsolateMeta::default(),
            Err(e) => {
                return Err(SandboxError::Internal(format!(
                    "读取 isolate meta 失败: {}; isolate-stderr={}",
                    e,
                    read_log(&iso_err_path).await
                )))
            }
        };
        if meta.status.as_deref() == Some("XX") {
            // meta.message 是 isolate 写入的真实故障原因；缺失时回退到 isolate 自身 stderr
            let detail = match meta.message.clone().filter(|m| !m.is_empty()) {
                Some(m) => m,
                None => read_log(&iso_err_path).await,
            };
            return Err(SandboxError::Internal(format!(
                "isolate 内部错误: {}",
                detail
            )));
        }

        let mut log = read_log(&out_path).await;
        log.push_str(&read_log(&err_path).await);
        Ok(ContainerResult {
            exit_code: if forced_timeout { -1 } else { meta.exit_code() },
            timed_out: forced_timeout || meta.status.as_deref() == Some("TO"),
            log,
            memory_kb: meta.memory_kb(),
        })
    }
}

impl SandboxBackend for IsolateBackend {
    fn name(&self) -> &'static str {
        "isolate"
    }

    fn execute<'a>(
        &'a self,
        req: ExecRequest<'a>,
    ) -> BackendFuture<'a, Result<ContainerResult, SandboxError>> {
        Box::pin(self.run(req))
    }

    fn remove_container<'a>(&'a self, name: &'a str) -> BackendFuture<'a, Result<(), SandboxError>> {
        Box::pin(async move {
            let id = self.boxes.lock().ok().and_then(|mut map| map.remove(name));
            if let Some(id) = id {
                self.cleanup_box(id).await;
            }
            Ok(())
        })
    }

    fn cleanup_stale<'a>(&'a self) -> BackendFuture<'a, ()> {
        Box::pin(async move {
            // 单实例独占 isolate root：启动时清理所有残留 box
            let entries = match std::fs::read_dir(&self.root) {
                Ok(entries) => entries,
                Err(_) => return,
            };
            for entry in entries.flatten() {
                let name = entry.file_name();
                let Some(text) = name.to_str() else { continue };
                let Ok(id) = text.parse::<u32>() else { continue };
                info!(box_id = id, "清理残留 isolate box");
                self.cleanup_box(id).await;
            }
        })
    }
}

/// 组装 isolate --run 参数（纯函数，便于单测）
///
/// 时间限制取 req.timeout（外层兜底值）：run 场景 shell 内 timeout 会先触发，
/// 保持与 Docker 后端一致的判定语义；compile 场景由 isolate 超时兜底。
fn build_run_args(
    box_id: u32,
    req: &ExecRequest<'_>,
    host_task_dir: &str,
    meta_path: &str,
    use_cgroup: bool,
) -> Vec<String> {
    let mut args = vec![format!("--box-id={box_id}")];
    if use_cgroup {
        args.push("--cg".to_string());
        args.push(format!("--cg-mem={}", req.limits.memory_bytes / 1024));
    } else {
        args.push(format!("--mem={}", req.limits.memory_bytes / 1024));
    }
    args.push(format!("--processes={}", req.limits.pids_limit));
    let timeout_secs = req.timeout.as_secs_f64();
    args.push(format!("--time={timeout_secs:.3}"));
    args.push(format!("--wall-time={timeout_secs:.3}"));
    for dir in READONLY_DIRS {
        args.push(format!("--dir={dir}"));
    }
    args.push(format!("--dir={BOX_WORK_DIR}={host_task_dir}:rw"));
    args.push(format!("--chdir={}", req.work_dir));
    args.push(
        "--env=PATH=/opt/java/openjdk/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
            .to_string(),
    );
    args.push("--env=HOME=/tmp".to_string());
    args.push("--env=TMPDIR=/tmp".to_string());
    // Go 构建缓存默认落在 /tmp（isolate 提供的 tmpfs 不支持 flock，会报
    // "failed to trim cache: ... function not implemented"），改指到 /work 真实文件系统
    args.push("--env=GOCACHE=/work/.gocache".to_string());
    args.push("--env=GOMODCACHE=/work/.gomodcache".to_string());
    args.push(format!("--meta={meta_path}"));
    // --stdout/--stderr 由 isolate 在 box 内（应用 --dir 绑定后）打开，必须用 box 内路径：
    // --dir=/work=<host_task_dir>:rw 使 box 的 /work 指向宿主任务目录，
    // 因此 /work/.isolate.out 对应宿主 {host_task_dir}/.isolate.out。
    args.push(format!("--stdout={BOX_WORK_DIR}/.isolate.out"));
    args.push(format!("--stderr={BOX_WORK_DIR}/.isolate.err"));
    args.push("--run".to_string());
    args.push("--".to_string());
    args.extend(req.cmd.iter().cloned());
    args
}

/// isolate meta 文件的关键字段（上游使用 key:value；兼容 key=value，其余键忽略）
#[derive(Default)]
struct IsolateMeta {
    max_rss_kb: u64,
    cg_mem_kb: u64,
    exitcode: Option<i64>,
    exitsig: Option<i64>,
    status: Option<String>,
    message: Option<String>,
}

impl IsolateMeta {
    /// 退出码还原：正常退出取 exitcode；信号终止映射为 128+sig（OOM SIGKILL -> 137 -> MLE）
    fn exit_code(&self) -> i64 {
        if let Some(code) = self.exitcode {
            code
        } else if let Some(sig) = self.exitsig {
            128 + sig
        } else {
            -1
        }
    }

    /// 内存峰值（KB）：cgroup 模式 cg-mem 更准，取两者较大值兜底
    fn memory_kb(&self) -> u64 {
        self.cg_mem_kb.max(self.max_rss_kb)
    }
}

fn parse_meta(text: &str) -> IsolateMeta {
    let mut meta = IsolateMeta::default();
    for line in text.lines() {
        let Some((key, value)) = line.split_once(':').or_else(|| line.split_once('=')) else {
            continue;
        };
        let value = value.trim();
        match key {
            "max-rss" => meta.max_rss_kb = value.parse().unwrap_or(0),
            "cg-mem" => meta.cg_mem_kb = value.parse().unwrap_or(0),
            "exitcode" => meta.exitcode = value.parse().ok(),
            "exitsig" => meta.exitsig = value.parse().ok(),
            "status" => meta.status = Some(value.to_string()),
            "message" => meta.message = Some(value.to_string()),
            _ => {}
        }
    }
    meta
}

/// 创建/截断文件并设为 0666，确保任意 box uid 都能以 O_TRUNC 打开写入。
/// isolate 打开 --stdout/--stderr 时以运行用户（first_uid+box_id）身份落盘，
/// compile 与 run 分属不同 box，必须保证共享文件对所有 uid 可写。
fn ensure_writable_file(path: &str) -> Result<(), SandboxError> {
    let file = std::fs::OpenOptions::new()
        .write(true)
        .create(true)
        .truncate(true)
        .open(path)
        .map_err(|e| SandboxError::Internal(format!("创建 {} 失败: {}", path, e)))?;
    file.set_permissions(std::fs::Permissions::from_mode(0o666))
        .map_err(|e| SandboxError::Internal(format!("设置 {} 权限失败: {}", path, e)))?;
    Ok(())
}

/// 读取执行日志（编译场景作为 compile_log），截断到 64KB；文件不存在视为空
async fn read_log(path: &str) -> String {
    match tokio::fs::File::open(path).await {
        Ok(file) => {
            let mut buf = Vec::new();
            let _ = file.take(MAX_LOG_BYTES).read_to_end(&mut buf).await;
            String::from_utf8_lossy(&buf).into_owned()
        }
        Err(_) => String::new(),
    }
}

#[cfg(test)]
mod tests {
    use super::{build_run_args, parse_meta};
    use crate::backend::{ExecRequest, RunLimits};
    use std::time::Duration;

    fn sample_request() -> ExecRequest<'static> {
        ExecRequest {
            name: "ai-oj-sandbox-task-1-case-1",
            image: "ignored",
            cmd: vec!["sh".into(), "-c".into(), "./main < case_1.in".into()],
            task_id: "task-1",
            work_dir: "/work",
            limits: RunLimits {
                memory_bytes: 256 * 1024 * 1024,
                nano_cpus: Some(1_000_000_000),
                pids_limit: 64,
                readonly_rootfs: true,
                tmpfs_tmp_size: "64m".to_string(),
            },
            timeout: Duration::from_millis(4000),
        }
    }

    #[test]
    fn run_args_should_map_limits_and_paths() {
        let req = sample_request();
        let args = build_run_args(3, &req, "/work/task-1", "/work/task-1/.isolate.meta", false);
        let joined = args.join(" ");
        assert!(joined.contains("--box-id=3"));
        // 256MB -> 262144KB
        assert!(joined.contains("--mem=262144"));
        assert!(joined.contains("--processes=64"));
        assert!(joined.contains("--time=4.000"));
        assert!(joined.contains("--wall-time=4.000"));
        assert!(joined.contains("--dir=/work=/work/task-1:rw"));
        assert!(joined.contains("--chdir=/work"));
        assert!(joined.contains("--dir=/usr"));
        assert!(joined.contains("--meta=/work/task-1/.isolate.meta"));
        // stdout/stderr 必须是 box 内路径 /work/...（isolate 在应用 --dir 绑定后打开），
        // 不能是宿主绝对路径 /work/task-1/...，否则 box 内找不到该文件。
        assert!(joined.contains("--stdout=/work/.isolate.out"));
        assert!(joined.contains("--stderr=/work/.isolate.err"));
        assert!(!joined.contains("--stdout=/work/task-1"));
        // 命令必须位于 --run -- 之后
        let tail = args.rsplit(|a| a == "--").next().unwrap().join(" ");
        assert_eq!(tail, "sh -c ./main < case_1.in");
        assert!(!joined.contains("--cg-mem"));
    }

    #[test]
    fn run_args_should_use_cgroup_mem_when_enabled() {
        let req = sample_request();
        let args = build_run_args(0, &req, "/work/task-1", "m", true);
        let joined = args.join(" ");
        assert!(joined.contains("--cg "));
        assert!(joined.contains("--cg-mem=262144"));
        assert!(!joined.contains("--mem="));
    }

    #[test]
    fn parse_meta_should_read_upstream_colon_format() {
        let meta =
            parse_meta("time:0.012\ntime-wall:0.034\nmax-rss:3524\ncg-mem:4096\nexitcode:0\n");
        assert_eq!(meta.max_rss_kb, 3524);
        assert_eq!(meta.memory_kb(), 4096);
        assert_eq!(meta.exit_code(), 0);
    }

    #[test]
    fn parse_meta_should_read_normal_exit() {
        let meta = parse_meta("time=0.012\ntime-wall=0.034\nmax-rss=3524\nexitcode=0\n");
        assert_eq!(meta.max_rss_kb, 3524);
        assert_eq!(meta.exit_code(), 0);
        assert_eq!(meta.memory_kb(), 3524);
        assert!(meta.status.is_none());
    }

    #[test]
    fn parse_meta_should_detect_timeout() {
        let meta = parse_meta("status=TO\ntime=2.000\nmax-rss=100\n");
        assert_eq!(meta.status.as_deref(), Some("TO"));
        assert_eq!(meta.exit_code(), -1);
    }

    #[test]
    fn parse_meta_should_map_signal_to_shell_exit_code() {
        // OOM 被 SIGKILL(9)：映射为 137，executor 据此判 MLE
        let meta = parse_meta("status=SG\nexitsig=9\nmax-rss=999\n");
        assert_eq!(meta.exit_code(), 137);
        // SIGSEGV(11) -> 139 -> RE
        let meta = parse_meta("status=SG\nexitsig=11\n");
        assert_eq!(meta.exit_code(), 139);
    }

    #[test]
    fn parse_meta_should_prefer_cgroup_memory() {
        let meta = parse_meta("max-rss=1000\ncg-mem=2048\nexitcode=0\n");
        assert_eq!(meta.memory_kb(), 2048);
    }
}
