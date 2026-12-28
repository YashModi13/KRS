package com.krs.backend.websocket;

import java.util.Map;
import java.util.Set;

public record RealtimeEvent(
        String type,
        Set<String> topics,
        String method,
        String path,
        String actor,
        String timestamp,
        Map<String, Object> payload
) {
    public RealtimeEvent(String type, Set<String> topics, String method, String path, String actor, String timestamp) {
        this(type, topics, method, path, actor, timestamp, null);
    }
}
