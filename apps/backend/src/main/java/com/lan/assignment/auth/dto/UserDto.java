package com.lan.assignment.auth.dto;

import com.lan.assignment.user.entity.User;

public record UserDto(
        Long userId,
        String username,
        String fullName,
        String role,
        String studentCode,
        String email,
        boolean mustChangePassword
) {

    public static UserDto from(User user) {
        return new UserDto(
                user.getUserId(),
                user.getUsername(),
                user.getFullName(),
                user.getRole() != null ? user.getRole().name() : null,
                user.getStudentCode(),
                user.getEmail(),
                Boolean.TRUE.equals(user.getMustChangePassword())
        );
    }
}
