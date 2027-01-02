package com.jobinsight.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.common.Result;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

import java.nio.charset.StandardCharsets;

/**
 * Spring Security + JWT 无状态安全配置：
 * - 未登录访客仅允许访问首屏品牌介绍所需的宏观概览、公告与注册登录接口；
 * - 岗位检索、企业名录、分析大屏、热力地图、AI 助手等详细业务功能均需注册登录后访问；
 * - 管理员(ROLE_ADMIN)、运营(ROLE_OPERATOR)、推广员(ROLE_PROMOTER)按职责分级授权。
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final ObjectMapper objectMapper;

    @Value("${springdoc.swagger-ui.enabled:true}")
    private boolean swaggerEnabled;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(rp -> rp.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; "
                                        + "script-src 'self' 'unsafe-inline' https://webapi.amap.com https://restapi.amap.com; "
                                        + "style-src 'self' 'unsafe-inline'; "
                                        + "img-src 'self' data: blob: https://*.autonavi.com https://server.arcgisonline.com https:; "
                                        + "font-src 'self' data:; "
                                        + "connect-src 'self' https://open.bigmodel.cn https://ipwho.is https://restapi.amap.com https://*.autonavi.com http://localhost:* http://127.0.0.1:*; "
                                        + "frame-ancestors 'none'; "
                                        + "base-uri 'self'"
                        ))
                        .permissionsPolicy(pp -> pp.policy("camera=(), microphone=(), geolocation=(self)"))
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) -> writeError(res, HttpServletResponse.SC_UNAUTHORIZED, 401, "未登录或认证凭证已失效，请先登录后使用"))
                        .accessDeniedHandler((req, res, e) -> writeError(res, HttpServletResponse.SC_FORBIDDEN, 403, "权限不足，禁止访问"))
                )
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(
                            "/api/v1/health",
                            "/actuator/health",
                            "/api/v1/auth/captcha",
                            "/api/v1/auth/login",
                            "/api/v1/auth/register",
                            "/api/v1/auth/password-reset/**",
                            "/api/v1/notices/public",
                            "/api/v1/music/tracks",
                            "/api/v1/music/tracks/*/play",
                            "/api/v1/music/ranking",
                            "/api/v1/music/files/**",
                            "/api/v1/community/files/**"
                    ).permitAll();
                    auth.requestMatchers(HttpMethod.GET, "/api/v1/tree-hole/**").permitAll();
                    auth.requestMatchers(HttpMethod.POST, "/api/v1/tree-hole/notes/*/react").permitAll();
                    if (swaggerEnabled) {
                        auth.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll();
                    }
                    auth.requestMatchers("/actuator/**").hasAnyRole("SUPER_ADMIN", "ADMIN")
                            .requestMatchers(HttpMethod.GET, "/api/v1/stats/overview", "/api/v1/stats/dashboard", "/api/v1/stats/company-showcase", "/api/v1/stats/ip-info").permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/v1/stats/visit").permitAll()
                            .requestMatchers("/api/v1/admin/users/**", "/api/v1/admin/audit-logs/**", "/api/v1/admin/configs/**", "/api/v1/admin/ai/**", "/api/v1/admin/monitor/**")
                            .hasAnyRole("SUPER_ADMIN", "ADMIN")
                            .requestMatchers("/api/v1/admin/sensitive-words/**", "/api/v1/admin/notices/**", "/api/v1/admin/music/**", "/api/v1/admin/tree-hole/**", "/api/v1/admin/interviews/**", "/api/v1/admin/campus-talks/**", "/api/v1/admin/feedbacks/**")
                            .hasAnyRole("OPERATOR", "ADMIN", "SUPER_ADMIN")
                            .requestMatchers("/api/v1/admin/jobs/**", "/api/v1/admin/sync/**", "/api/v1/admin/geo/**")
                            .hasAnyRole("PROMOTER", "OPERATOR", "ADMIN", "SUPER_ADMIN")
                            .requestMatchers("/api/v1/admin/**")
                            .hasAnyRole("PROMOTER", "OPERATOR", "ADMIN", "SUPER_ADMIN")
                            .anyRequest().authenticated();
                })
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private void writeError(HttpServletResponse response, int httpStatus, int code, String message) throws java.io.IOException {
        response.setStatus(httpStatus);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(Result.fail(code, message)));
    }
}
