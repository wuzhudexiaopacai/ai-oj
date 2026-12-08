package com.github.wuzhudexiaopacai.oj.contest.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 比赛事件（start|end），结束事件用于回写 rank_snapshot
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Data
public class ContestEventMessage implements Serializable {

    /**
     * 事件类型：start 开赛 / end 结束
     */
    private String eventType;

    /**
     * 比赛 ID
     */
    private Long contestId;

    /**
     * 赛制：0 ACM 1 OI
     */
    private Integer contestType;

    /**
     * 事件时间戳（毫秒）
     */
    private Long timestamp;
}
