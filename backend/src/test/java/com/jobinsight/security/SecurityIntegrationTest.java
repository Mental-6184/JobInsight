package com.jobinsight.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.controller.AdminController;
import com.jobinsight.controller.MonitorController;
import com.jobinsight.controller.StatsController;
import com.jobinsight.dto.LoginRequest;
import com.jobinsight.entity.SubscriptionRule;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.SubscriptionRuleMapper;
import com.jobinsight.service.AdminAiService;
import com.jobinsight.service.AdminService;
import com.jobinsight.service.AuditLogService;
import com.jobinsight.service.AuthService;
import com.jobinsight.service.GeoService;
import com.jobinsight.service.JobService;
import com.jobinsight.service.SecurityTelemetryService;
import com.jobinsight.service.StatsService;
import com.jobinsight.service.SubscriptionService;
import com.jobinsight.service.SystemMonitorService;
import com.jobinsight.service.TrafficMetricsService;
import com.jobinsight.service.etl.JobImportService;
import com.jobinsight.service.etl.UrlContentExtractorService;
import com.jobinsight.vo.SecurityTelemetryVO;
import com.jobinsight.vo.StatsOverviewVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 无需外部 MySQL/Redis、无 ByteBuddy 代理依赖（兼容 JDK 17/21/25）的安全与鉴权集成测试：
 * - 401 未认证拦截 / 公开接口放行
 * - 403 RBAC 垂直越权矩阵（USER / OPERATOR / ADMIN）
 * - JWT 黑名单吊销拦截
 * - 安全响应头（CSP / nosniff / X-Frame-Options / X-Request-Id）
 * - 水平越权 IDOR、Excel 伪造头拦截、Redis 登录锁定与生产密钥 Fail-Fast
 */
@WebMvcTest
@ContextConfiguration(classes = {
        StatsController.class,
        AdminController.class,
        MonitorController.class,
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        TraceIdFilter.class,
        JwtUtil.class,
        SecurityIntegrationTest.StubConfig.class
})
@TestPropertySource(properties = {
        "jobinsight.jwt.secret=unit-test-jwt-secret-key-must-be-at-least-32-bytes-long-2026",
        "springdoc.swagger-ui.enabled=false"
})
class SecurityIntegrationTest {

    static class InMemoryStringRedisTemplate extends StringRedisTemplate {
        final Set<String> blacklist = ConcurrentHashMap.newKeySet();
        final Map<String, String> kv = new ConcurrentHashMap<>();

        @Override
        public void afterPropertiesSet() {
            // Skip RedisConnectionFactory requirement for in-memory test stub
        }

        @Override
        public Boolean hasKey(String key) {
            return blacklist.contains(key) || kv.containsKey(key);
        }

        @Override
        @SuppressWarnings("unchecked")
        public ValueOperations<String, String> opsForValue() {
            return (ValueOperations<String, String>) Proxy.newProxyInstance(
                    ValueOperations.class.getClassLoader(),
                    new Class[]{ValueOperations.class},
                    (proxy, method, args) -> {
                        if ("get".equals(method.getName()) && args != null && args.length == 1) {
                            return kv.get(String.valueOf(args[0]));
                        }
                        if ("set".equals(method.getName()) && args != null && args.length >= 2) {
                            kv.put(String.valueOf(args[0]), String.valueOf(args[1]));
                            return null;
                        }
                        if ("increment".equals(method.getName()) && args != null && args.length >= 1) {
                            String k = String.valueOf(args[0]);
                            long next = Long.parseLong(kv.getOrDefault(k, "0")) + 1L;
                            kv.put(k, String.valueOf(next));
                            return next;
                        }
                        return null;
                    });
        }
    }

    @TestConfiguration
    static class StubConfig {
        @Bean @Primary StringRedisTemplate stringRedisTemplate() { return new InMemoryStringRedisTemplate(); }
        @Bean @Primary StatsService statsService() {
            return new StatsService(null, null, null) {
                @Override public StatsOverviewVO getOverview() {
                    return StatsOverviewVO.builder().activeJobs(100L).build();
                }
                @Override public com.jobinsight.vo.StatsDashboardVO getDashboard() {
                    return com.jobinsight.vo.StatsDashboardVO.builder().overview(getOverview()).build();
                }
            };
        }
        @Bean @Primary GeoService geoService() {
            return new GeoService(null, null, null, null);
        }
        @Bean @Primary SecurityTelemetryService securityTelemetryService() {
            return new SecurityTelemetryService(null, null) {
                @Override public SecurityTelemetryVO getTelemetry() {
                    return new SecurityTelemetryVO(10, 1, 0, 1, 0, 0, true, true, true, true, true, List.of());
                }
            };
        }
        @Bean @Primary JobService jobService() {
            return new JobService(null, null, null, null, null);
        }
        @Bean @Primary JobImportService jobImportService() {
            return new JobImportService(null, null, null, null, null, new ObjectMapper(), e -> {});
        }
        @Bean @Primary UrlContentExtractorService urlContentExtractorService() {
            return new UrlContentExtractorService(new ObjectMapper(), null);
        }
        @Bean @Primary AdminService adminService() {
            return new AdminService(
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null, null);
        }
        @Bean @Primary AdminAiService adminAiService() {
            return new AdminAiService(null, null, null, null, null, null, null, null, null, null, null) {
                @Override public Map<String, Object> getUsageStats(int days) {
                    return Map.of("summary", Map.of("totalRequests", 0));
                }
            };
        }
        @Bean @Primary TrafficMetricsService trafficMetricsService() {
            return new TrafficMetricsService(null, null) {
                @Override public void recordPageVisit(String rawPath, String visitorId, jakarta.servlet.http.HttpServletRequest request) {}
                @Override public Map<String, Object> getTrafficStats(int days) { return Map.of("todayPv", 0); }
                @Override public Map<String, Object> getRegistrationStats(int days) { return Map.of("totalUsers", 1); }
                @Override public Map<String, Object> getSummarySnapshot() { return Map.of("totalUsers", 1, "todayPv", 0, "todayUv", 0); }
            };
        }
        @Bean @Primary SystemMonitorService systemMonitorService() {
            return new SystemMonitorService(null, null, null, new MockEnvironment()) {
                @Override public Map<String, Object> getServerMetrics() { return Map.of("status", "UP"); }
            };
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private StringRedisTemplate redisTemplate;

    @BeforeEach
    void resetStubs() {
        if (redisTemplate instanceof InMemoryStringRedisTemplate mem) {
            mem.blacklist.clear();
            mem.kv.clear();
        }
    }

    @Test
    void publicEndpointsAllowedAndProtectedEndpointsRequireAuth() throws Exception {
        mockMvc.perform(get("/api/v1/stats/overview"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("Content-Security-Policy"))
                .andExpect(header().exists("X-Request-Id"));

        mockMvc.perform(get("/api/v1/stats/dashboard"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/tree-hole/notes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"anon\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/stats/security-telemetry"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/admin/users"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/admin/monitor/overview"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/stats/visit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"/\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void rbacMatrixBlocksVerticalPrivilegeEscalation() throws Exception {
        String userToken = jwtUtil.generateToken(2L, "student", List.of("ROLE_USER"));
        String opToken = jwtUtil.generateToken(3L, "operator", List.of("ROLE_OPERATOR"));
        String adminToken = jwtUtil.generateToken(1L, "admin", List.of("ROLE_ADMIN"));

        mockMvc.perform(get("/api/v1/stats/security-telemetry")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/jobs")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/ai/usage")
                        .header("Authorization", "Bearer " + opToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/users")
                        .header("Authorization", "Bearer " + opToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/ai/usage")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/monitor/overview")
                        .header("Authorization", "Bearer " + opToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/monitor/overview")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void blacklistedJwtIsRejected() throws Exception {
        String token = jwtUtil.generateToken(1L, "admin", List.of("ROLE_ADMIN"));
        String jti = jwtUtil.parseClaims(token).getId();
        ((InMemoryStringRedisTemplate) redisTemplate).blacklist.add(JwtAuthenticationFilter.BLACKLIST_PREFIX + jti);

        mockMvc.perform(get("/api/v1/stats/security-telemetry")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void subscriptionServiceBlocksIdorCrossUserAccess() {
        SubscriptionRule ruleOwnedByUser99 = new SubscriptionRule();
        ruleOwnedByUser99.setId(5L);
        ruleOwnedByUser99.setUserId(99L);

        SubscriptionRuleMapper ruleMapper = (SubscriptionRuleMapper) Proxy.newProxyInstance(
                SubscriptionRuleMapper.class.getClassLoader(),
                new Class[]{SubscriptionRuleMapper.class},
                (proxy, method, args) -> "selectById".equals(method.getName()) ? ruleOwnedByUser99 : null);

        SubscriptionService service = new SubscriptionService(ruleMapper, null, null, null, new ObjectMapper());

        BusinessException delEx = assertThrows(BusinessException.class, () -> service.deleteRule(1L, 5L));
        assertEquals(403, delEx.getCode());

        BusinessException matchEx = assertThrows(BusinessException.class, () -> service.triggerManualMatch(1L, 5L));
        assertEquals(403, matchEx.getCode());
    }

    @Test
    void authServiceLocksOutAfterFiveFailures() {
        InMemoryStringRedisTemplate memRedis = new InMemoryStringRedisTemplate();
        memRedis.kv.put("auth:login:fail:victim", "5");

        AuditLogService auditNoop = new AuditLogService(null) {
            @Override public void record(String m, String a, String tt, String ti, String d, String r) {}
        };
        AuthService authService = new AuthService(null, null, null, null, null, null, null, jwtUtil, memRedis, auditNoop, null, null);
        LoginRequest req = new LoginRequest();
        req.setUsername("victim");
        req.setPassword("WrongPass123");

        BusinessException ex = assertThrows(BusinessException.class, () -> authService.login(req));
        assertEquals(429, ex.getCode());
    }

    @Test
    void jobImportRejectsForgedXlsxHeader() {
        JobImportService importService = new JobImportService(null, null, null, null, null, new ObjectMapper(), event -> {});
        MockMultipartFile fakeXlsx = new MockMultipartFile(
                "file",
                "malicious.xlsx",
                MediaType.APPLICATION_OCTET_STREAM_VALUE,
                "not-a-zip-file".getBytes(StandardCharsets.UTF_8)
        );
        assertThrows(BusinessException.class, () -> importService.importFile(fakeXlsx, "tester"));
    }

    @Test
    void secretCryptoUtilFailsFastInProdWithoutIndependentMasterKey() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        assertThrows(IllegalStateException.class,
                () -> new SecretCryptoUtil("", "some-jwt-fallback", prodEnv));
    }
}
