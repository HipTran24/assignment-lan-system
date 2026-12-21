package com.lan.assignment.assignment.dto;

import java.time.Instant;
import java.util.List;

public record AssignmentSummaryDto(
        Long assignmentId,
        Long classId,
        String title,
        String status,
        boolean isLocked,
        Instant dueAt,
        Instant lateUntil,
        Instant publishedAt,
        List<String> allowedExtensions,
        int fileCount
) {
}
