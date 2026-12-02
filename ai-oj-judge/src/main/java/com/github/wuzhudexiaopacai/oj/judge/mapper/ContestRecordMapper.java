package com.github.wuzhudexiaopacai.oj.judge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.github.wuzhudexiaopacai.oj.judge.entity.ContestRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 比赛成绩 Mapper
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Mapper
public interface ContestRecordMapper extends BaseMapper<ContestRecord> {

    /**
     * 成绩合并：得分/通过数只会增大，用 GREATEST 防止并发或乱序消息把成绩改小；
     * 罚时不能用 GREATEST —— 更早的 AC 晚于较晚的 AC 落库时，重算值会变小，
     * 单调合并会把偏大的罚时永久固化；罚时直接覆盖写，重算基于 DB 全量已落库提交，
     * 后续结果消息再触发重算即可收敛到正确值。
     *
     * @param id             成绩记录 ID
     * @param totalScore     重算后的总分
     * @param acceptCount    重算后的通过题数
     * @param penaltySeconds 重算后的罚时（秒）
     * @return 影响行数
     */
    @Update("UPDATE contest_record SET "
            + "total_score = GREATEST(total_score, #{totalScore}), "
            + "accept_count = GREATEST(accept_count, #{acceptCount}), "
            + "penalty_seconds = #{penaltySeconds} "
            + "WHERE id = #{id} AND deleted = 0")
    int mergeScore(@Param("id") Long id,
                   @Param("totalScore") Integer totalScore,
                   @Param("acceptCount") Integer acceptCount,
                   @Param("penaltySeconds") Long penaltySeconds);
}
