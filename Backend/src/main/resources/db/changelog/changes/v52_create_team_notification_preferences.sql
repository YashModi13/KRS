-- liquibase formatted sql

-- changeset KRS:52-create-team-notification-preferences
CREATE TABLE IF NOT EXISTS krs_schema.team_notification_preferences (
    id                BIGSERIAL   PRIMARY KEY,
    manager_user_id   BIGINT      NOT NULL REFERENCES krs_schema.users(id) ON DELETE CASCADE,
    member_user_id    BIGINT      NOT NULL REFERENCES krs_schema.users(id) ON DELETE CASCADE,
    mute_all          BOOLEAN     NOT NULL DEFAULT FALSE,
    page_key          VARCHAR(80) NULL,
    action_type       VARCHAR(20) NULL,
    is_enabled        BOOLEAN     NOT NULL DEFAULT TRUE,
    updated_at        TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_team_notif_prefs_pair
    ON krs_schema.team_notification_preferences (manager_user_id, member_user_id);

CREATE UNIQUE INDEX IF NOT EXISTS uq_team_notif_prefs_rule
    ON krs_schema.team_notification_preferences (
        manager_user_id,
        member_user_id,
        mute_all,
        COALESCE(page_key, ''),
        COALESCE(action_type, '')
    );
