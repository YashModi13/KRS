-- liquibase formatted sql

-- changeset KRS:48-add-user-last-seen-at
ALTER TABLE krs_schema.users
    ADD COLUMN IF NOT EXISTS last_seen_at TIMESTAMP NULL;

CREATE INDEX IF NOT EXISTS idx_users_last_seen_at
    ON krs_schema.users (last_seen_at);
