package com.github.wuzhudexiaopacai.oj.judge.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.wuzhudexiaopacai.oj.common.core.exception.BizException;
import com.github.wuzhudexiaopacai.oj.common.web.result.PageResult;
import com.github.wuzhudexiaopacai.oj.judge.dto.DeadLetterQuery;
import com.github.wuzhudexiaopacai.oj.judge.entity.BizDeadLetter;
import com.github.wuzhudexiaopacai.oj.judge.mapper.BizDeadLetterMapper;
import com.github.wuzhudexiaopacai.oj.judge.mq.JudgeSubmitMessage;
import com.github.wuzhudexiaopacai.oj.judge.vo.DeadLetterVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 死信归档服务测试。
 */
@ExtendWith(MockitoExtension.class)
class DeadLetterServiceImplTest {

    @Mock
    private BizDeadLetterMapper bizDeadLetterMapper;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private DeadLetterServiceImpl deadLetterService;

    @Test
    @SuppressWarnings("unchecked")
    void pageShouldMapStatusLabel() {
        BizDeadLetter letter = new BizDeadLetter();
        letter.setId(1L);
        letter.setStatus(1);
        letter.setMsgId("msg-1");
        when(bizDeadLetterMapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<BizDeadLetter> page = invocation.getArgument(0);
            page.setRecords(List.of(letter));
            page.setTotal(1);
            return page;
        });

        PageResult<DeadLetterVO> result = deadLetterService.page(new DeadLetterQuery());

        assertEquals(1, result.getTotal());
        assertEquals("已重放", result.getRecords().get(0).getStatusLabel());
    }

    @Test
    void replayShouldPublishEventAndMarkHandled() {
        BizDeadLetter letter = pendingLetter();
        when(bizDeadLetterMapper.selectById(1L)).thenReturn(letter);
        when(bizDeadLetterMapper.update(any(BizDeadLetter.class), any())).thenReturn(1);

        deadLetterService.replay(1L, "沙箱恢复后重放");

        verify(eventPublisher).publishEvent(any(JudgeSubmitMessage.class));
        ArgumentCaptor<BizDeadLetter> captor = ArgumentCaptor.forClass(BizDeadLetter.class);
        verify(bizDeadLetterMapper).update(captor.capture(), any());
        assertEquals(1, captor.getValue().getStatus());
        assertEquals(4, captor.getValue().getRetryTimes());
        assertEquals("沙箱恢复后重放", captor.getValue().getHandleRemark());
    }

    @Test
    void replayShouldRejectAlreadyHandledLetter() {
        BizDeadLetter letter = pendingLetter();
        letter.setStatus(2);
        when(bizDeadLetterMapper.selectById(1L)).thenReturn(letter);

        assertThrows(BizException.class, () -> deadLetterService.replay(1L, "重复处理"));
        verify(eventPublisher, never()).publishEvent(any(JudgeSubmitMessage.class));
        verify(bizDeadLetterMapper, never()).update(any(BizDeadLetter.class), any());
    }

    @Test
    void replayShouldRejectMissingLetter() {
        when(bizDeadLetterMapper.selectById(1L)).thenReturn(null);

        assertThrows(BizException.class, () -> deadLetterService.replay(1L, "不存在"));
        verify(eventPublisher, never()).publishEvent(any(JudgeSubmitMessage.class));
    }

    @Test
    void replayShouldNotMarkHandledWhenPublishFails() {
        BizDeadLetter letter = pendingLetter();
        when(bizDeadLetterMapper.selectById(1L)).thenReturn(letter);
        doThrow(new RuntimeException("listener down")).when(eventPublisher)
                .publishEvent(any(JudgeSubmitMessage.class));

        assertThrows(BizException.class, () -> deadLetterService.replay(1L, "发送失败"));
        verify(bizDeadLetterMapper, never()).update(any(BizDeadLetter.class), any());
    }

    @Test
    void replayShouldFailWhenConcurrentHandled() {
        BizDeadLetter letter = pendingLetter();
        when(bizDeadLetterMapper.selectById(1L)).thenReturn(letter);
        when(bizDeadLetterMapper.update(any(BizDeadLetter.class), any())).thenReturn(0);

        assertThrows(BizException.class, () -> deadLetterService.replay(1L, "并发处理"));
    }

    @Test
    void ignoreShouldNotPublishEvent() {
        BizDeadLetter letter = pendingLetter();
        when(bizDeadLetterMapper.selectById(1L)).thenReturn(letter);
        when(bizDeadLetterMapper.update(any(BizDeadLetter.class), any())).thenReturn(1);

        deadLetterService.ignore(1L, "重复消息");

        verify(eventPublisher, never()).publishEvent(any(JudgeSubmitMessage.class));
        ArgumentCaptor<BizDeadLetter> captor = ArgumentCaptor.forClass(BizDeadLetter.class);
        verify(bizDeadLetterMapper).update(captor.capture(), any());
        assertEquals(2, captor.getValue().getStatus());
        assertEquals(3, captor.getValue().getRetryTimes());
        assertEquals("重复消息", captor.getValue().getHandleRemark());
    }

    @Test
    void remarkShouldBeTruncatedTo512Chars() {
        BizDeadLetter letter = pendingLetter();
        when(bizDeadLetterMapper.selectById(1L)).thenReturn(letter);
        when(bizDeadLetterMapper.update(any(BizDeadLetter.class), any())).thenReturn(1);

        deadLetterService.ignore(1L, "x".repeat(600));

        ArgumentCaptor<BizDeadLetter> captor = ArgumentCaptor.forClass(BizDeadLetter.class);
        verify(bizDeadLetterMapper).update(captor.capture(), any());
        assertEquals(512, captor.getValue().getHandleRemark().length());
    }

    private BizDeadLetter pendingLetter() {
        BizDeadLetter letter = new BizDeadLetter();
        letter.setId(1L);
        letter.setTopic("AI_OJ_JUDGE_SUBMIT");
        letter.setConsumerGroup("ai-oj-judge-submit-consumer");
        letter.setMsgId("msg-1");
        letter.setMsgBody("{\"submitId\":\"abc\"}");
        letter.setRetryTimes(3);
        letter.setStatus(0);
        return letter;
    }
}
