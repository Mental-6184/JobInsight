package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.AiAgentPolicy;
import com.jobinsight.entity.AiModelConfig;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.security.SafeUrlValidator;
import com.jobinsight.security.SecretCryptoUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AdminAiService {

    private final AiModelConfigMapper modelMapper;
    private final AiAgentPolicyMapper agentMapper;
    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final JobSkillMapper jobSkillMapper;
    private final UserProfileMapper userProfileMapper;
    private final JobApplicationMapper jobApplicationMapper;
    private final SystemNoticeMapper noticeMapper;
    private final AuditLogService auditLogService;
    private final JdbcTemplate jdbcTemplate;
    private final SecretCryptoUtil secretCryptoUtil;

    public List<AiModelConfig> listModelsMasked() {
        List<AiModelConfig> list = modelMapper.selectList(
                new LambdaQueryWrapper<AiModelConfig>().orderByDesc(AiModelConfig::getIsDefault).orderByAsc(AiModelConfig::getId)
        );
        for (AiModelConfig m : list) {
            if (StringUtils.hasText(m.getApiKey())) {
                String k = safeDecrypt(m.getApiKey()).trim();
                m.setApiKey(k.length() > 8 ? k.substring(0, 4) + "******" + k.substring(k.length() - 4) : "******");
            }
        }
        return list;
    }

    private String safeDecrypt(String stored) {
        try {
            return secretCryptoUtil.decrypt(stored);
        } catch (Exception e) {
            return stored;
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public AiModelConfig saveModel(Long id, AiModelConfig req) {
        if (!StringUtils.hasText(req.getName()) || !StringUtils.hasText(req.getModelId())) {
            throw new BusinessException("模型名称与 Model ID 不能为空");
        }
        AiModelConfig entity;
        if (id != null) {
            entity = modelMapper.selectById(id);
            if (entity == null) throw new BusinessException(404, "模型配置不存在");
        } else {
            entity = new AiModelConfig();
        }

        String provider = StringUtils.hasText(req.getProvider()) ? req.getProvider().trim() : "OPENAI_COMPAT";
        String baseUrl = StringUtils.hasText(req.getBaseUrl()) ? req.getBaseUrl().trim() : "https://open.bigmodel.cn/api/paas/v4";
        if (!"LOCAL_RULE".equalsIgnoreCase(provider)) {
            try {
                SafeUrlValidator.validateExternalHttpUrl(baseUrl);
            } catch (BusinessException ex) {
                auditLogService.record("SECURITY", "SSRF_BLOCKED", "ai_model_config",
                        req.getModelId(), "baseUrl=" + baseUrl + " reason=" + ex.getMessage(), "BLOCKED");
                throw ex;
            }
        }
        entity.setName(req.getName().trim());
        entity.setProvider(provider);
        entity.setModelId(req.getModelId().trim());
        entity.setBaseUrl(baseUrl);
        if (StringUtils.hasText(req.getApiKey()) && !req.getApiKey().contains("******")) {
            entity.setApiKey(secretCryptoUtil.encrypt(req.getApiKey().trim()));
        }
        entity.setTemperature(req.getTemperature() != null ? req.getTemperature() : new BigDecimal("0.60"));
        entity.setTopP(req.getTopP() != null ? req.getTopP() : new BigDecimal("0.95"));
        entity.setMaxTokens(req.getMaxTokens() != null ? req.getMaxTokens() : 16384);
        entity.setThinkingEnabled(req.getThinkingEnabled() != null ? req.getThinkingEnabled() : 0);
        entity.setReasoningEffort(StringUtils.hasText(req.getReasoningEffort()) ? req.getReasoningEffort().trim() : "high");
        entity.setEnabled(req.getEnabled() != null ? req.getEnabled() : 1);
        entity.setAllowedRoles(StringUtils.hasText(req.getAllowedRoles())
                ? req.getAllowedRoles().trim()
                : "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN");
        entity.setDescription(req.getDescription());

        boolean setAsDefault = Integer.valueOf(1).equals(req.getIsDefault());
        if (setAsDefault) {
            List<AiModelConfig> all = modelMapper.selectList(null);
            for (AiModelConfig other : all) {
                if (!Objects.equals(other.getId(), id) && Integer.valueOf(1).equals(other.getIsDefault())) {
                    other.setIsDefault(0);
                    modelMapper.updateById(other);
                }
            }
            entity.setIsDefault(1);
        } else if (entity.getIsDefault() == null) {
            entity.setIsDefault(0);
        }

        if (id == null) {
            modelMapper.insert(entity);
        } else {
            modelMapper.updateById(entity);
        }

        auditLogService.record("AI", id == null ? "CREATE_MODEL" : "UPDATE_MODEL",
                "ai_model_config", String.valueOf(entity.getId()),
                entity.getName() + " (" + entity.getModelId() + ")", "SUCCESS");
        if (StringUtils.hasText(entity.getApiKey())) {
            entity.setApiKey("******");
        }
        return entity;
    }

    public void deleteModel(Long id) {
        AiModelConfig existing = modelMapper.selectById(id);
        if (existing == null) throw new BusinessException(404, "模型配置不存在");
        if ("LOCAL_RULE".equals(existing.getProvider())) {
            throw new BusinessException("内置规则兜底引擎不可删除，可按需调整权限");
        }
        modelMapper.deleteById(id);
        auditLogService.record("AI", "DELETE_MODEL", "ai_model_config", String.valueOf(id), existing.getName(), "SUCCESS");
    }

    public List<AiAgentPolicy> listAgents() {
        return agentMapper.selectList(new LambdaQueryWrapper<AiAgentPolicy>().orderByAsc(AiAgentPolicy::getId));
    }

    public AiAgentPolicy updateAgentPolicy(String agentCode, AiAgentPolicy req) {
        AiAgentPolicy entity = agentMapper.selectOne(
                new LambdaQueryWrapper<AiAgentPolicy>().eq(AiAgentPolicy::getAgentCode, agentCode)
        );
        if (entity == null) throw new BusinessException(404, "Agent 不存在: " + agentCode);

        if (StringUtils.hasText(req.getAgentName())) entity.setAgentName(req.getAgentName().trim());
        if (req.getDescription() != null) entity.setDescription(req.getDescription());
        if (req.getEnabled() != null) entity.setEnabled(req.getEnabled());
        if (req.getAllowedRoles() != null) entity.setAllowedRoles(req.getAllowedRoles());
        if (req.getAllowedDatabases() != null) entity.setAllowedDatabases(req.getAllowedDatabases());
        if (req.getSystemPrompt() != null) entity.setSystemPrompt(req.getSystemPrompt());
        if (req.getDailyQuota() != null) entity.setDailyQuota(req.getDailyQuota());
        entity.setDefaultModelId(req.getDefaultModelId());

        agentMapper.updateById(entity);
        auditLogService.record("AI", "UPDATE_AGENT_POLICY", "ai_agent_policy", agentCode,
                "roles=" + entity.getAllowedRoles() + ", dbs=" + entity.getAllowedDatabases(), "SUCCESS");
        return entity;
    }

    public List<Map<String, Object>> listDatabaseCatalog() {
        return List.of(
                dbMeta("job", "校招岗位主库 (job)", "存储全平台已审核校招岗位、薪资区间、城市、届别、截止时间及 JD 正文",
                        nullToZero(jobMapper.selectCount(null))),
                dbMeta("company", "企业名录库 (company)", "存储招聘单位名称、行业分类、企业性质（央国企/民企/事业单位等）及规模",
                        nullToZero(companyMapper.selectCount(null))),
                dbMeta("job_skill", "岗位技能图谱 (job_skill)", "存储各岗位抽取出的编程语言、框架、证书与核心技能标签",
                        nullToZero(jobSkillMapper.selectCount(null))),
                dbMeta("user_profile", "求职者画像与偏好 (user_profile)", "读取当前登录用户的院校、专业、学历、技能栈与求职意向城市/薪资",
                        nullToZero(userProfileMapper.selectCount(null))),
                dbMeta("job_application", "个人投递进度看板 (job_application)", "读取当前登录用户的待投递/已投递/笔试/面试/Offer 状态记录",
                        nullToZero(jobApplicationMapper.selectCount(null))),
                dbMeta("system_notice", "校招公告与政策库 (system_notice)", "读取平台最新发布的校招预警、招聘日历节点与系统公告",
                        nullToZero(noticeMapper.selectCount(null)))
        );
    }

    private Map<String, Object> dbMeta(String key, String name, String desc, long count) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("name", name);
        m.put("description", desc);
        m.put("recordCount", count);
        return m;
    }

    public Map<String, Object> getUsageStats(int days) {
        int safeDays = Math.max(1, Math.min(days, 90));
        LocalDate startDate = LocalDate.now().minusDays(safeDays - 1);
        LocalDateTime since = startDate.atStartOfDay();
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();

        Map<String, Object> overall = jdbcTemplate.queryForMap("""
                SELECT
                  COUNT(*) AS totalRequests,
                  SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END) AS successRequests,
                  SUM(CASE WHEN status = 'ERROR' THEN 1 ELSE 0 END) AS errorRequests,
                  SUM(CASE WHEN status = 'FALLBACK' THEN 1 ELSE 0 END) AS fallbackRequests,
                  COALESCE(SUM(prompt_tokens), 0) AS totalPromptTokens,
                  COALESCE(SUM(completion_tokens), 0) AS totalCompletionTokens,
                  COALESCE(SUM(total_tokens), 0) AS totalTokens,
                  COALESCE(ROUND(AVG(NULLIF(latency_ms, 0))), 0) AS avgLatencyMs
                FROM ai_usage_log
                WHERE created_at >= ?
                """, since);

        Map<String, Object> today = jdbcTemplate.queryForMap("""
                SELECT
                  COUNT(*) AS todayRequests,
                  COALESCE(SUM(total_tokens), 0) AS todayTokens
                FROM ai_usage_log
                WHERE created_at >= ?
                """, todayStart);

        long totalReq = toLong(overall.get("totalRequests"));
        long successReq = toLong(overall.get("successRequests"));
        long errorReq = toLong(overall.get("errorRequests"));
        long fallbackReq = toLong(overall.get("fallbackRequests"));
        // 主模型直出成功率 = SUCCESS / (SUCCESS + ERROR)，避免降级兜底记录与 ERROR 双计导致成功率被人为折半
        long llmAttempts = successReq + errorReq;
        double successRate = llmAttempts == 0 ? 100.0 : Math.round(successReq * 1000.0 / llmAttempts) / 10.0;
        double availabilityRate = totalReq == 0 ? 100.0 : Math.round((successReq + fallbackReq) * 1000.0 / totalReq) / 10.0;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("days", safeDays);
        summary.put("totalRequests", totalReq);
        summary.put("todayRequests", toLong(today.get("todayRequests")));
        summary.put("successRequests", successReq);
        summary.put("errorRequests", errorReq);
        summary.put("fallbackRequests", fallbackReq);
        summary.put("successRate", successRate);
        summary.put("availabilityRate", availabilityRate);
        summary.put("totalPromptTokens", toLong(overall.get("totalPromptTokens")));
        summary.put("totalCompletionTokens", toLong(overall.get("totalCompletionTokens")));
        summary.put("totalTokens", toLong(overall.get("totalTokens")));
        summary.put("todayTokens", toLong(today.get("todayTokens")));
        summary.put("avgLatencyMs", toLong(overall.get("avgLatencyMs")));

        // 每日趋势（补齐零值日期）
        List<Map<String, Object>> rawDaily = jdbcTemplate.queryForList("""
                SELECT
                  DATE_FORMAT(created_at, '%Y-%m-%d') AS d,
                  COUNT(*) AS requests,
                  COALESCE(SUM(prompt_tokens), 0) AS promptTokens,
                  COALESCE(SUM(completion_tokens), 0) AS completionTokens,
                  COALESCE(SUM(total_tokens), 0) AS totalTokens
                FROM ai_usage_log
                WHERE created_at >= ?
                GROUP BY DATE_FORMAT(created_at, '%Y-%m-%d')
                ORDER BY d ASC
                """, since);
        Map<String, Map<String, Object>> dailyMap = new HashMap<>();
        for (Map<String, Object> r : rawDaily) {
            dailyMap.put(String.valueOf(r.get("d")), r);
        }
        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        for (int i = 0; i < safeDays; i++) {
            String d = startDate.plusDays(i).toString();
            Map<String, Object> hit = dailyMap.get(d);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", d);
            row.put("requests", hit != null ? toLong(hit.get("requests")) : 0L);
            row.put("promptTokens", hit != null ? toLong(hit.get("promptTokens")) : 0L);
            row.put("completionTokens", hit != null ? toLong(hit.get("completionTokens")) : 0L);
            row.put("totalTokens", hit != null ? toLong(hit.get("totalTokens")) : 0L);
            dailyTrend.add(row);
        }

        List<Map<String, Object>> byModel = jdbcTemplate.queryForList("""
                SELECT
                  model_id AS modelId,
                  provider,
                  COUNT(*) AS requests,
                  SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END) AS successRequests,
                  COALESCE(SUM(prompt_tokens), 0) AS promptTokens,
                  COALESCE(SUM(completion_tokens), 0) AS completionTokens,
                  COALESCE(SUM(total_tokens), 0) AS totalTokens,
                  COALESCE(ROUND(AVG(NULLIF(latency_ms, 0))), 0) AS avgLatencyMs
                FROM ai_usage_log
                WHERE created_at >= ?
                GROUP BY model_id, provider
                ORDER BY requests DESC, totalTokens DESC
                """, since);

        List<Map<String, Object>> byAgent = jdbcTemplate.queryForList("""
                SELECT
                  agent_code AS agentCode,
                  COUNT(*) AS requests,
                  COALESCE(SUM(total_tokens), 0) AS totalTokens,
                  COALESCE(ROUND(AVG(NULLIF(latency_ms, 0))), 0) AS avgLatencyMs
                FROM ai_usage_log
                WHERE created_at >= ?
                GROUP BY agent_code
                ORDER BY requests DESC, totalTokens DESC
                """, since);

        List<Map<String, Object>> recentLogs = jdbcTemplate.queryForList("""
                SELECT
                  id,
                  user_id AS userId,
                  agent_code AS agentCode,
                  model_id AS modelId,
                  provider,
                  prompt_tokens AS promptTokens,
                  completion_tokens AS completionTokens,
                  total_tokens AS totalTokens,
                  latency_ms AS latencyMs,
                  status,
                  error_msg AS errorMsg,
                  DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s') AS createdAt
                FROM ai_usage_log
                ORDER BY id DESC
                LIMIT 20
                """);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("summary", summary);
        out.put("dailyTrend", dailyTrend);
        out.put("byModel", byModel);
        out.put("byAgent", byAgent);
        out.put("recentLogs", recentLogs);
        return out;
    }

    private long toLong(Object v) {
        if (v == null) return 0L;
        if (v instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private long nullToZero(Long v) {
        return v == null ? 0L : v;
    }
}
