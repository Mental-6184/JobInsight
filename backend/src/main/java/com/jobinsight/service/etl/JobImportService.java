package com.jobinsight.service.etl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.dto.JobSaveDTO;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import com.jobinsight.security.CsvSecurityUtil;
import com.jobinsight.vo.JobVO;
import com.opencsv.CSVReader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class JobImportService {

    private final CompanyMapper companyMapper;
    private final JobMapper jobMapper;
    private final JobSourceMapper jobSourceMapper;
    private final JobSkillMapper jobSkillMapper;
    private final SyncTaskLogMapper syncTaskLogMapper;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    private static final int MAX_IMPORT_ROWS = 5000;

    public SyncTaskLog importFile(MultipartFile file, String operatorName) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("上传文件不能为空");
        }
        String originalName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        List<JobImportRow> rows;
        String sourceType;
        if (originalName.endsWith(".xlsx")) {
            validateXlsxMagic(file);
            sourceType = "EXCEL";
            rows = parseExcel(file);
        } else if (originalName.endsWith(".csv")) {
            sourceType = "CSV";
            rows = parseCsv(file);
        } else if (originalName.endsWith(".json")) {
            sourceType = "JSON";
            rows = parseJsonStream(file);
        } else {
            throw new BusinessException("仅支持 .xlsx、.csv 或 .json 格式文件");
        }
        return processImportRows(rows, sourceType, originalName, "MANUAL", operatorName);
    }

    /**
     * 导出岗位 CSV（所有单元格强制通过 CsvSecurityUtil 防范 Excel 公式注入，UTF-8 BOM 兼容 Excel）
     */
    public byte[] exportJobsCsv(List<JobVO> jobs) {
        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF');
        sb.append("ID,企业名称,岗位名称,行业/类别,城市,省份,薪资,学历要求,招聘批次,截止时间,状态,核验时间\r\n");
        for (JobVO j : jobs) {
            sb.append(csvCell(j.getId() == null ? "" : String.valueOf(j.getId()))).append(',')
                    .append(csvCell(j.getCompanyName())).append(',')
                    .append(csvCell(j.getTitle())).append(',')
                    .append(csvCell(j.getCategory())).append(',')
                    .append(csvCell(j.getCity())).append(',')
                    .append(csvCell(j.getProvince())).append(',')
                    .append(csvCell(j.getSalaryRaw())).append(',')
                    .append(csvCell(j.getEducationReq())).append(',')
                    .append(csvCell(j.getRecruitBatch())).append(',')
                    .append(csvCell(j.getDeadlineRaw())).append(',')
                    .append(csvCell(j.getStatus())).append(',')
                    .append(csvCell(j.getLastVerifiedAt() == null ? "" : j.getLastVerifiedAt().toString()))
                    .append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String csvCell(String raw) {
        String safe = CsvSecurityUtil.neutralizeFormula(raw == null ? "" : raw);
        String escaped = safe.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }

    public List<JobImportRow> parseJsonFile(Path jsonPath) {
        try {
            String raw = Files.readString(jsonPath, StandardCharsets.UTF_8);
            return parseJsonContent(raw);
        } catch (IOException e) {
            throw new BusinessException("读取采集 JSON 文件失败: " + e.getMessage());
        }
    }

    private List<JobImportRow> parseJsonStream(MultipartFile file) {
        try {
            return parseJsonContent(new String(file.getBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new BusinessException("解析 JSON 文件失败: " + e.getMessage());
        }
    }

    private List<JobImportRow> parseJsonContent(String raw) {
        List<JobImportRow> list = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(raw);
            if (!root.isArray()) return list;
            for (JsonNode node : root) {
                Map<String, Integer> dummy = Map.of();
                JobImportRow item = new JobImportRow();
                item.setCompanyName(pickJson(node, "企业名称", "companyName", "company"));
                item.setTitle(pickJson(node, "岗位名称", "title"));
                item.setCategory(pickJson(node, "岗位类别", "category"));
                item.setRecruitType(pickJson(node, "招聘类型", "recruitType"));
                item.setRecruitBatch(pickJson(node, "校招批次", "recruitBatch", "batch"));
                item.setTargetGradYears(pickJson(node, "面向届别", "targetGradYears"));
                item.setLocation(pickJson(node, "工作城市", "location", "city"));
                item.setSalaryRaw(pickJson(node, "薪资待遇", "salaryRaw", "salary"));
                item.setEducationReq(pickJson(node, "学历要求", "educationReq", "education"));
                item.setMajorReq(pickJson(node, "专业要求", "majorReq"));
                item.setHeadcount(pickJson(node, "招聘人数", "headcount"));
                item.setIndustry(pickJson(node, "所属行业", "industry"));
                item.setCompanyType(pickJson(node, "企业性质", "companyType"));
                item.setPublishDate(pickJson(node, "发布日期", "publishDate"));
                item.setDeadlineRaw(pickJson(node, "截止时间", "deadlineRaw"));
                item.setReferralCode(pickJson(node, "内推码", "referralCode"));
                item.setApplyMethod(pickJson(node, "投递方式", "applyMethod"));
                item.setHighlights(pickJson(node, "亮点标签", "highlights"));
                item.setSkillsRaw(pickJson(node, "技能标签", "skills"));
                item.setJdRaw(pickJson(node, "岗位JD", "jdRaw", "jdClean"));
                item.setApplyUrl(pickJson(node, "投递链接", "applyUrl"));
                item.setAnnouncementUrl(pickJson(node, "公告原文链接", "announcementUrl"));
                item.setLinkParseStatus(pickJson(node, "链接抓取状态", "linkParseStatus"));
                item.setSourceJobId(pickJson(node, "来源ID", "sourceJobId"));
                item.setSourceUrl(pickJson(node, "来源链接", "sourceUrl"));
                if (StringUtils.hasText(item.getCompanyName()) && StringUtils.hasText(item.getTitle())) {
                    list.add(item);
                }
            }
        } catch (Exception e) {
            throw new BusinessException("JSON 结构解析失败: " + e.getMessage());
        }
        return list;
    }

    private String pickJson(JsonNode node, String... keys) {
        for (String k : keys) {
            if (node.has(k) && !node.get(k).isNull()) {
                String v = node.get(k).asText("").trim();
                if (StringUtils.hasText(v)) return v;
            }
        }
        return "";
    }

    public SyncTaskLog processImportRows(List<JobImportRow> rows, String sourceType, String sourceName,
                                         String triggerType, String triggeredBy) {
        SyncTaskLog taskLog = new SyncTaskLog();
        taskLog.setSourceType(sourceType);
        taskLog.setSourceName(sourceName);
        taskLog.setTriggerType(triggerType);
        taskLog.setTriggeredBy(triggeredBy);
        taskLog.setStatus("RUNNING");
        taskLog.setTotalRead(rows.size());
        taskLog.setInsertedCount(0);
        taskLog.setUpdatedCount(0);
        taskLog.setInvalidatedCount(0);
        taskLog.setFailedCount(0);
        taskLog.setStartedAt(LocalDateTime.now());
        syncTaskLogMapper.insert(taskLog);
        return importRowsIntoExistingLog(taskLog, rows, sourceType, sourceName, null);
    }

    public SyncTaskLog importRowsIntoExistingLog(SyncTaskLog taskLog, List<JobImportRow> rows,
                                                 String sourceType, String sourceName, String extraWarning) {
        long startMs = taskLog.getStartedAt() != null
                ? java.time.Duration.between(taskLog.getStartedAt(), LocalDateTime.now()).toMillis()
                : 0L;
        long importStartMs = System.currentTimeMillis();
        taskLog.setTotalRead(rows.size());
        int inserted = 0;
        int updated = 0;
        int failed = 0;
        StringBuilder errors = new StringBuilder();
        if (StringUtils.hasText(extraWarning)) {
            errors.append(extraWarning.trim()).append("；");
        }

        for (int i = 0; i < rows.size(); i++) {
            JobImportRow row = rows.get(i);
            try {
                int result = upsertSingleJob(row, sourceType, sourceName);
                if (result == 1) inserted++;
                else if (result == 2) updated++;
            } catch (Exception ex) {
                failed++;
                if (errors.length() < 1500) {
                    errors.append("Row ").append(i + 1).append(": ").append(ex.getMessage()).append("; ");
                }
            }
        }

        taskLog.setInsertedCount(inserted);
        taskLog.setUpdatedCount(updated);
        taskLog.setFailedCount(failed);
        taskLog.setDurationMs(Math.max(0L, startMs) + (System.currentTimeMillis() - importStartMs));
        taskLog.setFinishedAt(LocalDateTime.now());
        if (failed == 0 && !StringUtils.hasText(extraWarning)) {
            taskLog.setStatus("SUCCESS");
        } else if (inserted + updated > 0 || (rows.size() > 0 && failed < rows.size())) {
            taskLog.setStatus("PARTIAL");
        } else {
            taskLog.setStatus("FAILED");
        }
        String errText = errors.isEmpty() ? null : errors.toString();
        taskLog.setErrorSummary(errText != null && errText.length() > 1900 ? errText.substring(0, 1900) : errText);
        syncTaskLogMapper.updateById(taskLog);
        return taskLog;
    }

    @Transactional(rollbackFor = Exception.class)
    public Job saveManualJob(Long editJobId, JobSaveDTO dto, Long operatorId, String operatorName) {
        if (!StringUtils.hasText(dto.getCompanyName()) || !StringUtils.hasText(dto.getTitle())) {
            throw new BusinessException("企业名称和岗位名称不能为空");
        }
        String rawLoc = StringUtils.hasText(dto.getRawLocation()) ? dto.getRawLocation().trim() : dto.getCity();
        JobCleanUtil.LocationResult loc = JobCleanUtil.normalizeLocation(rawLoc);
        String finalProvince = StringUtils.hasText(dto.getProvince())
                ? JobCleanUtil.normalizeProvince(dto.getProvince())
                : loc.province();
        String finalCity = StringUtils.hasText(dto.getCity()) ? dto.getCity().trim() : loc.city();
        if (!StringUtils.hasText(finalProvince)) {
            JobCleanUtil.LocationResult cityLoc = JobCleanUtil.normalizeLocation(finalCity);
            finalProvince = cityLoc.province();
        }

        JobCleanUtil.SalaryResult sal = JobCleanUtil.parseSalary(dto.getSalaryRaw());
        String normalizedCompany = JobCleanUtil.normalizeCompanyName(dto.getCompanyName());
        Company company = upsertCompanyFromManual(dto, normalizedCompany, finalCity);

        LocalDateTime now = LocalDateTime.now();
        String jdClean = JobCleanUtil.cleanText(dto.getJdClean());
        String highlights = StringUtils.hasText(dto.getHighlights())
                ? dto.getHighlights().trim()
                : JobCleanUtil.extractHighlights(jdClean + " " + dto.getTitle());
        LocalDate pubDate = JobCleanUtil.parseFlexibleDate(dto.getPublishDate());
        if (pubDate == null) pubDate = LocalDate.now();
        LocalDate dlDate = JobCleanUtil.parseFlexibleDate(dto.getDeadlineRaw());

        Job job;
        boolean isNew = (editJobId == null);
        if (isNew) {
            job = new Job();
            String batch = StringUtils.hasText(dto.getRecruitBatch()) ? dto.getRecruitBatch().trim() : "27届秋招";
            String idempotentKey = JobCleanUtil.buildIdempotentKey(
                    "MANUAL", UUID.randomUUID().toString().substring(0, 12),
                    normalizedCompany, dto.getTitle().trim(), finalCity, batch);
            job.setIdempotentKey(idempotentKey);
            job.setIsDemo(0);
            job.setFirstSeenAt(now);
            job.setCreatedBy(operatorId);
            job.setStatus(StringUtils.hasText(dto.getStatus()) ? dto.getStatus() : "ACTIVE");
            job.setAuditStatus(StringUtils.hasText(dto.getAuditStatus()) ? dto.getAuditStatus() : "APPROVED");
        } else {
            job = jobMapper.selectById(editJobId);
            if (job == null) {
                throw new BusinessException(404, "岗位不存在");
            }
            if (StringUtils.hasText(dto.getStatus())) job.setStatus(dto.getStatus());
            if (StringUtils.hasText(dto.getAuditStatus())) job.setAuditStatus(dto.getAuditStatus());
        }

        job.setCompanyId(company.getId());
        job.setTitle(dto.getTitle().trim());
        job.setCategory(StringUtils.hasText(dto.getCategory()) ? dto.getCategory().trim() : inferCategory(dto.getTitle()));
        job.setRecruitBatch(StringUtils.hasText(dto.getRecruitBatch()) ? dto.getRecruitBatch().trim() : "27届秋招");
        job.setRecruitType(StringUtils.hasText(dto.getRecruitType()) ? dto.getRecruitType().trim() : inferRecruitType(job.getRecruitBatch(), dto.getTitle()));
        job.setTargetGradYears(StringUtils.hasText(dto.getTargetGradYears()) ? dto.getTargetGradYears().trim() : "2027届");
        job.setProvince(finalProvince);
        job.setCity(finalCity);
        job.setDistrict(dto.getDistrict());
        job.setRawLocation(StringUtils.hasText(rawLoc) ? rawLoc : finalCity);
        job.setSalaryRaw(StringUtils.hasText(dto.getSalaryRaw()) ? dto.getSalaryRaw().trim() : "薪资面议");
        job.setSalaryMin(sal.minMonthly());
        job.setSalaryMax(sal.maxMonthly());
        job.setSalaryCurrency("CNY");
        job.setSalaryPeriod(sal.period());
        job.setSalaryMonths(sal.months());
        job.setSalaryParseStatus(sal.parseStatus());
        job.setEducationReq(StringUtils.hasText(dto.getEducationReq()) ? dto.getEducationReq().trim() : "本科");
        job.setExperienceReq(StringUtils.hasText(dto.getExperienceReq()) ? dto.getExperienceReq().trim() : "应届生");
        job.setMajorReq(dto.getMajorReq());
        job.setHeadcount(dto.getHeadcount());
        job.setPublishDate(pubDate);
        job.setDeadlineRaw(dto.getDeadlineRaw());
        job.setDeadlineDate(dlDate);
        job.setReferralCode(dto.getReferralCode());
        job.setApplyMethod(dto.getApplyMethod());
        job.setApplyUrl(dto.getApplyUrl());
        job.setAnnouncementUrl(dto.getAnnouncementUrl());
        job.setHighlights(highlights);
        job.setBonusPoints(dto.getBonusPoints());
        job.setJdRaw(dto.getJdClean());
        job.setJdClean(jdClean);
        job.setLinkParseStatus(StringUtils.hasText(dto.getLinkParseStatus()) ? dto.getLinkParseStatus() : "NONE");
        job.setLastVerifiedAt(now);

        BigDecimal[] coords = JobCleanUtil.resolveCityCoords(finalCity, finalProvince, dto.getCompanyName() + dto.getTitle());
        if (coords != null) {
            job.setLng(coords[0]);
            job.setLat(coords[1]);
            job.setGeoStatus("SUCCESS");
        } else if (job.getGeoStatus() == null) {
            job.setGeoStatus("PENDING");
        }

        if (isNew) {
            jobMapper.insert(job);
            saveJobSource(job.getId(), "MANUAL", "人工录入 (" + operatorName + ")",
                    "MANUAL-" + job.getId(), dto.getAnnouncementUrl(),
                    JobCleanUtil.md5Hex(job.getTitle() + "|" + jdClean), now);
        } else {
            jobMapper.updateById(job);
        }

        String skillsRaw = dto.getSkills() == null ? "" : String.join(",", dto.getSkills());
        saveJobSkills(job.getId(), job.getTitle(), jdClean, skillsRaw);
        if ("ACTIVE".equals(job.getStatus()) && "APPROVED".equals(job.getAuditStatus())) {
            eventPublisher.publishEvent(new JobPublishedEvent(job));
        }
        return job;
    }

    @Transactional(rollbackFor = Exception.class)
    public int upsertSingleJob(JobImportRow row, String defaultSourceType, String defaultSourceName) {
        if (!StringUtils.hasText(row.getCompanyName()) || !StringUtils.hasText(row.getTitle())) {
            throw new BusinessException("企业名称和岗位名称不能为空");
        }
        String srcType = StringUtils.hasText(row.getSourceType()) ? row.getSourceType().trim() : defaultSourceType;
        String srcName = StringUtils.hasText(row.getSourceName()) ? row.getSourceName().trim() : defaultSourceName;

        JobCleanUtil.LocationResult loc = JobCleanUtil.normalizeLocation(row.getLocation());
        String jdClean = JobCleanUtil.cleanText(row.getJdRaw());
        String highlights = StringUtils.hasText(row.getHighlights())
                ? row.getHighlights().trim()
                : JobCleanUtil.extractHighlights(jdClean + " " + row.getTitle());
        JobCleanUtil.SalaryResult sal = JobCleanUtil.parseSalaryFromFallback(row.getSalaryRaw(), jdClean, highlights);
        String salaryRawText = StringUtils.hasText(row.getSalaryRaw()) ? row.getSalaryRaw().trim() : "薪资面议";
        if ("PARSED".equals(sal.parseStatus()) && sal.minMonthly() != null && sal.maxMonthly() != null
                && ("薪资面议".equals(salaryRawText) || "面议".equals(salaryRawText))) {
            salaryRawText = formatParsedSalaryRaw(sal.minMonthly(), sal.maxMonthly());
        }
        String normalizedCompany = JobCleanUtil.normalizeCompanyName(row.getCompanyName());
        String batch = StringUtils.hasText(row.getRecruitBatch()) ? row.getRecruitBatch().trim() : "27届秋招";

        Company company = upsertCompany(row, normalizedCompany, loc.city());

        String idempotentKey = JobCleanUtil.buildIdempotentKey(
                srcType, row.getSourceJobId(), normalizedCompany, row.getTitle(), loc.city(), batch);
        String contentHash = JobCleanUtil.md5Hex(row.getTitle() + "|" + loc.city() + "|" + salaryRawText + "|" + jdClean);

        LocalDate pubDate = JobCleanUtil.parseFlexibleDate(row.getPublishDate());
        LocalDate dlDate = JobCleanUtil.parseFlexibleDate(row.getDeadlineRaw());
        String computedStatus = (dlDate != null && dlDate.isBefore(LocalDate.now())) ? "EXPIRED" : "ACTIVE";

        Job existing = jobMapper.selectOne(new LambdaQueryWrapper<Job>().eq(Job::getIdempotentKey, idempotentKey));
        LocalDateTime now = LocalDateTime.now();

        if (existing == null) {
            Job job = new Job();
            job.setCompanyId(company.getId());
            job.setTitle(row.getTitle().trim());
            job.setCategory(StringUtils.hasText(row.getCategory()) ? row.getCategory().trim() : inferCategory(row.getTitle()));
            job.setRecruitBatch(batch);
            job.setRecruitType(StringUtils.hasText(row.getRecruitType()) ? row.getRecruitType().trim() : inferRecruitType(batch, row.getTitle()));
            job.setTargetGradYears(StringUtils.hasText(row.getTargetGradYears()) ? row.getTargetGradYears().trim() : "2027届");
            job.setProvince(loc.province());
            job.setCity(loc.city());
            job.setRawLocation(loc.rawLocation());
            job.setSalaryRaw(salaryRawText);
            job.setSalaryMin(sal.minMonthly());
            job.setSalaryMax(sal.maxMonthly());
            job.setSalaryCurrency("CNY");
            job.setSalaryPeriod(sal.period());
            job.setSalaryMonths(sal.months());
            job.setSalaryParseStatus(sal.parseStatus());
            job.setEducationReq(StringUtils.hasText(row.getEducationReq()) ? row.getEducationReq().trim() : "本科");
            job.setExperienceReq(StringUtils.hasText(row.getExperienceReq()) ? row.getExperienceReq().trim() : "应届生");
            job.setMajorReq(row.getMajorReq());
            job.setHeadcount(row.getHeadcount());
            job.setPublishDate(pubDate != null ? pubDate : LocalDate.now());
            job.setDeadlineRaw(row.getDeadlineRaw());
            job.setDeadlineDate(dlDate);
            job.setReferralCode(row.getReferralCode());
            job.setApplyMethod(row.getApplyMethod());
            job.setAnnouncementUrl(row.getAnnouncementUrl());
            job.setHighlights(highlights);
            job.setLinkParseStatus(StringUtils.hasText(row.getLinkParseStatus()) ? row.getLinkParseStatus() : "NONE");
            job.setJdRaw(row.getJdRaw());
            job.setJdClean(jdClean);
            job.setApplyUrl(row.getApplyUrl());
            job.setStatus(computedStatus);
            job.setAuditStatus("APPROVED");

            BigDecimal[] coords = JobCleanUtil.resolveCityCoords(loc.city(), loc.province(), idempotentKey);
            if (coords != null) {
                job.setLng(coords[0]);
                job.setLat(coords[1]);
                job.setGeoStatus("SUCCESS");
            } else {
                job.setGeoStatus("PENDING");
            }

            job.setIdempotentKey(idempotentKey);
            job.setIsDemo(row.isDemo() ? 1 : 0);
            job.setFirstSeenAt(now);
            job.setLastVerifiedAt(now);
            jobMapper.insert(job);

            saveJobSource(job.getId(), srcType, srcName, row.getSourceJobId(), row.getSourceUrl(), contentHash, now);
            saveJobSkills(job.getId(), row.getTitle(), jdClean, row.getSkillsRaw());
            eventPublisher.publishEvent(new JobPublishedEvent(job));
            return 1;
        } else {
            existing.setLastVerifiedAt(now);
            LocalDate effectiveDl = dlDate != null ? dlDate : existing.getDeadlineDate();
            existing.setStatus((effectiveDl != null && effectiveDl.isBefore(LocalDate.now())) ? "EXPIRED" : "ACTIVE");
            if (StringUtils.hasText(loc.province())) existing.setProvince(loc.province());
            if (pubDate != null) existing.setPublishDate(pubDate);
            if (StringUtils.hasText(row.getDeadlineRaw())) {
                existing.setDeadlineRaw(row.getDeadlineRaw());
                existing.setDeadlineDate(dlDate);
            }
            if (StringUtils.hasText(row.getMajorReq())) existing.setMajorReq(row.getMajorReq());
            if (StringUtils.hasText(row.getTargetGradYears())) existing.setTargetGradYears(row.getTargetGradYears());
            if (StringUtils.hasText(row.getRecruitType())) existing.setRecruitType(row.getRecruitType());
            if (StringUtils.hasText(row.getReferralCode())) existing.setReferralCode(row.getReferralCode());
            if (StringUtils.hasText(row.getApplyMethod())) existing.setApplyMethod(row.getApplyMethod());
            if (StringUtils.hasText(row.getAnnouncementUrl())) existing.setAnnouncementUrl(row.getAnnouncementUrl());
            if (StringUtils.hasText(highlights)) existing.setHighlights(highlights);
            if (StringUtils.hasText(row.getLinkParseStatus())) existing.setLinkParseStatus(row.getLinkParseStatus());

            JobSource source = jobSourceMapper.selectOne(new LambdaQueryWrapper<JobSource>()
                    .eq(JobSource::getJobId, existing.getId()).last("LIMIT 1"));
            boolean changed = source == null || !contentHash.equals(source.getContentHash());
            if (changed) {
                existing.setSalaryRaw(StringUtils.hasText(salaryRawText) ? salaryRawText : existing.getSalaryRaw());
                existing.setSalaryMin(sal.minMonthly());
                existing.setSalaryMax(sal.maxMonthly());
                existing.setSalaryPeriod(sal.period());
                existing.setSalaryMonths(sal.months());
                existing.setSalaryParseStatus(sal.parseStatus());
                if (StringUtils.hasText(jdClean)) {
                    existing.setJdRaw(row.getJdRaw());
                    existing.setJdClean(jdClean);
                }
                if (StringUtils.hasText(row.getApplyUrl())) {
                    existing.setApplyUrl(row.getApplyUrl());
                }
                jobMapper.updateById(existing);
                if (source != null) {
                    source.setContentHash(contentHash);
                    source.setSyncedAt(now);
                    jobSourceMapper.updateById(source);
                }
                saveJobSkills(existing.getId(), row.getTitle(), jdClean, row.getSkillsRaw());
                return 2;
            } else {
                jobMapper.updateById(existing);
                return 0;
            }
        }
    }

    private Company upsertCompanyFromManual(JobSaveDTO dto, String normalizedName, String city) {
        Company company = companyMapper.selectOne(new LambdaQueryWrapper<Company>()
                .eq(Company::getNormalizedName, normalizedName));
        if (company == null) {
            company = new Company();
            company.setName(dto.getCompanyName().trim());
            company.setNormalizedName(normalizedName);
            company.setIndustry(StringUtils.hasText(dto.getIndustry()) ? dto.getIndustry().trim() : "互联网/科技");
            company.setCompanyType(StringUtils.hasText(dto.getCompanyType()) ? dto.getCompanyType().trim() : "民营企业");
            company.setScale(StringUtils.hasText(dto.getCompanyScale()) ? dto.getCompanyScale().trim() : "未披露");
            company.setWebsite(dto.getCompanyWebsite());
            company.setCity(city);
            companyMapper.insert(company);
        } else {
            boolean dirty = false;
            if (StringUtils.hasText(dto.getIndustry())) { company.setIndustry(dto.getIndustry().trim()); dirty = true; }
            if (StringUtils.hasText(dto.getCompanyType())) { company.setCompanyType(dto.getCompanyType().trim()); dirty = true; }
            if (StringUtils.hasText(dto.getCompanyScale())) { company.setScale(dto.getCompanyScale().trim()); dirty = true; }
            if (StringUtils.hasText(dto.getCompanyWebsite())) { company.setWebsite(dto.getCompanyWebsite().trim()); dirty = true; }
            if (dirty) companyMapper.updateById(company);
        }
        return company;
    }

    private Company upsertCompany(JobImportRow row, String normalizedName, String city) {
        Company company = companyMapper.selectOne(new LambdaQueryWrapper<Company>()
                .eq(Company::getNormalizedName, normalizedName));
        if (company == null) {
            company = new Company();
            company.setName(row.getCompanyName().trim());
            company.setNormalizedName(normalizedName);
            company.setIndustry(StringUtils.hasText(row.getIndustry()) ? row.getIndustry().trim() : "互联网/科技");
            company.setCompanyType(StringUtils.hasText(row.getCompanyType()) ? row.getCompanyType().trim() : "民营企业");
            company.setScale(StringUtils.hasText(row.getCompanyScale()) ? row.getCompanyScale().trim() : "未披露");
            company.setCity(city);
            companyMapper.insert(company);
        }
        return company;
    }

    private String formatParsedSalaryRaw(Integer minMonthly, Integer maxMonthly) {
        if (minMonthly == null || maxMonthly == null) return "薪资面议";
        if (minMonthly.equals(maxMonthly)) {
            return String.format("%.1fK/月", minMonthly / 1000.0).replace(".0K", "K");
        }
        return (String.format("%.1fK-%.1fK/月", minMonthly / 1000.0, maxMonthly / 1000.0)).replace(".0K", "K");
    }

    private void saveJobSource(Long jobId, String srcType, String srcName, String srcJobId,
                               String srcUrl, String contentHash, LocalDateTime now) {
        JobSource src = new JobSource();
        src.setJobId(jobId);
        src.setSourceType(srcType);
        src.setSourceName(srcName);
        src.setSourceJobId(srcJobId);
        src.setSourceUrl(srcUrl);
        src.setContentHash(contentHash);
        src.setSyncedAt(now);
        jobSourceMapper.insert(src);
    }

    public void saveJobSkills(Long jobId, String title, String jdClean, String skillsRaw) {
        Set<String> skills = new LinkedHashSet<>();
        if (StringUtils.hasText(skillsRaw)) {
            for (String s : skillsRaw.split("[,，;/|]")) {
                if (StringUtils.hasText(s)) {
                    skills.add(s.trim());
                }
            }
        }
        skills.addAll(JobCleanUtil.extractSkillsRuleBased(title, jdClean));
        if (skills.isEmpty()) {
            return;
        }
        jobSkillMapper.delete(new LambdaQueryWrapper<JobSkill>().eq(JobSkill::getJobId, jobId));
        for (String skill : skills) {
            JobSkill js = new JobSkill();
            js.setJobId(jobId);
            js.setSkillName(skill.length() > 64 ? skill.substring(0, 64) : skill);
            js.setIsRequired(1);
            js.setSourceType("RULE");
            jobSkillMapper.insert(js);
        }
    }

    private String inferRecruitType(String batch, String title) {
        String c = (batch == null ? "" : batch) + " " + (title == null ? "" : title);
        if (c.contains("实习")) return "实习";
        if (c.contains("事业") || c.contains("编制")) return "事业单位编制";
        if (c.contains("管培")) return "管培生";
        return "校招全职";
    }

    private String inferCategory(String title) {
        String t = title.toLowerCase(Locale.ROOT);
        if (t.contains("java") || t.contains("后端") || t.contains("go") || t.contains("c++")) return "后端开发";
        if (t.contains("前端") || t.contains("vue") || t.contains("react")) return "前端开发";
        if (t.contains("算法") || t.contains("ai") || t.contains("大模型") || t.contains("机器学习")) return "算法/AI";
        if (t.contains("硬件") || t.contains("嵌入式") || t.contains("fpga") || t.contains("芯片")) return "硬件/嵌入式";
        if (t.contains("安全") || t.contains("渗透")) return "信息安全";
        if (t.contains("测试") || t.contains("qa")) return "测试开发";
        if (t.contains("数据") || t.contains("分析")) return "数据/分析";
        if (t.contains("产品")) return "产品经理";
        if (t.contains("教师") || t.contains("教育") || t.contains("老师")) return "教育/科研";
        if (t.contains("医") || t.contains("护理") || t.contains("临床")) return "医疗/生物";
        if (t.contains("金融") || t.contains("银行") || t.contains("财务") || t.contains("保险")) return "金融/财务";
        if (t.contains("运营") || t.contains("市场") || t.contains("营销") || t.contains("人力") || t.contains("管培")) return "职能/运营";
        return "技术研发";
    }

    private void validateXlsxMagic(MultipartFile file) {
        try (InputStream is = file.getInputStream()) {
            byte[] header = new byte[4];
            if (is.read(header) < 2 || header[0] != 0x50 || header[1] != 0x4B) {
                throw new BusinessException("非法 Excel 文件头，请上传标准 .xlsx 文件");
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new BusinessException("读取上传文件失败");
        }
    }

    private List<JobImportRow> parseExcel(MultipartFile file) {
        // 防御高压缩比 ZIP 炸弹与恶意膨胀包（CWE-409）
        ZipSecureFile.setMinInflateRatio(0.01d);
        ZipSecureFile.setMaxEntrySize(20L * 1024 * 1024L);
        List<JobImportRow> list = new ArrayList<>();
        try (InputStream is = file.getInputStream(); Workbook wb = new XSSFWorkbook(is)) {
            Sheet sheet = wb.getSheetAt(0);
            if (sheet == null) return list;
            DataFormatter formatter = new DataFormatter();
            Row headerRow = sheet.getRow(0);
            if (headerRow == null) return list;
            Map<String, Integer> colMap = buildHeaderMap(headerRow, formatter);

            int maxRow = Math.min(sheet.getLastRowNum(), MAX_IMPORT_ROWS);
            for (int r = 1; r <= maxRow; r++) {
                Row row = sheet.getRow(r);
                if (row == null) continue;
                JobImportRow item = mapRow(colMap, idx -> formatter.formatCellValue(row.getCell(idx)));
                if (StringUtils.hasText(item.getCompanyName()) && StringUtils.hasText(item.getTitle())) {
                    list.add(item);
                }
            }
        } catch (Exception e) {
            throw new BusinessException("解析 Excel 文件失败: " + e.getMessage());
        }
        return list;
    }

    private List<JobImportRow> parseCsv(MultipartFile file) {
        List<JobImportRow> list = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8));
             CSVReader csvReader = new CSVReader(reader)) {
            List<String[]> all = csvReader.readAll();
            if (all.isEmpty()) return list;
            String[] headers = all.get(0);
            Map<String, Integer> colMap = new HashMap<>();
            for (int i = 0; i < headers.length; i++) {
                colMap.put(headers[i].replace("\uFEFF", "").trim(), i);
            }
            for (int r = 1; r < all.size(); r++) {
                String[] cols = all.get(r);
                JobImportRow item = mapRow(colMap, idx -> idx < cols.length ? cols[idx] : "");
                if (StringUtils.hasText(item.getCompanyName()) && StringUtils.hasText(item.getTitle())) {
                    list.add(item);
                }
            }
        } catch (Exception e) {
            throw new BusinessException("解析 CSV 文件失败: " + e.getMessage());
        }
        return list;
    }

    private Map<String, Integer> buildHeaderMap(Row headerRow, DataFormatter formatter) {
        Map<String, Integer> map = new HashMap<>();
        for (int c = 0; c < headerRow.getLastCellNum(); c++) {
            String key = formatter.formatCellValue(headerRow.getCell(c)).trim();
            if (StringUtils.hasText(key)) {
                map.put(key, c);
            }
        }
        return map;
    }

    private interface CellReader {
        String get(int colIdx);
    }

    private JobImportRow mapRow(Map<String, Integer> colMap, CellReader reader) {
        JobImportRow item = new JobImportRow();
        item.setCompanyName(pick(colMap, reader, "企业名称", "公司名称", "company", "companyName"));
        item.setTitle(pick(colMap, reader, "岗位名称", "职位名称", "title"));
        item.setCategory(pick(colMap, reader, "岗位类别", "category"));
        item.setRecruitType(pick(colMap, reader, "招聘类型", "recruitType"));
        item.setRecruitBatch(pick(colMap, reader, "校招批次", "批次", "recruitBatch", "batch"));
        item.setTargetGradYears(pick(colMap, reader, "面向届别", "届别", "targetGradYears"));
        item.setLocation(pick(colMap, reader, "工作城市", "城市", "地点", "city", "location"));
        item.setSalaryRaw(pick(colMap, reader, "薪资待遇", "薪资", "salary", "salaryRaw"));
        item.setEducationReq(pick(colMap, reader, "学历要求", "学历", "education"));
        item.setMajorReq(pick(colMap, reader, "专业要求", "专业", "majorReq"));
        item.setHeadcount(pick(colMap, reader, "招聘人数", "headcount"));
        item.setIndustry(pick(colMap, reader, "所属行业", "行业", "industry"));
        item.setCompanyType(pick(colMap, reader, "企业性质", "companyType"));
        item.setPublishDate(pick(colMap, reader, "发布日期", "发布时间", "publishDate"));
        item.setDeadlineRaw(pick(colMap, reader, "截止时间", "截止日期", "deadlineRaw"));
        item.setReferralCode(pick(colMap, reader, "内推码", "referralCode"));
        item.setApplyMethod(pick(colMap, reader, "投递方式", "applyMethod"));
        item.setHighlights(pick(colMap, reader, "亮点标签", "highlights"));
        item.setJdRaw(pick(colMap, reader, "岗位JD", "岗位描述", "职位描述", "jd", "description"));
        item.setApplyUrl(pick(colMap, reader, "投递链接", "官网链接", "applyUrl", "url"));
        item.setAnnouncementUrl(pick(colMap, reader, "公告原文链接", "announcementUrl"));
        item.setLinkParseStatus(pick(colMap, reader, "链接抓取状态", "linkParseStatus"));
        item.setSourceJobId(pick(colMap, reader, "来源ID", "sourceJobId"));
        item.setSourceUrl(pick(colMap, reader, "来源链接", "sourceUrl"));
        item.setSkillsRaw(pick(colMap, reader, "技能标签", "skills"));
        String demoFlag = pick(colMap, reader, "是否演示", "isDemo");
        item.setDemo("1".equals(demoFlag) || "true".equalsIgnoreCase(demoFlag));
        return item;
    }

    private String pick(Map<String, Integer> colMap, CellReader reader, String... aliases) {
        for (String alias : aliases) {
            Integer idx = colMap.get(alias);
            if (idx != null) {
                String val = reader.get(idx);
                if (val != null) return val.trim();
            }
        }
        return "";
    }

    public byte[] generateExcelTemplate() {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("校招岗位导入模板");
            String[] headers = {
                    "企业名称", "岗位名称", "岗位类别", "招聘类型", "校招批次", "面向届别", "工作城市",
                    "薪资待遇", "学历要求", "专业要求", "招聘人数", "所属行业", "企业性质",
                    "发布日期", "截止时间", "内推码", "投递方式", "亮点标签", "技能标签",
                    "岗位JD", "投递链接", "公告原文链接", "来源ID"
            };
            Row header = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                header.createCell(i).setCellValue(headers[i]);
            }
            Row example = sheet.createRow(1);
            String[] sample = {
                    "示例科技（请替换为真实数据）", "Java后端开发工程师", "后端开发", "校招全职", "27届秋招", "2027届", "北京",
                    "18k-25k·14薪", "本科", "计算机/软件工程", "20人", "互联网/软件", "民营企业",
                    "2026-10-15", "2026-12-31", "NT2027", "官网网申", "免笔试,六险二金,双休", "Java,Spring Boot,MySQL,Redis",
                    "负责核心业务系统后端研发，熟悉 Java、Spring Boot、MySQL、Redis。", "https://example.com/careers", "", "SAMPLE-001"
            };
            for (int i = 0; i < sample.length; i++) {
                example.createCell(i).setCellValue(sample[i]);
            }
            wb.write(bos);
            return bos.toByteArray();
        } catch (IOException e) {
            throw new BusinessException("生成导入模板失败");
        }
    }
}
