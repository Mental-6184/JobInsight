<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

export type MascotMode = 'login' | 'register'
export type MascotState = 'idle' | 'typing' | 'shy' | 'peek' | 'excited'

const props = withDefaults(
  defineProps<{
    shy?: boolean
    peeking?: boolean
    excited?: boolean
    typing?: boolean
    mode?: MascotMode
  }>(),
  {
    shy: false,
    peeking: false,
    excited: false,
    typing: false,
    mode: 'login'
  }
)

const catEl = ref<HTMLElement | null>(null)

const state = computed<MascotState>(() => {
  if (props.excited) return 'excited'
  if (props.peeking) return 'peek'
  if (props.shy) return 'shy'
  if (props.typing) return 'typing'
  return 'idle'
})

const target = { x: 0, y: 0, tilt: 0 }
const pupil = ref({ x: 0, y: 0 })
const tilt = ref(0)
const blink = ref(false)
const bounce = ref(false)
const tipIdx = ref(0)
const showIdleBubble = ref(false)
const isTouchDevice = ref(false)

const idleTips =
  props.mode === 'register'
    ? ['30 秒开启校招工作台', '输入密码我会乖乖捂眼', '点我可以打招呼']
    : ['先看数据，再投简历', '输入密码马上捂紧眼睛', '祝你今天收获好消息']

const bubbleText = computed(() => {
  if (state.value === 'excited') return props.mode === 'register' ? '准备就绪，出发！' : '欢迎回来，冲呀！'
  if (state.value === 'peek') return '只偷偷看半眼…'
  if (state.value === 'shy') return '捂好眼睛，绝不偷看'
  if (state.value === 'typing') return '认真核对中…'
  return idleTips[tipIdx.value]
})

const bubbleVisible = computed(() => state.value !== 'idle' || showIdleBubble.value)

let rafId = 0
let blinkTimer = 0
let blinkResetTimer = 0
let hideBubbleTimer = 0
let pointerX = 0
let pointerY = 0
let hasPointer = false
let cachedCenter: { cx: number; cy: number } | null = null

function updateCatCenter() {
  const el = catEl.value
  if (!el) {
    cachedCenter = null
    return
  }
  const rect = el.getBoundingClientRect()
  if (rect.width === 0 || rect.height === 0) {
    cachedCenter = null
    return
  }
  cachedCenter = {
    cx: rect.left + rect.width / 2,
    cy: rect.top + rect.height * 0.56
  }
}

function invalidateCatCenter() {
  cachedCenter = null
}

function scheduleAnimate() {
  if (!rafId) {
    rafId = window.requestAnimationFrame(animate)
  }
}

function computeLook(focusX: number, focusY: number) {
  if (!cachedCenter) updateCatCenter()
  if (!cachedCenter) return
  const dx = focusX - cachedCenter.cx
  const dy = focusY - cachedCenter.cy
  const angle = Math.atan2(dy, dx)
  const dist = Math.min(1, Math.hypot(dx, dy) / 260)
  target.x = Math.cos(angle) * 3.8 * dist
  target.y = Math.sin(angle) * 3.8 * dist
  target.tilt = Math.max(-4.2, Math.min(4.2, dx / 160))
}

function handleMouseMove(e: MouseEvent) {
  pointerX = e.clientX
  pointerY = e.clientY
  hasPointer = true
  if (state.value === 'shy') return
  computeLook(e.clientX, e.clientY)
  scheduleAnimate()
}

function animate() {
  rafId = 0
  if (state.value === 'shy') {
    target.x = 0
    target.y = 0
    target.tilt = -4.5
  } else if (state.value === 'excited') {
    target.x = 0
    target.y = -0.8
    target.tilt = 2.4
  } else if (state.value === 'typing' && !hasPointer) {
    target.x = 0.6
    target.y = 2.4
    target.tilt = 2.2
  } else if (state.value === 'peek' && isTouchDevice.value) {
    target.x = 1.6
    target.y = 2.2
    target.tilt = 2.4
  }

  const dx = target.x - pupil.value.x
  const dy = target.y - pupil.value.y
  const dt = target.tilt - tilt.value

  // 收敛后立即停帧，避免空闲时持续空跑 60/120fps rAF
  if (Math.abs(dx) < 0.015 && Math.abs(dy) < 0.015 && Math.abs(dt) < 0.015) {
    pupil.value = { x: target.x, y: target.y }
    tilt.value = target.tilt
    return
  }

  pupil.value = {
    x: pupil.value.x + dx * 0.16,
    y: pupil.value.y + dy * 0.16
  }
  tilt.value += dt * 0.14
  rafId = window.requestAnimationFrame(animate)
}

function triggerBounce() {
  bounce.value = false
  window.requestAnimationFrame(() => {
    bounce.value = true
  })
  if (state.value === 'idle') {
    tipIdx.value = (tipIdx.value + 1) % idleTips.length
    showIdleBubble.value = true
    window.clearTimeout(hideBubbleTimer)
    hideBubbleTimer = window.setTimeout(() => {
      showIdleBubble.value = false
    }, 2600)
  }
}

watch(state, (next) => {
  if (next === 'peek') {
    target.x = 1.8
    target.y = 2.4
    target.tilt = 2.6
  } else if (next === 'excited') {
    bounce.value = false
    window.requestAnimationFrame(() => {
      bounce.value = true
    })
  } else if (next === 'idle' && hasPointer) {
    computeLook(pointerX, pointerY)
  } else if (next === 'typing') {
    target.x = 0.4
    target.y = 2.4
    target.tilt = 2.0
  }
  scheduleAnimate()
})

onMounted(() => {
  isTouchDevice.value = window.matchMedia?.('(pointer: coarse)').matches ?? false
  window.addEventListener('mousemove', handleMouseMove, { passive: true })
  window.addEventListener('resize', invalidateCatCenter, { passive: true })
  window.addEventListener('scroll', invalidateCatCenter, { passive: true })
  scheduleAnimate()

  blinkTimer = window.setInterval(() => {
    if (document.hidden || (state.value !== 'idle' && state.value !== 'typing')) return
    blink.value = true
    window.clearTimeout(blinkResetTimer)
    blinkResetTimer = window.setTimeout(() => {
      blink.value = false
    }, 140)
  }, 3800)
})

onUnmounted(() => {
  window.removeEventListener('mousemove', handleMouseMove)
  window.removeEventListener('resize', invalidateCatCenter)
  window.removeEventListener('scroll', invalidateCatCenter)
  window.cancelAnimationFrame(rafId)
  window.clearInterval(blinkTimer)
  window.clearTimeout(blinkResetTimer)
  window.clearTimeout(hideBubbleTimer)
})
</script>

<template>
  <div
    ref="catEl"
    class="ed-mascot"
    :class="`is-${state}`"
    title="点我打个招呼"
    @click="triggerBounce"
    @mouseenter="showIdleBubble = true"
    @mouseleave="showIdleBubble = false"
  >
    <transition name="ed-bubble">
      <div v-if="bubbleVisible" :key="`${state}-${tipIdx}`" class="ed-bubble">
        <span class="ed-bubble-dot" />
        <span>{{ bubbleText }}</span>
      </div>
    </transition>

    <svg
      viewBox="0 0 168 96"
      class="ed-cat-svg"
      :class="{ bouncing: bounce }"
      role="img"
      aria-label="趴在表单顶部的职析互动小猫"
    >
      <defs>
        <clipPath id="ed-eye-l"><circle cx="66" cy="54" r="9.2" /></clipPath>
        <clipPath id="ed-eye-r"><circle cx="102" cy="54" r="9.2" /></clipPath>
        <linearGradient id="ed-fur" x1="84" y1="16" x2="84" y2="88" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#FAF9F5" />
          <stop offset="100%" stop-color="#F1EDE4" />
        </linearGradient>
      </defs>

      <!-- 极简细线尾巴 -->
      <path
        class="ed-tail"
        d="M126 83 C140 78, 146 65, 141 53 C138 46, 132 49, 134 55"
        fill="none"
        stroke="#141413"
        stroke-width="2.4"
        stroke-linecap="round"
      />

      <g
        class="ed-head"
        :style="{
          transform:
            state === 'shy'
              ? 'translate(0px, 4px) rotate(-4.5deg)'
              : state === 'excited'
                ? 'translate(0px, -3px) rotate(2deg)'
                : `rotate(${tilt.toFixed(2)}deg)`
        }"
      >
        <!-- 左耳 -->
        <g class="ed-ear ed-ear-l">
          <path
            d="M49 43 C44 26, 46 15, 52 14 C59 13, 66 23, 70 33 Z"
            fill="url(#ed-fur)"
            stroke="#141413"
            stroke-width="2.2"
            stroke-linejoin="round"
          />
          <path d="M51 36 C49 26, 50 21, 54 20 C57 20, 62 26, 64 31 Z" fill="#E8B8A2" opacity="0.72" />
        </g>

        <!-- 右耳（陶土橙耳尖呼应全站主点缀色） -->
        <g class="ed-ear ed-ear-r">
          <path
            d="M119 43 C124 26, 122 15, 116 14 C109 13, 102 23, 98 33 Z"
            fill="url(#ed-fur)"
            stroke="#141413"
            stroke-width="2.2"
            stroke-linejoin="round"
          />
          <path d="M117 36 C119 26, 118 21, 114 20 C111 20, 106 26, 104 31 Z" fill="#C96442" opacity="0.78" />
        </g>

        <!-- 头部轮廓 -->
        <path
          d="M42 62 C42 39, 59 27, 84 27 C109 27, 126 39, 126 62 C126 78, 113 86, 84 86 C55 86, 42 78, 42 62 Z"
          fill="url(#ed-fur)"
          stroke="#141413"
          stroke-width="2.2"
        />

        <!-- 额头极简陶土橙三道纹 -->
        <path
          d="M78 28.5 V35 M84 27.5 V37 M90 28.5 V35"
          stroke="#C96442"
          stroke-width="2.5"
          stroke-linecap="round"
          opacity="0.88"
        />

        <!-- 极淡暖杏颊红 -->
        <ellipse
          cx="52"
          cy="64"
          rx="7.5"
          ry="4.2"
          fill="#E5A287"
          :opacity="state === 'shy' || state === 'excited' ? 0.55 : 0.28"
        />
        <ellipse
          cx="116"
          cy="64"
          rx="7.5"
          ry="4.2"
          fill="#E5A287"
          :opacity="state === 'shy' || state === 'excited' ? 0.55 : 0.28"
        />

        <!-- 极简胡须 -->
        <g stroke="#141413" stroke-width="1.5" stroke-linecap="round" opacity="0.45">
          <path d="M44 61 L35 59" />
          <path d="M44 66 L35 67" />
          <path d="M124 61 L133 59" />
          <path d="M124 66 L133 67" />
        </g>

        <!-- 左眼 -->
        <g v-if="state === 'excited'">
          <path d="M58 55 Q66 46 74 55" fill="none" stroke="#141413" stroke-width="2.5" stroke-linecap="round" />
        </g>
        <g v-else-if="state === 'shy' || state === 'peek' || blink">
          <path d="M58 55 Q66 60 74 55" fill="none" stroke="#141413" stroke-width="2.2" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="66" cy="54" r="9.4" fill="#FFFFFF" stroke="#141413" stroke-width="1.9" />
          <g clip-path="url(#ed-eye-l)">
            <g :transform="`translate(${pupil.x.toFixed(2)}, ${pupil.y.toFixed(2)})`">
              <circle cx="66" cy="54" r="4.6" fill="#141413" />
              <circle cx="67.8" cy="52.1" r="1.7" fill="#FFFFFF" />
            </g>
          </g>
        </g>

        <!-- 右眼 -->
        <g v-if="state === 'excited'">
          <path d="M94 55 Q102 46 110 55" fill="none" stroke="#141413" stroke-width="2.5" stroke-linecap="round" />
        </g>
        <g v-else-if="state === 'shy' || blink">
          <path d="M94 55 Q102 60 110 55" fill="none" stroke="#141413" stroke-width="2.2" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="102" cy="54" r="9.4" fill="#FFFFFF" stroke="#141413" stroke-width="1.9" />
          <g clip-path="url(#ed-eye-r)">
            <g :transform="`translate(${pupil.x.toFixed(2)}, ${pupil.y.toFixed(2)})`">
              <circle cx="102" cy="54" r="4.6" fill="#141413" />
              <circle cx="103.8" cy="52.1" r="1.7" fill="#FFFFFF" />
            </g>
            <template v-if="state === 'peek'">
              <path d="M91 43 H113 V51.5 Q102 48.5 91 51.5 Z" fill="#F1EDE4" />
              <path d="M92.5 51.2 Q102 48.2 111.5 51.2" fill="none" stroke="#141413" stroke-width="1.9" stroke-linecap="round" />
            </template>
          </g>
        </g>

        <!-- 鼻与嘴 -->
        <path d="M81.5 62.5 Q84 61 86.5 62.5 Q84 65.5 81.5 62.5 Z" fill="#C96442" />
        <path
          v-if="state === 'excited'"
          d="M77.5 67 Q80.8 71.2 84 67 Q87.2 71.2 90.5 67"
          fill="none"
          stroke="#141413"
          stroke-width="1.9"
          stroke-linecap="round"
        />
        <path
          v-else-if="state === 'shy'"
          d="M80 68 Q84 70 88 68"
          fill="none"
          stroke="#141413"
          stroke-width="1.8"
          stroke-linecap="round"
        />
        <path
          v-else
          d="M78.5 66.8 Q81.2 69.8 84 66.8 Q86.8 69.8 89.5 66.8"
          fill="none"
          stroke="#141413"
          stroke-width="1.8"
          stroke-linecap="round"
        />
      </g>

      <!-- 双爪（输入密码时抬起捂眼，显示密码时右爪放低偷看） -->
      <g class="ed-paw ed-paw-l" :class="`p-${state}`">
        <rect x="46" y="74" width="26" height="20" rx="10" fill="url(#ed-fur)" stroke="#141413" stroke-width="2.1" />
        <path d="M55 79.5 V85 M63 79.5 V85" stroke="#141413" stroke-width="1.5" stroke-linecap="round" opacity="0.5" />
      </g>
      <g class="ed-paw ed-paw-r" :class="`p-${state}`">
        <rect x="96" y="74" width="26" height="20" rx="10" fill="url(#ed-fur)" stroke="#141413" stroke-width="2.1" />
        <path d="M105 79.5 V85 M113 79.5 V85" stroke="#141413" stroke-width="1.5" stroke-linecap="round" opacity="0.5" />
      </g>
    </svg>
  </div>
</template>

<style scoped>
.ed-mascot {
  position: absolute;
  top: -61px;
  right: 40px;
  z-index: 6;
  width: 124px;
  cursor: pointer;
  user-select: none;
  -webkit-tap-highlight-color: transparent;
}

.ed-cat-svg {
  width: 100%;
  height: auto;
  display: block;
  overflow: visible;
}

.ed-cat-svg.bouncing {
  animation: edBounce 0.42s cubic-bezier(0.22, 1, 0.36, 1);
}

.ed-head {
  transform-origin: 84px 72px;
  transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}

.ed-tail {
  transform-origin: 126px 83px;
  animation: edTailSway 4.2s ease-in-out infinite;
}

.ed-paw {
  transition: transform 0.28s cubic-bezier(0.22, 1, 0.36, 1);
}
.ed-paw-l.p-shy {
  transform: translate(8px, -25px) rotate(14deg);
}
.ed-paw-r.p-shy {
  transform: translate(-8px, -25px) rotate(-14deg);
}
.ed-paw-l.p-peek {
  transform: translate(8px, -25px) rotate(14deg);
}
.ed-paw-r.p-peek {
  transform: translate(-3px, -11px) rotate(-6deg);
}
.ed-paw-l.p-excited,
.ed-paw-r.p-excited {
  transform: translateY(-3px);
}

.ed-bubble {
  position: absolute;
  right: calc(100% - 8px);
  top: 22px;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 6px 12px;
  border-radius: 7px;
  background: #141413;
  color: #faf9f5;
  font-size: 12px;
  font-weight: 500;
  white-space: nowrap;
  box-shadow: 0 10px 24px -10px rgba(20, 20, 19, 0.35);
  pointer-events: none;
}
.ed-bubble::after {
  content: '';
  position: absolute;
  right: -4px;
  top: 50%;
  width: 8px;
  height: 8px;
  background: #141413;
  transform: translateY(-50%) rotate(45deg);
}
.ed-bubble-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #c96442;
  flex-shrink: 0;
}

.ed-bubble-enter-active,
.ed-bubble-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}
.ed-bubble-enter-from,
.ed-bubble-leave-to {
  opacity: 0;
  transform: translateX(6px);
}

@keyframes edTailSway {
  0%, 100% { transform: rotate(0deg); }
  50% { transform: rotate(7deg); }
}

@keyframes edBounce {
  0% { transform: translateY(0); }
  35% { transform: translateY(-7px); }
  65% { transform: translateY(1px); }
  100% { transform: translateY(0); }
}

@media (max-width: 780px) {
  .ed-mascot {
    right: 20px;
    top: -66px;
    width: 132px;
  }
  .ed-bubble {
    display: none;
  }
}
</style>
