package com.krs.backend.controllers;

import com.krs.backend.models.NotificationModuleRule;
import com.krs.backend.models.User;
import com.krs.backend.repositories.NotificationModuleRuleRepository;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.services.ActivityHierarchyNotificationService;
import com.krs.backend.services.NotificationService;
import com.krs.backend.services.NotificationService.NotificationDTO;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final NotificationModuleRuleRepository moduleRuleRepository;
    private final ActivityHierarchyNotificationService hierarchyNotificationService;

    public NotificationController(
            NotificationService notificationService,
            UserRepository userRepository,
            NotificationModuleRuleRepository moduleRuleRepository,
            ActivityHierarchyNotificationService hierarchyNotificationService
    ) {
        this.notificationService = notificationService;
        this.userRepository = userRepository;
        this.moduleRuleRepository = moduleRuleRepository;
        this.hierarchyNotificationService = hierarchyNotificationService;
    }

    private User resolveCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return null;
        }
        String username = auth.getName();
        if (username == null || username.isBlank() || "anonymousUser".equalsIgnoreCase(username)) {
            return null;
        }
        return userRepository.findUserByUsername(username);
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Long> getUnreadCount() {
        User user = resolveCurrentUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(notificationService.getUnreadCount(user.getId()));
    }

    @GetMapping
    public ResponseEntity<List<NotificationDTO>> getNotifications(
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset
    ) {
        User user = resolveCurrentUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(notificationService.getUserNotifications(user.getId(), limit, offset));
    }

    @PutMapping("/{id}/read")
    public ResponseEntity<Void> markAsRead(@PathVariable Long id) {
        User user = resolveCurrentUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        notificationService.markAsRead(user.getId(), user.getUsername(), id);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/{id}/unread")
    public ResponseEntity<Void> markAsUnread(@PathVariable Long id) {
        User user = resolveCurrentUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        notificationService.markAsUnread(user.getId(), user.getUsername(), id);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/read-all")
    public ResponseEntity<Void> markAllAsRead() {
        User user = resolveCurrentUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        notificationService.markAllAsRead(user.getId(), user.getUsername());
        return ResponseEntity.ok().build();
    }

    @PutMapping("/{id}/archive")
    public ResponseEntity<Void> archiveNotification(@PathVariable Long id) {
        User user = resolveCurrentUser();
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        notificationService.archiveForUser(user.getId(), user.getUsername(), id);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/module-rules/meta")
    public ResponseEntity<List<java.util.Map<String, Object>>> getModuleRulesMeta() {
        List<java.util.Map<String, Object>> meta = hierarchyNotificationService.getEnabledRules().stream()
                .map(r -> {
                    java.util.Map<String, Object> item = new java.util.LinkedHashMap<>();
                    item.put("apiPrefix", r.getApiPrefix());
                    item.put("pathContains", r.getPathContains());
                    item.put("label", r.getLabel());
                    item.put("targetRoute", r.getTargetRoute());
                    item.put("targetRouteTemplate", r.getTargetRouteTemplate());
                    item.put("deepLinkParam", r.getDeepLinkParam());
                    item.put("pageKey", r.getPageKey());
                    item.put("icon", r.getIcon());
                    item.put("actionLabel", r.getActionLabel());
                    item.put("notifType", r.getNotifType());
                    return item;
                })
                .toList();
        return ResponseEntity.ok(meta);
    }

    @GetMapping("/module-rules")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<List<NotificationModuleRule>> getModuleRules() {
        return ResponseEntity.ok(hierarchyNotificationService.getAllRules());
    }

    private boolean isSafeRelativeRoute(String route) {
        if (route == null || route.isBlank()) {
            return true;
        }
        String trimmed = route.trim();
        return trimmed.startsWith("/") && !trimmed.startsWith("//") && !trimmed.contains("://");
    }

    @PostMapping("/module-rules")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> createModuleRule(@RequestBody NotificationModuleRule rule) {
        if (rule.getApiPrefix() == null || rule.getApiPrefix().isBlank()
                || rule.getLabel() == null || rule.getLabel().isBlank()
                || rule.getTargetRoute() == null || rule.getTargetRoute().isBlank()) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "apiPrefix, label, and targetRoute are required."));
        }
        rule.setId(null);
        rule.setApiPrefix(rule.getApiPrefix().trim());
        rule.setLabel(rule.getLabel().trim());
        rule.setTargetRoute(rule.getTargetRoute().trim());
        String subPath = rule.getPathContains() != null ? rule.getPathContains().trim() : "";
        rule.setPathContains(subPath.isEmpty() ? null : subPath);
        if (!isSafeRelativeRoute(rule.getTargetRoute()) || !isSafeRelativeRoute(rule.getTargetRouteTemplate())) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "targetRoute and targetRouteTemplate must be safe relative paths starting with '/'."));
        }
        boolean duplicate = moduleRuleRepository.findByApiPrefix(rule.getApiPrefix()).stream()
                .anyMatch(r -> {
                    String existingSub = r.getPathContains() != null ? r.getPathContains().trim() : "";
                    return existingSub.equalsIgnoreCase(subPath);
                });
        if (duplicate) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "A rule for this API prefix and path match already exists."));
        }
        NotificationModuleRule saved = moduleRuleRepository.save(rule);
        hierarchyNotificationService.refreshRules();
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/module-rules/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> updateModuleRule(
            @PathVariable Long id,
            @RequestBody NotificationModuleRule payload
    ) {
        if ((payload.getTargetRoute() != null && !isSafeRelativeRoute(payload.getTargetRoute()))
                || (payload.getTargetRouteTemplate() != null && !isSafeRelativeRoute(payload.getTargetRouteTemplate()))) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", "targetRoute and targetRouteTemplate must be safe relative paths starting with '/'."));
        }
        return moduleRuleRepository.findById(id).map(existing -> {
            if (payload.getLabel() != null && !payload.getLabel().isBlank()) {
                existing.setLabel(payload.getLabel().trim());
            }
            if (payload.getTargetRoute() != null && !payload.getTargetRoute().isBlank()) {
                existing.setTargetRoute(payload.getTargetRoute().trim());
            }
            existing.setDeepLinkParam(payload.getDeepLinkParam());
            existing.setPathContains(payload.getPathContains());
            existing.setTargetRouteTemplate(payload.getTargetRouteTemplate());
            existing.setPageKey(payload.getPageKey());
            existing.setWsTopics(payload.getWsTopics());
            existing.setEntityName(payload.getEntityName());
            if (payload.getIsSingleton() != null) {
                existing.setIsSingleton(payload.getIsSingleton());
            }
            existing.setActionVerbOverride(payload.getActionVerbOverride());
            existing.setPriorityOverride(payload.getPriorityOverride());
            if (payload.getNotifType() != null && !payload.getNotifType().isBlank()) {
                existing.setNotifType(payload.getNotifType().trim());
            }
            existing.setIcon(payload.getIcon());
            existing.setActionLabel(payload.getActionLabel());
            if (payload.getIsEnabled() != null) {
                existing.setIsEnabled(payload.getIsEnabled());
            }
            if (payload.getNotifyFullChain() != null) {
                existing.setNotifyFullChain(payload.getNotifyFullChain());
            }
            if (payload.getSortOrder() != null) {
                existing.setSortOrder(payload.getSortOrder());
            }
            NotificationModuleRule saved = moduleRuleRepository.save(existing);
            hierarchyNotificationService.refreshRules();
            return ResponseEntity.<Object>ok(saved);
        }).orElse(ResponseEntity.notFound().build());
    }
}
