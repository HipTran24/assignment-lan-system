package com.lan.assignment.audit;

import com.lan.assignment.audit.controller.AdminAuditLogController;
import com.lan.assignment.audit.entity.AuditLog;
import com.lan.assignment.audit.repository.AuditLogRepository;
import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.AuthenticatedUser;
import com.lan.assignment.common.config.SecurityConfig;
import com.lan.assignment.common.error.GlobalExceptionHandler;
import com.lan.assignment.subject.controller.SubjectController;
import com.lan.assignment.subject.entity.Subject;
import com.lan.assignment.subject.repository.SubjectRepository;
import com.lan.assignment.subject.service.SubjectService;
import com.lan.assignment.user.entity.User;
import com.lan.assignment.user.entity.UserRole;
import com.lan.assignment.user.repository.UserRepository;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web/Security slice tests cho 2 API cua An (Giai doan 2 - A2-4):
 * - GET /api/v1/subjects (ADMIN, TEACHER)
 * - GET /api/v1/admin/logs (chi ADMIN, phan trang & loc theo action, from, to)
 */
@SpringJUnitWebConfig(SubjectAndAuditLogApiTest.TestConfig.class)
class SubjectAndAuditLogApiTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter springSecurityFilterChain;

    @Autowired
    private SubjectRepository subjectRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private UserRepository userRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        Mockito.reset(subjectRepository, auditLogRepository, userRepository);
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void listSubjectsShouldAllowAdminAndTeacherAndRejectStudentOrAnonymous() throws Exception {
        Subject s1 = new Subject("Lập trình Mạng máy tính");
        s1.setSubjectId(1L);
        Subject s2 = new Subject("Toán");
        s2.setSubjectId(2L);
        when(subjectRepository.findAllByOrderBySubjectNameAsc()).thenReturn(List.of(s1, s2));

        // 1. Chua dang nhap -> 401
        mockMvc.perform(get("/api/v1/subjects"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        // 2. ADMIN -> 200
        mockMvc.perform(get("/api/v1/subjects").session(sessionFor(1L, "admin", UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].subjectId").value(1))
                .andExpect(jsonPath("$[0].subjectName").value("Lập trình Mạng máy tính"))
                .andExpect(jsonPath("$[1].subjectId").value(2))
                .andExpect(jsonPath("$[1].subjectName").value("Toán"));

        // 3. TEACHER -> 200
        mockMvc.perform(get("/api/v1/subjects").session(sessionFor(2L, "gv.nguyen", UserRole.TEACHER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // 4. STUDENT -> 403
        mockMvc.perform(get("/api/v1/subjects").session(sessionFor(3L, "sv220001", UserRole.STUDENT)))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminLogsShouldAllowOnlyAdmin() throws Exception {
        when(auditLogRepository.searchLogs(isNull(), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        // Chua dang nhap -> 401
        mockMvc.perform(get("/api/v1/admin/logs"))
                .andExpect(status().isUnauthorized());

        // TEACHER -> 403
        mockMvc.perform(get("/api/v1/admin/logs").session(sessionFor(2L, "gv.nguyen", UserRole.TEACHER)))
                .andExpect(status().isForbidden());

        // STUDENT -> 403
        mockMvc.perform(get("/api/v1/admin/logs").session(sessionFor(3L, "sv220001", UserRole.STUDENT)))
                .andExpect(status().isForbidden());

        // ADMIN -> 200
        mockMvc.perform(get("/api/v1/admin/logs").session(sessionFor(1L, "admin", UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void adminLogsShouldSupportPaginationActionAndDateFilters() throws Exception {
        AuditLog entry = new AuditLog(3L, "SUBMIT", "SUBMISSION", 1002L, "192.168.1.42", "AttemptNo=2, files=2");
        entry.setLogId(10L);
        entry.setCreatedAt(Instant.parse("2026-12-21T08:15:24Z"));

        User student = new User("2380600016", "hash", "Nguyễn Tấn An", UserRole.STUDENT, "2380600016", null);
        student.setUserId(3L);
        when(userRepository.findAllById(any())).thenReturn(List.of(student));

        when(auditLogRepository.searchLogs(eq("SUBMIT"), any(Instant.class), any(Instant.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entry), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/admin/logs")
                        .param("page", "0")
                        .param("size", "10")
                        .param("action", " SUBMIT ")
                        .param("from", "2026-12-21")
                        .param("to", "2026-12-21")
                        .session(sessionFor(1L, "admin", UserRole.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].logId").value(10))
                .andExpect(jsonPath("$.content[0].actorId").value(3))
                .andExpect(jsonPath("$.content[0].actorUsername").value("2380600016"))
                .andExpect(jsonPath("$.content[0].actorRole").value("STUDENT"))
                .andExpect(jsonPath("$.content[0].action").value("SUBMIT"))
                .andExpect(jsonPath("$.content[0].targetType").value("SUBMISSION"))
                .andExpect(jsonPath("$.content[0].targetId").value(1002))
                .andExpect(jsonPath("$.content[0].targetRole").value("STUDENT"))
                .andExpect(jsonPath("$.content[0].ipAddress").value("192.168.1.42"))
                .andExpect(jsonPath("$.content[0].description").value("AttemptNo=2, files=2"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));

        ArgumentCaptor<Instant> fromCaptor = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> toCaptor = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(auditLogRepository).searchLogs(eq("SUBMIT"), fromCaptor.capture(), toCaptor.capture(), pageableCaptor.capture());

        assertThat(fromCaptor.getValue()).isEqualTo(Instant.parse("2026-12-21T00:00:00Z"));
        assertThat(toCaptor.getValue()).isEqualTo(Instant.parse("2026-12-21T23:59:59.999Z"));
        assertThat(pageableCaptor.getValue().getPageNumber()).isEqualTo(0);
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(10);
    }

    @Test
    void adminLogsShouldRejectInvalidPaginationOrDateParams() throws Exception {
        MockHttpSession adminSession = sessionFor(1L, "admin", UserRole.ADMIN);

        mockMvc.perform(get("/api/v1/admin/logs").param("page", "-1").session(adminSession))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGINATION"));

        mockMvc.perform(get("/api/v1/admin/logs").param("size", "101").session(adminSession))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PAGINATION"));

        mockMvc.perform(get("/api/v1/admin/logs")
                        .param("from", "2026-12-22T00:00:00Z")
                        .param("to", "2026-12-21T00:00:00Z")
                        .session(adminSession))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));

        mockMvc.perform(get("/api/v1/admin/logs")
                        .param("from", "sai-dinh-dang")
                        .session(adminSession))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DATE_FORMAT"));
    }

    private static MockHttpSession sessionFor(Long userId, String username, UserRole role) {
        AuthenticatedUser principal = new AuthenticatedUser(userId, username, username, role, false);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContext context = new SecurityContextImpl(auth);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return session;
    }

    @Configuration
    @EnableWebMvc
    @Import(SecurityConfig.class)
    static class TestConfig {

        @Bean
        SubjectRepository subjectRepository() {
            return Mockito.mock(SubjectRepository.class);
        }

        @Bean
        AuditLogRepository auditLogRepository() {
            return Mockito.mock(AuditLogRepository.class);
        }

        @Bean
        UserRepository userRepository() {
            return Mockito.mock(UserRepository.class);
        }

        @Bean
        SubjectService subjectService(SubjectRepository subjectRepository) {
            return new SubjectService(subjectRepository);
        }

        @Bean
        AuditService auditService(AuditLogRepository auditLogRepository, UserRepository userRepository) {
            return new AuditService(auditLogRepository, userRepository);
        }

        @Bean
        SubjectController subjectController(SubjectService subjectService) {
            return new SubjectController(subjectService);
        }

        @Bean
        AdminAuditLogController adminAuditLogController(AuditService auditService) {
            return new AdminAuditLogController(auditService);
        }

        @Bean
        GlobalExceptionHandler globalExceptionHandler() {
            return new GlobalExceptionHandler();
        }
    }
}
