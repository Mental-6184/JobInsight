# JobInsight（职析）核心 API 接口文档

## 1. 接口规范

- **Base URL**：`/api/v1`
- **认证方式**：`Authorization: Bearer <JWT>`（游客可访问公开查询与统计接口）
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
- `GET /api/v1/health` — 服务健康检查（数据库、Redis、AI 开关与高德配置状态）
- `GET /api/v1/notices/public` — 获取已发布的系统公告

### 2.2 认证与个人中心 (`/api/v1/auth`, `/api/v1/user`)
- `POST /api/v1/auth/register` — 用户注册（参数校验 + BCrypt）
- `POST /api/v1/auth/login` — 用户登录（限流 + 返回 JWT 与角色菜单）
- `POST /api/v1/auth/logout` — 退出登录（JWT 写入 Redis 黑名单）
- `GET /api/v1/user/profile` — 获取个人资料与求职偏好
- `PUT /api/v1/user/profile` — 更新个人资料与技能
- `PUT /api/v1/user/preference` — 更新求职偏好（意向城市、岗位类别、期望薪资）
- `PUT /api/v1/user/password` — 修改密码

### 2.3 岗位检索与详情 (`/api/v1/jobs`, `/api/v1/companies`)
- `GET /api/v1/jobs` — 多条件组合分页查询（keyword, city, industry, category, education, salaryMin, salaryMax, batch, skill, status, sortBy, page, size）
- `GET /api/v1/jobs/{id}` — 岗位详情（含清洗后 JD、技能标签、来源信息、最近核验时间、微缩坐标、相关推荐）
- `GET /api/v1/jobs/filters` — 获取热门城市、行业、岗位类别、校招批次及热门技能标签字典
- `GET /api/v1/companies` / `GET /api/v1/companies/{id}` — 企业列表与企业详情（含在招岗位）

### 2.4 个人求职管理 (`/api/v1/favorites`, `/api/v1/applications`, `/api/v1/subscriptions`, `/api/v1/notifications`)
- `POST /api/v1/favorites/{jobId}` / `DELETE /api/v1/favorites/{jobId}` / `GET /api/v1/favorites` — 收藏管理
- `POST /api/v1/applications` / `GET /api/v1/applications` / `PUT /api/v1/applications/{id}` / `DELETE /api/v1/applications/{id}` — 投递看板与状态流转
- `POST /api/v1/subscriptions` / `GET /api/v1/subscriptions` / `PUT /api/v1/subscriptions/{id}` / `DELETE /api/v1/subscriptions/{id}` — 岗位订阅规则
- `GET /api/v1/notifications` / `PUT /api/v1/notifications/{id}/read` / `PUT /api/v1/notifications/read-all` — 站内通知

### 2.5 就业统计与高德地图 (`/api/v1/stats`, `/api/v1/map`)
- `GET /api/v1/stats/overview` — 平台 KPI 概览（岗位总数、企业数、城市覆盖数、今日新增、更新时间与样本口径）
- `GET /api/v1/stats/dashboard` — ECharts 大屏数据（城市 TOP15、类别分布、学历分布、薪资区间、技能词云、每日趋势、热门行业）
- `GET /api/v1/map/distribution` — 地图分布数据（仅返回有效经纬度及省市聚合统计，支持筛选联动）

### 2.6 AI 智能辅助 (`/api/v1/ai`)
- `POST /api/v1/ai/match/{jobId}` — 计算个人与指定岗位的 0-100 规则匹配分（含维度拆解与缺口）
- `POST /api/v1/ai/match/{jobId}/diagnose` — SSE 流式诊断（LLM 可用时流式生成建议，不可用时返回规则降级诊断）
- `POST /api/v1/ai/resume/parse` — 可选 PDF 简历解析（魔数校验 + 大小限制 + 即时提取不留存原文件）
- `POST /api/v1/ai/qa/stream` — 校招 RAG 问答（SSE 流式，仅引用真实库 Top N 岗位）

### 2.7 后台管理与数据同步 (`/api/v1/admin`)
- `POST /api/v1/admin/jobs/import` — CSV / Excel 岗位批量导入（运营/管理员）
- `GET /api/v1/admin/jobs/template` — 下载标准导入模板
- `PUT /api/v1/admin/jobs/{id}/audit` / `PUT /api/v1/admin/jobs/{id}/status` — 岗位审核与上下架
- `POST /api/v1/admin/sync/trigger` / `GET /api/v1/admin/sync/logs` — 手动触发同步与查看同步日志
- `POST /api/v1/admin/geo/complete` — 手动触发地理编码补全（限流 QPS ≤ 2）
- `GET/POST/PUT/DELETE /api/v1/admin/sensitive-words` — 敏感词管理
- `GET/POST/PUT/DELETE /api/v1/admin/notices` — 系统公告管理
- `GET /api/v1/admin/users` / `PUT /api/v1/admin/users/{id}/status` / `PUT /api/v1/admin/users/{id}/roles` — 用户与角色管理（仅管理员）
- `GET /api/v1/admin/audit-logs` / `GET/PUT /api/v1/admin/configs` — 审计日志与脱敏参数配置（仅管理员）
