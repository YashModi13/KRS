-- liquibase formatted sql

-- changeset KRS:46-add-notification-sound-setting splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Add dynamic notification_sound preset column to app_settings table

ALTER TABLE krs_schema.app_settings
    ADD COLUMN IF NOT EXISTS notification_sound VARCHAR(40) NOT NULL DEFAULT 'CLASSIC_CHIME';
