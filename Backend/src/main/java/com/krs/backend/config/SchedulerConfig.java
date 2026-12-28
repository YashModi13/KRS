package com.krs.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

@Configuration
public class SchedulerConfig implements SchedulingConfigurer {

    private static final Logger logger = LoggerFactory.getLogger(SchedulerConfig.class);

    @Value("${app.scheduler.virtual-threads.enabled:true}")
    private boolean virtualThreadsEnabled;

    @Value("${app.scheduler.thread-name-prefix:krs-vt-scheduler-}")
    private String threadNamePrefix;

    @Value("${app.scheduler.pool-size:4}")
    private int poolSize;

    @Value("${app.scheduler.termination-timeout-ms:10000}")
    private long terminationTimeoutMs;

    @Bean(name = "taskScheduler")
    public TaskScheduler taskScheduler() {
        if (virtualThreadsEnabled) {
            SimpleAsyncTaskScheduler scheduler = new SimpleAsyncTaskScheduler();
            scheduler.setVirtualThreads(true);
            scheduler.setThreadNamePrefix(threadNamePrefix);
            scheduler.setTaskTerminationTimeout(terminationTimeoutMs);
            scheduler.setErrorHandler(t -> logger.error("Unhandled scheduler error on thread {}: {}",
                    Thread.currentThread(), t.getMessage(), t));
            logger.info("TaskScheduler initialized with Java 21 virtual threads (prefix: {}).", threadNamePrefix);
            return scheduler;
        }
        ThreadPoolTaskScheduler fallback = new ThreadPoolTaskScheduler();
        fallback.setPoolSize(Math.max(1, poolSize));
        fallback.setThreadNamePrefix(threadNamePrefix);
        fallback.setWaitForTasksToCompleteOnShutdown(true);
        fallback.setAwaitTerminationSeconds((int) Math.max(1, terminationTimeoutMs / 1000L));
        fallback.setErrorHandler(t -> logger.error("Unhandled scheduler error on thread {}: {}",
                Thread.currentThread(), t.getMessage(), t));
        fallback.initialize();
        logger.info("TaskScheduler initialized with platform thread pool (size: {}, prefix: {}).",
                fallback.getPoolSize(), threadNamePrefix);
        return fallback;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar taskRegistrar) {
        taskRegistrar.setTaskScheduler(taskScheduler());
    }
}
