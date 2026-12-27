package com.krs.backend.controllers;

import com.krs.backend.models.NewTender;
import com.krs.backend.services.NewTenderService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/new-tenders")
public class NewTenderController {

    private final NewTenderService newTenderService;

    public NewTenderController(NewTenderService newTenderService) {
        this.newTenderService = newTenderService;
    }

    @GetMapping
    @PreAuthorize("@rbac.can('NEW_TENDERS', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllNewTenders() {
        return ResponseEntity.ok(newTenderService.getAllWithSummary());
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
