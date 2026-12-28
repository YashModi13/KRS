package com.krs.backend.services;

import com.krs.backend.models.Notification;
import com.krs.backend.models.User;
import com.krs.backend.repositories.UserRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class ActivityHierarchyNotificationService {

    private static final Logger logger = LoggerFactory.getLogger(ActivityHierarchyNotificationService.class);
    private static final Pattern NUMERIC_ID_PATTERN = Pattern.compile("/(\\d+)(?=/|$)");

    private record ModuleMeta(String prefix, String label, String route, String notifType) {}

    private static final List<ModuleMeta> MODULE_RULES = List.of(
            new ModuleMeta("/api/admin/db-backup/restore", "Database Restore", "/admin/db-backup", "DB_BACKUP"),
            new ModuleMeta("/api/admin/db-backup", "Database Backup", "/admin/db-backup", "DB_BACKUP"),
            new ModuleMeta("/api/admin/email", "Email & 2FA Settings", "/admin/email-settings", "GENERAL"),
            new ModuleMeta("/api/admin/error-logs", "System Error Logs", "/admin/error-logs", "GENERAL"),
            new ModuleMeta("/api/new-tenders", "New Tender", "/new-tenders", "APPROVAL"),
            new ModuleMeta("/api/projects", "Projects", "/projects", "GENERAL"),
            new ModuleMeta("/api/approvals", "Approvals", "/approvals", "APPROVAL"),
            new ModuleMeta("/api/ra-bills", "RA Bills", "/ra-bills", "APPROVAL"),
            new ModuleMeta("/api/deposits", "Deposits", "/deposits", "RM_SD"),
            new ModuleMeta("/api/tasks", "Daily Tasks", "/daily-tasks", "GENERAL"),
            new ModuleMeta("/api/todos", "Dashboard Tasks", "/dashboard", "GENERAL"),
            new ModuleMeta("/api/users", "User Management", "/admin/users", "GENERAL"),
            new ModuleMeta("/api/roles", "Role Management", "/admin/roles", "GENERAL"),
            new ModuleMeta("/api/permissions", "Permissions", "/admin/roles", "GENERAL"),
            new ModuleMeta("/api/department-masters", "Department Master", "/admin/master-data", "GENERAL"),
            new ModuleMeta("/api/ref-person-masters", "Ref Person Master", "/admin/master-data", "GENERAL"),
            new ModuleMeta("/api/related-to-masters", "Related To Master", "/admin/master-data", "GENERAL"),
            new ModuleMeta("/api/settings", "System Settings", "/settings", "GENERAL"),
            new ModuleMeta("/api/tenders", "Projects", "/projects", "GENERAL")
    );

    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @Value("${app.notifications.hierarchy-enabled:true}")
    private boolean hierarchyEnabled;

    @Value("${app.notifications.notify-full-chain:true}")
    private boolean notifyFullChain;

    public ActivityHierarchyNotificationService(
            UserRepository userRepository,
            NotificationService notificationService
    ) {
        this.userRepository = userRepository;
        this.notificationService = notificationService;
    }

    public void notifyManagersAsync(String actorUsername, String method, String path) {
        if (!hierarchyEnabled || actorUsername == null || actorUsername.isBlank() || "System".equalsIgnoreCase(actorUsername)) {
            return;
        }
        ModuleMeta module = resolveModule(path);
        if (module == null) {
            return;
        }
        virtualExecutor.execute(() -> dispatchToManagers(actorUsername, method, path, module));
    }

    private void dispatchToManagers(String actorUsername, String method, String path, ModuleMeta module) {
        try {
            User actor = userRepository.findUserByUsername(actorUsername);
            if (actor == null || actor.getReportedToUserId() == null) {
                return;
            }
            List<User> recipients = collectReportingManagers(actor);
            if (recipients.isEmpty()) {
                return;
            }

            String actionVerb = resolveActionVerb(method, path);
            String entityId = extractEntityId(path);
            String title = module.label() + " " + actionVerb + " by " + actor.getUsername();
            String message = buildMessage(actor.getUsername(), actionVerb, module.label(), path, entityId);
            String priority = resolvePriority(method, path);

            Notification notification = Notification.builder()
                    .title(title)
                    .message(message)
                    .type(module.notifType())
                    .priority(priority)
                    .targetRoute(module.route())
                    .entityType(module.label().toUpperCase(Locale.ENGLISH).replace(' ', '_'))
                    .entityId(entityId)
                    .createdBy(actor.getUsername())
                    .build();

            notificationService.notifyUsers(notification, recipients, actor.getUsername());
        } catch (RuntimeException ex) {
            logger.warn("Failed to send hierarchy notification for [actor={}, {} {}]: {}",
                    actorUsername, method, path, ex.getMessage());
        }
    }

    private List<User> collectReportingManagers(User actor) {
        Map<Long, User> userById = userRepository.findAll().stream()
                .filter(u -> u.getId() != null)
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        List<User> managers = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        visited.add(actor.getId());

        Long managerId = actor.getReportedToUserId();
        while (managerId != null && visited.add(managerId)) {
            User manager = userById.get(managerId);
            if (manager == null) {
                break;
            }
            if (!Boolean.FALSE.equals(manager.getIsActive())) {
                managers.add(manager);
            }
            if (!notifyFullChain) {
                break;
            }
            managerId = manager.getReportedToUserId();
        }
        return managers;
    }

    private ModuleMeta resolveModule(String path) {
        if (path == null) {
            return null;
        }
        for (ModuleMeta meta : MODULE_RULES) {
            if (path.startsWith(meta.prefix())) {
                return meta;
            }
        }
        return null;
    }

    private String resolveActionVerb(String method, String path) {
        String lowerPath = path.toLowerCase(Locale.ENGLISH);
        if (lowerPath.endsWith("/award")) return "Awarded";
        if (lowerPath.endsWith("/rollback")) return "Rolled Back";
        if (lowerPath.endsWith("/restore")) return "Restored";
        if (lowerPath.endsWith("/upload")) return "Uploaded";
        if (lowerPath.endsWith("/import/confirm")) return "Bulk Imported";
        if (lowerPath.endsWith("/completion")) return "Completion Updated";
        if (lowerPath.endsWith("/toggle-done")) return "Status Toggled";
        if (lowerPath.endsWith("/run-scheduled-now")) return "Run Triggered";

        return switch (method.toUpperCase(Locale.ENGLISH)) {
            case "POST" -> "Added";
            case "PUT", "PATCH" -> "Updated";
            case "DELETE" -> "Deleted";
            default -> "Changed";
        };
    }

    private String resolvePriority(String method, String path) {
        String lowerPath = path.toLowerCase(Locale.ENGLISH);
        if ("DELETE".equalsIgnoreCase(method) || lowerPath.endsWith("/restore") || lowerPath.endsWith("/rollback")) {
            return "HIGH";
        }
        return "NORMAL";
    }

    private String buildMessage(String actorName, String actionVerb, String moduleLabel, String path, String entityId) {
        String ref = entityId != null ? " (Ref #" + entityId + ")" : "";
        return actorName + " performed \"" + actionVerb + "\" in " + moduleLabel + ref + " [" + path + "].";
    }

    private String extractEntityId(String path) {
        if (path == null) {
            return null;
        }
        Matcher matcher = NUMERIC_ID_PATTERN.matcher(path);
        String last = null;
        while (matcher.find()) {
            last = matcher.group(1);
        }
        return last;
    }

    @PreDestroy
    public void shutdown() {
        virtualExecutor.shutdownNow();
    }
}
