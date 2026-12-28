package com.krs.backend.websocket;

import java.util.Set;

public record RealtimeEvent(
        String type,
        Set<String> topics,
        String method,
        String path,
        String actor,
        String timestamp
) {
}
