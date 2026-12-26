-- liquibase formatted sql

-- changeset KRS:34-update-default-sender-email
UPDATE krs_schema.email_config
SET sender_email = 'sbkrs007@gmail.com',
    updated_at = CURRENT_TIMESTAMP
WHERE id = 1
  AND sender_email = 'yashmodi1310@gmail.com';
