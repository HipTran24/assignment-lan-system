package com.lan.assignment.auth.service;

import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.dto.ChangePasswordRequest;
import com.lan.assignment.auth.dto.LoginRequest;
import com.lan.assignment.auth.dto.UserDto;
import com.lan.assignment.auth.security.AuthenticatedUser;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.auth.security.LoginRateLimiter;
import com.lan.assignment.auth.security.SessionInvalidationService;
import com.lan.assignment.common.error.ApiException;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Service
public class AuthService {

    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(5);

    private static final String TARGET_USER = "USER";
    private static final String FALLBACK_DUMMY_BCRYPT =
            "$2a$10$7EqJtq98hPqEX7fNZaFWoOHi6M1O8fF4eU6m8K1xY0w5p8G1r2K3a";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginRateLimiter loginRateLimiter;
    private final SessionInvalidationService sessionInvalidationService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final SecurityContextRepository securityContextRepository;
    private final Clock clock;
    private final String dummyPasswordHash;

    @Autowired
    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            LoginRateLimiter loginRateLimiter,
            SessionInvalidationService sessionInvalidationService,
            CurrentUserProvider currentUserProvider,
            AuditService auditService,
            SecurityContextRepository securityContextRepository
    ) {
        this(
                userRepository,
                passwordEncoder,
                loginRateLimiter,
                sessionInvalidationService,
                currentUserProvider,
                auditService,
                securityContextRepository,
                Clock.systemUTC()
        );
    }

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            LoginRateLimiter loginRateLimiter,
            SessionInvalidationService sessionInvalidationService,
            CurrentUserProvider currentUserProvider,
            AuditService auditService,
            Clock clock
    ) {
        this(
                userRepository,
                passwordEncoder,
                loginRateLimiter,
                sessionInvalidationService,
                currentUserProvider,
                auditService,
                new HttpSessionSecurityContextRepository(),
                clock
        );
    }

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            LoginRateLimiter loginRateLimiter,
            SessionInvalidationService sessionInvalidationService,
            CurrentUserProvider currentUserProvider,
            AuditService auditService,
            SecurityContextRepository securityContextRepository,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginRateLimiter = loginRateLimiter;
        this.sessionInvalidationService = sessionInvalidationService;
        this.currentUserProvider = currentUserProvider;
        this.auditService = auditService;
        this.securityContextRepository = securityContextRepository;
        this.clock = clock;
        String encodedDummy = passwordEncoder.encode("lan-timing-guard-dummy-secret");
        this.dummyPasswordHash = (encodedDummy != null && !encodedDummy.isBlank())
                ? encodedDummy
                : FALLBACK_DUMMY_BCRYPT;
    }

    @Transactional(noRollbackFor = ApiException.class)
    public UserDto login(
            LoginRequest loginRequest,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String normalizedUsername = loginRequest.username().trim();
        String clientIp = auditService.extractClientIp(request);

        loginRateLimiter.checkRateLimit(clientIp, normalizedUsername);

        Instant now = clock.instant();
        Optional<User> userOpt = userRepository.findByUsername(normalizedUsername);
        if (userOpt.isEmpty()) {
            passwordEncoder.matches(loginRequest.password(), dummyPasswordHash);
            auditService.log(
                    null,
                    AuditService.ACTION_LOGIN_FAIL,
                    TARGET_USER,
                    null,
                    clientIp,
                    "Đăng nhập thất bại: không tìm thấy username=" + normalizedUsername
            );
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "INVALID_CREDENTIALS",
                    "Tên đăng nhập hoặc mật khẩu không đúng."
            );
        }

        User user = userOpt.get();

        if (!Boolean.TRUE.equals(user.getIsActive())) {
            auditService.log(
                    user.getUserId(),
                    AuditService.ACTION_LOGIN_FAIL,
                    TARGET_USER,
                    user.getUserId(),
                    clientIp,
                    "Đăng nhập bị từ chối: tài khoản bị vô hiệu hóa"
            );
            throw new ApiException(
                    HttpStatus.FORBIDDEN,
                    "ACCOUNT_DISABLED",
                    "Tài khoản đã bị vô hiệu hóa. Vui lòng liên hệ quản trị viên."
            );
        }

        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            auditService.log(
                    user.getUserId(),
                    AuditService.ACTION_LOGIN_FAIL,
                    TARGET_USER,
                    user.getUserId(),
                    clientIp,
                    "Đăng nhập bị từ chối: tài khoản tạm khóa đến " + user.getLockedUntil()
            );
            throw new ApiException(
                    HttpStatus.LOCKED,
                    "ACCOUNT_LOCKED",
                    "Tài khoản tạm khóa đến " + user.getLockedUntil() + " do đăng nhập sai 5 lần liên tiếp."
            );
        }

        if (!passwordEncoder.matches(loginRequest.password(), user.getPasswordHash())) {
            handleFailedPasswordAttempt(user, now, clientIp);
        }

        boolean needsReset = user.getFailedLoginCount() == null
                || user.getFailedLoginCount() != 0
                || user.getLockedUntil() != null;
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        if (needsReset) {
            userRepository.save(user);
        }

        rotateSessionAndStoreAuthentication(user, request, response);

        auditService.log(
                user.getUserId(),
                AuditService.ACTION_LOGIN_OK,
                TARGET_USER,
                user.getUserId(),
                clientIp,
                "Đăng nhập thành công (" + user.getRole() + ")"
        );
        return UserDto.from(user);
    }

    public void logout(HttpServletRequest request) {
        Long actorId = currentUserProvider.findAuthenticatedUserId().orElse(null);
        HttpSession session = request.getSession(false);
        if (actorId == null && session != null) {
            Object attr = session.getAttribute(SessionInvalidationService.SESSION_USER_ID_ATTR);
            if (attr instanceof Long uid) {
                actorId = uid;
            }
        }

        String clientIp = auditService.extractClientIp(request);
        auditService.log(
                actorId,
                AuditService.ACTION_LOGOUT,
                TARGET_USER,
                actorId,
                clientIp,
                "Đăng xuất khỏi hệ thống"
        );

        if (session != null) {
            sessionInvalidationService.unregisterSession(session);
            try {
                session.invalidate();
            } catch (IllegalStateException ignored) {
                // Phien da bi huy
            }
        }
        SecurityContextHolder.clearContext();
    }

    @Transactional(readOnly = true)
    public UserDto getCurrentUserProfile() {
        User user = currentUserProvider.getCurrentUser();
        return UserDto.from(user);
    }

    @Transactional
    public UserDto changePassword(ChangePasswordRequest changeRequest, HttpServletRequest request) {
        User user = currentUserProvider.getCurrentUser();
        if (!passwordEncoder.matches(changeRequest.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_CURRENT_PASSWORD",
                    "Mật khẩu hiện tại không chính xác."
            );
        }

        user.setPasswordHash(passwordEncoder.encode(changeRequest.newPassword()));
        user.setMustChangePassword(Boolean.FALSE);
        userRepository.save(user);

        String clientIp = auditService.extractClientIp(request);
        auditService.log(
                user.getUserId(),
                AuditService.ACTION_PASSWORD_CHANGED,
                TARGET_USER,
                user.getUserId(),
                clientIp,
                "Người dùng đã đổi mật khẩu"
        );

        HttpSession currentSession = request.getSession(false);
        String currentSessionId = currentSession != null ? currentSession.getId() : null;
        sessionInvalidationService.invalidateUserSessions(user.getUserId(), currentSessionId);

        return UserDto.from(user);
    }

    private void handleFailedPasswordAttempt(User user, Instant now, String clientIp) {
        int previousFailures = (user.getFailedLoginCount() != null) ? user.getFailedLoginCount() : 0;
        if (user.getLockedUntil() != null && !user.getLockedUntil().isAfter(now)) {
            previousFailures = 0;
            user.setLockedUntil(null);
        }

        int currentFailures = previousFailures + 1;
        if (currentFailures >= MAX_FAILED_ATTEMPTS) {
            Instant unlockAt = now.plus(LOCK_DURATION);
            user.setFailedLoginCount(currentFailures);
            user.setLockedUntil(unlockAt);
            userRepository.save(user);

            sessionInvalidationService.invalidateAllUserSessions(user.getUserId());

            auditService.log(
                    user.getUserId(),
                    AuditService.ACTION_LOCK_USER,
                    TARGET_USER,
                    user.getUserId(),
                    clientIp,
                    "Khóa tạm 5 phút đến " + unlockAt + " do đăng nhập sai 5 lần liên tiếp"
            );
            throw new ApiException(
                    HttpStatus.LOCKED,
                    "ACCOUNT_LOCKED",
                    "Tài khoản tạm khóa đến " + unlockAt + " do đăng nhập sai 5 lần liên tiếp."
            );
        }

        user.setFailedLoginCount(currentFailures);
        userRepository.save(user);
        auditService.log(
                user.getUserId(),
                AuditService.ACTION_LOGIN_FAIL,
                TARGET_USER,
                user.getUserId(),
                clientIp,
                "Đăng nhập sai mật khẩu (lần " + currentFailures + "/" + MAX_FAILED_ATTEMPTS + ")"
        );
        throw new ApiException(
                HttpStatus.UNAUTHORIZED,
                "INVALID_CREDENTIALS",
                "Tên đăng nhập hoặc mật khẩu không đúng."
        );
    }

    private void rotateSessionAndStoreAuthentication(
            User user,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        HttpSession existingSession = request.getSession(false);
        if (existingSession != null) {
            sessionInvalidationService.unregisterSession(existingSession);
            try {
                existingSession.invalidate();
            } catch (IllegalStateException ignored) {
                // Phien cu da bi huy
            }
        }

        HttpSession newSession = request.getSession(true);
        AuthenticatedUser principal = AuthenticatedUser.from(user);
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        sessionInvalidationService.registerSession(user.getUserId(), newSession);
    }
}
