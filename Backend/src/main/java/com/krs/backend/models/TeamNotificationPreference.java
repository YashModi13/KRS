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
@Table(
        name = "team_notification_preferences",
        schema = "krs_schema",
        indexes = {
                @Index(name = "idx_team_notif_prefs_pair", columnList = "manager_user_id, member_user_id")
        }
)
public class TeamNotificationPreference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "manager_user_id", nullable = false)
    private Long managerUserId;

    @Column(name = "member_user_id", nullable = false)
    private Long memberUserId;

    @Builder.Default
    @Column(name = "mute_all", nullable = false)
    private Boolean muteAll = false;

    @Column(name = "page_key", length = 80)
    private String pageKey;

    @Column(name = "action_type", length = 20)
    private String actionType;

    @Builder.Default
    @Column(name = "is_enabled", nullable = false)
    private Boolean isEnabled = true;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        updatedAt = LocalDateTime.now(ZoneId.systemDefault());
        if (muteAll == null) {
            muteAll = false;
        }
        if (isEnabled == null) {
            isEnabled = true;
        }
    }
}
