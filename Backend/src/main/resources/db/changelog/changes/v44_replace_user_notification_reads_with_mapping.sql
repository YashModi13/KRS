-- liquibase formatted sql

-- changeset KRS:44-notification-user-mapping splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Replace user_notification_reads with notification_user_mapping, add future-ready columns and indexes so new users never inherit old notifications and notifications can be targeted per user/role

-- 1. Extend notifications table with future-ready optional columns
ALTER TABLE krs_schema.notifications ADD COLUMN IF NOT EXISTS title VARCHAR(200) NULL;
ALTER TABLE krs_schema.notifications ADD COLUMN IF NOT EXISTS priority VARCHAR(20) NOT NULL DEFAULT 'NORMAL';
ALTER TABLE krs_schema.notifications ADD COLUMN IF NOT EXISTS target_route VARCHAR(255) NULL;
ALTER TABLE krs_schema.notifications ADD COLUMN IF NOT EXISTS entity_type VARCHAR(60) NULL;
ALTER TABLE krs_schema.notifications ADD COLUMN IF NOT EXISTS entity_id VARCHAR(80) NULL;
ALTER TABLE krs_schema.notifications ADD COLUMN IF NOT EXISTS metadata_json TEXT NULL;
ALTER TABLE krs_schema.notifications ADD COLUMN IF NOT EXISTS created_by VARCHAR(150) NULL;
ALTER TABLE krs_schema.notifications ADD COLUMN IF NOT EXISTS expires_at TIMESTAMP NULL;

-- 2. Create user-specific notification mapping table
CREATE TABLE IF NOT EXISTS krs_schema.notification_user_mapping (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES krs_schema.users(id) ON DELETE CASCADE,
    notification_id BIGINT NOT NULL REFERENCES krs_schema.notifications(id) ON DELETE CASCADE,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    is_archived BOOLEAN NOT NULL DEFAULT FALSE,
    created_date TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_date TIMESTAMP NULL,
    CONSTRAINT uq_notif_user_mapping UNIQUE (user_id, notification_id)
);

-- 3. Performance indexes for inbox queries, unread counts, FK lookups, and expiry cleanup
CREATE INDEX IF NOT EXISTS idx_num_user_unread
    ON krs_schema.notification_user_mapping (user_id, is_read, is_archived, created_date DESC);

CREATE INDEX IF NOT EXISTS idx_num_user_feed
    ON krs_schema.notification_user_mapping (user_id, is_archived, created_date DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_num_notification_id
    ON krs_schema.notification_user_mapping (notification_id);

CREATE INDEX IF NOT EXISTS idx_notifications_created_at
    ON krs_schema.notifications (created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_notifications_entity
    ON krs_schema.notifications (entity_type, entity_id);

CREATE INDEX IF NOT EXISTS idx_notifications_expires_at
    ON krs_schema.notifications (expires_at)
    WHERE expires_at IS NOT NULL;

-- 4. Migrate existing read records (if legacy table exists) and backfill current users only
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.tables
        WHERE table_schema = 'krs_schema'
          AND table_name = 'user_notification_reads'
    ) THEN
        -- Preserve already-read records with exact read_at timestamp
        INSERT INTO krs_schema.notification_user_mapping (
            user_id, notification_id, is_read, is_archived, created_date, read_date
        )
        SELECT
            unr.user_id,
            unr.notification_id,
            TRUE,
            FALSE,
            COALESCE(n.created_at, unr.read_at, CURRENT_TIMESTAMP),
            COALESCE(unr.read_at, CURRENT_TIMESTAMP)
        FROM krs_schema.user_notification_reads unr
        JOIN krs_schema.notifications n ON n.id = unr.notification_id
        JOIN krs_schema.users u ON u.id = unr.user_id
        ON CONFLICT (user_id, notification_id) DO NOTHING;

        -- Map existing unread notifications ONLY for users that already existed at migration time
        -- (Any brand-new user created after this migration will start with 0 old notifications)
        INSERT INTO krs_schema.notification_user_mapping (
            user_id, notification_id, is_read, is_archived, created_date, read_date
        )
        SELECT
            u.id,
            n.id,
            FALSE,
            FALSE,
            COALESCE(n.created_at, CURRENT_TIMESTAMP),
            NULL
        FROM krs_schema.users u
        CROSS JOIN krs_schema.notifications n
        ON CONFLICT (user_id, notification_id) DO NOTHING;
    END IF;
END $$;

-- 5. Remove legacy user_notification_reads table completely
DROP TABLE IF EXISTS krs_schema.user_notification_reads CASCADE;
