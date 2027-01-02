package com.jobinsight.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.Company;
import com.jobinsight.entity.Job;
import com.jobinsight.mapper.CompanyMapper;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.security.SecretCryptoUtil;
import com.jobinsight.service.etl.JobCleanUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 存量数据库幂等结构迁移器：
 * 1. 自动检查并补齐 job 表新增招聘字段及索引；
 * 2. 自动初始化 ROLE_PROMOTER（推广员）角色与菜单权限；
 * 3. 自动修复存量岗位缺失的 province 与城市中心地理坐标。
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class SchemaMigrationRunner implements CommandLineRunner {

    private final JdbcTemplate jdbcTemplate;
    private final JobMapper jobMapper;
    private final CompanyMapper companyMapper;
    private final SecretCryptoUtil secretCryptoUtil;

    @Value("${jobinsight.ai.enabled:false}")
    private boolean aiEnabled;

    @Value("${jobinsight.ai.provider:ZHIPU_GLM}")
    private String aiProvider;

    @Value("${jobinsight.ai.base-url:https://open.bigmodel.cn/api/paas/v4}")
    private String aiBaseUrl;

    @Value("${jobinsight.ai.api-key:}")
    private String aiApiKey;

    @Value("${jobinsight.ai.model:GLM-4-Flash-250414}")
    private String aiModel;

    @Value("${jobinsight.ai.thinking-enabled:false}")
    private boolean aiThinkingEnabled;

    @Value("${jobinsight.ai.reasoning-effort:low}")
    private String aiReasoningEffort;

    @Value("${jobinsight.ai.max-tokens:2048}")
    private int aiMaxTokens;

    @Value("${jobinsight.ai.temperature:0.60}")
    private double aiTemperature;

    @Value("${jobinsight.ai.top-p:0.95}")
    private double aiTopP;

    private static final Map<String, String> JOB_COLUMNS = Map.ofEntries(
            Map.entry("major_req", "VARCHAR(255) DEFAULT NULL COMMENT '专业要求'"),
            Map.entry("target_grad_years", "VARCHAR(64) DEFAULT NULL COMMENT '面向届别'"),
            Map.entry("recruit_type", "VARCHAR(32) DEFAULT NULL COMMENT '招聘类型'"),
            Map.entry("headcount", "VARCHAR(32) DEFAULT NULL COMMENT '招聘人数'"),
            Map.entry("publish_date", "DATE DEFAULT NULL COMMENT '招聘发布/收录日期'"),
            Map.entry("deadline_raw", "VARCHAR(64) DEFAULT NULL COMMENT '投递截止时间原始文本'"),
            Map.entry("deadline_date", "DATE DEFAULT NULL COMMENT '解析后的截止日期'"),
            Map.entry("referral_code", "VARCHAR(64) DEFAULT NULL COMMENT '内推码/投递暗号'"),
            Map.entry("apply_method", "VARCHAR(255) DEFAULT NULL COMMENT '投递方式说明/邮箱'"),
            Map.entry("announcement_url", "VARCHAR(512) DEFAULT NULL COMMENT '招聘简章/推文原文链接'"),
            Map.entry("highlights", "VARCHAR(512) DEFAULT NULL COMMENT '岗位亮点福利标签'"),
            Map.entry("link_parse_status", "VARCHAR(24) NOT NULL DEFAULT 'NONE' COMMENT '链接抓取状态'"),
            Map.entry("created_by", "BIGINT DEFAULT NULL COMMENT '录入人用户ID'")
    );

    @Override
    public void run(String... args) {
        migrateJobColumns();
        migratePromoterRole();
        migrateSuperAdminRole();
        migrateAiTables();
        migrateMusicTable();
        migrateTreeHoleTable();
        migrateCommunityTables();
        migrateInterviewAndTalkTables();
        migrateWorkspaceDocTable();
        migrateJobFeedbackTable();
        migrateTrafficTable();
        cleanupStaleSyncLogs();
        expireOverdueJobs();
        deduplicateCrossSourceJobs();
        cleanupDefaultCompanyScaleAndEmptyCompanies();
        cleanupUnwantedNoticesAndSeedSensitiveWords();
        tuneSlowAiModelDefaults();
        reclassifyCompanies();
        fixAnnualSalaryOutliers();
        reparseUnparsedSalaries();
        backfillProvinceAndCoords();
    }

    private void expireOverdueJobs() {
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE job SET status = 'EXPIRED', updated_at = NOW() " +
                            "WHERE deleted = 0 AND status = 'ACTIVE' AND deadline_date IS NOT NULL AND deadline_date < CURDATE()");
            if (updated > 0) {
                log.info("Expired {} overdue jobs (deadline_date < CURDATE())", updated);
            }
        } catch (Exception e) {
            log.warn("expireOverdueJobs skipped: {}", e.getMessage());
        }
    }

    private void deduplicateCrossSourceJobs() {
        try {
            // 按业务指纹 (company_id, title, city, recruit_batch) 软删除跨源重复岗位，优先保留已解析薪资与最新更新时间的一条
            int removed = jdbcTemplate.update(
                    "UPDATE job j INNER JOIN (" +
                            "  SELECT id FROM (" +
                            "    SELECT id, ROW_NUMBER() OVER (" +
                            "      PARTITION BY company_id, LOWER(TRIM(title)), COALESCE(TRIM(city), ''), COALESCE(TRIM(recruit_batch), '') " +
                            "      ORDER BY (CASE WHEN salary_parse_status = 'PARSED' THEN 0 ELSE 1 END), updated_at DESC, id DESC" +
                            "    ) AS rn " +
                            "    FROM job WHERE deleted = 0" +
                            "  ) t WHERE t.rn > 1" +
                            ") dup ON j.id = dup.id " +
                            "SET j.deleted = 1, j.updated_at = NOW()");
            if (removed > 0) {
                log.info("Deduplicated {} cross-source duplicate jobs", removed);
            }
        } catch (Exception e) {
            log.warn("deduplicateCrossSourceJobs skipped: {}", e.getMessage());
        }
    }

    private void cleanupDefaultCompanyScaleAndEmptyCompanies() {
        try {
            // 1. 将批量导入时默认写入的“1000人以上”清洗为“未披露”（大型知名/央国企保留合理规模标记）
            int resetScale = jdbcTemplate.update(
                    "UPDATE company SET scale = '未披露', updated_at = NOW() " +
                            "WHERE deleted = 0 AND scale = '1000人以上' " +
                            "AND (company_type IS NULL OR company_type NOT IN ('国企', '央企', '国有企业', '事业单位')) " +
                            "AND name NOT REGEXP '华为|腾讯|阿里|字节|百度|美团|京东|网易|小米|拼多多|比亚迪|宁德时代|中兴|海康|大疆|中国移动|中国联通|中国电信|国家电网|工商银行|建设银行|农业银行|中国银行|招商银行'");
            if (resetScale > 0) {
                log.info("Normalized {} default '1000人以上' company scales to '未披露'", resetScale);
            }
            // 2. 清理无任何非删除岗位关联的残留空企业（如测试录入后删除岗位残留的空壳企业）
            int removedEmpty = jdbcTemplate.update(
                    "UPDATE company c SET c.deleted = 1, c.updated_at = NOW() " +
                            "WHERE c.deleted = 0 AND NOT EXISTS (" +
                            "  SELECT 1 FROM job j WHERE j.company_id = c.id AND j.deleted = 0" +
                            ")");
            if (removedEmpty > 0) {
                log.info("Soft-deleted {} empty residual companies with 0 jobs", removedEmpty);
            }
        } catch (Exception e) {
            log.warn("cleanupDefaultCompanyScaleAndEmptyCompanies skipped: {}", e.getMessage());
        }
    }

    private void cleanupUnwantedNoticesAndSeedSensitiveWords() {
        try {
            // 1. 清理测试/异常混入的无关游戏陪玩公告
            int cleanedNotices = jdbcTemplate.update(
                    "UPDATE system_notice SET deleted = 1, updated_at = NOW() " +
                            "WHERE deleted = 0 AND (title LIKE '%三角洲%' OR content LIKE '%三角洲%' OR title LIKE '%陪玩%' OR title LIKE '%打手%' OR title LIKE '%护航%')");
            if (cleanedNotices > 0) {
                log.info("Removed {} unwanted/off-topic notices", cleanedNotices);
            }
            // 2. 扩充基础风控敏感词库（幂等插入）
            Integer wordCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sensitive_word", Integer.class);
            if (wordCount == null || wordCount < 15) {
                String[][] seeds = {
                        {"代考", "违规作弊", "3"}, {"枪手", "违规作弊", "3"}, {"包过", "虚假宣传", "2"},
                        {"代写简历保offer", "虚假宣传", "2"}, {"内推收费", "求职诈骗", "3"}, {"付费内推", "求职诈骗", "3"},
                        {"刷单", "求职诈骗", "3"}, {"兼职日结高薪", "求职诈骗", "2"}, {"培训贷", "求职诈骗", "3"},
                        {"押金", "求职诈骗", "2"}, {"打手", "无关广告", "2"}, {"护航", "无关广告", "2"},
                        {"游戏陪玩", "无关广告", "2"}, {"三角洲", "无关广告", "2"}, {"加微信领资料", "引流广告", "2"},
                        {"扫码进群", "引流广告", "1"}, {"赌博", "违法违规", "3"}, {"博彩", "违法违规", "3"},
                        {"色情", "违法违规", "3"}, {"裸聊", "违法违规", "3"}, {"发票代开", "违法违规", "3"},
                        {"办证", "违法违规", "3"}, {"黑产", "违法违规", "3"}, {"辱骂", "不友善内容", "1"}
                };
                int inserted = 0;
                for (String[] s : seeds) {
                    Integer exists = jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM sensitive_word WHERE word = ?", Integer.class, s[0]);
                    if (exists == null || exists == 0) {
                        jdbcTemplate.update(
                                "INSERT INTO sensitive_word (word, category, level, enabled, created_at, updated_at) VALUES (?, ?, ?, 1, NOW(), NOW())",
                                s[0], s[1], Integer.parseInt(s[2]));
                        inserted++;
                    }
                }
                if (inserted > 0) {
                    log.info("Seeded {} governance sensitive words", inserted);
                }
            }
        } catch (Exception e) {
            log.warn("cleanupUnwantedNoticesAndSeedSensitiveWords skipped: {}", e.getMessage());
        }
    }

    private void tuneSlowAiModelDefaults() {
        try {
            int tuned = jdbcTemplate.update(
                    "UPDATE ai_model_config SET thinking_enabled = 0, reasoning_effort = 'low', max_tokens = 2048, updated_at = NOW() " +
                            "WHERE thinking_enabled = 1 AND max_tokens >= 16384");
            if (tuned > 0) {
                log.info("Tuned {} slow AI model configs (disabled deep thinking & capped max_tokens=2048)", tuned);
            }
        } catch (Exception e) {
            log.warn("tuneSlowAiModelDefaults skipped: {}", e.getMessage());
        }
    }

    private void migrateSuperAdminRole() {
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_role WHERE role_code = 'ROLE_SUPER_ADMIN'", Integer.class);
        if (exists == null || exists == 0) {
            jdbcTemplate.update(
                    "INSERT INTO sys_role (role_code, role_name, description, status) VALUES (?, ?, ?, 1)",
                    "ROLE_SUPER_ADMIN", "超级管理员", "全站最高权限创世管理员，不可被降权/禁用/删除，拥有唯一任命系统管理员权限"
            );
            log.info("Initialized ROLE_SUPER_ADMIN role");
        }
        Long superRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM sys_role WHERE role_code = 'ROLE_SUPER_ADMIN' LIMIT 1", Long.class);
        List<Long> adminUserIds = jdbcTemplate.queryForList(
                "SELECT id FROM sys_user WHERE username = 'admin' AND deleted = 0 LIMIT 1", Long.class);
        if (superRoleId != null && !adminUserIds.isEmpty()) {
            Long adminId = adminUserIds.get(0);
            Integer hasSuper = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sys_user_role WHERE user_id = ? AND role_id = ?",
                    Integer.class, adminId, superRoleId);
            if (hasSuper == null || hasSuper == 0) {
                jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id = ?", adminId);
                jdbcTemplate.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?, ?)", adminId, superRoleId);
                log.info("Upgraded built-in 'admin' account (id={}) to ROLE_SUPER_ADMIN", adminId);
            }
        }
    }

    private void reparseUnparsedSalaries() {
        try {
            long totalApproved = jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                    .eq(Job::getAuditStatus, "APPROVED"));
            long parsedBefore = jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                    .eq(Job::getAuditStatus, "APPROVED")
                    .eq(Job::getSalaryParseStatus, "PARSED"));
            // 仅投影必要字段并由 SQL 预筛含数字的候选记录，避免低内存容器加载全表大文本引发 OOM
            List<Map<String, Object>> candidates = jdbcTemplate.queryForList(
                    "SELECT id, salary_raw, LEFT(COALESCE(jd_clean, ''), 800) AS jd_clean, " +
                            "COALESCE(highlights, '') AS highlights, salary_parse_status, salary_min " +
                            "FROM job WHERE deleted = 0 " +
                            "AND (salary_parse_status IS NULL OR salary_parse_status IN ('UNKNOWN', 'NEGOTIABLE') " +
                            "     OR (salary_parse_status = 'PARSED' AND salary_min IS NULL)) " +
                            "AND (salary_raw REGEXP '[0-9]' OR jd_clean REGEXP '[0-9]+[kKwW万千]' OR highlights REGEXP '[0-9]+[kKwW万千]') " +
                            "LIMIT 2000");
            int updated = 0;
            for (Map<String, Object> row : candidates) {
                Long id = ((Number) row.get("id")).longValue();
                String salaryRaw = row.get("salary_raw") == null ? null : String.valueOf(row.get("salary_raw"));
                String jdClean = row.get("jd_clean") == null ? null : String.valueOf(row.get("jd_clean"));
                String highlights = row.get("highlights") == null ? null : String.valueOf(row.get("highlights"));
                String oldStatus = row.get("salary_parse_status") == null ? "UNKNOWN" : String.valueOf(row.get("salary_parse_status"));
                Integer oldMin = row.get("salary_min") == null ? null : ((Number) row.get("salary_min")).intValue();

                JobCleanUtil.SalaryResult sr = JobCleanUtil.parseSalaryFromFallback(salaryRaw, jdClean, highlights);
                if (!sr.parseStatus().equals(oldStatus)
                        || ("PARSED".equals(sr.parseStatus()) && !java.util.Objects.equals(sr.minMonthly(), oldMin))) {
                    String nextRaw = salaryRaw;
                    if ("PARSED".equals(sr.parseStatus()) && sr.minMonthly() != null && sr.maxMonthly() != null
                            && (!StringUtils.hasText(salaryRaw)
                            || "薪资面议".equals(salaryRaw.trim())
                            || "面议".equals(salaryRaw.trim()))) {
                        nextRaw = sr.minMonthly().equals(sr.maxMonthly())
                                ? String.format("%.1fK/月", sr.minMonthly() / 1000.0).replace(".0K", "K")
                                : String.format("%.1fK-%.1fK/月", sr.minMonthly() / 1000.0, sr.maxMonthly() / 1000.0).replace(".0K", "K");
                    }
                    jdbcTemplate.update(
                            "UPDATE job SET salary_raw = ?, salary_min = ?, salary_max = ?, salary_period = ?, salary_months = ?, salary_parse_status = ? WHERE id = ?",
                            nextRaw, sr.minMonthly(), sr.maxMonthly(), sr.period(), sr.months(), sr.parseStatus(), id);
                    updated++;
                }
            }
            if (updated > 0 && totalApproved > 0) {
                long parsedAfter = jobMapper.selectCount(new LambdaQueryWrapper<Job>()
                        .eq(Job::getAuditStatus, "APPROVED")
                        .eq(Job::getSalaryParseStatus, "PARSED"));
                double beforePct = Math.round(parsedBefore * 1000.0 / totalApproved) / 10.0;
                double afterPct = Math.round(parsedAfter * 1000.0 / totalApproved) / 10.0;
                log.info("Re-parsed {} jobs; salary coverage rose from {}% ({}) to {}% ({})",
                        updated, beforePct, parsedBefore, afterPct, parsedAfter);
            }
        } catch (Exception e) {
            log.warn("reparseUnparsedSalaries skipped: {}", e.getMessage());
        }
    }

    private void fixAnnualSalaryOutliers() {
        List<Job> outliers = jobMapper.selectList(new LambdaQueryWrapper<Job>()
                .eq(Job::getSalaryParseStatus, "PARSED")
                .gt(Job::getSalaryMax, 45000));
        int fixed = 0;
        for (Job job : outliers) {
            JobCleanUtil.SalaryResult sr = JobCleanUtil.parseSalary(job.getSalaryRaw());
            if (sr.maxMonthly() != null && sr.maxMonthly() < job.getSalaryMax()) {
                job.setSalaryMin(sr.minMonthly());
                job.setSalaryMax(sr.maxMonthly());
                job.setSalaryPeriod(sr.period());
                job.setSalaryMonths(sr.months());
                jobMapper.updateById(job);
                fixed++;
            }
        }
        if (fixed > 0) {
            log.info("Corrected {} annual salary outliers stored as monthly values", fixed);
        }
    }

    private void reclassifyCompanies() {
        List<Company> companies = companyMapper.selectList(null);
        Map<String, List<Long>> groups = new java.util.LinkedHashMap<>();
        int totalUpdated = 0;
        for (Company c : companies) {
            String rawInd = c.getIndustry() != null ? c.getIndustry().trim() : "";
            String rawType = c.getCompanyType() != null ? c.getCompanyType().trim() : "";
            String name = c.getName() != null ? c.getName().trim() : "";

            String normType = normalizeCompanyType(rawType, rawInd, name);
            String normInd = normalizeIndustry(rawInd, rawType, name);

            if (!normType.equals(c.getCompanyType()) || !normInd.equals(c.getIndustry())) {
                groups.computeIfAbsent(normType + "||" + normInd, k -> new java.util.ArrayList<>()).add(c.getId());
                totalUpdated++;
            }
        }
        for (Map.Entry<String, List<Long>> entry : groups.entrySet()) {
            String[] parts = entry.getKey().split("\\|\\|", 2);
            String normType = parts[0];
            String normInd = parts[1];
            List<Long> ids = entry.getValue();
            for (int i = 0; i < ids.size(); i += 400) {
                List<Long> chunk = ids.subList(i, Math.min(ids.size(), i + 400));
                String placeholders = String.join(",", java.util.Collections.nCopies(chunk.size(), "?"));
                Object[] args = new Object[chunk.size() + 2];
                args[0] = normType;
                args[1] = normInd;
                for (int j = 0; j < chunk.size(); j++) {
                    args[j + 2] = chunk.get(j);
                }
                jdbcTemplate.update("UPDATE company SET company_type = ?, industry = ? WHERE id IN (" + placeholders + ")", args);
            }
        }
        if (totalUpdated > 0) {
            log.info("Reclassified {} companies into standard industry & companyType taxonomy", totalUpdated);
        }
    }

    private String normalizeCompanyType(String rawType, String rawInd, String name) {
        String combined = rawType + " " + rawInd + " " + name;
        if (rawType.equals("央国企") || rawType.equals("银行") || rawType.equals("事业单位")
                || rawType.equals("外企/合资") || rawType.equals("民营企业") || rawType.equals("社会机构")) {
            return rawType;
        }
        if (rawType.contains("银行") || name.contains("银行") || name.contains("农商行") || name.contains("农信")) {
            return "银行";
        }
        if (rawType.contains("事业") || rawInd.contains("事业") || name.contains("医院") || name.contains("大学")
                || name.contains("学院") || name.contains("中学") || name.contains("小学") || name.contains("研究院")
                || name.contains("研究所") || name.contains("监测中心") || name.contains("规划院")) {
            return "事业单位";
        }
        if (rawType.contains("央") || rawType.contains("国企") || rawInd.equals("国企") || rawInd.equals("央国企")
                || name.startsWith("中国") || name.contains("中建") || name.contains("中铁") || name.contains("中交")
                || name.contains("国家电网") || name.contains("南方电网") || name.contains("中石化") || name.contains("中石油")
                || name.contains("烟草") || name.contains("邮政") || name.contains("航天") || name.contains("航空工业")
                || name.contains("城投") || name.contains("交投") || name.contains("水务") || name.contains("燃气")) {
            return "央国企";
        }
        if (rawType.contains("外企") || rawType.contains("合资") || combined.contains("外资") || combined.contains("应用材料")) {
            return "外企/合资";
        }
        if (rawType.contains("社会")) {
            return "社会机构";
        }
        return "民营企业";
    }

    private String normalizeIndustry(String rawInd, String rawType, String name) {
        String s = (rawInd + " " + rawType + " " + name).toLowerCase();
        if (s.contains("半导体") || s.contains("芯片") || s.contains("微电子") || s.contains("集成电路")
                || s.contains("通信") || s.contains("电子") || s.contains("光电") || s.contains("应用材料") || s.contains("传感")) {
            return "电子/通信/半导体";
        }
        if (s.contains("ai") || s.contains("具身智能") || s.contains("大模型") || s.contains("互联网")
                || s.contains("软件") || s.contains("游戏") || s.contains("电商") || s.contains("云计算") || s.contains("数据")) {
            return "互联网/AI/软件";
        }
        if (s.contains("金融") || s.contains("银行") || s.contains("保险") || s.contains("证券") || s.contains("基金") || s.contains("信托")) {
            return "金融/银行/保险";
        }
        if (s.contains("汽车") || s.contains("新能源") || s.contains("锂电") || s.contains("储能") || s.contains("光伏") || s.contains("电池")) {
            return "汽车/新能源";
        }
        if (s.contains("生物") || s.contains("医疗") || s.contains("医药") || s.contains("制药") || s.contains("医院") || s.contains("生命健康")) {
            return "生物/医疗/医药";
        }
        if (s.contains("能源") || s.contains("化工") || s.contains("环保") || s.contains("电力") || s.contains("电网") || s.contains("石油") || s.contains("石化")) {
            return "能源/化工/电力";
        }
        if (s.contains("机械") || s.contains("制造") || s.contains("设备") || s.contains("装备") || s.contains("机器人") || s.contains("精密") || s.contains("材料")) {
            return "机械/制造/工业";
        }
        if (s.contains("房地产") || s.contains("建筑") || s.contains("物业") || s.contains("设计/装修") || s.contains("基建") || s.contains("工程") || s.contains("建工")) {
            return "建筑/地产/基建";
        }
        if (s.contains("交通") || s.contains("物流") || s.contains("出行") || s.contains("仓储") || s.contains("航空") || s.contains("轨道") || s.contains("铁路")) {
            return "交通/物流/航空";
        }
        if (s.contains("快消") || s.contains("零售") || s.contains("消费品") || s.contains("酒旅") || s.contains("食品") || s.contains("饮料") || s.contains("服饰")) {
            return "快消/零售/文旅";
        }
        if (s.contains("教育") || s.contains("培训") || s.contains("文化") || s.contains("传媒") || s.contains("出版")
                || s.contains("大学") || s.contains("学院") || s.contains("中学") || s.contains("研究院") || s.contains("研究所")) {
            return "教育/科研/文媒";
        }
        return "咨询/服务/综合";
    }

    private void migrateAiTables() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS `ai_model_config` (
                  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '模型ID',
                  `name` VARCHAR(64) NOT NULL COMMENT '展示名称',
                  `provider` VARCHAR(32) NOT NULL DEFAULT 'OPENAI_COMPAT' COMMENT '服务商: OPENAI_COMPAT/DEEPSEEK/QWEN/LOCAL_RULE',
                  `model_id` VARCHAR(64) NOT NULL COMMENT '模型标识',
                  `base_url` VARCHAR(255) DEFAULT NULL COMMENT '接口地址',
                  `api_key` VARCHAR(255) DEFAULT NULL COMMENT 'API Key',
                  `temperature` DECIMAL(3,2) NOT NULL DEFAULT 0.30 COMMENT '采样温度',
                  `top_p` DECIMAL(3,2) NOT NULL DEFAULT 0.95 COMMENT '核采样Top-P',
                  `max_tokens` INT NOT NULL DEFAULT 2048 COMMENT '最大Token',
                  `thinking_enabled` TINYINT NOT NULL DEFAULT 0 COMMENT '是否启用深度思考',
                  `reasoning_effort` VARCHAR(16) NOT NULL DEFAULT 'medium' COMMENT '思考强度: low/medium/high',
                  `is_default` TINYINT NOT NULL DEFAULT 0 COMMENT '是否默认',
                  `enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用',
                  `allowed_roles` VARCHAR(255) NOT NULL DEFAULT 'ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN' COMMENT '允许角色',
                  `description` VARCHAR(255) DEFAULT NULL COMMENT '模型说明',
                  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  PRIMARY KEY (`id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI模型配置表'
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS `ai_agent_policy` (
                  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT 'Agent策略ID',
                  `agent_code` VARCHAR(32) NOT NULL COMMENT 'Agent代码',
                  `agent_name` VARCHAR(64) NOT NULL COMMENT 'Agent名称',
                  `description` VARCHAR(255) DEFAULT NULL COMMENT '能力说明',
                  `enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用',
                  `allowed_roles` VARCHAR(255) NOT NULL DEFAULT 'ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN' COMMENT '允许角色',
                  `allowed_databases` VARCHAR(255) NOT NULL DEFAULT 'job,company,job_skill' COMMENT '授权数据库范围',
                  `system_prompt` TEXT DEFAULT NULL COMMENT '系统提示词',
                  `daily_quota` INT NOT NULL DEFAULT 50 COMMENT '每日调用配额',
                  `default_model_id` BIGINT DEFAULT NULL COMMENT '默认绑定模型ID',
                  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  PRIMARY KEY (`id`),
                  UNIQUE KEY `uk_agent_code` (`agent_code`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI Agent权限与数据库授权表'
                """);

        ensureTableColumn("ai_model_config", "top_p", "DECIMAL(3,2) NOT NULL DEFAULT 0.95 COMMENT '核采样Top-P'");
        ensureTableColumn("ai_model_config", "thinking_enabled", "TINYINT NOT NULL DEFAULT 0 COMMENT '是否启用深度思考'");
        ensureTableColumn("ai_model_config", "reasoning_effort", "VARCHAR(16) NOT NULL DEFAULT 'medium' COMMENT '思考强度: low/medium/high'");

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS `ai_usage_log` (
                  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录ID',
                  `user_id` BIGINT DEFAULT NULL COMMENT '调用用户ID',
                  `agent_code` VARCHAR(32) NOT NULL DEFAULT 'JOB_RAG' COMMENT 'Agent代码',
                  `model_config_id` BIGINT DEFAULT NULL COMMENT '模型配置ID',
                  `model_id` VARCHAR(64) NOT NULL COMMENT '实际模型ID',
                  `provider` VARCHAR(32) NOT NULL DEFAULT 'LOCAL_RULE' COMMENT '服务商类型',
                  `prompt_tokens` INT NOT NULL DEFAULT 0 COMMENT '输入Token数',
                  `completion_tokens` INT NOT NULL DEFAULT 0 COMMENT '输出Token数',
                  `total_tokens` INT NOT NULL DEFAULT 0 COMMENT '总Token数',
                  `latency_ms` INT NOT NULL DEFAULT 0 COMMENT '耗时(毫秒)',
                  `status` VARCHAR(16) NOT NULL DEFAULT 'SUCCESS' COMMENT '状态: SUCCESS/FALLBACK/ERROR',
                  `error_msg` VARCHAR(255) DEFAULT NULL COMMENT '错误摘要',
                  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '调用时间',
                  PRIMARY KEY (`id`),
                  KEY `idx_ai_usage_created` (`created_at`),
                  KEY `idx_ai_usage_model` (`model_id`),
                  KEY `idx_ai_usage_agent` (`agent_code`),
                  KEY `idx_ai_usage_status` (`status`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI调用与Token用量统计表'
                """);

        Integer modelCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_model_config", Integer.class);
        if (modelCount == null || modelCount == 0) {
            jdbcTemplate.update(
                    "INSERT INTO ai_model_config (name, provider, model_id, base_url, api_key, temperature, top_p, max_tokens, thinking_enabled, reasoning_effort, is_default, enabled, allowed_roles, description) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    "JobInsight 规则推理引擎 (内置)", "LOCAL_RULE", "rule-engine-v2", "internal://rule-engine", "",
                    0.20, 0.90, 2048, 0, "medium", 1, 1, "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN",
                    "零幻觉本地可解释检索与四维诊断引擎，无外部 Key 时自动作为主力兜底"
            );
            jdbcTemplate.update(
                    "INSERT INTO ai_model_config (name, provider, model_id, base_url, api_key, temperature, top_p, max_tokens, thinking_enabled, reasoning_effort, is_default, enabled, allowed_roles, description) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    "DeepSeek-V3 / OpenAI 兼容模型", "OPENAI_COMPAT", "deepseek-chat", "https://api.deepseek.com/v1", "",
                    0.30, 0.95, 4096, 0, "medium", 0, 0, "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN",
                    "填入 API Key 并启用后即可解锁大模型流式深度推演"
            );
            log.info("Seeded default AI model configs");
        }

        // 若 .env 配置了默认外部 LLM（如智谱 GLM-4-Flash-250414），幂等写入（AES-GCM 加密存储）并设为默认主力模型
        if (aiEnabled && StringUtils.hasText(aiApiKey) && StringUtils.hasText(aiModel)) {
            int thinkFlag = aiThinkingEnabled ? 1 : 0;
            String effort = StringUtils.hasText(aiReasoningEffort) ? aiReasoningEffort.trim() : "high";
            String encryptedKey = secretCryptoUtil.encrypt(aiApiKey.trim());
            Integer existingId = jdbcTemplate.query(
                    "SELECT id FROM ai_model_config WHERE LOWER(model_id) = LOWER(?) LIMIT 1",
                    rs -> rs.next() ? rs.getInt("id") : null,
                    aiModel.trim()
            );
            jdbcTemplate.update("UPDATE ai_model_config SET is_default = 0");
            if (existingId == null) {
                String displayName = "ZHIPU_GLM".equalsIgnoreCase(aiProvider)
                        ? "智谱 " + aiModel.trim() + "（深度思考 · 最强）"
                        : aiModel.trim();
                jdbcTemplate.update(
                        "INSERT INTO ai_model_config (name, provider, model_id, base_url, api_key, temperature, top_p, max_tokens, thinking_enabled, reasoning_effort, is_default, enabled, allowed_roles, description) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        displayName, aiProvider, aiModel.trim(), aiBaseUrl.trim(), encryptedKey,
                        BigDecimal.valueOf(aiTemperature), BigDecimal.valueOf(aiTopP), aiMaxTokens,
                        thinkFlag, effort, 1, 1,
                        "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN",
                        "已开启最高思考强度（reasoning_effort=high）与 16384 最大输出 Token，异常时自动降级本地规则引擎"
                );
                log.info("Configured default external LLM model: {} ({})", aiModel, aiProvider);
            } else {
                jdbcTemplate.update(
                        "UPDATE ai_model_config SET provider = ?, base_url = ?, api_key = ?, temperature = ?, top_p = ?, max_tokens = ?, thinking_enabled = ?, reasoning_effort = ?, is_default = 1, enabled = 1 WHERE id = ?",
                        aiProvider, aiBaseUrl.trim(), encryptedKey,
                        BigDecimal.valueOf(aiTemperature), BigDecimal.valueOf(aiTopP), aiMaxTokens,
                        thinkFlag, effort, existingId
                );
                log.info("Refreshed default external LLM model id={} ({})", existingId, aiModel);
            }
        }

        // 将存量明文 API Key 自动迁移为 AES-256-GCM 密文
        List<Map<String, Object>> plainKeys = jdbcTemplate.queryForList(
                "SELECT id, api_key FROM ai_model_config WHERE api_key IS NOT NULL AND api_key != '' AND api_key NOT LIKE 'ENC:v1:%'"
        );
        for (Map<String, Object> row : plainKeys) {
            Long mid = ((Number) row.get("id")).longValue();
            String rawKey = String.valueOf(row.get("api_key")).trim();
            if (!rawKey.isEmpty()) {
                jdbcTemplate.update("UPDATE ai_model_config SET api_key = ? WHERE id = ?",
                        secretCryptoUtil.encrypt(rawKey), mid);
            }
        }
        if (!plainKeys.isEmpty()) {
            log.info("Encrypted {} legacy plaintext AI API keys with AES-256-GCM", plainKeys.size());
        }

        Integer agentCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_agent_policy", Integer.class);
        if (agentCount == null || agentCount == 0) {
            jdbcTemplate.update(
                    "INSERT INTO ai_agent_policy (agent_code, agent_name, description, enabled, allowed_roles, allowed_databases, system_prompt, daily_quota) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    "JOB_RAG", "校招岗位检索 Agent", "基于真实岗位与企业库进行多条件检索、去重筛选与防幻觉引用解答。",
                    1, "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN", "job,company,job_skill,system_notice",
                    "你是 JobInsight 校招岗位检索 Agent，必须严格依据授权数据库返回真实在招岗位，标注岗位ID与薪资。", 80
            );
            jdbcTemplate.update(
                    "INSERT INTO ai_agent_policy (agent_code, agent_name, description, enabled, allowed_roles, allowed_databases, system_prompt, daily_quota) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    "RESUME_MATCH", "简历诊断与投递策略 Agent", "读取个人教育背景、技能栈与意向城市，匹配高契合岗位并输出提升建议。",
                    1, "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN", "job,company,job_skill,user_profile,job_application",
                    "你是求职简历匹配诊断 Agent，结合用户技能画像与岗位要求给出分数拆解、缺口分析与投递优先级建议。", 50
            );
            jdbcTemplate.update(
                    "INSERT INTO ai_agent_policy (agent_code, agent_name, description, enabled, allowed_roles, allowed_databases, system_prompt, daily_quota) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    "COMPANY_COMPARE", "企业与薪资对比 Agent", "对目标企业、城市薪资水位、企业性质（央国企/民企/事业编）进行横向对比。",
                    1, "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN", "job,company,job_skill",
                    "你是校招企业与薪酬分析 Agent，客观对比不同城市、企业性质与岗位序列的薪资福利和门槛。", 50
            );
            jdbcTemplate.update(
                    "INSERT INTO ai_agent_policy (agent_code, agent_name, description, enabled, allowed_roles, allowed_databases, system_prompt, daily_quota) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    "CAREER_PLANNER", "校招时间线与冲刺规划 Agent", "结合投递看板进度、岗位截止时间与公告，规划笔面试冲刺节奏。",
                    1, "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN", "job,user_profile,job_application,system_notice",
                    "你是校招冲刺规划 Agent，重点关注投递截止日期、个人看板进度和校招公告节点，给出可执行日程。", 40
            );
            log.info("Seeded default AI agent policies");
        }
    }

    private void migrateJobColumns() {
        for (Map.Entry<String, String> entry : JOB_COLUMNS.entrySet()) {
            String col = entry.getKey();
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'job' AND COLUMN_NAME = ?",
                    Integer.class, col
            );
            if (count == null || count == 0) {
                String sql = "ALTER TABLE `job` ADD COLUMN `" + col + "` " + entry.getValue();
                jdbcTemplate.execute(sql);
                log.info("Added missing column job.{}", col);
            }
        }
        ensureIndex("idx_publish_date", "ALTER TABLE `job` ADD INDEX `idx_publish_date` (`publish_date`)");
        ensureIndex("idx_province_city", "ALTER TABLE `job` ADD INDEX `idx_province_city` (`province`, `city`)");
    }

    private void ensureTableColumn(String table, String col, String definition) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                Integer.class, table, col
        );
        if (count == null || count == 0) {
            jdbcTemplate.execute("ALTER TABLE `" + table + "` ADD COLUMN `" + col + "` " + definition);
            log.info("Added missing column {}.{}", table, col);
        }
    }

    private void ensureIndex(String indexName, String alterSql) {
        Integer idxCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'job' AND INDEX_NAME = ?",
                Integer.class, indexName
        );
        if (idxCount == null || idxCount == 0) {
            jdbcTemplate.execute(alterSql);
            log.info("Added missing index job.{}", indexName);
        }
    }

    private void migratePromoterRole() {
        jdbcTemplate.execute(
                "INSERT INTO `sys_role` (`role_code`, `role_name`, `description`, `status`) VALUES " +
                "('ROLE_PROMOTER', '推广员', '负责招聘信息录入、链接智能解析、飞书与表格导入同步及岗位信息完善', 1) " +
                "ON DUPLICATE KEY UPDATE `role_name` = VALUES(`role_name`), `description` = VALUES(`description`)"
        );
        Long promoterRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM sys_role WHERE role_code = 'ROLE_PROMOTER' LIMIT 1", Long.class);
        if (promoterRoleId != null) {
            for (int menuId : new int[]{1, 2, 4}) {
                jdbcTemplate.update(
                        "INSERT IGNORE INTO sys_role_menu (role_id, menu_id) VALUES (?, ?)",
                        promoterRoleId, menuId
                );
            }
        }
    }

    private void backfillProvinceAndCoords() {
        List<Job> jobs = jobMapper.selectList(new LambdaQueryWrapper<Job>()
                .isNull(Job::getProvince)
                .or().ne(Job::getGeoStatus, "SUCCESS")
                .or().isNull(Job::getPublishDate));
        int fixed = 0;
        for (Job job : jobs) {
            boolean dirty = false;
            String normalizedProv = JobCleanUtil.normalizeProvince(job.getProvince());
            if (!StringUtils.hasText(normalizedProv)) {
                JobCleanUtil.LocationResult loc = JobCleanUtil.normalizeLocation(
                        StringUtils.hasText(job.getRawLocation()) ? job.getRawLocation() : job.getCity());
                if (StringUtils.hasText(loc.province())) {
                    job.setProvince(loc.province());
                    dirty = true;
                }
            } else if (!normalizedProv.equals(job.getProvince())) {
                job.setProvince(normalizedProv);
                dirty = true;
            }
            if (!"SUCCESS".equals(job.getGeoStatus()) || job.getLng() == null || job.getLat() == null) {
                BigDecimal[] coords = JobCleanUtil.resolveCityCoords(job.getCity(), job.getProvince(), String.valueOf(job.getId()));
                if (coords != null) {
                    job.setLng(coords[0]);
                    job.setLat(coords[1]);
                    job.setGeoStatus("SUCCESS");
                    dirty = true;
                }
            }
            if (job.getPublishDate() == null && job.getFirstSeenAt() != null) {
                job.setPublishDate(job.getFirstSeenAt().toLocalDate());
                dirty = true;
            }
            if (!StringUtils.hasText(job.getHighlights()) && StringUtils.hasText(job.getJdClean())) {
                String hl = JobCleanUtil.extractHighlights(job.getJdClean());
                if (StringUtils.hasText(hl)) {
                    job.setHighlights(hl);
                    dirty = true;
                }
            }
            if (dirty) {
                jobMapper.updateById(job);
                fixed++;
            }
        }
        if (fixed > 0) {
            log.info("Backfilled province/coordinates/publishDate for {} existing jobs", fixed);
        }
    }

    private void migrateMusicTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS music_track (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  title VARCHAR(120) NOT NULL COMMENT '曲目名称',
                  artist VARCHAR(80) NOT NULL DEFAULT '未知歌手' COMMENT '歌手',
                  category VARCHAR(32) NOT NULL DEFAULT 'INSTRUMENTAL' COMMENT '分类: GEM / JAY / EMO / INSTRUMENTAL',
                  file_name VARCHAR(128) DEFAULT NULL COMMENT '上传后的文件名',
                  file_url VARCHAR(255) DEFAULT NULL COMMENT '可播放音频 URL（空表示待管理员上传 MP3）',
                  duration_sec INT NOT NULL DEFAULT 0 COMMENT '时长（秒）',
                  sort_order INT NOT NULL DEFAULT 100 COMMENT '排序权重（越小越靠前）',
                  enabled TINYINT NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
                  is_builtin TINYINT NOT NULL DEFAULT 0 COMMENT '1内置免版权纯音乐 0管理员曲目/待传槽位',
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  deleted TINYINT NOT NULL DEFAULT 0,
                  PRIMARY KEY (id),
                  KEY idx_music_cat_sort (category, sort_order)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='前台背景音乐与歌单配置表'
                """);

        ensureTableColumn("music_track", "play_count", "BIGINT NOT NULL DEFAULT 0 COMMENT '累计播放次数'");

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS music_play_log (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  track_id BIGINT NOT NULL COMMENT '曲目ID',
                  user_id BIGINT DEFAULT NULL COMMENT '播放用户ID',
                  play_date DATE NOT NULL COMMENT '播放日期',
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  PRIMARY KEY (id),
                  KEY idx_mpl_date_track (play_date, track_id),
                  KEY idx_mpl_track (track_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='背景音乐播放明细日志表'
                """);

        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM music_track WHERE deleted = 0", Integer.class);
        if (count != null && count > 0) {
            return;
        }

        // 1. 预置 3 首原创免版权温柔氛围纯音乐（打开即播，零版权风险）
        Object[][] seedTracks = new Object[][]{
                // 内置可立即播放的温柔纯音乐
                {"晨光暖雾", "JobInsight 原创纯音", "INSTRUMENTAL", "warm-morning.mp3", "/music/warm-morning.mp3", 45, 1, 1, 1},
                {"雨夜低语", "JobInsight 原创纯音", "INSTRUMENTAL", "rainy-evening.mp3", "/music/rainy-evening.mp3", 52, 2, 1, 1},
                {"安静星辉", "JobInsight 原创纯音", "INSTRUMENTAL", "quiet-starlight.mp3", "/music/quiet-starlight.mp3", 49, 3, 1, 1},
                // 邓紫棋 · 5 首温柔经典槽位（需管理员在后台上传个人合法 MP3）
                {"泡沫", "G.E.M. 邓紫棋", "GEM", null, null, 0, 11, 1, 0},
                {"光年之外", "G.E.M. 邓紫棋", "GEM", null, null, 0, 12, 1, 0},
                {"喜欢你", "G.E.M. 邓紫棋", "GEM", null, null, 0, 13, 1, 0},
                {"多远都要在一起", "G.E.M. 邓紫棋", "GEM", null, null, 0, 14, 1, 0},
                {"很久以后", "G.E.M. 邓紫棋", "GEM", null, null, 0, 15, 1, 0},
                // 周杰伦 · 5 首温柔经典槽位（需管理员在后台上传个人合法 MP3）
                {"晴天", "周杰伦", "JAY", null, null, 0, 21, 1, 0},
                {"七里香", "周杰伦", "JAY", null, null, 0, 22, 1, 0},
                {"安静", "周杰伦", "JAY", null, null, 0, 23, 1, 0},
                {"搁浅", "周杰伦", "JAY", null, null, 0, 24, 1, 0},
                {"最长的电影", "周杰伦", "JAY", null, null, 0, 25, 1, 0},
                // Emo 温柔经典 · 5 首槽位（需管理员在后台上传个人合法 MP3）
                {"慢慢喜欢你", "莫文蔚", "EMO", null, null, 0, 31, 1, 0},
                {"起风了", "买辣椒也用券", "EMO", null, null, 0, 32, 1, 0},
                {"体面", "于文文", "EMO", null, null, 0, 33, 1, 0},
                {"说散就散", "袁娅维", "EMO", null, null, 0, 34, 1, 0},
                {"嘉宾", "张远", "EMO", null, null, 0, 35, 1, 0}
        };

        for (Object[] row : seedTracks) {
            jdbcTemplate.update(
                    "INSERT INTO music_track (title, artist, category, file_name, file_url, duration_sec, sort_order, enabled, is_builtin) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    row
            );
        }
        log.info("Seeded {} music tracks (3 original gentle ambient MP3s + 15 upload slots)", seedTracks.length);
    }

    private void migrateTreeHoleTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS tree_hole_note (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  content VARCHAR(280) NOT NULL COMMENT '便签内容',
                  mood VARCHAR(24) NOT NULL DEFAULT '暖心' COMMENT '心情标签',
                  paper_color VARCHAR(16) NOT NULL DEFAULT '#fffdf8' COMMENT '便签纸色',
                  nickname VARCHAR(40) NOT NULL DEFAULT '晚风旅人' COMMENT '匿名署名',
                  user_id BIGINT DEFAULT NULL COMMENT '发帖用户ID（可为空表示访客匿名）',
                  hug_count INT NOT NULL DEFAULT 0 COMMENT '抱抱数',
                  empathy_count INT NOT NULL DEFAULT 0 COMMENT '同感数',
                  pinned TINYINT NOT NULL DEFAULT 0 COMMENT '是否置顶',
                  status TINYINT NOT NULL DEFAULT 1 COMMENT '1公开 0隐藏',
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  deleted TINYINT NOT NULL DEFAULT 0,
                  PRIMARY KEY (id),
                  KEY idx_tree_hole_mood_time (mood, created_at)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='每日一句与深夜树洞便签墙'
                """);

        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tree_hole_note WHERE deleted = 0", Integer.class);
        if (count != null && count > 0) {
            return;
        }

        Object[][] seeds = new Object[][]{
                {"欢迎来到深夜树洞。不管今天过得好不好，都可以在这里留一张小纸条，或者给陌生人一个抱抱。", "暖心", "#fdf3ed", "职析小纸条", 28, 19, 1},
                {"刚打开雨声白噪音配着纯音写完一份文档，突然觉得晚上十一点也没那么吵了。", "暖心", "#eef5f3", "晚风旅人", 14, 11, 0},
                {"今天其实什么大进展都没有，但按时吃了晚饭、喝了温水，还看了十分钟晚霞。", "开心", "#fffdf8", "晨光早行人", 12, 9, 0},
                {"有时候真的很羡慕那些目标特别清晰的人，不过转念一想，边走边看好像也可以。", "迷茫", "#f3f1fa", "窗边读书人", 17, 23, 0},
                {"这周连续忙了好几天，只想在周末安安静静睡到自然醒，什么消息都不看。", "疲惫", "#fffdf8", "夜归猫", 21, 26, 0},
                {"路过楼下便利店买了一杯热可可，店员还多送了一句晚安，瞬间被治愈。", "暖心", "#fdf3ed", "街角咖啡师", 16, 8, 0},
                {"希望正在熬夜的你也能早点关灯，明天一定会比今天轻松一点点。", "晚安", "#f3f1fa", "熬夜小星星", 25, 14, 0},
                {"把番茄钟开到 25 分钟居然真的看进去了，谢谢这个小角落。", "开心", "#eef5f3", "安静写字员", 9, 6, 0}
        };
        for (Object[] row : seeds) {
            jdbcTemplate.update(
                    "INSERT INTO tree_hole_note (content, mood, paper_color, nickname, hug_count, empathy_count, pinned, status) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?, 1)",
                    row
            );
        }
        log.info("Seeded {} tree hole mood notes", seeds.length);
    }

    private void migrateCommunityTables() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS community_post (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  user_id BIGINT NOT NULL,
                  post_type VARCHAR(24) NOT NULL DEFAULT 'CHAT' COMMENT 'CHAT/OFFER/INTERVIEW/HELP',
                  topic VARCHAR(32) NOT NULL DEFAULT '日常聊聊',
                  title VARCHAR(140) DEFAULT NULL,
                  content TEXT,
                  images_json TEXT DEFAULT NULL,
                  share_payload_json TEXT DEFAULT NULL,
                  like_count INT NOT NULL DEFAULT 0,
                  comment_count INT NOT NULL DEFAULT 0,
                  pinned TINYINT NOT NULL DEFAULT 0,
                  status TINYINT NOT NULL DEFAULT 1,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  deleted TINYINT NOT NULL DEFAULT 0,
                  PRIMARY KEY (id),
                  KEY idx_cp_type_time (post_type, created_at),
                  KEY idx_cp_user (user_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天广场动态表'
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS community_comment (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  post_id BIGINT NOT NULL,
                  user_id BIGINT NOT NULL,
                  reply_to_user_id BIGINT DEFAULT NULL,
                  content VARCHAR(600) NOT NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  deleted TINYINT NOT NULL DEFAULT 0,
                  PRIMARY KEY (id),
                  KEY idx_cc_post (post_id, created_at)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天广场评论表'
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS community_post_like (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  post_id BIGINT NOT NULL,
                  user_id BIGINT NOT NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  PRIMARY KEY (id),
                  UNIQUE KEY uk_cpl_post_user (post_id, user_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='动态点赞表'
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS user_friend (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  user_id BIGINT NOT NULL,
                  friend_id BIGINT NOT NULL,
                  note VARCHAR(120) DEFAULT NULL,
                  status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/ACCEPTED/REJECTED',
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  PRIMARY KEY (id),
                  KEY idx_uf_user (user_id),
                  KEY idx_uf_friend (friend_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='好友关系表'
                """);

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS chat_message (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  sender_id BIGINT NOT NULL,
                  receiver_id BIGINT NOT NULL,
                  msg_type VARCHAR(16) NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT/IMAGE/OFFER/INTERVIEW',
                  content TEXT,
                  payload_json TEXT DEFAULT NULL,
                  is_read TINYINT NOT NULL DEFAULT 0,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  deleted TINYINT NOT NULL DEFAULT 0,
                  PRIMARY KEY (id),
                  KEY idx_cm_pair (sender_id, receiver_id, id),
                  KEY idx_cm_recv_read (receiver_id, is_read)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='好友私聊消息表'
                """);

        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM community_post WHERE deleted = 0", Integer.class);
        if (count != null && count > 0) return;

        Long adminId = jdbcTemplate.query("SELECT id FROM sys_user WHERE username = 'admin' LIMIT 1",
                rs -> rs.next() ? rs.getLong("id") : null);
        Long studentId = jdbcTemplate.query("SELECT id FROM sys_user WHERE username = 'student' LIMIT 1",
                rs -> rs.next() ? rs.getLong("id") : adminId);
        if (adminId == null) return;
        if (studentId == null) studentId = adminId;

        jdbcTemplate.update(
                "INSERT INTO community_post (user_id, post_type, topic, title, content, like_count, comment_count, pinned, status) VALUES (?, 'CHAT', '日常聊聊', ?, ?, 12, 0, 1, 1)",
                adminId, "欢迎来到职析聊天广场 🎉",
                "大家可以在这里晒自己的 Offer 卡片、转发面经真题、发图片和表情交流吐槽，也可以点开对方头像加好友发起一对一私聊。祝各位秋招顺顺利利，早日上岸！"
        );
        jdbcTemplate.update(
                "INSERT INTO community_post (user_id, post_type, topic, title, content, share_payload_json, like_count, comment_count, pinned, status) VALUES (?, 'OFFER', '晒Offer', ?, ?, ?, 9, 0, 0, 1)",
                studentId, "收到第一份研发 OC，分享一下供大家参考",
                "双非本+一段实习，面了三轮技术面和一轮 HR 面，终于等到了！城市和生活成本算下来还挺香，有同样在等开奖的同学欢迎私聊交流 😊",
                "{\"company\":\"某互联网科技\",\"role\":\"Java 后端开发\",\"city\":\"杭州\",\"package\":\"20k × 15薪\",\"bonus\":\"签字费 + 住房补贴\",\"education\":\"本科\"}"
        );
        jdbcTemplate.update(
                "INSERT INTO community_post (user_id, post_type, topic, title, content, share_payload_json, like_count, comment_count, pinned, status) VALUES (?, 'INTERVIEW', '面经分享', ?, ?, ?, 15, 0, 0, 1)",
                adminId, "热门后端一面高频考点汇总",
                "整理了一份最近大家常被问到的问题，建议配合右下角白噪音和番茄钟过一遍，觉得有用可以收藏或转发给好友～",
                "{\"companyName\":\"华为技术有限公司\",\"role\":\"通用软件开发工程师\",\"round\":\"一面\",\"difficulty\":\"适中\",\"excerpt\":\"1. 手撕算法：滑动窗口求最长无重复子串 2. 项目的并发瓶颈如何定位与优化？ 3. TCP 拥塞控制与粘包处理机制\"}"
        );
        log.info("Seeded starter community posts");
    }

    private void migrateInterviewAndTalkTables() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS interview_post (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  user_id BIGINT DEFAULT NULL COMMENT '发布人ID',
                  company_name VARCHAR(128) NOT NULL COMMENT '企业名称',
                  role VARCHAR(128) NOT NULL COMMENT '岗位名称',
                  round VARCHAR(32) NOT NULL DEFAULT '一面' COMMENT '轮次: 笔试/一面/二面/HR面/OC/经验',
                  result VARCHAR(32) NOT NULL DEFAULT '待通知' COMMENT '结果: 通过/待通知/未通过',
                  difficulty VARCHAR(16) NOT NULL DEFAULT '适中' COMMENT '难度: 偏易/适中/偏难',
                  questions TEXT NOT NULL COMMENT '高频问题与考察内容',
                  advice TEXT DEFAULT NULL COMMENT '复盘建议',
                  author VARCHAR(64) NOT NULL DEFAULT '匿名求职者' COMMENT '展示作者名',
                  likes INT NOT NULL DEFAULT 0 COMMENT '点赞数',
                  status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED' COMMENT 'PUBLISHED / HIDDEN',
                  is_official TINYINT NOT NULL DEFAULT 0 COMMENT '1官方真题/精选 0用户投稿',
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  deleted TINYINT NOT NULL DEFAULT 0,
                  PRIMARY KEY (id),
                  KEY idx_ip_status_time (status, created_at),
                  KEY idx_ip_company (company_name)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='面经复盘与笔试情报表'
                """);

        Integer ivCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM interview_post WHERE deleted = 0", Integer.class);
        if (ivCount == null || ivCount == 0) {
            jdbcTemplate.update(
                    "INSERT INTO interview_post (company_name, role, round, result, difficulty, questions, advice, author, likes, status, is_official) VALUES (?,?,?,?,?,?,?,?,?,'PUBLISHED',1)",
                    "华为技术有限公司", "通用软件开发工程师", "一面", "通过", "适中",
                    "1. 手撕算法：滑动窗口求最长无重复子串\n2. 项目的并发瓶颈如何定位与优化？\n3. TCP 拥塞控制与粘包处理机制",
                    "手撕代码建议边写边讲边界用例，面试官很看重工程规范和项目里真实踩过的坑。", "往届参考样例", 42
            );
            jdbcTemplate.update(
                    "INSERT INTO interview_post (company_name, role, round, result, difficulty, questions, advice, author, likes, status, is_official) VALUES (?,?,?,?,?,?,?,?,?,'PUBLISHED',1)",
                    "中国工商银行总行", "信息科技部研发岗", "笔试", "通过", "偏易",
                    "行测 + 计算机综合（操作系统/数据库索引/Java 集合）+ 少量英语阅读，时间偏紧建议先做擅长模块。",
                    "国企科技岗笔试重基础覆盖面，考前刷一遍高频 408 选择题效率很高。", "往届参考样例", 31
            );
            jdbcTemplate.update(
                    "INSERT INTO interview_post (company_name, role, round, result, difficulty, questions, advice, author, likes, status, is_official) VALUES (?,?,?,?,?,?,?,?,?,'PUBLISHED',1)",
                    "阿里巴巴集团", "AI 应用研发工程师", "二面", "待通知", "偏难",
                    "1. RAG 召回准确率低怎么从切分、向量、重排三层排查？\n2. Agent 工具调用失败与防幻觉策略设计\n3. System Design：设计一个多源实时招聘采集系统",
                    "提前把自己的项目画成架构图，讲清楚评估指标（如 Recall@K、幻觉率下降百分比）。", "往届参考样例", 58
            );
            log.info("Seeded starter interview posts");
        }

        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS campus_talk (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  title VARCHAR(160) NOT NULL COMMENT '宣讲/双选会主题',
                  organizer VARCHAR(128) NOT NULL COMMENT '主办企业/机构',
                  event_date VARCHAR(16) NOT NULL COMMENT '日期 YYYY-MM-DD',
                  start_time VARCHAR(16) NOT NULL DEFAULT '19:00' COMMENT '开始时间',
                  end_time VARCHAR(16) NOT NULL DEFAULT '20:30' COMMENT '结束时间',
                  mode VARCHAR(32) NOT NULL DEFAULT '线上宣讲' COMMENT '线上宣讲/线下宣讲/双选会',
                  location VARCHAR(255) NOT NULL DEFAULT '' COMMENT '地点或直播间',
                  link VARCHAR(512) DEFAULT NULL COMMENT '报名或直播链接',
                  status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED' COMMENT 'PUBLISHED / HIDDEN',
                  is_official TINYINT NOT NULL DEFAULT 1,
                  created_by BIGINT DEFAULT NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  deleted TINYINT NOT NULL DEFAULT 0,
                  PRIMARY KEY (id),
                  KEY idx_ct_date_status (event_date, status)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='宣讲会与双选会日程表'
                """);

        Integer ctCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM campus_talk WHERE deleted = 0", Integer.class);
        if (ctCount == null || ctCount == 0) {
            jdbcTemplate.update(
                    "INSERT INTO campus_talk (title, organizer, event_date, start_time, end_time, mode, location, status, is_official) VALUES (?,?,?,?,?,?,?,'PUBLISHED',1)",
                    "2027 届秋招核心研发专场空中宣讲会", "华为技术有限公司", "2026-12-30", "19:00", "20:30", "线上宣讲", "线上直播（腾讯会议 / 官方校招频道）"
            );
            jdbcTemplate.update(
                    "INSERT INTO campus_talk (title, organizer, event_date, start_time, end_time, mode, location, status, is_official) VALUES (?,?,?,?,?,?,?,'PUBLISHED',1)",
                    "高校毕业生央国企 / 银行科技岗冬季双选会", "校就业指导中心", "2027-01-03", "13:30", "17:00", "双选会", "大学生活动中心一楼招聘大厅"
            );
            jdbcTemplate.update(
                    "INSERT INTO campus_talk (title, organizer, event_date, start_time, end_time, mode, location, status, is_official) VALUES (?,?,?,?,?,?,?,'PUBLISHED',1)",
                    "AI 与云计算工程专场技术分享 & 答疑", "阿里云智能", "2027-01-06", "19:30", "21:00", "线上宣讲", "线上直播间"
            );
            log.info("Seeded starter campus talks");
        }
    }

    private void migrateWorkspaceDocTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS user_workspace_doc (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  user_id BIGINT NOT NULL COMMENT '所属用户ID',
                  doc_type VARCHAR(32) NOT NULL COMMENT 'RESUME_STUDIO / OFFER_COMPARE / ONBOARDING',
                  content_json LONGTEXT NOT NULL COMMENT '序列化JSON数据',
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  PRIMARY KEY (id),
                  UNIQUE KEY uk_uwd_user_type (user_id, doc_type)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户个人工作台云端存档表'
                """);
    }

    private void migrateJobFeedbackTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS job_feedback (
                  id BIGINT NOT NULL AUTO_INCREMENT,
                  user_id BIGINT DEFAULT NULL COMMENT '反馈用户ID',
                  username VARCHAR(64) DEFAULT NULL COMMENT '用户名',
                  job_id BIGINT DEFAULT NULL COMMENT '关联岗位ID（为空表示全站建议）',
                  job_title VARCHAR(160) DEFAULT NULL COMMENT '岗位名称快照',
                  company_name VARCHAR(128) DEFAULT NULL COMMENT '企业名称快照',
                  feedback_type VARCHAR(32) NOT NULL DEFAULT 'LINK_BROKEN' COMMENT 'LINK_BROKEN/CLOSED/SALARY_ERROR/SUGGESTION',
                  content TEXT NOT NULL COMMENT '详细说明',
                  status VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / RESOLVED / IGNORED',
                  admin_reply VARCHAR(500) DEFAULT NULL COMMENT '运营处理备注',
                  handled_by BIGINT DEFAULT NULL,
                  handled_at DATETIME DEFAULT NULL,
                  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  deleted TINYINT NOT NULL DEFAULT 0,
                  PRIMARY KEY (id),
                  KEY idx_jf_status_time (status, created_at),
                  KEY idx_jf_job (job_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='岗位纠错与用户反馈表'
                """);
    }

    private void migrateTrafficTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS sys_daily_traffic (
                  stat_date DATE NOT NULL COMMENT '统计日期',
                  pv_count BIGINT NOT NULL DEFAULT 0 COMMENT '页面浏览量 PV',
                  uv_count BIGINT NOT NULL DEFAULT 0 COMMENT '独立访客数 UV',
                  api_requests BIGINT NOT NULL DEFAULT 0 COMMENT '业务 API 请求数',
                  api_errors BIGINT NOT NULL DEFAULT 0 COMMENT '异常请求数(5xx)',
                  total_latency_ms BIGINT NOT NULL DEFAULT 0 COMMENT '累计响应耗时(毫秒)',
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  PRIMARY KEY (stat_date)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='每日访问量与接口流量汇总表'
                """);
    }

    private void cleanupStaleSyncLogs() {
        try {
            int fixed = jdbcTemplate.update(
                    "UPDATE sync_task_log SET status = 'FAILED', finished_at = NOW(), " +
                            "error_summary = CONCAT(COALESCE(error_summary, ''), '服务重启，上次同步任务中断') " +
                            "WHERE status = 'RUNNING'");
            if (fixed > 0) {
                log.info("Marked {} stale RUNNING sync_task_log entries as FAILED on startup", fixed);
            }
        } catch (Exception ignored) {
            // table may not exist yet on clean DB
        }
    }
}
