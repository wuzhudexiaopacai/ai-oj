package com.github.wuzhudexiaopacai.oj.problem.mq;

import com.github.wuzhudexiaopacai.oj.api.dto.JudgeResultMessage;
import com.github.wuzhudexiaopacai.oj.common.core.constant.MqConstants;
import com.github.wuzhudexiaopacai.oj.common.core.constant.RedisKeys;
import com.github.wuzhudexiaopacai.oj.common.core.enums.JudgeStatusEnum;
import com.github.wuzhudexiaopacai.oj.problem.entity.Problem;
import com.github.wuzhudexiaopacai.oj.problem.mapper.ProblemMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * 题目统计消费者（订阅判题结果，累加 submit_count / accept_count）
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = MqConstants.JUDGE_RESULT_TOPIC, consumerGroup = MqConstants.GROUP_PROBLEM_STAT)
public class ProblemStatConsumer implements RocketMQListener<JudgeResultMessage> {

    /**
     * 统计幂等标记前缀（+ submitId，TTL 7 天）
     */
    private static final String STAT_IDEM_KEY = "problem:stat:idem:";

    private final ProblemMapper problemMapper;
    private final RedisTemplate<String, Object> redisTemplate;

    @Override
    public void onMessage(JudgeResultMessage message) {
        if (message == null || message.getSubmitId() == null || message.getProblemId() == null) {
            log.warn("判题结果消息字段缺失，直接消费成功: {}", message);
            return;
        }
        // 幂等：同一提交只统计一次，重复消息直接消费成功（submitId 为前端生成的 UUID，全局唯一）
        String idemKey = STAT_IDEM_KEY + message.getSubmitId();
        Boolean first = redisTemplate.opsForValue().setIfAbsent(idemKey, "1", 7, TimeUnit.DAYS);
        if (Boolean.FALSE.equals(first)) {
            log.info("判题结果消息重复，跳过统计: submitId={}", message.getSubmitId());
            return;
        }
        try {
            int acceptDelta = Objects.equals(message.getStatusCode(), JudgeStatusEnum.ACCEPTED.getCode()) ? 1 : 0;
            problemMapper.incrementStat(message.getProblemId(), acceptDelta);
        } catch (Exception e) {
            // 处理失败清理幂等标记，让消息重试时重新消费；清理本身也要兜底，否则吞掉原始异常且标记残留会导致永久丢统计
            clearIdemFlagSilently(idemKey);
            log.error("题目统计失败: {}", message, e);
            throw e;
        }
        // 缓存失效是旁路操作：失败不能重放整条消息，否则已成功的统计会被重复累加，交给缓存 TTL 自然过期
        // 与 UserStatConsumer 对齐：题目详情页展示 submitCount/acceptCount，主动失效避免长期读到旧值
        evictProblemDetailSilently(message.getProblemId());
    }

    /**
     * 清理幂等标记（Redis 抖动时不能让清理异常吞掉原始异常，否则标记残留会让下次消费直接跳过）
     */
    private void clearIdemFlagSilently(String idemKey) {
        try {
            redisTemplate.delete(idemKey);
        } catch (Exception ignore) {
            log.warn("清理统计幂等标记失败 idemKey={}，等待 TTL 自然过期", idemKey, ignore);
        }
    }

    /**
     * 主动失效题目详情缓存（ProblemDetailVO 含 submitCount/acceptCount，前端详情页直接展示）
     */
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
