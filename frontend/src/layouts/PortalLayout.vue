<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { Search, User, Setting, MagicStick, SwitchButton, ArrowRight, Bell, ArrowDown } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { logoutApi } from '@/api/auth'
import { getPublicNoticesApi, searchJobsApi } from '@/api/job'
import { formatDateTime } from '@/utils/format'
import type { JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'
import BrandLogo from '@/components/BrandLogo.vue'
import UserAvatar from '@/components/UserAvatar.vue'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()
const isScrolled = ref(false)
const accountPopoverOpen = ref(false)

const noticeDrawerOpen = ref(false)
const notices = ref<Array<{ id: number; title: string; content: string; noticeType?: string; publishedAt?: string }>>([])

const cmdOpen = ref(false)
const cmdQuery = ref('')
const cmdLoading = ref(false)
const cmdResults = ref<JobVO[]>([])
let cmdTimer: number | undefined

const consoleLabel = computed(() => {
  if (authStore.isAdmin) return '管理控制台'
  if (authStore.isPromoter) return '推广录入台'
  return '运营控制台'
})

const roleBadge = computed(() => {
  if (authStore.isAdmin) return '系统管理员'
  if (authStore.isOperator) return '运营专员'
  if (authStore.isPromoter) return '校招推广员'
  return '校招求职者'
})

const roleGreeting = computed(() => {
  if (authStore.isAdmin) return '全站调度与 AI 权限中心'
  if (authStore.isOperator) return '内容审核与同步治理'
  if (authStore.isPromoter) return '职位采集与推荐专员'
  return '真实校招库与 AI 匹配已就绪'
})

const userInitial = computed(() => {
  return (authStore.user?.nickname || authStore.user?.username || 'J').slice(0, 1).toUpperCase()
})

const quickLinks = [
  { label: '全国省份热力地图', hint: '平滑缩放与省份下钻 · 城市集群气泡', path: '/map' },
  { label: '就业趋势分析大屏', hint: '城市薪酬对比 · 行业结构 · 决策洞察', path: '/analysis' },
  { label: 'AI 校招 Agent 工作台', hint: '岗位 RAG · 简历匹配 · 企业对比 · 冲刺规划', path: '/ai' },
  { label: '校招企业名录', hint: '浏览 12 大标准行业招聘单位', path: '/companies' }
]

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
  isScrolled.value = window.scrollY > 8
}

function handleKeydown(e: KeyboardEvent) {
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
  window.addEventListener('scroll', handleScroll, { passive: true })
  window.addEventListener('keydown', handleKeydown)
})

onUnmounted(() => {
  window.removeEventListener('scroll', handleScroll)
  window.removeEventListener('keydown', handleKeydown)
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
  <div class="portal-layout">
    <header class="portal-header" :class="{ scrolled: isScrolled }">
      <div class="ji-container header-grid">
        <!-- 左区：干净品牌标识 -->
        <div class="header-left">
          <router-link :to="authStore.isAuthenticated ? '/explore' : '/'" class="brand">
            <BrandLogo :size="26" :show-badge="false" />
            <span class="brand-name">JobInsight</span>
            <span class="brand-sep" aria-hidden="true" />
            <span class="brand-cn">职析</span>
          </router-link>
        </div>

        <!-- 中区：登录后显示主导航；未登录仅保留干净品牌与登录/注册入口 -->
        <nav v-if="authStore.isAuthenticated" class="nav-links" aria-label="主导航">
          <router-link to="/explore" class="nav-item" :class="{ active: route.path === '/explore' }">求职首页</router-link>
          <router-link to="/jobs" class="nav-item" :class="{ active: route.path.startsWith('/jobs') }">岗位聚合</router-link>
          <router-link to="/companies" class="nav-item" :class="{ active: route.path.startsWith('/companies') }">企业名录</router-link>
          <router-link to="/analysis" class="nav-item" :class="{ active: route.path === '/analysis' }">就业大屏</router-link>
          <router-link to="/map" class="nav-item" :class="{ active: route.path === '/map' }">热力地图</router-link>
          <router-link to="/calendar" class="nav-item" :class="{ active: route.path === '/calendar' }">截止日历</router-link>
          <router-link to="/ai" class="nav-item" :class="{ active: route.path === '/ai' }">AI 助手</router-link>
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

    <!-- 全局平台公告弹窗（任意页面均可打开） -->
    <el-dialog v-model="noticeDrawerOpen" title="平台公告与校招提醒" width="520px" align-center append-to-body class="ji-notice-dialog">
      <div v-if="notices.length === 0" class="notice-empty">暂无已发布的平台公告</div>
      <div v-else class="notice-drawer-list">
        <article v-for="n in notices" :key="n.id" class="nd-item">
          <div class="nd-meta">
            <span class="nd-tag">{{ n.noticeType === 'WARN' ? '重要提醒' : '平台公告' }}</span>
            <time v-if="n.publishedAt">{{ formatDateTime(n.publishedAt) }}</time>
          </div>
          <h3>{{ n.title }}</h3>
          <p>{{ n.content }}</p>
        </article>
      </div>
    </el-dialog>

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

    <footer class="portal-footer">
      <div class="ji-container footer-inner">
        <div class="footer-col-brand">
          <div class="fb-row">
            <BrandLogo :size="24" :show-badge="false" />
            <strong>JobInsight（职析）</strong>
          </div>
          <p>面向高校应届生的真实校招岗位聚合与就业决策分析平台。数据源自飞书多维表格与官方渠道，投递请以企业官网为准。</p>
        </div>
        <div class="footer-links">
          <div class="fl-group">
            <span>产品模块</span>
            <router-link to="/jobs">岗位聚合</router-link>
            <router-link to="/companies">企业名录</router-link>
            <router-link to="/map">热力地图</router-link>
          </div>
          <div class="fl-group">
            <span>智能分析</span>
            <router-link to="/analysis">就业大屏</router-link>
            <router-link to="/ai">AI 助手</router-link>
            <router-link to="/user">个人工作台</router-link>
          </div>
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
  height: 58px;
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
  height: 58px;
  display: flex;
  align-items: stretch;
  justify-content: center;
  gap: 4px;
  flex: 1;
  min-width: 0;
}
.nav-item {
  position: relative;
  display: inline-flex;
  align-items: center;
  padding: 0 9px;
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  white-space: nowrap;
  flex-shrink: 0;
  transition: color 0.16s ease;
}
.nav-item:hover {
  color: var(--ji-ink);
}
.nav-item.active {
  color: var(--ji-ink);
  font-weight: 600;
}
.nav-item.active::after {
  content: '';
  position: absolute;
  left: 11px;
  right: 11px;
  bottom: 0;
  height: 2px;
  background: var(--ji-ink);
  border-radius: 2px 2px 0 0;
}
.nav-item.muted-nav {
  color: var(--ji-text-tertiary);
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
  background: #141413;
  color: #faf9f5;
  padding: 44px 0;
  margin-top: 40px;
}
.footer-inner {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 40px;
  flex-wrap: wrap;
}
.footer-col-brand {
  max-width: 420px;
}
.fb-row {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 15px;
  margin-bottom: 10px;
}
.footer-col-brand p {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #a8a7a1;
}
.footer-links {
  display: flex;
  gap: 56px;
}
.fl-group {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 13px;
}
.fl-group span {
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: #87867f;
  margin-bottom: 4px;
}
.fl-group a {
  color: #e2e1db;
}
.fl-group a:hover {
  color: #ffffff;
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
