-- JobInsight（职析）基础元数据初始化脚本
USE `jobinsight`;
SET NAMES utf8mb4;

-- 1. 初始化角色
INSERT INTO `sys_role` (`id`, `role_code`, `role_name`, `description`, `status`) VALUES
(1, 'ROLE_USER', '普通用户', '高校应届生/求职者，可维护个人资料、收藏与投递看板、订阅及使用AI匹配', 1),
(2, 'ROLE_OPERATOR', '运营人员', '负责岗位审核、编辑下架、数据导入同步、敏感词与公告管理', 1),
(3, 'ROLE_ADMIN', '系统管理员', '负责用户与角色管理、数据源及外部服务配置、审计日志查看', 1),
(4, 'ROLE_PROMOTER', '推广员', '负责招聘信息录入、链接智能解析、飞书与表格导入同步及岗位信息完善', 1)
ON DUPLICATE KEY UPDATE `role_name` = VALUES(`role_name`), `description` = VALUES(`description`);

-- 2. 初始化核心菜单与权限
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `permission_code`, `route_path`, `menu_type`, `sort_order`, `icon`) VALUES
(1, 0, '后台概览', 'admin:dashboard:view', '/admin', 'MENU', 1, 'Odometer'),
(2, 0, '岗位管理', 'admin:job:manage', '/admin/jobs', 'MENU', 2, 'Briefcase'),
(3, 0, '企业管理', 'admin:company:manage', '/admin/companies', 'MENU', 3, 'OfficeBuilding'),
(4, 0, '数据导入与同步', 'admin:sync:manage', '/admin/sync', 'MENU', 4, 'Refresh'),
(5, 0, '内容治理（敏感词/公告）', 'admin:content:manage', '/admin/content', 'MENU', 5, 'ChatDotSquare'),
(6, 0, '用户与权限管理', 'admin:user:manage', '/admin/users', 'MENU', 6, 'UserFilled'),
(7, 0, '操作审计日志', 'admin:audit:view', '/admin/audit', 'MENU', 7, 'Document'),
(8, 0, '系统参数配置', 'admin:config:manage', '/admin/config', 'MENU', 8, 'Setting')
ON DUPLICATE KEY UPDATE `menu_name` = VALUES(`menu_name`);

-- 3. 角色菜单映射（运营人员拥有 1-5，系统管理员拥有 1-8，推广员拥有 1/2/4）
INSERT IGNORE INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
(2, 1), (2, 2), (2, 3), (2, 4), (2, 5),
(3, 1), (3, 2), (3, 3), (3, 4), (3, 5), (3, 6), (3, 7), (3, 8),
(4, 1), (4, 2), (4, 4);

-- 4. 初始化系统参数
INSERT INTO `sys_config` (`config_key`, `config_value`, `is_sensitive`, `description`) VALUES
('ai.enabled', 'false', 0, '是否启用外部大语言模型 API（关闭时自动降级为本地规则匹配）'),
('feishu.sync.enabled', 'false', 0, '是否启用飞书开放平台定时同步'),
('geo.qps.limit', '2', 0, '高德地理编码 API 每秒最大请求数 (QPS)'),
('geo.amap.enabled', 'false', 0, '是否启用服务端高德地理编码')
ON DUPLICATE KEY UPDATE `description` = VALUES(`description`);

-- 5. 初始化平台公告
INSERT INTO `system_notice` (`id`, `title`, `content`, `notice_type`, `status`, `published_at`) VALUES
(1, '欢迎使用 JobInsight（职析）校招岗位聚合与就业分析平台',
 '本平台致力于为高校毕业生提供可追溯的校招岗位聚合、就业态势分析、个人投递看板与智能匹配辅助。岗位信息仅供参考，投递请以企业官方招聘页面为准。',
 'INFO', 'PUBLISHED', NOW())
ON DUPLICATE KEY UPDATE `title` = VALUES(`title`);
