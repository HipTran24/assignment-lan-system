package com.lan.assignment.assignment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public record CreateAssignmentRequest(
        @NotBlank(message = "Tiêu đề bài tập không được để trống")
        @Size(max = 200, message = "Tiêu đề bài tập không được vượt quá 200 ký tự")
        String title,

        @NotBlank(message = "Mô tả bài tập không được để trống")
        String description,

        @NotNull(message = "Hạn nộp (dueAt) không được để trống")
        Instant dueAt,

        Instant lateUntil,

        List<String> allowedExtensions
) {
}
