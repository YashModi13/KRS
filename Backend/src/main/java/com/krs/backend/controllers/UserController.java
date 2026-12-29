package com.krs.backend.controllers;

import com.krs.backend.models.Notification;
import com.krs.backend.models.Role;
import com.krs.backend.models.ThemeMode;
import com.krs.backend.models.User;
import com.krs.backend.repositories.RoleRepository;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.services.ActivityHierarchyNotificationService;
import com.krs.backend.services.AuditSnapshotService;
import com.krs.backend.services.NotificationService;
import com.krs.backend.services.TeamNotificationPreferenceService;
import com.krs.backend.websocket.RealtimeEventInterceptor;
import com.krs.backend.websocket.RealtimeEventService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/users")
@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
public class UserController {

    private static final String SUPER_ADMIN_ROLE = "SUPER_ADMIN";
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "username", "email", "isActive");

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final NotificationService notificationService;
    private final AuditSnapshotService auditSnapshotService;
    private final RealtimeEventService realtimeEventService;
    private final ActivityHierarchyNotificationService hierarchyNotificationService;
    private final TeamNotificationPreferenceService teamPrefService;

    @Value("${app.messages.auth.user-email-required-for-2fa:A valid email address is required to enable 2FA.}")
    private String emailRequiredFor2faMsg;

    @Value("${app.messages.rbac.super-admin-only-role-hierarchy:Only SUPER_ADMIN can assign or change a user's role or reporting manager.}")
    private String superAdminOnlyRoleHierarchyMsg;

    @Value("${app.messages.validation.reported-user-required:Reporting user (Reports To) is mandatory for non-SUPER_ADMIN roles.}")
    private String reportedUserRequiredMsg;

    @Value("${app.messages.validation.reported-user-not-found:Selected reporting user was not found.}")
    private String reportedUserNotFoundMsg;

    @Value("${app.messages.validation.reported-user-self:A user cannot report to themselves.}")
    private String reportedUserSelfMsg;

    @Value("${app.messages.validation.reported-user-cycle:Invalid reporting hierarchy: this creates a circular reporting loop.}")
    private String reportedUserCycleMsg;

    public UserController(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            NotificationService notificationService,
            AuditSnapshotService auditSnapshotService,
            RealtimeEventService realtimeEventService,
            ActivityHierarchyNotificationService hierarchyNotificationService,
            TeamNotificationPreferenceService teamPrefService
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.notificationService = notificationService;
        this.auditSnapshotService = auditSnapshotService;
        this.realtimeEventService = realtimeEventService;
        this.hierarchyNotificationService = hierarchyNotificationService;
        this.teamPrefService = teamPrefService;
    }

    @GetMapping
    @PreAuthorize("@rbac.can('USER_MANAGEMENT', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getAllUsers(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String email,
            @RequestParam(required = false) Boolean status,
            @RequestParam(required = false) Long roleId,
            @RequestParam(required = false) Long reportedToUserId,
            @RequestParam(required = false, defaultValue = "id") String sortBy,
            @RequestParam(required = false, defaultValue = "asc") String sortDir) {

        int safeLimit = Math.min(Math.max(1, limit), 200);
        int page = Math.max(0, offset) / safeLimit;
        Long safeRoleId = (roleId == null) ? -1L : roleId;
        Long safeReportedToId = (reportedToUserId == null) ? -1L : reportedToUserId;

        String safeSortBy = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "id";
        Sort sort = Sort.by(
                sortDir.equalsIgnoreCase("desc") ? Sort.Direction.DESC : Sort.Direction.ASC,
                safeSortBy
        );

        Page<User> userPage = userRepository.searchUsers(
                username, email, status, safeRoleId, safeReportedToId, PageRequest.of(page, safeLimit, sort)
        );
        populateReportedToUsernames(userPage.getContent());

        Map<String, Object> response = new HashMap<>();
        response.put("data", userPage.getContent());
        response.put("total", userPage.getTotalElements());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/my-team")
    public ResponseEntity<Map<String, Object>> getMyTeamTree(Principal principal) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        User me = userRepository.findUserByUsername(principal.getName());
        if (me == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }

        List<User> allActive = userRepository.findAll().stream()
                .filter(u -> !Boolean.FALSE.equals(u.getIsActive()))
                .toList();

        Map<Long, List<User>> childrenByManager = new HashMap<>();
        for (User u : allActive) {
            if (u.getReportedToUserId() != null) {
                childrenByManager.computeIfAbsent(u.getReportedToUserId(), k -> new ArrayList<>()).add(u);
            }
        }

        int[] counters = new int[3]; // [totalDescendants, onlineDescendants, offlineDescendants]
        Set<Long> visited = new HashSet<>();
        Map<Long, String> notifStatusMap = teamPrefService.getStatusByMemberForManager(me.getId());
        Map<String, Object> rootNode = buildTeamNode(me, childrenByManager, visited, counters, notifStatusMap, true);

        Map<String, Object> response = new HashMap<>();
        response.put("root", rootNode);
        response.put("totalReports", counters[0]);
        response.put("onlineReports", counters[1]);
        response.put("offlineReports", counters[2]);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/my-team/{memberId}/notification-prefs")
    public ResponseEntity<Object> getMemberNotificationPrefs(@PathVariable Long memberId, Principal principal) {
        User me = resolveCurrentUserFromPrincipal(principal);
        if (me == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!isMemberUnderManager(me.getId(), memberId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "This user is not in your reporting team."));
        }
        return ResponseEntity.ok(teamPrefService.getMemberPreferenceMatrix(me.getId(), memberId));
    }

    @SuppressWarnings("unchecked")
    @PutMapping("/my-team/{memberId}/notification-prefs")
    public ResponseEntity<Object> saveMemberNotificationPrefs(
            @PathVariable Long memberId,
            @RequestBody Map<String, Object> body,
            Principal principal
    ) {
        User me = resolveCurrentUserFromPrincipal(principal);
        if (me == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!isMemberUnderManager(me.getId(), memberId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "This user is not in your reporting team."));
        }
        boolean muteAll = Boolean.TRUE.equals(body.get("muteAll"));
        Object disabledObj = body.get("disabledRules");
        List<Map<String, Object>> disabledRules = disabledObj instanceof List<?> list
                ? list.stream().filter(Map.class::isInstance).map(m -> (Map<String, Object>) m).toList()
                : List.of();
        return ResponseEntity.ok(teamPrefService.saveMemberPreferences(me.getId(), memberId, muteAll, disabledRules));
    }

    private User resolveCurrentUserFromPrincipal(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            return null;
        }
        return userRepository.findUserByUsername(principal.getName());
    }

    private boolean isMemberUnderManager(Long managerId, Long targetMemberId) {
        if (managerId == null || targetMemberId == null || managerId.equals(targetMemberId)) {
            return false;
        }
        Map<Long, User> byId = userRepository.findAll().stream()
                .filter(u -> u.getId() != null)
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));
        User current = byId.get(targetMemberId);
        Set<Long> visited = new HashSet<>();
        while (current != null && current.getReportedToUserId() != null && visited.add(current.getId())) {
            if (managerId.equals(current.getReportedToUserId())) {
                return true;
            }
            current = byId.get(current.getReportedToUserId());
        }
        return false;
    }

    private Map<String, Object> buildTeamNode(
            User user,
            Map<Long, List<User>> childrenByManager,
            Set<Long> visited,
            int[] counters,
            Map<Long, String> notifStatusMap,
            boolean isRoot
    ) {
        visited.add(user.getId());
        boolean online = realtimeEventService.isUserOnline(user.getUsername());
        if (!isRoot) {
            counters[0]++;
            if (online) {
                counters[1]++;
            } else {
                counters[2]++;
            }
        }

        List<User> directReports = new ArrayList<>(childrenByManager.getOrDefault(user.getId(), List.of()));
        directReports.sort(this::compareTeamMembers);

        List<Map<String, Object>> childNodes = new ArrayList<>();
        int descendantTotal = 0;
        for (User child : directReports) {
            if (child.getId() != null && !visited.contains(child.getId())) {
                Map<String, Object> childNode = buildTeamNode(child, childrenByManager, visited, counters, notifStatusMap, false);
                childNodes.add(childNode);
                descendantTotal += 1 + (int) childNode.get("totalDescendants");
            }
        }

        Map<String, Object> node = new HashMap<>();
        node.put("id", user.getId());
        node.put("username", user.getUsername());
        node.put("roles", formatRoleNames(user.getRoles()));
        node.put("online", online);
        node.put("lastSeenAt", user.getLastSeenAt() != null ? user.getLastSeenAt().toString() : null);
        node.put("directCount", childNodes.size());
        node.put("totalDescendants", descendantTotal);
        node.put("isSelf", isRoot);
        node.put("notifStatus", isRoot ? null : notifStatusMap.getOrDefault(user.getId(), "ALL"));
        node.put("children", childNodes);
        return node;
    }

    private int compareTeamMembers(User a, User b) {
        boolean aOnline = realtimeEventService.isUserOnline(a.getUsername());
        boolean bOnline = realtimeEventService.isUserOnline(b.getUsername());
        if (aOnline != bOnline) {
            return aOnline ? -1 : 1;
        }
        if (!aOnline) {
            if (a.getLastSeenAt() != null && b.getLastSeenAt() != null) {
                int timeCmp = b.getLastSeenAt().compareTo(a.getLastSeenAt());
                if (timeCmp != 0) {
                    return timeCmp;
                }
            } else if (a.getLastSeenAt() != null) {
                return -1;
            } else if (b.getLastSeenAt() != null) {
                return 1;
            }
        }
        String aName = a.getUsername() != null ? a.getUsername().toLowerCase(Locale.ENGLISH) : "";
        String bName = b.getUsername() != null ? b.getUsername().toLowerCase(Locale.ENGLISH) : "";
        return aName.compareTo(bName);
    }

    @GetMapping("/managers")
    @PreAuthorize("@rbac.canAny('USER_MANAGEMENT', 'VIEW', 'USER_MANAGEMENT', 'CREATE') or @rbac.can('USER_MANAGEMENT', 'EDIT')")
    public ResponseEntity<List<Map<String, Object>>> getReportingCandidates(
            @RequestParam(required = false) Long excludeId) {
        List<Map<String, Object>> managers = userRepository.findAll().stream()
                .filter(u -> !Boolean.FALSE.equals(u.getIsActive()))
                .filter(u -> excludeId == null || !u.getId().equals(excludeId))
                .sorted(Comparator.comparing(u -> u.getUsername() != null ? u.getUsername().toLowerCase(Locale.ENGLISH) : ""))
                .map(u -> {
                    Map<String, Object> item = new HashMap<>();
                    item.put("id", u.getId());
                    item.put("username", u.getUsername());
                    item.put("roles", u.getRoles() != null
                            ? u.getRoles().stream().map(Role::getName).sorted().toList()
                            : List.of());
                    return item;
                })
                .toList();
        return ResponseEntity.ok(managers);
    }

    @GetMapping("/check-username")
    @PreAuthorize("@rbac.canAny('USER_MANAGEMENT', 'CREATE', 'USER_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Boolean> checkUsernameExists(@RequestParam String username, @RequestParam(required = false) Long excludeId) {
        User user = userRepository.findByUsernameIgnoreCase(username);
        boolean exists = user != null && (excludeId == null || !user.getId().equals(excludeId));
        return ResponseEntity.ok(exists);
    }

    @GetMapping("/check-email")
    @PreAuthorize("@rbac.canAny('USER_MANAGEMENT', 'CREATE', 'USER_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Boolean> checkEmailExists(@RequestParam String email, @RequestParam(required = false) Long excludeId) {
        User user = userRepository.findByEmailIgnoreCase(email);
        boolean exists = user != null && (excludeId == null || !user.getId().equals(excludeId));
        return ResponseEntity.ok(exists);
    }

    @PostMapping
    @PreAuthorize("@rbac.can('USER_MANAGEMENT', 'CREATE')")
    public ResponseEntity<Object> createUser(@RequestBody User userDetails, Principal principal, HttpServletRequest request) {
        String actorName = principal != null ? principal.getName() : "System";
        boolean actorIsSuperAdmin = isUsernameSuperAdmin(actorName);

        if (!actorIsSuperAdmin) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", superAdminOnlyRoleHierarchyMsg));
        }

        if (Boolean.TRUE.equals(userDetails.getTwoFactorEnabled())
                && (userDetails.getEmail() == null || userDetails.getEmail().trim().isEmpty())) {
            return ResponseEntity.badRequest().body(Map.of("message", emailRequiredFor2faMsg));
        }

        Set<Role> resolvedRoles = resolveRoles(userDetails.getRoles());
        String hierarchyError = validateReportingHierarchy(null, resolvedRoles, userDetails.getReportedToUserId());
        if (hierarchyError != null) {
            return ResponseEntity.badRequest().body(Map.of("message", hierarchyError));
        }

        userDetails.setId(null);
        userDetails.setRoles(resolvedRoles);
        if (userDetails.getPassword() != null && !userDetails.getPassword().isEmpty()) {
            userDetails.setPassword(passwordEncoder.encode(userDetails.getPassword()));
        }
        if (userDetails.getIsActive() == null) {
            userDetails.setIsActive(true);
        }
        if (userDetails.getTwoFactorEnabled() == null) {
            userDetails.setTwoFactorEnabled(false);
        }

        User saved = userRepository.save(userDetails);
        populateReportedToUsernames(List.of(saved));
        request.setAttribute(RealtimeEventInterceptor.ATTR_SKIP_HIERARCHY_NOTIF, true);
        notifyUserCreated(saved, actorName);
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/{id}")
    @PreAuthorize("@rbac.can('USER_MANAGEMENT', 'EDIT')")
    public ResponseEntity<Object> updateUser(
            @PathVariable Long id,
            @RequestBody User userDetails,
            Principal principal,
            HttpServletRequest request) {
        String actorName = principal != null ? principal.getName() : "System";
        return userRepository.findById(id)
                .map(user -> applyUserUpdates(user, userDetails, actorName, request))
                .orElse(ResponseEntity.notFound().build());
    }

    private ResponseEntity<Object> applyUserUpdates(User user, User userDetails, String actorName, HttpServletRequest request) {
        boolean actorIsSuperAdmin = isUsernameSuperAdmin(actorName);
        boolean targetIsSuperAdmin = user.getRoles() != null && user.getRoles().stream()
                .anyMatch(r -> r != null && r.getName() != null && SUPER_ADMIN_ROLE.equalsIgnoreCase(r.getName()));
        if (targetIsSuperAdmin && !actorIsSuperAdmin) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", superAdminOnlyRoleHierarchyMsg));
        }

        if (userDetails.getUsername() != null && !userDetails.getUsername().isEmpty()) {
            user.setUsername(userDetails.getUsername());
        }
        if (userDetails.getEmail() != null && !userDetails.getEmail().isEmpty()) {
            user.setEmail(userDetails.getEmail());
        }
        if (userDetails.getIsActive() != null) {
            user.setIsActive(userDetails.getIsActive());
        }
        if (userDetails.getTwoFactorEnabled() != null) {
            if (Boolean.TRUE.equals(userDetails.getTwoFactorEnabled())
                    && (user.getEmail() == null || user.getEmail().trim().isEmpty())) {
                return ResponseEntity.badRequest().body(Map.of("message", emailRequiredFor2faMsg));
            }
            user.setTwoFactorEnabled(userDetails.getTwoFactorEnabled());
        }

        Set<Long> oldRoleIds = extractRoleIds(user.getRoles());
        String oldRoleNames = formatRoleNames(user.getRoles());
        Long oldReportedToId = user.getReportedToUserId();

        boolean rolesProvided = userDetails.getRoles() != null && !userDetails.getRoles().isEmpty();
        boolean reportedToProvided = Boolean.TRUE.equals(userDetails.getUpdateReportedTo())
                || userDetails.getReportedToUserId() != null;

        Set<Role> effectiveRoles = rolesProvided ? resolveRoles(userDetails.getRoles()) : user.getRoles();
        Long effectiveReportedTo = resolveEffectiveReportedTo(user.getReportedToUserId(), userDetails);

        boolean roleChanged = rolesProvided && !extractRoleIds(effectiveRoles).equals(oldRoleIds);
        boolean reportedToChanged = reportedToProvided && !Objects.equals(effectiveReportedTo, oldReportedToId);

        if ((roleChanged || reportedToChanged) && !isUsernameSuperAdmin(actorName)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", superAdminOnlyRoleHierarchyMsg));
        }

        if (rolesProvided || reportedToProvided) {
            String hierarchyError = validateReportingHierarchy(user.getId(), effectiveRoles, effectiveReportedTo);
            if (hierarchyError != null) {
                return ResponseEntity.badRequest().body(Map.of("message", hierarchyError));
            }
            if (rolesProvided) {
                user.setRoles(effectiveRoles);
            }
            user.setReportedToUserId(effectiveReportedTo);
        }

        if (userDetails.getPassword() != null && !userDetails.getPassword().isEmpty()) {
            user.setPassword(passwordEncoder.encode(userDetails.getPassword()));
        }
        if (userDetails.getTheme() != null) {
            user.setTheme(userDetails.getTheme());
        }

        User saved = userRepository.save(user);
        populateReportedToUsernames(List.of(saved));

        if (roleChanged || reportedToChanged) {
            request.setAttribute(RealtimeEventInterceptor.ATTR_SKIP_HIERARCHY_NOTIF, true);
            notifyRoleAndHierarchyChanges(saved, oldRoleNames, oldReportedToId, roleChanged, reportedToChanged, actorName);
        }
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/theme")
    public ResponseEntity<Map<String, String>> updateUserTheme(@RequestBody Map<String, String> body, Principal principal) {
        if (principal == null) {
            return ResponseEntity.status(401).build();
        }
        ThemeMode requestedTheme = ThemeMode.fromValue(body.get("theme"));
        User user = userRepository.findUserByUsername(principal.getName());
        if (user != null) {
            user.setTheme(requestedTheme);
            userRepository.save(user);
        }
        Map<String, String> res = new HashMap<>();
        res.put("theme", requestedTheme.getValue());
        return ResponseEntity.ok(res);
    }

    private void notifyUserCreated(User created, String actorName) {
        String roleText = formatRoleNames(created.getRoles());
        if (created.getReportedToUserId() != null) {
            userRepository.findById(created.getReportedToUserId()).ifPresent(manager -> {
                List<AuditSnapshotService.AuditFieldChange> createdFields = List.of(
                        new AuditSnapshotService.AuditFieldChange("username", "Username", null, created.getUsername()),
                        new AuditSnapshotService.AuditFieldChange("email", "Email", null, created.getEmail() != null ? created.getEmail() : "Not set"),
                        new AuditSnapshotService.AuditFieldChange("roles", "Roles", null, roleText),
                        new AuditSnapshotService.AuditFieldChange("reportedToUserId", "Reports To", null, manager.getUsername()),
                        new AuditSnapshotService.AuditFieldChange("twoFactorEnabled", "2FA Enabled", null, Boolean.TRUE.equals(created.getTwoFactorEnabled()) ? "Yes" : "No")
                );
                String metaJson = auditSnapshotService.buildCustomMetadataJson(
                        "CREATE", "User", created.getUsername(), createdFields
                );
                List<User> chain = hierarchyNotificationService.collectReportingChain(created).stream()
                        .filter(mgr -> teamPrefService.shouldNotify(mgr.getId(), created.getId(), "CREATE", "USER_MANAGEMENT"))
                        .toList();
                if (!chain.isEmpty()) {
                    Notification mgrNotif = Notification.builder()
                            .title("New Team Member Added by " + actorName)
                            .message(actorName + " added " + created.getUsername() + " (" + roleText + ") reporting to " + manager.getUsername() + ".")
                            .type("GENERAL")
                            .priority("NORMAL")
                            .targetRoute("/admin/users?editId=" + created.getId())
                            .entityType("USER")
                            .entityId(String.valueOf(created.getId()))
                            .metadataJson(metaJson)
                            .createdBy(actorName)
                            .build();
                    notificationService.notifyUsers(mgrNotif, chain, actorName);
                }
            });
        }
    }

    private void notifyRoleAndHierarchyChanges(
            User updated,
            String oldRoleNames,
            Long oldManagerId,
            boolean roleChanged,
            boolean reportedToChanged,
            String actorName
    ) {
        String newRoleNames = formatRoleNames(updated.getRoles());
        User oldManager = oldManagerId != null ? userRepository.findById(oldManagerId).orElse(null) : null;
        User newManager = updated.getReportedToUserId() != null
                ? userRepository.findById(updated.getReportedToUserId()).orElse(null)
                : null;

        String oldMgrName = oldManager != null ? oldManager.getUsername() : "None (Top Level)";
        String newMgrName = newManager != null ? newManager.getUsername() : "None (Top Level)";

        List<String> userChanges = new ArrayList<>();
        List<AuditSnapshotService.AuditFieldChange> diffFields = new ArrayList<>();
        if (roleChanged) {
            userChanges.add("Role changed from " + oldRoleNames + " to " + newRoleNames);
            diffFields.add(new AuditSnapshotService.AuditFieldChange("roles", "Roles", oldRoleNames, newRoleNames));
        }
        if (reportedToChanged) {
            userChanges.add("Reporting manager changed from " + oldMgrName + " to " + newMgrName);
            diffFields.add(new AuditSnapshotService.AuditFieldChange("reportedToUserId", "Reports To", oldMgrName, newMgrName));
        }
        String summary = String.join("; ", userChanges);
        String metaJson = auditSnapshotService.buildCustomMetadataJson(
                "UPDATE", "User Management", updated.getUsername(), diffFields
        );

        // 1. Notify affected user
        Notification userNotif = Notification.builder()
                .title("Account Role / Reporting Updated")
                .message(summary + " (updated by " + actorName + ").")
                .type("GENERAL")
                .priority("HIGH")
                .targetRoute("/admin/users?editId=" + updated.getId())
                .entityType("USER")
                .entityId(String.valueOf(updated.getId()))
                .metadataJson(metaJson)
                .createdBy(actorName)
                .build();
        notificationService.notifyUsers(userNotif, List.of(updated), actorName);

        // 2. Notify full new reporting chain (direct manager + all ancestor managers up to root)
        List<User> rawNewChain = hierarchyNotificationService.collectReportingChain(updated);
        Set<Long> rawNewChainIds = rawNewChain.stream().map(User::getId).collect(Collectors.toSet());
        List<User> newChain = rawNewChain.stream()
                .filter(mgr -> teamPrefService.shouldNotify(mgr.getId(), updated.getId(), "UPDATE", "USER_MANAGEMENT"))
                .toList();
        if (!newChain.isEmpty()) {
            Notification newMgrNotif = Notification.builder()
                    .title("Team Member Updated: " + updated.getUsername())
                    .message(updated.getUsername() + " (" + newRoleNames + ") — " + summary + " (by " + actorName + ").")
                    .type("GENERAL")
                    .priority("NORMAL")
                    .targetRoute("/admin/users?editId=" + updated.getId())
                    .entityType("USER")
                    .entityId(String.valueOf(updated.getId()))
                    .metadataJson(metaJson)
                    .createdBy(actorName)
                    .build();
            notificationService.notifyUsers(newMgrNotif, newChain, actorName);
        }

        // 3. Notify previous reporting chain if reporting manager changed
        if (reportedToChanged && oldManager != null
                && (newManager == null || !oldManager.getId().equals(newManager.getId()))) {
            List<User> oldChainRecipients = new ArrayList<>();
            if (!rawNewChainIds.contains(oldManager.getId())
                    && teamPrefService.shouldNotify(oldManager.getId(), updated.getId(), "UPDATE", "USER_MANAGEMENT")) {
                oldChainRecipients.add(oldManager);
            }
            for (User ancestor : hierarchyNotificationService.collectReportingChain(oldManager)) {
                if (!rawNewChainIds.contains(ancestor.getId())
                        && teamPrefService.shouldNotify(ancestor.getId(), updated.getId(), "UPDATE", "USER_MANAGEMENT")) {
                    oldChainRecipients.add(ancestor);
                }
            }
            if (!oldChainRecipients.isEmpty()) {
                Notification oldMgrNotif = Notification.builder()
                        .title("Team Member Moved: " + updated.getUsername())
                        .message(updated.getUsername() + " was moved from " + oldMgrName + "'s team to " + newMgrName + " by " + actorName + ".")
                        .type("GENERAL")
                        .priority("NORMAL")
                        .targetRoute("/admin/users?editId=" + updated.getId())
                        .entityType("USER")
                        .entityId(String.valueOf(updated.getId()))
                        .metadataJson(metaJson)
                        .createdBy(actorName)
                        .build();
                notificationService.notifyUsers(oldMgrNotif, oldChainRecipients, actorName);
            }
        }
    }

    private Long resolveEffectiveReportedTo(Long existingReportedTo, User userDetails) {
        if (Boolean.TRUE.equals(userDetails.getUpdateReportedTo())) {
            return userDetails.getReportedToUserId();
        }
        if (userDetails.getReportedToUserId() != null) {
            return userDetails.getReportedToUserId();
        }
        return existingReportedTo;
    }

    private boolean isUsernameSuperAdmin(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        User actor = userRepository.findUserByUsername(username);
        return actor != null && hasSuperAdminRole(actor.getRoles());
    }

    private Set<Long> extractRoleIds(Set<Role> roles) {
        if (roles == null || roles.isEmpty()) {
            return Set.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (Role r : roles) {
            if (r != null && r.getId() != null) {
                ids.add(r.getId());
            }
        }
        return ids;
    }

    private String formatRoleNames(Set<Role> roles) {
        if (roles == null || roles.isEmpty()) {
            return "None";
        }
        return roles.stream()
                .map(Role::getName)
                .filter(Objects::nonNull)
                .sorted()
                .collect(Collectors.joining(", "));
    }

    private Set<Role> resolveRoles(Set<Role> incomingRoles) {
        if (incomingRoles == null || incomingRoles.isEmpty()) {
            return Set.of();
        }
        Set<Role> resolved = new HashSet<>();
        for (Role role : incomingRoles) {
            if (role == null) {
                continue;
            }
            if (role.getId() != null) {
                roleRepository.findById(role.getId()).ifPresent(resolved::add);
            } else {
                resolved.add(role);
            }
        }
        return resolved;
    }

    private boolean hasSuperAdminRole(Set<Role> roles) {
        if (roles == null || roles.isEmpty()) {
            return false;
        }
        return roles.stream().anyMatch(r -> {
            String roleName = r != null && r.getName() != null ? r.getName() : "";
            String normalized = roleName.replaceFirst("(?i)^ROLE_", "").trim().toUpperCase(Locale.ENGLISH);
            return SUPER_ADMIN_ROLE.equals(normalized);
        });
    }

    private String validateReportingHierarchy(Long currentUserId, Set<Role> roles, Long reportedToUserId) {
        boolean isSuperAdmin = hasSuperAdminRole(roles);
        if (reportedToUserId == null) {
            return isSuperAdmin ? null : reportedUserRequiredMsg;
        }
        if (currentUserId != null && currentUserId.equals(reportedToUserId)) {
            return reportedUserSelfMsg;
        }
        if (!userRepository.existsById(reportedToUserId)) {
            return reportedUserNotFoundMsg;
        }
        if (currentUserId != null && wouldCreateCycle(currentUserId, reportedToUserId)) {
            return reportedUserCycleMsg;
        }
        return null;
    }

    private boolean wouldCreateCycle(Long userId, Long candidateManagerId) {
        Map<Long, Long> managerMap = userRepository.findAll().stream()
                .filter(u -> u.getId() != null && u.getReportedToUserId() != null)
                .collect(Collectors.toMap(User::getId, User::getReportedToUserId, (a, b) -> a));

        Set<Long> visited = new HashSet<>();
        Long cursor = candidateManagerId;
        while (cursor != null) {
            if (cursor.equals(userId)) {
                return true;
            }
            if (!visited.add(cursor)) {
                return false;
            }
            cursor = managerMap.get(cursor);
        }
        return false;
    }

    private void populateReportedToUsernames(List<User> users) {
        if (users == null || users.isEmpty()) {
            return;
        }
        boolean anyLinked = users.stream().anyMatch(u -> u.getReportedToUserId() != null);
        if (!anyLinked) {
            return;
        }
        Map<Long, String> usernameMap = userRepository.findAll().stream()
                .filter(u -> u.getId() != null && u.getUsername() != null)
                .collect(Collectors.toMap(User::getId, User::getUsername, (a, b) -> a));
        for (User u : users) {
            if (u.getReportedToUserId() != null) {
                u.setReportedToUsername(usernameMap.get(u.getReportedToUserId()));
            }
        }
    }
}
