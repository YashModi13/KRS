package com.krs.backend.exceptions;

import com.krs.backend.services.SystemErrorLogService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@RestControllerAdvice
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    private final SystemErrorLogService systemErrorLogService;

    @Value("${spring.servlet.multipart.max-file-size:25MB}")
    private String maxUploadFileSize;

    @Value("${app.messages.validation.file-too-large:Uploaded file is too large. Maximum allowed size is %s.}")
    private String fileTooLargeMsg;

    @Value("${app.messages.error.forbidden:You do not have permission to access this resource.}")
    private String forbiddenMsg;

    @Value("${app.messages.error.internal:An unexpected error occurred. Please contact your administrator.}")
    private String internalErrorMsg;

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException ex, HttpServletRequest request) {
        String message = String.format(fileTooLargeMsg, maxUploadFileSize);
        systemErrorLogService.logError(ex.getClass().getSimpleName(), message, ex, request, HttpStatus.PAYLOAD_TOO_LARGE.value());
        return buildErrorResponse(HttpStatus.PAYLOAD_TOO_LARGE, "Payload Too Large", message, request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgumentException(IllegalArgumentException ex, HttpServletRequest request) {
        systemErrorLogService.logError(ex.getClass().getSimpleName(), ex.getMessage(), ex, request, HttpStatus.BAD_REQUEST.value());
        return buildErrorResponse(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage(), request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDeniedException(AccessDeniedException ex, HttpServletRequest request) {
        systemErrorLogService.logError(ex.getClass().getSimpleName(), ex.getMessage(), ex, request, HttpStatus.FORBIDDEN.value());
        return buildErrorResponse(HttpStatus.FORBIDDEN, "Access Denied", forbiddenMsg, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGeneralException(Exception ex, HttpServletRequest request) {
        if (isClientAbortException(ex)) {
            log.debug("Client closed connection prematurely for path: {}", request.getRequestURI());
            return null;
        }
        systemErrorLogService.logError(ex.getClass().getSimpleName(), ex.getMessage(), ex, request, HttpStatus.INTERNAL_SERVER_ERROR.value());
        return buildErrorResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", internalErrorMsg, request);
    }

    private boolean isClientAbortException(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            String className = current.getClass().getName();
            String msg = current.getMessage();
            if (className.contains("ClientAbortException") ||
                className.contains("AsyncRequestNotUsableException") ||
                (msg != null && msg.contains("aborted by the software in your host machine"))) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private ResponseEntity<Map<String, Object>> buildErrorResponse(HttpStatus status, String error, String message, HttpServletRequest request) {
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now(ZoneId.systemDefault()));
        body.put("status", status.value());
        body.put("error", error);
        body.put("message", message);
        body.put("path", request.getRequestURI());
        return ResponseEntity.status(status).body(body);
    }
}
