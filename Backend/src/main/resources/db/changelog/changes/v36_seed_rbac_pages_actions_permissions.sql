-- liquibase formatted sql

-- changeset KRS:36-seed-rbac-pages-actions-permissions splitStatements:false runInTransaction:true
DO $$
DECLARE
    v_page_id BIGINT;
    v_action_id BIGINT;
    v_pam_id BIGINT;
    v_super_admin_id BIGINT;
    v_admin_id BIGINT;
    v_user_id BIGINT;
BEGIN
    -- 1. Seed Action Master
    INSERT INTO krs_schema.action_master (action_name, is_active, created_at, updated_at)
    SELECT a.action_name, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM (VALUES ('VIEW'), ('CREATE'), ('EDIT'), ('DELETE'), ('EXPORT'), ('UPLOAD')) AS a(action_name)
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.action_master am WHERE UPPER(am.action_name) = a.action_name
    );

    -- 2. Seed Page Master (all active routes/modules)
    INSERT INTO krs_schema.page_master (page_name, route_url, is_active, created_at, updated_at)
    SELECT p.page_name, p.route_url, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM (VALUES
        ('DASHBOARD', '/dashboard'),
        ('PROJECTS', '/projects'),
        ('RA_BILLS', '/ra-bills'),
        ('APPROVALS', '/approvals'),
        ('TIME_EXTENSIONS', '/eot'),
        ('DAILY_TASKS', '/daily-tasks'),
        ('COMPLETION', '/completion'),
        ('USER_MANAGEMENT', '/admin/users'),
        ('ROLE_MANAGEMENT', '/admin/roles'),
        ('MASTER_DATA', '/admin/master-data'),
        ('ERROR_LOGS', '/admin/error-logs'),
        ('EMAIL_SETTINGS', '/admin/email-settings'),
        ('SETTINGS', '/settings')
    ) AS p(page_name, route_url)
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.page_master pm WHERE UPPER(pm.page_name) = p.page_name
    );

    -- 3. Seed Page-Action Mappings
    INSERT INTO krs_schema.page_action_mapping (page_id, action_id, is_active, created_at, updated_at)
    SELECT pm.id, am.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM (VALUES
        ('DASHBOARD', 'VIEW'),
        ('PROJECTS', 'VIEW'), ('PROJECTS', 'CREATE'), ('PROJECTS', 'EDIT'), ('PROJECTS', 'DELETE'), ('PROJECTS', 'EXPORT'), ('PROJECTS', 'UPLOAD'),
        ('RA_BILLS', 'VIEW'), ('RA_BILLS', 'CREATE'), ('RA_BILLS', 'EDIT'), ('RA_BILLS', 'DELETE'), ('RA_BILLS', 'UPLOAD'),
        ('APPROVALS', 'VIEW'), ('APPROVALS', 'CREATE'), ('APPROVALS', 'EDIT'),
        ('TIME_EXTENSIONS', 'VIEW'), ('TIME_EXTENSIONS', 'CREATE'), ('TIME_EXTENSIONS', 'EDIT'),
        ('DAILY_TASKS', 'VIEW'), ('DAILY_TASKS', 'CREATE'), ('DAILY_TASKS', 'EDIT'), ('DAILY_TASKS', 'DELETE'),
        ('COMPLETION', 'VIEW'),
        ('USER_MANAGEMENT', 'VIEW'), ('USER_MANAGEMENT', 'CREATE'), ('USER_MANAGEMENT', 'EDIT'),
        ('ROLE_MANAGEMENT', 'VIEW'), ('ROLE_MANAGEMENT', 'CREATE'), ('ROLE_MANAGEMENT', 'EDIT'),
        ('MASTER_DATA', 'VIEW'), ('MASTER_DATA', 'CREATE'), ('MASTER_DATA', 'EDIT'),
        ('ERROR_LOGS', 'VIEW'), ('ERROR_LOGS', 'DELETE'),
        ('EMAIL_SETTINGS', 'VIEW'), ('EMAIL_SETTINGS', 'CREATE'), ('EMAIL_SETTINGS', 'EDIT'), ('EMAIL_SETTINGS', 'DELETE'),
        ('SETTINGS', 'VIEW'), ('SETTINGS', 'EDIT')
    ) AS m(page_name, action_name)
    JOIN krs_schema.page_master pm ON UPPER(pm.page_name) = m.page_name
    JOIN krs_schema.action_master am ON UPPER(am.action_name) = m.action_name
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.page_action_mapping pam
        WHERE pam.page_id = pm.id AND pam.action_id = am.id
    );

    -- 4. Lookup core roles
    SELECT id INTO v_super_admin_id FROM krs_schema.roles WHERE UPPER(name) = 'SUPER_ADMIN' LIMIT 1;
    SELECT id INTO v_admin_id FROM krs_schema.roles WHERE UPPER(name) = 'ADMIN' LIMIT 1;
    SELECT id INTO v_user_id FROM krs_schema.roles WHERE UPPER(name) = 'USER' LIMIT 1;

    -- SUPER_ADMIN: all permissions
    IF v_super_admin_id IS NOT NULL THEN
        INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
        SELECT v_super_admin_id, pam.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
        FROM krs_schema.page_action_mapping pam
        WHERE NOT EXISTS (
            SELECT 1 FROM krs_schema.role_page_action_mapping rpm
            WHERE rpm.role_id = v_super_admin_id AND rpm.page_action_id = pam.id
        );
    END IF;

    -- ADMIN: all operational modules + master data + user management + settings
    IF v_admin_id IS NOT NULL THEN
        INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
        SELECT v_admin_id, pam.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
        FROM krs_schema.page_action_mapping pam
        JOIN krs_schema.page_master pm ON pm.id = pam.page_id
        WHERE UPPER(pm.page_name) NOT IN ('ROLE_MANAGEMENT', 'ERROR_LOGS', 'EMAIL_SETTINGS')
          AND NOT EXISTS (
            SELECT 1 FROM krs_schema.role_page_action_mapping rpm
            WHERE rpm.role_id = v_admin_id AND rpm.page_action_id = pam.id
        );
    END IF;

    -- USER: read operational pages + daily tasks management + view settings
    IF v_user_id IS NOT NULL THEN
        INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
        SELECT v_user_id, pam.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
        FROM krs_schema.page_action_mapping pam
        JOIN krs_schema.page_master pm ON pm.id = pam.page_id
        JOIN krs_schema.action_master am ON am.id = pam.action_id
        WHERE (
            (UPPER(pm.page_name) IN ('DASHBOARD', 'PROJECTS', 'RA_BILLS', 'APPROVALS', 'TIME_EXTENSIONS', 'COMPLETION', 'SETTINGS')
                AND UPPER(am.action_name) = 'VIEW')
            OR (UPPER(pm.page_name) = 'DAILY_TASKS'
                AND UPPER(am.action_name) IN ('VIEW', 'CREATE', 'EDIT'))
        )
        AND NOT EXISTS (
            SELECT 1 FROM krs_schema.role_page_action_mapping rpm
            WHERE rpm.role_id = v_user_id AND rpm.page_action_id = pam.id
        );
    END IF;
END $$;
