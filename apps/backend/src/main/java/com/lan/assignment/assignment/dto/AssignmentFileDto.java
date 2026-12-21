package com.lan.assignment.assignment.dto;

public record AssignmentFileDto(
        Long fileId,
        String originalName,
        long sizeBytes,
        String sha256,
        String downloadUrl
) {
}
