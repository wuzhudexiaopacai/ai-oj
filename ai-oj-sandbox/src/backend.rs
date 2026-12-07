//! 执行后端抽象（策略模式）：隔离 Docker / isolate / K8s Job 等实现差异
//!
//! Executor 只面向 [`SandboxBackend`] trait，新增执行方式时实现该 trait、
//! 在 main.rs 按 `backend` 配置注册即可，HTTP 协议与判题流程保持不变。
//!
//! 约定：
//! - 各实现必须自行保证安全基线：断网、降权运行、限制进程数与内存、禁止提权；
//! - 各实现必须把运行统计（退出码、是否超时、日志、内存峰值）填进统一的
//!   [`ContainerResult`]，judge 侧的 TLE/MLE/OLE 判定不感知后端差异。

use std::future::Future;
use std::pin::Pin;
use std::time::Duration;

use crate::error::SandboxError;

/// 一次执行的完整结果（与具体运行时无关）
pub struct ContainerResult {
    /// 退出码（兜底超时强杀时为 -1）
    pub exit_code: i64,
    /// 是否被外层 tokio timeout 兜底强杀（执行体内 timeout 命令失效时的双保险）
    pub timed_out: bool,
    /// stdout/stderr 合并日志（编译场景作为 compile_log）
    pub log: String,
    /// 运行期间采样到的内存峰值（KB），采样失败为 0
    pub memory_kb: u64,
}

/// 后端无关的资源/安全限制
///
/// 各后端自行映射到底层机制：Docker 映射为 HostConfig（cgroup + tmpfs），
/// isolate 映射为 --mem/--processes/--time 等参数。
pub struct RunLimits {
    /// 内存上限（字节）
    pub memory_bytes: i64,
    /// CPU 配额（1_000_000_000 = 1 核）；None 表示不限（编译场景）
    pub nano_cpus: Option<i64>,
    /// 进程数上限
    pub pids_limit: i64,
    /// 根文件系统只读（运行场景 true；编译需写临时文件为 false）
    pub readonly_rootfs: bool,
    /// /tmp tmpfs 大小（如 "512m"、"64m"）
    pub tmpfs_tmp_size: String,
}

/// 一次执行请求
pub struct ExecRequest<'a> {
    /// 执行实例名称（Docker 容器名 / isolate box 名），用于按名清理
    pub name: &'a str,
    /// 运行镜像；进程级后端（isolate）可忽略或映射为 rootfs
    pub image: &'a str,
    /// 执行命令
    pub cmd: Vec<String>,
    /// 任务标识：后端据此只挂载/暴露本任务目录
    pub task_id: &'a str,
    /// 执行环境内的工作目录
    pub work_dir: &'a str,
    /// 资源/安全限制
    pub limits: RunLimits,
    /// 外层兜底超时（执行体内 timeout 之外的双保险）
    pub timeout: Duration,
}

/// 后端方法的返回类型：手写 BoxFuture，避免引入 async-trait 依赖
pub type BackendFuture<'a, T> = Pin<Box<dyn Future<Output = T> + Send + 'a>>;

/// 沙箱执行后端策略接口
pub trait SandboxBackend: Send + Sync {
    /// 后端名称（日志与监控标识）
    fn name(&self) -> &'static str;

    /// 创建执行实例、运行命令并收集结果
    fn execute<'a>(
        &'a self,
        req: ExecRequest<'a>,
    ) -> BackendFuture<'a, Result<ContainerResult, SandboxError>>;

    /// 删除执行实例（force），任务结束/异常时调用，必须容忍实例不存在
    fn remove_container<'a>(&'a self, name: &'a str) -> BackendFuture<'a, Result<(), SandboxError>>;

    /// 服务启动时调用：清理上次崩溃残留的执行实例
    fn cleanup_stale<'a>(&'a self) -> BackendFuture<'a, ()>;
}

/// 执行实例统一命名：{前缀}{taskId}-{后缀}，便于按前缀清理残留
pub fn container_name(prefix: &str, task_id: &str, suffix: &str) -> String {
    format!("{prefix}{task_id}-{suffix}")
}

/// 任务标识校验：仅允许 ASCII 字母数字与 `-`/`_`，长度 1..=64
///
/// 任务目录会作为卷 subpath / box 挂载源使用，必须杜绝 `..`、`/` 等路径穿越字符。
pub(crate) fn validate_task_id(task_id: &str) -> Result<(), SandboxError> {
    let valid = !task_id.is_empty()
        && task_id.len() <= 64
        && task_id
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_');
    if valid {
        Ok(())
    } else {
        Err(SandboxError::Internal(format!("非法任务标识: {task_id}")))
    }
}

#[cfg(test)]
mod tests {
    use super::container_name;

    #[test]
    fn container_name_should_join_prefix_task_and_suffix() {
        assert_eq!(
            container_name("ai-oj-sandbox-", "task-1", "compile"),
            "ai-oj-sandbox-task-1-compile"
        );
    }
}
