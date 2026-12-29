package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.security.JwtUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 系统健康检查与能力状态接口
 */
@Tag(name = "系统健康检查", description = "用于检测服务、数据库、Redis及外部能力开关状态")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final JwtUtil jwtUtil;

    @Value("${jobinsight.ai.enabled:false}")
    private boolean aiEnabled;

    @Value("${jobinsight.ai.api-key:}")
    private String aiApiKey;

    @Value("${jobinsight.geo.amap-web-key:}")
    private String amapWebKey;

    @Value("${jobinsight.feishu.app-id:}")
    private String feishuAppId;

    @Operation(summary = "健康检查")
    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("service", "jobinsight-backend");
        status.put("status", "UP");
        status.put("bootId", jwtUtil.isInvalidateOnRestart() ? jwtUtil.getBootId() : "persistent");
        status.put("invalidateOnRestart", jwtUtil.isInvalidateOnRestart());

        // 检查 MySQL 连通性
        try {
            Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            status.put("mysql", (one != null && one == 1) ? "UP" : "DOWN");
        } catch (Exception e) {
            status.put("mysql", "DOWN");
        }

        // 检查 Redis 连通性
        try {
            String pong = stringRedisTemplate.getConnectionFactory() != null
                    ? stringRedisTemplate.getConnectionFactory().getConnection().ping()
                    : null;
            status.put("redis", "PONG".equalsIgnoreCase(pong) ? "UP" : "DOWN");
        } catch (Exception e) {
            status.put("redis", "DOWN");
        }

        // 外部能力开关（仅暴露布尔状态，绝不暴露密钥）
        Map<String, Boolean> capabilities = new LinkedHashMap<>();
        capabilities.put("aiAvailable", aiEnabled && StringUtils.hasText(aiApiKey));
        capabilities.put("amapAvailable", StringUtils.hasText(amapWebKey));
        capabilities.put("feishuAvailable", StringUtils.hasText(feishuAppId));
        status.put("capabilities", capabilities);

        return Result.success(status);
    }
}
