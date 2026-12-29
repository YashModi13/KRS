-- liquibase formatted sql

-- changeset KRS:57-create-ai-chat-history splitStatements:false runInTransaction:true
-- comment: Add per-user AI chat session and message history tables with indexes and cascade delete

DO $$
BEGIN
    CREATE TABLE IF NOT EXISTS krs_schema.ai_chat_sessions (
        id          BIGSERIAL PRIMARY KEY,
        user_id     BIGINT       NOT NULL REFERENCES krs_schema.users(id) ON DELETE CASCADE,
        title       VARCHAR(160) NOT NULL,
        created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
        updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
    );

    CREATE INDEX IF NOT EXISTS idx_ai_chat_sessions_user_updated
        ON krs_schema.ai_chat_sessions (user_id, updated_at DESC, id DESC);

    CREATE TABLE IF NOT EXISTS krs_schema.ai_chat_messages (
        id            BIGSERIAL PRIMARY KEY,
        session_id    BIGINT      NOT NULL REFERENCES krs_schema.ai_chat_sessions(id) ON DELETE CASCADE,
        role          VARCHAR(20) NOT NULL,
        content       TEXT        NOT NULL,
        provider      VARCHAR(40),
        model_name    VARCHAR(120),
        used_fallback BOOLEAN     NOT NULL DEFAULT FALSE,
        created_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
    );

    CREATE INDEX IF NOT EXISTS idx_ai_chat_messages_session_id
        ON krs_schema.ai_chat_messages (session_id, id ASC);
END $$;
