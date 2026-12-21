package com.lan.assignment.classroom.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record JoinClassRequest(
        @NotBlank(message = "Mã tham gia lớp (joinCode) không được để trống")
        @Size(max = 16, message = "Mã tham gia lớp không hợp lệ")
        String joinCode
) {
}
