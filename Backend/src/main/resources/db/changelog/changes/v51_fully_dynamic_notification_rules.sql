-- liquibase formatted sql

-- changeset KRS:51-fully-dynamic-notification-rules
ALTER TABLE krs_schema.notification_module_rules
    ADD COLUMN IF NOT EXISTS page_key              VARCHAR(80)  NULL,
    ADD COLUMN IF NOT EXISTS ws_topics             VARCHAR(255) NULL,
    ADD COLUMN IF NOT EXISTS entity_name           VARCHAR(80)  NULL,
    ADD COLUMN IF NOT EXISTS is_singleton          BOOLEAN      NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS path_contains         VARCHAR(100) NULL,
    ADD COLUMN IF NOT EXISTS target_route_template VARCHAR(255) NULL,
    ADD COLUMN IF NOT EXISTS action_verb_override  VARCHAR(60)  NULL,
    ADD COLUMN IF NOT EXISTS priority_override     VARCHAR(20)  NULL;

ALTER TABLE krs_schema.notification_module_rules
    DROP CONSTRAINT IF EXISTS notification_module_rules_api_prefix_key;

CREATE UNIQUE INDEX IF NOT EXISTS uq_notif_module_rules_prefix_sub
    ON krs_schema.notification_module_rules (api_prefix, COALESCE(path_contains, ''));

-- Backfill existing module rules with dynamic metadata (zero static maps needed in code)
UPDATE krs_schema.notification_module_rules SET
    page_key = 'DB_BACKUP', ws_topics = 'ALL', action_verb_override = 'Restored', priority_override = 'HIGH',
    target_route_template = '/admin/db-backup'
WHERE api_prefix = '/api/admin/db-backup/restore' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'DB_BACKUP', ws_topics = 'DB_BACKUP', entity_name = 'DbBackupConfig', is_singleton = TRUE,
    target_route_template = '/admin/db-backup'
WHERE api_prefix = '/api/admin/db-backup' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'EMAIL_SETTINGS', ws_topics = 'EMAIL_SETTINGS', entity_name = 'EmailConfig', is_singleton = TRUE,
    target_route_template = '/admin/email-settings'
WHERE api_prefix = '/api/admin/email' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'ERROR_LOGS', ws_topics = 'ERROR_LOGS', target_route_template = '/admin/error-logs'
WHERE api_prefix = '/api/admin/error-logs' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'NEW_TENDERS', ws_topics = 'NEW_TENDERS,DASHBOARD,PROJECTS,DEPOSITS', entity_name = 'NewTender',
    target_route_template = '/new-tenders?editId={id}'
WHERE api_prefix = '/api/new-tenders' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'PROJECTS', ws_topics = 'PROJECTS,DASHBOARD,DEPOSITS,RA_BILLS,APPROVALS', entity_name = 'Project',
    target_route_template = '/projects?openId={id}'
WHERE api_prefix = '/api/projects' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'APPROVALS', ws_topics = 'APPROVALS,PROJECTS,DASHBOARD,RA_BILLS', entity_name = 'Approval',
    target_route_template = '/approvals'
WHERE api_prefix = '/api/approvals' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'RA_BILLS', ws_topics = 'RA_BILLS,PROJECTS,DEPOSITS,DASHBOARD,SETTINGS', entity_name = 'RaBill',
    target_route_template = '/ra-bills?billId={id}'
WHERE api_prefix = '/api/ra-bills' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'DEPOSITS', ws_topics = 'DEPOSITS,PROJECTS,DASHBOARD', entity_name = 'ProjectDeposit',
    target_route_template = '/deposits'
WHERE api_prefix = '/api/deposits' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'DAILY_TASKS', ws_topics = 'DAILY_TASKS,DASHBOARD', entity_name = 'DailyTask',
    target_route_template = '/daily-tasks'
WHERE api_prefix = '/api/tasks' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'DAILY_TASKS', ws_topics = 'DASHBOARD,DAILY_TASKS', entity_name = 'TodoGoal',
    target_route_template = '/daily-tasks'
WHERE api_prefix = '/api/todos' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'USER_MANAGEMENT', ws_topics = 'USERS,PERMISSIONS', entity_name = 'User',
    target_route_template = '/admin/users?editId={id}'
WHERE api_prefix = '/api/users' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'ROLE_MANAGEMENT', ws_topics = 'ROLES,PERMISSIONS', entity_name = 'Role',
    target_route_template = '/admin/roles?editId={id}'
WHERE api_prefix = '/api/roles' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'ROLE_MANAGEMENT', ws_topics = 'PERMISSIONS,ROLES,USERS',
    target_route_template = '/admin/roles'
WHERE api_prefix = '/api/permissions' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'MASTER_DATA', ws_topics = 'MASTER_DATA,PROJECTS,NEW_TENDERS', entity_name = 'DepartmentMaster',
    target_route_template = '/admin/master-data?tab=department'
WHERE api_prefix = '/api/department-masters' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'MASTER_DATA', ws_topics = 'MASTER_DATA,PROJECTS,NEW_TENDERS', entity_name = 'RefPersonMaster',
    target_route_template = '/admin/master-data?tab=ref_person'
WHERE api_prefix = '/api/ref-person-masters' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'MASTER_DATA', ws_topics = 'MASTER_DATA,PROJECTS,NEW_TENDERS', entity_name = 'RelatedToMaster',
    target_route_template = '/admin/master-data?tab=related_to'
WHERE api_prefix = '/api/related-to-masters' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'SETTINGS', ws_topics = 'APP_SETTINGS,SETTINGS', entity_name = 'AppSettings', is_singleton = TRUE,
    target_route_template = '/settings'
WHERE api_prefix = '/api/settings' AND path_contains IS NULL;

UPDATE krs_schema.notification_module_rules SET
    page_key = 'PROJECTS', ws_topics = 'PROJECTS,DASHBOARD', entity_name = 'Tender',
    target_route_template = '/projects?openId={id}'
WHERE api_prefix = '/api/tenders' AND path_contains IS NULL;

-- Sub-resource & special-action rules (replaces all hardcoded if/else logic in Java)
INSERT INTO krs_schema.notification_module_rules
    (api_prefix, path_contains, label, target_route, target_route_template, deep_link_param, notif_type, icon, action_label, page_key, ws_topics, entity_name, is_singleton, action_verb_override, priority_override, is_enabled, notify_full_chain, sort_order)
VALUES
    ('/api/projects',               '/locations', 'Site Location',       '/projects',             '/projects?openId={id}&tab=locations', 'openId', 'GENERAL',  '🏫', 'Open Locations →',  'PROJECTS',       'PROJECTS,DASHBOARD,DEPOSITS',             'ProjectLocation',    FALSE, NULL,          NULL,   TRUE, TRUE, 51),
    ('/api/projects',               '/documents', 'Document',            '/projects',             '/projects?openId={id}&tab=documents', 'openId', 'GENERAL',  '📎', 'Open Documents →',  'PROJECTS',       'PROJECTS,DASHBOARD',                      'ProjectDocument',    FALSE, NULL,          NULL,   TRUE, TRUE, 52),
    ('/api/projects',               '/approvals', 'Approval',            '/projects',             '/projects?openId={id}&tab=approvals', 'openId', 'APPROVAL', '✅', 'Open Approvals →',  'PROJECTS',       'APPROVALS,PROJECTS,DASHBOARD,RA_BILLS',   'Approval',           FALSE, NULL,          NULL,   TRUE, TRUE, 53),
    ('/api/projects',               '/ra-bills',  'RA Bill',             '/projects',             '/projects?openId={id}&tab=rabills',   'openId', 'APPROVAL', '💰', 'Open RA Bills →',   'PROJECTS',       'RA_BILLS,PROJECTS,DEPOSITS,DASHBOARD',    'RaBill',             FALSE, NULL,          NULL,   TRUE, TRUE, 54),
    ('/api/new-tenders',            '/award',     'Tender',              '/projects',             '/projects?openId={id}',               'openId', 'APPROVAL', '🏆', 'Open Project →',    'PROJECTS',       'NEW_TENDERS,PROJECTS,DASHBOARD,DEPOSITS', 'NewTender',          FALSE, 'Awarded',     NULL,   TRUE, TRUE, 41),
    ('/api/new-tenders',            '/rollback',  'Project',             '/new-tenders',          '/new-tenders?editId={id}',            'editId', 'APPROVAL', '↩️', 'Open Tender →',     'NEW_TENDERS',    'NEW_TENDERS,PROJECTS,DASHBOARD,DEPOSITS', 'NewTender',          FALSE, 'Rolled Back', 'HIGH', TRUE, TRUE, 42),
    ('/api/admin/email/templates',  NULL,         'Email Template',      '/admin/email-settings', '/admin/email-settings',               NULL,     'GENERAL',  '🎨', 'Open Email Logs →', 'EMAIL_SETTINGS', 'EMAIL_SETTINGS',                          'EmailTemplate',      FALSE, NULL,          NULL,   TRUE, TRUE, 25),
    ('/api/admin/db-backup/config', NULL,         'Backup Schedule',     '/admin/db-backup',      '/admin/db-backup',                    NULL,     'DB_BACKUP','⏰', 'Open Backups →',    'DB_BACKUP',      'DB_BACKUP',                               'DbBackupConfig',     TRUE,  NULL,          NULL,   TRUE, TRUE, 15),
    ('/api/settings/ra-bill-rates', NULL,         'RA Bill Rates',       '/settings',             '/settings',                           NULL,     'SETTINGS', '📊', 'Open Settings →',   'SETTINGS',       'SETTINGS',                                'RaBillRateSettings', TRUE,  NULL,          NULL,   TRUE, TRUE, 175)
ON CONFLICT (api_prefix, COALESCE(path_contains, '')) DO NOTHING;
