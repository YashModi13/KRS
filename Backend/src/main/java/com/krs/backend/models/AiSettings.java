package com.krs.backend.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "ai_settings", schema = "krs_schema")
public class AiSettings {

    @Id
    private Long id;

    @Column(name = "enabled", nullable = false)
    private Boolean enabled;

    @Column(name = "assistant_name", nullable = false, length = 80)
    private String assistantName;

    @Column(name = "provider", nullable = false, length = 30)
    private String provider;

    @Column(name = "model_name", nullable = false, length = 120)
    private String modelName;

    @Column(name = "api_key", columnDefinition = "TEXT")
    private String apiKey;

    @Column(name = "custom_base_url", columnDefinition = "TEXT")
    private String customBaseUrl;

    @Column(name = "max_tokens", nullable = false)
    private Integer maxTokens;

    @Column(name = "temperature", nullable = false)
    private Double temperature;

    @Column(name = "fallback_to_builtin", nullable = false)
    private Boolean fallbackToBuiltin;

    @Column(name = "system_prompt", columnDefinition = "TEXT")
    private String systemPrompt;

    @Column(name = "updated_by", length = 120)
    private String updatedBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
