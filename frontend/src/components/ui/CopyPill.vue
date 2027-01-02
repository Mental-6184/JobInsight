<script setup lang="ts">
import { onUnmounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { copyToClipboard } from '@/utils/clipboard'

const props = withDefaults(
  defineProps<{
    text: string
    prefix?: string
    toastText?: string
    size?: 'sm' | 'md'
  }>(),
  {
    prefix: '',
    toastText: '',
    size: 'md'
  }
)

const copied = ref(false)
let timer: ReturnType<typeof setTimeout> | null = null

async function handleCopy() {
  if (!props.text) return
  const ok = await copyToClipboard(props.text)
  if (!ok) {
    ElMessage.warning('当前环境不支持自动复制，请手动选择文本复制')
    return
  }
  copied.value = true
  if (timer) clearTimeout(timer)
  timer = setTimeout(() => {
    copied.value = false
  }, 1800)
  if (props.toastText) {
    ElMessage.success(props.toastText)
  }
}

onUnmounted(() => {
  if (timer) clearTimeout(timer)
})
</script>

<template>
  <button
    type="button"
    class="ji-copy-pill"
    :class="[`size-${size}`, { copied }]"
    :title="`点击复制：${text}`"
    @click.stop="handleCopy"
  >
    <span v-if="prefix" class="ji-cp-prefix">{{ prefix }}</span>
    <code class="ji-cp-code">{{ text }}</code>
    <span class="ji-cp-icon" aria-hidden="true">
      <Transition name="ji-cp-swap" mode="out-in">
        <svg v-if="copied" key="ok" viewBox="0 0 16 16" fill="none" class="ji-cp-svg ok">
          <path
            d="M3.2 8.4L6.5 11.6L12.8 4.6"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
        <svg v-else key="copy" viewBox="0 0 16 16" fill="none" class="ji-cp-svg">
          <rect x="5.5" y="5.5" width="8" height="8" rx="1.6" stroke="currentColor" stroke-width="1.4" />
          <path
            d="M3.8 10.5H3.3C2.6 10.5 2 9.9 2 9.2V3.3C2 2.6 2.6 2 3.3 2H9.2C9.9 2 10.5 2.6 10.5 3.3V3.8"
            stroke="currentColor"
            stroke-width="1.4"
            stroke-linecap="round"
          />
        </svg>
      </Transition>
    </span>
  </button>
</template>

<style scoped>
.ji-copy-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  border-radius: 7px;
  border: 1px solid var(--ji-border, #e8e6dc);
  background: var(--ji-bg-subtle, #f7f6f1);
  color: var(--ji-ink, #141413);
  cursor: pointer;
  max-width: 100%;
  transition:
    background-color 0.2s ease,
    border-color 0.2s ease,
    color 0.2s ease,
    transform 0.14s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-copy-pill.size-md {
  padding: 5px 10px;
  font-size: 12.5px;
}

.ji-copy-pill.size-sm {
  padding: 3px 8px;
  font-size: 12px;
}

.ji-copy-pill:hover {
  background: #ffffff;
  border-color: #d2cfc2;
}

.ji-copy-pill:active {
  transform: scale(0.97);
}

.ji-copy-pill.copied {
  background: rgba(43, 107, 86, 0.08);
  border-color: rgba(43, 107, 86, 0.35);
  color: var(--ji-emerald, #2b6b56);
}

.ji-cp-prefix {
  color: var(--ji-ink-muted, #87867f);
  font-family: var(--ji-font-mono, 'JetBrains Mono', monospace);
  user-select: none;
}

.ji-cp-code {
  font-family: var(--ji-font-mono, 'JetBrains Mono', monospace);
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ji-cp-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 15px;
  height: 15px;
  flex-shrink: 0;
  color: var(--ji-ink-muted, #87867f);
}

.ji-copy-pill.copied .ji-cp-icon {
  color: var(--ji-emerald, #2b6b56);
}

.ji-cp-svg {
  width: 14px;
  height: 14px;
}

.ji-cp-swap-enter-active,
.ji-cp-swap-leave-active {
  transition: opacity 0.14s ease, transform 0.18s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-cp-swap-enter-from,
.ji-cp-swap-leave-to {
  opacity: 0;
  transform: scale(0.65);
}

@media (prefers-reduced-motion: reduce) {
  .ji-copy-pill,
  .ji-cp-swap-enter-active,
  .ji-cp-swap-leave-active {
    transition: none;
  }
}
</style>
