package com.krs.backend.controllers;

import com.krs.backend.models.NewTender;
import com.krs.backend.services.NewTenderExcelService;
import com.krs.backend.services.NewTenderService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/new-tenders")
public class NewTenderController {

    private static final String EXCEL_MEDIA_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final NewTenderService newTenderService;
    private final NewTenderExcelService newTenderExcelService;

    public NewTenderController(NewTenderService newTenderService, NewTenderExcelService newTenderExcelService) {
        this.newTenderService = newTenderService;
        this.newTenderExcelService = newTenderExcelService;
    }

    @GetMapping
    @PreAuthorize("@rbac.can('NEW_TENDERS', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllNewTenders() {
        return ResponseEntity.ok(newTenderService.getAllWithSummary());
    }

    @GetMapping("/submission-reminders")
    @PreAuthorize("@rbac.canAny('NEW_TENDERS', 'VIEW', 'DASHBOARD', 'VIEW')")
    public ResponseEntity<List<Map<String, Object>>> getSubmissionReminders(
            @RequestParam(defaultValue = "false") boolean includeAll) {
        return ResponseEntity.ok(newTenderService.getSubmissionReminders(includeAll));
    }

    @GetMapping("/export")
    @PreAuthorize("@rbac.canAny('NEW_TENDERS', 'EXPORT', 'NEW_TENDERS', 'VIEW')")
    public ResponseEntity<Resource> exportTenders(
            @RequestParam(required = false) String resultFilter,
            @RequestParam(required = false) String emdFilter,
            @RequestParam(required = false) String search) {
        try {
            byte[] bytes = newTenderExcelService.exportFilteredTenders(resultFilter, emdFilter, search);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(EXCEL_MEDIA_TYPE))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"New_Tenders_Export.xlsx\"")
                    .body(new ByteArrayResource(bytes));
        } catch (IOException ex) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/template")
    @PreAuthorize("@rbac.canAny('NEW_TENDERS', 'UPLOAD', 'NEW_TENDERS', 'VIEW')")
    public ResponseEntity<Resource> downloadTemplate() {
        try {
            byte[] bytes = newTenderExcelService.generateSampleTemplate();
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(EXCEL_MEDIA_TYPE))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"New_Tenders_Sample_Template.xlsx\"")
                    .body(new ByteArrayResource(bytes));
        } catch (IOException ex) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping("/import/preview")
    @PreAuthorize("@rbac.can('NEW_TENDERS', 'UPLOAD')")
    public ResponseEntity<Object> previewImport(@RequestParam("file") MultipartFile file) {
        try {
            return ResponseEntity.ok(newTenderExcelService.previewImport(file));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        } catch (IOException ex) {
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to read Excel file: " + ex.getMessage()));
        }
    }

    @PostMapping("/import/confirm")
    @PreAuthorize("@rbac.can('NEW_TENDERS', 'UPLOAD')")
    public ResponseEntity<Object> confirmImport(@RequestBody List<NewTender> rows) {
        return ResponseEntity.ok(newTenderExcelService.confirmImport(rows));
    }

    @PostMapping
    @PreAuthorize("@rbac.can('NEW_TENDERS', 'CREATE')")
    public ResponseEntity<Object> createNewTender(@RequestBody NewTender tender) {
        try {
            return ResponseEntity.ok(newTenderService.createTender(tender));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/{id}")
    @PreAuthorize("@rbac.can('NEW_TENDERS', 'EDIT')")
    public ResponseEntity<Object> updateNewTender(@PathVariable Long id, @RequestBody NewTender tender) {
        try {
            return ResponseEntity.ok(newTenderService.updateTender(id, tender));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/{id}/award")
    @PreAuthorize("@rbac.can('NEW_TENDERS', 'EDIT')")
    public ResponseEntity<Object> awardTender(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(newTenderService.awardAndMoveToProject(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/project/{projectId}/rollback-preview")
    @PreAuthorize("@rbac.can('PROJECTS', 'EDIT') and @rbac.can('NEW_TENDERS', 'EDIT')")
    public ResponseEntity<Object> getRollbackPreview(@PathVariable Long projectId) {
        try {
            return ResponseEntity.ok(newTenderService.getRollbackPreview(projectId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/project/{projectId}/rollback")
    @PreAuthorize("@rbac.can('PROJECTS', 'EDIT') and @rbac.can('NEW_TENDERS', 'EDIT')")
    public ResponseEntity<Object> rollbackProjectToNewTender(@PathVariable Long projectId) {
        try {
            return ResponseEntity.ok(newTenderService.rollbackProjectToNewTender(projectId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@rbac.can('NEW_TENDERS', 'DELETE')")
    public ResponseEntity<Object> deleteNewTender(@PathVariable Long id) {
        try {
            newTenderService.deleteTender(id);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
