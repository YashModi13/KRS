package com.krs.backend.scheduler;

import com.krs.backend.services.DbBackupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DbBackupScheduler {

    private static final Logger logger = LoggerFactory.getLogger(DbBackupScheduler.class);

    private final DbBackupService dbBackupService;

    public DbBackupScheduler(DbBackupService dbBackupService) {
        this.dbBackupService = dbBackupService;
    }

    @Scheduled(
            fixedDelayString = "${app.db-backup.scheduler.poll-interval-ms:60000}",
            initialDelayString = "${app.db-backup.scheduler.initial-delay-ms:60000}"
    )
    public void checkAndRunScheduledBackup() {
        try {
            dbBackupService.executeScheduledBackupIfDue();
        } catch (RuntimeException ex) {
            logger.error("Unexpected error in database backup scheduler tick: {}", ex.getMessage(), ex);
        }
    }
}
