-- liquibase formatted sql

-- changeset KRS:59-list6-requirements splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: List 6 (31-12-2026) — Activity Log, SD types/BG MM, EMD-to-SD, DLP calc basis, Tender Negotiation rounds, RAB FDR & dept rules, Daily Task workflows

-- 1. User Activity Log (Immutable audit trail — no FK cascades so records stay even if target is deleted)
CREATE TABLE IF NOT EXISTS krs_schema.activity_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NULL,
    username VARCHAR(150) NOT NULL,
    action VARCHAR(40) NOT NULL,
    module_key VARCHAR(80) NOT NULL,
    module_label VARCHAR(150) NOT NULL,
    project_id BIGINT NULL,
    project_ref VARCHAR(255) NULL,
    tender_id VARCHAR(255) NULL,
    record_id VARCHAR(100) NULL,
    record_label VARCHAR(500) NULL,
    description TEXT NULL,
    changes_json TEXT NULL,
    target_route VARCHAR(500) NULL,
    browser_device VARCHAR(300) NULL,
    ip_address VARCHAR(100) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_activity_logs_created_at ON krs_schema.activity_logs (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_activity_logs_user_id ON krs_schema.activity_logs (user_id);
CREATE INDEX IF NOT EXISTS idx_activity_logs_module_key ON krs_schema.activity_logs (module_key);
CREATE INDEX IF NOT EXISTS idx_activity_logs_action ON krs_schema.activity_logs (action);
CREATE INDEX IF NOT EXISTS idx_activity_logs_project_id ON krs_schema.activity_logs (project_id);
CREATE INDEX IF NOT EXISTS idx_activity_logs_tender_id ON krs_schema.activity_logs (tender_id);

-- 2. Projects: SD Types, BG/BG MM, EMD-to-SD Conversion, Project Dates & DLP Calculation, Tender Negotiation
ALTER TABLE krs_schema.projects
    ADD COLUMN IF NOT EXISTS sd_mode VARCHAR(30) DEFAULT 'FDR',
    ADD COLUMN IF NOT EXISTS sd_ref_no VARCHAR(255),
    ADD COLUMN IF NOT EXISTS sd_bank_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS sd_status VARCHAR(30) DEFAULT 'Pending',
    ADD COLUMN IF NOT EXISTS sd_bg_type VARCHAR(30),
    ADD COLUMN IF NOT EXISTS sd_bg_amount NUMERIC(18, 2),
    ADD COLUMN IF NOT EXISTS sd_bg_date DATE,
    ADD COLUMN IF NOT EXISTS sd_mm_percent NUMERIC(6, 2),
    ADD COLUMN IF NOT EXISTS sd_mm_fdr_amount NUMERIC(18, 2),
    ADD COLUMN IF NOT EXISTS sd_mm_fdr_no VARCHAR(255),
    ADD COLUMN IF NOT EXISTS sd_mm_fdr_date DATE,
    ADD COLUMN IF NOT EXISTS emd_converted_to_sd BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS emd_conversion_date DATE,
    ADD COLUMN IF NOT EXISTS emd_previous_status VARCHAR(30),
    ADD COLUMN IF NOT EXISTS sd_balance_amount NUMERIC(18, 2),
    ADD COLUMN IF NOT EXISTS sd_balance_type VARCHAR(30),
    ADD COLUMN IF NOT EXISTS sd_balance_ref_no VARCHAR(255),
    ADD COLUMN IF NOT EXISTS sd_balance_bank_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS sd_balance_date DATE,
    ADD COLUMN IF NOT EXISTS site_possession_date DATE,
    ADD COLUMN IF NOT EXISTS dlp_calculated_from VARCHAR(40) DEFAULT 'WORK_COMPLETION',
    ADD COLUMN IF NOT EXISTS negotiation_done VARCHAR(20) DEFAULT 'No',
    ADD COLUMN IF NOT EXISTS quoted_cost NUMERIC(18, 2),
    ADD COLUMN IF NOT EXISTS quoted_above_below_pct NUMERIC(10, 2),
    ADD COLUMN IF NOT EXISTS negotiation_date DATE,
    ADD COLUMN IF NOT EXISTS negotiation_letter_no VARCHAR(255),
    ADD COLUMN IF NOT EXISTS negotiated_amount NUMERIC(18, 2),
    ADD COLUMN IF NOT EXISTS negotiated_above_below_pct NUMERIC(10, 2),
    ADD COLUMN IF NOT EXISTS final_contract_amount NUMERIC(18, 2),
    ADD COLUMN IF NOT EXISTS final_above_below_pct NUMERIC(10, 2),
    ADD COLUMN IF NOT EXISTS negotiation_reduction_amount NUMERIC(18, 2);

-- Backfill existing projects cleanly without overwriting existing values
UPDATE krs_schema.projects
SET sd_mode = COALESCE(sd_mode, 'FDR'),
    sd_ref_no = COALESCE(sd_ref_no, sd_fdr_no),
    sd_status = COALESCE(sd_status, CASE WHEN COALESCE(sd_released, FALSE) = TRUE THEN 'Released' ELSE 'Pending' END),
    emd_converted_to_sd = COALESCE(emd_converted_to_sd, FALSE),
    dlp_calculated_from = COALESCE(dlp_calculated_from, 'WORK_COMPLETION'),
    negotiation_done = COALESCE(negotiation_done, 'No'),
    quoted_cost = COALESCE(quoted_cost, tendered_cost),
    quoted_above_below_pct = COALESCE(quoted_above_below_pct, above_below_percentage),
    final_contract_amount = COALESCE(final_contract_amount, tendered_cost),
    final_above_below_pct = COALESCE(final_above_below_pct, above_below_percentage),
    negotiation_reduction_amount = COALESCE(negotiation_reduction_amount, 0);

-- New Tenders: track EMD-to-SD conversion flags cleanly on rollback/re-award
ALTER TABLE krs_schema.new_tenders
    ADD COLUMN IF NOT EXISTS emd_converted_to_sd BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS emd_conversion_date DATE;

-- 3. Multi-round Tender Negotiation history table
CREATE TABLE IF NOT EXISTS krs_schema.project_negotiation_rounds (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES krs_schema.projects(id) ON DELETE CASCADE,
    round_number INT NOT NULL,
    round_date DATE NULL,
    letter_no VARCHAR(255) NULL,
    negotiated_amount NUMERIC(18, 2) NULL,
    negotiated_pct NUMERIC(10, 2) NULL,
    reduction_amount NUMERIC(18, 2) NULL,
    remarks TEXT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_proj_neg_rounds_project_id ON krs_schema.project_negotiation_rounds (project_id);

-- 4. Department-wise RAB FDR Release Rules & RAB FDR entries
CREATE TABLE IF NOT EXISTS krs_schema.department_rab_fdr_rules (
    id BIGSERIAL PRIMARY KEY,
    department_id BIGINT NULL UNIQUE,
    department_name VARCHAR(500) NOT NULL,
    default_fdr_percent NUMERIC(6, 2) NOT NULL DEFAULT 5.00,
    release_basis VARCHAR(40) NOT NULL DEFAULT 'SUBMISSION_DATE',
    release_days INT NULL DEFAULT 0,
    release_months INT NULL DEFAULT 0,
    rule_description TEXT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by VARCHAR(150) NULL
);

CREATE TABLE IF NOT EXISTS krs_schema.rab_fdrs (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES krs_schema.projects(id) ON DELETE CASCADE,
    ra_bill_id BIGINT NULL REFERENCES krs_schema.ra_bills(id) ON DELETE SET NULL,
    ra_bill_no VARCHAR(255) NOT NULL,
    ra_bill_date DATE NULL,
    ra_bill_amount NUMERIC(18, 2) NOT NULL DEFAULT 0,
    fdr_percent NUMERIC(6, 2) NOT NULL DEFAULT 5.00,
    fdr_amount NUMERIC(18, 2) NOT NULL DEFAULT 0,
    fdr_no VARCHAR(255) NULL,
    bank_name VARCHAR(255) NULL,
    submission_date DATE NULL,
    maturity_date DATE NULL,
    release_due_date DATE NULL,
    release_rule_label VARCHAR(500) NULL,
    manual_due_date_override BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(30) NOT NULL DEFAULT 'Pending',
    actual_release_date DATE NULL,
    remarks TEXT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_rab_fdrs_project_id ON krs_schema.rab_fdrs (project_id);
CREATE INDEX IF NOT EXISTS idx_rab_fdrs_ra_bill_id ON krs_schema.rab_fdrs (ra_bill_id);
CREATE INDEX IF NOT EXISTS idx_rab_fdrs_status ON krs_schema.rab_fdrs (status);
CREATE INDEX IF NOT EXISTS idx_rab_fdrs_release_due_date ON krs_schema.rab_fdrs (release_due_date);

-- Optional flag on RA Bills so RM is NOT double-deducted when covered by RAB FDR
ALTER TABLE krs_schema.ra_bills
    ADD COLUMN IF NOT EXISTS rab_fdr_enabled BOOLEAN DEFAULT FALSE;

-- 5. Daily Tasks Workflow & User Assignment (todo_goals + todo_goal_history)
ALTER TABLE krs_schema.todo_goals
    ADD COLUMN IF NOT EXISTS assigned_to_user_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS assigned_by_user_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS task_status VARCHAR(30) NOT NULL DEFAULT 'Pending',
    ADD COLUMN IF NOT EXISTS workflow_id VARCHAR(80) NULL,
    ADD COLUMN IF NOT EXISTS step_order INT NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS parent_task_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS is_unlocked BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS instructions TEXT NULL,
    ADD COLUMN IF NOT EXISTS next_assigned_to_user_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS next_instructions TEXT NULL,
    ADD COLUMN IF NOT EXISTS next_priority VARCHAR(50) NULL,
    ADD COLUMN IF NOT EXISTS next_target_date DATE NULL,
    ADD COLUMN IF NOT EXISTS project_id BIGINT NULL;

CREATE INDEX IF NOT EXISTS idx_todo_goals_assigned_to ON krs_schema.todo_goals (assigned_to_user_id);
CREATE INDEX IF NOT EXISTS idx_todo_goals_workflow_id ON krs_schema.todo_goals (workflow_id);
CREATE INDEX IF NOT EXISTS idx_todo_goals_task_status ON krs_schema.todo_goals (task_status);

UPDATE krs_schema.todo_goals
SET task_status = CASE WHEN COALESCE(is_done, FALSE) = TRUE THEN 'Completed' ELSE 'Pending' END,
    workflow_id = COALESCE(workflow_id, 'WF-' || id),
    assigned_by_user_id = COALESCE(assigned_by_user_id, created_by),
    is_unlocked = COALESCE(is_unlocked, TRUE)
WHERE workflow_id IS NULL OR task_status IS NULL;

CREATE TABLE IF NOT EXISTS krs_schema.todo_goal_history (
    id BIGSERIAL PRIMARY KEY,
    workflow_id VARCHAR(80) NOT NULL,
    task_id BIGINT NOT NULL,
    step_order INT NULL,
    action VARCHAR(40) NOT NULL,
    actor_user_id BIGINT NULL,
    actor_username VARCHAR(150) NULL,
    target_user_id BIGINT NULL,
    target_username VARCHAR(150) NULL,
    instructions TEXT NULL,
    note TEXT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_todo_goal_history_workflow_id ON krs_schema.todo_goal_history (workflow_id);
CREATE INDEX IF NOT EXISTS idx_todo_goal_history_task_id ON krs_schema.todo_goal_history (task_id);

-- 6. Seed RBAC for ACTIVITY_LOG (VIEW only — admin & super admin only; no edit/delete!)
DO $$
DECLARE
    v_super_admin_id BIGINT;
    v_admin_id BIGINT;
    v_pam_id BIGINT;
BEGIN
    INSERT INTO krs_schema.page_master (page_name, route_url, is_active, created_at, updated_at)
    SELECT 'ACTIVITY_LOG', '/admin/activity-log', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.page_master pm WHERE UPPER(pm.page_name) = 'ACTIVITY_LOG'
    );

    INSERT INTO krs_schema.page_action_mapping (page_id, action_id, is_active, created_at, updated_at)
    SELECT pm.id, am.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM krs_schema.page_master pm
    JOIN krs_schema.action_master am ON UPPER(am.action_name) = 'VIEW'
    WHERE UPPER(pm.page_name) = 'ACTIVITY_LOG'
      AND NOT EXISTS (
        SELECT 1 FROM krs_schema.page_action_mapping pam
        WHERE pam.page_id = pm.id AND pam.action_id = am.id
    );

    SELECT id INTO v_super_admin_id FROM krs_schema.roles WHERE UPPER(name) = 'SUPER_ADMIN' LIMIT 1;
    SELECT id INTO v_admin_id FROM krs_schema.roles WHERE UPPER(name) = 'ADMIN' LIMIT 1;
    SELECT pam.id INTO v_pam_id
    FROM krs_schema.page_action_mapping pam
    JOIN krs_schema.page_master pm ON pm.id = pam.page_id
    JOIN krs_schema.action_master am ON am.id = pam.action_id
    WHERE UPPER(pm.page_name) = 'ACTIVITY_LOG' AND UPPER(am.action_name) = 'VIEW'
    LIMIT 1;

    IF v_pam_id IS NOT NULL THEN
        IF v_super_admin_id IS NOT NULL THEN
            INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
            SELECT v_super_admin_id, v_pam_id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
            WHERE NOT EXISTS (
                SELECT 1 FROM krs_schema.role_page_action_mapping rpm
                WHERE rpm.role_id = v_super_admin_id AND rpm.page_action_id = v_pam_id
            );
        END IF;
        IF v_admin_id IS NOT NULL THEN
            INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
            SELECT v_admin_id, v_pam_id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
            WHERE NOT EXISTS (
                SELECT 1 FROM krs_schema.role_page_action_mapping rpm
                WHERE rpm.role_id = v_admin_id AND rpm.page_action_id = v_pam_id
            );
        END IF;
    END IF;

    -- Seed dynamic notification / WebSocket module rule for RAB FDR & Department Rules
    INSERT INTO krs_schema.notification_module_rules (
        api_prefix, label, target_route, notif_type, sort_order, is_enabled, notify_full_chain,
        page_key, ws_topics, entity_name, is_singleton, target_route_template
    )
    SELECT '/api/rab-fdrs', 'RAB FDR', '/ra-bills', 'DEPOSIT', 45, TRUE, TRUE,
           'RA_BILLS', 'RA_BILLS,DEPOSITS,DASHBOARD', 'RabFdr', FALSE, '/deposits?tab=rab-fdr'
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.notification_module_rules r
        WHERE r.api_prefix = '/api/rab-fdrs' AND COALESCE(r.path_contains, '') = ''
    );
END $$;
