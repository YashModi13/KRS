package com.krs.backend.controllers;

import com.krs.backend.models.ThemeMode;
import com.krs.backend.models.User;
import com.krs.backend.repositories.UserRepository;
import com.krs.backend.security.JwtUtils;
import com.krs.backend.services.OtpAuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

@CrossOrigin(origins = "${app.cors.origins}", maxAge = 3600)
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthenticationManager authenticationManager;
    private final JwtUtils jwtUtils;
    private final UserRepository userRepository;
    private final OtpAuthService otpAuthService;

    @Value("${app.messages.auth.otp-send-failed:Unable to send verification code email. Please contact your Super Administrator.}")
    private String otpSendFailedMsg;

    @Value("${app.messages.auth.bad-credentials:Invalid username/email or password. Please try again.}")
    private String badCredentialsMsg;

    @Value("${app.messages.auth.account-disabled:Your account is deactivated. Please contact your administrator.}")
    private String accountDisabledMsg;

    public AuthController(AuthenticationManager authenticationManager,
                          JwtUtils jwtUtils,
                          UserRepository userRepository,
                          OtpAuthService otpAuthService) {
        this.authenticationManager = authenticationManager;
        this.jwtUtils = jwtUtils;
        this.userRepository = userRepository;
        this.otpAuthService = otpAuthService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> authenticateUser(@RequestBody Map<String, String> loginRequest) {
        String identifier = resolveLoginIdentifier(loginRequest);
        String password = loginRequest.get("password");
        if (identifier.isEmpty() || password == null || password.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", badCredentialsMsg));
        }

        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(identifier, password));
        } catch (DisabledException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", accountDisabledMsg));
        } catch (AuthenticationException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", badCredentialsMsg));
        }
        SecurityContextHolder.getContext().setAuthentication(authentication);

        User user = userRepository.findUserByUsername(authentication.getName());
        if (user != null && Boolean.TRUE.equals(user.getTwoFactorEnabled())) {
            try {
                return ResponseEntity.ok(otpAuthService.createAndSendLoginOtp(user));
            } catch (IllegalArgumentException | IllegalStateException e) {
                String msg = e.getMessage() != null ? e.getMessage() : otpSendFailedMsg;
                return ResponseEntity.badRequest().body(Map.of("message", msg));
            }
        }

        String role = authentication.getAuthorities().stream()
                .findFirst().map(item -> item.getAuthority()).orElse("USER");
        return ResponseEntity.ok(buildJwtResponse(user, authentication.getName(), role));
    }

    private String resolveLoginIdentifier(Map<String, String> loginRequest) {
        if (loginRequest == null) {
            return "";
        }
        String username = loginRequest.get("username");
        if (username != null && !username.trim().isEmpty()) {
            return username.trim();
        }
        String email = loginRequest.get("email");
        if (email != null && !email.trim().isEmpty()) {
            return email.trim();
        }
        return "";
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<Map<String, Object>> verifyOtp(@RequestBody Map<String, String> body) {
        try {
            User user = otpAuthService.verifyLoginOtp(body.get("challengeToken"), body.get("otp"));
            String role = resolvePrimaryRole(user);
            return ResponseEntity.ok(buildJwtResponse(user, user.getUsername(), role));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/resend-otp")
    public ResponseEntity<Map<String, Object>> resendOtp(@RequestBody Map<String, String> body) {
        try {
            return ResponseEntity.ok(otpAuthService.resendLoginOtp(body.get("challengeToken")));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/forgot-password/request")
    public ResponseEntity<Map<String, Object>> requestPasswordReset(@RequestBody Map<String, String> body) {
        try {
            String identifier = resolveLoginIdentifier(body);
            if (identifier.isEmpty() && body != null && body.get("identifier") != null) {
                identifier = body.get("identifier").trim();
            }
            return ResponseEntity.ok(otpAuthService.createAndSendPasswordResetOtp(identifier));
        } catch (IllegalArgumentException | IllegalStateException e) {
            String msg = e.getMessage() != null ? e.getMessage() : otpSendFailedMsg;
            return ResponseEntity.badRequest().body(Map.of("message", msg));
        }
    }

    @PostMapping("/forgot-password/verify-otp")
    public ResponseEntity<Map<String, Object>> verifyPasswordResetOtp(@RequestBody Map<String, String> body) {
        try {
            return ResponseEntity.ok(otpAuthService.verifyPasswordResetOtp(
                    body != null ? body.get("challengeToken") : null,
                    body != null ? body.get("otp") : null));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/forgot-password/resend-otp")
    public ResponseEntity<Map<String, Object>> resendPasswordResetOtp(@RequestBody Map<String, String> body) {
        try {
            return ResponseEntity.ok(otpAuthService.resendPasswordResetOtp(
                    body != null ? body.get("challengeToken") : null));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/forgot-password/reset")
    public ResponseEntity<Map<String, Object>> resetPassword(@RequestBody Map<String, String> body) {
        try {
            return ResponseEntity.ok(otpAuthService.resetPasswordWithToken(
                    body != null ? body.get("resetToken") : null,
                    body != null ? body.get("newPassword") : null));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    private Map<String, Object> buildJwtResponse(User user, String username, String role) {
        if (user != null) {
            user.setLastSeenAt(LocalDateTime.now(ZoneId.systemDefault()));
            userRepository.save(user);
        }
        String passwordHash = user != null ? user.getPassword() : "";
        String jwt = jwtUtils.generateJwtToken(username, role, passwordHash);
        String theme = user != null && user.getTheme() != null
                ? user.getTheme().getValue()
                : ThemeMode.LIGHT.getValue();

        Map<String, Object> response = new HashMap<>();
        response.put("token", jwt);
        response.put("username", username);
        response.put("theme", theme);
        return response;
    }

    private String resolvePrimaryRole(User user) {
        if (user == null || user.getRoles() == null || user.getRoles().isEmpty()) {
            return "ROLE_USER";
        }
        String roleName = user.getRoles().iterator().next().getName();
        return roleName.startsWith("ROLE_") ? roleName : "ROLE_" + roleName;
    }
}
