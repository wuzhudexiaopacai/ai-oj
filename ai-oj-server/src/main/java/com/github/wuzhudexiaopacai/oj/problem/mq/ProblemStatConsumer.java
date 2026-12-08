package com.github.wuzhudexiaopacai.oj.problem.mq;

import com.github.wuzhudexiaopacai.oj.api.dto.JudgeResultMessage;
import com.github.wuzhudexiaopacai.oj.common.core.constant.RedisKeys;
import com.github.wuzhudexiaopacai.oj.common.core.enums.JudgeStatusEnum;
import com.github.wuzhudexiaopacai.oj.problem.entity.Problem;
import com.github.wuzhudexiaopacai.oj.problem.mapper.ProblemMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * 题目统计事件监听（累加 submit_count / accept_count）。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProblemStatConsumer {

    private static final String STAT_IDEM_KEY = "problem:stat:idem:";

    private final ProblemMapper problemMapper;
    private final RedisTemplate<String, Object> redisTemplate;

    @EventListener
    public void onMessage(JudgeResultMessage message) {
        if (message == null || message.getSubmitId() == null || message.getProblemId() == null) {
            log.warn("判题结果事件字段缺失，直接忽略: {}", message);
            return;
        }
        String idemKey = STAT_IDEM_KEY + message.getSubmitId();
        Boolean first = redisTemplate.opsForValue().setIfAbsent(idemKey, "1", 7, TimeUnit.DAYS);
        if (Boolean.FALSE.equals(first)) {
            log.info("判题结果事件重复，跳过统计: submitId={}", message.getSubmitId());
            return;
        }
        try {
            int acceptDelta = Objects.equals(message.getStatusCode(), JudgeStatusEnum.ACCEPTED.getCode()) ? 1 : 0;
            problemMapper.incrementStat(message.getProblemId(), acceptDelta);
        } catch (Exception e) {
            clearIdemFlagSilently(idemKey);
            log.error("题目统计失败: {}", message, e);
            throw e;
        }
        evictProblemDetailSilently(message.getProblemId());
    }

    private void clearIdemFlagSilently(String idemKey) {
        try {
            redisTemplate.delete(idemKey);
        } catch (Exception ignore) {
            log.warn("清理统计幂等标记失败 idemKey={}，等待 TTL 自然过期", idemKey, ignore);
        }
    }

    private void evictProblemDetailSilently(Long problemId) {
        try {
            Problem problem = problemMapper.selectById(problemId);
            if (problem == null || problem.getProblemKey() == null) {
                return;
            }
            redisTemplate.delete(RedisKeys.PROBLEM_DETAIL + problem.getProblemKey());
        } catch (Exception e) {
            log.warn("题目详情缓存失效失败 problemId={}，等待 TTL 自然过期", problemId, e);
        }
    }
}
