package com.github.wuzhudexiaopacai.oj.problem.mq;

import com.github.wuzhudexiaopacai.oj.problem.dto.ProblemSyncMessage;
import com.github.wuzhudexiaopacai.oj.problem.es.ProblemDocument;
import com.github.wuzhudexiaopacai.oj.problem.es.ProblemEsRepository;
import com.github.wuzhudexiaopacai.oj.problem.mapper.ProblemMapper;
import com.github.wuzhudexiaopacai.oj.problem.mapper.ProblemTagMapper;
import com.github.wuzhudexiaopacai.oj.problem.mapper.TagMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 题目 ES 同步消费者测试：幂等、删除、清理失败不吞原始异常
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@ExtendWith(MockitoExtension.class)
class ProblemEsSyncConsumerTest {

    private static final String IDEM_KEY = "problem:es:idem:100:1700000000000";

    @Mock
    private ProblemMapper problemMapper;

    @Mock
    private ProblemTagMapper problemTagMapper;

    @Mock
    private TagMapper tagMapper;

    @Mock
    private ProblemEsRepository problemEsRepository;

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @Mock
    private ValueOperations<String, Object> valueOperations;

    private ProblemEsSyncConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new ProblemEsSyncConsumer(problemMapper, problemTagMapper, tagMapper,
                problemEsRepository, redisTemplate);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(redisTemplate.delete(anyString())).thenReturn(true);
    }

    @Test
    void duplicateMessageShouldSkipSync() {
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(1L), eq(TimeUnit.DAYS))).thenReturn(false);

        consumer.onMessage(upsertMessage());

        verify(problemMapper, never()).selectById(anyLong());
        verify(problemEsRepository, never()).save(any(ProblemDocument.class));
    }

    @Test
    void deleteOpShouldRemoveDocument() {
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(1L), eq(TimeUnit.DAYS))).thenReturn(true);

        // 显式传 timestamp：工厂方法会用当前时间戳，stub 不上 IDEM_KEY
        consumer.onMessage(new ProblemSyncMessage("delete", 100L, 1700000000000L));

        verify(problemEsRepository).deleteById(100L);
    }

    @Test
    void syncFailureShouldClearIdempotentFlagAndRethrow() {
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(1L), eq(TimeUnit.DAYS))).thenReturn(true);
        when(problemMapper.selectById(100L)).thenThrow(new RuntimeException("db down"));

        assertThrows(RuntimeException.class, () -> consumer.onMessage(upsertMessage()));

        verify(redisTemplate).delete(IDEM_KEY);
    }

    @Test
    void idemCleanupFailureShouldNotSwallowOriginalDbException() {
        // 回归：DB 失败 + Redis 清理也失败时，必须抛出原始 DB 异常让 MQ 重试；
        // 否则标记残留会让下次消费直接跳过 → ES 永久不一致
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(1L), eq(TimeUnit.DAYS))).thenReturn(true);
        RuntimeException dbError = new RuntimeException("db down");
        when(problemMapper.selectById(100L)).thenThrow(dbError);
        when(redisTemplate.delete(IDEM_KEY)).thenThrow(new RuntimeException("redis down"));

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> consumer.onMessage(upsertMessage()));

        assertSame(dbError, thrown, "必须抛出原始 DB 异常，不能被清理异常吞掉");
    }

    @Test
    void upsertWithNoTagsShouldSaveEmptyTagList() {
        when(valueOperations.setIfAbsent(eq(IDEM_KEY), any(), eq(1L), eq(TimeUnit.DAYS))).thenReturn(true);
        when(problemMapper.selectById(100L)).thenReturn(problem(100L, "P100", "标题"));
        when(problemTagMapper.selectList(any())).thenReturn(List.of());

        consumer.onMessage(upsertMessage());

        verify(problemEsRepository).save(any(ProblemDocument.class));
    }

    private ProblemSyncMessage upsertMessage() {
        return new ProblemSyncMessage("upsert", 100L, 1700000000000L);
    }

    private com.github.wuzhudexiaopacai.oj.problem.entity.Problem problem(Long id, String problemKey, String title) {
        com.github.wuzhudexiaopacai.oj.problem.entity.Problem problem =
                new com.github.wuzhudexiaopacai.oj.problem.entity.Problem();
        problem.setId(id);
        problem.setProblemKey(problemKey);
        problem.setTitle(title);
        problem.setStatus(1);
        return problem;
    }
}
