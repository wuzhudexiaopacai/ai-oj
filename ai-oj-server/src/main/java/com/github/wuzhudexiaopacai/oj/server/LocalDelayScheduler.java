package com.github.wuzhudexiaopacai.oj.server;

import jakarta.annotation.PreDestroy;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 进程内延时事件调度器。
 */
@Component
public class LocalDelayScheduler {

    private final ApplicationEventPublisher eventPublisher;
    private final ScheduledExecutorService executorService;

    public LocalDelayScheduler(ApplicationEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
        this.executorService = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "local-delay-event");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void publishLater(Object event, long delay, TimeUnit unit) {
        executorService.schedule(() -> eventPublisher.publishEvent(event), delay, unit);
    }

    @PreDestroy
    public void shutdown() {
        executorService.shutdown();
    }
}
