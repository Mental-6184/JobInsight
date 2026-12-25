<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

export type MascotMode = 'login' | 'register'
export type MascotState = 'idle' | 'shy' | 'peek' | 'excited'

const props = withDefaults(
  defineProps<{
    shy?: boolean
    peeking?: boolean
    excited?: boolean
    mode?: MascotMode
  }>(),
  {
    shy: false,
    peeking: false,
    excited: false,
    mode: 'login'
  }
)

const mascotRef = ref<HTMLElement | null>(null)

// 当前交互状态优先级：按钮悬停期待 > 偷看密码 > 密码害羞捂眼 > 默认跟随
const state = computed<MascotState>(() => {
  if (props.excited) return 'excited'
  if (props.peeking) return 'peek'
  if (props.shy) return 'shy'
  return 'idle'
})

// 目标与当前平滑插值眼珠偏移（严格约束在眼眶半径内）
const targetPupil = { x: 0, y: 0 }
const pupilOffset = ref({ x: 0, y: 0 })
const targetTilt = { val: 0 }
const headTilt = ref(0)

const blinking = ref(false)
const bouncing = ref(false)
const tipIdx = ref(0)
const isTouchDevice = ref(false)

const idleTips =
  props.mode === 'register'
    ? ['趴好啦，填表我陪你~', '密码我会乖乖捂眼睛', '30 秒解锁校招热力图']
    : ['喵~ 先看数据再投简历', '输入密码我马上闭眼', '今天也在认真冲刺呀']

const bubbleText = computed(() => {
  if (state.value === 'excited') {
    return props.mode === 'register' ? '出发！开启校招新旅程 ✨' : '冲呀！Offer 在招手 ✨'
  }
  if (state.value === 'peek') return '只偷偷眯一只眼…嘘！'
  if (state.value === 'shy') return '捂紧眼睛啦，绝不偷看'
  return idleTips[tipIdx.value]
})

const bubbleKey = computed(() => `${state.value}-${state.value === 'idle' ? tipIdx.value : 's'}`)

// 眼眶内径 11，眼珠半径 5.0，最大移动半径 4.2（另有 SVG clipPath 双重兜底防移出）
const MAX_PUPIL_R = 4.2

let rafId = 0
let blinkTimer = 0
let tipTimer = 0

function updateTargetFromPoint(clientX: number, clientY: number) {
  if (!mascotRef.value) return
  if (state.value === 'shy') {
    targetPupil.x = 0
    targetPupil.y = 0
    targetTilt.val = -6
    return
  }
  const rect = mascotRef.value.getBoundingClientRect()
  const cx = rect.left + rect.width / 2
  const cy = rect.top + rect.height * 0.56
  const dx = clientX - cx
  const dy = clientY - cy
  const angle = Math.atan2(dy, dx)
  const dist = Math.min(1, Math.hypot(dx, dy) / 260)

  targetPupil.x = Math.cos(angle) * MAX_PUPIL_R * dist
  targetPupil.y = Math.sin(angle) * MAX_PUPIL_R * dist
  targetTilt.val = Math.max(-4.5, Math.min(4.5, dx / 140))
}

function handleMouseMove(e: MouseEvent) {
  if (state.value === 'shy') return
  updateTargetFromPoint(e.clientX, e.clientY)
}

function animate() {
  // 偷看密码时如果没有鼠标移动，默认微向右下方看密码框区域
  if (state.value === 'shy') {
    targetPupil.x = 0
    targetPupil.y = 0
    targetTilt.val = -6.5
  } else if (state.value === 'excited') {
    targetPupil.x = 0
    targetPupil.y = -0.8
    targetTilt.val = 3.2
  } else if (state.value === 'peek' && isTouchDevice.value) {
    targetPupil.x = 2.8
    targetPupil.y = 2.4
    targetTilt.val = 2.5
  }

  // 指数平滑插值，顺滑有弹性
  const ease = 0.16
  pupilOffset.value = {
    x: pupilOffset.value.x + (targetPupil.x - pupilOffset.value.x) * ease,
    y: pupilOffset.value.y + (targetPupil.y - pupilOffset.value.y) * ease
  }
  headTilt.value = headTilt.value + (targetTilt.val - headTilt.value) * 0.14

  rafId = window.requestAnimationFrame(animate)
}

function pokeMascot() {
  bouncing.value = false
  window.requestAnimationFrame(() => {
    bouncing.value = true
  })
  if (state.value === 'idle') {
    tipIdx.value = (tipIdx.value + 1) % idleTips.length
  }
}

watch(state, (next) => {
  if (next === 'peek') {
    targetPupil.x = 2.6
    targetPupil.y = 2.6
    targetTilt.val = 2.8
  } else if (next === 'excited') {
    bouncing.value = false
    window.requestAnimationFrame(() => {
      bouncing.value = true
    })
  } else if (next === 'idle') {
    targetTilt.val = 0
  }
})

onMounted(() => {
  isTouchDevice.value = window.matchMedia?.('(pointer: coarse)').matches ?? false
  window.addEventListener('mousemove', handleMouseMove, { passive: true })
  rafId = window.requestAnimationFrame(animate)

  blinkTimer = window.setInterval(() => {
    if (state.value !== 'idle') return
    blinking.value = true
    window.setTimeout(() => {
      blinking.value = false
    }, 150)
  }, 3600)

  tipTimer = window.setInterval(() => {
    if (state.value === 'idle') {
      tipIdx.value = (tipIdx.value + 1) % idleTips.length
    }
  }, 4600)
})

onUnmounted(() => {
  window.removeEventListener('mousemove', handleMouseMove)
  window.cancelAnimationFrame(rafId)
  window.clearInterval(blinkTimer)
  window.clearInterval(tipTimer)
})
</script>

<template>
  <div
    ref="mascotRef"
    class="peek-mascot"
    :class="`is-${state}`"
    @click="pokeMascot"
    title="点我逗逗小猫~"
  >
    <!-- 气泡提示 -->
    <transition name="bubble-pop" mode="out-in">
      <div :key="bubbleKey" class="peek-bubble" :class="`b-${state}`">
        {{ bubbleText }}
      </div>
    </transition>

    <!-- 简笔画风小猫咪（趴在卡片上边框探头偷看） -->
    <svg
      viewBox="0 0 180 112"
      class="peek-svg"
      :class="{ bouncing }"
      role="img"
      aria-label="趴在边框上的互动小猫"
    >
      <defs>
        <!-- 严格限制眼珠在眼眶内的裁剪路径 -->
        <clipPath id="ji-eye-left">
          <circle cx="71" cy="60" r="10.4" />
        </clipPath>
        <clipPath id="ji-eye-right">
          <circle cx="109" cy="60" r="10.4" />
        </clipPath>
        <linearGradient id="ji-fur" x1="90" y1="18" x2="90" y2="96" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stop-color="#FFFDF9" />
          <stop offset="100%" stop-color="#F6EFE4" />
        </linearGradient>
        <linearGradient id="ji-patch" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#E7B38A" />
          <stop offset="100%" stop-color="#D48B5C" />
        </linearGradient>
        <radialGradient id="ji-blush" cx="50%" cy="50%" r="50%">
          <stop offset="0%" stop-color="#F59AA4" stop-opacity="0.72" />
          <stop offset="100%" stop-color="#F59AA4" stop-opacity="0" />
        </radialGradient>
      </defs>

      <!-- 轻轻摇摆的小尾巴（藏在边框后方上方） -->
      <path
        class="tail-wag"
        d="M134 90 C150 84, 158 68, 152 54 C148 45, 141 48, 143 55"
        fill="none"
        stroke="#2C2825"
        stroke-width="3.2"
        stroke-linecap="round"
      />
      <path
        class="tail-wag"
        d="M134 90 C150 84, 158 68, 152 54"
        fill="none"
        stroke="#D48B5C"
        stroke-width="1.4"
        stroke-linecap="round"
        opacity="0.7"
      />

      <!-- 趴在卡片边框上的小投影 -->
      <ellipse cx="90" cy="96" rx="52" ry="6" fill="rgba(28, 25, 23, 0.08)" />

      <!-- 头部（跟随鼠标微倾 / 密码输入时害羞微侧低头） -->
      <g
        class="cat-head"
        :style="{
          transform:
            state === 'shy'
              ? 'translate(-2px, 5px) rotate(-6deg)'
              : state === 'excited'
                ? 'translate(0px, -4px) rotate(2deg)'
                : `rotate(${headTilt.toFixed(2)}deg)`
        }"
      >
        <!-- 左耳 -->
        <g class="ear ear-left">
          <path
            d="M52 47 C46 28, 47 16, 54 15 C61 14, 70 25, 74 36 Z"
            fill="url(#ji-fur)"
            stroke="#2C2825"
            stroke-width="2.6"
            stroke-linejoin="round"
          />
          <path d="M54 39 C51 28, 52 22, 56 22 C60 22, 65 28, 67 34 Z" fill="#F8C6CE" opacity="0.88" />
        </g>

        <!-- 右耳 -->
        <g class="ear ear-right">
          <path
            d="M128 47 C134 28, 133 16, 126 15 C119 14, 110 25, 106 36 Z"
            fill="url(#ji-fur)"
            stroke="#2C2825"
            stroke-width="2.6"
            stroke-linejoin="round"
          />
          <path d="M126 39 C129 28, 128 22, 124 22 C120 22, 115 28, 113 34 Z" fill="#F8C6CE" opacity="0.88" />
        </g>

        <!-- 圆滚滚的脸蛋 -->
        <path
          d="M44 68 C44 43, 62 30, 90 30 C118 30, 136 43, 136 68 C136 86, 122 96, 90 96 C58 96, 44 86, 44 68 Z"
          fill="url(#ji-fur)"
          stroke="#2C2825"
          stroke-width="2.6"
        />

        <!-- 额头三花/橘猫可爱斑纹（简笔暖色点缀） -->
        <path
          d="M84 31 C84 38, 86 42, 87 43 M90 30 C90 39, 90 43, 90 45 M96 31 C96 38, 94 42, 93 43"
          stroke="#D48B5C"
          stroke-width="3.2"
          stroke-linecap="round"
          opacity="0.72"
        />
        <!-- 右耳边小小橘斑 -->
        <path
          d="M111 35 C122 39, 131 48, 134 59 C127 56, 120 51, 115 44 C112 40, 110 38, 111 35 Z"
          fill="url(#ji-patch)"
          opacity="0.7"
        />

        <!-- 软萌腮红（害羞与开心时更明显） -->
        <ellipse
          cx="56"
          cy="71"
          rx="10"
          ry="6"
          fill="url(#ji-blush)"
          :style="{ opacity: state === 'shy' || state === 'excited' ? 0.95 : 0.62 }"
          class="blush"
        />
        <ellipse
          cx="124"
          cy="71"
          rx="10"
          ry="6"
          fill="url(#ji-blush)"
          :style="{ opacity: state === 'shy' || state === 'excited' ? 0.95 : 0.62 }"
          class="blush"
        />

        <!-- 小胡须 -->
        <g stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" opacity="0.68">
          <path d="M47 68 L36 65" />
          <path d="M46 73 L35 74" />
          <path d="M133 68 L144 65" />
          <path d="M134 73 L145 74" />
        </g>

        <!-- ===== 左眼 ===== -->
        <g v-if="state === 'excited'">
          <!-- 开心期待的笑眼弧线 + 小高光 -->
          <path d="M62 62 Q71 51 80 62" fill="none" stroke="#2C2825" stroke-width="3" stroke-linecap="round" />
          <circle cx="71" cy="54" r="1.8" fill="#F59E0B" />
        </g>
        <g v-else-if="state === 'shy' || state === 'peek' || blinking">
          <!-- 害羞闭眼 / 眨眼弧线 -->
          <path d="M62 61 Q71 67 80 61" fill="none" stroke="#2C2825" stroke-width="2.6" stroke-linecap="round" />
          <path d="M61 60 L58 57" stroke="#2C2825" stroke-width="1.7" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="71" cy="60" r="10.8" fill="#FFFFFF" stroke="#2C2825" stroke-width="2.1" />
          <g clip-path="url(#ji-eye-left)">
            <g :transform="`translate(${pupilOffset.x.toFixed(2)}, ${pupilOffset.y.toFixed(2)})`">
              <circle cx="71" cy="60" r="5.2" fill="#2C2825" />
              <circle cx="73" cy="57.8" r="2" fill="#FFFFFF" />
              <circle cx="69" cy="62.2" r="0.95" fill="#FFFFFF" opacity="0.82" />
            </g>
          </g>
        </g>

        <!-- ===== 右眼 ===== -->
        <g v-if="state === 'excited'">
          <path d="M100 62 Q109 51 118 62" fill="none" stroke="#2C2825" stroke-width="3" stroke-linecap="round" />
          <circle cx="109" cy="54" r="1.8" fill="#F59E0B" />
        </g>
        <g v-else-if="state === 'shy' || blinking">
          <path d="M100 61 Q109 67 118 61" fill="none" stroke="#2C2825" stroke-width="2.6" stroke-linecap="round" />
          <path d="M119 60 L122 57" stroke="#2C2825" stroke-width="1.7" stroke-linecap="round" />
        </g>
        <g v-else>
          <circle cx="109" cy="60" r="10.8" fill="#FFFFFF" stroke="#2C2825" stroke-width="2.1" />
          <g clip-path="url(#ji-eye-right)">
            <g :transform="`translate(${pupilOffset.x.toFixed(2)}, ${pupilOffset.y.toFixed(2)})`">
              <circle cx="109" cy="60" r="5.2" fill="#2C2825" />
              <circle cx="111" cy="57.8" r="2" fill="#FFFFFF" />
              <circle cx="107" cy="62.2" r="0.95" fill="#FFFFFF" opacity="0.82" />
            </g>
            <!-- 偷看状态：裁剪在眼眶内的自然半眯眼睑 -->
            <template v-if="state === 'peek'">
              <path
                d="M96 47 H122 V57.5 Q109 53.5 96 57.5 Z"
                fill="#F6EFE4"
              />
              <path
                d="M98 57 Q109 53.2 120 57"
                fill="none"
                stroke="#2C2825"
                stroke-width="2.2"
                stroke-linecap="round"
              />
            </template>
          </g>
        </g>

        <!-- 小粉鼻 -->
        <path
          d="M87.2 69.5 Q90 67.8 92.8 69.5 Q90 73.2 87.2 69.5 Z"
          fill="#EC8A96"
          stroke="#2C2825"
          stroke-width="1.2"
          stroke-linejoin="round"
        />

        <!-- 小嘴巴（随状态切换表情） -->
        <g v-if="state === 'excited'">
          <path d="M82.5 74.2 Q86.2 79 90 74.2 Q93.8 79 97.5 74.2" fill="none" stroke="#2C2825" stroke-width="2.1" stroke-linecap="round" />
          <path d="M86.2 77 Q90 83 93.8 77 Z" fill="#F28E9A" stroke="#2C2825" stroke-width="1.4" stroke-linejoin="round" />
        </g>
        <g v-else-if="state === 'shy'">
          <path d="M85.5 75.5 Q90 78.2 94.5 75.5" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
        </g>
        <g v-else-if="state === 'peek'">
          <path d="M84 74.8 Q87 78 90 74.8 Q93 77.2 96 73.6" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
        </g>
        <g v-else>
          <path d="M83.5 74 Q86.8 77.8 90 74 Q93.2 77.8 96.5 74" fill="none" stroke="#2C2825" stroke-width="2" stroke-linecap="round" />
        </g>
      </g>

      <!-- ===== 左爪（默认扒在边框上；密码害羞/偷看时抬起捂住左眼） ===== -->
      <g class="paw paw-left" :class="`p-${state}`">
        <rect x="49" y="81" width="29" height="25" rx="12" fill="url(#ji-fur)" stroke="#2C2825" stroke-width="2.5" />
        <path d="M58.5 87 V94 M68.5 87 V94" stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" opacity="0.7" />
      </g>

      <!-- ===== 右爪（默认扒在边框上；害羞时捂右眼，偷看时悄悄放低露出右眼） ===== -->
      <g class="paw paw-right" :class="`p-${state}`">
        <rect x="102" y="81" width="29" height="25" rx="12" fill="url(#ji-fur)" stroke="#2C2825" stroke-width="2.5" />
        <path d="M111.5 87 V94 M121.5 87 V94" stroke="#2C2825" stroke-width="1.8" stroke-linecap="round" opacity="0.7" />
      </g>

      <!-- 卡片边框接触线上的遮罩细节（让爪子看起来真的搭在白卡片边缘） -->
      <line x1="36" y1="96" x2="144" y2="96" stroke="#2C2825" stroke-width="0.6" opacity="0.08" />
    </svg>
  </div>
</template>

<style scoped>
.peek-mascot {
  position: absolute;
  top: -78px;
  left: 44px;
  z-index: 6;
  display: inline-flex;
  align-items: flex-start;
  cursor: pointer;
  user-select: none;
  pointer-events: auto;
}

.peek-svg {
  width: 152px;
  height: 95px;
  display: block;
  overflow: visible;
  filter: drop-shadow(0 6px 14px rgba(28, 25, 23, 0.08));
}

.peek-svg.bouncing {
  animation: catBounce 0.48s cubic-bezier(0.22, 1, 0.36, 1);
}

.cat-head {
  transform-origin: 90px 80px;
  transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}

.ear {
  transform-origin: 90px 44px;
  transition: transform 0.25s ease;
}

.is-excited .ear-left {
  animation: earWiggleL 0.6s ease-in-out infinite alternate;
}
.is-excited .ear-right {
  animation: earWiggleR 0.6s ease-in-out infinite alternate;
}

.blush {
  transition: opacity 0.25s ease;
}

.tail-wag {
  transform-origin: 134px 90px;
  animation: tailSway 3.4s ease-in-out infinite;
}
.is-excited .tail-wag {
  animation: tailSwayFast 0.48s ease-in-out infinite;
}

/* 爪子动画：必须使用 fill-box 围绕自身中心旋转，避免飞出 SVG */
.paw {
  transform-box: fill-box;
  transform-origin: center;
  transition: transform 0.32s cubic-bezier(0.22, 1, 0.36, 1);
}

.paw-left.p-shy {
  transform: translate(6px, -31px) rotate(10deg);
}
.paw-right.p-shy {
  transform: translate(-6px, -31px) rotate(-10deg);
}

.paw-left.p-peek {
  transform: translate(7px, -31px) rotate(11deg);
}
.paw-right.p-peek {
  transform: translate(-2px, -11px) rotate(-3deg);
}

.paw-left.p-excited {
  animation: pawHappy 0.55s ease-in-out infinite alternate;
}
.paw-right.p-excited {
  animation: pawHappy 0.55s ease-in-out 0.14s infinite alternate;
}

/* 气泡提示：悬浮在猫咪右侧，呼应卡片呼吸感 */
.peek-bubble {
  position: absolute;
  left: 144px;
  top: 16px;
  padding: 6px 13px;
  border-radius: 999px;
  background: #ffffff;
  border: 1px solid rgba(28, 25, 23, 0.1);
  color: #2c2825;
  font-size: 12px;
  font-weight: 500;
  white-space: nowrap;
  box-shadow: 0 8px 20px rgba(28, 25, 23, 0.06);
  transition: border-color 0.2s ease, background-color 0.2s ease, color 0.2s ease;
}
.peek-bubble::before {
  content: '';
  position: absolute;
  left: -4px;
  top: 50%;
  width: 7px;
  height: 7px;
  margin-top: -3.5px;
  background: inherit;
  border-left: 1px solid rgba(28, 25, 23, 0.1);
  border-bottom: 1px solid rgba(28, 25, 23, 0.1);
  transform: rotate(45deg);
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
  50% { transform: rotate(10deg); }
}
@keyframes tailSwayFast {
  0%, 100% { transform: rotate(-6deg); }
  50% { transform: rotate(18deg); }
}
@keyframes earWiggleL {
  0% { transform: rotate(0deg); }
  100% { transform: rotate(-5deg); }
}
@keyframes earWiggleR {
  0% { transform: rotate(0deg); }
  100% { transform: rotate(5deg); }
}
@keyframes pawHappy {
  0% { transform: translateY(0px); }
  100% { transform: translateY(-4px); }
}
@keyframes catBounce {
  0% { transform: translateY(0); }
  38% { transform: translateY(-8px); }
  68% { transform: translateY(2px); }
  100% { transform: translateY(0); }
}

/* 移动端自适应：居中趴在卡片顶部边缘，避免气泡溢出屏幕 */
@media (max-width: 780px) {
  .peek-mascot {
    top: -70px;
    left: 50%;
    transform: translateX(-50%);
  }
  .peek-svg {
    width: 136px;
    height: 85px;
  }
  .peek-bubble {
    left: 50%;
    top: -30px;
    transform: translateX(-50%);
    font-size: 11px;
    padding: 4px 11px;
  }
  .peek-bubble::before {
    left: 50%;
    top: auto;
    bottom: -4px;
    margin-left: -3.5px;
    border-left: 0;
    border-bottom: 1px solid rgba(28, 25, 23, 0.1);
    border-right: 1px solid rgba(28, 25, 23, 0.1);
    transform: rotate(45deg);
  }
}
</style>
