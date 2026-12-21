package com.lan.assignment.submission.dto;

import com.lan.assignment.grading.entity.Grade;

import java.math.BigDecimal;
import java.time.Instant;

public record SubmissionGradeDto(
        BigDecimal score,
        String feedback,
        String status,
        Instant publishedAt
) {

    public static SubmissionGradeDto from(Grade grade) {
        if (grade == null) {
            return null;
        }
        return new SubmissionGradeDto(
                grade.getScore(),
                grade.getFeedback(),
                grade.getStatus() != null ? grade.getStatus().name() : null,
                grade.getPublishedAt()
        );
    }
}
