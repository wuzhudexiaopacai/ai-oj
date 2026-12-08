package com.github.wuzhudexiaopacai.oj.judge.sandbox;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.github.wuzhudexiaopacai.oj.judge.entity.JudgeSandbox;
import com.github.wuzhudexiaopacai.oj.judge.mapper.JudgeSandboxMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 沙箱注册中心：定时健康探测刷新 last_heartbeat/status，选机时过滤心跳过期节点
 * <p>
 * 判题服务多实例部署时，通过 Redisson 锁保证同一时刻只有一个实例执行探测，
 * 避免对沙箱重复探测与并发写心跳。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
public class SandboxRegistry {

    /**
     * 探测任务分布式锁：保证多实例下每轮只有一个实例探测。
     * <p>
     * 不传 leaseTime，启用 Redisson watchdog（默认 30s 起、每 10s 自动续期），
     * 探测任务持有期间锁不会因固定租期到期而被其他实例抢走导致并发探测。
     */
    private static final String HEARTBEAT_LOCK_KEY = "judge:sandbox:heartbeat:lock";

    private final JudgeSandboxMapper judgeSandboxMapper;

    private final SandboxProbe sandboxProbe;

    private final RedissonClient redissonClient;

    /**
     * 心跳有效期（秒）：超过该时长未刷新视为过期
     */
    private final long staleSeconds;

    public SandboxRegistry(JudgeSandboxMapper judgeSandboxMapper,
                           SandboxProbe sandboxProbe,
                           RedissonClient redissonClient,
                           @Value("${ai-oj.judge.sandbox.stale-seconds:90}") long staleSeconds) {
        this.judgeSandboxMapper = judgeSandboxMapper;
        this.sandboxProbe = sandboxProbe;
        this.redissonClient = redissonClient;
        this.staleSeconds = staleSeconds;
    }

    /**
     * 定时探测所有沙箱：健康则刷新心跳并置在线，不可用则置离线
     * <p>
     * 多实例部署时只有拿到锁的实例执行探测，其余实例本轮直接跳过（下一轮再竞争）。
     */
    @Scheduled(fixedDelayString = "${ai-oj.judge.sandbox.heartbeat-interval-ms:30000}")
    public void refreshHeartbeats() {
        RLock lock = redissonClient.getLock(HEARTBEAT_LOCK_KEY);
        boolean locked;
        try {
            // waitTime=0：拿不到锁立即返回，不阻塞调度线程；不传 leaseTime 启用 Redisson watchdog 自动续期
            locked = lock.tryLock(0, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("沙箱心跳探测获取锁被中断，本轮跳过");
            return;
        }
        if (!locked) {
            log.debug("其他实例正在执行沙箱心跳探测，本轮跳过");
            return;
        }
        try {
            doRefreshHeartbeats();
        } finally {
            // watchdog 模式下当前线程持有时才解锁；线程已崩溃由 Redisson 在租期到期后自动释放
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private void doRefreshHeartbeats() {
        List<JudgeSandbox> sandboxes = judgeSandboxMapper.selectList(null);
        if (sandboxes == null || sandboxes.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (JudgeSandbox sandbox : sandboxes) {
            boolean healthy = sandboxProbe.healthy(sandbox.getBaseUrl());
            JudgeSandbox update = new JudgeSandbox();
            update.setId(sandbox.getId());
            update.setStatus(healthy ? 1 : 0);
            if (healthy) {
                update.setLastHeartbeat(now);
            }
            judgeSandboxMapper.updateById(update);
            if (healthy != Integer.valueOf(1).equals(sandbox.getStatus())) {
                log.info("沙箱状态变更 sandbox={} status={}", sandbox.getSandboxKey(), update.getStatus());
            }
        }
    }

    /**
     * 查询可调度沙箱：在线且心跳未过期（心跳为空的历史数据视为可用，由下一轮探测刷新）
     *
     * @return 可用沙箱列表
     */
    public List<JudgeSandbox> listAvailable() {
        LocalDateTime threshold = LocalDateTime.now().minusSeconds(staleSeconds);
        return judgeSandboxMapper.selectList(new LambdaQueryWrapper<JudgeSandbox>()
                .eq(JudgeSandbox::getStatus, 1)
                .and(w -> w.isNull(JudgeSandbox::getLastHeartbeat)
                        .or()
                        .ge(JudgeSandbox::getLastHeartbeat, threshold)));
    }

    /**
     * 心跳是否新鲜
     *
     * @param sandbox 沙箱
     * @param now     当前时间
     * @return true 未过期
     */
    boolean isFresh(JudgeSandbox sandbox, LocalDateTime now) {
        return sandbox.getLastHeartbeat() == null
                || sandbox.getLastHeartbeat().isAfter(now.minusSeconds(staleSeconds));
    }
}
