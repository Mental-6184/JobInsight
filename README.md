# JobInsight（职析）— 校招岗位信息聚合与就业分析系统

**JobInsight（职析）** 是一款面向高校应届毕业生、校招推广员及运营管理员的新一代校招岗位信息聚合与就业决策分析平台。基于 **Spring Boot 3.2 + Vue 3 + TypeScript + MySQL 8.0 + Redis 7 + Leaflet + ECharts 5** 构建，打通飞书多维表格同步、招聘链接智能抽取、高德真实路网与周边国家热力地图、实时 IP 地理定位与附近岗位推送、独立全屏就业态势大屏（`/screen`）、校招截止日历、岗位横向对比矩阵、拖拽式投递看板、32 款原创/萌宠/动漫头像工坊、双模式可治理 AI Agent 工作台以及 SDL 全链路安全加固。

---

## 核心特性

1. **品牌落地页与极简鉴权体验**
   - 未登录访客访问首页 `/` 展示单页品牌介绍落地页（[LandingIntroView.vue](file:///e:/Project/JobInsight/frontend/src/views/home/LandingIntroView.vue)）：
     - **极速暗夜背景地图**：改用本地 **Leaflet + 高德 4 分片 CDN（`webrd01–04.is.autonavi.com`）暗夜滤镜瓦片 + 本地 `/geo/china.json` 首帧轮廓**，并在 [index.html](file:///e:/Project/JobInsight/frontend/index.html) 预连接 CDN，告别外部 WebGL SDK 黑屏等待，保留流动虚线飞线与脉冲定位点；
     - **暗夜半透明地理观测台（`LIVE GEO`）**：低噪暗黑毛玻璃卡片与暗夜中国路网融为一体，聚焦当前城市在招岗位、参考月薪与经纬度，底部 6 城横向极简切换条自动推进并实时联动背景地图飞线平移；
     - **图片介绍、动态演播室、9 章 AI 配音教学视频与 GitHub 开源专区**：内置 2 张定制高清视觉图（`frontend/public/images/`）、带时间码与 `1x/1.5x` 倍速的动态演播室、新增 [TutorialVideoSection.vue](file:///e:/Project/JobInsight/frontend/src/components/TutorialVideoSection.vue) 左视频右介绍教学模块（`1280×720` AI 中文配音 MP4 `frontend/public/videos/jobinsight-tutorial.mp4` + 同步字幕 + `01–09` 章节直跳与 `1x–1.5x` 倍速，对齐 `.split-showcase` 紧凑比例）、开源仓库卡片（一键复制 `git clone`、Star/Issue 入口）以及双栏 Launchpad 启动台 CTA。
   - **未登录顶栏城市遥控条 + 会话级登录态**：未登录首页顶栏采用右靠齐纯文字导航（`全国 / 北京 / 上海 / 深圳 / 杭州 / 成都 | 重播开场`，复用黑色滑动底线，无外框胶囊），直接联动暗夜高德地图与 `GEO-ORBIT RADAR`；登录态采用 `sessionStorage` + 后端实例级 `bootId` 双校验，退出浏览器或重启后端均自动回到初始未登录首页并重播开场动画。
   - **全屏开场动画（未登录首访）**：新增 [SplashScreen.vue](file:///e:/Project/JobInsight/frontend/src/components/SplashScreen.vue)（挂在 [App.vue](file:///e:/Project/JobInsight/frontend/src/App.vue)）——`100vw × 100vh` 深海蓝/陶土橙/冰青无损预模糊极光光幕、哑光胶片颗粒、建筑级 SVG 菱环与轨道弧描边、巨幅 `JobInsight` 逐字升起扫光、左下角 `00–100%` 计数器与贴底流光细线，退场时通过 5 分片无缝极光幕布交错上卷并将徽章精准收起至顶栏 Logo；支持 `?splash=1` 重播、`Esc`/空格跳过与 `prefers-reduced-motion` 降级。
   - **双材质分栏鉴权页 + 炭墨陶土互动小猫 + 图形验证码 + 协议弹窗**：登录/注册页（[LoginView.vue](file:///e:/Project/JobInsight/frontend/src/views/auth/LoginView.vue)、[RegisterView.vue](file:///e:/Project/JobInsight/frontend/src/views/auth/RegisterView.vue)）采用桌面端锁定一屏无滚动的「左深炭黑品牌画报 × 右纯白极简表单」分栏布局，顶边搭配单只同色系暖纸炭墨互动小猫（[AuthMascot.vue](file:///e:/Project/JobInsight/frontend/src/components/AuthMascot.vue)，眼神追踪、眨眼、输入密码捂眼、显示密码偷看、悬停提交弹跳与点击换词），内置服务端矢量图形验证码（[CaptchaService.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/service/CaptchaService.java) + `GET /api/v1/auth/captcha` + [CaptchaField.vue](file:///e:/Project/JobInsight/frontend/src/components/CaptchaField.vue)，一次性消费防重放）、勾选同意双端强校验以及「关于平台 / 隐私权政策 / 服务条款」统一弹窗（[LegalInfoModal.vue](file:///e:/Project/JobInsight/frontend/src/components/LegalInfoModal.vue)）；注册页强制 8 位以上字母+数字密码策略。
   - 全站落地 **Design System v2.0（Anthropic 暖纸 `#FAF9F5` × 深炭黑 `#141413` × 陶土红 `#C96442` × 三字体排印系统与统一 [echartsTheme.ts](file:///e:/Project/JobInsight/frontend/src/utils/echartsTheme.ts) 暖纸图表色盘）**，详见 [前端大厂质感升级设计方案.md](file:///e:/Project/JobInsight/docs/前端大厂质感升级设计方案.md)。登录后首页（[HomeView.vue](file:///e:/Project/JobInsight/frontend/src/views/home/HomeView.vue)）首屏右侧采用「深炭黑 AI 锚点卡 + 双列热力地图/Offer 算账卡」非对称能力矩阵，底部收紧为双层实时数据源溯源底栏；顶栏配备全宽自适应工具栏与纯净黑色滑动底线导航；右下角在根组件 [App.vue](file:///e:/Project/JobInsight/frontend/src/App.vue) 全局常驻挂载 [MusicPlayer.vue](file:///e:/Project/JobInsight/frontend/src/components/MusicPlayer.vue) 伴学音乐舱（登录后跨前台、态势大屏与管理端切换全程不断线，配备逼真黑胶反光光泽、微型唱针起落与平滑续转动画，内置 3 首原创免版权温柔纯音、5 路 Web Audio 白噪音混音、联动番茄钟与后台 `/admin/music` 多格式批量上传）；顶栏内置 [TreeHoleDrawer.vue](file:///e:/Project/JobInsight/frontend/src/components/TreeHoleDrawer.vue)「每日一句 · 深夜树洞」匿名便签墙（全栈 MySQL 持久化、敏感词校验与运营治理）。
   - 全局消息提示框（`.el-message`）重构为 Sonner 风格白底细线浮动卡片（`top: 72px`，不遮挡导航栏），公告弹窗统一抽离为 [NoticeModal.vue](file:///e:/Project/JobInsight/frontend/src/components/NoticeModal.vue)，完整保留换行与空行，并将 `【小标题】` 自动渲染为冷靛蓝竖线分节块。

2. **高德真实路网 + 周边国家热力地图（Leaflet）**
   - 基于 `leaflet` 构建 [ChinaJobHeatmap.vue](file:///e:/Project/JobInsight/frontend/src/components/ChinaJobHeatmap.vue)，支持零 API Key 切换三种真实底图：**标准路网**（高德中文路网，完整呈现中国及周边国家与高速/铁路/水系）、**暗夜模式**（高德路网 + CSS 暗色滤镜，零水印）与**高清卫星**（Esri World Imagery）。
   - 叠加半透明暖陶土色 6 档分级热力着色蒙层（可开关），点击任意省份通过 `flyToBounds` 平滑缩放至省内真实街道与城市集群，默认开启滚轮防误触锁，支持一键跳转 `Google 地图 ↗` / `高德 ↗`。
   - 地图 KPI 与企业库严格对齐对账：`在招总计 10,336 岗 · 已落图 9,595 岗 · 全国/远程 741 岗 · 活跃企业 2,667 家次`。

3. **个人 IP 地理定位检测 & 附近岗位优先推送**
   - 后端提供公开接口 `GET /api/v1/stats/ip-info`（识别 `X-Forwarded-For` / `X-Real-IP` / 回环出口 IP，返回归属省市、运营商、ASN/组织与参考坐标），前端 [ipGeo.ts](file:///e:/Project/JobInsight/frontend/src/utils/ipGeo.ts) 静默探测并在后端未重启时自动回退至 HTTPS `ipwho.is`。
   - `/explore` 顶部配有醒目的深炭黑 `#141413` IP 遥测横幅与 4 条附近在招岗位推荐卡片；海外/代理节点自动回退国内热门城市（北京），点击「切换城市」弹窗可随时手动指定并持久化。

4. **高密度岗位聚合、横向对比矩阵、截止日历与 4 大新增模块**
   - [JobListView.vue](file:///e:/Project/JobInsight/frontend/src/views/job/JobListView.vue) 采用开放式页头 + 竖向细线筛选栏 + 统一细线目录列表，每条岗位支持 `+ 对比`（最多 4 个），通过底部浮动对比坞一键打开横向对比表格。
   - **企业名录高性能查询（Redis + 批量窗口 SQL）**：[CompanyService.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/service/CompanyService.java) 消除 N+1 统计 SQL 并通过 MySQL 8 `ROW_NUMBER()` 一次性返回 `previewJobs`，接入 Redis 查询缓存（行业统计 5 分钟、列表 2 分钟）；前端 [CompanyListView.vue](file:///e:/Project/JobInsight/frontend/src/views/job/CompanyListView.vue) 移除 12 次并发请求风暴，增加 `60ms` 微防抖、`AbortController` 取消与 LRU 内存缓存；[request.ts](file:///e:/Project/JobInsight/frontend/src/utils/request.ts) 开启 `grouping: true` 合并同类错误提示。
   - **截止日历 + 宣讲双选 + `.ics` 导出**：[DeadlineCalendarView.vue](file:///e:/Project/JobInsight/frontend/src/views/job/DeadlineCalendarView.vue)（`/calendar`）新增「宣讲双选」日程管理，并基于 [exportIcs.ts](file:///e:/Project/JobInsight/frontend/src/utils/exportIcs.ts) 支持单个或整月 `.ics` 导出至手机/电脑系统日历（含提前 1 天提醒）。
   - **Offer 薪酬与城市性价比对比器**：[OfferCompareView.vue](file:///e:/Project/JobInsight/frontend/src/views/analysis/OfferCompareView.vue)（`/offers`，归入「就业分析」子标签）支持最多 4 个 Offer 横向估算税后现金、双边公积金、城市房租生活成本与年度预计净结余，配 ECharts 对比图与综合评分。
   - **简历工坊与岗位一键诊断**：[ResumeStudioView.vue](file:///e:/Project/JobInsight/frontend/src/views/ai/ResumeStudioView.vue)（`/resume`，归入「AI 助手」子标签）支持多方向简历版本管理、关联真实在招库输出 SVG 环形匹配分 + 4 维进度条 + 缺失技能清单，并可一键带上下文跳往 AI 助手润色。
   - **职析社区（聊天广场 / 好友私聊 / 好友通讯录，全栈 MySQL）**：在顶栏 `企业名录 ▾` 的 **Stripe/Linear 宽幅两栏 Mega-Menu** 中集成社区入口（零新增顶栏一级项），三页统一共用 [CommunitySubNav.vue](file:///e:/Project/JobInsight/frontend/src/components/CommunitySubNav.vue) 全屏沉浸无外框底线导航并锁定 `100vh`（搭配全站纤细滚动条）。涵盖 [CommunityPlazaView.vue](file:///e:/Project/JobInsight/frontend/src/views/community/CommunityPlazaView.vue)（发布动态、晒 Offer 卡片、转发面经卡片、多图上传与 `Ctrl+V` 粘贴截图、表情选择器、评论回复与转发好友）、[CommunityChatView.vue](file:///e:/Project/JobInsight/frontend/src/views/community/CommunityChatView.vue)（QQ/微信式双栏私聊、日期分隔、连续消息聚合、悬停复制/引用回复、已读状态与 3 秒增量轮询）以及 [CommunityFriendsView.vue](file:///e:/Project/JobInsight/frontend/src/views/community/CommunityFriendsView.vue)（用户搜索、加好友申请、同意/拒绝与删除）。
   - **面经复盘与笔试情报专区（含后台治理）**：前台 [InterviewHubView.vue](file:///e:/Project/JobInsight/frontend/src/views/job/InterviewHubView.vue)（`/interviews`，归入「企业名录」子标签，接入后端敏感词校验与一键转发至广场）与后台 [AdminInterviewManageView.vue](file:///e:/Project/JobInsight/frontend/src/views/admin/AdminInterviewManageView.vue)（`/admin/interviews`，操作列单行对齐）共享 [interviewStore.ts](file:///e:/Project/JobInsight/frontend/src/utils/interviewStore.ts)。
   - [JobDetailView.vue](file:///e:/Project/JobInsight/frontend/src/views/job/JobDetailView.vue) 集成迷你位置地图、企查查工商直达链接、内推码复制与**通勤路线测算**（输入学校/住址一键跳转高德公交或 Google 路线规划）。

5. **个人求职工作台：拖拽看板 + 32 款头像工坊 + 订阅闭环 + 画像完整度**
   - [UserCenterView.vue](file:///e:/Project/JobInsight/frontend/src/views/user/UserCenterView.vue) 投递看板升级为 **5 列 Trello 风格拖拽看板**（待投递 → 已投递 → 笔试中 → 面试中 → 已 Offer），每张卡片支持编辑保存**面试复盘笔记**。
   - 内置 [avatars.ts](file:///e:/Project/JobInsight/frontend/src/utils/avatars.ts) 与 [UserAvatar.vue](file:///e:/Project/JobInsight/frontend/src/components/UserAvatar.vue)，提供 **32 款**头像风格（16 款原创矢量 + 12 款 MIT 协议 3D 萌宠/动物/二次元 WebP + 4 款定制 2D 动漫 SVG），即时预览并同步更新顶栏及后端 `sys_user.avatar`。
   - **真实订阅匹配与截止提醒闭环**：基于 Spring `@Async` + `@TransactionalEventListener` 发布-订阅机制，新岗位导入发布自动匹配订阅规则推送站内通知（可选飞书 Webhook），支持手动「立即匹配」（`POST /api/v1/subscriptions/{id}/match-now`）与每日 09:00 定时扫描 3 天内截止岗位。
   - 配套**画像完整度进度条**、快捷技能标签库、意向城市快选芯片、期望月薪区间与**网络环境 IP 诊断卡**。

6. **双模式 AI Agent 工作台、Token 用量统计与后台权限治理**
   - 内置 4 大专职 Agent（`JOB_RAG`、`RESUME_MATCH`、`COMPANY_COMPARE`、`CAREER_PLANNER`），支持 **「数据库智能体」与「自由对话」双模式**、多轮对话记忆与本地多会话持久化、停止/复制/重新生成、完整 Markdown 表格/代码块渲染。
   - 默认接入智谱 `GLM-4-Flash-250414`（`.env` 驱动，支持 `thinking.type=enabled` / `reasoning_effort=high` / `top_p=0.95` / `max_tokens=16384`），SSE 实时流式推送 `event: thinking` 思考过程、工具检索轨迹 `toolSteps`（含命中数与耗时）与真实岗位引用卡片，前置 `PromptGuard` 提示词注入拦截与 `dailyQuota` 配额限流。
   - 管理员可在后台 `/admin/ai` 动态管理 AI 模型配置（`ai_model_config`，API Key 自动 **AES-256-GCM** 加密落库）、Agent 数据库授权范围（`ai_agent_policy`）以及 **请求次数 / Token 消耗统计看板**（`ai_usage_log`）。

7. **就业分析、独立全屏态势大屏（`/screen`）与 12 大标准行业分类**
   - [AnalysisDashboardView.vue](file:///e:/Project/JobInsight/frontend/src/views/analysis/AnalysisDashboardView.vue) 提供 4 张智能决策洞察卡 + 城市机会与参考均薪双轴图 + 企业性质/岗位类别高区分度环形图 + 近 14 天上新脉冲趋势，右上角支持「进入全屏大屏 ↗」。
   - [DataScreenView.vue](file:///e:/Project/JobInsight/frontend/src/views/analysis/DataScreenView.vue)（`/screen`）桌面端严格锁定 `100vh` 一屏无滚动布局，延续全站暖纸与炭黑终端语言，展示 5 项核心 KPI、暖陶土中国热力地图、热门城市/性质/类别与趋势切换/高频技能图表、最新核验岗位滚屏播报，以及**终端 IP 与安全态势**暗黑终端卡。
   - [SchemaMigrationRunner.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/config/SchemaMigrationRunner.java) 自动完成 2,822 家企业的 12 大标准行业归类、异常年薪样本清洗及存量明文 API Key 自动加密迁移。

8. **飞书多维表格同步、SDL 安全加固与后台管理 UI**
   - Python 采集器（[collector/feishu_collector.py](file:///e:/Project/JobInsight/collector/feishu_collector.py)）并发请求飞书 Gzip 记录接口并支持外链正文抽取。
   - 支持 `ROLE_USER`、`ROLE_PROMOTER`、`ROLE_OPERATOR`、`ROLE_ADMIN`、`ROLE_SUPER_ADMIN` 五级权限控制（含背景音乐管理与树洞管理超管全量放行），并落地 **SDL 全链路安全加固**：集中式 SSRF 逐跳校验（[SafeUrlValidator.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/security/SafeUrlValidator.java)）、AES-256-GCM 敏感字段加密（[SecretCryptoUtil.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/security/SecretCryptoUtil.java)）、OWASP LLM01 提示词注入防护（[PromptGuard.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/security/PromptGuard.java)）、CSV 公式注入防护（[CsvSecurityUtil.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/security/CsvSecurityUtil.java)）、Excel ZIP 炸弹防护、Redis 登录失败锁定（5 次/15 分钟）、JWT 注销黑名单与 CSP/安全响应头；详见 [系统脆弱性评估报告.md](file:///e:/Project/JobInsight/docs/系统脆弱性评估报告.md)。
   - 后台侧栏精简为简洁短词；顶栏移除全局重复「录入岗位」按钮；[AdminJobManageView.vue](file:///e:/Project/JobInsight/frontend/src/views/admin/AdminJobManageView.vue) 合并紧凑列消除横向滚动条与状态遮挡；[AdminUsersView.vue](file:///e:/Project/JobInsight/frontend/src/views/admin/AdminUsersView.vue) 同步用户头像（默认首字母兜底）并支持安全删号；[AdminMusicView.vue](file:///e:/Project/JobInsight/frontend/src/views/admin/AdminMusicView.vue) 升级为极简无边框行内试听条并支持多格式音频批量上传自动匹配；[AdminContentView.vue](file:///e:/Project/JobInsight/frontend/src/views/admin/AdminContentView.vue) 统一由 [SensitiveWordService.java](file:///e:/Project/JobInsight/backend/src/main/java/com/jobinsight/service/SensitiveWordService.java) 拦截用户发布内容（深夜树洞、面经复盘、聊天广场、私聊及昵称，管理员公告免拦截）。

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
├── backend/       # Spring Boot 3.2 后端工程（幂等迁移、AI 治理、订阅通知、SDL 安全加固与单测）
├── frontend/      # Vue 3 + TypeScript 前端工程（Leaflet 地图、/screen 大屏、32 款头像、双模式 AI 工作台）
├── deploy/        # Docker Compose、MySQL 初始化 SQL (01-schema.sql / 02-seed.sql)、Redis/Nginx 配置
├── collector/     # Python 飞书多维表格深度采集与外链正文抽取脚本
├── docs/          # 系统架构、数据库设计、API 文档、测试说明与系统脆弱性评估报告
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
| 超级管理员 (`ROLE_SUPER_ADMIN`) | `admin` | `Admin@2026!` | 全站最高创世权限、唯一任命/撤销系统管理员、全套用户治理、AI 权限与审计日志 |
| 运营人员 (`ROLE_OPERATOR`) | `operator` | `Operator@2026!` | 岗位审核上下架、敏感词与公告治理 |
| 校招推广员 (`ROLE_PROMOTER`) | `promoter` | `Promoter@2026!` | 招聘信息录入、链接智能抓取与飞书同步 |
| 普通用户 (`ROLE_USER`) | `student` | `Student@2026!` | 岗位检索对比、热力地图、截止日历、拖拽看板与 AI 助手 |

---

## 页面路由一览

| 路由 | 权限 | 功能 |
| :--- | :--- | :--- |
| `/` | 公开 | 品牌介绍单页落地页（极速暗夜 Leaflet 地图、GEO-ORBIT 轨道仪、演播室、图片展示、GitHub 专区、Launchpad CTA） |
| `/login` · `/register` | 访客 | 左右分屏简约登录/注册页（带鼠标追踪 + 密码捂眼互动小宠物） |
| `/explore` | 登录 | 求职工作台（公告条、深炭黑校招脉冲终端、IP 遥测与附近岗位推送、地图预览） |
| `/jobs` · `/jobs/:id` | 登录 | 高密度细线岗位聚合、4 岗位横向对比矩阵、详情页地图/企查查/通勤测算 |
| `/companies` · `/interviews` · `/community` | 登录 | 12 大行业企业名录、面经复盘专区与职析社区（聊天广场 `/community`、好友私聊 `/community/chat`、好友通讯录 `/community/friends`） |
| `/analysis` · `/map` · `/offers` · `/screen` | 登录 | 就业分析（趋势大屏、Leaflet 真实路网热力地图、Offer 薪酬对比器、暖纸独立全屏态势大屏与 IP/安全态势） |
| `/calendar` | 登录 | 校招截止日历、宣讲会/双选会日程、`.ics` 导出手机日历与内推码共享池 |
| `/ai` · `/resume` | 登录 | 4 大专职 AI Agent / 自由对话双模式工作台 & 多版本简历工坊与岗位一键诊断 |
| `/user` | 登录 | 5 列拖拽投递看板、复盘笔记、订阅即时匹配、32 款头像工坊、画像完整度与 IP 诊断 |
| `/admin` · `/admin/interviews` · `/admin/ai` | 后台角色 | 2×2 图表概览看板、岗位管理、面经审核、公告敏感词、用户权限、AI 配置与审计参数 |

---

## 迭代里程碑

- [x] **Phase 1–7**：21 表架构、JWT+RBAC、飞书双表 Gzip 采集、链接抓取、基础分析大屏与 AI 问答
- [x] **Phase 8**：Anthropic × Linear × Vercel 暖纸极简视觉重构、AI 模型与 Agent 数据库权限后台治理（`/admin/ai`）
- [x] **Phase 9**：品牌几何新图标、Leaflet 高德真实路网（标准/暗夜无水印/卫星）、IP 定位与附近岗位推送、16 款头像工坊、企业/地图数据对齐
- [x] **Phase 10**：落地 5 项高价值功能（截止日历 `/calendar`、岗位对比矩阵、拖拽投递看板与复盘笔记、通勤路线测算、热度榜与内推池），重绘 Sonner 风格提示框，升级未登录落地页交替图文与单次滑入动效
- [x] **Phase 11**：落地页暗夜背景提速（Leaflet + 高德多域名瓦片 + 本地边界轮廓）、重绘 `GEO-ORBIT RADAR` 与 `/explore` 深炭黑校招脉冲终端、加入高清视觉图与 GitHub 开源专区；公告换行与 `【小标题】` 分节排版修复；采用方案 B 6 项 4 字纯净滑动底线导航与极简轻量单行页脚；新增 Offer 对比器、简历诊断工坊、面经情报专区（含后台管理）、宣讲双选 `.ics` 导出；登录/注册互动小宠物；全面重构管理员概览 ECharts 图表及公告/用户/审计页面 UI
- [x] **Phase 12**：地图初始视角精确聚焦中国全境（`zoomSnap: 0.25`）、移除大黑点改为纤细暖陶土微光点与下钻胶囊、支持国内外全球 IP 定位脉冲信标及一键「定位 IP」；截止日历高亮「今天」并新增「回到今天」按钮；宣讲会/双选会数据抽离共享 store 并严格限定仅系统管理员（`ROLE_ADMIN`）可在后台增删改隐藏；Offer 对比修复 Y 轴裁切并接入真实在招岗位库导入；AI 页面重构为融合 Claude × ChatGPT × Perplexity 的极简暖纸工作台，升级 `CompanyCard` / `CompanyAiModal`（AI 查企业）、智谱 GLM 推理思考流与 `ai_usage_log` 调用审计统计、以及全新插画头像资源包
- [x] **Phase 13**：落地毕业设计任务书对标闭环——**真实订阅匹配与截止提醒**（`@Async` 事件监听、手动「立即匹配」与每日 09:00 定时扫描）；**SDL 全链路安全加固**（`SafeUrlValidator` 逐跳防 SSRF、`SecretCryptoUtil` AES-256-GCM 密钥加密、`PromptGuard` 防提示词注入、`CsvSecurityUtil`、Excel ZIP 炸弹防护、Redis 登录失败锁定、注册密码复杂度、CSP/安全响应头）及 `SecurityHardeningTest` 与 [系统脆弱性评估报告.md](file:///e:/Project/JobInsight/docs/系统脆弱性评估报告.md)；新增暖纸极简全屏态势大屏 `/screen`（放大分档暖陶土中国地图 + 终端 IP 与安全态势卡片）
- [x] **Phase 14–16**：全屏极光开场动画、三宠鉴权页、SVG 图形验证码与协议弹窗；企业名录 Redis 缓存与防风暴、`bootId`/`sessionStorage` 会话重置、9 章 AI 配音教学视频；悬浮黑胶伴学音乐舱（纯音 + 后台批量上传多格式音频 + Web Audio 5 路白噪音混音 + 联动番茄钟）；全栈 MySQL「每日一句 · 深夜树洞」匿名便签墙、`/admin/users` 安全删除账号以及 `/explore` 首屏无边框暖杏渐变排版精修
- [x] **Phase 17**：新增全栈 MySQL「职析社区」三页套件（聊天广场 / 好友私聊 / 好友通讯录），挂载 `企业名录 ▾` 660px Stripe/Linear 宽幅 Mega-Menu 与统一全屏沉浸子导航栏 `CommunitySubNav`（含 `Ctrl+V` 截图粘贴、表情选择器、Offer/面经卡片转发、日期分隔与消息聚合）；统一 `SensitiveWordService` 全局拦截用户发布内容；同步后台用户头像、修复面经管理操作列排版、优化岗位管理表宽与音乐极简行内试听条、扩充未登录首页第 05 节/九大模块与返回顶部
- [x] **Phase 18**：前端性能与质感全面精修（新增内存 TTL + 并发去重缓存 `cache.ts`、非阻塞 `bootId` 首屏挂载、隐藏标签页自动暂停轮询、`content-visibility: auto` 滚动加速、沉浸式路由 `/ai` `/community*` `/map` 与鉴权页隐藏页脚并锁定 `100dvh` 根滚动条彻底消除多余外层灰条、页脚右侧留白防音乐按钮遮挡、全站去廉价大胶囊并清理残留蓝底统一暖纸/炭黑/陶土红质感）；升级五级权限体系（内置 `admin` 自动晋升为唯一最高「超级管理员 `ROLE_SUPER_ADMIN`」，不可被任何人越级降权/禁用/改密/踢下线/删除，且唯一有权任命或撤销 `ROLE_ADMIN`），并在 `/admin/users` 新增后台新建账号、一键重置密码并吊销旧会话、强制踢下线（Redis JWT 时间戳实时吊销）、一键解除登录锁定、编辑资料与用户全景档案抽屉
- [x] **Phase 19**：生产部署与人性化体验全面收口——`prod` 模式默认弱口令隔离、滚动日志 `logback-spring.xml`、可信代理真实 IP 限流、7 天「记住登录」与重启保留会话开关、404/405 精准异常映射；补齐前后端多阶段 `Dockerfile`、`deploy/docker-compose.prod.yml`（内网隔离数据库）、生产 Nginx（Gzip + 静态长缓存 + AI SSE 透传 + HTTPS 模板）及一键部署/备份脚本；将面经复盘、宣讲双选、简历工坊、Offer 对比全面迁移至 MySQL 云端持久化；新增邮箱验证码找回密码、新用户 30 秒引导向导（Onboarding）、次日宣讲会提醒、岗位失效/纠错反馈、岗位摘要一键复制、投递看板 CSV 导出、移动端抽屉导航、断网横幅与 404 页面

---

## 生产服务器一键部署（Docker Compose）

在已安装 Docker & Docker Compose 的 Linux 服务器上执行：

```bash
cp .env.example .env
# 编辑 .env：填写强随机 MYSQL_PASSWORD、REDIS_PASSWORD、JWT_SECRET、CRYPTO_MASTER_KEY 与 INIT_SUPER_ADMIN_PASSWORD
bash deploy/scripts/deploy.sh
```

- 生产编排文件：[deploy/docker-compose.prod.yml](file:///e:/Project/JobInsight/deploy/docker-compose.prod.yml)（MySQL/Redis 仅内网互通，数据与上传文件持久化挂载至 `./data/` 与 `./logs/`）
- HTTPS 域名配置模板：[deploy/nginx/nginx-https.conf.example](file:///e:/Project/JobInsight/deploy/nginx/nginx-https.conf.example)
- 定时备份脚本：[deploy/scripts/backup.sh](file:///e:/Project/JobInsight/deploy/scripts/backup.sh)（建议加入 `crontab` 每日凌晨自动备份 MySQL 与上传文件）
