<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { Search, User, Setting, MagicStick, SwitchButton, ArrowRight, Bell, ArrowDown, RefreshRight, Notebook, OfficeBuilding, ChatLineSquare, ChatDotRound, Message, UserFilled } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { logoutApi } from '@/api/auth'
import { getPublicNoticesApi, searchJobsApi } from '@/api/job'
import { getCommunityUnreadApi } from '@/api/community'
import type { JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'
import BrandLogo from '@/components/BrandLogo.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import NoticeModal, { type NoticeItem } from '@/components/NoticeModal.vue'
import MusicPlayer from '@/components/MusicPlayer.vue'
import TreeHoleDrawer from '@/components/TreeHoleDrawer.vue'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()
const isScrolled = ref(false)
const accountPopoverOpen = ref(false)

const noticeDrawerOpen = ref(false)
const treeHoleOpen = ref(false)
const notices = ref<NoticeItem[]>([])

const cmdOpen = ref(false)
const cmdQuery = ref('')
const cmdLoading = ref(false)
const cmdResults = ref<JobVO[]>([])
let cmdTimer: number | undefined

// 动态滑动下划线 + Stripe/Linear 宽幅两栏 Mega-Menu（含 160ms 悬停防误关缓冲）
const navRef = ref<HTMLElement | null>(null)
const navDropdownOpen = ref(false)
const communityUnread = ref(0)
let unreadTimer: number | undefined
let dropdownCloseTimer: number | undefined

const companyMenuGroups = [
  {
    heading: '企业与情报',
    items: [
      { label: '企业名录', desc: '12 大行业重点招聘单位', to: '/companies', icon: OfficeBuilding },
      { label: '面经情报', desc: '笔面试真题与复盘沉淀', to: '/interviews', icon: ChatLineSquare }
    ]
  },
  {
    heading: '职析社区 · 互动',
    items: [
      { label: '聊天广场', desc: '晒 Offer、转面经、图文讨论', to: '/community', icon: ChatDotRound },
      { label: '好友私聊', desc: '一对一消息、截图粘贴与表情', to: '/community/chat', icon: Message, isUnread: true },
      { label: '好友通讯录', desc: '搜同学、加好友与申请管理', to: '/community/friends', icon: UserFilled, isPending: true }
    ]
  }
]
const communityPendingFriends = ref(0)

const navItems = [
  { label: '求职首页', to: '/explore', match: (p: string) => p === '/explore' },
  { label: '岗位聚合', to: '/jobs', match: (p: string) => p.startsWith('/jobs') },
  { label: '企业名录', to: '/companies', match: (p: string) => p.startsWith('/companies') || p.startsWith('/interviews') || p.startsWith('/community'), hasDropdown: true },
  { label: '截止日历', to: '/calendar', match: (p: string) => p === '/calendar' },
  { label: '就业分析', to: '/analysis', match: (p: string) => p === '/analysis' || p === '/map' || p === '/offers' },
  { label: 'AI 助手', to: '/ai', match: (p: string) => p === '/ai' || p === '/resume' }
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

function onNavItemEnter(e: MouseEvent, hasDropdown?: boolean) {
  window.clearTimeout(dropdownCloseTimer)
  isHoveringNav.value = true
  navDropdownOpen.value = Boolean(hasDropdown)
  moveLineToEl(e.currentTarget as HTMLElement)
}

function keepDropdownOpen() {
  window.clearTimeout(dropdownCloseTimer)
}

function onNavLeave() {
  isHoveringNav.value = false
  dropdownCloseTimer = window.setTimeout(() => {
    navDropdownOpen.value = false
  }, 160)
  syncActiveIndicator()
}

function handleDropdownNav(to: string) {
  window.clearTimeout(dropdownCloseTimer)
  navDropdownOpen.value = false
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
  { label: '就业分析 · 热力地图', hint: '平滑缩放与省份下钻 · 城市集群气泡', path: '/map' },
  { label: 'Offer 薪酬对比器', hint: '税后年包 · 城市生活成本 · 结余横向算账', path: '/offers' },
  { label: '简历工坊与岗位诊断', hint: '多版本简历管理 · 一键对比技能缺口', path: '/resume' },
  { label: '面经复盘与笔试情报', hint: '绑定企业库的笔面试真题与避坑指南', path: '/interviews' },
  { label: '截止日历与宣讲双选', hint: '网申 DDL · 宣讲双选 · .ics 导出手机日历', path: '/calendar' },
  { label: 'AI 校招 Agent 工作台', hint: '岗位 RAG · 简历匹配 · 企业对比 · 冲刺规划', path: '/ai' }
]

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

async function fetchNotices() {
  try {
    notices.value = await getPublicNoticesApi()
  } catch {
    notices.value = []
  }
}

function openNoticeDrawer() {
  noticeDrawerOpen.value = true
  if (!notices.value.length) {
    fetchNotices()
  }
}

function openCmdPalette() {
  if (!authStore.isAuthenticated) {
    ElMessage.info('请先登录后使用全库快速检索功能')
    router.push({ path: '/login', query: { redirect: '/jobs' } })
    return
  }
  cmdOpen.value = true
}

function handleScroll() {
  const scrolled = window.scrollY > 8
  if (isScrolled.value !== scrolled) {
    isScrolled.value = scrolled
  }
}

function handleVisibilityChange() {
  if (!document.hidden) {
    fetchCommunityUnread()
  }
}

function handleKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && navDropdownOpen.value) {
    navDropdownOpen.value = false
    return
  }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    if (!authStore.isAuthenticated) {
      openCmdPalette()
      return
    }
    cmdOpen.value = !cmdOpen.value
  }
}

watch(cmdQuery, (val) => {
  window.clearTimeout(cmdTimer)
  const q = val.trim()
  if (!q || !authStore.isAuthenticated) {
    cmdResults.value = []
    return
  }
  cmdTimer = window.setTimeout(async () => {
    cmdLoading.value = true
    try {
      const res = await searchJobsApi({ keyword: q, page: 1, size: 6 })
      cmdResults.value = res.records
    } catch {
      cmdResults.value = []
    } finally {
      cmdLoading.value = false
    }
  }, 220)
})

function jumpTo(path: string) {
  cmdOpen.value = false
  accountPopoverOpen.value = false
  noticeDrawerOpen.value = false
  cmdQuery.value = ''
  router.push(path)
}

onMounted(() => {
  handleScroll()
  fetchNotices()
  fetchCommunityUnread()
  unreadTimer = window.setInterval(() => {
    if (!document.hidden) fetchCommunityUnread()
  }, 15000)
  syncActiveIndicator()
  syncRemoteIndicator()
  window.addEventListener('scroll', handleScroll, { passive: true })
  window.addEventListener('keydown', handleKeydown)
  window.addEventListener('resize', syncActiveIndicator, { passive: true })
  window.addEventListener('resize', syncRemoteIndicator, { passive: true })
  window.addEventListener('ji-hero-city-sync', handleHeroCitySync)
  window.addEventListener('ji-community-unread-refresh', fetchCommunityUnread)
  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onUnmounted(() => {
  if (unreadTimer) window.clearInterval(unreadTimer)
  window.clearTimeout(dropdownCloseTimer)
  document.documentElement.classList.remove('ji-no-scroll')
  window.removeEventListener('scroll', handleScroll)
  window.removeEventListener('keydown', handleKeydown)
  window.removeEventListener('resize', syncActiveIndicator)
  window.removeEventListener('resize', syncRemoteIndicator)
  window.removeEventListener('ji-hero-city-sync', handleHeroCitySync)
  window.removeEventListener('ji-community-unread-refresh', fetchCommunityUnread)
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

        <!-- 中区：方案 B — 6 个整齐 4 字一级导航 + 纯净滑动底线（无悬浮灰框） -->
        <nav
          v-if="authStore.isAuthenticated"
          ref="navRef"
          class="nav-links"
          aria-label="主导航"
          @mouseleave="onNavLeave"
        >
          <div
            v-for="item in navItems"
            :key="item.to"
            class="nav-item-wrap"
            @mouseenter="onNavItemEnter($event, item.hasDropdown)"
          >
            <router-link
              :to="item.to"
              class="nav-item"
              :class="{ active: item.match(route.path) }"
              @click="item.hasDropdown ? (navDropdownOpen = false) : undefined"
            >
              <span>{{ item.label }}</span>
              <el-icon v-if="item.hasDropdown" class="nav-caret" :class="{ open: navDropdownOpen }">
                <ArrowDown />
              </el-icon>
              <i
                v-if="item.hasDropdown && (communityUnread + communityPendingFriends) > 0"
                class="nav-unread-dot"
                aria-label="有未读消息"
              />
            </router-link>

            <Transition name="ji-nav-drop">
              <div
                v-if="item.hasDropdown && navDropdownOpen"
                class="nav-mega-panel"
                role="menu"
                @mouseenter="keepDropdownOpen"
              >
                <div class="nmp-cols">
                  <div v-for="grp in companyMenuGroups" :key="grp.heading" class="nmp-group">
                    <div class="nmp-heading">{{ grp.heading }}</div>
                    <button
                      v-for="sub in grp.items"
                      :key="sub.to"
                      type="button"
                      class="nmp-item"
                      :class="{ active: route.path === sub.to }"
                      role="menuitem"
                      @click="handleDropdownNav(sub.to)"
                    >
                      <span class="nmp-ico">
                        <el-icon><component :is="sub.icon" /></el-icon>
                      </span>
                      <div class="nmp-text">
                        <strong>
                          <span>{{ sub.label }}</span>
                          <em v-if="sub.isUnread && communityUnread > 0" class="nmp-count">{{ communityUnread }}</em>
                          <em v-if="sub.isPending && communityPendingFriends > 0" class="nmp-count">{{ communityPendingFriends }}</em>
                        </strong>
                        <small>{{ sub.desc }}</small>
                      </div>
                    </button>
                  </div>
                </div>

                <button type="button" class="nmp-spotlight" @click="handleDropdownNav('/community')">
                  <div class="nmps-top">
                    <span class="nmps-kicker">COMMUNITY · LIVE</span>
                    <span v-if="communityUnread + communityPendingFriends > 0" class="nmps-badge">
                      {{ communityUnread + communityPendingFriends }} 待查看
                    </span>
                  </div>
                  <strong>晒 Offer · 转面经 · 交朋友</strong>
                  <p>支持直接粘贴截图、表情互动、转发卡片给好友发起一对一私聊。</p>
                  <span class="nmps-cta">进入聊天广场 <i>→</i></span>
                </button>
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
                    <el-icon><User /></el-icon>
                    <span>个人求职工作台与简历</span>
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

    <el-dialog v-model="cmdOpen" width="560px" :show-close="false" class="cmd-dialog" align-center>
      <div class="cmd-shell">
        <div class="cmd-input-row">
          <el-icon class="cmd-icon"><Search /></el-icon>
          <input
            v-model="cmdQuery"
            type="text"
            class="cmd-input"
            placeholder="输入岗位、公司名、城市关键词..."
            autofocus
            @keyup.enter="cmdQuery && jumpTo(`/jobs?keyword=${encodeURIComponent(cmdQuery)}`)"
          />
          <kbd class="cmd-esc" @click="cmdOpen = false">ESC</kbd>
        </div>

        <div class="cmd-body">
          <template v-if="cmdQuery.trim()">
            <div class="cmd-section-title">匹配岗位 {{ cmdLoading ? '(搜索中...)' : '' }}</div>
            <div v-if="!cmdLoading && cmdResults.length === 0" class="cmd-empty">
              未找到直接匹配岗位，按回车前往全库检索「{{ cmdQuery }}」
            </div>
            <button
              v-for="job in cmdResults"
              :key="job.id"
              type="button"
              class="cmd-row"
              @click="jumpTo(`/jobs/${job.id}`)"
            >
              <div style="min-width: 0">
                <strong>{{ job.title }}</strong>
                <small>{{ job.companyName }} · {{ job.city || '全国' }}</small>
              </div>
              <span class="cmd-salary">{{ job.salaryRaw || '面议' }}</span>
            </button>
          </template>

          <template v-else>
            <div class="cmd-section-title">快捷功能直达</div>
            <button
              v-for="item in quickLinks"
              :key="item.path"
              type="button"
              class="cmd-row"
              @click="jumpTo(item.path)"
            >
              <div>
                <strong>{{ item.label }}</strong>
                <small>{{ item.hint }}</small>
              </div>
              <el-icon class="cmd-arrow"><ArrowRight /></el-icon>
            </button>
          </template>
        </div>
      </div>
    </el-dialog>

    <main class="portal-main">
      <router-view v-slot="{ Component }">
        <transition name="ji-page" mode="out-in">
          <component :is="Component" />
        </transition>
      </router-view>
    </main>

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

    <!-- 前台右下角悬浮温柔背景音乐播放器 -->
    <MusicPlayer />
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
  background: rgba(250, 249, 245, 0.92);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  border-bottom: 1px solid rgba(20, 20, 19, 0.08);
  transition: background-color 0.2s ease;
}
.portal-header.scrolled {
  background: rgba(250, 249, 245, 0.98);
  border-bottom-color: rgba(20, 20, 19, 0.11);
}
.header-grid {
  width: 100%;
  max-width: 100%;
  height: 58px;
  padding: 0 28px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
}
.header-left {
  display: flex;
  align-items: center;
  flex-shrink: 0;
}
.brand {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  white-space: nowrap;
  flex-shrink: 0;
}
.brand-name {
  font-size: 15.5px;
  font-weight: 700;
  color: var(--ji-ink);
  letter-spacing: -0.025em;
}
.brand-sep {
  width: 1px;
  height: 13px;
  background: rgba(20, 20, 19, 0.18);
}
.brand-cn {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  letter-spacing: 0.02em;
}

.nav-links {
  position: relative;
  height: 58px;
  display: flex;
  align-items: stretch;
  justify-content: center;
  gap: 10px;
  flex: 1;
  min-width: 0;
}
.nav-sliding-line {
  position: absolute;
  left: 0;
  bottom: 0;
  height: 2.5px;
  border-radius: 2px 2px 0 0;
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
  font-size: 13px;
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
  margin-left: 3px;
  font-size: 10.5px;
  color: var(--ji-text-tertiary);
  transition: transform 0.2s ease;
}
.nav-caret.open {
  transform: rotate(180deg);
}
.nav-unread-dot {
  position: absolute;
  top: 15px;
  right: 3px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #c96442;
  box-shadow: 0 0 0 2px #faf9f5;
}
.nav-mega-panel {
  position: absolute;
  top: 56px;
  left: 50%;
  transform: translateX(-50%);
  width: 660px;
  padding: 14px;
  border-radius: 20px;
  background: rgba(255, 253, 249, 0.96);
  backdrop-filter: blur(24px) saturate(160%);
  -webkit-backdrop-filter: blur(24px) saturate(160%);
  border: 1px solid rgba(20, 20, 19, 0.1);
  box-shadow:
    0 28px 64px -20px rgba(20, 20, 19, 0.24),
    0 6px 18px -6px rgba(20, 20, 19, 0.08),
    inset 0 1px 0 rgba(255, 255, 255, 0.9);
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) 196px;
  gap: 14px;
  z-index: 260;
}
/* 透明安全桥接区，防止鼠标从按钮斜移向面板时提前触发 mouseleave */
.nav-mega-panel::before {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  top: -12px;
  height: 12px;
}
.nmp-cols {
  display: grid;
  grid-template-columns: 1fr 1.15fr;
  gap: 10px;
}
.nmp-group {
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.nmp-heading {
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.08em;
  color: #9b9991;
  padding: 4px 10px 6px;
}
.nmp-item {
  width: 100%;
  padding: 9px 10px;
  border: 0;
  border-radius: 11px;
  background: transparent;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.15s ease;
}
.nmp-item:hover,
.nmp-item.active {
  background: #f3f1ea;
}
.nmp-ico {
  width: 32px;
  height: 32px;
  border-radius: 9px;
  background: #faf9f5;
  border: 1px solid rgba(20, 20, 19, 0.08);
  color: #3d3d3a;
  font-size: 15px;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease, border-color 0.16s ease;
}
.nmp-item:hover .nmp-ico,
.nmp-item.active .nmp-ico {
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}
.nmp-text {
  min-width: 0;
  flex: 1;
}
.nmp-text strong {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #141413;
  line-height: 1.3;
}
.nmp-text small {
  display: block;
  margin-top: 2px;
  font-size: 11px;
  line-height: 1.4;
  color: #87867f;
}
.nmp-count {
  font-style: normal;
  min-width: 16px;
  height: 16px;
  padding: 0 5px;
  border-radius: 999px;
  background: #c96442;
  color: #fff;
  font-size: 10px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.nmp-spotlight {
  position: relative;
  overflow: hidden;
  border: 0;
  border-radius: 14px;
  padding: 15px 14px;
  background:
    radial-gradient(circle at 90% 10%, rgba(201, 100, 66, 0.34) 0%, transparent 62%),
    linear-gradient(155deg, #1b1a18 0%, #141413 100%);
  color: #faf9f5;
  text-align: left;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 8px;
  transition: transform 0.16s ease, box-shadow 0.16s ease;
}
.nmp-spotlight:hover {
  transform: translateY(-1px);
  box-shadow: 0 12px 26px -10px rgba(20, 20, 19, 0.42);
}
.nmps-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}
.nmps-kicker {
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 9.5px;
  font-weight: 700;
  letter-spacing: 0.1em;
  color: #f4b084;
}
.nmps-badge {
  font-size: 10px;
  font-weight: 600;
  color: #faf9f5;
  background: #c96442;
  padding: 1px 6px;
  border-radius: 999px;
}
.nmp-spotlight strong {
  font-size: 13.5px;
  font-weight: 700;
  line-height: 1.35;
  color: #ffffff;
}
.nmp-spotlight p {
  margin: 0;
  font-size: 11px;
  line-height: 1.55;
  color: #b7b5ad;
}
.nmps-cta {
  margin-top: auto;
  padding-top: 8px;
  font-size: 12px;
  font-weight: 600;
  color: #f4b084;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.nmps-cta i {
  font-style: normal;
  transition: transform 0.15s ease;
}
.nmp-spotlight:hover .nmps-cta i {
  transform: translateX(3px);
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
  font-size: 13px;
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
  font-size: 13.5px;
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
  height: 32px;
  padding: 0 8px 0 11px;
  border-radius: 8px;
  border: 1px solid rgba(20, 20, 19, 0.1);
  background: rgba(255, 255, 255, 0.85);
  color: var(--ji-text-tertiary);
  font-size: 12.5px;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
  transition: border-color 0.15s ease, color 0.15s ease, background-color 0.15s ease;
}
.cmd-trigger:hover {
  border-color: rgba(20, 20, 19, 0.24);
  background: #ffffff;
  color: var(--ji-ink);
}
.cmd-ico {
  font-size: 13.5px;
}
.cmd-label {
  padding-right: 6px;
}
.cmd-trigger kbd {
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 10.5px;
  padding: 1px 5px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
}

.icon-action-btn {
  position: relative;
  width: 32px;
  height: 32px;
  border-radius: 8px;
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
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
  top: 7px;
  right: 7px;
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
  font-size: 12.5px;
  font-weight: 500;
  padding: 6px 8px;
  border-radius: 7px;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}
.console-link:hover {
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}

.ghost-btn {
  height: 32px;
  padding: 0 13px;
  border-radius: 8px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: transparent;
  color: var(--ji-ink);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}
.ghost-btn:hover {
  background: var(--ji-surface-soft);
}
.solid-btn {
  height: 32px;
  padding: 0 14px;
  border-radius: 8px;
  border: 0;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 13px;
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
  height: 32px;
  padding: 0 6px 0 3px;
  border-radius: 999px;
  border: 0;
  background: transparent;
  color: var(--ji-ink);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
  transition: background-color 0.15s ease;
}
.account-trigger:hover {
  background: var(--ji-surface-soft);
}
.avatar-circle {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  background: #141413;
  color: #faf9f5;
  font-size: 11.5px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.account-name {
  max-width: 108px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.acc-caret {
  font-size: 11px;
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
  border-radius: 10px;
  background: var(--ji-bg);
}
.pop-avatar {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 15px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.pop-meta {
  min-width: 0;
}
.pop-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pop-sub {
  font-size: 11.5px;
  color: var(--ji-text-secondary);
  margin: 2px 0 5px;
}
.pop-badge {
  display: inline-block;
  font-size: 10.5px;
  font-weight: 600;
  padding: 1px 8px;
  border-radius: 5px;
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
  padding: 8px 10px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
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

/* 公告抽屉 */
.notice-empty {
  padding: 36px 0;
  text-align: center;
  color: var(--ji-text-secondary);
  font-size: 13.5px;
}
.notice-drawer-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.nd-item {
  padding: 16px 18px;
  border-radius: 12px;
  background: #faf9f5;
  border: 1px solid rgba(20, 20, 19, 0.08);
}
.nd-meta {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}
.nd-tag {
  font-weight: 600;
  color: #c96442;
}
.nd-item h3 {
  margin: 0 0 6px;
  font-size: 14.5px;
  font-weight: 600;
  color: var(--ji-ink);
  line-height: 1.45;
}
.nd-item p {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: var(--ji-text-secondary);
  white-space: pre-line;
}

:deep(.cmd-dialog) { border-radius: 14px; overflow: hidden; padding: 0; }
:deep(.cmd-dialog .el-dialog__header) { display: none; }
:deep(.cmd-dialog .el-dialog__body) { padding: 0; }
.cmd-shell { background: var(--ji-surface); }
.cmd-input-row { display: flex; align-items: center; gap: 10px; padding: 14px 18px; border-bottom: 1px solid var(--ji-border); }
.cmd-icon { color: var(--ji-text-secondary); font-size: 16px; }
.cmd-input { flex: 1; border: 0; outline: none; font-size: 14px; color: var(--ji-ink); background: transparent; }
.cmd-esc { font-size: 10px; padding: 2px 6px; border-radius: 4px; border: 1px solid var(--ji-border); color: var(--ji-text-tertiary); cursor: pointer; }
.cmd-body { padding: 10px; max-height: 360px; overflow-y: auto; }
.cmd-section-title { font-size: 11px; font-weight: 600; color: var(--ji-text-tertiary); padding: 6px 10px; }
.cmd-empty { padding: 18px 10px; font-size: 13px; color: var(--ji-text-secondary); text-align: center; }
.cmd-row { width: 100%; display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 10px 12px; border: 0; background: transparent; border-radius: 8px; text-align: left; cursor: pointer; }
.cmd-row:hover { background: var(--ji-surface-soft); }
.cmd-row strong { display: block; font-size: 13.5px; color: var(--ji-ink); margin-bottom: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cmd-row small { font-size: 12px; color: var(--ji-text-secondary); }
.cmd-salary { font-size: 12px; font-weight: 600; color: #c96442; white-space: nowrap; }
.cmd-arrow { color: var(--ji-text-tertiary); }

.portal-main { flex: 1; }

.portal-footer {
  background: #f5f4ef;
  border-top: 1px solid rgba(20, 20, 19, 0.08);
  padding: 16px 88px 16px 28px;
  margin-top: 0;
}
.footer-bar {
  width: 100%;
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
  gap: 14px;
  flex-wrap: wrap;
}
.fb-brand {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 13px;
  color: var(--ji-ink);
  font-weight: 600;
}
.fb-sep {
  width: 1px;
  height: 12px;
  background: rgba(20, 20, 19, 0.16);
}
.fb-inline-links {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  font-size: 12.5px;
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
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
.fb-treehole-link:hover {
  color: #c96442;
}
.fb-gh {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--ji-text-secondary);
  transition: color 0.15s ease;
}
.fb-gh:hover {
  color: var(--ji-ink);
}
.fb-copy {
  font-size: 12px;
  color: var(--ji-text-tertiary);
}

@media (max-width: 1180px) {
  .cmd-label {
    display: none;
  }
}
@media (max-width: 900px) {
  .nav-links {
    display: none;
  }
}
</style>

<style>
.ji-account-popover {
  background: #ffffff !important;
  border-radius: 14px !important;
  padding: 8px !important;
  border: 1px solid rgba(20, 20, 19, 0.1) !important;
  box-shadow: 0 12px 32px rgba(20, 20, 19, 0.09) !important;
}
</style>
