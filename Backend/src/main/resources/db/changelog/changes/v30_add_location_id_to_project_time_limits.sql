-- liquibase formatted sql

-- changeset Antigravity:39-add-location-id-to-project-time-limits splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Add nullable location_id column to project_time_limits to support sub-location-wise scope time limits

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'krs_schema'
          AND table_name = 'project_time_limits'
          AND column_name = 'location_id'
    ) THEN
        ALTER TABLE krs_schema.project_time_limits
            ADD COLUMN location_id BIGINT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fk_project_time_limits_location'
    ) THEN
        ALTER TABLE krs_schema.project_time_limits
            ADD CONSTRAINT fk_project_time_limits_location
            FOREIGN KEY (location_id)
            REFERENCES krs_schema.project_locations(id)
            ON DELETE CASCADE;
    END IF;

    CREATE INDEX IF NOT EXISTS idx_project_time_limits_location_id
        ON krs_schema.project_time_limits(location_id);
END $$;
