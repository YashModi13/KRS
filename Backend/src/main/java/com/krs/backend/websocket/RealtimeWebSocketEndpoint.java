package com.krs.backend.websocket;

import jakarta.websocket.CloseReason;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.MessageHandler;
import jakarta.websocket.Session;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public class RealtimeWebSocketEndpoint extends Endpoint {

    private final RealtimeEventService realtimeEventService;

    public RealtimeWebSocketEndpoint(RealtimeEventService realtimeEventService) {
        this.realtimeEventService = realtimeEventService;
    }

    @Override
    public void onOpen(Session session, EndpointConfig config) {
        String token = extractQueryParam(session, "token");
        String username = realtimeEventService.authenticateToken(token);
        if (username == null) {
            closeUnauthorized(session);
            return;
        }
        realtimeEventService.registerSession(session, username);
        session.addMessageHandler(new MessageHandler.Whole<String>() {
            @Override
            public void onMessage(String message) {
                realtimeEventService.handleClientMessage(session, message);
            }
        });
    }

    @Override
    public void onClose(Session session, CloseReason closeReason) {
        realtimeEventService.unregisterSession(session != null ? session.getId() : null);
    }

    @Override
    public void onError(Session session, Throwable throwable) {
        realtimeEventService.unregisterSession(session != null ? session.getId() : null);
    }

    private String extractQueryParam(Session session, String name) {
        Map<String, List<String>> params = session.getRequestParameterMap();
        if (params == null) {
            return null;
        }
        List<String> values = params.get(name);
        if (values == null || values.isEmpty()) {
            return null;
        }
        return values.get(0);
    }

    private void closeUnauthorized(Session session) {
        try {
            session.close(new CloseReason(CloseReason.CloseCodes.VIOLATED_POLICY, "Unauthorized"));
        } catch (IOException ignored) {
            // Connection already closed during rejection
        }
    }
}
