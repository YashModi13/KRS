-- liquibase formatted sql

-- changeset KRS:53-performance-indexes splitStatements:true runInTransaction:true
-- comment: Add missing foreign key, RBAC, filter, sort, and composite indexes across krs_schema and drop redundant indexes

-- ============================================================================
-- 1. Drop redundant indexes (already covered by PK / UNIQUE / leftmost prefix)
-- ============================================================================
DROP INDEX IF EXISTS krs_schema.idx_email_otp_tokens_challenge;
DROP INDEX IF EXISTS krs_schema.idx_user_roles_user_id;
DROP INDEX IF EXISTS krs_schema.idx_role_permissions_role_id;
DROP INDEX IF EXISTS krs_schema.idx_ra_bills_project_id;

-- ============================================================================
-- 2. RBAC mappings (queried on every @PreAuthorize("@rbac.can(...)") check)
-- ============================================================================
CREATE INDEX IF NOT EXISTS idx_page_action_mapping_page_id
    ON krs_schema.page_action_mapping (page_id);
CREATE INDEX IF NOT EXISTS idx_page_action_mapping_action_id
    ON krs_schema.page_action_mapping (action_id);
CREATE INDEX IF NOT EXISTS idx_page_action_mapping_is_active
    ON krs_schema.page_action_mapping (is_active, page_id, action_id);
CREATE INDEX IF NOT EXISTS idx_role_pam_role_active
    ON krs_schema.role_page_action_mapping (role_id, is_active, page_action_id);
CREATE INDEX IF NOT EXISTS idx_role_pam_page_action_id
    ON krs_schema.role_page_action_mapping (page_action_id);
CREATE INDEX IF NOT EXISTS idx_user_pam_user_active
    ON krs_schema.user_page_action_mapping (user_id, is_active, page_action_id);
CREATE INDEX IF NOT EXISTS idx_user_pam_page_action_id
    ON krs_schema.user_page_action_mapping (page_action_id);
CREATE INDEX IF NOT EXISTS idx_page_master_is_active
    ON krs_schema.page_master (is_active);
CREATE INDEX IF NOT EXISTS idx_action_master_is_active
    ON krs_schema.action_master (is_active);

-- ============================================================================
-- 3. Users, Roles & Master Tables (case-insensitive lookups & active flags)
-- ============================================================================
CREATE INDEX IF NOT EXISTS idx_users_is_active
    ON krs_schema.users (is_active);
CREATE INDEX IF NOT EXISTS idx_users_username_lower
    ON krs_schema.users (LOWER(username));
CREATE INDEX IF NOT EXISTS idx_users_email_lower
    ON krs_schema.users (LOWER(email));
CREATE INDEX IF NOT EXISTS idx_roles_is_active
    ON krs_schema.roles (is_active);
CREATE INDEX IF NOT EXISTS idx_roles_name_lower
    ON krs_schema.roles (LOWER(name));
CREATE INDEX IF NOT EXISTS idx_department_master_name_lower
    ON krs_schema.department_master (LOWER(name));
CREATE INDEX IF NOT EXISTS idx_ref_person_master_name_lower
    ON krs_schema.ref_person_master (LOWER(name));
CREATE INDEX IF NOT EXISTS idx_related_to_master_name_lower
    ON krs_schema.related_to_master (LOWER(name));

-- ============================================================================
-- 4. Projects & Child Tables
-- ============================================================================
CREATE INDEX IF NOT EXISTS idx_projects_source_new_tender_id
    ON krs_schema.projects (source_new_tender_id)
    WHERE source_new_tender_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_projects_department_name_id
    ON krs_schema.projects (department_name_id);
CREATE INDEX IF NOT EXISTS idx_projects_related_to_id
    ON krs_schema.projects (related_to_id);
CREATE INDEX IF NOT EXISTS idx_projects_ref_person_id
    ON krs_schema.projects (ref_person_id);
CREATE INDEX IF NOT EXISTS idx_projects_tender_id
    ON krs_schema.projects (tender_id);
CREATE INDEX IF NOT EXISTS idx_projects_active_status_sort
    ON krs_schema.projects (LOWER(status), work_order_date DESC, id DESC)
    WHERE archived_to_new_tender IS NULL OR archived_to_new_tender = FALSE;
CREATE INDEX IF NOT EXISTS idx_projects_work_order_date
    ON krs_schema.projects (work_order_date);
CREATE INDEX IF NOT EXISTS idx_projects_completion_date_actual
    ON krs_schema.projects (completion_date_actual);
CREATE INDEX IF NOT EXISTS idx_projects_emd_status
    ON krs_schema.projects (emd_status);
CREATE INDEX IF NOT EXISTS idx_projects_is_active
    ON krs_schema.projects (is_active);
CREATE INDEX IF NOT EXISTS idx_projects_sd_released
    ON krs_schema.projects (sd_released);
CREATE INDEX IF NOT EXISTS idx_projects_withheld_status
    ON krs_schema.projects (withheld_status);
CREATE INDEX IF NOT EXISTS idx_projects_rm_statuses
    ON krs_schema.projects (rm_first_status, rm_last_status);

CREATE INDEX IF NOT EXISTS idx_project_locations_project_completed
    ON krs_schema.project_locations (project_id, is_completed, status);
CREATE INDEX IF NOT EXISTS idx_project_locations_tender_id
    ON krs_schema.project_locations (tender_id);
CREATE INDEX IF NOT EXISTS idx_project_locations_closed_date
    ON krs_schema.project_locations (closed_date)
    WHERE is_completed = FALSE;

CREATE INDEX IF NOT EXISTS idx_project_time_limits_project_sort
    ON krs_schema.project_time_limits (project_id, sort_order)
    WHERE location_id IS NULL;
CREATE INDEX IF NOT EXISTS idx_project_documents_project_active_date
    ON krs_schema.project_documents (project_id, is_active, uploaded_date DESC);

-- ============================================================================
-- 5. RA Bills, Approvals, Deposits & New Tenders
-- ============================================================================
CREATE INDEX IF NOT EXISTS idx_ra_bills_project_date
    ON krs_schema.ra_bills (project_id, date_of_bill DESC);
CREATE INDEX IF NOT EXISTS idx_ra_bills_updated_at_id
    ON krs_schema.ra_bills (updated_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_ra_bills_status
    ON krs_schema.ra_bills (status);
CREATE INDEX IF NOT EXISTS idx_ra_bills_project_seq_id
    ON krs_schema.ra_bills (project_id, bill_sequence_no ASC, id ASC);

CREATE INDEX IF NOT EXISTS idx_approvals_project_status_ext
    ON krs_schema.approvals (project_id, status, time_limit_extension_date);

CREATE INDEX IF NOT EXISTS idx_project_deposits_type_status
    ON krs_schema.project_deposits (deposit_type, status);

CREATE INDEX IF NOT EXISTS idx_new_tenders_awarded_project_id
    ON krs_schema.new_tenders (awarded_project_id);
CREATE INDEX IF NOT EXISTS idx_new_tenders_saved_project_id
    ON krs_schema.new_tenders (saved_project_id)
    WHERE saved_project_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_new_tenders_department_name_id
    ON krs_schema.new_tenders (department_name_id);
CREATE INDEX IF NOT EXISTS idx_new_tenders_related_to_id
    ON krs_schema.new_tenders (related_to_id);
CREATE INDEX IF NOT EXISTS idx_new_tenders_ref_person_id
    ON krs_schema.new_tenders (ref_person_id);
CREATE INDEX IF NOT EXISTS idx_new_tenders_tender_id_lower
    ON krs_schema.new_tenders (LOWER(tender_id));
CREATE INDEX IF NOT EXISTS idx_new_tenders_awarded_sub_result
    ON krs_schema.new_tenders (awarded_project_id, submission_status, tender_result, emd_status);
CREATE INDEX IF NOT EXISTS idx_new_tenders_pending_reminders
    ON krs_schema.new_tenders (last_submission_datetime)
    WHERE awarded_project_id IS NULL AND submission_status <> 'Submitted';

-- ============================================================================
-- 6. Daily Tasks, Todo Goals, Bulk Upload & Audit/History Tables
-- ============================================================================
CREATE INDEX IF NOT EXISTS idx_daily_tasks_project_id
    ON krs_schema.daily_tasks (project_id);
CREATE INDEX IF NOT EXISTS idx_todo_goals_created_by
    ON krs_schema.todo_goals (created_by);
CREATE INDEX IF NOT EXISTS idx_todo_goals_updated_by
    ON krs_schema.todo_goals (updated_by);
CREATE INDEX IF NOT EXISTS idx_todo_goals_done_by
    ON krs_schema.todo_goals (done_by);
CREATE INDEX IF NOT EXISTS idx_todo_goals_active_target_sort
    ON krs_schema.todo_goals (target_date, is_done, priority DESC)
    WHERE is_active = TRUE;

CREATE INDEX IF NOT EXISTS idx_bulk_upload_master_failed_id
    ON krs_schema.bulk_upload_projects_data (master_id, is_failed, id);
CREATE INDEX IF NOT EXISTS idx_project_upload_history_upload_time
    ON krs_schema.project_upload_history (upload_time DESC);

CREATE INDEX IF NOT EXISTS idx_system_error_logs_timestamp_desc
    ON krs_schema.system_error_logs (timestamp DESC);
CREATE INDEX IF NOT EXISTS idx_system_error_logs_status_timestamp
    ON krs_schema.system_error_logs (status_code, timestamp DESC);

CREATE INDEX IF NOT EXISTS idx_email_logs_created_at_id
    ON krs_schema.email_logs (created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_email_templates_code_lower_active
    ON krs_schema.email_templates (LOWER(template_code), is_active);
CREATE INDEX IF NOT EXISTS idx_email_otp_tokens_expires_unused
    ON krs_schema.email_otp_tokens (expires_at)
    WHERE is_used = FALSE;

CREATE INDEX IF NOT EXISTS idx_db_backup_history_created_at_id
    ON krs_schema.db_backup_history (created_at DESC, id DESC);
