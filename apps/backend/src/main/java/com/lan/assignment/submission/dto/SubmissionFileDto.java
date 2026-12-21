package com.lan.assignment.submission.dto;

import com.lan.assignment.submission.entity.SubmissionFile;

public record SubmissionFileDto(
        Long fileId,
        String originalName,
        long sizeBytes,
        String sha256,
        String downloadUrl
) {

    public static SubmissionFileDto from(SubmissionFile file) {
        Long id = file.getSubmissionFileId();
        String url = (id != null) ? ("/api/v1/submission-files/" + id + "/download") : null;
        return new SubmissionFileDto(
                id,
                file.getOriginalName(),
                file.getSizeBytes() != null ? file.getSizeBytes() : 0L,
                file.getSha256(),
                url
        );
    }
}
