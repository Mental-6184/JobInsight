package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.common.PageResult;
import com.jobinsight.dto.JobSaveDTO;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.security.JwtAuthenticationFilter;
import com.jobinsight.service.etl.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Slf4j
@Service
@RequiredArgsConstructor
public class AdminService {

    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final JobSkillMapper jobSkillMapper;
    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final UserProfileMapper userProfileMapper;
    private final UserPreferenceMapper userPreferenceMapper;
    private final JobApplicationMapper jobApplicationMapper;
    private final UserFavoriteMapper userFavoriteMapper;
    private final CommunityPostMapper communityPostMapper;
    private final SyncTaskLogMapper syncTaskLogMapper;
    private final AuditLogMapper auditLogMapper;
    private final SensitiveWordMapper sensitiveWordMapper;
    private final SystemNoticeMapper noticeMapper;
    private final SysConfigMapper configMapper;
    private final List<DataSourceAdapter> dataSourceAdapters;
    private final JobImportService jobImportService;
    private final UrlContentExtractorService urlContentExtractorService;
    private final AuditLogService auditLogService;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate stringRedisTemplate;

    private static final String LOGIN_FAIL_PREFIX = "auth:login:fail:";
    private static final int MAX_LOGIN_FAILURES = 5;
    private static final ObjectMapper SUMMARY_MAPPER = new ObjectMapper();
    private static final AtomicBoolean FEISHU_SYNC_RUNNING = new AtomicBoolean(false);
    private static final ExecutorService SYNC_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "feishu-sync-worker");
        t.setDaemon(true);
        return t;
    });
    private static volatile String cachedPythonCmd = null;

    public Job createOrUpdateJob(Long editJobId, JobSaveDTO dto, Long operatorId, String operatorName) {
        Job saved = jobImportService.saveManualJob(editJobId, dto, operatorId, operatorName);
        auditLogService.record("JOB", editJobId == null ? "CREATE_JOB" : "UPDATE_JOB",
                "job", String.valueOf(saved.getId()),
                dto.getCompanyName() + " - " + dto.getTitle(), "SUCCESS");
        return saved;
    }

    public JobSaveDTO getJobForEdit(Long jobId) {
        Job job = jobMapper.selectById(jobId);
        if (job == null) throw new BusinessException(404, "岗位不存在");
        Company comp = companyMapper.selectById(job.getCompanyId());
        List<String> skills = jobSkillMapper.selectSkillNamesByJobId(jobId);

        JobSaveDTO dto = new JobSaveDTO();
        if (comp != null) {
            dto.setCompanyName(comp.getName());
            dto.setIndustry(comp.getIndustry());
            dto.setCompanyType(comp.getCompanyType());
            dto.setCompanyScale(comp.getScale());
            dto.setCompanyWebsite(comp.getWebsite());
        }
        dto.setTitle(job.getTitle());
        dto.setCategory(job.getCategory());
        dto.setRecruitType(job.getRecruitType());
        dto.setRecruitBatch(job.getRecruitBatch());
        dto.setTargetGradYears(job.getTargetGradYears());
        dto.setProvince(job.getProvince());
        dto.setCity(job.getCity());
        dto.setDistrict(job.getDistrict());
        dto.setRawLocation(job.getRawLocation());
        dto.setSalaryRaw(job.getSalaryRaw());
        dto.setEducationReq(job.getEducationReq());
        dto.setExperienceReq(job.getExperienceReq());
        dto.setMajorReq(job.getMajorReq());
        dto.setHeadcount(job.getHeadcount());
        dto.setPublishDate(job.getPublishDate() != null ? job.getPublishDate().toString() : null);
        dto.setDeadlineRaw(job.getDeadlineRaw());
        dto.setReferralCode(job.getReferralCode());
        dto.setApplyMethod(job.getApplyMethod());
        dto.setApplyUrl(job.getApplyUrl());
        dto.setAnnouncementUrl(job.getAnnouncementUrl());
        dto.setHighlights(job.getHighlights());
        dto.setBonusPoints(job.getBonusPoints());
        dto.setJdClean(job.getJdClean());
        dto.setStatus(job.getStatus());
        dto.setAuditStatus(job.getAuditStatus());
        dto.setLinkParseStatus(job.getLinkParseStatus());
        dto.setSkills(skills);
        return dto;
    }

    public Job enrichJobFromLink(Long jobId) {
        Job job = jobMapper.selectById(jobId);
        if (job == null) throw new BusinessException(404, "岗位不存在");
        String targetUrl = StringUtils.hasText(job.getAnnouncementUrl()) ? job.getAnnouncementUrl() : job.getApplyUrl();
        if (!StringUtils.hasText(targetUrl)) {
            throw new BusinessException("该岗位未填写投递链接或公告原文链接，无法抓取");
        }
        JobSaveDTO parsed = urlContentExtractorService.parseUrlOrText(targetUrl, null);
        job.setLinkParseStatus(parsed.getLinkParseStatus());
        if (StringUtils.hasText(parsed.getJdClean()) && parsed.getJdClean().length() > 40) {
            String base = StringUtils.hasText(job.getJdClean()) ? job.getJdClean() : "";
            if (!base.contains("【原文链接抓取详情】")) {
                String merged = base.isEmpty() ? parsed.getJdClean() : (base + "\n\n【原文链接抓取详情】\n" + parsed.getJdClean());
                job.setJdRaw(merged);
                job.setJdClean(merged);
            }
        }
        if (!StringUtils.hasText(job.getMajorReq()) && StringUtils.hasText(parsed.getMajorReq())) {
            job.setMajorReq(parsed.getMajorReq());
        }
        if (!StringUtils.hasText(job.getDeadlineRaw()) && StringUtils.hasText(parsed.getDeadlineRaw())) {
            job.setDeadlineRaw(parsed.getDeadlineRaw());
            job.setDeadlineDate(JobCleanUtil.parseFlexibleDate(parsed.getDeadlineRaw()));
        }
        if (!StringUtils.hasText(job.getReferralCode()) && StringUtils.hasText(parsed.getReferralCode())) {
            job.setReferralCode(parsed.getReferralCode());
        }
        if (!StringUtils.hasText(job.getApplyMethod()) && StringUtils.hasText(parsed.getApplyMethod())) {
            job.setApplyMethod(parsed.getApplyMethod());
        }
        if (!StringUtils.hasText(job.getHighlights()) && StringUtils.hasText(parsed.getHighlights())) {
            job.setHighlights(parsed.getHighlights());
        }
        if (job.getPublishDate() == null && StringUtils.hasText(parsed.getPublishDate())) {
            LocalDate d = JobCleanUtil.parseFlexibleDate(parsed.getPublishDate());
            if (d != null) job.setPublishDate(d);
        }
        job.setLastVerifiedAt(LocalDateTime.now());
        jobMapper.updateById(job);
        if (parsed.getSkills() != null && !parsed.getSkills().isEmpty()) {
            jobImportService.saveJobSkills(job.getId(), job.getTitle(), job.getJdClean(), String.join(",", parsed.getSkills()));
        }
        auditLogService.record("JOB", "ENRICH_LINK", "job", String.valueOf(jobId),
                "status=" + parsed.getLinkParseStatus(), "SUCCESS");
        return job;
    }

    public SyncTaskLog startFeishuCrawlerSyncAsync(String sinceDate, boolean enrichLinks, int maxEnrich, String operatorName) {
        String effectiveSince = normalizeSinceDate(sinceDate);
        int safeMaxEnrich = enrichLinks ? Math.max(0, Math.min(maxEnrich, 150)) : 0;

        if (!FEISHU_SYNC_RUNNING.compareAndSet(false, true)) {
            throw new BusinessException(409, "已有飞书同步任务正在执行中，请等待当前任务完成后再试");
        }

        SyncTaskLog taskLog = createRunningSyncLog(
                "FEISHU_WEB",
                "飞书多维表格爬虫同步(>=" + effectiveSince + ")",
                "MANUAL",
                operatorName
        );
        SYNC_EXECUTOR.submit(() -> {
            try {
                executeFeishuCrawlerSync(taskLog, effectiveSince, enrichLinks, safeMaxEnrich);
            } finally {
                FEISHU_SYNC_RUNNING.set(false);
            }
        });
        return taskLog;
    }

    public SyncTaskLog runFeishuCrawlerSync(String sinceDate, boolean enrichLinks, String triggerType, String operatorName) {
        return runFeishuCrawlerSync(sinceDate, enrichLinks, 60, triggerType, operatorName);
    }

    public SyncTaskLog runFeishuCrawlerSync(String sinceDate, boolean enrichLinks, int maxEnrich, String triggerType, String operatorName) {
        String effectiveSince = normalizeSinceDate(sinceDate);
        int safeMaxEnrich = enrichLinks ? Math.max(0, Math.min(maxEnrich, 150)) : 0;

        if (!FEISHU_SYNC_RUNNING.compareAndSet(false, true)) {
            throw new BusinessException(409, "已有飞书同步任务正在执行中，请等待当前任务完成后再试");
        }
        try {
            SyncTaskLog taskLog = createRunningSyncLog(
                    "FEISHU_WEB",
                    "飞书多维表格爬虫同步(>=" + effectiveSince + ")",
                    triggerType,
                    operatorName
            );
            return executeFeishuCrawlerSync(taskLog, effectiveSince, enrichLinks, safeMaxEnrich);
        } finally {
            FEISHU_SYNC_RUNNING.set(false);
        }
    }

    private String normalizeSinceDate(String sinceDate) {
        if (StringUtils.hasText(sinceDate) && sinceDate.trim().matches("^\\d{4}-\\d{2}-\\d{2}$")) {
            return sinceDate.trim();
        }
        return "2026-10-01";
    }

    private SyncTaskLog createRunningSyncLog(String sourceType, String sourceName, String triggerType, String operatorName) {
        SyncTaskLog taskLog = new SyncTaskLog();
        taskLog.setSourceType(sourceType);
        taskLog.setSourceName(sourceName);
        taskLog.setTriggerType(triggerType);
        taskLog.setTriggeredBy(operatorName);
        taskLog.setStatus("RUNNING");
        taskLog.setTotalRead(0);
        taskLog.setInsertedCount(0);
        taskLog.setUpdatedCount(0);
        taskLog.setInvalidatedCount(0);
        taskLog.setFailedCount(0);
        taskLog.setStartedAt(LocalDateTime.now());
        syncTaskLogMapper.insert(taskLog);
        return taskLog;
    }

    private void markSyncFailed(SyncTaskLog taskLog, String reason) {
        taskLog.setStatus("FAILED");
        taskLog.setFinishedAt(LocalDateTime.now());
        if (taskLog.getStartedAt() != null) {
            taskLog.setDurationMs(Math.max(0L, Duration.between(taskLog.getStartedAt(), taskLog.getFinishedAt()).toMillis()));
        }
        String clean = reason == null ? "未知错误" : reason.trim().replaceAll("\\s+", " ");
        taskLog.setErrorSummary(clean.length() > 1900 ? clean.substring(0, 1900) : clean);
        syncTaskLogMapper.updateById(taskLog);
    }

    private String resolvePythonExecutable() {
        if (cachedPythonCmd != null) {
            return cachedPythonCmd;
        }
        List<String> candidates = new ArrayList<>();
        String envPy = System.getenv("FEISHU_PYTHON");
        if (StringUtils.hasText(envPy)) candidates.add(envPy.trim());
        candidates.add("python3");
        candidates.add("python");
        candidates.add("py");

        for (String bin : candidates) {
            try {
                Process p = new ProcessBuilder(bin, "--version").redirectErrorStream(true).start();
                boolean ok = p.waitFor(5, TimeUnit.SECONDS);
                if (ok && p.exitValue() == 0) {
                    cachedPythonCmd = bin;
                    return bin;
                }
                if (!ok) p.destroyForcibly();
            } catch (Exception ignored) {
                // try next candidate
            }
        }
        return null;
    }

    private SyncTaskLog executeFeishuCrawlerSync(SyncTaskLog taskLog, String effectiveSince, boolean enrichLinks, int maxEnrich) {
        Path script = urlContentExtractorService.resolveCollectorScript();
        if (script == null) {
            markSyncFailed(taskLog, "未找到采集脚本 collector/feishu_collector.py（可设置环境变量 FEISHU_COLLECTOR_SCRIPT）");
            auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(taskLog.getId()), "collector script missing", "FAIL");
            return taskLog;
        }
        String pythonCmd = resolvePythonExecutable();
        if (pythonCmd == null) {
            markSyncFailed(taskLog, "当前运行环境未安装 Python（需安装 python3 并安装 requests/beautifulsoup4）");
            auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(taskLog.getId()), "python not found", "FAIL");
            return taskLog;
        }

        Path outDir = script.getParent().resolve("output");
        Path tmpDir = outDir.resolve("tmp");
        String runTag = taskLog.getId() + "_" + UUID.randomUUID().toString().substring(0, 8);
        Path tmpJson = tmpDir.resolve("feishu_sync_" + runTag + ".json");
        Path tmpCsv = tmpDir.resolve("feishu_sync_" + runTag + ".csv");
        Path archiveJson = outDir.resolve("feishu_oct_2026_jobs.json");
        Path archiveCsv = outDir.resolve("feishu_jobs.csv");

        List<String> cmd = new ArrayList<>(List.of(
                pythonCmd, script.toString(),
                "--since", effectiveSince,
                "--out", tmpCsv.toString(),
                "--json-out", tmpJson.toString()
        ));
        if (enrichLinks && maxEnrich > 0) {
            cmd.add("--enrich-links");
            cmd.add("--max-enrich");
            cmd.add(String.valueOf(maxEnrich));
        }

        StringBuilder outputLog = new StringBuilder();
        try {
            Files.createDirectories(tmpDir);
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process proc = pb.start();

            // 使用独立线程实时排空 stdout/stderr，彻底杜绝缓冲区满或 readLine() 死锁导致超时失效
            Thread readerThread = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        synchronized (outputLog) {
                            if (outputLog.length() < 6000) {
                                outputLog.append(line).append("\n");
                            } else if (line.contains("[SUMMARY]") || line.contains("异常") || line.contains("失败") || line.contains("警告")) {
                                outputLog.append(line).append("\n");
                            }
                        }
                    }
                } catch (Exception ignored) {
                    // process destroyed or stream closed
                }
            }, "feishu-sync-log-" + taskLog.getId());
            readerThread.setDaemon(true);
            readerThread.start();

            boolean finished = proc.waitFor(240, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                readerThread.join(1500);
                markSyncFailed(taskLog, "飞书爬虫同步超时（超过 240 秒）。建议调小外链抓取数量或关闭外链抓取后重试。");
                auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(taskLog.getId()), "timeout 240s", "FAIL");
                return taskLog;
            }
            readerThread.join(3000);

            String logSnapshot;
            synchronized (outputLog) {
                logSnapshot = outputLog.toString().trim();
            }
            int exitCode = proc.exitValue();
            String summaryWarning = extractSummaryWarning(logSnapshot);

            if (exitCode != 0) {
                String snippet = logSnapshot.length() > 600 ? logSnapshot.substring(logSnapshot.length() - 600) : logSnapshot;
                markSyncFailed(taskLog, "采集脚本异常退出(code=" + exitCode + ")：" + (StringUtils.hasText(snippet) ? snippet : "无错误输出"));
                auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(taskLog.getId()), "exit=" + exitCode, "FAIL");
                return taskLog;
            }
            if (!Files.exists(tmpJson)) {
                markSyncFailed(taskLog, "飞书采集脚本未生成本次临时输出文件（拒绝使用历史旧缓存）：" + logSnapshot);
                auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(taskLog.getId()), "output missing", "FAIL");
                return taskLog;
            }

            List<JobImportRow> rows = jobImportService.parseJsonFile(tmpJson);
            if (!rows.isEmpty()) {
                try {
                    Files.copy(tmpJson, archiveJson, StandardCopyOption.REPLACE_EXISTING);
                    if (Files.exists(tmpCsv)) {
                        Files.copy(tmpCsv, archiveCsv, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (Exception ignored) {
                    // 归档备份失败不影响入库
                }
            }

            if (rows.isEmpty() && StringUtils.hasText(summaryWarning)) {
                markSyncFailed(taskLog, "未采集到有效岗位记录：" + summaryWarning);
                auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(taskLog.getId()), "empty rows with warning", "FAIL");
                return taskLog;
            }

            SyncTaskLog result = jobImportService.importRowsIntoExistingLog(
                    taskLog, rows, "FEISHU_WEB", taskLog.getSourceName(), summaryWarning);
            auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(result.getId()),
                    "since=" + effectiveSince + ", status=" + result.getStatus() + ", total=" + result.getTotalRead() + ", inserted=" + result.getInsertedCount(),
                    "FAILED".equals(result.getStatus()) ? "FAIL" : "SUCCESS");
            return result;
        } catch (Exception ex) {
            log.error("Feishu crawler sync failed", ex);
            markSyncFailed(taskLog, "执行飞书爬虫同步失败: " + ex.getMessage());
            auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(taskLog.getId()), ex.getMessage(), "FAIL");
            return taskLog;
        } finally {
            try { Files.deleteIfExists(tmpJson); } catch (Exception ignored) {}
            try { Files.deleteIfExists(tmpCsv); } catch (Exception ignored) {}
        }
    }

    private String extractSummaryWarning(String logSnapshot) {
        if (!StringUtils.hasText(logSnapshot)) return null;
        String[] lines = logSnapshot.split("\\r?\\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            int idx = line.indexOf("[SUMMARY]");
            if (idx >= 0) {
                try {
                    String json = line.substring(idx + "[SUMMARY]".length()).trim();
                    JsonNode node = SUMMARY_MAPPER.readTree(json);
                    int okTables = node.path("succeededTables").asInt(0);
                    int totalTables = node.path("totalTables").asInt(0);
                    JsonNode errs = node.path("errors");
                    List<String> msgs = new ArrayList<>();
                    if (errs.isArray() && errs.size() > 0) {
                        for (JsonNode e : errs) {
                            msgs.add(e.asText());
                        }
                    }
                    if (okTables < totalTables || !msgs.isEmpty()) {
                        return "飞书表成功 " + okTables + "/" + totalTables + "；" + String.join(" | ", msgs);
                    }
                } catch (Exception ignored) {
                    // ignore malformed summary line
                }
            }
        }
        return null;
    }

    public void updateJobAuditAndStatus(Long jobId, String auditStatus, String status) {
        Job job = jobMapper.selectById(jobId);
        if (job == null) throw new BusinessException(404, "岗位不存在");
        if (StringUtils.hasText(auditStatus)) job.setAuditStatus(auditStatus);
        if (StringUtils.hasText(status)) job.setStatus(status);
        job.setLastVerifiedAt(LocalDateTime.now());
        jobMapper.updateById(job);
        auditLogService.record("JOB", "UPDATE_STATUS", "job", String.valueOf(jobId),
                "auditStatus=" + job.getAuditStatus() + ", status=" + job.getStatus(), "SUCCESS");
    }

    public void deleteJob(Long jobId) {
        Job job = jobMapper.selectById(jobId);
        if (job == null) throw new BusinessException(404, "岗位不存在");
        jobMapper.deleteById(jobId);
        auditLogService.record("JOB", "DELETE", "job", String.valueOf(jobId), "title=" + job.getTitle(), "SUCCESS");
    }

    public SyncTaskLog triggerSync(String triggerType, String operatorName) {
        DataSourceAdapter adapter = dataSourceAdapters.stream().findFirst().orElse(null);
        if (adapter != null && adapter.isConfigured()) {
            List<JobImportRow> rows = adapter.fetchJobs();
            if (!rows.isEmpty()) {
                return jobImportService.processImportRows(rows, adapter.getSourceType(), adapter.getSourceName(), triggerType, operatorName);
            }
        }
        // 未配置飞书 OpenAPI 或未拉取到记录时，自动无缝回退至 Python 飞书多维表格爬虫同步（2026-10-01 至今）
        return runFeishuCrawlerSync("2026-10-01", true, 60, triggerType, operatorName);
    }

    public PageResult<SyncTaskLog> listSyncLogs(int page, int size) {
        Page<SyncTaskLog> p = syncTaskLogMapper.selectPage(
                new Page<>(Math.max(page, 1), Math.min(size, 50)),
                new LambdaQueryWrapper<SyncTaskLog>()
                        .orderByDesc(SyncTaskLog::getStartedAt)
                        .orderByDesc(SyncTaskLog::getId));
        return PageResult.of(p);
    }

    public List<SensitiveWord> listSensitiveWords() {
        return sensitiveWordMapper.selectList(new LambdaQueryWrapper<SensitiveWord>().orderByDesc(SensitiveWord::getId));
    }

    public SensitiveWord saveSensitiveWord(SensitiveWord sw, Long operatorId) {
        if (!StringUtils.hasText(sw.getWord())) throw new BusinessException("敏感词不能为空");
        sw.setWord(sw.getWord().trim());
        sw.setCreatedBy(operatorId);
        if (sw.getId() == null) {
            sensitiveWordMapper.insert(sw);
        } else {
            sensitiveWordMapper.updateById(sw);
        }
        auditLogService.record("CONTENT", "SAVE_SENSITIVE_WORD", "sensitive_word", String.valueOf(sw.getId()), sw.getWord(), "SUCCESS");
        return sw;
    }

    public void deleteSensitiveWord(Long id) {
        sensitiveWordMapper.deleteById(id);
        auditLogService.record("CONTENT", "DELETE_SENSITIVE_WORD", "sensitive_word", String.valueOf(id), "", "SUCCESS");
    }

    public List<SystemNotice> listAllNotices() {
        return noticeMapper.selectList(new LambdaQueryWrapper<SystemNotice>()
                .orderByDesc(SystemNotice::getCreatedAt)
                .orderByDesc(SystemNotice::getId));
    }

    public List<SystemNotice> listPublicNotices() {
        return noticeMapper.selectList(new LambdaQueryWrapper<SystemNotice>()
                .eq(SystemNotice::getStatus, "PUBLISHED")
                .orderByDesc(SystemNotice::getPublishedAt)
                .orderByDesc(SystemNotice::getId)
                .last("LIMIT 10"));
    }

    public SystemNotice saveNotice(SystemNotice notice, Long operatorId) {
        if (!StringUtils.hasText(notice.getTitle()) || !StringUtils.hasText(notice.getContent())) {
            throw new BusinessException("公告标题和内容不能为空");
        }
        notice.setTitle(notice.getTitle().trim());
        notice.setContent(notice.getContent().trim());
        if (!StringUtils.hasText(notice.getNoticeType())) {
            notice.setNoticeType("INFO");
        }
        if (!StringUtils.hasText(notice.getStatus())) {
            notice.setStatus("PUBLISHED");
        }
        notice.setPublishedBy(operatorId);
        if ("PUBLISHED".equals(notice.getStatus()) && notice.getPublishedAt() == null) {
            notice.setPublishedAt(LocalDateTime.now());
        }
        if (notice.getId() == null) {
            noticeMapper.insert(notice);
        } else {
            noticeMapper.updateById(notice);
        }
        auditLogService.record("CONTENT", "SAVE_NOTICE", "system_notice", String.valueOf(notice.getId()), notice.getTitle(), "SUCCESS");
        return notice;
    }

    public void deleteNotice(Long id) {
        noticeMapper.deleteById(id);
        auditLogService.record("CONTENT", "DELETE_NOTICE", "system_notice", String.valueOf(id), "", "SUCCESS");
    }

    private int roleLevel(String roleCode) {
        if ("ROLE_SUPER_ADMIN".equals(roleCode)) return 100;
        if ("ROLE_ADMIN".equals(roleCode)) return 80;
        if ("ROLE_OPERATOR".equals(roleCode)) return 50;
        if ("ROLE_PROMOTER".equals(roleCode)) return 30;
        return 10;
    }

    private int maxRoleLevel(List<String> roles, String username) {
        int max = 10;
        if ("admin".equalsIgnoreCase(username)) {
            max = 100;
        }
        if (roles != null) {
            for (String r : roles) {
                max = Math.max(max, roleLevel(r));
            }
        }
        return max;
    }

    private List<String> getRoleCodes(Long userId) {
        return roleMapper.selectRolesByUserId(userId).stream().map(SysRole::getRoleCode).toList();
    }

    private boolean isSuperAdminUser(SysUser user, List<String> roles) {
        return user != null && ("admin".equalsIgnoreCase(user.getUsername())
                || (roles != null && roles.contains("ROLE_SUPER_ADMIN")));
    }

    private int getLoginFailCount(String username) {
        if (!StringUtils.hasText(username)) return 0;
        try {
            String raw = stringRedisTemplate.opsForValue().get(LOGIN_FAIL_PREFIX + username.toLowerCase());
            return StringUtils.hasText(raw) ? Integer.parseInt(raw) : 0;
        } catch (Exception ignored) {
            return 0;
        }
    }

    private void revokeUserSessions(Long userId) {
        try {
            stringRedisTemplate.opsForValue().set(
                    JwtAuthenticationFilter.USER_REVOKED_PREFIX + userId,
                    String.valueOf(System.currentTimeMillis()),
                    25,
                    TimeUnit.HOURS
            );
        } catch (Exception ignored) {
            // Redis 不可用时跳过
        }
    }

    private void assertCanManageTarget(Long operatorId, SysUser target, String actionName) {
        if (operatorId != null && operatorId.equals(target.getId())) {
            throw new BusinessException(400, "不能对当前正在登录的本人账号执行「" + actionName + "」操作");
        }
        List<String> targetRoles = getRoleCodes(target.getId());
        if (isSuperAdminUser(target, targetRoles)) {
            throw new BusinessException(403, "最高权限保护：超级管理员账号不可被「" + actionName + "」");
        }
        SysUser operator = operatorId != null ? userMapper.selectById(operatorId) : null;
        List<String> opRoles = operatorId != null ? getRoleCodes(operatorId) : List.of();
        int opLevel = maxRoleLevel(opRoles, operator != null ? operator.getUsername() : null);
        int targetLevel = maxRoleLevel(targetRoles, target.getUsername());
        if (opLevel <= targetLevel) {
            throw new BusinessException(403, "权限不足：无法对同级或更高级别的管理员执行「" + actionName + "」操作");
        }
    }

    public PageResult<Map<String, Object>> listUsers(int page, int size, String keyword) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>().orderByAsc(SysUser::getId);
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(SysUser::getUsername, keyword.trim())
                    .or().like(SysUser::getNickname, keyword.trim())
                    .or().like(SysUser::getEmail, keyword.trim()));
        }
        Page<SysUser> p = userMapper.selectPage(new Page<>(Math.max(page, 1), Math.min(size, 100)), wrapper);
        List<Map<String, Object>> records = p.getRecords().stream().map(u -> {
            List<String> roles = getRoleCodes(u.getId());
            boolean isSuper = isSuperAdminUser(u, roles);
            int failCount = getLoginFailCount(u.getUsername());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.getId());
            m.put("username", u.getUsername());
            m.put("nickname", u.getNickname());
            m.put("avatar", u.getAvatar());
            m.put("email", u.getEmail());
            m.put("phone", u.getPhone());
            m.put("status", u.getStatus());
            m.put("createdAt", u.getCreatedAt());
            m.put("updatedAt", u.getUpdatedAt());
            m.put("roles", isSuper && !roles.contains("ROLE_SUPER_ADMIN") ? List.of("ROLE_SUPER_ADMIN") : roles);
            m.put("isSuperAdmin", isSuper);
            m.put("locked", failCount >= MAX_LOGIN_FAILURES);
            m.put("failCount", failCount);
            return m;
        }).toList();
        return new PageResult<>(records, p.getTotal(), p.getCurrent(), p.getSize());
    }

    public Map<String, Object> getUserDetail(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        List<String> roles = getRoleCodes(userId);
        boolean isSuper = isSuperAdminUser(user, roles);
        int failCount = getLoginFailCount(user.getUsername());
        long appCount = jobApplicationMapper.selectCount(new LambdaQueryWrapper<JobApplication>().eq(JobApplication::getUserId, userId));
        long favCount = userFavoriteMapper.selectCount(new LambdaQueryWrapper<UserFavorite>().eq(UserFavorite::getUserId, userId));
        long postCount = communityPostMapper.selectCount(new LambdaQueryWrapper<CommunityPost>().eq(CommunityPost::getUserId, userId));
        List<AuditLog> recentLogs = auditLogMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                .eq(AuditLog::getTargetId, String.valueOf(userId))
                .or().eq(AuditLog::getOperatorName, user.getUsername())
                .orderByDesc(AuditLog::getCreatedAt)
                .last("LIMIT 10"));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("id", user.getId());
        res.put("username", user.getUsername());
        res.put("nickname", user.getNickname());
        res.put("avatar", user.getAvatar());
        res.put("email", user.getEmail());
        res.put("phone", user.getPhone());
        res.put("status", user.getStatus());
        res.put("roles", isSuper && !roles.contains("ROLE_SUPER_ADMIN") ? List.of("ROLE_SUPER_ADMIN") : roles);
        res.put("isSuperAdmin", isSuper);
        res.put("locked", failCount >= MAX_LOGIN_FAILURES);
        res.put("failCount", failCount);
        res.put("createdAt", user.getCreatedAt());
        res.put("updatedAt", user.getUpdatedAt());
        res.put("applicationCount", appCount);
        res.put("favoriteCount", favCount);
        res.put("postCount", postCount);
        res.put("recentLogs", recentLogs);
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createUserByAdmin(Map<String, String> body, Long operatorId) {
        String username = body.getOrDefault("username", "").trim();
        String password = body.getOrDefault("password", "").trim();
        String nickname = body.getOrDefault("nickname", "").trim();
        String email = body.getOrDefault("email", "").trim();
        String phone = body.getOrDefault("phone", "").trim();
        String roleCode = body.getOrDefault("roleCode", "ROLE_USER").trim();

        if (username.length() < 3 || username.length() > 32) {
            throw new BusinessException(400, "用户名长度须为 3-32 个字符");
        }
        if (password.length() < 8 || !password.matches(".*[A-Za-z].*") || !password.matches(".*\\d.*")) {
            throw new BusinessException(400, "初始密码至少 8 位且须包含字母和数字");
        }
        if ("ROLE_SUPER_ADMIN".equals(roleCode)) {
            throw new BusinessException(403, "超级管理员身份由系统创世账号专属，不可创建第二个超级管理员");
        }
        SysUser operator = operatorId != null ? userMapper.selectById(operatorId) : null;
        List<String> opRoles = operatorId != null ? getRoleCodes(operatorId) : List.of();
        int opLevel = maxRoleLevel(opRoles, operator != null ? operator.getUsername() : null);
        if (roleLevel(roleCode) >= opLevel) {
            throw new BusinessException(403, "权限不足：仅超级管理员可创建系统管理员账号");
        }

        Long dup = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (dup != null && dup > 0) {
            throw new BusinessException(400, "用户名「" + username + "」已存在");
        }
        if (StringUtils.hasText(email)) {
            Long emailDup = userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getEmail, email));
            if (emailDup != null && emailDup > 0) {
                throw new BusinessException(400, "该邮箱已被使用");
            }
        }

        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setNickname(StringUtils.hasText(nickname) ? nickname : username);
        user.setEmail(StringUtils.hasText(email) ? email : null);
        user.setPhone(StringUtils.hasText(phone) ? phone : null);
        user.setStatus(1);
        userMapper.insert(user);

        SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, roleCode));
        if (role != null) {
            SysUserRole ur = new SysUserRole();
            ur.setUserId(user.getId());
            ur.setRoleId(role.getId());
            userRoleMapper.insert(ur);
        }

        UserProfile profile = new UserProfile();
        profile.setUserId(user.getId());
        userProfileMapper.insert(profile);

        UserPreference pref = new UserPreference();
        pref.setUserId(user.getId());
        userPreferenceMapper.insert(pref);

        auditLogService.record("USER", "CREATE_USER", "sys_user", String.valueOf(user.getId()),
                "username=" + username + ", role=" + roleCode, "SUCCESS");
        return Map.of("id", user.getId(), "username", user.getUsername(), "roleCode", roleCode);
    }

    public void updateUserStatus(Long userId, Integer status, Long operatorId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        assertCanManageTarget(operatorId, user, Integer.valueOf(1).equals(status) ? "启用账号" : "禁用账号");
        user.setStatus(status);
        userMapper.updateById(user);
        if (!Integer.valueOf(1).equals(status)) {
            revokeUserSessions(userId);
        }
        auditLogService.record("USER", "UPDATE_STATUS", "sys_user", String.valueOf(userId), "status=" + status, "SUCCESS");
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateUserRoles(Long userId, List<String> roleCodes, Long operatorId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        assertCanManageTarget(operatorId, user, "变更角色");
        if (roleCodes == null || roleCodes.isEmpty()) {
            throw new BusinessException(400, "至少需要保留一个角色");
        }
        if (roleCodes.contains("ROLE_SUPER_ADMIN")) {
            throw new BusinessException(403, "超级管理员身份由系统创世账号专属，不可通过界面授予");
        }
        SysUser operator = operatorId != null ? userMapper.selectById(operatorId) : null;
        List<String> opRoles = operatorId != null ? getRoleCodes(operatorId) : List.of();
        int opLevel = maxRoleLevel(opRoles, operator != null ? operator.getUsername() : null);
        for (String code : roleCodes) {
            if (roleLevel(code) >= opLevel) {
                throw new BusinessException(403, "权限不足：仅超级管理员有权任命或撤销系统管理员");
            }
        }
        userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, userId));
        for (String code : roleCodes) {
            SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, code));
            if (role != null) {
                SysUserRole ur = new SysUserRole();
                ur.setUserId(userId);
                ur.setRoleId(role.getId());
                userRoleMapper.insert(ur);
            }
        }
        revokeUserSessions(userId);
        auditLogService.record("USER", "UPDATE_ROLES", "sys_user", String.valueOf(userId), "roles=" + roleCodes, "SUCCESS");
    }

    public void resetUserPassword(Long userId, String newPassword, Long operatorId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        assertCanManageTarget(operatorId, user, "重置密码");
        String pwd = newPassword == null ? "" : newPassword.trim();
        if (pwd.length() < 8 || !pwd.matches(".*[A-Za-z].*") || !pwd.matches(".*\\d.*")) {
            throw new BusinessException(400, "新密码至少 8 位且须包含字母和数字");
        }
        user.setPasswordHash(passwordEncoder.encode(pwd));
        userMapper.updateById(user);
        try {
            stringRedisTemplate.delete(LOGIN_FAIL_PREFIX + user.getUsername().toLowerCase());
        } catch (Exception ignored) {}
        revokeUserSessions(userId);
        auditLogService.record("USER", "RESET_PASSWORD", "sys_user", String.valueOf(userId),
                "username=" + user.getUsername() + " (sessions revoked)", "SUCCESS");
    }

    public void forceLogoutUser(Long userId, Long operatorId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        assertCanManageTarget(operatorId, user, "强制踢下线");
        revokeUserSessions(userId);
        auditLogService.record("USER", "FORCE_LOGOUT", "sys_user", String.valueOf(userId),
                "username=" + user.getUsername(), "SUCCESS");
    }

    public void unlockUserLogin(Long userId, Long operatorId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        if (operatorId != null && !operatorId.equals(userId)) {
            assertCanManageTarget(operatorId, user, "解除登录锁定");
        }
        try {
            stringRedisTemplate.delete(LOGIN_FAIL_PREFIX + user.getUsername().toLowerCase());
        } catch (Exception ignored) {}
        auditLogService.record("USER", "UNLOCK_LOGIN", "sys_user", String.valueOf(userId),
                "username=" + user.getUsername(), "SUCCESS");
    }

    public void updateUserProfileByAdmin(Long userId, Map<String, String> body, Long operatorId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        if (operatorId == null || !operatorId.equals(userId)) {
            assertCanManageTarget(operatorId, user, "编辑资料");
        }
        if (body.containsKey("nickname") && StringUtils.hasText(body.get("nickname"))) {
            user.setNickname(body.get("nickname").trim());
        }
        if (body.containsKey("email")) {
            String email = body.get("email") == null ? "" : body.get("email").trim();
            user.setEmail(email.isEmpty() ? null : email);
        }
        if (body.containsKey("phone")) {
            String phone = body.get("phone") == null ? "" : body.get("phone").trim();
            user.setPhone(phone.isEmpty() ? null : phone);
        }
        userMapper.updateById(user);
        auditLogService.record("USER", "ADMIN_UPDATE_PROFILE", "sys_user", String.valueOf(userId),
                "username=" + user.getUsername(), "SUCCESS");
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(Long userId, Long operatorId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        assertCanManageTarget(operatorId, user, "删除账号");
        revokeUserSessions(userId);
        userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, userId));
        userMapper.deleteById(userId);
        auditLogService.record("USER", "DELETE_USER", "sys_user", String.valueOf(userId),
                "username=" + user.getUsername(), "SUCCESS");
    }

    public PageResult<AuditLog> listAuditLogs(int page, int size) {
        Page<AuditLog> p = auditLogMapper.selectPage(
                new Page<>(Math.max(page, 1), Math.min(size, 50)),
                new LambdaQueryWrapper<AuditLog>().orderByDesc(AuditLog::getCreatedAt));
        return PageResult.of(p);
    }

    public List<SysConfig> listConfigsMasked() {
        List<SysConfig> list = configMapper.selectList(new LambdaQueryWrapper<SysConfig>().orderByAsc(SysConfig::getId));
        for (SysConfig c : list) {
            if (Integer.valueOf(1).equals(c.getIsSensitive()) && StringUtils.hasText(c.getConfigValue())) {
                c.setConfigValue("******");
            }
        }
        return list;
    }

    public void updateConfig(String key, String value, Long operatorId) {
        SysConfig cfg = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
        if (cfg == null) throw new BusinessException(404, "配置项不存在");
        cfg.setConfigValue(value);
        cfg.setUpdatedBy(operatorId);
        configMapper.updateById(cfg);
        String detailVal = Integer.valueOf(1).equals(cfg.getIsSensitive()) ? "******" : value;
        auditLogService.record("CONFIG", "UPDATE_CONFIG", "sys_config", key, key + "=" + detailVal, "SUCCESS");
    }
}
