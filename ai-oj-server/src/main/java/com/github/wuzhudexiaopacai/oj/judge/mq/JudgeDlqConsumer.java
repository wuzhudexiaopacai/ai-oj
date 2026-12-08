package com.github.wuzhudexiaopacai.oj.judge.mq;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.wuzhudexiaopacai.oj.common.core.enums.JudgeStatusEnum;
import com.github.wuzhudexiaopacai.oj.judge.entity.BizDeadLetter;
import com.github.wuzhudexiaopacai.oj.judge.entity.JudgeSubmission;
import com.github.wuzhudexiaopacai.oj.judge.mapper.BizDeadLetterMapper;
import com.github.wuzhudexiaopacai.oj.judge.mapper.JudgeSubmissionMapper;
import com.github.wuzhudexiaopacai.oj.judge.service.JudgeExecuteService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 判题失败归档（归档 + 兜底置 SYSTEM_ERROR）。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JudgeDlqConsumer {

    private static final String SUBMIT_EVENT_TYPE = "AI_OJ_JUDGE_SUBMIT";
    private static final String SUBMIT_LISTENER_NAME = "ai-oj-judge-submit-consumer";

    private final BizDeadLetterMapper bizDeadLetterMapper;

    private final JudgeSubmissionMapper judgeSubmissionMapper;

    private final JudgeExecuteService judgeExecuteService;

    private final ObjectMapper objectMapper;

    public void onMessage(JudgeSubmitMessage submitMessage, Exception cause) {
        String msgId = "local-judge-" + (submitMessage.getSubmissionId() == null
                ? UUID.randomUUID() : submitMessage.getSubmissionId());
        String body;
        try {
            body = objectMapper.writeValueAsString(submitMessage);
        } catch (Exception e) {
            log.error("判题失败事件序列化失败，无法归档: {}", submitMessage, e);
            return;
        }
        log.error("判题多次失败，进入本地死信归档 msgId={} body={}", msgId, body, cause);

        // 仅本次成功置为终态才广播，避免并发判题已产出正常结果后又广播 SYSTEM_ERROR
        try {
            JudgeSubmission submission = submitMessage.getSubmissionId() == null
                    ? judgeSubmissionMapper.selectOne(new LambdaQueryWrapper<JudgeSubmission>()
                            .eq(JudgeSubmission::getSubmitId, submitMessage.getSubmitId()))
                    : judgeSubmissionMapper.selectById(submitMessage.getSubmissionId());
            if (submission != null && !JudgeStatusEnum.fromCode(submission.getStatus()).isTerminal()
                    && judgeExecuteService.transitionToTerminalAndSaveOutbox(submission,
                            JudgeStatusEnum.SYSTEM_ERROR, "判题多次失败，已归档")) {
                judgeExecuteService.broadcast(submission);
            }
        } catch (Exception e) {
            log.error("判题失败归档前兜底失败 msgId={}", msgId, e);
        }

        BizDeadLetter deadLetter = new BizDeadLetter();
        deadLetter.setTopic(SUBMIT_EVENT_TYPE);
        deadLetter.setConsumerGroup(SUBMIT_LISTENER_NAME);
        deadLetter.setMsgId(msgId);
        deadLetter.setMsgBody(body);
        deadLetter.setRetryTimes(JudgeExecuteService.JUDGE_MAX_RETRY);
        deadLetter.setStatus(0);
        try {
            bizDeadLetterMapper.insert(deadLetter);
        } catch (DuplicateKeyException e) {
            log.info("判题失败事件已归档，幂等跳过 msgId={}", msgId);
        }
    }
}
