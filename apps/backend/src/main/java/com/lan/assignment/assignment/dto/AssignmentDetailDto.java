package com.lan.assignment.assignment.dto;

import java.time.Instant;
import java.util.List;

public record AssignmentDetailDto(
        Long assignmentId,
        Long classId,
        String className,
        String title,
        String description,
        String status,
        boolean isLocked,
        Instant dueAt,
        Instant lateUntil,
        List<String> allowedExtensions,
        List<AssignmentFileDto> files
) {
}
