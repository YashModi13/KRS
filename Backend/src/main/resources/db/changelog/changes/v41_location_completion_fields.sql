-- liquibase formatted sql

-- changeset KRS:41-list4-location-completion-and-tender-sync splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: List 4 (27-12-2026) - Sub-location Completed checkbox & Completion Date; ensure moved tenders are linked cleanly without deleting project data

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'project_locations' AND column_name = 'is_completed') THEN
        ALTER TABLE krs_schema.project_locations ADD COLUMN is_completed BOOLEAN NOT NULL DEFAULT FALSE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'project_locations' AND column_name = 'actual_completion_date') THEN
        ALTER TABLE krs_schema.project_locations ADD COLUMN actual_completion_date DATE;
    END IF;

    -- Backfill is_completed from existing status text
    UPDATE krs_schema.project_locations
       SET is_completed = TRUE
     WHERE is_completed = FALSE
       AND LOWER(COALESCE(status, '')) IN ('completed', 'work completed', 'closed');

    -- Re-sync Overall Status of projects whose sub-locations are ALL completed
    UPDATE krs_schema.projects p
       SET status = 'Completed'
     WHERE EXISTS (SELECT 1 FROM krs_schema.project_locations l WHERE l.project_id = p.id)
       AND NOT EXISTS (
           SELECT 1 FROM krs_schema.project_locations l
            WHERE l.project_id = p.id
              AND l.is_completed = FALSE
              AND LOWER(COALESCE(l.status, '')) NOT IN ('completed', 'work completed', 'closed')
       )
       AND LOWER(COALESCE(p.status, 'running')) NOT IN ('completed', 'work completed', 'tender not awarded', 'tender documents not submitted');

    -- Ensure already-moved tenders are linked to their active non-archived project so they stay hidden from New Tender list (zero double-counting)
    UPDATE krs_schema.new_tenders nt
       SET awarded_project_id = p.id,
           saved_project_id = COALESCE(nt.saved_project_id, p.id),
           tender_result = 'Awarded',
           submission_status = 'Submitted'
      FROM krs_schema.projects p
     WHERE nt.awarded_project_id IS NULL
       AND (p.archived_to_new_tender IS NULL OR p.archived_to_new_tender = FALSE)
       AND p.source_new_tender_id = nt.id;
END $$;
