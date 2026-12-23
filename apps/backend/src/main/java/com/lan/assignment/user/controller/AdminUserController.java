package com.lan.assignment.user.controller;

import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.repository.UserRepository;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    public record AdminUserSummaryDto(
            Long userId,
            String username,
            String fullName,
            String role,
            String studentCode,
            String email,
            boolean active,
            boolean locked
    ) {
    }

    private final UserRepository userRepository;

    public AdminUserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public List<AdminUserSummaryDto> listUsers() {
        Instant now = Instant.now();
        List<User> all = userRepository.findAll(Sort.by(Sort.Direction.ASC, "userId"));
        return all.stream()
                .map(u -> {
                    boolean active = Boolean.TRUE.equals(u.getIsActive());
                    boolean tempLocked = u.getLockedUntil() != null && u.getLockedUntil().isAfter(now);
                    return new AdminUserSummaryDto(
                            u.getUserId(),
                            u.getUsername(),
                            u.getFullName(),
                            u.getRole().name(),
                            u.getStudentCode(),
                            u.getEmail(),
                            active,
                            !active || tempLocked
                    );
                })
                .toList();
    }
}
