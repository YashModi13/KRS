package com.krs.backend.websocket;

import com.krs.backend.services.ActivityHierarchyNotificationService;
import com.krs.backend.services.ActivityLogService;
import com.krs.backend.services.AuditSnapshotService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

@Component
public class RealtimeEventInterceptor implements HandlerInterceptor {

    public static final String ATTR_SKIP_HIERARCHY_NOTIF = "KRS_SKIP_HIERARCHY_NOTIF";
    private static final String ATTR_AUDIT_BEFORE = "KRS_AUDIT_BEFORE_SNAPSHOT";
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final Set<String> SNAPSHOT_BEFORE_METHODS = Set.of("PUT", "PATCH", "DELETE");

    private final RealtimeEventService realtimeEventService;
    private final ActivityHierarchyNotificationService hierarchyNotificationService;
    private final AuditSnapshotService auditSnapshotService;
    private final ActivityLogService activityLogService;

    public RealtimeEventInterceptor(
            RealtimeEventService realtimeEventService,
            ActivityHierarchyNotificationService hierarchyNotificationService,
            AuditSnapshotService auditSnapshotService,
            ActivityLogService activityLogService
    ) {
        this.realtimeEventService = realtimeEventService;
        this.hierarchyNotificationService = hierarchyNotificationService;
        this.auditSnapshotService = auditSnapshotService;
        this.activityLogService = activityLogService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod() != null ? request.getMethod().toUpperCase(Locale.ENGLISH) : "";
        String path = request.getRequestURI();
        if (SNAPSHOT_BEFORE_METHODS.contains(method) && !shouldSkipPath(path)) {
            AuditSnapshotService.EntitySnapshot before = auditSnapshotService.captureSnapshot(path);
            if (before != null) {
                request.setAttribute(ATTR_AUDIT_BEFORE, before);
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (ex != null || response == null) {
            return;
        }
        int status = response.getStatus();
        if (status < 200 || status >= 300) {
            return;
        }
        String method = request.getMethod() != null ? request.getMethod().toUpperCase(Locale.ENGLISH) : "";
        if (!MUTATING_METHODS.contains(method)) {
            return;
        }
        String path = request.getRequestURI();
        if (shouldSkipPath(path)) {
            return;
        }
        Set<String> topics = resolveTopics(path);
        if (topics.isEmpty()) {
            return;
        }
        String actor = resolveCurrentActor();
        realtimeEventService.broadcastTopics(topics, method, path, actor);

        if (!Boolean.TRUE.equals(request.getAttribute(ATTR_SKIP_HIERARCHY_NOTIF))) {
            AuditSnapshotService.AuditChangePayload auditPayload = buildAuditPayload(request, response, method, path);
            hierarchyNotificationService.notifyManagersAsync(actor, method, path, auditPayload);
            String userAgent = request.getHeader("User-Agent");
            String ip = request.getHeader("X-Forwarded-For");
            if (ip == null || ip.isBlank()) {
                ip = request.getRemoteAddr();
            }
            activityLogService.recordAsync(actor, method, path, auditPayload, userAgent, ip);
        }
    }

    private AuditSnapshotService.AuditChangePayload buildAuditPayload(
            HttpServletRequest request,
            HttpServletResponse response,
            String method,
            String path
    ) {
        String moduleLabel = hierarchyNotificationService.resolveModuleLabel(path);
        if (moduleLabel == null) {
            return null;
        }
        String reqBody = extractCachedRequestBody(request);
        String resBody = extractCachedResponseBody(response);
        AuditSnapshotService.EntitySnapshot before =
                (AuditSnapshotService.EntitySnapshot) request.getAttribute(ATTR_AUDIT_BEFORE);

        if ("POST".equals(method)) {
            return auditSnapshotService.buildCreatePayload(moduleLabel, path, resBody, reqBody);
        }
        if ("DELETE".equals(method)) {
            String fallbackId = before != null && before.entityId() != null ? String.valueOf(before.entityId()) : null;
            return auditSnapshotService.buildDeletePayload(moduleLabel, before, fallbackId);
        }
        AuditSnapshotService.EntitySnapshot after = auditSnapshotService.captureSnapshot(path);
        return auditSnapshotService.buildUpdatePayload(moduleLabel, before, after, resBody, reqBody);
    }

    private String extractCachedRequestBody(HttpServletRequest request) {
        if (request instanceof ContentCachingRequestWrapper wrapper) {
            byte[] bytes = wrapper.getContentAsByteArray();
            if (bytes.length > 0) {
                return new String(bytes, StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private String extractCachedResponseBody(HttpServletResponse response) {
        if (response instanceof ContentCachingResponseWrapper wrapper) {
            byte[] bytes = wrapper.getContentAsByteArray();
            if (bytes.length > 0) {
                return new String(bytes, StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private boolean shouldSkipPath(String path) {
        if (path == null || !path.startsWith("/api/")) {
            return true;
        }
        return path.startsWith("/api/auth/")
                || path.startsWith("/api/test/")
                || path.startsWith("/api/public/")
                || path.startsWith("/api/new-tenders/import/preview")
                || path.startsWith("/api/admin/email/test")
                || path.startsWith("/api/ai/")
                || path.equals("/api/users/theme");
    }

    private Set<String> resolveTopics(String path) {
        return hierarchyNotificationService.resolveWsTopics(path);
    }

    private String resolveCurrentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return "System";
        }
        String name = auth.getName();
        return (name == null || name.isBlank() || "anonymousUser".equalsIgnoreCase(name)) ? "System" : name;
    }
}
