<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    value: number
    decimals?: number
    prefix?: string
    suffix?: string
    useGrouping?: boolean
  }>(),
  {
    decimals: 0,
    prefix: '',
    suffix: '',
    useGrouping: false
  }
)

interface CharToken {
  key: string
  char: string
  isDigit: boolean
  digit: number
}

const formatted = computed(() => {
  const safe = Number.isFinite(props.value) ? props.value : 0
  if (props.useGrouping) {
    return safe.toLocaleString('zh-CN', {
      minimumFractionDigits: props.decimals,
      maximumFractionDigits: props.decimals
    })
  }
  return safe.toFixed(props.decimals)
})

const tokens = computed<CharToken[]>(() => {
  const str = formatted.value
  const len = str.length
  return str.split('').map((ch, idx) => {
    const isDigit = ch >= '0' && ch <= '9'
    // 从右侧对齐 key，确保位数变化时低位数字仍能平滑滚动
    return {
      key: `pos-${len - idx}`,
      char: ch,
      isDigit,
      digit: isDigit ? Number(ch) : 0
    }
  })
})

const DIGITS = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9]
</script>

<template>
  <span class="ji-rolling-num" :aria-label="`${prefix}${formatted}${suffix}`">
    <span v-if="prefix" class="ji-rn-affix">{{ prefix }}</span>
    <span class="ji-rn-digits" aria-hidden="true">
      <template v-for="t in tokens" :key="t.key">
        <span v-if="t.isDigit" class="ji-rn-col">
          <span
            class="ji-rn-track"
            :style="{ transform: `translateY(${-t.digit * 10}%)` }"
          >
            <span v-for="d in DIGITS" :key="d" class="ji-rn-cell">{{ d }}</span>
          </span>
        </span>
        <span v-else class="ji-rn-sep">{{ t.char }}</span>
      </template>
    </span>
    <span v-if="suffix" class="ji-rn-affix ji-rn-suffix">{{ suffix }}</span>
  </span>
</template>

<style scoped>
.ji-rolling-num {
  display: inline-flex;
  align-items: baseline;
  font-variant-numeric: tabular-nums;
  line-height: 1.15;
}

.ji-rn-digits {
  display: inline-flex;
  align-items: baseline;
}

.ji-rn-col {
  display: inline-block;
  height: 1.15em;
  overflow: hidden;
  vertical-align: bottom;
}

.ji-rn-track {
  display: flex;
  flex-direction: column;
  transition: transform 0.45s var(--ji-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
  will-change: transform;
}

.ji-rn-cell {
  display: block;
  height: 1.15em;
  line-height: 1.15em;
  text-align: center;
}

.ji-rn-sep {
  display: inline-block;
  line-height: 1.15em;
}

.ji-rn-suffix {
  margin-left: 2px;
}

@media (prefers-reduced-motion: reduce) {
  .ji-rn-track {
    transition: none;
  }
}
</style>
