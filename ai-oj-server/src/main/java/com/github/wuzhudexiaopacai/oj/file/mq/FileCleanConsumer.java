package com.github.wuzhudexiaopacai.oj.file.mq;

import com.github.wuzhudexiaopacai.oj.file.dto.FileCleanMessage;
import com.github.wuzhudexiaopacai.oj.file.service.FileService;
import com.github.wuzhudexiaopacai.oj.server.LocalDelayScheduler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 文件清理事件监听（延时清理超时未完成的分片上传）。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileCleanConsumer {

    /**
     * 清理幂等标记前缀（+ fileId，TTL 7 天）
     */
    private static final String CLEAN_IDEM_KEY = "file:clean:idem:";

    /**
     * 最大执行次数（首次执行 + 2 次重试）
     */
    private static final int MAX_ATTEMPTS = 3;

    /**
     * 清理失败后的重试间隔
     */
    private static final long RETRY_DELAY_SECONDS = 10L;

    private final FileService fileService;
    private final RedisTemplate<String, Object> redisTemplate;
    private final LocalDelayScheduler localDelayScheduler;

    @Async
    @EventListener
    public void onMessage(FileCleanMessage message) {
        if (message == null || message.getFileId() == null) {
            log.warn("文件清理事件字段缺失，直接忽略: {}", message);
            return;
        }
        // 幂等：同一文件只清理一次，重复事件直接忽略
        String idemKey = CLEAN_IDEM_KEY + message.getFileId();
        Boolean first = redisTemplate.opsForValue().setIfAbsent(idemKey, "1", 7, TimeUnit.DAYS);
        if (Boolean.FALSE.equals(first)) {
            log.info("文件清理事件重复，跳过: fileId={}", message.getFileId());
            return;
        }
        try {
            fileService.cleanUpload(message.getFileId(), message.getMd5());
        } catch (Exception e) {
            // 处理失败删除幂等标记，允许延时重试再次清理
            redisTemplate.delete(idemKey);
            if (message.getRetryCount() + 1 >= MAX_ATTEMPTS) {
                log.error("文件清理重试耗尽，临时分片可能残留: {}", message, e);
                return;
            }
            message.setRetryCount(message.getRetryCount() + 1);
            log.error("文件清理失败，{} 秒后重试: {}", RETRY_DELAY_SECONDS, message, e);
            localDelayScheduler.publishLater(message, RETRY_DELAY_SECONDS, TimeUnit.SECONDS);
        }
    }
}
