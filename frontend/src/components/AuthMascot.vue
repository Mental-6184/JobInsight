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
const shibaEl = ref<HTMLElement | null>(null)
const bunnyEl = ref<HTMLElement | null>(null)

// 状态优先级：提交按钮期待 > 显示密码偷看 > 密码框捂眼害羞 > 正在输入关注 > 默认跟随
const state = computed<MascotState>(() => {
  if (props.excited) return 'excited'
  if (props.peeking) return 'peek'
  if (props.shy) return 'shy'
  if (props.typing) return 'typing'
  return 'idle'
})

// 三只小动物独立平滑眼珠偏移 & 头部微倾（严格约束在各自眼眶半径内）
const targetCat = { x: 0, y: 0, tilt: 0 }
const targetShiba = { x: 0, y: 0, tilt: 0 }
const targetBunny = { x: 0, y: 0, tilt: 0 }

const catPupil = ref({ x: 0, y: 0 })
const shibaPupil = ref({ x: 0, y: 0 })
const bunnyPupil = ref({ x: 0, y: 0 })

const catTilt = ref(0)
const shibaTilt = ref(0)
const bunnyTilt = ref(0)

// 独立眨眼节奏，让三只伙伴像真正活着一样不同步
const catBlink = ref(false)
const shibaBlink = ref(false)
const bunnyBlink = ref(false)

// 点击逗弄弹跳
const catBounce = ref(false)
const shibaBounce = ref(false)
const bunnyBounce = ref(false)

const catTipIdx = ref(0)
const shibaTipIdx = ref(0)
const bunnyTipIdx = ref(0)
const isTouchDevice = ref(false)

const catIdleTips =
  props.mode === 'register'
    ? ['趴好啦，填表我陪你~', '密码我会乖乖捂眼睛', '30 秒解锁校招热力图']
    : ['喵~ 先看数据再投简历', '输入密码我马上闭眼', '今天也在认真冲刺呀']

const shibaIdleTips = ['汪！我盯着表格', 'Offer 会有的~', '敲完就出发！']
const bunnyIdleTips = ['探个头陪你~', '悄悄加油！', '唔…兔兔在看']

const catBubble = computed(() => {
  if (state.value === 'excited') return props.mode === 'register' ? '出发！开启新旅程 ✨' : '冲呀！Offer 在招手 ✨'
  if (state.value === 'peek') return '只偷偷眯一只眼…嘘！'
  if (state.value === 'shy') return '捂紧眼睛啦，绝不偷看'
  if (state.value === 'typing') return '认真填表中，嗯嗯~'
  return catIdleTips[catTipIdx.value]
})

const shibaBubble = computed(() => {
  if (state.value === 'excited') return '汪汪！点它点它！'
  if (state.value === 'peek') return '歪头瞄一眼密码~'
  if (state.value === 'shy') return '耳朵耷拉遮住啦'
  if (state.value === 'typing') return '写得不错呀！'
  return shibaIdleTips[shibaTipIdx.value]
})

const bunnyBubble = computed(() => {
  if (state.value === 'excited') return '加油呀！'
  if (state.value === 'peek') return '咦…偷看'
  if (state.value === 'shy') return '躲起来了'
  if (state.value === 'typing') return '嗯嗯…'
  return bunnyIdleTips[bunnyTipIdx.value]
})

const showShibaBubble = computed(
  () => state.value !== 'idle' || shibaBounce.value
)
const showBunnyBubble = computed(
  () => state.value === 'excited' || state.value === 'peek' || state.value === 'shy' || bunnyBounce.value
)

let rafId = 0
let catBlinkTimer = 0
let shibaBlinkTimer = 0
let bunnyBlinkTimer = 0
let tipTimer = 0
let pointerX = 0
let pointerY = 0
let hasPointer = false

function computeLook(el: HTMLElement | null, maxR: number, maxTilt: number, out: { x: number; y: number; tilt: number }, focusX: number, focusY: number, eyeCenterRatioY = 0.56) {
  if (!el) return
  const rect = el.getBoundingClientRect()
  if (rect.width === 0 || rect.height === 0) return
  const cx = rect.left + rect.width / 2
  const cy = rect.top + rect.height * eyeCenterRatioY
  const dx = focusX - cx
  const dy = focusY - cy
  const angle = Math.atan2(dy, dx)
  const dist = Math.min(1, Math.hypot(dx, dy) / 280)
  out.x = Math.cos(angle) * maxR * dist
  out.y = Math.sin(angle) * maxR * dist
  out.tilt = Math.max(-maxTilt, Math.min(maxTilt, dx / 140))
}

function handleMouseMove(e: MouseEvent) {
  pointerX = e.clientX
  pointerY = e.clientY
  hasPointer = true
  if (state.value === 'shy') return
  computeLook(catEl.value, 4.1, 4.6, targetCat, e.clientX, e.clientY, 0.56)
  computeLook(shibaEl.value, 3.8, 5.2, targetShiba, e.clientX, e.clientY, 0.56)
  computeLook(bunnyEl.value, 3.3, 5.5, targetBunny, e.clientX, e.clientY, 0.54)
}

function animate() {
  if (state.value === 'shy') {
    targetCat.x = 0; targetCat.y = 0; targetCat.tilt = -6.5
    targetShiba.x = 0; targetShiba.y = 0; targetShiba.tilt = 7.0
    targetBunny.x = -1.5; targetBunny.y = 1.5; targetBunny.tilt = -7.0
  } else if (state.value === 'excited') {
    targetCat.x = 0; targetCat.y = -0.8; targetCat.tilt = 2.8
    targetShiba.x = 0; targetShiba.y = -1.0; targetShiba.tilt = -3.4
    targetBunny.x = 2.0; targetBunny.y = -0.6; targetBunny.tilt = 3.6
  } else if (state.value === 'typing' && !hasPointer) {
    targetCat.x = 3.2; targetCat.y = 2.1; targetCat.tilt = 3.4
    targetShiba.x = -0.5; targetShiba.y = 2.8; targetShiba.tilt = -2.2
    targetBunny.x = 3.0; targetBunny.y = 0.8; targetBunny.tilt = 3.0
  } else if (state.value === 'peek' && isTouchDevice.value) {
    targetCat.x = 2.8; targetCat.y = 2.4; targetCat.tilt = 2.8
    targetShiba.x = -1.2; targetShiba.y = 2.6; targetShiba.tilt = -5.5
    targetBunny.x = 2.8; targetBunny.y = 1.4; targetBunny.tilt = 2.6
  }

  const ease = 0.16
  catPupil.value = {
    x: catPupil.value.x + (targetCat.x - catPupil.value.x) * ease,
    y: catPupil.value.y + (targetCat.y - catPupil.value.y) * ease
  }
  shibaPupil.value = {
    x: shibaPupil.value.x + (targetShiba.x - shibaPupil.value.x) * 0.14,
    y: shibaPupil.value.y + (targetShiba.y - shibaPupil.value.y) * 0.14
  }
  bunnyPupil.value = {
    x: bunnyPupil.value.x + (targetBunny.x - bunnyPupil.value.x) * 0.13,
    y: bunnyPupil.value.y + (targetBunny.y - bunnyPupil.value.y) * 0.13
  }

  catTilt.value += (targetCat.tilt - catTilt.value) * 0.14
  shibaTilt.value += (targetShiba.tilt - shibaTilt.value) * 0.13
  bunnyTilt.value += (targetBunny.tilt - bunnyTilt.value) * 0.12

  rafId = window.requestAnimationFrame(animate)
}

function triggerBounce(which: 'cat' | 'shiba' | 'bunny') {
  if (which === 'cat') {
    catBounce.value = false
    window.requestAnimationFrame(() => { catBounce.value = true })
    if (state.value === 'idle') catTipIdx.value = (catTipIdx.value + 1) % catIdleTips.length
  } else if (which === 'shiba') {
    shibaBounce.value = false
    window.requestAnimationFrame(() => { shibaBounce.value = true })
    if (state.value === 'idle') shibaTipIdx.value = (shibaTipIdx.value + 1) % shibaIdleTips.length
    window.setTimeout(() => { if (state.value === 'idle') shibaBounce.value = false }, 2200)
  } else {
    bunnyBounce.value = false
    window.requestAnimationFrame(() => { bunnyBounce.value = true })
    if (state.value === 'idle') bunnyTipIdx.value = (bunnyTipIdx.value + 1) % bunnyIdleTips.length
    window.setTimeout(() => { if (state.value === 'idle') bunnyBounce.value = false }, 2200)
  }
}

watch(state, (next) => {
  if (next === 'peek') {
    targetCat.x = 2.6; targetCat.y = 2.6; targetCat.tilt = 3.0
    targetShiba.x = -1.6; targetShiba.y = 2.6; targetShiba.tilt = -6.2
    targetBunny.x = 3.0; targetBunny.y = 1.6; targetBunny.tilt = 3.0
  } else if (next === 'excited') {
    catBounce.value = false; shibaBounce.value = false; bunnyBounce.value = false
    window.requestAnimationFrame(() => {
      catBounce.value = true
      shibaBounce.value = true
      bunnyBounce.value = true
    })
  } else if (next === 'idle' && hasPointer) {
    computeLook(catEl.value, 4.1, 4.6, targetCat, pointerX, pointerY, 0.56)
    computeLook(shibaEl.value, 3.8, 5.2, targetShiba, pointerX, pointerY, 0.56)
    computeLook(bunnyEl.value, 3.6, 5.0, targetBunny, pointerX, pointerY, 0.52)
  } else if (next === 'typing') {
    targetCat.x = 3.2; targetCat.y = 2.1; targetCat.tilt = 3.4
    targetShiba.x = -0.6; targetShiba.y = 2.8; targetShiba.tilt = -2.2
    targetBunny.x = 3.0; targetBunny.y = 0.8; targetBunny.tilt = 3.0
  }
})

onMounted(() => {
  isTouchDevice.value = window.matchMedia?.('(pointer: coarse)').matches ?? false
  window.addEventListener('mousemove', handleMouseMove, { passive: true })
  rafId = window.requestAnimationFrame(animate)

  catBlinkTimer = window.setInterval(() => {
    if (state.value !== 'idle' && state.value !== 'typing') return
    catBlink.value = true
    window.setTimeout(() => { catBlink.value = false }, 145)
  }, 3500)

  shibaBlinkTimer = window.setInterval(() => {
    if (state.value !== 'idle' && state.value !== 'typing') return
    shibaBlink.value = true
    window.setTimeout(() => { shibaBlink.value = false }, 135)
  }, 4300)

  bunnyBlinkTimer = window.setInterval(() => {
    if (state.value !== 'idle' && state.value !== 'typing') return
    bunnyBlink.value = true
    window.setTimeout(() => { bunnyBlink.value = false }, 160)
  }, 5100)

  tipTimer = window.setInterval(() => {
    if (state.value === 'idle') {
      catTipIdx.value = (catTipIdx.value + 1) % catIdleTips.length
    }
  }, 4800)
})

onUnmounted(() => {
  window.removeEventListener('mousemove', handleMouseMove)
  window.cancelAnimationFrame(rafId)
  window.clearInterval(catBlinkTimer)
  window.clearInterval(shibaBlinkTimer)
  window.clearInterval(bunnyBlinkTimer)
  window.clearInterval(tipTimer)
})
</script>

<template>
  <!-- ① 左上边框：三花小猫 -->
  <div
    ref="catEl"
    class="peek-mascot mascot-cat"
    :class="`is-${state}`"
    @click="triggerBounce('cat')"
    title="点我逗逗三花小猫~"
  >
    <transition name="bubble-pop" mode="out-in">
      <div :key="`${state}-${state === 'idle' ? catTipIdx : 's'}`" class="peek-bubble cat-bubble" :class="`b-${state}`">
        {{ catBubble }}
      </div>
    </transition>

    <svg viewBox="0 0 180 112" class="peek-svg cat-svg" :class="{ bouncing: catBounce }" role="img" aria-label="趴在左上边框的互动小猫">
      <defs>
        <clipPath id="ji-cat-eye-l"><circle cx="71" cy="60" r="10.4" /></clipPath>
        <clipPath id="ji-cat-eye-r"><circle cx="109" cy="60" r="10.4" /></clipPath>
        <linearGradient id="ji-cat-fur" x1="90" y1="18" x2="90" y2="96" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#FFFDF9" />
          <stop offset="100%" stop-color="#F6EFE4" />
        </linearGradient>
        <linearGradient id="ji-cat-patch" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#E7B38A" />
          <stop offset="100%" stop-color="#D48B5C" />
        </linearGradient>
        <radialGradient id="ji-blush-soft" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#F59AA4" stop-opacity="0.78" />
          <stop offset="100%" stop-color="#F59AA4" stop-opacity="0" />
        </radialGradient>
      </defs>

      <!-- 小尾巴 -->
      <path class="cat-tail" d="M134 90 C150 84, 158 68, 152 54 C148 45, 141 48, 143 55" fill="none" stroke="#2C2825" stroke-width="3.2" stroke-linecap="round" />
      <path class="cat-tail" d="M134 90 C150 84, 158 68, 152 54" fill="none" stroke="#D48B5C" stroke-width="1.4" stroke-linecap="round" opacity="0.72" />
      <ellipse cx="90" cy="96" rx="52" ry="6" fill="rgba(28, 25, 23, 0.08)" />

      <g
        class="head-group cat-head"
        :style="{
          transform:
            state === 'shy'
              ? 'translate(-2px, 5px) rotate(-6deg)'
              : state === 'excited'
                ? 'translate(0px, -4px) rotate(2deg)'
                : `rotate(${catTilt.toFixed(2)}deg)`
        }"
      >
        <g class="ear cat-ear-l">
          <path d="M52 47 C46 28, 47 16, 54 15 C61 14, 70 25, 74 36 Z" fill="url(#ji-cat-fur)" stroke="#2C2825" stroke-width="2.6" stroke-linejoin="round" />
          <path d="M54 39 C51 28, 52 22, 56 22 C60 22, 65 28, 67 34 Z" fill="#F8C6CE" opacity="0.88" />
        </g>
        <g class="ear cat-ear-r">
          <path d="M128 47 C134 28, 133 16, 126 15 C119 14, 110 25, 106 36 Z" fill="url(#ji-cat-fur)" stroke="#2C2825" stroke-width="2.6" stroke-linejoin="round" />
          <path d="M126 39 C129 28, 128 22, 124 22 C120 22, 115 28, 113 34 Z" fill="#F8C6CE" opacity="0.88" />
        </g>

        <path d="M44 68 C44 43, 62 30, 90 30 C118 30, 136 43, 136 68 C136 86, 122 96, 90 96 C58 96, 44 86, 44 68 Z" fill="url(#ji-cat-fur)" stroke="#2C2825" stroke-width="2.6" />
        <path d="M84 31 C84 38, 86 42, 87 43 M90 30 C90 39, 90 43, 90 45 M96 31 C96 38, 94 42, 93 43" stroke="#D48B5C" stroke-width="3.2" stroke-linecap="round" opacity="0.72" />
        <path d="M111 35 C122 39, 131 48, 134 59 C127 56, 120 51, 115 44 C112 40, 110 38, 111 35 Z" fill="url(#ji-cat-patch)" opacity="0.72" />

        <ellipse cx="56" cy="71" rx="10" ry="6" fill="url(#ji-blush-soft)" :style="{ opacity: state === 'shy' || state === 'excited' ? 0.98 : 0.62 }" class="blush" />
        <ellipse cx="124" cy="71" rx="10" ry="6" fill="url(#ji-blush-soft)" :style="{ opacity: state === 'shy' || state === 'excited' ? 0.98 : 0.62 }" class="blush" />

        <g stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" opacity="0.68">
          <path d="M47 68 L36 65" /><path d="M46 73 L35 74" />
          <path d="M133 68 L144 65" /><path d="M134 73 L145 74" />
        </g>

        <!-- 左眼 -->
        <g v-if="state === 'excited'">
          <path d="M62 62 Q71 51 80 62" fill="none" stroke="#2C2825" stroke-width="3" stroke-linecap="round" />
          <path d="M71 45 L72.2 48.2 L75.5 49 L72.2 50 L71 53 L69.8 50 L66.5 49 L69.8 48.2 Z" fill="#F59E0B" class="sparkle" />
        </g>
        <g v-else-if="state === 'shy' || state === 'peek' || catBlink">
          <path d="M62 61 Q71 67 80 61" fill="none" stroke="#2C2825" stroke-width="2.6" stroke-linecap="round" />
          <path d="M61 60 L58 57" stroke="#2C2825" stroke-width="1.7" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="71" cy="60" r="10.8" fill="#FFFFFF" stroke="#2C2825" stroke-width="2.1" />
          <g clip-path="url(#ji-cat-eye-l)">
            <g :transform="`translate(${catPupil.x.toFixed(2)}, ${catPupil.y.toFixed(2)})`">
              <circle cx="71" cy="60" r="5.2" fill="#2C2825" />
              <circle cx="73" cy="57.8" r="2" fill="#FFFFFF" />
              <circle cx="69" cy="62.2" r="0.95" fill="#FFFFFF" opacity="0.82" />
            </g>
          </g>
        </g>

        <!-- 右眼 -->
        <g v-if="state === 'excited'">
          <path d="M100 62 Q109 51 118 62" fill="none" stroke="#2C2825" stroke-width="3" stroke-linecap="round" />
          <path d="M109 45 L110.2 48.2 L113.5 49 L110.2 50 L109 53 L107.8 50 L104.5 49 L107.8 48.2 Z" fill="#F59E0B" class="sparkle" />
        </g>
        <g v-else-if="state === 'shy' || catBlink">
          <path d="M100 61 Q109 67 118 61" fill="none" stroke="#2C2825" stroke-width="2.6" stroke-linecap="round" />
          <path d="M119 60 L122 57" stroke="#2C2825" stroke-width="1.7" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="109" cy="60" r="10.8" fill="#FFFFFF" stroke="#2C2825" stroke-width="2.1" />
          <g clip-path="url(#ji-cat-eye-r)">
            <g :transform="`translate(${catPupil.x.toFixed(2)}, ${catPupil.y.toFixed(2)})`">
              <circle cx="109" cy="60" r="5.2" fill="#2C2825" />
              <circle cx="111" cy="57.8" r="2" fill="#FFFFFF" />
              <circle cx="107" cy="62.2" r="0.95" fill="#FFFFFF" opacity="0.82" />
            </g>
            <template v-if="state === 'peek'">
              <path d="M96 47 H122 V57.5 Q109 53.5 96 57.5 Z" fill="#F6EFE4" />
              <path d="M98 57 Q109 53.2 120 57" fill="none" stroke="#2C2825" stroke-width="2.2" stroke-linecap="round" />
            </template>
          </g>
        </g>

        <!-- 害羞小汗滴 -->
        <path v-if="state === 'shy'" d="M126 42 Q130 49 126 52 Q122 49 126 42 Z" fill="#93C5FD" stroke="#2C2825" stroke-width="1.2" class="sweat-drop" />

        <path d="M87.2 69.5 Q90 67.8 92.8 69.5 Q90 73.2 87.2 69.5 Z" fill="#EC8A96" stroke="#2C2825" stroke-width="1.2" stroke-linejoin="round" />
        <g v-if="state === 'excited'">
          <path d="M82.5 74.2 Q86.2 79 90 74.2 Q93.8 79 97.5 74.2" fill="none" stroke="#2C2825" stroke-width="2.1" stroke-linecap="round" />
          <path d="M86.2 77 Q90 83 93.8 77 Z" fill="#F28E9A" stroke="#2C2825" stroke-width="1.4" stroke-linejoin="round" />
        </g>
        <path v-else-if="state === 'shy'" d="M85.5 75.5 Q90 78.2 94.5 75.5" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
        <path v-else-if="state === 'peek'" d="M84 74.8 Q87 78 90 74.8 Q93 77.2 96 73.6" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
        <path v-else-if="state === 'typing'" d="M85.5 74.5 Q90 77 94.5 74.5" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
        <path v-else d="M83.5 74 Q86.8 77.8 90 74 Q93.2 77.8 96.5 74" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
      </g>

      <g class="paw cat-paw-l" :class="`p-${state}`">
        <rect x="49" y="81" width="29" height="25" rx="12" fill="url(#ji-cat-fur)" stroke="#2C2825" stroke-width="2.5" />
        <path d="M58.5 87 V94 M68.5 87 V94" stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" opacity="0.7" />
      </g>
      <g class="paw cat-paw-r" :class="`p-${state}`">
        <rect x="102" y="81" width="29" height="25" rx="12" fill="url(#ji-cat-fur)" stroke="#2C2825" stroke-width="2.5" />
        <path d="M111.5 87 V94 M121.5 87 V94" stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" opacity="0.7" />
      </g>
      <line x1="36" y1="96" x2="144" y2="96" stroke="#2C2825" stroke-width="0.6" opacity="0.08" />
    </svg>
  </div>

  <!-- ② 右上边框：柴犬小狗（趴在表单上方，表情更活泼） -->
  <div
    ref="shibaEl"
    class="peek-mascot mascot-shiba"
    :class="`is-${state}`"
    @click="triggerBounce('shiba')"
    title="点我逗逗柴犬小狗~"
  >
    <transition name="bubble-pop" mode="out-in">
      <div v-if="showShibaBubble" :key="`${state}-shiba-${shibaTipIdx}`" class="peek-bubble shiba-bubble" :class="`b-${state}`">
        {{ shibaBubble }}
      </div>
    </transition>

    <svg viewBox="0 0 180 112" class="peek-svg shiba-svg" :class="{ bouncing: shibaBounce }" role="img" aria-label="趴在右上边框的互动柴犬">
      <defs>
        <clipPath id="ji-shiba-eye-l"><circle cx="71" cy="61" r="9.6" /></clipPath>
        <clipPath id="ji-shiba-eye-r"><circle cx="109" cy="61" r="9.6" /></clipPath>
        <linearGradient id="ji-shiba-coat" x1="90" y1="20" x2="90" y2="96" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#EBAE71" />
          <stop offset="100%" stop-color="#DD9252" />
        </linearGradient>
        <linearGradient id="ji-shiba-cream" x1="90" y1="45" x2="90" y2="96" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#FFFDF8" />
          <stop offset="100%" stop-color="#F7EFE3" />
        </linearGradient>
      </defs>

      <!-- 卷卷小尾巴 -->
      <path class="shiba-tail" d="M48 89 C32 82, 27 65, 36 55 C42 49, 49 54, 46 61 C44 65, 40 65, 40 62" fill="none" stroke="#2C2825" stroke-width="3.2" stroke-linecap="round" />
      <path class="shiba-tail" d="M48 89 C32 82, 27 65, 36 55" fill="none" stroke="#E8A262" stroke-width="1.6" stroke-linecap="round" opacity="0.85" />
      <ellipse cx="90" cy="96" rx="53" ry="6" fill="rgba(28, 25, 23, 0.08)" />

      <g
        class="head-group shiba-head"
        :style="{
          transform:
            state === 'shy'
              ? 'translate(2px, 6px) rotate(7deg)'
              : state === 'excited'
                ? 'translate(0px, -4px) rotate(-2.5deg)'
                : `rotate(${shibaTilt.toFixed(2)}deg)`
        }"
      >
        <!-- 柴犬圆润三角耳（害羞时耷拉盖下来） -->
        <g class="ear shiba-ear-l" :class="`e-${state}`">
          <path d="M51 48 C41 31, 41 18, 49 16 C58 14, 68 24, 73 36 Z" fill="url(#ji-shiba-coat)" stroke="#2C2825" stroke-width="2.6" stroke-linejoin="round" />
          <path d="M52 40 C47 30, 47 24, 51 22 C56 21, 62 27, 65 34 Z" fill="#FFF3E0" opacity="0.92" />
        </g>
        <g class="ear shiba-ear-r" :class="`e-${state}`">
          <path d="M129 48 C139 31, 139 18, 131 16 C122 14, 112 24, 107 36 Z" fill="url(#ji-shiba-coat)" stroke="#2C2825" stroke-width="2.6" stroke-linejoin="round" />
          <path d="M128 40 C133 30, 133 24, 129 22 C124 21, 118 27, 115 34 Z" fill="#FFF3E0" opacity="0.92" />
        </g>

        <!-- 圆乎乎柴犬脸庞 + 奶油脸颊 -->
        <path d="M41 68 C41 42, 60 30, 90 30 C120 30, 139 42, 139 68 C139 87, 123 96, 90 96 C57 96, 41 87, 41 68 Z" fill="url(#ji-shiba-coat)" stroke="#2C2825" stroke-width="2.6" />
        <!-- 经典 M 字奶油毛脸 -->
        <path
          d="M44 71 C46 57, 56 54, 68 57 C78 60, 84 62, 90 56 C96 62, 102 60, 112 57 C124 54, 134 57, 136 71 C134 86, 121 95, 90 95 C59 95, 46 86, 44 71 Z"
          fill="url(#ji-shiba-cream)"
        />

        <!-- 柴犬标志性圆眉毛豆豆（随情绪升降倾斜！） -->
        <ellipse
          cx="71"
          cy="45"
          rx="5.2"
          ry="3.1"
          fill="#FFF8EC"
          class="shiba-brow"
          :style="{ transform: state === 'typing' || state === 'excited' ? 'translateY(-2.5px)' : state === 'shy' ? 'translateY(3px) rotate(16deg)' : state === 'peek' ? 'translateY(-2px) rotate(-14deg)' : 'none' }"
        />
        <ellipse
          cx="109"
          cy="45"
          rx="5.2"
          ry="3.1"
          fill="#FFF8EC"
          class="shiba-brow"
          :style="{ transform: state === 'typing' || state === 'excited' ? 'translateY(-2.5px)' : state === 'shy' ? 'translateY(3px) rotate(-16deg)' : state === 'peek' ? 'translateY(1px) rotate(8deg)' : 'none' }"
        />

        <!-- 腮红 -->
        <ellipse cx="55" cy="72" rx="10" ry="6" fill="url(#ji-blush-soft)" :style="{ opacity: state === 'shy' || state === 'excited' ? 0.96 : 0.56 }" class="blush" />
        <ellipse cx="125" cy="72" rx="10" ry="6" fill="url(#ji-blush-soft)" :style="{ opacity: state === 'shy' || state === 'excited' ? 0.96 : 0.56 }" class="blush" />

        <!-- 柴犬左眼 -->
        <g v-if="state === 'excited'">
          <path d="M62 63 Q71 52 80 63" fill="none" stroke="#2C2825" stroke-width="3" stroke-linecap="round" />
        </g>
        <g v-else-if="state === 'shy' || shibaBlink">
          <path d="M62 62 Q71 67 80 62" fill="none" stroke="#2C2825" stroke-width="2.6" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="71" cy="61" r="10.0" fill="#FFFFFF" stroke="#2C2825" stroke-width="2.1" />
          <g clip-path="url(#ji-shiba-eye-l)">
            <g :transform="`translate(${shibaPupil.x.toFixed(2)}, ${shibaPupil.y.toFixed(2)})`">
              <circle cx="71" cy="61" r="5.0" fill="#2C2825" />
              <circle cx="73" cy="58.8" r="1.9" fill="#FFFFFF" />
              <circle cx="69" cy="63.1" r="0.9" fill="#FFFFFF" opacity="0.82" />
            </g>
            <!-- 偷看：左眼俏皮半眯 -->
            <template v-if="state === 'peek'">
              <path d="M59 48 H83 V58 Q71 54.5 59 58 Z" fill="#F7EFE3" />
              <path d="M61 57.5 Q71 54.2 81 57.5" fill="none" stroke="#2C2825" stroke-width="2.2" stroke-linecap="round" />
            </template>
          </g>
        </g>

        <!-- 柴犬右眼 -->
        <g v-if="state === 'excited'">
          <path d="M100 63 Q109 52 118 63" fill="none" stroke="#2C2825" stroke-width="3" stroke-linecap="round" />
        </g>
        <g v-else-if="state === 'shy' || state === 'peek' || shibaBlink">
          <path d="M100 62 Q109 67 118 62" fill="none" stroke="#2C2825" stroke-width="2.6" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="109" cy="61" r="10.0" fill="#FFFFFF" stroke="#2C2825" stroke-width="2.1" />
          <g clip-path="url(#ji-shiba-eye-r)">
            <g :transform="`translate(${shibaPupil.x.toFixed(2)}, ${shibaPupil.y.toFixed(2)})`">
              <circle cx="109" cy="61" r="5.0" fill="#2C2825" />
              <circle cx="111" cy="58.8" r="1.9" fill="#FFFFFF" />
              <circle cx="107" cy="63.1" r="0.9" fill="#FFFFFF" opacity="0.82" />
            </g>
          </g>
        </g>

        <!-- 开心冒出的小爱心 -->
        <path
          v-if="state === 'excited'"
          d="M140 36 C136 30, 128 33, 132 40 L140 48 L148 40 C152 33, 144 30, 140 36 Z"
          fill="#F472B6"
          stroke="#2C2825"
          stroke-width="1.3"
          class="float-heart"
        />

        <!-- 圆润小黑鼻 + 微笑吐舌 -->
        <ellipse cx="90" cy="69.5" rx="5.2" ry="3.7" fill="#2C2825" />
        <ellipse cx="88.6" cy="68.3" rx="1.6" ry="1.0" fill="#FFFFFF" opacity="0.65" />

        <g v-if="state === 'excited'">
          <path d="M81 74 Q85.5 79.5 90 74.5 Q94.5 79.5 99 74" fill="none" stroke="#2C2825" stroke-width="2.2" stroke-linecap="round" />
          <path d="M85.5 77.2 C85.5 85, 94.5 85, 94.5 77.2 Z" fill="#F28E9A" stroke="#2C2825" stroke-width="1.5" class="tongue-pant" />
        </g>
        <path v-else-if="state === 'shy'" d="M85 76.5 Q90 74.2 95 76.5" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
        <g v-else-if="state === 'peek'">
          <path d="M83.5 74.5 Q87 78.2 90 74.5 Q93.5 77 96.5 73.5" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
        </g>
        <g v-else>
          <path d="M82.5 74.5 Q86.2 79 90 74.5 Q93.8 79 97.5 74.5" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
          <path v-if="state === 'typing'" d="M87.5 77.5 Q90 82 92.5 77.5" fill="#F28E9A" stroke="#2C2825" stroke-width="1.2" />
        </g>
      </g>

      <!-- 柴犬小肉爪（棕色爪垫搭在边框上） -->
      <g class="paw shiba-paw-l" :class="`p-${state}`">
        <rect x="49" y="81" width="29" height="25" rx="12" fill="url(#ji-shiba-cream)" stroke="#2C2825" stroke-width="2.5" />
        <path d="M58.5 87 V94 M68.5 87 V94" stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" opacity="0.7" />
      </g>
      <g class="paw shiba-paw-r" :class="`p-${state}`">
        <rect x="102" y="81" width="29" height="25" rx="12" fill="url(#ji-shiba-cream)" stroke="#2C2825" stroke-width="2.5" />
        <path d="M111.5 87 V94 M121.5 87 V94" stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" opacity="0.7" />
      </g>
      <line x1="36" y1="96" x2="144" y2="96" stroke="#2C2825" stroke-width="0.6" opacity="0.08" />
    </svg>
  </div>

  <!-- ③ 左侧边框：正脸探头的软萌长耳小兔（抓着卡片左边缘歪头偷看） -->
  <div
    ref="bunnyEl"
    class="peek-mascot mascot-bunny"
    :class="`is-${state}`"
    @click="triggerBounce('bunny')"
    title="点我逗逗长耳兔兔~"
  >
    <transition name="bubble-pop" mode="out-in">
      <div v-if="showBunnyBubble" :key="`${state}-bunny-${bunnyTipIdx}`" class="peek-bubble bunny-bubble" :class="`b-${state}`">
        {{ bunnyBubble }}
      </div>
    </transition>

    <svg viewBox="0 0 116 156" class="peek-svg bunny-svg" :class="{ bouncing: bunnyBounce }" role="img" aria-label="趴在左侧边框探头的可爱小兔">
      <defs>
        <clipPath id="ji-bunny-eye-l"><circle cx="39" cy="84" r="8.2" /></clipPath>
        <clipPath id="ji-bunny-eye-r"><circle cx="63" cy="84" r="8.2" /></clipPath>
        <linearGradient id="ji-bunny-fur" x1="51" y1="24" x2="51" y2="132" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#FFFDFB" />
          <stop offset="100%" stop-color="#F6EFE8" />
        </linearGradient>
      </defs>

      <!-- 紧贴卡片左边缘的轻柔投影 -->
      <ellipse cx="80" cy="96" rx="5.5" ry="40" fill="rgba(28, 25, 23, 0.08)" />

      <!-- 圆嘟嘟小肩膀/身体（自然贴合在卡片左边缘 x=81 后方） -->
      <path
        d="M81 106 C60 105, 34 111, 29 128 C27 136, 36 141, 81 140 Z"
        fill="url(#ji-bunny-fur)"
        stroke="#2C2825"
        stroke-width="2.5"
        stroke-linejoin="round"
      />

      <!-- 兔子圆圆正脸（水平双眼！自然略向右倾探头看表单） -->
      <g
        class="head-group bunny-head"
        :style="{
          transform:
            state === 'shy'
              ? 'translate(-11px, 5px) rotate(-12deg)'
              : state === 'excited'
                ? 'translate(4px, -3px) rotate(6deg)'
                : state === 'typing'
                  ? 'translate(4px, 0px) rotate(7deg)'
                  : `translate(0px, 0px) rotate(${(4 + bunnyTilt * 0.65).toFixed(2)}deg)`
        }"
      >
        <!-- 左长耳 -->
        <g class="ear bunny-ear-l" :class="`be-${state}`">
          <path
            d="M35 64 C24 38, 22 14, 33 12 C43 10, 49 34, 48 60 Z"
            fill="url(#ji-bunny-fur)"
            stroke="#2C2825"
            stroke-width="2.5"
            stroke-linejoin="round"
          />
          <path d="M35 56 C29 37, 29 22, 34 21 C39 20, 43 35, 43 54 Z" fill="#F9CDD4" opacity="0.92" />
        </g>

        <!-- 右长耳（略向外翘，俏皮灵动） -->
        <g class="ear bunny-ear-r" :class="`be-${state}`">
          <path
            d="M54 60 C55 34, 62 12, 72 15 C82 18, 76 42, 66 65 Z"
            fill="url(#ji-bunny-fur)"
            stroke="#2C2825"
            stroke-width="2.5"
            stroke-linejoin="round"
          />
          <path d="M58 54 C60 35, 65 23, 69 24 C73 25, 70 39, 64 57 Z" fill="#F9CDD4" opacity="0.92" />
        </g>

        <!-- 软糯麻薯圆脸蛋 -->
        <path
          d="M17 86 C17 65, 32 55, 51 55 C70 55, 83 65, 83 86 C83 106, 70 115, 51 115 C32 115, 17 106, 17 86 Z"
          fill="url(#ji-bunny-fur)"
          stroke="#2C2825"
          stroke-width="2.6"
        />

        <!-- 脸颊小粉腮红（左右水平对称） -->
        <ellipse cx="27" cy="95" rx="7.5" ry="4.5" fill="url(#ji-blush-soft)" :style="{ opacity: state === 'shy' || state === 'excited' ? 0.96 : 0.65 }" class="blush" />
        <ellipse cx="75" cy="95" rx="7.5" ry="4.5" fill="url(#ji-blush-soft)" :style="{ opacity: state === 'shy' || state === 'excited' ? 0.96 : 0.65 }" class="blush" />

        <!-- 水平左眼 -->
        <g v-if="state === 'excited'">
          <path d="M31.5 85.5 Q39 76.5 46.5 85.5" fill="none" stroke="#2C2825" stroke-width="2.7" stroke-linecap="round" />
        </g>
        <g v-else-if="state === 'shy' || state === 'peek' || bunnyBlink">
          <path d="M32 85 Q39 89.5 46 85" fill="none" stroke="#2C2825" stroke-width="2.4" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="39" cy="84" r="8.5" fill="#FFFFFF" stroke="#2C2825" stroke-width="2.0" />
          <g clip-path="url(#ji-bunny-eye-l)">
            <g :transform="`translate(${bunnyPupil.x.toFixed(2)}, ${bunnyPupil.y.toFixed(2)})`">
              <circle cx="39" cy="84" r="4.3" fill="#2C2825" />
              <circle cx="40.6" cy="82.2" r="1.65" fill="#FFFFFF" />
              <circle cx="37.4" cy="85.8" r="0.8" fill="#FFFFFF" opacity="0.82" />
            </g>
          </g>
        </g>

        <!-- 水平右眼（偷看时这只靠近表单的眼睛半眯瞄你！） -->
        <g v-if="state === 'excited'">
          <path d="M55.5 85.5 Q63 76.5 70.5 85.5" fill="none" stroke="#2C2825" stroke-width="2.7" stroke-linecap="round" />
        </g>
        <g v-else-if="state === 'shy' || bunnyBlink">
          <path d="M56 85 Q63 89.5 70 85" fill="none" stroke="#2C2825" stroke-width="2.4" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="63" cy="84" r="8.5" fill="#FFFFFF" stroke="#2C2825" stroke-width="2.0" />
          <g clip-path="url(#ji-bunny-eye-r)">
            <g :transform="`translate(${bunnyPupil.x.toFixed(2)}, ${bunnyPupil.y.toFixed(2)})`">
              <circle cx="63" cy="84" r="4.3" fill="#2C2825" />
              <circle cx="64.6" cy="82.2" r="1.65" fill="#FFFFFF" />
              <circle cx="61.4" cy="85.8" r="0.8" fill="#FFFFFF" opacity="0.82" />
            </g>
            <template v-if="state === 'peek'">
              <path d="M53 74 H73 V82 Q63 78.5 53 82 Z" fill="#F6EFE8" />
              <path d="M55 81.5 Q63 78.2 71 81.5" fill="none" stroke="#2C2825" stroke-width="1.9" stroke-linecap="round" />
            </template>
          </g>
        </g>

        <!-- 小粉鼻（微抽动）+ 可爱 ω 嘴 -->
        <g class="bunny-nose">
          <path d="M48.5 91 Q51 89.4 53.5 91 Q51 94.2 48.5 91 Z" fill="#F29AA7" stroke="#2C2825" stroke-width="1.15" stroke-linejoin="round" />
        </g>
        <circle v-if="state === 'peek'" cx="51" cy="97.5" r="2.6" fill="#F28E9A" stroke="#2C2825" stroke-width="1.25" />
        <g v-else-if="state === 'excited'">
          <path d="M45.5 95.5 Q48.2 99 51 95.5 Q53.8 99 56.5 95.5" fill="none" stroke="#2C2825" stroke-width="1.85" stroke-linecap="round" />
          <path d="M48.2 97.5 Q51 102 53.8 97.5 Z" fill="#F28E9A" stroke="#2C2825" stroke-width="1.2" />
        </g>
        <path v-else-if="state === 'shy'" d="M47.5 97.2 Q51 95 54.5 97.2" fill="none" stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" />
        <path v-else d="M46 95.4 Q48.5 98.4 51 95.4 Q53.5 98.4 56 95.4" fill="none" stroke="#2C2825" stroke-width="1.85" stroke-linecap="round" />

        <!-- 害羞小汗滴 / 开心小爱心 -->
        <path v-if="state === 'shy'" d="M22 65 Q25.5 71 22 73.5 Q18.5 71 22 65 Z" fill="#93C5FD" stroke="#2C2825" stroke-width="1.15" class="sweat-drop" />
        <path
          v-if="state === 'excited'"
          d="M15 58 C10 52, 3 56, 8 62 L15 69 L22 62 C27 56, 20 52, 15 58 Z"
          fill="#FB7185"
          stroke="#2C2825"
          stroke-width="1.2"
          class="float-heart"
        />
      </g>

      <!-- 右爪子扒在卡片左侧竖边框上（一只略靠上脸旁扶边，一只靠下稳稳趴着） -->
      <g class="paw bunny-paw-t" :class="`bp-${state}`">
        <rect x="74" y="88" width="21" height="17" rx="8.5" fill="url(#ji-bunny-fur)" stroke="#2C2825" stroke-width="2.3" />
        <path d="M84 93.5 H90 M84 99 H90" stroke="#2C2825" stroke-width="1.5" stroke-linecap="round" opacity="0.68" />
      </g>
      <g class="paw bunny-paw-b" :class="`bp-${state}`">
        <rect x="71" y="114" width="23" height="18" rx="9" fill="url(#ji-bunny-fur)" stroke="#2C2825" stroke-width="2.3" />
        <path d="M81 120 H88 M81 126 H88" stroke="#2C2825" stroke-width="1.5" stroke-linecap="round" opacity="0.68" />
      </g>
    </svg>
  </div>
</template>

<style scoped>
.peek-mascot {
  position: absolute;
  z-index: 6;
  display: inline-flex;
  align-items: flex-start;
  cursor: pointer;
  user-select: none;
  pointer-events: auto;
}

/* ① 左上三花猫 */
.mascot-cat {
  top: -78px;
  left: 42px;
}
.cat-svg {
  width: 152px;
  height: 95px;
}

/* ② 右上柴犬小狗 */
.mascot-shiba {
  top: -76px;
  right: 54px;
}
.shiba-svg {
  width: 148px;
  height: 93px;
}

/* ③ 左侧边框长耳小兔（正脸歪头扒在左边框上） */
.mascot-bunny {
  left: -78px;
  top: 50%;
  transform: translateY(-50%);
}
.bunny-svg {
  width: 112px;
  height: 150px;
}

.peek-svg {
  display: block;
  overflow: visible;
  filter: drop-shadow(0 6px 14px rgba(28, 25, 23, 0.08));
}
.peek-svg.bouncing {
  animation: mascotBounce 0.48s cubic-bezier(0.22, 1, 0.36, 1);
}

.head-group {
  transform-origin: 90px 80px;
  transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}
.bunny-head {
  transform-origin: 54px 104px;
}

.ear {
  transform-box: fill-box;
  transform-origin: bottom center;
  transition: transform 0.28s cubic-bezier(0.22, 1, 0.36, 1);
}
.shiba-brow {
  transform-box: fill-box;
  transform-origin: center;
  transition: transform 0.22s ease;
}
.blush {
  transition: opacity 0.25s ease;
}

/* 尾巴动画 */
.cat-tail {
  transform-origin: 134px 90px;
  animation: tailSway 3.4s ease-in-out infinite;
}
.is-excited .cat-tail {
  animation: tailSwayFast 0.45s ease-in-out infinite;
}
.shiba-tail {
  transform-origin: 48px 89px;
  animation: shibaTail 2.2s ease-in-out infinite;
}
.is-excited .shiba-tail {
  animation: shibaTailFast 0.32s ease-in-out infinite;
}

/* 耳朵反应 */
.is-excited .cat-ear-l,
.is-excited .shiba-ear-l {
  animation: earWiggleL 0.55s ease-in-out infinite alternate;
}
.is-excited .cat-ear-r,
.is-excited .shiba-ear-r {
  animation: earWiggleR 0.55s ease-in-out infinite alternate;
}
.shiba-ear-l.e-shy {
  transform: rotate(-30deg) translateY(6px);
}
.shiba-ear-r.e-shy {
  transform: rotate(30deg) translateY(6px);
}
.shiba-ear-l.e-peek {
  transform: rotate(-8deg);
}
.shiba-ear-r.e-peek {
  transform: rotate(18deg) translateY(4px);
}

/* 兔耳反应 */
.bunny-ear-l {
  animation: bunnyEarIdle 4.6s ease-in-out infinite;
}
.bunny-ear-l.be-shy {
  animation: none;
  transform: rotate(-28deg) translateY(6px);
}
.bunny-ear-r.be-shy {
  transform: rotate(26deg) translateY(6px);
}
.bunny-ear-l.be-excited {
  animation: bunnyEarJoyL 0.48s ease-in-out infinite alternate;
}
.bunny-ear-r.be-excited {
  animation: bunnyEarJoyR 0.48s ease-in-out infinite alternate;
}
.bunny-ear-l.be-typing {
  transform: rotate(-5deg);
}
.bunny-ear-r.be-typing {
  transform: rotate(7deg);
}

/* 兔鼻子微抽 */
.bunny-nose {
  transform-box: fill-box;
  transform-origin: center;
  animation: noseTwitch 2.9s ease-in-out infinite;
}

/* 爪子动画（严格 fill-box 围绕自身中心旋转） */
.paw {
  transform-box: fill-box;
  transform-origin: center;
  transition: transform 0.32s cubic-bezier(0.22, 1, 0.36, 1);
}
.cat-paw-l.p-shy { transform: translate(6px, -31px) rotate(10deg); }
.cat-paw-r.p-shy { transform: translate(-6px, -31px) rotate(-10deg); }
.cat-paw-l.p-peek { transform: translate(7px, -31px) rotate(11deg); }
.cat-paw-r.p-peek { transform: translate(-2px, -11px) rotate(-3deg); }

.shiba-paw-l.p-shy { transform: translate(8px, -30px) rotate(12deg); }
.shiba-paw-r.p-shy { transform: translate(-8px, -30px) rotate(-12deg); }
.shiba-paw-l.p-peek { transform: translate(2px, -10px) rotate(4deg); }
.shiba-paw-r.p-peek { transform: translate(-7px, -30px) rotate(-11deg); }

.bunny-paw-t.bp-shy { transform: translate(-24px, -2px) rotate(-14deg); }
.bunny-paw-b.bp-shy { transform: translate(-10px, 2px) rotate(-6deg); }
.bunny-paw-t.bp-peek { transform: translate(-8px, 4px) rotate(-8deg); }
.bunny-paw-b.bp-peek { transform: translate(0px, -1px); }

.cat-paw-l.p-excited,
.shiba-paw-l.p-excited {
  animation: pawHappy 0.5s ease-in-out infinite alternate;
}
.cat-paw-r.p-excited,
.shiba-paw-r.p-excited {
  animation: pawHappy 0.5s ease-in-out 0.14s infinite alternate;
}
.bunny-paw-t.bp-excited {
  animation: pawBunnyHappy 0.48s ease-in-out infinite alternate;
}
.bunny-paw-b.bp-excited {
  animation: pawBunnyHappy 0.48s ease-in-out 0.15s infinite alternate;
}

.sparkle {
  transform-box: fill-box;
  transform-origin: center;
  animation: sparklePulse 0.7s ease-in-out infinite alternate;
}
.float-heart {
  transform-box: fill-box;
  transform-origin: center;
  animation: heartFloat 1.1s ease-in-out infinite alternate;
}
.tongue-pant {
  transform-box: fill-box;
  transform-origin: top center;
  animation: tonguePant 0.4s ease-in-out infinite alternate;
}
.sweat-drop {
  animation: sweatBob 1.3s ease-in-out infinite;
}

/* 气泡样式 */
.peek-bubble {
  position: absolute;
  padding: 5px 12px;
  border-radius: 999px;
  background: #ffffff;
  border: 1px solid rgba(28, 25, 23, 0.1);
  color: #2c2825;
  font-size: 11.5px;
  font-weight: 500;
  white-space: nowrap;
  box-shadow: 0 8px 20px rgba(28, 25, 23, 0.06);
  transition: border-color 0.2s ease, background-color 0.2s ease, color 0.2s ease;
  pointer-events: none;
}
.peek-bubble::before {
  content: '';
  position: absolute;
  width: 7px;
  height: 7px;
  background: inherit;
  transform: rotate(45deg);
}

.cat-bubble {
  left: 146px;
  top: 16px;
}
.cat-bubble::before {
  left: -4px;
  top: 50%;
  margin-top: -3.5px;
  border-left: 1px solid rgba(28, 25, 23, 0.1);
  border-bottom: 1px solid rgba(28, 25, 23, 0.1);
}

.shiba-bubble {
  right: 142px;
  top: 14px;
}
.shiba-bubble::before {
  right: -4px;
  top: 50%;
  margin-top: -3.5px;
  border-right: 1px solid rgba(28, 25, 23, 0.1);
  border-top: 1px solid rgba(28, 25, 23, 0.1);
}

.bunny-bubble {
  left: -2px;
  top: -18px;
  font-size: 11px;
  padding: 4px 10px;
}
.bunny-bubble::before {
  left: 34px;
  bottom: -4px;
  border-right: 1px solid rgba(28, 25, 23, 0.1);
  border-bottom: 1px solid rgba(28, 25, 23, 0.1);
}

.peek-bubble.b-shy {
  background: #fff5f5;
  border-color: rgba(236, 138, 150, 0.45);
  color: #9f4b56;
}
.peek-bubble.b-peek {
  background: #fffbeb;
  border-color: rgba(217, 119, 6, 0.35);
  color: #92400e;
}
.peek-bubble.b-excited {
  background: #eff6ff;
  border-color: rgba(11, 87, 208, 0.28);
  color: #0b57d0;
}
.peek-bubble.b-typing {
  background: #f5fbf7;
  border-color: rgba(15, 118, 110, 0.26);
  color: #0f766e;
}

.bubble-pop-enter-active,
.bubble-pop-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}
.bubble-pop-enter-from {
  opacity: 0;
  transform: translateY(4px) scale(0.95);
}
.bubble-pop-leave-to {
  opacity: 0;
  transform: translateY(-4px) scale(0.95);
}

@keyframes tailSway {
  0%, 100% { transform: rotate(0deg); }
  50% { transform: rotate(11deg); }
}
@keyframes tailSwayFast {
  0%, 100% { transform: rotate(-6deg); }
  50% { transform: rotate(18deg); }
}
@keyframes shibaTail {
  0%, 100% { transform: rotate(0deg); }
  50% { transform: rotate(-14deg); }
}
@keyframes shibaTailFast {
  0%, 100% { transform: rotate(8deg); }
  50% { transform: rotate(-22deg); }
}
@keyframes earWiggleL {
  0% { transform: rotate(0deg); }
  100% { transform: rotate(-6deg); }
}
@keyframes earWiggleR {
  0% { transform: rotate(0deg); }
  100% { transform: rotate(6deg); }
}
@keyframes bunnyEarIdle {
  0%, 82%, 100% { transform: rotate(0deg); }
  88% { transform: rotate(-6deg); }
  94% { transform: rotate(4deg); }
}
@keyframes bunnyEarJoyL {
  0% { transform: rotate(-2deg); }
  100% { transform: rotate(-10deg); }
}
@keyframes bunnyEarJoyR {
  0% { transform: rotate(2deg); }
  100% { transform: rotate(10deg); }
}
@keyframes noseTwitch {
  0%, 72%, 100% { transform: translateX(0); }
  78% { transform: translateX(-1px) scaleY(0.9); }
  84% { transform: translateX(0.5px); }
}
@keyframes pawHappy {
  0% { transform: translateY(0px); }
  100% { transform: translateY(-4px); }
}
@keyframes pawBunnyHappy {
  0% { transform: translateX(0px); }
  100% { transform: translateX(4px); }
}
@keyframes sparklePulse {
  0% { transform: scale(0.85); opacity: 0.7; }
  100% { transform: scale(1.18); opacity: 1; }
}
@keyframes heartFloat {
  0% { transform: translateY(0) scale(0.94); }
  100% { transform: translateY(-5px) scale(1.08); }
}
@keyframes tonguePant {
  0% { transform: scaleY(0.88); }
  100% { transform: scaleY(1.14); }
}
@keyframes sweatBob {
  0%, 100% { transform: translateY(0); opacity: 0.9; }
  50% { transform: translateY(3px); opacity: 0.6; }
}
@keyframes mascotBounce {
  0% { transform: translateY(0); }
  38% { transform: translateY(-8px); }
  68% { transform: translateY(2px); }
  100% { transform: translateY(0); }
}

/* 窄屏保护：左侧小兔隐藏避免溢出视口产生横向滚动条 */
@media (max-width: 1120px) {
  .mascot-bunny {
    display: none;
  }
}

/* 移动端自适应：两只顶部小动物对称排在卡片上边缘 */
@media (max-width: 780px) {
  .mascot-cat {
    top: -68px;
    left: 20px;
  }
  .mascot-shiba {
    top: -66px;
    right: 20px;
  }
  .cat-svg,
  .shiba-svg {
    width: 120px;
    height: 75px;
  }
  .cat-bubble {
    left: 8px;
    top: -32px;
    font-size: 11px;
    padding: 4px 10px;
  }
  .cat-bubble::before {
    left: 28px;
    top: auto;
    bottom: -4px;
    margin-top: 0;
    border-left: 0;
    border-right: 1px solid rgba(28, 25, 23, 0.1);
    border-bottom: 1px solid rgba(28, 25, 23, 0.1);
  }
  .shiba-bubble {
    display: none;
  }
}
</style>
