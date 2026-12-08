package com.github.wuzhudexiaopacai.oj.auth.mq;

import com.github.wuzhudexiaopacai.oj.auth.entity.SysLoginLog;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 登录日志生产者（monolith：发布进程内事件，LoginLogConsumer 异步落库，不阻塞登录主链路）
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoginLogProducer {

    private final ApplicationEventPublisher eventPublisher;

    /**
     * 发送登录日志
     *
     * @param userId    用户ID（失败可为空）
     * @param username  登录名
     * @param ip        登录IP
     * @param userAgent UA
     * @param success   是否成功：1成功 0失败
     * @param message   附加信息
     */
    public void send(Long userId, String username, String ip, String userAgent, Integer success, String message) {
        SysLoginLog loginLog = new SysLoginLog();
        loginLog.setUserId(userId);
        loginLog.setUsername(username == null ? "" : username);
        loginLog.setIp(ip == null ? "" : ip);
        loginLog.setUserAgent(userAgent == null ? "" : userAgent);
        loginLog.setSuccess(success);
        loginLog.setMessage(message == null ? "" : message);
        loginLog.setLoginTime(LocalDateTime.now());
        try {
            eventPublisher.publishEvent(loginLog);
        } catch (Exception e) {
            // 日志链路异常不影响登录主流程
            log.warn("登录日志序列化/发送异常：{}", e.getMessage());
        }
    }
}
