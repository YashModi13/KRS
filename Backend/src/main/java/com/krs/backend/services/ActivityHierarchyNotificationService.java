package com.krs.backend.services;

import com.krs.backend.models.Notification;
import com.krs.backend.models.NotificationModuleRule;
import com.krs.backend.models.User;
import com.krs.backend.repositories.NotificationModuleRuleRepository;
import com.krs.backend.repositories.UserRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 100% database-driven notification & WebSocket rule engine backed by
 * krs_schema.notification_module_rules — adding a new module requires no static code changes.
 */
@Service
public class ActivityHierarchyNotificationService {

    private static final Logger logger = LoggerFactory.getLogger(ActivityHierarchyNotificationService.class);
    private static final Pattern NUMERIC_ID_PATTERN = Pattern.compile("/(\\d+)(?=/|$)");
    private static final long RULES_CACHE_TTL_MS = 60_000L;

    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final NotificationModuleRuleRepository moduleRuleRepository;
    private final TeamNotificationPreferenceService teamPrefService;
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();

    private volatile List<NotificationModuleRule> cachedRules = List.of();
    private volatile long rulesLoadedAtMs = 0L;

    @Value("${app.notifications.hierarchy-enabled:true}")
    private boolean hierarchyEnabled;

    @Value("${app.notifications.notify-full-chain:true}")
    private boolean notifyFullChain;

    public ActivityHierarchyNotificationService(
            UserRepository userRepository,
            NotificationService notificationService,
            NotificationModuleRuleRepository moduleRuleRepository,
            TeamNotificationPreferenceService teamPrefService
    ) {
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.moduleRuleRepository = moduleRuleRepository;
        this.teamPrefService = teamPrefService;
    }

    public void refreshRules() {
        rulesLoadedAtMs = 0L;
        loadEnabledRules();
    }

    public List<NotificationModuleRule> getAllRules() {
        return moduleRuleRepository.findAllByOrderBySortOrderAscIdAsc();
    }

    public List<NotificationModuleRule> getEnabledRules() {
        return loadEnabledRules();
    }

    public NotificationModuleRule resolveModuleRule(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String lowerPath = path.toLowerCase(Locale.ENGLISH);
        for (NotificationModuleRule rule : loadEnabledRules()) {
            if (rule.getApiPrefix() == null || !path.startsWith(rule.getApiPrefix())) {
                continue;
            }
            String contains = rule.getPathContains();
            if (contains == null || contains.isBlank() || lowerPath.contains(contains.toLowerCase(Locale.ENGLISH))) {
                return rule;
            }
        }
        return null;
    }

    public Set<String> resolveWsTopics(String path) {
        NotificationModuleRule rule = resolveModuleRule(path);
        if (rule == null || rule.getWsTopics() == null || rule.getWsTopics().isBlank()) {
            return Set.of();
        }
        Set<String> topics = new LinkedHashSet<>();
        for (String token : rule.getWsTopics().split(",")) {
            String trimmed = token.trim().toUpperCase(Locale.ENGLISH);
            if (!trimmed.isEmpty()) {
                topics.add(trimmed);
            }
        }
        return topics;
    }

    public String resolveModuleLabel(String path) {
        NotificationModuleRule rule = resolveModuleRule(path);
        if (rule != null) {
            return rule.getLabel();
        }
        return deriveFallbackLabel(path);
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
        NotificationModuleRule matched = resolveModuleRule(path);
        if (matched != null && Boolean.FALSE.equals(matched.getIsEnabled())) {
            return;
        }
        // Even for a brand-new module without a DB row yet, notify up the reporting chain dynamically.
        NotificationModuleRule effectiveRule = matched != null ? matched : buildDynamicFallbackRule(path);
        if (effectiveRule == null) {
            return;
        }
        virtualExecutor.execute(() -> dispatchToManagers(actorUsername, method, path, effectiveRule, auditPayload));
    }

    public List<User> collectReportingChain(User actor) {
        return collectReportingManagers(actor, notifyFullChain);
    }

    private void dispatchToManagers(
            String actorUsername,
            String method,
            String path,
            NotificationModuleRule rule,
            AuditSnapshotService.AuditChangePayload auditPayload
    ) {
        try {
            User actor = userRepository.findUserByUsername(actorUsername);
            if (actor == null || actor.getReportedToUserId() == null) {
                return;
            }
            boolean useFullChain = notifyFullChain && !Boolean.FALSE.equals(rule.getNotifyFullChain());
            List<User> rawRecipients = collectReportingManagers(actor, useFullChain);
            List<User> recipients = rawRecipients.stream()
                    .filter(mgr -> teamPrefService.shouldNotify(mgr.getId(), actor.getId(), method, rule.getPageKey()))
                    .toList();
            if (recipients.isEmpty()) {
                return;
            }

            String actionVerb = resolveActionVerb(method, path, rule);
            String primaryId = resolveEffectiveTargetId(path, rule, auditPayload);
            String targetRoute = buildDeepLinkRoute(method, path, rule, primaryId);
            String title = buildTitle(rule.getLabel(), actionVerb, actor.getUsername());
            String baseMessage = buildMessage(actor.getUsername(), actionVerb, rule.getLabel(), primaryId, auditPayload);
            String message = appendSummary(baseMessage, auditPayload);
            String priority = resolvePriority(method, rule);

            Notification notification = Notification.builder()
                    .title(title)
                    .message(message)
                    .type(rule.getNotifType() != null ? rule.getNotifType() : "GENERAL")
                    .priority(priority)
                    .targetRoute(targetRoute)
                    .entityType(rule.getLabel().toUpperCase(Locale.ENGLISH).replace(' ', '_'))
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

    private List<NotificationModuleRule> loadEnabledRules() {
        long now = System.currentTimeMillis();
        if (now - rulesLoadedAtMs < RULES_CACHE_TTL_MS && !cachedRules.isEmpty()) {
            return cachedRules;
        }
        try {
            List<NotificationModuleRule> loaded = new ArrayList<>(
                    moduleRuleRepository.findByIsEnabledTrueOrderBySortOrderAscIdAsc()
            );
            // Match rules with pathContains first, then longest apiPrefix, then lowest sortOrder.
            loaded.sort(Comparator
                    .comparing((NotificationModuleRule r) -> (r.getPathContains() != null && !r.getPathContains().isBlank()) ? 0 : 1)
                    .thenComparing(Comparator.comparingInt((NotificationModuleRule r) -> r.getApiPrefix() != null ? r.getApiPrefix().length() : 0).reversed())
                    .thenComparingInt(r -> r.getSortOrder() != null ? r.getSortOrder() : 100));
            cachedRules = List.copyOf(loaded);
            rulesLoadedAtMs = now;
        } catch (RuntimeException ex) {
            logger.warn("Unable to load notification_module_rules from database: {}", ex.getMessage());
        }
        return cachedRules;
    }

    private NotificationModuleRule buildDynamicFallbackRule(String path) {
        String label = deriveFallbackLabel(path);
        if (label == null) {
            return null;
        }
        String[] parts = path.split("/");
        String slug = parts.length >= 3 ? parts[2] : "";
        return NotificationModuleRule.builder()
                .apiPrefix("/api/" + slug)
                .label(label)
                .targetRoute("/" + slug)
                .targetRouteTemplate("/" + slug + "?openId={id}")
                .deepLinkParam("openId")
                .notifType("GENERAL")
                .isEnabled(true)
                .notifyFullChain(true)
                .build();
    }

    private String deriveFallbackLabel(String path) {
        if (path == null || !path.startsWith("/api/")) {
            return null;
        }
        String[] parts = path.split("/");
        if (parts.length < 3 || parts[2].isBlank()) {
            return null;
        }
        String cleaned = parts[2].replace('-', ' ').replace('_', ' ').trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String word : cleaned.split("\\s+")) {
            if (!word.isEmpty()) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return sb.toString();
    }

    private String appendSummary(String baseMessage, AuditSnapshotService.AuditChangePayload auditPayload) {
        if (auditPayload == null || auditPayload.summaryText() == null || auditPayload.summaryText().isBlank()) {
            return baseMessage;
        }
        return baseMessage + " " + auditPayload.summaryText();
    }

    private List<User> collectReportingManagers(User actor, boolean traverseFullChain) {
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
            if (!traverseFullChain) {
                break;
            }
            managerId = manager.getReportedToUserId();
        }
        return managers;
    }

    private String buildDeepLinkRoute(String method, String path, NotificationModuleRule rule, String primaryId) {
        String baseRoute = rule.getTargetRoute();
        boolean isRootDelete = "DELETE".equalsIgnoreCase(method) && isDirectItemPath(path, rule.getApiPrefix());
        if (primaryId == null || isRootDelete) {
            return baseRoute;
        }
        String template = rule.getTargetRouteTemplate();
        if (template != null && !template.isBlank()) {
            return template.replace("{id}", primaryId);
        }
        String param = rule.getDeepLinkParam();
        if (param != null && !param.isBlank()) {
            String sep = baseRoute.contains("?") ? "&" : "?";
            return baseRoute + sep + param.trim() + "=" + primaryId;
        }
        return baseRoute;
    }

    private boolean isDirectItemPath(String path, String prefix) {
        if (path == null || prefix == null || !path.startsWith(prefix)) {
            return false;
        }
        String remainder = path.substring(prefix.length());
        return remainder.matches("^/\\d+/?$");
    }

    private String resolveActionVerb(String method, String path, NotificationModuleRule rule) {
        if (rule.getActionVerbOverride() != null && !rule.getActionVerbOverride().isBlank()) {
            return rule.getActionVerbOverride().trim();
        }
        String lowerPath = path != null ? path.toLowerCase(Locale.ENGLISH) : "";
        if (lowerPath.endsWith("/toggle-done")) {
            return "Status Toggled";
        }
        if (lowerPath.endsWith("/completion")) {
            return "Completion Updated";
        }
        if (lowerPath.endsWith("/upload")) {
            return "Uploaded";
        }
        return switch (method.toUpperCase(Locale.ENGLISH)) {
            case "POST" -> "Added";
            case "PUT", "PATCH" -> "Updated";
            case "DELETE" -> "Deleted";
            default -> "Changed";
        };
    }

    private String resolvePriority(String method, NotificationModuleRule rule) {
        if (rule.getPriorityOverride() != null && !rule.getPriorityOverride().isBlank()) {
            return rule.getPriorityOverride().trim().toUpperCase(Locale.ENGLISH);
        }
        return "DELETE".equalsIgnoreCase(method) ? "HIGH" : "NORMAL";
    }

    private String buildTitle(String moduleLabel, String actionVerb, String actorName) {
        if ("Added".equals(actionVerb)) {
            return "New " + moduleLabel + " Added by " + actorName;
        }
        if ("Status Toggled".equals(actionVerb)) {
            return moduleLabel + " Status Changed by " + actorName;
        }
        return moduleLabel + " " + actionVerb + " by " + actorName;
    }

    private String resolveEffectiveTargetId(String path, NotificationModuleRule rule, AuditSnapshotService.AuditChangePayload auditPayload) {
        if (rule.getActionVerbOverride() != null && !rule.getActionVerbOverride().isBlank()) {
            return (auditPayload != null && auditPayload.createdId() != null) ? auditPayload.createdId() : null;
        }
        String primaryId = extractPrimaryEntityId(path, rule.getApiPrefix());
        if (primaryId == null && auditPayload != null && auditPayload.createdId() != null) {
            return auditPayload.createdId();
        }
        return primaryId;
    }

    private String buildMessage(
            String actorName,
            String actionVerb,
            String moduleLabel,
            String entityId,
            AuditSnapshotService.AuditChangePayload auditPayload
    ) {
        String friendlyName = (auditPayload != null && auditPayload.recordLabel() != null && !auditPayload.recordLabel().isBlank())
                ? ("\"" + auditPayload.recordLabel() + "\"")
                : (entityId != null ? ("#" + entityId) : "");

        String article = "Added".equals(actionVerb) ? "a new " : "the ";
        return actorName + " " + actionVerb.toLowerCase(Locale.ENGLISH) + " " + article
                + moduleLabel.toLowerCase(Locale.ENGLISH) + (friendlyName.isEmpty() ? "." : (" " + friendlyName + "."));
    }

    private String extractPrimaryEntityId(String path, String prefix) {
        if (path == null) {
            return null;
        }
        String scope = (prefix != null && path.startsWith(prefix)) ? path.substring(prefix.length()) : path;
        Matcher matcher = NUMERIC_ID_PATTERN.matcher(scope);
        return matcher.find() ? matcher.group(1) : null;
    }

    @PreDestroy
    public void shutdown() {
        virtualExecutor.shutdownNow();
    }
}
