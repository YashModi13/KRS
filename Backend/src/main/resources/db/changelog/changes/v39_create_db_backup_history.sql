-- liquibase formatted sql

-- changeset KRS:39-create-db-backup-history splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Create db_backup_history table and seed RBAC permissions for Database Backup & Restore module

CREATE TABLE IF NOT EXISTS krs_schema.db_backup_history (
    id BIGSERIAL PRIMARY KEY,
    operation_type VARCHAR(30) NOT NULL,
    file_name VARCHAR(500) NOT NULL,
    file_size_bytes BIGINT DEFAULT 0,
    file_storage_path VARCHAR(500),
    table_count INT DEFAULT 0,
    row_count BIGINT DEFAULT 0,
    statements_executed INT DEFAULT 0,
    status VARCHAR(20) NOT NULL,
    message TEXT,
    error_details TEXT,
    performed_by VARCHAR(150),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

DO $$
DECLARE
    v_super_admin_id BIGINT;
BEGIN
    -- Seed DB_BACKUP page
    INSERT INTO krs_schema.page_master (page_name, route_url, is_active, created_at, updated_at)
    SELECT 'DB_BACKUP', '/admin/db-backup', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.page_master pm WHERE UPPER(pm.page_name) = 'DB_BACKUP'
    );

    -- Seed page-action mappings: VIEW, EXPORT, UPLOAD, DELETE
    INSERT INTO krs_schema.page_action_mapping (page_id, action_id, is_active, created_at, updated_at)
    SELECT pm.id, am.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM (VALUES ('VIEW'), ('EXPORT'), ('UPLOAD'), ('DELETE')) AS a(action_name)
    JOIN krs_schema.page_master pm ON UPPER(pm.page_name) = 'DB_BACKUP'
    JOIN krs_schema.action_master am ON UPPER(am.action_name) = a.action_name
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.page_action_mapping pam
        WHERE pam.page_id = pm.id AND pam.action_id = am.id
    );

    -- Grant full DB_BACKUP access to SUPER_ADMIN by default
    SELECT id INTO v_super_admin_id FROM krs_schema.roles WHERE UPPER(name) = 'SUPER_ADMIN' LIMIT 1;
    IF v_super_admin_id IS NOT NULL THEN
        INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
        SELECT v_super_admin_id, pam.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
        FROM krs_schema.page_action_mapping pam
        JOIN krs_schema.page_master pm ON pm.id = pam.page_id
        WHERE UPPER(pm.page_name) = 'DB_BACKUP'
          AND NOT EXISTS (
            SELECT 1 FROM krs_schema.role_page_action_mapping rpm
            WHERE rpm.role_id = v_super_admin_id AND rpm.page_action_id = pam.id
        );
    END IF;
END $$;
