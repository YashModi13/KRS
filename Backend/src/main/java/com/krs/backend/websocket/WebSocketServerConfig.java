package com.krs.backend.websocket;

import jakarta.servlet.ServletContext;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.server.ServerContainer;
import jakarta.websocket.server.ServerEndpointConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.web.context.ServletContextAware;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

@Configuration
public class WebSocketServerConfig implements ServletContextAware {

    private static final Logger logger = LoggerFactory.getLogger(WebSocketServerConfig.class);

    private final RealtimeEventService realtimeEventService;
    private final AtomicBoolean registered = new AtomicBoolean(false);
    private ServletContext servletContext;

    @Value("${app.websocket.enabled:true}")
    private boolean enabled;

    @Value("${app.websocket.path:/ws/updates}")
    private String wsPath;

    @Value("${app.cors.origins:*}")
    private String corsOrigins;

    public WebSocketServerConfig(RealtimeEventService realtimeEventService) {
        this.realtimeEventService = realtimeEventService;
    }

    @Override
    public void setServletContext(ServletContext servletContext) {
        this.servletContext = servletContext;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void registerWebSocketEndpoint() {
        if (!enabled || registered.get()) {
            return;
        }
        if (servletContext == null) {
            logger.warn("ServletContext not available; WebSocket endpoint '{}' was not registered.", wsPath);
            return;
        }
        Object attr = servletContext.getAttribute(ServerContainer.class.getName());
        if (!(attr instanceof ServerContainer serverContainer)) {
            logger.warn("Jakarta WebSocket ServerContainer not found; endpoint '{}' was not registered.", wsPath);
            return;
        }
        List<String> allowedPatterns = Arrays.stream(corsOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        ServerEndpointConfig.Configurator configurator = new ServerEndpointConfig.Configurator() {
            @Override
            public <T> T getEndpointInstance(Class<T> endpointClass) {
                return endpointClass.cast(new RealtimeWebSocketEndpoint(realtimeEventService));
            }

            @Override
            public boolean checkOrigin(String originHeaderValue) {
                return isOriginAllowed(originHeaderValue, allowedPatterns);
            }
        };

        ServerEndpointConfig config = ServerEndpointConfig.Builder
                .create(RealtimeWebSocketEndpoint.class, wsPath)
                .configurator(configurator)
                .build();

        try {
            serverContainer.addEndpoint(config);
            registered.set(true);
            logger.info("Real-time WebSocket endpoint registered at '{}'.", wsPath);
        } catch (DeploymentException ex) {
            logger.error("Failed to register WebSocket endpoint '{}': {}", wsPath, ex.getMessage(), ex);
        }
    }

    private boolean isOriginAllowed(String origin, List<String> allowedPatterns) {
        if (origin == null || origin.isBlank()) {
            return true;
        }
        String lowerOrigin = origin.trim().toLowerCase(Locale.ENGLISH);
        for (String pattern : allowedPatterns) {
            String lowerPattern = pattern.toLowerCase(Locale.ENGLISH);
            if ("*".equals(lowerPattern) || lowerPattern.equals(lowerOrigin)) {
                return true;
            }
            if (lowerPattern.contains("*")) {
                String regex = "^" + lowerPattern.replace(".", "\\.").replace("*", ".*") + "$";
                if (lowerOrigin.matches(regex)) {
                    return true;
                }
            }
        }
        return false;
    }
}
