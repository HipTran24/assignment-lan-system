package com.lan.assignment.user.controller;

import com.lan.assignment.user.service.AdminUserService;
import com.lan.assignment.user.service.AdminUserService.AdminResetPasswordRequest;
import com.lan.assignment.user.service.AdminUserService.AdminUserSummaryDto;
import com.lan.assignment.user.service.AdminUserService.BulkImportStudentsRequest;
import com.lan.assignment.user.service.AdminUserService.BulkImportStudentsResponse;
import com.lan.assignment.user.service.AdminUserService.CreateUserRequest;
import com.lan.assignment.user.service.AdminUserService.CreateUserResponse;
import com.lan.assignment.user.service.AdminUserService.ResetPasswordResponse;
import com.lan.assignment.user.service.AdminUserService.UpdateUserStatusRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    public List<AdminUserSummaryDto> listUsers() {
        return adminUserService.listUsers();
    }

    @PostMapping
    public ResponseEntity<CreateUserResponse> createUser(
            @RequestBody CreateUserRequest body,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(adminUserService.createUser(body, request));
    }

    @PostMapping("/import-students")
    public BulkImportStudentsResponse importStudents(
            @RequestBody BulkImportStudentsRequest body,
            HttpServletRequest request
    ) {
        return adminUserService.importStudents(body, request);
    }

    @PostMapping(value = "/import-students-file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BulkImportStudentsResponse importStudentsFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "classId", required = false) Long classId,
            HttpServletRequest request
    ) {
        return adminUserService.importStudentsFromFile(file, classId, request);
    }

    @PatchMapping("/{userId}/status")
    public AdminUserSummaryDto updateStatus(
            @PathVariable("userId") Long userId,
            @RequestBody UpdateUserStatusRequest body,
            HttpServletRequest request
    ) {
        return adminUserService.updateUserStatus(userId, body, request);
    }

    @PostMapping("/{userId}/reset-password")
    public ResetPasswordResponse resetPassword(
            @PathVariable("userId") Long userId,
            @RequestBody(required = false) AdminResetPasswordRequest body,
            HttpServletRequest request
    ) {
        return adminUserService.resetPassword(userId, body, request);
    }
}
