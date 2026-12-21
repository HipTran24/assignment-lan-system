package com.lan.assignment.user.repository;

import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    Optional<User> findByStudentCode(String studentCode);

    boolean existsByUsername(String username);

    long countByRoleAndIsActiveTrue(UserRole role);
}
