package com.github.wuzhudexiaopacai.oj.judge.mq;

import com.github.wuzhudexiaopacai.oj.judge.service.JudgeExecuteService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 判题提交事件监听。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JudgeSubmitConsumer {

    private final JudgeExecuteService judgeExecuteService;

    private final JudgeDlqConsumer judgeDlqConsumer;

    @Async
    @EventListener
    public void onMessage(JudgeSubmitMessage message) {
        if (message == null) {
            log.warn("判题提交事件为空，直接忽略");
            return;
        }
        log.info("收到判题事件 submitId={} submissionId={}", message.getSubmitId(), message.getSubmissionId());
        try {
            judgeExecuteService.execute(message.getSubmissionId());
        } catch (Exception e) {
            judgeDlqConsumer.onMessage(message, e);
        }
    }
}
