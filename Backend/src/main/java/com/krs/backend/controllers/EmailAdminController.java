package com.krs.backend.controllers;

import com.krs.backend.models.EmailConfig;
import com.krs.backend.models.EmailTemplate;
import com.krs.backend.services.EmailService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/admin/email")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class EmailAdminController {

    private final EmailService emailService;

    @Value("${app.messages.email.test-sent:Test email sent successfully to %s.}")
    private String testEmailSentMsg;

    public EmailAdminController(EmailService emailService) {
        this.emailService = emailService;
    }

    @GetMapping("/config")
    public ResponseEntity<EmailConfig> getConfig() {
        return ResponseEntity.ok(emailService.getConfig());
    }

    @PutMapping("/config")
    public ResponseEntity<EmailConfig> updateConfig(@RequestBody EmailConfig config) {
        return ResponseEntity.ok(emailService.updateConfig(config));
    }

    @GetMapping("/quota")
    public ResponseEntity<Map<String, Object>> getQuotaSummary() {
        return ResponseEntity.ok(emailService.getQuotaSummary());
    }

    @PostMapping("/test")
    public ResponseEntity<Map<String, Object>> sendTestEmail(@RequestBody Map<String, String> body, Principal principal) {
        String recipient = body.get("email");
        if (recipient == null || recipient.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Recipient email is required."));
        }
        String senderUser = principal != null ? principal.getName() : "superadmin";
        Map<String, String> vars = new HashMap<>();
        vars.put("USERNAME", senderUser);
        try {
            emailService.sendTemplatedEmail("TEST_EMAIL", recipient.trim(), vars, senderUser);
            return ResponseEntity.ok(Map.of("message", String.format(testEmailSentMsg, recipient.trim())));
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/templates")
    public ResponseEntity<List<EmailTemplate>> getTemplates() {
        return ResponseEntity.ok(emailService.getAllTemplates());
    }

    @PostMapping("/templates")
    public ResponseEntity<Object> createTemplate(@RequestBody EmailTemplate template) {
        try {
            return ResponseEntity.ok(emailService.createTemplate(template));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/templates/{id}")
    public ResponseEntity<Object> updateTemplate(@PathVariable Long id, @RequestBody EmailTemplate template) {
        try {
            return ResponseEntity.ok(emailService.updateTemplate(id, template));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @DeleteMapping("/templates/{id}")
    public ResponseEntity<Object> deleteTemplate(@PathVariable Long id) {
        try {
            emailService.deleteTemplate(id);
            return ResponseEntity.ok(Map.of("success", true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/logs")
    public ResponseEntity<Map<String, Object>> getLogs(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return ResponseEntity.ok(emailService.getRecentLogs(limit, offset));
    }
}
