<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  VideoPlay,
  VideoPause,
  ArrowLeft,
  ArrowRight,
  Close,
  List,
  Headset,
  RefreshRight
} from '@element-plus/icons-vue'
import { getPublicMusicTracksApi } from '@/api/music'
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

function openPlayer() {
  showPlaylist.value = false
  activeTab.value = 'music'
  expanded.value = true
}

function handleOutsideClick(e: MouseEvent) {
  if (!expanded.value) return
  const target = e.target as Node | null
  if (dockRef.value && target && !dockRef.value.contains(target)) {
    expanded.value = false
    showPlaylist.value = false
  }
}

function handleEscKey(e: KeyboardEvent) {
  if (e.key === 'Escape' && expanded.value) {
    expanded.value = false
    showPlaylist.value = false
  }
}

onMounted(() => {
  fetchTracks()
  applyAudioVolume()
  window.addEventListener('ji-music-updated', fetchTracks)
  document.addEventListener('pointerdown', handleOutsideClick)
  document.addEventListener('keydown', handleEscKey)
})

onUnmounted(() => {
  pausePomodoro()
  ambientEngine.destroy()
  window.removeEventListener('ji-music-updated', fetchTracks)
  document.removeEventListener('pointerdown', handleOutsideClick)
  document.removeEventListener('keydown', handleEscKey)
})
</script>

<template>
  <div ref="dockRef" class="ji-music-dock">
    <audio
      ref="audioRef"
      preload="metadata"
      @play="isPlaying = true"
      @pause="isPlaying = false"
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
          @click="expanded = true; activeTab = 'focus'; showPlaylist = false"
        >
          <i class="fpp-dot" />
          <span>{{ pomoClockText }}</span>
        </button>
        <button
          type="button"
          class="music-fab"
          :class="{ playing: isPlaying || isAmbientAudible }"
          :title="currentTrack ? `${isPlaying ? '正在播放' : '点击展开播放器'}：${currentTrack.title} - ${currentTrack.artist}` : '背景音乐'"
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

      <!-- 展开态：暖纸极简悬浮音乐 / 白噪音 / 番茄钟卡片 -->
      <div v-else key="card" class="music-card" role="region" aria-label="背景音乐播放器">
      <div class="mc-top">
        <div class="mc-cover-wrap" :class="{ playing: isPlaying || isAmbientAudible }">
          <div class="mc-cover" :class="{ spinning: isPlaying || isAmbientAudible }">
            <span class="mc-cover-grooves" />
            <span class="mc-cover-ring" />
            <span class="mc-cover-core">
              <i class="mc-core-hole" />
            </span>
          </div>
          <span class="mc-tonearm" aria-hidden="true" />
        </div>

        <div class="mc-meta">
          <div class="mc-title-row">
            <strong :title="currentTrack?.title">{{ currentTrack?.title || '暂无曲目' }}</strong>
            <span v-if="currentTrack" class="mc-cat-tag">{{ categoryNames[currentTrack.category] || '纯音' }}</span>
          </div>
          <small>
            {{ currentTrack?.artist || '请在后台上传 MP3' }}
            <template v-if="isAmbientAudible && activeAmbientCount"> · 混音 {{ activeAmbientCount }}</template>
          </small>
        </div>

        <div class="mc-win-btns">
          <button
            v-if="activeTab === 'music'"
            type="button"
            class="mc-icon-btn"
            :class="{ active: showPlaylist }"
            title="歌单"
            @click="showPlaylist = !showPlaylist"
          >
            <el-icon><List /></el-icon>
          </button>
          <button
            type="button"
            class="mc-icon-btn"
            title="收起"
            @click="expanded = false; showPlaylist = false"
          >
            <el-icon><Close /></el-icon>
          </button>
        </div>
      </div>

      <!-- 轻量底线 tab：音乐 / 白噪音 / 专注 -->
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

      <Transition name="ji-list-fade" mode="out-in">
        <!-- TAB 1: 音乐 -->
        <div v-if="activeTab === 'music'" key="tab-music" class="mc-tab-pane">
          <!-- 进度拖动条 -->
          <div class="mc-progress">
            <span class="mc-time">{{ fmtTime(currentTime) }}</span>
            <div class="mc-range-wrap">
              <input
                type="range"
                min="0"
                max="100"
                step="0.5"
                :value="progressPct"
                class="mc-range"
                aria-label="播放进度"
                @input="onSeekInput"
              />
              <i class="mc-range-fill" :style="{ width: `${progressPct}%` }" />
            </div>
            <span class="mc-time">{{ fmtTime(duration || currentTrack?.durationSec || 0) }}</span>
          </div>

          <!-- 播放控制 + 音量调节 -->
          <div class="mc-controls">
            <button type="button" class="mc-mode-btn" :title="`当前模式：${modeLabel}（点击切换）`" @click="cyclePlayMode">
              {{ playMode === 'single' ? '单曲' : (playMode === 'shuffle' ? '随机' : '顺序') }}
            </button>

            <div class="mc-transport">
              <button type="button" class="mc-nav-btn" aria-label="上一首" @click="stepTrack(-1)">
                <el-icon><ArrowLeft /></el-icon>
              </button>
              <button
                type="button"
                class="mc-play-btn"
                :class="{ playing: isPlaying }"
                :aria-label="isPlaying ? '暂停' : '播放'"
                @click="togglePlay"
              >
                <el-icon><VideoPause v-if="isPlaying" /><VideoPlay v-else /></el-icon>
              </button>
              <button type="button" class="mc-nav-btn" aria-label="下一首" @click="stepTrack(1)">
                <el-icon><ArrowRight /></el-icon>
              </button>
            </div>

            <div class="mc-vol">
              <button type="button" class="mc-vol-btn" :title="muted || volume === 0 ? '取消静音' : '静音'" @click="toggleMute">
                <el-icon><Headset /></el-icon>
                <span v-if="muted || volume === 0" class="vol-slash" />
              </button>
              <input
                type="range"
                min="0"
                max="1"
                step="0.02"
                :value="muted ? 0 : volume"
                class="mc-vol-slider"
                aria-label="音量"
                @input="onVolumeInput"
              />
            </div>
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
                      <template v-else-if="t.fileUrl">▶</template>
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
              <div class="amb-slider-wrap">
                <input
                  type="range"
                  min="0"
                  max="1"
                  step="0.02"
                  :value="ambientVols[ch.id]"
                  class="mc-range"
                  :aria-label="`${ch.label}音量`"
                  @input="onAmbientInput(ch.id, $event)"
                />
                <i class="mc-range-fill" :style="{ width: `${Math.round(ambientVols[ch.id] * 100)}%` }" />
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
  display: flex;
  flex-direction: column;
  align-items: flex-end;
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

/* 展开态：暖纸极简卡片 */
.music-card {
  width: 368px;
  border-radius: 12px;
  background: rgba(252, 251, 248, 0.97);
  backdrop-filter: blur(18px);
  -webkit-backdrop-filter: blur(18px);
  border: 1px solid rgba(20, 20, 19, 0.14);
  box-shadow: 0 22px 52px -18px rgba(20, 20, 19, 0.28), 0 2px 8px rgba(20, 20, 19, 0.06);
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.mc-top {
  display: flex;
  align-items: center;
  gap: 12px;
}
.mc-cover-wrap {
  position: relative;
  width: 48px;
  height: 48px;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.mc-cover {
  position: relative;
  width: 46px;
  height: 46px;
  border-radius: 50%;
  background:
    conic-gradient(
      from 20deg,
      #141413 0deg 50deg,
      rgba(250, 249, 245, 0.28) 74deg 92deg,
      #141413 116deg 230deg,
      rgba(250, 249, 245, 0.2) 254deg 272deg,
      #141413 296deg 360deg
    );
  box-shadow: inset 0 0 0 1px rgba(250, 249, 245, 0.14), 0 4px 10px -4px rgba(20, 20, 19, 0.45);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  animation: jiVinylSpin 4.8s linear infinite;
  animation-play-state: paused;
}
.mc-cover.spinning {
  animation-play-state: running;
}
.mc-cover-grooves {
  position: absolute;
  inset: 4px;
  border-radius: 50%;
  border: 1px solid rgba(250, 249, 245, 0.14);
}
.mc-cover-ring {
  position: absolute;
  inset: 8px;
  border-radius: 50%;
  border: 1.5px solid transparent;
  border-top-color: rgba(250, 249, 245, 0.65);
  border-right-color: rgba(230, 157, 122, 0.6);
}
.mc-cover-core {
  position: relative;
  width: 15px;
  height: 15px;
  border-radius: 50%;
  background: #c96442;
  border: 2px solid #faf9f5;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.mc-cover-core::before {
  content: '';
  position: absolute;
  top: 1.5px;
  left: 4.5px;
  width: 2.5px;
  height: 2.5px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.85);
}
.mc-core-hole {
  width: 3.5px;
  height: 3.5px;
  border-radius: 50%;
  background: #141413;
}
.mc-tonearm {
  position: absolute;
  top: -2px;
  right: -3px;
  width: 16px;
  height: 22px;
  pointer-events: none;
  transform-origin: 12px 4px;
  transform: rotate(-24deg);
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1);
}
.mc-cover-wrap.playing .mc-tonearm {
  transform: rotate(2deg);
}
.mc-tonearm::before {
  content: '';
  position: absolute;
  top: 1px;
  right: 1px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #faf9f5;
  border: 1.5px solid #141413;
}
.mc-tonearm::after {
  content: '';
  position: absolute;
  top: 6px;
  right: 3px;
  width: 2px;
  height: 14px;
  border-radius: 1px;
  background: linear-gradient(180deg, #575651 0%, #c96442 100%);
  transform: rotate(20deg);
  transform-origin: top center;
}
.mc-meta {
  flex: 1;
  min-width: 0;
}
.mc-title-row {
  display: flex;
  align-items: center;
  gap: 7px;
}
.mc-title-row strong {
  font-size: 14.5px;
  font-weight: 700;
  color: #141413;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mc-cat-tag {
  flex-shrink: 0;
  font-size: 12px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 4px;
  background: #FBF2EC;
  color: #B85334;
}
.mc-meta small {
  display: block;
  margin-top: 3px;
  font-size: 12px;
  color: #7A7870;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mc-win-btns {
  display: flex;
  gap: 4px;
  flex-shrink: 0;
}
.mc-icon-btn {
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #7A7870;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.mc-icon-btn:hover,
.mc-icon-btn.active {
  background: #F2F0EA;
  color: #141413;
}

/* 进度条 */
.mc-progress {
  display: flex;
  align-items: center;
  gap: 10px;
}
.mc-time {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: #7A7870;
  width: 38px;
  text-align: center;
  flex-shrink: 0;
}
.mc-range-wrap {
  position: relative;
  flex: 1;
  height: 16px;
  display: flex;
  align-items: center;
}
.mc-range {
  position: relative;
  z-index: 2;
  width: 100%;
  height: 3px;
  margin: 0;
  padding: 0;
  appearance: none;
  background: rgba(20, 20, 19, 0.12);
  border-radius: 2px;
  outline: none;
  cursor: pointer;
}
.mc-range::-webkit-slider-thumb {
  appearance: none;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #c96442;
  border: 1.5px solid #ffffff;
  box-shadow: 0 1px 4px rgba(20, 20, 19, 0.3);
}
.mc-range-fill {
  position: absolute;
  left: 0;
  top: 50%;
  height: 3px;
  transform: translateY(-50%);
  border-radius: 2px;
  background: #c96442;
  pointer-events: none;
  z-index: 1;
}

/* 控制栏 */
.mc-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.mc-mode-btn {
  padding: 4px 9px;
  border: 1px solid rgba(20, 20, 19, 0.14);
  border-radius: 5px;
  background: #FAF9F5;
  color: #575651;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}
.mc-mode-btn:hover {
  border-color: #141413;
  color: #141413;
}
.mc-transport {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.mc-nav-btn {
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #3D3D3A;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.mc-nav-btn:hover {
  background: #F2F0EA;
  color: #141413;
}
.mc-play-btn {
  width: 38px;
  height: 38px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: #141413;
  color: #FAF9F5;
  font-size: 17px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.15s ease, transform 0.15s ease;
}
.mc-play-btn.playing {
  background: #C96442;
}
.mc-play-btn:hover {
  transform: scale(1.05);
}
.mc-vol {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.mc-vol-btn {
  position: relative;
  width: 26px;
  height: 26px;
  padding: 0;
  border: 0;
  background: transparent;
  color: #575651;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.vol-slash {
  position: absolute;
  width: 15px;
  height: 1.5px;
  background: #C96442;
  transform: rotate(-45deg);
}
.mc-vol-slider {
  width: 64px;
  height: 3px;
  appearance: none;
  border-radius: 2px;
  background: rgba(20, 20, 19, 0.14);
  cursor: pointer;
  outline: none;
}
.mc-vol-slider::-webkit-slider-thumb {
  appearance: none;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #141413;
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

/* 轻量底线 tab */
.mc-tabs {
  display: flex;
  align-items: center;
  gap: 18px;
  border-bottom: 1px solid rgba(20, 20, 19, 0.08);
  padding: 0 2px;
}
.mc-tab {
  position: relative;
  border: 0;
  background: transparent;
  padding: 5px 0 9px;
  font-size: 13px;
  font-weight: 500;
  color: #7A7870;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  transition: color 0.15s ease;
}
.mc-tab:hover {
  color: #141413;
}
.mc-tab.active {
  color: #141413;
  font-weight: 600;
}
.mc-tab.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  background: #141413;
}
.mc-tab-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #C96442;
}
.mc-tab-clock {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: #C96442;
}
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
  transition: all 0.14s ease;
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
