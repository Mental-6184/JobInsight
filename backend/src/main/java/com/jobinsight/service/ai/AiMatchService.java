package com.jobinsight.service.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.dto.AiMatchRequest;
import com.jobinsight.dto.AiQaRequest;
import com.jobinsight.dto.JobQueryDTO;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.security.PromptGuard;
import com.jobinsight.service.AuditLogService;
import com.jobinsight.service.UserService;
import com.jobinsight.vo.AiMatchVO;
import com.jobinsight.vo.JobVO;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AiMatchService {

    private static final Map<String, Integer> EDU_RANK = Map.of(
            "不限", 0, "大专", 1, "本科", 2, "硕士", 3, "博士", 4
    );

    private static final List<String> CITY_DICT = List.of(
            "北京", "上海", "深圳", "杭州", "广州", "成都", "南京", "武汉", "西安",
            "苏州", "重庆", "长沙", "合肥", "天津", "郑州", "青岛", "厦门", "福州",
            "宁波", "无锡", "济南", "大连", "太原", "沈阳", "哈尔滨", "昆明", "南昌"
    );

    private static final List<String> KEYWORD_DICT = List.of(
            "Java", "Python", "Go", "C++", "Vue", "React", "TypeScript", "SQL", "MySQL", "Redis",
            "大模型", "LLM", "AI", "算法", "机器学习", "前端", "后端", "全栈", "测试", "测开",
            "产品", "运营", "数据", "安全", "运维", "嵌入式", "硬件", "芯片", "半导体",
            "管培", "财务", "审计", "法务", "人力", "HR", "设计", "UI"
    );

    private static final Pattern SALARY_K_PATTERN = Pattern.compile("(\\d{1,2})\\s*[kK]");
    private static final Pattern SALARY_W_YEAR_PATTERN = Pattern.compile("(\\d{2,3})\\s*[wW万](?:\\s*/\\s*年|年薪)?");

    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final JobSkillMapper jobSkillMapper;
    private final UserService userService;
    private final AiModelClient aiModelClient;
    private final AiModelConfigMapper modelConfigMapper;
    private final AiAgentPolicyMapper agentPolicyMapper;
    private final AiUsageLogMapper usageLogMapper;
    private final JobApplicationMapper jobApplicationMapper;
    private final SystemNoticeMapper systemNoticeMapper;
    private final JdbcTemplate jdbcTemplate;
    private final AuditLogService auditLogService;

    private final ExecutorService sseExecutor = Executors.newCachedThreadPool();

    private record ParsedIntent(
            List<String> cities,
            List<String> keywords,
            String companyType,
            String recruitBatch,
            String education,
            Integer salaryMin
    ) {}

    private record RankedJob(
            JobVO job,
            int totalScore,
            int skillScore,
            int eduScore,
            int cityScore,
            int salaryScore,
            List<String> matchedSkills,
            List<String> missingSkills
    ) {}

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
            item.put("thinkingEnabled", Integer.valueOf(1).equals(m.getThinkingEnabled()));
            item.put("reasoningEffort", m.getReasoningEffort());
            item.put("externalReady", aiModelClient.isModelConfigAvailable(m));
            item.put("description", m.getDescription());
            availableModels.add(item);
        }

        // 查询用户今日在各 Agent 的调用次数
        Map<String, Long> usedMap = queryTodayUsageByAgent(userId);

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
            item.put("todayUsed", usedMap.getOrDefault(a.getAgentCode(), 0L));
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

        JobVO vo = new JobVO();
        vo.setId(job.getId());
        vo.setTitle(job.getTitle());
        vo.setCompanyName(company != null ? company.getName() : "");
        vo.setCity(job.getCity());
        vo.setEducationReq(job.getEducationReq());
        vo.setSalaryParseStatus(job.getSalaryParseStatus());
        vo.setSalaryMax(job.getSalaryMax());
        vo.setSkills(jobSkills);

        RankedJob rj = scoreJobAgainstProfile(vo, userSkills, userEdu, userCity, userSalaryMin);

        List<String> strengths = new ArrayList<>();
        List<String> gaps = new ArrayList<>();
        List<String> suggestions = new ArrayList<>();

        if (!rj.matchedSkills().isEmpty()) strengths.add("已具备岗位核心技能：" + String.join("、", rj.matchedSkills()));
        if (rj.eduScore() == 20) strengths.add("学历条件（" + (userEdu == null ? "本科" : userEdu) + "）符合岗位要求");
        if (rj.cityScore() == 15) strengths.add("工作城市（" + job.getCity() + "）与意向城市一致");

        if (!rj.missingSkills().isEmpty()) {
            gaps.add("待补充技术栈：" + String.join("、", rj.missingSkills()));
            suggestions.add("建议结合岗位 JD 重点复习 " + String.join("、", rj.missingSkills().subList(0, Math.min(3, rj.missingSkills().size()))) + " 并准备相关项目案例。");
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
                .totalScore(rj.totalScore())
                .skillScore(rj.skillScore())
                .educationScore(rj.eduScore())
                .cityScore(rj.cityScore())
                .salaryScore(rj.salaryScore())
                .matchedSkills(rj.matchedSkills())
                .missingSkills(rj.missingSkills())
                .strengths(strengths)
                .gaps(gaps)
                .suggestions(suggestions)
                .aiAvailable(aiModelClient.isAvailable() || findDefaultExternalModel() != null)
                .disclaimer("匹配结果基于规则打分与岗位公开描述生成，仅供参考。")
                .build();
    }

    public SseEmitter streamDiagnose(Long userId, Long jobId, AiMatchRequest req) {
        SseEmitter emitter = new SseEmitter(120_000L);
        AiMatchVO match = calculateMatch(userId, jobId, req);
        Job job = jobMapper.selectById(jobId);

        sseExecutor.submit(() -> {
            long startNs = System.nanoTime();
            try {
                boolean llmOk = false;
                AiModelConfig defaultExternal = findDefaultExternalModel();
                String sysPrompt = "你是高校校招职业规划顾问。请根据用户与岗位的匹配分项数据与 JD 原文，输出简洁专业的中文 Markdown 分析：1. 契合优势 2. 技能缺口 3. 简历改写与面试准备建议。禁止编造未提供的岗位薪资或要求。";
                String userPrompt = String.format("岗位：%s（%s，%s，%s，学历：%s，截止：%s）\n总分：%d/100（技能%d/50，学历%d/20，城市%d/15，薪资%d/15）\n已匹配技能：%s\n缺失技能：%s\n岗位亮点：%s\nJD摘要：%s",
                        match.getJobTitle(), match.getCompanyName(), job.getCity(), job.getSalaryRaw(),
                        job.getEducationReq(), job.getDeadlineRaw(),
                        match.getTotalScore(), match.getSkillScore(), match.getEducationScore(),
                        match.getCityScore(), match.getSalaryScore(),
                        match.getMatchedSkills(), match.getMissingSkills(),
                        job.getHighlights(), truncate(job.getJdClean(), 800));
                boolean externalAttempted = false;
                if (defaultExternal != null) {
                    externalAttempted = true;
                    AiModelClient.StreamResult sr = aiModelClient.streamChatWithConfig(defaultExternal, sysPrompt, userPrompt, emitter);
                    llmOk = sr.success();
                    recordUsage(userId, "DIAGNOSE", defaultExternal.getId(), defaultExternal.getModelId(),
                            defaultExternal.getProvider(), sr.promptTokens(), sr.completionTokens(),
                            sr.totalTokens(), sr.latencyMs(), sr.success() ? "SUCCESS" : "ERROR", sr.errorMsg());
                } else if (aiModelClient.isAvailable()) {
                    externalAttempted = true;
                    AiModelClient.StreamResult sr = aiModelClient.streamChat(sysPrompt, userPrompt, emitter);
                    llmOk = sr.success();
                    recordUsage(userId, "DIAGNOSE", null, aiModelClient.getEnvModel(),
                            aiModelClient.getEnvProvider(), sr.promptTokens(), sr.completionTokens(),
                            sr.totalTokens(), sr.latencyMs(), sr.success() ? "SUCCESS" : "ERROR", sr.errorMsg());
                }
                if (!llmOk) {
                    String fallback = buildRuleDiagnosisText(match);
                    for (String chunk : splitChunks(fallback, 24)) {
                        emitter.send(SseEmitter.event().name("chunk").data(chunk));
                        Thread.sleep(20);
                    }
                    if (!externalAttempted) {
                        int latency = (int) ((System.nanoTime() - startNs) / 1_000_000L);
                        recordUsage(userId, "DIAGNOSE", null, "rule-engine-v2", "LOCAL_RULE",
                                0, 0, 0, latency, "FALLBACK", null);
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
        String injectionReason = PromptGuard.detectInjectionReason(req.getQuestion());
        if (injectionReason != null) {
            auditLogService.record("AI", "PROMPT_INJECTION_BLOCKED", "ai_qa", String.valueOf(userId),
                    injectionReason, "BLOCKED");
            throw new BusinessException(400, "检测到疑似提示词注入或越权指令，安全策略已拦截该请求");
        }
        if ("chat".equalsIgnoreCase(req.getChatMode())) {
            return streamFreeChat(userId, userRoles, req);
        }
        String agentCode = StringUtils.hasText(req.getAgentCode()) ? req.getAgentCode().trim() : "JOB_RAG";
        AiAgentPolicy policy = agentPolicyMapper.selectOne(
                new LambdaQueryWrapper<AiAgentPolicy>().eq(AiAgentPolicy::getAgentCode, agentCode)
        );
        if (policy == null) {
            policy = agentPolicyMapper.selectOne(
                    new LambdaQueryWrapper<AiAgentPolicy>().eq(AiAgentPolicy::getAgentCode, "JOB_RAG")
            );
        }
        boolean isAdmin = userRoles != null && (userRoles.contains("ROLE_SUPER_ADMIN") || userRoles.contains("ROLE_ADMIN"));
        if (policy != null && (!Integer.valueOf(1).equals(policy.getEnabled()) || !isRolePermitted(policy.getAllowedRoles(), userRoles))) {
            throw new BusinessException(403, "当前账号角色暂无权限使用该 AI Agent 模块，请联系管理员授权");
        }

        final String effectiveAgentCode = policy != null ? policy.getAgentCode() : agentCode;
        final String effectiveAgentName = policy != null ? policy.getAgentName() : "校招岗位检索 Agent";

        // 真正落实 dailyQuota 配额校验（管理员豁免）
        if (!isAdmin && policy != null && policy.getDailyQuota() != null && policy.getDailyQuota() > 0) {
            long todayUsed = queryTodayUsageForAgent(userId, effectiveAgentCode);
            if (todayUsed >= policy.getDailyQuota()) {
                throw new BusinessException(429,
                        "今日「" + effectiveAgentName + "」调用次数已达上限（" + todayUsed + "/" + policy.getDailyQuota() + " 次），请明日再试");
            }
        }

        AiModelConfig selectedModel = resolveModel(req.getModelId(), policy != null ? policy.getDefaultModelId() : null, userRoles);
        Set<String> allowedDbs = policy != null
                ? new LinkedHashSet<>(parseCsv(policy.getAllowedDatabases()))
                : Set.of("job", "company", "job_skill");

        final AiAgentPolicy activePolicy = policy;
        final List<AiQaRequest.ChatMessage> history = req.getHistory() != null ? req.getHistory() : List.of();

        SseEmitter emitter = new SseEmitter(120_000L);
        sseExecutor.submit(() -> {
            long startNs = System.nanoTime();
            try {
                List<String> steps = new ArrayList<>();
                List<Map<String, Object>> toolSteps = new ArrayList<>();

                // 工具 0：多维意图解析（城市、多关键词、企业性质、批次、学历、薪资阈值）
                long t0 = System.nanoTime();
                ParsedIntent intent = parseIntent(req.getQuestion());
                String intentSummary = describeIntent(intent);
                toolSteps.add(toolStep("intent_parser", "多维意图解析", intentSummary, intent.cities().size() + intent.keywords().size(), msSince(t0)));
                steps.add("意图解析：" + intentSummary);

                // 工具 1：多条件真实岗位检索（含 JD 亮点、内推码、投递链接）
                List<JobVO> retrieved = List.of();
                Map<Long, String> jdSnippetMap = new HashMap<>();
                if (allowedDbs.contains("job")) {
                    long t1 = System.nanoTime();
                    if ("CAREER_PLANNER".equals(effectiveAgentCode)) {
                        retrieved = toolQueryUpcomingDeadlines(intent, allowedDbs.contains("job_skill"));
                        toolSteps.add(toolStep("upcoming_deadlines_sql", "截止日期倒序检索", "deadline_date >= 今天", retrieved.size(), msSince(t1)));
                        steps.add("查询 `job` 即将截止岗位：命中 " + retrieved.size() + " 条");
                    } else {
                        retrieved = toolSearchJobs(intent, userId, allowedDbs.contains("user_profile"), allowedDbs.contains("job_skill"));
                        toolSteps.add(toolStep("search_jobs_rag", "多条件岗位库 RAG", intentSummary, retrieved.size(), msSince(t1)));
                        steps.add("检索 `job` 真实岗位库：命中 " + retrieved.size() + " 条在招岗位");
                    }
                    if (!retrieved.isEmpty()) {
                        jdSnippetMap = loadJobJdSnippets(retrieved.stream().map(JobVO::getId).toList());
                    }
                } else {
                    steps.add("跳过 `job` 岗位库（管理员未授予该 Agent 权限）");
                }

                // 工具 2：个人画像读取与简历匹配四维排序（RESUME_MATCH 专属深度增强）
                UserProfile profile = null;
                UserPreference pref = null;
                List<RankedJob> rankedJobs = List.of();
                if (allowedDbs.contains("user_profile")) {
                    long t2 = System.nanoTime();
                    profile = userService.getOrCreateProfile(userId);
                    pref = userService.getOrCreatePreference(userId);
                    List<String> uSkills = userService.parseSkills(profile.getSkillsJson());
                    if ("RESUME_MATCH".equals(effectiveAgentCode) && !retrieved.isEmpty()) {
                        rankedJobs = toolRankJobsForProfile(retrieved, uSkills, profile.getEducation(),
                                pref.getTargetCities(), pref.getExpectedSalaryMin());
                        retrieved = rankedJobs.stream().map(RankedJob::job).toList();
                        toolSteps.add(toolStep("profile_match_rank", "四维匹配打分排序",
                                "技能+学历+城市+薪资", rankedJobs.size(), msSince(t2)));
                        steps.add("执行四维画像打分排序：已按契合度降序排列 " + rankedJobs.size() + " 个岗位");
                    } else {
                        toolSteps.add(toolStep("read_user_profile", "读取求职者画像",
                                (profile.getEducation() != null ? profile.getEducation() : "本科") + " · " + uSkills.size() + " 项技能",
                                uSkills.size(), msSince(t2)));
                        steps.add("读取 `user_profile`：已注入学历、专业、技能与意向");
                    }
                }

                // 工具 3：市场薪资与企业性质 SQL 聚合对比（COMPANY_COMPARE 专属）
                List<Map<String, Object>> typeStats = List.of();
                List<Map<String, Object>> cityStats = List.of();
                if ("COMPANY_COMPARE".equals(effectiveAgentCode) && allowedDbs.contains("company")) {
                    long t3 = System.nanoTime();
                    typeStats = toolQueryCompanyTypeStats(intent.cities());
                    cityStats = toolQueryCityStats(intent.cities());
                    toolSteps.add(toolStep("market_stats_sql", "企业与城市薪酬聚合 SQL",
                            intent.cities().isEmpty() ? "全国 Top 城市基准" : String.join("/", intent.cities()),
                            typeStats.size() + cityStats.size(), msSince(t3)));
                    steps.add("聚合 `company`/`job` 薪酬统计：生成 " + typeStats.size() + " 类企业性质与 " + cityStats.size() + " 个城市均值");
                }

                // 工具 4：个人投递看板关联岗位明细（CAREER_PLANNER / 看板授权时真实 JOIN job+company）
                List<Map<String, Object>> appDetails = List.of();
                if (allowedDbs.contains("job_application")) {
                    long t4 = System.nanoTime();
                    appDetails = toolQueryUserApplicationsWithJobs(userId);
                    toolSteps.add(toolStep("read_applications_sql", "关联投递看板明细", "JOIN job & company", appDetails.size(), msSince(t4)));
                    steps.add("读取 `job_application` 看板：已关联 " + appDetails.size() + " 条真实投递记录");
                }

                // 工具 5：最新公告
                List<SystemNotice> notices = List.of();
                if (allowedDbs.contains("system_notice")) {
                    notices = systemNoticeMapper.selectList(
                            new LambdaQueryWrapper<SystemNotice>()
                                    .eq(SystemNotice::getStatus, "PUBLISHED")
                                    .orderByDesc(SystemNotice::getPublishedAt)
                                    .last("LIMIT 3")
                    );
                }

                if (!history.isEmpty()) {
                    steps.add("注入多轮对话记忆：携带最近 " + Math.min(history.size(), 10) + " 条上下文消息");
                }

                Map<String, Object> trace = new LinkedHashMap<>();
                trace.put("agentCode", effectiveAgentCode);
                trace.put("agentName", effectiveAgentName);
                trace.put("modelName", selectedModel != null ? selectedModel.getName() : "内置规则推理引擎");
                trace.put("authorizedDatabases", new ArrayList<>(allowedDbs));
                trace.put("steps", steps);
                trace.put("toolSteps", toolSteps);
                emitter.send(SseEmitter.event().name("trace").data(trace));

                String context = buildAgentContext(retrieved, jdSnippetMap, rankedJobs, typeStats, cityStats,
                        profile, pref, appDetails, notices, allowedDbs);

                boolean llmOk = false;
                String baseSys = (activePolicy != null && StringUtils.hasText(activePolicy.getSystemPrompt()))
                        ? activePolicy.getSystemPrompt()
                        : "你是 JobInsight 校招智能体助手，必须严格依据授权数据库与统计工具返回的真实数据回答。";
                String sysPrompt = baseSys + "\n回答规范：\n"
                        + "1. 使用清晰的中文 Markdown（标题、加粗要点、必要时用 Markdown 表格做横向对比）。\n"
                        + "2. 严禁编造任何未在上下文中出现的企业、薪资、截止日期或内推码。\n"
                        + "3. 结合用户多轮对话上下文直接回应追问，给出可执行下一步建议。";
                String userPrompt = "用户当前问题：" + req.getQuestion() + "\n\n【后端工具实时查询的真实数据上下文】\n" + context;

                boolean externalAttempted = false;
                if (selectedModel != null && aiModelClient.isModelConfigAvailable(selectedModel)) {
                    externalAttempted = true;
                    AiModelClient.StreamResult sr = aiModelClient.streamChatWithConfig(selectedModel, sysPrompt, history, userPrompt, emitter);
                    llmOk = sr.success();
                    recordUsage(userId, effectiveAgentCode, selectedModel.getId(), selectedModel.getModelId(),
                            selectedModel.getProvider(), sr.promptTokens(), sr.completionTokens(),
                            sr.totalTokens(), sr.latencyMs(), sr.success() ? "SUCCESS" : "ERROR", sr.errorMsg());
                } else if (aiModelClient.isAvailable() && (selectedModel == null || !"LOCAL_RULE".equalsIgnoreCase(selectedModel.getProvider()))) {
                    externalAttempted = true;
                    AiModelClient.StreamResult sr = aiModelClient.streamChat(sysPrompt, history, userPrompt, emitter);
                    llmOk = sr.success();
                    recordUsage(userId, effectiveAgentCode, null, aiModelClient.getEnvModel(),
                            aiModelClient.getEnvProvider(), sr.promptTokens(), sr.completionTokens(),
                            sr.totalTokens(), sr.latencyMs(), sr.success() ? "SUCCESS" : "ERROR", sr.errorMsg());
                }

                if (!llmOk) {
                    String localReply = buildLocalAgentReply(effectiveAgentCode, req.getQuestion(), retrieved, rankedJobs,
                            typeStats, cityStats, profile, appDetails, notices, allowedDbs);
                    for (String chunk : splitChunks(localReply, 28)) {
                        emitter.send(SseEmitter.event().name("chunk").data(chunk));
                        Thread.sleep(14);
                    }
                    if (!externalAttempted) {
                        int latency = (int) ((System.nanoTime() - startNs) / 1_000_000L);
                        recordUsage(userId, effectiveAgentCode,
                                selectedModel != null ? selectedModel.getId() : null,
                                "rule-engine-v2", "LOCAL_RULE",
                                0, 0, 0, latency, "FALLBACK", null);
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

    /**
     * 自由对话模式：直连所选大模型，跳过强制数据库检索与工具限制，像正常 LLM 聊天一样回答任意问题
     */
    private SseEmitter streamFreeChat(Long userId, List<String> userRoles, AiQaRequest req) {
        AiModelConfig selectedModel = resolveModel(req.getModelId(), null, userRoles);
        final List<AiQaRequest.ChatMessage> history = req.getHistory() != null ? req.getHistory() : List.of();
        final String modelName = selectedModel != null ? selectedModel.getName() : "云端大模型";

        SseEmitter emitter = new SseEmitter(120_000L);
        sseExecutor.submit(() -> {
            long startNs = System.nanoTime();
            try {
                String sysPrompt = "你是 JobInsight（职析）智能助手，现在处于【自由对话模式】。请像一位博学、真诚、表达清晰的通用 AI 助手一样，直接回答用户的任何问题（包括技术/代码、面试八股、职业规划、文案润色、学习辅导、生活百科等）。\n"
                        + "要求：\n"
                        + "1. 使用清晰的中文 Markdown（必要时使用表格、代码块、列表）。\n"
                        + "2. 结合多轮上下文连贯作答，给出实用具体的建议或示例。\n"
                        + "3. 对不确定的实时/工商信息诚实说明，避免编造虚假数据。";

                boolean llmOk = false;
                if (selectedModel != null && aiModelClient.isModelConfigAvailable(selectedModel)) {
                    AiModelClient.StreamResult sr = aiModelClient.streamChatWithConfig(
                            selectedModel, sysPrompt, history, req.getQuestion(), emitter);
                    llmOk = sr.success();
                    recordUsage(userId, "FREE_CHAT", selectedModel.getId(), selectedModel.getModelId(),
                            selectedModel.getProvider(), sr.promptTokens(), sr.completionTokens(),
                            sr.totalTokens(), sr.latencyMs(), sr.success() ? "SUCCESS" : "ERROR", sr.errorMsg());
                } else if (aiModelClient.isAvailable() && (selectedModel == null || !"LOCAL_RULE".equalsIgnoreCase(selectedModel.getProvider()))) {
                    AiModelClient.StreamResult sr = aiModelClient.streamChat(sysPrompt, history, req.getQuestion(), emitter);
                    llmOk = sr.success();
                    recordUsage(userId, "FREE_CHAT", null, aiModelClient.getEnvModel(),
                            aiModelClient.getEnvProvider(), sr.promptTokens(), sr.completionTokens(),
                            sr.totalTokens(), sr.latencyMs(), sr.success() ? "SUCCESS" : "ERROR", sr.errorMsg());
                }

                if (!llmOk) {
                    String fallback = "当前未检测到可用的外部大模型连接，自由对话模式需要启用外部 LLM（如智谱 GLM-4-Flash-250414）。\n\n"
                            + "- 你可以切换至左侧 **「数据库智能体」** 模式继续使用本地规则检索；\n"
                            + "- 或联系管理员在 **「模型、配额与 Token 统计」** 中启用并配置 API Key。";
                    for (String chunk : splitChunks(fallback, 24)) {
                        emitter.send(SseEmitter.event().name("chunk").data(chunk));
                        Thread.sleep(14);
                    }
                    int latency = (int) ((System.nanoTime() - startNs) / 1_000_000L);
                    recordUsage(userId, "FREE_CHAT",
                            selectedModel != null ? selectedModel.getId() : null,
                            "rule-engine-v2", "LOCAL_RULE",
                            0, 0, 0, latency, "FALLBACK", null);
                }

                emitter.send(SseEmitter.event().name("done").data("[DONE]"));
                emitter.complete();
            } catch (Exception ex) {
                emitter.completeWithError(ex);
            }
        });
        return emitter;
    }

    // ==================== 真实多维意图解析与 SQL 工具箱 ====================

    private ParsedIntent parseIntent(String question) {
        String q = question != null ? question : "";
        String lower = q.toLowerCase(Locale.ROOT);

        List<String> cities = new ArrayList<>();
        for (String city : CITY_DICT) {
            if (q.contains(city)) cities.add(city);
        }

        List<String> keywords = new ArrayList<>();
        for (String kw : KEYWORD_DICT) {
            if (lower.contains(kw.toLowerCase(Locale.ROOT))) {
                if (!keywords.contains(kw)) keywords.add(kw);
                if (keywords.size() >= 3) break;
            }
        }

        // 若技术词典未命中（如“深圳华为岗位”“字节跳动春招”），提取剩余企业名/实体关键词避免宽泛乱匹配
        if (keywords.isEmpty() && StringUtils.hasText(q)) {
            String residual = q;
            for (String city : cities) {
                residual = residual.replace(city, " ");
            }
            residual = residual.replaceAll(
                    "(请帮我|帮我|请问|想问|查询|查一下|找一下|推荐|有哪些|有什么|有没有|最新的|最新|近期|目前|现在|在招的|在招|校招|秋招|春招|实习|岗位|职位|工作|机会|招聘|公司|企业|单位|薪资|待遇|要求|怎么样|如何|的|吗|呢|啊|吧|一下|给我|看看|列出|统计|[？?！!，,。.;；:：()（）\\s]+)",
                    " "
            ).trim();
            for (String token : residual.split("\\s+")) {
                String clean = token.trim();
                if (clean.length() >= 2 && clean.length() <= 16 && !keywords.contains(clean)) {
                    keywords.add(clean);
                    if (keywords.size() >= 2) break;
                }
            }
        }

        String companyType = null;
        if (q.contains("银行") || q.contains("农商") || q.contains("农信")) companyType = "银行";
        else if (q.contains("事业单位") || q.contains("事业编") || q.contains("研究院") || q.contains("研究所") || q.contains("高校")) companyType = "事业单位";
        else if (q.contains("央企") || q.contains("国企") || q.contains("央国企")) companyType = "央国企";
        else if (q.contains("外企") || q.contains("合资")) companyType = "外企/合资";
        else if (q.contains("民企") || q.contains("民营") || q.contains("大厂")) companyType = "民营企业";

        String recruitBatch = null;
        if (q.contains("实习") || q.contains("暑期")) recruitBatch = "实习";
        else if (q.contains("27届") || q.contains("秋招")) recruitBatch = "27届秋招";
        else if (q.contains("春招")) recruitBatch = "26届春招";

        String education = null;
        if (q.contains("博士")) education = "博士";
        else if (q.contains("硕士") || q.contains("研究生")) education = "硕士";
        else if (q.contains("大专") || q.contains("专科")) education = "大专";

        Integer salaryMin = null;
        Matcher mk = SALARY_K_PATTERN.matcher(q);
        if (mk.find()) {
            salaryMin = Integer.parseInt(mk.group(1)) * 1000;
        } else {
            Matcher mw = SALARY_W_YEAR_PATTERN.matcher(q);
            if (mw.find()) {
                int annualW = Integer.parseInt(mw.group(1));
                if (annualW >= 10 && annualW <= 120) {
                    salaryMin = (annualW * 10000) / 12;
                }
            }
        }
        return new ParsedIntent(cities, keywords, companyType, recruitBatch, education, salaryMin);
    }

    private String describeIntent(ParsedIntent intent) {
        List<String> parts = new ArrayList<>();
        if (!intent.cities().isEmpty()) parts.add("城市=" + String.join("/", intent.cities()));
        if (!intent.keywords().isEmpty()) parts.add("词=" + String.join("/", intent.keywords()));
        if (intent.companyType() != null) parts.add("性质=" + intent.companyType());
        if (intent.recruitBatch() != null) parts.add("批次=" + intent.recruitBatch());
        if (intent.education() != null) parts.add("学历=" + intent.education());
        if (intent.salaryMin() != null) parts.add("起薪≥" + (intent.salaryMin() / 1000) + "K");
        return parts.isEmpty() ? "综合校招宽泛检索" : String.join(" · ", parts);
    }

    private List<JobVO> toolSearchJobs(ParsedIntent intent, Long userId, boolean useProfile, boolean loadSkills) {
        List<String> cities = new ArrayList<>(intent.cities());
        List<String> keywords = new ArrayList<>(intent.keywords());

        if (useProfile && cities.isEmpty() && keywords.isEmpty() && intent.companyType() == null) {
            UserPreference pref = userService.getOrCreatePreference(userId);
            if (StringUtils.hasText(pref.getTargetCities())) {
                for (String c : pref.getTargetCities().split("[,，\\s]+")) {
                    if (StringUtils.hasText(c)) cities.add(c.trim());
                    if (cities.size() >= 2) break;
                }
            }
        }

        List<JobVO> merged = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();

        List<String> cityIter = cities.isEmpty() ? Collections.singletonList(null) : cities;
        List<String> kwIter = keywords.isEmpty() ? Collections.singletonList(null) : keywords;

        for (String city : cityIter) {
            for (String kw : kwIter) {
                JobQueryDTO q = buildBaseJobQuery(city, kw, intent);
                List<JobVO> batch = jobMapper.selectJobPage(new Page<>(1, 16), q).getRecords();
                appendUniqueJobs(merged, seenKeys, batch, 10);
                if (merged.size() >= 10) break;
            }
            if (merged.size() >= 10) break;
        }

        // 第 1 轮放宽：若严格组合 0 命中，放宽批次/薪资/学历再试
        if (merged.isEmpty() && (intent.salaryMin() != null || intent.recruitBatch() != null || intent.education() != null)) {
            JobQueryDTO relaxed = new JobQueryDTO();
            relaxed.setOnlyPublic(true);
            relaxed.setStatus("ACTIVE");
            relaxed.setCity(cities.isEmpty() ? null : cities.get(0));
            relaxed.setKeyword(keywords.isEmpty() ? null : keywords.get(0));
            relaxed.setCompanyType(intent.companyType());
            appendUniqueJobs(merged, seenKeys, jobMapper.selectJobPage(new Page<>(1, 12), relaxed).getRecords(), 8);
        }

        // 第 2 轮放宽：若仍 0 命中，放宽城市仅按关键词/企业性质搜
        if (merged.isEmpty() && !cities.isEmpty()) {
            JobQueryDTO wider = new JobQueryDTO();
            wider.setOnlyPublic(true);
            wider.setStatus("ACTIVE");
            wider.setKeyword(keywords.isEmpty() ? null : keywords.get(0));
            wider.setCompanyType(intent.companyType());
            appendUniqueJobs(merged, seenKeys, jobMapper.selectJobPage(new Page<>(1, 12), wider).getRecords(), 8);
        }

        if (loadSkills) {
            for (JobVO vo : merged) {
                vo.setSkills(jobSkillMapper.selectSkillNamesByJobId(vo.getId()));
            }
        }
        return merged;
    }

    private List<JobVO> toolQueryUpcomingDeadlines(ParsedIntent intent, boolean loadSkills) {
        StringBuilder sql = new StringBuilder("""
                SELECT j.id, j.company_id AS companyId, c.name AS companyName, c.industry, c.company_type AS companyType,
                       j.title, j.category, j.recruit_batch AS recruitBatch, j.city, j.salary_raw AS salaryRaw,
                       j.salary_min AS salaryMin, j.salary_max AS salaryMax, j.salary_parse_status AS salaryParseStatus,
                       j.education_req AS educationReq, j.deadline_raw AS deadlineRaw, j.deadline_date AS deadlineDate,
                       j.highlights, j.referral_code AS referralCode, j.apply_url AS applyUrl, j.status
                FROM job j
                INNER JOIN company c ON j.company_id = c.id AND c.deleted = 0
                WHERE j.deleted = 0 AND j.audit_status = 'APPROVED' AND j.status = 'ACTIVE'
                  AND j.deadline_date IS NOT NULL AND j.deadline_date >= CURDATE()
                """);
        List<Object> params = new ArrayList<>();
        if (!intent.cities().isEmpty()) {
            sql.append(" AND j.city = ?");
            params.add(intent.cities().get(0));
        }
        if (intent.companyType() != null) {
            sql.append(" AND c.company_type = ?");
            params.add(intent.companyType());
        }
        sql.append(" ORDER BY j.deadline_date ASC, j.id DESC LIMIT 10");

        List<JobVO> list = jdbcTemplate.query(sql.toString(), (rs, i) -> {
            JobVO vo = new JobVO();
            vo.setId(rs.getLong("id"));
            vo.setCompanyId(rs.getLong("companyId"));
            vo.setCompanyName(rs.getString("companyName"));
            vo.setIndustry(rs.getString("industry"));
            vo.setCompanyType(rs.getString("companyType"));
            vo.setTitle(rs.getString("title"));
            vo.setCategory(rs.getString("category"));
            vo.setRecruitBatch(rs.getString("recruitBatch"));
            vo.setCity(rs.getString("city"));
            vo.setSalaryRaw(rs.getString("salaryRaw"));
            vo.setSalaryMin((Integer) rs.getObject("salaryMin"));
            vo.setSalaryMax((Integer) rs.getObject("salaryMax"));
            vo.setSalaryParseStatus(rs.getString("salaryParseStatus"));
            vo.setEducationReq(rs.getString("educationReq"));
            vo.setDeadlineRaw(rs.getString("deadlineRaw"));
            java.sql.Date dd = rs.getDate("deadlineDate");
            if (dd != null) vo.setDeadlineDate(dd.toLocalDate());
            vo.setHighlights(rs.getString("highlights"));
            vo.setReferralCode(rs.getString("referralCode"));
            vo.setApplyUrl(rs.getString("applyUrl"));
            vo.setStatus(rs.getString("status"));
            return vo;
        }, params.toArray());

        // 对截止岗位同样执行跨源去重，避免重复卡片
        List<JobVO> deduped = new ArrayList<>();
        appendUniqueJobs(deduped, new LinkedHashSet<>(), list, 10);
        list = deduped;

        // 若没有带未来明确 deadline_date 的岗位，则回退展示最新核验在招岗位
        if (list.isEmpty()) {
            JobQueryDTO q = new JobQueryDTO();
            q.setOnlyPublic(true);
            q.setStatus("ACTIVE");
            q.setCity(intent.cities().isEmpty() ? null : intent.cities().get(0));
            list = jobMapper.selectJobPage(new Page<>(1, 8), q).getRecords();
        }
        if (loadSkills) {
            for (JobVO vo : list) {
                vo.setSkills(jobSkillMapper.selectSkillNamesByJobId(vo.getId()));
            }
        }
        return list;
    }

    private List<Map<String, Object>> toolQueryCompanyTypeStats(List<String> cities) {
        StringBuilder sql = new StringBuilder("""
                SELECT
                  COALESCE(NULLIF(c.company_type, ''), '其他企业') AS companyType,
                  COUNT(*) AS jobCount,
                  COUNT(DISTINCT c.id) AS companyCount,
                  ROUND(AVG(CASE WHEN j.salary_parse_status = 'PARSED' AND j.salary_max > 0 THEN (j.salary_min + j.salary_max) / 2 END)) AS avgSalary
                FROM job j
                INNER JOIN company c ON j.company_id = c.id AND c.deleted = 0
                WHERE j.deleted = 0 AND j.audit_status = 'APPROVED' AND j.status = 'ACTIVE'
                """);
        List<Object> params = new ArrayList<>();
        if (!cities.isEmpty()) {
            String ph = String.join(",", Collections.nCopies(cities.size(), "?"));
            sql.append(" AND j.city IN (").append(ph).append(")");
            params.addAll(cities);
        }
        sql.append(" GROUP BY COALESCE(NULLIF(c.company_type, ''), '其他企业') ORDER BY jobCount DESC LIMIT 8");
        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    private List<Map<String, Object>> toolQueryCityStats(List<String> cities) {
        StringBuilder sql = new StringBuilder("""
                SELECT
                  COALESCE(NULLIF(j.city, ''), '全国') AS city,
                  COUNT(*) AS jobCount,
                  COUNT(DISTINCT j.company_id) AS companyCount,
                  ROUND(AVG(CASE WHEN j.salary_parse_status = 'PARSED' AND j.salary_max > 0 THEN (j.salary_min + j.salary_max) / 2 END)) AS avgSalary
                FROM job j
                WHERE j.deleted = 0 AND j.audit_status = 'APPROVED' AND j.status = 'ACTIVE'
                """);
        List<Object> params = new ArrayList<>();
        if (!cities.isEmpty()) {
            String ph = String.join(",", Collections.nCopies(cities.size(), "?"));
            sql.append(" AND j.city IN (").append(ph).append(")");
            params.addAll(cities);
        }
        sql.append(" GROUP BY COALESCE(NULLIF(j.city, ''), '全国') ORDER BY jobCount DESC LIMIT 10");
        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    private List<Map<String, Object>> toolQueryUserApplicationsWithJobs(Long userId) {
        return jdbcTemplate.queryForList("""
                SELECT
                  a.job_id AS jobId,
                  a.status,
                  a.notes,
                  j.title AS jobTitle,
                  c.name AS companyName,
                  j.city,
                  j.salary_raw AS salaryRaw,
                  j.deadline_raw AS deadlineRaw
                FROM job_application a
                LEFT JOIN job j ON a.job_id = j.id
                LEFT JOIN company c ON j.company_id = c.id
                WHERE a.user_id = ?
                ORDER BY a.status_updated_at DESC
                LIMIT 15
                """, userId);
    }

    private List<RankedJob> toolRankJobsForProfile(List<JobVO> candidates, List<String> userSkills,
                                                   String userEdu, String targetCities, Integer expectedSalaryMin) {
        List<RankedJob> ranked = new ArrayList<>();
        for (JobVO vo : candidates) {
            ranked.add(scoreJobAgainstProfile(vo, userSkills, userEdu, targetCities, expectedSalaryMin));
        }
        ranked.sort(Comparator.comparingInt(RankedJob::totalScore).reversed());
        return ranked;
    }

    private RankedJob scoreJobAgainstProfile(JobVO vo, List<String> userSkills, String userEdu,
                                             String userCity, Integer userSalaryMin) {
        List<String> jobSkills = vo.getSkills() != null ? vo.getSkills() : List.of();
        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        Set<String> userSkillLower = new HashSet<>();
        for (String s : userSkills) {
            if (StringUtils.hasText(s)) userSkillLower.add(s.trim().toLowerCase(Locale.ROOT));
        }
        for (String js : jobSkills) {
            if (userSkillLower.contains(js.toLowerCase(Locale.ROOT))) matched.add(js);
            else missing.add(js);
        }

        // 职能方向一致性校验：防止研发/技术简历对销售/行政/市场等跨大类岗位打出虚高满分
        boolean userIsTech = isTechProfile(userSkillLower);
        String jobTrack = inferJobTrack(vo.getCategory(), vo.getTitle());
        boolean severeTrackMismatch = userIsTech && "NON_TECH_BIZ".equals(jobTrack);

        int skillScore;
        if (jobSkills.isEmpty()) {
            skillScore = severeTrackMismatch ? 8 : 24;
        } else {
            double rawRatio = (double) matched.size() / jobSkills.size();
            // 当岗位仅解析出 1 个技能词时避免 1/1 直接拿满 50 分
            double maxCap = jobSkills.size() == 1 ? 30.0 : (jobSkills.size() == 2 ? 42.0 : 50.0);
            skillScore = (int) Math.round(maxCap * rawRatio);
            if (severeTrackMismatch) {
                skillScore = Math.min(skillScore, 12);
            }
        }
        if (severeTrackMismatch && !missing.contains("岗位职能方向不匹配")) {
            missing.add(0, "岗位职能方向不匹配");
        }

        int reqRank = EDU_RANK.getOrDefault(vo.getEducationReq(), 2);
        int userRank = EDU_RANK.getOrDefault(userEdu, 2);
        int eduScore = userRank >= reqRank ? 20 : (reqRank - userRank == 1 ? 10 : 0);

        int cityScore = 8;
        if (StringUtils.hasText(userCity) && StringUtils.hasText(vo.getCity())) {
            cityScore = userCity.contains(vo.getCity()) ? 15 : 5;
        }

        int salaryScore = 10;
        if (userSalaryMin != null && "PARSED".equals(vo.getSalaryParseStatus()) && vo.getSalaryMax() != null) {
            salaryScore = vo.getSalaryMax() >= userSalaryMin ? 15 : 6;
        }

        int rawTotal = Math.min(100, skillScore + eduScore + cityScore + salaryScore);
        int total = severeTrackMismatch ? Math.min(rawTotal, 46) : rawTotal;
        return new RankedJob(vo, total, skillScore, eduScore, cityScore, salaryScore, matched, missing);
    }

    private boolean isTechProfile(Set<String> userSkillLower) {
        if (userSkillLower.isEmpty()) return false;
        Set<String> techSignals = Set.of(
                "java", "python", "c++", "go", "golang", "rust", "spring", "spring boot",
                "vue", "react", "typescript", "javascript", "mysql", "redis", "kafka",
                "docker", "kubernetes", "k8s", "linux", "pytorch", "tensorflow", "llm", "算法", "后端", "前端", "嵌入式"
        );
        for (String s : userSkillLower) {
            for (String sig : techSignals) {
                if (s.contains(sig)) return true;
            }
        }
        return false;
    }

    private String inferJobTrack(String category, String title) {
        String text = ((category == null ? "" : category) + " " + (title == null ? "" : title)).toLowerCase(Locale.ROOT);
        if (text.matches(".*(销售|客户经理|商务|bd|渠道|推广|地推|市场|营销|管培|行政|人事|hr|招聘专员|财务|会计|出纳|审计|法务|客服|教师|老师|教务|辅导员).*")
                && !text.matches(".*(售前技术|技术支持|研发|开发|算法|架构|工程师|测试|运维|数据).*")) {
            return "NON_TECH_BIZ";
        }
        if (text.matches(".*(研发|开发|算法|架构|后端|前端|全栈|测试|运维|嵌入式|芯片|硬件|数据|ai|大模型|java|python|c\\+\\+|go).*")) {
            return "TECH";
        }
        return "GENERAL";
    }

    private Map<Long, String> loadJobJdSnippets(List<Long> jobIds) {
        if (jobIds.isEmpty()) return Map.of();
        String ph = String.join(",", Collections.nCopies(jobIds.size(), "?"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, jd_clean AS jd FROM job WHERE id IN (" + ph + ")", jobIds.toArray());
        Map<Long, String> map = new HashMap<>();
        for (Map<String, Object> r : rows) {
            Long id = ((Number) r.get("id")).longValue();
            String jd = r.get("jd") != null ? String.valueOf(r.get("jd")) : "";
            if (StringUtils.hasText(jd)) map.put(id, truncate(jd.replaceAll("\\s+", " ").trim(), 160));
        }
        return map;
    }

    private JobQueryDTO buildBaseJobQuery(String city, String keyword, ParsedIntent intent) {
        JobQueryDTO q = new JobQueryDTO();
        q.setOnlyPublic(true);
        q.setStatus("ACTIVE");
        q.setCity(city);
        q.setKeyword(keyword);
        q.setCompanyType(intent.companyType());
        q.setRecruitBatch(intent.recruitBatch());
        q.setEducation(intent.education());
        q.setSalaryMin(intent.salaryMin());
        return q;
    }

    private void appendUniqueJobs(List<JobVO> target, Set<String> seenKeys, List<JobVO> incoming, int maxTotal) {
        for (JobVO vo : incoming) {
            String rawComp = vo.getCompanyName() != null ? vo.getCompanyName() : String.valueOf(vo.getCompanyId());
            String compKey = rawComp.replaceAll("[\\s（）()·\\-_]+", "").toLowerCase(Locale.ROOT);
            String titleKey = vo.getTitle() != null ? vo.getTitle().trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT) : "";
            String cityKey = vo.getCity() != null ? vo.getCity().trim().toLowerCase(Locale.ROOT) : "";
            if (seenKeys.add(compKey + "::" + titleKey + "::" + cityKey)) {
                target.add(vo);
                if (target.size() >= maxTotal) return;
            }
        }
    }

    private Map<String, Long> queryTodayUsageByAgent(Long userId) {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT agent_code AS agentCode, COUNT(*) AS cnt FROM ai_usage_log WHERE user_id = ? AND created_at >= ? GROUP BY agent_code",
                userId, todayStart
        );
        Map<String, Long> map = new HashMap<>();
        for (Map<String, Object> r : rows) {
            map.put(String.valueOf(r.get("agentCode")), ((Number) r.get("cnt")).longValue());
        }
        return map;
    }

    private long queryTodayUsageForAgent(Long userId, String agentCode) {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        Long cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_usage_log WHERE user_id = ? AND agent_code = ? AND created_at >= ?",
                Long.class, userId, agentCode, todayStart
        );
        return cnt == null ? 0L : cnt;
    }

    private Map<String, Object> toolStep(String tool, String label, String detail, int count, int latencyMs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tool", tool);
        m.put("label", label);
        m.put("detail", detail);
        m.put("count", count);
        m.put("latencyMs", latencyMs);
        return m;
    }

    private int msSince(long startNs) {
        return (int) Math.max(1, (System.nanoTime() - startNs) / 1_000_000L);
    }

    // ==================== 上下文拼装与本地降级回复 ====================

    private String buildAgentContext(List<JobVO> retrieved, Map<Long, String> jdMap, List<RankedJob> rankedJobs,
                                     List<Map<String, Object>> typeStats, List<Map<String, Object>> cityStats,
                                     UserProfile profile, UserPreference pref,
                                     List<Map<String, Object>> appDetails, List<SystemNotice> notices,
                                     Set<String> allowedDbs) {
        StringBuilder sb = new StringBuilder();

        if (allowedDbs.contains("user_profile") && profile != null) {
            sb.append("### 求职者个人画像\n")
                    .append("- 院校：").append(safe(profile.getSchool(), "未填"))
                    .append(" | 学历：").append(safe(profile.getEducation(), "本科"))
                    .append(" | 专业：").append(safe(profile.getMajor(), "未填"))
                    .append(" | 届别：").append(profile.getGraduationYear() != null ? profile.getGraduationYear() : "未填").append("\n")
                    .append("- 核心技能：").append(userService.parseSkills(profile.getSkillsJson())).append("\n")
                    .append("- 意向城市：").append(pref != null ? safe(pref.getTargetCities(), "不限") : "不限")
                    .append(" | 期望起薪：").append(pref != null && pref.getExpectedSalaryMin() != null ? pref.getExpectedSalaryMin() + "元/月" : "不限").append("\n");
            if (StringUtils.hasText(profile.getResumeText())) {
                sb.append("- 简历正文摘要：").append(truncate(profile.getResumeText().replaceAll("\\s+", " "), 400)).append("\n");
            }
            sb.append("\n");
        }

        if (!typeStats.isEmpty()) {
            sb.append("### 数据库实时统计：按企业性质\n");
            for (Map<String, Object> r : typeStats) {
                sb.append(String.format("- %s：在招 %s 岗 / %s 家企业 | 平均解析月薪 %s\n",
                        r.get("companyType"), r.get("jobCount"), r.get("companyCount"),
                        r.get("avgSalary") != null ? r.get("avgSalary") + "元/月" : "暂无解析均值"));
            }
            sb.append("\n");
        }

        if (!cityStats.isEmpty()) {
            sb.append("### 数据库实时统计：按城市\n");
            for (Map<String, Object> r : cityStats) {
                sb.append(String.format("- %s：在招 %s 岗 / %s 家企业 | 平均解析月薪 %s\n",
                        r.get("city"), r.get("jobCount"), r.get("companyCount"),
                        r.get("avgSalary") != null ? r.get("avgSalary") + "元/月" : "暂无解析均值"));
            }
            sb.append("\n");
        }

        if (allowedDbs.contains("job_application") && !appDetails.isEmpty()) {
            sb.append("### 个人投递进度看板（").append(appDetails.size()).append(" 条）\n");
            for (Map<String, Object> a : appDetails) {
                sb.append(String.format("- [%s] %s · %s（%s｜%s｜截止：%s）\n",
                        a.get("status"), safe(a.get("companyName"), "企业"), safe(a.get("jobTitle"), "岗位"),
                        safe(a.get("city"), "全国"), safe(a.get("salaryRaw"), "面议"), safe(a.get("deadlineRaw"), "招满为止")));
            }
            sb.append("\n");
        }

        if (allowedDbs.contains("job") && !retrieved.isEmpty()) {
            sb.append("### 真实岗位库检索结果（共 ").append(retrieved.size()).append(" 条）\n");
            Map<Long, RankedJob> rankMap = new HashMap<>();
            for (RankedJob rj : rankedJobs) rankMap.put(rj.job().getId(), rj);

            for (JobVO j : retrieved) {
                RankedJob rj = rankMap.get(j.getId());
                String scoreStr = rj != null
                        ? String.format(" | 四维匹配分:%d/100(命中%s,缺%s)", rj.totalScore(), rj.matchedSkills(), rj.missingSkills())
                        : "";
                sb.append(String.format("- [岗位ID:%d] %s | %s | 性质:%s | 城市:%s | 薪资:%s | 学历:%s | 批次:%s | 截止:%s%s\n",
                        j.getId(), j.getCompanyName(), j.getTitle(), safe(j.getCompanyType(), "未知"),
                        safe(j.getCity(), "全国"), safe(j.getSalaryRaw(), "面议"),
                        safe(j.getEducationReq(), "本科"), safe(j.getRecruitBatch(), "校招"),
                        safe(j.getDeadlineRaw(), "招满为止"), scoreStr));
                if (StringUtils.hasText(j.getHighlights()) || StringUtils.hasText(j.getReferralCode())) {
                    sb.append("  亮点/内推：").append(safe(j.getHighlights(), "无"))
                            .append(StringUtils.hasText(j.getReferralCode()) ? " | 内推码:" + j.getReferralCode() : "").append("\n");
                }
                String jd = jdMap.get(j.getId());
                if (StringUtils.hasText(jd)) {
                    sb.append("  JD摘要：").append(jd).append("\n");
                }
            }
        }

        if (allowedDbs.contains("system_notice") && !notices.isEmpty()) {
            sb.append("\n### 最新校招公告\n");
            for (SystemNotice n : notices) {
                sb.append("- ").append(n.getTitle()).append("：").append(truncate(n.getContent(), 160)).append("\n");
            }
        }
        return sb.toString();
    }

    private String buildLocalAgentReply(String agentCode, String question, List<JobVO> retrieved,
                                        List<RankedJob> rankedJobs, List<Map<String, Object>> typeStats,
                                        List<Map<String, Object>> cityStats, UserProfile profile,
                                        List<Map<String, Object>> appDetails, List<SystemNotice> notices,
                                        Set<String> allowedDbs) {
        StringBuilder sb = new StringBuilder();
        if (!allowedDbs.contains("job")) {
            return "当前 Agent 暂未获得 `job`（校招岗位主库）读取权限，请联系系统管理员在「AI 模型与 Agent 权限」中开启对应数据库授权。";
        }
        if ("COMPANY_COMPARE".equals(agentCode) && (!typeStats.isEmpty() || !cityStats.isEmpty())) {
            sb.append("### 市场薪酬与企业性质实时对比（本地统计兜底）\n\n");
            if (!typeStats.isEmpty()) {
                sb.append("| 企业性质 | 在招岗位 | 覆盖企业 | 平均解析月薪 |\n|---|---|---|---|\n");
                for (Map<String, Object> r : typeStats) {
                    sb.append(String.format("| %s | %s | %s | %s |\n",
                            r.get("companyType"), r.get("jobCount"), r.get("companyCount"),
                            r.get("avgSalary") != null ? r.get("avgSalary") + " 元" : "面议为主"));
                }
                sb.append("\n");
            }
            if (!cityStats.isEmpty()) {
                sb.append("| 城市 | 在招岗位 | 覆盖企业 | 平均解析月薪 |\n|---|---|---|---|\n");
                for (Map<String, Object> r : cityStats) {
                    sb.append(String.format("| %s | %s | %s | %s |\n",
                            r.get("city"), r.get("jobCount"), r.get("companyCount"),
                            r.get("avgSalary") != null ? r.get("avgSalary") + " 元" : "面议为主"));
                }
            }
            return sb.toString();
        }
        if ("RESUME_MATCH".equals(agentCode) && !rankedJobs.isEmpty()) {
            sb.append("### 简历四维匹配排序结果（本地引擎兜底）\n\n");
            for (RankedJob rj : rankedJobs) {
                sb.append(String.format("- **%s — %s**｜契合分：**%d/100**（城市:%s · %s）\n",
                        rj.job().getCompanyName(), rj.job().getTitle(), rj.totalScore(),
                        safe(rj.job().getCity(), "全国"), safe(rj.job().getSalaryRaw(), "面议")));
            }
            return sb.toString();
        }
        if ("CAREER_PLANNER".equals(agentCode)) {
            sb.append("### 校招冲刺与截止时间规划（本地引擎兜底）\n\n");
            if (!appDetails.isEmpty()) {
                sb.append("- **已同步个人投递看板**：共 ").append(appDetails.size()).append(" 条记录。\n");
            }
            if (!notices.isEmpty()) {
                sb.append("- **最新公告**：").append(notices.get(0).getTitle()).append("\n");
            }
            if (!retrieved.isEmpty()) {
                sb.append("\n**优先跟进截止岗位：**\n");
                for (JobVO j : retrieved.stream().limit(6).toList()) {
                    sb.append(String.format("- **%s** · %s｜截止：`%s`｜%s\n",
                            j.getCompanyName(), j.getTitle(), safe(j.getDeadlineRaw(), "招满为止"), safe(j.getCity(), "全国")));
                }
            }
            return sb.toString();
        }
        if (retrieved.isEmpty()) {
            return "当前真实岗位库暂未检索到与「" + question + "」匹配的在招岗位，建议放宽城市或关键词后重试。";
        }
        sb.append("已为您从真实岗位库检索到 **").append(retrieved.size()).append("** 条匹配岗位：\n\n");
        for (JobVO j : retrieved) {
            sb.append(String.format("- **%s — %s**\n  城市：`%s` · 薪资：**%s** · 学历：%s · 截止：%s\n",
                    j.getCompanyName(), j.getTitle(), safe(j.getCity(), "全国"),
                    safe(j.getSalaryRaw(), "薪资面议"), safe(j.getEducationReq(), "本科"),
                    safe(j.getDeadlineRaw(), "招满为止")));
        }
        return sb.toString();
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
            if (isRolePermitted(m.getAllowedRoles(), userRoles)) return m;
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
        if (userRoles != null && (userRoles.contains("ROLE_SUPER_ADMIN") || userRoles.contains("ROLE_ADMIN"))) return true;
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
        return Arrays.stream(csv.split("[,，\\s]+")).map(String::trim).filter(StringUtils::hasText).toList();
    }

    private String buildRuleDiagnosisText(AiMatchVO m) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("【本地规则匹配诊断报告】\n综合匹配度：**%d / 100 分**\n", m.getTotalScore()));
        sb.append(String.format("- 技能契合：%d/50 ｜ 学历条件：%d/20 ｜ 城市匹配：%d/15 ｜ 薪资预期：%d/15\n\n",
                m.getSkillScore(), m.getEducationScore(), m.getCityScore(), m.getSalaryScore()));
        sb.append("### 一、契合优势\n");
        m.getStrengths().forEach(s -> sb.append("- ").append(s).append("\n"));
        if (!m.getGaps().isEmpty()) {
            sb.append("\n### 二、技能与条件缺口\n");
            m.getGaps().forEach(g -> sb.append("- ").append(g).append("\n"));
        }
        sb.append("\n### 三、求职与面试建议\n");
        m.getSuggestions().forEach(s -> sb.append("- ").append(s).append("\n"));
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

    private String safe(Object o, String fallback) {
        if (o == null) return fallback;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? fallback : s;
    }

    private void recordUsage(Long userId, String agentCode, Long modelConfigId, String modelId,
                             String provider, int promptTokens, int completionTokens, int totalTokens,
                             int latencyMs, String status, String errorMsg) {
        try {
            AiUsageLog log = new AiUsageLog();
            log.setUserId(userId);
            log.setAgentCode(StringUtils.hasText(agentCode) ? agentCode : "JOB_RAG");
            log.setModelConfigId(modelConfigId);
            log.setModelId(StringUtils.hasText(modelId) ? modelId : "unknown");
            log.setProvider(StringUtils.hasText(provider) ? provider : "LOCAL_RULE");
            log.setPromptTokens(Math.max(0, promptTokens));
            log.setCompletionTokens(Math.max(0, completionTokens));
            log.setTotalTokens(Math.max(0, totalTokens > 0 ? totalTokens : promptTokens + completionTokens));
            log.setLatencyMs(Math.max(0, latencyMs));
            log.setStatus(status);
            log.setErrorMsg(errorMsg != null && errorMsg.length() > 240 ? errorMsg.substring(0, 240) : errorMsg);
            usageLogMapper.insert(log);
        } catch (Exception ignored) {
            // 用量日志记录失败不影响主流程响应
        }
    }
}
