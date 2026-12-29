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
        name = "notification_module_rules",
        schema = "krs_schema",
        indexes = {
                @Index(name = "idx_notif_module_rules_enabled_order", columnList = "is_enabled, sort_order")
        }
)
public class NotificationModuleRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "api_prefix", nullable = false, length = 150)
    private String apiPrefix;

    @Column(name = "path_contains", length = 100)
    private String pathContains;

    @Column(name = "label", nullable = false, length = 100)
    private String label;

    @Column(name = "target_route", nullable = false, length = 200)
    private String targetRoute;

    @Column(name = "target_route_template", length = 255)
    private String targetRouteTemplate;

    @Column(name = "deep_link_param", length = 40)
    private String deepLinkParam;

    @Column(name = "page_key", length = 80)
    private String pageKey;

    @Column(name = "ws_topics", length = 255)
    private String wsTopics;

    @Column(name = "entity_name", length = 80)
    private String entityName;

    @Builder.Default
    @Column(name = "is_singleton", nullable = false)
    private Boolean isSingleton = false;

    @Column(name = "action_verb_override", length = 60)
    private String actionVerbOverride;

    @Column(name = "priority_override", length = 20)
    private String priorityOverride;

    @Builder.Default
    @Column(name = "notif_type", nullable = false, length = 40)
    private String notifType = "GENERAL";

    @Column(name = "icon", length = 16)
    private String icon;

    @Column(name = "action_label", length = 60)
    private String actionLabel;

    @Builder.Default
    @Column(name = "is_enabled", nullable = false)
    private Boolean isEnabled = true;

    @Builder.Default
    @Column(name = "notify_full_chain", nullable = false)
    private Boolean notifyFullChain = true;

    @Builder.Default
    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 100;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        updatedAt = LocalDateTime.now(ZoneId.systemDefault());
        if (isEnabled == null) {
            isEnabled = true;
        }
        if (notifyFullChain == null) {
            notifyFullChain = true;
        }
        if (notifType == null || notifType.isBlank()) {
            notifType = "GENERAL";
        }
        if (sortOrder == null) {
            sortOrder = 100;
        }
    }
}
