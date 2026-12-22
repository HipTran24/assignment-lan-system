package com.lan.assignment.common.error;

import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.CurrentUserProvider;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final AuditService auditService;
    private final CurrentUserProvider currentUserProvider;

    public GlobalExceptionHandler() {
        this.auditService = null;
        this.currentUserProvider = null;
    }

    @Autowired
    public GlobalExceptionHandler(
            ObjectProvider<AuditService> auditServiceProvider,
            ObjectProvider<CurrentUserProvider> currentUserProvider
    ) {
        this.auditService = auditServiceProvider != null ? auditServiceProvider.getIfAvailable() : null;
        this.currentUserProvider = currentUserProvider != null ? currentUserProvider.getIfAvailable() : null;
    }

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handleApiException(ApiException ex) {
        return buildProblemDetail(ex.getStatus(), ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return buildProblemDetail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", detail);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolation(ConstraintViolationException ex) {
        String detail = ex.getConstraintViolations().stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .collect(Collectors.joining("; "));
        if (detail.isBlank()) {
            detail = "Dữ liệu đầu vào không hợp lệ.";
        }
        return buildProblemDetail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", detail);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        return buildProblemDetail(
                HttpStatus.CONTENT_TOO_LARGE,
                "PAYLOAD_TOO_LARGE",
                "Tổng dung lượng tệp vượt quá giới hạn cho phép (50 MiB)."
        );
    }

    @ExceptionHandler(MultipartException.class)
    public ProblemDetail handleMultipartException(MultipartException ex) {
        if (ex instanceof MaxUploadSizeExceededException maxEx) {
            return handleUploadTooLarge(maxEx);
        }
        return buildProblemDetail(
                HttpStatus.BAD_REQUEST,
                "INVALID_MULTIPART",
                "Yêu cầu tải tệp lên (multipart) không hợp lệ hoặc bị gián đoạn."
        );
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ProblemDetail handleMissingParameter(MissingServletRequestParameterException ex) {
        return buildProblemDetail(
                HttpStatus.BAD_REQUEST,
                "MISSING_PARAMETER",
                "Thiếu tham số bắt buộc: " + ex.getParameterName()
        );
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return buildProblemDetail(
                HttpStatus.BAD_REQUEST,
                "BAD_REQUEST",
                "Tham số không đúng kiểu dữ liệu: " + ex.getName()
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleMessageNotReadable(HttpMessageNotReadableException ex) {
        return buildProblemDetail(
                HttpStatus.BAD_REQUEST,
                "BAD_REQUEST",
                "Nội dung dữ liệu yêu cầu không hợp lệ hoặc sai định dạng JSON."
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
        String detail = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Tham số yêu cầu không hợp lệ.";
        return buildProblemDetail(HttpStatus.BAD_REQUEST, "BAD_REQUEST", detail);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException ex) {
        return buildProblemDetail(
                HttpStatus.UNAUTHORIZED,
                "UNAUTHORIZED",
                "Chưa xác thực hoặc phiên đăng nhập không hợp lệ."
        );
    }

    public ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        return handleAccessDenied(ex, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        if (auditService != null) {
            Long actorId = null;
            if (currentUserProvider != null) {
                try {
                    actorId = currentUserProvider.getCurrentUser().getUserId();
                } catch (Exception ignored) {
                    // Unauthenticated or detached context
                }
            }
            String uri = request != null ? request.getRequestURI() : "unknown";
            auditService.logAccessDenied(actorId, "ENDPOINT", null, request,
                    "Từ chối truy cập (403) tại " + uri);
        }
        return buildProblemDetail(
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "Bạn không có quyền truy cập tài nguyên này."
        );
    }

    @ExceptionHandler(ErrorResponseException.class)
    public ResponseEntity<ProblemDetail> handleErrorResponseException(ErrorResponseException ex) {
        return buildFromErrorResponse(ex);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpectedException(Exception ex) {
        if (ex instanceof ErrorResponse errorResponse) {
            return buildFromErrorResponse(errorResponse);
        }
        log.error("Unhandled internal server exception", ex);
        ProblemDetail pd = buildProblemDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_SERVER_ERROR",
                "Đã xảy ra lỗi hệ thống nội bộ. Vui lòng thử lại sau."
        );
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(pd);
    }

    private static ProblemDetail buildProblemDetail(HttpStatus status, String code, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setProperty("code", code);
        pd.setProperty("timestamp", Instant.now().toString());
        return pd;
    }

    private static ResponseEntity<ProblemDetail> buildFromErrorResponse(ErrorResponse errorResponse) {
        HttpStatusCode statusCode = errorResponse.getStatusCode();
        ProblemDetail body = errorResponse.getBody();
        ProblemDetail pd = (body != null)
                ? body
                : ProblemDetail.forStatus(statusCode);
        Map<String, Object> props = pd.getProperties();
        if (props == null || !props.containsKey("code")) {
            HttpStatus resolved = HttpStatus.resolve(statusCode.value());
            String defaultCode = (resolved != null) ? resolved.name() : ("HTTP_" + statusCode.value());
            pd.setProperty("code", defaultCode);
        }
        props = pd.getProperties();
        if (props == null || !props.containsKey("timestamp")) {
            pd.setProperty("timestamp", Instant.now().toString());
        }
        return ResponseEntity.status(statusCode)
                .headers(errorResponse.getHeaders())
                .body(pd);
    }
}
