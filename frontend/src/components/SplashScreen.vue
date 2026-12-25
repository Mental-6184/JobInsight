<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

type SplashPhase = 'intro' | 'exiting' | 'done'

const STORAGE_KEY = 'ji_splash_seen'
const PANEL_COUNT = 5
const INTRO_DURATION_MS = 2150
const HOLD_DURATION_MS = 220
const EXIT_DURATION_MS = 1080
const REDUCED_INTRO_MS = 480
const REDUCED_EXIT_MS = 320

const emit = defineEmits<{
  done: []
}>()

const route = useRoute()
const authStore = useAuthStore()

function shouldShowInitially(): boolean {
  if (typeof window === 'undefined') return false
  if (authStore.isAuthenticated) return false
  const params = new URLSearchParams(window.location.search)
  if (params.get('splash') === '1') return true
  try {
    return window.sessionStorage.getItem(STORAGE_KEY) !== '1'
  } catch {
    return true
  }
}

const visible = ref<boolean>(shouldShowInitially())
const phase = ref<SplashPhase>(visible.value ? 'intro' : 'done')
const progress = ref(0)
const isDrawn = ref(false)
const reducedMotion = ref(false)

const badgeEl = ref<HTMLElement | null>(null)
const badgeDockStyle = ref<Record<string, string>>({})
const wordmarkText = 'JobInsight'.split('')
const panels = Array.from({ length: PANEL_COUNT }, (_, i) => i)

let rafId = 0
let holdTimer = 0
let finishTimer = 0
let drawTimer = 0
let prevBodyOverflow = ''
let overflowLocked = false

const displayPercent = computed(() => String(Math.round(progress.value)).padStart(2, '0'))
const progressScale = computed(() => Math.max(0, Math.min(1, progress.value / 100)))

const phaseLabel = computed(() => {
  if (progress.value < 34) return 'INITIALIZING GEO-ORBIT RADAR'
  if (progress.value < 72) return 'SYNCING CAMPUS INDEX'
  if (progress.value < 100) return 'CALIBRATING AI INSIGHTS'
  return 'READY TO EXPLORE'
})

const statusCn = computed(() => {
  if (progress.value < 34) return '连接地理坐标雷达'
  if (progress.value < 72) return '同步全国校招索引'
  if (progress.value < 100) return '装载多专职 AI 洞察引擎'
  return '欢迎进入职析'
})

function lockScroll() {
  if (overflowLocked || typeof document === 'undefined') return
  prevBodyOverflow = document.body.style.overflow
  document.body.style.overflow = 'hidden'
  overflowLocked = true
}

function unlockScroll() {
  if (!overflowLocked || typeof document === 'undefined') return
  document.body.style.overflow = prevBodyOverflow
  overflowLocked = false
}

function clearTimers() {
  if (rafId) {
    window.cancelAnimationFrame(rafId)
    rafId = 0
  }
  window.clearTimeout(holdTimer)
  window.clearTimeout(finishTimer)
  window.clearTimeout(drawTimer)
  holdTimer = 0
  finishTimer = 0
  drawTimer = 0
}

function markSeen() {
  try {
    window.sessionStorage.setItem(STORAGE_KEY, '1')
  } catch {
    // ignore storage errors
  }
}

function computeBadgeDockTransform() {
  const badge = badgeEl.value
  if (!badge) return

  const badgeRect = badge.getBoundingClientRect()
  const target = document.querySelector<HTMLElement>('.portal-header .brand .ji-brand-svg')

  if (target) {
    const targetRect = target.getBoundingClientRect()
    const inViewport =
      targetRect.width > 0 &&
      targetRect.height > 0 &&
      targetRect.bottom > 0 &&
      targetRect.top < window.innerHeight

    if (inViewport) {
      const bx = badgeRect.left + badgeRect.width / 2
      const by = badgeRect.top + badgeRect.height / 2
      const tx = targetRect.left + targetRect.width / 2
      const ty = targetRect.top + targetRect.height / 2
      const scale = targetRect.width / badgeRect.width

      badgeDockStyle.value = {
        position: 'fixed',
        left: `${badgeRect.left}px`,
        top: `${badgeRect.top}px`,
        width: `${badgeRect.width}px`,
        height: `${badgeRect.height}px`,
        margin: '0',
        transform: `translate3d(${(tx - bx).toFixed(2)}px, ${(ty - by).toFixed(2)}px, 0) scale(${scale.toFixed(4)})`
      }
      return
    }
  }

  badgeDockStyle.value = {
    transform: 'translate3d(0, -32px, 0) scale(0.76)',
    opacity: '0'
  }
}

function startExit() {
  if (phase.value !== 'intro') return
  clearTimers()
  progress.value = 100
  markSeen()

  // 退场前先把徽章锁定到当前像素坐标，确保飞行起点与排版位置严丝合缝
  const badge = badgeEl.value
  if (badge) {
    const rect = badge.getBoundingClientRect()
    badgeDockStyle.value = {
      position: 'fixed',
      left: `${rect.left}px`,
      top: `${rect.top}px`,
      width: `${rect.width}px`,
      height: `${rect.height}px`,
      margin: '0',
      transform: 'translate3d(0, 0, 0) scale(1)'
    }
    // 强制读取一次布局以确保后续 transition 从精确起点开始
    void badge.offsetWidth
  }

  phase.value = 'exiting'
  unlockScroll()

  window.requestAnimationFrame(() => {
    computeBadgeDockTransform()
  })

  const exitMs = reducedMotion.value ? REDUCED_EXIT_MS : EXIT_DURATION_MS
  finishTimer = window.setTimeout(() => {
    phase.value = 'done'
    visible.value = false
    badgeDockStyle.value = {}
    emit('done')
  }, exitMs)
}

function handleSkip() {
  startExit()
}

function handleKeydown(e: KeyboardEvent) {
  if (!visible.value || phase.value !== 'intro') return
  if (e.key === 'Escape' || e.key === ' ') {
    e.preventDefault()
    startExit()
  }
}

function runSequence() {
  clearTimers()
  reducedMotion.value = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false

  visible.value = true
  phase.value = 'intro'
  progress.value = 0
  isDrawn.value = false
  badgeDockStyle.value = {}
  lockScroll()

  drawTimer = window.setTimeout(() => {
    isDrawn.value = true
  }, 40)

  const duration = reducedMotion.value ? REDUCED_INTRO_MS : INTRO_DURATION_MS
  const startedAt = performance.now()

  const tick = (now: number) => {
    if (phase.value !== 'intro') return
    const elapsed = now - startedAt
    const raw = Math.min(1, elapsed / duration)
    // 三段精密加减速节奏：起步迅捷 → 中段沉稳 → 尾段优雅贴合 100
    let eased: number
    if (raw < 0.35) {
      const t = raw / 0.35
      eased = 0.42 * (1 - Math.pow(1 - t, 2.4))
    } else if (raw < 0.78) {
      const t = (raw - 0.35) / 0.43
      eased = 0.42 + 0.44 * (t * (2 - t) * 0.55 + t * 0.45)
    } else {
      const t = (raw - 0.78) / 0.22
      eased = 0.86 + 0.14 * (1 - Math.pow(1 - t, 3))
    }
    progress.value = Math.min(100, eased * 100)

    if (raw < 1) {
      rafId = window.requestAnimationFrame(tick)
    } else {
      progress.value = 100
      holdTimer = window.setTimeout(() => {
        startExit()
      }, reducedMotion.value ? 80 : HOLD_DURATION_MS)
    }
  }

  rafId = window.requestAnimationFrame(tick)
}

function handleReplayEvent() {
  runSequence()
}

watch(
  () => route.query.splash,
  (val) => {
    if (val === '1' && !authStore.isAuthenticated && phase.value === 'done') {
      runSequence()
    }
  }
)

watch(
  () => authStore.isAuthenticated,
  (authed) => {
    if (authed && visible.value) {
      clearTimers()
      unlockScroll()
      phase.value = 'done'
      visible.value = false
    }
  }
)

onMounted(() => {
  window.addEventListener('keydown', handleKeydown)
  window.addEventListener('ji-replay-splash', handleReplayEvent)
  if (visible.value) {
    runSequence()
  }
})

onUnmounted(() => {
  window.removeEventListener('keydown', handleKeydown)
  window.removeEventListener('ji-replay-splash', handleReplayEvent)
  clearTimers()
  unlockScroll()
})
</script>

<template>
  <div
    v-if="visible"
    class="ji-splash-root"
    :class="{
      'is-drawn': isDrawn,
      'is-exiting': phase === 'exiting',
      'is-reduced': reducedMotion
    }"
    role="dialog"
    aria-modal="true"
    aria-label="JobInsight 职析开场画面"
  >
    <!-- 层 1：无缝 5 分片深色极光幕布（合拢时如一整幅流光画卷，退场时 5 道玻璃幕布交错上卷） -->
    <div class="curtain-panels" aria-hidden="true">
      <div
        v-for="i in panels"
        :key="i"
        class="curtain-panel"
        :style="{ '--panel-i': i }"
      >
        <div class="panel-aurora-canvas">
          <div class="pa-base" />
          <div class="pa-sweep pa-sweep--blue" />
          <div class="pa-sweep pa-sweep--terracotta" />
          <div class="pa-sweep pa-sweep--ice" />
          <div class="pa-sweep pa-sweep--teal" />
          <div class="pa-grid" />
          <div class="pa-grain" />
        </div>
        <div class="panel-bottom-edge" />
      </div>
    </div>

    <!-- 层 2：全视口建筑级 SVG 几何描边背景（无中心小圆，横跨整屏的罗盘菱形与轨道弧线） -->
    <svg
      class="arch-svg-layer"
      viewBox="0 0 1440 900"
      preserveAspectRatio="xMidYMid slice"
      fill="none"
      aria-hidden="true"
    >
      <defs>
        <linearGradient id="ji-arch-line-a" x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stop-color="#60A5FA" stop-opacity="0" />
          <stop offset="35%" stop-color="#60A5FA" stop-opacity="0.32" />
          <stop offset="70%" stop-color="#FAF9F5" stop-opacity="0.18" />
          <stop offset="100%" stop-color="#C96442" stop-opacity="0" />
        </linearGradient>
        <linearGradient id="ji-arch-line-b" x1="100%" y1="0%" x2="0%" y2="100%">
          <stop offset="0%" stop-color="#C96442" stop-opacity="0" />
          <stop offset="48%" stop-color="#F4B084" stop-opacity="0.28" />
          <stop offset="100%" stop-color="#60A5FA" stop-opacity="0" />
        </linearGradient>
      </defs>

      <!-- 横贯整屏的精密地平参考线 -->
      <line
        x1="0" y1="450" x2="1440" y2="450"
        stroke="rgba(250,249,245,0.06)"
        stroke-width="1"
        pathLength="1"
        class="arch-draw arch-draw--h"
      />
      <!-- 纵贯整屏的中心基准线 -->
      <line
        x1="720" y1="0" x2="720" y2="900"
        stroke="rgba(250,249,245,0.05)"
        stroke-width="1"
        pathLength="1"
        class="arch-draw arch-draw--v"
      />

      <!-- 巨幅倾斜极光轨道弧（呼应首页地理飞线与 Geo-Orbit Radar） -->
      <path
        d="M -80 760 Q 520 120 1520 260"
        stroke="url(#ji-arch-line-a)"
        stroke-width="1.25"
        pathLength="1"
        class="arch-draw arch-draw--arc1"
      />
      <path
        d="M -60 220 Q 820 820 1500 540"
        stroke="url(#ji-arch-line-b)"
        stroke-width="1.15"
        pathLength="1"
        class="arch-draw arch-draw--arc2"
      />

      <!-- 放大至整屏建筑尺度的品牌菱环水印 -->
      <path
        d="M 720 68 L 1102 450 L 720 832 L 338 450 Z"
        stroke="rgba(250,249,245,0.09)"
        stroke-width="1"
        pathLength="1"
        class="arch-draw arch-draw--diamond"
      />
      <path
        d="M 720 164 L 1006 450 L 720 736 L 434 450 Z"
        stroke="rgba(201,100,66,0.12)"
        stroke-width="1"
        stroke-dasharray="4 10"
        pathLength="1"
        class="arch-draw arch-draw--diamond-inner"
      />
    </svg>

    <!-- 层 3：全屏编辑式主舞台 -->
    <div class="splash-chrome">
      <!-- 顶部栏 -->
      <header class="sc-top">
        <div class="sc-top-left">
          <span class="sc-live-dot" />
          <span class="sc-meta">JOBINSIGHT · 2026</span>
          <span class="sc-meta-sep" aria-hidden="true">/</span>
          <span class="sc-meta muted">CAMPUS DATA INTELLIGENCE</span>
        </div>

        <button type="button" class="sc-skip-btn" @click="handleSkip">
          <span>跳过开场</span>
          <kbd>Esc</kbd>
        </button>
      </header>

      <!-- 中央巨幅品牌字标舞台（[描边徽章] + 巨幅 Dia 扫光标题） -->
      <main class="sc-hero">
        <div class="sc-lockup">
          <!-- 徽章占位框 + 可独立飞入顶栏 Logo 的真徽章 -->
          <div class="sc-badge-slot">
            <div
              ref="badgeEl"
              class="sc-badge-mover"
              :style="badgeDockStyle"
              aria-hidden="true"
            >
              <svg viewBox="0 0 64 64" fill="none" class="sc-badge-svg">
                <defs>
                  <linearGradient id="ji-hero-badge-stroke" x1="0" y1="0" x2="64" y2="64" gradientUnits="userSpaceOnUse">
                    <stop offset="0%" stop-color="rgba(250,249,245,0.8)" />
                    <stop offset="50%" stop-color="rgba(96,165,250,0.65)" />
                    <stop offset="100%" stop-color="rgba(201,100,66,0.9)" />
                  </linearGradient>
                </defs>
                <rect x="1" y="1" width="62" height="62" rx="16" fill="#141413" class="b-fill" />
                <rect
                  x="1" y="1" width="62" height="62" rx="16"
                  stroke="url(#ji-hero-badge-stroke)"
                  stroke-width="1.6"
                  pathLength="1"
                  class="b-draw b-draw--frame"
                />
                <path
                  d="M32 14L48 32L32 50L16 32L32 14Z"
                  stroke="#FAF9F5"
                  stroke-width="2.4"
                  stroke-linejoin="round"
                  pathLength="1"
                  class="b-draw b-draw--diamond"
                />
                <path
                  d="M23 36L30 29L35 34L42.5 23.5"
                  stroke="#FAF9F5"
                  stroke-width="2.9"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                  pathLength="1"
                  class="b-draw b-draw--trend"
                />
                <circle cx="42.5" cy="23.5" r="4.2" fill="none" stroke="#C96442" stroke-width="1.6" class="b-dot-ring" />
                <circle cx="42.5" cy="23.5" r="4.2" fill="#C96442" class="b-dot-core" />
              </svg>
            </div>
          </div>

          <!-- 巨幅字母错落升起 + 极光渐变扫光字标 -->
          <h1 class="sc-title" aria-label="JobInsight">
            <span
              v-for="(ch, idx) in wordmarkText"
              :key="idx"
              class="sc-char-mask"
            >
              <span
                class="sc-char"
                :style="{ '--char-i': idx }"
              >{{ ch }}</span>
            </span>
          </h1>
        </div>

        <!-- 中心展开的细线 + 中文副标 -->
        <div class="sc-rule" aria-hidden="true" />

        <div class="sc-sub-row">
          <span class="sc-sub-cn">职 析</span>
          <span class="sc-sub-dot" aria-hidden="true">·</span>
          <span class="sc-sub-desc">让每一份校招努力，都有真实数据指引</span>
        </div>
      </main>

      <!-- 底部巨幅编辑式百分比计数器 + 状态遥测 -->
      <footer class="sc-bottom">
        <div class="sc-counter">
          <span class="sc-num">{{ displayPercent }}</span>
          <span class="sc-pct-sign">%</span>
        </div>

        <div class="sc-status-block">
          <div class="sc-phase-en">{{ phaseLabel }}</div>
          <div class="sc-phase-cn">
            <span class="sc-phase-pulse" :class="{ ready: progress >= 100 }" />
            <span>{{ statusCn }}</span>
          </div>
          <div class="sc-coords">211+ CITIES · FEISHU SYNC · MULTI-AGENT RAG</div>
        </div>
      </footer>

      <!-- 贴底横跨整屏 100vw 的流光进度细线 -->
      <div class="sc-edge-rail" aria-hidden="true">
        <div
          class="sc-edge-fill"
          :style="{ transform: `scaleX(${progressScale})` }"
        />
        <div
          class="sc-edge-comet"
          :style="{ left: `${progress}%`, opacity: progress > 1 && progress < 100 ? 1 : 0 }"
        />
      </div>
    </div>
  </div>
</template>

<style scoped>
.ji-splash-root {
  position: fixed;
  inset: 0;
  z-index: 9999;
  overflow: hidden;
  user-select: none;
  color: #faf9f5;
  font-family: 'Inter', -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', sans-serif;
}

/* ==================== 层 1：5 分片无缝深色极光幕布 ==================== */
.curtain-panels {
  position: absolute;
  inset: 0;
  z-index: 1;
  display: flex;
  pointer-events: none;
}

.curtain-panel {
  position: relative;
  flex: 1 0 20%;
  height: 100%;
  overflow: hidden;
  background: #050a14;
  transform: translate3d(0, 0, 0);
  will-change: transform;
  /* 轻微重叠 1px 消除缩放下的亚像素白缝 */
  margin-right: -1px;
  transition: transform 0.78s cubic-bezier(0.76, 0, 0.24, 1);
  transition-delay: calc(var(--panel-i) * 55ms + 90ms);
}

.ji-splash-root.is-exiting .curtain-panel {
  transform: translate3d(0, -101%, 0);
}

/* 每一片内都承载同尺寸 100vw 极光画卷，按列索引左偏，闭合时浑然一体，打开时如五道光幕直冲天际 */
.panel-aurora-canvas {
  position: absolute;
  top: 0;
  left: calc(var(--panel-i) * -20vw);
  width: 100vw;
  height: 100vh;
  overflow: hidden;
}

.pa-base {
  position: absolute;
  inset: 0;
  background: linear-gradient(155deg, #040812 0%, #091326 48%, #07101f 100%);
}

/* 数学预模糊的大面积极光光幕（零实时 blur 开销，60/120fps 丝滑流动） */
.pa-sweep {
  position: absolute;
  inset: -25%;
  mix-blend-mode: screen;
  will-change: transform;
  pointer-events: none;
}

.pa-sweep--blue {
  background:
    radial-gradient(ellipse 68% 42% at 24% 26%, rgba(37, 99, 235, 0.62) 0%, rgba(56, 189, 248, 0.2) 38%, transparent 70%),
    linear-gradient(118deg, transparent 22%, rgba(37, 99, 235, 0.34) 44%, rgba(96, 165, 250, 0.22) 52%, transparent 68%);
  animation: jiSweepBlue 11s ease-in-out infinite alternate;
}

.pa-sweep--terracotta {
  background:
    radial-gradient(ellipse 60% 44% at 80% 72%, rgba(201, 100, 66, 0.56) 0%, rgba(244, 176, 132, 0.2) 36%, transparent 68%),
    linear-gradient(124deg, transparent 32%, rgba(201, 100, 66, 0.28) 58%, rgba(244, 176, 132, 0.16) 66%, transparent 78%);
  animation: jiSweepTerra 13s ease-in-out infinite alternate;
}

.pa-sweep--ice {
  background:
    radial-gradient(ellipse 52% 28% at 54% 46%, rgba(147, 197, 253, 0.24) 0%, rgba(250, 249, 245, 0.08) 42%, transparent 72%);
  animation: jiSweepIce 9s ease-in-out infinite alternate-reverse;
}

.pa-sweep--teal {
  background:
    radial-gradient(ellipse 46% 36% at 68% 18%, rgba(15, 118, 110, 0.44) 0%, rgba(45, 212, 191, 0.12) 40%, transparent 70%);
  animation: jiSweepTerra 15s ease-in-out infinite alternate-reverse;
}

/* 精密建筑坐标网格 */
.pa-grid {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(250, 249, 245, 0.04) 1px, transparent 1px),
    linear-gradient(90deg, rgba(250, 249, 245, 0.04) 1px, transparent 1px);
  background-size: 72px 72px;
  mask-image: radial-gradient(ellipse 82% 72% at 50% 48%, rgba(0, 0, 0, 0.92) 0%, rgba(0, 0, 0, 0.24) 68%, transparent 100%);
  -webkit-mask-image: radial-gradient(ellipse 82% 72% at 50% 48%, rgba(0, 0, 0, 0.92) 0%, rgba(0, 0, 0, 0.24) 68%, transparent 100%);
}

/* 细腻胶片颗粒质感（内联 SVG Data URI，营造高级哑光影院氛围） */
.pa-grain {
  position: absolute;
  inset: 0;
  opacity: 0.045;
  background-image: url("data:image/svg+xml,%3Csvg viewBox='0 0 220 220' xmlns='http://www.w3.org/2000/svg'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.88' numOctaves='2' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)' opacity='1'/%3E%3C/svg%3E");
  background-size: 220px 220px;
}

/* 每片幕布上卷时底部的刀锋光缘 */
.panel-bottom-edge {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 1.5px;
  background: linear-gradient(90deg, rgba(96, 165, 250, 0.55), rgba(250, 249, 245, 0.85), rgba(201, 100, 66, 0.72));
  opacity: 0;
  transition: opacity 0.24s ease;
}

.ji-splash-root.is-exiting .panel-bottom-edge {
  opacity: 0.9;
}

/* ==================== 层 2：全视口建筑 SVG 描边 ==================== */
.arch-svg-layer {
  position: absolute;
  inset: 0;
  z-index: 2;
  width: 100%;
  height: 100%;
  pointer-events: none;
  transition: opacity 0.34s ease, transform 0.6s cubic-bezier(0.22, 1, 0.36, 1);
}

.ji-splash-root.is-exiting .arch-svg-layer {
  opacity: 0;
  transform: scale(1.035);
}

.arch-draw {
  stroke-dasharray: 1;
  stroke-dashoffset: 1;
}

.arch-draw--h { transition: stroke-dashoffset 1.0s cubic-bezier(0.22, 1, 0.36, 1) 0.08s; }
.arch-draw--v { transition: stroke-dashoffset 1.0s cubic-bezier(0.22, 1, 0.36, 1) 0.14s; }
.arch-draw--arc1 { transition: stroke-dashoffset 1.45s cubic-bezier(0.16, 1, 0.3, 1) 0.18s; }
.arch-draw--arc2 { transition: stroke-dashoffset 1.45s cubic-bezier(0.16, 1, 0.3, 1) 0.28s; }
.arch-draw--diamond { transition: stroke-dashoffset 1.3s cubic-bezier(0.22, 1, 0.36, 1) 0.2s; }
.arch-draw--diamond-inner { transition: stroke-dashoffset 1.2s cubic-bezier(0.22, 1, 0.36, 1) 0.38s; }

.ji-splash-root.is-drawn .arch-draw {
  stroke-dashoffset: 0;
}

/* ==================== 层 3：全屏编辑式主舞台 ==================== */
.splash-chrome {
  position: absolute;
  inset: 0;
  z-index: 3;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 28px 40px 38px;
  pointer-events: none;
}

/* 顶部栏 */
.sc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  transition: opacity 0.28s ease, transform 0.38s cubic-bezier(0.22, 1, 0.36, 1);
}

.ji-splash-root.is-exiting .sc-top {
  opacity: 0;
  transform: translateY(-16px);
}

.sc-top-left {
  display: flex;
  align-items: center;
  gap: 10px;
  opacity: 0;
  transform: translateY(-6px);
  transition: opacity 0.55s ease 0.15s, transform 0.55s ease 0.15s;
}

.ji-splash-root.is-drawn .sc-top-left {
  opacity: 1;
  transform: translateY(0);
}

.sc-live-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #c96442;
  box-shadow: 0 0 12px rgba(201, 100, 66, 0.9);
}

.sc-meta {
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.16em;
  color: rgba(250, 249, 245, 0.88);
}

.sc-meta.muted {
  font-weight: 500;
  color: rgba(250, 249, 245, 0.44);
}

.sc-meta-sep {
  color: rgba(250, 249, 245, 0.24);
  font-size: 11px;
}

.sc-skip-btn {
  pointer-events: auto;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 7px 15px;
  border-radius: 999px;
  border: 1px solid rgba(250, 249, 245, 0.18);
  background: rgba(7, 13, 25, 0.35);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  color: rgba(250, 249, 245, 0.78);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 0.2s ease, background-color 0.2s ease, color 0.2s ease;
}

.sc-skip-btn:hover {
  border-color: rgba(250, 249, 245, 0.44);
  color: #faf9f5;
  background: rgba(20, 32, 56, 0.6);
}

.sc-skip-btn kbd {
  padding: 1px 5px;
  border-radius: 4px;
  border: 1px solid rgba(250, 249, 245, 0.24);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 10px;
  color: rgba(250, 249, 245, 0.56);
}

/* 中央巨幅品牌字标舞台 */
.sc-hero {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  margin-top: -12px;
}

.sc-lockup {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: clamp(18px, 2.4vw, 34px);
}

.sc-badge-slot {
  position: relative;
  width: clamp(58px, 7.2vw, 94px);
  height: clamp(58px, 7.2vw, 94px);
  flex-shrink: 0;
}

.sc-badge-mover {
  position: relative;
  width: 100%;
  height: 100%;
  z-index: 20;
  transform-origin: center center;
  will-change: transform, opacity;
  transition:
    transform 0.76s cubic-bezier(0.72, 0, 0.2, 1),
    opacity 0.2s ease 0.64s;
}

.ji-splash-root.is-exiting .sc-badge-mover {
  opacity: 0;
}

.sc-badge-svg {
  display: block;
  width: 100%;
  height: 100%;
  filter: drop-shadow(0 18px 42px rgba(0, 0, 0, 0.52)) drop-shadow(0 0 28px rgba(201, 100, 66, 0.16));
  transition: filter 0.35s ease;
}

.ji-splash-root.is-exiting .sc-badge-svg {
  filter: drop-shadow(0 0 0 rgba(0, 0, 0, 0));
}

.b-fill {
  opacity: 0;
  transition: opacity 0.45s ease 0.18s;
}

.ji-splash-root.is-drawn .b-fill {
  opacity: 0.96;
}

.b-draw {
  stroke-dasharray: 1;
  stroke-dashoffset: 1;
}

.b-draw--frame { transition: stroke-dashoffset 0.58s cubic-bezier(0.22, 1, 0.36, 1) 0.06s; }
.b-draw--diamond { transition: stroke-dashoffset 0.76s cubic-bezier(0.22, 1, 0.36, 1) 0.3s; }
.b-draw--trend { transition: stroke-dashoffset 0.58s cubic-bezier(0.16, 1, 0.3, 1) 0.72s; }

.ji-splash-root.is-drawn .b-draw {
  stroke-dashoffset: 0;
}

.b-dot-core {
  transform-box: fill-box;
  transform-origin: center;
  transform: scale(0);
  opacity: 0;
  transition:
    transform 0.44s cubic-bezier(0.34, 1.56, 0.64, 1) 1.12s,
    opacity 0.24s ease 1.12s;
}

.ji-splash-root.is-drawn .b-dot-core {
  transform: scale(1);
  opacity: 1;
}

.b-dot-ring {
  transform-box: fill-box;
  transform-origin: center;
  transform: scale(0.8);
  opacity: 0;
}

.ji-splash-root.is-drawn .b-dot-ring {
  animation: jiDotHalo 1.2s cubic-bezier(0.16, 1, 0.3, 1) 1.16s 1 forwards;
}

/* 巨幅字母遮罩升起 + Dia 渐变扫光 */
.sc-title {
  margin: 0;
  display: inline-flex;
  align-items: baseline;
  font-size: clamp(54px, 10.6vw, 146px);
  font-weight: 600;
  line-height: 0.96;
  letter-spacing: -0.045em;
  transition: opacity 0.28s ease, transform 0.42s cubic-bezier(0.76, 0, 0.24, 1);
}

.ji-splash-root.is-exiting .sc-title {
  opacity: 0;
  transform: translateY(-28px);
}

.sc-char-mask {
  display: inline-block;
  overflow: hidden;
  padding-bottom: 0.06em;
  margin-bottom: -0.06em;
}

.sc-char {
  display: inline-block;
  transform: translateY(108%);
  opacity: 0;
  background: linear-gradient(
    112deg,
    #faf9f5 0%,
    #faf9f5 32%,
    #93c5fd 48%,
    #ffffff 55%,
    #f4b084 68%,
    #faf9f5 84%
  );
  background-size: 280% 100%;
  background-position: 100% 0;
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  transition:
    transform 0.72s cubic-bezier(0.16, 1, 0.3, 1) calc(0.18s + var(--char-i) * 38ms),
    opacity 0.4s ease calc(0.18s + var(--char-i) * 38ms);
}

.ji-splash-root.is-drawn .sc-char {
  transform: translateY(0);
  opacity: 1;
  animation: jiDiaSweep 2.1s cubic-bezier(0.22, 1, 0.36, 1) calc(0.45s + var(--char-i) * 28ms) 1 forwards;
}

/* 横向建筑分割线 */
.sc-rule {
  width: min(76vw, 960px);
  height: 1px;
  margin: clamp(18px, 2.8vh, 30px) 0 clamp(14px, 2.2vh, 22px);
  background: linear-gradient(
    90deg,
    transparent 0%,
    rgba(96, 165, 250, 0.45) 24%,
    rgba(250, 249, 245, 0.38) 50%,
    rgba(201, 100, 66, 0.52) 76%,
    transparent 100%
  );
  transform: scaleX(0);
  transform-origin: center;
  transition: transform 0.9s cubic-bezier(0.16, 1, 0.3, 1) 0.48s, opacity 0.28s ease;
}

.ji-splash-root.is-drawn .sc-rule {
  transform: scaleX(1);
}

.ji-splash-root.is-exiting .sc-rule {
  opacity: 0;
  transform: scaleX(0.6);
  transition: transform 0.32s ease, opacity 0.24s ease;
}

.sc-sub-row {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: center;
  gap: 12px;
  opacity: 0;
  transform: translateY(12px);
  transition: opacity 0.55s ease 0.62s, transform 0.55s cubic-bezier(0.22, 1, 0.36, 1) 0.62s;
}

.ji-splash-root.is-drawn .sc-sub-row {
  opacity: 1;
  transform: translateY(0);
}

.ji-splash-root.is-exiting .sc-sub-row {
  opacity: 0;
  transform: translateY(-10px);
  transition: opacity 0.22s ease, transform 0.28s ease;
}

.sc-sub-cn {
  font-size: clamp(14px, 1.5vw, 18px);
  font-weight: 600;
  letter-spacing: 0.28em;
  color: #faf9f5;
}

.sc-sub-dot {
  color: #c96442;
  font-weight: 700;
}

.sc-sub-desc {
  font-size: clamp(12.5px, 1.15vw, 15px);
  letter-spacing: 0.08em;
  color: rgba(250, 249, 245, 0.62);
}

/* 底部巨幅编辑式百分比读数 + 右侧状态 */
.sc-bottom {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
  transition: opacity 0.28s ease, transform 0.38s cubic-bezier(0.22, 1, 0.36, 1);
}

.ji-splash-root.is-exiting .sc-bottom {
  opacity: 0;
  transform: translateY(22px);
}

.sc-counter {
  display: inline-flex;
  align-items: flex-start;
  line-height: 0.82;
  opacity: 0;
  transform: translateY(14px);
  transition: opacity 0.5s ease 0.22s, transform 0.55s cubic-bezier(0.22, 1, 0.36, 1) 0.22s;
}

.ji-splash-root.is-drawn .sc-counter {
  opacity: 1;
  transform: translateY(0);
}

.sc-num {
  font-size: clamp(64px, 11vw, 140px);
  font-weight: 300;
  letter-spacing: -0.06em;
  font-variant-numeric: tabular-nums;
  color: rgba(250, 249, 245, 0.94);
}

.sc-pct-sign {
  margin-left: 6px;
  margin-top: 0.14em;
  font-size: clamp(18px, 2.2vw, 30px);
  font-weight: 500;
  color: #c96442;
}

.sc-status-block {
  text-align: right;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
  padding-bottom: 6px;
  opacity: 0;
  transform: translateY(10px);
  transition: opacity 0.5s ease 0.32s, transform 0.5s ease 0.32s;
}

.ji-splash-root.is-drawn .sc-status-block {
  opacity: 1;
  transform: translateY(0);
}

.sc-phase-en {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11px;
  letter-spacing: 0.18em;
  color: rgba(147, 197, 253, 0.88);
}

.sc-phase-cn {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 500;
  letter-spacing: 0.04em;
  color: rgba(250, 249, 245, 0.88);
}

.sc-phase-pulse {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #60a5fa;
  box-shadow: 0 0 10px rgba(96, 165, 250, 0.85);
}

.sc-phase-pulse.ready {
  background: #c96442;
  box-shadow: 0 0 12px rgba(201, 100, 66, 0.95);
}

.sc-coords {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 10.5px;
  letter-spacing: 0.14em;
  color: rgba(250, 249, 245, 0.36);
}

/* 贴底整屏 100vw 进度细线 + 流光彗星头 */
.sc-edge-rail {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  height: 3px;
  z-index: 5;
  background: rgba(250, 249, 245, 0.08);
  transition: opacity 0.25s ease;
}

.ji-splash-root.is-exiting .sc-edge-rail {
  opacity: 0;
}

.sc-edge-fill {
  width: 100%;
  height: 100%;
  transform-origin: left center;
  background: linear-gradient(90deg, #2563eb 0%, #60a5fa 42%, #faf9f5 76%, #c96442 100%);
  will-change: transform;
}

.sc-edge-comet {
  position: absolute;
  top: 50%;
  width: 64px;
  height: 8px;
  transform: translate(-100%, -50%);
  border-radius: 999px;
  background: radial-gradient(ellipse at 100% 50%, rgba(255, 255, 255, 0.95) 0%, rgba(244, 176, 132, 0.5) 45%, transparent 100%);
  filter: blur(2px);
  pointer-events: none;
  transition: opacity 0.2s ease;
}

/* ==================== 无障碍降级 ==================== */
.ji-splash-root.is-reduced .pa-sweep {
  animation: none !important;
}

.ji-splash-root.is-reduced .sc-char,
.ji-splash-root.is-reduced .b-draw,
.ji-splash-root.is-reduced .b-fill,
.ji-splash-root.is-reduced .b-dot-core,
.ji-splash-root.is-reduced .arch-draw,
.ji-splash-root.is-reduced .sc-rule,
.ji-splash-root.is-reduced .sc-sub-row,
.ji-splash-root.is-reduced .sc-counter,
.ji-splash-root.is-reduced .sc-status-block,
.ji-splash-root.is-reduced .sc-top-left {
  transition-duration: 0.14s !important;
  transition-delay: 0s !important;
  animation: none !important;
}

.ji-splash-root.is-reduced .curtain-panel {
  transition: opacity 0.26s ease !important;
  transition-delay: 0s !important;
}

.ji-splash-root.is-reduced.is-exiting .curtain-panel {
  transform: none;
  opacity: 0;
}

.ji-splash-root.is-reduced.is-exiting .sc-badge-mover {
  transition: opacity 0.2s ease !important;
  opacity: 0;
}

/* ==================== 关键帧 ==================== */
@keyframes jiSweepBlue {
  0% { transform: translate3d(-4%, -3%, 0) scale(1); }
  100% { transform: translate3d(6%, 5%, 0) scale(1.08); }
}

@keyframes jiSweepTerra {
  0% { transform: translate3d(4%, 2%, 0) scale(1.02); }
  100% { transform: translate3d(-7%, -5%, 0) scale(1.1); }
}

@keyframes jiSweepIce {
  0% { transform: translate3d(-6%, 4%, 0) scale(0.98); }
  100% { transform: translate3d(6%, -4%, 0) scale(1.06); }
}

@keyframes jiDiaSweep {
  0% { background-position: 100% 0; }
  100% { background-position: 0% 0; }
}

@keyframes jiDotHalo {
  0% { transform: scale(0.9); opacity: 0.95; }
  100% { transform: scale(3.1); opacity: 0; }
}

@media (max-width: 720px) {
  .splash-chrome {
    padding: 20px 20px 30px;
  }
  .sc-meta.muted,
  .sc-meta-sep {
    display: none;
  }
  .sc-lockup {
    flex-direction: column;
    gap: 16px;
  }
  .sc-title {
    font-size: clamp(46px, 14vw, 72px);
  }
  .sc-rule {
    width: 88vw;
  }
  .sc-bottom {
    flex-direction: column;
    align-items: flex-start;
    gap: 14px;
  }
  .sc-status-block {
    align-items: flex-start;
    text-align: left;
  }
}
</style>
