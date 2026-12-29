package com.krs.backend.controllers;

import com.krs.backend.models.Role;
import com.krs.backend.repositories.RoleRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping("/api/roles")
@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
public class RoleController {

    private static final String SUPER_ADMIN_ROLE = "SUPER_ADMIN";
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "name", "description", "isActive");

    private final RoleRepository roleRepository;

    @Value("${app.messages.rbac.super-admin-protected:SUPER_ADMIN retains full system access and cannot be restricted.}")
    private String superAdminProtectedMsg;

    public RoleController(RoleRepository roleRepository) {
        this.roleRepository = roleRepository;
    }

    @GetMapping
    @PreAuthorize("@rbac.canAny('ROLE_MANAGEMENT', 'VIEW', 'USER_MANAGEMENT', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllRoles(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) Boolean status,
            @RequestParam(required = false, defaultValue = "id") String sortBy,
            @RequestParam(required = false, defaultValue = "asc") String sortDir) {
        
        int safeLimit = Math.min(Math.max(1, limit), 200);
        int page = Math.max(0, offset) / safeLimit;
        String safeSortBy = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "id";

        Sort sort = Sort.by(
            sortDir.equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC,
            safeSortBy
        );
        
        Page<Role> rolePage = roleRepository.searchRoles(name, description, status, PageRequest.of(page, safeLimit, sort));
        
        Map<String, Object> response = new HashMap<>();
        response.put("data", rolePage.getContent());
        response.put("total", rolePage.getTotalElements());
        
        return ResponseEntity.ok(response);
    }

    @GetMapping("/check-name")
    @PreAuthorize("@rbac.canAny('ROLE_MANAGEMENT', 'CREATE', 'ROLE_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Boolean> checkNameExists(@RequestParam String name, @RequestParam(required = false) Long excludeId) {
        Optional<Role> roleOpt = roleRepository.findByNameIgnoreCase(name);
        boolean exists = roleOpt.isPresent() && (excludeId == null || !roleOpt.get().getId().equals(excludeId));
        return ResponseEntity.ok(exists);
    }
    
    @PostMapping
    @PreAuthorize("@rbac.can('ROLE_MANAGEMENT', 'CREATE')")
    public ResponseEntity<Object> createRole(@RequestBody Role role) {
        if (role == null || role.getName() == null || role.getName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Role name is required."));
        }
        String trimmed = role.getName().trim();
        String normalized = trimmed.toUpperCase().replaceFirst("^ROLE_", "");
        if (SUPER_ADMIN_ROLE.equals(normalized) || roleRepository.findByNameIgnoreCase(trimmed).isPresent()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Role already exists or name is reserved."));
        }
        role.setId(null);
        role.setName(trimmed);
        return ResponseEntity.ok(roleRepository.save(role));
    }
    
    @PutMapping("/{id}")
    @PreAuthorize("@rbac.can('ROLE_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Object> updateRole(@PathVariable Long id, @RequestBody Role roleDetails) {
        return roleRepository.findById(id).map(role -> {
            if (SUPER_ADMIN_ROLE.equalsIgnoreCase(role.getName())) {
                boolean renaming = roleDetails.getName() != null && !SUPER_ADMIN_ROLE.equalsIgnoreCase(roleDetails.getName().trim());
                boolean deactivating = Boolean.FALSE.equals(roleDetails.getIsActive());
                if (renaming || deactivating) {
                    return ResponseEntity.badRequest().body((Object) Map.of("message", superAdminProtectedMsg));
                }
            }
            if (roleDetails.getName() != null) {
                String trimmed = roleDetails.getName().trim();
                if (trimmed.isEmpty()) {
                    return ResponseEntity.badRequest().body((Object) Map.of("message", "Role name is required."));
                }
                String normalized = trimmed.toUpperCase().replaceFirst("^ROLE_", "");
                if (SUPER_ADMIN_ROLE.equals(normalized) && !SUPER_ADMIN_ROLE.equalsIgnoreCase(role.getName())) {
                    return ResponseEntity.badRequest().body((Object) Map.of("message", "Role name SUPER_ADMIN is reserved."));
                }
                Optional<Role> dup = roleRepository.findByNameIgnoreCase(trimmed);
                if (dup.isPresent() && !dup.get().getId().equals(id)) {
                    return ResponseEntity.badRequest().body((Object) Map.of("message", "Another role with this name already exists."));
                }
                role.setName(trimmed);
            }
            if (roleDetails.getDescription() != null) role.setDescription(roleDetails.getDescription());
            if (roleDetails.getIsActive() != null) role.setIsActive(roleDetails.getIsActive());
            return ResponseEntity.ok((Object) roleRepository.save(role));
        }).orElse(ResponseEntity.notFound().build());
    }
}
