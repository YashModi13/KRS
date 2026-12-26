-- liquibase formatted sql

-- changeset KRS:33-email-2fa-and-templates
ALTER TABLE krs_schema.users
ADD COLUMN IF NOT EXISTS two_factor_enabled BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS krs_schema.email_config (
    id BIGINT PRIMARY KEY,
    brevo_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    brevo_api_url VARCHAR(500) NOT NULL DEFAULT 'https://api.brevo.com/v3/smtp/email',
    sender_name VARCHAR(200) NOT NULL DEFAULT 'KRS Construction',
    sender_email VARCHAR(255) NOT NULL DEFAULT 'sbkrs007@gmail.com',
    daily_limit INTEGER NOT NULL DEFAULT 300,
    otp_expiry_minutes INTEGER NOT NULL DEFAULT 10,
    otp_max_attempts INTEGER NOT NULL DEFAULT 5,
    resend_cooldown_seconds INTEGER NOT NULL DEFAULT 60,
    logo_url VARCHAR(1000) NOT NULL DEFAULT 'https://krs-construction.vercel.app/assets/logo.jpg',
    updated_at TIMESTAMP
);

INSERT INTO krs_schema.email_config (
    id, brevo_enabled, brevo_api_url, sender_name, sender_email,
    daily_limit, otp_expiry_minutes, otp_max_attempts, resend_cooldown_seconds,
    logo_url, updated_at
)
SELECT 1, TRUE, 'https://api.brevo.com/v3/smtp/email', 'KRS Construction', 'sbkrs007@gmail.com',
       300, 10, 5, 60,
       'https://krs-construction.vercel.app/assets/logo.jpg', CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM krs_schema.email_config WHERE id = 1);

CREATE TABLE IF NOT EXISTS krs_schema.email_templates (
    id BIGSERIAL PRIMARY KEY,
    template_code VARCHAR(100) NOT NULL UNIQUE,
    template_name VARCHAR(200) NOT NULL,
    subject VARCHAR(500) NOT NULL,
    html_body TEXT NOT NULL,
    description VARCHAR(500),
    placeholders VARCHAR(500),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

INSERT INTO krs_schema.email_templates (
    template_code, template_name, subject, html_body, description, placeholders, is_active, created_at, updated_at
)
SELECT
    'LOGIN_OTP',
    'Login 2FA OTP Verification',
    'Your {{APP_NAME}} Login Verification Code: {{OTP_CODE}}',
    '<!DOCTYPE html><html><body style="margin:0;padding:0;background-color:#f1f5f9;font-family:Arial,Helvetica,sans-serif;"><table width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#f1f5f9;padding:32px 16px;"><tr><td align="center"><table width="560" cellpadding="0" cellspacing="0" border="0" style="max-width:560px;width:100%;background-color:#ffffff;border-radius:12px;overflow:hidden;border:1px solid #e2e8f0;"><tr><td align="center" style="background-color:#0f172a;padding:28px 24px;"><img src="{{LOGO_URL}}" alt="{{APP_NAME}} Logo" width="64" height="64" style="display:block;border-radius:10px;border:2px solid rgba(255,255,255,0.2);margin-bottom:12px;" /><div style="color:#ffffff;font-size:20px;font-weight:700;letter-spacing:0.3px;">{{APP_NAME}}</div><div style="color:#94a3b8;font-size:12px;margin-top:4px;">Two-Factor Authentication</div></td></tr><tr><td style="padding:32px 28px;color:#1e293b;"><p style="margin:0 0 12px 0;font-size:15px;">Hello <strong>{{USERNAME}}</strong>,</p><p style="margin:0 0 24px 0;font-size:14px;line-height:1.6;color:#475569;">Use the one-time verification code (OTP) below to complete your sign in. This code expires in <strong>{{EXPIRY_MINUTES}} minutes</strong>.</p><table width="100%" cellpadding="0" cellspacing="0" border="0" style="margin:0 0 24px 0;"><tr><td align="center" style="background-color:#eff6ff;border:1px dashed #2563eb;border-radius:10px;padding:20px;"><div style="font-size:34px;font-weight:800;letter-spacing:10px;color:#1d4ed8;font-family:Courier New,monospace;">{{OTP_CODE}}</div></td></tr></table><p style="margin:0;font-size:12.5px;line-height:1.6;color:#64748b;">If you did not try to sign in, please ignore this email or contact your Super Administrator immediately. Do not share this code with anyone.</p></td></tr><tr><td align="center" style="background-color:#f8fafc;padding:16px 24px;border-top:1px solid #e2e8f0;color:#94a3b8;font-size:11.5px;">&copy; {{YEAR}} {{APP_NAME}}. Automated security email &mdash; please do not reply.</td></tr></table></td></tr></table></body></html>',
    'Sent when a user with 2FA enabled signs in with username and password.',
    '{{APP_NAME}}, {{LOGO_URL}}, {{USERNAME}}, {{OTP_CODE}}, {{EXPIRY_MINUTES}}, {{YEAR}}',
    TRUE,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM krs_schema.email_templates WHERE template_code = 'LOGIN_OTP');

INSERT INTO krs_schema.email_templates (
    template_code, template_name, subject, html_body, description, placeholders, is_active, created_at, updated_at
)
SELECT
    'TEST_EMAIL',
    'System Test Email',
    '{{APP_NAME}} — Brevo Email Test Successful',
    '<!DOCTYPE html><html><body style="margin:0;padding:0;background-color:#f1f5f9;font-family:Arial,Helvetica,sans-serif;"><table width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#f1f5f9;padding:32px 16px;"><tr><td align="center"><table width="560" cellpadding="0" cellspacing="0" border="0" style="max-width:560px;width:100%;background-color:#ffffff;border-radius:12px;overflow:hidden;border:1px solid #e2e8f0;"><tr><td align="center" style="background-color:#0f172a;padding:24px;"><img src="{{LOGO_URL}}" alt="{{APP_NAME}} Logo" width="56" height="56" style="display:block;border-radius:10px;margin-bottom:10px;" /><div style="color:#ffffff;font-size:18px;font-weight:700;">{{APP_NAME}}</div></td></tr><tr><td style="padding:28px;color:#1e293b;"><p style="margin:0 0 12px 0;font-size:15px;">Hello <strong>{{USERNAME}}</strong>,</p><p style="margin:0;font-size:14px;line-height:1.6;color:#475569;">This is a test email confirming that your Brevo transactional email integration is configured and working correctly.</p></td></tr><tr><td align="center" style="background-color:#f8fafc;padding:14px 24px;border-top:1px solid #e2e8f0;color:#94a3b8;font-size:11.5px;">&copy; {{YEAR}} {{APP_NAME}}</td></tr></table></td></tr></table></body></html>',
    'Used by Super Admin to verify Brevo API connectivity and sender configuration.',
    '{{APP_NAME}}, {{LOGO_URL}}, {{USERNAME}}, {{YEAR}}',
    TRUE,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
WHERE NOT EXISTS (SELECT 1 FROM krs_schema.email_templates WHERE template_code = 'TEST_EMAIL');

CREATE TABLE IF NOT EXISTS krs_schema.email_otp_tokens (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES krs_schema.users(id) ON DELETE CASCADE,
    challenge_token VARCHAR(120) NOT NULL UNIQUE,
    otp_hash VARCHAR(255) NOT NULL,
    email VARCHAR(255) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    is_used BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_email_otp_tokens_challenge ON krs_schema.email_otp_tokens(challenge_token);
CREATE INDEX IF NOT EXISTS idx_email_otp_tokens_user ON krs_schema.email_otp_tokens(user_id);

CREATE TABLE IF NOT EXISTS krs_schema.email_logs (
    id BIGSERIAL PRIMARY KEY,
    template_code VARCHAR(100),
    recipient_email VARCHAR(255) NOT NULL,
    subject VARCHAR(500),
    status VARCHAR(30) NOT NULL,
    error_message TEXT,
    provider_message_id VARCHAR(255),
    sent_date DATE NOT NULL,
    triggered_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_email_logs_sent_date_status ON krs_schema.email_logs(sent_date, status);
