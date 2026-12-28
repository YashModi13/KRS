package com.krs.backend.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krs.backend.dto.PermissionDTO;
import com.krs.backend.models.User;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.security.JwtUtils;
import com.krs.backend.services.PermissionService;
import jakarta.annotation.PreDestroy;
import jakarta.websocket.CloseReason;
import jakarta.websocket.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class RealtimeEventService {

    private static final Logger logger = LoggerFactory.getLogger(RealtimeEventService.class);
    private static final String TYPE_DATA_CHANGED = "DATA_CHANGED";
    private static final String TYPE_CONNECTED = "CONNECTED";
    private static final String TYPE_PING = "PING";
    private static final String TYPE_PONG = "PONG";
    private static final String ACTION_VIEW = "VIEW";

    private static final Map<String, String> TOPIC_TO_PAGE = Map.ofEntries(
            Map.entry(RealtimeTopic.DASHBOARD, "DASHBOARD"),
            Map.entry(RealtimeTopic.NEW_TENDERS, "NEW_TENDERS"),
            Map.entry(RealtimeTopic.PROJECTS, "PROJECTS"),
            Map.entry(RealtimeTopic.RA_BILLS, "RA_BILLS"),
            Map.entry(RealtimeTopic.DEPOSITS, "DEPOSITS"),
            Map.entry(RealtimeTopic.APPROVALS, "APPROVALS"),
            Map.entry(RealtimeTopic.DAILY_TASKS, "DAILY_TASKS"),
            Map.entry(RealtimeTopic.USERS, "USER_MANAGEMENT"),
            Map.entry(RealtimeTopic.ROLES, "ROLE_MANAGEMENT"),
            Map.entry(RealtimeTopic.MASTER_DATA, "MASTER_DATA"),
            Map.entry(RealtimeTopic.ERROR_LOGS, "ERROR_LOGS"),
            Map.entry(RealtimeTopic.EMAIL_SETTINGS, "EMAIL_SETTINGS"),
            Map.entry(RealtimeTopic.DB_BACKUP, "DB_BACKUP"),
            Map.entry(RealtimeTopic.SETTINGS, "SETTINGS")
    );

    private static final Set<String> ALWAYS_ALLOWED_TOPICS = Set.of(
            RealtimeTopic.NOTIFICATIONS,
            RealtimeTopic.PERMISSIONS,
            RealtimeTopic.APP_SETTINGS,
            RealtimeTopic.PRESENCE
    );

    private final JwtUtils jwtUtils;
    private final UserRepository userRepository;
    private final PermissionService permissionService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, SessionEntry> sessions = new ConcurrentHashMap<>();
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @Value("${app.websocket.enabled:true}")
    private boolean enabled;

    @Value("${app.websocket.max-idle-timeout-ms:120000}")
    private long maxIdleTimeoutMs;

    private record SessionEntry(Session session, String username) {}

    private record UserAccessSnapshot(boolean active, Set<String> viewPages) {}

    public RealtimeEventService(
            JwtUtils jwtUtils,
            UserRepository userRepository,
            PermissionService permissionService
    ) {
        this.jwtUtils = jwtUtils;
        this.userRepository = userRepository;
        this.permissionService = permissionService;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public long getMaxIdleTimeoutMs() {
        return maxIdleTimeoutMs;
    }

    public String authenticateToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            return null;
        }
        String trimmed = token.trim();
        if (!jwtUtils.validateJwtToken(trimmed)) {
            return null;
        }
        String username = jwtUtils.getUserNameFromJwtToken(trimmed);
        if (username == null || username.isBlank()) {
            return null;
        }
        User dbUser = userRepository.findUserByUsername(username);
        if (dbUser == null || Boolean.FALSE.equals(dbUser.getIsActive())) {
            return null;
        }
        String tokenFingerprint = jwtUtils.getPasswordFingerprintFromJwtToken(trimmed);
        String currentHash = dbUser.getPassword();
        String currentFingerprint = currentHash != null && currentHash.length() > 8
                ? currentHash.substring(currentHash.length() - 8)
                : "";
        boolean fingerprintValid = tokenFingerprint == null
                || tokenFingerprint.isEmpty()
                || currentFingerprint.equals(tokenFingerprint);
        return fingerprintValid ? username : null;
    }

    public boolean isUserOnline(String username) {
        if (username == null || username.isBlank()) {
            return false;
        }
        for (SessionEntry entry : sessions.values()) {
            if (username.equals(entry.username()) && entry.session().isOpen()) {
                return true;
            }
        }
        return false;
    }

    public void registerSession(Session session, String username) {
        session.setMaxIdleTimeout(maxIdleTimeoutMs);
        sessions.put(session.getId(), new SessionEntry(session, username));
        logger.debug("WebSocket client connected [user={}, sessionId={}, total={}]",
                username, session.getId(), sessions.size());
        sendPayloadAsync(session, buildControlPayload(TYPE_CONNECTED, username));
        touchLastSeenAndBroadcast(username, "CONNECT");
    }

    public void unregisterSession(String sessionId) {
        if (sessionId == null) {
            return;
        }
        SessionEntry removed = sessions.remove(sessionId);
        if (removed != null) {
            logger.debug("WebSocket client disconnected [user={}, sessionId={}, total={}]",
                    removed.username(), sessionId, sessions.size());
            touchLastSeenAndBroadcast(removed.username(), "DISCONNECT");
        }
    }

    private void touchLastSeenAndBroadcast(String username, String eventKind) {
        if (username == null || username.isBlank()) {
            return;
        }
        virtualExecutor.execute(() -> {
            try {
                User dbUser = userRepository.findUserByUsername(username);
                if (dbUser != null) {
                    dbUser.setLastSeenAt(LocalDateTime.now(ZoneId.systemDefault()));
                    userRepository.save(dbUser);
                }
            } catch (RuntimeException ex) {
                logger.debug("Failed to update last_seen_at for [{}]: {}", username, ex.getMessage());
            }
            broadcastTopics(Set.of(RealtimeTopic.PRESENCE), eventKind, "/api/users/my-team", username);
        });
    }

    public void handleClientMessage(Session session, String message) {
        if (message == null || session == null || !session.isOpen()) {
            return;
        }
        String trimmed = message.trim();
        if ("PING".equalsIgnoreCase(trimmed) || trimmed.contains("\"PING\"")) {
            sendPayloadAsync(session, buildControlPayload(TYPE_PONG, null));
        }
    }

    public void broadcastTopics(Set<String> topics, String method, String path, String actor) {
        if (!enabled || topics == null || topics.isEmpty() || sessions.isEmpty()) {
            return;
        }
        String ts = Instant.now(Clock.systemUTC()).atOffset(ZoneOffset.UTC).toString();
        Set<String> normalizedTopics = new LinkedHashSet<>();
        for (String topic : topics) {
            if (topic != null && !topic.isBlank()) {
                normalizedTopics.add(topic.toUpperCase(Locale.ENGLISH));
            }
        }
        if (normalizedTopics.isEmpty()) {
            return;
        }
        virtualExecutor.execute(() -> dispatchFilteredToSessions(normalizedTopics, method, path, actor, ts));
    }

    public void sendTopicsToUsers(Set<String> targetUsernames, Set<String> topics, String method, String path, String actor) {
        sendTopicsToUsers(targetUsernames, topics, method, path, actor, null);
    }

    public void sendTopicsToUsers(
            Set<String> targetUsernames,
            Set<String> topics,
            String method,
            String path,
            String actor,
            Map<String, Object> payload
    ) {
        if (!enabled || targetUsernames == null || targetUsernames.isEmpty() || topics == null || topics.isEmpty() || sessions.isEmpty()) {
            return;
        }
        String ts = Instant.now(Clock.systemUTC()).atOffset(ZoneOffset.UTC).toString();
        Set<String> normalizedTopics = new LinkedHashSet<>();
        for (String topic : topics) {
            if (topic != null && !topic.isBlank()) {
                normalizedTopics.add(topic.toUpperCase(Locale.ENGLISH));
            }
        }
        if (normalizedTopics.isEmpty()) {
            return;
        }
        Set<String> targetSet = Set.copyOf(targetUsernames);
        virtualExecutor.execute(() -> {
            RealtimeEvent event = new RealtimeEvent(TYPE_DATA_CHANGED, normalizedTopics, method, path, actor, ts, payload);
            String json = serializeSafely(event);
            if (json == null) {
                return;
            }
            for (Map.Entry<String, SessionEntry> entry : sessions.entrySet()) {
                if (!targetSet.contains(entry.getValue().username())) {
                    continue;
                }
                Session session = entry.getValue().session();
                if (!session.isOpen()) {
                    sessions.remove(entry.getKey());
                    continue;
                }
                sendPayloadAsync(session, json);
            }
        });
    }

    private void dispatchFilteredToSessions(
            Set<String> requestedTopics,
            String method,
            String path,
            String actor,
            String ts
    ) {
        Map<String, UserAccessSnapshot> accessCache = new HashMap<>();
        for (Map.Entry<String, SessionEntry> entry : sessions.entrySet()) {
            Session session = entry.getValue().session();
            String username = entry.getValue().username();
            if (!session.isOpen()) {
                sessions.remove(entry.getKey());
                continue;
            }
            UserAccessSnapshot access = accessCache.computeIfAbsent(username, this::loadUserAccess);
            if (!access.active()) {
                evictDeactivatedSession(entry.getKey(), session);
                continue;
            }
            Set<String> permittedTopics = filterTopicsForUser(requestedTopics, access.viewPages());
            if (permittedTopics.isEmpty()) {
                continue;
            }
            RealtimeEvent event = new RealtimeEvent(TYPE_DATA_CHANGED, permittedTopics, method, path, actor, ts);
            String json = serializeSafely(event);
            sendPayloadAsync(session, json);
        }
    }

    private UserAccessSnapshot loadUserAccess(String username) {
        User dbUser = userRepository.findUserByUsername(username);
        if (dbUser == null || Boolean.FALSE.equals(dbUser.getIsActive())) {
            return new UserAccessSnapshot(false, Set.of());
        }
        List<PermissionDTO> permissions = permissionService.getCurrentUserPermissions(username);
        Set<String> viewPages = new LinkedHashSet<>();
        for (PermissionDTO dto : permissions) {
            if (dto != null
                    && ACTION_VIEW.equalsIgnoreCase(dto.getActionName())
                    && Boolean.TRUE.equals(dto.getIsAllowed())
                    && dto.getPageName() != null) {
                viewPages.add(dto.getPageName().toUpperCase(Locale.ENGLISH));
            }
        }
        return new UserAccessSnapshot(true, viewPages);
    }

    private Set<String> filterTopicsForUser(Set<String> requestedTopics, Set<String> viewPages) {
        Set<String> allowed = new LinkedHashSet<>();
        if (requestedTopics.contains(RealtimeTopic.ALL)) {
            allowed.addAll(ALWAYS_ALLOWED_TOPICS);
            for (Map.Entry<String, String> mapping : TOPIC_TO_PAGE.entrySet()) {
                if (viewPages.contains(mapping.getValue())) {
                    allowed.add(mapping.getKey());
                }
            }
            return allowed;
        }
        for (String topic : requestedTopics) {
            if (ALWAYS_ALLOWED_TOPICS.contains(topic)) {
                allowed.add(topic);
                continue;
            }
            String requiredPage = TOPIC_TO_PAGE.get(topic);
            if (requiredPage != null && viewPages.contains(requiredPage)) {
                allowed.add(topic);
            }
        }
        return allowed;
    }

    private void evictDeactivatedSession(String sessionId, Session session) {
        sessions.remove(sessionId);
        try {
            if (session.isOpen()) {
                session.close(new CloseReason(CloseReason.CloseCodes.VIOLATED_POLICY, "Account deactivated"));
            }
        } catch (IOException ignored) {
            // Session already closing or disconnected
        }
    }

    @Scheduled(
            fixedDelayString = "${app.websocket.heartbeat-ms:30000}",
            initialDelayString = "${app.websocket.heartbeat-ms:30000}"
    )
    public void sendHeartbeat() {
        if (!enabled || sessions.isEmpty()) {
            return;
        }
        String pingJson = buildControlPayload(TYPE_PING, null);
        if (pingJson == null) {
            return;
        }
        Map<String, Boolean> activeCache = new HashMap<>();
        for (Map.Entry<String, SessionEntry> entry : sessions.entrySet()) {
            Session session = entry.getValue().session();
            String username = entry.getValue().username();
            if (!session.isOpen()) {
                sessions.remove(entry.getKey());
                continue;
            }
            boolean isActive = activeCache.computeIfAbsent(username, this::isUserActive);
            if (!isActive) {
                evictDeactivatedSession(entry.getKey(), session);
                continue;
            }
            sendPayloadAsync(session, pingJson);
        }
    }

    private boolean isUserActive(String username) {
        User dbUser = userRepository.findUserByUsername(username);
        return dbUser != null && !Boolean.FALSE.equals(dbUser.getIsActive());
    }

    public int getConnectedCount() {
        return sessions.size();
    }

    private void sendPayloadAsync(Session session, String json) {
        if (session == null || json == null || !session.isOpen()) {
            return;
        }
        virtualExecutor.execute(() -> sendSynchronized(session, json));
    }

    private void sendSynchronized(Session session, String json) {
        try {
            synchronized (session) {
                if (session.isOpen()) {
                    session.getBasicRemote().sendText(json);
                }
            }
        } catch (IOException | IllegalStateException ex) {
            logger.debug("Closing unreachable WebSocket session {}: {}", session.getId(), ex.getMessage());
            closeQuietly(session);
            sessions.remove(session.getId());
        }
    }

    private void closeQuietly(Session session) {
        try {
            if (session.isOpen()) {
                session.close(new CloseReason(CloseReason.CloseCodes.GOING_AWAY, "Connection reset"));
            }
        } catch (IOException ignored) {
            // Session already closing or disconnected
        }
    }

    private String buildControlPayload(String type, String user) {
        Map<String, Object> payload = user != null
                ? Map.of("type", type, "user", user, "timestamp", Instant.now(Clock.systemUTC()).toString())
                : Map.of("type", type, "timestamp", Instant.now(Clock.systemUTC()).toString());
        return serializeSafely(payload);
    }

    private String serializeSafely(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            logger.warn("Failed to serialize WebSocket payload: {}", ex.getMessage());
            return null;
        }
    }

    @PreDestroy
    public void shutdown() {
        for (SessionEntry entry : sessions.values()) {
            closeQuietly(entry.session());
        }
        sessions.clear();
        virtualExecutor.shutdownNow();
    }
}
