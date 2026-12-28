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
        name = "notification_user_mapping",
        schema = "krs_schema",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_notif_user_mapping", columnNames = {"user_id", "notification_id"})
        },
        indexes = {
                @Index(name = "idx_num_user_unread", columnList = "user_id, is_read, is_archived, created_date"),
                @Index(name = "idx_num_user_feed", columnList = "user_id, is_archived, created_date, id"),
                @Index(name = "idx_num_notification_id", columnList = "notification_id")
        }
)
public class NotificationUserMapping {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "notification_id", nullable = false)
    private Notification notification;

    @Builder.Default
    @Column(name = "is_read", nullable = false)
    private Boolean isRead = false;

    @Builder.Default
    @Column(name = "is_archived", nullable = false)
    private Boolean isArchived = false;

    @Column(name = "created_date", nullable = false)
    private LocalDateTime createdDate;

    @Column(name = "read_date")
    private LocalDateTime readDate;

    @PrePersist
    protected void onCreate() {
        if (isRead == null) {
            isRead = false;
        }
        if (isArchived == null) {
            isArchived = false;
        }
        if (createdDate == null) {
            createdDate = LocalDateTime.now(ZoneId.systemDefault());
        }
    }
}
