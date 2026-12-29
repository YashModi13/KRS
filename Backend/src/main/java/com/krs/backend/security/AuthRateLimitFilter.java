package com.krs.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;

    @Value("${app.security.rate-limit.enabled:true}")
    private boolean enabled;

    @Value("${app.security.rate-limit.login-per-minute:10}")
    private int loginPerMinute;

    @Value("${app.security.rate-limit.otp-per-minute:10}")
    private int otpPerMinute;

    @Value("${app.security.rate-limit.resend-otp-per-minute:5}")
    private int resendOtpPerMinute;

    @Value("${app.security.rate-limit.forgot-password-per-minute:5}")
    private int forgotPasswordPerMinute;

    @Value("${app.security.rate-limit.public-per-minute:60}")
    private int publicPerMinute;

    @Value("${app.security.rate-limit.max-tracked-ips:5000}")
    private int maxTrackedIps;

    @Value("${app.messages.error.rate-limited:Too many requests. Please wait a moment and try again.}")
    private String rateLimitedMsg;

    private final Map<String, WindowCounter> counters = new ConcurrentHashMap<>();

    private static final class WindowCounter {
        long windowStart;
        int count;

        WindowCounter(long windowStart) {
            this.windowStart = windowStart;
            this.count = 0;
        }
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!enabled) {
            filterChain.doFilter(request, response);
            return;
        }
        String path = request.getRequestURI();
        int limit = resolveLimitForPath(path);
        if (limit <= 0) {
            filterChain.doFilter(request, response);
            return;
        }
        String clientIp = extractClientIp(request);
        String bucketKey = resolveBucketPrefix(path) + ":" + clientIp;
        if (!allowRequest(bucketKey, limit)) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType("application/json");
            response.setHeader("Retry-After", "60");
            response.setHeader("Cache-Control", "no-store");
            response.getWriter().write("{\"error\":\"Too Many Requests\",\"message\":\"" + escapeJson(rateLimitedMsg) + "\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private boolean allowRequest(String bucketKey, int limit) {
        long now = System.currentTimeMillis();
        if (counters.size() >= maxTrackedIps && !counters.containsKey(bucketKey)) {
            purgeExpired(now);
            if (counters.size() >= maxTrackedIps) {
                return false;
            }
        }
        WindowCounter counter = counters.computeIfAbsent(bucketKey, k -> new WindowCounter(now));
        synchronized (counter) {
            if (now - counter.windowStart >= WINDOW_MS) {
                counter.windowStart = now;
                counter.count = 0;
            }
            counter.count++;
            return counter.count <= limit;
        }
    }

    @Scheduled(fixedDelay = 300_000L, initialDelay = 300_000L)
    public void cleanupExpiredCounters() {
        purgeExpired(System.currentTimeMillis());
    }

    private void purgeExpired(long now) {
        counters.entrySet().removeIf(entry -> {
            WindowCounter counter = entry.getValue();
            synchronized (counter) {
                return now - counter.windowStart >= WINDOW_MS;
            }
        });
    }

    private int resolveLimitForPath(String path) {
        if (path == null) {
            return 0;
        }
        if (path.startsWith("/api/auth/login")) {
            return loginPerMinute;
        }
        if (path.startsWith("/api/auth/verify-otp")) {
            return otpPerMinute;
        }
        if (path.startsWith("/api/auth/resend-otp")) {
            return resendOtpPerMinute;
        }
        if (path.startsWith("/api/auth/forgot-password/")) {
            return forgotPasswordPerMinute;
        }
        if (path.startsWith("/api/public/")) {
            return publicPerMinute;
        }
        return 0;
    }

    private String resolveBucketPrefix(String path) {
        if (path.startsWith("/api/auth/login")) return "login";
        if (path.startsWith("/api/auth/verify-otp")) return "otp";
        if (path.startsWith("/api/auth/resend-otp")) return "resend";
        if (path.startsWith("/api/auth/forgot-password/")) return "forgot-pwd";
        return "public";
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String first = forwarded.split(",")[0].trim();
            if (!first.isEmpty() && first.length() <= 64) {
                return first;
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank() && realIp.length() <= 64) {
            return realIp.trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    private String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        return input.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
