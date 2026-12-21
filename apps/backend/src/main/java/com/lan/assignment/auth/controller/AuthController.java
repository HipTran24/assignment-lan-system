package com.lan.assignment.auth.controller;

import com.lan.assignment.auth.dto.ChangePasswordRequest;
import com.lan.assignment.auth.dto.LoginRequest;
import com.lan.assignment.auth.dto.UserDto;
import com.lan.assignment.auth.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public UserDto login(
            @Valid @RequestBody LoginRequest loginRequest,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        touchCsrfToken(request);
        return authService.login(loginRequest, request, response);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        authService.logout(request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public UserDto me(HttpServletRequest request) {
        touchCsrfToken(request);
        return authService.getCurrentUserProfile();
    }

    @PostMapping("/change-password")
    public UserDto changePassword(
            @Valid @RequestBody ChangePasswordRequest changePasswordRequest,
            HttpServletRequest request
    ) {
        return authService.changePassword(changePasswordRequest, request);
    }

    private static void touchCsrfToken(HttpServletRequest request) {
        Object attr = request.getAttribute(CsrfToken.class.getName());
        if (attr instanceof CsrfToken csrfToken) {
            csrfToken.getToken();
        }
    }
}
