package com.lan.assignment.classroom.dto;

/**
 * Response DTO khop 100% docs/API_CONTRACT.md cho GET /classes, POST /classes, POST /classes/join.
 */
public record ClassSummaryDto(
        Long classId,
        String className,
        String subjectName,
        String teacherName,
        String joinCode,
        String status,
        long memberCount
) {
}
