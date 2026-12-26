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
  Headset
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

const navItems = computed(() => {
  const items = [
    { path: '/admin', label: '概览看板', icon: DataAnalysis, visible: true },
    { path: '/admin/jobs', label: '岗位管理', icon: Briefcase, visible: true },
    { path: '/admin/sync', label: '数据同步', icon: Refresh, visible: true },
    { path: '/admin/interviews', label: '面经管理', icon: ChatLineSquare, visible: authStore.isOperator },
    { path: '/admin/content', label: '公告敏感词', icon: Bell, visible: authStore.isOperator },
    { path: '/admin/music', label: '背景音乐', icon: Headset, visible: authStore.isOperator },
    { path: '/admin/users', label: '用户权限', icon: User, visible: authStore.isAdmin },
    { path: '/admin/ai', label: 'AI 配置', icon: MagicStick, visible: authStore.isAdmin },
    { path: '/admin/audit', label: '审计参数', icon: Lock, visible: authStore.isAdmin }
  ]
  return items.filter((i) => i.visible)
})
</script>

<template>
  <div class="admin-shell">
    <aside class="admin-aside">
      <div class="aside-brand" @click="router.push('/explore')">
        <BrandLogo :size="30" :show-badge="false" />
        <div class="ab-text">
          <div class="brand-title">职析控制台</div>
          <div class="brand-sub">{{ roleDisplay }}</div>
        </div>
      </div>

      <nav class="aside-nav">
        <button
          v-for="item in navItems"
          :key="item.path"
          type="button"
          class="aside-link"
          :class="{ active: route.path === item.path }"
          @click="router.push(item.path)"
        >
          <el-icon class="al-icon"><component :is="item.icon" /></el-icon>
          <span>{{ item.label }}</span>
        </button>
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
          <span class="hl-muted">控制台</span>
          <span class="hl-sep">/</span>
          <strong>{{ authStore.user?.nickname || authStore.user?.username }}</strong>
          <span class="role-pill">{{ roleDisplay }}</span>
        </div>
        <div class="header-actions">
          <el-button @click="router.push('/explore')">前台门户</el-button>
        </div>
      </header>

      <main class="admin-main">
        <router-view v-slot="{ Component }">
          <transition name="ji-page" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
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
  width: 204px;
  flex-shrink: 0;
  background: var(--ji-surface);
  border-right: 1px solid var(--ji-border);
  padding: 16px 12px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.aside-brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 10px 14px;
  border-bottom: 1px solid var(--ji-border);
  cursor: pointer;
}
.ab-text {
  min-width: 0;
}
.brand-title {
  font-weight: 700;
  font-size: 14.5px;
  color: var(--ji-ink);
}
.brand-sub {
  font-size: 11px;
  color: var(--ji-text-secondary);
  margin-top: 1px;
}
.aside-nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  overflow-y: auto;
}
.aside-link {
  position: relative;
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  text-align: left;
  white-space: nowrap;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.aside-link:hover {
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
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
  background: #c96442;
}
.al-icon {
  font-size: 15px;
  flex-shrink: 0;
}
.aside-foot {
  padding-top: 10px;
  border-top: 1px solid var(--ji-border);
}
.back-portal-btn {
  width: 100%;
  height: 34px;
  border-radius: 8px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  cursor: pointer;
}
.back-portal-btn:hover {
  background: var(--ji-ink);
  color: #faf9f5;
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
  height: 58px;
  padding: 0 28px;
  background: rgba(250, 249, 245, 0.94);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.header-left {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--ji-ink);
  white-space: nowrap;
}
.hl-muted,
.hl-sep {
  color: var(--ji-text-tertiary);
}
.role-pill {
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
  font-size: 11px;
  font-weight: 600;
}
.header-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}
.admin-main {
  padding: 24px 28px 48px;
  min-width: 0;
  max-width: 100%;
  overflow-x: hidden;
}
</style>
