package com.krs.backend.controllers;

import com.krs.backend.models.DepartmentRabFdrRule;
import com.krs.backend.services.RabFdrService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/rab-fdrs")
public class RabFdrController {

    private final RabFdrService rabFdrService;

    public RabFdrController(RabFdrService rabFdrService) {
        this.rabFdrService = rabFdrService;
    }

    @GetMapping
    @PreAuthorize("@rbac.canAny('RA_BILLS', 'VIEW', 'DEPOSITS', 'VIEW') or @rbac.can('DASHBOARD', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllRabFdrs(@RequestParam(required = false) Long projectId) {
        return ResponseEntity.ok(rabFdrService.getAllWithSummary(projectId));
    }

    @PostMapping
    @PreAuthorize("@rbac.canAny('RA_BILLS', 'CREATE', 'DEPOSITS', 'EDIT')")
    public ResponseEntity<Object> createRabFdr(@RequestBody Map<String, Object> payload) {
        try {
            return ResponseEntity.ok(rabFdrService.create(payload));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PutMapping("/{id}")
    @PreAuthorize("@rbac.canAny('RA_BILLS', 'EDIT', 'DEPOSITS', 'EDIT')")
    public ResponseEntity<Object> updateRabFdr(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        try {
            return ResponseEntity.ok(rabFdrService.update(id, payload, true));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@rbac.canAny('RA_BILLS', 'DELETE', 'DEPOSITS', 'EDIT')")
    public ResponseEntity<Object> deleteRabFdr(@PathVariable Long id) {
        try {
            rabFdrService.delete(id);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @GetMapping("/rules")
    @PreAuthorize("@rbac.canAny('SETTINGS', 'VIEW', 'RA_BILLS', 'VIEW') or @rbac.can('DEPOSITS', 'VIEW')")
    public ResponseEntity<List<DepartmentRabFdrRule>> getDepartmentRules() {
        return ResponseEntity.ok(rabFdrService.getAllRules());
    }

    @PostMapping("/rules")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT')")
    public ResponseEntity<Object> saveDepartmentRule(@RequestBody DepartmentRabFdrRule rule) {
        try {
            return ResponseEntity.ok(rabFdrService.saveRule(rule, currentActor()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @DeleteMapping("/rules/{id}")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT')")
    public ResponseEntity<Object> deleteDepartmentRule(@PathVariable Long id) {
        rabFdrService.deleteRule(id);
        return ResponseEntity.ok(Map.of("success", true));
    }

    private String currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getName() != null ? auth.getName() : "System";
    }
}
