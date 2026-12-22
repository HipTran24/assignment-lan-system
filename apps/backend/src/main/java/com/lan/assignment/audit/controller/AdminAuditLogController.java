package com.lan.assignment.audit.controller;

import com.lan.assignment.audit.dto.AuditLogPageDto;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.common.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

@RestController
@RequestMapping("/api/v1/admin/logs")
public class AdminAuditLogController {

    private final AuditService auditService;

    public AdminAuditLogController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public AuditLogPageDto getAuditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to
    ) {
        Instant fromInstant = parseTimestampParam("from", from, false);
        Instant toInstant = parseTimestampParam("to", to, true);
        return auditService.searchLogs(action, fromInstant, toInstant, page, size);
    }

    private static Instant parseTimestampParam(String paramName, String rawValue, boolean endOfDayIfDateOnly) {
        if (rawValue == null || rawValue.isBlank()) {
            return null;
        }
        String trimmed = rawValue.trim();
        try {
            if (trimmed.length() == 10 && trimmed.charAt(4) == '-' && trimmed.charAt(7) == '-') {
                LocalDate date = LocalDate.parse(trimmed);
                return endOfDayIfDateOnly
                        ? date.atTime(23, 59, 59, 999_000_000).toInstant(ZoneOffset.UTC)
                        : date.atStartOfDay(ZoneOffset.UTC).toInstant();
            }
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException ex) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DATE_FORMAT",
                    "Tham số '" + paramName + "' phải có định dạng YYYY-MM-DD hoặc ISO-8601 UTC (ví dụ 2026-12-21T08:00:00Z)."
            );
        }
    }
}
