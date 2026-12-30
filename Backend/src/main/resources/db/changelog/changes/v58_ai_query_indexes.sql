-- liquibase formatted sql

-- changeset KRS:58-ai-query-indexes splitStatements:true runInTransaction:true
-- comment: Add composite, partial, and expression sort indexes for OOM-safe AI aggregate, filter, and top-N LIMIT queries

-- Approvals: recent sort & project amount aggregation
CREATE INDEX IF NOT EXISTS idx_approvals_date_desc_id
    ON krs_schema.approvals (approval_date DESC NULLS LAST, id DESC);
CREATE INDEX IF NOT EXISTS idx_approvals_project_amount
    ON krs_schema.approvals (project_id)
    WHERE amount IS NOT NULL;

-- Projects: cost ranking index for active non-archived projects
CREATE INDEX IF NOT EXISTS idx_projects_active_cost_desc
    ON krs_schema.projects ((COALESCE(tendered_cost, estimated_tender_cost, 0)) DESC, id DESC)
    WHERE archived_to_new_tender IS NULL OR archived_to_new_tender = FALSE;

-- RA Bills: gross amount ranking index
CREATE INDEX IF NOT EXISTS idx_ra_bills_gross_desc
    ON krs_schema.ra_bills ((COALESCE(gross_bill_amount, total_ra_bill_amount, 0)) DESC, id DESC);

-- Project Deposits: partial index strictly on active (> 0) entries
CREATE INDEX IF NOT EXISTS idx_project_deposits_positive_type_status
    ON krs_schema.project_deposits (deposit_type, status, id DESC)
    WHERE amount IS NOT NULL AND amount > 0;
CREATE INDEX IF NOT EXISTS idx_project_deposits_open_sd_rm
    ON krs_schema.project_deposits (project_id, id DESC)
    WHERE amount IS NOT NULL AND amount > 0
      AND deposit_type IN ('SD', 'RM_FIRST', 'RM_LAST');

-- Daily Tasks: pending tasks sort
CREATE INDEX IF NOT EXISTS idx_daily_tasks_pending_id
    ON krs_schema.daily_tasks (id DESC)
    WHERE status IS NULL OR status = FALSE;

-- New Tenders: EMD ranking & upcoming deadline partial indexes
CREATE INDEX IF NOT EXISTS idx_new_tenders_visible_emd_desc
    ON krs_schema.new_tenders ((COALESCE(emd_amt, 0)) DESC, id DESC)
    WHERE awarded_project_id IS NULL;
CREATE INDEX IF NOT EXISTS idx_new_tenders_not_awarded_emd_pending
    ON krs_schema.new_tenders (id DESC)
    WHERE awarded_project_id IS NULL
      AND LOWER(COALESCE(tender_result, '')) = 'not awarded'
      AND LOWER(COALESCE(emd_status, '')) = 'pending';

-- Todo Goals: pending tasks breakdown & top-N ordering
CREATE INDEX IF NOT EXISTS idx_todo_goals_pending_due_sort
    ON krs_schema.todo_goals (target_date ASC NULLS LAST, priority DESC, id DESC)
    WHERE is_active = TRUE AND (is_done IS NULL OR is_done = FALSE);
