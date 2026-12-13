package com.github.wuzhudexiaopacai.oj.contest.task;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.github.wuzhudexiaopacai.oj.common.core.enums.ContestStatusEnum;
import com.github.wuzhudexiaopacai.oj.contest.entity.Contest;
import com.github.wuzhudexiaopacai.oj.contest.mapper.ContestMapper;
import com.github.wuzhudexiaopacai.oj.contest.service.ContestRankService;
import com.github.wuzhudexiaopacai.oj.contest.service.ContestService;
import com.github.wuzhudexiaopacai.oj.contest.service.impl.ContestServiceImpl;
import com.github.wuzhudexiaopacai.oj.contest.vo.ContestTimeVO;
import com.github.wuzhudexiaopacai.oj.contest.websocket.ContestWsPushService;
import com.github.wuzhudexiaopacai.oj.judge.service.ContestSettlementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 比赛状态机扫描任务：驱动 SCHEDULED→RUNNING→ENDED 迁移，
 * 并在结束宽限期后结算榜单（contest.settled 落库，失败/重启自动补结算）
 * <p>
 * 多实例部署时通过 Redisson 分布式锁（看门狗自动续期）保证同一时刻仅一个实例执行扫描；
 * 状态更新使用 MyBatis-Plus 乐观锁，更新失败说明已被并发迁移/修改，直接跳过。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ContestStatusScanTask {

    /**
     * 扫描分布式锁 key（看门狗续期，任务挂掉后自动释放）
     */
    private static final String SCAN_LOCK_KEY = "contest:lock:scan";

    /**
     * 单次扫描每类迁移的最大处理条数（防长事务/长任务）
     */
    private static final int SCAN_BATCH_LIMIT = 100;

    /**
     * 结算状态：未结算（contest.settled）
     */
    private static final int SETTLED_NO = 0;

    /**
     * 结算状态：已结算
     */
    private static final int SETTLED_YES = 1;

    private final ContestMapper contestMapper;

    private final RedissonClient redissonClient;

    private final RedisTemplate<String, Object> redisTemplate;

    private final ContestSettlementService contestSettlementService;

    private final ContestService contestService;

    private final ContestRankService contestRankService;

    private final ContestWsPushService wsPushService;

    /**
     * 结算宽限期（秒）：比赛结束后等待该时长再结算，让截止前已提交但仍在排队/判题的提交先落库，
     * 避免最终榜单漏掉这些成绩；0 表示结束后立即结算
     */
    @Value("${ai-oj.contest.settle-grace-seconds:300}")
    private long settleGraceSeconds;

    /**
     * 定时扫描（间隔取配置 ai-oj.contest.status-scan-interval-ms，默认 5s）
     */
    @Scheduled(fixedDelayString = "${ai-oj.contest.status-scan-interval-ms:5000}")
    public void scan() {
        RLock lock = redissonClient.getLock(SCAN_LOCK_KEY);
        // tryLock 不等待：未抢到锁说明其他实例正在执行，直接跳过本周期；看门狗保证持锁期间自动续期
        if (!lock.tryLock()) {
            return;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            // 先迁移开赛（SCHEDULED→RUNNING），再迁移结束（RUNNING→ENDED），保证超短比赛两个状态按序生效
            // 状态迁移只做落库与 WebSocket 推送；榜单结算由下方独立步骤按宽限期扫描驱动
            migrate(now, ContestStatusEnum.SCHEDULED, ContestStatusEnum.RUNNING,
                    Contest::getStartTime);
            migrate(now, ContestStatusEnum.RUNNING, ContestStatusEnum.ENDED,
                    Contest::getEndTime);
            // 结算结束满宽限期的比赛：结算状态落库，进程重启/上次失败都能在后续周期自动补结算
            settleEndedContests(now);
            // 到达封榜时间的进行中比赛冻结一次榜单：封榜快照缺失时排行榜会降级为实时榜，普通用户仍能看到最新结果
            snapshotSealedContests(now);
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 批量迁移状态
     *
     * @param now        当前时间
     * @param from       源状态
     * @param to         目标状态
     * @param timeGetter 触发时间字段（start_time / end_time）
     */
    private void migrate(LocalDateTime now, ContestStatusEnum from, ContestStatusEnum to,
                         SFunction<Contest, LocalDateTime> timeGetter) {
        List<Contest> contests = contestMapper.selectList(new LambdaQueryWrapper<Contest>()
                .eq(Contest::getStatus, from.name())
                .le(timeGetter, now)
                .orderByAsc(Contest::getId)
                .last("LIMIT " + SCAN_BATCH_LIMIT));
        for (Contest contest : contests) {
            Contest update = new Contest();
            update.setId(contest.getId());
            update.setStatus(to.name());
            // 乐观锁：携带扫描时读到的版本号，更新失败说明已被并发迁移/修改，跳过等下周期
            update.setVersion(contest.getVersion());
            int rows = contestMapper.updateById(update);
            if (rows == 0) {
                log.info("比赛状态迁移冲突跳过 contestId={} {}->{}", contest.getId(), from, to);
                continue;
            }
            // 状态变更属于写操作，主动失效详情缓存
            redisTemplate.delete(ContestServiceImpl.CONTEST_INFO_CACHE + contest.getId());
            // 开赛/结束状态迁移实时推送做题页，前端据此切换倒计时阶段与提交可用性
            ContestTimeVO snapshot = contestService.timeSnapshot(contest.getId());
            if (snapshot != null) {
                wsPushService.publish(snapshot);
            }
        }
    }

    /**
     * 结算已结束且已过宽限期的比赛
     * <p>
     * 用 contest.settled 标记结算状态而不是进程内延时事件：进程重启、实例切换或上一轮结算失败后，
     * 后续扫描周期仍能自动补结算；结算逻辑本身幂等（重算名次并覆盖快照）。
     *
     * @param now 当前时间
     */
    private void settleEndedContests(LocalDateTime now) {
        LocalDateTime threshold = now.minusSeconds(Math.max(settleGraceSeconds, 0));
        List<Contest> contests = contestMapper.selectList(new LambdaQueryWrapper<Contest>()
                .eq(Contest::getStatus, ContestStatusEnum.ENDED.name())
                .eq(Contest::getSettled, SETTLED_NO)
                .le(Contest::getEndTime, threshold)
                .orderByAsc(Contest::getId)
                .last("LIMIT " + SCAN_BATCH_LIMIT));
        for (Contest contest : contests) {
            try {
                contestSettlementService.settle(contest.getId(), contest.getType());
                Contest update = new Contest();
                update.setId(contest.getId());
                update.setSettled(SETTLED_YES);
                // 乐观锁：携带扫描时读到的版本号，避免覆盖并发修改；失败则下轮重试（重结算幂等）
                update.setVersion(contest.getVersion());
                contestMapper.updateById(update);
            } catch (Exception e) {
                // 结算失败保持未结算，下一轮扫描自动重试
                log.error("比赛结算失败，等待重试 contestId={}", contest.getId(), e);
            }
        }
    }

    /**
     * 为已到封榜时间的进行中比赛写入冻结快照（已写入的跳过，快照永久保留）
     *
     * @param now 当前时间
     */
    private void snapshotSealedContests(LocalDateTime now) {
        List<Contest> sealed = contestMapper.selectList(new LambdaQueryWrapper<Contest>()
                .eq(Contest::getStatus, ContestStatusEnum.RUNNING.name())
                .isNotNull(Contest::getSealTime)
                .le(Contest::getSealTime, now)
                .orderByAsc(Contest::getId)
                .last("LIMIT " + SCAN_BATCH_LIMIT));
        for (Contest contest : sealed) {
            try {
                contestRankService.writeSealSnapshotIfAbsent(contest.getId());
            } catch (Exception e) {
                // 单个比赛结算失败不影响其他比赛与本轮状态扫描
                log.error("封榜快照写入失败 contestId={}", contest.getId(), e);
            }
        }
    }
}
