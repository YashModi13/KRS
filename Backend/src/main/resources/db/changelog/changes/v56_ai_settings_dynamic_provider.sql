-- liquibase formatted sql

-- changeset KRS:56-ai-settings-dynamic-provider splitStatements:false runInTransaction:true
-- comment: Add custom_base_url to ai_settings so any HTTPS OpenAI-compatible AI provider can connect dynamically

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'krs_schema'
          AND table_name = 'ai_settings'
          AND column_name = 'custom_base_url'
    ) THEN
        ALTER TABLE krs_schema.ai_settings
            ADD COLUMN custom_base_url TEXT;
    END IF;
END $$;
