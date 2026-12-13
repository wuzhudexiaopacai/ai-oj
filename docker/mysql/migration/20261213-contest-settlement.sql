-- =============================================================
-- 比赛结算状态落库：状态扫描任务在结束宽限期后结算榜单并标记 settled，
-- 进程重启/结算失败后由后续扫描自动补结算（不再依赖进程内延时事件）
-- 适用场景：已初始化过的库（docker/mysql/init 只在首次建卷时执行）
-- 全新部署无需执行，04-contest.sql 已包含该列与索引
-- =============================================================
USE ai_oj_monolith;

ALTER TABLE contest
    ADD COLUMN settled TINYINT NOT NULL DEFAULT 0 COMMENT '结算状态：0未结算 1已结算' AFTER auth,
    ADD KEY idx_status_end (status, end_time);
