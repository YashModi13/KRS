package com.krs.backend.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krs.backend.models.AppSettings;
import com.krs.backend.models.EmailConfig;
import com.krs.backend.models.EmailLog;
import com.krs.backend.models.EmailTemplate;
import com.krs.backend.repositories.AppSettingsRepository;
import com.krs.backend.repositories.EmailConfigRepository;
import com.krs.backend.repositories.EmailLogRepository;
import com.krs.backend.repositories.EmailTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class EmailService {

    private static final Logger logger = LoggerFactory.getLogger(EmailService.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String STATUS_SENT = "SENT";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_LIMIT_REACHED = "LIMIT_REACHED";

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final EmailConfigRepository emailConfigRepository;
    private final EmailTemplateRepository emailTemplateRepository;
    private final EmailLogRepository emailLogRepository;
    private final AppSettingsRepository appSettingsRepository;

    @Value("${app.name:KRS Construction}")
    private String appName;

    @Value("${app.settings.default-org-title:Gujarat PWD}")
    private String defaultOrgTitle;

    @Value("${app.public.backend-url:https://krs-backend-uv4l.onrender.com}")
    private String publicBackendUrl;

    @Value("${brevo.api.key:}")
    private String brevoApiKey;

    @Value("${brevo.api.url:https://api.brevo.com/v3/smtp/email}")
    private String defaultBrevoApiUrl;

    @Value("${brevo.sender.name:KRS Construction}")
    private String defaultSenderName;

    @Value("${brevo.sender.email:sbkrs007@gmail.com}")
    private String defaultSenderEmail;

    @Value("${brevo.daily-limit:300}")
    private int defaultDailyLimit;

    @Value("${app.email.logo-url:https://krs-construction.vercel.app/assets/logo.jpg}")
    private String defaultLogoUrl;

    @Value("${app.auth.otp.expiry-minutes:10}")
    private int defaultOtpExpiryMinutes;

    @Value("${app.auth.otp.max-attempts:5}")
    private int defaultOtpMaxAttempts;

    @Value("${app.auth.otp.resend-cooldown-seconds:60}")
    private int defaultResendCooldownSeconds;

    @Value("${app.messages.email.daily-limit-reached:Daily email limit (%d/day) has been reached. Try again tomorrow.}")
    private String dailyLimitReachedMsg;

    @Value("${app.messages.email.disabled:Email service is currently disabled by administrator.}")
    private String emailDisabledMsg;

    @Value("${app.messages.email.api-key-missing:Brevo API key is not configured on the server.}")
    private String apiKeyMissingMsg;

    @Value("${app.messages.email.template-not-found:Email template '%s' not found or is inactive.}")
    private String templateNotFoundMsg;

    public EmailService(EmailConfigRepository emailConfigRepository,
                        EmailTemplateRepository emailTemplateRepository,
                        EmailLogRepository emailLogRepository,
                        AppSettingsRepository appSettingsRepository) {
        this.emailConfigRepository = emailConfigRepository;
        this.emailTemplateRepository = emailTemplateRepository;
        this.emailLogRepository = emailLogRepository;
        this.appSettingsRepository = appSettingsRepository;
    }

    @Transactional
    public EmailConfig getConfig() {
        return getOrCreateConfigInternal();
    }

    private EmailConfig getOrCreateConfigInternal() {
        return emailConfigRepository.findById(EmailConfig.SINGLETON_ID)
                .orElseGet(() -> emailConfigRepository.save(EmailConfig.builder()
                        .id(EmailConfig.SINGLETON_ID)
                        .brevoEnabled(Boolean.TRUE)
                        .brevoApiUrl(defaultBrevoApiUrl)
                        .senderName(defaultSenderName)
                        .senderEmail(defaultSenderEmail)
                        .dailyLimit(defaultDailyLimit)
                        .otpExpiryMinutes(defaultOtpExpiryMinutes)
                        .otpMaxAttempts(defaultOtpMaxAttempts)
                        .resendCooldownSeconds(defaultResendCooldownSeconds)
                        .logoUrl(defaultLogoUrl)
                        .updatedAt(LocalDateTime.now(ZoneId.systemDefault()))
                        .build()));
    }

    @Transactional
    public EmailConfig updateConfig(EmailConfig incoming) {
        EmailConfig config = getOrCreateConfigInternal();
        if (incoming.getBrevoEnabled() != null) {
            config.setBrevoEnabled(incoming.getBrevoEnabled());
        }
        if (hasText(incoming.getBrevoApiUrl())) {
            String candidateUrl = incoming.getBrevoApiUrl().trim();
            if (isAllowedBrevoApiUrl(candidateUrl)) {
                config.setBrevoApiUrl(candidateUrl);
            } else {
                throw new IllegalArgumentException("Brevo API URL must use HTTPS and point to api.brevo.com.");
            }
        }
        if (hasText(incoming.getSenderName())) {
            config.setSenderName(incoming.getSenderName().trim());
        }
        if (hasText(incoming.getSenderEmail())) {
            config.setSenderEmail(incoming.getSenderEmail().trim());
        }
        if (incoming.getDailyLimit() != null) {
            config.setDailyLimit(Math.min(Math.max(1, incoming.getDailyLimit()), 5000));
        }
        if (incoming.getOtpExpiryMinutes() != null) {
            config.setOtpExpiryMinutes(Math.min(Math.max(1, incoming.getOtpExpiryMinutes()), 30));
        }
        if (incoming.getOtpMaxAttempts() != null) {
            config.setOtpMaxAttempts(Math.min(Math.max(1, incoming.getOtpMaxAttempts()), 10));
        }
        if (incoming.getResendCooldownSeconds() != null) {
            config.setResendCooldownSeconds(Math.min(Math.max(15, incoming.getResendCooldownSeconds()), 600));
        }
        if (hasText(incoming.getLogoUrl())) {
            String candidateLogo = incoming.getLogoUrl().trim();
            if (!candidateLogo.startsWith("https://") && !candidateLogo.startsWith("http://")) {
                throw new IllegalArgumentException("Fallback logo URL must start with https:// or http://.");
            }
            config.setLogoUrl(candidateLogo);
        }
        return emailConfigRepository.save(config);
    }

    @Transactional
    public Map<String, Object> getQuotaSummary() {
        EmailConfig config = getOrCreateConfigInternal();
        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        long sentToday = emailLogRepository.countBySentDateAndStatus(today, STATUS_SENT);
        long failedToday = emailLogRepository.countBySentDateAndStatus(today, STATUS_FAILED);
        long limitReachedToday = emailLogRepository.countBySentDateAndStatus(today, STATUS_LIMIT_REACHED);
        int dailyLimit = config.getDailyLimit() != null ? config.getDailyLimit() : defaultDailyLimit;
        long remainingToday = Math.max(0L, dailyLimit - sentToday);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("sentToday", sentToday);
        summary.put("failedToday", failedToday);
        summary.put("limitReachedToday", limitReachedToday);
        summary.put("dailyLimit", dailyLimit);
        summary.put("remainingToday", remainingToday);
        summary.put("brevoEnabled", Boolean.TRUE.equals(config.getBrevoEnabled()));
        summary.put("apiKeyConfigured", hasText(brevoApiKey));
        summary.put("apiKeyMasked", maskApiKey(brevoApiKey));
        summary.put("date", today.toString());
        return summary;
    }

    @Transactional
    public void sendTemplatedEmail(String templateCode,
                                   String recipientEmail,
                                   Map<String, String> variables,
                                   String triggeredBy) {
        EmailConfig config = getOrCreateConfigInternal();
        validateEmailDispatchAllowed(config, recipientEmail);

        EmailTemplate template = emailTemplateRepository
                .findByTemplateCodeIgnoreCaseAndIsActiveTrue(templateCode)
                .orElseThrow(() -> new IllegalStateException(String.format(templateNotFoundMsg, templateCode)));

        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        long sentToday = emailLogRepository.countBySentDateAndStatus(today, STATUS_SENT);
        int dailyLimit = config.getDailyLimit() != null ? config.getDailyLimit() : defaultDailyLimit;

        Map<String, String> mergedVars = buildMergedVariables(config, variables);
        String renderedSubject = renderPlaceholders(template.getSubject(), mergedVars, false);
        String renderedHtml = renderPlaceholders(template.getHtmlBody(), mergedVars, true);

        // Redact live OTP values before storing in email_logs so audit viewers cannot bypass 2FA
        String logSubject = renderedSubject;
        String logHtml = renderedHtml;
        if (("LOGIN_OTP".equalsIgnoreCase(template.getTemplateCode())
                || "PASSWORD_RESET_OTP".equalsIgnoreCase(template.getTemplateCode()))
                && mergedVars.containsKey("OTP_CODE")) {
            String rawOtp = mergedVars.get("OTP_CODE");
            if (hasText(rawOtp)) {
                logSubject = logSubject.replace(rawOtp, "******");
                logHtml = logHtml.replace(rawOtp, "******");
            }
        }

        if (sentToday >= dailyLimit) {
            String limitMsg = String.format(dailyLimitReachedMsg, dailyLimit);
            saveEmailLog(template.getTemplateCode(), recipientEmail, logSubject, logHtml,
                    STATUS_LIMIT_REACHED, limitMsg, null, triggeredBy);
            throw new IllegalStateException(limitMsg);
        }

        dispatchViaBrevo(config, template.getTemplateCode(), recipientEmail, renderedSubject, renderedHtml, logSubject, logHtml, triggeredBy);
    }

    private void validateEmailDispatchAllowed(EmailConfig config, String recipientEmail) {
        if (!Boolean.TRUE.equals(config.getBrevoEnabled())) {
            saveEmailLog("SYSTEM", recipientEmail, "Blocked", null, STATUS_FAILED, emailDisabledMsg, null, "SYSTEM");
            throw new IllegalStateException(emailDisabledMsg);
        }
        if (!hasText(brevoApiKey)) {
            saveEmailLog("SYSTEM", recipientEmail, "Blocked", null, STATUS_FAILED, apiKeyMissingMsg, null, "SYSTEM");
            throw new IllegalStateException(apiKeyMissingMsg);
        }
    }

    private boolean isAllowedBrevoApiUrl(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && "api.brevo.com".equalsIgnoreCase(uri.getHost());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private void dispatchViaBrevo(EmailConfig config,
                                  String templateCode,
                                  String recipientEmail,
                                  String subject,
                                  String htmlContent,
                                  String logSubject,
                                  String logHtml,
                                  String triggeredBy) {
        try {
            String targetUrl = config.getBrevoApiUrl();
            if (!isAllowedBrevoApiUrl(targetUrl)) {
                throw new IllegalArgumentException("Blocked untrusted Brevo API URL host.");
            }
            String payloadJson = buildBrevoPayload(config, recipientEmail, subject, htmlContent);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(targetUrl))
                    .timeout(Duration.ofSeconds(15))
                    .header("accept", "application/json")
                    .header("content-type", "application/json")
                    .header("api-key", brevoApiKey.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(payloadJson))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            handleBrevoResponse(response, templateCode, recipientEmail, logSubject, logHtml, triggeredBy);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            saveEmailLog(templateCode, recipientEmail, logSubject, logHtml, STATUS_FAILED, e.getMessage(), null, triggeredBy);
            throw new IllegalStateException("Email request was interrupted.", e);
        } catch (IOException | IllegalArgumentException e) {
            logger.error("Brevo email dispatch failed for {}: {}", recipientEmail, e.getMessage());
            saveEmailLog(templateCode, recipientEmail, logSubject, logHtml, STATUS_FAILED, e.getMessage(), null, triggeredBy);
            throw new IllegalStateException("Failed to send email via Brevo: " + e.getMessage(), e);
        }
    }

    private void handleBrevoResponse(HttpResponse<String> response,
                                     String templateCode,
                                     String recipientEmail,
                                     String subject,
                                     String htmlContent,
                                     String triggeredBy) {
        int code = response.statusCode();
        if (code >= 200 && code < 300) {
            String messageId = extractMessageId(response.body());
            saveEmailLog(templateCode, recipientEmail, subject, htmlContent, STATUS_SENT, null, messageId, triggeredBy);
            return;
        }
        String errText = "Brevo HTTP " + code + ": " + response.body();
        logger.error("Brevo rejected email to {}: {}", recipientEmail, errText);
        saveEmailLog(templateCode, recipientEmail, subject, htmlContent, STATUS_FAILED, errText, null, triggeredBy);
        throw new IllegalStateException(errText);
    }

    private String buildBrevoPayload(EmailConfig config,
                                     String recipientEmail,
                                     String subject,
                                     String htmlContent) throws IOException {
        Map<String, Object> sender = new LinkedHashMap<>();
        sender.put("name", config.getSenderName());
        sender.put("email", config.getSenderEmail());

        Map<String, Object> recipient = new LinkedHashMap<>();
        recipient.put("email", recipientEmail);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sender", sender);
        body.put("to", List.of(recipient));
        body.put("subject", subject);
        body.put("htmlContent", htmlContent);
        return OBJECT_MAPPER.writeValueAsString(body);
    }

    private String extractMessageId(String responseBody) {
        if (!hasText(responseBody)) {
            return null;
        }
        try {
            JsonNode node = OBJECT_MAPPER.readTree(responseBody);
            JsonNode idNode = node.get("messageId");
            return idNode != null ? idNode.asText() : null;
        } catch (IOException ignored) {
            // Non-JSON or unexpected Brevo response body; message ID is optional
            return null;
        }
    }

    private void saveEmailLog(String templateCode,
                              String recipientEmail,
                              String subject,
                              String bodyHtml,
                              String status,
                              String errorMessage,
                              String providerMessageId,
                              String triggeredBy) {
        EmailLog logEntry = EmailLog.builder()
                .templateCode(templateCode)
                .recipientEmail(hasText(recipientEmail) ? recipientEmail : "unknown")
                .subject(subject)
                .bodyHtml(bodyHtml)
                .status(status)
                .errorMessage(errorMessage)
                .providerMessageId(providerMessageId)
                .sentDate(LocalDate.now(ZoneId.systemDefault()))
                .triggeredBy(triggeredBy)
                .createdAt(LocalDateTime.now(ZoneId.systemDefault()))
                .build();
        emailLogRepository.save(logEntry);
    }

    private Map<String, String> buildMergedVariables(EmailConfig config, Map<String, String> variables) {
        AppSettings liveSettings = appSettingsRepository.findById(1L).orElse(null);
        String resolvedAppName = (liveSettings != null && hasText(liveSettings.getAppName()))
                ? liveSettings.getAppName().trim()
                : appName;
        String resolvedOrgTitle = (liveSettings != null && hasText(liveSettings.getOrganizationTitle()))
                ? liveSettings.getOrganizationTitle().trim()
                : defaultOrgTitle;
        String resolvedLogoUrl = resolveEmailLogoUrl(config, liveSettings);

        Map<String, String> merged = new HashMap<>();
        merged.put("APP_NAME", resolvedAppName);
        merged.put("ORG_TITLE", resolvedOrgTitle);
        merged.put("LOGO_URL", resolvedLogoUrl);
        merged.put("YEAR", String.valueOf(Year.now(ZoneId.systemDefault()).getValue()));
        if (variables != null) {
            merged.putAll(variables);
        }
        return merged;
    }

    private String resolveEmailLogoUrl(EmailConfig config, AppSettings liveSettings) {
        if (liveSettings != null && hasText(liveSettings.getLogoStoragePath()) && hasText(publicBackendUrl)) {
            String base = publicBackendUrl.trim().replaceAll("/+$", "");
            long version = liveSettings.getUpdatedAt() != null
                    ? liveSettings.getUpdatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    : 1L;
            return base + "/api/public/app-settings/logo?v=" + version;
        }
        return hasText(config.getLogoUrl()) ? config.getLogoUrl().trim() : defaultLogoUrl;
    }

    private String renderPlaceholders(String input, Map<String, String> variables, boolean escapeHtml) {
        if (input == null) {
            return "";
        }
        String result = input;
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            String value = entry.getValue() != null ? entry.getValue() : "";
            if (escapeHtml) {
                value = value.replace("&", "&amp;")
                        .replace("<", "&lt;")
                        .replace(">", "&gt;")
                        .replace("\"", "&quot;")
                        .replace("'", "&#39;");
            }
            result = result.replace("{{" + entry.getKey() + "}}", value);
        }
        return result;
    }

    private String maskApiKey(String key) {
        return hasText(key) ? "Configured" : "Not Configured";
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    @Transactional(readOnly = true)
    public List<EmailTemplate> getAllTemplates() {
        return emailTemplateRepository.findAllByOrderByTemplateCodeAsc();
    }

    @Transactional
    public EmailTemplate createTemplate(EmailTemplate incoming) {
        if (!hasText(incoming.getTemplateCode()) || !hasText(incoming.getSubject()) || !hasText(incoming.getHtmlBody())) {
            throw new IllegalArgumentException("Template code, subject, and HTML body are required.");
        }
        String code = incoming.getTemplateCode().trim().toUpperCase();
        if (emailTemplateRepository.findByTemplateCodeIgnoreCase(code).isPresent()) {
            throw new IllegalArgumentException("Email template code '" + code + "' already exists.");
        }
        incoming.setId(null);
        incoming.setTemplateCode(code);
        incoming.setTemplateName(hasText(incoming.getTemplateName()) ? incoming.getTemplateName().trim() : code);
        if (incoming.getIsActive() == null) {
            incoming.setIsActive(Boolean.TRUE);
        }
        return emailTemplateRepository.save(incoming);
    }

    @Transactional
    public EmailTemplate updateTemplate(Long id, EmailTemplate incoming) {
        EmailTemplate target = emailTemplateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Email template not found with id: " + id));
        if (hasText(incoming.getTemplateName())) {
            target.setTemplateName(incoming.getTemplateName().trim());
        }
        if (hasText(incoming.getSubject())) {
            target.setSubject(incoming.getSubject().trim());
        }
        if (hasText(incoming.getHtmlBody())) {
            target.setHtmlBody(incoming.getHtmlBody());
        }
        if (incoming.getDescription() != null) {
            target.setDescription(incoming.getDescription().trim());
        }
        if (incoming.getPlaceholders() != null) {
            target.setPlaceholders(incoming.getPlaceholders().trim());
        }
        if (incoming.getIsActive() != null) {
            if (("LOGIN_OTP".equalsIgnoreCase(target.getTemplateCode())
                    || "PASSWORD_RESET_OTP".equalsIgnoreCase(target.getTemplateCode()))
                    && Boolean.FALSE.equals(incoming.getIsActive())) {
                throw new IllegalArgumentException("System OTP templates cannot be disabled.");
            }
            target.setIsActive(incoming.getIsActive());
        }
        return emailTemplateRepository.save(target);
    }

    @Transactional
    public void deleteTemplate(Long id) {
        EmailTemplate target = emailTemplateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Email template not found with id: " + id));
        if ("LOGIN_OTP".equalsIgnoreCase(target.getTemplateCode())
                || "PASSWORD_RESET_OTP".equalsIgnoreCase(target.getTemplateCode())) {
            throw new IllegalArgumentException("System OTP templates cannot be deleted.");
        }
        emailTemplateRepository.delete(target);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getRecentLogs(int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        int safeOffset = Math.max(0, offset);
        Page<EmailLog> page = emailLogRepository.findAllByOrderByCreatedAtDescIdDesc(
                PageRequest.of(safeOffset / safeLimit, safeLimit));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("data", page.getContent());
        response.put("total", page.getTotalElements());
        return response;
    }
}
