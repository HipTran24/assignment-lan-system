package com.lan.assignment.assignment.dto;

import jakarta.validation.constraints.NotNull;

public record LockAssignmentRequest(
        @NotNull(message = "Trạng thái khóa (locked) không được để trống")
        Boolean locked
) {
}
