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
@Table(name = "app_settings", schema = "krs_schema")
public class AppSettings {

    public static final Long SINGLETON_ID = 1L;

    @Id
    private Long id;

    @Column(name = "app_name", nullable = false, length = 120)
    private String appName;

    @Column(name = "organization_title", nullable = false, length = 180)
    private String organizationTitle;

    @Column(name = "default_fiscal_year", nullable = false, length = 20)
    private String defaultFiscalYear;

    @Column(name = "login_tagline", nullable = false, length = 255)
    private String loginTagline;

    @Column(name = "login_footer", nullable = false, length = 255)
    private String loginFooter;

    @Column(name = "logo_storage_path", length = 500)
    private String logoStoragePath;

    @Column(name = "logo_content_type", length = 80)
    private String logoContentType;

    @Column(name = "notification_sound", nullable = false, length = 40)
    private String notificationSound;

    @Column(name = "updated_by", length = 150)
    private String updatedBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = SINGLETON_ID;
        }
        if (notificationSound == null || notificationSound.isBlank()) {
            notificationSound = "CLASSIC_CHIME";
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
