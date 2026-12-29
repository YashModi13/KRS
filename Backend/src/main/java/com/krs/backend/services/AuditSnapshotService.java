package com.krs.backend.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krs.backend.models.AppSettings;
import com.krs.backend.models.Approval;
import com.krs.backend.models.DailyTask;
import com.krs.backend.models.DbBackupConfig;
import com.krs.backend.models.DepartmentMaster;
import com.krs.backend.models.EmailConfig;
import com.krs.backend.models.EmailTemplate;
import com.krs.backend.models.NewTender;
import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectDeposit;
import com.krs.backend.models.ProjectDocument;
import com.krs.backend.models.ProjectLocation;
import com.krs.backend.models.RaBill;
import com.krs.backend.models.RaBillRateSettings;
import com.krs.backend.models.RefPersonMaster;
import com.krs.backend.models.RelatedToMaster;
import com.krs.backend.models.Role;
import com.krs.backend.models.Tender;
import com.krs.backend.models.TodoGoal;
import com.krs.backend.models.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dynamically captures entity snapshots and builds sanitized field-level
 * CREATE / UPDATE / DELETE audit payloads stored in notifications.metadata_json.
 */
@Service
public class AuditSnapshotService {

    private static final Logger logger = LoggerFactory.getLogger(AuditSnapshotService.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final int MAX_FIELDS_IN_PAYLOAD = 50;
    private static final int MAX_VALUE_LENGTH = 220;

    private static final Pattern LOCATION_ITEM_PATTERN = Pattern.compile("^/api/projects/\\d+/locations/(\\d+)(?:/completion)?/?$");
    private static final Pattern DOCUMENT_ITEM_PATTERN = Pattern.compile("^/api/projects/\\d+/documents/(\\d+)/?$");
    private static final Pattern ID_AFTER_PREFIX_PATTERN = Pattern.compile("/(\\d+)(?:/|$)");

    private static final Set<String> SENSITIVE_FIELD_FRAGMENTS = Set.of(
            "password", "secret", "apikey", "api_key", "token", "otp",
            "accesskey", "privatekey", "salt", "fingerprint", "signature", "hash", "credential"
    );

    private static final Set<String> IGNORED_FIELDS = Set.of(
            "serialVersionUID", "createdAt", "updatedAt", "createdDate", "updatedDate",
            "lastModifiedDate", "lastModifiedBy", "createdBy", "updatedBy",
            "updateReportedTo", "hibernateLazyInitializer", "handler",
            "password", "passwordFingerprint", "locations", "raBills", "approvals",
            "timeLimitItems", "documents", "htmlBody", "bodyHtml", "logoUrl"
    );

    private static final Map<String, String> LABEL_OVERRIDES = Map.ofEntries(
            Map.entry("nameOfWork", "Name of Work"),
            Map.entry("tenderId", "Tender ID"),
            Map.entry("packageNo", "Package No."),
            Map.entry("estCost", "Estimated Cost"),
            Map.entry("tenderedCost", "Tendered Cost"),
            Map.entry("emdAmount", "EMD Amount"),
            Map.entry("emdStatus", "EMD Status"),
            Map.entry("emdValidityDate", "EMD Validity Date"),
            Map.entry("emdReleaseDate", "EMD Release Date"),
            Map.entry("sdAmount", "SD Amount"),
            Map.entry("sdReleased", "SD Released"),
            Map.entry("sdReleaseDate", "SD Release Date"),
            Map.entry("rmFirstPercent", "First RM %"),
            Map.entry("rmLastPercent", "Last RM %"),
            Map.entry("rmFirstStatus", "First RM Status"),
            Map.entry("rmLastStatus", "Last RM Status"),
            Map.entry("rmFirstAmount", "First RM Amount"),
            Map.entry("rmLastAmount", "Last RM Amount"),
            Map.entry("rmFirstReleaseDate", "First RM Release Date"),
            Map.entry("rmLastReleaseDate", "Last RM Release Date"),
            Map.entry("withheldAmount", "Withheld Amount"),
            Map.entry("withheldStatus", "Withheld Status"),
            Map.entry("withheldReleaseDate", "Withheld Release Date"),
            Map.entry("workOrderDate", "Work Order Date"),
            Map.entry("workCompletionDate", "Work Completion Date"),
            Map.entry("liabilityPeriodYears", "Liability Period (Years)"),
            Map.entry("liabilityPeriodMonths", "Defects Liability Period (DLP) – Months"),
            Map.entry("reportedToUserId", "Reports To"),
            Map.entry("twoFactorEnabled", "2FA Enabled"),
            Map.entry("isActive", "Active"),
            Map.entry("isCompleted", "Completed"),
            Map.entry("isDone", "Done"),
            Map.entry("isFinalBill", "Final Bill"),
            Map.entry("schoolId", "School ID"),
            Map.entry("schoolName", "School Name"),
            Map.entry("ddInFavourOf", "DD in Favour Of"),
            Map.entry("brevoEnabled", "Brevo Enabled"),
            Map.entry("senderEmail", "Sender Email"),
            Map.entry("senderName", "Sender Name"),
            Map.entry("dailyLimit", "Daily Limit"),
            Map.entry("schedulerEnabled", "Scheduler Enabled"),
            Map.entry("scheduleTime", "Schedule Time"),
            Map.entry("notificationSound", "Notification Sound")
    );

    public record EntitySnapshot(Class<?> entityClass, Long entityId, String recordLabel, Map<String, String> fields) {}

    public record AuditFieldChange(String field, String label, String oldValue, String newValue) {}

    public record AuditChangePayload(String action, String module, String recordLabel, String createdId,
                                     String metadataJson, String summaryText) {}

    private record PrefixEntityMapping(String prefix, Class<?> entityClass, boolean singleton) {}

    private static final List<PrefixEntityMapping> ENTITY_MAPPINGS = List.of(
            new PrefixEntityMapping("/api/projects", Project.class, false),
            new PrefixEntityMapping("/api/new-tenders", NewTender.class, false),
            new PrefixEntityMapping("/api/ra-bills", RaBill.class, false),
            new PrefixEntityMapping("/api/deposits", ProjectDeposit.class, false),
            new PrefixEntityMapping("/api/approvals", Approval.class, false),
            new PrefixEntityMapping("/api/tasks", DailyTask.class, false),
            new PrefixEntityMapping("/api/todos", TodoGoal.class, false),
            new PrefixEntityMapping("/api/users", User.class, false),
            new PrefixEntityMapping("/api/roles", Role.class, false),
            new PrefixEntityMapping("/api/department-masters", DepartmentMaster.class, false),
            new PrefixEntityMapping("/api/ref-person-masters", RefPersonMaster.class, false),
            new PrefixEntityMapping("/api/related-to-masters", RelatedToMaster.class, false),
            new PrefixEntityMapping("/api/admin/email/templates", EmailTemplate.class, false),
            new PrefixEntityMapping("/api/admin/email/config", EmailConfig.class, true),
            new PrefixEntityMapping("/api/admin/db-backup/config", DbBackupConfig.class, true),
            new PrefixEntityMapping("/api/settings/app", AppSettings.class, true),
            new PrefixEntityMapping("/api/settings/ra-bill-rates", RaBillRateSettings.class, true),
            new PrefixEntityMapping("/api/tenders", Tender.class, false)
    );

    @PersistenceContext
    private EntityManager entityManager;

    @Transactional(readOnly = true)
    public EntitySnapshot captureSnapshot(String path) {
        if (path == null) {
            return null;
        }
        try {
            EntityTarget target = resolveEntityTarget(path);
            if (target == null) {
                return null;
            }
            Object entity = findEntity(target.entityClass(), target.entityId(), target.singleton());
            if (entity == null) {
                return null;
            }
            Map<String, String> fields = extractFieldsFromEntity(entity);
            String label = buildRecordLabel(entity, target.entityId());
            return new EntitySnapshot(target.entityClass(), target.entityId(), label, fields);
        } catch (RuntimeException ex) {
            logger.debug("Audit snapshot capture skipped for [{}]: {}", path, ex.getMessage());
            return null;
        }
    }

    public AuditChangePayload buildCreatePayload(
            String moduleLabel,
            String path,
            String responseBody,
            String requestBody
    ) {
        String createdId = extractEffectiveCreatedId(path, responseBody);
        Map<String, String> rawFields = extractFieldsFromJson(responseBody);
        if (rawFields.isEmpty()) {
            rawFields = extractFieldsFromJson(requestBody);
        }
        List<AuditFieldChange> fields = new ArrayList<>();
        for (Map.Entry<String, String> entry : rawFields.entrySet()) {
            if (fields.size() >= MAX_FIELDS_IN_PAYLOAD) {
                break;
            }
            String val = entry.getValue();
            if (val != null && !val.isBlank()) {
                fields.add(new AuditFieldChange(entry.getKey(), toHumanLabel(entry.getKey()), null, val));
            }
        }
        String recordLabel = buildLabelFromMap(moduleLabel, createdId, rawFields);
        String json = serializeMetadata("CREATE", moduleLabel, recordLabel, fields);
        String summary = buildInlineSummary("CREATE", fields);
        return new AuditChangePayload("CREATE", moduleLabel, recordLabel, createdId, json, summary);
    }

    public AuditChangePayload buildUpdatePayload(
            String moduleLabel,
            EntitySnapshot before,
            EntitySnapshot after,
            String responseBody,
            String requestBody
    ) {
        Map<String, String> beforeFields = before != null ? before.fields() : Map.of();
        Map<String, String> afterFields = resolveAfterFields(after, responseBody, requestBody);

        List<AuditFieldChange> diffs = computeDiffs(beforeFields, afterFields);
        String recordId = resolveRecordId(before, after, responseBody);
        String recordLabel = after != null && after.recordLabel() != null
                ? after.recordLabel()
                : buildLabelFromMap(moduleLabel, recordId, afterFields.isEmpty() ? beforeFields : afterFields);

        String json = serializeMetadata("UPDATE", moduleLabel, recordLabel, diffs);
        String summary = buildInlineSummary("UPDATE", diffs);
        return new AuditChangePayload("UPDATE", moduleLabel, recordLabel, recordId, json, summary);
    }

    public AuditChangePayload buildDeletePayload(
            String moduleLabel,
            EntitySnapshot before,
            String fallbackId
    ) {
        Map<String, String> beforeFields = before != null ? before.fields() : Map.of();
        List<AuditFieldChange> deletedFields = new ArrayList<>();
        for (Map.Entry<String, String> entry : beforeFields.entrySet()) {
            if (deletedFields.size() >= MAX_FIELDS_IN_PAYLOAD) {
                break;
            }
            if (entry.getValue() != null && !entry.getValue().isBlank()) {
                deletedFields.add(new AuditFieldChange(entry.getKey(), toHumanLabel(entry.getKey()), entry.getValue(), null));
            }
        }
        String recordLabel = before != null && before.recordLabel() != null
                ? before.recordLabel()
                : moduleLabel + (fallbackId != null ? " #" + fallbackId : "");
        String json = serializeMetadata("DELETE", moduleLabel, recordLabel, deletedFields);
        String summary = buildInlineSummary("DELETE", deletedFields);
        return new AuditChangePayload("DELETE", moduleLabel, recordLabel, fallbackId, json, summary);
    }

    public String buildCustomMetadataJson(String action, String moduleLabel, String recordLabel, List<AuditFieldChange> fields) {
        return serializeMetadata(action, moduleLabel, recordLabel, fields);
    }

    private record EntityTarget(Class<?> entityClass, Long entityId, boolean singleton) {}

    private EntityTarget resolveEntityTarget(String path) {
        Matcher locMatcher = LOCATION_ITEM_PATTERN.matcher(path);
        if (locMatcher.matches()) {
            return new EntityTarget(ProjectLocation.class, parseLong(locMatcher.group(1)), false);
        }
        Matcher docMatcher = DOCUMENT_ITEM_PATTERN.matcher(path);
        if (docMatcher.matches()) {
            return new EntityTarget(ProjectDocument.class, parseLong(docMatcher.group(1)), false);
        }
        for (PrefixEntityMapping mapping : ENTITY_MAPPINGS) {
            if (!path.startsWith(mapping.prefix())) {
                continue;
            }
            if (mapping.singleton()) {
                return new EntityTarget(mapping.entityClass(), null, true);
            }
            String remainder = path.substring(mapping.prefix().length());
            Matcher idMatcher = ID_AFTER_PREFIX_PATTERN.matcher(remainder);
            if (idMatcher.find()) {
                return new EntityTarget(mapping.entityClass(), parseLong(idMatcher.group(1)), false);
            }
            return null;
        }
        return null;
    }

    private Object findEntity(Class<?> entityClass, Long id, boolean singleton) {
        if (singleton) {
            String jpql = "SELECT e FROM " + entityClass.getSimpleName() + " e";
            List<?> rows = entityManager.createQuery(jpql, entityClass).setMaxResults(1).getResultList();
            return rows.isEmpty() ? null : rows.get(0);
        }
        if (id == null) {
            return null;
        }
        return entityManager.find(entityClass, id);
    }

    private Map<String, String> resolveAfterFields(EntitySnapshot after, String responseBody, String requestBody) {
        if (after != null && !after.fields().isEmpty()) {
            return after.fields();
        }
        Map<String, String> jsonFields = extractFieldsFromJson(responseBody);
        return jsonFields.isEmpty() ? extractFieldsFromJson(requestBody) : jsonFields;
    }

    private List<AuditFieldChange> computeDiffs(Map<String, String> before, Map<String, String> after) {
        List<AuditFieldChange> diffs = new ArrayList<>();
        if (before.isEmpty()) {
            for (Map.Entry<String, String> entry : after.entrySet()) {
                if (diffs.size() >= MAX_FIELDS_IN_PAYLOAD) {
                    break;
                }
                if (entry.getValue() != null && !entry.getValue().isBlank()) {
                    diffs.add(new AuditFieldChange(entry.getKey(), toHumanLabel(entry.getKey()), null, entry.getValue()));
                }
            }
            return diffs;
        }
        for (Map.Entry<String, String> entry : after.entrySet()) {
            if (diffs.size() >= MAX_FIELDS_IN_PAYLOAD) {
                break;
            }
            String key = entry.getKey();
            String oldVal = normalizeValue(before.get(key));
            String newVal = normalizeValue(entry.getValue());
            if (!valuesEqual(oldVal, newVal)) {
                diffs.add(new AuditFieldChange(
                        key,
                        toHumanLabel(key),
                        oldVal.isEmpty() ? "—" : oldVal,
                        newVal.isEmpty() ? "—" : newVal
                ));
            }
        }
        return diffs;
    }

    private Map<String, String> extractFieldsFromEntity(Object entity) {
        Map<String, String> result = new LinkedHashMap<>();
        Class<?> current = entity.getClass();
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                extractSingleField(entity, field, result);
            }
            current = current.getSuperclass();
        }
        return result;
    }

    private void extractSingleField(Object entity, Field field, Map<String, String> result) {
        int mods = field.getModifiers();
        if (Modifier.isStatic(mods) || Modifier.isTransient(mods)) {
            return;
        }
        String name = field.getName();
        if (shouldSkipField(name)) {
            return;
        }
        try {
            field.setAccessible(true);
            Object val = field.get(entity);
            if (val == null) {
                result.put(name, "");
                return;
            }
            String formatted = formatEntityFieldValue(name, val);
            if (formatted != null) {
                result.put(name, truncate(formatted));
            }
        } catch (IllegalAccessException | RuntimeException ex) {
            // Skip inaccessible or uninitialized lazy proxy fields safely.
        }
    }

    private String formatEntityFieldValue(String name, Object val) {
        if (val instanceof CharSequence || val instanceof Number || val instanceof Boolean || val instanceof Enum<?>) {
            return formatScalar(val);
        }
        if (val instanceof Temporal || val instanceof Date) {
            return val.toString();
        }
        if (val instanceof Collection<?> col && "roles".equals(name)) {
            return formatRoles(col);
        }
        if (val instanceof Project p) {
            return p.getNameOfWork() != null ? p.getNameOfWork() : ("Project #" + p.getId());
        }
        if (val instanceof User u) {
            return u.getUsername();
        }
        if (val instanceof Role r) {
            return r.getName();
        }
        return null;
    }

    private String formatRoles(Collection<?> col) {
        List<String> names = new ArrayList<>();
        for (Object item : col) {
            if (item instanceof Role r && r.getName() != null) {
                names.add(r.getName());
            }
        }
        names.sort(String::compareTo);
        return String.join(", ", names);
    }

    private Map<String, String> extractFieldsFromJson(String json) {
        Map<String, String> result = new LinkedHashMap<>();
        if (json == null || json.isBlank()) {
            return result;
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(json);
            if (root == null || !root.isObject()) {
                return result;
            }
            if (root.has("data") && root.get("data").isObject()) {
                root = root.get("data");
            }
            Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String key = entry.getKey();
                if (shouldSkipField(key) || "id".equals(key)) {
                    continue;
                }
                String value = formatJsonNode(key, entry.getValue());
                if (value != null) {
                    result.put(key, truncate(value));
                }
            }
        } catch (JsonProcessingException ex) {
            // Non-JSON or malformed payload ignored cleanly.
        }
        return result;
    }

    private String formatJsonNode(String key, JsonNode node) {
        if (node == null || node.isNull()) {
            return "";
        }
        if (node.isTextual() || node.isNumber() || node.isBoolean()) {
            return node.asText();
        }
        if (node.isArray() && "roles".equals(key)) {
            List<String> items = new ArrayList<>();
            for (JsonNode item : node) {
                String name = item.has("name") ? item.get("name").asText() : item.asText();
                if (!name.isBlank()) {
                    items.add(name);
                }
            }
            return String.join(", ", items);
        }
        if (node.isObject()) {
            if (node.hasNonNull("nameOfWork")) return node.get("nameOfWork").asText();
            if (node.hasNonNull("username")) return node.get("username").asText();
            if (node.hasNonNull("name")) return node.get("name").asText();
            if (node.hasNonNull("id")) return "#" + node.get("id").asText();
        }
        return null;
    }

    private String extractEffectiveCreatedId(String path, String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(json);
            if (root == null || !root.isObject()) {
                return null;
            }
            String lower = path != null ? path.toLowerCase(Locale.ENGLISH) : "";
            if (lower.endsWith("/award") && root.has("project") && root.get("project").hasNonNull("id")) {
                return root.get("project").get("id").asText();
            }
            if (lower.endsWith("/rollback") && root.has("tender") && root.get("tender").hasNonNull("id")) {
                return root.get("tender").get("id").asText();
            }
        } catch (JsonProcessingException ex) {
            // Fall back to standard ID extraction below.
        }
        return extractJsonId(json);
    }

    private String extractJsonId(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode root = OBJECT_MAPPER.readTree(json);
            if (root == null || !root.isObject()) {
                return null;
            }
            if (root.hasNonNull("id")) {
                return root.get("id").asText();
            }
            if (root.has("data") && root.get("data").isObject() && root.get("data").hasNonNull("id")) {
                return root.get("data").get("id").asText();
            }
        } catch (JsonProcessingException ex) {
            // Ignore non-JSON bodies
        }
        return null;
    }

    private boolean shouldSkipField(String name) {
        if (name == null || IGNORED_FIELDS.contains(name)) {
            return true;
        }
        String lower = name.toLowerCase(Locale.ENGLISH);
        for (String fragment : SENSITIVE_FIELD_FRAGMENTS) {
            if (lower.contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    private String buildRecordLabel(Object entity, Long id) {
        String idSuffix = id != null ? " #" + id : "";
        if (entity instanceof Project p) {
            return firstNonBlank(p.getNameOfWork(), p.getTenderId(), "Project" + idSuffix);
        }
        if (entity instanceof NewTender t) {
            return firstNonBlank(t.getNameOfWork(), t.getTenderId(), "Tender" + idSuffix);
        }
        if (entity instanceof ProjectLocation loc) {
            return firstNonBlank(loc.getSchoolName(), loc.getSchoolId(), "Location" + idSuffix);
        }
        if (entity instanceof RaBill rb) {
            return firstNonBlank(rb.getRaBillNumber(), "RA Bill" + idSuffix);
        }
        if (entity instanceof ProjectDeposit pd) {
            return firstNonBlank(pd.getDepositType(), "Deposit") + idSuffix;
        }
        if (entity instanceof User u) {
            return firstNonBlank(u.getUsername(), "User" + idSuffix);
        }
        if (entity instanceof Role r) {
            return firstNonBlank(r.getName(), "Role" + idSuffix);
        }
        return entity.getClass().getSimpleName() + idSuffix;
    }

    private String buildLabelFromMap(String moduleLabel, String id, Map<String, String> fields) {
        String idSuffix = id != null ? " #" + id : "";
        for (String key : List.of("nameOfWork", "schoolName", "username", "name", "title", "tenderId", "documentName")) {
            String val = fields.get(key);
            if (val != null && !val.isBlank()) {
                return moduleLabel + idSuffix + " — " + val;
            }
        }
        return moduleLabel + idSuffix;
    }

    private String resolveRecordId(EntitySnapshot before, EntitySnapshot after, String responseBody) {
        if (after != null && after.entityId() != null) {
            return String.valueOf(after.entityId());
        }
        if (before != null && before.entityId() != null) {
            return String.valueOf(before.entityId());
        }
        return extractJsonId(responseBody);
    }

    private String serializeMetadata(String action, String module, String recordLabel, List<AuditFieldChange> fields) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", action);
        payload.put("module", module);
        payload.put("recordLabel", recordLabel);
        payload.put("fields", fields);
        try {
            return OBJECT_MAPPER.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            logger.warn("Failed to serialize audit notification metadata: {}", ex.getMessage());
            return null;
        }
    }

    private String buildInlineSummary(String action, List<AuditFieldChange> fields) {
        if (fields.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        int limit = Math.min(3, fields.size());
        for (int i = 0; i < limit; i++) {
            AuditFieldChange c = fields.get(i);
            if ("UPDATE".equals(action) && c.oldValue() != null) {
                parts.add(c.label() + ": " + c.oldValue() + " → " + c.newValue());
            } else if ("DELETE".equals(action)) {
                parts.add(c.label() + ": " + c.oldValue());
            } else {
                parts.add(c.label() + ": " + c.newValue());
            }
        }
        String suffix = fields.size() > 3 ? " (+" + (fields.size() - 3) + " more)" : "";
        return String.join("; ", parts) + suffix;
    }

    private String toHumanLabel(String fieldName) {
        if (LABEL_OVERRIDES.containsKey(fieldName)) {
            return LABEL_OVERRIDES.get(fieldName);
        }
        String spaced = fieldName
                .replaceAll("([a-z0-9])([A-Z])", "$1 $2")
                .replace('_', ' ')
                .trim();
        if (spaced.isEmpty()) {
            return fieldName;
        }
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    private String formatScalar(Object val) {
        if (val instanceof BigDecimal bd) {
            return bd.stripTrailingZeros().toPlainString();
        }
        return String.valueOf(val).trim();
    }

    private String normalizeValue(String val) {
        return val == null ? "" : val.trim();
    }

    private boolean valuesEqual(String a, String b) {
        if (Objects.equals(a, b)) {
            return true;
        }
        try {
            if (!a.isEmpty() && !b.isEmpty()) {
                return new BigDecimal(a).compareTo(new BigDecimal(b)) == 0;
            }
        } catch (NumberFormatException ex) {
            // Non-numeric strings compared strictly below.
        }
        return false;
    }

    private String truncate(String s) {
        return s.length() > MAX_VALUE_LENGTH ? s.substring(0, MAX_VALUE_LENGTH - 1) + "…" : s;
    }

    private Long parseLong(String val) {
        try {
            return Long.parseLong(val);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }
}
