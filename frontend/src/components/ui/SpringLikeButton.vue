<script setup lang="ts">
import { ref } from 'vue'
import RollingNumber from './RollingNumber.vue'

const props = withDefaults(
  defineProps<{
    active: boolean
    count?: number
    label?: string
    activeLabel?: string
    disabled?: boolean
    size?: 'sm' | 'md'
  }>(),
  {
    count: undefined,
    label: '赞',
    activeLabel: '',
    disabled: false,
    size: 'sm'
  }
)

const emit = defineEmits<{
  (e: 'click', ev: MouseEvent): void
}>()

const burst = ref(false)

function handleClick(ev: MouseEvent) {
  if (props.disabled) return
  if (!props.active) {
    burst.value = false
    requestAnimationFrame(() => {
      burst.value = true
      setTimeout(() => {
        burst.value = false
      }, 480)
    })
  }
  emit('click', ev)
}
</script>

<template>
  <button
    type="button"
    class="ji-like-btn"
    :class="[`size-${size}`, { active, burst }]"
    :disabled="disabled"
    :aria-pressed="active"
    @click="handleClick"
  >
    <span class="ji-like-icon-wrap" aria-hidden="true">
      <svg class="ji-like-heart" viewBox="0 0 20 20" fill="none">
        <path
          d="M10 17.2C9.6 17.2 9.2 17.05 8.9 16.8C4.4 13.1 2 10.6 2 7.2C2 4.6 4 2.8 6.4 2.8C7.9 2.8 9.2 3.5 10 4.7C10.8 3.5 12.1 2.8 13.6 2.8C16 2.8 18 4.6 18 7.2C18 10.6 15.6 13.1 11.1 16.8C10.8 17.05 10.4 17.2 10 17.2Z"
          :fill="active ? 'currentColor' : 'none'"
          stroke="currentColor"
          stroke-width="1.65"
          stroke-linejoin="round"
        />
      </svg>
      <span class="ji-like-ring" />
    </span>
    <span v-if="active && activeLabel" class="ji-like-label">{{ activeLabel }}</span>
    <span v-else-if="label" class="ji-like-label">{{ label }}</span>
    <RollingNumber v-if="count !== undefined" :value="count" class="ji-like-count" />
  </button>
</template>

<style scoped>
.ji-like-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border-radius: 7px;
  border: 1px solid var(--ji-border, #e8e6dc);
  background: #ffffff;
  color: var(--ji-ink-secondary, #5e5d59);
  font-family: inherit;
  font-weight: 500;
  cursor: pointer;
  user-select: none;
  transition:
    background-color 0.2s ease,
    border-color 0.2s ease,
    color 0.2s ease,
    transform 0.14s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-like-btn.size-sm {
  padding: 5px 10px;
  font-size: 12.5px;
}

.ji-like-btn.size-md {
  padding: 7px 13px;
  font-size: 13px;
}

.ji-like-btn:hover:not(:disabled) {
  border-color: rgba(201, 100, 66, 0.45);
  color: var(--ji-accent, #c96442);
  background: rgba(201, 100, 66, 0.04);
}

.ji-like-btn:active:not(:disabled) {
  transform: scale(0.95);
}

.ji-like-btn.active {
  background: rgba(201, 100, 66, 0.09);
  border-color: rgba(201, 100, 66, 0.35);
  color: var(--ji-accent, #c96442);
  font-weight: 600;
}

.ji-like-icon-wrap {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 15px;
  height: 15px;
}

.ji-like-heart {
  width: 15px;
  height: 15px;
  transition: transform 0.28s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-like-btn.burst .ji-like-heart {
  animation: ji-heart-pop 0.42s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-like-ring {
  position: absolute;
  inset: -4px;
  border-radius: 50%;
  border: 1.5px solid var(--ji-accent, #c96442);
  opacity: 0;
  transform: scale(0.4);
  pointer-events: none;
}

.ji-like-btn.burst .ji-like-ring {
  animation: ji-heart-ring 0.45s ease-out;
}

.ji-like-count {
  font-family: var(--ji-font-mono, 'JetBrains Mono', monospace);
  font-size: 0.94em;
}

@keyframes ji-heart-pop {
  0% {
    transform: scale(1);
  }
  35% {
    transform: scale(1.36);
  }
  70% {
    transform: scale(0.92);
  }
  100% {
    transform: scale(1);
  }
}

@keyframes ji-heart-ring {
  0% {
    opacity: 0.75;
    transform: scale(0.5);
  }
  100% {
    opacity: 0;
    transform: scale(1.7);
  }
}

@media (prefers-reduced-motion: reduce) {
  .ji-like-btn,
  .ji-like-heart,
  .ji-like-ring {
    transition: none;
    animation: none;
  }
}
</style>
