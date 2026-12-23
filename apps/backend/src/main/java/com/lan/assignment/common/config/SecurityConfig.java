package com.lan.assignment.common.config;

import com.lan.assignment.audit.service.AuditService;
import com.lan.assignment.auth.security.AuthenticatedUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Cau hinh bao mat LAN:
 * - Server-side HttpSession (LANSUBMIT_SESSION, HttpOnly, SameSite=Lax, khong Secure tren HTTP LAN)
 * - BCrypt cost 10
 * - SPA-compatible CSRF (cookie XSRF-TOKEN + header X-XSRF-TOKEN)
 * - JSON RFC 7807 ProblemDetail cho 401/403 (khong redirect sang trang HTML login)
 * - Offline CSP va security headers
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final String OFFLINE_CSP =
            "default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; script-src 'self'; connect-src 'self'; frame-src 'self' blob:; object-src 'self' blob:; frame-ancestors 'self'";

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public CookieCsrfTokenRepository csrfTokenRepository() {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookiePath("/");
        repository.setCookieCustomizer(cookie -> cookie.sameSite("Lax"));
        return repository;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            SecurityContextRepository securityContextRepository,
            CookieCsrfTokenRepository csrfTokenRepository,
            AuditService auditService
    ) throws Exception {
        CsrfTokenRequestAttributeHandler csrfRequestHandler = new CsrfTokenRequestAttributeHandler();

        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(csrfRequestHandler)
                        .ignoringRequestMatchers("/api/v1/auth/login")
                )
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
                .securityContext(sc -> sc.securityContextRepository(securityContextRepository))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> writeProblemDetail(
                                response,
                                HttpStatus.UNAUTHORIZED,
                                "UNAUTHORIZED",
                                "Phiên đăng nhập hết hạn hoặc chưa xác thực. Vui lòng đăng nhập.",
                                request.getRequestURI()
                        ))
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            Long actorId = resolveCurrentActorId();
                            boolean isCsrfError = accessDeniedException instanceof CsrfException;
                            String code = isCsrfError ? "INVALID_CSRF_TOKEN" : "ACCESS_DENIED";
                            String detail = isCsrfError
                                    ? "Thiếu hoặc sai mã chống giả mạo yêu cầu (X-XSRF-TOKEN)."
                                    : "Bạn không có quyền thực hiện thao tác này.";
                            try {
                                auditService.logAccessDenied(
                                        actorId,
                                        "ENDPOINT",
                                        null,
                                        request,
                                        (isCsrfError ? "CSRF bị từ chối: " : "Truy cập trái phép: ")
                                                + request.getMethod() + " " + request.getRequestURI()
                                );
                            } catch (Exception ignored) {
                                // Dam bao luon tra ve 403 ProblemDetail ngay ca khi khong ghi duoc DB
                            }
                            writeProblemDetail(
                                    response,
                                    HttpStatus.FORBIDDEN,
                                    code,
                                    detail,
                                    request.getRequestURI()
                            );
                        })
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/",
                                "/index.html",
                                "/assets/**",
                                "/api/v1/time",
                                "/api/v1/auth/login"
                        ).permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/**").authenticated()
                        .anyRequest().permitAll()
                )
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::disable)
                        .addHeaderWriter((request, response) -> {
                            if (!response.containsHeader("X-Frame-Options")) {
                                boolean inlinePreview = isSafeInlinePreviewRequest(request);
                                response.setHeader("X-Frame-Options", inlinePreview ? "SAMEORIGIN" : "DENY");
                            }
                        })
                        .contentSecurityPolicy(csp -> csp.policyDirectives(OFFLINE_CSP))
                );
        return http.build();
    }

    private static boolean isSafeInlinePreviewRequest(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String method = request.getMethod();
        if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            return false;
        }
        String inlineParam = request.getParameter("inline");
        if (!"true".equalsIgnoreCase(inlineParam) && !"1".equalsIgnoreCase(inlineParam)) {
            return false;
        }
        String uri = request.getRequestURI();
        return uri != null && uri.startsWith("/api/v1/assignment-files/") && uri.endsWith("/download");
    }

    private static Long resolveCurrentActorId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser authUser) {
            return authUser.getUserId();
        }
        return null;
    }

    private static void writeProblemDetail(
            HttpServletResponse response,
            HttpStatus status,
            String code,
            String detail,
            String instance
    ) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        String json = "{"
                + "\"type\":\"about:blank\","
                + "\"title\":\"" + escapeJson(status.getReasonPhrase()) + "\","
                + "\"status\":" + status.value() + ","
                + "\"detail\":\"" + escapeJson(detail) + "\","
                + "\"instance\":\"" + escapeJson(instance != null ? instance : "") + "\","
                + "\"code\":\"" + escapeJson(code) + "\","
                + "\"timestamp\":\"" + Instant.now() + "\""
                + "}";
        response.getWriter().write(json);
        response.getWriter().flush();
    }

    private static String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    /**
     * Kich hoat DeferredCsrfToken de cookie XSRF-TOKEN luon duoc phat hanh cho SPA/Axios.
     */
    private static final class CsrfCookieFilter extends OncePerRequestFilter {

        @Override
        protected void doFilterInternal(
                HttpServletRequest request,
                HttpServletResponse response,
                FilterChain filterChain
        ) throws ServletException, IOException {
            Object attr = request.getAttribute(CsrfToken.class.getName());
            if (attr instanceof CsrfToken csrfToken) {
                csrfToken.getToken();
            }
            filterChain.doFilter(request, response);
        }
    }
}
