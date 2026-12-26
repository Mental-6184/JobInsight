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
  gap: 2px;
  padding: 3px;
  border-radius: 10px;
  background: rgba(20, 20, 19, 0.045);
  border: 1px solid rgba(20, 20, 19, 0.06);
  margin-bottom: 16px;
  flex-wrap: wrap;
}
.ji-subtab {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 14px;
  border-radius: 7px;
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  white-space: nowrap;
  transition: background-color 0.14s ease, color 0.14s ease, box-shadow 0.14s ease;
}
.ji-subtab:hover {
  color: var(--ji-ink);
}
.ji-subtab.active {
  background: #ffffff;
  color: var(--ji-ink);
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(20, 20, 19, 0.08), 0 0 0 1px rgba(20, 20, 19, 0.04);
}
.ji-subtab-badge {
  font-style: normal;
  font-size: 9.5px;
  font-weight: 700;
  letter-spacing: 0.04em;
  padding: 1px 5px;
  border-radius: 4px;
  background: rgba(201, 100, 66, 0.12);
  color: #c96442;
}
</style>
