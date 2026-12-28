-- liquibase formatted sql

-- changeset KRS:42-create-db-backup-scheduler-config splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Create db_backup_config singleton table for configurable auto S3 backup scheduler and seed DB_BACKUP EDIT RBAC permission

CREATE TABLE IF NOT EXISTS krs_schema.db_backup_config (
    id BIGINT PRIMARY KEY,
    scheduler_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    frequency VARCHAR(20) NOT NULL DEFAULT 'DAILY',
    schedule_time VARCHAR(10) NOT NULL DEFAULT '02:00',
    day_of_week VARCHAR(15) NOT NULL DEFAULT 'SUNDAY',
    interval_hours INT NOT NULL DEFAULT 24,
    timezone VARCHAR(60) NOT NULL DEFAULT 'Asia/Kolkata',
    last_run_at TIMESTAMP NULL,
    last_run_status VARCHAR(20) NULL,
    last_run_message TEXT NULL,
    next_run_at TIMESTAMP NULL,
    updated_by VARCHAR(150) NULL,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO krs_schema.db_backup_config (
    id, scheduler_enabled, frequency, schedule_time, day_of_week, interval_hours, timezone, updated_by, updated_at
)
SELECT 1, FALSE, 'DAILY', '02:00', 'SUNDAY', 24, 'Asia/Kolkata', 'System', CURRENT_TIMESTAMP
WHERE NOT EXISTS (
    SELECT 1 FROM krs_schema.db_backup_config WHERE id = 1
);

DO $$
DECLARE
    v_super_admin_id BIGINT;
BEGIN
    -- Add EDIT action mapping to DB_BACKUP so scheduler configuration is strictly permission-based
    INSERT INTO krs_schema.page_action_mapping (page_id, action_id, is_active, created_at, updated_at)
    SELECT pm.id, am.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM krs_schema.page_master pm
    JOIN krs_schema.action_master am ON UPPER(am.action_name) = 'EDIT'
    WHERE UPPER(pm.page_name) = 'DB_BACKUP'
      AND NOT EXISTS (
        SELECT 1 FROM krs_schema.page_action_mapping pam
        WHERE pam.page_id = pm.id AND pam.action_id = am.id
      );

    -- Grant DB_BACKUP EDIT to SUPER_ADMIN by default
    SELECT id INTO v_super_admin_id FROM krs_schema.roles WHERE UPPER(name) = 'SUPER_ADMIN' LIMIT 1;
    IF v_super_admin_id IS NOT NULL THEN
        INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
        SELECT v_super_admin_id, pam.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
        FROM krs_schema.page_action_mapping pam
        JOIN krs_schema.page_master pm ON pm.id = pam.page_id
        JOIN krs_schema.action_master am ON am.id = pam.action_id
        WHERE UPPER(pm.page_name) = 'DB_BACKUP'
          AND UPPER(am.action_name) = 'EDIT'
          AND NOT EXISTS (
            SELECT 1 FROM krs_schema.role_page_action_mapping rpm
            WHERE rpm.role_id = v_super_admin_id AND rpm.page_action_id = pam.id
          );
    END IF;
END $$;
