-- liquibase formatted sql

-- changeset KRS:49-liability-period-months
ALTER TABLE krs_schema.projects
    ADD COLUMN IF NOT EXISTS liability_period_months INTEGER NULL;

-- Migrate existing decimal/whole years into exact integer months
UPDATE krs_schema.projects
SET liability_period_months = ROUND(liability_period_years * 12)::INTEGER
WHERE liability_period_months IS NULL
  AND liability_period_years IS NOT NULL
  AND liability_period_years > 0;

-- Fallback: parse numeric text from defects_liability_period (e.g. "3 years", "18 months", "24")
UPDATE krs_schema.projects
SET liability_period_months = CASE
    WHEN defects_liability_period ~* '^\s*(\d+(?:\.\d+)?)\s*year'
        THEN ROUND((substring(defects_liability_period FROM '(\d+(?:\.\d+)?)'))::NUMERIC * 12)::INTEGER
    WHEN defects_liability_period ~* '^\s*(\d+)\s*month'
        THEN (substring(defects_liability_period FROM '(\d+)'))::INTEGER
    WHEN defects_liability_period ~ '^\s*\d+\s*$'
        THEN TRIM(defects_liability_period)::INTEGER
    ELSE NULL
END
WHERE liability_period_months IS NULL
  AND defects_liability_period IS NOT NULL
  AND TRIM(defects_liability_period) <> '';

-- Sync dlp_ended_on automatically from Work Completion Date + DLP Months
UPDATE krs_schema.projects
SET dlp_ended_on = (completion_date_actual + make_interval(months => liability_period_months))::DATE
WHERE completion_date_actual IS NOT NULL
  AND liability_period_months IS NOT NULL
  AND liability_period_months > 0;
