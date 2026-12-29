package com.krs.backend.services;

import com.krs.backend.models.DbBackupConfig;
import com.krs.backend.models.DbBackupHistory;
import com.krs.backend.models.Notification;
import com.krs.backend.repositories.DbBackupConfigRepository;
import com.krs.backend.repositories.DbBackupHistoryRepository;
import com.krs.backend.websocket.RealtimeEventService;
import com.krs.backend.websocket.RealtimeTopic;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Array;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class DbBackupService {

    public static final String OP_DOWNLOAD = "DOWNLOAD";
    public static final String OP_UPLOAD = "UPLOAD";
    public static final String OP_AUTO_BACKUP = "AUTO_BACKUP";
    public static final String OP_SCHEDULED_BACKUP = "SCHEDULED_BACKUP";
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_FAILED = "FAILED";
    public static final String FREQ_DAILY = "DAILY";
    public static final String FREQ_HOURLY = "HOURLY";
    public static final String FREQ_WEEKLY = "WEEKLY";
    private static final String SCHEDULER_ACTOR = "Scheduler";

    private static final Set<String> ALLOWED_FREQUENCIES = Set.of(FREQ_DAILY, FREQ_HOURLY, FREQ_WEEKLY);

    private static final Set<String> EXCLUDED_TABLES = Set.of(
            "databasechangelog",
            "databasechangeloglock",
            "db_backup_history",
            "db_backup_config"
    );

    private static final Set<String> TRANSACTION_CONTROL_KEYWORDS = Set.of(
            "BEGIN", "START TRANSACTION", "COMMIT", "END", "ROLLBACK"
    );

    private static final DateTimeFormatter FILE_TS_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final DateTimeFormatter DISPLAY_TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DataSource dataSource;
    private final DbBackupHistoryRepository historyRepository;
    private final DbBackupConfigRepository configRepository;
    private final S3StorageService s3StorageService;
    private final RealtimeEventService realtimeEventService;
    private final NotificationService notificationService;
    private final AtomicBoolean scheduledRunInProgress = new AtomicBoolean(false);

    @Value("${app.name:KRS Construction}")
    private String appName;

    @Value("${app.db-backup.schema:krs_schema}")
    private String dbSchema;

    @Value("${app.db-backup.s3-prefix:db-backups}")
    private String s3Prefix;

    @Value("${app.db-backup.local-dir:uploads/db-backups}")
    private String localDir;

    @Value("${app.db-backup.scheduler.enabled-default:false}")
    private boolean defaultSchedulerEnabled;

    @Value("${app.db-backup.scheduler.frequency-default:DAILY}")
    private String defaultSchedulerFrequency;

    @Value("${app.db-backup.scheduler.time-default:02:00}")
    private String defaultSchedulerTime;

    @Value("${app.db-backup.scheduler.day-of-week-default:SUNDAY}")
    private String defaultSchedulerDay;

    @Value("${app.db-backup.scheduler.interval-hours-default:24}")
    private int defaultSchedulerIntervalHours;

    @Value("${app.db-backup.scheduler.timezone-default:Asia/Kolkata}")
    private String defaultSchedulerTimezone;

    @Value("${app.messages.db-backup.sql-file-required:Please select a valid .sql backup file to upload.}")
    private String sqlFileRequiredMsg;

    @Value("${app.messages.db-backup.sql-file-invalid:Only .sql backup files are allowed.}")
    private String sqlFileInvalidMsg;

    @Value("${app.messages.db-backup.no-statements:No executable SQL statements were found in the uploaded file.}")
    private String noStatementsMsg;

    @Value("${app.messages.db-backup.history-not-found:Backup history record not found.}")
    private String historyNotFoundMsg;

    @Value("${app.messages.db-backup.restore-success:Database restored successfully from SQL backup (%d statements executed).}")
    private String restoreSuccessMsg;

    @Value("${app.messages.db-backup.invalid-frequency:Invalid backup frequency. Allowed values: DAILY, HOURLY, WEEKLY.}")
    private String invalidFrequencyMsg;

    @Value("${app.messages.db-backup.invalid-time:Invalid schedule time format. Use 24-hour HH:mm format (e.g., 02:00).}")
    private String invalidTimeMsg;

    @Value("${app.messages.db-backup.invalid-day:Invalid day of week. Use MONDAY through SUNDAY.}")
    private String invalidDayMsg;

    @Value("${app.messages.db-backup.invalid-interval:Hourly interval must be between 1 and 24 hours.}")
    private String invalidIntervalMsg;

    @Value("${app.messages.db-backup.invalid-timezone:Invalid timezone identifier: %s}")
    private String invalidTimezoneMsg;

    @Value("${app.messages.db-backup.s3-upload-failed:Failed to store backup SQL file in S3 object storage: %s}")
    private String s3UploadFailedMsg;

    @Value("${app.messages.db-backup.scheduler-run-success:Scheduled backup stored in S3 (%d tables, %d rows).}")
    private String schedulerRunSuccessMsg;

    @Value("${app.messages.db-backup.scheduler-run-local-fallback:Scheduled backup saved to local disk because S3 storage is disabled (%d tables, %d rows).}")
    private String schedulerRunLocalMsg;

    public DbBackupService(
            DataSource dataSource,
            DbBackupHistoryRepository historyRepository,
            DbBackupConfigRepository configRepository,
            S3StorageService s3StorageService,
            RealtimeEventService realtimeEventService,
            NotificationService notificationService
    ) {
        this.dataSource = dataSource;
        this.historyRepository = historyRepository;
        this.configRepository = configRepository;
        this.s3StorageService = s3StorageService;
        this.realtimeEventService = realtimeEventService;
        this.notificationService = notificationService;
    }

    public record GeneratedBackup(DbBackupHistory history, byte[] bytes, String fileName) {}

    private record ColumnMeta(String name, String dataType, String udtName, Integer charMaxLen,
                              Integer numPrecision, Integer numScale, boolean nullable, String defaultVal) {}

    public Map<String, Object> getDatabaseSummary() throws SQLException {
        List<Map<String, Object>> tableStats = new ArrayList<>();
        long totalRows = 0L;

        try (Connection conn = dataSource.getConnection()) {
            List<String> tables = fetchApplicationTables(conn);
            for (String table : tables) {
                long count = countTableRows(conn, table);
                totalRows += count;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("tableName", table);
                item.put("rowCount", count);
                tableStats.add(item);
            }
        }

        tableStats.sort(Comparator.comparing(m -> String.valueOf(m.get("tableName"))));

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("schema", dbSchema);
        summary.put("tableCount", tableStats.size());
        summary.put("totalRows", totalRows);
        summary.put("storageMode", s3StorageService.isEnabled() ? "EXTERNAL_S3" : "LOCAL_DISK");
        summary.put("tables", tableStats);
        return summary;
    }

    public List<DbBackupHistory> getHistory() {
        return historyRepository.findAllByOrderByCreatedAtDescIdDesc();
    }

    public DbBackupConfig getConfig() {
        return getOrCreateConfigInternal();
    }

    public DbBackupConfig updateConfig(DbBackupConfig incoming, String performedBy) {
        if (incoming == null) {
            throw new IllegalArgumentException("Scheduler configuration payload is required.");
        }
        String frequency = normalizeFrequency(incoming.getFrequency());
        String scheduleTime = normalizeScheduleTime(incoming.getScheduleTime());
        String dayOfWeek = normalizeDayOfWeek(incoming.getDayOfWeek());
        int intervalHours = normalizeIntervalHours(incoming.getIntervalHours());
        String timezone = normalizeTimezone(incoming.getTimezone());
        boolean enabled = Boolean.TRUE.equals(incoming.getSchedulerEnabled());

        DbBackupConfig config = getOrCreateConfigInternal();
        config.setSchedulerEnabled(enabled);
        config.setFrequency(frequency);
        config.setScheduleTime(scheduleTime);
        config.setDayOfWeek(dayOfWeek);
        config.setIntervalHours(intervalHours);
        config.setTimezone(timezone);
        config.setUpdatedBy(hasText(performedBy) ? performedBy.trim() : "System Admin");

        if (enabled) {
            LocalDateTime nowInTz = ZonedDateTime.now(ZoneId.of(timezone)).toLocalDateTime();
            config.setNextRunAt(computeNextRunAt(config, nowInTz));
        } else {
            config.setNextRunAt(null);
        }
        config.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));
        return configRepository.save(config);
    }

    public void executeScheduledBackupIfDue() {
        DbBackupConfig config = getOrCreateConfigInternal();
        if (!Boolean.TRUE.equals(config.getSchedulerEnabled())) {
            return;
        }
        ZoneId zoneId = resolveZoneIdSafe(config.getTimezone());
        LocalDateTime nowInTz = ZonedDateTime.now(zoneId).toLocalDateTime();
        if (config.getNextRunAt() == null) {
            config.setNextRunAt(computeNextRunAt(config, nowInTz));
            configRepository.save(config);
            return;
        }
        if (nowInTz.isBefore(config.getNextRunAt())) {
            return;
        }
        executeScheduledBackupInternal(SCHEDULER_ACTOR, true);
    }

    public DbBackupHistory runScheduledBackupNow(String performedBy) {
        String actor = hasText(performedBy) ? performedBy.trim() : SCHEDULER_ACTOR;
        return executeScheduledBackupInternal(actor, false);
    }

    private DbBackupHistory executeScheduledBackupInternal(String actor, boolean advanceSchedule) {
        if (!scheduledRunInProgress.compareAndSet(false, true)) {
            if (advanceSchedule) {
                return null;
            }
            throw new IllegalArgumentException("A scheduled backup is already running. Please wait and retry.");
        }
        DbBackupConfig config = getOrCreateConfigInternal();
        ZoneId zoneId = resolveZoneIdSafe(config.getTimezone());
        LocalDateTime runAt = ZonedDateTime.now(zoneId).toLocalDateTime();

        try {
            log.info("Running scheduled DB backup [actor={}, thread={}]", actor, Thread.currentThread());
            GeneratedBackup backup = generateFullBackup(actor, OP_SCHEDULED_BACKUP);
            DbBackupHistory history = backup.history();
            config.setLastRunAt(runAt);
            config.setLastRunStatus(STATUS_SUCCESS);
            config.setLastRunMessage(history.getMessage());
            if (advanceSchedule || Boolean.TRUE.equals(config.getSchedulerEnabled())) {
                config.setNextRunAt(computeNextRunAt(config, runAt));
            }
            configRepository.save(config);
            realtimeEventService.broadcastTopics(Set.of(RealtimeTopic.DB_BACKUP), "SCHEDULED", "/api/admin/db-backup/scheduler", actor);
            notifyScheduledBackupResult(true, history.getFileName(), history.getMessage(), actor);
            return history;
        } catch (SQLException | IOException ex) {
            String errMsg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            log.error("Scheduled backup failed: {}", errMsg, ex);
            config.setLastRunAt(runAt);
            config.setLastRunStatus(STATUS_FAILED);
            config.setLastRunMessage("Scheduled backup failed: " + errMsg);
            if (advanceSchedule && Boolean.TRUE.equals(config.getSchedulerEnabled())) {
                config.setNextRunAt(computeNextRunAt(config, runAt));
            }
            configRepository.save(config);
            realtimeEventService.broadcastTopics(Set.of(RealtimeTopic.DB_BACKUP), "SCHEDULED", "/api/admin/db-backup/scheduler", actor);
            notifyScheduledBackupResult(false, null, errMsg, actor);
            if (!advanceSchedule) {
                throw new IllegalArgumentException("Scheduled backup failed: " + errMsg, ex);
            }
            return null;
        } finally {
            scheduledRunInProgress.set(false);
        }
    }

    private void notifyScheduledBackupResult(boolean success, String fileName, String detail, String actor) {
        try {
            Notification notif = Notification.builder()
                    .title(success ? "Scheduled S3 Backup Completed" : "Scheduled S3 Backup Failed")
                    .message(success
                            ? (detail + (fileName != null ? " [" + fileName + "]" : ""))
                            : ("Scheduled DB backup failed: " + detail))
                    .type(success ? "DB_BACKUP" : "OVERDUE")
                    .priority(success ? "NORMAL" : "HIGH")
                    .targetRoute("/admin/db-backup")
                    .entityType("DB_BACKUP")
                    .entityId(fileName)
                    .createdBy(actor)
                    .build();
            notificationService.notifyUsersWithPagePermission(notif, "DB_BACKUP", "VIEW", actor);
        } catch (RuntimeException ex) {
            log.warn("Could not emit backup notification: {}", ex.getMessage());
        }
    }

    private DbBackupConfig getOrCreateConfigInternal() {
        return configRepository.findById(DbBackupConfig.SINGLETON_ID).orElseGet(() -> {
            DbBackupConfig defaults = DbBackupConfig.builder()
                    .id(DbBackupConfig.SINGLETON_ID)
                    .schedulerEnabled(defaultSchedulerEnabled)
                    .frequency(normalizeFrequencyOrDefault(defaultSchedulerFrequency))
                    .scheduleTime(normalizeTimeOrDefault(defaultSchedulerTime))
                    .dayOfWeek(normalizeDayOrDefault(defaultSchedulerDay))
                    .intervalHours(clampInterval(defaultSchedulerIntervalHours))
                    .timezone(resolveZoneIdSafe(defaultSchedulerTimezone).getId())
                    .updatedBy("System")
                    .updatedAt(LocalDateTime.now(ZoneId.systemDefault()))
                    .build();
            if (Boolean.TRUE.equals(defaults.getSchedulerEnabled())) {
                LocalDateTime nowInTz = ZonedDateTime.now(resolveZoneIdSafe(defaults.getTimezone())).toLocalDateTime();
                defaults.setNextRunAt(computeNextRunAt(defaults, nowInTz));
            }
            return configRepository.save(defaults);
        });
    }

    private LocalDateTime computeNextRunAt(DbBackupConfig config, LocalDateTime nowInTz) {
        String freq = normalizeFrequencyOrDefault(config.getFrequency());
        if (FREQ_HOURLY.equals(freq)) {
            int hours = clampInterval(config.getIntervalHours() != null ? config.getIntervalHours() : defaultSchedulerIntervalHours);
            return nowInTz.plusHours(hours).withSecond(0).withNano(0);
        }
        LocalTime targetTime = LocalTime.parse(normalizeTimeOrDefault(config.getScheduleTime()));
        if (FREQ_WEEKLY.equals(freq)) {
            DayOfWeek targetDay = DayOfWeek.valueOf(normalizeDayOrDefault(config.getDayOfWeek()));
            LocalDateTime candidate = nowInTz.with(targetTime).withSecond(0).withNano(0);
            int daysAhead = (targetDay.getValue() - nowInTz.getDayOfWeek().getValue() + 7) % 7;
            candidate = candidate.plusDays(daysAhead);
            if (!candidate.isAfter(nowInTz)) {
                candidate = candidate.plusWeeks(1);
            }
            return candidate;
        }
        LocalDateTime dailyCandidate = nowInTz.with(targetTime).withSecond(0).withNano(0);
        if (!dailyCandidate.isAfter(nowInTz)) {
            dailyCandidate = dailyCandidate.plusDays(1);
        }
        return dailyCandidate;
    }

    private String normalizeFrequency(String raw) {
        String normalized = hasText(raw) ? raw.trim().toUpperCase(Locale.ENGLISH) : "";
        if (!ALLOWED_FREQUENCIES.contains(normalized)) {
            throw new IllegalArgumentException(invalidFrequencyMsg);
        }
        return normalized;
    }

    private String normalizeFrequencyOrDefault(String raw) {
        String normalized = hasText(raw) ? raw.trim().toUpperCase(Locale.ENGLISH) : FREQ_DAILY;
        return ALLOWED_FREQUENCIES.contains(normalized) ? normalized : FREQ_DAILY;
    }

    private String normalizeScheduleTime(String raw) {
        if (!hasText(raw)) {
            throw new IllegalArgumentException(invalidTimeMsg);
        }
        try {
            LocalTime parsed = LocalTime.parse(raw.trim());
            return String.format("%02d:%02d", parsed.getHour(), parsed.getMinute());
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException(invalidTimeMsg, ex);
        }
    }

    private String normalizeTimeOrDefault(String raw) {
        if (!hasText(raw)) {
            return "02:00";
        }
        try {
            LocalTime parsed = LocalTime.parse(raw.trim());
            return String.format("%02d:%02d", parsed.getHour(), parsed.getMinute());
        } catch (DateTimeParseException ex) {
            return "02:00";
        }
    }

    private String normalizeDayOfWeek(String raw) {
        if (!hasText(raw)) {
            return DayOfWeek.SUNDAY.name();
        }
        try {
            return DayOfWeek.valueOf(raw.trim().toUpperCase(Locale.ENGLISH)).name();
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(invalidDayMsg, ex);
        }
    }

    private String normalizeDayOrDefault(String raw) {
        if (!hasText(raw)) {
            return DayOfWeek.SUNDAY.name();
        }
        try {
            return DayOfWeek.valueOf(raw.trim().toUpperCase(Locale.ENGLISH)).name();
        } catch (IllegalArgumentException ex) {
            return DayOfWeek.SUNDAY.name();
        }
    }

    private int normalizeIntervalHours(Integer raw) {
        int val = raw != null ? raw : defaultSchedulerIntervalHours;
        if (val < 1 || val > 24) {
            throw new IllegalArgumentException(invalidIntervalMsg);
        }
        return val;
    }

    private int clampInterval(int raw) {
        if (raw < 1) {
            return 1;
        }
        if (raw > 24) {
            return 24;
        }
        return raw;
    }

    private String normalizeTimezone(String raw) {
        String candidate = hasText(raw) ? raw.trim() : defaultSchedulerTimezone;
        try {
            return ZoneId.of(candidate).getId();
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException(String.format(invalidTimezoneMsg, candidate), ex);
        }
    }

    private ZoneId resolveZoneIdSafe(String raw) {
        if (hasText(raw)) {
            try {
                return ZoneId.of(raw.trim());
            } catch (DateTimeException ex) {
                log.warn("Invalid backup scheduler timezone '{}', falling back to system default.", raw);
            }
        }
        return ZoneId.systemDefault();
    }

    public GeneratedBackup generateFullBackup(String performedBy, String operationType) throws SQLException, IOException {
        LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        String actor = hasText(performedBy) ? performedBy.trim() : "System Admin";
        String op = hasText(operationType) ? operationType.trim().toUpperCase(Locale.ENGLISH) : OP_DOWNLOAD;
        String filePrefix = resolveBackupFilePrefix(op);
        String fileName = filePrefix + now.format(FILE_TS_FORMAT) + ".sql";

        StringBuilder sql = new StringBuilder(65536);
        int tableCount;
        long totalRows = 0L;
        int statementCount = 0;

        try (Connection conn = dataSource.getConnection()) {
            List<String> rawTables = fetchApplicationTables(conn);
            List<String> orderedTables = sortTablesByForeignKeys(conn, rawTables);
            tableCount = orderedTables.size();

            appendHeader(sql, actor, now, tableCount);

            // Ensure target schema exists
            sql.append("-- ============================================================\n");
            sql.append("-- Schema Setup\n");
            sql.append("-- ============================================================\n");
            sql.append("CREATE SCHEMA IF NOT EXISTS ").append(quoteIdent(dbSchema)).append(";\n\n");
            statementCount++;

            // Phase 1: Drop existing application tables first (reverse FK order: children before parents)
            if (!orderedTables.isEmpty()) {
                sql.append("-- ============================================================\n");
                sql.append("-- Phase 1: Drop Existing Tables (Children Before Parents)\n");
                sql.append("-- ============================================================\n");
                for (int i = orderedTables.size() - 1; i >= 0; i--) {
                    sql.append("DROP TABLE IF EXISTS ").append(qualifiedTable(orderedTables.get(i))).append(" CASCADE;\n");
                    statementCount++;
                }
                sql.append("\n");
            }

            // Phase 2: Table-by-table complete blocks (CREATE -> Constraints & Indexes -> INSERT -> Sequence Reset)
            Set<String> createdTables = new HashSet<>();
            List<String> deferredForeignKeys = new ArrayList<>();

            for (String table : orderedTables) {
                List<ColumnMeta> cols = fetchTableColumns(conn, table);
                if (cols.isEmpty()) {
                    continue;
                }
                sql.append("-- ============================================================\n");
                sql.append("-- TABLE: ").append(qualifiedTable(table)).append("\n");
                sql.append("-- ============================================================\n\n");

                // 1. Create table schema definition
                sql.append("-- 1. Table Schema Definition\n");
                appendCreateTableDdl(sql, table, cols, fetchPrimaryKeyColumns(conn, table));
                createdTables.add(table);
                statementCount++;

                // 2. Constraints (UNIQUE, CHECK, FK) & Indexes for this table
                int constraintAndIndexCount = appendTableConstraintsAndIndexes(conn, table, createdTables, deferredForeignKeys, sql);
                statementCount += constraintAndIndexCount;

                // 3. Data INSERT queries for this table
                long rows = appendTableInserts(conn, table, sql);
                totalRows += rows;
                statementCount += (int) rows;

                // 4. Reset serial sequence(s) for this table
                int seqCount = appendSequenceResets(conn, List.of(table), sql);
                statementCount += seqCount;
                if (seqCount > 0) {
                    sql.append("\n");
                }
            }

            // Deferred cyclic foreign keys (if any mutual A <-> B references exist)
            if (!deferredForeignKeys.isEmpty()) {
                sql.append("-- ============================================================\n");
                sql.append("-- Deferred Cyclic Foreign Keys\n");
                sql.append("-- ============================================================\n");
                for (String fkStmt : deferredForeignKeys) {
                    sql.append(fkStmt).append("\n");
                    statementCount++;
                }
                sql.append("\n");
            }

            sql.append("-- End of KRS Construction Table-Wise SQL Backup\n");
        }

        byte[] bytes = sql.toString().getBytes(StandardCharsets.UTF_8);
        String storagePath;
        try {
            storagePath = storeBackupBytes(fileName, bytes, OP_DOWNLOAD.equals(op) || OP_SCHEDULED_BACKUP.equals(op));
        } catch (IOException ex) {
            String errMsg = String.format(s3UploadFailedMsg, ex.getMessage());
            recordFailedBackupHistory(op, fileName, bytes.length, tableCount, totalRows, statementCount, errMsg, ex.getMessage(), actor, now);
            throw new IOException(errMsg, ex);
        }

        DbBackupHistory history = DbBackupHistory.builder()
                .operationType(op)
                .fileName(fileName)
                .fileSizeBytes((long) bytes.length)
                .fileStoragePath(storagePath)
                .tableCount(tableCount)
                .rowCount(totalRows)
                .statementsExecuted(statementCount)
                .status(STATUS_SUCCESS)
                .message(buildExportMessage(op, tableCount, totalRows))
                .performedBy(actor)
                .createdAt(now)
                .build();

        DbBackupHistory savedHistory = historyRepository.save(history);
        return new GeneratedBackup(savedHistory, bytes, fileName);
    }

    public DbBackupHistory restoreFromSqlFile(MultipartFile file, boolean createSafetyBackup, String performedBy) {
        LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        String actor = hasText(performedBy) ? performedBy.trim() : "System Admin";

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(sqlFileRequiredMsg);
        }
        String originalName = extractBaseFilename(file.getOriginalFilename());
        if (!originalName.toLowerCase(Locale.ENGLISH).endsWith(".sql")) {
            throw new IllegalArgumentException(sqlFileInvalidMsg);
        }

        byte[] fileBytes;
        try {
            fileBytes = file.getBytes();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to read uploaded SQL file: " + ex.getMessage(), ex);
        }

        String sqlText = new String(fileBytes, StandardCharsets.UTF_8);
        List<String> statements = filterExecutableStatements(splitSqlStatements(sqlText));
        if (statements.isEmpty()) {
            throw new IllegalArgumentException(noStatementsMsg);
        }

        String storedFileName = "restore_" + now.format(FILE_TS_FORMAT) + "_" + originalName.replaceAll("[^a-zA-Z0-9._-]", "_");
        String storagePath = tryStoreBackupBytes(storedFileName, fileBytes);

        if (createSafetyBackup) {
            try {
                generateFullBackup(actor, OP_AUTO_BACKUP);
            } catch (SQLException | IOException ex) {
                log.warn("Pre-restore safety backup failed: {}", ex.getMessage());
            }
        }

        return executeRestoreTransaction(originalName, fileBytes.length, storagePath, statements, actor, now);
    }

    private DbBackupHistory executeRestoreTransaction(
            String fileName,
            long fileSizeBytes,
            String storagePath,
            List<String> statements,
            String actor,
            LocalDateTime now
    ) {
        int executed = 0;
        String currentSql = "";
        try (Connection conn = dataSource.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (Statement stmt = conn.createStatement()) {
                for (String query : statements) {
                    currentSql = query;
                    assertSafeRestoreStatement(query);
                    stmt.execute(query);
                    executed++;
                }
                conn.commit();
            } catch (IllegalArgumentException | SQLException ex) {
                try {
                    conn.rollback();
                } catch (SQLException rbEx) {
                    log.error("Rollback failed after restore error: {}", rbEx.getMessage());
                }
                String preview = currentSql.length() > 300 ? currentSql.substring(0, 300) + "..." : currentSql;
                String errDetail = "Statement #" + (executed + 1) + " failed: " + ex.getMessage() + " | SQL: " + preview;
                DbBackupHistory failedRecord = DbBackupHistory.builder()
                        .operationType(OP_UPLOAD)
                        .fileName(fileName)
                        .fileSizeBytes(fileSizeBytes)
                        .fileStoragePath(storagePath)
                        .statementsExecuted(executed)
                        .status(STATUS_FAILED)
                        .message("Database restore failed and was rolled back cleanly (0 partial changes).")
                        .errorDetails(errDetail)
                        .performedBy(actor)
                        .createdAt(now)
                        .build();
                historyRepository.save(failedRecord);
                throw new IllegalArgumentException(errDetail, ex);
            } finally {
                conn.setAutoCommit(originalAutoCommit);
            }
        } catch (SQLException ex) {
            throw new IllegalArgumentException("Database connection error during restore: " + ex.getMessage(), ex);
        }

        DbBackupHistory successRecord = DbBackupHistory.builder()
                .operationType(OP_UPLOAD)
                .fileName(fileName)
                .fileSizeBytes(fileSizeBytes)
                .fileStoragePath(storagePath)
                .statementsExecuted(executed)
                .status(STATUS_SUCCESS)
                .message(String.format(restoreSuccessMsg, executed))
                .performedBy(actor)
                .createdAt(now)
                .build();
        return historyRepository.save(successRecord);
    }

    public DbBackupHistory getHistoryById(Long id) {
        return historyRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException(historyNotFoundMsg));
    }

    public Resource loadBackupFile(Long historyId) throws IOException {
        DbBackupHistory history = getHistoryById(historyId);
        String storedPath = history.getFileStoragePath();
        if (!hasText(storedPath)) {
            throw new FileNotFoundException("No stored SQL file available for this history record.");
        }
        if (s3StorageService.isS3Reference(storedPath)) {
            return new InputStreamResource(s3StorageService.openObjectStream(s3StorageService.extractKey(storedPath)));
        }
        Path path = Paths.get(storedPath).normalize();
        Resource resource = new UrlResource(path.toUri());
        if (resource.exists() && resource.isReadable()) {
            return resource;
        }
        throw new FileNotFoundException("Stored backup file not found: " + history.getFileName());
    }

    public void deleteHistory(Long id) {
        DbBackupHistory history = getHistoryById(id);
        deleteStoredBackup(history.getFileStoragePath());
        historyRepository.delete(history);
    }

    private void assertSafeRestoreStatement(String sql) {
        String upper = sql.stripLeading().toUpperCase(Locale.ROOT);
        if (upper.startsWith("COPY ")
                || upper.startsWith("CREATE FUNCTION")
                || upper.startsWith("CREATE OR REPLACE FUNCTION")
                || upper.startsWith("CREATE PROCEDURE")
                || upper.startsWith("CREATE OR REPLACE PROCEDURE")
                || upper.startsWith("CREATE EXTENSION")
                || upper.startsWith("DO ")
                || upper.startsWith("DO$")
                || upper.startsWith("GRANT ")
                || upper.startsWith("REVOKE ")
                || upper.startsWith("CREATE ROLE")
                || upper.startsWith("ALTER ROLE")
                || upper.startsWith("DROP ROLE")
                || upper.startsWith("ALTER USER")
                || upper.startsWith("CREATE USER")
                || upper.startsWith("DROP USER")
                || upper.startsWith("DROP SCHEMA")
                || upper.startsWith("ALTER SYSTEM")
                || upper.startsWith("ALTER DATABASE")) {
            throw new IllegalArgumentException("Blocked disallowed SQL statement during restore.");
        }
    }

    private void appendHeader(StringBuilder sql, String actor, LocalDateTime now, int tableCount) {
        String safeActor = actor != null ? actor.replaceAll("[\\r\\n]", " ").trim() : "System";
        sql.append("-- ============================================================\n");
        sql.append("-- ").append(appName).append(" - Full PostgreSQL SQL Backup\n");
        sql.append("-- Schema: ").append(dbSchema).append("\n");
        sql.append("-- Generated At: ").append(now.format(DISPLAY_TS_FORMAT)).append("\n");
        sql.append("-- Generated By: ").append(safeActor).append("\n");
        sql.append("-- Tables Exported: ").append(tableCount).append("\n");
        sql.append("-- Note: Liquibase metadata and db_backup_history are preserved.\n");
        sql.append("-- ============================================================\n\n");
    }

    private String resolveBackupFilePrefix(String op) {
        if (OP_AUTO_BACKUP.equals(op)) {
            return "safety_backup_";
        }
        if (OP_SCHEDULED_BACKUP.equals(op)) {
            return "scheduled_backup_";
        }
        return "krs_backup_";
    }

    private String buildExportMessage(String op, int tableCount, long totalRows) {
        if (OP_AUTO_BACKUP.equals(op)) {
            return "Automatic pre-restore safety backup (" + tableCount + " tables, " + totalRows + " rows).";
        }
        if (OP_SCHEDULED_BACKUP.equals(op)) {
            if (s3StorageService.isEnabled()) {
                return String.format(schedulerRunSuccessMsg, tableCount, totalRows);
            }
            return String.format(schedulerRunLocalMsg, tableCount, totalRows);
        }
        if (s3StorageService.isEnabled()) {
            return "Stored full SQL backup in S3 and downloaded (" + tableCount + " tables, " + totalRows + " rows).";
        }
        return "Downloaded full SQL backup (" + tableCount + " tables, " + totalRows + " rows).";
    }

    private void recordFailedBackupHistory(
            String op,
            String fileName,
            long fileSizeBytes,
            int tableCount,
            long totalRows,
            int statementCount,
            String message,
            String errorDetails,
            String actor,
            LocalDateTime now
    ) {
        DbBackupHistory failed = DbBackupHistory.builder()
                .operationType(op)
                .fileName(fileName)
                .fileSizeBytes(fileSizeBytes)
                .tableCount(tableCount)
                .rowCount(totalRows)
                .statementsExecuted(statementCount)
                .status(STATUS_FAILED)
                .message(message)
                .errorDetails(errorDetails)
                .performedBy(actor)
                .createdAt(now)
                .build();
        historyRepository.save(failed);
    }

    private List<String> fetchApplicationTables(Connection conn) throws SQLException {
        List<String> tables = new ArrayList<>();
        String query = "SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = ? AND table_type = 'BASE TABLE' ORDER BY table_name";
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setString(1, dbSchema);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String name = rs.getString(1);
                    if (name != null && !EXCLUDED_TABLES.contains(name.toLowerCase(Locale.ENGLISH))) {
                        tables.add(name);
                    }
                }
            }
        }
        return tables;
    }

    private long countTableRows(Connection conn, String table) throws SQLException {
        String countSql = "SELECT COUNT(*) FROM " + qualifiedTable(table);
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(countSql)) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private List<ColumnMeta> fetchTableColumns(Connection conn, String table) throws SQLException {
        List<ColumnMeta> cols = new ArrayList<>();
        String query = "SELECT column_name, data_type, udt_name, character_maximum_length, "
                + "numeric_precision, numeric_scale, is_nullable, column_default "
                + "FROM information_schema.columns "
                + "WHERE table_schema = ? AND table_name = ? ORDER BY ordinal_position";
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setString(1, dbSchema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    cols.add(new ColumnMeta(
                            rs.getString("column_name"),
                            rs.getString("data_type"),
                            rs.getString("udt_name"),
                            (Integer) rs.getObject("character_maximum_length"),
                            (Integer) rs.getObject("numeric_precision"),
                            (Integer) rs.getObject("numeric_scale"),
                            "YES".equalsIgnoreCase(rs.getString("is_nullable")),
                            rs.getString("column_default")
                    ));
                }
            }
        }
        return cols;
    }

    private List<String> fetchPrimaryKeyColumns(Connection conn, String table) throws SQLException {
        List<Map.Entry<Short, String>> indexed = new ArrayList<>();
        DatabaseMetaData meta = conn.getMetaData();
        try (ResultSet rs = meta.getPrimaryKeys(null, dbSchema, table)) {
            while (rs.next()) {
                indexed.add(Map.entry(rs.getShort("KEY_SEQ"), rs.getString("COLUMN_NAME")));
            }
        }
        indexed.sort(Map.Entry.comparingByKey());
        List<String> pkCols = new ArrayList<>();
        for (Map.Entry<Short, String> entry : indexed) {
            pkCols.add(entry.getValue());
        }
        return pkCols;
    }

    private void appendCreateTableDdl(StringBuilder sql, String table, List<ColumnMeta> cols, List<String> pkCols) {
        sql.append("CREATE TABLE IF NOT EXISTS ").append(qualifiedTable(table)).append(" (\n");
        List<String> defs = new ArrayList<>();
        for (ColumnMeta col : cols) {
            StringBuilder line = new StringBuilder("    ").append(quoteIdent(col.name())).append(" ").append(resolvePgColumnType(col));
            if (col.defaultVal() != null && !col.defaultVal().contains("nextval(")) {
                line.append(" DEFAULT ").append(col.defaultVal());
            }
            if (!col.nullable()) {
                line.append(" NOT NULL");
            }
            defs.add(line.toString());
        }
        if (!pkCols.isEmpty()) {
            String pkJoined = pkCols.stream().map(this::quoteIdent).collect(Collectors.joining(", "));
            defs.add("    PRIMARY KEY (" + pkJoined + ")");
        }
        sql.append(String.join(",\n", defs)).append("\n);\n\n");
    }

    private String resolvePgColumnType(ColumnMeta col) {
        String dt = col.dataType() != null ? col.dataType().toLowerCase(Locale.ENGLISH) : "";
        if (col.defaultVal() != null && col.defaultVal().contains("nextval(")) {
            return "bigint".equals(dt) ? "BIGSERIAL" : "SERIAL";
        }
        if ("character varying".equals(dt)) {
            return col.charMaxLen() != null ? "VARCHAR(" + col.charMaxLen() + ")" : "VARCHAR";
        }
        if ("character".equals(dt)) {
            return col.charMaxLen() != null ? "CHAR(" + col.charMaxLen() + ")" : "CHAR";
        }
        if ("numeric".equals(dt) && col.numPrecision() != null) {
            int scale = col.numScale() != null ? col.numScale() : 0;
            return "NUMERIC(" + col.numPrecision() + ", " + scale + ")";
        }
        if ("array".equals(dt) && col.udtName() != null && col.udtName().startsWith("_")) {
            return col.udtName().substring(1).toUpperCase(Locale.ENGLISH) + "[]";
        }
        if ("user-defined".equals(dt) && col.udtName() != null) {
            return col.udtName();
        }
        return col.dataType() != null ? col.dataType().toUpperCase(Locale.ENGLISH) : "TEXT";
    }

    private long appendTableInserts(Connection conn, String table, StringBuilder sql) throws SQLException {
        long rowCount = 0L;
        String selectSql = "SELECT * FROM " + qualifiedTable(table);
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(selectSql)) {
            ResultSetMetaData meta = rs.getMetaData();
            int colCount = meta.getColumnCount();
            if (colCount == 0) {
                return 0L;
            }
            List<String> colNames = new ArrayList<>();
            for (int i = 1; i <= colCount; i++) {
                colNames.add(quoteIdent(meta.getColumnName(i)));
            }
            String colList = String.join(", ", colNames);
            String insertPrefix = "INSERT INTO " + qualifiedTable(table) + " (" + colList + ") VALUES (";

            while (rs.next()) {
                if (rowCount == 0) {
                    sql.append("-- Data for ").append(qualifiedTable(table)).append("\n");
                }
                sql.append(insertPrefix);
                for (int i = 1; i <= colCount; i++) {
                    if (i > 1) {
                        sql.append(", ");
                    }
                    sql.append(formatSqlLiteral(rs.getObject(i)));
                }
                sql.append(");\n");
                rowCount++;
            }
            if (rowCount > 0) {
                sql.append("\n");
            }
        }
        return rowCount;
    }

    private int appendTableConstraintsAndIndexes(
            Connection conn,
            String table,
            Set<String> createdTables,
            List<String> deferredForeignKeys,
            StringBuilder sql
    ) throws SQLException {
        int count = 0;
        List<String> immediateStatements = new ArrayList<>();

        // Constraints: UNIQUE ('u'), CHECK ('c'), FOREIGN KEY ('f')
        String constraintQuery = "SELECT con.conname, con.contype, pg_get_constraintdef(con.oid, true) AS condef, "
                + "ref_rel.relname AS ref_table "
                + "FROM pg_constraint con "
                + "JOIN pg_class rel ON rel.oid = con.conrelid "
                + "JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace "
                + "LEFT JOIN pg_class ref_rel ON ref_rel.oid = con.confrelid "
                + "WHERE nsp.nspname = ? AND rel.relname = ? AND con.contype IN ('u', 'c', 'f') "
                + "ORDER BY CASE con.contype WHEN 'u' THEN 1 WHEN 'c' THEN 2 ELSE 3 END, con.conname";

        try (PreparedStatement ps = conn.prepareStatement(constraintQuery)) {
            ps.setString(1, dbSchema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String conName = rs.getString("conname");
                    String conType = rs.getString("contype");
                    String conDef = rs.getString("condef");
                    String refTable = rs.getString("ref_table");
                    String alterStmt = "ALTER TABLE " + qualifiedTable(table)
                            + " ADD CONSTRAINT " + quoteIdent(conName) + " " + conDef + ";";

                    if ("f".equals(conType) && refTable != null && !createdTables.contains(refTable)) {
                        deferredForeignKeys.add(alterStmt);
                    } else {
                        immediateStatements.add(alterStmt);
                    }
                }
            }
        }

        // Non-constraint Indexes (exclude indexes backing PK / UNIQUE constraints)
        String indexQuery = "SELECT pg_get_indexdef(idx.indexrelid) AS index_def "
                + "FROM pg_index idx "
                + "JOIN pg_class t ON t.oid = idx.indrelid "
                + "JOIN pg_class i ON i.oid = idx.indexrelid "
                + "JOIN pg_namespace n ON n.oid = t.relnamespace "
                + "LEFT JOIN pg_constraint con ON con.conindid = idx.indexrelid "
                + "WHERE n.nspname = ? AND t.relname = ? AND con.oid IS NULL "
                + "ORDER BY i.relname";

        try (PreparedStatement ps = conn.prepareStatement(indexQuery)) {
            ps.setString(1, dbSchema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String rawDef = rs.getString("index_def");
                    if (rawDef != null && !rawDef.isBlank()) {
                        immediateStatements.add(ensureCreateIndexIfNotExists(rawDef) + ";");
                    }
                }
            }
        }

        if (!immediateStatements.isEmpty()) {
            sql.append("-- 2. Constraints & Indexes\n");
            for (String stmt : immediateStatements) {
                sql.append(stmt).append("\n");
                count++;
            }
            sql.append("\n");
        }
        return count;
    }

    private String ensureCreateIndexIfNotExists(String indexDef) {
        String trimmed = indexDef.trim();
        if (trimmed.toUpperCase(Locale.ENGLISH).startsWith("CREATE UNIQUE INDEX IF NOT EXISTS ")
                || trimmed.toUpperCase(Locale.ENGLISH).startsWith("CREATE INDEX IF NOT EXISTS ")) {
            return trimmed;
        }
        if (trimmed.toUpperCase(Locale.ENGLISH).startsWith("CREATE UNIQUE INDEX ")) {
            return "CREATE UNIQUE INDEX IF NOT EXISTS " + trimmed.substring("CREATE UNIQUE INDEX ".length());
        }
        if (trimmed.toUpperCase(Locale.ENGLISH).startsWith("CREATE INDEX ")) {
            return "CREATE INDEX IF NOT EXISTS " + trimmed.substring("CREATE INDEX ".length());
        }
        return trimmed;
    }

    private int appendSequenceResets(Connection conn, List<String> orderedTables, StringBuilder sql) throws SQLException {
        int count = 0;
        String query = "SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = ? AND table_name = ? AND column_default LIKE 'nextval(%'";
        for (String table : orderedTables) {
            try (PreparedStatement ps = conn.prepareStatement(query)) {
                ps.setString(1, dbSchema);
                ps.setString(2, table);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String col = rs.getString(1);
                        String qualified = qualifiedTable(table);
                        String quotedCol = quoteIdent(col);
                        sql.append("SELECT setval(pg_get_serial_sequence('")
                                .append(qualified.replace("'", "''")).append("', '")
                                .append(col.replace("'", "''")).append("'), COALESCE((SELECT MAX(")
                                .append(quotedCol).append(") FROM ").append(qualified)
                                .append("), 1), (SELECT COUNT(*) > 0 FROM ").append(qualified).append("));\n");
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private List<String> sortTablesByForeignKeys(Connection conn, List<String> tables) throws SQLException {
        Set<String> tableSet = new HashSet<>(tables);
        Map<String, Set<String>> dependents = new HashMap<>();
        Map<String, Integer> inDegree = new HashMap<>();
        for (String t : tables) {
            dependents.put(t, new HashSet<>());
            inDegree.put(t, 0);
        }

        DatabaseMetaData meta = conn.getMetaData();
        for (String child : tables) {
            try (ResultSet rs = meta.getImportedKeys(null, dbSchema, child)) {
                while (rs.next()) {
                    String parent = rs.getString("PKTABLE_NAME");
                    if (parent != null && !parent.equals(child) && tableSet.contains(parent) && dependents.get(parent).add(child)) {
                        inDegree.put(child, inDegree.get(child) + 1);
                    }
                }
            }
        }

        Deque<String> queue = new ArrayDeque<>();
        for (String t : tables) {
            if (inDegree.get(t) == 0) {
                queue.add(t);
            }
        }

        List<String> ordered = new ArrayList<>();
        while (!queue.isEmpty()) {
            String current = queue.poll();
            ordered.add(current);
            for (String next : dependents.get(current)) {
                int updated = inDegree.get(next) - 1;
                inDegree.put(next, updated);
                if (updated == 0) {
                    queue.add(next);
                }
            }
        }

        // Append any cyclic tables at the end safely
        for (String t : tables) {
            if (!ordered.contains(t)) {
                ordered.add(t);
            }
        }
        return ordered;
    }

    private String formatSqlLiteral(Object value) throws SQLException {
        if (value == null) {
            return "NULL";
        }
        if (value instanceof Boolean b) {
            return b ? "TRUE" : "FALSE";
        }
        if (value instanceof BigDecimal bd) {
            return bd.toPlainString();
        }
        if (value instanceof Double d) {
            return (d.isNaN() || d.isInfinite()) ? "NULL" : String.valueOf(d);
        }
        if (value instanceof Float f) {
            return (f.isNaN() || f.isInfinite()) ? "NULL" : String.valueOf(f);
        }
        if (value instanceof Number n) {
            return n.toString();
        }
        if (value instanceof byte[] bytes) {
            return "decode('" + HexFormat.of().formatHex(bytes) + "', 'hex')";
        }
        if (value instanceof Array sqlArray) {
            return quoteString(sqlArray.toString());
        }
        return quoteString(value.toString());
    }

    private String quoteString(String str) {
        if (str.contains("\\") || str.contains("\n") || str.contains("\r")) {
            String escaped = str
                    .replace("\\", "\\\\")
                    .replace("'", "''")
                    .replace("\r", "\\r")
                    .replace("\n", "\\n");
            return "E'" + escaped + "'";
        }
        return "'" + str.replace("'", "''") + "'";
    }

    private String quoteIdent(String ident) {
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }

    private String qualifiedTable(String table) {
        return quoteIdent(dbSchema) + "." + quoteIdent(table);
    }

    private List<String> filterExecutableStatements(List<String> rawStatements) {
        List<String> executable = new ArrayList<>();
        for (String raw : rawStatements) {
            String trimmed = stripLeadingComments(raw).trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String upper = trimmed.toUpperCase(Locale.ENGLISH).replaceAll("\\s+", " ");
            if (TRANSACTION_CONTROL_KEYWORDS.contains(upper)) {
                continue;
            }
            executable.add(raw.trim());
        }
        return executable;
    }

    private String stripLeadingComments(String sql) {
        String s = sql;
        boolean stripped = true;
        while (stripped) {
            stripped = false;
            s = s.trim();
            if (s.startsWith("--")) {
                int nl = s.indexOf('\n');
                s = nl >= 0 ? s.substring(nl + 1) : "";
                stripped = true;
            } else if (s.startsWith("/*")) {
                int end = s.indexOf("*/");
                s = end >= 0 ? s.substring(end + 2) : "";
                stripped = true;
            }
        }
        return s;
    }

    List<String> splitSqlStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int len = sql.length();
        int idx = 0;

        while (idx < len) {
            char ch = sql.charAt(idx);
            char next = (idx + 1 < len) ? sql.charAt(idx + 1) : '\0';

            if (ch == '-' && next == '-') {
                idx = consumeLineComment(sql, idx, current);
            } else if (ch == '/' && next == '*') {
                idx = consumeBlockComment(sql, idx, current);
            } else if (ch == '\'') {
                idx = consumeSingleQuoted(sql, idx, isEscapeStringStart(sql, idx), current);
            } else if (ch == '"') {
                idx = consumeDoubleQuoted(sql, idx, current);
            } else if (ch == '$') {
                idx = consumeDollarQuoted(sql, idx, current);
            } else if (ch == ';') {
                String candidate = current.toString().trim();
                if (!candidate.isEmpty()) {
                    statements.add(candidate);
                }
                current.setLength(0);
                idx++;
            } else {
                current.append(ch);
                idx++;
            }
        }

        String trailing = current.toString().trim();
        if (!trailing.isEmpty()) {
            statements.add(trailing);
        }
        return statements;
    }

    private boolean isEscapeStringStart(String sql, int quoteIdx) {
        if (quoteIdx <= 0) {
            return false;
        }
        char prev = sql.charAt(quoteIdx - 1);
        if (prev != 'E' && prev != 'e') {
            return false;
        }
        if (quoteIdx == 1) {
            return true;
        }
        char beforeE = sql.charAt(quoteIdx - 2);
        return !Character.isLetterOrDigit(beforeE) && beforeE != '_' && beforeE != '$';
    }

    private int consumeLineComment(String sql, int start, StringBuilder out) {
        int i = start;
        while (i < sql.length() && sql.charAt(i) != '\n') {
            out.append(sql.charAt(i));
            i++;
        }
        if (i < sql.length()) {
            out.append('\n');
            i++;
        }
        return i;
    }

    private int consumeBlockComment(String sql, int start, StringBuilder out) {
        int end = sql.indexOf("*/", start + 2);
        if (end < 0) {
            out.append(sql, start, sql.length());
            return sql.length();
        }
        out.append(sql, start, end + 2);
        return end + 2;
    }

    private int consumeSingleQuoted(String sql, int start, boolean escapeMode, StringBuilder out) {
        out.append('\'');
        int i = start + 1;
        while (i < sql.length()) {
            char c = sql.charAt(i);
            out.append(c);
            if (escapeMode && c == '\\' && i + 1 < sql.length()) {
                i++;
                out.append(sql.charAt(i));
            } else if (c == '\'') {
                if (i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                    i++;
                    out.append('\'');
                } else {
                    return i + 1;
                }
            }
            i++;
        }
        return i;
    }

    private int consumeDoubleQuoted(String sql, int start, StringBuilder out) {
        out.append('"');
        int i = start + 1;
        while (i < sql.length()) {
            char c = sql.charAt(i);
            out.append(c);
            if (c == '"') {
                if (i + 1 < sql.length() && sql.charAt(i + 1) == '"') {
                    i++;
                    out.append('"');
                } else {
                    return i + 1;
                }
            }
            i++;
        }
        return i;
    }

    private int consumeDollarQuoted(String sql, int start, StringBuilder out) {
        int closeTag = sql.indexOf('$', start + 1);
        if (closeTag < 0) {
            out.append('$');
            return start + 1;
        }
        String tag = sql.substring(start, closeTag + 1);
        if (!tag.matches("^\\$[A-Za-z0-9_]*\\$$")) {
            out.append('$');
            return start + 1;
        }
        int end = sql.indexOf(tag, closeTag + 1);
        if (end < 0) {
            out.append(sql, start, sql.length());
            return sql.length();
        }
        out.append(sql, start, end + tag.length());
        return end + tag.length();
    }

    private String storeBackupBytes(String fileName, byte[] bytes, boolean strictWhenS3Enabled) throws IOException {
        if (s3StorageService.isEnabled()) {
            String key = s3StorageService.buildSafeKey(s3Prefix, fileName);
            try {
                return s3StorageService.uploadObject(key, new ByteArrayInputStream(bytes), bytes.length, "application/sql");
            } catch (IOException ex) {
                if (strictWhenS3Enabled) {
                    throw ex;
                }
                log.warn("Could not persist backup snapshot '{}' to S3: {}", fileName, ex.getMessage());
                return null;
            }
        }
        return tryWriteLocalBackup(fileName, bytes);
    }

    private String tryStoreBackupBytes(String fileName, byte[] bytes) {
        try {
            return storeBackupBytes(fileName, bytes, false);
        } catch (IOException ex) {
            log.warn("Could not persist backup snapshot '{}': {}", fileName, ex.getMessage());
            return null;
        }
    }

    private String tryWriteLocalBackup(String fileName, byte[] bytes) {
        try {
            Path dir = Paths.get(localDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path target = dir.resolve(fileName);
            Files.write(target, bytes);
            return target.toString();
        } catch (IOException ex) {
            log.warn("Could not persist backup snapshot '{}' locally: {}", fileName, ex.getMessage());
            return null;
        }
    }

    private void deleteStoredBackup(String storedPath) {
        if (!hasText(storedPath)) {
            return;
        }
        if (s3StorageService.isS3Reference(storedPath)) {
            s3StorageService.deleteObject(s3StorageService.extractKey(storedPath));
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(storedPath).normalize());
        } catch (IOException ignored) {
            // Keep history delete resilient if file is already missing on disk
        }
    }

    private String extractBaseFilename(String rawName) {
        if (!hasText(rawName)) {
            return "backup.sql";
        }
        String cleaned = StringUtils.cleanPath(rawName);
        int lastSlash = Math.max(cleaned.lastIndexOf('/'), cleaned.lastIndexOf('\\'));
        return lastSlash >= 0 ? cleaned.substring(lastSlash + 1) : cleaned;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
