-- liquibase formatted sql

-- changeset KRS:55-create-ai-assistant-settings splitStatements:false runInTransaction:true
-- comment: Create singleton ai_settings table for configurable AI chatbox (Groq, Gemini, OpenRouter, or Built-in RBAC DB Assistant)

DO $$
BEGIN
    CREATE TABLE IF NOT EXISTS krs_schema.ai_settings (
        id                   BIGINT PRIMARY KEY,
        enabled              BOOLEAN      NOT NULL DEFAULT TRUE,
        assistant_name       VARCHAR(80)  NOT NULL DEFAULT 'KRS AI Assistant',
        provider             VARCHAR(30)  NOT NULL DEFAULT 'BUILT_IN',
        model_name           VARCHAR(120) NOT NULL DEFAULT 'llama-3.3-70b-versatile',
        api_key              TEXT,
        max_tokens           INTEGER      NOT NULL DEFAULT 1024,
        temperature          DOUBLE PRECISION NOT NULL DEFAULT 0.2,
        fallback_to_builtin  BOOLEAN      NOT NULL DEFAULT TRUE,
        system_prompt        TEXT,
        updated_by           VARCHAR(120),
        updated_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
    );

    INSERT INTO krs_schema.ai_settings (
        id, enabled, assistant_name, provider, model_name, max_tokens, temperature, fallback_to_builtin, system_prompt, updated_by, updated_at
    )
    SELECT
        1,
        TRUE,
        'KRS AI Assistant',
        'BUILT_IN',
        'llama-3.3-70b-versatile',
        1024,
        0.2,
        TRUE,
        'You are KRS AI Assistant for KRS Construction Management. Answer clearly, concisely, and in plain non-technical language using ONLY the live database context provided below. Format rupee amounts in Indian numbering (e.g. ₹12,50,000). Never invent records, numbers, or dates. If the user asks about data that is not included in the context (for example, restricted modules they do not have VIEW permission for), politely explain that they do not have access to that module.',
        'System',
        CURRENT_TIMESTAMP
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.ai_settings WHERE id = 1
    );
END $$;
