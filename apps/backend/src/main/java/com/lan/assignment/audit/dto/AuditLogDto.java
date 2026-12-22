package com.lan.assignment.audit.dto;

import com.lan.assignment.audit.entity.AuditLog;

import java.time.Instant;

public record AuditLogDto(
        Long logId,
        Long actorId,
        String action,
        String targetType,
        Long targetId,
        String ipAddress,
        String description,
        Instant createdAt
) {
    public static AuditLogDto from(AuditLog log) {
        return new AuditLogDto(
                log.getLogId(),
                log.getActorId(),
                log.getAction(),
                log.getTargetType(),
                log.getTargetId(),
                log.getIpAddress(),
                log.getDescription(),
                log.getCreatedAt()
        );
    }
}
