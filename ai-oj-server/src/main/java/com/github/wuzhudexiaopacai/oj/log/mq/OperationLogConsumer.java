package com.github.wuzhudexiaopacai.oj.log.mq;

import com.github.wuzhudexiaopacai.oj.common.core.dto.OperationLogMessage;
import com.github.wuzhudexiaopacai.oj.log.entity.SysOperationLog;
import com.github.wuzhudexiaopacai.oj.log.mapper.SysOperationLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 操作日志消费者（monolith：监听进程内事件，统一落库）
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OperationLogConsumer {

    private final SysOperationLogMapper operationLogMapper;

    @Async
    @EventListener
    public void onMessage(OperationLogMessage source) {
        try {
            SysOperationLog entity = new SysOperationLog();
            BeanUtils.copyProperties(source, entity);
            // 消费线程没有登录上下文，审计人直接用消息里的操作人，避免 create_by/update_by 恒为 NULL
            entity.setCreateBy(source.getUserId());
            entity.setUpdateBy(source.getUserId());
            operationLogMapper.insert(entity);
        } catch (Exception e) {
            // 消费失败不重试爆队列，记录到运行日志由 Kibana 检索
            log.error("操作日志消费失败：{}", e.getMessage(), e);
        }
    }
}
