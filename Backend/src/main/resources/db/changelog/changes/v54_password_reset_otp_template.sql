-- liquibase formatted sql

-- changeset KRS:54-password-reset-otp-template splitStatements:false runInTransaction:true
-- comment: Add purpose column to email_otp_tokens to isolate LOGIN vs PASSWORD_RESET OTPs and seed polished PASSWORD_RESET_OTP template

DO $$
DECLARE
    reset_html TEXT := '<!DOCTYPE html><html lang="en"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1.0"><title>{{APP_NAME}} Password Reset Code</title></head><body style="margin:0;padding:0;background-color:#eef2f7;font-family:Segoe UI,Arial,Helvetica,sans-serif;-webkit-font-smoothing:antialiased;"><div style="display:none;max-height:0;overflow:hidden;opacity:0;color:transparent;">Your {{APP_NAME}} password reset code is {{OTP_CODE}}. Valid for {{EXPIRY_MINUTES}} minutes.</div><table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#eef2f7;padding:36px 16px;"><tr><td align="center"><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0" style="max-width:600px;width:100%;background-color:#ffffff;border-radius:16px;overflow:hidden;border:1px solid #dbe3ee;box-shadow:0 10px 30px rgba(15,23,42,0.08);"><tr><td style="height:5px;background-color:#4f46e5;background-image:linear-gradient(90deg,#2563eb,#4f46e5,#7c3aed);font-size:0;line-height:0;">&nbsp;</td></tr><tr><td align="center" style="background-color:#0f172a;padding:32px 28px 28px 28px;"><table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr><td align="center" style="background-color:#ffffff;border-radius:14px;padding:7px;box-shadow:0 4px 12px rgba(0,0,0,0.22);"><img src="{{LOGO_URL}}" alt="{{APP_NAME}} Logo" width="64" height="64" style="display:block;width:64px;height:64px;object-fit:contain;border-radius:10px;border:0;outline:none;text-decoration:none;background-color:#ffffff;" /></td></tr></table><div style="margin-top:15px;color:#ffffff;font-size:22px;font-weight:700;letter-spacing:0.2px;line-height:1.25;">{{APP_NAME}}</div><div style="margin-top:4px;color:#93c5fd;font-size:11.5px;font-weight:600;letter-spacing:0.8px;text-transform:uppercase;">{{ORG_TITLE}}</div><table role="presentation" cellpadding="0" cellspacing="0" border="0" style="margin-top:12px;"><tr><td style="background-color:#1e293b;border:1px solid #334155;color:#cbd5e1;font-size:10.5px;font-weight:700;letter-spacing:1.1px;text-transform:uppercase;padding:4px 12px;border-radius:999px;">&#128274; Password Reset Verification</td></tr></table></td></tr><tr><td style="padding:34px 32px 28px 32px;color:#1e293b;"><p style="margin:0 0 10px 0;font-size:16.5px;font-weight:700;color:#0f172a;">Hello {{USERNAME}},</p><p style="margin:0 0 24px 0;font-size:14.5px;line-height:1.65;color:#475569;">We received a request to reset the password for your <strong>{{APP_NAME}}</strong> account. Use the one-time verification code below to confirm your email and create a new password.</p><table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="margin:0 0 24px 0;"><tr><td align="center" style="background-color:#f5f7ff;border:1.5px solid #a5b4fc;border-radius:14px;padding:26px 18px;"><div style="font-size:11px;font-weight:700;letter-spacing:1.6px;text-transform:uppercase;color:#3730a3;margin-bottom:12px;">One-Time Password Reset Code</div><div style="font-size:40px;font-weight:800;letter-spacing:14px;color:#312e81;font-family:Courier New,Consolas,monospace;line-height:1.2;padding-left:14px;">{{OTP_CODE}}</div><table role="presentation" cellpadding="0" cellspacing="0" border="0" style="margin-top:16px;"><tr><td style="background-color:#e0e7ff;color:#3730a3;font-size:12px;font-weight:700;padding:6px 15px;border-radius:999px;">&#9201; Valid for {{EXPIRY_MINUTES}} minutes</td></tr></table></td></tr></table><table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="margin:0 0 22px 0;background-color:#f8fafc;border:1px solid #e2e8f0;border-radius:12px;"><tr><td style="padding:16px 18px;"><div style="font-size:12px;font-weight:700;text-transform:uppercase;letter-spacing:0.6px;color:#334155;margin-bottom:10px;">How to Reset Your Password</div><table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="font-size:13px;line-height:1.55;color:#475569;"><tr><td width="24" valign="top" style="padding:3px 0;color:#4f46e5;font-weight:700;">1.</td><td style="padding:3px 0;">Enter the 6-digit code above on the <strong>Verify Your Email</strong> screen.</td></tr><tr><td width="24" valign="top" style="padding:3px 0;color:#4f46e5;font-weight:700;">2.</td><td style="padding:3px 0;">Set a strong new password (8+ characters with uppercase, lowercase, number, and symbol).</td></tr><tr><td width="24" valign="top" style="padding:3px 0;color:#4f46e5;font-weight:700;">3.</td><td style="padding:3px 0;">Click <strong>Back to Sign In</strong> to log in with your updated password.</td></tr></table></td></tr></table><table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#fffbeb;border:1px solid #fde68a;border-radius:12px;"><tr><td style="padding:14px 18px;font-size:12.5px;line-height:1.6;color:#78350f;"><strong style="color:#92400e;">&#128737; Security Reminder:</strong><br />&bull; Never share this code with anyone &mdash; our team will never ask for it.<br />&bull; If you did not request a password reset, you can safely ignore this email. Your existing password remains secure and unchanged.</td></tr></table></td></tr><tr><td align="center" style="background-color:#f8fafc;padding:20px 28px;border-top:1px solid #e2e8f0;"><div style="color:#334155;font-size:12.5px;font-weight:700;">{{APP_NAME}} &middot; {{ORG_TITLE}}</div><div style="color:#94a3b8;font-size:11.5px;margin-top:4px;">&copy; {{YEAR}} {{APP_NAME}}. Automated security email &mdash; please do not reply.</div></td></tr></table></td></tr></table></body></html>';
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'krs_schema'
          AND table_name = 'email_otp_tokens'
          AND column_name = 'purpose'
    ) THEN
        ALTER TABLE krs_schema.email_otp_tokens
            ADD COLUMN purpose VARCHAR(30) NOT NULL DEFAULT 'LOGIN';
    END IF;

    CREATE INDEX IF NOT EXISTS idx_email_otp_tokens_purpose_challenge
        ON krs_schema.email_otp_tokens (purpose, challenge_token);

    INSERT INTO krs_schema.email_templates (
        template_code, template_name, subject, html_body, description, placeholders, is_active, created_at, updated_at
    )
    SELECT
        'PASSWORD_RESET_OTP',
        'Forgot Password OTP Verification',
        '{{OTP_CODE}} is your {{APP_NAME}} password reset code',
        reset_html,
        'Sent when a user requests Forgot Password OTP verification.',
        'USERNAME, OTP_CODE, EXPIRY_MINUTES, APP_NAME, ORG_TITLE, LOGO_URL, YEAR',
        TRUE,
        CURRENT_TIMESTAMP,
        CURRENT_TIMESTAMP
    WHERE NOT EXISTS (
        SELECT 1 FROM krs_schema.email_templates WHERE UPPER(template_code) = 'PASSWORD_RESET_OTP'
    );
END $$;
