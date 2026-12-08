package com.github.wuzhudexiaopacai.oj.ai.mq;

import com.github.wuzhudexiaopacai.oj.ai.constant.AiConstants;
import com.github.wuzhudexiaopacai.oj.ai.dto.AiTaskMessage;
import com.github.wuzhudexiaopacai.oj.ai.strategy.AiSceneStrategyFactory;
import com.github.wuzhudexiaopacai.oj.ai.vo.TaskStatusVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 异步任务事件测试：空事件容错、有限重试、结果幂等。
 */
@ExtendWith(MockitoExtension.class)
class AiTaskConsumerTest {

    private static final String TASK_KEY = AiConstants.AI_TASK_KEY + "task-1";

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @Mock
    private ValueOperations<String, Object> valueOperations;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private ChatClient chatClient;

    @Mock
    private AiSceneStrategyFactory strategyFactory;

    private AiTaskConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new AiTaskConsumer(redisTemplate, chatClient, strategyFactory);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void nullMessageShouldBeIgnored() {
        assertDoesNotThrow(() -> consumer.onMessage(null));

        verify(strategyFactory, never()).getStrategy(anyString());
        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    void failureShouldRetryThreeTimesAndMarkFailed() {
        when(strategyFactory.getStrategy("generate")).thenThrow(new RuntimeException("llm timeout"));

        assertDoesNotThrow(() -> consumer.onMessage(validMessage()));

        verify(strategyFactory, times(3)).getStrategy("generate");
        ArgumentCaptor<TaskStatusVO> captor = ArgumentCaptor.forClass(TaskStatusVO.class);
        verify(valueOperations, times(3)).set(eq(TASK_KEY), captor.capture(), eq(1L), eq(TimeUnit.DAYS));
        assertEquals(AiConstants.TASK_FAILED, captor.getValue().getStatus());
    }

    @Test
    void successResultShouldSkipDuplicateConsumption() {
        TaskStatusVO done = new TaskStatusVO("task-1", 1L, AiConstants.TASK_SUCCESS, "ok");
        when(valueOperations.get(TASK_KEY)).thenReturn(done);

        consumer.onMessage(validMessage());

        verify(strategyFactory, never()).getStrategy(anyString());
    }

    private AiTaskMessage validMessage() {
        return AiTaskMessage.builder()
                .taskId("task-1")
                .userId(1L)
                .taskType("generate")
                .params(Map.of("topic", "dp"))
                .build();
    }
}
