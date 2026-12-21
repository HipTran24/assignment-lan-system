package com.lan.assignment.grading.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record UpsertGradeRequest(
        @NotNull(message = "Điểm số không được để trống.")
        @DecimalMin(value = "0.00", message = "Điểm số tối thiểu là 0.00.")
        @DecimalMax(value = "10.00", message = "Điểm số tối đa là 10.00.")
        BigDecimal score,

        @Size(max = 5000, message = "Nhận xét không được vượt quá 5000 ký tự.")
        String feedback
) {
}
