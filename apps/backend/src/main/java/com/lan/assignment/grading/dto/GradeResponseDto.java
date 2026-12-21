package com.lan.assignment.grading.dto;

import com.lan.assignment.grading.entity.Grade;

import java.math.BigDecimal;
import java.time.Instant;

public record GradeResponseDto(
        Long gradeId,
        Long submissionId,
        BigDecimal score,
        String feedback,
        String status,
        Instant updatedAt,
        Instant publishedAt
) {
    public static GradeResponseDto from(Grade grade) {
        return new GradeResponseDto(
                grade.getGradeId(),
                grade.getSubmissionId(),
                grade.getScore(),
                grade.getFeedback(),
                grade.getStatus() != null ? grade.getStatus().name() : null,
                grade.getUpdatedAt(),
                grade.getPublishedAt()
        );
    }
}
