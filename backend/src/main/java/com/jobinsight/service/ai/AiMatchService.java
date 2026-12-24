package com.jobinsight.service.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.dto.AiMatchRequest;
import com.jobinsight.dto.AiQaRequest;
import com.jobinsight.dto.JobQueryDTO;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.service.UserService;
import com.jobinsight.vo.AiMatchVO;
import com.jobinsight.vo.JobVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@RequiredArgsConstructor
public class AiMatchService {

    private static final Map<String, Integer> EDU_RANK = Map.of(
            "不限", 0, "大专", 1, "本科", 2, "硕士", 3, "博士", 4
    );

    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final JobSkillMapper jobSkillMapper;
    private final UserService userService;
    private final AiModelClient aiModelClient;
    private final AiModelConfigMapper modelConfigMapper;
    private final AiAgentPolicyMapper agentPolicyMapper;
    private final JobApplicationMapper jobApplicationMapper;
    private final SystemNoticeMapper systemNoticeMapper;

    private final ExecutorService sseExecutor = Executors.newCachedThreadPool();

    public Map<String, Object> getWorkspaceInfo(Long userId, List<String> userRoles) {
        List<AiModelConfig> allModels = modelConfigMapper.selectList(
                new LambdaQueryWrapper<AiModelConfig>()
                        .eq(AiModelConfig::getEnabled, 1)
                        .orderByDesc(AiModelConfig::getIsDefault)
                        .orderByAsc(AiModelConfig::getId)
        );
        List<Map<String, Object>> availableModels = new ArrayList<>();
        for (AiModelConfig m : allModels) {
            if (!isRolePermitted(m.getAllowedRoles(), userRoles)) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", m.getId());
            item.put("name", m.getName());
            item.put("provider", m.getProvider());
            item.put("modelId", m.getModelId());
            item.put("isDefault", Integer.valueOf(1).equals(m.getIsDefault()));
            item.put("externalReady", aiModelClient.isModelConfigAvailable(m));
            item.put("description", m.getDescription());
            availableModels.add(item);
        }

        List<AiAgentPolicy> allAgents = agentPolicyMapper.selectList(
                new LambdaQueryWrapper<AiAgentPolicy>()
                        .eq(AiAgentPolicy::getEnabled, 1)
                        .orderByAsc(AiAgentPolicy::getId)
        );
        List<Map<String, Object>> availableAgents = new ArrayList<>();
        for (AiAgentPolicy a : allAgents) {
            if (!isRolePermitted(a.getAllowedRoles(), userRoles)) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("agentCode", a.getAgentCode());
            item.put("agentName", a.getAgentName());
            item.put("description", a.getDescription());
            item.put("allowedDatabases", parseCsv(a.getAllowedDatabases()));
            item.put("dailyQuota", a.getDailyQuota());
            item.put("defaultModelId", a.getDefaultModelId());
            availableAgents.add(item);
        }

        UserProfile profile = userService.getOrCreateProfile(userId);
        UserPreference pref = userService.getOrCreatePreference(userId);
        Long appCount = jobApplicationMapper.selectCount(
                new LambdaQueryWrapper<JobApplication>().eq(JobApplication::getUserId, userId));

        Map<String, Object> userContext = new LinkedHashMap<>();
        userContext.put("education", profile.getEducation());
        userContext.put("major", profile.getMajor());
        userContext.put("school", profile.getSchool());
        userContext.put("skills", userService.parseSkills(profile.getSkillsJson()));
        userContext.put("targetCities", pref.getTargetCities());
        userContext.put("expectedSalaryMin", pref.getExpectedSalaryMin());
        userContext.put("applicationCount", appCount == null ? 0L : appCount);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("models", availableModels);
        result.put("agents", availableAgents);
        result.put("userContext", userContext);
        return result;
    }

    public AiMatchVO calculateMatch(Long userId, Long jobId, AiMatchRequest req) {
        Job job = jobMapper.selectById(jobId);
        if (job == null) {
            throw new BusinessException(404, "岗位不存在");
        }
        Company company = companyMapper.selectById(job.getCompanyId());
        List<String> jobSkills = jobSkillMapper.selectSkillNamesByJobId(jobId);

        UserProfile profile = userService.getOrCreateProfile(userId);
        UserPreference pref = userService.getOrCreatePreference(userId);

        List<String> userSkills = (req != null && req.getSkills() != null && !req.getSkills().isEmpty())
                ? req.getSkills()
                : userService.parseSkills(profile.getSkillsJson());
        String userEdu = (req != null && StringUtils.hasText(req.getEducation()))
                ? req.getEducation()
                : profile.getEducation();
        String userCity = (req != null && StringUtils.hasText(req.getTargetCity()))
                ? req.getTargetCity()
                : pref.getTargetCities();
        Integer userSalaryMin = (req != null && req.getExpectedSalaryMin() != null)
                ? req.getExpectedSalaryMin()
                : pref.getExpectedSalaryMin();

        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        Set<String> userSkillLower = new HashSet<>();
        for (String s : userSkills) {
            if (StringUtils.hasText(s)) userSkillLower.add(s.trim().toLowerCase(Locale.ROOT));
        }
        for (String js : jobSkills) {
            if (userSkillLower.contains(js.toLowerCase(Locale.ROOT))) {
                matched.add(js);
            } else {
                missing.add(js);
            }
        }
        int skillScore = jobSkills.isEmpty() ? 35 : (int) Math.round(50.0 * matched.size() / jobSkills.size());

        int reqRank = EDU_RANK.getOrDefault(job.getEducationReq(), 2);
        int userRank = EDU_RANK.getOrDefault(userEdu, 2);
        int eduScore = userRank >= reqRank ? 20 : (reqRank - userRank == 1 ? 10 : 0);

        int cityScore = 8;
        if (StringUtils.hasText(userCity) && StringUtils.hasText(job.getCity())) {
            cityScore = userCity.contains(job.getCity()) ? 15 : 5;
        }

        int salaryScore = 10;
        if (userSalaryMin != null && "PARSED".equals(job.getSalaryParseStatus()) && job.getSalaryMax() != null) {
            salaryScore = job.getSalaryMax() >= userSalaryMin ? 15 : 6;
        }

        int total = Math.min(100, skillScore + eduScore + cityScore + salaryScore);

        List<String> strengths = new ArrayList<>();
        List<String> gaps = new ArrayList<>();
        List<String> suggestions = new ArrayList<>();

        if (!matched.isEmpty()) strengths.add("已具备岗位核心技能：" + String.join("、", matched));
        if (eduScore == 20) strengths.add("学历条件（" + (userEdu == null ? "本科" : userEdu) + "）符合岗位要求");
        if (cityScore == 15) strengths.add("工作城市（" + job.getCity() + "）与意向城市一致");

        if (!missing.isEmpty()) {
            gaps.add("待补充技术栈：" + String.join("、", missing));
            suggestions.add("建议结合岗位 JD 重点复习 " + String.join("、", missing.subList(0, Math.min(3, missing.size()))) + " 并准备相关项目案例。");
        }
        if (userSkills.isEmpty()) {
            gaps.add("个人资料尚未填写技能标签");
            suggestions.add("前往个人中心补充技能标签后可获得更精确的匹配分值。");
        }
        if (suggestions.isEmpty()) {
            suggestions.add("整体契合度较高，建议梳理与岗位匹配的实习/课程项目亮点，尽早投递。");
        }

        return AiMatchVO.builder()
                .jobId(job.getId())
                .jobTitle(job.getTitle())
                .companyName(company != null ? company.getName() : "")
                .totalScore(total)
                .skillScore(skillScore)
                .educationScore(eduScore)
                .cityScore(cityScore)
                .salaryScore(salaryScore)
                .matchedSkills(matched)
                .missingSkills(missing)
                .strengths(strengths)
                .gaps(gaps)
                .suggestions(suggestions)
                .aiAvailable(aiModelClient.isAvailable())
                .disclaimer("匹配结果基于规则打分与岗位公开描述生成，仅供参考。")
                .build();
    }

    public SseEmitter streamDiagnose(Long userId, Long jobId, AiMatchRequest req) {
        SseEmitter emitter = new SseEmitter(60_000L);
        AiMatchVO match = calculateMatch(userId, jobId, req);
        Job job = jobMapper.selectById(jobId);

        sseExecutor.submit(() -> {
            try {
                boolean llmOk = false;
                AiModelConfig defaultExternal = findDefaultExternalModel();
                String sysPrompt = "你是高校校招职业规划顾问。请根据用户与岗位的匹配分项数据，输出简洁专业的中文分析：1. 契合优势 2. 技能缺口 3. 面试准备建议。禁止编造未提供的岗位薪资或要求。";
                String userPrompt = String.format("岗位：%s（%s，%s，%s）\n总分：%d/100\n已匹配技能：%s\n缺失技能：%s\nJD摘要：%s",
                        match.getJobTitle(), match.getCompanyName(), job.getCity(), job.getSalaryRaw(),
                        match.getTotalScore(), match.getMatchedSkills(), match.getMissingSkills(),
                        truncate(job.getJdClean(), 600));
                if (defaultExternal != null) {
                    llmOk = aiModelClient.streamChatWithConfig(defaultExternal, sysPrompt, userPrompt, emitter);
                } else if (aiModelClient.isAvailable()) {
                    llmOk = aiModelClient.streamChat(sysPrompt, userPrompt, emitter);
                }
                if (!llmOk) {
                    String fallback = buildRuleDiagnosisText(match);
                    for (String chunk : splitChunks(fallback, 24)) {
                        emitter.send(SseEmitter.event().name("chunk").data(chunk));
                        Thread.sleep(25);
                    }
                }
                emitter.send(SseEmitter.event().name("done").data("[DONE]"));
                emitter.complete();
            } catch (Exception ex) {
                emitter.completeWithError(ex);
            }
        });
        return emitter;
    }

    public SseEmitter streamRagQa(Long userId, List<String> userRoles, AiQaRequest req) {
        String agentCode = StringUtils.hasText(req.getAgentCode()) ? req.getAgentCode().trim() : "JOB_RAG";
        AiAgentPolicy policy = agentPolicyMapper.selectOne(
                new LambdaQueryWrapper<AiAgentPolicy>().eq(AiAgentPolicy::getAgentCode, agentCode)
        );
        if (policy == null) {
            policy = agentPolicyMapper.selectOne(
                    new LambdaQueryWrapper<AiAgentPolicy>().eq(AiAgentPolicy::getAgentCode, "JOB_RAG")
            );
        }
        if (policy != null && (!Integer.valueOf(1).equals(policy.getEnabled()) || !isRolePermitted(policy.getAllowedRoles(), userRoles))) {
            throw new BusinessException(403, "当前账号角色暂无权限使用该 AI Agent 模块，请联系管理员授权");
        }

        AiModelConfig selectedModel = resolveModel(req.getModelId(), policy != null ? policy.getDefaultModelId() : null, userRoles);
        Set<String> allowedDbs = policy != null
                ? new LinkedHashSet<>(parseCsv(policy.getAllowedDatabases()))
                : Set.of("job", "company", "job_skill");

        final AiAgentPolicy activePolicy = policy;
        final String effectiveAgentCode = policy != null ? policy.getAgentCode() : agentCode;
        final String effectiveAgentName = policy != null ? policy.getAgentName() : "校招岗位检索 Agent";

        SseEmitter emitter = new SseEmitter(60_000L);
        sseExecutor.submit(() -> {
            try {
                List<String> steps = new ArrayList<>();
                steps.add("身份与模块权限校验通过（" + effectiveAgentName + "）");
                steps.add("授权数据库范围：" + (allowedDbs.isEmpty() ? "未授权任何数据库" : String.join("、", allowedDbs)));

                List<JobVO> retrieved = List.of();
                if (allowedDbs.contains("job")) {
                    retrieved = retrieveRelevantJobs(req.getQuestion(), userId, allowedDbs.contains("user_profile"),
                            allowedDbs.contains("job_skill"));
                    steps.add("检索 `job` 真实岗位库：命中 " + retrieved.size() + " 条在招岗位");
                } else {
                    steps.add("跳过 `job` 岗位库（管理员未向该 Agent 授予岗位库访问权限）");
                }

                UserProfile profile = null;
                UserPreference pref = null;
                if (allowedDbs.contains("user_profile")) {
                    profile = userService.getOrCreateProfile(userId);
                    pref = userService.getOrCreatePreference(userId);
                    steps.add("读取 `user_profile`：已注入用户学历、专业与技能栈");
                }

                List<JobApplication> apps = List.of();
                if (allowedDbs.contains("job_application")) {
                    apps = jobApplicationMapper.selectList(
                            new LambdaQueryWrapper<JobApplication>()
                                    .eq(JobApplication::getUserId, userId)
                                    .orderByDesc(JobApplication::getStatusUpdatedAt)
                                    .last("LIMIT 10")
                    );
                    steps.add("读取 `job_application`：已同步 " + apps.size() + " 条投递看板记录");
                }

                List<SystemNotice> notices = List.of();
                if (allowedDbs.contains("system_notice")) {
                    notices = systemNoticeMapper.selectList(
                            new LambdaQueryWrapper<SystemNotice>()
                                    .eq(SystemNotice::getStatus, "PUBLISHED")
                                    .orderByDesc(SystemNotice::getPublishedAt)
                                    .last("LIMIT 3")
                    );
                }

                Map<String, Object> trace = new LinkedHashMap<>();
                trace.put("agentCode", effectiveAgentCode);
                trace.put("agentName", effectiveAgentName);
                trace.put("modelName", selectedModel != null ? selectedModel.getName() : "内置规则推理引擎");
                trace.put("authorizedDatabases", new ArrayList<>(allowedDbs));
                trace.put("steps", steps);
                emitter.send(SseEmitter.event().name("trace").data(trace));

                String context = buildAgentContext(retrieved, profile, pref, apps, notices, allowedDbs);
                boolean llmOk = false;
                if (selectedModel != null && aiModelClient.isModelConfigAvailable(selectedModel)) {
                    String sysPrompt = (activePolicy != null && StringUtils.hasText(activePolicy.getSystemPrompt()))
                            ? activePolicy.getSystemPrompt()
                            : "你是 JobInsight 校招问答助手，只能依据授权数据库检索结果回答问题，严禁编造任何虚假岗位或薪资。";
                    String userPrompt = "用户问题：" + req.getQuestion() + "\n\n【已授权数据库上下文】\n" + context;
                    llmOk = aiModelClient.streamChatWithConfig(selectedModel, sysPrompt, userPrompt, emitter);
                } else if (aiModelClient.isAvailable() && (selectedModel == null || !"LOCAL_RULE".equalsIgnoreCase(selectedModel.getProvider()))) {
                    String sysPrompt = (activePolicy != null && StringUtils.hasText(activePolicy.getSystemPrompt()))
                            ? activePolicy.getSystemPrompt()
                            : "你是 JobInsight 校招问答助手，只能依据授权数据库检索结果回答问题。";
                    llmOk = aiModelClient.streamChat(sysPrompt, "用户问题：" + req.getQuestion() + "\n\n" + context, emitter);
                }

                if (!llmOk) {
                    String localReply = buildLocalAgentReply(effectiveAgentCode, req.getQuestion(), retrieved, profile, pref, apps, notices, allowedDbs);
                    for (String chunk : splitChunks(localReply, 28)) {
                        emitter.send(SseEmitter.event().name("chunk").data(chunk));
                        Thread.sleep(16);
                    }
                }

                if (!retrieved.isEmpty()) {
                    emitter.send(SseEmitter.event().name("refs").data(retrieved));
                }
                emitter.send(SseEmitter.event().name("done").data("[DONE]"));
                emitter.complete();
            } catch (Exception ex) {
                emitter.completeWithError(ex);
            }
        });
        return emitter;
    }

    private AiModelConfig resolveModel(Long requestedModelId, Long agentDefaultModelId, List<String> userRoles) {
        if (requestedModelId != null) {
            AiModelConfig m = modelConfigMapper.selectById(requestedModelId);
            if (m == null || !Integer.valueOf(1).equals(m.getEnabled()) || !isRolePermitted(m.getAllowedRoles(), userRoles)) {
                throw new BusinessException(403, "所选模型已停用或未向当前角色开放权限");
            }
            return m;
        }
        if (agentDefaultModelId != null) {
            AiModelConfig m = modelConfigMapper.selectById(agentDefaultModelId);
            if (m != null && Integer.valueOf(1).equals(m.getEnabled()) && isRolePermitted(m.getAllowedRoles(), userRoles)) {
                return m;
            }
        }
        List<AiModelConfig> models = modelConfigMapper.selectList(
                new LambdaQueryWrapper<AiModelConfig>()
                        .eq(AiModelConfig::getEnabled, 1)
                        .orderByDesc(AiModelConfig::getIsDefault)
                        .orderByAsc(AiModelConfig::getId)
        );
        for (AiModelConfig m : models) {
            if (isRolePermitted(m.getAllowedRoles(), userRoles)) {
                return m;
            }
        }
        return null;
    }

    private AiModelConfig findDefaultExternalModel() {
        List<AiModelConfig> models = modelConfigMapper.selectList(
                new LambdaQueryWrapper<AiModelConfig>()
                        .eq(AiModelConfig::getEnabled, 1)
                        .orderByDesc(AiModelConfig::getIsDefault)
        );
        for (AiModelConfig m : models) {
            if (aiModelClient.isModelConfigAvailable(m)) return m;
        }
        return null;
    }

    private boolean isRolePermitted(String allowedRolesCsv, List<String> userRoles) {
        if (userRoles != null && userRoles.contains("ROLE_ADMIN")) return true;
        if (!StringUtils.hasText(allowedRolesCsv)) return true;
        Set<String> allowed = new HashSet<>(parseCsv(allowedRolesCsv));
        if (userRoles == null || userRoles.isEmpty()) return false;
        for (String r : userRoles) {
            if (allowed.contains(r)) return true;
        }
        return false;
    }

    private List<String> parseCsv(String csv) {
        if (!StringUtils.hasText(csv)) return List.of();
        return Arrays.stream(csv.split("[,，\\s]+"))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .toList();
    }

    private String buildAgentContext(List<JobVO> retrieved, UserProfile profile, UserPreference pref,
                                     List<JobApplication> apps, List<SystemNotice> notices, Set<String> allowedDbs) {
        StringBuilder sb = new StringBuilder();
        if (allowedDbs.contains("user_profile") && profile != null) {
            sb.append("### 求职者个人画像\n")
                    .append("- 学历：").append(profile.getEducation()).append(" | 专业：").append(profile.getMajor())
                    .append(" | 技能：").append(userService.parseSkills(profile.getSkillsJson())).append("\n")
                    .append("- 意向城市：").append(pref != null ? pref.getTargetCities() : "").append("\n\n");
        }
        if (allowedDbs.contains("job_application") && !apps.isEmpty()) {
            sb.append("### 个人投递进度看板（").append(apps.size()).append(" 条）\n");
            for (JobApplication a : apps) {
                sb.append("- jobId=").append(a.getJobId()).append(" 状态=").append(a.getStatus()).append("\n");
            }
            sb.append("\n");
        }
        if (allowedDbs.contains("job") && !retrieved.isEmpty()) {
            sb.append("### 真实岗位库检索结果\n");
            for (JobVO j : retrieved) {
                sb.append(String.format("- [岗位ID:%d] %s | %s | 性质:%s | 城市:%s | 薪资:%s | 学历:%s | 截止:%s | 技能:%s\n",
                        j.getId(), j.getCompanyName(), j.getTitle(), j.getCompanyType(), j.getCity(),
                        j.getSalaryRaw(), j.getEducationReq(), j.getDeadlineRaw(), j.getSkills()));
            }
        }
        if (allowedDbs.contains("system_notice") && !notices.isEmpty()) {
            sb.append("\n### 最新校招公告\n");
            for (SystemNotice n : notices) {
                sb.append("- ").append(n.getTitle()).append("：").append(n.getContent()).append("\n");
            }
        }
        return sb.toString();
    }

    private String buildLocalAgentReply(String agentCode, String question, List<JobVO> retrieved,
                                        UserProfile profile, UserPreference pref,
                                        List<JobApplication> apps, List<SystemNotice> notices, Set<String> allowedDbs) {
        StringBuilder sb = new StringBuilder();
        if (!allowedDbs.contains("job")) {
            sb.append("当前 Agent 暂未获得 `job`（校招岗位主库）的读取权限，无法检索具体岗位。请联系系统管理员在「AI 模型与 Agent 权限」中为该模块勾选相应数据库权限。\n");
            return sb.toString();
        }

        if ("RESUME_MATCH".equals(agentCode)) {
            List<String> skills = profile != null ? userService.parseSkills(profile.getSkillsJson()) : List.of();
            sb.append("### 简历匹配与投递策略分析\n");
            if (allowedDbs.contains("user_profile") && profile != null) {
                sb.append("- **已读取个人画像**：学历 `").append(profile.getEducation() != null ? profile.getEducation() : "本科")
                        .append("` · 专业 `").append(StringUtils.hasText(profile.getMajor()) ? profile.getMajor() : "未填写")
                        .append("` · 已标注技能：").append(skills.isEmpty() ? "暂未配置（建议前往个人中心补充）" : String.join("、", skills))
                        .append("\n\n");
            } else {
                sb.append("- 当前 Agent 未开启 `user_profile` 权限，仅基于问题文本进行岗位匹配。\n\n");
            }
            if (retrieved.isEmpty()) {
                sb.append("暂未在真实库中检索到直接匹配岗位，建议放宽城市或关键词后重试。");
            } else {
                sb.append("为你筛选出 **").append(retrieved.size()).append("** 个高关联校招机会：\n");
                for (JobVO j : retrieved) {
                    sb.append(String.format("1. **%s — %s**（%s · %s · 学历:%s）\n",
                            j.getCompanyName(), j.getTitle(), j.getCity(),
                            StringUtils.hasText(j.getSalaryRaw()) ? j.getSalaryRaw() : "薪资面议",
                            StringUtils.hasText(j.getEducationReq()) ? j.getEducationReq() : "本科"));
                }
                sb.append("\n**行动建议**：点击下方引用卡片进入岗位详情页，点击「AI 智能匹配诊断」可获取逐项打分（0-100分）与面试准备清单。");
            }
            return sb.toString();
        }

        if ("COMPANY_COMPARE".equals(agentCode)) {
            sb.append("### 企业与城市薪酬横向对比报告\n");
            if (retrieved.isEmpty()) {
                return "当前在招库中暂无满足对比条件的企业样本，请尝试输入城市或企业性质关键词（如「北京 央国企」「上海 银行」「杭州 技术」）。";
            }
            Map<String, Long> typeCount = new LinkedHashMap<>();
            Map<String, Long> cityCount = new LinkedHashMap<>();
            for (JobVO j : retrieved) {
                typeCount.merge(StringUtils.hasText(j.getCompanyType()) ? j.getCompanyType() : "综合企业", 1L, Long::sum);
                cityCount.merge(StringUtils.hasText(j.getCity()) ? j.getCity() : "全国", 1L, Long::sum);
            }
            sb.append("- **样本结构**：共检索到 ").append(retrieved.size()).append(" 个真实在招岗位，分布城市：")
                    .append(cityCount.entrySet().stream().map(e -> e.getKey() + "(" + e.getValue() + ")").reduce((a, b) -> a + "、 " + b).orElse("全国"))
                    .append("；单位性质：")
                    .append(typeCount.entrySet().stream().map(e -> e.getKey() + "(" + e.getValue() + ")").reduce((a, b) -> a + "、 " + b).orElse("多样"))
                    .append("\n\n**代表性企业与岗位对比：**\n");
            for (JobVO j : retrieved) {
                sb.append(String.format("- **%s**（%s）｜`%s`｜城市：%s｜薪资：**%s**\n",
                        j.getCompanyName(), StringUtils.hasText(j.getCompanyType()) ? j.getCompanyType() : "校招单位",
                        j.getTitle(), j.getCity(), StringUtils.hasText(j.getSalaryRaw()) ? j.getSalaryRaw() : "薪资面议"));
            }
            return sb.toString();
        }

        if ("CAREER_PLANNER".equals(agentCode)) {
            sb.append("### 校招冲刺与时间线规划建议\n");
            if (allowedDbs.contains("job_application")) {
                sb.append("- **个人投递看板**：当前已记录 **").append(apps.size()).append("** 条投递进度");
                long interviewCount = apps.stream().filter(a -> "INTERVIEW".equals(a.getStatus()) || "WRITTEN_TEST".equals(a.getStatus())).count();
                if (interviewCount > 0) sb.append("（其中 ").append(interviewCount).append(" 个处于笔试/面试阶段）");
                sb.append("。\n");
            }
            if (allowedDbs.contains("system_notice") && !notices.isEmpty()) {
                sb.append("- **最新平台公告提醒**：").append(notices.get(0).getTitle()).append(" — ").append(notices.get(0).getContent()).append("\n");
            }
            if (!retrieved.isEmpty()) {
                sb.append("\n**优先关注以下近期在招/即将截止岗位：**\n");
                for (JobVO j : retrieved.stream().limit(5).toList()) {
                    sb.append(String.format("- **%s**（%s）｜截止：%s｜%s\n",
                            j.getCompanyName(), j.getTitle(),
                            StringUtils.hasText(j.getDeadlineRaw()) ? j.getDeadlineRaw() : "招满为止",
                            j.getCity()));
                }
            }
            sb.append("\n**阶段节奏建议**：本周优先投递「带明确截止时间」和「免笔试」岗位，同步在个人工作台更新投递状态以追踪面试排期。");
            return sb.toString();
        }

        // Default JOB_RAG
        if (retrieved.isEmpty()) {
            return "抱歉，当前平台真实岗位库中暂未检索到与「" + question + "」直接匹配的在招岗位。建议调整城市或技术关键词后再试。\n\n（注：系统严格基于授权真实数据库作答，绝不编造虚假岗位或薪资。）";
        }
        sb.append("已从平台真实岗位库为您检索到 **").append(retrieved.size()).append("** 条高匹配校招岗位：\n\n");
        for (JobVO j : retrieved) {
            sb.append(String.format("- **%s — %s**\n  城市：`%s` · 薪资：**%s** · 学历：%s · 批次：%s\n",
                    j.getCompanyName(), j.getTitle(),
                    StringUtils.hasText(j.getCity()) ? j.getCity() : "全国",
                    StringUtils.hasText(j.getSalaryRaw()) ? j.getSalaryRaw() : "薪资面议",
                    StringUtils.hasText(j.getEducationReq()) ? j.getEducationReq() : "本科",
                    StringUtils.hasText(j.getRecruitBatch()) ? j.getRecruitBatch() : "校招"));
        }
        sb.append("\n点击下方任意「真实岗位引用卡片」可直接查看完整 JD 与官方投递链接。");
        return sb.toString();
    }

    private List<JobVO> retrieveRelevantJobs(String question, Long userId, boolean useProfile, boolean loadSkills) {
        JobQueryDTO q = new JobQueryDTO();
        q.setOnlyPublic(true);
        q.setStatus("ACTIVE");
        q.setPage(1);
        q.setSize(24);

        String lower = question.toLowerCase(Locale.ROOT);
        for (String city : List.of("北京", "上海", "深圳", "杭州", "广州", "成都", "南京", "武汉", "西安", "太原", "苏州", "重庆", "长沙", "合肥")) {
            if (question.contains(city)) {
                q.setCity(city);
                break;
            }
        }
        for (String kw : List.of("Java", "Python", "Go", "C++", "前端", "后端", "算法", "AI", "大模型", "安全", "测试", "产品", "数据", "管培", "银行", "央企", "国企", "事业")) {
            if (lower.contains(kw.toLowerCase(Locale.ROOT))) {
                q.setKeyword(kw);
                break;
            }
        }
        if (question.contains("15k") || question.contains("15K") || question.contains("15K以上")) {
            q.setSalaryMin(15000);
        } else if (question.contains("20k") || question.contains("20K")) {
            q.setSalaryMin(20000);
        }
        if (useProfile && !StringUtils.hasText(q.getCity()) && !StringUtils.hasText(q.getKeyword())) {
            UserPreference pref = userService.getOrCreatePreference(userId);
            if (StringUtils.hasText(pref.getTargetCities())) {
                String firstCity = pref.getTargetCities().split("[,，\\s]+")[0].trim();
                if (StringUtils.hasText(firstCity)) q.setCity(firstCity);
            }
        }

        List<JobVO> rawList = jobMapper.selectJobPage(new Page<>(1, 24), q).getRecords();
        if (rawList.isEmpty() && StringUtils.hasText(q.getCity())) {
            // 放宽城市仅按关键词再搜一次
            q.setCity(null);
            rawList = jobMapper.selectJobPage(new Page<>(1, 24), q).getRecords();
        }
        // 按企业+岗位标题去重，避免引用卡片重复展示同一单位同岗位
        Set<String> seenKeys = new LinkedHashSet<>();
        List<JobVO> list = new ArrayList<>();
        for (JobVO vo : rawList) {
            String compKey = vo.getCompanyId() != null ? String.valueOf(vo.getCompanyId()) : String.valueOf(vo.getCompanyName());
            String titleKey = vo.getTitle() != null ? vo.getTitle().trim().toLowerCase(Locale.ROOT) : "";
            if (seenKeys.add(compKey + "::" + titleKey)) {
                list.add(vo);
                if (list.size() >= 8) break;
            }
        }
        if (loadSkills) {
            for (JobVO vo : list) {
                vo.setSkills(jobSkillMapper.selectSkillNamesByJobId(vo.getId()));
            }
        }
        return list;
    }

    private String buildRuleDiagnosisText(AiMatchVO m) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("【本地规则匹配诊断报告】\n综合匹配度：%d / 100 分\n", m.getTotalScore()));
        sb.append(String.format("- 技能契合：%d/50  |  学历条件：%d/20  |  城市匹配：%d/15  |  薪资预期：%d/15\n\n",
                m.getSkillScore(), m.getEducationScore(), m.getCityScore(), m.getSalaryScore()));
        sb.append("一、契合优势：\n");
        m.getStrengths().forEach(s -> sb.append("• ").append(s).append("\n"));
        if (!m.getGaps().isEmpty()) {
            sb.append("\n二、技能与条件缺口：\n");
            m.getGaps().forEach(g -> sb.append("• ").append(g).append("\n"));
        }
        sb.append("\n三、求职与面试建议：\n");
        m.getSuggestions().forEach(s -> sb.append("• ").append(s).append("\n"));
        return sb.toString();
    }

    private List<String> splitChunks(String text, int size) {
        List<String> chunks = new ArrayList<>();
        for (int i = 0; i < text.length(); i += size) {
            chunks.add(text.substring(i, Math.min(text.length(), i + size)));
        }
        return chunks;
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
