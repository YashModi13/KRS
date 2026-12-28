package com.krs.backend.services;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.krs.backend.models.Notification;
import com.krs.backend.models.NotificationUserMapping;
import com.krs.backend.models.User;
import com.krs.backend.repositories.NotificationRepository;
import com.krs.backend.repositories.NotificationUserMappingRepository;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.websocket.RealtimeEventService;
import com.krs.backend.websocket.RealtimeTopic;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final NotificationUserMappingRepository mappingRepository;
    private final UserRepository userRepository;
    private final PermissionService permissionService;
    private final RealtimeEventService realtimeEventService;

    @Getter
    @Setter
    public static class NotificationDTO {
        private Long id;
        private Long mappingId;
        private String title;
        private String message;
        private String type;
        private String priority;
        private String targetRoute;
        private String entityType;
        private String entityId;
        private String metadataJson;
        private String createdBy;

        @JsonProperty("isRead")
        private boolean isRead;

        private LocalDateTime createdAt;
        private LocalDateTime readDate;
    }

    public NotificationService(
            NotificationRepository notificationRepository,
            NotificationUserMappingRepository mappingRepository,
            UserRepository userRepository,
            PermissionService permissionService,
            RealtimeEventService realtimeEventService
    ) {
        this.notificationRepository = notificationRepository;
        this.mappingRepository = mappingRepository;
        this.userRepository = userRepository;
        this.permissionService = permissionService;
        this.realtimeEventService = realtimeEventService;
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(Long userId) {
        if (userId == null) {
            return 0L;
        }
        return mappingRepository.countUnreadForUser(userId, LocalDateTime.now(ZoneId.systemDefault()));
    }

    @Transactional(readOnly = true)
    public List<NotificationDTO> getUserNotifications(Long userId, int limit, int offset) {
        if (userId == null) {
            return List.of();
        }
        int safeLimit = Math.max(1, Math.min(limit, 200));
        int safeOffset = Math.max(0, offset);
        int pageIndex = safeOffset / safeLimit;

        List<NotificationUserMapping> mappings = mappingRepository.findFeedForUser(
                userId,
                LocalDateTime.now(ZoneId.systemDefault()),
                PageRequest.of(pageIndex, safeLimit)
        );
        return mappings.stream().map(this::toDto).toList();
    }

    @Transactional
    public void markAsRead(Long userId, String username, Long notificationId) {
        mappingRepository.findByUserIdAndNotificationId(userId, notificationId).ifPresent(mapping -> {
            if (!Boolean.TRUE.equals(mapping.getIsRead())) {
                mapping.setIsRead(true);
                mapping.setReadDate(LocalDateTime.now(ZoneId.systemDefault()));
                mappingRepository.save(mapping);
            }
            pushNotificationSignalToUsers(Set.of(username), "PUT", "/api/notifications/" + notificationId + "/read", username);
        });
    }

    @Transactional
    public void markAsUnread(Long userId, String username, Long notificationId) {
        mappingRepository.findByUserIdAndNotificationId(userId, notificationId).ifPresent(mapping -> {
            if (Boolean.TRUE.equals(mapping.getIsRead())) {
                mapping.setIsRead(false);
                mapping.setReadDate(null);
                mappingRepository.save(mapping);
            }
            pushNotificationSignalToUsers(Set.of(username), "PUT", "/api/notifications/" + notificationId + "/unread", username);
        });
    }

    @Transactional
    public void markAllAsRead(Long userId, String username) {
        mappingRepository.markAllAsReadForUser(userId, LocalDateTime.now(ZoneId.systemDefault()));
        pushNotificationSignalToUsers(Set.of(username), "PUT", "/api/notifications/read-all", username);
    }

    @Transactional
    public void archiveForUser(Long userId, String username, Long notificationId) {
        mappingRepository.findByUserIdAndNotificationId(userId, notificationId).ifPresent(mapping -> {
            mapping.setIsArchived(true);
            mappingRepository.save(mapping);
            pushNotificationSignalToUsers(Set.of(username), "PUT", "/api/notifications/" + notificationId + "/archive", username);
        });
    }

    @Transactional
    public Notification notifyUsers(Notification notification, Collection<User> recipients, String actor) {
        if (notification == null || recipients == null || recipients.isEmpty()) {
            return notification;
        }
        LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        if (notification.getCreatedAt() == null) {
            notification.setCreatedAt(now);
        }
        if (notification.getCreatedBy() == null || notification.getCreatedBy().isBlank()) {
            notification.setCreatedBy(actor != null && !actor.isBlank() ? actor : "System");
        }
        Notification saved = notificationRepository.save(notification);

        List<NotificationUserMapping> mappings = new ArrayList<>();
        Set<String> targetUsernames = new LinkedHashSet<>();
        for (User recipient : recipients) {
            if (recipient == null || recipient.getId() == null || Boolean.FALSE.equals(recipient.getIsActive())) {
                continue;
            }
            if (recipient.getUsername() != null && targetUsernames.add(recipient.getUsername())) {
                mappings.add(NotificationUserMapping.builder()
                        .user(recipient)
                        .notification(saved)
                        .isRead(false)
                        .isArchived(false)
                        .createdDate(now)
                        .build());
            }
        }
        if (!mappings.isEmpty()) {
            mappingRepository.saveAll(mappings);
            Map<String, Object> preview = new LinkedHashMap<>();
            preview.put("id", saved.getId());
            preview.put("title", saved.getTitle());
            preview.put("message", saved.getMessage());
            preview.put("type", saved.getType());
            preview.put("priority", saved.getPriority() != null ? saved.getPriority() : "NORMAL");
            preview.put("targetRoute", saved.getTargetRoute());
            preview.put("entityType", saved.getEntityType());
            preview.put("entityId", saved.getEntityId());
            preview.put("metadataJson", saved.getMetadataJson());
            preview.put("createdBy", saved.getCreatedBy());
            preview.put("createdAt", saved.getCreatedAt() != null ? saved.getCreatedAt().toString() : null);
            realtimeEventService.sendTopicsToUsers(
                    targetUsernames,
                    Set.of(RealtimeTopic.NOTIFICATIONS),
                    "POST",
                    "/api/notifications",
                    saved.getCreatedBy(),
                    preview
            );
        }
        return saved;
    }

    @Transactional
    public Notification notifyAllActiveUsers(Notification notification, String actor) {
        List<User> activeUsers = userRepository.findAll().stream()
                .filter(u -> !Boolean.FALSE.equals(u.getIsActive()))
                .toList();
        return notifyUsers(notification, activeUsers, actor);
    }

    @Transactional
    public Notification notifyUsersWithPagePermission(Notification notification, String pageName, String actionName, String actor) {
        List<User> permitted = userRepository.findAll().stream()
                .filter(u -> !Boolean.FALSE.equals(u.getIsActive()))
                .filter(u -> permissionService.hasPermission(u.getUsername(), pageName, actionName))
                .toList();
        return notifyUsers(notification, permitted, actor);
    }

    private void pushNotificationSignalToUsers(Set<String> usernames, String method, String path, String actor) {
        if (usernames == null || usernames.isEmpty()) {
            return;
        }
        realtimeEventService.sendTopicsToUsers(usernames, Set.of(RealtimeTopic.NOTIFICATIONS), method, path, actor);
    }

    private NotificationDTO toDto(NotificationUserMapping mapping) {
        Notification n = mapping.getNotification();
        NotificationDTO dto = new NotificationDTO();
        dto.setId(n.getId());
        dto.setMappingId(mapping.getId());
        dto.setTitle(n.getTitle());
        dto.setMessage(n.getMessage());
        dto.setType(n.getType());
        dto.setPriority(n.getPriority() != null ? n.getPriority() : "NORMAL");
        dto.setTargetRoute(n.getTargetRoute());
        dto.setEntityType(n.getEntityType());
        dto.setEntityId(n.getEntityId());
        dto.setMetadataJson(n.getMetadataJson());
        dto.setCreatedBy(n.getCreatedBy());
        dto.setRead(Boolean.TRUE.equals(mapping.getIsRead()));
        dto.setCreatedAt(mapping.getCreatedDate() != null ? mapping.getCreatedDate() : n.getCreatedAt());
        dto.setReadDate(mapping.getReadDate());
        return dto;
    }
}
