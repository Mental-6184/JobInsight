# JobInsight（职析）核心 API 接口文档

## 1. 接口规范

- **Base URL**：`/api/v1`
- **认证方式**：`Authorization: Bearer <JWT>`
  - 可匿名访问接口：`/api/v1/health`、`/api/v1/auth/captcha|login|register|password-reset/**`、`/api/v1/notices/public`、`/api/v1/music/tracks`、`/api/v1/music/ranking`、`/api/v1/music/tracks/*/play`、`/api/v1/music/files/**`、`/api/v1/community/files/**`、`/api/v1/tree-hole/**`、`/api/v1/stats/overview|company-showcase|ip-info`、`POST /api/v1/stats/visit`、以及非 `prod` 环境下的 OpenAPI 文档。
  - 其余业务接口需携带有效 JWT；`prod` 环境默认关闭 Swagger UI / `/v3/api-docs`。
- **五级 RBAC 权限**：`ROLE_USER (10)` < `ROLE_PROMOTER (30)` < `ROLE_OPERATOR (50)` < `ROLE_ADMIN (80)` < `ROLE_SUPER_ADMIN (100)`。
- **统一响应结构**：
```json
{
  "code": 200,
  "message": "success",
  "data": {},
  "timestamp": 1734338400000
}
```
- **统一分页结构**：
```json
{
  "records": [],
  "total": 0,
  "page": 1,
  "size": 20
}
```

---

## 2. 核心接口清单

### 2.1 系统与健康检查
- `GET /api/v1/health` — 服务健康检查（数据库、Redis、AI/高德/飞书能力开关，以及 `bootId` 与 `invalidateOnRestart` 供前端校验会话状态）
- `GET /api/v1/notices/public` — 获取已发布的系统公告

### 2.2 认证与个人中心 (`/api/v1/auth`, `/api/v1/user`)
- `GET /api/v1/auth/captcha` — 获取服务端矢量图形验证码（限流 40/min，Redis 5 分钟过期、一次性消费防重放）
- `POST /api/v1/auth/register` — 用户注册（验证码校验 + 协议勾选 + 8 位以上字母+数字密码策略 + BCrypt）
- `POST /api/v1/auth/login` — 用户登录（连续 5 次失败锁定 15 分钟 + 验证码 + 协议勾选 + 支持 7 天 `rememberMe`）
- `POST /api/v1/auth/logout` — 退出登录（JWT 写入 Redis 黑名单）
- `POST /api/v1/auth/password-reset/send` — 发送找回密码邮箱验证码（依赖 SMTP 配置）
- `POST /api/v1/auth/password-reset/confirm` — 校验邮箱验证码并重置密码
- `GET /api/v1/user/profile` / `PUT /api/v1/user/profile` — 获取与更新个人资料（含 `avatar`、技能）
- `PUT /api/v1/user/preference` — 更新求职偏好（意向城市、岗位类别、期望薪资）
- `PUT /api/v1/user/password` — 修改密码

### 2.3 岗位检索与详情 (`/api/v1/jobs`, `/api/v1/companies`)
- `GET /api/v1/jobs` — 多条件组合分页查询（keyword, city, industry, category, education, salaryMin, salaryMax, batch, skill, status, sortBy, page, size）
- `GET /api/v1/jobs/{id}` — 岗位详情（清洗后 JD、技能标签、来源信息、最近核验时间、微缩坐标、相关推荐）
- `GET /api/v1/jobs/filters` — 获取热门城市、行业、岗位类别、校招批次及热门技能标签字典
- `GET /api/v1/companies` / `GET /api/v1/companies/{id}` — 企业名录与详情（Redis 缓存 + MySQL 8 窗口 SQL 批量返回 `activeJobCount` 与 `previewJobs`）

### 2.4 个人求职管理、云端存档与反馈 (`/api/v1/favorites`, `/api/v1/applications`, `/api/v1/subscriptions`, `/api/v1/notifications`, `/api/v1/workspace-docs`, `/api/v1/feedbacks`)
- `POST /api/v1/favorites/{jobId}` / `DELETE /api/v1/favorites/{jobId}` / `GET /api/v1/favorites` — 收藏管理
- `POST /api/v1/applications` / `GET /api/v1/applications` / `PUT /api/v1/applications/{id}` / `DELETE /api/v1/applications/{id}` — 投递看板与状态流转
- `POST /api/v1/subscriptions` / `GET /api/v1/subscriptions` / `PUT /api/v1/subscriptions/{id}` / `DELETE /api/v1/subscriptions/{id}` — 岗位订阅规则
- `POST /api/v1/subscriptions/{id}/match-now` — 手动触发指定订阅规则的实时匹配与推送
- `GET /api/v1/notifications` / `PUT /api/v1/notifications/{id}/read` / `PUT /api/v1/notifications/read-all` — 站内通知
- `GET /api/v1/workspace-docs/{docType}` / `PUT /api/v1/workspace-docs/{docType}` — 云端工作台存档读写（`RESUME_STUDIO` / `OFFER_COMPARE` / `ONBOARDING`）
- `POST /api/v1/feedbacks` — 提交岗位失效/薪资错误纠错或平台建议

### 2.5 就业统计、IP 定位与热力地图 (`/api/v1/stats`, `/api/v1/map`)
- `GET /api/v1/stats/ip-info` — 公开接口，识别来源 IP 并返回归属省市、运营商与参考坐标
- `GET /api/v1/stats/overview` — 平台 KPI 概览
- `GET /api/v1/stats/company-showcase` — 重点招聘单位展示卡片数据
- `GET /api/v1/stats/dashboard` — ECharts 就业分析大屏数据（城市 TOP15、类别、学历、薪资、词云、趋势、行业）
- `GET /api/v1/stats/security-telemetry` — 脱敏安全态势统计（限流 30/min）
- `POST /api/v1/stats/visit` — 公开匿名页面访问埋点上报（PV/UV 与热门页面统计，限流 120/min）
- `GET /api/v1/map/distribution` — 地图分布数据（有效经纬度与省市聚合统计）

### 2.6 AI 智能辅助 (`/api/v1/ai`)
- `POST /api/v1/ai/match/{jobId}` — 0–100 规则匹配分（维度拆解与缺口）
- `POST /api/v1/ai/match/{jobId}/diagnose` — SSE 流式诊断（无 Key 自动降级规则引擎）
- `POST /api/v1/ai/resume/parse` — PDF 简历解析（魔数校验 + 大小限制）
- `POST /api/v1/ai/qa/stream` — 双模式校招问答（`chatMode: agent | chat`、`history` 多轮记忆、`event: thinking` 思考流、`toolSteps` 工具轨迹；前置 `PromptGuard` 拦截返回 400 与 `dailyQuota` 限流返回 429）

### 2.7 面经复盘与宣讲双选 (`/api/v1/interviews`, `/api/v1/campus-talks`)
- `GET /api/v1/interviews` / `POST /api/v1/interviews` / `POST /api/v1/interviews/{id}/like` — 面经复盘列表、发布（经敏感词校验）与点赞
- `GET /api/v1/campus-talks` — 获取已发布的宣讲会与双选会日程
- 后台治理：`GET/POST/PUT/DELETE /api/v1/admin/interviews`、`GET/POST/PUT/DELETE /api/v1/admin/campus-talks`

### 2.8 后台管理、五级用户治理与 AI 治理 (`/api/v1/admin`)
- **岗位与同步**：
  - `GET /api/v1/admin/jobs` / `GET /api/v1/admin/jobs/{id}` / `POST /api/v1/admin/jobs` / `PUT /api/v1/admin/jobs/{id}` / `PUT /api/v1/admin/jobs/{id}/status` / `DELETE /api/v1/admin/jobs/{id}`
  - `POST /api/v1/admin/jobs/parse-url` / `POST /api/v1/admin/jobs/{id}/enrich-link`（经 `SafeUrlValidator` 逐跳防 SSRF 校验）
  - `POST /api/v1/admin/jobs/import`（CSV/XLSX/JSON 批量导入，ZIP 炸弹防护，≤ 5000 行）
  - `GET /api/v1/admin/jobs/export`（CSV 安全导出，经 `CsvSecurityUtil` 防公式注入）
  - `GET /api/v1/admin/jobs/template` — 下载标准导入模板
  - `POST /api/v1/admin/sync/trigger` / `POST /api/v1/admin/sync/feishu-crawler`（参数：`sinceDate`、`enrichLinks`、`maxEnrich`、`async=true`，异步后台执行+单任务互斥防 Nginx 超时） / `GET /api/v1/admin/sync/logs` / `POST /api/v1/admin/geo/complete`
- **运行与流量监控**（`ADMIN` / `SUPER_ADMIN`）：
  - `GET /api/v1/admin/monitor/overview?days=14` — 获取访问量（PV/UV/热门页面/30 分钟实时吞吐）、注册增长趋势与服务器负载（CPU/Load/内存/磁盘/JVM/MySQL/Redis）
  - `GET /api/v1/admin/monitor/summary` — 获取轻量级用户与当日访问摘要（供概览看板卡片展示）
- **内容与反馈治理**（`OPERATOR` / `ADMIN` / `SUPER_ADMIN`）：
  - `GET/POST/DELETE /api/v1/admin/sensitive-words`
  - `GET/POST/DELETE /api/v1/admin/notices`
  - `GET /api/v1/admin/feedbacks` / `PUT /api/v1/admin/feedbacks/{id}`
- **用户治理台**（`ADMIN` / `SUPER_ADMIN`，严格执行等级压制校验）：
  - `GET /api/v1/admin/users` / `GET /api/v1/admin/users/{id}/detail` — 用户分页列表与全景档案抽屉
  - `POST /api/v1/admin/users` — 后台新建账号
  - `PUT /api/v1/admin/users/{id}/status` / `PUT /api/v1/admin/users/{id}/roles` / `PUT /api/v1/admin/users/{id}/profile`
  - `PUT /api/v1/admin/users/{id}/password` — 重置密码并实时吊销旧会话
  - `POST /api/v1/admin/users/{id}/force-logout` — 基于 Redis JWT 时间戳强制踢下线
  - `POST /api/v1/admin/users/{id}/unlock` — 解除登录失败锁定
  - `DELETE /api/v1/admin/users/{id}` — 安全删除账号（禁删本人及超管/同级及以上）
- **审计、参数与 AI 治理**（`ADMIN` / `SUPER_ADMIN`）：
  - `GET /api/v1/admin/audit-logs` / `GET/PUT /api/v1/admin/configs`
  - `GET/POST/PUT/DELETE /api/v1/admin/ai/models`（API Key AES-256-GCM 加密、`baseUrl` SSRF 校验）
  - `GET /api/v1/admin/ai/agents` / `PUT /api/v1/admin/ai/agents/{agentCode}` / `GET /api/v1/admin/ai/databases`
  - `GET /api/v1/admin/ai/usage?days=7` — 调用次数、成功率分布与 Token 消耗统计

### 2.9 背景音乐、播放排行与统计 (`/api/v1/music`, `/api/v1/admin/music`)
- `GET /api/v1/music/tracks` — 公开，获取启用曲目列表（含 `playCount`）
- `GET /api/v1/music/ranking?limit=5` — 公开，获取伴学热听榜与按日轮换的「今日推荐」
- `POST /api/v1/music/tracks/{id}/play` — 公开（限流 60/min），记录一次真实播放并原子累加 `play_count`
- `GET /api/v1/music/files/{fileName}` — 公开，白名单安全流式播放（`mp3/m4a/wav/ogg/flac/aac`，支持 HTTP `Range`）
- `GET /api/v1/admin/music/stats?days=14`（`OPERATOR`/`ADMIN`/`SUPER_ADMIN`）— 播放统计 KPI、每日播放与听众趋势、分类汇总与 TOP 10 排行
- `GET /api/v1/admin/music/tracks` / `POST /api/v1/admin/music/upload`（魔数识别真实格式，≤ 15MB）/ `POST /api/v1/admin/music/tracks` / `PUT /api/v1/admin/music/tracks/{id}` / `DELETE /api/v1/admin/music/tracks/{id}`

### 2.10 每日一句与深夜树洞 (`/api/v1/tree-hole`, `/api/v1/admin/tree-hole`)
- `GET /api/v1/tree-hole/quote?random=false` — 公开，每日一句日签
- `GET /api/v1/tree-hole/notes?mood=&page=1&size=24` — 公开，分页查询便签墙
- `POST /api/v1/tree-hole/notes` — 公开，投递匿名便签（限流 10/min，经敏感词校验）
- `POST /api/v1/tree-hole/notes/{id}/react?type=hug|empathy` — 公开，抱抱/同感原子递增
- `DELETE /api/v1/admin/tree-hole/notes/{id}` — 移除不当便签

### 2.11 内容安全敏感词校验 (`/api/v1/content`)
- `POST /api/v1/content/check` — 校验文本敏感词（去除空格/零宽字符防绕过；统一覆盖树洞、面经、广场、私聊及昵称，管理员公告免拦截）

### 2.12 职析社区、好友与私聊 (`/api/v1/community`)
- `POST /api/v1/community/upload` / `GET /api/v1/community/files/{fileName}` — 图片上传（魔数校验 `JPG/PNG/WEBP/GIF`，≤ 5MB）与公开只读访问
- `GET /api/v1/community/posts` / `POST /api/v1/community/posts` / `DELETE /api/v1/community/posts/{id}` / `POST /api/v1/community/posts/{id}/like`
- `GET /api/v1/community/posts/{id}/comments` / `POST /api/v1/community/posts/{id}/comments`
- `GET /api/v1/community/users/search` / `GET /api/v1/community/friends` / `POST /api/v1/community/friends/request` / `POST /api/v1/community/friends/{relationId}/respond` / `DELETE /api/v1/community/friends/{friendId}`
- `GET /api/v1/community/conversations` / `GET /api/v1/community/messages` / `POST /api/v1/community/messages` / `GET /api/v1/community/unread-count`
