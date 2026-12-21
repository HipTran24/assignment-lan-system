package com.lan.assignment.submission.dto;

import java.util.List;

public record ClassStudentSubmissionRowDto(
        Long studentId,
        String studentCode,
        String fullName,
        String memberStatus,
        String submissionStatus,
        SubmissionDto latestSubmission,
        List<SubmissionDto> history
) {

    public static final String STATUS_SUBMITTED_ON_TIME = "SUBMITTED_ON_TIME";
    public static final String STATUS_SUBMITTED_LATE = "SUBMITTED_LATE";
    public static final String STATUS_NOT_SUBMITTED = "NOT_SUBMITTED";
}
