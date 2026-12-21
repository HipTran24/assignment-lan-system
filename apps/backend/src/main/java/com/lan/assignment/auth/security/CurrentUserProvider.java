package com.lan.assignment.auth.security;

import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

/**
 * Helper cung cap thong tin nguoi dung dang xac thuc cho toan bo cac service (Phase 1 & 2).
 * Dam bao tai khoan van con hoat dong (isActive == true); neu bi khoa se huy phien ngay va nem 401.
 */
@Component
public class CurrentUserProvider {

    private final UserRepository userRepository;
    private final SessionInvalidationService sessionInvalidationService;

    public CurrentUserProvider(
            UserRepository userRepository,
            SessionInvalidationService sessionInvalidationService
    ) {
        this.userRepository = userRepository;
        this.sessionInvalidationService = sessionInvalidationService;
    }

    public User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw unauthorized("Vui lòng đăng nhập để tiếp tục.");
        }

        Object principal = authentication.getPrincipal();
        Optional<User> userOpt = resolveUser(principal);
        if (userOpt.isEmpty()) {
            invalidateCurrentSessionIfPresent();
            throw unauthorized("Phiên đăng nhập không hợp lệ.");
        }

        User user = userOpt.get();
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            invalidateCurrentSessionIfPresent();
            throw unauthorized("Tài khoản đã bị vô hiệu hóa.");
        }
        return user;
    }

    public Long getCurrentUserId() {
        return getCurrentUser().getUserId();
    }

    public UserRole getCurrentRole() {
        return getCurrentUser().getRole();
    }

    public Optional<AuthenticatedUser> findAuthenticatedPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        if (authentication.getPrincipal() instanceof AuthenticatedUser authenticatedUser) {
            return Optional.of(authenticatedUser);
        }
        return Optional.empty();
    }

    public Optional<Long> findAuthenticatedUserId() {
        return findAuthenticatedPrincipal().map(AuthenticatedUser::getUserId);
    }

    private Optional<User> resolveUser(Object principal) {
        if (principal instanceof AuthenticatedUser authUser) {
            if (authUser.getUserId() != null) {
                return userRepository.findById(authUser.getUserId());
            }
            return userRepository.findByUsername(authUser.getUsername());
        }
        if (principal instanceof UserDetails userDetails) {
            return userRepository.findByUsername(userDetails.getUsername());
        }
        if (principal instanceof String username && !"anonymousUser".equals(username)) {
            return userRepository.findByUsername(username);
        }
        return Optional.empty();
    }

    private void invalidateCurrentSessionIfPresent() {
        SecurityContextHolder.clearContext();
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            HttpServletRequest request = servletAttrs.getRequest();
            HttpSession session = request.getSession(false);
            if (session != null) {
                sessionInvalidationService.unregisterSession(session);
                try {
                    session.invalidate();
                } catch (IllegalStateException ignored) {
                    // Phien da bi huy
                }
            }
        }
    }

    private static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", message);
    }
}
