package com.lan.assignment.submission.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateRevisionRequestDto(
        @NotNull(message = "Thời hạn nộp lại (dueAt) không được để trống")
        Instant dueAt,

        @NotBlank(message = "Lý do yêu cầu nộp lại không được để trống")
        @Size(max = 2000, message = "Lý do yêu cầu nộp lại tối đa 2000 ký tự")
        String reason,

        Long sourceSubmissionId
) {
}
