package com.krs.backend.services;

import com.krs.backend.models.AppSettings;
import com.krs.backend.repositories.AppSettingsRepository;
import com.krs.backend.websocket.RealtimeEventService;
import com.krs.backend.websocket.RealtimeTopic;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class AppSettingsService {

    private static final Set<String> ALLOWED_LOGO_TYPES = Set.of(
            "image/png", "image/jpeg", "image/jpg", "image/webp"
    );

    private static final Set<String> ALLOWED_NOTIFICATION_SOUNDS = Set.of(
            "CLASSIC_CHIME", "SOFT_PING", "BELL_RING", "DIGITAL_POP", "WARM_MARIMBA", "GENTLE_DROP",
            "GLASS_CHIME", "BRIGHT_DING", "SONAR_PULSE", "HAPPY_CHORD", "SOFT_KNOCK", "EXECUTIVE_ALERT"
    );

    private static final Map<String, String> EXT_BY_CONTENT_TYPE = Map.of(
            "image/png", ".png",
            "image/jpeg", ".jpg",
            "image/jpg", ".jpg",
            "image/webp", ".webp"
    );

    private final AppSettingsRepository repository;
    private final S3StorageService s3StorageService;
    private final RealtimeEventService realtimeEventService;

    @Value("${app.name:KRS Construction}")
    private String defaultAppName;

    @Value("${app.settings.default-org-title:Gujarat PWD}")
    private String defaultOrgTitle;

    @Value("${app.settings.default-fiscal-year:2026-2027}")
    private String defaultFiscalYear;

    @Value("${app.settings.default-login-tagline:Enterprise Project Management & PWD Tracking Platform}")
    private String defaultLoginTagline;

    @Value("${app.settings.default-login-footer:© 2026 Gujarat PWD. All rights reserved.}")
    private String defaultLoginFooter;

    @Value("${app.settings.default-notification-sound:CLASSIC_CHIME}")
    private String defaultNotificationSound;

    @Value("${app.settings.logo-s3-prefix:branding}")
    private String logoS3Prefix;

    @Value("${app.settings.logo-local-dir:uploads/branding}")
    private String logoLocalDir;

    @Value("${app.settings.logo-max-size-bytes:2097152}")
    private long logoMaxSizeBytes;

    @Value("${app.messages.settings.logo-invalid-type:Only PNG, JPG, JPEG, or WEBP image files are allowed for the logo.}")
    private String invalidLogoTypeMsg;

    @Value("${app.messages.settings.logo-too-large:Logo image is too large. Maximum allowed size is 2 MB.}")
    private String logoTooLargeMsg;

    @Value("${app.messages.settings.name-required:Application Name is required.}")
    private String nameRequiredMsg;

    @Value("${app.messages.settings.org-required:Organization / Department Title is required.}")
    private String orgRequiredMsg;

    public record LogoResource(Resource resource, String contentType) {}

    public AppSettingsService(
            AppSettingsRepository repository,
            S3StorageService s3StorageService,
            RealtimeEventService realtimeEventService
    ) {
        this.repository = repository;
        this.s3StorageService = s3StorageService;
        this.realtimeEventService = realtimeEventService;
    }

    public Map<String, Object> getPublicSettingsDto() {
        Map<String, Object> dto = toDto(getOrCreateInternal());
        dto.remove("updatedBy");
        return dto;
    }

    public Map<String, Object> updateSettings(AppSettings incoming, String actor) {
        if (incoming == null) {
            throw new IllegalArgumentException("Settings payload is required.");
        }
        String appName = trimOrEmpty(incoming.getAppName());
        String orgTitle = trimOrEmpty(incoming.getOrganizationTitle());
        if (appName.isEmpty()) {
            throw new IllegalArgumentException(nameRequiredMsg);
        }
        if (orgTitle.isEmpty()) {
            throw new IllegalArgumentException(orgRequiredMsg);
        }

        AppSettings current = getOrCreateInternal();
        current.setAppName(clamp(appName, 120));
        current.setOrganizationTitle(clamp(orgTitle, 180));
        current.setDefaultFiscalYear(clamp(hasText(incoming.getDefaultFiscalYear()) ? incoming.getDefaultFiscalYear().trim() : defaultFiscalYear, 20));
        current.setLoginTagline(clamp(hasText(incoming.getLoginTagline()) ? incoming.getLoginTagline().trim() : defaultLoginTagline, 255));
        current.setLoginFooter(clamp(hasText(incoming.getLoginFooter()) ? incoming.getLoginFooter().trim() : defaultLoginFooter, 255));
        current.setNotificationSound(normalizeNotificationSound(incoming.getNotificationSound()));
        current.setUpdatedBy(hasText(actor) ? actor.trim() : "System Admin");
        current.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));

        AppSettings saved = repository.save(current);
        realtimeEventService.broadcastTopics(Set.of(RealtimeTopic.APP_SETTINGS, RealtimeTopic.SETTINGS), "PUT", "/api/settings", current.getUpdatedBy());
        return toDto(saved);
    }

    public Map<String, Object> uploadLogo(MultipartFile file, String actor) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(invalidLogoTypeMsg);
        }
        if (file.getSize() > logoMaxSizeBytes) {
            throw new IllegalArgumentException(logoTooLargeMsg);
        }
        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase(Locale.ENGLISH) : "";
        if (!ALLOWED_LOGO_TYPES.contains(contentType)) {
            throw new IllegalArgumentException(invalidLogoTypeMsg);
        }
        String ext = EXT_BY_CONTENT_TYPE.getOrDefault(contentType, ".png");
        String fileName = "company_logo_" + System.currentTimeMillis() + ext;
        byte[] bytes = file.getBytes();
        if (!isValidImageSignature(bytes, contentType)) {
            throw new IllegalArgumentException(invalidLogoTypeMsg);
        }

        String storagePath;
        if (s3StorageService.isEnabled()) {
            String key = s3StorageService.buildSafeKey(logoS3Prefix, fileName);
            storagePath = s3StorageService.uploadObject(key, new ByteArrayInputStream(bytes), bytes.length, contentType);
        } else {
            Path dir = Paths.get(logoLocalDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path target = dir.resolve(fileName);
            Files.write(target, bytes);
            storagePath = target.toString();
        }

        AppSettings current = getOrCreateInternal();
        String oldPath = current.getLogoStoragePath();
        current.setLogoStoragePath(storagePath);
        current.setLogoContentType("image/jpg".equals(contentType) ? "image/jpeg" : contentType);
        current.setUpdatedBy(hasText(actor) ? actor.trim() : "System Admin");
        current.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));

        AppSettings saved = repository.save(current);
        deleteLogoFileQuietly(oldPath);
        realtimeEventService.broadcastTopics(Set.of(RealtimeTopic.APP_SETTINGS, RealtimeTopic.SETTINGS), "POST", "/api/settings/logo", current.getUpdatedBy());
        return toDto(saved);
    }

    public Map<String, Object> resetLogo(String actor) {
        AppSettings current = getOrCreateInternal();
        String oldPath = current.getLogoStoragePath();
        current.setLogoStoragePath(null);
        current.setLogoContentType(null);
        current.setUpdatedBy(hasText(actor) ? actor.trim() : "System Admin");
        current.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));

        AppSettings saved = repository.save(current);
        deleteLogoFileQuietly(oldPath);
        realtimeEventService.broadcastTopics(Set.of(RealtimeTopic.APP_SETTINGS, RealtimeTopic.SETTINGS), "DELETE", "/api/settings/logo", current.getUpdatedBy());
        return toDto(saved);
    }

    public LogoResource loadLogoResource() throws IOException {
        AppSettings current = getOrCreateInternal();
        String storedPath = current.getLogoStoragePath();
        if (!hasText(storedPath)) {
            throw new FileNotFoundException("No custom logo configured.");
        }
        String contentType = hasText(current.getLogoContentType()) ? current.getLogoContentType() : "image/jpeg";
        if (s3StorageService.isS3Reference(storedPath)) {
            return new LogoResource(
                    new InputStreamResource(s3StorageService.openObjectStream(s3StorageService.extractKey(storedPath))),
                    contentType
            );
        }
        Path path = Paths.get(storedPath).normalize();
        Resource resource = new UrlResource(path.toUri());
        if (resource.exists() && resource.isReadable()) {
            return new LogoResource(resource, contentType);
        }
        throw new FileNotFoundException("Stored custom logo file not found.");
    }

    private AppSettings getOrCreateInternal() {
        return repository.findById(AppSettings.SINGLETON_ID).orElseGet(() -> {
            AppSettings defaults = AppSettings.builder()
                    .id(AppSettings.SINGLETON_ID)
                    .appName(defaultAppName)
                    .organizationTitle(defaultOrgTitle)
                    .defaultFiscalYear(defaultFiscalYear)
                    .loginTagline(defaultLoginTagline)
                    .loginFooter(defaultLoginFooter)
                    .notificationSound(normalizeNotificationSound(defaultNotificationSound))
                    .updatedBy("System")
                    .updatedAt(LocalDateTime.now(ZoneId.systemDefault()))
                    .build();
            return repository.save(defaults);
        });
    }

    private Map<String, Object> toDto(AppSettings settings) {
        Map<String, Object> dto = new LinkedHashMap<>();
        boolean hasCustomLogo = hasText(settings.getLogoStoragePath());
        dto.put("appName", settings.getAppName());
        dto.put("organizationTitle", settings.getOrganizationTitle());
        dto.put("defaultFiscalYear", settings.getDefaultFiscalYear());
        dto.put("loginTagline", settings.getLoginTagline());
        dto.put("loginFooter", settings.getLoginFooter());
        dto.put("notificationSound", normalizeNotificationSound(settings.getNotificationSound()));
        dto.put("hasCustomLogo", hasCustomLogo);
        dto.put("updatedBy", settings.getUpdatedBy());
        dto.put("updatedAt", settings.getUpdatedAt());
        ZoneId serverZone = ZoneId.systemDefault();
        dto.put("serverTimeZone", serverZone.getId());
        dto.put("serverUtcOffset", serverZone.getRules().getOffset(Instant.now(Clock.systemUTC())).getId());
        return dto;
    }

    private void deleteLogoFileQuietly(String storedPath) {
        if (!hasText(storedPath)) {
            return;
        }
        if (s3StorageService.isS3Reference(storedPath)) {
            s3StorageService.deleteObject(s3StorageService.extractKey(storedPath));
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(storedPath).normalize());
        } catch (IOException ex) {
            log.warn("Could not delete old local logo '{}': {}", storedPath, ex.getMessage());
        }
    }

    private String normalizeNotificationSound(String raw) {
        if (!hasText(raw)) {
            return ALLOWED_NOTIFICATION_SOUNDS.contains(defaultNotificationSound)
                    ? defaultNotificationSound
                    : "CLASSIC_CHIME";
        }
        String upper = raw.trim().toUpperCase(Locale.ENGLISH);
        if (!ALLOWED_NOTIFICATION_SOUNDS.contains(upper)) {
            return "CLASSIC_CHIME";
        }
        return upper;
    }

    private boolean isValidImageSignature(byte[] bytes, String contentType) {
        if (bytes == null || bytes.length < 12) {
            return false;
        }
        if ("image/png".equals(contentType)) {
            return (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47;
        }
        if ("image/jpeg".equals(contentType) || "image/jpg".equals(contentType)) {
            return (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
        }
        if ("image/webp".equals(contentType)) {
            return bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
        }
        return false;
    }

    private String trimOrEmpty(String val) {
        return val == null ? "" : val.trim();
    }

    private String clamp(String val, int maxLen) {
        return val.length() > maxLen ? val.substring(0, maxLen) : val;
    }

    private boolean hasText(String val) {
        return val != null && !val.trim().isEmpty();
    }
}
