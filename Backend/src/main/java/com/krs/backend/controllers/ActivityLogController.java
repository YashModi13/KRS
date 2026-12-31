package com.krs.backend.controllers;

import com.krs.backend.services.ActivityLogService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

/**
 * Strictly read-only Activity Log API — only Admin / Super Admin may view.
 * No create, edit, or delete endpoints are exposed so the audit trail is immutable.
 */
@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/admin/activity-logs")
public class ActivityLogController {

    private final ActivityLogService activityLogService;

    public ActivityLogController(ActivityLogService activityLogService) {
        this.activityLogService = activityLogService;
    }

    @GetMapping
    @PreAuthorize("@rbac.can('ACTIVITY_LOG', 'VIEW')")
    public ResponseEntity<Map<String, Object>> searchActivityLogs(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return ResponseEntity.ok(activityLogService.searchLogs(
                fromDate, toDate, username, module, action, projectId, search, page, size
        ));
    }

    @GetMapping("/filters")
    @PreAuthorize("@rbac.can('ACTIVITY_LOG', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getFilterOptions() {
        return ResponseEntity.ok(activityLogService.getFilterOptions());
    }
}
