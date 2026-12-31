import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { reportPageVisit } from '@/utils/visitor'

const routes: RouteRecordRaw[] = [
  {
    path: '/',
    component: () => import('@/layouts/PortalLayout.vue'),
    children: [
      {
        path: '',
        name: 'LandingIntro',
        component: () => import('@/views/home/LandingIntroView.vue'),
        meta: { title: '关于我们 - JobInsight（职析）校招数据与就业分析平台' }
      },
      {
        path: 'explore',
        name: 'Home',
        component: () => import('@/views/home/HomeView.vue'),
        meta: { title: '求职工作台 - JobInsight（职析）', requiresAuth: true }
      },
      {
        path: 'jobs',
        name: 'JobList',
        component: () => import('@/views/job/JobListView.vue'),
        meta: { title: '岗位聚合 - JobInsight', requiresAuth: true }
      },
      {
        path: 'jobs/:id',
        name: 'JobDetail',
        component: () => import('@/views/job/JobDetailView.vue'),
        meta: { title: '岗位详情 - JobInsight', requiresAuth: true }
      },
      {
        path: 'companies',
        name: 'CompanyList',
        component: () => import('@/views/job/CompanyListView.vue'),
        meta: { title: '企业名录 - JobInsight', requiresAuth: true }
      },
      {
        path: 'interviews',
        name: 'InterviewHub',
        component: () => import('@/views/job/InterviewHubView.vue'),
        meta: { title: '面经与笔试情报 - JobInsight', requiresAuth: true }
      },
      {
        path: 'community',
        name: 'CommunityPlaza',
        component: () => import('@/views/community/CommunityPlazaView.vue'),
        meta: { title: '动态广场 · 职析社区 - JobInsight', requiresAuth: true }
      },
      {
        path: 'community/chat',
        name: 'CommunityChat',
        component: () => import('@/views/community/CommunityChatView.vue'),
        meta: { title: '消息与通讯录 · 职析社区 - JobInsight', requiresAuth: true }
      },
      {
        path: 'community/friends',
        name: 'CommunityFriends',
        redirect: (to) => ({
          path: '/community/chat',
          query: { ...to.query, tab: 'contacts' }
        })
      },
      {
        path: 'analysis',
        name: 'Analysis',
        component: () => import('@/views/analysis/AnalysisDashboardView.vue'),
        meta: { title: '就业分析 - JobInsight', requiresAuth: true }
      },
      {
        path: 'map',
        name: 'JobMap',
        component: () => import('@/views/map/JobMapView.vue'),
        meta: { title: '全国岗位热力地图 - JobInsight', requiresAuth: true }
      },
      {
        path: 'offers',
        name: 'OfferCompare',
        component: () => import('@/views/analysis/OfferCompareView.vue'),
        meta: { title: 'Offer 薪酬对比器 - JobInsight', requiresAuth: true }
      },
      {
        path: 'calendar',
        name: 'DeadlineCalendar',
        component: () => import('@/views/job/DeadlineCalendarView.vue'),
        meta: { title: '截止日历与宣讲双选 - JobInsight', requiresAuth: true }
      },
      {
        path: 'ai',
        name: 'AiAssistant',
        component: () => import('@/views/ai/AiAssistantView.vue'),
        meta: { title: 'AI 智能助手 - JobInsight', requiresAuth: true }
      },
      {
        path: 'resume',
        name: 'ResumeStudio',
        component: () => import('@/views/ai/ResumeStudioView.vue'),
        meta: { title: '简历工坊与岗位诊断 - JobInsight', requiresAuth: true }
      },
      {
        path: 'login',
        name: 'Login',
        component: () => import('@/views/auth/LoginView.vue'),
        meta: { title: '登录 - JobInsight', guestOnly: true }
      },
      {
        path: 'register',
        name: 'Register',
        component: () => import('@/views/auth/RegisterView.vue'),
        meta: { title: '注册 - JobInsight', guestOnly: true }
      },
      {
        path: 'user',
        name: 'UserCenter',
        component: () => import('@/views/user/UserCenterView.vue'),
        meta: { title: '个人求职工作台 - JobInsight', requiresAuth: true }
      },
      {
        path: ':pathMatch(.*)*',
        name: 'NotFound',
        component: () => import('@/views/common/NotFoundView.vue'),
        meta: { title: '页面未找到 - JobInsight' }
      }
    ]
  },
  {
    path: '/screen',
    name: 'DataScreen',
    component: () => import('@/views/analysis/DataScreenView.vue'),
    meta: { title: '数据可视化大屏 - JobInsight', requiresAuth: true }
  },
  {
    path: '/admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    meta: { requiresAuth: true, requiresConsole: true },
    children: [
      {
        path: '',
        name: 'AdminDashboard',
        component: () => import('@/views/admin/AdminDashboardView.vue'),
        meta: { title: '后台概览 - JobInsight', fitViewport: true }
      },
      {
        path: 'monitor',
        name: 'AdminMonitor',
        component: () => import('@/views/admin/AdminMonitorView.vue'),
        meta: { title: '运行与流量监控 - JobInsight', requiresAdmin: true }
      },
      { path: 'jobs', name: 'AdminJobs', component: () => import('@/views/admin/AdminJobManageView.vue'), meta: { title: '岗位管理 - JobInsight' } },
      { path: 'sync', name: 'AdminSync', component: () => import('@/views/admin/AdminImportSyncView.vue'), meta: { title: '数据同步 - JobInsight' } },
      { path: 'interviews', name: 'AdminInterviews', component: () => import('@/views/admin/AdminInterviewManageView.vue'), meta: { title: '面经管理 - JobInsight', requiresOperator: true } },
      { path: 'content', name: 'AdminContent', component: () => import('@/views/admin/AdminContentView.vue'), meta: { title: '公告敏感词 - JobInsight', requiresOperator: true } },
      { path: 'music', name: 'AdminMusic', component: () => import('@/views/admin/AdminMusicView.vue'), meta: { title: '背景音乐管理 - JobInsight', requiresOperator: true } },
      {
        path: 'users',
        name: 'AdminUsers',
        component: () => import('@/views/admin/AdminUsersView.vue'),
        meta: { title: '用户与角色管理 - JobInsight', requiresAdmin: true }
      },
      {
        path: 'ai',
        name: 'AdminAi',
        component: () => import('@/views/admin/AdminAiConfigView.vue'),
        meta: { title: 'AI 模型与 Agent 权限 - JobInsight', requiresAdmin: true }
      },
      {
        path: 'audit',
        name: 'AdminAudit',
        component: () => import('@/views/admin/AdminAuditConfigView.vue'),
        meta: { title: '审计日志与参数 - JobInsight', requiresAdmin: true }
      }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior() {
    return { top: 0 }
  }
})

router.beforeEach((to, _from, next) => {
  if (to.meta.title) {
    document.title = String(to.meta.title)
  }
  const authStore = useAuthStore()
  if (to.path === '/' && authStore.isAuthenticated) {
    next({ path: '/explore' })
    return
  }
  if (to.meta.requiresAuth && !authStore.isAuthenticated) {
    ElMessage.info('请先注册或登录后解锁完整校招数据与分析功能')
    next({ path: '/login', query: { redirect: to.fullPath } })
    return
  }
  if (to.meta.guestOnly && authStore.isAuthenticated) {
    next({ path: '/explore' })
    return
  }
  if (to.meta.requiresAdmin && !authStore.isAdmin) {
    next({ path: '/admin' })
    return
  }
  if (to.meta.requiresOperator && !authStore.isOperator) {
    next({ path: '/admin' })
    return
  }
  if (to.meta.requiresConsole && !authStore.canAccessConsole) {
    next({ path: '/explore' })
    return
  }
  next()
})

let lastVisitedPath = ''
let lastVisitedAt = 0
router.afterEach((to) => {
  if (to.path.startsWith('/admin')) return
  const now = Date.now()
  if (to.path === lastVisitedPath && now - lastVisitedAt < 3000) return
  lastVisitedPath = to.path
  lastVisitedAt = now
  reportPageVisit(to.path)
})

export default router
