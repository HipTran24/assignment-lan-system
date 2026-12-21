package com.lan.assignment.submission.dto;

import com.lan.assignment.grading.entity.Grade;
import com.lan.assignment.grading.entity.GradeStatus;
import com.lan.assignment.submission.entity.Submission;
import com.lan.assignment.submission.entity.SubmissionFile;

import java.time.Instant;
import java.util.List;

public record SubmissionDto(
        Long submissionId,
        Long assignmentId,
        Long studentId,
        int attemptNo,
        Instant submittedAt,
        Instant dueAtSnapshot,
        boolean isLate,
        boolean wasRevision,
        Long revisionRequestId,
        String clientRequestId,
        List<SubmissionFileDto> files,
        SubmissionGradeDto grade
) {

    public static SubmissionDto from(
            Submission submission,
            List<SubmissionFile> fileEntities,
            Grade gradeEntity,
            boolean includeDraftGrade
    ) {
        Instant submittedAt = submission.getSubmittedAt();
        Instant dueAtSnapshot = submission.getDueAtSnapshot();
        boolean isLate = submittedAt != null && dueAtSnapshot != null && submittedAt.isAfter(dueAtSnapshot);
        boolean wasRevision = submission.getRevisionRequestId() != null;

        List<SubmissionFileDto> fileDtos = (fileEntities == null)
                ? List.of()
                : fileEntities.stream().map(SubmissionFileDto::from).toList();

        SubmissionGradeDto gradeDto = null;
        if (gradeEntity != null) {
            if (includeDraftGrade || gradeEntity.getStatus() == GradeStatus.PUBLISHED) {
                gradeDto = SubmissionGradeDto.from(gradeEntity);
            }
        }

        return new SubmissionDto(
                submission.getSubmissionId(),
                submission.getAssignmentId(),
                submission.getStudentId(),
                submission.getAttemptNo() != null ? submission.getAttemptNo() : 1,
                submittedAt,
                dueAtSnapshot,
                isLate,
                wasRevision,
                submission.getRevisionRequestId(),
                submission.getClientRequestId(),
                fileDtos,
                gradeDto
        );
    }
}
