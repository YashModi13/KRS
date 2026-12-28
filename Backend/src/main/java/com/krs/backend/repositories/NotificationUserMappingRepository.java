package com.krs.backend.repositories;

import com.krs.backend.models.NotificationUserMapping;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationUserMappingRepository extends JpaRepository<NotificationUserMapping, Long> {

    @Query("""
            SELECT COUNT(m) FROM NotificationUserMapping m
            JOIN m.notification n
            WHERE m.user.id = :userId
              AND m.isRead = false
              AND m.isArchived = false
              AND (n.expiresAt IS NULL OR n.expiresAt > :now)
            """)
    long countUnreadForUser(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    @Query("""
            SELECT m FROM NotificationUserMapping m
            JOIN FETCH m.notification n
            WHERE m.user.id = :userId
              AND m.isArchived = false
              AND (n.expiresAt IS NULL OR n.expiresAt > :now)
            ORDER BY m.createdDate DESC, m.id DESC
            """)
    List<NotificationUserMapping> findFeedForUser(
            @Param("userId") Long userId,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );

    Optional<NotificationUserMapping> findByUserIdAndNotificationId(Long userId, Long notificationId);

    @Modifying
    @Query("""
            UPDATE NotificationUserMapping m
            SET m.isRead = true, m.readDate = :readDate
            WHERE m.user.id = :userId
              AND m.isRead = false
              AND m.isArchived = false
            """)
    int markAllAsReadForUser(@Param("userId") Long userId, @Param("readDate") LocalDateTime readDate);
}
