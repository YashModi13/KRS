package com.krs.backend.services;

import com.krs.backend.models.DbBackupHistory;
import com.krs.backend.repositories.DbBackupHistoryRepository;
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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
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
    public static final String STATUS_SUCCESS = "SUCCESS";
    public static final String STATUS_FAILED = "FAILED";

    private static final Set<String> EXCLUDED_TABLES = Set.of(
            "databasechangelog",
            "databasechangeloglock",
            "db_backup_history"
    );

    private static final Set<String> TRANSACTION_CONTROL_KEYWORDS = Set.of(
            "BEGIN", "START TRANSACTION", "COMMIT", "END", "ROLLBACK"
    );

    private static final DateTimeFormatter FILE_TS_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final DateTimeFormatter DISPLAY_TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DataSource dataSource;
    private final DbBackupHistoryRepository historyRepository;
    private final S3StorageService s3StorageService;

    @Value("${app.name:KRS Construction}")
    private String appName;

    @Value("${app.db-backup.schema:krs_schema}")
    private String dbSchema;

    @Value("${app.db-backup.s3-prefix:db-backups}")
    private String s3Prefix;

    @Value("${app.db-backup.local-dir:uploads/db-backups}")
    private String localDir;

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

    public DbBackupService(
            DataSource dataSource,
            DbBackupHistoryRepository historyRepository,
            S3StorageService s3StorageService
    ) {
        this.dataSource = dataSource;
        this.historyRepository = historyRepository;
        this.s3StorageService = s3StorageService;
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

    public GeneratedBackup generateFullBackup(String performedBy, String operationType) throws SQLException {
        LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        String actor = hasText(performedBy) ? performedBy.trim() : "System Admin";
        String op = hasText(operationType) ? operationType.trim().toUpperCase(Locale.ENGLISH) : OP_DOWNLOAD;
        String filePrefix = OP_AUTO_BACKUP.equals(op) ? "safety_backup_" : "krs_backup_";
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
        String storagePath = tryStoreBackupBytes(fileName, bytes);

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
            } catch (SQLException ex) {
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
                    stmt.execute(query);
                    executed++;
                }
                conn.commit();
            } catch (SQLException ex) {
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

    private void appendHeader(StringBuilder sql, String actor, LocalDateTime now, int tableCount) {
        sql.append("-- ============================================================\n");
        sql.append("-- ").append(appName).append(" - Full PostgreSQL SQL Backup\n");
        sql.append("-- Schema: ").append(dbSchema).append("\n");
        sql.append("-- Generated At: ").append(now.format(DISPLAY_TS_FORMAT)).append("\n");
        sql.append("-- Generated By: ").append(actor).append("\n");
        sql.append("-- Tables Exported: ").append(tableCount).append("\n");
        sql.append("-- Note: Liquibase metadata and db_backup_history are preserved.\n");
        sql.append("-- ============================================================\n\n");
    }

    private String buildExportMessage(String op, int tableCount, long totalRows) {
        if (OP_AUTO_BACKUP.equals(op)) {
            return "Automatic pre-restore safety backup (" + tableCount + " tables, " + totalRows + " rows).";
        }
        return "Downloaded full SQL backup (" + tableCount + " tables, " + totalRows + " rows).";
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

    private String tryStoreBackupBytes(String fileName, byte[] bytes) {
        try {
            if (s3StorageService.isEnabled()) {
                String key = s3StorageService.buildSafeKey(s3Prefix, fileName);
                return s3StorageService.uploadObject(key, new ByteArrayInputStream(bytes), bytes.length, "application/sql");
            }
            Path dir = Paths.get(localDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path target = dir.resolve(fileName);
            Files.write(target, bytes);
            return target.toString();
        } catch (IOException ex) {
            log.warn("Could not persist backup snapshot '{}': {}", fileName, ex.getMessage());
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
