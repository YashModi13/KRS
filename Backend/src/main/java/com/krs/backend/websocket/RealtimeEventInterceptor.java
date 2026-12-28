package com.krs.backend.websocket;

import com.krs.backend.services.ActivityHierarchyNotificationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class RealtimeEventInterceptor implements HandlerInterceptor {

    public static final String ATTR_SKIP_HIERARCHY_NOTIF = "KRS_SKIP_HIERARCHY_NOTIF";
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private record TopicRule(String prefix, Set<String> topics) {}

    private static final List<TopicRule> TOPIC_RULES = List.of(
            new TopicRule("/api/admin/db-backup/restore", Set.of(RealtimeTopic.ALL)),
            new TopicRule("/api/admin/db-backup", Set.of(RealtimeTopic.DB_BACKUP)),
            new TopicRule("/api/admin/email", Set.of(RealtimeTopic.EMAIL_SETTINGS)),
            new TopicRule("/api/admin/error-logs", Set.of(RealtimeTopic.ERROR_LOGS)),
            new TopicRule("/api/new-tenders", Set.of(RealtimeTopic.NEW_TENDERS, RealtimeTopic.DASHBOARD, RealtimeTopic.PROJECTS, RealtimeTopic.DEPOSITS)),
            new TopicRule("/api/projects", Set.of(RealtimeTopic.PROJECTS, RealtimeTopic.DASHBOARD, RealtimeTopic.DEPOSITS, RealtimeTopic.RA_BILLS, RealtimeTopic.APPROVALS)),
            new TopicRule("/api/approvals", Set.of(RealtimeTopic.APPROVALS, RealtimeTopic.PROJECTS, RealtimeTopic.DASHBOARD, RealtimeTopic.RA_BILLS)),
            new TopicRule("/api/ra-bills", Set.of(RealtimeTopic.RA_BILLS, RealtimeTopic.PROJECTS, RealtimeTopic.DEPOSITS, RealtimeTopic.DASHBOARD, RealtimeTopic.SETTINGS)),
            new TopicRule("/api/deposits", Set.of(RealtimeTopic.DEPOSITS, RealtimeTopic.PROJECTS, RealtimeTopic.DASHBOARD)),
            new TopicRule("/api/tasks", Set.of(RealtimeTopic.DAILY_TASKS, RealtimeTopic.DASHBOARD)),
            new TopicRule("/api/todos", Set.of(RealtimeTopic.DASHBOARD)),
            new TopicRule("/api/users", Set.of(RealtimeTopic.USERS, RealtimeTopic.PERMISSIONS)),
            new TopicRule("/api/roles", Set.of(RealtimeTopic.ROLES, RealtimeTopic.PERMISSIONS)),
            new TopicRule("/api/permissions", Set.of(RealtimeTopic.PERMISSIONS, RealtimeTopic.ROLES, RealtimeTopic.USERS)),
            new TopicRule("/api/department-masters", Set.of(RealtimeTopic.MASTER_DATA, RealtimeTopic.PROJECTS, RealtimeTopic.NEW_TENDERS)),
            new TopicRule("/api/ref-person-masters", Set.of(RealtimeTopic.MASTER_DATA, RealtimeTopic.PROJECTS, RealtimeTopic.NEW_TENDERS)),
            new TopicRule("/api/related-to-masters", Set.of(RealtimeTopic.MASTER_DATA, RealtimeTopic.PROJECTS, RealtimeTopic.NEW_TENDERS)),
            new TopicRule("/api/tenders", Set.of(RealtimeTopic.PROJECTS, RealtimeTopic.DASHBOARD)),
            new TopicRule("/api/settings", Set.of(RealtimeTopic.APP_SETTINGS, RealtimeTopic.SETTINGS))
    );

    private final RealtimeEventService realtimeEventService;
    private final ActivityHierarchyNotificationService hierarchyNotificationService;

    public RealtimeEventInterceptor(
            RealtimeEventService realtimeEventService,
            ActivityHierarchyNotificationService hierarchyNotificationService
    ) {
        this.realtimeEventService = realtimeEventService;
        this.hierarchyNotificationService = hierarchyNotificationService;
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
            hierarchyNotificationService.notifyManagersAsync(actor, method, path);
        }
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
                || path.equals("/api/users/theme");
    }

    private Set<String> resolveTopics(String path) {
        for (TopicRule rule : TOPIC_RULES) {
            if (path.startsWith(rule.prefix())) {
                return new LinkedHashSet<>(rule.topics());
            }
        }
        return Set.of();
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
