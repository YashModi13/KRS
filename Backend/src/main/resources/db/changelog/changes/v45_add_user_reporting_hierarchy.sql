-- liquibase formatted sql

-- changeset KRS:45-user-reporting-hierarchy splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Add reported_to_user_id hierarchy column to users (no default; mandatory for non-SUPER_ADMIN in app logic) and assign existing non-SUPER_ADMIN users to DUSHYANT

-- 1. Add nullable FK column with NO default value
ALTER TABLE krs_schema.users
    ADD COLUMN IF NOT EXISTS reported_to_user_id BIGINT NULL
        REFERENCES krs_schema.users(id) ON DELETE SET NULL;

-- 2. Index for fast hierarchy/team queries
CREATE INDEX IF NOT EXISTS idx_users_reported_to_user_id
    ON krs_schema.users (reported_to_user_id);

-- 3. One-time migration: point existing non-SUPER_ADMIN users to DUSHYANT (if DUSHYANT exists)
DO $$
DECLARE
    v_dushyant_id BIGINT;
BEGIN
    SELECT id
    INTO v_dushyant_id
    FROM krs_schema.users
    WHERE UPPER(username) = 'DUSHYANT'
    LIMIT 1;

    IF v_dushyant_id IS NOT NULL THEN
        UPDATE krs_schema.users u
        SET reported_to_user_id = v_dushyant_id
        WHERE u.id <> v_dushyant_id
          AND u.reported_to_user_id IS NULL
          AND NOT EXISTS (
              SELECT 1
              FROM krs_schema.user_roles ur
              JOIN krs_schema.roles r ON r.id = ur.role_id
              WHERE ur.user_id = u.id
                AND UPPER(REPLACE(r.name, 'ROLE_', '')) = 'SUPER_ADMIN'
          );
    END IF;
END $$;
