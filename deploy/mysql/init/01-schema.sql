-- JobInsight（职析）数据库初始化建表脚本 (MySQL 8.0)
CREATE DATABASE IF NOT EXISTS `jobinsight` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE `jobinsight`;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- 1. 用户表
CREATE TABLE IF NOT EXISTS `sys_user` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `username` VARCHAR(64) NOT NULL COMMENT '用户名',
  `password_hash` VARCHAR(128) NOT NULL COMMENT 'BCrypt加密密码',
  `nickname` VARCHAR(64) DEFAULT NULL COMMENT '昵称',
  `email` VARCHAR(128) DEFAULT NULL COMMENT '邮箱',
  `phone` VARCHAR(32) DEFAULT NULL COMMENT '手机号',
  `avatar` VARCHAR(512) DEFAULT NULL COMMENT '头像URL',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '状态: 1正常 0禁用',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除: 0未删除 1已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`),
  UNIQUE KEY `uk_email` (`email`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统用户表';

-- 2. 角色表
CREATE TABLE IF NOT EXISTS `sys_role` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '角色ID',
  `role_code` VARCHAR(32) NOT NULL COMMENT '角色编码',
  `role_name` VARCHAR(64) NOT NULL COMMENT '角色名称',
  `description` VARCHAR(255) DEFAULT NULL COMMENT '角色描述',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '状态: 1启用 0禁用',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_code` (`role_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='角色表';

-- 3. 用户角色关联表
CREATE TABLE IF NOT EXISTS `sys_user_role` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `role_id` BIGINT NOT NULL COMMENT '角色ID',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_role` (`user_id`, `role_id`),
  KEY `idx_role_id` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户角色关联表';

-- 4. 菜单及权限表
CREATE TABLE IF NOT EXISTS `sys_menu` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '菜单ID',
  `parent_id` BIGINT NOT NULL DEFAULT 0 COMMENT '父菜单ID',
  `menu_name` VARCHAR(64) NOT NULL COMMENT '菜单/权限名称',
  `permission_code` VARCHAR(64) DEFAULT NULL COMMENT '权限标识',
  `route_path` VARCHAR(128) DEFAULT NULL COMMENT '前端路由路径',
  `menu_type` VARCHAR(16) NOT NULL DEFAULT 'MENU' COMMENT '类型: DIR/MENU/BUTTON',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序',
  `icon` VARCHAR(64) DEFAULT NULL COMMENT '图标',
  `visible` TINYINT NOT NULL DEFAULT 1 COMMENT '是否可见: 1是 0否',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_parent_id` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菜单及权限表';

-- 5. 角色菜单关联表
CREATE TABLE IF NOT EXISTS `sys_role_menu` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `role_id` BIGINT NOT NULL COMMENT '角色ID',
  `menu_id` BIGINT NOT NULL COMMENT '菜单ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_menu` (`role_id`, `menu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='角色菜单关联表';

-- 6. 企业信息表
CREATE TABLE IF NOT EXISTS `company` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '企业ID',
  `name` VARCHAR(128) NOT NULL COMMENT '企业名称',
  `normalized_name` VARCHAR(128) NOT NULL COMMENT '标准化企业名称',
  `industry` VARCHAR(64) DEFAULT NULL COMMENT '所属行业',
  `scale` VARCHAR(32) DEFAULT NULL COMMENT '企业规模',
  `company_type` VARCHAR(32) DEFAULT NULL COMMENT '企业性质(国企/互联网/外企等)',
  `website` VARCHAR(255) DEFAULT NULL COMMENT '官网地址',
  `logo_url` VARCHAR(512) DEFAULT NULL COMMENT 'Logo URL',
  `city` VARCHAR(64) DEFAULT NULL COMMENT '总部城市',
  `description` TEXT DEFAULT NULL COMMENT '企业简介',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_normalized_name` (`normalized_name`),
  KEY `idx_industry` (`industry`),
  KEY `idx_city` (`city`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='企业信息表';

-- 7. 招聘岗位表
CREATE TABLE IF NOT EXISTS `job` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '岗位ID',
  `company_id` BIGINT NOT NULL COMMENT '企业ID',
  `title` VARCHAR(128) NOT NULL COMMENT '岗位名称',
  `category` VARCHAR(64) DEFAULT NULL COMMENT '岗位类别',
  `recruit_batch` VARCHAR(32) DEFAULT NULL COMMENT '校招批次(秋招/春招/实习/提前批)',
  `province` VARCHAR(32) DEFAULT NULL COMMENT '省份',
  `city` VARCHAR(64) DEFAULT NULL COMMENT '城市',
  `district` VARCHAR(64) DEFAULT NULL COMMENT '区县',
  `raw_location` VARCHAR(128) DEFAULT NULL COMMENT '原始地点文本',
  `salary_raw` VARCHAR(64) DEFAULT NULL COMMENT '原始薪资文本',
  `salary_min` INT DEFAULT NULL COMMENT '解析最低月薪(元)',
  `salary_max` INT DEFAULT NULL COMMENT '解析最高月薪(元)',
  `salary_currency` VARCHAR(16) DEFAULT 'CNY' COMMENT '币种',
  `salary_period` VARCHAR(16) DEFAULT 'MONTH' COMMENT '计薪周期: MONTH/DAY/YEAR',
  `salary_months` DECIMAL(4,1) DEFAULT 12.0 COMMENT '年薪月数',
  `salary_parse_status` VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN' COMMENT '薪资解析状态: PARSED/DAILY/NEGOTIABLE/UNKNOWN',
  `education_req` VARCHAR(32) DEFAULT NULL COMMENT '学历要求',
  `experience_req` VARCHAR(32) DEFAULT NULL COMMENT '经验要求',
  `major_req` VARCHAR(255) DEFAULT NULL COMMENT '专业要求',
  `target_grad_years` VARCHAR(64) DEFAULT NULL COMMENT '面向届别(如2027届/27-28届)',
  `recruit_type` VARCHAR(32) DEFAULT NULL COMMENT '招聘类型(校招全职/实习/管培生/事业编)',
  `headcount` VARCHAR(32) DEFAULT NULL COMMENT '招聘人数',
  `publish_date` DATE DEFAULT NULL COMMENT '招聘发布/收录日期',
  `deadline_raw` VARCHAR(64) DEFAULT NULL COMMENT '投递截止时间原始文本',
  `deadline_date` DATE DEFAULT NULL COMMENT '解析后的截止日期',
  `referral_code` VARCHAR(64) DEFAULT NULL COMMENT '内推码/投递暗号',
  `apply_method` VARCHAR(255) DEFAULT NULL COMMENT '投递方式说明/邮箱',
  `announcement_url` VARCHAR(512) DEFAULT NULL COMMENT '招聘简章/推文原文链接',
  `highlights` VARCHAR(512) DEFAULT NULL COMMENT '岗位亮点福利标签(逗号分隔)',
  `link_parse_status` VARCHAR(24) NOT NULL DEFAULT 'NONE' COMMENT '链接抓取状态: NONE/SUCCESS/PARTIAL/FAILED',
  `created_by` BIGINT DEFAULT NULL COMMENT '录入人用户ID',
  `jd_raw` MEDIUMTEXT DEFAULT NULL COMMENT '原始JD',
  `jd_clean` MEDIUMTEXT DEFAULT NULL COMMENT '清洗后JD',
  `bonus_points` TEXT DEFAULT NULL COMMENT '加分项',
  `apply_url` VARCHAR(512) DEFAULT NULL COMMENT '原始投递链接',
  `status` VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' COMMENT '在招状态: ACTIVE/PENDING_VERIFY/EXPIRED/OFFLINE',
  `audit_status` VARCHAR(16) NOT NULL DEFAULT 'APPROVED' COMMENT '审核状态: APPROVED/PENDING/REJECTED',
  `lng` DECIMAL(10,6) DEFAULT NULL COMMENT '经度',
  `lat` DECIMAL(10,6) DEFAULT NULL COMMENT '纬度',
  `geo_status` VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT '地理编码状态: SUCCESS/PENDING/FAILED',
  `idempotent_key` VARCHAR(64) NOT NULL COMMENT '幂等去重键',
  `is_demo` TINYINT NOT NULL DEFAULT 0 COMMENT '是否演示数据: 0真实 1演示',
  `first_seen_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次采集时间',
  `last_verified_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近核验时间',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_idempotent_key` (`idempotent_key`),
  KEY `idx_company_id` (`company_id`),
  KEY `idx_province_city` (`province`, `city`),
  KEY `idx_city_cat_status` (`city`, `category`, `status`),
  KEY `idx_batch_edu` (`recruit_batch`, `education_req`),
  KEY `idx_publish_date` (`publish_date`),
  KEY `idx_salary_range` (`salary_min`, `salary_max`),
  KEY `idx_geo` (`geo_status`, `lng`, `lat`),
  KEY `idx_verified_at` (`last_verified_at`),
  FULLTEXT KEY `ft_title_jd` (`title`, `jd_clean`) WITH PARSER ngram
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='招聘岗位表';

-- 8. 岗位来源信息表
CREATE TABLE IF NOT EXISTS `job_source` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `job_id` BIGINT NOT NULL COMMENT '岗位ID',
  `source_type` VARCHAR(32) NOT NULL COMMENT '来源类型: FEISHU_API/FEISHU_WEB/CSV/EXCEL/CRAWLER/DEMO',
  `source_name` VARCHAR(128) NOT NULL COMMENT '来源名称',
  `source_job_id` VARCHAR(128) DEFAULT NULL COMMENT '源系统岗位ID',
  `source_url` VARCHAR(512) DEFAULT NULL COMMENT '源页面链接',
  `content_hash` VARCHAR(64) DEFAULT NULL COMMENT '内容哈希',
  `synced_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '同步时间',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_job_id` (`job_id`),
  KEY `idx_source_type_id` (`source_type`, `source_job_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='岗位来源信息表';

-- 9. 岗位技能标签表
CREATE TABLE IF NOT EXISTS `job_skill` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `job_id` BIGINT NOT NULL COMMENT '岗位ID',
  `skill_name` VARCHAR(64) NOT NULL COMMENT '技能名称',
  `skill_category` VARCHAR(32) DEFAULT NULL COMMENT '技能分类',
  `is_required` TINYINT NOT NULL DEFAULT 1 COMMENT '是否核心要求: 1是 0加分项',
  `source_type` VARCHAR(16) NOT NULL DEFAULT 'RULE' COMMENT '提取方式: RULE/LLM/MANUAL',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_job_skill` (`job_id`, `skill_name`),
  KEY `idx_skill_name` (`skill_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='岗位技能标签表';

-- 10. 用户个人资料表
CREATE TABLE IF NOT EXISTS `user_profile` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `real_name` VARCHAR(64) DEFAULT NULL COMMENT '姓名',
  `school` VARCHAR(128) DEFAULT NULL COMMENT '毕业院校',
  `major` VARCHAR(128) DEFAULT NULL COMMENT '专业',
  `graduation_year` INT DEFAULT NULL COMMENT '毕业年份',
  `education` VARCHAR(32) DEFAULT NULL COMMENT '学历(本科/硕士/博士/大专)',
  `skills_json` JSON DEFAULT NULL COMMENT '个人技能标签数组',
  `resume_text` TEXT DEFAULT NULL COMMENT '脱敏简历文本',
  `resume_file_name` VARCHAR(128) DEFAULT NULL COMMENT '简历文件名',
  `resume_updated_at` DATETIME DEFAULT NULL COMMENT '简历更新时间',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户个人资料表';

-- 11. 用户求职偏好表
CREATE TABLE IF NOT EXISTS `user_preference` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `target_cities` VARCHAR(255) DEFAULT NULL COMMENT '意向城市(逗号分隔)',
  `target_categories` VARCHAR(255) DEFAULT NULL COMMENT '意向岗位类别(逗号分隔)',
  `expected_salary_min` INT DEFAULT NULL COMMENT '期望最低月薪(元)',
  `expected_salary_max` INT DEFAULT NULL COMMENT '期望最高月薪(元)',
  `recruit_batch` VARCHAR(32) DEFAULT NULL COMMENT '目标校招批次',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户求职偏好表';

-- 12. 用户岗位收藏表
CREATE TABLE IF NOT EXISTS `user_favorite` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `job_id` BIGINT NOT NULL COMMENT '岗位ID',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '收藏时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_job` (`user_id`, `job_id`),
  KEY `idx_job_id` (`job_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户岗位收藏表';

-- 13. 求职投递记录表
CREATE TABLE IF NOT EXISTS `job_application` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '投递ID',
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `job_id` BIGINT NOT NULL COMMENT '岗位ID',
  `status` VARCHAR(24) NOT NULL DEFAULT 'TO_APPLY' COMMENT '状态: TO_APPLY/APPLIED/WRITTEN_TEST/INTERVIEW/OFFER/REJECTED/CLOSED',
  `notes` TEXT DEFAULT NULL COMMENT '求职备注',
  `applied_at` DATETIME DEFAULT NULL COMMENT '投递时间',
  `status_updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '状态更新时间',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_job_app` (`user_id`, `job_id`),
  KEY `idx_user_status` (`user_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='求职投递记录表';

-- 14. 岗位订阅规则表
CREATE TABLE IF NOT EXISTS `subscription_rule` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '订阅ID',
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `rule_name` VARCHAR(64) NOT NULL COMMENT '规则名称',
  `target_cities` VARCHAR(255) DEFAULT NULL COMMENT '关注城市(逗号分隔)',
  `keywords` VARCHAR(255) DEFAULT NULL COMMENT '关注关键词(逗号分隔)',
  `job_category` VARCHAR(64) DEFAULT NULL COMMENT '岗位类别',
  `min_salary` INT DEFAULT NULL COMMENT '最低月薪(元)',
  `enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用: 1启用 0暂停',
  `notify_channel` VARCHAR(32) NOT NULL DEFAULT 'IN_APP' COMMENT '推送渠道: IN_APP/EMAIL/FEISHU',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_user_enabled` (`user_id`, `enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='岗位订阅规则表';

-- 15. 消息通知表
CREATE TABLE IF NOT EXISTS `notification` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '通知ID',
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `subscription_id` BIGINT DEFAULT NULL COMMENT '订阅规则ID',
  `job_id` BIGINT DEFAULT NULL COMMENT '关联岗位ID',
  `title` VARCHAR(128) NOT NULL COMMENT '通知标题',
  `content` TEXT NOT NULL COMMENT '通知内容',
  `channel` VARCHAR(32) NOT NULL DEFAULT 'IN_APP' COMMENT '发送渠道',
  `send_status` VARCHAR(16) NOT NULL DEFAULT 'SENT' COMMENT '发送状态: SENT/FAILED/PENDING',
  `fail_reason` VARCHAR(255) DEFAULT NULL COMMENT '失败原因',
  `is_read` TINYINT NOT NULL DEFAULT 0 COMMENT '是否已读: 0未读 1已读',
  `read_at` DATETIME DEFAULT NULL COMMENT '阅读时间',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_sub_job` (`user_id`, `subscription_id`, `job_id`),
  KEY `idx_user_read` (`user_id`, `is_read`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='消息通知表';

-- 16. 数据同步日志表
CREATE TABLE IF NOT EXISTS `sync_task_log` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `source_type` VARCHAR(32) NOT NULL COMMENT '数据源类型',
  `source_name` VARCHAR(128) NOT NULL COMMENT '数据源名称',
  `trigger_type` VARCHAR(16) NOT NULL DEFAULT 'MANUAL' COMMENT '触发方式: SCHEDULE/MANUAL',
  `triggered_by` VARCHAR(64) DEFAULT NULL COMMENT '触发人',
  `status` VARCHAR(16) NOT NULL DEFAULT 'RUNNING' COMMENT '状态: RUNNING/SUCCESS/PARTIAL/FAILED',
  `total_read` INT NOT NULL DEFAULT 0 COMMENT '读取总数',
  `inserted_count` INT NOT NULL DEFAULT 0 COMMENT '新增数',
  `updated_count` INT NOT NULL DEFAULT 0 COMMENT '更新数',
  `invalidated_count` INT NOT NULL DEFAULT 0 COMMENT '失效数',
  `failed_count` INT NOT NULL DEFAULT 0 COMMENT '失败数',
  `duration_ms` BIGINT DEFAULT NULL COMMENT '耗时(ms)',
  `error_summary` TEXT DEFAULT NULL COMMENT '异常摘要',
  `started_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
  `finished_at` DATETIME DEFAULT NULL COMMENT '结束时间',
  PRIMARY KEY (`id`),
  KEY `idx_started_at` (`started_at`),
  KEY `idx_source_status` (`source_type`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据同步日志表';

-- 17. 地理编码缓存表
CREATE TABLE IF NOT EXISTS `geo_cache` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `address_key` VARCHAR(128) NOT NULL COMMENT '标准化地址键',
  `province` VARCHAR(32) DEFAULT NULL COMMENT '省',
  `city` VARCHAR(64) DEFAULT NULL COMMENT '市',
  `district` VARCHAR(64) DEFAULT NULL COMMENT '区县',
  `adcode` VARCHAR(16) DEFAULT NULL COMMENT '行政区划编码',
  `lng` DECIMAL(10,6) DEFAULT NULL COMMENT '经度',
  `lat` DECIMAL(10,6) DEFAULT NULL COMMENT '纬度',
  `provider` VARCHAR(16) NOT NULL DEFAULT 'AMAP' COMMENT '编码服务商',
  `hit_count` INT NOT NULL DEFAULT 1 COMMENT '命中次数',
  `status` VARCHAR(16) NOT NULL DEFAULT 'SUCCESS' COMMENT '状态: SUCCESS/FAILED',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_address_key` (`address_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='地理编码缓存表';

-- 18. 后台操作审计表
CREATE TABLE IF NOT EXISTS `audit_log` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '审计ID',
  `operator_id` BIGINT DEFAULT NULL COMMENT '操作人ID',
  `operator_name` VARCHAR(64) DEFAULT NULL COMMENT '操作人用户名',
  `module` VARCHAR(32) NOT NULL COMMENT '操作模块',
  `action` VARCHAR(64) NOT NULL COMMENT '操作动作',
  `target_type` VARCHAR(32) DEFAULT NULL COMMENT '目标对象类型',
  `target_id` VARCHAR(64) DEFAULT NULL COMMENT '目标对象ID',
  `detail` VARCHAR(512) DEFAULT NULL COMMENT '操作详情(脱敏)',
  `ip_address` VARCHAR(64) DEFAULT NULL COMMENT '客户端IP',
  `result` VARCHAR(16) NOT NULL DEFAULT 'SUCCESS' COMMENT '操作结果: SUCCESS/FAIL',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  PRIMARY KEY (`id`),
  KEY `idx_operator` (`operator_id`),
  KEY `idx_module_time` (`module`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='后台操作审计表';

-- 19. 敏感词表
CREATE TABLE IF NOT EXISTS `sensitive_word` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `word` VARCHAR(64) NOT NULL COMMENT '敏感词',
  `category` VARCHAR(32) DEFAULT 'GENERAL' COMMENT '分类',
  `level` TINYINT NOT NULL DEFAULT 1 COMMENT '级别: 1提示 2拦截',
  `enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用',
  `created_by` BIGINT DEFAULT NULL COMMENT '创建人',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_word` (`word`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='敏感词表';

-- 22. AI模型配置表
CREATE TABLE IF NOT EXISTS `ai_model_config` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '模型ID',
  `name` VARCHAR(64) NOT NULL COMMENT '展示名称',
  `provider` VARCHAR(32) NOT NULL DEFAULT 'OPENAI_COMPAT' COMMENT '服务商',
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI模型配置表';

-- 23. AI Agent 权限与数据库授权表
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI Agent权限与数据库授权表';

-- 20. 系统公告表
CREATE TABLE IF NOT EXISTS `system_notice` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '公告ID',
  `title` VARCHAR(128) NOT NULL COMMENT '公告标题',
  `content` TEXT NOT NULL COMMENT '公告内容',
  `notice_type` VARCHAR(24) NOT NULL DEFAULT 'INFO' COMMENT '类型: INFO/WARNING/MAINTENANCE',
  `status` VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED' COMMENT '状态: DRAFT/PUBLISHED/ARCHIVED',
  `published_by` BIGINT DEFAULT NULL COMMENT '发布人ID',
  `published_at` DATETIME DEFAULT NULL COMMENT '发布时间',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_status_pub` (`status`, `published_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统公告表';

-- 21. 系统参数配置表
CREATE TABLE IF NOT EXISTS `sys_config` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '配置ID',
  `config_key` VARCHAR(64) NOT NULL COMMENT '配置键',
  `config_value` VARCHAR(512) DEFAULT NULL COMMENT '配置值',
  `is_sensitive` TINYINT NOT NULL DEFAULT 0 COMMENT '是否敏感配置: 0否 1是',
  `description` VARCHAR(255) DEFAULT NULL COMMENT '配置说明',
  `updated_by` BIGINT DEFAULT NULL COMMENT '更新人ID',
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_config_key` (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统参数配置表';

SET FOREIGN_KEY_CHECKS = 1;
