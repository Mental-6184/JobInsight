# JobInsight（职析）核心 API 接口文档

## 1. 接口规范

- **Base URL**：`/api/v1`
- **认证方式**：`Authorization: Bearer <JWT>`（仅 `/api/v1/health`、`/api/v1/auth/captcha|login|register`、`/api/v1/notices/public`、`/api/v1/music/tracks`、`/api/v1/music/files/**`、`/api/v1/community/files/**`、`/api/v1/tree-hole/**`、`/api/v1/stats/overview|company-showcase|ip-info` 及 OpenAPI 文档可匿名访问，其余业务接口需登录认证）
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
- `GET /api/v1/health` — 服务健康检查（数据库、Redis、AI 开关、高德配置状态，以及实例级 `bootId` 供前端在后端重启后自动重置登录态）
- `GET /api/v1/notices/public` — 获取已发布的系统公告

### 2.2 认证与个人中心 (`/api/v1/auth`, `/api/v1/user`)
- `GET /api/v1/auth/captcha` — 获取服务端矢量图形验证码（限流 40/min，4 位去歧义字符，Redis 5 分钟过期、校验一次即销毁防重放，返回 `captchaId`、`imageDataUrl`、`expiresInSeconds`）
- `POST /api/v1/auth/register` — 用户注册（参数校验 + 图形验证码一次性校验 + `agreed=true` 协议同意校验 + BCrypt）
- `POST /api/v1/auth/login` — 用户登录（限流 + 图形验证码一次性校验 + `agreed=true` 协议同意校验 + 返回 JWT 与角色菜单）
- `POST /api/v1/auth/logout` — 退出登录（JWT 写入 Redis 黑名单）
- `GET /api/v1/user/profile` — 获取个人资料与求职偏好
- `PUT /api/v1/user/profile` — 更新个人资料与技能
- `PUT /api/v1/user/preference` — 更新求职偏好（意向城市、岗位类别、期望薪资）
- `PUT /api/v1/user/password` — 修改密码

### 2.3 岗位检索与详情 (`/api/v1/jobs`, `/api/v1/companies`)
- `GET /api/v1/jobs` — 多条件组合分页查询（keyword, city, industry, category, education, salaryMin, salaryMax, batch, skill, status, sortBy, page, size）
- `GET /api/v1/jobs/{id}` — 岗位详情（含清洗后 JD、技能标签、来源信息、最近核验时间、微缩坐标、相关推荐）
- `GET /api/v1/jobs/filters` — 获取热门城市、行业、岗位类别、校招批次及热门技能标签字典
- `GET /api/v1/companies` / `GET /api/v1/companies/{id}` — 企业列表与企业详情（内置 Redis 缓存 + 批量窗口 SQL 一次性返回 `activeJobCount` 与 `previewJobs` 预览岗位，消除 N+1 查询风暴）

### 2.4 个人求职管理 (`/api/v1/favorites`, `/api/v1/applications`, `/api/v1/subscriptions`, `/api/v1/notifications`)
- `POST /api/v1/favorites/{jobId}` / `DELETE /api/v1/favorites/{jobId}` / `GET /api/v1/favorites` — 收藏管理
- `POST /api/v1/applications` / `GET /api/v1/applications` / `PUT /api/v1/applications/{id}` / `DELETE /api/v1/applications/{id}` — 投递看板与状态流转
- `POST /api/v1/subscriptions` / `GET /api/v1/subscriptions` / `PUT /api/v1/subscriptions/{id}` / `DELETE /api/v1/subscriptions/{id}` — 岗位订阅规则
- `POST /api/v1/subscriptions/{id}/match-now` — 手动触发指定订阅规则的实时岗位匹配与站内通知推送
- `GET /api/v1/notifications` / `PUT /api/v1/notifications/{id}/read` / `PUT /api/v1/notifications/read-all` — 站内通知

### 2.5 就业统计、IP 定位与热力地图 (`/api/v1/stats`, `/api/v1/map`)
- `GET /api/v1/stats/ip-info` — 公开接口，识别请求来源 IP 并返回归属省市、运营商与参考坐标
- `GET /api/v1/stats/overview` — 平台 KPI 概览（岗位总数、企业数、城市覆盖数、今日新增、更新时间与样本口径）
- `GET /api/v1/stats/company-showcase` — 首页重点招聘单位展示卡片数据
- `GET /api/v1/stats/dashboard` — ECharts 大屏数据（城市 TOP15、类别分布、学历分布、薪资区间、技能词云、近 30 天趋势、热门行业）
- `GET /api/v1/stats/security-telemetry` — 脱敏后的实时安全态势聚合统计（今日审计/拦截、近 7 日登录锁定 / PromptGuard / SSRF 拦截、独立主密钥状态，限流 30/min）
- `GET /api/v1/map/distribution` — 地图分布数据（仅返回有效经纬度及省市聚合统计，支持筛选联动）

### 2.6 AI 智能辅助 (`/api/v1/ai`)
- `POST /api/v1/ai/match/{jobId}` — 计算个人与指定岗位的 0-100 规则匹配分（含维度拆解与缺口）
- `POST /api/v1/ai/match/{jobId}/diagnose` — SSE 流式诊断（LLM 可用时流式生成建议，不可用时返回规则降级诊断）
- `POST /api/v1/ai/resume/parse` — 可选 PDF 简历解析（魔数校验 + 大小限制 + 即时提取不留存原文件）
- `POST /api/v1/ai/qa/stream` — 双模式校招问答（支持 `chatMode: agent | chat`、`history` 多轮记忆、`event: thinking` 思考流、`toolSteps` 工具轨迹；前置 `PromptGuard` 注入拦截返回 400 与 `dailyQuota` 配额限流返回 429）

### 2.7 后台管理、AI 治理与数据同步 (`/api/v1/admin`)
- `GET/POST/PUT/DELETE /api/v1/admin/jobs` — 岗位 CRUD 与上下架管理（`PUT /jobs/{id}/status`）
- `POST /api/v1/admin/jobs/parse-url` / `POST /api/v1/admin/jobs/{id}/enrich-link` — 招聘链接智能抽取与补全（经 `SafeUrlValidator` 逐跳防 SSRF 校验）
- `POST /api/v1/admin/jobs/import` — CSV / Excel (.xlsx) / JSON 岗位批量导入（ZIP 魔数与膨胀比防护，单次最多 5000 行，限流 5/min）
- `GET /api/v1/admin/jobs/export` — 岗位列表 CSV 安全导出（全字段经 `CsvSecurityUtil` 防公式注入，UTF-8 BOM，最多 5000 行，限流 5/min）
- `GET /api/v1/admin/jobs/template` — 下载标准导入模板
- `POST /api/v1/admin/sync/trigger` / `POST /api/v1/admin/sync/feishu-crawler` / `GET /api/v1/admin/sync/logs` — 手动触发同步、飞书采集器与查看同步日志
- `POST /api/v1/admin/geo/complete` — 手动触发地理编码补全（限流 QPS ≤ 2）
- `GET/POST/DELETE /api/v1/admin/sensitive-words` — 敏感词管理（`OPERATOR`/`ADMIN`）
- `GET/POST/DELETE /api/v1/admin/notices` — 系统公告管理（`OPERATOR`/`ADMIN`）
- `GET /api/v1/admin/users` / `PUT /api/v1/admin/users/{id}/status` / `PUT /api/v1/admin/users/{id}/roles` / `DELETE /api/v1/admin/users/{id}` — 用户与角色管理及安全删除账号（仅 `ADMIN`；禁止删除当前登录账号及最后一名启用管理员，写入 `USER / DELETE_USER` 审计日志）
- `GET /api/v1/admin/audit-logs` / `GET/PUT /api/v1/admin/configs` — 审计日志与脱敏参数配置（仅 `ADMIN`）
- `GET/POST/PUT/DELETE /api/v1/admin/ai/models` — AI 模型配置管理（API Key AES-256-GCM 加密落库、`baseUrl` 经 SSRF 校验，仅 `ADMIN`）
- `GET/PUT /api/v1/admin/ai/agents/{agentCode}` / `GET /api/v1/admin/ai/databases` — Agent 角色权限与授权数据库范围配置（仅 `ADMIN`）
- `GET /api/v1/admin/ai/usage?days=7` — AI 请求次数、成功/降级/失败分布与 Token 用量统计（仅 `ADMIN`）

### 2.8 背景音乐与 MP3 上传管理 (`/api/v1/music`, `/api/v1/admin/music`)
- `GET /api/v1/music/tracks` — 公开接口，获取前台启用的背景音乐曲目列表
- `GET /api/v1/music/files/{fileName}` — 公开接口，安全流式播放已上传音频（白名单支持 `mp3/m4a/wav/ogg/flac/aac` 防穿越，按真实格式返回 `Content-Type`，支持 HTTP `Range` 分片拖动进度）
- `GET /api/v1/admin/music/tracks` — 获取全部曲目（含待上传槽位与停用项，`OPERATOR`/`ADMIN`）
- `POST /api/v1/admin/music/upload` — 上传本地音频文件（魔数识别 `MP3 / M4A (MP4/AAC) / WAV / OGG / FLAC / AAC` 并按真实格式后缀落盘，兼容伪 `.mp3` 后缀的 M4A，≤ 15MB，UUID 命名，`OPERATOR`/`ADMIN`）
- `POST /api/v1/admin/music/tracks` / `PUT /api/v1/admin/music/tracks/{id}` / `DELETE /api/v1/admin/music/tracks/{id}` — 曲目 CRUD 与绑定 MP3（`OPERATOR`/`ADMIN`）

### 2.9 每日一句与深夜树洞便签墙 (`/api/v1/tree-hole`, `/api/v1/admin/tree-hole`)
- `GET /api/v1/tree-hole/quote?random=false` — 公开接口，获取每日一句温柔日签（`random=true` 随机换一句）
- `GET /api/v1/tree-hole/notes?mood=&page=1&size=24` — 公开接口，分页查询深夜树洞便签墙（置顶优先 + 最新排序）
- `POST /api/v1/tree-hole/notes` — 公开接口，投递匿名心情便签（限流 10/min，240 字内，经敏感词校验并随机分配默认匿名署名）
- `POST /api/v1/tree-hole/notes/{id}/react?type=hug|empathy` — 公开接口，原子递增「抱抱」或「同感」计数（限流 60/min）
- `DELETE /api/v1/admin/tree-hole/notes/{id}` — 逻辑删除/移除不当便签（`OPERATOR`/`ADMIN`）

### 2.10 内容安全敏感词校验 (`/api/v1/content`)
- `POST /api/v1/content/check` — 校验用户提交文本是否触发敏感词（支持去除空格/零宽字符防绕过；敏感词统一作用于深夜树洞、面经复盘、聊天广场、私聊消息与用户昵称，管理员系统公告免拦截）

### 2.11 职析社区、好友与私聊 (`/api/v1/community`)
- `POST /api/v1/community/upload` — 上传社区/私聊图片（魔数校验 `JPG/PNG/WEBP/GIF`，≤ 5MB，UUID 命名落盘至 `data/community/`）
- `GET /api/v1/community/files/{fileName}` — 公开只读图片访问（白名单文件名防路径穿越，按真实格式返回 `Content-Type`）
- `GET /api/v1/community/posts?postType=&topic=&keyword=&page=1&size=15` — 分页查询广场动态（置顶优先 + 最新排序，含点赞状态与好友关系）
- `POST /api/v1/community/posts` / `DELETE /api/v1/community/posts/{id}` — 发布动态（支持 `CHAT / OFFER / INTERVIEW / HELP`、多图及 Offer/面经卡片，敏感词校验）与删除
- `POST /api/v1/community/posts/{id}/like` — 切换动态点赞状态
- `GET /api/v1/community/posts/{id}/comments` / `POST /api/v1/community/posts/{id}/comments` — 评论列表与发布（支持 `replyToUserId` 回复及敏感词校验）
- `GET /api/v1/community/users/search?keyword=` — 搜索用户并附带好友关系状态
- `GET /api/v1/community/friends` / `POST /api/v1/community/friends/request` / `POST /api/v1/community/friends/{relationId}/respond` / `DELETE /api/v1/community/friends/{friendId}` — 好友通讯录与申请流转
- `GET /api/v1/community/conversations` / `GET /api/v1/community/messages?peerId=&afterId=&limit=60` / `POST /api/v1/community/messages` — 会话列表、增量消息拉取与自动标已读、发送私聊（支持 `TEXT / IMAGE / OFFER / INTERVIEW` 卡片及敏感词校验）
- `GET /api/v1/community/unread-count` — 返回未读私信数与待处理好友申请数（驱动顶栏 Mega-Menu 与社区导航角标）
