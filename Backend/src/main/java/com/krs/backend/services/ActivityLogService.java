package com.krs.backend.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krs.backend.models.ActivityLog;
import com.krs.backend.models.NotificationModuleRule;
import com.krs.backend.models.Project;
import com.krs.backend.models.User;
import com.krs.backend.repositories.ActivityLogRepository;
import com.krs.backend.repositories.ProjectRepository;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.utils.AppTime;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class ActivityLogService {

    private static final Logger logger = LoggerFactory.getLogger(ActivityLogService.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final ActivityLogRepository activityLogRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final ActivityHierarchyNotificationService moduleRuleService;
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public ActivityLogService(
            ActivityLogRepository activityLogRepository,
            UserRepository userRepository,
            ProjectRepository projectRepository,
            ActivityHierarchyNotificationService moduleRuleService
    ) {
        this.activityLogRepository = activityLogRepository;
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.moduleRuleService = moduleRuleService;
    }

    public void recordAsync(
            String actorUsername,
            String method,
            String path,
            AuditSnapshotService.AuditChangePayload auditPayload,
            String userAgent,
            String ipAddress
    ) {
        if (actorUsername == null || actorUsername.isBlank() || "System".equalsIgnoreCase(actorUsername)) {
            return;
        }
        NotificationModuleRule rule = moduleRuleService.resolveModuleRule(path);
        String moduleLabel = auditPayload != null && auditPayload.module() != null
                ? auditPayload.module()
                : moduleRuleService.resolveModuleLabel(path);
        if (moduleLabel == null || moduleLabel.isBlank()) {
            return;
        }
        String moduleKey = rule != null && rule.getPageKey() != null
                ? rule.getPageKey()
                : moduleLabel.toUpperCase(Locale.ENGLISH).replace(' ', '_');
        String action = resolveActionLabel(method, path, auditPayload);
        String recordId = auditPayload != null ? auditPayload.createdId() : null;
        String recordLabel = auditPayload != null ? auditPayload.recordLabel() : null;
        String summary = auditPayload != null ? auditPayload.summaryText() : null;
        String changesJson = auditPayload != null ? auditPayload.metadataJson() : null;
        String targetRoute = resolveTargetRoute(rule, path, recordId);
        String browserDevice = summarizeUserAgent(userAgent);
        String cleanIp = cleanIpAddress(ipAddress);
        LocalDateTime eventTime = AppTime.nowDateTime();

        virtualExecutor.execute(() -> persistEntry(
                actorUsername, action, moduleKey, moduleLabel, path,
                recordId, recordLabel, summary, changesJson, targetRoute,
                browserDevice, cleanIp, eventTime
        ));
    }

    public void recordManual(
            String actorUsername,
            String action,
            String moduleKey,
            String moduleLabel,
            Long projectId,
            String tenderId,
            String recordId,
            String recordLabel,
            String description,
            String changesJson,
            String targetRoute
    ) {
        recordManualWithMeta(actorUsername, action, moduleKey, moduleLabel, projectId, tenderId,
                recordId, recordLabel, description, changesJson, targetRoute, null, null);
    }

    public void recordManualWithMeta(
            String actorUsername,
            String action,
            String moduleKey,
            String moduleLabel,
            Long projectId,
            String tenderId,
            String recordId,
            String recordLabel,
            String description,
            String changesJson,
            String targetRoute,
            String userAgent,
            String ipAddress
    ) {
        String browserDevice = summarizeUserAgent(userAgent);
        String cleanIp = cleanIpAddress(ipAddress);
        LocalDateTime eventTime = AppTime.nowDateTime();
        virtualExecutor.execute(() -> {
            try {
                User actor = userRepository.findUserByUsername(actorUsername);
                String projectRef = resolveProjectRef(projectId, tenderId);
                ActivityLog entry = ActivityLog.builder()
                        .userId(actor != null ? actor.getId() : null)
                        .username(actorUsername != null ? actorUsername : "System")
                        .action(action != null ? action.toUpperCase(Locale.ENGLISH) : "UPDATE")
                        .moduleKey(moduleKey != null ? moduleKey : "GENERAL")
                        .moduleLabel(moduleLabel != null ? moduleLabel : "General")
                        .projectId(projectId)
                        .projectRef(projectRef)
                        .tenderId(tenderId)
                        .recordId(recordId)
                        .recordLabel(recordLabel)
                        .description(clamp(description, 1500))
                        .changesJson(changesJson)
                        .targetRoute(targetRoute)
                        .browserDevice(browserDevice)
                        .ipAddress(cleanIp)
                        .createdAt(eventTime)
                        .build();
                activityLogRepository.save(entry);
            } catch (RuntimeException ex) {
                logger.warn("Failed to persist manual activity log: {}", ex.getMessage());
            }
        });
    }

    @Transactional(readOnly = true)
    public Map<String, Object> searchLogs(
            LocalDate fromDate,
            LocalDate toDate,
            String username,
            String module,
            String action,
            Long projectId,
            String search,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 200));

        Specification<ActivityLog> spec = buildSearchSpec(
                fromDate, toDate, username, module, action, projectId, search
        );
        Page<ActivityLog> result = activityLogRepository.findAll(
                spec,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt", "id"))
        );

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("data", result.getContent());
        response.put("total", result.getTotalElements());
        response.put("page", result.getNumber());
        response.put("size", result.getSize());
        response.put("totalPages", result.getTotalPages());
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getFilterOptions() {
        Object[] raw = activityLogRepository.summarizeCounts();
        Object[] row = (raw != null && raw.length == 1 && raw[0] instanceof Object[] nested) ? nested : raw;
        Map<String, Long> summary = new LinkedHashMap<>();
        summary.put("total", toLongValue(row, 0));
        summary.put("created", toLongValue(row, 1));
        summary.put("updated", toLongValue(row, 2));
        summary.put("deleted", toLongValue(row, 3));

        List<Map<String, Object>> projects = new ArrayList<>();
        for (Object[] projRow : activityLogRepository.findDistinctProjects()) {
            if (projRow == null || projRow.length == 0 || projRow[0] == null) {
                continue;
            }
            Long projId = projRow[0] instanceof Number n ? n.longValue() : null;
            if (projId == null) {
                continue;
            }
            String ref = projRow.length > 1 && projRow[1] != null ? projRow[1].toString().trim() : "";
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", projId);
            item.put("label", !ref.isEmpty() ? ref : ("Project #" + projId));
            projects.add(item);
        }

        Map<String, Object> options = new LinkedHashMap<>();
        options.put("users", activityLogRepository.findDistinctUsers());
        options.put("modules", activityLogRepository.findDistinctModules());
        options.put("actions", activityLogRepository.findDistinctActions());
        options.put("projects", projects);
        options.put("summary", summary);
        return options;
    }

    private long toLongValue(Object[] row, int idx) {
        if (row == null || idx >= row.length || row[idx] == null) {
            return 0L;
        }
        return row[idx] instanceof Number n ? n.longValue() : 0L;
    }

    private void persistEntry(
            String actorUsername,
            String action,
            String moduleKey,
            String moduleLabel,
            String path,
            String recordId,
            String recordLabel,
            String summary,
            String changesJson,
            String targetRoute,
            String browserDevice,
            String ipAddress,
            LocalDateTime eventTime
    ) {
        try {
            User actor = userRepository.findUserByUsername(actorUsername);
            Long projectId = extractProjectId(moduleKey, path, recordId, changesJson);
            String tenderId = extractTenderId(changesJson);
            String projectRef = resolveProjectRef(projectId, tenderId);
            String description = buildDescription(actorUsername, action, moduleLabel, recordLabel, summary);

            ActivityLog log = ActivityLog.builder()
                    .userId(actor != null ? actor.getId() : null)
                    .username(actorUsername)
                    .action(action)
                    .moduleKey(moduleKey)
                    .moduleLabel(moduleLabel)
                    .projectId(projectId)
                    .projectRef(projectRef)
                    .tenderId(tenderId)
                    .recordId(recordId)
                    .recordLabel(recordLabel)
                    .description(clamp(description, 1500))
                    .changesJson(changesJson)
                    .targetRoute(targetRoute)
                    .browserDevice(browserDevice)
                    .ipAddress(ipAddress)
                    .createdAt(eventTime)
                    .build();
            activityLogRepository.save(log);
        } catch (RuntimeException ex) {
            logger.warn("Failed to persist activity log for [{} {}]: {}", action, path, ex.getMessage());
        }
    }

    private Specification<ActivityLog> buildSearchSpec(
            LocalDate fromDate,
            LocalDate toDate,
            String username,
            String module,
            String action,
            Long projectId,
            String search
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (fromDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromDate.atStartOfDay()));
            }
            if (toDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), toDate.atTime(LocalTime.MAX)));
            }
            if (hasText(username)) {
                predicates.add(cb.equal(cb.lower(root.get("username")), username.trim().toLowerCase(Locale.ENGLISH)));
            }
            if (hasText(module)) {
                String mod = module.trim().toLowerCase(Locale.ENGLISH);
                predicates.add(cb.or(
                        cb.equal(cb.lower(root.get("moduleLabel")), mod),
                        cb.equal(cb.lower(root.get("moduleKey")), mod)
                ));
            }
            if (hasText(action)) {
                predicates.add(cb.equal(cb.upper(root.get("action")), action.trim().toUpperCase(Locale.ENGLISH)));
            }
            if (projectId != null) {
                predicates.add(cb.equal(root.get("projectId"), projectId));
            }
            if (hasText(search)) {
                String like = "%" + search.trim().toLowerCase(Locale.ENGLISH) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("username"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("action"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("moduleLabel"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("moduleKey"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("projectRef"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("tenderId"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("recordLabel"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("recordId"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), like),
                        cb.like(cb.lower(cb.coalesce(root.get("browserDevice"), "")), like)
                ));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private String resolveActionLabel(String method, String path, AuditSnapshotService.AuditChangePayload payload) {
        String lower = path != null ? path.toLowerCase(Locale.ENGLISH) : "";
        if (lower.contains("/rollback")) {
            return "ROLLBACK";
        }
        if (lower.contains("/award")) {
            return "AWARD";
        }
        if (lower.contains("/toggle-done") || lower.contains("/status")) {
            return "STATUS_CHANGE";
        }
        if (lower.contains("/submit")) {
            return "SUBMIT";
        }
        if (lower.contains("/upload") || lower.contains("/import")) {
            return "UPLOAD";
        }
        if (lower.contains("/restore")) {
            return "RESTORE";
        }
        if (payload != null && hasText(payload.action())) {
            return payload.action().toUpperCase(Locale.ENGLISH);
        }
        if ("POST".equals(method)) {
            return "CREATE";
        }
        if ("DELETE".equals(method)) {
            return "DELETE";
        }
        return "UPDATE";
    }

    private String resolveTargetRoute(NotificationModuleRule rule, String path, String recordId) {
        if (rule == null) {
            return null;
        }
        if (hasText(recordId) && hasText(rule.getTargetRouteTemplate())) {
            return rule.getTargetRouteTemplate().replace("{id}", recordId);
        }
        return rule.getTargetRoute();
    }

    private Long extractProjectId(String moduleKey, String path, String recordId, String changesJson) {
        if ("PROJECTS".equalsIgnoreCase(moduleKey)) {
            return tryParseLong(recordId);
        }
        if (path != null && path.contains("/project/")) {
            String after = path.substring(path.indexOf("/project/") + 9);
            int slash = after.indexOf('/');
            return tryParseLong(slash > 0 ? after.substring(0, slash) : after);
        }
        if (path != null && path.startsWith("/api/projects/")) {
            String after = path.substring("/api/projects/".length());
            int slash = after.indexOf('/');
            return tryParseLong(slash > 0 ? after.substring(0, slash) : after);
        }
        if (hasText(changesJson)) {
            return extractFieldLongFromJson(changesJson, "projectId");
        }
        return null;
    }

    private String extractTenderId(String changesJson) {
        if (!hasText(changesJson)) {
            return null;
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(changesJson);
            JsonNode fields = root.path("fields");
            if (fields.isArray()) {
                for (JsonNode f : fields) {
                    if ("tenderId".equals(f.path("field").asText())) {
                        String nv = f.path("newValue").asText("");
                        return !nv.isBlank() ? nv : f.path("oldValue").asText(null);
                    }
                }
            }
        } catch (Exception ignored) {
            // Skip malformed JSON metadata safely
        }
        return null;
    }

    private Long extractFieldLongFromJson(String json, String fieldName) {
        try {
            JsonNode root = OBJECT_MAPPER.readTree(json);
            JsonNode fields = root.path("fields");
            if (fields.isArray()) {
                for (JsonNode f : fields) {
                    if (fieldName.equals(f.path("field").asText())) {
                        Long nv = tryParseLong(f.path("newValue").asText(null));
                        return nv != null ? nv : tryParseLong(f.path("oldValue").asText(null));
                    }
                }
            }
        } catch (Exception ignored) {
            // Skip malformed JSON metadata safely
        }
        return null;
    }

    private String resolveProjectRef(Long projectId, String tenderId) {
        if (projectId != null) {
            Project project = projectRepository.findById(projectId).orElse(null);
            if (project != null) {
                String pkg = hasText(project.getPackageNo()) ? project.getPackageNo().trim() : project.getTenderId();
                return "Tender #" + project.getTenderId() + (hasText(pkg) && !pkg.equals(project.getTenderId()) ? " · " + pkg : "");
            }
        }
        return hasText(tenderId) ? "Tender #" + tenderId.trim() : null;
    }

    private String buildDescription(String actor, String action, String moduleLabel, String recordLabel, String summary) {
        String verb = switch (action) {
            case "CREATE" -> "created";
            case "DELETE" -> "deleted";
            case "SUBMIT" -> "submitted";
            case "AWARD" -> "awarded";
            case "ROLLBACK" -> "rolled back";
            case "UPLOAD" -> "uploaded";
            case "RESTORE" -> "restored";
            case "STATUS_CHANGE" -> "updated status of";
            default -> "updated";
        };
        String target = hasText(recordLabel) ? recordLabel : moduleLabel;
        String base = actor + " " + verb + " " + moduleLabel + " (" + target + ")";
        if (hasText(summary)) {
            return base + " — " + summary;
        }
        return base;
    }

    private String summarizeUserAgent(String ua) {
        if (!hasText(ua)) {
            return "Unknown Device";
        }
        String browser = detectBrowser(ua);
        String os = detectOs(ua);
        return clamp(browser + " · " + os, 280);
    }

    private String detectBrowser(String ua) {
        if (ua.contains("Edg/")) return "Edge";
        if (ua.contains("OPR/") || ua.contains("Opera")) return "Opera";
        if (ua.contains("Chrome/") && !ua.contains("Edg/")) return "Chrome";
        if (ua.contains("Firefox/")) return "Firefox";
        if (ua.contains("Safari/") && !ua.contains("Chrome/")) return "Safari";
        return "Web Browser";
    }

    private String detectOs(String ua) {
        if (ua.contains("Windows")) return "Windows";
        if (ua.contains("Android")) return "Android";
        if (ua.contains("iPhone") || ua.contains("iPad")) return "iOS";
        if (ua.contains("Mac OS X")) return "macOS";
        if (ua.contains("Linux")) return "Linux";
        return "Unknown OS";
    }

    private String cleanIpAddress(String ip) {
        if (!hasText(ip)) {
            return null;
        }
        String first = ip.split(",")[0].trim();
        return clamp(first, 95);
    }

    private Long tryParseLong(String raw) {
        if (!hasText(raw)) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim().replaceAll("[^0-9]", ""));
        } catch (NumberFormatException ignored) {
            // Return null for non-numeric identifiers
            return null;
        }
    }

    private boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private String clamp(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() > maxLen ? value.substring(0, maxLen - 3) + "..." : value;
    }
}
