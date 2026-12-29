<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'

export type MorphState = 'idle' | 'loading' | 'success'

const props = withDefaults(
  defineProps<{
    state?: MorphState
    label: string
    loadingLabel?: string
    successLabel?: string
    variant?: 'primary' | 'secondary' | 'accent' | 'ghost'
    size?: 'sm' | 'md'
    disabled?: boolean
    autoResetMs?: number
  }>(),
  {
    state: 'idle',
    loadingLabel: '处理中...',
    successLabel: '已完成',
    variant: 'secondary',
    size: 'md',
    disabled: false,
    autoResetMs: 0
  }
)

const emit = defineEmits<{
  (e: 'click', ev: MouseEvent): void
  (e: 'reset'): void
}>()

const internalState = ref<MorphState>(props.state)
let timer: ReturnType<typeof setTimeout> | null = null

watch(
  () => props.state,
  (val) => {
    internalState.value = val
    if (timer) {
      clearTimeout(timer)
      timer = null
    }
    if (val === 'success' && props.autoResetMs > 0) {
      timer = setTimeout(() => {
        internalState.value = 'idle'
        emit('reset')
      }, props.autoResetMs)
    }
  }
)

onUnmounted(() => {
  if (timer) clearTimeout(timer)
})

const currentLabel = computed(() => {
  if (internalState.value === 'loading') return props.loadingLabel
  if (internalState.value === 'success') return props.successLabel
  return props.label
})

function onClick(ev: MouseEvent) {
  if (props.disabled || internalState.value === 'loading') return
  emit('click', ev)
}
</script>

<template>
  <button
    type="button"
    class="ji-morph-btn"
    :class="[`variant-${variant}`, `size-${size}`, `is-${internalState}`]"
    :disabled="disabled || internalState === 'loading'"
    :aria-busy="internalState === 'loading'"
    @click="onClick"
  >
    <Transition name="ji-morph-swap" mode="out-in">
      <span :key="internalState" class="ji-morph-inner">
        <span v-if="internalState === 'loading'" class="ji-morph-spinner" aria-hidden="true" />
        <svg
          v-else-if="internalState === 'success'"
          class="ji-morph-check"
          viewBox="0 0 16 16"
          fill="none"
          aria-hidden="true"
        >
          <path
            d="M3.2 8.4L6.5 11.6L12.8 4.6"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
        <slot v-else name="icon" />
        <span class="ji-morph-text">{{ currentLabel }}</span>
      </span>
    </Transition>
  </button>
</template>

<style scoped>
.ji-morph-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 7px;
  font-family: inherit;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  border: 1px solid var(--ji-border, #e8e6dc);
  transition:
    background-color 0.22s ease,
    border-color 0.22s ease,
    color 0.22s ease,
    box-shadow 0.22s ease,
    transform 0.14s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-morph-btn.size-md {
  padding: 7px 14px;
  font-size: 13px;
  min-height: 34px;
}

.ji-morph-btn.size-sm {
  padding: 5px 11px;
  font-size: 12px;
  min-height: 28px;
}

.ji-morph-btn.variant-primary {
  background: var(--ji-ink, #141413);
  border-color: var(--ji-ink, #141413);
  color: #ffffff;
}
.ji-morph-btn.variant-primary:hover:not(:disabled) {
  background: #2b2b29;
  box-shadow: 0 3px 10px rgba(20, 20, 19, 0.14);
}

.ji-morph-btn.variant-accent {
  background: var(--ji-accent, #c96442);
  border-color: var(--ji-accent, #c96442);
  color: #ffffff;
}
.ji-morph-btn.variant-accent:hover:not(:disabled) {
  background: #b55434;
  box-shadow: 0 3px 10px rgba(201, 100, 66, 0.22);
}

.ji-morph-btn.variant-secondary {
  background: #ffffff;
  border-color: var(--ji-border, #e8e6dc);
  color: var(--ji-ink, #141413);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.9);
}
.ji-morph-btn.variant-secondary:hover:not(:disabled) {
  background: var(--ji-bg-subtle, #f3f1ea);
  border-color: #d6d3c7;
}

.ji-morph-btn.variant-ghost {
  background: transparent;
  border-color: transparent;
  color: var(--ji-ink-secondary, #5e5d59);
}
.ji-morph-btn.variant-ghost:hover:not(:disabled) {
  background: var(--ji-bg-subtle, #f3f1ea);
  color: var(--ji-ink, #141413);
}

.ji-morph-btn.is-success {
  background: rgba(43, 107, 86, 0.1);
  border-color: rgba(43, 107, 86, 0.35);
  color: var(--ji-emerald, #2b6b56);
}
.ji-morph-btn.variant-primary.is-success,
.ji-morph-btn.variant-accent.is-success {
  background: var(--ji-emerald, #2b6b56);
  border-color: var(--ji-emerald, #2b6b56);
  color: #ffffff;
}

.ji-morph-btn:active:not(:disabled) {
  transform: scale(0.97);
}
.ji-morph-btn:disabled {
  opacity: 0.65;
  cursor: not-allowed;
}

.ji-morph-inner {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.ji-morph-spinner {
  width: 13px;
  height: 13px;
  border-radius: 50%;
  border: 2px solid currentColor;
  border-right-color: transparent;
  animation: ji-spin 0.65s linear infinite;
}

.ji-morph-check {
  width: 14px;
  height: 14px;
  animation: ji-pop-in 0.28s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-morph-swap-enter-active,
.ji-morph-swap-leave-active {
  transition: opacity 0.16s ease, transform 0.2s var(--ji-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.ji-morph-swap-enter-from {
  opacity: 0;
  transform: translateY(5px) scale(0.96);
}
.ji-morph-swap-leave-to {
  opacity: 0;
  transform: translateY(-5px) scale(0.96);
}

@keyframes ji-spin {
  to {
    transform: rotate(360deg);
  }
}
@keyframes ji-pop-in {
  0% {
    transform: scale(0.5);
    opacity: 0;
  }
  100% {
    transform: scale(1);
    opacity: 1;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ji-morph-btn,
  .ji-morph-swap-enter-active,
  .ji-morph-swap-leave-active,
  .ji-morph-check {
    transition: none;
    animation: none;
  }
}
</style>
