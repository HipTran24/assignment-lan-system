package com.lan.assignment.auth;

import com.lan.assignment.audit.entity.AuditLog;
import com.lan.assignment.audit.repository.AuditLogRepository;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.controller.AuthController;
import com.lan.assignment.auth.security.CurrentUserProvider;
import com.lan.assignment.auth.security.LoginRateLimiter;
import com.lan.assignment.auth.security.SessionInvalidationService;
import com.lan.assignment.common.config.SecurityConfig;
import com.lan.assignment.common.error.GlobalExceptionHandler;
import com.lan.assignment.common.network.TimeController;
import com.lan.assignment.auth.service.AuthService;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Unit & Web/Security slice tests cho H1-4 (Session Auth, BCrypt cost 10, CSRF,
 * 5-lan-sai khoa 5 phut 423 Locked, Rate Limiter 429, Session Invalidation, AuditLogs).
 * Chay hoan toan tren Mockito + MockMvc, khong can MySQL dang chay.
 */
@SpringJUnitWebConfig(AuthServiceAndSecurityTest.TestWebSecurityConfig.class)
class AuthServiceAndSecurityTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-21T08:00:00Z");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter springSecurityFilterChain;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginRateLimiter loginRateLimiter;

    @Autowired
    private SessionInvalidationService sessionInvalidationService;

    @Autowired
    private MutableClock mutableClock;

    private MockMvc mockMvc;
    private final Map<Long, User> usersById = new ConcurrentHashMap<>();
    private final Map<String, User> usersByUsername = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        Mockito.reset(userRepository, auditLogRepository);
        usersById.clear();
        usersByUsername.clear();
        loginRateLimiter.clear();
        mutableClock.setInstant(BASE_TIME);

        when(auditLogRepository.save(any(AuditLog.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User saved = inv.getArgument(0);
            if (saved.getUserId() != null) {
                usersById.put(saved.getUserId(), saved);
            }
            if (saved.getUsername() != null) {
                usersByUsername.put(saved.getUsername(), saved);
            }
            return saved;
        });
        when(userRepository.findByUsername(any(String.class)))
                .thenAnswer(inv -> Optional.ofNullable(usersByUsername.get(inv.<String>getArgument(0))));
        when(userRepository.findById(any(Long.class)))
                .thenAnswer(inv -> Optional.ofNullable(usersById.get(inv.<Long>getArgument(0))));

        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void tc01_loginSuccessForAdminTeacherStudent_andSecurityHeadersAndMeEndpoint() throws Exception {
        registerUser(1L, "admin", "Admin@123", "Quản trị hệ thống", UserRole.ADMIN, null, "admin@lan.local", false);
        registerUser(2L, "gv.nguyen", "Teacher@123", "ThS. Nguyễn Minh Quang", UserRole.TEACHER, null, "quang@lan.local", false);
        registerUser(3L, "sv220001", "Student@123", "Trần Thanh Hiệp", UserRole.STUDENT, "220001", "hiep.220001@example.edu.vn", true);

        // 1. ADMIN login + kiem tra /api/v1/admin/ping duoc phep 200 OK
        MvcResult adminLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("192.168.1.11");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin@123\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("Content-Security-Policy"))
                .andExpect(jsonPath("$.userId").value(1))
                .andExpect(jsonPath("$.username").value("admin"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.mustChangePassword").value(false))
                .andReturn();

        MockHttpSession adminSession = (MockHttpSession) adminLogin.getRequest().getSession(false);
        assertThat(adminSession).isNotNull();
        assertThat(extractCsrfCookie(adminLogin).getValue()).isNotBlank();

        mockMvc.perform(get("/api/v1/admin/ping").session(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));

        // 2. TEACHER login
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("192.168.1.12");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"gv.nguyen\",\"password\":\"Teacher@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(2))
                .andExpect(jsonPath("$.role").value("TEACHER"));

        // 3. STUDENT login voi mustChangePassword = true & kiem tra GET /api/v1/auth/me
        MvcResult studentLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("192.168.1.13");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220001\",\"password\":\"Student@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(3))
                .andExpect(jsonPath("$.username").value("sv220001"))
                .andExpect(jsonPath("$.fullName").value("Trần Thanh Hiệp"))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.studentCode").value("220001"))
                .andExpect(jsonPath("$.mustChangePassword").value(true))
                .andReturn();

        MockHttpSession studentSession = (MockHttpSession) studentLogin.getRequest().getSession(false);
        assertThat(studentSession).isNotNull();

        mockMvc.perform(get("/api/v1/auth/me").session(studentSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(3))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.mustChangePassword").value(true));
    }

    @Test
    void tc01_sessionFixationProtection_invalidatesOldSessionAndRotatesIdOnLogin() throws Exception {
        registerUser(10L, "sv220010", "Pass@123", "Nguyễn Văn A", UserRole.STUDENT, "220010", null, false);

        MockHttpSession attackerPreSession = new MockHttpSession();
        String oldSessionId = attackerPreSession.getId();

        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .session(attackerPreSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220010\",\"password\":\"Pass@123\"}"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(attackerPreSession.isInvalid()).isTrue();
        MockHttpSession newSession = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(newSession).isNotNull();
        assertThat(newSession.getId()).isNotEqualTo(oldSessionId);
    }

    @Test
    void tc02_fiveConsecutiveWrongPasswords_locksAccountForFiveMinutesWith423_andUnlocksAfterExpiry() throws Exception {
        User student = registerUser(
                3L,
                "sv220001",
                "Correct@123",
                "Trần Thanh Hiệp",
                UserRole.STUDENT,
                "220001",
                "hiep@example.edu.vn",
                false
        );

        // Lan 1..4 sai mat khau -> 401 INVALID_CREDENTIALS
        for (int attempt = 1; attempt <= 4; attempt++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr("192.168.1.42");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"sv220001\",\"password\":\"WrongPass\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
            assertThat(student.getFailedLoginCount()).isEqualTo(attempt);
            assertThat(student.getLockedUntil()).isNull();
        }

        // Lan 5 sai mat khau -> 423 Locked (khoa 5 phut) + ghi AuditLog LOCK_USER
        Instant expectedUnlockAt = BASE_TIME.plus(Duration.ofMinutes(5));
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("192.168.1.42");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220001\",\"password\":\"WrongPass\"}"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.status").value(423))
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andExpect(jsonPath("$.detail").value(
                        "Tài khoản tạm khóa đến " + expectedUnlockAt + " do đăng nhập sai 5 lần liên tiếp."
                ));

        assertThat(student.getLockedUntil()).isEqualTo(expectedUnlockAt);

        // Dang trong thoi gian khoa (sau 2 phut), nhap DUNG mat khau van bi tu choi 423 Locked
        mutableClock.advance(Duration.ofMinutes(2));
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("192.168.1.42");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220001\",\"password\":\"Correct@123\"}"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

        // Sau 5 phut (+1 giay), khoa het han -> dang nhap dung mat khau thanh cong 200 OK va reset dem loi
        mutableClock.setInstant(expectedUnlockAt.plusSeconds(1));
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("192.168.1.42");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220001\",\"password\":\"Correct@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("sv220001"));

        assertThat(student.getFailedLoginCount()).isZero();
        assertThat(student.getLockedUntil()).isNull();

        ArgumentCaptor<AuditLog> logCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository, atLeastOnce()).save(logCaptor.capture());
        List<String> recordedActions = logCaptor.getAllValues().stream().map(AuditLog::getAction).toList();
        assertThat(recordedActions).contains(
                AuditService.ACTION_LOGIN_FAIL,
                AuditService.ACTION_LOCK_USER,
                AuditService.ACTION_LOGIN_OK
        );
    }

    @Test
    void loginRateLimiter_enforces10PerMinutePerUsername_and20PerMinutePerIp() throws Exception {
        // 1. Gioi han 10 requests/phut/username (tu cac IP khac nhau)
        for (int i = 1; i <= 10; i++) {
            final String ip = "192.168.1." + (50 + i);
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(ip);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"unknown_target\",\"password\":\"Pass123\"}"))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("192.168.1.99");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"UNKNOWN_TARGET\",\"password\":\"Pass123\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));

        // 2. Gioi han 20 requests/phut/IP (thu tren 20 username khac nhau tu cung 1 IP)
        String floodIp = "192.168.1.200";
        for (int i = 1; i <= 20; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(floodIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"user_ip_test_" + i + "\",\"password\":\"Pass123\"}"))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(floodIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"user_ip_test_21\",\"password\":\"Pass123\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));

        // Sau 61 giay cua so truot het han -> cho phep request moi
        mutableClock.advance(Duration.ofSeconds(61));
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(floodIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"user_ip_test_21\",\"password\":\"Pass123\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void changePassword_invalidatesOtherSessionsImmediately_andClearsMustChangePassword() throws Exception {
        User student = registerUser(
                5L,
                "sv220005",
                "TempPass@123",
                "Lê Thị Tiên",
                UserRole.STUDENT,
                "220005",
                "tien@example.edu.vn",
                true
        );

        // Dang nhap tren 2 trinh duyet (sessionA va sessionB)
        MvcResult loginA = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220005\",\"password\":\"TempPass@123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession sessionA = (MockHttpSession) loginA.getRequest().getSession(false);
        Cookie csrfA = extractCsrfCookie(loginA);

        MvcResult loginB = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220005\",\"password\":\"TempPass@123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession sessionB = (MockHttpSession) loginB.getRequest().getSession(false);

        assertThat(sessionInvalidationService.getActiveSessionCount(5L)).isEqualTo(2);

        // Sai mat khau hien tai -> 400 INVALID_CURRENT_PASSWORD
        mockMvc.perform(post("/api/v1/auth/change-password")
                        .session(sessionA)
                        .cookie(csrfA)
                        .header("X-XSRF-TOKEN", csrfA.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"WrongCurrent\",\"newPassword\":\"NewStrong@456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));

        // Doi mat khau hop le tren sessionA -> 200 OK, mustChangePassword = false, huy ngay sessionB
        mockMvc.perform(post("/api/v1/auth/change-password")
                        .session(sessionA)
                        .cookie(csrfA)
                        .header("X-XSRF-TOKEN", csrfA.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"TempPass@123\",\"newPassword\":\"NewStrong@456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(false));

        assertThat(passwordEncoder.matches("NewStrong@456", student.getPasswordHash())).isTrue();
        assertThat(sessionB.isInvalid()).isTrue();
        assertThat(sessionA.isInvalid()).isFalse();
        assertThat(sessionInvalidationService.getActiveSessionCount(5L)).isEqualTo(1);

        // sessionB truy cap /me ngay lap tuc bi tu choi 401 Unauthorized ProblemDetail
        mockMvc.perform(get("/api/v1/auth/me").session(sessionB))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        // sessionA van hoat dong binh thuong
        mockMvc.perform(get("/api/v1/auth/me").session(sessionA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(false));

        // Gia lap ADMIN khoa/reset tai khoan -> huy not sessionA
        sessionInvalidationService.invalidateAllUserSessions(5L);
        assertThat(sessionA.isInvalid()).isTrue();
        mockMvc.perform(get("/api/v1/auth/me").session(sessionA))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void csrfRbacAndLogoutEnforcement_rejectsMissingCsrfAndForbiddenRoleWithProblemDetailAndAuditLog() throws Exception {
        User student = registerUser(
                8L,
                "sv220008",
                "Student@123",
                "Phạm Quốc Bảo",
                UserRole.STUDENT,
                "220008",
                null,
                false
        );

        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220008\",\"password\":\"Student@123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        Cookie csrfCookie = extractCsrfCookie(loginResult);

        // 1. Goi POST /api/v1/auth/logout KHONG co header X-XSRF-TOKEN -> 403 INVALID_CSRF_TOKEN
        mockMvc.perform(post("/api/v1/auth/logout")
                        .session(session)
                        .cookie(csrfCookie))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("INVALID_CSRF_TOKEN"));

        // 2. Goi POST /api/v1/auth/logout voi header X-XSRF-TOKEN SAI -> 403 INVALID_CSRF_TOKEN
        mockMvc.perform(post("/api/v1/auth/logout")
                        .session(session)
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", "forged-token-value"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_CSRF_TOKEN"));

        // 3. STUDENT truy cap endpoint ADMIN -> 403 ACCESS_DENIED + ghi AuditLog ACCESS_DENIED
        mockMvc.perform(get("/api/v1/admin/ping").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // 4. Logout hop le kem X-XSRF-TOKEN -> 204 No Content va huy session
        mockMvc.perform(post("/api/v1/auth/logout")
                        .session(session)
                        .cookie(csrfCookie)
                        .header("X-XSRF-TOKEN", csrfCookie.getValue()))
                .andExpect(status().isNoContent());

        assertThat(session.isInvalid()).isTrue();

        // 5. Truy cap sau logout hoac khi tai khoan bi vo hieu hoa -> 401/403
        mockMvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        student.setIsActive(Boolean.FALSE);
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"sv220008\",\"password\":\"Student@123\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        ArgumentCaptor<AuditLog> logCaptor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository, atLeastOnce()).save(logCaptor.capture());
        List<String> actions = logCaptor.getAllValues().stream().map(AuditLog::getAction).toList();
        assertThat(actions).contains(AuditService.ACTION_ACCESS_DENIED, AuditService.ACTION_LOGOUT);
    }

    private User registerUser(
            Long userId,
            String username,
            String rawPassword,
            String fullName,
            UserRole role,
            String studentCode,
            String email,
            boolean mustChangePassword
    ) {
        User user = new User(
                username,
                passwordEncoder.encode(rawPassword),
                fullName,
                role,
                studentCode,
                email
        );
        user.setUserId(userId);
        user.setIsActive(Boolean.TRUE);
        user.setMustChangePassword(mustChangePassword);
        user.setFailedLoginCount(0);
        usersById.put(userId, user);
        usersByUsername.put(username, user);
        return user;
    }

    private static Cookie extractCsrfCookie(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        if (cookie != null && cookie.getValue() != null && !cookie.getValue().isBlank()) {
            return cookie;
        }
        for (String setCookie : result.getResponse().getHeaders("Set-Cookie")) {
            if (setCookie.startsWith("XSRF-TOKEN=")) {
                String value = setCookie.substring("XSRF-TOKEN=".length()).split(";", 2)[0];
                return new Cookie("XSRF-TOKEN", value);
            }
        }
        throw new AssertionError("Expected XSRF-TOKEN cookie to be issued in response");
    }

    @Configuration
    @EnableWebMvc
    @Import({
            SecurityConfig.class,
            AuthController.class,
            GlobalExceptionHandler.class,
            TimeController.class,
            SessionInvalidationService.class,
            CurrentUserProvider.class,
            AuditService.class,
            TestAdminPingController.class
    })
    static class TestWebSecurityConfig {

        @Bean
        MutableClock mutableClock() {
            return new MutableClock(BASE_TIME, ZoneOffset.UTC);
        }

        @Bean
        UserRepository userRepository() {
            return Mockito.mock(UserRepository.class);
        }

        @Bean
        AuditLogRepository auditLogRepository() {
            return Mockito.mock(AuditLogRepository.class);
        }

        @Bean
        LoginRateLimiter loginRateLimiter(MutableClock mutableClock) {
            return new LoginRateLimiter(mutableClock);
        }

        @Bean
        AuthService authService(
                UserRepository userRepository,
                PasswordEncoder passwordEncoder,
                LoginRateLimiter loginRateLimiter,
                SessionInvalidationService sessionInvalidationService,
                CurrentUserProvider currentUserProvider,
                AuditService auditService,
                SecurityContextRepository securityContextRepository,
                MutableClock mutableClock
        ) {
            return new AuthService(
                    userRepository,
                    passwordEncoder,
                    loginRateLimiter,
                    sessionInvalidationService,
                    currentUserProvider,
                    auditService,
                    securityContextRepository,
                    mutableClock
            );
        }
    }

    @RestController
    static class TestAdminPingController {

        @GetMapping("/api/v1/admin/ping")
        public Map<String, String> adminPing() {
            return Map.of("status", "ok");
        }
    }

    static final class MutableClock extends Clock {

        private Instant currentInstant;
        private final ZoneId zone;

        MutableClock(Instant initialInstant, ZoneId zone) {
            this.currentInstant = initialInstant;
            this.zone = zone;
        }

        void setInstant(Instant instant) {
            this.currentInstant = instant;
        }

        void advance(Duration duration) {
            this.currentInstant = this.currentInstant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(currentInstant, zone);
        }

        @Override
        public Instant instant() {
            return currentInstant;
        }
    }
}
