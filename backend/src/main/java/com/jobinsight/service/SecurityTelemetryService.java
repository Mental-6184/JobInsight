package com.jobinsight.service;

import com.jobinsight.security.SecretCryptoUtil;
import com.jobinsight.vo.SecurityTelemetryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SecurityTelemetryService {

    private final JdbcTemplate jdbcTemplate;
    private final SecretCryptoUtil secretCryptoUtil;

    public SecurityTelemetryVO getTelemetry() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        LocalDateTime weekAgo = LocalDate.now().minusDays(6).atStartOfDay();

        long todayTotal = queryLong(
                "SELECT COUNT(*) FROM audit_log WHERE created_at >= ?", todayStart);
        long todayBlocked = queryLong(
                "SELECT COUNT(*) FROM audit_log WHERE created_at >= ? AND result IN ('BLOCKED', 'FAIL')", todayStart);
        long loginLocked7d = queryLong(
                "SELECT COUNT(*) FROM audit_log WHERE created_at >= ? AND action = 'LOGIN_LOCKED'", weekAgo);
        long promptBlocked7d = queryLong(
                "SELECT COUNT(*) FROM audit_log WHERE created_at >= ? AND action = 'PROMPT_INJECTION_BLOCKED'", weekAgo);
        long ssrfBlocked7d = queryLong(
                "SELECT COUNT(*) FROM audit_log WHERE created_at >= ? AND action = 'SSRF_BLOCKED'", weekAgo);
        long sensitiveBlocked7d = queryLong(
                "SELECT COUNT(*) FROM audit_log WHERE created_at >= ? AND action LIKE '%SENSITIVE%' AND result IN ('BLOCKED', 'FAIL')", weekAgo);

        boolean independentKey = secretCryptoUtil.isIndependentMasterKeyConfigured();
        boolean cryptoOk = selfCheckCrypto();

        List<Map<String, Object>> controls = new ArrayList<>();
        controls.add(control("SSRF 逐跳防护", "ACTIVE", ssrfBlocked7d, "近7日拦截 " + ssrfBlocked7d + " 次"));
        controls.add(control("AES-256-GCM", independentKey && cryptoOk ? "ACTIVE" : "DERIVED", 0L,
                independentKey ? "独立主密钥加密" : "派生密钥模式"));
        controls.add(control("PromptGuard", "ACTIVE", promptBlocked7d, "近7日拦截 " + promptBlocked7d + " 次"));
        controls.add(control("防爆破锁定", "ACTIVE", loginLocked7d, "近7日锁定 " + loginLocked7d + " 次"));
        controls.add(control("CSP 安全头", "ACTIVE", 0L, "nosniff / DENY / CSP"));
        controls.add(control("JWT 黑名单", "ACTIVE", 0L, "Redis 注销即刻失效"));

        return new SecurityTelemetryVO(
                todayTotal,
                todayBlocked,
                loginLocked7d,
                promptBlocked7d,
                ssrfBlocked7d,
                sensitiveBlocked7d,
                independentKey,
                cryptoOk,
                true,
                true,
                true,
                controls
        );
    }

    private boolean selfCheckCrypto() {
        try {
            String probe = "ok";
            return probe.equals(secretCryptoUtil.decrypt(secretCryptoUtil.encrypt(probe)));
        } catch (Exception e) {
            return false;
        }
    }

    private Map<String, Object> control(String name, String status, long count7d, String detail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("status", status);
        m.put("count7d", count7d);
        m.put("detail", detail);
        return m;
    }

    private long queryLong(String sql, Object... args) {
        try {
            Long v = jdbcTemplate.queryForObject(sql, Long.class, args);
            return v == null ? 0L : v;
        } catch (Exception e) {
            return 0L;
        }
    }
}
