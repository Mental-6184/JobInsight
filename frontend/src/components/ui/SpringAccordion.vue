<script setup lang="ts">
import { ref, watch } from 'vue'

const props = withDefaults(
  defineProps<{
    title: string
    subtitle?: string
    defaultOpen?: boolean
    modelValue?: boolean
  }>(),
  {
    subtitle: '',
    defaultOpen: false,
    modelValue: undefined
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
}>()

const internalOpen = ref(props.modelValue !== undefined ? props.modelValue : props.defaultOpen)

watch(
  () => props.modelValue,
  (v) => {
    if (v !== undefined) internalOpen.value = v
  }
)

function toggle() {
  const next = !internalOpen.value
  internalOpen.value = next
  emit('update:modelValue', next)
}
</script>

<template>
  <div class="ji-acc" :class="{ open: internalOpen }">
    <button
      type="button"
      class="ji-acc-trigger"
      :aria-expanded="internalOpen"
      @click="toggle"
    >
      <div class="ji-acc-titles">
        <span class="ji-acc-title">{{ title }}</span>
        <span v-if="subtitle" class="ji-acc-sub">{{ subtitle }}</span>
      </div>
      <svg class="ji-acc-chevron" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <path
          d="M4 6L8 10L12 6"
          stroke="currentColor"
          stroke-width="1.6"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
      </svg>
    </button>
    <div class="ji-acc-panel">
      <div class="ji-acc-inner">
        <slot />
      </div>
    </div>
  </div>
</template>

<style scoped>
.ji-acc {
  border: 1px solid var(--ji-border, #e8e6dc);
  border-radius: 8px;
  background: var(--ji-bg-subtle, #faf9f5);
  transition: border-color 0.2s ease, background-color 0.2s ease;
}

.ji-acc.open {
  background: #ffffff;
  border-color: #dcd9cc;
}

.ji-acc-trigger {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 14px;
  border: none;
  background: transparent;
  cursor: pointer;
  text-align: left;
  font-family: inherit;
}

.ji-acc-titles {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.ji-acc-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ji-ink, #141413);
}

.ji-acc-sub {
  font-size: 12px;
  color: var(--ji-ink-muted, #87867f);
}

.ji-acc-chevron {
  width: 15px;
  height: 15px;
  flex-shrink: 0;
  color: var(--ji-ink-muted, #87867f);
  transition: transform 0.28s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1)), color 0.2s ease;
}

.ji-acc.open .ji-acc-chevron {
  transform: rotate(180deg);
  color: var(--ji-accent, #c96442);
}

.ji-acc-panel {
  display: grid;
  grid-template-rows: 0fr;
  transition: grid-template-rows 0.3s var(--ji-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}

.ji-acc.open .ji-acc-panel {
  grid-template-rows: 1fr;
}

.ji-acc-inner {
  overflow: hidden;
  padding: 0 14px;
  opacity: 0;
  transition: opacity 0.22s ease, padding 0.28s ease;
}

.ji-acc.open .ji-acc-inner {
  padding: 0 14px 13px;
  opacity: 1;
}

@media (prefers-reduced-motion: reduce) {
  .ji-acc-panel,
  .ji-acc-inner,
  .ji-acc-chevron {
    transition: none;
  }
}
</style>
