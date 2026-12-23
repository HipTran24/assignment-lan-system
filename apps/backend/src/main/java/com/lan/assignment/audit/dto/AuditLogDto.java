package com.lan.assignment.audit.dto;

import com.lan.assignment.audit.entity.AuditLog;

import java.time.Instant;

public record AuditLogDto(
        Long logId,
        Long actorId,
        String actorUsername,
        String actorRole,
        String action,
        String targetType,
        Long targetId,
        String targetUsername,
        String targetRole,
        String ipAddress,
        String description,
        Instant createdAt
) {
    public static AuditLogDto from(AuditLog log) {
        return from(log, null, null, null, null);
    }

    public static AuditLogDto from(
            AuditLog log,
            String actorUsername,
            String actorRole,
            String targetUsername,
            String targetRole
    ) {
        return new AuditLogDto(
                log.getLogId(),
                log.getActorId(),
                actorUsername,
                actorRole,
                log.getAction(),
                log.getTargetType(),
                log.getTargetId(),
                targetUsername,
                targetRole,
                log.getIpAddress(),
                log.getDescription(),
                log.getCreatedAt()
        );
    }
}
