<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { Plus, Upload, Delete, Edit, VideoPlay, VideoPause } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createMusicTrackApi,
  deleteMusicTrackApi,
  getAdminMusicTracksApi,
  updateMusicTrackApi,
  uploadMusicMp3Api
} from '@/api/music'
import type { MusicCategory, MusicTrack } from '@/types/api'

const tracks = ref<MusicTrack[]>([])
const loading = ref(false)
const activeCategory = ref<'ALL' | MusicCategory>('ALL')
const uploadingRowId = ref<number | null>(null)
const dialogOpen = ref(false)
const editingId = ref<number | null>(null)
const dialogUploading = ref(false)
const hiddenFileInput = ref<HTMLInputElement | null>(null)
const batchFileInput = ref<HTMLInputElement | null>(null)
const batchUploading = ref(false)
const targetRowForUpload = ref<MusicTrack | null>(null)

// 极简统一试听播放器（单实例，切换曲目自动暂停上一首）
const previewAudioRef = ref<HTMLAudioElement | null>(null)
const previewTrackId = ref<number | null>(null)
const previewPlaying = ref(false)
const previewTime = ref(0)
const previewDur = ref(0)

function togglePreview(row: MusicTrack) {
  const audio = previewAudioRef.value
  if (!audio || !row.fileUrl) return
  if (previewTrackId.value === row.id) {
    if (audio.paused) {
      audio.play().catch(() => {})
    } else {
      audio.pause()
    }
    return
  }
  previewTrackId.value = row.id
  previewTime.value = 0
  previewDur.value = row.durationSec || 0
  audio.setAttribute('src', row.fileUrl)
  audio.load()
  audio.play().catch(() => {
    ElMessage.warning('音频暂时无法试听，请检查文件状态')
  })
}

function stopPreviewIfMatch(id: number) {
  if (previewTrackId.value === id) {
    previewAudioRef.value?.pause()
    previewTrackId.value = null
    previewPlaying.value = false
    previewTime.value = 0
  }
}

function onPreviewTimeUpdate() {
  const audio = previewAudioRef.value
  if (!audio) return
  previewTime.value = audio.currentTime || 0
  if (Number.isFinite(audio.duration) && audio.duration > 0) {
    previewDur.value = audio.duration
  }
}

function onPreviewSeek(row: MusicTrack, e: Event) {
  const audio = previewAudioRef.value
  if (!audio || previewTrackId.value !== row.id || !previewDur.value) return
  const pct = Number((e.target as HTMLInputElement).value)
  const next = (pct / 100) * previewDur.value
  audio.currentTime = next
  previewTime.value = next
}

function getPreviewPct(row: MusicTrack): number {
  if (previewTrackId.value !== row.id || !previewDur.value) return 0
  return Math.max(0, Math.min(100, (previewTime.value / previewDur.value) * 100))
}

const categoryOptions: Array<{ value: MusicCategory; label: string }> = [
  { value: 'INSTRUMENTAL', label: '温柔纯音' },
  { value: 'GEM', label: '邓紫棋' },
  { value: 'JAY', label: '周杰伦' },
  { value: 'EMO', label: 'Emo 温柔' }
]

const categoryLabelMap: Record<string, string> = {
  INSTRUMENTAL: '温柔纯音',
  GEM: '邓紫棋',
  JAY: '周杰伦',
  EMO: 'Emo 温柔'
}

const form = reactive<{
  title: string
  artist: string
  category: MusicCategory
  fileName: string
  fileUrl: string
  durationSec: number
  sortOrder: number
  enabled: number
}>({
  title: '',
  artist: '',
  category: 'GEM',
  fileName: '',
  fileUrl: '',
  durationSec: 0,
  sortOrder: 50,
  enabled: 1
})

const filteredTracks = computed(() => {
  if (activeCategory.value === 'ALL') return tracks.value
  return tracks.value.filter((t) => t.category === activeCategory.value)
})

const stats = computed(() => {
  const total = tracks.value.length
  const ready = tracks.value.filter((t) => Boolean(t.fileUrl)).length
  const pending = total - ready
  const enabled = tracks.value.filter((t) => t.enabled === 1).length
  return { total, ready, pending, enabled }
})

function notifyPlayerRefresh() {
  window.dispatchEvent(new Event('ji-music-updated'))
}

async function load() {
  loading.value = true
  try {
    tracks.value = await getAdminMusicTracksApi()
  } finally {
    loading.value = false
  }
}

function readAudioDuration(file: File): Promise<number> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(file)
    const audio = new Audio()
    audio.preload = 'metadata'
    audio.onloadedmetadata = () => {
      const sec = Number.isFinite(audio.duration) ? Math.round(audio.duration) : 0
      URL.revokeObjectURL(url)
      resolve(sec)
    }
    audio.onerror = () => {
      URL.revokeObjectURL(url)
      resolve(0)
    }
    audio.src = url
  })
}

function openCreateDialog() {
  editingId.value = null
  Object.assign(form, {
    title: '',
    artist: '',
    category: activeCategory.value === 'ALL' ? 'GEM' : activeCategory.value,
    fileName: '',
    fileUrl: '',
    durationSec: 0,
    sortOrder: 50,
    enabled: 1
  })
  dialogOpen.value = true
}

function openEditDialog(row: MusicTrack) {
  editingId.value = row.id
  Object.assign(form, {
    title: row.title,
    artist: row.artist,
    category: row.category,
    fileName: row.fileName || '',
    fileUrl: row.fileUrl || '',
    durationSec: row.durationSec || 0,
    sortOrder: row.sortOrder ?? 50,
    enabled: row.enabled ?? 1
  })
  dialogOpen.value = true
}

const AUDIO_EXT_RE = /\.(mp3|m4a|wav|ogg|flac|aac)$/i

function isAllowedAudioFile(file: File): boolean {
  return AUDIO_EXT_RE.test(file.name)
}

function stripAudioExt(name: string): string {
  return name.replace(AUDIO_EXT_RE, '').trim()
}

async function handleDialogFileChange(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  if (!isAllowedAudioFile(file)) {
    ElMessage.warning('仅支持上传 MP3 / M4A / WAV / OGG / FLAC / AAC 格式音频')
    input.value = ''
    return
  }
  dialogUploading.value = true
  try {
    const [uploaded, dur] = await Promise.all([uploadMusicMp3Api(file), readAudioDuration(file)])
    form.fileName = uploaded.fileName
    form.fileUrl = uploaded.fileUrl
    form.durationSec = dur
    if (!form.title) {
      const rawName = stripAudioExt(file.name)
      if (rawName.includes('-')) {
        const [partA, ...rest] = rawName.split('-')
        form.artist = form.artist || partA.trim()
        form.title = rest.join('-').trim()
      } else {
        form.title = rawName
      }
    }
    ElMessage.success('音频上传成功，点击保存生效')
  } finally {
    dialogUploading.value = false
    input.value = ''
  }
}

async function saveDialog() {
  if (!form.title.trim()) {
    ElMessage.warning('请输入曲目名称')
    return
  }
  if (editingId.value) {
    await updateMusicTrackApi(editingId.value, { ...form })
    ElMessage.success('曲目已更新')
  } else {
    await createMusicTrackApi({ ...form })
    ElMessage.success('已新增曲目')
  }
  dialogOpen.value = false
  await load()
  notifyPlayerRefresh()
}

function triggerRowUpload(row: MusicTrack) {
  targetRowForUpload.value = row
  hiddenFileInput.value?.click()
}

async function handleRowFileSelected(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  const row = targetRowForUpload.value
  input.value = ''
  if (!file || !row) return
  if (!isAllowedAudioFile(file)) {
    ElMessage.warning('仅支持上传 MP3 / M4A / WAV / OGG / FLAC / AAC 格式音频')
    return
  }
  uploadingRowId.value = row.id
  try {
    const [uploaded, dur] = await Promise.all([uploadMusicMp3Api(file), readAudioDuration(file)])
    await updateMusicTrackApi(row.id, {
      fileName: uploaded.fileName,
      fileUrl: uploaded.fileUrl,
      durationSec: dur || row.durationSec || 0,
      enabled: 1
    })
    ElMessage.success(`《${row.title}》已绑定新音频`)
    await load()
    notifyPlayerRefresh()
  } finally {
    uploadingRowId.value = null
    targetRowForUpload.value = null
  }
}

async function handleBatchUpload(e: Event) {
  const input = e.target as HTMLInputElement
  const files = Array.from(input.files || []).filter(isAllowedAudioFile)
  input.value = ''
  if (!files.length) {
    ElMessage.warning('请选择至少一个 MP3 / M4A / WAV / OGG / FLAC / AAC 文件')
    return
  }
  batchUploading.value = true
  let matched = 0
  let created = 0
  try {
    for (const file of files) {
      const [uploaded, dur] = await Promise.all([uploadMusicMp3Api(file), readAudioDuration(file)])
      const raw = stripAudioExt(file.name)
      const cleanRaw = raw.replace(/\s+/g, '').toLowerCase()
      const hit = tracks.value.find((t) => {
        const key = t.title.replace(/\s+/g, '').toLowerCase()
        return key && cleanRaw.includes(key)
      })
      if (hit) {
        await updateMusicTrackApi(hit.id, {
          fileName: uploaded.fileName,
          fileUrl: uploaded.fileUrl,
          durationSec: dur || hit.durationSec || 0,
          enabled: 1
        })
        matched++
      } else {
        let artist = '自定义音频'
        let title = raw
        if (raw.includes('-')) {
          const [a, ...rest] = raw.split('-')
          artist = a.trim() || artist
          title = rest.join('-').trim() || raw
        }
        await createMusicTrackApi({
          title,
          artist,
          category: activeCategory.value === 'ALL' ? 'EMO' : activeCategory.value,
          fileName: uploaded.fileName,
          fileUrl: uploaded.fileUrl,
          durationSec: dur,
          sortOrder: 80,
          enabled: 1
        })
        created++
      }
    }
    ElMessage.success(`批量上传完成：自动匹配 ${matched} 首，新增 ${created} 首`)
    await load()
    notifyPlayerRefresh()
  } finally {
    batchUploading.value = false
  }
}

async function toggleEnabled(row: MusicTrack, val: boolean | string | number) {
  const next = val ? 1 : 0
  await updateMusicTrackApi(row.id, { enabled: next })
  row.enabled = next
  ElMessage.success(next ? '已启用该曲目' : '已停用该曲目')
  notifyPlayerRefresh()
}

async function removeTrack(row: MusicTrack) {
  await ElMessageBox.confirm(`确认删除《${row.title}》吗？`, '删除曲目', { type: 'warning' })
  stopPreviewIfMatch(row.id)
  await deleteMusicTrackApi(row.id)
  ElMessage.success('已删除曲目')
  await load()
  notifyPlayerRefresh()
}

function fmtDur(sec: number) {
  if (!sec) return '00:00'
  const m = Math.floor(sec / 60)
  const s = Math.floor(sec % 60)
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

onMounted(load)
onUnmounted(() => {
  previewAudioRef.value?.pause()
})
</script>

<template>
  <div class="admin-music-page">
    <div class="am-head">
      <div>
        <h2>背景音乐管理</h2>
        <p>内置 3 首原创免版权温柔纯音，并预置邓紫棋 / 周杰伦 / Emo 温柔各 5 首经典槽位；支持上传本地 MP3 / M4A / WAV / OGG / FLAC / AAC（单文件 ≤ 15MB，自动识别真实格式），保存后前台播放器实时同步。</p>
      </div>
      <div class="am-head-btns">
        <el-button :icon="Upload" :loading="batchUploading" @click="batchFileInput?.click()">
          批量上传自动匹配
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreateDialog">新增曲目 / 上传 MP3</el-button>
      </div>
    </div>

    <div class="am-kpis">
      <div class="am-kpi"><span>全部曲目</span><strong>{{ stats.total }}</strong></div>
      <div class="am-kpi"><span>已就绪可播放</span><strong class="ok">{{ stats.ready }}</strong></div>
      <div class="am-kpi"><span>待上传 MP3</span><strong class="warn">{{ stats.pending }}</strong></div>
      <div class="am-kpi"><span>前台启用中</span><strong>{{ stats.enabled }}</strong></div>
    </div>

    <div class="am-table-card">
      <div class="am-toolbar">
        <button
          v-for="tab in [{ key: 'ALL', label: '全部' }, ...categoryOptions.map((c) => ({ key: c.value, label: c.label }))]"
          :key="tab.key"
          type="button"
          class="am-tab"
          :class="{ active: activeCategory === tab.key }"
          @click="activeCategory = tab.key as any"
        >
          {{ tab.label }}
        </button>
      </div>

      <el-table v-loading="loading" :data="filteredTracks" stripe>
        <el-table-column prop="sortOrder" label="排序" width="72" align="center" />
        <el-table-column label="曲目 / 歌手" min-width="200">
          <template #default="{ row }">
            <div class="am-title-cell">
              <strong>{{ row.title }}</strong>
              <small>{{ row.artist }}</small>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="分类" width="110">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ categoryLabelMap[row.category] || row.category }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="音频状态 / 试听" min-width="250">
          <template #default="{ row }">
            <div v-if="row.fileUrl" class="am-player" :class="{ active: previewTrackId === row.id }">
              <button
                type="button"
                class="amp-btn"
                :class="{ playing: previewTrackId === row.id && previewPlaying }"
                :aria-label="previewTrackId === row.id && previewPlaying ? '暂停' : '试听'"
                @click="togglePreview(row)"
              >
                <el-icon>
                  <VideoPause v-if="previewTrackId === row.id && previewPlaying" />
                  <VideoPlay v-else />
                </el-icon>
              </button>
              <div class="amp-bar-wrap">
                <input
                  type="range"
                  min="0"
                  max="100"
                  step="0.5"
                  :value="getPreviewPct(row)"
                  :disabled="previewTrackId !== row.id"
                  class="amp-range"
                  aria-label="试听进度"
                  @input="onPreviewSeek(row, $event)"
                />
                <i class="amp-fill" :style="{ width: `${getPreviewPct(row)}%` }" />
              </div>
              <span class="amp-time">
                <template v-if="previewTrackId === row.id">
                  {{ fmtDur(previewTime) }} / {{ fmtDur(previewDur || row.durationSec) }}
                </template>
                <template v-else>
                  {{ fmtDur(row.durationSec) }}
                </template>
              </span>
            </div>
            <span v-else class="am-pending-pill">待上传音频</span>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="84" align="center">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled === 1" size="small" @change="(val: any) => toggleEnabled(row, val)" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" align="right">
          <template #default="{ row }">
            <el-button
              size="small"
              type="primary"
              plain
              :icon="Upload"
              :loading="uploadingRowId === row.id"
              @click="triggerRowUpload(row)"
            >
              {{ row.fileUrl ? '替换' : '上传音频' }}
            </el-button>
            <el-button size="small" :icon="Edit" text @click="openEditDialog(row)" />
            <el-button size="small" :icon="Delete" text type="danger" @click="removeTrack(row)" />
          </template>
        </el-table-column>
      </el-table>
    </div>

    <audio
      ref="previewAudioRef"
      preload="metadata"
      @play="previewPlaying = true"
      @pause="previewPlaying = false"
      @ended="previewPlaying = false; previewTime = 0"
      @timeupdate="onPreviewTimeUpdate"
      @loadedmetadata="onPreviewTimeUpdate"
    />

    <input
      ref="batchFileInput"
      type="file"
      accept=".mp3,.m4a,.wav,.ogg,.flac,.aac,audio/*"
      multiple
      style="display: none"
      @change="handleBatchUpload"
    />

    <input
      ref="hiddenFileInput"
      type="file"
      accept=".mp3,.m4a,.wav,.ogg,.flac,.aac,audio/*"
      style="display: none"
      @change="handleRowFileSelected"
    />

    <el-dialog v-model="dialogOpen" :title="editingId ? '编辑曲目' : '新增曲目并上传音频'" width="520px">
      <el-form label-width="92px">
        <el-form-item label="音频文件">
          <div class="dlg-upload-row">
            <input type="file" accept=".mp3,.m4a,.wav,.ogg,.flac,.aac,audio/*" :disabled="dialogUploading" @change="handleDialogFileChange" />
            <small v-if="dialogUploading">正在上传校验...</small>
            <small v-else-if="form.fileUrl" class="ok">已绑定：{{ form.fileName || form.fileUrl }}（{{ fmtDur(form.durationSec) }}）</small>
            <small v-else>支持 MP3 / M4A / WAV / OGG / FLAC / AAC（最大 15MB，自动识别伪后缀 .mp3）</small>
          </div>
        </el-form-item>
        <el-form-item label="曲目名称" required>
          <el-input v-model="form.title" placeholder="例如：泡沫 / 晴天" />
        </el-form-item>
        <el-form-item label="歌手">
          <el-input v-model="form.artist" placeholder="例如：G.E.M. 邓紫棋 / 周杰伦" />
        </el-form-item>
        <el-form-item label="所属分类">
          <el-select v-model="form.category" style="width: 100%">
            <el-option v-for="c in categoryOptions" :key="c.value" :label="c.label" :value="c.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序权重">
          <el-input-number v-model="form.sortOrder" :min="1" :max="999" />
        </el-form-item>
        <el-form-item label="是否启用">
          <el-switch :model-value="form.enabled === 1" @change="(v: any) => (form.enabled = v ? 1 : 0)" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="dialogUploading" @click="saveDialog">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-music-page { display: flex; flex-direction: column; gap: 20px; }
.am-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ji-border);
}
.am-head-btns { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.am-head h2 {
  margin: 0 0 6px;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.am-head p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); max-width: 760px; line-height: 1.6; }

.am-kpis { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; }
.am-kpi {
  padding: 20px 22px; border-radius: 10px; background: var(--ji-surface); border: 1px solid var(--ji-border);
  display: flex; flex-direction: column; gap: 6px;
}
.am-kpi span { font-size: 13px; color: var(--ji-text-secondary); }
.am-kpi strong { font-size: 34px; line-height: 1.08; font-weight: 700; letter-spacing: -0.02em; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.am-kpi strong.ok { color: #2B6B56; }
.am-kpi strong.warn { color: var(--ji-accent); }

.am-table-card {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 0 24px 20px;
}
.am-toolbar {
  display: flex;
  gap: 24px;
  flex-wrap: wrap;
  border-bottom: 1px solid var(--ji-border);
  margin-bottom: 14px;
}
.am-tab {
  position: relative;
  padding: 14px 2px;
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: color 0.14s ease;
}
.am-tab:hover { color: var(--ji-ink); }
.am-tab.active { color: var(--ji-ink); font-weight: 600; }
.am-tab.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  background: var(--ji-ink);
}

.am-title-cell { display: flex; flex-direction: column; gap: 3px; }
.am-title-cell strong { font-size: 14px; color: var(--ji-ink); }
.am-title-cell small { font-size: 12.5px; color: var(--ji-text-tertiary); }
.am-player {
  display: flex;
  align-items: center;
  gap: 10px;
  max-width: 280px;
  padding: 5px 10px 5px 5px;
  border-radius: 6px;
  background: transparent;
  transition: background-color 0.16s ease;
}
.am-player:hover,
.am-player.active {
  background: var(--ji-surface-soft);
}
.amp-btn {
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: var(--ji-ink);
  color: var(--ji-bg);
  font-size: 14px;
  cursor: pointer;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.15s ease;
}
.amp-btn:hover {
  background: var(--ji-accent);
}
.amp-btn.playing {
  background: var(--ji-accent);
}
.amp-bar-wrap {
  position: relative;
  flex: 1;
  min-width: 72px;
  height: 16px;
  display: flex;
  align-items: center;
}
.amp-range {
  position: relative;
  z-index: 2;
  width: 100%;
  height: 4px;
  margin: 0;
  padding: 0;
  appearance: none;
  background: rgba(20, 20, 19, 0.12);
  border-radius: 2px;
  outline: none;
  cursor: pointer;
}
.amp-range:disabled {
  cursor: default;
}
.amp-range::-webkit-slider-thumb {
  appearance: none;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--ji-accent);
  border: 1.5px solid #ffffff;
  box-shadow: 0 1px 3px rgba(20, 20, 19, 0.25);
}
.amp-range:disabled::-webkit-slider-thumb {
  opacity: 0;
}
.amp-fill {
  position: absolute;
  left: 0;
  top: 50%;
  height: 4px;
  transform: translateY(-50%);
  border-radius: 2px;
  background: var(--ji-accent);
  pointer-events: none;
  z-index: 1;
}
.amp-time {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
  flex-shrink: 0;
}
.am-pending-pill {
  font-size: 12px; font-weight: 600; padding: 3px 9px; border-radius: 4px;
  background: #FBF2EC; color: #B85334; border: 1px solid rgba(201, 100, 66, 0.24);
}
.dlg-upload-row { display: flex; flex-direction: column; gap: 6px; }
.dlg-upload-row small { font-size: 12.5px; color: var(--ji-text-tertiary); }
.dlg-upload-row small.ok { color: #2B6B56; font-weight: 500; }
@media (max-width: 780px) { .am-kpis { grid-template-columns: repeat(2, 1fr); } }
</style>
