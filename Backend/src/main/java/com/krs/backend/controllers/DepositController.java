package com.krs.backend.controllers;

import com.krs.backend.services.DepositService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/deposits")
public class DepositController {

    private final DepositService depositService;

    public DepositController(DepositService depositService) {
        this.depositService = depositService;
    }

    @GetMapping
    @PreAuthorize("@rbac.can('DEPOSITS', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllDeposits(
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String depositType,
            @RequestParam(required = false) String status
    ) {
        return ResponseEntity.ok(depositService.getAllDeposits(projectId, depositType, status));
    }

    @GetMapping("/alerts")
    @PreAuthorize("@rbac.canAny('DEPOSITS', 'VIEW', 'DASHBOARD', 'VIEW') or @rbac.can('PROJECTS', 'VIEW')")
    public ResponseEntity<List<Map<String, Object>>> getLiabilityAlerts() {
        return ResponseEntity.ok(depositService.getActiveLiabilityAlerts());
    }

    @PutMapping("/project/{projectId}")
    @PreAuthorize("@rbac.can('DEPOSITS', 'EDIT')")
    public ResponseEntity<Object> updateDeposit(
            @PathVariable Long projectId,
            @RequestBody Map<String, Object> payload
    ) {
        try {
            return ResponseEntity.ok(depositService.updateDeposit(projectId, payload));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
