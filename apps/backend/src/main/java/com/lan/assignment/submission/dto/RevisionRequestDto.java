package com.lan.assignment.submission.dto;

import com.lan.assignment.submission.entity.RevisionRequest;

import java.time.Instant;

public record RevisionRequestDto(
        Long revisionRequestId,
        Long assignmentId,
        Long studentId,
        Long sourceSubmissionId,
        Instant dueAt,
        String reason,
        Instant requestedAt,
        boolean fulfilled
) {

    public static RevisionRequestDto from(RevisionRequest entity, boolean fulfilled) {
        return new RevisionRequestDto(
                entity.getRevisionRequestId(),
                entity.getAssignmentId(),
                entity.getStudentId(),
                entity.getSourceSubmissionId(),
                entity.getDueAt(),
                entity.getReason(),
                entity.getRequestedAt(),
                fulfilled
        );
    }
}
