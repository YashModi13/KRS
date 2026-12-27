-- liquibase formatted sql

-- changeset KRS:38-list2-requirements splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: List 2 (27-12-2026) - Two-part RM release, SD released checkbox/date, tender rollback archive, site completion auto-status backfill

DO $$
BEGIN
    -- 1. Projects: tender rollback archive & link
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'archived_to_new_tender') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN archived_to_new_tender BOOLEAN NOT NULL DEFAULT FALSE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'source_new_tender_id') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN source_new_tender_id BIGINT;
    END IF;

    -- 2. Projects: SD Released checkbox & Release Date
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'sd_released') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN sd_released BOOLEAN NOT NULL DEFAULT FALSE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'sd_release_date') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN sd_release_date DATE;
    END IF;

    -- 3. Projects: Two-part RM release fields (First RM & Last RM)
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_first_percent') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_first_percent NUMERIC(6,2) DEFAULT 2.50;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_first_release_condition') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_first_release_condition TEXT;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_first_due_date') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_first_due_date DATE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_first_amount') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_first_amount NUMERIC(18,2);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_first_status') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_first_status VARCHAR(30) DEFAULT 'Pending';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_first_release_date') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_first_release_date DATE;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_last_percent') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_last_percent NUMERIC(6,2) DEFAULT 2.50;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_last_release_condition') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_last_release_condition VARCHAR(100) DEFAULT 'After Liability Period';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_last_due_date') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_last_due_date DATE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_last_amount') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_last_amount NUMERIC(18,2);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_last_status') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_last_status VARCHAR(30) DEFAULT 'Pending';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'projects' AND column_name = 'rm_last_release_date') THEN
        ALTER TABLE krs_schema.projects ADD COLUMN rm_last_release_date DATE;
    END IF;

    -- 4. New Tenders: saved_project_id to preserve project data on rollback & restore on re-award
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'new_tenders' AND column_name = 'saved_project_id') THEN
        ALTER TABLE krs_schema.new_tenders ADD COLUMN saved_project_id BIGINT;
    END IF;

    -- Backfill source_new_tender_id from already awarded tenders
    UPDATE krs_schema.projects p
       SET source_new_tender_id = nt.id
      FROM krs_schema.new_tenders nt
     WHERE nt.awarded_project_id = p.id
       AND p.source_new_tender_id IS NULL;

    -- Backfill sd_released from existing sd_return_status / deposits
    UPDATE krs_schema.projects p
       SET sd_released = TRUE
     WHERE (LOWER(COALESCE(p.sd_return_status, '')) LIKE '%released%'
         OR LOWER(COALESCE(p.sd_return_status, '')) LIKE '%received%'
         OR LOWER(TRIM(COALESCE(p.sd_return_status, ''))) = 'return')
       AND p.sd_released = FALSE;

    UPDATE krs_schema.projects p
       SET sd_released = TRUE,
           sd_release_date = COALESCE(p.sd_release_date, d.release_date)
      FROM krs_schema.project_deposits d
     WHERE d.project_id = p.id
       AND d.deposit_type = 'SD'
       AND LOWER(d.status) = 'received';

    -- Default existing NULL RM percentages/conditions
    UPDATE krs_schema.projects
       SET rm_first_percent = COALESCE(rm_first_percent, 2.50),
           rm_last_percent = COALESCE(rm_last_percent, 2.50),
           rm_first_status = COALESCE(rm_first_status, 'Pending'),
           rm_last_status = COALESCE(rm_last_status, 'Pending'),
           rm_last_release_condition = COALESCE(rm_last_release_condition, 'After Liability Period');

    -- Req 5: Backfill Overall Status to 'Completed' for old completed projects
    -- Case A: Projects WITHOUT sub-sites that have a completion date entered
    UPDATE krs_schema.projects p
       SET status = 'Completed'
     WHERE p.completion_date_actual IS NOT NULL
       AND NOT EXISTS (
           SELECT 1 FROM krs_schema.project_locations l WHERE l.project_id = p.id
       )
       AND LOWER(COALESCE(p.status, 'running')) NOT IN ('completed', 'work completed', 'tender not awarded', 'tender documents not submitted');

    -- Case B: Projects WITH sub-sites where ALL sub-sites are completed
    UPDATE krs_schema.projects p
       SET status = 'Completed'
     WHERE EXISTS (
           SELECT 1 FROM krs_schema.project_locations l WHERE l.project_id = p.id
       )
       AND NOT EXISTS (
           SELECT 1 FROM krs_schema.project_locations l
            WHERE l.project_id = p.id
              AND LOWER(COALESCE(l.status, '')) NOT IN ('completed', 'work completed', 'closed')
       )
       AND LOWER(COALESCE(p.status, 'running')) NOT IN ('completed', 'work completed', 'tender not awarded', 'tender documents not submitted');

    CREATE INDEX IF NOT EXISTS idx_projects_archived_tender
        ON krs_schema.projects(archived_to_new_tender);
END $$;
