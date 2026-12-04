package com.github.wuzhudexiaopacai.oj.problem.mq;

import com.github.wuzhudexiaopacai.oj.api.dto.JudgeResultMessage;
import com.github.wuzhudexiaopacai.oj.common.core.enums.JudgeStatusEnum;
import com.github.wuzhudexiaopacai.oj.problem.entity.Problem;
import com.github.wuzhudexiaopacai.oj.problem.mapper.ProblemMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 题目统计消费者测试：幂等、失败重试、缓存失效隔离、清理失败不吞原始异常
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@ExtendWith(MockitoExtension.class)
class ProblemStatConsumerTest {

    private static final String IDEM_KEY = "problem:stat:idem:submit-1";
    private static final String DETAIL_KEY = "problem:detail:P100";

    @Mock
    private ProblemMapper problemMapper;

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @Mock
    private ValueOperations<String, Object> valueOperations;

    private ProblemStatConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new ProblemStatConsumer(problemMapper, redisTemplate);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(redisTemplate.delete(anyString())).thenReturn(true);
    }

    @Test
    void duplicateMessageShouldSkipStatistics() {
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(7L), eq(TimeUnit.DAYS))).thenReturn(false);

        consumer.onMessage(acceptedMessage());

        verify(problemMapper, never()).incrementStat(anyLong(), anyInt());
    }

    @Test
    void shouldEvictProblemDetailCacheAfterStat() {
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(7L), eq(TimeUnit.DAYS))).thenReturn(true);
        when(problemMapper.selectById(100L)).thenReturn(problem(100L, "P100"));

        consumer.onMessage(acceptedMessage());

        verify(problemMapper).incrementStat(100L, 1);
        verify(redisTemplate).delete(DETAIL_KEY);
    }

    @Test
    void cacheEvictFailureShouldNotRetryMessage() {
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(7L), eq(TimeUnit.DAYS))).thenReturn(true);
        when(problemMapper.selectById(100L)).thenReturn(problem(100L, "P100"));
        when(redisTemplate.delete(DETAIL_KEY)).thenThrow(new RuntimeException("redis down"));

        assertDoesNotThrow(() -> consumer.onMessage(acceptedMessage()));

        // 统计已成功落库，缓存失效失败不能重放消息（否则提交数/通过数会重复累加）
        verify(problemMapper).incrementStat(100L, 1);
        verify(redisTemplate, never()).delete(IDEM_KEY);
    }

    @Test
    void statFailureShouldClearIdempotentFlagAndRethrow() {
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(7L), eq(TimeUnit.DAYS))).thenReturn(true);
        doThrow(new RuntimeException("db down")).when(problemMapper).incrementStat(anyLong(), anyInt());

        assertThrows(RuntimeException.class, () -> consumer.onMessage(acceptedMessage()));

        verify(redisTemplate).delete(IDEM_KEY);
    }

    @Test
    void idemCleanupFailureShouldNotSwallowOriginalDbException() {
        // 回归：DB 失败 + Redis 清理也失败时，必须抛出原始 DB 异常让 MQ 重试；
        // 如果清理异常吞掉原始异常，标记残留会让下次消费直接跳过 → 永久丢统计
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(7L), eq(TimeUnit.DAYS))).thenReturn(true);
        RuntimeException dbError = new RuntimeException("db down");
        doThrow(dbError).when(problemMapper).incrementStat(anyLong(), anyInt());
        when(redisTemplate.delete(IDEM_KEY)).thenThrow(new RuntimeException("redis down"));

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> consumer.onMessage(acceptedMessage()));

        assertSame(dbError, thrown, "必须抛出原始 DB 异常，不能被清理异常吞掉");
    }

    private JudgeResultMessage acceptedMessage() {
        return JudgeResultMessage.builder()
                .submitId("submit-1")
                .userId(7L)
                .problemId(100L)
                .contestId(0L)
                .statusCode(JudgeStatusEnum.ACCEPTED.getCode())
                .score(100)
                .build();
    }

    private Problem problem(Long id, String problemKey) {
        Problem problem = new Problem();
        problem.setId(id);
        problem.setProblemKey(problemKey);
        return problem;
    }
}
