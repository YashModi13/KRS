package com.krs.backend.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krs.backend.dto.PermissionDTO;
import com.krs.backend.models.PageActionMapping;
import com.krs.backend.models.Role;
import com.krs.backend.models.RolePageActionMapping;
import com.krs.backend.models.User;
import com.krs.backend.models.UserPageActionMapping;
import com.krs.backend.repositories.PageActionMappingRepository;
import com.krs.backend.repositories.RolePageActionMappingRepository;
import com.krs.backend.repositories.RoleRepository;
import com.krs.backend.repositories.UserPageActionMappingRepository;
import com.krs.backend.repositories.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class PermissionService {

    private static final String SUPER_ADMIN_ROLE = "SUPER_ADMIN";
    private static final String SOURCE_ROLE = "ROLE";
    private static final String SOURCE_SUPER_ADMIN = "SUPER_ADMIN";
    private static final String SOURCE_USER_ALLOW = "USER_ALLOW";
    private static final String SOURCE_USER_DENY = "USER_DENY";
    private static final String SOURCE_NONE = "NONE";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PageActionMappingRepository pageActionRepo;
    private final RolePageActionMappingRepository roleActionRepo;
    private final UserPageActionMappingRepository userActionRepo;
    private final ActivityLogService activityLogService;

    @Value("${app.messages.rbac.role-not-found:Role not found.}")
    private String roleNotFoundMsg;

    @Value("${app.messages.rbac.user-not-found:User not found.}")
    private String userNotFoundMsg;

    @Value("${app.messages.rbac.super-admin-protected:SUPER_ADMIN retains full system access and cannot be restricted.}")
    private String superAdminProtectedMsg;

    public PermissionService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PageActionMappingRepository pageActionRepo,
            RolePageActionMappingRepository roleActionRepo,
            UserPageActionMappingRepository userActionRepo,
            ActivityLogService activityLogService
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.pageActionRepo = pageActionRepo;
        this.roleActionRepo = roleActionRepo;
        this.userActionRepo = userActionRepo;
        this.activityLogService = activityLogService;
    }

    @Transactional(readOnly = true)
    public List<PermissionDTO> getUserPermissions(Long userId) {
        if (userId == null) {
            return new ArrayList<>();
        }
        Optional<User> userOpt = userRepository.findById(userId);
        if (userOpt.isEmpty()) {
            return new ArrayList<>();
        }
        return buildUserPermissionsInternal(userOpt.get());
    }

    @Transactional(readOnly = true)
    public List<PermissionDTO> getCurrentUserPermissions(String username) {
        if (username == null || username.isBlank()) {
            return new ArrayList<>();
        }
        User user = userRepository.findUserByUsername(username);
        if (user == null) {
            return new ArrayList<>();
        }
        return buildUserPermissionsInternal(user);
    }

    @Transactional(readOnly = true)
    public boolean hasPermission(String username, String pageName, String actionName) {
        if (username == null || username.isBlank() || pageName == null || actionName == null) {
            return false;
        }
        User user = userRepository.findUserByUsername(username);
        if (user == null || Boolean.FALSE.equals(user.getIsActive())) {
            return false;
        }
        if (isSuperAdmin(user)) {
            return true;
        }
        List<PermissionDTO> permissions = buildUserPermissionsInternal(user);
        for (PermissionDTO dto : permissions) {
            boolean pageMatches = pageName.equalsIgnoreCase(dto.getPageName());
            boolean actionMatches = actionName.equalsIgnoreCase(dto.getActionName());
            if (pageMatches && actionMatches) {
                return Boolean.TRUE.equals(dto.getIsAllowed());
            }
        }
        return false;
    }

    @Transactional(readOnly = true)
    public boolean isSameUser(String username, Long userId) {
        if (username == null || userId == null) {
            return false;
        }
        User user = userRepository.findUserByUsername(username);
        return user != null && userId.equals(user.getId());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAllRolesPermissionSummary() {
        List<PageActionMapping> activeMappings = getSortedActiveMappings();
        Set<String> allPages = new HashSet<>();
        for (PageActionMapping pam : activeMappings) {
            allPages.add(pam.getPage().getPageName());
        }

        List<Role> roles = roleRepository.findAll();
        roles.sort(Comparator.comparing(r -> r.getName() == null ? "" : r.getName(), String.CASE_INSENSITIVE_ORDER));

        List<Map<String, Object>> roleSummaries = new ArrayList<>();
        for (Role role : roles) {
            roleSummaries.add(buildSingleRoleSummary(role, activeMappings, allPages.size()));
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("totalPermissions", activeMappings.size());
        response.put("totalPages", allPages.size());
        response.put("roles", roleSummaries);
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAllRolesPermissionMatrix() {
        return getAllRolesPermissionMatrixInternal();
    }

    @Transactional
    public Map<String, Object> saveAllRolesPermissionMatrix(Map<String, List<Long>> rolePermissions) {
        return saveAllRolesPermissionMatrix(rolePermissions, "System", null, null);
    }

    @Transactional
    public Map<String, Object> saveAllRolesPermissionMatrix(
            Map<String, List<Long>> rolePermissions,
            String actor,
            String userAgent,
            String ipAddress
    ) {
        if (rolePermissions != null) {
            List<PageActionMapping> activeMappings = pageActionRepo.findByIsActiveTrue();
            for (Map.Entry<String, List<Long>> entry : rolePermissions.entrySet()) {
                applyBulkRolePermissions(entry.getKey(), entry.getValue(), activeMappings, actor, userAgent, ipAddress);
            }
        }
        return getAllRolesPermissionMatrixInternal();
    }

    private Map<String, Object> buildSingleRoleSummary(
            Role role,
            List<PageActionMapping> activeMappings,
            int totalPageCount
    ) {
        boolean protectedRole = isSuperAdminRole(role);
        Set<Long> grantedIds = collectRoleGrantedIds(role.getId());
        int grantedCount = 0;
        List<String> viewPages = new ArrayList<>();

        for (PageActionMapping pam : activeMappings) {
            boolean allowed = protectedRole || grantedIds.contains(pam.getId());
            if (!allowed) {
                continue;
            }
            grantedCount++;
            String actionName = pam.getAction().getActionName();
            String pageName = pam.getPage().getPageName();
            if ("VIEW".equalsIgnoreCase(actionName) && !viewPages.contains(pageName)) {
                viewPages.add(pageName);
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("roleId", role.getId());
        summary.put("roleName", role.getName());
        summary.put("isProtected", protectedRole);
        summary.put("grantedCount", grantedCount);
        summary.put("totalCount", activeMappings.size());
        summary.put("pageCount", viewPages.size());
        summary.put("totalPages", totalPageCount);
        summary.put("pages", viewPages);
        return summary;
    }

    private Map<String, Object> buildAllRolesMatrixRow(
            PageActionMapping pam,
            List<Role> roles,
            Map<Long, Set<Long>> grantedByRole
    ) {
        Map<String, Boolean> roleAccess = new LinkedHashMap<>();
        for (Role role : roles) {
            boolean allowed = isSuperAdminRole(role)
                    || grantedByRole.getOrDefault(role.getId(), Set.of()).contains(pam.getId());
            roleAccess.put(String.valueOf(role.getId()), allowed);
        }

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("pageActionId", pam.getId());
        row.put("pageName", pam.getPage().getPageName());
        row.put("routeUrl", pam.getPage().getRouteUrl());
        row.put("actionName", pam.getAction().getActionName());
        row.put("roleAccess", roleAccess);
        return row;
    }

    private void applyBulkRolePermissions(
            String rawRoleId,
            List<Long> grantedPageActionIds,
            List<PageActionMapping> activeMappings,
            String actor,
            String userAgent,
            String ipAddress
    ) {
        Long roleId;
        try {
            roleId = Long.parseLong(rawRoleId);
        } catch (NumberFormatException ignored) {
            // Skip invalid non-numeric role keys in bulk matrix payload
            return;
        }
        Optional<Role> roleOpt = roleRepository.findById(roleId);
        if (roleOpt.isEmpty() || isSuperAdminRole(roleOpt.get())) {
            return;
        }
        Role role = roleOpt.get();
        Set<Long> beforeIds = collectRoleGrantedIds(role.getId());
        Set<Long> grantedSet = grantedPageActionIds == null
                ? new HashSet<>()
                : new HashSet<>(grantedPageActionIds);
        List<Map<String, String>> diffs = new ArrayList<>();
        for (PageActionMapping pam : activeMappings) {
            boolean wasAllowed = beforeIds.contains(pam.getId());
            boolean shouldGrant = grantedSet.contains(pam.getId());
            upsertRoleMapping(role, pam, shouldGrant);
            if (wasAllowed != shouldGrant) {
                diffs.add(buildDiffField(
                        formatMappingKey(pam),
                        formatMappingLabel(pam),
                        wasAllowed ? "Allowed" : "Denied",
                        shouldGrant ? "Allowed" : "Denied"
                ));
            }
        }
        if (!diffs.isEmpty()) {
            recordPermissionAudit(
                    actor,
                    String.valueOf(role.getId()),
                    "Role: " + role.getName(),
                    actor + " updated permissions for role " + role.getName() + " (" + diffs.size() + " change" + (diffs.size() == 1 ? "" : "s") + ")",
                    diffs,
                    "/admin/roles",
                    userAgent,
                    ipAddress
            );
        }
    }

    private Map<String, Object> getAllRolesPermissionMatrixInternal() {
        List<PageActionMapping> activeMappings = getSortedActiveMappings();
        List<Role> roles = roleRepository.findAll();
        roles.sort(Comparator.comparing(r -> r.getName() == null ? "" : r.getName(), String.CASE_INSENSITIVE_ORDER));

        Map<Long, Set<Long>> grantedByRole = new HashMap<>();
        List<Map<String, Object>> roleHeaders = new ArrayList<>();
        for (Role role : roles) {
            grantedByRole.put(role.getId(), collectRoleGrantedIds(role.getId()));
            Map<String, Object> header = new LinkedHashMap<>();
            header.put("roleId", role.getId());
            header.put("roleName", role.getName());
            header.put("isProtected", isSuperAdminRole(role));
            header.put("isActive", Boolean.TRUE.equals(role.getIsActive()));
            roleHeaders.add(header);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (PageActionMapping pam : activeMappings) {
            rows.add(buildAllRolesMatrixRow(pam, roles, grantedByRole));
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("roles", roleHeaders);
        response.put("permissions", rows);
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getPermissionMatrixForRole(Long roleId) {
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new IllegalArgumentException(roleNotFoundMsg));
        boolean protectedRole = isSuperAdminRole(role);
        Set<Long> grantedIds = collectRoleGrantedIds(role.getId());
        List<PageActionMapping> activeMappings = getSortedActiveMappings();

        List<Map<String, Object>> rows = new ArrayList<>();
        for (PageActionMapping pam : activeMappings) {
            boolean isAllowed = protectedRole || grantedIds.contains(pam.getId());
            rows.add(buildRoleMatrixRow(pam, isAllowed));
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("roleId", role.getId());
        response.put("roleName", role.getName());
        response.put("isProtected", protectedRole);
        response.put("permissions", rows);
        return response;
    }

    @Transactional
    public Map<String, Object> saveRolePermissions(Long roleId, List<Long> grantedPageActionIds) {
        return saveRolePermissions(roleId, grantedPageActionIds, "System", null, null);
    }

    @Transactional
    public Map<String, Object> saveRolePermissions(
            Long roleId,
            List<Long> grantedPageActionIds,
            String actor,
            String userAgent,
            String ipAddress
    ) {
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new IllegalArgumentException(roleNotFoundMsg));
        if (isSuperAdminRole(role)) {
            throw new IllegalArgumentException(superAdminProtectedMsg);
        }

        Set<Long> beforeIds = collectRoleGrantedIds(role.getId());
        Set<Long> grantedSet = grantedPageActionIds == null
                ? new HashSet<>()
                : new HashSet<>(grantedPageActionIds);

        List<PageActionMapping> activeMappings = pageActionRepo.findByIsActiveTrue();
        List<Map<String, String>> diffs = new ArrayList<>();
        for (PageActionMapping pam : activeMappings) {
            boolean wasAllowed = beforeIds.contains(pam.getId());
            boolean shouldGrant = grantedSet.contains(pam.getId());
            upsertRoleMapping(role, pam, shouldGrant);
            if (wasAllowed != shouldGrant) {
                diffs.add(buildDiffField(
                        formatMappingKey(pam),
                        formatMappingLabel(pam),
                        wasAllowed ? "Allowed" : "Denied",
                        shouldGrant ? "Allowed" : "Denied"
                ));
            }
        }
        if (!diffs.isEmpty()) {
            recordPermissionAudit(
                    actor,
                    String.valueOf(role.getId()),
                    "Role: " + role.getName(),
                    actor + " updated permissions for role " + role.getName() + " (" + diffs.size() + " change" + (diffs.size() == 1 ? "" : "s") + ")",
                    diffs,
                    "/admin/roles",
                    userAgent,
                    ipAddress
            );
        }

        return buildRoleMatrixResponseInternal(role);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getPermissionMatrixForUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException(userNotFoundMsg));
        return buildUserMatrixResponseInternal(user);
    }

    @Transactional
    public Map<String, Object> saveUserOverrides(Long userId, List<Map<String, Object>> overrides) {
        return saveUserOverrides(userId, overrides, "System", null, null);
    }

    @Transactional
    public Map<String, Object> saveUserOverrides(
            Long userId,
            List<Map<String, Object>> overrides,
            String actor,
            String userAgent,
            String ipAddress
    ) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException(userNotFoundMsg));
        if (isSuperAdmin(user)) {
            throw new IllegalArgumentException(superAdminProtectedMsg);
        }

        Map<Long, Boolean> beforeOverrides = collectUserOverrides(user.getId());
        Map<Long, PageActionMapping> mappingById = new HashMap<>();
        for (PageActionMapping pam : pageActionRepo.findByIsActiveTrue()) {
            mappingById.put(pam.getId(), pam);
        }

        List<Map<String, String>> diffs = new ArrayList<>();
        if (overrides != null) {
            for (Map<String, Object> entry : overrides) {
                applySingleUserOverride(user, entry);
                if (entry != null && entry.get("pageActionId") instanceof Number num) {
                    Long pamId = num.longValue();
                    Boolean oldVal = beforeOverrides.get(pamId);
                    Boolean newVal = entry.get("isAllowed") instanceof Boolean b ? b : null;
                    if (!java.util.Objects.equals(oldVal, newVal)) {
                        PageActionMapping pam = mappingById.get(pamId);
                        String key = pam != null ? formatMappingKey(pam) : ("perm_" + pamId);
                        String label = pam != null ? formatMappingLabel(pam) : ("Permission #" + pamId);
                        diffs.add(buildDiffField(key, label, formatOverrideValue(oldVal), formatOverrideValue(newVal)));
                    }
                }
            }
        }
        if (!diffs.isEmpty()) {
            recordPermissionAudit(
                    actor,
                    String.valueOf(user.getId()),
                    "User: " + user.getUsername(),
                    actor + " updated permission overrides for user " + user.getUsername() + " (" + diffs.size() + " change" + (diffs.size() == 1 ? "" : "s") + ")",
                    diffs,
                    "/admin/users?editId=" + user.getId(),
                    userAgent,
                    ipAddress
            );
        }

        return buildUserMatrixResponseInternal(user);
    }

    private String formatMappingKey(PageActionMapping pam) {
        String page = pam.getPage() != null ? pam.getPage().getPageName() : "MODULE";
        String action = pam.getAction() != null ? pam.getAction().getActionName() : "ACTION";
        return (page + "_" + action).toLowerCase();
    }

    private String formatMappingLabel(PageActionMapping pam) {
        String page = pam.getPage() != null ? pam.getPage().getPageName() : "Module";
        String action = pam.getAction() != null ? pam.getAction().getActionName() : "Action";
        return page + " · " + action;
    }

    private String formatOverrideValue(Boolean value) {
        if (value == null) {
            return "Inherit (Role)";
        }
        return value ? "Allow Override" : "Deny Override";
    }

    private Map<String, String> buildDiffField(String field, String label, String oldValue, String newValue) {
        Map<String, String> item = new LinkedHashMap<>();
        item.put("field", field);
        item.put("label", label);
        item.put("oldValue", oldValue);
        item.put("newValue", newValue);
        return item;
    }

    private void recordPermissionAudit(
            String actor,
            String recordId,
            String recordLabel,
            String description,
            List<Map<String, String>> diffs,
            String targetRoute,
            String userAgent,
            String ipAddress
    ) {
        String changesJson = null;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("fields", diffs);
            changesJson = OBJECT_MAPPER.writeValueAsString(payload);
        } catch (JsonProcessingException ignored) {
            // Keep audit entry even if JSON diff serialization fails
        }
        activityLogService.recordManualWithMeta(
                actor,
                "UPDATE",
                "ROLE_MANAGEMENT",
                "Permissions",
                null,
                null,
                recordId,
                recordLabel,
                description,
                changesJson,
                targetRoute,
                userAgent,
                ipAddress
        );
    }

    private List<PermissionDTO> buildUserPermissionsInternal(User user) {
        List<PageActionMapping> activeMappings = getSortedActiveMappings();
        boolean superAdmin = isSuperAdmin(user);
        Set<Long> roleGrantedIds = superAdmin ? new HashSet<>() : collectUserRoleGrantedIds(user);
        Map<Long, Boolean> userOverrides = superAdmin ? new HashMap<>() : collectUserOverrides(user.getId());

        List<PermissionDTO> result = new ArrayList<>();
        for (PageActionMapping pam : activeMappings) {
            result.add(toPermissionDto(pam, superAdmin, roleGrantedIds, userOverrides));
        }
        return result;
    }

    private PermissionDTO toPermissionDto(
            PageActionMapping pam,
            boolean superAdmin,
            Set<Long> roleGrantedIds,
            Map<Long, Boolean> userOverrides
    ) {
        Long pamId = pam.getId();
        boolean allowed;
        String source;
        if (superAdmin) {
            allowed = true;
            source = SOURCE_SUPER_ADMIN;
        } else if (userOverrides.containsKey(pamId)) {
            allowed = Boolean.TRUE.equals(userOverrides.get(pamId));
            source = allowed ? SOURCE_USER_ALLOW : SOURCE_USER_DENY;
        } else if (roleGrantedIds.contains(pamId)) {
            allowed = true;
            source = SOURCE_ROLE;
        } else {
            allowed = false;
            source = SOURCE_NONE;
        }

        return PermissionDTO.builder()
                .pageActionId(pamId)
                .pageName(pam.getPage().getPageName())
                .routeUrl(pam.getPage().getRouteUrl())
                .actionName(pam.getAction().getActionName())
                .isAllowed(allowed)
                .source(source)
                .build();
    }

    private Map<String, Object> buildRoleMatrixResponseInternal(Role role) {
        boolean protectedRole = isSuperAdminRole(role);
        Set<Long> grantedIds = collectRoleGrantedIds(role.getId());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PageActionMapping pam : getSortedActiveMappings()) {
            rows.add(buildRoleMatrixRow(pam, protectedRole || grantedIds.contains(pam.getId())));
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("roleId", role.getId());
        response.put("roleName", role.getName());
        response.put("isProtected", protectedRole);
        response.put("permissions", rows);
        return response;
    }

    private Map<String, Object> buildUserMatrixResponseInternal(User user) {
        boolean superAdmin = isSuperAdmin(user);
        Set<Long> roleGrantedIds = collectUserRoleGrantedIds(user);
        Map<Long, Boolean> userOverrides = collectUserOverrides(user.getId());

        List<Map<String, Object>> rows = new ArrayList<>();
        for (PageActionMapping pam : getSortedActiveMappings()) {
            rows.add(buildUserMatrixRow(pam, superAdmin, roleGrantedIds, userOverrides));
        }

        List<String> roleNames = new ArrayList<>();
        if (user.getRoles() != null) {
            for (Role role : user.getRoles()) {
                if (Boolean.TRUE.equals(role.getIsActive())) {
                    roleNames.add(role.getName());
                }
            }
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("userId", user.getId());
        response.put("username", user.getUsername());
        response.put("isSuperAdmin", superAdmin);
        response.put("roles", roleNames);
        response.put("permissions", rows);
        return response;
    }

    private Map<String, Object> buildRoleMatrixRow(PageActionMapping pam, boolean isAllowed) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("pageActionId", pam.getId());
        row.put("pageName", pam.getPage().getPageName());
        row.put("routeUrl", pam.getPage().getRouteUrl());
        row.put("actionName", pam.getAction().getActionName());
        row.put("isAllowed", isAllowed);
        return row;
    }

    private Map<String, Object> buildUserMatrixRow(
            PageActionMapping pam,
            boolean superAdmin,
            Set<Long> roleGrantedIds,
            Map<Long, Boolean> userOverrides
    ) {
        Long pamId = pam.getId();
        boolean roleGranted = superAdmin || roleGrantedIds.contains(pamId);
        Boolean userOverride = superAdmin ? null : userOverrides.get(pamId);
        boolean effectiveAllowed = resolveEffectiveAllowed(superAdmin, roleGranted, userOverride);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("pageActionId", pamId);
        row.put("pageName", pam.getPage().getPageName());
        row.put("routeUrl", pam.getPage().getRouteUrl());
        row.put("actionName", pam.getAction().getActionName());
        row.put("roleGranted", roleGranted);
        row.put("userOverride", userOverride);
        row.put("effectiveAllowed", effectiveAllowed);
        return row;
    }

    private boolean resolveEffectiveAllowed(boolean superAdmin, boolean roleGranted, Boolean userOverride) {
        if (superAdmin) {
            return true;
        }
        if (userOverride != null) {
            return userOverride;
        }
        return roleGranted;
    }

    private void upsertRoleMapping(Role role, PageActionMapping pam, boolean shouldGrant) {
        Optional<RolePageActionMapping> existingOpt = roleActionRepo.findByRoleIdAndPageActionId(role.getId(), pam.getId());
        if (existingOpt.isPresent()) {
            RolePageActionMapping existing = existingOpt.get();
            if (!Boolean.valueOf(shouldGrant).equals(existing.getIsActive())) {
                existing.setIsActive(shouldGrant);
                roleActionRepo.save(existing);
            }
            return;
        }
        if (shouldGrant) {
            RolePageActionMapping created = RolePageActionMapping.builder()
                    .role(role)
                    .pageAction(pam)
                    .build();
            created.setIsActive(true);
            roleActionRepo.save(created);
        }
    }

    private void applySingleUserOverride(User user, Map<String, Object> entry) {
        if (entry == null || !entry.containsKey("pageActionId")) {
            return;
        }
        Object rawId = entry.get("pageActionId");
        if (!(rawId instanceof Number)) {
            return;
        }
        Long pageActionId = ((Number) rawId).longValue();
        Object rawAllowed = entry.get("isAllowed");
        Boolean overrideValue = (rawAllowed instanceof Boolean) ? (Boolean) rawAllowed : null;

        Optional<UserPageActionMapping> existingOpt = userActionRepo.findByUserIdAndPageActionId(user.getId(), pageActionId);
        if (overrideValue == null) {
            if (existingOpt.isPresent()) {
                UserPageActionMapping existing = existingOpt.get();
                existing.setIsActive(false);
                userActionRepo.save(existing);
            }
            return;
        }

        if (existingOpt.isPresent()) {
            UserPageActionMapping existing = existingOpt.get();
            existing.setIsActive(true);
            existing.setIsAllowed(overrideValue);
            userActionRepo.save(existing);
            return;
        }

        Optional<PageActionMapping> pamOpt = pageActionRepo.findById(pageActionId);
        if (pamOpt.isPresent()) {
            UserPageActionMapping created = UserPageActionMapping.builder()
                    .user(user)
                    .pageAction(pamOpt.get())
                    .isAllowed(overrideValue)
                    .build();
            created.setIsActive(true);
            userActionRepo.save(created);
        }
    }

    private List<PageActionMapping> getSortedActiveMappings() {
        List<PageActionMapping> mappings = pageActionRepo.findByIsActiveTrue();
        mappings.removeIf(pam ->
                pam.getPage() == null
                        || pam.getAction() == null
                        || !Boolean.TRUE.equals(pam.getPage().getIsActive())
                        || !Boolean.TRUE.equals(pam.getAction().getIsActive())
        );
        mappings.sort(Comparator
                .comparing((PageActionMapping pam) -> pam.getPage().getId())
                .thenComparing(pam -> pam.getAction().getId()));
        return mappings;
    }

    private Set<Long> collectRoleGrantedIds(Long roleId) {
        Set<Long> grantedIds = new HashSet<>();
        List<RolePageActionMapping> roleMappings = roleActionRepo.findByRoleId(roleId);
        for (RolePageActionMapping rmap : roleMappings) {
            if (Boolean.TRUE.equals(rmap.getIsActive()) && rmap.getPageAction() != null) {
                grantedIds.add(rmap.getPageAction().getId());
            }
        }
        return grantedIds;
    }

    private Set<Long> collectUserRoleGrantedIds(User user) {
        Set<Long> grantedIds = new HashSet<>();
        if (user.getRoles() == null) {
            return grantedIds;
        }
        for (Role role : user.getRoles()) {
            if (Boolean.TRUE.equals(role.getIsActive())) {
                grantedIds.addAll(collectRoleGrantedIds(role.getId()));
            }
        }
        return grantedIds;
    }

    private Map<Long, Boolean> collectUserOverrides(Long userId) {
        Map<Long, Boolean> overrides = new HashMap<>();
        List<UserPageActionMapping> userMappings = userActionRepo.findByUserId(userId);
        for (UserPageActionMapping umap : userMappings) {
            if (Boolean.TRUE.equals(umap.getIsActive()) && umap.getPageAction() != null) {
                overrides.put(umap.getPageAction().getId(), Boolean.TRUE.equals(umap.getIsAllowed()));
            }
        }
        return overrides;
    }

    private boolean isSuperAdmin(User user) {
        if (user.getRoles() == null) {
            return false;
        }
        for (Role role : user.getRoles()) {
            if (isSuperAdminRole(role)) {
                return true;
            }
        }
        return false;
    }

    private boolean isSuperAdminRole(Role role) {
        return role != null
                && Boolean.TRUE.equals(role.getIsActive())
                && SUPER_ADMIN_ROLE.equalsIgnoreCase(role.getName());
    }
}
