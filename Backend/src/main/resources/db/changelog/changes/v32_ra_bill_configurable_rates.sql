-- liquibase formatted sql

-- changeset Antigravity:41-ra-bill-configurable-rates splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Add configurable percentage columns to ra_bills and create ra_bill_rate_settings table for global defaults

DO $$
BEGIN
    -- Per-bill percentage rate columns (historical snapshot for each RA bill)
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'cgst_rate') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN cgst_rate NUMERIC(6, 2) DEFAULT 9.00;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'sgst_rate') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN sgst_rate NUMERIC(6, 2) DEFAULT 9.00;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'rm_rate') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN rm_rate NUMERIC(6, 2) DEFAULT 5.00;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'tds_rate') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN tds_rate NUMERIC(6, 2) DEFAULT 2.00;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'labour_cess_rate') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN labour_cess_rate NUMERIC(6, 2) DEFAULT 1.00;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'cgst_tds_rate') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN cgst_tds_rate NUMERIC(6, 2) DEFAULT 1.00;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'krs_schema' AND table_name = 'ra_bills' AND column_name = 'sgst_tds_rate') THEN
        ALTER TABLE krs_schema.ra_bills ADD COLUMN sgst_tds_rate NUMERIC(6, 2) DEFAULT 1.00;
    END IF;

    -- Global default percentage settings table (single row id = 1)
    CREATE TABLE IF NOT EXISTS krs_schema.ra_bill_rate_settings (
        id BIGINT PRIMARY KEY,
        cgst_rate NUMERIC(6, 2) NOT NULL DEFAULT 9.00,
        sgst_rate NUMERIC(6, 2) NOT NULL DEFAULT 9.00,
        rm_rate NUMERIC(6, 2) NOT NULL DEFAULT 5.00,
        tds_rate NUMERIC(6, 2) NOT NULL DEFAULT 2.00,
        labour_cess_rate NUMERIC(6, 2) NOT NULL DEFAULT 1.00,
        cgst_tds_rate NUMERIC(6, 2) NOT NULL DEFAULT 1.00,
        sgst_tds_rate NUMERIC(6, 2) NOT NULL DEFAULT 1.00,
        updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT CURRENT_TIMESTAMP
    );

    INSERT INTO krs_schema.ra_bill_rate_settings (
        id, cgst_rate, sgst_rate, rm_rate, tds_rate, labour_cess_rate, cgst_tds_rate, sgst_tds_rate
    ) VALUES (1, 9.00, 9.00, 5.00, 2.00, 1.00, 1.00, 1.00)
    ON CONFLICT (id) DO NOTHING;
END $$;
