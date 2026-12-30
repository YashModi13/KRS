package com.krs.backend.controllers;

import com.krs.backend.services.AiAssistantService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/ai")
public class AiAssistantController {

    private final AiAssistantService aiAssistantService;

    @Value("${app.messages.ai.settings-saved:AI Assistant settings saved successfully.}")
    private String settingsSavedMsg;

    public AiAssistantController(AiAssistantService aiAssistantService) {
        this.aiAssistantService = aiAssistantService;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus(Principal principal) {
        if (principal == null || principal.getName() == null) {
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok(aiAssistantService.getStatusDtoForUser(principal.getName()));
    }

    @GetMapping("/sessions")
    public ResponseEntity<Object> getSessions(Principal principal) {
        if (principal == null || principal.getName() == null) {
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok(aiAssistantService.listUserSessions(principal.getName()));
    }

    @GetMapping("/sessions/{sessionId}/messages")
    public ResponseEntity<Object> getSessionMessages(@PathVariable Long sessionId, Principal principal) {
        if (principal == null || principal.getName() == null) {
            return ResponseEntity.status(401).build();
        }
        try {
            return ResponseEntity.ok(aiAssistantService.getSessionMessages(sessionId, principal.getName()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<Object> deleteSession(@PathVariable Long sessionId, Principal principal) {
        if (principal == null || principal.getName() == null) {
            return ResponseEntity.status(401).build();
        }
        try {
            aiAssistantService.deleteSession(sessionId, principal.getName());
            return ResponseEntity.ok(Map.of("deleted", true));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/sessions")
    public ResponseEntity<Object> deleteAllSessions(Principal principal) {
        if (principal == null || principal.getName() == null) {
            return ResponseEntity.status(401).build();
        }
        aiAssistantService.deleteAllSessions(principal.getName());
        return ResponseEntity.ok(Map.of("deleted", true));
    }

    @PostMapping("/chat")
    @SuppressWarnings("unchecked")
    public ResponseEntity<Object> chat(@RequestBody Map<String, Object> body, Principal principal) {
        if (principal == null || principal.getName() == null) {
            return ResponseEntity.status(401).build();
        }
        try {
            String message = body != null && body.get("message") != null ? String.valueOf(body.get("message")) : "";
            String timeZone = body != null && body.get("timeZone") != null ? String.valueOf(body.get("timeZone")) : null;
            Long sessionId = null;
            if (body != null && body.get("sessionId") instanceof Number num) {
                sessionId = num.longValue();
            }
            List<Map<String, String>> history = null;
            if (body != null && body.get("history") instanceof List<?> rawList) {
                history = (List<Map<String, String>>) rawList;
            }
            return ResponseEntity.ok(aiAssistantService.chat(sessionId, message, history, principal.getName(), timeZone));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @GetMapping("/settings")
    @PreAuthorize("@rbac.can('SETTINGS', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getSettings() {
        return ResponseEntity.ok(aiAssistantService.getSettingsDto());
    }

    @PutMapping("/settings")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT') and hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> updateSettings(@RequestBody Map<String, Object> payload, Principal principal) {
        String actor = principal != null ? principal.getName() : "System Admin";
        try {
            Map<String, Object> saved = aiAssistantService.updateSettings(payload, actor);
            return ResponseEntity.ok(Map.of("settings", saved, "message", settingsSavedMsg));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PostMapping("/settings/test")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT') and hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> testConnection(@RequestBody(required = false) Map<String, Object> payload) {
        try {
            return ResponseEntity.ok(aiAssistantService.testConnection(payload));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PostMapping("/settings/models")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT') and hasRole('SUPER_ADMIN')")
    public ResponseEntity<Object> listModels(@RequestBody(required = false) Map<String, Object> payload) {
        try {
            return ResponseEntity.ok(aiAssistantService.listAvailableModels(payload));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }
}
