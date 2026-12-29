package com.krs.backend.services;

import com.krs.backend.models.EmailConfig;
import com.krs.backend.models.EmailOtpToken;
import com.krs.backend.models.User;
import com.krs.backend.repositories.EmailOtpTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class OtpAuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String LOGIN_OTP_TEMPLATE = "LOGIN_OTP";

    private final EmailOtpTokenRepository otpTokenRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.messages.auth.otp-sent:Verification code sent to your registered email.}")
    private String otpSentMsg;

    @Value("${app.messages.auth.otp-invalid:Invalid verification code. Please try again.}")
    private String otpInvalidMsg;

    @Value("${app.messages.auth.otp-expired:Verification code has expired. Please request a new code.}")
    private String otpExpiredMsg;

    @Value("${app.messages.auth.otp-max-attempts:Maximum verification attempts exceeded. Please request a new code.}")
    private String otpMaxAttemptsMsg;

    @Value("${app.messages.auth.otp-cooldown:Please wait %d seconds before requesting a new code.}")
    private String otpCooldownMsg;

    @Value("${app.messages.auth.otp-email-missing:Two-factor authentication is enabled for this account, but no email address is configured.}")
    private String otpEmailMissingMsg;

    public OtpAuthService(EmailOtpTokenRepository otpTokenRepository,
                          EmailService emailService,
                          PasswordEncoder passwordEncoder) {
        this.otpTokenRepository = otpTokenRepository;
        this.emailService = emailService;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public Map<String, Object> createAndSendLoginOtp(User user) {
        return createAndSendOtpInternal(user);
    }

    private Map<String, Object> createAndSendOtpInternal(User user) {
        if (user == null || user.getEmail() == null || user.getEmail().trim().isEmpty()) {
            throw new IllegalArgumentException(otpEmailMissingMsg);
        }

        EmailConfig config = emailService.getConfig();
        int expiryMinutes = config.getOtpExpiryMinutes() != null ? config.getOtpExpiryMinutes() : 10;
        int resendCooldown = config.getResendCooldownSeconds() != null ? config.getResendCooldownSeconds() : 60;

        String otpCode = generateSixDigitOtp();
        String challengeToken = UUID.randomUUID().toString();
        LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());

        EmailOtpToken token = EmailOtpToken.builder()
                .user(user)
                .challengeToken(challengeToken)
                .otpHash(passwordEncoder.encode(otpCode))
                .email(user.getEmail().trim())
                .expiresAt(now.plusMinutes(expiryMinutes))
                .attempts(0)
                .isUsed(Boolean.FALSE)
                .createdAt(now)
                .build();
        otpTokenRepository.save(token);

        Map<String, String> variables = new HashMap<>();
        variables.put("USERNAME", user.getUsername());
        variables.put("OTP_CODE", otpCode);
        variables.put("EXPIRY_MINUTES", String.valueOf(expiryMinutes));

        emailService.sendTemplatedEmail(LOGIN_OTP_TEMPLATE, user.getEmail().trim(), variables, user.getUsername());

        Map<String, Object> response = new HashMap<>();
        response.put("requires2fa", true);
        response.put("challengeToken", challengeToken);
        response.put("emailMasked", maskEmail(user.getEmail().trim()));
        response.put("expiresInSeconds", expiryMinutes * 60);
        response.put("resendCooldownSeconds", resendCooldown);
        response.put("message", otpSentMsg);
        return response;
    }

    @Transactional
    public User verifyLoginOtp(String challengeToken, String otpCode) {
        if (challengeToken == null || challengeToken.isBlank() || otpCode == null || otpCode.isBlank()) {
            throw new IllegalArgumentException(otpInvalidMsg);
        }

        EmailOtpToken token = otpTokenRepository.findByChallengeToken(challengeToken.trim())
                .orElseThrow(() -> new IllegalArgumentException(otpInvalidMsg));

        validateTokenState(token);

        EmailConfig config = emailService.getConfig();
        int maxAttempts = config.getOtpMaxAttempts() != null ? config.getOtpMaxAttempts() : 5;
        if (token.getAttempts() >= maxAttempts) {
            token.setIsUsed(Boolean.TRUE);
            otpTokenRepository.save(token);
            throw new IllegalArgumentException(otpMaxAttemptsMsg);
        }

        token.setAttempts(token.getAttempts() + 1);
        if (!passwordEncoder.matches(otpCode.trim(), token.getOtpHash())) {
            otpTokenRepository.save(token);
            throw new IllegalArgumentException(otpInvalidMsg);
        }

        token.setIsUsed(Boolean.TRUE);
        otpTokenRepository.save(token);
        User verifiedUser = token.getUser();
        if (verifiedUser == null || Boolean.FALSE.equals(verifiedUser.getIsActive())) {
            throw new IllegalArgumentException(otpExpiredMsg);
        }
        return verifiedUser;
    }

    private void validateTokenState(EmailOtpToken token) {
        if (Boolean.TRUE.equals(token.getIsUsed())) {
            throw new IllegalArgumentException(otpExpiredMsg);
        }
        LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        if (token.getExpiresAt() == null || now.isAfter(token.getExpiresAt())) {
            token.setIsUsed(Boolean.TRUE);
            otpTokenRepository.save(token);
            throw new IllegalArgumentException(otpExpiredMsg);
        }
    }

    @Transactional
    public Map<String, Object> resendLoginOtp(String challengeToken) {
        if (challengeToken == null || challengeToken.isBlank()) {
            throw new IllegalArgumentException(otpExpiredMsg);
        }
        EmailOtpToken existing = otpTokenRepository.findByChallengeToken(challengeToken.trim())
                .orElseThrow(() -> new IllegalArgumentException(otpExpiredMsg));
        if (Boolean.TRUE.equals(existing.getIsUsed())) {
            throw new IllegalArgumentException(otpExpiredMsg);
        }
        if (existing.getUser() == null || Boolean.FALSE.equals(existing.getUser().getIsActive())) {
            throw new IllegalArgumentException(otpExpiredMsg);
        }

        EmailConfig config = emailService.getConfig();
        int cooldown = config.getResendCooldownSeconds() != null ? config.getResendCooldownSeconds() : 60;
        long elapsedSeconds = Duration.between(existing.getCreatedAt(), LocalDateTime.now(ZoneId.systemDefault())).getSeconds();
        if (elapsedSeconds < cooldown) {
            long wait = cooldown - elapsedSeconds;
            throw new IllegalArgumentException(String.format(otpCooldownMsg, wait));
        }

        existing.setIsUsed(Boolean.TRUE);
        otpTokenRepository.save(existing);
        return createAndSendOtpInternal(existing.getUser());
    }

    private String generateSixDigitOtp() {
        int code = 100000 + SECURE_RANDOM.nextInt(900000);
        return String.valueOf(code);
    }

    public String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return "***";
        }
        String[] parts = email.split("@", 2);
        String local = parts[0];
        String domain = parts[1];
        if (local.length() <= 2) {
            return local.charAt(0) + "***@" + domain;
        }
        return local.substring(0, 2) + "****@" + domain;
    }
}
