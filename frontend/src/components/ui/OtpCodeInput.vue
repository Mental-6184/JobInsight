<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'

const props = withDefaults(
  defineProps<{
    modelValue: string
    length?: number
    disabled?: boolean
  }>(),
  {
    length: 6,
    disabled: false
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'complete', value: string): void
}>()

const inputRefs = ref<Array<HTMLInputElement | null>>([])

function setRef(el: unknown, idx: number) {
  inputRefs.value[idx] = el as HTMLInputElement | null
}

const chars = computed(() => {
  const clean = (props.modelValue || '').replace(/\D/g, '').slice(0, props.length)
  return Array.from({ length: props.length }, (_, i) => clean[i] || '')
})

function updateAt(index: number, raw: string) {
  const digits = raw.replace(/\D/g, '')
  const next = [...chars.value]

  if (!digits) {
    next[index] = ''
    emit('update:modelValue', next.join(''))
    return
  }

  // 支持单字符输入或系统自动填充多字符
  for (let i = 0; i < digits.length && index + i < props.length; i++) {
    next[index + i] = digits[i]
  }
  const joined = next.join('')
  emit('update:modelValue', joined)

  const focusIdx = Math.min(index + digits.length, props.length - 1)
  nextTick(() => {
    inputRefs.value[focusIdx]?.focus()
    inputRefs.value[focusIdx]?.select()
  })
  if (joined.length === props.length) {
    emit('complete', joined)
  }
}

function onInput(e: Event, index: number) {
  const el = e.target as HTMLInputElement
  updateAt(index, el.value)
  // 强制同步当前格仅保留单字符
  el.value = chars.value[index] || ''
}

function onKeydown(e: KeyboardEvent, index: number) {
  if (e.key === 'Backspace') {
    if (chars.value[index]) {
      const next = [...chars.value]
      next[index] = ''
      emit('update:modelValue', next.join(''))
    } else if (index > 0) {
      const next = [...chars.value]
      next[index - 1] = ''
      emit('update:modelValue', next.join(''))
      nextTick(() => inputRefs.value[index - 1]?.focus())
    }
    e.preventDefault()
  } else if (e.key === 'ArrowLeft' && index > 0) {
    e.preventDefault()
    inputRefs.value[index - 1]?.focus()
  } else if (e.key === 'ArrowRight' && index < props.length - 1) {
    e.preventDefault()
    inputRefs.value[index + 1]?.focus()
  }
}

function onPaste(e: ClipboardEvent, index: number) {
  const text = e.clipboardData?.getData('text') || ''
  const digits = text.replace(/\D/g, '')
  if (!digits) return
  e.preventDefault()
  const start = digits.length >= props.length ? 0 : index
  updateAt(start, digits)
}
</script>

<template>
  <div class="ji-otp" role="group" aria-label="6 位数字验证码">
    <input
      v-for="(ch, idx) in chars"
      :key="idx"
      :ref="(el) => setRef(el, idx)"
      class="ji-otp-cell"
      :class="{ filled: Boolean(ch) }"
      type="text"
      inputmode="numeric"
      autocomplete="one-time-code"
      maxlength="6"
      :value="ch"
      :disabled="disabled"
      :aria-label="`第 ${idx + 1} 位验证码`"
      @input="onInput($event, idx)"
      @keydown="onKeydown($event, idx)"
      @paste="onPaste($event, idx)"
      @focus="($event.target as HTMLInputElement).select()"
    />
  </div>
</template>

<style scoped>
.ji-otp {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
}

.ji-otp-cell {
  width: 100%;
  height: 46px;
  border-radius: 8px;
  border: 1px solid var(--ji-border, #e8e6dc);
  background: var(--ji-bg-subtle, #f7f6f1);
  color: var(--ji-ink, #141413);
  font-family: var(--ji-font-mono, 'JetBrains Mono', monospace);
  font-size: 20px;
  font-weight: 600;
  text-align: center;
  outline: none;
  caret-color: var(--ji-accent, #c96442);
  transition:
    border-color 0.18s ease,
    background-color 0.18s ease,
    box-shadow 0.18s ease,
    transform 0.18s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-otp-cell.filled {
  background: #ffffff;
  border-color: #d5d2c5;
}

.ji-otp-cell:focus {
  background: #ffffff;
  border-color: var(--ji-accent, #c96442);
  box-shadow: 0 0 0 3px var(--ji-ring-color, rgba(201, 100, 66, 0.18));
  transform: translateY(-1px);
}

.ji-otp-cell:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

@media (prefers-reduced-motion: reduce) {
  .ji-otp-cell {
    transition: none;
  }
}
</style>
