<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'

const props = withDefaults(
  defineProps<{
    shy?: boolean
    mode?: 'login' | 'register'
  }>(),
  {
    shy: false,
    mode: 'login'
  }
)

const mascotRef = ref<HTMLElement | null>(null)
const pupilOffset = ref({ x: 0, y: 0 })
const headTilt = ref(0)
const blinking = ref(false)
const bouncing = ref(false)
const tipIdx = ref(0)
const showTip = ref(true)

const tips =
  props.mode === 'register'
    ? ['欢迎加入职析 ✨', '30 秒解锁热力地图', '祝你斩获理想 Offer！']
    : ['先看数据，再投简历~', '密码我会乖乖捂眼睛！', '今天也要加油哦 ✨']

let blinkTimer = 0
let tipTimer = 0

function handleMouseMove(e: MouseEvent) {
  if (!mascotRef.value || props.shy) return
  const rect = mascotRef.value.getBoundingClientRect()
  const cx = rect.left + rect.width / 2
  const cy = rect.top + rect.height / 2
  const dx = e.clientX - cx
  const dy = e.clientY - cy
  const angle = Math.atan2(dy, dx)
  const dist = Math.min(1, Math.hypot(dx, dy) / 340)
  const maxR = 4.6
  pupilOffset.value = {
    x: Math.cos(angle) * maxR * dist,
    y: Math.sin(angle) * maxR * dist
  }
  headTilt.value = Math.max(-5, Math.min(5, dx / 130))
}

function pokeMascot() {
  bouncing.value = false
  requestAnimationFrame(() => {
    bouncing.value = true
  })
  tipIdx.value = (tipIdx.value + 1) % tips.length
  showTip.value = true
}

onMounted(() => {
  window.addEventListener('mousemove', handleMouseMove, { passive: true })
  blinkTimer = window.setInterval(() => {
    if (props.shy) return
    blinking.value = true
    window.setTimeout(() => {
      blinking.value = false
    }, 150)
  }, 3800)
  tipTimer = window.setInterval(() => {
    tipIdx.value = (tipIdx.value + 1) % tips.length
  }, 4800)
})

onUnmounted(() => {
  window.removeEventListener('mousemove', handleMouseMove)
  window.clearInterval(blinkTimer)
  window.clearInterval(tipTimer)
})
</script>

<template>
  <div ref="mascotRef" class="ji-mascot-wrap" @click="pokeMascot" title="点我换一句鼓励~">
    <transition name="tip-fade" mode="out-in">
      <div v-if="showTip" :key="shy ? 'shy' : tipIdx" class="mascot-bubble">
        {{ shy ? '放心输入，我不偷看！' : tips[tipIdx] }}
      </div>
    </transition>

    <svg
      viewBox="0 0 120 116"
      class="mascot-svg"
      :class="{ bouncing, shy }"
      aria-label="JobInsight 互动吉祥物"
    >
      <!-- 柔和底座阴影 -->
      <ellipse cx="60" cy="108" rx="34" ry="6" fill="rgba(20, 20, 19, 0.08)" />

      <!-- 身体 + 围巾 -->
      <g class="m-body">
        <path
          d="M28 88 C28 62, 92 62, 92 88 L92 100 C92 105, 28 105, 28 100 Z"
          fill="#141413"
        />
        <!-- 陶土红小围巾 -->
        <path
          d="M36 69 Q60 79 84 69 L82 77 Q60 87 38 77 Z"
          fill="#c96442"
        />
        <rect x="70" y="74" width="9" height="16" rx="4" fill="#b85334" />
        <!-- 胸口浅暖白绒毛 -->
        <ellipse cx="60" cy="91" rx="14" ry="10" fill="#f2f0ea" opacity="0.92" />
      </g>

      <!-- 可跟随鼠标微倾的圆脑袋 -->
      <g class="m-head" :style="{ transform: `rotate(${shy ? 0 : headTilt}deg)` }">
        <!-- 小猫头鹰/小狐狸耳朵 -->
        <path d="M31 36 L26 14 L46 27 Z" fill="#141413" />
        <path d="M33 32 L30 20 L42 28 Z" fill="#c96442" />
        <path d="M89 36 L94 14 L74 27 Z" fill="#141413" />
        <path d="M87 32 L90 20 L78 28 Z" fill="#c96442" />

        <!-- 脸部轮廓 -->
        <rect x="24" y="24" width="72" height="52" rx="26" fill="#141413" />
        <rect x="31" y="34" width="58" height="36" rx="18" fill="#faf9f5" />

        <!-- 腮红 -->
        <ellipse cx="40" cy="57" rx="5.5" ry="3" fill="#f4b084" opacity="0.55" />
        <ellipse cx="80" cy="57" rx="5.5" ry="3" fill="#f4b084" opacity="0.55" />

        <!-- 眼睛（实时追踪鼠标 + 自动眨眼） -->
        <g v-if="!blinking">
          <circle cx="47" cy="49" r="9.5" fill="#ffffff" stroke="#141413" stroke-width="1.6" />
          <circle cx="73" cy="49" r="9.5" fill="#ffffff" stroke="#141413" stroke-width="1.6" />
          <g :style="{ transform: `translate(${pupilOffset.x}px, ${pupilOffset.y}px)` }" class="m-pupils">
            <circle cx="47" cy="49" r="4.6" fill="#141413" />
            <circle cx="73" cy="49" r="4.6" fill="#141413" />
            <circle cx="48.8" cy="47.2" r="1.6" fill="#ffffff" />
            <circle cx="74.8" cy="47.2" r="1.6" fill="#ffffff" />
          </g>
        </g>
        <g v-else>
          <path d="M39 50 Q47 45 55 50" stroke="#141413" stroke-width="2.4" fill="none" stroke-linecap="round" />
          <path d="M65 50 Q73 45 81 50" stroke="#141413" stroke-width="2.4" fill="none" stroke-linecap="round" />
        </g>

        <!-- 小喙/鼻子 & 微笑 -->
        <path d="M56.5 57 Q60 61 63.5 57" fill="none" stroke="#c96442" stroke-width="2.2" stroke-linecap="round" />
      </g>

      <!-- 小爪子（聚焦密码框时自动抬起捂住眼睛） -->
      <g class="m-paws" :class="{ cover: shy }">
        <rect x="33" y="79" width="22" height="16" rx="8" fill="#141413" stroke="#2d2d2a" stroke-width="1.4" />
        <rect x="65" y="79" width="22" height="16" rx="8" fill="#141413" stroke="#2d2d2a" stroke-width="1.4" />
        <!-- 肉垫小圆点 -->
        <circle cx="44" cy="87" r="3.4" fill="#c96442" opacity="0.8" />
        <circle cx="76" cy="87" r="3.4" fill="#c96442" opacity="0.8" />
      </g>
    </svg>
  </div>
</template>

<style scoped>
.ji-mascot-wrap {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 12px;
  cursor: pointer;
  user-select: none;
  margin-bottom: 14px;
}
.mascot-svg {
  width: 96px;
  height: 92px;
  overflow: visible;
  filter: drop-shadow(0 6px 12px rgba(20, 20, 19, 0.08));
}
.m-head {
  transform-origin: 60px 58px;
  transition: transform 0.18s ease-out;
}
.m-pupils {
  transition: transform 0.08s linear;
}
.m-body {
  transform-origin: 60px 100px;
  animation: mascotBreath 3.6s ease-in-out infinite;
}
.m-paws {
  transition: transform 0.28s cubic-bezier(0.22, 1, 0.36, 1);
  transform: translateY(0px);
}
.m-paws.cover {
  transform: translateY(-37px);
}
.mascot-svg.bouncing {
  animation: mascotBounce 0.45s cubic-bezier(0.22, 1, 0.36, 1);
}
.mascot-bubble {
  order: 2;
  position: relative;
  padding: 7px 12px;
  border-radius: 12px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.1);
  color: #141413;
  font-size: 12px;
  font-weight: 500;
  white-space: nowrap;
  box-shadow: 0 6px 16px rgba(20, 20, 19, 0.06);
}
.mascot-bubble::before {
  content: '';
  position: absolute;
  left: -5px;
  top: 50%;
  width: 8px;
  height: 8px;
  margin-top: -4px;
  background: #ffffff;
  border-left: 1px solid rgba(20, 20, 19, 0.1);
  border-bottom: 1px solid rgba(20, 20, 19, 0.1);
  transform: rotate(45deg);
}
.tip-fade-enter-active,
.tip-fade-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}
.tip-fade-enter-from,
.tip-fade-leave-to {
  opacity: 0;
  transform: translateX(-4px);
}
@keyframes mascotBreath {
  0%, 100% { transform: scaleY(1); }
  50% { transform: scaleY(1.03); }
}
@keyframes mascotBounce {
  0% { transform: translateY(0); }
  35% { transform: translateY(-10px); }
  65% { transform: translateY(2px); }
  100% { transform: translateY(0); }
}
</style>
