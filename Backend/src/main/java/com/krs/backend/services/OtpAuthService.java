package com.krs.backend.services;

import com.krs.backend.models.EmailConfig;
import com.krs.backend.models.EmailOtpToken;
import com.krs.backend.models.User;
import com.krs.backend.repositories.EmailOtpTokenRepository;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.security.JwtUtils;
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
    private static final String PASSWORD_RESET_TEMPLATE = "PASSWORD_RESET_OTP";
    private static final String PURPOSE_LOGIN = "LOGIN";
    private static final String PURPOSE_PASSWORD_RESET = "PASSWORD_RESET";

    private final EmailOtpTokenRepository otpTokenRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;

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

    @Value("${app.messages.auth.reset-otp-sent:If an active account matches that username or email, a verification code has been sent to its registered email.}")
    private String resetOtpSentMsg;

    @Value("${app.messages.auth.reset-identifier-required:Please enter your username or email address.}")
    private String resetIdentifierRequiredMsg;

    @Value("${app.messages.auth.reset-token-invalid:Password reset session has expired or is invalid. Please request a new verification code.}")
    private String resetTokenInvalidMsg;

    @Value("${app.messages.auth.reset-password-weak:Password must be at least 8 characters and include uppercase, lowercase, a number, and a special character.}")
    private String resetPasswordWeakMsg;

    @Value("${app.messages.auth.reset-success:Password updated successfully! You can now sign in with your new password.}")
    private String resetSuccessMsg;

    public OtpAuthService(EmailOtpTokenRepository otpTokenRepository,
                          UserRepository userRepository,
                          EmailService emailService,
                          PasswordEncoder passwordEncoder,
                          JwtUtils jwtUtils) {
        this.otpTokenRepository = otpTokenRepository;
        this.userRepository = userRepository;
        this.emailService = emailService;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtils = jwtUtils;
    }

    @Transactional
    public Map<String, Object> createAndSendLoginOtp(User user) {
        return createAndSendOtpInternal(user, PURPOSE_LOGIN, LOGIN_OTP_TEMPLATE, true, otpSentMsg);
    }

    @Transactional
    public Map<String, Object> createAndSendPasswordResetOtp(String identifier) {
        String trimmed = identifier != null ? identifier.trim() : "";
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(resetIdentifierRequiredMsg);
        }
        User user = resolveUserByIdentifier(trimmed);
        if (user == null || Boolean.FALSE.equals(user.getIsActive())
                || user.getEmail() == null || user.getEmail().trim().isEmpty()) {
            // Return uniform response to prevent username/email enumeration
            EmailConfig config = emailService.getConfig();
            int expiryMinutes = config.getOtpExpiryMinutes() != null ? config.getOtpExpiryMinutes() : 10;
            int resendCooldown = config.getResendCooldownSeconds() != null ? config.getResendCooldownSeconds() : 60;
            Map<String, Object> fake = new HashMap<>();
            fake.put("challengeToken", UUID.randomUUID().toString());
            fake.put("emailMasked", "your registered email");
            fake.put("expiresInSeconds", expiryMinutes * 60);
            fake.put("resendCooldownSeconds", resendCooldown);
            fake.put("message", resetOtpSentMsg);
            return fake;
        }
        return createAndSendOtpInternal(user, PURPOSE_PASSWORD_RESET, PASSWORD_RESET_TEMPLATE, false, resetOtpSentMsg);
    }

    private User resolveUserByIdentifier(String identifier) {
        User byUsername = userRepository.findByUsernameIgnoreCase(identifier);
        if (byUsername != null) {
            return byUsername;
        }
        return userRepository.findByEmailIgnoreCase(identifier);
    }

    private Map<String, Object> createAndSendOtpInternal(
            User user,
            String purpose,
            String templateCode,
            boolean includeRequires2fa,
            String responseMessage) {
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
                .purpose(purpose)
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

        emailService.sendTemplatedEmail(templateCode, user.getEmail().trim(), variables, user.getUsername());

        Map<String, Object> response = new HashMap<>();
        if (includeRequires2fa) {
            response.put("requires2fa", true);
        }
        response.put("challengeToken", challengeToken);
        response.put("emailMasked", maskEmail(user.getEmail().trim()));
        response.put("expiresInSeconds", expiryMinutes * 60);
        response.put("resendCooldownSeconds", resendCooldown);
        response.put("message", responseMessage);
        return response;
    }

    @Transactional
    public User verifyLoginOtp(String challengeToken, String otpCode) {
        return verifyOtpByPurpose(challengeToken, otpCode, PURPOSE_LOGIN);
    }

    @Transactional
    public Map<String, Object> verifyPasswordResetOtp(String challengeToken, String otpCode) {
        User user = verifyOtpByPurpose(challengeToken, otpCode, PURPOSE_PASSWORD_RESET);
        String resetToken = jwtUtils.generatePasswordResetToken(user.getUsername(), user.getPassword());
        Map<String, Object> response = new HashMap<>();
        response.put("resetToken", resetToken);
        response.put("username", user.getUsername());
        response.put("message", "Email verified successfully. Please set your new password.");
        return response;
    }

    private User verifyOtpByPurpose(String challengeToken, String otpCode, String expectedPurpose) {
        if (challengeToken == null || challengeToken.isBlank() || otpCode == null || otpCode.isBlank()) {
            throw new IllegalArgumentException(otpInvalidMsg);
        }

        EmailOtpToken token = otpTokenRepository.findByChallengeToken(challengeToken.trim())
                .orElseThrow(() -> new IllegalArgumentException(otpInvalidMsg));

        String actualPurpose = (token.getPurpose() != null && !token.getPurpose().isBlank())
                ? token.getPurpose()
                : PURPOSE_LOGIN;
        if (!expectedPurpose.equalsIgnoreCase(actualPurpose)) {
            throw new IllegalArgumentException(otpInvalidMsg);
        }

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
        return resendOtpByPurpose(challengeToken, PURPOSE_LOGIN, LOGIN_OTP_TEMPLATE, true, otpSentMsg);
    }

    @Transactional
    public Map<String, Object> resendPasswordResetOtp(String challengeToken) {
        return resendOtpByPurpose(challengeToken, PURPOSE_PASSWORD_RESET, PASSWORD_RESET_TEMPLATE, false, resetOtpSentMsg);
    }

    private Map<String, Object> resendOtpByPurpose(
            String challengeToken,
            String expectedPurpose,
            String templateCode,
            boolean includeRequires2fa,
            String responseMessage) {
        if (challengeToken == null || challengeToken.isBlank()) {
            throw new IllegalArgumentException(otpExpiredMsg);
        }
        EmailOtpToken existing = otpTokenRepository.findByChallengeToken(challengeToken.trim())
                .orElseThrow(() -> new IllegalArgumentException(otpExpiredMsg));
        String actualPurpose = (existing.getPurpose() != null && !existing.getPurpose().isBlank())
                ? existing.getPurpose()
                : PURPOSE_LOGIN;
        if (!expectedPurpose.equalsIgnoreCase(actualPurpose)) {
            throw new IllegalArgumentException(otpExpiredMsg);
        }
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
        return createAndSendOtpInternal(existing.getUser(), expectedPurpose, templateCode, includeRequires2fa, responseMessage);
    }

    @Transactional
    public Map<String, Object> resetPasswordWithToken(String resetToken, String newPassword) {
        if (resetToken == null || resetToken.isBlank() || !jwtUtils.validateJwtToken(resetToken.trim())) {
            throw new IllegalArgumentException(resetTokenInvalidMsg);
        }
        String trimmedToken = resetToken.trim();
        if (!PURPOSE_PASSWORD_RESET.equalsIgnoreCase(jwtUtils.getPurposeFromJwtToken(trimmedToken))) {
            throw new IllegalArgumentException(resetTokenInvalidMsg);
        }
        String username = jwtUtils.getUserNameFromJwtToken(trimmedToken);
        User user = userRepository.findUserByUsername(username);
        if (user == null || Boolean.FALSE.equals(user.getIsActive())) {
            throw new IllegalArgumentException(resetTokenInvalidMsg);
        }

        // Single-use enforcement: password fingerprint must still match current hash
        String tokenFingerprint = jwtUtils.getPasswordFingerprintFromJwtToken(trimmedToken);
        String currentHash = user.getPassword();
        String currentFingerprint = currentHash != null && currentHash.length() > 8
                ? currentHash.substring(currentHash.length() - 8)
                : "";
        if (tokenFingerprint == null || tokenFingerprint.isEmpty() || !tokenFingerprint.equals(currentFingerprint)) {
            throw new IllegalArgumentException(resetTokenInvalidMsg);
        }

        if (!isStrongPassword(newPassword)) {
            throw new IllegalArgumentException(resetPasswordWeakMsg);
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("username", user.getUsername());
        response.put("message", resetSuccessMsg);
        return response;
    }

    private boolean isStrongPassword(String password) {
        if (password == null || password.length() < 8) {
            return false;
        }
        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasSpecial = false;
        for (int i = 0; i < password.length(); i++) {
            char ch = password.charAt(i);
            if (Character.isUpperCase(ch)) hasUpper = true;
            else if (Character.isLowerCase(ch)) hasLower = true;
            else if (Character.isDigit(ch)) hasDigit = true;
            else hasSpecial = true;
        }
        return hasUpper && hasLower && hasDigit && hasSpecial;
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
