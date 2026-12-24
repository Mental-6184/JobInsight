package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.AiAgentPolicy;
import com.jobinsight.entity.AiModelConfig;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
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

    public List<AiModelConfig> listModelsMasked() {
        List<AiModelConfig> list = modelMapper.selectList(
                new LambdaQueryWrapper<AiModelConfig>().orderByDesc(AiModelConfig::getIsDefault).orderByAsc(AiModelConfig::getId)
        );
        for (AiModelConfig m : list) {
            if (StringUtils.hasText(m.getApiKey())) {
                String k = m.getApiKey().trim();
                m.setApiKey(k.length() > 8 ? k.substring(0, 4) + "******" + k.substring(k.length() - 4) : "******");
            }
        }
        return list;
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

        entity.setName(req.getName().trim());
        entity.setProvider(StringUtils.hasText(req.getProvider()) ? req.getProvider().trim() : "OPENAI_COMPAT");
        entity.setModelId(req.getModelId().trim());
        entity.setBaseUrl(StringUtils.hasText(req.getBaseUrl()) ? req.getBaseUrl().trim() : "https://api.openai.com/v1");
        if (StringUtils.hasText(req.getApiKey()) && !req.getApiKey().contains("******")) {
            entity.setApiKey(req.getApiKey().trim());
        }
        entity.setTemperature(req.getTemperature() != null ? req.getTemperature() : new BigDecimal("0.30"));
        entity.setMaxTokens(req.getMaxTokens() != null ? req.getMaxTokens() : 2048);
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

    private long nullToZero(Long v) {
        return v == null ? 0L : v;
    }
}
