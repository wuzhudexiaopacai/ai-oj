use serde::Deserialize;

/// 执行后端：默认 Docker（sibling container），预留 isolate 等策略实现
fn default_backend() -> String {
    "docker".to_string()
}

fn default_docker_host() -> String {
    "unix:///var/run/docker.sock".to_string()
}

fn default_isolate_binary() -> String {
    "isolate".to_string()
}

fn default_isolate_root() -> String {
    "/var/local/lib/isolate".to_string()
}

/// 请求体默认上限 64MB：题面用例与源代码一次性提交，超大请求直接拒绝
fn default_max_body_bytes() -> u64 {
    64 * 1024 * 1024
}

/// 判题槽位常驻数量默认值：max_parallel 较小时自动收敛，实际取 min(core, max)
fn default_core_parallel() -> usize {
    2
}

/// 排队等待槽位超时（秒）：超过后返回 503，由判题端换机或退避重试
fn default_queue_timeout_secs() -> u64 {
    60
}

/// 空闲回收间隔（秒）：每次回调一个槽位，直至回落到 core_parallel
fn default_shrink_interval_secs() -> u64 {
    30
}

/// 服务配置，从 config.toml 加载
#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct AppConfig {
    pub listen_addr: String,
    /// 执行后端：docker（sibling container）；预留 isolate 等策略实现
    #[serde(default = "default_backend")]
    pub backend: String,
    /// 峰值并发槽位（线程池 max 语义）
    pub max_parallel: usize,
    /// 常驻并发槽位（线程池 core 语义），自动收敛到 [1, max_parallel]
    #[serde(default = "default_core_parallel")]
    pub core_parallel: usize,
    /// 排队等待槽位超时（秒）
    #[serde(default = "default_queue_timeout_secs")]
    pub queue_timeout_secs: u64,
    /// 空闲槽位回收间隔（秒）
    #[serde(default = "default_shrink_interval_secs")]
    pub shrink_interval_secs: u64,
    pub work_dir: String,
    pub work_volume: String,
    pub container_prefix: String,
    /// Docker 守护进程地址：unix:///var/run/docker.sock 或 tcp://docker-socket-proxy:2375
    #[serde(default = "default_docker_host")]
    pub docker_host: String,
    /// isolate 后端：二进制路径（backend = "isolate" 时生效）
    #[serde(default = "default_isolate_binary")]
    pub isolate_binary: String,
    /// isolate box 根目录
    #[serde(default = "default_isolate_root")]
    pub isolate_root: String,
    /// isolate 是否用 cgroup 限制/统计内存（Java 等虚拟地址空间预留大的语言建议开启）
    #[serde(default)]
    pub isolate_use_cgroup: bool,
    /// HTTP 访问令牌；为空表示不校验（仅允许内网部署时使用）
    #[serde(default)]
    pub api_token: Option<String>,
    pub default_time_limit_ms: u64,
    pub default_memory_limit_mb: u64,
    pub compile_timeout_secs: u64,
    pub compile_memory_mb: u64,
    pub output_limit_bytes: u64,
    /// HTTP 请求体上限（字节），超限请求在解析 JSON 前即被拒绝
    #[serde(default = "default_max_body_bytes")]
    pub max_body_bytes: u64,
    pub task_ttl_secs: u64,
}

impl AppConfig {
    /// 加载配置：config.toml 为基础，SANDBOX_* 环境变量覆盖
    /// （compose 部署时卷名带项目前缀，如 ai-oj_ai-oj-work，必须支持环境变量注入）
    pub fn load() -> Result<Self, crate::error::SandboxError> {
        let path = std::env::var("SANDBOX_CONFIG").unwrap_or_else(|_| "config.toml".to_string());
        let content = std::fs::read_to_string(&path)
            .map_err(|e| crate::error::SandboxError::Config(format!("读取 {path} 失败: {e}")))?;
        let mut config: Self = toml::from_str(&content)
            .map_err(|e| crate::error::SandboxError::Config(format!("解析 {path} 失败: {e}")))?;
        config.apply_env();
        // 空字符串等价于未配置，避免误开启"空令牌"校验
        config.api_token = config.api_token.filter(|token| !token.is_empty());
        Ok(config)
    }

    /// SANDBOX_* 环境变量覆盖同名 TOML 字段
    fn apply_env(&mut self) {
        fn env(key: &str) -> Option<String> {
            std::env::var(key).ok().filter(|v| !v.is_empty())
        }
        if let Some(v) = env("SANDBOX_LISTEN") {
            self.listen_addr = v;
        }
        if let Some(v) = env("SANDBOX_BACKEND") {
            self.backend = v;
        }
        if let Some(v) = env("SANDBOX_WORK_DIR") {
            self.work_dir = v;
        }
        if let Some(v) = env("SANDBOX_WORK_VOLUME") {
            self.work_volume = v;
        }
        if let Some(v) = env("SANDBOX_CONTAINER_PREFIX") {
            self.container_prefix = v;
        }
        if let Some(v) = env("SANDBOX_DOCKER_HOST") {
            self.docker_host = v;
        }
        if let Some(v) = env("SANDBOX_ISOLATE_BINARY") {
            self.isolate_binary = v;
        }
        if let Some(v) = env("SANDBOX_ISOLATE_ROOT") {
            self.isolate_root = v;
        }
        if let Some(v) = env("SANDBOX_ISOLATE_USE_CGROUP").and_then(|v| v.parse().ok()) {
            self.isolate_use_cgroup = v;
        }
        if let Some(v) = env("SANDBOX_API_TOKEN") {
            self.api_token = Some(v);
        }
        if let Some(v) = env("SANDBOX_MAX_PARALLEL").and_then(|v| v.parse().ok()) {
            self.max_parallel = v;
        }
        if let Some(v) = env("SANDBOX_CORE_PARALLEL").and_then(|v| v.parse().ok()) {
            self.core_parallel = v;
        }
        if let Some(v) = env("SANDBOX_QUEUE_TIMEOUT_SECS").and_then(|v| v.parse().ok()) {
            self.queue_timeout_secs = v;
        }
        if let Some(v) = env("SANDBOX_SHRINK_INTERVAL_SECS").and_then(|v| v.parse().ok()) {
            self.shrink_interval_secs = v;
        }
        if let Some(v) = env("SANDBOX_DEFAULT_TIME_LIMIT_MS").and_then(|v| v.parse().ok()) {
            self.default_time_limit_ms = v;
        }
        if let Some(v) = env("SANDBOX_DEFAULT_MEMORY_LIMIT_MB").and_then(|v| v.parse().ok()) {
            self.default_memory_limit_mb = v;
        }
        if let Some(v) = env("SANDBOX_COMPILE_TIMEOUT_SECS").and_then(|v| v.parse().ok()) {
            self.compile_timeout_secs = v;
        }
        if let Some(v) = env("SANDBOX_COMPILE_MEMORY_MB").and_then(|v| v.parse().ok()) {
            self.compile_memory_mb = v;
        }
        if let Some(v) = env("SANDBOX_OUTPUT_LIMIT_BYTES").and_then(|v| v.parse().ok()) {
            self.output_limit_bytes = v;
        }
        if let Some(v) = env("SANDBOX_MAX_BODY_BYTES").and_then(|v| v.parse().ok()) {
            self.max_body_bytes = v;
        }
        if let Some(v) = env("SANDBOX_TASK_TTL_SECS").and_then(|v| v.parse().ok()) {
            self.task_ttl_secs = v;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 除待测字段外的最小可解析配置
    const BASE: &str = r#"
listen_addr = "0.0.0.0:8000"
max_parallel = 4
work_dir = "/work"
work_volume = "ai-oj-work"
container_prefix = "ai-oj-sandbox-"
default_time_limit_ms = 2000
default_memory_limit_mb = 256
compile_timeout_secs = 60
compile_memory_mb = 512
output_limit_bytes = 16777216
task_ttl_secs = 300
"#;

    #[test]
    fn max_body_bytes_should_default_to_64mb() {
        let config: AppConfig = toml::from_str(BASE).unwrap();
        assert_eq!(config.max_body_bytes, 64 * 1024 * 1024);
    }

    #[test]
    fn max_body_bytes_should_be_configurable() {
        let config: AppConfig =
            toml::from_str(&format!("{BASE}\nmax_body_bytes = 1048576")).unwrap();
        assert_eq!(config.max_body_bytes, 1024 * 1024);
    }

    #[test]
    fn backend_should_default_to_docker() {
        let config: AppConfig = toml::from_str(BASE).unwrap();
        assert_eq!(config.backend, "docker");
    }

    #[test]
    fn docker_host_should_default_to_local_socket() {
        let config: AppConfig = toml::from_str(BASE).unwrap();
        assert_eq!(config.docker_host, "unix:///var/run/docker.sock");
        assert!(config.api_token.is_none());
    }

    #[test]
    fn pool_fields_should_have_defaults() {
        let config: AppConfig = toml::from_str(BASE).unwrap();
        assert_eq!(config.core_parallel, 2);
        assert_eq!(config.queue_timeout_secs, 60);
        assert_eq!(config.shrink_interval_secs, 30);
    }

    #[test]
    fn pool_fields_should_be_configurable() {
        let config: AppConfig = toml::from_str(&format!(
            "{BASE}\ncore_parallel = 1\nqueue_timeout_secs = 10\nshrink_interval_secs = 5"
        ))
        .unwrap();
        assert_eq!(config.core_parallel, 1);
        assert_eq!(config.queue_timeout_secs, 10);
        assert_eq!(config.shrink_interval_secs, 5);
    }
}
