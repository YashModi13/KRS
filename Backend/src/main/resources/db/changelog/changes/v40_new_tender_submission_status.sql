-- liquibase formatted sql

-- changeset KRS:40-new-tender-submission-status splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: List 3 (27-12-2026) - Add submission status, last submission date/time, and submitted_on columns to new_tenders

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'new_tenders' AND column_name = 'submission_status') THEN
        ALTER TABLE krs_schema.new_tenders ADD COLUMN submission_status VARCHAR(30) NOT NULL DEFAULT 'Not Submitted';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'new_tenders' AND column_name = 'last_submission_datetime') THEN
        ALTER TABLE krs_schema.new_tenders ADD COLUMN last_submission_datetime TIMESTAMP;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'new_tenders' AND column_name = 'submitted_on') THEN
        ALTER TABLE krs_schema.new_tenders ADD COLUMN submitted_on TIMESTAMP;
    END IF;

    -- Backfill existing submitted/awarded/decided tenders as Submitted so Award % counts remain accurate
    UPDATE krs_schema.new_tenders
       SET submission_status = 'Submitted',
           submitted_on = COALESCE(submitted_on, date_of_sub::timestamp, created_at)
     WHERE submission_status = 'Not Submitted'
       AND (
           awarded_project_id IS NOT NULL
           OR LOWER(COALESCE(tender_result, 'result pending')) <> 'result pending'
           OR date_of_sub IS NOT NULL
       );

    -- Seed EXPORT and UPLOAD actions for NEW_TENDERS (Excel import/export)
    INSERT INTO krs_schema.page_action_mapping (page_id, action_id, is_active, created_at, updated_at)
    SELECT pm.id, am.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM (VALUES ('EXPORT'), ('UPLOAD')) AS a(action_name)
    JOIN krs_schema.page_master pm ON UPPER(pm.page_name) = 'NEW_TENDERS'
    JOIN krs_schema.action_master am ON UPPER(am.action_name) = a.action_name
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.page_action_mapping pam
        WHERE pam.page_id = pm.id AND pam.action_id = am.id
    );

    INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
    SELECT r.id, pam.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM krs_schema.roles r
    JOIN krs_schema.page_action_mapping pam ON TRUE
    JOIN krs_schema.page_master pm ON pm.id = pam.page_id
    JOIN krs_schema.action_master am ON am.id = pam.action_id
    WHERE UPPER(r.name) IN ('SUPER_ADMIN', 'ADMIN')
      AND UPPER(pm.page_name) = 'NEW_TENDERS'
      AND UPPER(am.action_name) IN ('EXPORT', 'UPLOAD')
      AND NOT EXISTS (
          SELECT 1 FROM krs_schema.role_page_action_mapping rpm
          WHERE rpm.role_id = r.id AND rpm.page_action_id = pam.id
      );
END $$;
