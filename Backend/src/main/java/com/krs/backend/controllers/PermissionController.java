package com.krs.backend.controllers;

import com.krs.backend.dto.PermissionDTO;
import com.krs.backend.services.PermissionService;
import com.krs.backend.websocket.RealtimeEventInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/permissions")
@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
public class PermissionController {

    private final PermissionService permissionService;

    public PermissionController(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    @GetMapping("/me")
    public ResponseEntity<List<PermissionDTO>> getMyPermissions(Principal principal) {
        if (principal == null || principal.getName() == null) {
            return ResponseEntity.ok(Collections.emptyList());
        }
        return ResponseEntity.ok(permissionService.getCurrentUserPermissions(principal.getName()));
    }

    @GetMapping("/user/{userId}")
    @PreAuthorize("@rbac.canViewUserPermissions(#userId)")
    public ResponseEntity<List<PermissionDTO>> getUserPermissions(@PathVariable Long userId) {
        return ResponseEntity.ok(permissionService.getUserPermissions(userId));
    }

    @GetMapping("/roles/summary")
    @PreAuthorize("@rbac.can('ROLE_MANAGEMENT', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllRolesPermissionSummary() {
        return ResponseEntity.ok(permissionService.getAllRolesPermissionSummary());
    }

    @GetMapping("/roles/matrix")
    @PreAuthorize("@rbac.can('ROLE_MANAGEMENT', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllRolesPermissionMatrix() {
        return ResponseEntity.ok(permissionService.getAllRolesPermissionMatrix());
    }

    private String extractIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        return (ip != null && !ip.isBlank()) ? ip : request.getRemoteAddr();
    }

    @PutMapping("/roles/matrix")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> saveAllRolesPermissionMatrix(
            @RequestBody Map<String, List<Long>> rolePermissions,
            Principal principal,
            HttpServletRequest request
    ) {
        request.setAttribute(RealtimeEventInterceptor.ATTR_SKIP_HIERARCHY_NOTIF, Boolean.TRUE);
        String actor = principal != null ? principal.getName() : "System";
        try {
            return ResponseEntity.ok(permissionService.saveAllRolesPermissionMatrix(
                    rolePermissions, actor, request.getHeader("User-Agent"), extractIp(request)
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/role/{roleId}/matrix")
    @PreAuthorize("@rbac.can('ROLE_MANAGEMENT', 'VIEW')")
    public ResponseEntity<Object> getRolePermissionMatrix(@PathVariable Long roleId) {
        try {
            return ResponseEntity.ok(permissionService.getPermissionMatrixForRole(roleId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/role/{roleId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> updateRolePermissions(
            @PathVariable Long roleId,
            @RequestBody List<Long> grantedPageActionIds,
            Principal principal,
            HttpServletRequest request
    ) {
        request.setAttribute(RealtimeEventInterceptor.ATTR_SKIP_HIERARCHY_NOTIF, Boolean.TRUE);
        String actor = principal != null ? principal.getName() : "System";
        try {
            return ResponseEntity.ok(permissionService.saveRolePermissions(
                    roleId, grantedPageActionIds, actor, request.getHeader("User-Agent"), extractIp(request)
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/user/{userId}/matrix")
    @PreAuthorize("@rbac.can('USER_MANAGEMENT', 'VIEW')")
    public ResponseEntity<Object> getUserPermissionMatrix(@PathVariable Long userId) {
        try {
            return ResponseEntity.ok(permissionService.getPermissionMatrixForUser(userId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/user/{userId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> updateUserPermissions(
            @PathVariable Long userId,
            @RequestBody List<Map<String, Object>> overrides,
            Principal principal,
            HttpServletRequest request
    ) {
        request.setAttribute(RealtimeEventInterceptor.ATTR_SKIP_HIERARCHY_NOTIF, Boolean.TRUE);
        String actor = principal != null ? principal.getName() : "System";
        try {
            return ResponseEntity.ok(permissionService.saveUserOverrides(
                    userId, overrides, actor, request.getHeader("User-Agent"), extractIp(request)
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
