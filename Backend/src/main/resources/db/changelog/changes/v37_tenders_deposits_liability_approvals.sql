-- liquibase formatted sql

-- changeset KRS:37-tenders-deposits-liability-approvals splitStatements:false runInTransaction:true
DO $$
BEGIN
    -- 1. Extend projects table (DD in favour of, EMD status/dates, Withheld status/date, Liability Period Years)
    ALTER TABLE krs_schema.projects ADD COLUMN IF NOT EXISTS tf_dd_in_favour_of TEXT;
    ALTER TABLE krs_schema.projects ADD COLUMN IF NOT EXISTS emd_dd_in_favour_of TEXT;
    ALTER TABLE krs_schema.projects ADD COLUMN IF NOT EXISTS emd_status VARCHAR(30) DEFAULT 'Pending';
    ALTER TABLE krs_schema.projects ADD COLUMN IF NOT EXISTS emd_validity_date DATE;
    ALTER TABLE krs_schema.projects ADD COLUMN IF NOT EXISTS emd_release_date DATE;
    ALTER TABLE krs_schema.projects ADD COLUMN IF NOT EXISTS liability_period_years NUMERIC(6,2);
    ALTER TABLE krs_schema.projects ADD COLUMN IF NOT EXISTS withheld_status VARCHAR(30) DEFAULT 'Not Released';
    ALTER TABLE krs_schema.projects ADD COLUMN IF NOT EXISTS withheld_release_date DATE;

    -- 2. Extend ra_bills table (Withheld status & release date after Final Bill)
    ALTER TABLE krs_schema.ra_bills ADD COLUMN IF NOT EXISTS withheld_status VARCHAR(30) DEFAULT 'Not Released';
    ALTER TABLE krs_schema.ra_bills ADD COLUMN IF NOT EXISTS withheld_release_date DATE;

    -- 3. Create new_tenders table (New Tender pre-award pipeline)
    CREATE TABLE IF NOT EXISTS krs_schema.new_tenders (
        id BIGSERIAL PRIMARY KEY,
        department_name_id VARCHAR(2000) NOT NULL,
        date_of_sub DATE,
        package_no VARCHAR(2000),
        notice_no VARCHAR(2000),
        tender_id VARCHAR(255) NOT NULL,
        name_of_work TEXT,
        related_to_id VARCHAR(255),
        ref_person_id VARCHAR(255),
        tender_fee_no VARCHAR(2000),
        tender_fee NUMERIC(18,2),
        tf_dd_in_favour_of TEXT,
        emd_no VARCHAR(2000),
        emd_amt NUMERIC(18,2),
        emd_dd_in_favour_of TEXT,
        emd_status VARCHAR(30) DEFAULT 'Pending',
        emd_validity_date DATE,
        emd_release_date DATE,
        estimated_tender_cost NUMERIC(18,2),
        tendered_cost NUMERIC(18,2),
        above_below_percentage NUMERIC(10,2),
        tender_result VARCHAR(30) NOT NULL DEFAULT 'Result Pending',
        our_position VARCHAR(30),
        awarded_project_id BIGINT REFERENCES krs_schema.projects(id) ON DELETE SET NULL,
        remarks TEXT,
        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
    );

    -- 4. Create project_deposits table (centralized EMD, RM, SD, Additional SD, Withheld ledger)
    CREATE TABLE IF NOT EXISTS krs_schema.project_deposits (
        id BIGSERIAL PRIMARY KEY,
        project_id BIGINT NOT NULL REFERENCES krs_schema.projects(id) ON DELETE CASCADE,
        deposit_type VARCHAR(30) NOT NULL,
        amount NUMERIC(18,2) DEFAULT 0,
        status VARCHAR(30) NOT NULL DEFAULT 'Pending',
        release_date DATE,
        remarks TEXT,
        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
        CONSTRAINT uq_project_deposit_type UNIQUE (project_id, deposit_type)
    );

    -- 5. Seed RBAC pages & permissions for NEW_TENDERS and DEPOSITS
    INSERT INTO krs_schema.page_master (page_name, route_url, is_active, created_at, updated_at)
    SELECT p.page_name, p.route_url, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM (VALUES
        ('NEW_TENDERS', '/new-tenders'),
        ('DEPOSITS', '/deposits')
    ) AS p(page_name, route_url)
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.page_master pm WHERE UPPER(pm.page_name) = p.page_name
    );

    INSERT INTO krs_schema.page_action_mapping (page_id, action_id, is_active, created_at, updated_at)
    SELECT pm.id, am.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM (VALUES
        ('NEW_TENDERS', 'VIEW'), ('NEW_TENDERS', 'CREATE'), ('NEW_TENDERS', 'EDIT'), ('NEW_TENDERS', 'DELETE'),
        ('DEPOSITS', 'VIEW'), ('DEPOSITS', 'EDIT')
    ) AS m(page_name, action_name)
    JOIN krs_schema.page_master pm ON UPPER(pm.page_name) = m.page_name
    JOIN krs_schema.action_master am ON UPPER(am.action_name) = m.action_name
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.page_action_mapping pam
        WHERE pam.page_id = pm.id AND pam.action_id = am.id
    );

    -- Grant to SUPER_ADMIN & ADMIN (all actions)
    INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
    SELECT r.id, pam.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM krs_schema.roles r
    JOIN krs_schema.page_action_mapping pam ON TRUE
    JOIN krs_schema.page_master pm ON pm.id = pam.page_id
    WHERE UPPER(r.name) IN ('SUPER_ADMIN', 'ADMIN')
      AND UPPER(pm.page_name) IN ('NEW_TENDERS', 'DEPOSITS')
      AND NOT EXISTS (
          SELECT 1 FROM krs_schema.role_page_action_mapping rpm
          WHERE rpm.role_id = r.id AND rpm.page_action_id = pam.id
      );

    -- Grant VIEW only to USER
    INSERT INTO krs_schema.role_page_action_mapping (role_id, page_action_id, is_active, created_at, updated_at)
    SELECT r.id, pam.id, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
    FROM krs_schema.roles r
    JOIN krs_schema.page_action_mapping pam ON TRUE
    JOIN krs_schema.page_master pm ON pm.id = pam.page_id
    JOIN krs_schema.action_master am ON am.id = pam.action_id
    WHERE UPPER(r.name) = 'USER'
      AND UPPER(pm.page_name) IN ('NEW_TENDERS', 'DEPOSITS')
      AND UPPER(am.action_name) = 'VIEW'
      AND NOT EXISTS (
          SELECT 1 FROM krs_schema.role_page_action_mapping rpm
          WHERE rpm.role_id = r.id AND rpm.page_action_id = pam.id
      );
END $$;
