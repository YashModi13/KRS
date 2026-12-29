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
            new ModuleMeta("/api/new-tenders", "Tender", "/new-tenders", "APPROVAL"),
            new ModuleMeta("/api/projects", "Project", "/projects", "GENERAL"),
            new ModuleMeta("/api/approvals", "Approval", "/approvals", "APPROVAL"),
            new ModuleMeta("/api/ra-bills", "RA Bill", "/ra-bills", "APPROVAL"),
            new ModuleMeta("/api/deposits", "Deposit", "/deposits", "RM_SD"),
            new ModuleMeta("/api/tasks", "Task", "/daily-tasks", "GENERAL"),
            new ModuleMeta("/api/todos", "Task", "/daily-tasks", "GENERAL"),
            new ModuleMeta("/api/users", "User", "/admin/users", "GENERAL"),
            new ModuleMeta("/api/roles", "Role", "/admin/roles", "GENERAL"),
            new ModuleMeta("/api/permissions", "Permissions", "/admin/roles", "GENERAL"),
            new ModuleMeta("/api/department-masters", "Department", "/admin/master-data?tab=department", "GENERAL"),
            new ModuleMeta("/api/ref-person-masters", "Reference Person", "/admin/master-data?tab=ref_person", "GENERAL"),
            new ModuleMeta("/api/related-to-masters", "Related To", "/admin/master-data?tab=related_to", "GENERAL"),
            new ModuleMeta("/api/settings", "Settings", "/settings", "GENERAL"),
            new ModuleMeta("/api/tenders", "Project", "/projects", "GENERAL")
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

    public void notifyManagersAsync(
            String actorUsername,
            String method,
            String path,
            AuditSnapshotService.AuditChangePayload auditPayload
    ) {
        if (!hierarchyEnabled || actorUsername == null || actorUsername.isBlank() || "System".equalsIgnoreCase(actorUsername)) {
            return;
        }
        ModuleMeta module = resolveModule(path);
        if (module == null) {
            return;
        }
        virtualExecutor.execute(() -> dispatchToManagers(actorUsername, method, path, module, auditPayload));
    }

    public String resolveModuleLabel(String path) {
        ModuleMeta module = resolveModule(path);
        if (module == null) {
            return null;
        }
        String sub = resolveSubSectionLabel(path, module.prefix());
        return sub != null ? sub : module.label();
    }

    private void dispatchToManagers(
            String actorUsername,
            String method,
            String path,
            ModuleMeta module,
            AuditSnapshotService.AuditChangePayload auditPayload
    ) {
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
            String primaryId = resolveEffectiveTargetId(path, module, auditPayload);
            String subSection = resolveSubSectionLabel(path, module.prefix());
            String targetRoute = buildDeepLinkRoute(method, path, module, primaryId);
            String title = buildTitle(module.label(), subSection, actionVerb, actor.getUsername());
            String baseMessage = buildMessage(actor.getUsername(), actionVerb, module.label(), subSection, primaryId, auditPayload);
            String message = appendSummary(baseMessage, auditPayload);
            String priority = resolvePriority(method, path);

            Notification notification = Notification.builder()
                    .title(title)
                    .message(message)
                    .type(module.notifType())
                    .priority(priority)
                    .targetRoute(targetRoute)
                    .entityType(module.label().toUpperCase(Locale.ENGLISH).replace(' ', '_'))
                    .entityId(primaryId)
                    .metadataJson(auditPayload != null ? auditPayload.metadataJson() : null)
                    .createdBy(actor.getUsername())
                    .build();

            notificationService.notifyUsers(notification, recipients, actor.getUsername());
        } catch (RuntimeException ex) {
            logger.warn("Failed to send hierarchy notification for [actor={}, {} {}]: {}",
                    actorUsername, method, path, ex.getMessage());
        }
    }

    private String appendSummary(String baseMessage, AuditSnapshotService.AuditChangePayload auditPayload) {
        if (auditPayload == null || auditPayload.summaryText() == null || auditPayload.summaryText().isBlank()) {
            return baseMessage;
        }
        return baseMessage + " " + auditPayload.summaryText();
    }

    public List<User> collectReportingChain(User actor) {
        return collectReportingManagers(actor);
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

    private String resolveSubSectionLabel(String path, String prefix) {
        if (path == null || !"/api/projects".equals(prefix)) {
            return null;
        }
        String lower = path.toLowerCase(Locale.ENGLISH);
        if (lower.contains("/locations")) return "Location Sub-Site";
        if (lower.contains("/documents")) return "Document";
        if (lower.contains("/approvals")) return "Approval";
        if (lower.contains("/ra-bills")) return "RA Bill";
        if (lower.contains("/completion")) return "Completion";
        if (lower.contains("/rollback")) return "Rollback";
        return null;
    }

    private String buildDeepLinkRoute(String method, String path, ModuleMeta module, String primaryId) {
        String lowerPath = path != null ? path.toLowerCase(Locale.ENGLISH) : "";
        if (lowerPath.endsWith("/award")) {
            return primaryId != null ? "/projects?openId=" + primaryId : "/projects";
        }
        if (lowerPath.endsWith("/rollback")) {
            return primaryId != null ? "/new-tenders?editId=" + primaryId : "/new-tenders";
        }
        boolean isRootDelete = "DELETE".equalsIgnoreCase(method) && isDirectItemPath(path, module.prefix());
        if (primaryId == null || isRootDelete) {
            return module.route();
        }
        return switch (module.prefix()) {
            case "/api/projects", "/api/tenders" -> buildProjectDeepLink(path, primaryId);
            case "/api/new-tenders" -> "/new-tenders?editId=" + primaryId;
            case "/api/ra-bills" -> "/ra-bills?billId=" + primaryId;
            case "/api/users" -> "/admin/users?editId=" + primaryId;
            case "/api/roles" -> "/admin/roles?editId=" + primaryId;
            default -> module.route();
        };
    }

    private String buildProjectDeepLink(String path, String projectId) {
        String lower = path.toLowerCase(Locale.ENGLISH);
        String base = "/projects?openId=" + projectId;
        if (lower.contains("/locations")) return base + "&tab=locations";
        if (lower.contains("/documents")) return base + "&tab=documents";
        if (lower.contains("/approvals")) return base + "&tab=approvals";
        if (lower.contains("/ra-bills")) return base + "&tab=rabills";
        return base;
    }

    private boolean isDirectItemPath(String path, String prefix) {
        if (path == null || !path.startsWith(prefix)) {
            return false;
        }
        String remainder = path.substring(prefix.length());
        return remainder.matches("^/\\d+/?$");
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

    private String buildTitle(String moduleLabel, String subSection, String actionVerb, String actorName) {
        String subject = subSection != null ? subSection : moduleLabel;
        if ("Added".equals(actionVerb)) {
            return "New " + subject + " Added by " + actorName;
        }
        if ("Status Toggled".equals(actionVerb)) {
            return subject + " Status Changed by " + actorName;
        }
        return subject + " " + actionVerb + " by " + actorName;
    }

    private String resolveEffectiveTargetId(String path, ModuleMeta module, AuditSnapshotService.AuditChangePayload auditPayload) {
        String lower = path != null ? path.toLowerCase(Locale.ENGLISH) : "";
        if (lower.endsWith("/award") || lower.endsWith("/rollback")) {
            return (auditPayload != null && auditPayload.createdId() != null) ? auditPayload.createdId() : null;
        }
        String primaryId = extractPrimaryEntityId(path, module.prefix());
        if (primaryId == null && auditPayload != null && auditPayload.createdId() != null) {
            return auditPayload.createdId();
        }
        return primaryId;
    }

    private String buildMessage(
            String actorName,
            String actionVerb,
            String moduleLabel,
            String subSection,
            String entityId,
            AuditSnapshotService.AuditChangePayload auditPayload
    ) {
        String friendlyName = (auditPayload != null && auditPayload.recordLabel() != null && !auditPayload.recordLabel().isBlank())
                ? ("\"" + auditPayload.recordLabel() + "\"")
                : (entityId != null ? ("#" + entityId) : "");

        if ("Completion Updated".equals(actionVerb)) {
            String target = subSection != null ? (subSection.toLowerCase(Locale.ENGLISH) + " " + friendlyName) : (moduleLabel.toLowerCase(Locale.ENGLISH) + " " + friendlyName);
            return actorName + " updated completion status of " + target.trim() + ".";
        }
        if ("Status Toggled".equals(actionVerb)) {
            return actorName + " changed completion status of " + moduleLabel.toLowerCase(Locale.ENGLISH) + (friendlyName.isEmpty() ? "." : (" " + friendlyName + "."));
        }
        if (subSection != null) {
            return actorName + " " + actionVerb.toLowerCase(Locale.ENGLISH) + " " + subSection.toLowerCase(Locale.ENGLISH) + (friendlyName.isEmpty() ? "." : (" " + friendlyName + "."));
        }
        String article = "Added".equals(actionVerb) ? "a new " : "the ";
        return actorName + " " + actionVerb.toLowerCase(Locale.ENGLISH) + " " + article + moduleLabel.toLowerCase(Locale.ENGLISH) + (friendlyName.isEmpty() ? "." : (" " + friendlyName + "."));
    }

    private String extractPrimaryEntityId(String path, String prefix) {
        if (path == null) {
            return null;
        }
        String scope = path.startsWith(prefix) ? path.substring(prefix.length()) : path;
        Matcher matcher = NUMERIC_ID_PATTERN.matcher(scope);
        return matcher.find() ? matcher.group(1) : null;
    }

    @PreDestroy
    public void shutdown() {
        virtualExecutor.shutdownNow();
    }
}
