<script setup lang="ts">
import { computed } from 'vue'
import { findAvatarPreset } from '@/utils/avatars'

const props = withDefaults(
  defineProps<{
    avatar?: string | null
    name?: string | null
    size?: number
    rounded?: 'circle' | 'squircle'
  }>(),
  {
    avatar: '',
    name: 'J',
    size: 36,
    rounded: 'circle'
  }
)

const preset = computed(() => findAvatarPreset(props.avatar))
const initial = computed(() => ((props.name || 'J').trim().slice(0, 1) || 'J').toUpperCase())
const borderRadius = computed(() => (props.rounded === 'circle' ? '50%' : `${Math.round(props.size * 0.28)}px`))
</script>

<template>
  <div
    class="ji-avatar-root"
    :style="{
      width: `${size}px`,
      height: `${size}px`,
      borderRadius,
      background: preset ? preset.bg : '#141413',
      color: preset ? preset.fg : '#FAF9F5'
    }"
  >
    <img
      v-if="preset && preset.kind === 'image' && preset.src"
      :src="preset.src"
      :alt="preset.label"
      class="av-img"
      :style="
        preset.imgScale && preset.imgScale < 1
          ? { width: `${Math.round(preset.imgScale * 100)}%`, height: `${Math.round(preset.imgScale * 100)}%`, objectFit: 'contain' }
          : { width: '100%', height: '100%', objectFit: 'cover' }
      "
      draggable="false"
    />

    <svg v-else-if="preset && preset.kind !== 'initial'" viewBox="0 0 64 64" fill="none" class="av-svg">
      <!-- 1. orbit -->
      <template v-if="preset.kind === 'orbit'">
        <circle cx="32" cy="32" r="18" :stroke="preset.fg" stroke-width="2.2" stroke-opacity="0.7" />
        <ellipse cx="32" cy="32" rx="22" ry="9" transform="rotate(-28 32 32)" :stroke="preset.fg" stroke-width="2" />
        <circle cx="48" cy="23" r="5" :fill="preset.accent" />
      </template>

      <!-- 2. arch -->
      <template v-else-if="preset.kind === 'arch'">
        <path d="M18 50V30a14 14 0 0 1 28 0v20" :stroke="preset.accent" stroke-width="3.2" stroke-linecap="round" />
        <circle cx="32" cy="28" r="6" :fill="preset.accent" />
        <path d="M16 50h32" :stroke="preset.accent" stroke-width="2.4" stroke-linecap="round" stroke-opacity="0.7" />
      </template>

      <!-- 3. prism -->
      <template v-else-if="preset.kind === 'prism'">
        <polygon points="32,12 52,46 12,46" :stroke="preset.fg" stroke-width="2.6" stroke-linejoin="round" />
        <path d="M32 12L32 46M32 32L52 46M32 32L12 46" :stroke="preset.accent" stroke-width="1.8" />
      </template>

      <!-- 4. rings -->
      <template v-else-if="preset.kind === 'rings'">
        <circle cx="32" cy="32" r="20" :stroke="preset.fg" stroke-width="1.8" stroke-opacity="0.35" />
        <circle cx="32" cy="32" r="13" :stroke="preset.fg" stroke-width="2.2" stroke-opacity="0.75" />
        <circle cx="32" cy="32" r="6" :fill="preset.accent" />
      </template>

      <!-- 5. wave -->
      <template v-else-if="preset.kind === 'wave'">
        <path d="M10 38c6-10 12 10 18 0s12 10 18 0 6-4 8-6" :stroke="preset.fg" stroke-width="3.2" stroke-linecap="round" />
        <path d="M10 47c6-8 12 8 18 0s12 8 18 0 6-3 8-4" :stroke="preset.fg" stroke-width="2" stroke-opacity="0.65" stroke-linecap="round" />
        <circle cx="44" cy="20" r="6" :fill="preset.fg" fill-opacity="0.9" />
      </template>

      <!-- 6. horizon -->
      <template v-else-if="preset.kind === 'horizon'">
        <circle cx="32" cy="34" r="11" :fill="preset.accent" fill-opacity="0.9" />
        <path d="M8 40h48M14 48h36" :stroke="preset.fg" stroke-width="2.4" stroke-linecap="round" stroke-opacity="0.75" />
      </template>

      <!-- 7. leaf -->
      <template v-else-if="preset.kind === 'leaf'">
        <path d="M20 44c0-16 14-26 26-26 0 12-10 26-26 26Z" :stroke="preset.fg" stroke-width="2.8" stroke-linejoin="round" />
        <path d="M18 48L38 28" :stroke="preset.accent" stroke-width="2.4" stroke-linecap="round" />
      </template>

      <!-- 8. moon -->
      <template v-else-if="preset.kind === 'moon'">
        <path d="M38 14a18 18 0 1 0 12 28 14 14 0 1 1-12-28Z" :fill="preset.fg" fill-opacity="0.94" />
        <circle cx="43" cy="21" r="2.8" :fill="preset.accent" />
      </template>

      <!-- 9. diamond -->
      <template v-else-if="preset.kind === 'diamond'">
        <path d="M32 13L50 32L32 51L14 32L32 13Z" :stroke="preset.accent" stroke-width="2.8" stroke-linejoin="round" />
        <circle cx="32" cy="32" r="5" :fill="preset.fg" />
      </template>

      <!-- 10. grid -->
      <template v-else-if="preset.kind === 'grid'">
        <rect x="16" y="16" width="12" height="12" rx="3" :stroke="preset.accent" stroke-width="2" />
        <rect x="36" y="16" width="12" height="12" rx="3" :fill="preset.fg" />
        <rect x="16" y="36" width="12" height="12" rx="3" :fill="preset.accent" fill-opacity="0.35" />
        <rect x="36" y="36" width="12" height="12" rx="3" :stroke="preset.accent" stroke-width="2" />
      </template>

      <!-- 11. compass -->
      <template v-else-if="preset.kind === 'compass'">
        <circle cx="32" cy="32" r="19" :stroke="preset.accent" stroke-width="2" stroke-opacity="0.6" />
        <polygon points="32,17 38,32 32,37 26,32" :fill="preset.fg" />
        <polygon points="32,47 38,32 32,27 26,32" :fill="preset.accent" fill-opacity="0.5" />
      </template>

      <!-- 12. signal -->
      <template v-else-if="preset.kind === 'signal'">
        <path d="M13 33h9l5-12 7 22 6-15 4 5h7" :stroke="preset.accent" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" />
        <circle cx="51" cy="33" r="4" :fill="preset.fg" />
      </template>

      <!-- 13. peak -->
      <template v-else-if="preset.kind === 'peak'">
        <path d="M12 46L26 24L35 37L42 27L52 46H12Z" :stroke="preset.accent" stroke-width="2.6" stroke-linejoin="round" />
        <circle cx="44" cy="18" r="4.5" :fill="preset.fg" />
      </template>

      <!-- 14. seal -->
      <template v-else-if="preset.kind === 'seal'">
        <rect x="16" y="16" width="32" height="32" rx="6" :stroke="preset.fg" stroke-width="2.2" />
        <path d="M24 26h16M32 22v20M23 38h18" :stroke="preset.accent" stroke-width="2.4" stroke-linecap="round" />
      </template>

      <!-- 15. dots -->
      <template v-else-if="preset.kind === 'dots'">
        <circle cx="22" cy="22" r="4" :fill="preset.accent" />
        <circle cx="38" cy="20" r="3" :fill="preset.accent" fill-opacity="0.55" />
        <circle cx="20" cy="40" r="3" :fill="preset.accent" fill-opacity="0.55" />
        <circle cx="40" cy="39" r="6" :fill="preset.fg" />
        <path d="M22 22L40 39M22 22L38 20M20 40L40 39" :stroke="preset.accent" stroke-width="1.4" stroke-opacity="0.45" />
      </template>
    </svg>

    <span v-else class="av-initial" :style="{ fontSize: `${Math.round(size * 0.42)}px` }">
      {{ initial }}
    </span>
  </div>
</template>

<style scoped>
.ji-avatar-root {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  flex-shrink: 0;
  user-select: none;
}
.av-svg {
  width: 100%;
  height: 100%;
  display: block;
}
.av-img {
  display: block;
  pointer-events: none;
  user-select: none;
}
.av-initial {
  font-weight: 600;
  letter-spacing: -0.02em;
  line-height: 1;
}
</style>
