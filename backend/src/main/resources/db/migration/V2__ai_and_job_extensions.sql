-- JobInsight Flyway V2: AI governance tables & usage log (idempotent)
-- Note: job table extension columns are also checked idempotently by SchemaMigrationRunner for legacy DBs

CREATE TABLE IF NOT EXISTS `ai_model_config` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '模型ID',
  `name` VARCHAR(64) NOT NULL COMMENT '展示名称',
  `provider` VARCHAR(32) NOT NULL DEFAULT 'OPENAI_COMPAT' COMMENT '服务商',
  `model_id` VARCHAR(64) NOT NULL COMMENT '模型标识',
  `base_url` VARCHAR(255) DEFAULT NULL COMMENT '接口地址',
  `api_key` VARCHAR(255) DEFAULT NULL COMMENT 'API Key (AES-256-GCM 密文)',
  `temperature` DECIMAL(3,2) NOT NULL DEFAULT 0.60 COMMENT '采样温度',
  `top_p` DECIMAL(3,2) NOT NULL DEFAULT 0.95 COMMENT '核采样Top-P',
  `max_tokens` INT NOT NULL DEFAULT 16384 COMMENT '最大Token',
  `thinking_enabled` TINYINT NOT NULL DEFAULT 0 COMMENT '是否启用深度思考',
  `reasoning_effort` VARCHAR(16) NOT NULL DEFAULT 'medium' COMMENT '思考强度: low/medium/high',
  `is_default` TINYINT NOT NULL DEFAULT 0 COMMENT '是否默认',
  `enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用',
  `allowed_roles` VARCHAR(255) NOT NULL DEFAULT 'ROLE_USER,ROLE_PROMOTER,ROLE_OPERATOR,ROLE_ADMIN' COMMENT '允许角色',
  `description` VARCHAR(255) DEFAULT NULL COMMENT '模型说明',
  `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI模型配置表';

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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI调用与Token用量统计表';
