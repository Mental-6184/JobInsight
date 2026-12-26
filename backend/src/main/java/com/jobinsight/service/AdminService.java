package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jobinsight.common.PageResult;
import com.jobinsight.dto.JobSaveDTO;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.service.etl.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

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
    private final SyncTaskLogMapper syncTaskLogMapper;
    private final AuditLogMapper auditLogMapper;
    private final SensitiveWordMapper sensitiveWordMapper;
    private final SystemNoticeMapper noticeMapper;
    private final SysConfigMapper configMapper;
    private final List<DataSourceAdapter> dataSourceAdapters;
    private final JobImportService jobImportService;
    private final UrlContentExtractorService urlContentExtractorService;
    private final AuditLogService auditLogService;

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

    public SyncTaskLog runFeishuCrawlerSync(String sinceDate, boolean enrichLinks, String triggerType, String operatorName) {
        String effectiveSince = StringUtils.hasText(sinceDate) ? sinceDate.trim() : "2026-10-01";
        Path script = urlContentExtractorService.resolveCollectorScript();
        if (script == null) {
            throw new BusinessException("未找到 collector/feishu_collector.py 采集脚本");
        }
        Path outDir = script.getParent().resolve("output");
        Path jsonOut = outDir.resolve("feishu_oct_2026_jobs.json");
        Path csvOut = outDir.resolve("feishu_jobs.csv");

        List<String> cmd = new ArrayList<>(List.of(
                "python", script.toString(),
                "--since", effectiveSince,
                "--out", csvOut.toString(),
                "--json-out", jsonOut.toString()
        ));
        if (enrichLinks) {
            cmd.add("--enrich-links");
            cmd.add("--max-enrich");
            cmd.add("60");
        }

        StringBuilder stderrLog = new StringBuilder();
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (stderrLog.length() < 1500) {
                        stderrLog.append(line).append("\n");
                    }
                }
            }
            boolean finished = proc.waitFor(240, TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                throw new BusinessException("飞书爬虫同步超时（超过 240 秒），请稍后重试或关闭外链深度抓取后同步");
            }
            if (!Files.exists(jsonOut)) {
                throw new BusinessException("飞书采集脚本未生成输出文件：" + stderrLog);
            }
            List<JobImportRow> rows = jobImportService.parseJsonFile(jsonOut);
            SyncTaskLog result = jobImportService.processImportRows(
                    rows, "FEISHU_WEB", "飞书多维表格爬虫同步(>=" + effectiveSince + ")", triggerType, operatorName);
            auditLogService.record("SYNC", "FEISHU_CRAWLER", "sync_task_log", String.valueOf(result.getId()),
                    "since=" + effectiveSince + ", total=" + result.getTotalRead() + ", inserted=" + result.getInsertedCount(), "SUCCESS");
            return result;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception ex) {
            log.error("Feishu crawler sync failed", ex);
            throw new BusinessException("执行飞书爬虫同步失败: " + ex.getMessage());
        }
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
            return jobImportService.processImportRows(rows, adapter.getSourceType(), adapter.getSourceName(), triggerType, operatorName);
        }
        // 未配置飞书 OpenAPI 时，自动无缝回退至 Python 飞书多维表格爬虫同步（2026-10-01 至今）
        return runFeishuCrawlerSync("2026-10-01", true, triggerType, operatorName);
    }

    public PageResult<SyncTaskLog> listSyncLogs(int page, int size) {
        Page<SyncTaskLog> p = syncTaskLogMapper.selectPage(
                new Page<>(Math.max(page, 1), Math.min(size, 50)),
                new LambdaQueryWrapper<SyncTaskLog>().orderByDesc(SyncTaskLog::getStartedAt));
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
        return noticeMapper.selectList(new LambdaQueryWrapper<SystemNotice>().orderByDesc(SystemNotice::getCreatedAt));
    }

    public List<SystemNotice> listPublicNotices() {
        return noticeMapper.selectList(new LambdaQueryWrapper<SystemNotice>()
                .eq(SystemNotice::getStatus, "PUBLISHED")
                .orderByDesc(SystemNotice::getPublishedAt)
                .last("LIMIT 10"));
    }

    public SystemNotice saveNotice(SystemNotice notice, Long operatorId) {
        if (!StringUtils.hasText(notice.getTitle()) || !StringUtils.hasText(notice.getContent())) {
            throw new BusinessException("公告标题和内容不能为空");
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

    public PageResult<Map<String, Object>> listUsers(int page, int size, String keyword) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>().orderByDesc(SysUser::getCreatedAt);
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(SysUser::getUsername, keyword.trim()).or().like(SysUser::getNickname, keyword.trim()));
        }
        Page<SysUser> p = userMapper.selectPage(new Page<>(Math.max(page, 1), Math.min(size, 50)), wrapper);
        List<Map<String, Object>> records = p.getRecords().stream().map(u -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.getId());
            m.put("username", u.getUsername());
            m.put("nickname", u.getNickname());
            m.put("avatar", u.getAvatar());
            m.put("email", u.getEmail());
            m.put("status", u.getStatus());
            m.put("createdAt", u.getCreatedAt());
            m.put("roles", roleMapper.selectRolesByUserId(u.getId()).stream().map(SysRole::getRoleCode).toList());
            return m;
        }).toList();
        return new PageResult<>(records, p.getTotal(), p.getCurrent(), p.getSize());
    }

    public void updateUserStatus(Long userId, Integer status) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
        user.setStatus(status);
        userMapper.updateById(user);
        auditLogService.record("USER", "UPDATE_STATUS", "sys_user", String.valueOf(userId), "status=" + status, "SUCCESS");
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateUserRoles(Long userId, List<String> roleCodes) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) throw new BusinessException(404, "用户不存在");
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
        auditLogService.record("USER", "UPDATE_ROLES", "sys_user", String.valueOf(userId), "roles=" + roleCodes, "SUCCESS");
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(Long userId, Long operatorId) {
        if (operatorId != null && operatorId.equals(userId)) {
            throw new BusinessException(400, "不能删除当前正在登录的管理员账号");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        List<SysRole> userRoles = roleMapper.selectRolesByUserId(userId);
        boolean isTargetAdmin = userRoles.stream().anyMatch(r -> "ROLE_ADMIN".equals(r.getRoleCode()));
        if (isTargetAdmin) {
            SysRole adminRole = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, "ROLE_ADMIN"));
            if (adminRole != null) {
                List<SysUserRole> adminBindings = userRoleMapper.selectList(
                        new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getRoleId, adminRole.getId()));
                long otherActiveAdmins = adminBindings.stream()
                        .map(SysUserRole::getUserId)
                        .filter(id -> !id.equals(userId))
                        .distinct()
                        .filter(id -> {
                            SysUser other = userMapper.selectById(id);
                            return other != null && Integer.valueOf(1).equals(other.getStatus());
                        })
                        .count();
                if (otherActiveAdmins == 0) {
                    throw new BusinessException(400, "系统至少需要保留一名启用中的管理员账号");
                }
            }
        }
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
