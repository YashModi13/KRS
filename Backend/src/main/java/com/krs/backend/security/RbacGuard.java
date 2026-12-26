package com.krs.backend.security;

import com.krs.backend.services.PermissionService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component("rbac")
public class RbacGuard {

    private final PermissionService permissionService;

    public RbacGuard(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    public boolean can(String pageName, String actionName) {
        String username = resolveCurrentUsername();
        if (username == null) {
            return false;
        }
        return permissionService.hasPermission(username, pageName, actionName);
    }

    public boolean canAny(String page1, String action1, String page2, String action2) {
        return can(page1, action1) || can(page2, action2);
    }

    public boolean canViewUserPermissions(Long userId) {
        String username = resolveCurrentUsername();
        if (username == null) {
            return false;
        }
        if (permissionService.isSameUser(username, userId)) {
            return true;
        }
        return permissionService.hasPermission(username, "USER_MANAGEMENT", "VIEW");
    }

    private String resolveCurrentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return null;
        }
        String name = auth.getName();
        if (name == null || name.isBlank() || "anonymousUser".equalsIgnoreCase(name)) {
            return null;
        }
        return name;
    }
}
