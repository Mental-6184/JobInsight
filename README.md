# JobInsight（职析）— 校招岗位信息聚合与就业分析系统

**JobInsight（职析）** 是一款面向高校应届毕业生、校招推广员及运营管理员的新一代校招岗位信息聚合与就业决策分析平台。基于 **Spring Boot 3.2 + Vue 3 + TypeScript + MySQL 8.0 + Redis 7 + Leaflet + ECharts 5** 构建，打通飞书多维表格同步、招聘链接智能抽取、高德真实路网与周边国家热力地图、实时 IP 地理定位与附近岗位推送、校招截止日历、岗位横向对比矩阵、拖拽式投递看板、16 款原创头像工坊以及可治理的多专职 AI Agent 工作台。

---

## 核心特性

1. **品牌落地页与极简鉴权体验**
   - 未登录访客访问首页 `/` 展示单页品牌介绍落地页（[LandingIntroView.vue](file:///e:/Project/JobInsight/frontend/src/views/home/LandingIntroView.vue)）：精简未登录顶栏（仅保留品牌、公告铃铛、登录与免费注册）、动态企业地理坐标轮播、实时 IP 地理定位信息条、4 场景交互式视频演播室、交替图文实景拆解（左图右文 / 右图左文）及仅首次滑入触发的动效。
   - 登录后自动进入求职工作台 `/explore`，登录/注册页采用左右分屏简约风格；全站采用 Anthropic × Linear × Vercel 暖纸 `#FAF9F5` + 深炭黑 `#141413` + 陶土红 `#C96442` 编辑级设计体系与全新几何品牌图标（[BrandLogo.vue](file:///e:/Project/JobInsight/frontend/src/components/BrandLogo.vue)）。
   - 全局消息提示框（`.el-message`）重构为 Sonner 风格白底细线浮动卡片（`top: 72px`，不遮挡导航栏）。

2. **高德真实路网 + 周边国家热力地图（Leaflet）**
   - 基于 `leaflet` 构建 [ChinaJobHeatmap.vue](file:///e:/Project/JobInsight/frontend/src/components/ChinaJobHeatmap.vue)，支持零 API Key 切换三种真实底图：**标准路网**（高德中文路网，完整呈现中国及周边国家与高速/铁路/水系）、**暗夜模式**（高德路网 + CSS 暗色滤镜，零水印）与**高清卫星**（Esri World Imagery）。
   - 叠加半透明暖陶土色 6 档分级热力着色蒙层（可开关），点击任意省份通过 `flyToBounds` 平滑缩放至省内真实街道与城市集群，默认开启滚轮防误触锁，支持一键跳转 `Google 地图 ↗` / `高德 ↗`。
   - 地图 KPI 与企业库严格对齐对账：`在招总计 10,336 岗 · 已落图 9,595 岗 · 全国/远程 741 岗 · 活跃企业 2,667 家次`。

3. **个人 IP 地理定位检测 & 附近岗位优先推送**
   - 后端提供公开接口 `GET /api/v1/stats/ip-info`（识别 `X-Forwarded-For` / `X-Real-IP` / 回环出口 IP，返回归属省市、运营商、ASN/组织与参考坐标），前端 [ipGeo.ts](file:///e:/Project/JobInsight/frontend/src/utils/ipGeo.ts) 静默探测并在后端未重启时自动回退至 HTTPS `ipwho.is`。
   - `/explore` 顶部配有醒目的深炭黑 `#141413` IP 遥测横幅与 4 条附近在招岗位推荐卡片；海外/代理节点自动回退国内热门城市（北京），点击「切换城市」弹窗可随时手动指定并持久化。

4. **高密度岗位聚合、横向对比矩阵与截止日历**
   - [JobListView.vue](file:///e:/Project/JobInsight/frontend/src/views/job/JobListView.vue) 采用开放式页头 + 竖向细线筛选栏 + 统一细线目录列表，每条岗位支持 `+ 对比`（最多 4 个），通过底部浮动对比坞一键打开横向对比表格。
   - 新增 [DeadlineCalendarView.vue](file:///e:/Project/JobInsight/frontend/src/views/job/DeadlineCalendarView.vue)（`/calendar`）：提供**校招截止日历（DDL Radar）**月视图提醒与**活跃企业热度榜 / 内推码共享池**。
   - [JobDetailView.vue](file:///e:/Project/JobInsight/frontend/src/views/job/JobDetailView.vue) 集成迷你位置地图、企查查工商直达链接、内推码复制与**通勤路线测算**（输入学校/住址一键跳转高德公交或 Google 路线规划）。

5. **个人求职工作台：拖拽看板 + 16 款头像工坊 + 画像完整度**
   - [UserCenterView.vue](file:///e:/Project/JobInsight/frontend/src/views/user/UserCenterView.vue) 投递看板升级为 **5 列 Trello 风格拖拽看板**（待投递 → 已投递 → 笔试中 → 面试中 → 已 Offer），每张卡片支持编辑保存**面试复盘笔记**。
   - 内置 [avatars.ts](file:///e:/Project/JobInsight/frontend/src/utils/avatars.ts) 与 [UserAvatar.vue](file:///e:/Project/JobInsight/frontend/src/components/UserAvatar.vue)，提供 4 大系列共 **16 款**原创矢量头像，即时预览并同步更新顶栏及后端 `sys_user.avatar`。
   - 配套**画像完整度进度条**、快捷技能标签库、意向城市快选芯片、期望月薪区间与**网络环境 IP 诊断卡**。

6. **多专职 AI Agent 工作台与后台权限治理**
   - 内置 4 大专职 Agent（`JOB_RAG`、`RESUME_MATCH`、`COMPANY_COMPARE`、`CAREER_PLANNER`），SSE 流式输出执行轨迹 `trace`、Markdown 回答与去重后的真实岗位引用卡片（已修复流结束挂起与 Vue 3 代理响应式问题）。
   - 管理员可在后台 `/admin/ai` 动态管理 AI 模型配置（`ai_model_config`）、调用权限与每个 Agent 允许访问的数据库范围（`ai_agent_policy`）。

7. **就业分析大屏与 12 大标准行业分类**
   - [AnalysisDashboardView.vue](file:///e:/Project/JobInsight/frontend/src/views/analysis/AnalysisDashboardView.vue) 提供 4 张智能决策洞察卡 + 城市机会与参考均薪双轴图 + 企业性质/岗位类别高区分度环形图 + 近 14 天上新脉冲趋势。
   - [SchemaMigrationRunner.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/config/SchemaMigrationRunner.java) 自动完成 2,822 家企业的 12 大标准行业归类与异常年薪样本清洗。

8. **飞书多维表格同步与 RBAC 多角色权限**
   - Python 采集器（[collector/feishu_collector.py](file:///e:/Project/JobInsight/collector/feishu_collector.py)）并发请求飞书 Gzip 记录接口并支持外链正文抽取。
   - 支持 `ROLE_USER`（普通用户）、`ROLE_PROMOTER`（推广员）、`ROLE_OPERATOR`（运营）、`ROLE_ADMIN`（管理员）四级权限控制。

---

## 核心技术栈

- **后端**：Java 17、Spring Boot 3.2.11、Spring MVC、MyBatis-Plus 3.5.7、Spring Security + JWT (JJWT)、BCrypt、SpringDoc OpenAPI、Apache POI、OpenCSV、Jsoup 1.18.1
- **前端**：Vue 3、TypeScript、Vite 5、Element Plus、Pinia、Vue Router、Axios、**Leaflet**（高德路网 / 暗夜滤镜 / Esri 卫星）、ECharts 5（大屏图表与首页地理背景）、DOMPurify
- **采集辅助**：Python 3.11+、`requests`、`beautifulsoup4`、`websocket-client`
- **数据与基础设施**：MySQL 8.0（`utf8mb4` + `ngram` 全文索引）、Redis 7、Docker Compose

---

## 工程目录

```text
JobInsight/
├── backend/       # Spring Boot 3.2 后端工程（含 SchemaMigrationRunner 幂等迁移、AI 治理、IP 定位）
├── frontend/      # Vue 3 + TypeScript 前端工程（Leaflet 路网地图、16 款头像工坊、截止日历、拖拽看板）
├── deploy/        # Docker Compose、MySQL 初始化 SQL (01-schema.sql / 02-seed.sql)、Redis/Nginx 配置
├── collector/     # Python 飞书多维表格深度采集与外链正文抽取脚本
├── docs/          # 系统架构设计、数据库设计、API 接口文档等
├── .env.example   # 环境变量配置模板
├── 交接文档.md    # 详细改造清单、问题根因与接手注意事项
└── README.md
```

---

## 快速启动（本地开发）

### 1. 环境要求
- JDK 17+、Node.js 20+、Docker Desktop、Python 3.11+（可选采集）

### 2. 配置环境变量与启动数据库
```bash
cp .env.example .env
cd deploy
docker compose --env-file ../.env up -d
```

### 3. 启动后端服务
```bash
cd backend
mvn spring-boot:run
```
- 默认端口：`8080`
- 健康检查：`http://localhost:8080/api/v1/health`
- Swagger 文档：`http://localhost:8080/swagger-ui.html`

### 4. 启动前端服务
```bash
cd frontend
npm install
npm run dev
# Windows PowerShell 如遇策略限制请使用 npm.cmd run dev / npm.cmd run build
```
- 默认地址：`http://localhost:5173`

### 5. 默认测试账号

| 角色 | 用户名 | 默认密码 | 说明 |
| :--- | :--- | :--- | :--- |
| 系统管理员 (`ROLE_ADMIN`) | `admin` | `Admin@2026!` | 全站权限、用户角色、AI 模型/库权限与审计日志 |
| 运营人员 (`ROLE_OPERATOR`) | `operator` | `Operator@2026!` | 岗位审核上下架、敏感词与公告治理 |
| 校招推广员 (`ROLE_PROMOTER`) | `promoter` | `Promoter@2026!` | 招聘信息录入、链接智能抓取与飞书同步 |
| 普通用户 (`ROLE_USER`) | `student` | `Student@2026!` | 岗位检索对比、热力地图、截止日历、拖拽看板与 AI 助手 |

---

## 页面路由一览

| 路由 | 权限 | 功能 |
| :--- | :--- | :--- |
| `/` | 公开 | 品牌介绍单页落地页（企业地理轮播、IP 定位条、4 场景演播室、交替图文拆解） |
| `/login` · `/register` | 访客 | 左右分屏简约登录/注册页 |
| `/explore` | 登录 | 求职工作台（公告条、搜索、深炭黑 IP 遥测与附近岗位推送、地图预览） |
| `/jobs` · `/jobs/:id` | 登录 | 高密度细线岗位聚合、4 岗位横向对比矩阵、详情页地图/企查查/通勤测算 |
| `/companies` | 登录 | 12 大标准行业校招企业名录（与地图活跃企业口径对齐） |
| `/map` | 登录 | Leaflet 高德真实路网 / 暗夜 / 卫星热力地图与省份下钻 |
| `/calendar` | 登录 | 校招截止日历（DDL Radar）、活跃企业热度榜与内推码共享池 |
| `/analysis` | 登录 | 就业决策 BI 分析大屏（双轴城市均薪图、行业与岗位类别分布、趋势） |
| `/ai` | 登录 | 4 大专职 AI Agent 流式 RAG 问答与轨迹展示 |
| `/user` | 登录 | 5 列拖拽投递看板、复盘笔记、16 款头像工坊、画像完整度与 IP 诊断 |
| `/admin` · `/admin/ai` | 后台角色 | 运维概览、岗位录入/抓取、飞书同步、公告、用户角色及 AI 模型与库权限配置 |

---

## 迭代里程碑

- [x] **Phase 1–7**：21 表架构、JWT+RBAC、飞书双表 Gzip 采集、链接抓取、基础分析大屏与 AI 问答
- [x] **Phase 8**：Anthropic × Linear × Vercel 暖纸极简视觉重构、AI 模型与 Agent 数据库权限后台治理（`/admin/ai`）
- [x] **Phase 9**：品牌几何新图标、Leaflet 高德真实路网（标准/暗夜无水印/卫星）、IP 定位与附近岗位推送、16 款头像工坊、企业/地图数据对齐
- [x] **Phase 10**：落地 5 项高价值功能（截止日历 `/calendar`、岗位对比矩阵、拖拽投递看板与复盘笔记、通勤路线测算、热度榜与内推池），重绘 Sonner 风格提示框，升级未登录落地页交替图文与单次滑入动效
