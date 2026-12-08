package com.github.wuzhudexiaopacai.oj.contest.task;

import com.github.wuzhudexiaopacai.oj.contest.dto.ContestEventMessage;
import com.github.wuzhudexiaopacai.oj.contest.entity.Contest;
import com.github.wuzhudexiaopacai.oj.contest.mapper.ContestMapper;
import com.github.wuzhudexiaopacai.oj.contest.service.ContestRankService;
import com.github.wuzhudexiaopacai.oj.contest.service.ContestService;
import com.github.wuzhudexiaopacai.oj.contest.websocket.ContestWsPushService;
import com.github.wuzhudexiaopacai.oj.server.LocalDelayScheduler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RedissonClient;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 比赛结束事件的本地延时发布测试。
 */
@ExtendWith(MockitoExtension.class)
class ContestStatusScanTaskTest {

    @Mock
    private ContestMapper contestMapper;
    @Mock
    private RedissonClient redissonClient;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private LocalDelayScheduler localDelayScheduler;
    @Mock
    private RedisTemplate<String, Object> redisTemplate;
    @Mock
    private ContestService contestService;
    @Mock
    private ContestRankService contestRankService;
    @Mock
    private ContestWsPushService wsPushService;

    @InjectMocks
    private ContestStatusScanTask contestStatusScanTask;

    @Test
    void endEventShouldUseExactGraceSeconds() {
        ReflectionTestUtils.setField(contestStatusScanTask, "settleGraceSeconds", 300L);

        ReflectionTestUtils.invokeMethod(contestStatusScanTask, "sendContestEvent", "end", contest());

        ArgumentCaptor<ContestEventMessage> captor = ArgumentCaptor.forClass(ContestEventMessage.class);
        verify(localDelayScheduler).publishLater(captor.capture(), eq(300L), eq(TimeUnit.SECONDS));
        assertEquals(1L, captor.getValue().getContestId());
        assertEquals("end", captor.getValue().getEventType());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void zeroGraceShouldPublishImmediately() {
        ReflectionTestUtils.setField(contestStatusScanTask, "settleGraceSeconds", 0L);

        ReflectionTestUtils.invokeMethod(contestStatusScanTask, "sendContestEvent", "end", contest());

        verify(eventPublisher).publishEvent(any(ContestEventMessage.class));
        verifyNoInteractions(localDelayScheduler);
    }

    private Contest contest() {
        Contest contest = new Contest();
        contest.setId(1L);
        contest.setType(0);
        return contest;
    }
}
