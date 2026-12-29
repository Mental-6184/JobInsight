<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'

export interface SubTabItem {
  label: string
  to: string
  badge?: string
}

defineProps<{
  items: SubTabItem[]
}>()

const route = useRoute()
const barRef = ref<HTMLElement | null>(null)
const lineStyle = ref<{ transform: string; width: string; opacity: number }>({
  transform: 'translateX(0px)',
  width: '0px',
  opacity: 0
})

function syncIndicator() {
  nextTick(() => {
    const bar = barRef.value
    if (!bar) return
    const activeEl = bar.querySelector<HTMLElement>('.ji-subtab.active')
    if (!activeEl) {
      lineStyle.value = { ...lineStyle.value, opacity: 0 }
      return
    }
    const barRect = bar.getBoundingClientRect()
    const elRect = activeEl.getBoundingClientRect()
    lineStyle.value = {
      transform: `translateX(${elRect.left - barRect.left}px)`,
      width: `${elRect.width}px`,
      opacity: 1
    }
  })
}

watch(() => route.path, syncIndicator)
onMounted(() => {
  syncIndicator()
  window.addEventListener('resize', syncIndicator, { passive: true })
})
onUnmounted(() => {
  window.removeEventListener('resize', syncIndicator)
})
</script>

<template>
  <div ref="barRef" class="ji-subtabs-bar" role="tablist">
    <router-link
      v-for="item in items"
      :key="item.to"
      :to="item.to"
      class="ji-subtab"
      :class="{ active: route.path === item.to }"
      :aria-selected="route.path === item.to"
      role="tab"
    >
      <span>{{ item.label }}</span>
      <em v-if="item.badge" class="ji-subtab-badge">{{ item.badge }}</em>
    </router-link>
    <span class="ji-subtabs-indicator" :style="lineStyle" aria-hidden="true" />
  </div>
</template>

<style scoped>
.ji-subtabs-bar {
  position: relative;
  display: flex;
  align-items: center;
  width: 100%;
  gap: 28px;
  padding: 0;
  border-bottom: 1px solid var(--ji-border);
  margin-bottom: 26px;
  flex-wrap: wrap;
}
.ji-subtabs-indicator {
  position: absolute;
  left: 0;
  bottom: -1px;
  height: 2px;
  background: var(--ji-ink);
  border-radius: 1px 1px 0 0;
  pointer-events: none;
  transition:
    transform 0.26s var(--ji-ease-out),
    width 0.26s var(--ji-ease-out),
    opacity 0.16s ease;
}
.ji-subtab {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 10px 2px 13px;
  font-size: 14.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  white-space: nowrap;
  transition: color 0.15s ease;
}
.ji-subtab:hover {
  color: var(--ji-ink);
}
.ji-subtab.active {
  color: var(--ji-ink);
  font-weight: 600;
}
.ji-subtab-badge {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.03em;
  padding: 2px 6px;
  border-radius: 3px;
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
}
</style>
