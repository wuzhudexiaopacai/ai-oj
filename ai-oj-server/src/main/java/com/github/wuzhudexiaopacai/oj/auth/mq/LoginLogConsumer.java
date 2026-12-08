package com.github.wuzhudexiaopacai.oj.auth.mq;

import com.github.wuzhudexiaopacai.oj.auth.entity.SysLoginLog;
import com.github.wuzhudexiaopacai.oj.auth.mapper.SysLoginLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 登录日志消费者（monolith：监听进程内事件，异步落库 sys_login_log）
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoginLogConsumer {

    private final SysLoginLogMapper loginLogMapper;

    @Async
    @EventListener
    public void onMessage(SysLoginLog loginLog) {
        try {
            loginLogMapper.insert(loginLog);
        } catch (Exception e) {
            // 日志链路失败不重试，记录运行日志即可
            log.error("登录日志落库失败：{}", e.getMessage(), e);
        }
    }
}
