package com.krs.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Caches request/response bodies solely for mutating JSON /api/** calls
 * so audit notifications can capture created IDs and field-level diffs.
 */
@Component
public class AuditPayloadCachingFilter extends OncePerRequestFilter {

    private static final int MAX_CACHE_BYTES = 262_144; // 256 KB
    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String method = request.getMethod() != null ? request.getMethod().toUpperCase(Locale.ENGLISH) : "";
        if (!MUTATING_METHODS.contains(method)) {
            return true;
        }
        String path = request.getRequestURI();
        if (path == null || !path.startsWith("/api/")) {
            return true;
        }
        String contentType = request.getContentType();
        if (contentType != null && contentType.toLowerCase(Locale.ENGLISH).startsWith("multipart/")) {
            return true;
        }
        return path.startsWith("/api/auth/")
                || path.startsWith("/api/public/")
                || path.startsWith("/api/test/")
                || path.startsWith("/api/admin/db-backup/download")
                || path.startsWith("/api/admin/db-backup/restore")
                || path.startsWith("/api/new-tenders/import/preview")
                || path.equals("/api/users/theme");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        ContentCachingRequestWrapper wrappedRequest = new ContentCachingRequestWrapper(request, MAX_CACHE_BYTES);
        ContentCachingResponseWrapper wrappedResponse = new ContentCachingResponseWrapper(response);
        try {
            filterChain.doFilter(wrappedRequest, wrappedResponse);
        } finally {
            wrappedResponse.copyBodyToResponse();
        }
    }
}
