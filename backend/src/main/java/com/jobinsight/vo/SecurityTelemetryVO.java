package com.jobinsight.vo;

import java.util.List;
import java.util.Map;

/**
 * 脱敏后的实时安全态势聚合数据（供 /screen 大屏与安全看板展示）
 */
public record SecurityTelemetryVO(
        long todayAuditTotal,
        long todayBlockedTotal,
        long loginLocked7d,
        long promptInjectionBlocked7d,
        long ssrfBlocked7d,
        long sensitiveWordBlocked7d,
        boolean independentMasterKeyConfigured,
        boolean cryptoSelfCheckOk,
        boolean redisLockoutEnabled,
        boolean cspEnabled,
        boolean jwtBlacklistEnabled,
        List<Map<String, Object>> controls
) {
}
