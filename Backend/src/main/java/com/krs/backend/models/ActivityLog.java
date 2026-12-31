package com.krs.backend.models;

import com.krs.backend.utils.AppTime;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "activity_logs", schema = "krs_schema")
public class ActivityLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "username", nullable = false, length = 150)
    private String username;

    @Column(name = "action", nullable = false, length = 40)
    private String action;

    @Column(name = "module_key", nullable = false, length = 80)
    private String moduleKey;

    @Column(name = "module_label", nullable = false, length = 150)
    private String moduleLabel;

    @Column(name = "project_id")
    private Long projectId;

    @Column(name = "project_ref", length = 255)
    private String projectRef;

    @Column(name = "tender_id", length = 255)
    private String tenderId;

    @Column(name = "record_id", length = 100)
    private String recordId;

    @Column(name = "record_label", length = 500)
    private String recordLabel;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "changes_json", columnDefinition = "TEXT")
    private String changesJson;

    @Column(name = "target_route", length = 500)
    private String targetRoute;

    @Column(name = "browser_device", length = 300)
    private String browserDevice;

    @Column(name = "ip_address", length = 100)
    private String ipAddress;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = AppTime.nowDateTime();
        }
    }
}
