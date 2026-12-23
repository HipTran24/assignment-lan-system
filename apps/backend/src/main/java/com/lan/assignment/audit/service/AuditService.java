package com.lan.assignment.audit.service;

import com.lan.assignment.audit.dto.AuditLogDto;
import com.lan.assignment.audit.dto.AuditLogPageDto;
import com.lan.assignment.audit.entity.AuditLog;
import com.lan.assignment.audit.repository.AuditLogRepository;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final Pattern USERNAME_KV_PATTERN = Pattern.compile("username=([A-Za-z0-9._@-]{1,64})");
    private static final Pattern SINGLE_QUOTED_USER_PATTERN = Pattern.compile("'([A-Za-z0-9._@-]{2,64})'");

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this(auditLogRepository, null);
    }

    @Autowired
    public AuditService(AuditLogRepository auditLogRepository, UserRepository userRepository) {
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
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
        List<AuditLogDto> content = enrichLogs(result.getContent());

        return new AuditLogPageDto(
                content,
                result.getTotalElements(),
                result.getTotalPages(),
                result.getNumber(),
                result.getSize()
        );
    }

    private List<AuditLogDto> enrichLogs(List<AuditLog> logs) {
        if (logs == null || logs.isEmpty()) {
            return List.of();
        }

        Map<Long, User> usersById = new HashMap<>();
        Map<String, User> usersByLowerUsername = new HashMap<>();

        if (userRepository != null) {
            Set<Long> userIds = new LinkedHashSet<>();
            Set<String> candidateUsernames = new LinkedHashSet<>();

            for (AuditLog log : logs) {
                if (log.getActorId() != null) {
                    userIds.add(log.getActorId());
                }
                if ("USER".equalsIgnoreCase(log.getTargetType()) && log.getTargetId() != null) {
                    userIds.add(log.getTargetId());
                }
                String kvUser = extractPattern(USERNAME_KV_PATTERN, log.getDescription());
                if (kvUser != null) {
                    candidateUsernames.add(kvUser);
                }
                if ("USER".equalsIgnoreCase(log.getTargetType())) {
                    String quotedUser = extractPattern(SINGLE_QUOTED_USER_PATTERN, log.getDescription());
                    if (quotedUser != null) {
                        candidateUsernames.add(quotedUser);
                    }
                }
            }

            if (!userIds.isEmpty()) {
                List<User> fetchedById = userRepository.findAllById(userIds);
                if (fetchedById != null) {
                    for (User u : fetchedById) {
                        if (u != null && u.getUserId() != null) {
                            usersById.put(u.getUserId(), u);
                        }
                        if (u != null && u.getUsername() != null) {
                            usersByLowerUsername.put(u.getUsername().toLowerCase(Locale.ROOT), u);
                        }
                    }
                }
            }

            Set<String> missingUsernames = new LinkedHashSet<>();
            for (String candidate : candidateUsernames) {
                if (!usersByLowerUsername.containsKey(candidate.toLowerCase(Locale.ROOT))) {
                    missingUsernames.add(candidate);
                }
            }
            if (!missingUsernames.isEmpty()) {
                List<User> fetchedByUsername = userRepository.findByUsernameIn(missingUsernames);
                if (fetchedByUsername != null) {
                    for (User u : fetchedByUsername) {
                        if (u != null && u.getUserId() != null) {
                            usersById.putIfAbsent(u.getUserId(), u);
                        }
                        if (u != null && u.getUsername() != null) {
                            usersByLowerUsername.put(u.getUsername().toLowerCase(Locale.ROOT), u);
                        }
                    }
                }
            }
        }

        return logs.stream()
                .map(log -> toEnrichedDto(log, usersById, usersByLowerUsername))
                .toList();
    }

    private static AuditLogDto toEnrichedDto(
            AuditLog log,
            Map<Long, User> usersById,
            Map<String, User> usersByLowerUsername
    ) {
        String actorUsername = null;
        String actorRole = null;

        User actor = log.getActorId() != null ? usersById.get(log.getActorId()) : null;
        if (actor != null) {
            actorUsername = actor.getUsername();
            actorRole = actor.getRole() != null ? actor.getRole().name() : null;
        } else {
            String kvUser = extractPattern(USERNAME_KV_PATTERN, log.getDescription());
            if (kvUser != null) {
                User found = usersByLowerUsername.get(kvUser.toLowerCase(Locale.ROOT));
                if (found != null) {
                    actorUsername = found.getUsername();
                    actorRole = found.getRole() != null ? found.getRole().name() : null;
                } else {
                    actorUsername = kvUser;
                    actorRole = inferRoleFromDescriptionOrUsername(log.getDescription(), kvUser);
                }
            } else {
                actorRole = inferRoleFromDescriptionOrUsername(log.getDescription(), null);
            }
        }

        String targetUsername = null;
        String targetRole = null;
        String action = log.getAction() != null ? log.getAction() : "";

        if ("IMPORT_STUDENTS".equalsIgnoreCase(action) || "REMOVE_MEMBER".equalsIgnoreCase(action)) {
            targetRole = UserRole.STUDENT.name();
        } else if ("USER".equalsIgnoreCase(log.getTargetType())) {
            User target = log.getTargetId() != null ? usersById.get(log.getTargetId()) : null;
            if (target != null) {
                targetUsername = target.getUsername();
                targetRole = target.getRole() != null ? target.getRole().name() : null;
            } else {
                String candidate = extractPattern(SINGLE_QUOTED_USER_PATTERN, log.getDescription());
                if (candidate == null) {
                    candidate = extractPattern(USERNAME_KV_PATTERN, log.getDescription());
                }
                if (candidate != null) {
                    User found = usersByLowerUsername.get(candidate.toLowerCase(Locale.ROOT));
                    if (found != null) {
                        targetUsername = found.getUsername();
                        targetRole = found.getRole() != null ? found.getRole().name() : null;
                    } else {
                        targetUsername = candidate;
                        targetRole = inferRoleFromDescriptionOrUsername(log.getDescription(), candidate);
                    }
                } else {
                    targetRole = inferRoleFromDescriptionOrUsername(log.getDescription(), null);
                    if (targetRole == null) {
                        targetRole = actorRole;
                    }
                }
            }
        } else {
            targetUsername = actorUsername;
            targetRole = actorRole != null
                    ? actorRole
                    : inferRoleFromDescriptionOrUsername(log.getDescription(), actorUsername);
        }

        return AuditLogDto.from(log, actorUsername, actorRole, targetUsername, targetRole);
    }

    private static String extractPattern(Pattern pattern, String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String inferRoleFromDescriptionOrUsername(String description, String username) {
        if (description != null && !description.isBlank()) {
            if (description.contains("(ADMIN)")
                    || description.contains("Tạo tài khoản ADMIN")
                    || description.contains("Vai trò ADMIN")) {
                return UserRole.ADMIN.name();
            }
            if (description.contains("(TEACHER)")
                    || description.contains("Tạo tài khoản TEACHER")
                    || description.contains("Vai trò TEACHER")
                    || description.contains("Giảng viên")) {
                return UserRole.TEACHER.name();
            }
            if (description.contains("(STUDENT)")
                    || description.contains("Tạo tài khoản STUDENT")
                    || description.contains("Vai trò STUDENT")
                    || description.contains("Sinh viên")) {
                return UserRole.STUDENT.name();
            }
        }
        if (username != null && !username.isBlank()) {
            String trimmed = username.trim();
            if (trimmed.matches("^\\d{8,14}$")) {
                return UserRole.STUDENT.name();
            }
            if ("admin".equalsIgnoreCase(trimmed)) {
                return UserRole.ADMIN.name();
            }
            if (trimmed.toLowerCase(Locale.ROOT).startsWith("gv.")) {
                return UserRole.TEACHER.name();
            }
        }
        return null;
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
