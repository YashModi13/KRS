-- liquibase formatted sql

-- changeset KRS:50-create-notification-module-rules
CREATE TABLE IF NOT EXISTS krs_schema.notification_module_rules (
    id                 BIGSERIAL PRIMARY KEY,
    api_prefix         VARCHAR(150) NOT NULL UNIQUE,
    label              VARCHAR(100) NOT NULL,
    target_route       VARCHAR(200) NOT NULL,
    deep_link_param    VARCHAR(40)  NULL,
    notif_type         VARCHAR(40)  NOT NULL DEFAULT 'GENERAL',
    icon               VARCHAR(16)  NULL,
    action_label       VARCHAR(60)  NULL,
    is_enabled         BOOLEAN      NOT NULL DEFAULT TRUE,
    notify_full_chain  BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order         INTEGER      NOT NULL DEFAULT 100,
    updated_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_notif_module_rules_enabled_order
    ON krs_schema.notification_module_rules (is_enabled, sort_order);

INSERT INTO krs_schema.notification_module_rules
    (api_prefix, label, target_route, deep_link_param, notif_type, icon, action_label, is_enabled, notify_full_chain, sort_order)
VALUES
    ('/api/admin/db-backup/restore', 'Database Restore', '/admin/db-backup', NULL,     'DB_BACKUP', '🗄️', 'Open Backups →',     TRUE, TRUE,  10),
    ('/api/admin/db-backup',         'Database Backup',  '/admin/db-backup', NULL,     'DB_BACKUP', '🗄️', 'Open Backups →',     TRUE, TRUE,  20),
    ('/api/admin/email',             'Email & 2FA Settings', '/admin/email-settings', NULL, 'GENERAL', '📧', 'Open Email Logs →', TRUE, TRUE, 30),
    ('/api/admin/error-logs',        'System Error Logs', '/admin/error-logs', NULL,   'GENERAL',   '🚨', 'View Error Logs →',  TRUE, TRUE,  40),
    ('/api/new-tenders',             'Tender',           '/new-tenders',     'editId', 'APPROVAL',  '📝', 'Open Tender →',      TRUE, TRUE,  50),
    ('/api/projects',                'Project',          '/projects',        'openId', 'GENERAL',   '🏗️', 'Open Project →',     TRUE, TRUE,  60),
    ('/api/approvals',               'Approval',         '/approvals',       NULL,     'APPROVAL',  '✅', 'View Approvals →',   TRUE, TRUE,  70),
    ('/api/ra-bills',                'RA Bill',          '/ra-bills',        'billId', 'APPROVAL',  '💰', 'Open RA Bill →',     TRUE, TRUE,  80),
    ('/api/deposits',                'Deposit',          '/deposits',        NULL,     'RM_SD',     '🏦', 'View Deposits →',    TRUE, TRUE,  90),
    ('/api/tasks',                   'Task',             '/daily-tasks',     NULL,     'GENERAL',   '☑️', 'Open Tasks →',       TRUE, TRUE, 100),
    ('/api/todos',                   'Task',             '/daily-tasks',     NULL,     'GENERAL',   '☑️', 'Open Tasks →',       TRUE, TRUE, 110),
    ('/api/users',                   'User',             '/admin/users',     'editId', 'GENERAL',   '👤', 'Open User →',        TRUE, TRUE, 120),
    ('/api/roles',                   'Role',             '/admin/roles',     'editId', 'GENERAL',   '🛡️', 'Open Role →',        TRUE, TRUE, 130),
    ('/api/permissions',             'Permissions',      '/admin/roles',     NULL,     'GENERAL',   '🔐', 'View Roles →',       TRUE, TRUE, 140),
    ('/api/department-masters',      'Department',       '/admin/master-data?tab=department', NULL, 'GENERAL', '🏢', 'Open Master Data →', TRUE, TRUE, 150),
    ('/api/ref-person-masters',      'Reference Person', '/admin/master-data?tab=ref_person', NULL, 'GENERAL', '👥', 'Open Master Data →', TRUE, TRUE, 160),
    ('/api/related-to-masters',      'Related To',       '/admin/master-data?tab=related_to', NULL, 'GENERAL', '🏷️', 'Open Master Data →', TRUE, TRUE, 170),
    ('/api/settings',                'Settings',         '/settings',        NULL,     'GENERAL',   '⚙️', 'Open Settings →',    TRUE, TRUE, 180),
    ('/api/tenders',                 'Project',          '/projects',        'openId', 'GENERAL',   '🏗️', 'Open Project →',     TRUE, TRUE, 190)
ON CONFLICT (api_prefix) DO NOTHING;
