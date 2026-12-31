<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Close, RefreshRight } from '@element-plus/icons-vue'
import { getPublicMusicTracksApi, recordMusicPlayApi } from '@/api/music'
import { useAuthStore } from '@/stores/auth'
import type { MusicCategory, MusicTrack } from '@/types/api'
import {
  AMBIENT_CHANNELS,
  AMBIENT_PRESETS,
  ambientEngine,
  type AmbientChannelId
} from '@/utils/ambientAudio'
import { ElMessage } from 'element-plus'

type PlayMode = 'list' | 'single' | 'shuffle'
type DockTab = 'music' | 'ambient' | 'focus'
type PomoPhase = 'focus' | 'break'

const router = useRouter()
const authStore = useAuthStore()

// 后端未启动时的内置免版权兜底曲目（打开即可温柔播放）
const fallbackTracks: MusicTrack[] = [
  { id: -1, title: '晨光暖雾', artist: 'JobInsight 原创纯音', category: 'INSTRUMENTAL', fileName: 'warm-morning.mp3', fileUrl: '/music/warm-morning.mp3', durationSec: 45, sortOrder: 1, enabled: 1, isBuiltin: 1 },
  { id: -2, title: '雨夜低语', artist: 'JobInsight 原创纯音', category: 'INSTRUMENTAL', fileName: 'rainy-evening.mp3', fileUrl: '/music/rainy-evening.mp3', durationSec: 52, sortOrder: 2, enabled: 1, isBuiltin: 1 },
  { id: -3, title: '安静星辉', artist: 'JobInsight 原创纯音', category: 'INSTRUMENTAL', fileName: 'quiet-starlight.mp3', fileUrl: '/music/quiet-starlight.mp3', durationSec: 49, sortOrder: 3, enabled: 1, isBuiltin: 1 }
]

const categoryMeta: Array<{ key: 'ALL' | MusicCategory; label: string }> = [
  { key: 'ALL', label: '全部' },
  { key: 'INSTRUMENTAL', label: '纯音' },
  { key: 'GEM', label: '邓紫棋' },
  { key: 'JAY', label: '周杰伦' },
  { key: 'EMO', label: 'Emo' }
]

const categoryNames: Record<string, string> = {
  INSTRUMENTAL: '温柔纯音',
  GEM: '邓紫棋',
  JAY: '周杰伦',
  EMO: 'Emo 温柔'
}

const dockRef = ref<HTMLElement | null>(null)
const audioRef = ref<HTMLAudioElement | null>(null)
const tracks = ref<MusicTrack[]>(fallbackTracks)
const expanded = ref(false)
const activeTab = ref<DockTab>('music')
const showPlaylist = ref(false)
const activeCategory = ref<'ALL' | MusicCategory>('ALL')

// 白噪音混音器状态（音量持久化，首次互动时懒启动 Web Audio）
const AMBIENT_STORE_KEY = 'ji_ambient_vols'
function loadSavedAmbient(): Record<AmbientChannelId, number> {
  const base: Record<AmbientChannelId, number> = { rain: 0, cafe: 0, fire: 0, night: 0, pages: 0 }
  try {
    const raw = localStorage.getItem(AMBIENT_STORE_KEY)
    if (!raw) return base
    const parsed = JSON.parse(raw) as Partial<Record<AmbientChannelId, number>>
    for (const ch of AMBIENT_CHANNELS) {
      const v = Number(parsed[ch.id] ?? 0)
      if (Number.isFinite(v)) base[ch.id] = Math.max(0, Math.min(1, v))
    }
  } catch { /* ignore */ }
  return base
}
const ambientVols = ref<Record<AmbientChannelId, number>>(loadSavedAmbient())
const activeAmbientCount = computed(() =>
  AMBIENT_CHANNELS.filter((c) => ambientVols.value[c.id] > 0.01).length
)
const isAmbientAudible = ref(false)

function persistAmbient() {
  localStorage.setItem(AMBIENT_STORE_KEY, JSON.stringify(ambientVols.value))
}
function onAmbientInput(id: AmbientChannelId, e: Event) {
  const val = Number((e.target as HTMLInputElement).value)
  ambientVols.value = { ...ambientVols.value, [id]: val }
  ambientEngine.setVolume(id, val)
  ambientEngine.setMuted(muted.value)
  isAmbientAudible.value = ambientEngine.hasActive()
  persistAmbient()
}
function applyAmbientPreset(vols: Partial<Record<AmbientChannelId, number>>) {
  const next: Record<AmbientChannelId, number> = { rain: 0, cafe: 0, fire: 0, night: 0, pages: 0 }
  for (const ch of AMBIENT_CHANNELS) {
    next[ch.id] = vols[ch.id] ?? 0
  }
  ambientVols.value = next
  ambientEngine.applyPreset(next)
  ambientEngine.setMuted(muted.value)
  isAmbientAudible.value = ambientEngine.hasActive()
  persistAmbient()
}
function clearAmbient() {
  applyAmbientPreset({})
}
function resumeSavedAmbientIfAny() {
  const hasSaved = AMBIENT_CHANNELS.some((c) => ambientVols.value[c.id] > 0.01)
  if (hasSaved && !isAmbientAudible.value) {
    ambientEngine.applyPreset(ambientVols.value)
    ambientEngine.setMuted(muted.value)
    isAmbientAudible.value = ambientEngine.hasActive()
  }
}

// 番茄钟 / 专注伴学状态
const pomoPresets = [
  { label: '15/3', focus: 15, rest: 3 },
  { label: '25/5', focus: 25, rest: 5 },
  { label: '45/10', focus: 45, rest: 10 }
]
const focusMinutes = ref<number>(Number(localStorage.getItem('ji_pomo_focus_min') || 25))
const breakMinutes = ref<number>(Number(localStorage.getItem('ji_pomo_break_min') || 5))
const pomoPhase = ref<PomoPhase>('focus')
const pomoSecondsLeft = ref<number>(focusMinutes.value * 60)
const pomoRunning = ref(false)
const pomoLinkMusic = ref<boolean>(localStorage.getItem('ji_pomo_link_music') !== '0')
let pomoTimer: number | undefined

function todayKey(): string {
  const d = new Date()
  return `ji_pomo_stats_${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
function loadTodayPomo(): { count: number; minutes: number } {
  try {
    const raw = localStorage.getItem(todayKey())
    if (raw) {
      const p = JSON.parse(raw) as { count?: number; minutes?: number }
      return { count: Number(p.count || 0), minutes: Number(p.minutes || 0) }
    }
  } catch { /* ignore */ }
  return { count: 0, minutes: 0 }
}
const pomoToday = ref(loadTodayPomo())
function saveTodayPomo() {
  localStorage.setItem(todayKey(), JSON.stringify(pomoToday.value))
}

const pomoTotalSeconds = computed(() =>
  (pomoPhase.value === 'focus' ? focusMinutes.value : breakMinutes.value) * 60
)
const pomoProgress = computed(() => {
  if (!pomoTotalSeconds.value) return 0
  return Math.max(0, Math.min(1, 1 - pomoSecondsLeft.value / pomoTotalSeconds.value))
})
const pomoRingDashOffset = computed(() => {
  const circ = 2 * Math.PI * 44
  return circ * (1 - pomoProgress.value)
})
const pomoClockText = computed(() => fmtTime(pomoSecondsLeft.value))

function applyPomoPreset(f: number, r: number) {
  focusMinutes.value = f
  breakMinutes.value = r
  localStorage.setItem('ji_pomo_focus_min', String(f))
  localStorage.setItem('ji_pomo_break_min', String(r))
  pausePomodoro()
  pomoPhase.value = 'focus'
  pomoSecondsLeft.value = f * 60
}

function nudgeCurrentMinutes(delta: number) {
  if (pomoRunning.value) return
  if (pomoPhase.value === 'focus') {
    focusMinutes.value = Math.max(5, Math.min(90, focusMinutes.value + delta))
    localStorage.setItem('ji_pomo_focus_min', String(focusMinutes.value))
    pomoSecondsLeft.value = focusMinutes.value * 60
  } else {
    breakMinutes.value = Math.max(1, Math.min(30, breakMinutes.value + delta))
    localStorage.setItem('ji_pomo_break_min', String(breakMinutes.value))
    pomoSecondsLeft.value = breakMinutes.value * 60
  }
}

function togglePomoLinkMusic() {
  pomoLinkMusic.value = !pomoLinkMusic.value
  localStorage.setItem('ji_pomo_link_music', pomoLinkMusic.value ? '1' : '0')
}

function pausePomodoro() {
  pomoRunning.value = false
  if (pomoTimer) {
    window.clearInterval(pomoTimer)
    pomoTimer = undefined
  }
}

function resetPomodoro() {
  pausePomodoro()
  pomoSecondsLeft.value = pomoTotalSeconds.value
}

function completePomoPhase() {
  pausePomodoro()
  ambientEngine.playWindChime()
  if (pomoPhase.value === 'focus') {
    pomoToday.value = {
      count: pomoToday.value.count + 1,
      minutes: pomoToday.value.minutes + focusMinutes.value
    }
    saveTodayPomo()
    ElMessage.success(`完成 1 个专注番茄（+${focusMinutes.value} 分钟），起身喝口水小憩一下吧`)
    pomoPhase.value = 'break'
    pomoSecondsLeft.value = breakMinutes.value * 60
  } else {
    ElMessage.info('小憩结束，准备好可以开启下一轮专注')
    pomoPhase.value = 'focus'
    pomoSecondsLeft.value = focusMinutes.value * 60
  }
}

function skipPomoPhase() {
  pausePomodoro()
  pomoPhase.value = pomoPhase.value === 'focus' ? 'break' : 'focus'
  pomoSecondsLeft.value = pomoTotalSeconds.value
}

function togglePomodoro() {
  if (pomoRunning.value) {
    pausePomodoro()
    return
  }
  if (pomoPhase.value === 'focus' && pomoLinkMusic.value) {
    if (!isPlaying.value && !isAmbientAudible.value) {
      const hasSavedAmb = AMBIENT_CHANNELS.some((c) => ambientVols.value[c.id] > 0.01)
      if (hasSavedAmb) {
        resumeSavedAmbientIfAny()
      } else {
        togglePlay()
      }
    }
  }
  pomoRunning.value = true
  pomoTimer = window.setInterval(() => {
    if (pomoSecondsLeft.value <= 1) {
      completePomoPhase()
      return
    }
    pomoSecondsLeft.value -= 1
  }, 1000)
}

const currentTrackId = ref<number>(fallbackTracks[0].id)
const isPlaying = ref(false)
const currentTime = ref(0)
const duration = ref(0)
const volume = ref<number>(Number(localStorage.getItem('ji_music_vol') ?? 0.45))
const muted = ref(false)
const playMode = ref<PlayMode>((localStorage.getItem('ji_music_mode') as PlayMode) || 'list')

const playableTracks = computed(() => tracks.value.filter((t) => Boolean(t.fileUrl)))
const filteredTracks = computed(() => {
  if (activeCategory.value === 'ALL') return tracks.value
  return tracks.value.filter((t) => t.category === activeCategory.value)
})

const currentTrack = computed(() => {
  return tracks.value.find((t) => t.id === currentTrackId.value) || playableTracks.value[0] || tracks.value[0]
})

const modeLabel = computed(() => {
  if (playMode.value === 'single') return '单曲循环'
  if (playMode.value === 'shuffle') return '随机播放'
  return '列表循环'
})

const progressPct = computed(() => {
  if (!duration.value) return 0
  return Math.max(0, Math.min(100, (currentTime.value / duration.value) * 100))
})

const volumePct = computed(() => Math.round((muted.value ? 0 : volume.value) * 100))

const showCatTag = computed(() => {
  const t = currentTrack.value
  if (!t) return false
  const cat = (categoryNames[t.category] || '').trim()
  if (!cat) return false
  const artist = (t.artist || '').toLowerCase()
  return !artist.includes(cat.toLowerCase()) && !cat.toLowerCase().includes(artist)
})

function fmtTime(sec: number): string {
  const s = Math.max(0, Math.floor(sec || 0))
  const m = Math.floor(s / 60)
  const r = s % 60
  return `${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`
}

async function fetchTracks() {
  try {
    const res = await getPublicMusicTracksApi()
    if (Array.isArray(res) && res.length) {
      tracks.value = res
      const exists = res.some((t) => t.id === currentTrackId.value && Boolean(t.fileUrl))
      if (!exists) {
        const firstPlayable = res.find((t) => Boolean(t.fileUrl)) || res[0]
        currentTrackId.value = firstPlayable.id
      }
    }
  } catch {
    // 后端未重启或暂时不可用时保留内置 3 首原创温柔纯音
  }
}

function applyAudioVolume() {
  if (!audioRef.value) return
  audioRef.value.volume = muted.value ? 0 : Math.max(0, Math.min(1, volume.value))
}

function selectTrack(track: MusicTrack, autoPlay = true) {
  if (!track.fileUrl) {
    ElMessage.info(`《${track.title}》尚未上传 MP3，可在管理后台「背景音乐」上传音频`)
    return
  }
  currentTrackId.value = track.id
  currentTime.value = 0
  duration.value = track.durationSec || 0
  const audio = audioRef.value
  if (!audio) return
  if (audio.getAttribute('src') !== track.fileUrl) {
    audio.setAttribute('src', track.fileUrl)
    audio.load()
  }
  applyAudioVolume()
  if (autoPlay) {
    audio.play().catch(() => {
      ElMessage.warning('音频加载失败或被浏览器限制自动播放，请再点一次播放')
    })
  }
}

function togglePlay() {
  const audio = audioRef.value
  const track = currentTrack.value
  if (!audio || !track) return
  if (!track.fileUrl) {
    const first = playableTracks.value[0]
    if (first) selectTrack(first, true)
    return
  }
  if (audio.getAttribute('src') !== track.fileUrl) {
    audio.setAttribute('src', track.fileUrl)
    audio.load()
  }
  applyAudioVolume()
  if (audio.paused) {
    audio.play().catch(() => {})
  } else {
    audio.pause()
  }
}

function stepTrack(delta: number) {
  const list = playableTracks.value
  if (!list.length) return
  if (playMode.value === 'shuffle' && list.length > 1) {
    const candidates = list.filter((t) => t.id !== currentTrackId.value)
    const next = candidates[Math.floor(Math.random() * candidates.length)]
    selectTrack(next, true)
    return
  }
  const idx = list.findIndex((t) => t.id === currentTrackId.value)
  const nextIdx = (Math.max(0, idx) + delta + list.length) % list.length
  selectTrack(list[nextIdx], true)
}

function cyclePlayMode() {
  const order: PlayMode[] = ['list', 'single', 'shuffle']
  const next = order[(order.indexOf(playMode.value) + 1) % order.length]
  playMode.value = next
  localStorage.setItem('ji_music_mode', next)
}

function toggleMute() {
  muted.value = !muted.value
  applyAudioVolume()
  ambientEngine.setMuted(muted.value)
}

function onVolumeInput(e: Event) {
  const val = Number((e.target as HTMLInputElement).value)
  volume.value = val
  muted.value = val === 0
  localStorage.setItem('ji_music_vol', String(val))
  applyAudioVolume()
}

function onSeekInput(e: Event) {
  const audio = audioRef.value
  if (!audio || !duration.value) return
  const pct = Number((e.target as HTMLInputElement).value)
  const nextTime = (pct / 100) * duration.value
  audio.currentTime = nextTime
  currentTime.value = nextTime
}

function onAudioEnded() {
  if (playMode.value === 'single') {
    const audio = audioRef.value
    if (audio) {
      audio.currentTime = 0
      audio.play().catch(() => {})
    }
    return
  }
  stepTrack(1)
}

function onAudioTimeUpdate() {
  if (!audioRef.value) return
  currentTime.value = audioRef.value.currentTime
  if (Number.isFinite(audioRef.value.duration) && audioRef.value.duration > 0) {
    duration.value = audioRef.value.duration
  }
}

watch(volume, () => applyAudioVolume())

let lastReportedTrackId = 0
let lastReportedAt = 0

function emitMusicState() {
  window.dispatchEvent(
    new CustomEvent('ji-music-state-changed', {
      detail: { trackId: currentTrackId.value, isPlaying: isPlaying.value }
    })
  )
}

function handleAudioPlayEvent() {
  isPlaying.value = true
  emitMusicState()
  const tid = currentTrackId.value
  const now = Date.now()
  if (tid > 0 && (tid !== lastReportedTrackId || now - lastReportedAt > 15_000)) {
    lastReportedTrackId = tid
    lastReportedAt = now
    recordMusicPlayApi(tid)
      .then((res) => {
        window.dispatchEvent(new CustomEvent('ji-music-play-recorded', { detail: res }))
      })
      .catch(() => {
        // 播放计数失败时静默忽略，绝不打断听歌体验
      })
  }
}

function handleAudioPauseEvent() {
  isPlaying.value = false
  emitMusicState()
}

function handleExternalPlayTrack(e: Event) {
  const custom = e as CustomEvent<{ trackId?: number; openPanel?: boolean }>
  const targetId = custom.detail?.trackId
  if (custom.detail?.openPanel) {
    clearHoverTimers()
    activeTab.value = 'music'
    showPlaylist.value = true
    pinnedOpen.value = true
    expanded.value = true
  }
  if (!targetId) {
    if (custom.detail?.openPanel) return
    togglePlay()
    return
  }
  const hit = tracks.value.find((t) => t.id === targetId)
  if (!hit) {
    void fetchTracks().then(() => {
      const retryHit = tracks.value.find((t) => t.id === targetId)
      if (retryHit) selectTrack(retryHit, true)
    })
    return
  }
  if (currentTrackId.value === targetId && audioRef.value) {
    togglePlay()
  } else {
    selectTrack(hit, true)
  }
}

let hoverOpenTimer: number | undefined
let hoverCloseTimer: number | undefined
const pinnedOpen = ref(false)

function canHoverPointer(): boolean {
  return typeof window !== 'undefined' && Boolean(window.matchMedia?.('(hover: hover) and (pointer: fine)').matches)
}

function clearHoverTimers() {
  if (hoverOpenTimer) {
    window.clearTimeout(hoverOpenTimer)
    hoverOpenTimer = undefined
  }
  if (hoverCloseTimer) {
    window.clearTimeout(hoverCloseTimer)
    hoverCloseTimer = undefined
  }
}

function closePlayer() {
  clearHoverTimers()
  expanded.value = false
  showPlaylist.value = false
  pinnedOpen.value = false
}

function onDockMouseEnter() {
  if (!canHoverPointer()) return
  if (hoverCloseTimer) {
    window.clearTimeout(hoverCloseTimer)
    hoverCloseTimer = undefined
  }
  if (expanded.value || hoverOpenTimer) return
  hoverOpenTimer = window.setTimeout(() => {
    hoverOpenTimer = undefined
    if (!expanded.value) {
      showPlaylist.value = false
      pinnedOpen.value = false
      expanded.value = true
    }
  }, 110)
}

function onDockMouseLeave() {
  if (!canHoverPointer()) return
  if (hoverOpenTimer) {
    window.clearTimeout(hoverOpenTimer)
    hoverOpenTimer = undefined
  }
  if (!expanded.value || pinnedOpen.value || showPlaylist.value) return
  if (dockRef.value?.contains(document.activeElement) && document.activeElement !== document.body) {
    return
  }
  hoverCloseTimer = window.setTimeout(() => {
    hoverCloseTimer = undefined
    if (expanded.value && !pinnedOpen.value && !showPlaylist.value) {
      expanded.value = false
    }
  }, 320)
}

function openPlayer() {
  clearHoverTimers()
  showPlaylist.value = false
  activeTab.value = 'music'
  pinnedOpen.value = true
  expanded.value = true
}

function openFocusPlayer() {
  clearHoverTimers()
  showPlaylist.value = false
  activeTab.value = 'focus'
  pinnedOpen.value = true
  expanded.value = true
}

function handleCardInteract() {
  if (expanded.value) {
    pinnedOpen.value = true
  }
}

function handleOutsideClick(e: MouseEvent) {
  if (!expanded.value) return
  const target = e.target as Node | null
  if (dockRef.value && target && !dockRef.value.contains(target)) {
    closePlayer()
  }
}

function handleEscKey(e: KeyboardEvent) {
  if (e.key === 'Escape' && expanded.value) {
    closePlayer()
  }
}

onMounted(() => {
  fetchTracks()
  applyAudioVolume()
  window.addEventListener('ji-music-updated', fetchTracks)
  window.addEventListener('ji-music-play-track', handleExternalPlayTrack)
  window.addEventListener('ji-music-query-state', emitMusicState)
  document.addEventListener('pointerdown', handleOutsideClick)
  document.addEventListener('keydown', handleEscKey)
})

onUnmounted(() => {
  clearHoverTimers()
  pausePomodoro()
  ambientEngine.destroy()
  window.removeEventListener('ji-music-updated', fetchTracks)
  window.removeEventListener('ji-music-play-track', handleExternalPlayTrack)
  window.removeEventListener('ji-music-query-state', emitMusicState)
  document.removeEventListener('pointerdown', handleOutsideClick)
  document.removeEventListener('keydown', handleEscKey)
})
</script>

<template>
  <div
    ref="dockRef"
    class="ji-music-dock"
    @mouseenter="onDockMouseEnter"
    @mouseleave="onDockMouseLeave"
  >
    <audio
      ref="audioRef"
      preload="metadata"
      @play="handleAudioPlayEvent"
      @pause="handleAudioPauseEvent"
      @timeupdate="onAudioTimeUpdate"
      @loadedmetadata="onAudioTimeUpdate"
      @ended="onAudioEnded"
    />

    <!-- 收起/展开平滑弹簧过渡（以右下角黑胶圆钮为锚点缩放展开） -->
    <Transition name="ji-music-morph" mode="out-in">
      <!-- 收起态：右下角极简黑胶小圆钮 + 专注运行中倒计时微标 -->
      <div v-if="!expanded" key="fab" class="fab-wrap">
        <button
          v-if="pomoRunning"
          type="button"
          class="fab-pomo-pill"
          title="专注计时运行中，点击打开"
          @click="openFocusPlayer"
        >
          <i class="fpp-dot" />
          <span>{{ pomoClockText }}</span>
        </button>
        <button
          type="button"
          class="music-fab"
          :class="{ playing: isPlaying || isAmbientAudible }"
          :title="currentTrack ? `${isPlaying ? '正在播放' : '悬停或点击展开播放器'}：${currentTrack.title} - ${currentTrack.artist}` : '背景音乐'"
          aria-label="打开背景音乐播放器"
          @click="openPlayer"
        >
          <span class="fab-vinyl">
            <span class="fab-groove" />
            <span class="fab-center" />
          </span>
          <span v-if="isPlaying || isAmbientAudible" class="fab-eq" aria-hidden="true">
            <i /><i /><i />
          </span>
        </button>
      </div>

      <!-- 展开态：现代 Braun / Apple Music 风格暖纸悬浮音频舱 -->
      <div
        v-else
        key="card"
        class="music-card"
        role="region"
        aria-label="背景音乐播放器"
        @pointerdown="handleCardInteract"
      >
        <!-- 顶部控制栏：分段模式胶囊 + 关闭按钮 -->
        <div class="mc-header">
          <div class="mc-tabs" role="tablist" aria-label="播放器模式">
            <button
              type="button"
              role="tab"
              :aria-selected="activeTab === 'music'"
              class="mc-tab"
              :class="{ active: activeTab === 'music' }"
              @click="activeTab = 'music'"
            >
              音乐
            </button>
            <button
              type="button"
              role="tab"
              :aria-selected="activeTab === 'ambient'"
              class="mc-tab"
              :class="{ active: activeTab === 'ambient' }"
              @click="activeTab = 'ambient'; showPlaylist = false"
            >
              白噪音
              <span v-if="activeAmbientCount" class="mc-tab-dot" />
            </button>
            <button
              type="button"
              role="tab"
              :aria-selected="activeTab === 'focus'"
              class="mc-tab"
              :class="{ active: activeTab === 'focus' }"
              @click="activeTab = 'focus'; showPlaylist = false"
            >
              专注
              <span v-if="pomoRunning" class="mc-tab-clock">{{ pomoClockText }}</span>
            </button>
          </div>

          <button
            type="button"
            class="mc-close-btn"
            aria-label="收起播放器"
            title="收起 (ESC)"
            @click="closePlayer"
          >
            <el-icon><Close /></el-icon>
          </button>
        </div>

        <Transition name="ji-list-fade" mode="out-in">
          <!-- TAB 1: 音乐 -->
          <div v-if="activeTab === 'music'" key="tab-music" class="mc-tab-pane">
            <!-- 正在播放视觉主卡（黑胶唱片镶嵌于深墨色袖套，干净利落无怪异唱臂） -->
            <div class="mc-now-card" :class="{ playing: isPlaying }">
              <div class="mc-disc-frame">
                <div class="mc-cover" :class="{ spinning: isPlaying || isAmbientAudible }">
                  <span class="mc-cover-ring" />
                  <span class="mc-cover-core">
                    <i class="mc-core-hole" />
                  </span>
                </div>
              </div>

              <div class="mc-meta">
                <div class="mc-title-row">
                  <strong :title="currentTrack?.title">{{ currentTrack?.title || '暂无曲目' }}</strong>
                  <span v-if="showCatTag" class="mc-cat-tag">
                    {{ categoryNames[currentTrack!.category] }}
                  </span>
                </div>
                <small>
                  {{ currentTrack?.artist || '请在后台上传 MP3' }}
                  <template v-if="isAmbientAudible && activeAmbientCount">
                    · 白噪音 {{ activeAmbientCount }} 路
                  </template>
                </small>
              </div>

              <div v-if="isPlaying" class="mc-live-eq" aria-hidden="true">
                <i /><i /><i />
              </div>
            </div>

            <!-- 统一风格进度条（时间位于轨线下方左右对齐，现代播放器布局） -->
            <div class="mc-progress-block">
              <div class="mc-slider" :class="{ active: isPlaying }">
                <div class="mc-slider-rail">
                  <i class="mc-slider-fill" :style="{ width: `${progressPct}%` }" />
                  <span class="mc-slider-thumb" :style="{ left: `${progressPct}%` }" />
                </div>
                <input
                  type="range"
                  min="0"
                  max="100"
                  step="0.25"
                  :value="progressPct"
                  class="mc-slider-input"
                  aria-label="播放进度"
                  @input="onSeekInput"
                />
              </div>
              <div class="mc-time-row">
                <span>{{ fmtTime(currentTime) }}</span>
                <span>{{ fmtTime(duration || currentTrack?.durationSec || 0) }}</span>
              </div>
            </div>

            <!-- 对称五键播放控制行（实心几何 SVG 图标，彻底告别双环空心图标） -->
            <div class="mc-controls">
              <button
                type="button"
                class="mc-ctrl-icon"
                :class="{ active: playMode !== 'list' }"
                :title="`播放模式：${modeLabel}（点击切换）`"
                :aria-label="`播放模式：${modeLabel}`"
                @click="cyclePlayMode"
              >
                <svg v-if="playMode === 'shuffle'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M16 3h5v5M4 20L21 3M21 16v5h-5M15 15l6 6M4 4l5 5" />
                </svg>
                <svg v-else-if="playMode === 'single'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M17 2l4 4-4 4" /><path d="M3 11v-1a4 4 0 014-4h14" /><path d="M7 22l-4-4 4-4" /><path d="M21 13v1a4 4 0 01-4 4H3" />
                  <path d="M11 10l1.2-1v6" />
                </svg>
                <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M17 2l4 4-4 4" /><path d="M3 11v-1a4 4 0 014-4h14" /><path d="M7 22l-4-4 4-4" /><path d="M21 13v1a4 4 0 01-4 4H3" />
                </svg>
              </button>

              <button type="button" class="mc-skip-btn" aria-label="上一首" title="上一首" @click="stepTrack(-1)">
                <svg viewBox="0 0 24 24" fill="currentColor">
                  <rect x="4" y="5" width="2.4" height="14" rx="1" />
                  <path d="M19 5.5v13a.8.8 0 01-1.26.65l-9.2-6.5a.8.8 0 010-1.3l9.2-6.5A.8.8 0 0119 5.5z" />
                </svg>
              </button>

              <button
                type="button"
                class="mc-play-btn"
                :class="{ playing: isPlaying }"
                :aria-label="isPlaying ? '暂停' : '播放'"
                @click="togglePlay"
              >
                <svg v-if="isPlaying" viewBox="0 0 24 24" fill="currentColor">
                  <rect x="6.5" y="5" width="3.8" height="14" rx="1.2" />
                  <rect x="13.7" y="5" width="3.8" height="14" rx="1.2" />
                </svg>
                <svg v-else viewBox="0 0 24 24" fill="currentColor" class="play-tri">
                  <path d="M7 5.2v13.6a.9.9 0 001.38.76l10.6-6.8a.9.9 0 000-1.52L8.38 4.44A.9.9 0 007 5.2z" />
                </svg>
              </button>

              <button type="button" class="mc-skip-btn" aria-label="下一首" title="下一首" @click="stepTrack(1)">
                <svg viewBox="0 0 24 24" fill="currentColor">
                  <rect x="17.6" y="5" width="2.4" height="14" rx="1" />
                  <path d="M5 5.5v13a.8.8 0 001.26.65l9.2-6.5a.8.8 0 000-1.3l-9.2-6.5A.8.8 0 005 5.5z" />
                </svg>
              </button>

              <button
                type="button"
                class="mc-ctrl-icon"
                :class="{ active: showPlaylist }"
                aria-label="播放列表"
                :title="showPlaylist ? '收起歌单' : '展开歌单'"
                @click="showPlaylist = !showPlaylist"
              >
                <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round">
                  <path d="M4 6h16M4 12h12M4 18h8" />
                  <circle cx="18" cy="17.5" r="2.2" fill="currentColor" stroke="none" />
                </svg>
              </button>
            </div>

            <!-- 底部全宽一体化音量条 -->
            <div class="mc-vol-bar">
              <button
                type="button"
                class="mc-vol-btn"
                :title="muted || volume === 0 ? '取消静音' : '静音'"
                :aria-label="muted || volume === 0 ? '取消静音' : '静音'"
                @click="toggleMute"
              >
                <svg v-if="muted || volume === 0" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M11 5L6 9H3v6h3l5 4V5z" />
                  <path d="M22 9l-6 6M16 9l6 6" />
                </svg>
                <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M11 5L6 9H3v6h3l5 4V5z" />
                  <path d="M15.5 8.5a5 5 0 010 7" />
                  <path v-if="volume > 0.5" d="M18.5 5.5a9 9 0 010 13" />
                </svg>
              </button>

              <div class="mc-slider subtle">
                <div class="mc-slider-rail">
                  <i class="mc-slider-fill" :style="{ width: `${volumePct}%` }" />
                  <span class="mc-slider-thumb" :style="{ left: `${volumePct}%` }" />
                </div>
                <input
                  type="range"
                  min="0"
                  max="1"
                  step="0.02"
                  :value="muted ? 0 : volume"
                  class="mc-slider-input"
                  aria-label="音量"
                  @input="onVolumeInput"
                />
              </div>

              <span class="mc-vol-pct">{{ volumePct }}%</span>
            </div>

            <!-- 歌单与分类（平滑展开/收起） -->
            <Transition name="ji-playlist-slide">
              <div v-if="showPlaylist" class="mc-playlist-wrap">
                <div class="mc-cats">
                  <button
                    v-for="cat in categoryMeta"
                    :key="cat.key"
                    type="button"
                    class="mc-cat-btn"
                    :class="{ active: activeCategory === cat.key }"
                    @click="activeCategory = cat.key"
                  >
                    {{ cat.label }}
                  </button>
                </div>

                <Transition name="ji-list-fade" mode="out-in">
                  <div :key="activeCategory" class="mc-list">
                    <div
                      v-if="activeCategory !== 'ALL' && activeCategory !== 'INSTRUMENTAL' && !filteredTracks.some((t) => Boolean(t.fileUrl))"
                      class="mc-copyright-banner"
                    >
                      <span>受版权保护未预置商用音源，上传本地 MP3 后即可播放</span>
                      <button v-if="authStore.isOperator" type="button" @click="router.push('/admin/music')">去上传 ↗</button>
                    </div>
                    <button
                      v-for="t in filteredTracks"
                      :key="t.id"
                      type="button"
                      class="mc-track-row"
                      :class="{ active: t.id === currentTrackId, empty: !t.fileUrl }"
                      @click="selectTrack(t, true)"
                    >
                      <span class="mtr-indicator">
                        <template v-if="t.id === currentTrackId && isPlaying">♪</template>
                        <template v-else-if="t.fileUrl">▸</template>
                        <template v-else>·</template>
                      </span>
                      <span class="mtr-info">
                        <strong>{{ t.title }}</strong>
                        <small>{{ t.artist }}</small>
                      </span>
                      <span v-if="t.fileUrl" class="mtr-dur">{{ t.durationSec ? fmtTime(t.durationSec) : 'MP3' }}</span>
                      <span v-else class="mtr-pending">待上传</span>
                    </button>
                  </div>
                </Transition>

                <div v-if="authStore.isOperator" class="mc-admin-tip">
                  <span>支持后台批量上传 MP3 自动匹配</span>
                  <button type="button" @click="router.push('/admin/music')">去管理 ↗</button>
                </div>
              </div>
            </Transition>
          </div>

          <!-- TAB 2: 白噪音混音器（Web Audio 零版权实时合成） -->
          <div v-else-if="activeTab === 'ambient'" key="tab-ambient" class="mc-tab-pane mc-ambient">
            <div class="amb-presets">
              <button
                v-for="p in AMBIENT_PRESETS"
                :key="p.name"
                type="button"
                class="amb-preset-btn"
                @click="applyAmbientPreset(p.vols)"
              >
                {{ p.name }}
              </button>
              <button type="button" class="amb-preset-btn ghost" :disabled="!activeAmbientCount" @click="clearAmbient">
                清空
              </button>
            </div>

            <div class="amb-list">
              <div v-for="ch in AMBIENT_CHANNELS" :key="ch.id" class="amb-row">
                <div class="amb-label">
                  <strong>{{ ch.label }}</strong>
                  <small>{{ ch.hint }}</small>
                </div>
                <div class="mc-slider" :class="{ active: ambientVols[ch.id] > 0.01 }">
                  <div class="mc-slider-rail">
                    <i class="mc-slider-fill" :style="{ width: `${Math.round(ambientVols[ch.id] * 100)}%` }" />
                    <span class="mc-slider-thumb" :style="{ left: `${Math.round(ambientVols[ch.id] * 100)}%` }" />
                  </div>
                  <input
                    type="range"
                    min="0"
                    max="1"
                    step="0.02"
                    :value="ambientVols[ch.id]"
                    class="mc-slider-input"
                    :aria-label="`${ch.label}音量`"
                    @input="onAmbientInput(ch.id, $event)"
                  />
                </div>
                <span class="amb-pct">{{ Math.round(ambientVols[ch.id] * 100) }}%</span>
              </div>
            </div>

            <div class="amb-foot">
              <span>可与背景音乐同时叠加</span>
              <button
                v-if="activeAmbientCount && !isAmbientAudible"
                type="button"
                class="amb-resume-btn"
                @click="resumeSavedAmbientIfAny"
              >
                唤醒上次混音
              </button>
            </div>
          </div>

          <!-- TAB 3: 番茄钟 / 专注伴学 -->
          <div v-else key="tab-focus" class="mc-tab-pane mc-focus">
            <div class="pomo-presets">
              <button
                v-for="p in pomoPresets"
                :key="p.label"
                type="button"
                class="pomo-preset-btn"
                :class="{ active: focusMinutes === p.focus && breakMinutes === p.rest }"
                @click="applyPomoPreset(p.focus, p.rest)"
              >
                {{ p.label }}
              </button>
              <button
                type="button"
                class="pomo-link-toggle"
                :class="{ on: pomoLinkMusic }"
                title="开始专注时自动轻放音乐或白噪音"
                @click="togglePomoLinkMusic"
              >
                联动音乐
              </button>
            </div>

            <div class="pomo-dial-row">
              <div class="pomo-dial">
                <svg viewBox="0 0 100 100" class="pomo-svg">
                  <circle cx="50" cy="50" r="44" class="pomo-track" />
                  <circle
                    cx="50"
                    cy="50"
                    r="44"
                    class="pomo-arc"
                    :class="{ rest: pomoPhase === 'break' }"
                    :stroke-dasharray="2 * Math.PI * 44"
                    :stroke-dashoffset="pomoRingDashOffset"
                  />
                </svg>
                <div class="pomo-center">
                  <span class="pomo-phase">{{ pomoPhase === 'focus' ? '专注中' : '小憩中' }}</span>
                  <strong class="pomo-clock">{{ pomoClockText }}</strong>
                </div>
              </div>

              <div class="pomo-side">
                <div class="pomo-nudge">
                  <button type="button" :disabled="pomoRunning" @click="nudgeCurrentMinutes(-5)">−</button>
                  <span>{{ pomoPhase === 'focus' ? `${focusMinutes} 分钟` : `${breakMinutes} 分钟` }}</span>
                  <button type="button" :disabled="pomoRunning" @click="nudgeCurrentMinutes(5)">＋</button>
                </div>
                <div class="pomo-btns">
                  <button
                    type="button"
                    class="pomo-start-btn"
                    :class="{ running: pomoRunning, rest: pomoPhase === 'break' }"
                    @click="togglePomodoro"
                  >
                    {{ pomoRunning ? '暂停' : (pomoPhase === 'focus' ? '开始专注' : '开始小憩') }}
                  </button>
                  <button type="button" class="pomo-util-btn" title="重置" @click="resetPomodoro">
                    <el-icon><RefreshRight /></el-icon>
                  </button>
                </div>
                <button type="button" class="pomo-skip-btn" @click="skipPomoPhase">
                  {{ pomoPhase === 'focus' ? '切换到小憩 →' : '回到专注 →' }}
                </button>
              </div>
            </div>

            <div class="pomo-foot">
              <span>今日已完成 <strong>{{ pomoToday.count }}</strong> 个番茄</span>
              <span>累计 <strong>{{ pomoToday.minutes }}</strong> 分钟</span>
            </div>
          </div>
        </Transition>
      </div>
    </Transition>
  </div>
</template>

<style scoped>
.ji-music-dock {
  position: fixed;
  right: 22px;
  bottom: 22px;
  z-index: 185;
  min-width: 50px;
  min-height: 50px;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  justify-content: flex-end;
}

/* 展开 / 收起丝滑弹性过渡 */
.ji-music-morph-enter-active {
  transition: opacity 0.28s cubic-bezier(0.22, 1, 0.36, 1),
              transform 0.34s cubic-bezier(0.22, 1, 0.36, 1);
  transform-origin: bottom right;
}
.ji-music-morph-leave-active {
  transition: opacity 0.18s cubic-bezier(0.4, 0, 1, 1),
              transform 0.2s cubic-bezier(0.4, 0, 1, 1);
  transform-origin: bottom right;
}
.ji-music-morph-enter-from {
  opacity: 0;
  transform: translate3d(6px, 12px, 0) scale(0.84);
}
.ji-music-morph-leave-to {
  opacity: 0;
  transform: translate3d(4px, 8px, 0) scale(0.9);
}

/* 歌单展开/收起平滑过渡 */
.ji-playlist-slide-enter-active,
.ji-playlist-slide-leave-active {
  transition: opacity 0.24s ease, max-height 0.3s cubic-bezier(0.22, 1, 0.36, 1), transform 0.24s ease;
  overflow: hidden;
  max-height: 300px;
}
.ji-playlist-slide-enter-from,
.ji-playlist-slide-leave-to {
  opacity: 0;
  max-height: 0;
  transform: translateY(-6px);
}

/* 分类切换淡入过渡 */
.ji-list-fade-enter-active,
.ji-list-fade-leave-active {
  transition: opacity 0.16s ease, transform 0.18s ease;
}
.ji-list-fade-enter-from {
  opacity: 0;
  transform: translateY(4px);
}
.ji-list-fade-leave-to {
  opacity: 0;
  transform: translateY(-3px);
}

.mc-copyright-banner {
  padding: 9px 11px;
  margin-bottom: 6px;
  border-radius: 6px;
  background: #FBF2EC;
  border: 1px dashed rgba(201, 100, 66, 0.32);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  line-height: 1.45;
  color: #9A5136;
}
.mc-copyright-banner button {
  flex-shrink: 0;
  border: 0;
  background: var(--ji-accent);
  color: #ffffff;
  font-size: 12px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 4px;
  cursor: pointer;
}

/* 收起态：极简旋转黑胶圆钮 */
.music-fab {
  position: relative;
  width: 50px;
  height: 50px;
  padding: 0;
  border: 1px solid rgba(250, 249, 245, 0.16);
  border-radius: 50%;
  background: #141413;
  box-shadow: 0 10px 26px -8px rgba(20, 20, 19, 0.42);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}
.music-fab:hover {
  transform: translateY(-2px) scale(1.04);
  box-shadow: 0 14px 30px -8px rgba(20, 20, 19, 0.5);
}
.fab-vinyl {
  position: relative;
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background:
    conic-gradient(
      from 25deg,
      #141413 0deg 55deg,
      rgba(250, 249, 245, 0.22) 78deg 92deg,
      #141413 115deg 235deg,
      rgba(250, 249, 245, 0.16) 258deg 272deg,
      #141413 295deg 360deg
    );
  display: inline-flex;
  align-items: center;
  justify-content: center;
  animation: jiVinylSpin 4.5s linear infinite;
  animation-play-state: paused;
}
.music-fab.playing .fab-vinyl {
  animation-play-state: running;
}
.fab-groove {
  position: absolute;
  inset: 4px;
  border-radius: 50%;
  border: 1.5px solid transparent;
  border-top-color: rgba(250, 249, 245, 0.55);
  border-right-color: rgba(201, 100, 66, 0.48);
}
.fab-center {
  position: relative;
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: #c96442;
  border: 2px solid #faf9f5;
}
.fab-center::after {
  content: '';
  position: absolute;
  inset: 3px;
  border-radius: 50%;
  background: #141413;
}
.fab-eq {
  position: absolute;
  top: -3px;
  right: -3px;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: #c96442;
  border: 2px solid #faf9f5;
  display: inline-flex;
  align-items: flex-end;
  justify-content: center;
  gap: 1.5px;
  padding-bottom: 4px;
}
.fab-eq i {
  width: 2px;
  height: 6px;
  border-radius: 1px;
  background: #ffffff;
  animation: jiEqBounce 0.8s ease-in-out infinite alternate;
}
.fab-eq i:nth-child(2) { animation-delay: 0.2s; height: 8px; }
.fab-eq i:nth-child(3) { animation-delay: 0.4s; height: 5px; }

/* 展开态：现代 Braun / Apple Music 风格暖纸悬浮音频舱 */
.music-card {
  width: 344px;
  border-radius: 16px;
  background: rgba(255, 254, 250, 0.96);
  backdrop-filter: blur(22px) saturate(140%);
  -webkit-backdrop-filter: blur(22px) saturate(140%);
  border: 1px solid rgba(20, 20, 19, 0.1);
  box-shadow:
    0 24px 56px -16px rgba(20, 20, 19, 0.24),
    0 4px 14px -4px rgba(20, 20, 19, 0.08),
    inset 0 1px 0 rgba(255, 255, 255, 0.85);
  padding: 14px 16px 15px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

/* 顶栏：分段胶囊 + 圆形收起钮 */
.mc-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.mc-tabs {
  flex: 1;
  display: inline-grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  padding: 3px;
  border-radius: 9px;
  background: #f0eee7;
  gap: 2px;
}
.mc-tab {
  position: relative;
  height: 28px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  padding: 0 8px;
  font-size: 12.5px;
  font-weight: 500;
  color: #6b6a63;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  transition: background-color 0.16s ease, color 0.16s ease, box-shadow 0.16s ease;
}
.mc-tab:hover {
  color: #141413;
}
.mc-tab.active {
  background: #ffffff;
  color: #141413;
  font-weight: 600;
  box-shadow: 0 1px 3px rgba(20, 20, 19, 0.09);
}
.mc-tab-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #c96442;
}
.mc-tab-clock {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  color: #c96442;
}
.mc-close-btn {
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: #7a7870;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.mc-close-btn:hover {
  background: #f0eee7;
  color: #141413;
}

/* 正在播放主卡（黑胶唱片镶嵌于深墨色袖套） */
.mc-now-card {
  display: flex;
  align-items: center;
  gap: 13px;
  padding: 12px 13px;
  border-radius: 12px;
  background: #f5f3ec;
  border: 1px solid rgba(20, 20, 19, 0.06);
  transition: background-color 0.25s ease, border-color 0.25s ease;
}
.mc-now-card.playing {
  background: linear-gradient(135deg, #f8f5ee 0%, #fbf2ec 100%);
  border-color: rgba(201, 100, 66, 0.18);
}
.mc-disc-frame {
  width: 52px;
  height: 52px;
  border-radius: 11px;
  background: linear-gradient(145deg, #252422 0%, #141413 100%);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  box-shadow: 0 8px 18px -8px rgba(20, 20, 19, 0.5), inset 0 1px 0 rgba(255, 255, 255, 0.12);
}
.mc-cover {
  position: relative;
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background:
    conic-gradient(
      from 20deg,
      #1a1a18 0deg 54deg,
      rgba(250, 249, 245, 0.2) 78deg 94deg,
      #1a1a18 118deg 232deg,
      rgba(250, 249, 245, 0.14) 256deg 272deg,
      #1a1a18 296deg 360deg
    );
  box-shadow: inset 0 0 0 1px rgba(250, 249, 245, 0.16);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  animation: jiVinylSpin 6s linear infinite;
  animation-play-state: paused;
}
.mc-cover.spinning {
  animation-play-state: running;
}
.mc-cover-ring {
  position: absolute;
  inset: 5px;
  border-radius: 50%;
  border: 1px solid rgba(250, 249, 245, 0.16);
}
.mc-cover-core {
  position: relative;
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: #c96442;
  border: 1.5px solid #faf9f5;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.mc-core-hole {
  width: 3px;
  height: 3px;
  border-radius: 50%;
  background: #141413;
}
.mc-meta {
  flex: 1;
  min-width: 0;
}
.mc-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
}
.mc-title-row strong {
  font-size: 15px;
  font-weight: 650;
  letter-spacing: -0.015em;
  color: #141413;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mc-cat-tag {
  flex-shrink: 0;
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 4px;
  background: rgba(201, 100, 66, 0.12);
  color: #a84e30;
}
.mc-meta small {
  display: block;
  margin-top: 2px;
  font-size: 12.5px;
  color: #6b6a63;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mc-live-eq {
  display: inline-flex;
  align-items: flex-end;
  gap: 2.5px;
  height: 16px;
  flex-shrink: 0;
  padding-right: 2px;
}
.mc-live-eq i {
  width: 2.5px;
  height: 7px;
  border-radius: 2px;
  background: #c96442;
  animation: jiEqBounce 0.72s ease-in-out infinite alternate;
}
.mc-live-eq i:nth-child(2) {
  animation-delay: 0.18s;
  height: 13px;
}
.mc-live-eq i:nth-child(3) {
  animation-delay: 0.36s;
  height: 9px;
}

/* 统一自定义滑轨（进度 / 音量 / 白噪音三处共用，视觉零割裂） */
.mc-slider {
  position: relative;
  flex: 1;
  height: 18px;
  display: flex;
  align-items: center;
}
.mc-slider-rail {
  position: relative;
  width: 100%;
  height: 4px;
  border-radius: 99px;
  background: rgba(20, 20, 19, 0.1);
  pointer-events: none;
  transition: height 0.14s ease;
}
.mc-slider:hover .mc-slider-rail {
  height: 5px;
}
.mc-slider-fill {
  position: absolute;
  left: 0;
  top: 0;
  bottom: 0;
  border-radius: 99px;
  background: #141413;
  transition: background-color 0.18s ease;
}
.mc-slider.active .mc-slider-fill {
  background: #c96442;
}
.mc-slider.subtle .mc-slider-rail {
  height: 3.5px;
}
.mc-slider-thumb {
  position: absolute;
  top: 50%;
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: #ffffff;
  border: 2px solid #141413;
  box-shadow: 0 1px 4px rgba(20, 20, 19, 0.24);
  transform: translate(-50%, -50%) scale(0);
  opacity: 0;
  transition: transform 0.14s ease, opacity 0.14s ease, border-color 0.18s ease;
}
.mc-slider.active .mc-slider-thumb {
  border-color: #c96442;
}
.mc-slider:hover .mc-slider-thumb,
.mc-slider:focus-within .mc-slider-thumb {
  transform: translate(-50%, -50%) scale(1);
  opacity: 1;
}
.mc-slider-input {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  margin: 0;
  opacity: 0;
  cursor: pointer;
}

.mc-progress-block {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 0 2px;
}
.mc-time-row {
  display: flex;
  justify-content: space-between;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  color: #8a8880;
}

/* 对称五键播放控制区 */
.mc-controls {
  display: grid;
  grid-template-columns: 36px 36px 46px 36px 36px;
  align-items: center;
  justify-content: space-between;
  padding: 0 8px;
}
.mc-ctrl-icon,
.mc-skip-btn {
  width: 36px;
  height: 36px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: #575651;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.14s ease, color 0.14s ease, transform 0.12s ease;
}
.mc-ctrl-icon svg {
  width: 17px;
  height: 17px;
}
.mc-skip-btn {
  color: #141413;
}
.mc-skip-btn svg {
  width: 18px;
  height: 18px;
}
.mc-ctrl-icon:hover,
.mc-skip-btn:hover {
  background: #f0eee7;
  color: #141413;
}
.mc-ctrl-icon:active,
.mc-skip-btn:active {
  transform: scale(0.92);
}
.mc-ctrl-icon.active {
  color: #c96442;
  background: #fbf2ec;
}
.mc-play-btn {
  width: 46px;
  height: 46px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: #141413;
  color: #faf9f5;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 8px 18px -8px rgba(20, 20, 19, 0.48);
  transition: background-color 0.18s ease, transform 0.14s cubic-bezier(0.22, 1, 0.36, 1), box-shadow 0.18s ease;
}
.mc-play-btn svg {
  width: 19px;
  height: 19px;
}
.mc-play-btn .play-tri {
  transform: translateX(1px);
}
.mc-play-btn.playing {
  background: #c96442;
  box-shadow: 0 8px 20px -8px rgba(201, 100, 66, 0.62);
}
.mc-play-btn:hover {
  transform: scale(1.06);
}
.mc-play-btn:active {
  transform: scale(0.95);
}

/* 底部全宽一体化音量条 */
.mc-vol-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 4px 0;
  border-top: 1px solid rgba(20, 20, 19, 0.06);
}
.mc-vol-btn {
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: #6b6a63;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.mc-vol-btn svg {
  width: 15px;
  height: 15px;
}
.mc-vol-btn:hover {
  color: #141413;
  background: #f0eee7;
}
.mc-vol-pct {
  width: 34px;
  text-align: right;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  color: #8a8880;
  flex-shrink: 0;
}

/* 歌单列表 */
.mc-playlist-wrap {
  padding-top: 10px;
  border-top: 1px solid rgba(20, 20, 19, 0.08);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.mc-cats {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}
.mc-cat-btn {
  padding: 4px 10px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: #7A7870;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}
.mc-cat-btn:hover {
  color: #141413;
}
.mc-cat-btn.active {
  background: #141413;
  color: #FAF9F5;
}
.mc-list {
  max-height: 210px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.mc-track-row {
  width: 100%;
  padding: 7px 10px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  display: flex;
  align-items: center;
  gap: 8px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease;
}
.mc-track-row:hover {
  background: #F2F0EA;
}
.mc-track-row.active {
  background: #FBF2EC;
}
.mc-track-row.empty {
  opacity: 0.65;
}
.mtr-indicator {
  width: 14px;
  font-size: 12px;
  color: #C96442;
  text-align: center;
  flex-shrink: 0;
}
.mtr-info {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: baseline;
  gap: 6px;
}
.mtr-info strong {
  font-size: 13px;
  font-weight: 600;
  color: #141413;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mtr-info small {
  font-size: 12px;
  color: #7A7870;
  white-space: nowrap;
}
.mtr-dur {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: #7A7870;
  flex-shrink: 0;
}
.mtr-pending {
  font-size: 12px;
  color: #8A8880;
  background: #F2F0EA;
  padding: 1px 6px;
  border-radius: 4px;
  flex-shrink: 0;
}
.mc-admin-tip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-top: 8px;
  border-top: 1px dashed rgba(20, 20, 19, 0.1);
  font-size: 12px;
  color: #7A7870;
}
.mc-admin-tip button {
  border: 0;
  background: transparent;
  color: #C96442;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.fab-wrap {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.fab-pomo-pill {
  height: 32px;
  padding: 0 12px;
  border-radius: 6px;
  border: 1px solid rgba(250, 249, 245, 0.14);
  background: #141413;
  color: #FAF9F5;
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  box-shadow: 0 10px 24px -8px rgba(20, 20, 19, 0.36);
  cursor: pointer;
}
.fpp-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #C96442;
  animation: jiPulseDot 1.6s ease-in-out infinite;
}

/* 轻量模式内容容器（tabs 样式已移至顶栏胶囊） */
.mc-tab-pane {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* 白噪音混音器 */
.amb-presets {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}
.amb-preset-btn {
  padding: 4px 10px;
  border-radius: 5px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: #FAF9F5;
  color: #3D3D3A;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 0.14s ease, color 0.14s ease, background-color 0.14s ease;
}
.amb-preset-btn:hover:not(:disabled) {
  border-color: #141413;
  color: #141413;
}
.amb-preset-btn.ghost {
  margin-left: auto;
  border-color: transparent;
  background: transparent;
  color: #7A7870;
}
.amb-preset-btn.ghost:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}
.amb-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.amb-row {
  display: grid;
  grid-template-columns: 88px 1fr 40px;
  align-items: center;
  gap: 10px;
}
.amb-label strong {
  display: block;
  font-size: 13px;
  font-weight: 600;
  color: #141413;
  line-height: 1.25;
}
.amb-label small {
  display: block;
  font-size: 12px;
  color: #7A7870;
  line-height: 1.25;
}
.amb-slider-wrap {
  position: relative;
  height: 16px;
  display: flex;
  align-items: center;
}
.amb-pct {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: #7A7870;
  text-align: right;
}
.amb-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: #7A7870;
  padding-top: 8px;
  border-top: 1px dashed rgba(20, 20, 19, 0.1);
}
.amb-resume-btn {
  border: 0;
  background: transparent;
  color: #C96442;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

/* 番茄钟 / 专注伴学 */
.pomo-presets {
  display: flex;
  align-items: center;
  gap: 6px;
}
.pomo-preset-btn {
  padding: 4px 10px;
  border-radius: 5px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: #FAF9F5;
  color: #575651;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}
.pomo-preset-btn.active {
  background: #141413;
  border-color: #141413;
  color: #FAF9F5;
}
.pomo-link-toggle {
  margin-left: auto;
  padding: 4px 10px;
  border-radius: 5px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: transparent;
  color: #7A7870;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}
.pomo-link-toggle.on {
  border-color: rgba(201, 100, 66, 0.35);
  background: #FBF2EC;
  color: #B85334;
}
.pomo-dial-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 4px 0;
}
.pomo-dial {
  position: relative;
  width: 112px;
  height: 112px;
  flex-shrink: 0;
}
.pomo-svg {
  width: 100%;
  height: 100%;
  transform: rotate(-90deg);
}
.pomo-track {
  fill: none;
  stroke: rgba(20, 20, 19, 0.09);
  stroke-width: 4.5;
}
.pomo-arc {
  fill: none;
  stroke: #C96442;
  stroke-width: 4.5;
  stroke-linecap: round;
  transition: stroke-dashoffset 0.5s linear, stroke 0.25s ease;
}
.pomo-arc.rest {
  stroke: #2B6B56;
}
.pomo-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
}
.pomo-phase {
  font-size: 12px;
  color: #7A7870;
}
.pomo-clock {
  font-family: var(--ji-font-mono);
  font-size: 24px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  color: #141413;
  letter-spacing: -0.025em;
}
.pomo-side {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.pomo-nudge {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 8px;
  border-radius: 6px;
  background: #F2F0EA;
  font-size: 12.5px;
  color: #141413;
}
.pomo-nudge button {
  width: 24px;
  height: 24px;
  border: 0;
  border-radius: 4px;
  background: #ffffff;
  color: #141413;
  cursor: pointer;
  font-weight: 600;
}
.pomo-nudge button:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}
.pomo-btns {
  display: flex;
  align-items: center;
  gap: 6px;
}
.pomo-start-btn {
  flex: 1;
  height: 34px;
  border: 0;
  border-radius: 6px;
  background: #141413;
  color: #FAF9F5;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease;
}
.pomo-start-btn.running {
  background: #C96442;
}
.pomo-start-btn.rest:not(.running) {
  background: #2B6B56;
}
.pomo-util-btn {
  width: 34px;
  height: 34px;
  padding: 0;
  border: 1px solid rgba(20, 20, 19, 0.14);
  border-radius: 6px;
  background: #FAF9F5;
  color: #575651;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.pomo-skip-btn {
  border: 0;
  background: transparent;
  padding: 0;
  text-align: left;
  font-size: 12px;
  color: #7A7870;
  cursor: pointer;
}
.pomo-skip-btn:hover {
  color: #141413;
}
.pomo-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: #7A7870;
  padding-top: 8px;
  border-top: 1px dashed rgba(20, 20, 19, 0.1);
}
.pomo-foot strong {
  color: #141413;
  font-variant-numeric: tabular-nums;
}

@keyframes jiPulseDot {
  0%, 100% { opacity: 1; transform: scale(1); }
  50% { opacity: 0.45; transform: scale(0.8); }
}

@keyframes jiVinylSpin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}
@keyframes jiEqBounce {
  from { transform: scaleY(0.5); }
  to { transform: scaleY(1.2); }
}

@media (max-width: 640px) {
  .ji-music-dock {
    right: 12px;
    bottom: 12px;
  }
  .music-card {
    width: calc(100vw - 24px);
    max-width: 368px;
  }
}
</style>
