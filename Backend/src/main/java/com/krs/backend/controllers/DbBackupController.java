package com.krs.backend.controllers;

import com.krs.backend.models.DbBackupConfig;
import com.krs.backend.models.DbBackupHistory;
import com.krs.backend.services.DbBackupService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.Principal;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/admin/db-backup")
public class DbBackupController {

    private final DbBackupService dbBackupService;

    @Value("${app.messages.db-backup.config-saved:Backup scheduler configuration saved successfully.}")
    private String configSavedMsg;

    public DbBackupController(DbBackupService dbBackupService) {
        this.dbBackupService = dbBackupService;
    }

    @GetMapping("/summary")
    @PreAuthorize("@rbac.can('DB_BACKUP', 'VIEW')")
    public ResponseEntity<Object> getDatabaseSummary() {
        try {
            return ResponseEntity.ok(dbBackupService.getDatabaseSummary());
        } catch (SQLException ex) {
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to read database summary: " + ex.getMessage()));
        }
    }

    @GetMapping("/history")
    @PreAuthorize("@rbac.can('DB_BACKUP', 'VIEW')")
    public ResponseEntity<List<DbBackupHistory>> getHistory() {
        return ResponseEntity.ok(dbBackupService.getHistory());
    }

    @GetMapping("/config")
    @PreAuthorize("@rbac.can('DB_BACKUP', 'VIEW')")
    public ResponseEntity<DbBackupConfig> getConfig() {
        return ResponseEntity.ok(dbBackupService.getConfig());
    }

    @PutMapping("/config")
    @PreAuthorize("@rbac.can('DB_BACKUP', 'EDIT')")
    public ResponseEntity<Object> updateConfig(@RequestBody DbBackupConfig config, Principal principal) {
        String actor = principal != null ? principal.getName() : "System Admin";
        try {
            DbBackupConfig saved = dbBackupService.updateConfig(config, actor);
            return ResponseEntity.ok(Map.of("config", saved, "message", configSavedMsg));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage(), "error", ex.getMessage()));
        }
    }

    @PostMapping("/run-scheduled-now")
    @PreAuthorize("@rbac.canAny('DB_BACKUP', 'EXPORT', 'DB_BACKUP', 'EDIT')")
    public ResponseEntity<Object> runScheduledNow(Principal principal) {
        String actor = principal != null ? principal.getName() : "System Admin";
        try {
            DbBackupHistory history = dbBackupService.runScheduledBackupNow(actor);
            return ResponseEntity.ok(history);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.internalServerError().body(Map.of("message", ex.getMessage(), "error", ex.getMessage()));
        }
    }

    private String sanitizeHeaderFilename(String name) {
        String base = (name != null && !name.isBlank()) ? name : "krs_backup.sql";
        return base.replaceAll("[\\r\\n\"\\\\]", "_");
    }

    @GetMapping("/download")
    @PreAuthorize("@rbac.can('DB_BACKUP', 'EXPORT')")
    public ResponseEntity<Object> downloadFullBackup(Principal principal) {
        String actor = principal != null ? principal.getName() : "System Admin";
        try {
            DbBackupService.GeneratedBackup backup = dbBackupService.generateFullBackup(actor, DbBackupService.OP_DOWNLOAD);
            ByteArrayResource resource = new ByteArrayResource(backup.bytes());
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/sql"))
                    .contentLength(backup.bytes().length)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + sanitizeHeaderFilename(backup.fileName()) + "\"")
                    .body(resource);
        } catch (SQLException | IOException ex) {
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to generate database backup."));
        }
    }

    @GetMapping("/history/{id}/download")
    @PreAuthorize("@rbac.can('DB_BACKUP', 'EXPORT')")
    public ResponseEntity<Resource> downloadStoredBackup(@PathVariable Long id) {
        try {
            DbBackupHistory history = dbBackupService.getHistoryById(id);
            Resource resource = dbBackupService.loadBackupFile(id);
            String safeName = sanitizeHeaderFilename(history.getFileName());
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/sql"))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
                    .body(resource);
        } catch (IOException | IllegalArgumentException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/restore")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> restoreBackup(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "createSafetyBackup", defaultValue = "true") boolean createSafetyBackup,
            Principal principal) {
        String actor = principal != null ? principal.getName() : "System Admin";
        try {
            DbBackupHistory result = dbBackupService.restoreFromSqlFile(file, createSafetyBackup, actor);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage(), "error", ex.getMessage()));
        }
    }

    @DeleteMapping("/history/{id}")
    @PreAuthorize("@rbac.can('DB_BACKUP', 'DELETE')")
    public ResponseEntity<Object> deleteHistory(@PathVariable Long id) {
        try {
            dbBackupService.deleteHistory(id);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.notFound().build();
        }
    }
}
