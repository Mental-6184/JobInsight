<script setup lang="ts">
import { computed } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import {
  DataAnalysis,
  Briefcase,
  Refresh,
  Bell,
  User,
  MagicStick,
  Lock,
  Back,
  ChatLineSquare,
  Headset,
  Monitor
} from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import BrandLogo from '@/components/BrandLogo.vue'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()

const roleDisplay = computed(() => {
  if (authStore.isSuperAdmin) return '超级管理员'
  const roles = authStore.user?.roles || []
  if (roles.includes('ROLE_ADMIN')) return '系统管理员'
  if (roles.includes('ROLE_OPERATOR')) return '运营专员'
  if (roles.includes('ROLE_PROMOTER')) return '校招推广员'
  return roles.join(', ')
})

const navGroups = computed(() => [
  {
    title: '数据与岗位',
    items: [
      { path: '/admin', label: '概览看板', icon: DataAnalysis, visible: true },
      { path: '/admin/monitor', label: '运行监控', icon: Monitor, visible: authStore.isAdmin },
      { path: '/admin/jobs', label: '岗位管理', icon: Briefcase, visible: true },
      { path: '/admin/sync', label: '数据同步', icon: Refresh, visible: true }
    ].filter((i) => i.visible)
  },
  {
    title: '内容与运营',
    items: [
      { path: '/admin/interviews', label: '面经管理', icon: ChatLineSquare, visible: authStore.isOperator },
      { path: '/admin/content', label: '公告敏感词', icon: Bell, visible: authStore.isOperator },
      { path: '/admin/music', label: '背景音乐', icon: Headset, visible: authStore.isOperator }
    ].filter((i) => i.visible)
  },
  {
    title: '系统与权限',
    items: [
      { path: '/admin/users', label: '用户权限', icon: User, visible: authStore.isAdmin },
      { path: '/admin/ai', label: 'AI 配置', icon: MagicStick, visible: authStore.isAdmin },
      { path: '/admin/audit', label: '审计参数', icon: Lock, visible: authStore.isAdmin }
    ].filter((i) => i.visible)
  }
].filter((g) => g.items.length > 0))

const currentSectionLabel = computed(() => {
  for (const g of navGroups.value) {
    const hit = g.items.find((i) => i.path === route.path)
    if (hit) return hit.label
  }
  return '控制台'
})
</script>

<template>
  <div class="admin-shell">
    <aside class="admin-aside">
      <div class="aside-brand" @click="router.push('/explore')">
        <BrandLogo :size="32" :show-badge="false" />
        <div class="ab-text">
          <div class="brand-title">职析控制台</div>
          <div class="brand-sub">{{ roleDisplay }}</div>
        </div>
      </div>

      <nav class="aside-nav">
        <div v-for="group in navGroups" :key="group.title" class="nav-group">
          <div class="nav-group-title">{{ group.title }}</div>
          <button
            v-for="item in group.items"
            :key="item.path"
            type="button"
            class="aside-link"
            :class="{ active: route.path === item.path }"
            :aria-current="route.path === item.path ? 'page' : undefined"
            @click="router.push(item.path)"
          >
            <el-icon class="al-icon"><component :is="item.icon" /></el-icon>
            <span>{{ item.label }}</span>
          </button>
        </div>
      </nav>

      <div class="aside-foot">
        <button type="button" class="back-portal-btn" @click="router.push('/explore')">
          <el-icon><Back /></el-icon>
          <span>返回求职前台</span>
        </button>
      </div>
    </aside>

    <div class="admin-body">
      <header class="admin-header">
        <div class="header-left">
          <span class="hl-muted">职析控制台</span>
          <span class="hl-sep">/</span>
          <strong class="hl-current">{{ currentSectionLabel }}</strong>
        </div>
        <div class="header-right">
          <span class="operator-name">{{ authStore.user?.nickname || authStore.user?.username }}</span>
          <span class="role-badge">{{ roleDisplay }}</span>
        </div>
      </header>

      <main class="admin-main" :class="{ 'fit-viewport': Boolean(route.meta.fitViewport) }">
        <div class="admin-main-inner" :class="{ 'fit-viewport': Boolean(route.meta.fitViewport) }">
          <router-view v-slot="{ Component }">
            <transition name="ji-page" mode="out-in">
              <component :is="Component" />
            </transition>
          </router-view>
        </div>
      </main>
    </div>
  </div>
</template>

<style scoped>
.admin-shell {
  min-height: 100vh;
  display: flex;
  background: var(--ji-bg);
}
.admin-aside {
  position: sticky;
  top: 0;
  height: 100vh;
  width: 232px;
  flex-shrink: 0;
  background: var(--ji-surface);
  border-right: 1px solid var(--ji-border);
  padding: 14px 12px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.aside-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 2px 8px 12px;
  border-bottom: 1px solid var(--ji-border);
  cursor: pointer;
}
.ab-text {
  min-width: 0;
}
.brand-title {
  font-family: var(--ji-font-serif);
  font-weight: 600;
  font-size: 16.5px;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.brand-sub {
  font-size: 12px;
  color: var(--ji-text-tertiary);
  margin-top: 2px;
}
.aside-nav {
  display: flex;
  flex-direction: column;
  gap: 10px;
  flex: 1;
  overflow-y: auto;
}
.nav-group {
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.nav-group-title {
  padding: 0 10px 4px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.06em;
  color: var(--ji-text-tertiary);
}
.aside-link {
  position: relative;
  width: 100%;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 7.5px 11px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  text-align: left;
  white-space: nowrap;
  transition: background-color 0.14s ease, color 0.14s ease, transform 0.12s var(--ji-ease-out);
}
.aside-link:hover {
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}
.aside-link:active {
  transform: scale(0.985);
}
.aside-link.active {
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
  font-weight: 600;
}
.aside-link.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 8px;
  bottom: 8px;
  width: 2.5px;
  border-radius: 0 2px 2px 0;
  background: var(--ji-accent);
}
.al-icon {
  font-size: 16px;
  flex-shrink: 0;
}
.aside-foot {
  padding-top: 12px;
  border-top: 1px solid var(--ji-border);
}
.back-portal-btn {
  width: 100%;
  height: 38px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 13.5px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.back-portal-btn:hover {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}
.back-portal-btn:active {
  transform: scale(0.98);
}

.admin-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.admin-header {
  position: sticky;
  top: 0;
  z-index: 20;
  height: 64px;
  padding: 0 40px;
  background: rgba(250, 249, 245, 0.92);
  backdrop-filter: blur(14px) saturate(135%);
  -webkit-backdrop-filter: blur(14px) saturate(135%);
  border-bottom: 1px solid var(--ji-border);
  box-shadow: 0 4px 16px -14px rgba(20, 20, 19, 0.12);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.header-left {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
  color: var(--ji-ink);
  white-space: nowrap;
}
.hl-muted,
.hl-sep {
  color: var(--ji-text-tertiary);
}
.hl-current {
  font-weight: 600;
  color: var(--ji-ink);
}
.header-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}
.operator-name {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ji-ink);
}
.role-badge {
  padding: 3px 9px;
  border-radius: 4px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border-strong);
  color: var(--ji-text-secondary);
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
}
.admin-main {
  padding: 18px 32px 48px;
  min-width: 0;
  max-width: 100%;
  overflow-x: hidden;
}
.admin-main-inner {
  max-width: 1440px;
  margin: 0 auto;
}
.admin-main.fit-viewport {
  height: calc(100vh - 64px);
  height: calc(100dvh - 64px);
  padding: 16px 28px 18px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.admin-main-inner.fit-viewport {
  width: 100%;
  max-width: 1520px;
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
@media (max-width: 1024px), (max-height: 600px) {
  .admin-main.fit-viewport {
    height: auto;
    overflow: visible;
    padding: 18px 20px 36px;
  }
  .admin-main-inner.fit-viewport {
    height: auto;
  }
}
</style>
