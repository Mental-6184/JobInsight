<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { Search, User, Setting, MagicStick, SwitchButton, Bell, ArrowDown, ArrowUp, RefreshRight, Notebook, OfficeBuilding, ChatLineSquare, ChatDotRound, Message, Calendar, DataLine, Compass, Coin, Monitor, Document, Menu } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { logoutApi } from '@/api/auth'
import { getPublicNoticesApi, listCompaniesApi, searchJobsApi } from '@/api/job'
import { getCommunityUnreadApi } from '@/api/community'
import { subscribeNoticesUpdated } from '@/utils/visitor'
import type { CompanyVO, JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'
import BrandLogo from '@/components/BrandLogo.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import NoticeModal, { type NoticeItem } from '@/components/NoticeModal.vue'
import TreeHoleDrawer from '@/components/TreeHoleDrawer.vue'
import JobFeedbackModal from '@/components/JobFeedbackModal.vue'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()
const isScrolled = ref(false)
const showBackTop = ref(false)
const accountPopoverOpen = ref(false)
const mobileNavOpen = ref(false)
const siteFeedbackOpen = ref(false)
const isOffline = ref(typeof navigator !== 'undefined' ? !navigator.onLine : false)

function handleOnline() {
  isOffline.value = false
  ElMessage.success('网络已恢复连接')
}
function handleOffline() {
  isOffline.value = true
}

const noticeDrawerOpen = ref(false)
const treeHoleOpen = ref(false)
const notices = ref<NoticeItem[]>([])

const cmdOpen = ref(false)
const cmdQuery = ref('')
const cmdLoading = ref(false)
const cmdResults = ref<JobVO[]>([])
const cmdCompanyResults = ref<CompanyVO[]>([])
const cmdActiveIdx = ref(0)
const cmdInputRef = ref<HTMLInputElement | null>(null)
const cmdBodyRef = ref<HTMLElement | null>(null)
const RECENT_SEARCH_KEY = 'ji_cmd_recent_v1'
const recentSearches = ref<string[]>((() => {
  try {
    const raw = localStorage.getItem(RECENT_SEARCH_KEY)
    return raw ? (JSON.parse(raw) as string[]).slice(0, 6) : []
  } catch {
    return []
  }
})())
let cmdTimer: number | undefined

function saveRecentSearch(q: string) {
  const clean = q.trim()
  if (!clean) return
  const next = [clean, ...recentSearches.value.filter((x) => x !== clean)].slice(0, 6)
  recentSearches.value = next
  try {
    localStorage.setItem(RECENT_SEARCH_KEY, JSON.stringify(next))
  } catch {
    // ignore
  }
}

function clearRecentSearches() {
  recentSearches.value = []
  try {
    localStorage.removeItem(RECENT_SEARCH_KEY)
  } catch {
    // ignore
  }
}

// 动态滑动下划线 + 暖纸建筑级分组下拉菜单（含 160ms 悬停防误关缓冲）
const navRef = ref<HTMLElement | null>(null)
const openDropdownKey = ref<string | null>(null)
const communityUnread = ref(0)
const communityPendingFriends = ref(0)
let unreadTimer: number | undefined
let noticeRefreshTimer: number | undefined
let dropdownCloseTimer: number | undefined
let unsubNotices: (() => void) | undefined

interface NavSubItem {
  label: string
  desc: string
  to: string
  icon: any
  tag?: string
  badgeType?: 'commTotal' | 'commPending'
}

interface NavTopItem {
  key: string
  label: string
  to: string
  match: (p: string) => boolean
  showUnreadDot?: boolean
  menuHeading?: string
  menuFoot?: string
  children?: NavSubItem[]
}

const navItems: NavTopItem[] = [
  { key: 'home', label: '求职首页', to: '/explore', match: (p: string) => p === '/explore' },
  { key: 'jobs', label: '岗位聚合', to: '/jobs', match: (p: string) => p.startsWith('/jobs') },
  {
    key: 'intel',
    label: '企业情报',
    to: '/companies',
    match: (p: string) => p.startsWith('/companies') || p.startsWith('/interviews') || p === '/calendar',
    menuHeading: '企业库 · 真题 · 校招节点',
    menuFoot: '支持企业 AI 透视与 .ics 日历导出',
    children: [
      { label: '企业名录', desc: '12 大行业重点招聘单位与在招岗位抽屉', to: '/companies', icon: OfficeBuilding },
      { label: '面经真题库', desc: '笔面试高频真题、难度评级与避坑复盘', to: '/interviews', icon: ChatLineSquare },
      { label: '校招截止日历', desc: '网申 DDL 预警、宣讲双选与日历订阅', to: '/calendar', icon: Calendar }
    ]
  },
  {
    key: 'analysis',
    label: '就业分析',
    to: '/analysis',
    match: (p: string) => p === '/analysis' || p === '/map' || p === '/offers',
    menuHeading: '多维市场数据与薪酬决策',
    menuFoot: '全库核验样本实时聚合计算',
    children: [
      { label: '就业趋势看板', desc: '城市薪酬对比、行业结构与技能热词', to: '/analysis', icon: DataLine },
      { label: '全国热力地图', desc: '高德路网省市下钻与同城岗位雷达', to: '/map', icon: Compass },
      { label: 'Offer 薪酬对比', desc: '税后年包、生活成本与净结余算账', to: '/offers', icon: Coin },
      { label: '全屏态势大屏', desc: '独立一屏可视化监控与安全遥测终端', to: '/screen', icon: Monitor, tag: 'FULL' }
    ]
  },
  {
    key: 'community',
    label: '职析社区',
    to: '/community',
    match: (p: string) => p.startsWith('/community'),
    showUnreadDot: true,
    menuHeading: '求职交流 · 私信 · 同学圈',
    menuFoot: '支持截图粘贴、岗位/Offer/面经卡片互转',
    children: [
      { label: '动态广场', desc: '晒 Offer、转面经、岗位推荐与求职互助', to: '/community', icon: ChatDotRound },
      { label: '消息与通讯录', desc: '一体化好友私聊、申请审批与搜同学', to: '/community/chat', icon: Message, badgeType: 'commTotal' }
    ]
  },
  {
    key: 'ai',
    label: 'AI 工作台',
    to: '/ai',
    match: (p: string) => p === '/ai' || p === '/resume',
    menuHeading: '真实数据库 RAG 与简历精修',
    menuFoot: '零幻觉岗位引用与四维契合度诊断',
    children: [
      { label: 'AI 校招助手', desc: '岗位检索、企业对比、模拟面试与规划', to: '/ai', icon: MagicStick },
      { label: '简历诊断工坊', desc: '多版本简历管理与目标 JD 技能缺口分析', to: '/resume', icon: Document }
    ]
  }
]

async function fetchCommunityUnread() {
  if (!authStore.isAuthenticated) {
    communityUnread.value = 0
    communityPendingFriends.value = 0
    return
  }
  try {
    const res = await getCommunityUnreadApi()
    communityUnread.value = res.unreadMessages || 0
    communityPendingFriends.value = res.pendingFriends || 0
  } catch {
    // 后端未重启时静默忽略
  }
}
const indicatorStyle = ref<{ transform: string; width: string; opacity: number }>({
  transform: 'translateX(0px)',
  width: '0px',
  opacity: 0
})
const isHoveringNav = ref(false)
let navInitialized = false

function moveLineToEl(el: HTMLElement | null) {
  const nav = navRef.value
  if (!nav || !el) return
  const navRect = nav.getBoundingClientRect()
  const elRect = el.getBoundingClientRect()
  const padX = 12
  const left = elRect.left - navRect.left
  const lineLeft = left + padX
  const lineWidth = Math.max(20, elRect.width - padX * 2)

  indicatorStyle.value = {
    transform: `translateX(${lineLeft}px)`,
    width: `${lineWidth}px`,
    opacity: 1
  }
}

function getActiveNavEl(): HTMLElement | null {
  const nav = navRef.value
  if (!nav) return null
  return nav.querySelector<HTMLElement>('.nav-item.active')
}

function syncActiveIndicator() {
  nextTick(() => {
    const activeEl = getActiveNavEl()
    if (activeEl) {
      moveLineToEl(activeEl)
      navInitialized = true
    } else if (!navInitialized) {
      indicatorStyle.value = { ...indicatorStyle.value, opacity: 0 }
    }
  })
}

function onNavItemEnter(e: MouseEvent, itemKey?: string, hasChildren?: boolean) {
  window.clearTimeout(dropdownCloseTimer)
  isHoveringNav.value = true
  openDropdownKey.value = hasChildren && itemKey ? itemKey : null
  moveLineToEl(e.currentTarget as HTMLElement)
}

function keepDropdownOpen() {
  window.clearTimeout(dropdownCloseTimer)
}

function onNavLeave() {
  isHoveringNav.value = false
  dropdownCloseTimer = window.setTimeout(() => {
    openDropdownKey.value = null
  }, 160)
  syncActiveIndicator()
}

function handleDropdownNav(to: string) {
  window.clearTimeout(dropdownCloseTimer)
  openDropdownKey.value = null
  router.push(to)
}

watch(
  () => route.path,
  () => {
    if (!isHoveringNav.value) syncActiveIndicator()
    else nextTick(() => syncActiveIndicator())
  }
)

watch(
  () => authStore.isAuthenticated,
  (val) => {
    if (val) syncActiveIndicator()
  }
)

const consoleLabel = computed(() => {
  if (authStore.isAdmin) return '管理控制台'
  if (authStore.isPromoter) return '推广录入台'
  return '运营控制台'
})

const roleBadge = computed(() => {
  if (authStore.isSuperAdmin) return '超级管理员'
  if (authStore.isAdmin) return '系统管理员'
  if (authStore.isOperator) return '运营专员'
  if (authStore.isPromoter) return '校招推广员'
  return '校招求职者'
})

const roleGreeting = computed(() => {
  if (authStore.isSuperAdmin) return '全站最高权限 · 创世超级管理员'
  if (authStore.isAdmin) return '全站调度与 AI 权限中心'
  if (authStore.isOperator) return '内容审核与同步治理'
  if (authStore.isPromoter) return '职位采集与推荐专员'
  return '真实校招库与 AI 匹配已就绪'
})

const userInitial = computed(() => {
  return (authStore.user?.nickname || authStore.user?.username || 'J').slice(0, 1).toUpperCase()
})

const quickLinks = [
  { label: 'AI 校招 Agent 工作台', hint: '岗位 RAG 检索 · 简历匹配 · 企业对比 · 模拟面试', path: '/ai', tag: 'AI' },
  { label: '简历诊断工坊', hint: '多版本简历编辑 · 一键对比目标岗位技能缺口', path: '/resume', tag: 'RESUME' },
  { label: '全国岗位热力地图', hint: '高德真实路网 · 省市平滑下钻与城市气泡集群', path: '/map', tag: 'MAP' },
  { label: 'Offer 薪酬对比器', hint: '税后年包 · 城市房租生活成本 · 年净结余排行', path: '/offers', tag: 'CALC' },
  { label: '职析社区 · 消息与通讯录', hint: '晒 Offer · 面经互转 · 一体化私聊与搜同学', path: '/community/chat', tag: 'IM' },
  { label: '校招截止日历与宣讲会', hint: '网申 DDL 倒计时 · 宣讲双选 · .ics 导出手机日历', path: '/calendar', tag: 'DDL' },
  { label: '独立全屏态势大屏', hint: '一屏总览全国岗位密度、薪酬分位与安全遥测', path: '/screen', tag: 'SCREEN' },
  { label: '个人求职投递看板', hint: '五列拖拽状态流转 · 复盘笔记 · 订阅自动提醒', path: '/user', tag: 'BOARD' }
]

const filteredQuickLinks = computed(() => {
  const q = cmdQuery.value.trim().toLowerCase()
  if (!q) return quickLinks
  return quickLinks.filter((item) => `${item.label} ${item.hint} ${item.tag}`.toLowerCase().includes(q))
})

interface CmdSelectable {
  kind: 'job' | 'company' | 'action' | 'ask-ai'
  key: string
  run: () => void
}

const cmdFlatItems = computed<CmdSelectable[]>(() => {
  const q = cmdQuery.value.trim()
  if (!q) {
    return quickLinks.map((item) => ({
      kind: 'action',
      key: `act:${item.path}`,
      run: () => jumpTo(item.path)
    }))
  }
  const list: CmdSelectable[] = []
  for (const job of cmdResults.value) {
    list.push({
      kind: 'job',
      key: `job:${job.id}`,
      run: () => {
        saveRecentSearch(q)
        jumpTo(`/jobs/${job.id}`)
      }
    })
  }
  for (const comp of cmdCompanyResults.value) {
    list.push({
      kind: 'company',
      key: `comp:${comp.id}`,
      run: () => {
        saveRecentSearch(q)
        jumpTo(`/jobs?keyword=${encodeURIComponent(comp.name)}`)
      }
    })
  }
  for (const act of filteredQuickLinks.value.slice(0, 3)) {
    list.push({
      kind: 'action',
      key: `act:${act.path}`,
      run: () => jumpTo(act.path)
    })
  }
  list.push({
    kind: 'ask-ai',
    key: `ai:${q}`,
    run: () => {
      saveRecentSearch(q)
      jumpTo(`/ai?agent=JOB_RAG&autoSend=1&prompt=${encodeURIComponent(`请帮我检索并分析「${q}」相关的在招校招岗位、薪资水平与投递建议`)}`)
    }
  })
  return list
})

function isCmdKeyActive(key: string): boolean {
  return cmdFlatItems.value[cmdActiveIdx.value]?.key === key
}

function scrollActiveCmdIntoView() {
  nextTick(() => {
    const activeRow = cmdBodyRef.value?.querySelector<HTMLElement>('.cmd-row.active')
    activeRow?.scrollIntoView({ block: 'nearest' })
  })
}

function onCmdInputKeydown(e: KeyboardEvent) {
  const len = cmdFlatItems.value.length
  if (e.key === 'ArrowDown') {
    e.preventDefault()
    if (len > 0) {
      cmdActiveIdx.value = (cmdActiveIdx.value + 1) % len
      scrollActiveCmdIntoView()
    }
    return
  }
  if (e.key === 'ArrowUp') {
    e.preventDefault()
    if (len > 0) {
      cmdActiveIdx.value = (cmdActiveIdx.value - 1 + len) % len
      scrollActiveCmdIntoView()
    }
    return
  }
  if (e.key === 'Enter') {
    e.preventDefault()
    const hit = cmdFlatItems.value[cmdActiveIdx.value]
    if (hit) {
      hit.run()
    } else if (cmdQuery.value.trim()) {
      saveRecentSearch(cmdQuery.value.trim())
      jumpTo(`/jobs?keyword=${encodeURIComponent(cmdQuery.value.trim())}`)
    }
  }
}

watch(cmdOpen, (open) => {
  if (open) {
    cmdActiveIdx.value = 0
    nextTick(() => {
      cmdInputRef.value?.focus()
    })
  }
})

// 未登录首屏顶栏：纯文字城市遥控导航（无胶囊外框）+ 滑动底线 + 重播开场动画入口
const remoteCities = ['全国', '北京', '上海', '深圳', '杭州', '成都']
const activeRemoteCity = ref<string>('全国')
const isGuestLanding = computed(() => !authStore.isAuthenticated && route.path === '/')
// 全屏沉浸式工作台（锁定视口 100dvh，消除多余外层滚动条与冗余底栏）
const isImmersiveRoute = computed(
  () => route.path === '/ai' || route.path.startsWith('/community') || route.path === '/map'
)
// 鉴权页已有独立底部版权与条款栏，不再重复显示门户页脚
const hideFooter = computed(
  () => isImmersiveRoute.value || route.path === '/login' || route.path === '/register'
)

watch(
  isImmersiveRoute,
  (immersive) => {
    document.documentElement.classList.toggle('ji-no-scroll', immersive)
  },
  { immediate: true }
)
const remoteNavRef = ref<HTMLElement | null>(null)
const remoteLineStyle = ref<{ transform: string; width: string; opacity: number }>({
  transform: 'translateX(0px)',
  width: '0px',
  opacity: 0
})
const isHoveringRemote = ref(false)

function moveRemoteLineToEl(el: HTMLElement | null) {
  const nav = remoteNavRef.value
  if (!nav || !el) return
  const navRect = nav.getBoundingClientRect()
  const elRect = el.getBoundingClientRect()
  const padX = 10
  const left = elRect.left - navRect.left + padX
  const width = Math.max(16, elRect.width - padX * 2)
  remoteLineStyle.value = {
    transform: `translateX(${left}px)`,
    width: `${width}px`,
    opacity: 1
  }
}

function syncRemoteIndicator() {
  nextTick(() => {
    const nav = remoteNavRef.value
    if (!nav) return
    const activeEl = nav.querySelector<HTMLElement>('.nav-item.active')
    if (activeEl) {
      moveRemoteLineToEl(activeEl)
    } else {
      remoteLineStyle.value = { ...remoteLineStyle.value, opacity: 0 }
    }
  })
}

function onRemoteItemEnter(e: MouseEvent) {
  isHoveringRemote.value = true
  moveRemoteLineToEl(e.currentTarget as HTMLElement)
}

function onRemoteLeave() {
  isHoveringRemote.value = false
  syncRemoteIndicator()
}

function selectRemoteCity(city: string) {
  activeRemoteCity.value = city
  syncRemoteIndicator()
  window.dispatchEvent(new CustomEvent('ji-hero-city-select', { detail: { city } }))
}

function replaySplashIntro() {
  window.dispatchEvent(new Event('ji-replay-splash'))
}

function handleHeroCitySync(e: Event) {
  const custom = e as CustomEvent<{ city?: string }>
  const city = custom.detail?.city
  if (!city) return
  if (city === '全国') {
    activeRemoteCity.value = '全国'
    if (!isHoveringRemote.value) syncRemoteIndicator()
    return
  }
  const matched = remoteCities.find((c) => c !== '全国' && city.includes(c))
  activeRemoteCity.value = matched || ''
  if (!isHoveringRemote.value) syncRemoteIndicator()
}

watch(isGuestLanding, (val) => {
  if (val) syncRemoteIndicator()
})

async function fetchNotices(force = false) {
  try {
    notices.value = await getPublicNoticesApi(force)
  } catch {
    if (!notices.value.length) notices.value = []
  }
}

function openNoticeDrawer() {
  noticeDrawerOpen.value = true
  fetchNotices(true)
}

function openCmdPalette() {
  if (!authStore.isAuthenticated) {
    ElMessage.info('请先登录后使用全库快速检索功能')
    router.push({ path: '/login', query: { redirect: '/jobs' } })
    return
  }
  cmdOpen.value = true
}

let scrollRafId = 0

function handleScroll() {
  if (scrollRafId) return
  scrollRafId = window.requestAnimationFrame(() => {
    scrollRafId = 0
    const y = window.scrollY
    const scrolled = y > 8
    if (isScrolled.value !== scrolled) {
      isScrolled.value = scrolled
    }
    const backTop = y > 420
    if (showBackTop.value !== backTop) {
      showBackTop.value = backTop
    }
  })
}

function scrollToTop() {
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function handleVisibilityChange() {
  if (!document.hidden) {
    fetchCommunityUnread()
    fetchNotices(true)
  }
}

function handleKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && openDropdownKey.value) {
    openDropdownKey.value = null
    return
  }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    if (!authStore.isAuthenticated) {
      openCmdPalette()
      return
    }
    cmdOpen.value = !cmdOpen.value
    cmdActiveIdx.value = 0
  }
}

watch(cmdQuery, (val) => {
  window.clearTimeout(cmdTimer)
  cmdActiveIdx.value = 0
  const q = val.trim()
  if (!q || !authStore.isAuthenticated) {
    cmdResults.value = []
    cmdCompanyResults.value = []
    return
  }
  cmdTimer = window.setTimeout(async () => {
    cmdLoading.value = true
    try {
      const [jobRes, compRes] = await Promise.all([
        searchJobsApi({ keyword: q, page: 1, size: 5 }),
        listCompaniesApi({ keyword: q, page: 1, size: 3 })
      ])
      cmdResults.value = jobRes.records || []
      cmdCompanyResults.value = compRes.records || []
    } catch {
      cmdResults.value = []
      cmdCompanyResults.value = []
    } finally {
      cmdLoading.value = false
    }
  }, 200)
})

function jumpTo(path: string) {
  cmdOpen.value = false
  accountPopoverOpen.value = false
  noticeDrawerOpen.value = false
  mobileNavOpen.value = false
  cmdQuery.value = ''
  router.push(path)
}

onMounted(() => {
  handleScroll()
  fetchNotices(true)
  fetchCommunityUnread()
  unsubNotices = subscribeNoticesUpdated(() => fetchNotices(true))
  unreadTimer = window.setInterval(() => {
    if (!document.hidden) fetchCommunityUnread()
  }, 15000)
  noticeRefreshTimer = window.setInterval(() => {
    if (!document.hidden) fetchNotices(true)
  }, 60000)
  syncActiveIndicator()
  syncRemoteIndicator()
  window.addEventListener('scroll', handleScroll, { passive: true })
  window.addEventListener('keydown', handleKeydown)
  window.addEventListener('resize', syncActiveIndicator, { passive: true })
  window.addEventListener('resize', syncRemoteIndicator, { passive: true })
  window.addEventListener('ji-hero-city-sync', handleHeroCitySync)
  window.addEventListener('ji-community-unread-refresh', fetchCommunityUnread)
  window.addEventListener('online', handleOnline)
  window.addEventListener('offline', handleOffline)
  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onUnmounted(() => {
  if (unreadTimer) window.clearInterval(unreadTimer)
  if (noticeRefreshTimer) window.clearInterval(noticeRefreshTimer)
  if (scrollRafId) window.cancelAnimationFrame(scrollRafId)
  unsubNotices?.()
  window.clearTimeout(dropdownCloseTimer)
  document.documentElement.classList.remove('ji-no-scroll')
  window.removeEventListener('scroll', handleScroll)
  window.removeEventListener('keydown', handleKeydown)
  window.removeEventListener('resize', syncActiveIndicator)
  window.removeEventListener('resize', syncRemoteIndicator)
  window.removeEventListener('ji-hero-city-sync', handleHeroCitySync)
  window.removeEventListener('ji-community-unread-refresh', fetchCommunityUnread)
  window.removeEventListener('online', handleOnline)
  window.removeEventListener('offline', handleOffline)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})

async function handleLogout() {
  accountPopoverOpen.value = false
  try {
    await logoutApi()
  } catch {
    // ignore
  } finally {
    authStore.clearAuth()
    ElMessage.success('已安全退出登录')
    router.push('/')
  }
}
</script>

<template>
  <div class="portal-layout" :class="{ immersive: isImmersiveRoute }">
    <div v-if="isOffline" class="offline-banner" role="alert">
      当前网络连接已断开，部分云端数据暂无法加载，恢复联网后将自动恢复正常。
    </div>
    <header class="portal-header" :class="{ scrolled: isScrolled }">
      <div class="header-grid">
        <!-- 左区：干净品牌标识 -->
        <div class="header-left">
          <router-link :to="authStore.isAuthenticated ? '/explore' : '/'" class="brand">
            <BrandLogo :size="26" :show-badge="false" />
            <span class="brand-name">JobInsight</span>
            <span class="brand-sep" aria-hidden="true" />
            <span class="brand-cn">职析</span>
          </router-link>
        </div>

        <!-- 中区：六大清晰职能支柱 + 纯净滑动底线 + 暖纸建筑级分组下拉菜单 -->
        <nav
          v-if="authStore.isAuthenticated"
          ref="navRef"
          class="nav-links"
          aria-label="主导航"
          @mouseleave="onNavLeave"
        >
          <div
            v-for="item in navItems"
            :key="item.key"
            class="nav-item-wrap"
            @mouseenter="onNavItemEnter($event, item.key, Boolean(item.children?.length))"
          >
            <router-link
              :to="item.to"
              class="nav-item"
              :class="{ active: item.match(route.path) }"
              @click="openDropdownKey = null"
            >
              <span>{{ item.label }}</span>
              <el-icon v-if="item.children?.length" class="nav-caret" :class="{ open: openDropdownKey === item.key }">
                <ArrowDown />
              </el-icon>
              <i
                v-if="item.showUnreadDot && (communityUnread + communityPendingFriends) > 0"
                class="nav-unread-dot"
                aria-label="有未读消息"
              />
            </router-link>

            <Transition name="ji-nav-drop">
              <div
                v-if="item.children?.length && openDropdownKey === item.key"
                class="nav-popover-menu"
                role="menu"
                @mouseenter="keepDropdownOpen"
              >
                <div v-if="item.menuHeading" class="npm-head">
                  <span>{{ item.menuHeading }}</span>
                </div>

                <div class="npm-list">
                  <button
                    v-for="sub in item.children"
                    :key="sub.to"
                    type="button"
                    class="nmp-item"
                    :class="{ active: route.path === sub.to || (sub.to === '/community/chat' && route.path.startsWith('/community/chat')) }"
                    role="menuitem"
                    @click="handleDropdownNav(sub.to)"
                  >
                    <span class="nmp-ico">
                      <el-icon><component :is="sub.icon" /></el-icon>
                    </span>
                    <div class="nmp-text">
                      <strong>
                        <span>{{ sub.label }}</span>
                        <em
                          v-if="sub.badgeType === 'commTotal' && (communityUnread + communityPendingFriends) > 0"
                          class="nmp-count"
                        >
                          {{ communityUnread + communityPendingFriends }}
                        </em>
                        <em v-if="sub.tag" class="nmp-tag">{{ sub.tag }}</em>
                      </strong>
                      <small>{{ sub.desc }}</small>
                    </div>
                  </button>
                </div>

                <div v-if="item.menuFoot" class="npm-foot">
                  <span>{{ item.menuFoot }}</span>
                </div>
              </div>
            </Transition>
          </div>
          <span class="nav-sliding-line" :style="indicatorStyle" aria-hidden="true" />
        </nav>

        <!-- 未登录首屏：右靠齐纯文字城市遥控条 + 滑动底线 + 重播开场（无胶囊外框） -->
        <nav
          v-else-if="isGuestLanding"
          ref="remoteNavRef"
          class="nav-links guest-nav-right"
          aria-label="首页地图城市快速切换"
          @mouseleave="onRemoteLeave"
        >
          <button
            v-for="city in remoteCities"
            :key="city"
            type="button"
            class="nav-item nav-item-btn"
            :class="{ active: activeRemoteCity === city }"
            @mouseenter="onRemoteItemEnter"
            @click="selectRemoteCity(city)"
          >
            {{ city }}
          </button>
          <span class="nav-sliding-line" :style="remoteLineStyle" aria-hidden="true" />
          <span class="guest-nav-sep" aria-hidden="true" />
          <button
            type="button"
            class="guest-replay-link"
            title="重播全屏极光开场动画"
            @click="replaySplashIntro"
          >
            <el-icon class="grd-replay-ico"><RefreshRight /></el-icon>
            <span>重播开场</span>
          </button>
        </nav>

        <!-- 未登录非首页（登录/注册页）：右靠齐纯文字返回与重播 -->
        <nav
          v-else-if="!authStore.isAuthenticated"
          class="nav-links guest-nav-right"
          aria-label="快捷入口"
        >
          <router-link to="/" class="nav-item">返回首页</router-link>
          <span class="guest-nav-sep" aria-hidden="true" />
          <button
            type="button"
            class="guest-replay-link"
            title="重播全屏极光开场动画"
            @click="replaySplashIntro"
          >
            <el-icon class="grd-replay-ico"><RefreshRight /></el-icon>
            <span>重播开场</span>
          </button>
        </nav>

        <!-- 右区：平衡的工具栏（搜索 + 公告铃铛 + 控制台 + 无边框账号菜单） -->
        <div class="header-actions">
          <button
            v-if="authStore.isAuthenticated"
            type="button"
            class="icon-action-btn mobile-menu-btn"
            title="展开导航菜单"
            aria-label="展开导航菜单"
            @click="mobileNavOpen = true"
          >
            <el-icon><Menu /></el-icon>
          </button>

          <button v-if="authStore.isAuthenticated" type="button" class="cmd-trigger" @click="openCmdPalette">
            <el-icon class="cmd-ico"><Search /></el-icon>
            <span class="cmd-label">搜索岗位</span>
            <kbd>⌘K</kbd>
          </button>

          <button
            type="button"
            class="icon-action-btn"
            title="每日一句 · 深夜树洞"
            aria-label="打开每日一句与深夜树洞"
            @click="treeHoleOpen = true"
          >
            <el-icon><Notebook /></el-icon>
          </button>

          <button
            type="button"
            class="icon-action-btn"
            title="平台公告与校招提醒"
            aria-label="查看平台公告"
            @click="openNoticeDrawer"
          >
            <el-icon><Bell /></el-icon>
            <i v-if="notices.length" class="notice-dot" />
          </button>

          <template v-if="authStore.isAuthenticated">
            <button v-if="authStore.canAccessConsole" type="button" class="console-link" @click="router.push('/admin')">
              {{ consoleLabel }}
            </button>

            <el-popover
              v-model:visible="accountPopoverOpen"
              trigger="click"
              :width="292"
              placement="bottom-end"
              :show-arrow="false"
              popper-class="ji-account-popover"
            >
              <template #reference>
                <button type="button" class="account-trigger">
                  <UserAvatar :avatar="authStore.user?.avatar" :name="userInitial" :size="26" />
                  <span class="account-name">{{ authStore.user?.nickname || authStore.user?.username || '我的账号' }}</span>
                  <el-icon class="acc-caret"><ArrowDown /></el-icon>
                </button>
              </template>

              <div class="pop-card">
                <div class="pop-head">
                  <UserAvatar :avatar="authStore.user?.avatar" :name="userInitial" :size="40" />
                  <div class="pop-meta">
                    <div class="pop-name">{{ authStore.user?.nickname || authStore.user?.username }}</div>
                    <div class="pop-sub">{{ roleGreeting }}</div>
                    <span class="pop-badge">{{ roleBadge }}</span>
                  </div>
                </div>

                <div class="pop-list">
                  <button type="button" class="pop-item" @click="jumpTo('/user')">
                    <el-icon><Document /></el-icon>
                    <span>个人求职工作台</span>
                  </button>
                  <button type="button" class="pop-item" @click="jumpTo('/user?tab=settings')">
                    <el-icon><User /></el-icon>
                    <span>个人资料与账号设置</span>
                  </button>
                  <button type="button" class="pop-item" @click="accountPopoverOpen = false; openNoticeDrawer()">
                    <el-icon><Bell /></el-icon>
                    <span>平台公告 ({{ notices.length }})</span>
                  </button>
                  <button v-if="authStore.canAccessConsole" type="button" class="pop-item" @click="jumpTo('/admin')">
                    <el-icon><Setting /></el-icon>
                    <span>进入{{ consoleLabel }}</span>
                  </button>
                  <button type="button" class="pop-item" @click="jumpTo('/ai')">
                    <el-icon><MagicStick /></el-icon>
                    <span>AI 校招 Agent 助手</span>
                  </button>
                </div>

                <div class="pop-foot">
                  <button type="button" class="pop-item danger" @click="handleLogout">
                    <el-icon><SwitchButton /></el-icon>
                    <span>退出登录</span>
                  </button>
                </div>
              </div>
            </el-popover>
          </template>
          <template v-else>
            <button type="button" class="ghost-btn" @click="router.push('/login')">登录</button>
            <button type="button" class="solid-btn" @click="router.push('/register')">免费注册</button>
          </template>
        </div>
      </div>
    </header>

    <!-- 全局平台公告弹窗（任意页面均可打开，支持换行与【小标题】自动排版） -->
    <NoticeModal v-model="noticeDrawerOpen" :notices="notices" />

    <!-- 每日一句 · 深夜树洞便签墙抽屉 -->
    <TreeHoleDrawer v-model="treeHoleOpen" />

    <!-- 平台意见反馈弹窗 -->
    <JobFeedbackModal v-model="siteFeedbackOpen" />

    <!-- 移动端侧滑主导航抽屉（<900px 启用） -->
    <el-drawer
      v-model="mobileNavOpen"
      direction="rtl"
      size="280px"
      :with-header="true"
      title="JobInsight · 导航菜单"
    >
      <div class="mobile-nav-list">
        <button type="button" class="mn-item" @click="jumpTo('/explore')">求职首页</button>
        <button type="button" class="mn-item" @click="jumpTo('/jobs')">岗位聚合</button>
        <button type="button" class="mn-item" @click="jumpTo('/companies')">企业名录</button>
        <button type="button" class="mn-item" @click="jumpTo('/interviews')">面经情报</button>
        <button type="button" class="mn-item" @click="jumpTo('/community')">职析社区 · 广场</button>
        <button type="button" class="mn-item" @click="jumpTo('/community/chat')">社区私聊与好友</button>
        <button type="button" class="mn-item" @click="jumpTo('/calendar')">截止日历与宣讲</button>
        <button type="button" class="mn-item" @click="jumpTo('/analysis')">就业数据分析</button>
        <button type="button" class="mn-item" @click="jumpTo('/map')">全国热力地图</button>
        <button type="button" class="mn-item" @click="jumpTo('/offers')">Offer 薪酬对比</button>
        <button type="button" class="mn-item" @click="jumpTo('/ai')">AI 校招助手</button>
        <button type="button" class="mn-item" @click="jumpTo('/resume')">简历工坊诊断</button>
        <div class="mn-divider" />
        <button type="button" class="mn-item" @click="jumpTo('/user')">个人求职工作台</button>
        <button type="button" class="mn-item" @click="jumpTo('/user?tab=settings')">个人资料与账号设置</button>
        <button v-if="authStore.canAccessConsole" type="button" class="mn-item accent" @click="jumpTo('/admin')">
          进入{{ consoleLabel }}
        </button>
        <button type="button" class="mn-item" @click="mobileNavOpen = false; siteFeedbackOpen = true">
          意见反馈 / 纠错
        </button>
      </div>
    </el-drawer>

    <el-dialog v-model="cmdOpen" width="660px" :show-close="false" class="cmd-dialog" align-center>
      <div class="cmd-shell">
        <div class="cmd-input-row">
          <el-icon class="cmd-icon"><Search /></el-icon>
          <input
            ref="cmdInputRef"
            v-model="cmdQuery"
            type="text"
            class="cmd-input"
            placeholder="搜岗位、搜名企、跳功能或直接向 AI 提问..."
            autofocus
            @keydown="onCmdInputKeydown"
          />
          <kbd class="cmd-esc" @click="cmdOpen = false">ESC</kbd>
        </div>

        <div ref="cmdBodyRef" class="cmd-body">
          <template v-if="cmdQuery.trim()">
            <template v-if="cmdResults.length">
              <div class="cmd-section-title">匹配在招岗位 {{ cmdLoading ? '· 检索中...' : '' }}</div>
              <button
                v-for="job in cmdResults"
                :key="`job:${job.id}`"
                type="button"
                class="cmd-row"
                :class="{ active: isCmdKeyActive(`job:${job.id}`) }"
                @click="saveRecentSearch(cmdQuery); jumpTo(`/jobs/${job.id}`)"
              >
                <div style="min-width: 0">
                  <strong>{{ job.title }}</strong>
                  <small>{{ job.companyName }} · {{ job.city || '全国' }} · {{ job.recruitBatch || '校招' }}</small>
                </div>
                <span class="cmd-salary">{{ job.salaryRaw || '面议' }}</span>
              </button>
            </template>

            <template v-if="cmdCompanyResults.length">
              <div class="cmd-section-title">匹配招聘企业</div>
              <button
                v-for="comp in cmdCompanyResults"
                :key="`comp:${comp.id}`"
                type="button"
                class="cmd-row"
                :class="{ active: isCmdKeyActive(`comp:${comp.id}`) }"
                @click="saveRecentSearch(cmdQuery); jumpTo(`/jobs?keyword=${encodeURIComponent(comp.name)}`)"
              >
                <div style="min-width: 0">
                  <strong>{{ comp.name }}</strong>
                  <small>{{ comp.companyType || '招聘单位' }} · {{ comp.industry || '综合行业' }} · {{ comp.city || '全国' }}</small>
                </div>
                <span class="cmd-tag-chip">{{ comp.activeJobCount }} 岗在招</span>
              </button>
            </template>

            <template v-if="filteredQuickLinks.length">
              <div class="cmd-section-title">功能直达</div>
              <button
                v-for="act in filteredQuickLinks.slice(0, 3)"
                :key="`act:${act.path}`"
                type="button"
                class="cmd-row"
                :class="{ active: isCmdKeyActive(`act:${act.path}`) }"
                @click="jumpTo(act.path)"
              >
                <div>
                  <strong>{{ act.label }}</strong>
                  <small>{{ act.hint }}</small>
                </div>
                <span class="cmd-tag-chip muted">{{ act.tag }}</span>
              </button>
            </template>

            <div class="cmd-section-title">AI 智能联动</div>
            <button
              type="button"
              class="cmd-row ai-row"
              :class="{ active: isCmdKeyActive(`ai:${cmdQuery.trim()}`) }"
              @click="saveRecentSearch(cmdQuery); jumpTo(`/ai?agent=JOB_RAG&autoSend=1&prompt=${encodeURIComponent(`请帮我检索并分析「${cmdQuery.trim()}」相关的在招校招岗位、薪资水平与投递建议`)}`)"
            >
              <div>
                <strong>让 AI 校招助手深度分析「{{ cmdQuery.trim() }}」</strong>
                <small>自动调用真实岗位库 RAG 与薪酬对比工具生成结构化建议</small>
              </div>
              <span class="cmd-salary">AI 检索 →</span>
            </button>

            <div v-if="!cmdLoading && !cmdResults.length && !cmdCompanyResults.length" class="cmd-empty">
              未找到直接匹配条目，按回车可在岗位全库搜索「{{ cmdQuery }}」或点击上方交由 AI 分析
            </div>
          </template>

          <template v-else>
            <div v-if="recentSearches.length" class="cmd-recent-block">
              <div class="cmd-section-head">
                <span class="cmd-section-title">最近检索</span>
                <button type="button" class="cmd-clear-btn" @click="clearRecentSearches">清空</button>
              </div>
              <div class="cmd-recent-chips">
                <button
                  v-for="r in recentSearches"
                  :key="r"
                  type="button"
                  class="cmd-recent-chip"
                  @click="cmdQuery = r"
                >
                  {{ r }}
                </button>
              </div>
            </div>

            <div class="cmd-section-title">全局工作台快捷直达</div>
            <button
              v-for="item in quickLinks"
              :key="item.path"
              type="button"
              class="cmd-row"
              :class="{ active: isCmdKeyActive(`act:${item.path}`) }"
              @click="jumpTo(item.path)"
            >
              <div>
                <strong>{{ item.label }}</strong>
                <small>{{ item.hint }}</small>
              </div>
              <span class="cmd-tag-chip muted">{{ item.tag }}</span>
            </button>
          </template>
        </div>

        <div class="cmd-foot">
          <span><kbd>↑</kbd> <kbd>↓</kbd> 选择</span>
          <span><kbd>↵</kbd> 打开</span>
          <span><kbd>ESC</kbd> 关闭</span>
        </div>
      </div>
    </el-dialog>

    <main class="portal-main">
      <router-view v-slot="{ Component }">
        <component :is="Component" :key="route.fullPath" />
      </router-view>
    </main>

    <!-- 极简建筑风返回顶部按钮（避开沉浸式工作台与右下角音乐条） -->
    <Transition name="ji-fab">
      <button
        v-if="showBackTop && !isImmersiveRoute"
        type="button"
        class="back-top-btn"
        title="返回顶部"
        aria-label="返回顶部"
        @click="scrollToTop"
      >
        <el-icon><ArrowUp /></el-icon>
      </button>
    </Transition>

    <!-- 极简轻量单行页脚（沉浸式工作台与鉴权页隐藏页脚，消除多余外层滚动条） -->
    <footer v-if="!hideFooter" class="portal-footer">
      <div class="footer-bar">
        <div class="fb-left">
          <router-link :to="authStore.isAuthenticated ? '/explore' : '/'" class="fb-brand">
            <BrandLogo :size="18" :show-badge="false" />
            <strong>JobInsight</strong>
          </router-link>
          <span class="fb-sep" />
          <nav class="fb-inline-links" aria-label="页脚链接">
            <router-link to="/jobs">岗位</router-link>
            <router-link to="/companies">企业</router-link>
            <router-link to="/interviews">面经</router-link>
            <router-link to="/map">地图</router-link>
            <router-link to="/offers">Offer 对比</router-link>
            <router-link to="/resume">简历工坊</router-link>
            <router-link to="/ai">AI 助手</router-link>
            <button type="button" class="fb-treehole-link" @click="treeHoleOpen = true">深夜树洞</button>
            <button v-if="authStore.isAuthenticated" type="button" class="fb-treehole-link" @click="siteFeedbackOpen = true">意见反馈</button>
          </nav>
        </div>

        <div class="fb-right">
          <a href="https://github.com/Mental-6184/JobInsight" target="_blank" rel="noopener noreferrer" class="fb-gh">
            <svg viewBox="0 0 16 16" width="14" height="14" fill="currentColor" aria-hidden="true">
              <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0016 8c0-4.42-3.58-8-8-8z"/>
            </svg>
            <span>GitHub</span>
          </a>
          <span class="fb-copy">© 2026 JobInsight</span>
        </div>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.portal-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
}
.portal-layout.immersive {
  height: 100vh;
  height: 100dvh;
  overflow: hidden;
}
.portal-layout.immersive .portal-main {
  flex: 1;
  min-height: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.portal-layout.immersive .portal-main > * {
  flex: 1;
  min-height: 0;
}
.portal-header {
  position: sticky;
  top: 0;
  z-index: 200;
  background: rgba(250, 249, 245, 0.9);
  backdrop-filter: blur(16px) saturate(140%);
  -webkit-backdrop-filter: blur(16px) saturate(140%);
  border-bottom: 1px solid rgba(20, 20, 19, 0.08);
  transition: background-color 0.2s ease, border-color 0.2s ease, box-shadow 0.24s ease;
}
.portal-header.scrolled {
  background: rgba(250, 249, 245, 0.96);
  border-bottom-color: rgba(20, 20, 19, 0.11);
  box-shadow: 0 6px 20px -14px rgba(20, 20, 19, 0.14);
}
.header-grid {
  width: 100%;
  max-width: 1500px;
  margin: 0 auto;
  height: 64px;
  padding: 0 36px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
}
.header-left {
  display: flex;
  align-items: center;
  flex-shrink: 0;
}
.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  white-space: nowrap;
  flex-shrink: 0;
}
.brand-name {
  font-family: var(--ji-font-serif);
  font-size: 17px;
  font-weight: 600;
  color: var(--ji-ink);
  letter-spacing: -0.02em;
}
.brand-sep {
  width: 1px;
  height: 14px;
  background: rgba(20, 20, 19, 0.18);
}
.brand-cn {
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  letter-spacing: 0.02em;
}

.nav-links {
  position: relative;
  height: 64px;
  display: flex;
  align-items: stretch;
  justify-content: center;
  gap: 12px;
  flex: 1;
  min-width: 0;
}
.nav-sliding-line {
  position: absolute;
  left: 0;
  bottom: 0;
  height: 2px;
  border-radius: 1px 1px 0 0;
  background: var(--ji-ink);
  pointer-events: none;
  z-index: 2;
  transition:
    transform 0.3s cubic-bezier(0.22, 1, 0.36, 1),
    width 0.3s cubic-bezier(0.22, 1, 0.36, 1),
    opacity 0.18s ease;
  will-change: transform, width, opacity;
}
.nav-item {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  padding: 0 12px;
  font-size: 14px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  white-space: nowrap;
  flex-shrink: 0;
  transition: color 0.18s ease;
}
.nav-item:hover {
  color: var(--ji-ink);
}
.nav-item.active {
  color: var(--ji-ink);
  font-weight: 600;
}
.nav-item-wrap {
  position: relative;
  display: inline-flex;
  align-items: stretch;
}
.nav-caret {
  margin-left: 4px;
  font-size: 11px;
  color: var(--ji-text-tertiary);
  transition: transform 0.2s ease;
}
.nav-caret.open {
  transform: rotate(180deg);
}
.nav-unread-dot {
  position: absolute;
  top: 17px;
  right: 3px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #c96442;
  box-shadow: 0 0 0 2px #faf9f5;
}
.nav-popover-menu {
  position: absolute;
  top: 62px;
  left: 50%;
  transform: translateX(-50%);
  width: 348px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.13);
  box-shadow: 0 18px 42px -16px rgba(20, 20, 19, 0.18), 0 2px 6px rgba(20, 20, 19, 0.04);
  overflow: hidden;
  z-index: 260;
}
/* 透明安全桥接区 */
.nav-popover-menu::before {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  top: -12px;
  height: 12px;
}
.npm-head {
  padding: 11px 16px 9px;
  background: #FAF9F5;
  border-bottom: 1px solid rgba(20, 20, 19, 0.07);
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.05em;
  color: var(--ji-text-tertiary);
}
.npm-list {
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.npm-foot {
  padding: 9px 16px;
  background: #FAF9F5;
  border-top: 1px solid rgba(20, 20, 19, 0.07);
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.nmp-item {
  width: 100%;
  padding: 10px 11px;
  border: 1px solid transparent;
  border-radius: 7px;
  background: transparent;
  display: flex;
  align-items: flex-start;
  gap: 12px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease;
}
.nmp-item:hover,
.nmp-item.active {
  background: #FAF8F3;
  border-color: rgba(20, 20, 19, 0.08);
}
.nmp-ico {
  width: 34px;
  height: 34px;
  border-radius: 6px;
  background: #FAF9F5;
  border: 1px solid rgba(20, 20, 19, 0.1);
  color: var(--ji-ink);
  font-size: 15px;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease, border-color 0.16s ease;
}
.nmp-item:hover .nmp-ico,
.nmp-item.active .nmp-ico {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}
.nmp-text {
  min-width: 0;
  flex: 1;
}
.nmp-text strong {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ji-ink);
  line-height: 1.35;
}
.nmp-text small {
  display: block;
  margin-top: 3px;
  font-size: 12px;
  line-height: 1.45;
  color: var(--ji-text-secondary);
}
.nmp-count {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-variant-numeric: tabular-nums;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 4px;
  background: var(--ji-accent);
  color: #fff;
  font-size: 11.5px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.nmp-tag {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 4px;
  background: #F2F0EA;
  color: var(--ji-text-secondary);
}
.ji-nav-drop-enter-active {
  transition: opacity 0.16s ease, transform 0.2s cubic-bezier(0.22, 1, 0.36, 1);
}
.ji-nav-drop-leave-active {
  transition: opacity 0.12s ease, transform 0.14s ease;
}
.ji-nav-drop-enter-from,
.ji-nav-drop-leave-to {
  opacity: 0;
  transform: translateX(-50%) translateY(-6px) scale(0.97);
}
.nav-item.muted-nav {
  color: var(--ji-text-tertiary);
}

/* 未登录顶栏：纯文字右靠齐导航（复用滑动底线，无外框胶囊） */
.guest-nav-right {
  justify-content: flex-end;
  align-items: stretch;
  gap: 2px;
  padding-right: 6px;
}
.nav-item-btn {
  border: 0;
  background: transparent;
  font-family: inherit;
  cursor: pointer;
}
.guest-nav-sep {
  align-self: center;
  width: 1px;
  height: 14px;
  margin: 0 8px 0 6px;
  background: rgba(20, 20, 19, 0.14);
  flex-shrink: 0;
}
.guest-replay-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 0 10px;
  border: 0;
  background: transparent;
  font-family: inherit;
  font-size: 14px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
  transition: color 0.18s ease;
}
.guest-replay-link:hover {
  color: #c96442;
}
.grd-replay-ico {
  font-size: 14px;
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1);
}
.guest-replay-link:hover .grd-replay-ico {
  transform: rotate(180deg);
}

.header-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  flex-shrink: 0;
}
.cmd-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 36px;
  padding: 0 9px 0 12px;
  border-radius: 6px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: #ffffff;
  color: var(--ji-text-secondary);
  font-size: 13.5px;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
  transition: border-color 0.15s ease, color 0.15s ease, background-color 0.15s ease, transform 0.12s var(--ji-ease-out), box-shadow 0.15s ease;
}
.cmd-trigger:hover {
  border-color: rgba(20, 20, 19, 0.28);
  color: var(--ji-ink);
  box-shadow: 0 2px 8px -4px rgba(20, 20, 19, 0.1);
}
.cmd-trigger:active,
.icon-action-btn:active,
.ghost-btn:active,
.solid-btn:active,
.account-trigger:active {
  transform: scale(0.97);
}
.cmd-ico {
  font-size: 14px;
}
.cmd-label {
  padding-right: 6px;
}
.cmd-trigger kbd {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
}

.icon-action-btn {
  position: relative;
  width: 36px;
  height: 36px;
  border-radius: 6px;
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 17px;
  cursor: pointer;
  flex-shrink: 0;
  transition: background-color 0.15s ease, color 0.15s ease;
}
.icon-action-btn:hover {
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}
.notice-dot {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #c96442;
  box-shadow: 0 0 0 1.5px #faf9f5;
}

.console-link {
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 13.5px;
  font-weight: 500;
  height: 36px;
  padding: 0 10px;
  border-radius: 6px;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}
.console-link:hover {
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}

.ghost-btn {
  height: 36px;
  padding: 0 15px;
  border-radius: 6px;
  border: 1px solid rgba(20, 20, 19, 0.16);
  background: transparent;
  color: var(--ji-ink);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}
.ghost-btn:hover {
  background: var(--ji-surface-soft);
}
.solid-btn {
  height: 36px;
  padding: 0 16px;
  border-radius: 6px;
  border: 0;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}
.solid-btn:hover {
  background: #2f2f2c;
}

.account-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 36px;
  padding: 0 10px 0 6px;
  border-radius: 6px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--ji-ink);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}
.account-trigger:hover {
  background: var(--ji-surface-soft);
  border-color: var(--ji-border);
}
.account-name {
  max-width: 112px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.acc-caret {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}

/* Popover */
.pop-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.pop-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px;
  border-radius: 8px;
  background: var(--ji-bg);
}
.pop-meta {
  min-width: 0;
}
.pop-name {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pop-sub {
  font-size: 12px;
  color: var(--ji-text-secondary);
  margin: 2px 0 6px;
}
.pop-badge {
  display: inline-block;
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}
.pop-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 4px 0;
  border-top: 1px solid var(--ji-border);
  border-bottom: 1px solid var(--ji-border);
}
.pop-item {
  width: 100%;
  padding: 9px 10px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13.5px;
  color: var(--ji-ink);
  cursor: pointer;
  text-align: left;
  transition: background-color 0.14s ease;
}
.pop-item:hover {
  background: var(--ji-surface-soft);
}
.pop-item.danger {
  color: #b91c1c;
}
.pop-item.danger:hover {
  background: #fef2f2;
}

:deep(.cmd-dialog) { border-radius: 10px; overflow: hidden; padding: 0; }
:deep(.cmd-dialog .el-dialog__header) { display: none; }
:deep(.cmd-dialog .el-dialog__body) { padding: 0; }
.cmd-shell { background: var(--ji-surface); }
.cmd-input-row { display: flex; align-items: center; gap: 12px; padding: 16px 20px; border-bottom: 1px solid var(--ji-border); }
.cmd-icon { color: var(--ji-text-secondary); font-size: 17px; }
.cmd-input { flex: 1; border: 0; outline: none; font-size: 15.5px; color: var(--ji-ink); background: transparent; }
.cmd-esc { font-family: var(--ji-font-mono); font-size: 11px; padding: 3px 7px; border-radius: 4px; border: 1px solid var(--ji-border); color: var(--ji-text-tertiary); cursor: pointer; }
.cmd-body { padding: 12px; max-height: 430px; overflow-y: auto; }
.cmd-section-head { display: flex; align-items: center; justify-content: space-between; padding-right: 12px; }
.cmd-section-title { font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; color: var(--ji-text-tertiary); padding: 8px 12px 6px; }
.cmd-clear-btn { border: 0; background: transparent; font-size: 12px; color: var(--ji-text-tertiary); cursor: pointer; }
.cmd-clear-btn:hover { color: var(--ji-accent); }
.cmd-recent-block { margin-bottom: 8px; }
.cmd-recent-chips { display: flex; flex-wrap: wrap; gap: 6px; padding: 0 12px 8px; }
.cmd-recent-chip {
  padding: 5px 11px; border-radius: 5px; border: 1px solid var(--ji-border); background: #FAF9F5;
  font-size: 12.5px; color: var(--ji-ink); cursor: pointer;
}
.cmd-recent-chip:hover { border-color: var(--ji-ink); background: var(--ji-surface-soft); }
.cmd-empty { padding: 18px 12px; font-size: 13px; color: var(--ji-text-secondary); text-align: center; }
.cmd-row {
  width: 100%; display: flex; align-items: center; justify-content: space-between; gap: 12px;
  padding: 10px 12px; border: 1px solid transparent; background: transparent; border-radius: 6px;
  text-align: left; cursor: pointer;
  transition: background-color 0.12s ease, border-color 0.12s ease, transform 0.12s var(--ji-ease-out);
}
.cmd-row:hover,
.cmd-row.active { background: #FAF8F3; border-color: rgba(20, 20, 19, 0.11); }
.cmd-row:active { transform: scale(0.99); }
.cmd-row.ai-row { background: #FBF6F1; border-color: rgba(201, 100, 66, 0.18); margin-top: 2px; }
.cmd-row.ai-row:hover,
.cmd-row.ai-row.active { border-color: var(--ji-accent); }
.cmd-row strong { display: block; font-size: 14px; color: var(--ji-ink); margin-bottom: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cmd-row small { font-size: 12.5px; color: var(--ji-text-secondary); }
.cmd-salary { font-family: var(--ji-font-mono); font-variant-numeric: tabular-nums; font-size: 13px; font-weight: 600; color: #c96442; white-space: nowrap; }
.cmd-tag-chip {
  font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; padding: 2px 8px; border-radius: 4px;
  background: #FBF2EC; color: #B85334; white-space: nowrap;
}
.cmd-tag-chip.muted { background: var(--ji-surface-soft); color: var(--ji-text-secondary); }
.cmd-arrow { color: var(--ji-text-tertiary); }
.cmd-foot {
  display: flex; align-items: center; gap: 16px; padding: 10px 20px;
  background: #FAF9F5; border-top: 1px solid var(--ji-border); font-size: 12px; color: var(--ji-text-tertiary);
}
.cmd-foot kbd {
  font-family: var(--ji-font-mono); font-size: 11px; padding: 1px 5px; border-radius: 3px;
  border: 1px solid var(--ji-border-strong); background: #ffffff; color: var(--ji-ink); margin-right: 3px;
}

.portal-main { flex: 1; }

.back-top-btn {
  position: fixed;
  right: 24px;
  bottom: 84px;
  z-index: 160;
  width: 38px;
  height: 38px;
  border-radius: 8px;
  border: 1px solid rgba(20, 20, 19, 0.14);
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  color: var(--ji-ink);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  cursor: pointer;
  box-shadow: 0 8px 22px -10px rgba(20, 20, 19, 0.2), inset 0 1px 0 rgba(255, 255, 255, 0.85);
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease, transform 0.15s var(--ji-ease-out), box-shadow 0.18s ease;
}
.back-top-btn:hover {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
  transform: translateY(-2px);
}
.back-top-btn:active {
  transform: translateY(0) scale(0.95);
}
.ji-fab-enter-active,
.ji-fab-leave-active {
  transition: opacity 0.2s var(--ji-ease-out), transform 0.2s var(--ji-ease-out);
}
.ji-fab-enter-from,
.ji-fab-leave-to {
  opacity: 0;
  transform: translateY(8px) scale(0.94);
}

.portal-footer {
  background: #f5f4ef;
  border-top: 1px solid var(--ji-border);
  padding: 22px 96px 22px 36px;
  margin-top: 0;
}
.footer-bar {
  width: 100%;
  max-width: 1440px;
  margin: 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.fb-left,
.fb-right {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.fb-brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
  color: var(--ji-ink);
  font-weight: 600;
}
.fb-sep {
  width: 1px;
  height: 13px;
  background: rgba(20, 20, 19, 0.16);
}
.fb-inline-links {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  font-size: 13px;
  color: var(--ji-text-secondary);
}
.fb-inline-links a:hover {
  color: var(--ji-ink);
}
.fb-treehole-link {
  border: 0;
  background: transparent;
  padding: 0;
  font-family: inherit;
  font-size: 13px;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
.fb-treehole-link:hover {
  color: #c96442;
}
.fb-gh {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--ji-text-secondary);
  transition: color 0.15s ease;
}
.fb-gh:hover {
  color: var(--ji-ink);
}
.fb-copy {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}

.offline-banner {
  background: #c96442;
  color: #ffffff;
  text-align: center;
  font-size: 13px;
  font-weight: 500;
  padding: 8px 16px;
  position: sticky;
  top: 0;
  z-index: 300;
}
.mobile-menu-btn {
  display: none;
}
.mobile-nav-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.mn-item {
  width: 100%;
  text-align: left;
  padding: 11px 14px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #141413;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
}
.mn-item:hover {
  background: #faf9f5;
}
.mn-item.accent {
  color: #c96442;
  font-weight: 600;
}
.mn-divider {
  height: 1px;
  background: rgba(20, 20, 19, 0.08);
  margin: 8px 0;
}

@media (max-width: 1260px) {
  .brand-sep,
  .brand-cn {
    display: none;
  }
  .nav-links {
    gap: 4px;
  }
  .nav-item {
    padding: 0 8px;
    font-size: 13px;
  }
}
@media (max-width: 1180px) {
  .cmd-label {
    display: none;
  }
  .nav-links {
    gap: 2px;
    overflow-x: auto;
    scrollbar-width: none;
  }
  .nav-links::-webkit-scrollbar {
    display: none;
  }
  .nav-item {
    padding: 0 7px;
    font-size: 12.5px;
  }
}
@media (max-width: 900px) {
  .nav-links {
    display: none;
  }
  .mobile-menu-btn {
    display: inline-flex;
  }
}
</style>

<style>
.ji-account-popover {
  background: #ffffff !important;
  border-radius: 10px !important;
  padding: 8px !important;
  border: 1px solid rgba(20, 20, 19, 0.12) !important;
  box-shadow: 0 12px 32px rgba(20, 20, 19, 0.1) !important;
}
</style>
