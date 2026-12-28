-- liquibase formatted sql

-- changeset KRS:47-add-email-log-body-html splitStatements:false runInTransaction:true
-- validCheckSum: ANY
-- comment: Store rendered HTML email body in email_logs so SUPER_ADMIN can view the full dispatched mail

ALTER TABLE krs_schema.email_logs
    ADD COLUMN IF NOT EXISTS body_html TEXT NULL;
