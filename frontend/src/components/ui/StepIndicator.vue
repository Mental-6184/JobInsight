<script setup lang="ts">
export interface StepItem {
  label: string
}

defineProps<{
  steps: StepItem[]
  current: number // 1-based
}>()
</script>

<template>
  <ol class="ji-steps" aria-label="步骤进度">
    <li
      v-for="(s, idx) in steps"
      :key="s.label"
      class="ji-step"
      :class="{
        done: idx + 1 < current,
        active: idx + 1 === current
      }"
    >
      <span class="ji-step-dot" aria-hidden="true">
        <svg v-if="idx + 1 < current" viewBox="0 0 14 14" fill="none" class="ji-step-check">
          <path
            d="M3 7.3L5.8 10L11 4.2"
            stroke="currentColor"
            stroke-width="1.9"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
        <span v-else>{{ idx + 1 }}</span>
      </span>
      <span class="ji-step-label">{{ s.label }}</span>
      <span v-if="idx < steps.length - 1" class="ji-step-line" aria-hidden="true">
        <span class="ji-step-line-fill" :class="{ filled: idx + 1 < current }" />
      </span>
    </li>
  </ol>
</template>

<style scoped>
.ji-steps {
  display: flex;
  align-items: center;
  list-style: none;
  margin: 0;
  padding: 0;
  gap: 8px;
}

.ji-step {
  display: flex;
  align-items: center;
  gap: 7px;
  flex: 1;
  min-width: 0;
}

.ji-step:last-child {
  flex: 0 0 auto;
}

.ji-step-dot {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-family: var(--ji-font-mono, 'JetBrains Mono', monospace);
  font-size: 11px;
  font-weight: 600;
  background: var(--ji-bg-subtle, #f3f1ea);
  border: 1px solid var(--ji-border, #e8e6dc);
  color: var(--ji-ink-muted, #87867f);
  transition:
    background-color 0.24s ease,
    border-color 0.24s ease,
    color 0.24s ease,
    transform 0.24s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-step.active .ji-step-dot {
  background: var(--ji-accent, #c96442);
  border-color: var(--ji-accent, #c96442);
  color: #ffffff;
  transform: scale(1.06);
}

.ji-step.done .ji-step-dot {
  background: var(--ji-emerald, #2b6b56);
  border-color: var(--ji-emerald, #2b6b56);
  color: #ffffff;
}

.ji-step-check {
  width: 12px;
  height: 12px;
}

.ji-step-label {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-ink-muted, #87867f);
  white-space: nowrap;
  transition: color 0.2s ease;
}

.ji-step.active .ji-step-label {
  color: var(--ji-ink, #141413);
  font-weight: 600;
}

.ji-step.done .ji-step-label {
  color: var(--ji-emerald, #2b6b56);
}

.ji-step-line {
  flex: 1;
  height: 2px;
  border-radius: 2px;
  background: var(--ji-border, #e8e6dc);
  overflow: hidden;
  min-width: 16px;
}

.ji-step-line-fill {
  display: block;
  width: 100%;
  height: 100%;
  background: var(--ji-emerald, #2b6b56);
  transform: scaleX(0);
  transform-origin: left center;
  transition: transform 0.34s var(--ji-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}

.ji-step-line-fill.filled {
  transform: scaleX(1);
}

@media (prefers-reduced-motion: reduce) {
  .ji-step-dot,
  .ji-step-line-fill {
    transition: none;
  }
}
</style>
