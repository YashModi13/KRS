package com.krs.backend.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "db_backup_config", schema = "krs_schema")
public class DbBackupConfig {

    public static final Long SINGLETON_ID = 1L;

    @Id
    private Long id;

    @Column(name = "scheduler_enabled", nullable = false)
    private Boolean schedulerEnabled;

    @Column(name = "frequency", nullable = false, length = 20)
    private String frequency;

    @Column(name = "schedule_time", nullable = false, length = 10)
    private String scheduleTime;

    @Column(name = "day_of_week", nullable = false, length = 15)
    private String dayOfWeek;

    @Column(name = "interval_hours", nullable = false)
    private Integer intervalHours;

    @Column(name = "timezone", nullable = false, length = 60)
    private String timezone;

    @Column(name = "last_run_at")
    private LocalDateTime lastRunAt;

    @Column(name = "last_run_status", length = 20)
    private String lastRunStatus;

    @Column(name = "last_run_message", columnDefinition = "TEXT")
    private String lastRunMessage;

    @Column(name = "next_run_at")
    private LocalDateTime nextRunAt;

    @Column(name = "updated_by", length = 150)
    private String updatedBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = SINGLETON_ID;
        }
        if (updatedAt == null) {
            updatedAt = LocalDateTime.now(ZoneId.systemDefault());
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now(ZoneId.systemDefault());
    }
}
