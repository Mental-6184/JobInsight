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
    <div class="ji-comm-subbar-inner">
      <nav class="jcs-nav" aria-label="职析社区导航">
        <router-link to="/community" class="jcs-link" :class="{ active: route.path === '/community' }">
          聊天广场
        </router-link>
        <router-link to="/community/chat" class="jcs-link" :class="{ active: route.path === '/community/chat' }">
          好友私聊
          <em v-if="unreadMessages > 0" class="jcs-count">{{ unreadMessages > 99 ? '99+' : unreadMessages }}</em>
        </router-link>
        <router-link to="/community/friends" class="jcs-link" :class="{ active: route.path === '/community/friends' }">
          好友通讯录
          <em v-if="pendingFriends > 0" class="jcs-count">{{ pendingFriends > 99 ? '99+' : pendingFriends }}</em>
        </router-link>
      </nav>
      <span class="jcs-hint">职析社区 · 支持表情 / 粘贴截图 / Offer 与面经转发</span>
    </div>
  </div>
</template>

<style scoped>
.ji-comm-subbar {
  position: relative;
  z-index: 120;
  height: 46px;
  width: 100%;
  background: rgba(246, 244, 238, 0.96);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border-bottom: 1px solid rgba(20, 20, 19, 0.08);
  flex-shrink: 0;
}
.ji-comm-subbar-inner {
  height: 100%;
  padding: 0 28px;
  display: flex;
  align-items: stretch;
  justify-content: space-between;
  gap: 16px;
}
.jcs-nav {
  display: flex;
  align-items: stretch;
  gap: 24px;
}
.jcs-link {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 500;
  color: #7c7b74;
  white-space: nowrap;
  transition: color 0.15s ease;
}
.jcs-link:hover {
  color: #141413;
}
.jcs-link.active {
  color: #141413;
  font-weight: 600;
}
.jcs-link.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 2px;
  background: #141413;
}
.jcs-count {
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
.jcs-hint {
  display: inline-flex;
  align-items: center;
  font-size: 11.5px;
  color: #9b9991;
  white-space: nowrap;
}
@media (max-width: 720px) {
  .jcs-hint { display: none; }
}
</style>
