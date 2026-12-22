package com.lan.assignment.audit.service;

import com.lan.assignment.audit.dto.AuditLogDto;
import com.lan.assignment.audit.dto.AuditLogPageDto;
import com.lan.assignment.audit.entity.AuditLog;
import com.lan.assignment.audit.repository.AuditLogRepository;
import com.lan.assignment.common.error.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.List;

/**
 * Helper service ghi nhat ky AuditLogs doc lap (REQUIRES_NEW) de ca cac su kien
 * that bai nhu LOGIN_FAIL, LOCK_USER, ACCESS_DENIED van duoc luu ben vung khi
 * transaction nghiep vu ben ngoai bi rollback.
 */
@Service
public class AuditService {

    public static final String ACTION_LOGIN_OK = "LOGIN_OK";
    public static final String ACTION_LOGIN_FAIL = "LOGIN_FAIL";
    public static final String ACTION_LOCK_USER = "LOCK_USER";
    public static final String ACTION_UNLOCK_USER = "UNLOCK_USER";
    public static final String ACTION_CREATE_USER = "CREATE_USER";
    public static final String ACTION_RESET_PASSWORD = "RESET_PASSWORD";
    public static final String ACTION_LOGOUT = "LOGOUT";
    public static final String ACTION_PASSWORD_CHANGED = "PASSWORD_CHANGED";
    public static final String ACTION_SUBMIT = "SUBMIT";
    public static final String ACTION_DOWNLOAD = "DOWNLOAD";
    public static final String ACTION_GRADE_PUBLISHED = "GRADE_PUBLISHED";
    public static final String ACTION_ACCESS_DENIED = "ACCESS_DENIED";

    private static final int MAX_ACTION_LENGTH = 50;
    private static final int MAX_TARGET_TYPE_LENGTH = 50;
    private static final int MAX_IP_LENGTH = 45;

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog log(
            Long actorId,
            String action,
            String targetType,
            Long targetId,
            String ipAddress,
            String description
    ) {
        String safeAction = truncate(action, MAX_ACTION_LENGTH);
        String safeTargetType = truncate(targetType, MAX_TARGET_TYPE_LENGTH);
        String safeIp = truncate(ipAddress, MAX_IP_LENGTH);
        AuditLog entry = new AuditLog(actorId, safeAction, safeTargetType, targetId, safeIp, description);
        return auditLogRepository.save(entry);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog log(
            Long actorId,
            String action,
            String targetType,
            Long targetId,
            HttpServletRequest request,
            String description
    ) {
        return log(actorId, action, targetType, targetId, extractClientIp(request), description);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog log(
            Long actorId,
            String action,
            String targetType,
            Long targetId,
            String description
    ) {
        return log(actorId, action, targetType, targetId, resolveCurrentClientIp(), description);
    }

    @Transactional(readOnly = true)
    public AuditLogPageDto searchLogs(
            String action,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        if (page < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGINATION", "Tham số 'page' phải >= 0.");
        }
        if (size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGINATION", "Tham số 'size' phải trong khoảng 1..100.");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Tham số 'from' không được lớn hơn 'to'.");
        }

        String normalizedAction = (action == null || action.isBlank()) ? null : action.trim();
        Page<AuditLog> result = auditLogRepository.searchLogs(normalizedAction, from, to, PageRequest.of(page, size));
        List<AuditLogDto> content = result.getContent().stream()
                .map(AuditLogDto::from)
                .toList();

        return new AuditLogPageDto(
                content,
                result.getTotalElements(),
                result.getTotalPages(),
                result.getNumber(),
                result.getSize()
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog logAccessDenied(
            Long actorId,
            String targetType,
            Long targetId,
            HttpServletRequest request,
            String description
    ) {
        return log(actorId, ACTION_ACCESS_DENIED, targetType, targetId, extractClientIp(request), description);
    }

    /**
     * Trich xuat IP client an toan tren mang LAN truc tiep (khong Nginx/Docker).
     * Chi chap nhan X-Forwarded-For khi ket noi den tu loopback de chong gia mao IP tren LAN.
     */
    public String extractClientIp(HttpServletRequest request) {
        HttpServletRequest resolved = (request != null) ? request : resolveCurrentRequest();
        if (resolved == null) {
            return null;
        }
        String remoteAddr = resolved.getRemoteAddr();
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return null;
        }
        String trimmedRemote = remoteAddr.trim();
        if (isLoopback(trimmedRemote)) {
            String forwarded = resolved.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                int commaIdx = forwarded.indexOf(',');
                String firstHop = (commaIdx >= 0 ? forwarded.substring(0, commaIdx) : forwarded).trim();
                if (!firstHop.isEmpty()) {
                    return truncate(firstHop, MAX_IP_LENGTH);
                }
            }
        }
        return truncate(trimmedRemote, MAX_IP_LENGTH);
    }

    public String resolveCurrentClientIp() {
        return extractClientIp(resolveCurrentRequest());
    }

    private static HttpServletRequest resolveCurrentRequest() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            return servletAttrs.getRequest();
        }
        return null;
    }

    private static boolean isLoopback(String ip) {
        return "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
