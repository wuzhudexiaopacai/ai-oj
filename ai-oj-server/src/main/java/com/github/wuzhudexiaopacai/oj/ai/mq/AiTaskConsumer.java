package com.github.wuzhudexiaopacai.oj.ai.mq;

import com.github.wuzhudexiaopacai.oj.ai.constant.AiConstants;
import com.github.wuzhudexiaopacai.oj.ai.dto.AiTaskMessage;
import com.github.wuzhudexiaopacai.oj.ai.strategy.AiSceneStrategyFactory;
import com.github.wuzhudexiaopacai.oj.ai.vo.TaskStatusVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * AI 异步任务事件监听（出题/批量评审等非实时任务，Redis 结果幂等）。
 * <p>
 * 大模型调用成本高：失败最多执行 3 次，超过上限后标记失败并停止重试，避免重复计费。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiTaskConsumer {

    /**
     * 任务结果 Redis TTL：1 天
     */
    private static final long TASK_TTL_DAYS = 1L;

    /**
     * 最大执行次数（首次执行 + 2 次重试）
     */
    private static final int MAX_ATTEMPTS = 3;

    private final RedisTemplate<String, Object> redisTemplate;

    private final ChatClient chatClient;

    private final AiSceneStrategyFactory strategyFactory;

    @Async
    @EventListener
    public void onMessage(AiTaskMessage message) {
        if (message == null || message.getTaskId() == null) {
            log.warn("AI 任务事件字段缺失，直接忽略: {}", message);
            return;
        }
        String taskKey = AiConstants.AI_TASK_KEY + message.getTaskId();

        // 幂等：已有成功结果直接跳过重复事件
        Object cached = redisTemplate.opsForValue().get(taskKey);
        if (cached instanceof TaskStatusVO status && AiConstants.TASK_SUCCESS.equals(status.getStatus())) {
            log.info("AI 任务已完成，跳过重复事件: taskId={}", message.getTaskId());
            return;
        }

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                String prompt = strategyFactory.getStrategy(message.getTaskType()).buildPrompt(message.getParams());
                String result = chatClient.prompt().messages(new UserMessage(prompt)).call().content();
                redisTemplate.opsForValue().set(taskKey,
                        new TaskStatusVO(message.getTaskId(), message.getUserId(), AiConstants.TASK_SUCCESS, result),
                        TASK_TTL_DAYS, TimeUnit.DAYS);
                log.info("AI 任务执行成功: taskId={}, taskType={}", message.getTaskId(), message.getTaskType());
                return;
            } catch (Exception e) {
                boolean exhausted = attempt == MAX_ATTEMPTS;
                log.error("AI 任务执行失败: taskId={}, attempt={}, giveUp={}",
                        message.getTaskId(), attempt, exhausted, e);
                redisTemplate.opsForValue().set(taskKey,
                        new TaskStatusVO(message.getTaskId(), message.getUserId(), AiConstants.TASK_FAILED,
                                "任务执行失败: " + e.getMessage()),
                        TASK_TTL_DAYS, TimeUnit.DAYS);
            }
        }
    }
}
