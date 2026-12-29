<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { getCommunityUnreadApi } from '@/api/community'

const route = useRoute()
const unreadMessages = ref(0)
const pendingFriends = ref(0)

async function refreshCounts() {
  try {
    const res = await getCommunityUnreadApi()
    unreadMessages.value = res.unreadMessages || 0
    pendingFriends.value = res.pendingFriends || 0
  } catch {
    // ignore
  }
}

onMounted(() => {
  refreshCounts()
  window.addEventListener('ji-community-unread-refresh', refreshCounts)
})

onUnmounted(() => {
  window.removeEventListener('ji-community-unread-refresh', refreshCounts)
})
</script>

<template>
  <div class="ji-comm-subbar">
    <div class="ji-comm-subbar-inner constrained">
      <nav class="jcs-nav" aria-label="职析社区导航">
        <router-link to="/community" class="jcs-link" :class="{ active: route.path === '/community' }">
          <span>动态广场</span>
        </router-link>
        <router-link
          to="/community/chat"
          class="jcs-link"
          :class="{ active: route.path.startsWith('/community/chat') }"
        >
          <span>消息与通讯录</span>
          <em v-if="unreadMessages + pendingFriends > 0" class="jcs-count">
            {{ unreadMessages + pendingFriends > 99 ? '99+' : unreadMessages + pendingFriends }}
          </em>
        </router-link>
      </nav>
      <div class="jcs-right">
        <router-link
          v-if="route.path === '/community'"
          :to="{ path: '/community/chat', query: { tab: pendingFriends > 0 ? 'contacts' : 'discover' } }"
          class="jcs-quick-btn"
        >
          {{ pendingFriends > 0 ? `处理好友申请 (${pendingFriends}) →` : '找同学 / 发起私聊 →' }}
        </router-link>
        <router-link
          v-else
          to="/community"
          class="jcs-quick-btn"
        >
          返回动态广场 →
        </router-link>
      </div>
    </div>
  </div>
</template>

<style scoped>
.ji-comm-subbar {
  position: relative;
  z-index: 120;
  height: 52px;
  width: 100%;
  background: var(--ji-bg);
  border-bottom: 1px solid var(--ji-border);
  flex-shrink: 0;
}
.ji-comm-subbar-inner {
  height: 100%;
  padding: 0 36px;
  display: flex;
  align-items: stretch;
  justify-content: space-between;
  gap: 16px;
}
.ji-comm-subbar-inner.constrained {
  max-width: 1380px;
  margin: 0 auto;
}
.jcs-nav {
  display: flex;
  align-items: stretch;
  gap: 28px;
}
.jcs-link {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 14px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  white-space: nowrap;
  transition: color 0.15s ease;
}
.jcs-link:hover {
  color: var(--ji-ink);
}
.jcs-link.active {
  color: var(--ji-ink);
  font-weight: 600;
}
.jcs-link.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  background: var(--ji-accent);
}
.jcs-count {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-variant-numeric: tabular-nums;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 4px;
  background: var(--ji-accent);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.jcs-right {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}
.jcs-quick-btn {
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  padding: 5px 11px;
  border-radius: 5px;
  border: 1px solid var(--ji-border);
  background: #ffffff;
  white-space: nowrap;
  transition: border-color 0.14s ease, color 0.14s ease;
}
.jcs-quick-btn:hover {
  border-color: var(--ji-ink);
  color: var(--ji-ink);
}
@media (max-width: 768px) {
  .ji-comm-subbar-inner { padding: 0 20px; }
  .jcs-right { display: none; }
}
</style>
