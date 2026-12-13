package com.github.wuzhudexiaopacai.oj.contest.task;

import com.github.wuzhudexiaopacai.oj.contest.entity.Contest;
import com.github.wuzhudexiaopacai.oj.contest.mapper.ContestMapper;
import com.github.wuzhudexiaopacai.oj.contest.service.ContestRankService;
import com.github.wuzhudexiaopacai.oj.contest.service.ContestService;
import com.github.wuzhudexiaopacai.oj.contest.websocket.ContestWsPushService;
import com.github.wuzhudexiaopacai.oj.judge.service.ContestSettlementService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 比赛结算扫描测试：宽限期后结算并标记已结算，失败保持未结算等待重试
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@ExtendWith(MockitoExtension.class)
class ContestStatusScanTaskTest {

    @Mock
    private ContestMapper contestMapper;
    @Mock
    private RedissonClient redissonClient;
    @Mock
    private RedisTemplate<String, Object> redisTemplate;
    @Mock
    private ContestSettlementService contestSettlementService;
    @Mock
    private ContestService contestService;
    @Mock
    private ContestRankService contestRankService;
    @Mock
    private ContestWsPushService wsPushService;

    @InjectMocks
    private ContestStatusScanTask contestStatusScanTask;

    @Test
    void settledShouldBeMarkedAfterSettlementSucceeds() {
        ReflectionTestUtils.setField(contestStatusScanTask, "settleGraceSeconds", 300L);
        when(contestMapper.selectList(any())).thenReturn(List.of(contest()));

        ReflectionTestUtils.invokeMethod(contestStatusScanTask, "settleEndedContests", LocalDateTime.now());

        verify(contestSettlementService).settle(1L, 0);
        ArgumentCaptor<Contest> captor = ArgumentCaptor.forClass(Contest.class);
        verify(contestMapper).updateById(captor.capture());
        assertEquals(1, captor.getValue().getSettled());
        // 携带扫描时读到的版本号，走乐观锁
        assertEquals(3, captor.getValue().getVersion());
    }

    @Test
    void settledShouldRemainUnsetWhenSettlementFails() {
        ReflectionTestUtils.setField(contestStatusScanTask, "settleGraceSeconds", 0L);
        when(contestMapper.selectList(any())).thenReturn(List.of(contest()));
        doThrow(new RuntimeException("db down")).when(contestSettlementService).settle(1L, 0);

        ReflectionTestUtils.invokeMethod(contestStatusScanTask, "settleEndedContests", LocalDateTime.now());

        // 不标记已结算，下一轮扫描会重试
        verify(contestMapper, never()).updateById(any(Contest.class));
    }

    private Contest contest() {
        Contest contest = new Contest();
        contest.setId(1L);
        contest.setType(0);
        contest.setVersion(3);
        return contest;
    }
}
