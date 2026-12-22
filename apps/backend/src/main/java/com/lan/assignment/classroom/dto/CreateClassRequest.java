package com.lan.assignment.classroom.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateClassRequest(
        @NotBlank(message = "Tên lớp học không được để trống")
        @Size(max = 150, message = "Tên lớp học không được vượt quá 150 ký tự")
        String className,

        Long subjectId,

        @Size(max = 100, message = "Tên môn học mới không được vượt quá 100 ký tự")
        String newSubjectName,

        String description
) {
}
