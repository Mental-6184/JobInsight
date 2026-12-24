package com.jobinsight.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.Company;
import com.jobinsight.entity.Job;
import com.jobinsight.mapper.CompanyMapper;
import com.jobinsight.mapper.JobMapper;
import com.jobinsight.service.etl.JobCleanUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
        migrateAiTables();
        reclassifyCompanies();
        fixAnnualSalaryOutliers();
        backfillProvinceAndCoords();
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
                  `max_tokens` INT NOT NULL DEFAULT 2048 COMMENT '最大Token',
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

        Integer modelCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_model_config", Integer.class);
        if (modelCount == null || modelCount == 0) {
            jdbcTemplate.update(
                    "INSERT INTO ai_model_config (name, provider, model_id, base_url, api_key, temperature, max_tokens, is_default, enabled, allowed_roles, description) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    "JobInsight 规则推理引擎 (内置)", "LOCAL_RULE", "rule-engine-v2", "internal://rule-engine", "",
                    0.20, 2048, 1, 1, "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN",
                    "零幻觉本地可解释检索与四维诊断引擎，无外部 Key 时自动作为主力兜底"
            );
            jdbcTemplate.update(
                    "INSERT INTO ai_model_config (name, provider, model_id, base_url, api_key, temperature, max_tokens, is_default, enabled, allowed_roles, description) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    "DeepSeek-V3 / OpenAI 兼容模型", "OPENAI_COMPAT", "deepseek-chat", "https://api.deepseek.com/v1", "",
                    0.30, 4096, 0, 0, "ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN",
                    "填入 API Key 并启用后即可解锁大模型流式深度推演"
            );
            log.info("Seeded default AI model configs");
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
}
