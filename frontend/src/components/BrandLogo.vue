<script setup lang="ts">
withDefaults(
  defineProps<{
    size?: number
    showBadge?: boolean
  }>(),
  {
    size: 32,
    showBadge: false
  }
)
</script>

<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 64 64"
    fill="none"
    xmlns="http://www.w3.org/2000/svg"
    class="ji-brand-svg"
    role="img"
    aria-label="JobInsight 职析品牌标识"
  >
    <!-- 极简深炭黑圆角方章 -->
    <rect width="64" height="64" rx="16" fill="#141413" />
    <!-- 精密指南菱环（寓意职业坐标与洞察） -->
    <path
      d="M32 14L48 32L32 50L16 32L32 14Z"
      stroke="#FAF9F5"
      stroke-width="2.4"
      stroke-linejoin="round"
      stroke-opacity="0.92"
    />
    <!-- 向右上跃升的折线箭头（寓意职业成长轨迹） -->
    <path
      d="M23 36L30 29L35 34L42.5 23.5"
      stroke="#FAF9F5"
      stroke-width="2.8"
      stroke-linecap="round"
      stroke-linejoin="round"
    />
    <!-- 唯一克制的陶土红高光节点（Anthropic 高级感点睛） -->
    <circle cx="42.5" cy="23.5" r="4.2" fill="#C96442" />
    <circle v-if="showBadge" cx="48" cy="16" r="3.6" fill="#C96442" stroke="#141413" stroke-width="2" />
  </svg>
</template>

<style scoped>
.ji-brand-svg {
  display: block;
  flex-shrink: 0;
}
</style>
