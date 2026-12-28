-- liquibase formatted sql

-- changeset KRS:43-create-app-settings splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Create singleton app_settings table for DB-backed General, Branding, Logo, and Login Page preferences

CREATE TABLE IF NOT EXISTS krs_schema.app_settings (
    id BIGINT PRIMARY KEY,
    app_name VARCHAR(120) NOT NULL DEFAULT 'KRS Construction',
    organization_title VARCHAR(180) NOT NULL DEFAULT 'Gujarat PWD',
    default_fiscal_year VARCHAR(20) NOT NULL DEFAULT '2026-2027',
    login_tagline VARCHAR(255) NOT NULL DEFAULT 'Enterprise Project Management & PWD Tracking Platform',
    login_footer VARCHAR(255) NOT NULL DEFAULT '© 2026 Gujarat PWD. All rights reserved.',
    logo_storage_path VARCHAR(500) NULL,
    logo_content_type VARCHAR(80) NULL,
    updated_by VARCHAR(150) NULL,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO krs_schema.app_settings (
    id, app_name, organization_title, default_fiscal_year, login_tagline, login_footer, updated_by, updated_at
)
SELECT 1,
       'KRS Construction',
       'Gujarat PWD',
       '2026-2027',
       'Enterprise Project Management & PWD Tracking Platform',
       '© 2026 Gujarat PWD. All rights reserved.',
       'System',
       CURRENT_TIMESTAMP
WHERE NOT EXISTS (
    SELECT 1 FROM krs_schema.app_settings WHERE id = 1
);
