package com.krs.backend.models;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "email_config", schema = "krs_schema")
public class EmailConfig {

    public static final Long SINGLETON_ID = 1L;

    @Id
    private Long id;

    @Column(name = "brevo_enabled", nullable = false)
    private Boolean brevoEnabled;

    @Column(name = "brevo_api_url", nullable = false, length = 500)
    private String brevoApiUrl;

    @Column(name = "sender_name", nullable = false, length = 200)
    private String senderName;

    @Column(name = "sender_email", nullable = false, length = 255)
    private String senderEmail;

    @Column(name = "daily_limit", nullable = false)
    private Integer dailyLimit;

    @Column(name = "otp_expiry_minutes", nullable = false)
    private Integer otpExpiryMinutes;

    @Column(name = "otp_max_attempts", nullable = false)
    private Integer otpMaxAttempts;

    @Column(name = "resend_cooldown_seconds", nullable = false)
    private Integer resendCooldownSeconds;

    @Column(name = "logo_url", nullable = false, length = 1000)
    private String logoUrl;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        updatedAt = LocalDateTime.now(ZoneId.systemDefault());
    }
}
