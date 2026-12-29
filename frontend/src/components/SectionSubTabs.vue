<script setup lang="ts">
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
</script>

<template>
  <div class="ji-subtabs-bar" role="tablist">
    <router-link
      v-for="item in items"
      :key="item.to"
      :to="item.to"
      class="ji-subtab"
      :class="{ active: route.path === item.to }"
      role="tab"
    >
      <span>{{ item.label }}</span>
      <em v-if="item.badge" class="ji-subtab-badge">{{ item.badge }}</em>
    </router-link>
  </div>
</template>

<style scoped>
.ji-subtabs-bar {
  display: flex;
  align-items: center;
  width: 100%;
  gap: 28px;
  padding: 0;
  border-bottom: 1px solid var(--ji-border);
  margin-bottom: 26px;
  flex-wrap: wrap;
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
.ji-subtab.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  background: var(--ji-ink);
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
