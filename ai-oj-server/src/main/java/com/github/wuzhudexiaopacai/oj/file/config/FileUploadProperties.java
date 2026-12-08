package com.github.wuzhudexiaopacai.oj.file.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 文件上传与本地存储配置（application.yml 中 ai-oj.file 段）
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Data
@Component
@ConfigurationProperties(prefix = "ai-oj.file")
public class FileUploadProperties {

    /**
     * 本地存储根目录；仅其中的 avatar 子目录允许匿名访问
     */
    private String storageRoot = "./data/files";

    /**
     * 下载链接 HMAC 密钥；默认复用 JWT 密钥，生产环境可独立覆盖
     */
    private String downloadSecret;

    /**
     * 分片大小（字节），默认 5MB
     */
    private long chunkSize = 5242880L;

    /**
     * 单文件大小上限（字节），默认 1GB；初始化时校验，防止分片数/总容量被无限放大
     */
    private long maxFileSizeBytes = 1073741824L;

    /**
     * 预签名 URL 过期时间（秒）
     */
    private long presignExpireSeconds = 600L;

    /**
     * 未完成分片保留时长（分钟），超时由延时消息兜底清理
     */
    private long chunkExpireMinutes = 30L;

    /**
     * 清理事件延时时长（秒），默认 10 分钟
     */
    private long cleanDelaySeconds = 600L;
}
