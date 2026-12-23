-- liquibase formatted sql

-- changeset Antigravity:40-extend-ra-bills-checklist-columns splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Add Pre-Audit RA Bill checklist fields (sequence, final flag, C/S no, extension period, bank name, withheld release, and file metadata) to ra_bills table

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'bill_sequence_no') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN bill_sequence_no INT;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'is_final_bill') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN is_final_bill BOOLEAN DEFAULT FALSE;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'site_possession_cs_no') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN site_possession_cs_no VARCHAR(500);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'extension_time_period') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN extension_time_period VARCHAR(500);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'bank_name') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN bank_name VARCHAR(500);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'withheld_release') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN withheld_release NUMERIC(18, 2) DEFAULT 0;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'bill_file_name') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN bill_file_name VARCHAR(500);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'bill_file_content_type') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN bill_file_content_type VARCHAR(255);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'name_of_work_snapshot') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN name_of_work_snapshot TEXT;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'security_deposit_amount_snapshot') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN security_deposit_amount_snapshot NUMERIC(18, 2);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'fdr_no_date') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN fdr_no_date VARCHAR(500);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'time_period_snapshot') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN time_period_snapshot VARCHAR(1000);
    END IF;

    CREATE INDEX IF NOT EXISTS idx_ra_bills_project_seq
        ON krs_schema.ra_bills(project_id, bill_sequence_no);
END $$;
