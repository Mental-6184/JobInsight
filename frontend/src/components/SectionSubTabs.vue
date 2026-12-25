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
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px;
  border-radius: 12px;
  background: #f2f0ea;
  border: 1px solid rgba(20, 20, 19, 0.08);
  margin-bottom: 18px;
  flex-wrap: wrap;
}
.ji-subtab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 7px 14px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  white-space: nowrap;
  transition: background-color 0.16s ease, color 0.16s ease, box-shadow 0.16s ease;
}
.ji-subtab:hover {
  color: var(--ji-ink);
}
.ji-subtab.active {
  background: #ffffff;
  color: var(--ji-ink);
  font-weight: 600;
  box-shadow: 0 1px 3px rgba(20, 20, 19, 0.08);
}
.ji-subtab-badge {
  font-style: normal;
  font-size: 10px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 999px;
  background: #fdf2ec;
  color: #c96442;
}
</style>
