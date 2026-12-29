<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue'

export interface SegmentOption {
  label: string
  value: string
  badge?: string | number
}

const props = withDefaults(
  defineProps<{
    modelValue: string
    options: SegmentOption[]
    size?: 'sm' | 'md'
    ariaLabel?: string
  }>(),
  {
    size: 'md',
    ariaLabel: '视图切换'
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
}>()

const trackRef = ref<HTMLElement | null>(null)
const btnRefs = ref<Array<HTMLButtonElement | null>>([])
const thumbStyle = ref<{ transform: string; width: string; opacity: number }>({
  transform: 'translateX(0px)',
  width: '0px',
  opacity: 0
})

function setBtnRef(el: unknown, index: number) {
  btnRefs.value[index] = el as HTMLButtonElement | null
}

function updateThumb() {
  const idx = props.options.findIndex((o) => o.value === props.modelValue)
  const target = idx >= 0 ? btnRefs.value[idx] : null
  if (!target) {
    thumbStyle.value = { transform: 'translateX(0px)', width: '0px', opacity: 0 }
    return
  }
  thumbStyle.value = {
    transform: `translateX(${target.offsetLeft}px)`,
    width: `${target.offsetWidth}px`,
    opacity: 1
  }
}

function select(val: string) {
  if (val !== props.modelValue) {
    emit('update:modelValue', val)
  }
}

function onKeydown(e: KeyboardEvent, index: number) {
  if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return
  e.preventDefault()
  const delta = e.key === 'ArrowRight' ? 1 : -1
  const nextIdx = (index + delta + props.options.length) % props.options.length
  const nextOpt = props.options[nextIdx]
  if (nextOpt) {
    select(nextOpt.value)
    btnRefs.value[nextIdx]?.focus()
  }
}

let ro: ResizeObserver | null = null

onMounted(() => {
  nextTick(updateThumb)
  if (typeof ResizeObserver !== 'undefined' && trackRef.value) {
    ro = new ResizeObserver(() => updateThumb())
    ro.observe(trackRef.value)
  }
})

onUnmounted(() => {
  ro?.disconnect()
})

watch(
  () => [props.modelValue, props.options.length],
  () => nextTick(updateThumb),
  { flush: 'post' }
)
</script>

<template>
  <div
    ref="trackRef"
    class="ji-segmented"
    :class="`size-${size}`"
    role="tablist"
    :aria-label="ariaLabel"
  >
    <span class="ji-segmented-thumb" :style="thumbStyle" aria-hidden="true" />
    <button
      v-for="(opt, idx) in options"
      :key="opt.value"
      :ref="(el) => setBtnRef(el, idx)"
      type="button"
      role="tab"
      class="ji-segmented-item"
      :class="{ active: opt.value === modelValue }"
      :aria-selected="opt.value === modelValue"
      :tabindex="opt.value === modelValue ? 0 : -1"
      @click="select(opt.value)"
      @keydown="onKeydown($event, idx)"
    >
      <slot name="icon" :option="opt" />
      <span class="ji-segmented-label">{{ opt.label }}</span>
      <span v-if="opt.badge !== undefined && opt.badge !== ''" class="ji-segmented-badge">{{ opt.badge }}</span>
    </button>
  </div>
</template>

<style scoped>
.ji-segmented {
  position: relative;
  display: inline-flex;
  align-items: center;
  padding: 3px;
  border-radius: 9px;
  background: var(--ji-bg-subtle, #f3f1ea);
  border: 1px solid var(--ji-border, #e8e6dc);
  user-select: none;
  gap: 2px;
}

.ji-segmented-thumb {
  position: absolute;
  top: 3px;
  bottom: 3px;
  left: 0;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.08);
  box-shadow: 0 1px 3px rgba(20, 20, 19, 0.06), inset 0 1px 0 rgba(255, 255, 255, 0.9);
  transition:
    transform 0.34s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1)),
    width 0.3s var(--ji-ease-out, cubic-bezier(0.22, 1, 0.36, 1)),
    opacity 0.16s ease;
  pointer-events: none;
  will-change: transform, width;
}

.ji-segmented-item {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  border: none;
  background: transparent;
  color: var(--ji-ink-secondary, #5e5d59);
  font-family: inherit;
  font-weight: 500;
  border-radius: 6px;
  cursor: pointer;
  white-space: nowrap;
  transition: color 0.18s ease, transform 0.12s ease;
}

.ji-segmented.size-md .ji-segmented-item {
  padding: 6px 13px;
  font-size: 13px;
}

.ji-segmented.size-sm .ji-segmented-item {
  padding: 4px 10px;
  font-size: 12px;
}

.ji-segmented-item:hover:not(.active) {
  color: var(--ji-ink, #141413);
}

.ji-segmented-item:active {
  transform: scale(0.97);
}

.ji-segmented-item.active {
  color: var(--ji-ink, #141413);
  font-weight: 600;
}

.ji-segmented-badge {
  font-family: var(--ji-font-mono, 'JetBrains Mono', monospace);
  font-size: 10px;
  font-weight: 600;
  padding: 1px 5px;
  border-radius: 4px;
  background: rgba(201, 100, 66, 0.12);
  color: var(--ji-accent, #c96442);
  line-height: 1.3;
}

@media (prefers-reduced-motion: reduce) {
  .ji-segmented-thumb {
    transition: none;
  }
}
</style>
