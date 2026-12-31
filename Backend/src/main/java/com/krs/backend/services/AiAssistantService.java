package com.krs.backend.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krs.backend.dto.PermissionDTO;
import com.krs.backend.models.AiChatMessage;
import com.krs.backend.models.AiChatSession;
import com.krs.backend.models.AiSettings;
import com.krs.backend.models.User;
import com.krs.backend.repositories.AiChatMessageRepository;
import com.krs.backend.repositories.AiChatSessionRepository;
import com.krs.backend.repositories.AiSettingsRepository;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.websocket.RealtimeEventService;
import com.krs.backend.websocket.RealtimeTopic;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class AiAssistantService {

    private static final long SINGLETON_ID = 1L;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> ALLOWED_PROVIDERS = Set.of(
            "BUILT_IN", "AUTO", "GROQ", "GEMINI", "OPENROUTER", "OPENAI", "ANTHROPIC", "XAI", "CUSTOM"
    );
    private static final String DEFAULT_SYSTEM_PROMPT =
            "You are KRS AI Assistant for KRS Construction Management. Answer clearly, concisely, and in plain non-technical language using ONLY the live database context provided below. Format rupee amounts in Indian numbering (e.g. ₹12,50,000). Never invent records, numbers, or dates. If the user asks about restricted modules not present in the context, politely state they do not have VIEW permission for that module.";

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private final AiSettingsRepository repository;
    private final AiChatSessionRepository chatSessionRepository;
    private final AiChatMessageRepository chatMessageRepository;
    private final UserRepository userRepository;
    private final AiDbContextService dbContextService;
    private final PermissionService permissionService;
    private final RealtimeEventService realtimeEventService;

    @Value("${app.ai.api-key:}")
    private String envApiKey;

    @Value("${app.ai.default-provider:BUILT_IN}")
    private String defaultProvider;

    @Value("${app.ai.default-model:llama-3.3-70b-versatile}")
    private String defaultModel;

    @Value("${app.ai.assistant-name:KRS AI Assistant}")
    private String defaultAssistantName;

    @Value("${app.ai.groq-url:https://api.groq.com/openai/v1/chat/completions}")
    private String groqUrl;

    @Value("${app.ai.gemini-url:https://generativelanguage.googleapis.com/v1beta/models}")
    private String geminiBaseUrl;

    @Value("${app.ai.openrouter-url:https://openrouter.ai/api/v1/chat/completions}")
    private String openRouterUrl;

    @Value("${app.ai.openai-url:https://api.openai.com/v1/chat/completions}")
    private String openAiUrl;

    @Value("${app.ai.xai-url:https://api.x.ai/v1/chat/completions}")
    private String xaiUrl;

    @Value("${app.ai.anthropic-url:https://api.anthropic.com/v1/messages}")
    private String anthropicUrl;

    @Value("${app.ai.anthropic-version:2023-06-01}")
    private String anthropicVersion;

    @Value("${app.ai.max-message-length:1500}")
    private int maxMessageLength;

    @Value("${app.ai.request-timeout-seconds:25}")
    private int requestTimeoutSeconds;

    @Value("${app.messages.ai.disabled:AI Assistant is currently disabled by administrator.}")
    private String disabledMsg;

    @Value("${app.messages.ai.empty-message:Please enter a question to ask the assistant.}")
    private String emptyMessageMsg;

    @Value("${app.messages.ai.no-key-configured:Please configure an API key (or switch provider to Built-in) before testing external AI.}")
    private String noKeyConfiguredMsg;

    @Value("${app.messages.ai.test-success:AI provider connection verified successfully!}")
    private String testSuccessMsg;

    public AiAssistantService(
            AiSettingsRepository repository,
            AiChatSessionRepository chatSessionRepository,
            AiChatMessageRepository chatMessageRepository,
            UserRepository userRepository,
            AiDbContextService dbContextService,
            PermissionService permissionService,
            RealtimeEventService realtimeEventService
    ) {
        this.repository = repository;
        this.chatSessionRepository = chatSessionRepository;
        this.chatMessageRepository = chatMessageRepository;
        this.userRepository = userRepository;
        this.dbContextService = dbContextService;
        this.permissionService = permissionService;
        this.realtimeEventService = realtimeEventService;
    }

    public Map<String, Object> getSettingsDto() {
        return toAdminDto(getOrCreateInternal());
    }

    public Map<String, Object> getStatusDtoForUser(String username) {
        AiSettings cfg = getOrCreateInternal();
        Set<String> allowedPages = resolveAllowedViewPages(username);
        String apiKey = resolveEffectiveApiKey(cfg);
        String effectiveProvider = resolveEffectiveProvider(cfg.getProvider(), apiKey, cfg.getCustomBaseUrl());
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("enabled", Boolean.TRUE.equals(cfg.getEnabled()));
        dto.put("assistantName", safeName(cfg.getAssistantName()));
        dto.put("provider", effectiveProvider);
        dto.put("configuredProvider", normalizeProvider(cfg.getProvider()));
        dto.put("modelName", resolveEffectiveModel(effectiveProvider, cfg.getModelName()));
        dto.put("externalKeyConfigured", hasText(apiKey));
        dto.put("allowedModules", new ArrayList<>(allowedPages));
        return dto;
    }

    @Transactional
    public Map<String, Object> updateSettings(Map<String, Object> incoming, String actor) {
        if (incoming == null) {
            throw new IllegalArgumentException("AI settings payload is required.");
        }
        AiSettings current = getOrCreateInternal();
        applySettingsUpdates(current, incoming, actor);
        AiSettings saved = repository.save(current);
        realtimeEventService.broadcastTopics(Set.of(RealtimeTopic.APP_SETTINGS, RealtimeTopic.SETTINGS), "PUT", "/api/ai/settings", actor);
        return toAdminDto(saved);
    }

    private void applySettingsUpdates(AiSettings current, Map<String, Object> incoming, String actor) {
        if (incoming.containsKey("enabled") && incoming.get("enabled") instanceof Boolean enabledVal) {
            current.setEnabled(enabledVal);
        }
        if (incoming.containsKey("assistantName") && incoming.get("assistantName") != null) {
            String name = String.valueOf(incoming.get("assistantName")).trim();
            if (!name.isEmpty()) {
                current.setAssistantName(name.length() > 80 ? name.substring(0, 80) : name);
            }
        }
        if (Boolean.TRUE.equals(incoming.get("clearApiKey"))) {
            current.setApiKey(null);
        } else if (incoming.containsKey("apiKey") && incoming.get("apiKey") != null) {
            String rawKey = sanitizeApiKey(String.valueOf(incoming.get("apiKey")));
            if (!rawKey.isEmpty()) {
                current.setApiKey(rawKey);
            }
        }
        if (incoming.containsKey("customBaseUrl") && incoming.get("customBaseUrl") != null) {
            String rawUrl = String.valueOf(incoming.get("customBaseUrl")).trim();
            if (rawUrl.isEmpty()) {
                current.setCustomBaseUrl(null);
            } else {
                validateSafeCustomHttpsUrl(rawUrl);
                current.setCustomBaseUrl(rawUrl);
            }
        }
        if (incoming.containsKey("provider") && incoming.get("provider") != null) {
            current.setProvider(normalizeProvider(String.valueOf(incoming.get("provider"))));
        }
        if (incoming.containsKey("modelName") && incoming.get("modelName") != null) {
            String model = String.valueOf(incoming.get("modelName")).trim();
            if (!model.isEmpty()) {
                current.setModelName(model.length() > 120 ? model.substring(0, 120) : model);
            }
        }
        if (incoming.get("maxTokens") instanceof Number num) {
            current.setMaxTokens(Math.min(Math.max(128, num.intValue()), 4096));
        }
        if (incoming.get("temperature") instanceof Number num) {
            current.setTemperature(Math.min(Math.max(0.0, num.doubleValue()), 1.0));
        }
        if (incoming.containsKey("fallbackToBuiltin") && incoming.get("fallbackToBuiltin") instanceof Boolean fb) {
            current.setFallbackToBuiltin(fb);
        }
        if (incoming.containsKey("systemPrompt") && incoming.get("systemPrompt") != null) {
            String prompt = String.valueOf(incoming.get("systemPrompt")).trim();
            current.setSystemPrompt(prompt.isEmpty() ? DEFAULT_SYSTEM_PROMPT : prompt);
        }
        current.setUpdatedBy(hasText(actor) ? actor.trim() : "System Admin");
        current.setUpdatedAt(LocalDateTime.now(ZoneId.systemDefault()));
    }

    public Map<String, Object> testConnection(Map<String, Object> overrides) {
        AiSettings cfg = buildEffectiveTestSettings(overrides);
        String apiKey = resolveEffectiveKeyForSettings(cfg, overrides);
        String provider = resolveEffectiveProvider(cfg.getProvider(), apiKey, cfg.getCustomBaseUrl());
        String model = resolveEffectiveModel(provider, cfg.getModelName());
        long start = System.currentTimeMillis();

        if ("BUILT_IN".equals(provider)) {
            return Map.of(
                    "success", true,
                    "provider", provider,
                    "model", "KRS Live DB Query Engine",
                    "latencyMs", System.currentTimeMillis() - start,
                    "message", "Built-in RBAC DB Assistant is active and ready (no API key needed)."
            );
        }
        if (!hasText(apiKey)) {
            throw new IllegalArgumentException(noKeyConfiguredMsg);
        }
        assertKeyMatchesSelectedProvider(normalizeProvider(cfg.getProvider()), apiKey);
        if ("CUSTOM".equals(provider) && !hasText(cfg.getCustomBaseUrl())) {
            throw new IllegalArgumentException("Please enter an HTTPS Base URL for the Custom OpenAI-compatible provider.");
        }

        String reply;
        try {
            reply = callExternalProvider(cfg, provider, model, apiKey, "You are a health check.", "Reply with exactly: OK", List.of());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("AI connection test was interrupted.");
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to reach AI provider: " + ex.getMessage());
        }
        return Map.of(
                "success", true,
                "provider", provider,
                "model", model,
                "latencyMs", System.currentTimeMillis() - start,
                "replyPreview", reply.length() > 120 ? reply.substring(0, 120) : reply,
                "message", testSuccessMsg
        );
    }

    public Map<String, Object> listAvailableModels(Map<String, Object> overrides) {
        AiSettings cfg = buildEffectiveTestSettings(overrides);
        String apiKey = resolveEffectiveKeyForSettings(cfg, overrides);
        String provider = resolveEffectiveProvider(cfg.getProvider(), apiKey, cfg.getCustomBaseUrl());

        if ("BUILT_IN".equals(provider)) {
            return Map.of("provider", provider, "models", List.of("live-db-engine"));
        }
        if (!hasText(apiKey)) {
            throw new IllegalArgumentException(noKeyConfiguredMsg);
        }
        assertKeyMatchesSelectedProvider(normalizeProvider(cfg.getProvider()), apiKey);
        try {
            List<String> models = fetchLiveModels(cfg, provider, apiKey);
            return Map.of(
                    "provider", provider,
                    "models", models,
                    "defaultModel", defaultModelForProvider(provider)
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Model discovery was interrupted.");
        } catch (IOException ex) {
            throw new IllegalStateException("Could not fetch models: " + ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listUserSessions(String username) {
        User user = requireUser(username);
        return chatSessionRepository.findByUserIdOrderByUpdatedAtDescIdDesc(user.getId()).stream()
                .map(s -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", s.getId());
                    item.put("title", s.getTitle());
                    item.put("messageCount", chatMessageRepository.countBySessionId(s.getId()));
                    item.put("createdAt", s.getCreatedAt());
                    item.put("updatedAt", s.getUpdatedAt());
                    return item;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getSessionMessages(Long sessionId, String username) {
        User user = requireUser(username);
        AiChatSession session = chatSessionRepository.findByIdAndUserId(sessionId, user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Chat session not found."));
        return chatMessageRepository.findBySessionIdOrderByIdAsc(session.getId()).stream()
                .map(m -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", m.getId());
                    item.put("role", m.getRole());
                    item.put("content", m.getContent());
                    item.put("provider", m.getProvider());
                    item.put("model", m.getModelName());
                    item.put("usedFallback", Boolean.TRUE.equals(m.getUsedFallback()));
                    item.put("timestamp", m.getCreatedAt());
                    return item;
                })
                .toList();
    }

    @Transactional
    public void deleteSession(Long sessionId, String username) {
        User user = requireUser(username);
        AiChatSession session = chatSessionRepository.findByIdAndUserId(sessionId, user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Chat session not found."));
        chatMessageRepository.deleteBySessionId(session.getId());
        chatSessionRepository.delete(session);
    }

    @Transactional
    public void deleteAllSessions(String username) {
        User user = requireUser(username);
        chatSessionRepository.deleteByUserId(user.getId());
    }

    @Transactional
    public Map<String, Object> chat(Long requestedSessionId, String rawMessage, List<Map<String, String>> history, String username) {
        return chat(requestedSessionId, rawMessage, history, username, null);
    }

    @Transactional
    public Map<String, Object> chat(Long requestedSessionId, String rawMessage, List<Map<String, String>> history, String username, String requestedTimeZone) {
        AiSettings cfg = getOrCreateInternal();
        if (!Boolean.TRUE.equals(cfg.getEnabled())) {
            throw new IllegalStateException(disabledMsg);
        }
        String message = rawMessage != null ? rawMessage.trim() : "";
        if (message.isEmpty()) {
            throw new IllegalArgumentException(emptyMessageMsg);
        }
        if (message.length() > maxMessageLength) {
            message = message.substring(0, maxMessageLength);
        }

        ZoneId userZone = resolveUserZone(requestedTimeZone);
        User user = requireUser(username);
        LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        AiChatSession session = resolveOrCreateSession(user.getId(), requestedSessionId, message, now);
        chatMessageRepository.save(AiChatMessage.builder()
                .sessionId(session.getId())
                .role("user")
                .content(message)
                .usedFallback(Boolean.FALSE)
                .createdAt(now)
                .build());

        Set<String> allowedPages = resolveAllowedViewPages(username);
        String apiKey = resolveEffectiveApiKey(cfg);
        String provider = resolveEffectiveProvider(cfg.getProvider(), apiKey, cfg.getCustomBaseUrl());
        String model = resolveEffectiveModel(provider, cfg.getModelName());

        String reply;
        String usedProvider;
        String usedModel;
        boolean usedFallback = false;

        if ("BUILT_IN".equals(provider) || !hasText(apiKey)) {
            reply = dbContextService.answerBuiltIn(message, username, allowedPages, userZone);
            usedProvider = "BUILT_IN";
            usedModel = "Live DB Assistant";
        } else {
            String context = dbContextService.buildContextForUser(username, allowedPages, userZone);
            String systemPrompt = (hasText(cfg.getSystemPrompt()) ? cfg.getSystemPrompt() : DEFAULT_SYSTEM_PROMPT)
                    + "\n\nUse clean Markdown (### headings, **bold**, bullet points, and Markdown tables when showing lists). Format all rupee values in Indian numbering (e.g. ₹8,14,52,205.16). Always interpret dates, times, today, overdue, and countdowns in the user's system timezone: "
                    + AiDbContextService.formatZoneLabel(userZone) + "."
                    + "\n\n--- LIVE DATABASE CONTEXT (ONLY MODULES THIS USER MAY VIEW) ---\n"
                    + context;
            try {
                reply = callExternalProvider(cfg, provider, model, apiKey, systemPrompt, message, history);
                usedProvider = provider;
                usedModel = model;
            } catch (IllegalStateException | IOException | InterruptedException ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.warn("AI provider '{}' call failed for user '{}': {}", provider, username, ex.getMessage());
                if (Boolean.TRUE.equals(cfg.getFallbackToBuiltin())) {
                    reply = dbContextService.answerBuiltIn(message, username, allowedPages, userZone);
                    usedProvider = "BUILT_IN";
                    usedModel = "Live DB Fallback";
                    usedFallback = true;
                } else {
                    throw new IllegalStateException("AI provider is temporarily unavailable. Please try again shortly.");
                }
            }
        }

        LocalDateTime replyTime = LocalDateTime.now(ZoneId.systemDefault());
        chatMessageRepository.save(AiChatMessage.builder()
                .sessionId(session.getId())
                .role("assistant")
                .content(reply)
                .provider(usedProvider)
                .modelName(usedModel)
                .usedFallback(usedFallback)
                .createdAt(replyTime)
                .build());
        session.setUpdatedAt(replyTime);
        chatSessionRepository.save(session);

        Map<String, Object> res = buildChatResponse(reply, usedProvider, usedModel, usedFallback, allowedPages);
        res.put("sessionId", session.getId());
        res.put("sessionTitle", session.getTitle());
        res.put("timeZone", userZone.getId());
        res.put("timeZoneLabel", AiDbContextService.formatZoneLabel(userZone));
        return res;
    }

    private ZoneId resolveUserZone(String rawZone) {
        if (!hasText(rawZone)) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(rawZone.trim());
        } catch (DateTimeException ignored) {
            // Fall back safely to server default timezone if header/payload timezone is invalid
            return ZoneId.systemDefault();
        }
    }

    private AiChatSession resolveOrCreateSession(Long userId, Long sessionId, String firstPrompt, LocalDateTime now) {
        if (sessionId != null && sessionId > 0) {
            return chatSessionRepository.findByIdAndUserId(sessionId, userId)
                    .orElseGet(() -> createNewSession(userId, firstPrompt, now));
        }
        return createNewSession(userId, firstPrompt, now);
    }

    private AiChatSession createNewSession(Long userId, String firstPrompt, LocalDateTime now) {
        String clean = firstPrompt.replaceAll("\\s+", " ").trim();
        String title = clean.length() > 72 ? clean.substring(0, 69) + "..." : clean;
        return chatSessionRepository.save(AiChatSession.builder()
                .userId(userId)
                .title(title.isEmpty() ? "New Chat" : title)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    private User requireUser(String username) {
        User user = userRepository.findUserByUsername(username);
        if (user == null || Boolean.FALSE.equals(user.getIsActive())) {
            throw new IllegalStateException("Authenticated user not found or inactive.");
        }
        return user;
    }

    private String callExternalProvider(
            AiSettings cfg,
            String provider,
            String model,
            String apiKey,
            String systemPrompt,
            String userMessage,
            List<Map<String, String>> history
    ) throws IOException, InterruptedException {
        if ("GEMINI".equals(provider)) {
            return callGemini(cfg, model, apiKey, systemPrompt, userMessage, history);
        }
        if ("ANTHROPIC".equals(provider)) {
            return callAnthropic(cfg, model, apiKey, systemPrompt, userMessage, history);
        }
        String endpoint = resolveOpenAiEndpoint(provider, cfg.getCustomBaseUrl());
        return callOpenAiCompatible(endpoint, cfg, model, apiKey, systemPrompt, userMessage, history);
    }

    private String callOpenAiCompatible(
            String endpoint,
            AiSettings cfg,
            String model,
            String apiKey,
            String systemPrompt,
            String userMessage,
            List<Map<String, String>> history
    ) throws IOException, InterruptedException {
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt));
        appendSafeHistory(messages, history);
        messages.add(Map.of("role", "user", "content", userMessage));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("messages", messages);
        payload.put("max_tokens", cfg.getMaxTokens() != null ? cfg.getMaxTokens() : 1024);
        payload.put("temperature", cfg.getTemperature() != null ? cfg.getTemperature() : 0.2);

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(requestTimeoutSeconds))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", "KRS-Construction-App/1.0")
                .header("Authorization", "Bearer " + apiKey);
        if (endpoint.contains("openrouter.ai")) {
            reqBuilder.header("X-Title", safeName(cfg.getAssistantName()));
        }
        HttpRequest req = reqBuilder
                .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(payload)))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException(extractProviderErrorMessage("Provider", resp.statusCode(), resp.body(), apiKey));
        }
        JsonNode root = MAPPER.readTree(resp.body());
        JsonNode content = root.path("choices").path(0).path("message").path("content");
        if (content.isMissingNode() || content.asText().isBlank()) {
            throw new IllegalStateException("Provider returned an empty reply.");
        }
        return content.asText().trim();
    }

    private String callGemini(
            AiSettings cfg,
            String model,
            String apiKey,
            String systemPrompt,
            String userMessage,
            List<Map<String, String>> history
    ) throws IOException, InterruptedException {
        String safeModel = URLEncoder.encode(model.trim(), StandardCharsets.UTF_8);
        String url = geminiBaseUrl.replaceAll("/+$", "") + "/" + safeModel + ":generateContent";

        List<Map<String, Object>> contents = new ArrayList<>();
        if (history != null) {
            int start = Math.max(0, history.size() - 6);
            for (int i = start; i < history.size(); i++) {
                Map<String, String> turn = history.get(i);
                String text = turn != null ? turn.get("content") : null;
                if (!hasText(text)) continue;
                String role = "assistant".equalsIgnoreCase(turn.get("role")) ? "model" : "user";
                contents.add(Map.of("role", role, "parts", List.of(Map.of("text", clamp(text, 800)))));
            }
        }
        contents.add(Map.of("role", "user", "parts", List.of(Map.of("text", userMessage))));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
        payload.put("contents", contents);
        payload.put("generationConfig", Map.of(
                "maxOutputTokens", cfg.getMaxTokens() != null ? cfg.getMaxTokens() : 1024,
                "temperature", cfg.getTemperature() != null ? cfg.getTemperature() : 0.2
        ));

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(requestTimeoutSeconds))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(payload)))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException(extractProviderErrorMessage("Gemini", resp.statusCode(), resp.body(), apiKey));
        }
        JsonNode root = MAPPER.readTree(resp.body());
        JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
        if (textNode.isMissingNode() || textNode.asText().isBlank()) {
            throw new IllegalStateException("Gemini returned an empty reply.");
        }
        return textNode.asText().trim();
    }

    private String callAnthropic(
            AiSettings cfg,
            String model,
            String apiKey,
            String systemPrompt,
            String userMessage,
            List<Map<String, String>> history
    ) throws IOException, InterruptedException {
        List<Map<String, String>> messages = new ArrayList<>();
        appendSafeHistory(messages, history);
        messages.add(Map.of("role", "user", "content", userMessage));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("system", systemPrompt);
        payload.put("max_tokens", cfg.getMaxTokens() != null ? cfg.getMaxTokens() : 1024);
        payload.put("temperature", cfg.getTemperature() != null ? cfg.getTemperature() : 0.2);
        payload.put("messages", messages);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(anthropicUrl))
                .timeout(Duration.ofSeconds(requestTimeoutSeconds))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("x-api-key", apiKey)
                .header("anthropic-version", anthropicVersion)
                .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(payload)))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException(extractProviderErrorMessage("Anthropic", resp.statusCode(), resp.body(), apiKey));
        }
        JsonNode root = MAPPER.readTree(resp.body());
        JsonNode textNode = root.path("content").path(0).path("text");
        if (textNode.isMissingNode() || textNode.asText().isBlank()) {
            throw new IllegalStateException("Anthropic returned an empty reply.");
        }
        return textNode.asText().trim();
    }

    private List<String> fetchLiveModels(AiSettings cfg, String provider, String apiKey) throws IOException, InterruptedException {
        if ("ANTHROPIC".equals(provider)) {
            return List.of("claude-3-5-haiku-latest", "claude-3-7-sonnet-latest", "claude-3-5-sonnet-latest");
        }
        if ("GEMINI".equals(provider)) {
            String url = geminiBaseUrl.replaceAll("/+$", "");
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("x-goog-api-key", apiKey)
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                throw new IllegalStateException(extractProviderErrorMessage("Gemini models", resp.statusCode(), resp.body(), apiKey));
            }
            List<String> list = new ArrayList<>();
            for (JsonNode node : MAPPER.readTree(resp.body()).path("models")) {
                String name = node.path("name").asText("").replaceFirst("^models/", "");
                boolean canGenerate = false;
                for (JsonNode method : node.path("supportedGenerationMethods")) {
                    if ("generateContent".equalsIgnoreCase(method.asText(""))) {
                        canGenerate = true;
                        break;
                    }
                }
                if (!name.isBlank() && name.startsWith("gemini") && canGenerate) {
                    list.add(name);
                }
            }
            Collections.sort(list);
            return list;
        }
        String modelsUrl = deriveModelsEndpoint(resolveOpenAiEndpoint(provider, cfg.getCustomBaseUrl()));
        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(modelsUrl))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .header("User-Agent", "KRS-Construction-App/1.0")
                .header("Authorization", "Bearer " + apiKey);
        if (modelsUrl.contains("openrouter.ai")) {
            reqBuilder.header("X-Title", safeName(cfg.getAssistantName()));
        }
        HttpRequest req = reqBuilder.GET().build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException(extractProviderErrorMessage("Models endpoint", resp.statusCode(), resp.body(), apiKey));
        }
        List<String> list = new ArrayList<>();
        for (JsonNode node : MAPPER.readTree(resp.body()).path("data")) {
            String id = node.path("id").asText("");
            if (!id.isBlank()) {
                list.add(id);
            }
        }
        Collections.sort(list);
        return list.size() > 150 ? list.subList(0, 150) : list;
    }

    private String deriveModelsEndpoint(String chatEndpoint) {
        if (chatEndpoint.endsWith("/chat/completions")) {
            return chatEndpoint.substring(0, chatEndpoint.length() - "/chat/completions".length()) + "/models";
        }
        return chatEndpoint.replaceAll("/+$", "") + "/models";
    }

    private String resolveOpenAiEndpoint(String provider, String customBaseUrl) {
        if ("CUSTOM".equals(provider)) {
            if (!hasText(customBaseUrl)) {
                throw new IllegalArgumentException("Custom provider Base URL is required.");
            }
            validateSafeCustomHttpsUrl(customBaseUrl);
            String trimmed = customBaseUrl.trim().replaceAll("/+$", "");
            if (trimmed.endsWith("/chat/completions")) {
                return trimmed;
            }
            if (trimmed.endsWith("/v1")) {
                return trimmed + "/chat/completions";
            }
            return trimmed + "/v1/chat/completions";
        }
        return switch (provider) {
            case "GROQ" -> groqUrl;
            case "OPENROUTER" -> openRouterUrl;
            case "XAI" -> xaiUrl;
            default -> openAiUrl;
        };
    }

    public static String detectProviderFromKey(String apiKey) {
        if (apiKey == null) return "BUILT_IN";
        String k = apiKey.trim();
        if (k.startsWith("gsk_")) return "GROQ";
        if (k.startsWith("AIza")) return "GEMINI";
        if (k.startsWith("sk-or-")) return "OPENROUTER";
        if (k.startsWith("sk-ant-")) return "ANTHROPIC";
        if (k.startsWith("xai-")) return "XAI";
        if (k.startsWith("sk-")) return "OPENAI";
        return "CUSTOM";
    }

    private String resolveEffectiveProvider(String configured, String apiKey, String customBaseUrl) {
        String p = normalizeProvider(configured);
        if ("AUTO".equals(p)) {
            if (!hasText(apiKey)) return "BUILT_IN";
            String detected = detectProviderFromKey(apiKey);
            if ("CUSTOM".equals(detected) && !hasText(customBaseUrl)) {
                return "BUILT_IN";
            }
            return detected;
        }
        return p;
    }

    private String resolveEffectiveModel(String provider, String configuredModel) {
        if (!hasText(configuredModel) || "live-db-engine".equalsIgnoreCase(configuredModel.trim())) {
            return defaultModelForProvider(provider);
        }
        return configuredModel.trim();
    }

    private String defaultModelForProvider(String provider) {
        return switch (provider) {
            case "GROQ" -> "llama-3.3-70b-versatile";
            case "GEMINI" -> "gemini-2.5-flash";
            case "OPENROUTER" -> "meta-llama/llama-3.3-70b-instruct:free";
            case "OPENAI" -> "gpt-4o-mini";
            case "ANTHROPIC" -> "claude-3-5-haiku-latest";
            case "XAI" -> "grok-2-latest";
            case "BUILT_IN" -> "live-db-engine";
            default -> defaultModel;
        };
    }

    private void validateSafeCustomHttpsUrl(String rawUrl) {
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid custom AI Base URL format.");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !hasText(uri.getHost())) {
            throw new IllegalArgumentException("Custom AI Base URL must use HTTPS (e.g. https://api.mistral.ai/v1).");
        }
        String host = uri.getHost().toLowerCase(Locale.ENGLISH);
        if (host.equals("localhost") || host.endsWith(".local") || host.equals("metadata.google.internal")) {
            throw new IllegalArgumentException("Custom AI Base URL host is not allowed.");
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress addr : addresses) {
                if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress()) {
                    throw new IllegalArgumentException("Custom AI Base URL cannot resolve to internal or private network addresses.");
                }
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not resolve custom AI host: " + host);
        }
    }

    private AiSettings buildEffectiveTestSettings(Map<String, Object> overrides) {
        AiSettings base = getOrCreateInternal();
        AiSettings copy = AiSettings.builder()
                .id(base.getId())
                .enabled(base.getEnabled())
                .assistantName(base.getAssistantName())
                .provider(base.getProvider())
                .modelName(base.getModelName())
                .apiKey(base.getApiKey())
                .customBaseUrl(base.getCustomBaseUrl())
                .maxTokens(base.getMaxTokens())
                .temperature(base.getTemperature())
                .fallbackToBuiltin(base.getFallbackToBuiltin())
                .systemPrompt(base.getSystemPrompt())
                .build();
        if (overrides != null) {
            if (overrides.get("provider") != null) {
                copy.setProvider(normalizeProvider(String.valueOf(overrides.get("provider"))));
            }
            if (overrides.get("modelName") != null && hasText(String.valueOf(overrides.get("modelName")))) {
                copy.setModelName(String.valueOf(overrides.get("modelName")).trim());
            }
            if (overrides.get("customBaseUrl") != null) {
                String rawUrl = String.valueOf(overrides.get("customBaseUrl")).trim();
                if (!rawUrl.isEmpty()) {
                    validateSafeCustomHttpsUrl(rawUrl);
                    copy.setCustomBaseUrl(rawUrl);
                }
            }
        }
        return copy;
    }

    private String resolveEffectiveKeyForSettings(AiSettings cfg, Map<String, Object> overrides) {
        if (overrides != null && overrides.get("apiKey") != null) {
            String candidate = sanitizeApiKey(String.valueOf(overrides.get("apiKey")));
            if (!candidate.isEmpty()) {
                return candidate;
            }
        }
        return resolveEffectiveApiKey(cfg);
    }

    private String sanitizeApiKey(String raw) {
        if (raw == null) {
            return "";
        }
        String k = raw.trim();
        if ((k.startsWith("\"") && k.endsWith("\"")) || (k.startsWith("'") && k.endsWith("'"))) {
            k = k.substring(1, k.length() - 1).trim();
        }
        if (k.regionMatches(true, 0, "Bearer ", 0, 7)) {
            k = k.substring(7).trim();
        }
        return k;
    }

    private void assertKeyMatchesSelectedProvider(String configuredProvider, String apiKey) {
        if ("AUTO".equals(configuredProvider) || "CUSTOM".equals(configuredProvider) || "BUILT_IN".equals(configuredProvider)) {
            return;
        }
        String detected = detectProviderFromKey(apiKey);
        if (!"CUSTOM".equals(detected) && !detected.equals(configuredProvider)) {
            throw new IllegalArgumentException(
                    "Your API key looks like a " + friendlyProviderName(detected)
                            + " key, but " + friendlyProviderName(configuredProvider)
                            + " is selected. Switch the provider card to " + friendlyProviderName(detected)
                            + " (or Auto-Detect), or paste a valid " + friendlyProviderName(configuredProvider) + " key."
            );
        }
    }

    private String friendlyProviderName(String provider) {
        return switch (provider) {
            case "GROQ" -> "Groq";
            case "GEMINI" -> "Google Gemini";
            case "OPENROUTER" -> "OpenRouter";
            case "OPENAI" -> "OpenAI";
            case "ANTHROPIC" -> "Anthropic Claude";
            case "XAI" -> "xAI Grok";
            case "BUILT_IN" -> "Built-in";
            default -> provider;
        };
    }

    private String extractProviderErrorMessage(String label, int statusCode, String body, String apiKey) {
        String detail = "";
        if (hasText(body)) {
            try {
                JsonNode root = MAPPER.readTree(body);
                String msg = root.path("error").path("message").asText("");
                if (!hasText(msg)) {
                    msg = root.path("message").asText("");
                }
                if (hasText(msg)) {
                    detail = msg.trim();
                }
            } catch (IOException ignored) {
                // Non-JSON provider response body; keep concise HTTP status message
            }
        }
        if (hasText(apiKey) && detail.contains(apiKey)) {
            detail = detail.replace(apiKey, "[REDACTED]");
        }
        if (detail.length() > 180) {
            detail = detail.substring(0, 177) + "...";
        }
        String hint = switch (statusCode) {
            case 401 -> "Check that your API key is valid and matches the selected provider.";
            case 403 -> "Access denied — verify API key permissions or region availability.";
            case 404 -> "Model or endpoint not found — click 'Load Live Models' to pick an active model.";
            case 429 -> "Rate limit / quota reached — wait a moment or switch model/provider.";
            default -> "";
        };
        StringBuilder sb = new StringBuilder(label).append(" returned HTTP ").append(statusCode);
        if (hasText(detail)) {
            sb.append(": ").append(detail);
        } else if (hasText(hint)) {
            sb.append(" — ").append(hint);
        }
        return sb.toString();
    }

    private Map<String, Object> buildChatResponse(
            String reply,
            String provider,
            String model,
            boolean usedFallback,
            Set<String> allowedPages
    ) {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("reply", reply);
        res.put("provider", provider);
        res.put("model", model);
        res.put("usedFallback", usedFallback);
        res.put("allowedModules", new ArrayList<>(allowedPages));
        res.put("timestamp", LocalDateTime.now(ZoneId.systemDefault()));
        return res;
    }

    private void appendSafeHistory(List<Map<String, String>> target, List<Map<String, String>> history) {
        if (history == null || history.isEmpty()) {
            return;
        }
        int start = Math.max(0, history.size() - 6);
        for (int i = start; i < history.size(); i++) {
            Map<String, String> turn = history.get(i);
            if (turn == null) continue;
            String role = turn.get("role");
            String content = turn.get("content");
            if (!hasText(content)) continue;
            String normalizedRole = "assistant".equalsIgnoreCase(role) ? "assistant" : "user";
            target.add(Map.of("role", normalizedRole, "content", clamp(content, 800)));
        }
    }

    private Set<String> resolveAllowedViewPages(String username) {
        Set<String> allowed = new LinkedHashSet<>();
        List<PermissionDTO> perms = permissionService.getCurrentUserPermissions(username);
        if (perms == null) {
            return allowed;
        }
        for (PermissionDTO p : perms) {
            if (p == null || p.getPageName() == null || p.getActionName() == null) continue;
            if ("VIEW".equalsIgnoreCase(p.getActionName()) && Boolean.TRUE.equals(p.getIsAllowed())) {
                allowed.add(p.getPageName().trim().toUpperCase(Locale.ENGLISH));
            }
        }
        return allowed;
    }

    private AiSettings getOrCreateInternal() {
        return repository.findById(SINGLETON_ID).orElseGet(() -> repository.save(
                AiSettings.builder()
                        .id(SINGLETON_ID)
                        .enabled(Boolean.TRUE)
                        .assistantName(defaultAssistantName)
                        .provider(normalizeProvider(defaultProvider))
                        .modelName(defaultModel)
                        .maxTokens(1024)
                        .temperature(0.2)
                        .fallbackToBuiltin(Boolean.TRUE)
                        .systemPrompt(DEFAULT_SYSTEM_PROMPT)
                        .updatedBy("System")
                        .updatedAt(LocalDateTime.now(ZoneId.systemDefault()))
                        .build()
        ));
    }

    private Map<String, Object> toAdminDto(AiSettings cfg) {
        boolean envConfigured = hasText(envApiKey);
        boolean dbConfigured = hasText(cfg.getApiKey());
        String keySource = "NONE";
        if (envConfigured) {
            keySource = "ENV";
        } else if (dbConfigured) {
            keySource = "DB";
        }
        String apiKey = resolveEffectiveApiKey(cfg);
        String effectiveProvider = resolveEffectiveProvider(cfg.getProvider(), apiKey, cfg.getCustomBaseUrl());
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("enabled", Boolean.TRUE.equals(cfg.getEnabled()));
        dto.put("assistantName", safeName(cfg.getAssistantName()));
        dto.put("provider", normalizeProvider(cfg.getProvider()));
        dto.put("effectiveProvider", effectiveProvider);
        dto.put("modelName", cfg.getModelName());
        dto.put("customBaseUrl", cfg.getCustomBaseUrl() != null ? cfg.getCustomBaseUrl() : "");
        dto.put("apiKeyConfigured", envConfigured || dbConfigured);
        dto.put("apiKeySource", keySource);
        dto.put("detectedProvider", (envConfigured || dbConfigured) ? detectProviderFromKey(apiKey) : "");
        dto.put("maxTokens", cfg.getMaxTokens() != null ? cfg.getMaxTokens() : 1024);
        dto.put("temperature", cfg.getTemperature() != null ? cfg.getTemperature() : 0.2);
        dto.put("fallbackToBuiltin", Boolean.TRUE.equals(cfg.getFallbackToBuiltin()));
        dto.put("systemPrompt", hasText(cfg.getSystemPrompt()) ? cfg.getSystemPrompt() : DEFAULT_SYSTEM_PROMPT);
        dto.put("updatedBy", cfg.getUpdatedBy());
        dto.put("updatedAt", cfg.getUpdatedAt());
        return dto;
    }

    private String resolveEffectiveApiKey(AiSettings cfg) {
        if (hasText(envApiKey)) {
            return sanitizeApiKey(envApiKey);
        }
        return hasText(cfg.getApiKey()) ? sanitizeApiKey(cfg.getApiKey()) : "";
    }

    private String normalizeProvider(String raw) {
        String p = raw != null ? raw.trim().toUpperCase(Locale.ENGLISH) : "BUILT_IN";
        return ALLOWED_PROVIDERS.contains(p) ? p : "BUILT_IN";
    }

    private String safeName(String name) {
        return hasText(name) ? name.trim() : defaultAssistantName;
    }

    private String clamp(String text, int maxLen) {
        String trimmed = text.trim();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    private boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
