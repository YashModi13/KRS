package com.krs.backend.controllers;

import com.krs.backend.models.AppSettings;
import com.krs.backend.services.AppSettingsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.Principal;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
public class AppSettingsController {

    private final AppSettingsService appSettingsService;

    @Value("${app.messages.settings.saved:Application settings updated successfully.}")
    private String savedMsg;

    @Value("${app.messages.settings.logo-uploaded:Application logo updated successfully.}")
    private String logoUploadedMsg;

    @Value("${app.messages.settings.logo-reset:Application logo reset to default.}")
    private String logoResetMsg;

    public AppSettingsController(AppSettingsService appSettingsService) {
        this.appSettingsService = appSettingsService;
    }

    // Public read endpoints so the Login page displays dynamic branding & logo before auth
    @GetMapping("/api/public/app-settings")
    public ResponseEntity<Map<String, Object>> getPublicSettings() {
        return ResponseEntity.ok(appSettingsService.getPublicSettingsDto());
    }

    @GetMapping("/api/public/app-settings/logo")
    public ResponseEntity<Resource> getPublicLogo() {
        try {
            AppSettingsService.LogoResource logo = appSettingsService.loadLogoResource();
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(logo.contentType()))
                    .cacheControl(CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic())
                    .body(logo.resource());
        } catch (IOException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    // RBAC-protected Settings endpoints
    @GetMapping("/api/settings")
    @PreAuthorize("@rbac.can('SETTINGS', 'VIEW')")
    public ResponseEntity<Map<String, Object>> getSettings() {
        return ResponseEntity.ok(appSettingsService.getPublicSettingsDto());
    }

    @PutMapping("/api/settings")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT')")
    public ResponseEntity<Object> updateSettings(@RequestBody AppSettings incoming, Principal principal) {
        String actor = principal != null ? principal.getName() : "System Admin";
        try {
            Map<String, Object> updated = appSettingsService.updateSettings(incoming, actor);
            return ResponseEntity.ok(Map.of("settings", updated, "message", savedMsg));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage(), "error", ex.getMessage()));
        }
    }

    @PostMapping("/api/settings/logo")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT')")
    public ResponseEntity<Object> uploadLogo(@RequestParam("file") MultipartFile file, Principal principal) {
        String actor = principal != null ? principal.getName() : "System Admin";
        try {
            Map<String, Object> updated = appSettingsService.uploadLogo(file, actor);
            return ResponseEntity.ok(Map.of("settings", updated, "message", logoUploadedMsg));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage(), "error", ex.getMessage()));
        } catch (IOException ex) {
            return ResponseEntity.internalServerError().body(Map.of("message", "Failed to store logo: " + ex.getMessage()));
        }
    }

    @DeleteMapping("/api/settings/logo")
    @PreAuthorize("@rbac.can('SETTINGS', 'EDIT')")
    public ResponseEntity<Map<String, Object>> resetLogo(Principal principal) {
        String actor = principal != null ? principal.getName() : "System Admin";
        Map<String, Object> updated = appSettingsService.resetLogo(actor);
        return ResponseEntity.ok(Map.of("settings", updated, "message", logoResetMsg));
    }
}
