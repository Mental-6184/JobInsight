# JobInsight（职析）

面向高校应届毕业生、校招推广员与运营管理员的 **校招岗位聚合、求职全流程管理与就业数据分析平台**。

基于 **Spring Boot 3.2 + Vue 3 + TypeScript + MySQL 8.0 + Redis 7 + Leaflet + ECharts 5** 构建，集多源岗位采集清洗、高德真实路网热力地图、独立就业态势大屏、双模式可治理 AI Agent、云端简历/Offer/看板工作台、职析社区、伴学音乐舱与 SDL 全链路安全加固于一体。

![Java 17](https://img.shields.io/badge/Java-17-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.11-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![Vue 3](https://img.shields.io/badge/Vue-3-4FC08D?style=flat-square&logo=vuedotjs&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-5-3178C6?style=flat-square&logo=typescript&logoColor=white)
![MySQL 8.0](https://img.shields.io/badge/MySQL-8.0-4479A1?style=flat-square&logo=mysql&logoColor=white)
![Redis 7](https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=flat-square&logo=docker&logoColor=white)

---

## 目录

- [核心功能](#-核心功能)
- [暖纸设计系统与微交互组件库](#-暖纸设计系统与微交互组件库)
- [技术栈](#-技术栈)
- [工程结构](#-工程结构)
- [快速启动（本地开发）](#-快速启动本地开发)
- [生产部署（Docker Compose）](#-生产部署docker-compose)
- [页面路由一览](#-页面路由一览)
- [文档导航](#-文档导航)
- [迭代里程碑](#-迭代里程碑)

---

## 核心功能

### 1. 品牌落地页与鉴权体验
- **品牌单页落地页（`/`）**：极速暗夜 **Leaflet + 高德多域名路网瓦片**背景地图（搭配本地 `/geo/china.json` 首帧轮廓）、6 城联动地理观测台、9 章 AI 中文配音教学视频、动态演播室、模块全景 showcase 与开源克隆卡片。
- **全屏极光开场动画**：未登录首访播放（支持 `?splash=1` 重播、`Esc`/空格跳过及 `prefers-reduced-motion` 降级）。
- **双材质分栏鉴权页**：左深炭黑画报 × 右极简白表单，顶部内嵌炭墨陶土互动小猫（眼神追踪、密码捂眼、偷看与悬停弹跳）；接入服务端矢量图形验证码（Redis 5 分钟、一次性防重放）、协议勾选校验、8 位以上字母+数字密码策略及**邮箱验证码找回密码**。
- **会话与移动端适配**：支持 7 天「记住登录」与后端 `bootId` 会话一致性检测；内置 `<900px` 移动端抽屉导航、断网/重连横幅与 404 兜底页。

### 2. 岗位聚合、热力地图与 IP 定位
- **多源采集与清洗**：支持飞书多维表格 OpenAPI / Python Gzip 采集脚本、招聘链接智能抽取、CSV/Excel/JSON 模板批量导入（幂等键去重、薪资口径清洗与 12 大标准行业归类）。
- **高密度岗位检索与对比**：多条件组合筛选（城市、行业、类别、学历、薪资、届别、技能等）、最多 4 岗位横向对比矩阵、详情页内推码复制、岗位摘要一键复制、失效/纠错反馈及通勤路线跳转。
- **高性能企业名录**：通过 MySQL 8 `ROW_NUMBER()` 窗口查询消除 N+1，配合 Redis 查询缓存（行业统计 5 分钟、列表 2 分钟）与前端 TTL/并发去重缓存 `cache.ts`。
- **真实路网热力地图（`/map`）**：零 API Key 切换高德标准路网、暗夜滤镜、Esri 高清卫星三种底图；支持 6 档暖陶土分级热力蒙层、点击省份平滑缩放下钻、全球 IP 定位脉冲信标与附近在招岗位推荐。

### 3. 就业分析、态势大屏与求职工具
- **就业分析（`/analysis`）**：智能决策洞察卡、城市岗位量与参考月薪双轴图、企业性质/类别环形图、近 14 天上新趋势（统一暖纸 ECharts 主题）。
- **独立全屏态势大屏（`/screen`）**：桌面端锁定 `100vh` 一屏无滚动布局，展示核心 KPI、中国热力地图、多维分布图、最新核验岗位滚屏以及脱敏的**终端 IP 与安全态势**卡片。
- **截止日历与宣讲双选（`/calendar`）**：高亮「今天」并支持一键回到今天，宣讲会/双选会数据云端 MySQL 持久化，支持单条/整月导出 `.ics` 至手机或电脑日历（含提前 1 天提醒）及次日 08:30 提醒。
- **Offer 薪酬对比器（`/offers`）**：支持从真实岗位库导入并横向估算税后现金、双边公积金、城市生活成本与年度净结余（数据云端同步）。
- **面经复盘专区（`/interviews`）**：全栈 MySQL 持久化，支持投稿、点赞、敏感词校验、一键转发至社区广场以及后台治理（`/admin/interviews`）。

### 4. 双模式 AI Agent 与简历诊断
- **4 大专职 Agent**：`JOB_RAG`（岗位检索）、`RESUME_MATCH`（简历匹配）、`COMPANY_COMPARE`（企业薪资对比）、`CAREER_PLANNER`（校招规划）。
- **双模式工作台（`/ai`）**：支持「数据库智能体」与「自由对话」切换、多轮记忆、SSE 实时思考流（`event: thinking`）、工具调用轨迹 `toolSteps` 与真实岗位引用卡片；前置 `PromptGuard` 提示词注入拦截与 `dailyQuota` 配额限流。
- **模型治理与审计（`/admin/ai`）**：默认兼容智谱 `GLM-4-Flash-250414` / DeepSeek / OpenAI 兼容接口（无 Key 时自动降级本地规则引擎），API Key 使用 **AES-256-GCM** 加密落库，内置调用次数、成功率与 Token 统计看板。
- **简历工坊（`/resume`）**：多版本简历云端存档，联动真实岗位库输出匹配分、4 维进度条与缺失技能清单，并支持带上下文一键跳往 AI 助手润色。

### 5. 个人工作台、职析社区与伴学角
- **个人工作台与现代设置中心（`/user`）**：5 列响应式投递看板（拖拽 + 单指针 `‹/›` 阶段推进按钮、检索、仅看有笔记筛选、漏斗条、复盘笔记、直达网申与 CSV 备份导出）；收藏夹支持检索与一键加入看板；订阅规则启停开关与站内消息未读筛选；左侧栏分栏式「个人设置」（资料与 32 款头像工坊、双端薪资滑块求职偏好、IP 定位与默认推荐城市覆盖、密码强度校验与会话退出），并支持 URL 参数直达及账号菜单拆分。
- **职析社区（`/community*`）**：MySQL 全栈三页套件（聊天广场 / 好友私聊 / 好友通讯录），挂载顶栏宽幅 Mega-Menu 与沉浸子导航；支持动态发布、晒 Offer/转发面经卡片、`Ctrl+V` 粘贴截图、表情选择、评论点赞、好友申请与 3 秒增量私聊轮询。
- **全局伴学音乐舱 & 深夜树洞**：根组件常驻极简暖纸悬浮音频舱（跨页切换不断线，桌面端支持鼠标悬停自动弹出 / 移开收起、操作后固定），内置 3 首免版权纯音、5 路 Web Audio 白噪音混音、统一自定义滑轨、番茄钟与后台 `/admin/music` 多格式音频批量上传（魔数识别 MP3/M4A/WAV/OGG/FLAC/AAC，支持 HTTP `Range`）；支持真实播放量累计、`/explore` **伴学热听榜 / 今日推荐**卡片一键联动播放，以及后台播放趋势与 TOP 8 排行可视化统计。顶栏抽屉内置匿名心情便签墙（全栈持久化 + 敏感词治理）。

### 6. 运维监控、数据同步、五级权限治理与 SDL 安全加固
- **运行监控中心（`/admin/monitor`）**：面向管理员实时采集全站页面访问量（PV / UV、Redis Set 去重 + MySQL `sys_daily_traffic` 持久化）、用户注册增长趋势、近 30 分钟实时吞吐/耗时、热门页面排行，以及服务器 CPU / Load Avg / 内存 / 磁盘 / JVM / MySQL HikariCP / Redis 负载状态（兼容 Linux Docker 与 Windows 本地环境）。
- **一屏概览看板 & 实时公告同步**：`/admin` 概览看板采用锁定视口一屏 2×2 弹性布局（免翻页、自适应缩放）；系统公告支持发布/编辑/撤回后本地即时更新与 `BroadcastChannel` 跨标签页实时同步，消除缓存延迟。
- **异步高可靠飞书数据同步（`/admin/sync`）**：支持后台异步执行 + 单任务互斥防冲突（避免 Nginx 120s 超时 504），子进程独立线程排空输出防死锁，隔离临时文件防止失败覆盖历史归档；Python 采集脚本内置指数退避、`429 Retry-After` 限流重试、失败分页补拉与 90s 外链抓取时间预算，前端配套耗时展示、部分成功状态、`详情` 弹窗与一键重试。
- **五级 RBAC 体系**：`ROLE_USER (10)` < `ROLE_PROMOTER (30)` < `ROLE_OPERATOR (50)` < `ROLE_ADMIN (80)` < `ROLE_SUPER_ADMIN (100)`。内置 `admin` 为唯一最高超级管理员，拥有任命/撤销系统管理员及全站用户治理权限（新建账号、重置密码并吊销会话、强制踢下线、解除登录锁定、档案抽屉、安全删号）。
- **全局敏感词治理**：统一由 `SensitiveWordService` 拦截深夜树洞、面经、聊天广场、私聊及用户昵称（支持去除空格与零宽字符防绕过；管理员公告免拦截）。
- **SDL 安全防线**：逐跳防 SSRF 校验（`SafeUrlValidator`）、AES-256-GCM 主密钥加密（`SecretCryptoUtil`）、OWASP LLM01 提示词防护（`PromptGuard`）、CSV 公式注入转义（`CsvSecurityUtil`）、Excel ZIP 炸弹拦截、Redis 登录失败锁定（5 次/15 分钟）、JWT 黑名单/时间戳实时吊销及 CSP 安全响应头。

---

## 暖纸设计系统与微交互组件库

全站采用 **暖纸 `#FAF9F5` × 深炭黑 `#141413` × 陶土红 `#C96442`** 视觉语言，统一收束圆角、字阶与滚动条；在 `frontend/src/components/ui/` 沉淀了 **9 个无外部重依赖的暖纸系弹簧微交互组件**，并已落地至岗位详情、日历、简历工坊、Offer 对比、面经、社区、个人中心与弹窗表单：

| 组件 | 作用 |
| :--- | :--- |
| `CopyPill.vue` | 带弹簧反馈与状态切换的一键复制胶囊（内推码、岗位摘要等） |
| `MorphButton.vue` | 提交态 / 成功态 / 失败态形态过渡按钮 |
| `OtpCodeInput.vue` | 分格邮箱验证码输入（支持粘贴与方向键切换） |
| `RollingNumber.vue` | 指标数字平滑滚动递增组件 |
| `SegmentedControl.vue` | 带弹簧滑块指示器的分段切换器 |
| `SpringAccordion.vue` | 弹性展开/收起手风琴容器 |
| `SpringLikeButton.vue` | 粒子微弹跳点赞/收藏按钮 |
| `SpringTagInput.vue` | 技能/关键词弹簧标签输入与增删组件 |
| `StepIndicator.vue` | 多步骤引导进度指示器（Onboarding 等） |

---

## 技术栈

| 层级 | 技术 |
| :--- | :--- |
| **后端** | Java 17、Spring Boot 3.2.11、Spring Security 6 + JJWT、MyBatis-Plus 3.5.7、SpringDoc OpenAPI、Apache POI、OpenCSV、Jsoup 1.18.1、Logback 滚动日志 |
| **前端** | Vue 3、TypeScript 5、Vite 5、Element Plus、Pinia、Vue Router、Axios、Leaflet、ECharts 5、DOMPurify、Vitest |
| **数据与基础设施** | MySQL 8.0（`utf8mb4` + `ngram` 全文索引）、Redis 7（AOF + 缓存/限流/黑名单）、Nginx 1.27、Docker & Docker Compose |
| **辅助采集** | Python 3.11+、`requests`、`beautifulsoup4`、`websocket-client` |

---

## 工程结构

```text
JobInsight/
├── backend/       # Spring Boot 3.2 后端（23 个 Controller、幂等自动迁移、系统与流量监控、AI 治理与 19 项测试）
├── frontend/      # Vue 3 + TS 前端（30 个业务视图、9 个 ui/ 弹簧微交互组件、Leaflet/ECharts 与 Vitest）
├── deploy/        # 生产/开发 Docker Compose、MySQL 初始化 SQL、Redis/Nginx(含 HTTPS 模板) 与部署备份脚本
├── collector/     # 可选 Python 飞书多维表格采集脚本
├── docs/          # 系统架构、数据库设计、API 文档、部署说明、测试说明与脆弱性评估报告
├── .env.example   # 环境变量模板（切勿提交 .env）
├── 交接文档.md    # 详细改造历史、根因分析与维护备忘
└── README.md
```

---

## 快速启动（本地开发）

### 1. 环境要求
- JDK 17+、Maven 3.9+、Node.js 20+、Docker Desktop、Python 3.11+（可选采集）

### 2. 配置环境变量并启动 MySQL + Redis
```bash
cp .env.example .env
cd deploy
docker compose --env-file ../.env up -d --wait
```

### 3. 启动后端
```bash
cd backend
mvn spring-boot:run
```
- 接口地址：`http://localhost:8080/api/v1/health`
- Swagger 文档：`http://localhost:8080/swagger-ui.html`（生产 `prod` 模式自动关闭）

### 4. 启动前端
```bash
cd frontend
npm install
npm run dev
# Windows PowerShell 如遇脚本策略限制，请使用 npm.cmd run dev / npm.cmd run build
```
- 访问地址：`http://localhost:5173`（独立大屏：`http://localhost:5173/screen`）

### 5. 默认开发测试账号（仅非 `prod` 环境自动创建）

| 角色 | 用户名 | 默认密码 | 说明 |
| :--- | :--- | :--- | :--- |
| 超级管理员 (`ROLE_SUPER_ADMIN`) | `admin` | `Admin@2026!` | 创世最高权限，唯一可任命/撤销系统管理员 |
| 运营人员 (`ROLE_OPERATOR`) | `operator` | `Operator@2026!` | 岗位审核上下架、敏感词/公告/面经/音乐治理 |
| 校招推广员 (`ROLE_PROMOTER`) | `promoter` | `Promoter@2026!` | 岗位录入、链接抓取与飞书同步 |
| 普通用户 (`ROLE_USER`) | `student` | `Student@2026!` | 检索对比、地图、日历、社区、看板与 AI 助手 |

> [!WARNING]
> 生产环境（`SPRING_PROFILES_ACTIVE=prod`）**不会**自动生成上述弱口令账号；仅当配置强密码 `INIT_SUPER_ADMIN_PASSWORD`（≥ 10 位）时创建超级管理员 `admin`。

---

## 生产部署（Docker Compose）

在已安装 Docker & Docker Compose 的 Linux 服务器上执行：

```bash
cp .env.example .env
# 必填强随机密钥：MYSQL_PASSWORD、MYSQL_ROOT_PASSWORD、REDIS_PASSWORD、JWT_SECRET、CRYPTO_MASTER_KEY(≥32位)
# 建议同时设置：CORS_ALLOWED_ORIGINS=http://<你的服务器IP或域名>、INIT_SUPER_ADMIN_PASSWORD

# 重要：后端容器以非 root 用户 appuser(100:101) 运行，首次启动前需预先赋权挂载目录
mkdir -p data/music data/community logs/backend
chown -R 100:101 data/music data/community logs/backend

bash deploy/scripts/deploy.sh
```

完整说明（含 **2C2G 低内存调优、国内 Docker / Maven 镜像加速、本地数据库与上传文件迁移到云服务器、HTTPS 配置与 `crontab` 自动备份**）请查阅 [docs/部署说明.md](file:///e:/Project/JobInsight/docs/部署说明.md)。

---

## 页面路由一览

| 路由 | 权限 | 功能说明 |
| :--- | :--- | :--- |
| `/` | 公开 | 品牌落地页（暗夜 Leaflet 地图、观测台、教学视频、模块展示与开场动画） |
| `/login` · `/register` | 访客 | 分栏鉴权页（互动小猫、图形验证码、协议弹窗、忘记密码） |
| `/explore` | 登录 | 求职工作台（公告、校招脉冲终端、IP 遥测与附近岗位推送、Onboarding 引导） |
| `/jobs` · `/jobs/:id` | 登录 | 岗位聚合列表、4 岗横向对比矩阵、详情地图/企查查/摘要复制/纠错/通勤规划 |
| `/companies` · `/interviews` | 登录 | 12 大行业企业名录与 AI 查企业、面经复盘专区 |
| `/community` · `/community/chat` · `/community/friends` | 登录 | 职析社区三页套件（聊天广场 / 好友私聊 / 好友通讯录） |
| `/analysis` · `/map` · `/offers` · `/screen` | 登录 | 就业分析、真实路网热力地图、Offer 对比器、暖纸独立全屏态势大屏 |
| `/calendar` | 登录 | 校招截止日历、宣讲双选日程、`.ics` 日历导出与内推码池 |
| `/ai` · `/resume` | 登录 | 双模式 AI Agent 工作台、多版本简历工坊与岗位诊断 |
| `/user` | 登录 | 5 列拖拽投递看板（CSV 导出）、复盘笔记、订阅匹配、32 款头像与 IP 诊断 |
| `/admin` · `/admin/monitor` · `/admin/jobs` · `/admin/interviews` · `/admin/music` · `/admin/content` · `/admin/users` · `/admin/ai` · `/admin/sync` · `/admin/audit` | 后台角色 | 一屏概览看板、运行与流量监控、岗位/面经/音乐统计/公告敏感词/五级用户治理、异步数据同步与 AI/审计参数 |

---

## 文档导航

- [docs/系统架构设计.md](file:///e:/Project/JobInsight/docs/系统架构设计.md) — 模块划分、分层架构、权限模型与容器部署拓扑
- [docs/数据库设计.md](file:///e:/Project/JobInsight/docs/数据库设计.md) — 37 张表全景清单（23 基础建表 + 14 自动迁移）、ER 关系与索引策略
- [docs/API接口文档.md](file:///e:/Project/JobInsight/docs/API接口文档.md) — 全量 RESTful 与 SSE 接口规范、认证与限流说明
- [docs/部署说明.md](file:///e:/Project/JobInsight/docs/部署说明.md) — 本地开发、Docker 生产编排、低内存调优、数据迁移与备份手册
- [docs/测试说明.md](file:///e:/Project/JobInsight/docs/测试说明.md) — 后端 19 项单测/安全集成测试、前端 Vitest 与回归清单
- [docs/系统脆弱性评估报告.md](file:///e:/Project/JobInsight/docs/系统脆弱性评估报告.md) — SDL 漏洞审计与加固验证记录
- [docs/前端大厂质感升级设计方案.md](file:///e:/Project/JobInsight/docs/前端大厂质感升级设计方案.md) — 暖纸设计系统 v2.0 规范
- [collector/README.md](file:///e:/Project/JobInsight/collector/README.md) — Python 飞书多维表格采集工具说明
- [交接文档.md](file:///e:/Project/JobInsight/交接文档.md) — 历次迭代详细清单与维护备忘

---

## 迭代里程碑

- **Phase 1–7**：基础架构、JWT+RBAC、飞书双表 Gzip 采集、链接抓取、统计大屏与 AI 问答
- **Phase 8–10**：暖纸极简视觉重构、AI 后台治理、Leaflet 高德真实路网、IP 定位、截止日历、岗位对比、拖拽看板与通勤规划
- **Phase 11–13**：落地页暗夜提速、Offer 对比/简历工坊/面经专区、智谱 GLM 思考流与 `ai_usage_log`、真实订阅通知闭环、SDL 全链路安全加固与 `/screen` 全屏态势大屏
- **Phase 14–17**：极光开场与三宠鉴权、Redis 缓存优化、9 章 AI 配音教学视频、黑胶伴学音乐舱与白噪音混音、深夜树洞、职析社区三页套件与统一敏感词拦截
- **Phase 18**：前端 TTL 缓存与滚动条治理、全站去胶囊统一、超级管理员 `ROLE_SUPER_ADMIN` 五级权限体系与全套用户治理台
- **Phase 19**：生产部署编排加固、面经/宣讲/简历/Offer 云端入库、忘记密码、Onboarding 引导、岗位纠错/摘要复制、看板 CSV 导出、移动端抽屉导航与 404 页面
- **Phase 20**：暖纸系弹簧微交互组件库（`components/ui/` 9 组件）、完成云服务器 Docker Compose 生产部署与全量本地数据迁移（含 2C2G 调优、国内镜像加速与 `appuser` 挂载权限实战沉淀）及全套文档更新
- **Phase 21**：新增管理员「运行监控」页面（访问量 PV/UV、注册趋势、服务器 CPU/内存/磁盘/JVM/MySQL/Redis 实时负载与精确首屏布局）；概览看板重构为免翻页一屏 2×2 弹性布局；修复公告发布后需刷新网页才出现的问题（防缓存 + `BroadcastChannel` 跨标签页实时同步）；全面加固飞书数据同步链路（异步互斥、防死锁、临时文件隔离、429 退避重试、外链时间预算、修复深色日期框与模板下载 401）；首页 `/explore` 新增「伴学热听榜 / 今日推荐」联动播放卡片并在 `/admin/music` 上线播放统计 KPI、趋势图与 TOP 8 排行
- **Phase 22**：前端体验精修与交互性能优化——未登录落地页收窄 IP 定位条与演播厅间距（`104px → 48px`）并上线离屏/后台暂停高频定时器；工作台 `/explore` 底部重设计为单层三段式数据溯源坞并移除多余绿点与底端留白；伴学音乐舱面板重构为 Braun / Apple Music 风格极简音频舱并支持桌面端悬停自动弹出与防闪烁收起；`/user` 个人中心与「个人设置」全面重设计（现代左侧栏分栏、头像工坊优化、双端薪资滑块、默认推荐城市覆盖、密码强度条、看板漏斗与单指针箭头推进、修复 CSV `TO_APPLY` 与昵称同步等 Bug）并拆分右上角账号菜单；`/admin/ai` 对齐概览看板颗粒度（3 页签、扁平 KPI 条、修复右 Y 轴与图例重叠、新增 Agent Token 占比环图）；全站完成 `AuthMascot` 按需 `rAF`、滚动与 ECharts `ResizeObserver` 合帧、后台轮询暂停及高频 `transition: all` 收窄
