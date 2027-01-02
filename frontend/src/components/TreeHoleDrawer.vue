<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { RefreshRight, Close, Delete, EditPen } from '@element-plus/icons-vue'
import {
  adminDeleteTreeHoleNoteApi,
  createTreeHoleNoteApi,
  getDailyQuoteApi,
  listTreeHoleNotesApi,
  reactTreeHoleNoteApi
} from '@/api/treeHole'
import { useAuthStore } from '@/stores/auth'
import type { DailyQuote, TreeHoleMood, TreeHoleNote } from '@/types/api'
import { ElMessage, ElMessageBox } from 'element-plus'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const authStore = useAuthStore()
const router = useRouter()

function toggleComposer() {
  if (!authStore.isAuthenticated) {
    ElMessage.info('请先登录后投递树洞便签（展示仍支持匿名昵称）')
    emit('update:modelValue', false)
    router.push({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
    return
  }
  showComposer.value = !showComposer.value
}

const moods: Array<'ALL' | TreeHoleMood> = ['ALL', '暖心', '迷茫', '疲惫', '开心', '晚安']
const composerMoods: TreeHoleMood[] = ['暖心', '迷茫', '疲惫', '开心', '晚安']
const paperColors = [
  { hex: '#fffdf8', label: '宣纸白' },
  { hex: '#fdf3ed', label: '暖陶粉' },
  { hex: '#eef5f3', label: '薄荷雾' },
  { hex: '#f3f1fa', label: '晚霞紫' }
]

const fallbackQuotes: DailyQuote[] = [
  { date: '', text: '慢慢来，诚实的努力不会因为晚一点被看见就失去重量。', author: '职析日签', tag: '温柔' },
  { date: '', text: '今天已经很辛苦了，剩下的焦虑，不妨留给明天的太阳和早饭。', author: '晚风笔记', tag: '晚安' },
  { date: '', text: '没有哪一条路是白走的，你停下来喘口气的时刻也在蓄力。', author: '纸页微光', tag: '陪伴' },
  { date: '', text: '允许自己偶尔不想上进，只想听雨、喝热饮、早点睡。', author: '匿名书店', tag: '治愈' },
  { date: '', text: '别用别人的第 50 页，来嘲笑自己刚刚翻开的第 1 页。', author: '旧书摊', tag: '成长' }
]

const quote = ref<DailyQuote>({
  date: new Date().toISOString().slice(0, 10),
  text: fallbackQuotes[0].text,
  author: fallbackQuotes[0].author,
  tag: fallbackQuotes[0].tag
})
const quoteKey = ref(0)
const quoteLoading = ref(false)

const notes = ref<TreeHoleNote[]>([])
const loading = ref(false)
const offlineNotice = ref(false)
const activeMood = ref<'ALL' | TreeHoleMood>('ALL')

const showComposer = ref(false)
const draftContent = ref('')
const draftMood = ref<TreeHoleMood>('暖心')
const draftColor = ref('#fffdf8')
const draftNickname = ref('')
const submitting = ref(false)

const REACTED_KEY = 'ji_treehole_reacted'
function loadReacted(): Set<string> {
  try {
    const raw = localStorage.getItem(REACTED_KEY)
    return new Set(raw ? (JSON.parse(raw) as string[]) : [])
  } catch {
    return new Set()
  }
}
const reactedSet = ref<Set<string>>(loadReacted())
function saveReacted() {
  localStorage.setItem(REACTED_KEY, JSON.stringify([...reactedSet.value]))
}
function hasReacted(id: number, type: 'hug' | 'empathy') {
  return reactedSet.value.has(`${id}:${type}`)
}

const todayLabel = computed(() => {
  const d = new Date()
  const week = ['日', '一', '二', '三', '四', '五', '六'][d.getDay()]
  return `${d.getMonth() + 1} 月 ${d.getDate()} 日 · 周${week}`
})

function formatRelative(iso: string): string {
  if (!iso) return '刚刚'
  const t = new Date(iso.replace(' ', 'T')).getTime()
  if (!Number.isFinite(t)) return iso.slice(5, 16)
  const diff = Math.max(0, Date.now() - t)
  const min = Math.floor(diff / 60000)
  if (min < 1) return '刚刚'
  if (min < 60) return `${min} 分钟前`
  const hr = Math.floor(min / 60)
  if (hr < 24) return `${hr} 小时前`
  const day = Math.floor(hr / 24)
  if (day < 7) return `${day} 天前`
  return iso.slice(5, 10)
}

function tiltClass(id: number): string {
  const mod = id % 4
  if (mod === 1) return 'tilt-l'
  if (mod === 2) return 'tilt-r'
  return ''
}

async function fetchQuote(random = false) {
  quoteLoading.value = true
  try {
    const res = await getDailyQuoteApi(random)
    quote.value = res
    quoteKey.value += 1
  } catch {
    const idx = random
      ? Math.floor(Math.random() * fallbackQuotes.length)
      : new Date().getDate() % fallbackQuotes.length
    quote.value = { ...fallbackQuotes[idx], date: new Date().toISOString().slice(0, 10) }
    quoteKey.value += 1
  } finally {
    quoteLoading.value = false
  }
}

async function fetchNotes() {
  loading.value = true
  offlineNotice.value = false
  try {
    const moodParam = activeMood.value === 'ALL' ? '' : activeMood.value
    const res = await listTreeHoleNotesApi(moodParam, 1, 24)
    notes.value = res.records || []
  } catch {
    offlineNotice.value = true
    notes.value = []
  } finally {
    loading.value = false
  }
}

function selectMood(m: 'ALL' | TreeHoleMood) {
  activeMood.value = m
  fetchNotes()
}

async function submitNote() {
  const text = draftContent.value.trim()
  if (!text) {
    ElMessage.warning('先写下一句话再投进树洞吧')
    return
  }
  submitting.value = true
  try {
    const created = await createTreeHoleNoteApi({
      content: text,
      mood: draftMood.value,
      paperColor: draftColor.value,
      nickname: draftNickname.value.trim() || undefined
    })
    notes.value = [created, ...notes.value]
    draftContent.value = ''
    showComposer.value = false
    activeMood.value = 'ALL'
    ElMessage.success('纸条已悄悄贴上树洞墙')
  } catch {
    // 拦截器已提示错误
  } finally {
    submitting.value = false
  }
}

async function onReact(note: TreeHoleNote, type: 'hug' | 'empathy') {
  const key = `${note.id}:${type}`
  if (reactedSet.value.has(key)) {
    ElMessage.info(type === 'hug' ? '已经给过一个抱抱啦' : '已经点过同感啦')
    return
  }
  try {
    const updated = await reactTreeHoleNoteApi(note.id, type)
    note.hugCount = updated.hugCount
    note.empathyCount = updated.empathyCount
    const next = new Set(reactedSet.value)
    next.add(key)
    reactedSet.value = next
    saveReacted()
  } catch {
    // ignore
  }
}

async function removeNote(note: TreeHoleNote) {
  try {
    await ElMessageBox.confirm('确认移除这条树洞便签吗？', '移除便签', {
      type: 'warning',
      confirmButtonText: '移除',
      cancelButtonText: '取消'
    })
    await adminDeleteTreeHoleNoteApi(note.id)
    notes.value = notes.value.filter((n) => n.id !== note.id)
    ElMessage.success('已移除')
  } catch {
    // 取消或报错
  }
}

function close() {
  emit('update:modelValue', false)
}

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      fetchQuote(false)
      fetchNotes()
    }
  }
)
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    direction="rtl"
    :size="540"
    :show-close="false"
    class="ji-treehole-drawer"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
  >
    <div class="th-shell">
      <!-- 顶部标题栏 -->
      <div class="th-head">
        <div>
          <h2>每日一句 · 深夜树洞</h2>
          <p>留一张匿名小纸条，或给路过的人一个抱抱</p>
        </div>
        <button type="button" class="th-close" aria-label="关闭" @click="close">
          <el-icon><Close /></el-icon>
        </button>
      </div>

      <!-- 每日一句翻页纸卡 -->
      <section class="quote-card" aria-label="每日一句">
        <div class="qc-top">
          <span class="qc-date">{{ todayLabel }}</span>
          <span class="qc-tag">{{ quote.tag }}</span>
        </div>
        <Transition name="qc-flip" mode="out-in">
          <blockquote :key="quoteKey" class="qc-text">
            “{{ quote.text }}”
          </blockquote>
        </Transition>
        <div class="qc-foot">
          <span class="qc-author">— {{ quote.author }}</span>
          <button
            type="button"
            class="qc-refresh"
            :class="{ loading: quoteLoading }"
            @click="fetchQuote(true)"
          >
            <el-icon><RefreshRight /></el-icon>
            <span>换一句</span>
          </button>
        </div>
      </section>

      <!-- 筛选条与写便签开关 -->
      <div class="th-toolbar">
        <div class="th-moods">
          <button
            v-for="m in moods"
            :key="m"
            type="button"
            class="th-mood-btn"
            :class="{ active: activeMood === m }"
            @click="selectMood(m)"
          >
            {{ m === 'ALL' ? '全部' : m }}
          </button>
        </div>
        <button
          type="button"
          class="th-write-btn"
          @click="toggleComposer"
        >
          <el-icon><EditPen /></el-icon>
          <span>{{ showComposer ? '收起' : '写一张' }}</span>
        </button>
      </div>

      <!-- 写便签面板 -->
      <Transition name="th-comp-slide">
        <div v-if="showComposer" class="th-composer" :style="{ background: draftColor }">
          <textarea
            v-model="draftContent"
            maxlength="240"
            rows="3"
            placeholder="写下今天的一点小情绪、碎碎念，或送给陌生人的一句晚安…"
          />
          <div class="tc-row">
            <div class="tc-moods">
              <button
                v-for="m in composerMoods"
                :key="m"
                type="button"
                class="tc-chip"
                :class="{ active: draftMood === m }"
                @click="draftMood = m"
              >
                {{ m }}
              </button>
            </div>
            <div class="tc-colors">
              <button
                v-for="c in paperColors"
                :key="c.hex"
                type="button"
                class="tc-dot"
                :class="{ active: draftColor === c.hex }"
                :style="{ background: c.hex }"
                :title="c.label"
                @click="draftColor = c.hex"
              />
            </div>
          </div>
          <div class="tc-foot">
            <input
              v-model="draftNickname"
              type="text"
              maxlength="20"
              class="tc-nick"
              placeholder="署名（留空随机匿名）"
            />
            <span class="tc-count">{{ draftContent.length }}/240</span>
            <button type="button" class="tc-submit" :disabled="submitting" @click="submitNote">
              {{ submitting ? '投递中…' : '贴上墙' }}
            </button>
          </div>
        </div>
      </Transition>

      <!-- 便签墙列表 -->
      <div class="th-body">
        <div v-if="offlineNotice" class="th-empty">
          深夜树洞后端尚未启动（请在 OpenIdea 重启后端服务后再试），上方「每日一句」仍可正常翻阅。
        </div>
        <div v-else-if="loading" class="th-empty">正在整理今晚的纸条…</div>
        <div v-else-if="!notes.length" class="th-empty">
          这个心情下还没有便签，写下第一张吧。
        </div>
        <div v-else class="th-grid">
          <article
            v-for="n in notes"
            :key="n.id"
            class="th-note"
            :class="[tiltClass(n.id), { pinned: n.pinned === 1 }]"
            :style="{ background: n.paperColor || '#fffdf8' }"
          >
            <div class="tn-top">
              <span class="tn-mood">{{ n.pinned === 1 ? '置顶 · ' : '' }}{{ n.mood }}</span>
              <span class="tn-time">{{ formatRelative(n.createdAt) }}</span>
            </div>
            <p class="tn-text">{{ n.content }}</p>
            <div class="tn-foot">
              <span class="tn-author">— {{ n.nickname }}</span>
              <div class="tn-actions">
                <button
                  type="button"
                  class="tn-react"
                  :class="{ done: hasReacted(n.id, 'hug') }"
                  @click="onReact(n, 'hug')"
                >
                  抱抱 {{ n.hugCount || 0 }}
                </button>
                <button
                  type="button"
                  class="tn-react"
                  :class="{ done: hasReacted(n.id, 'empathy') }"
                  @click="onReact(n, 'empathy')"
                >
                  同感 {{ n.empathyCount || 0 }}
                </button>
                <button
                  v-if="authStore.isOperator"
                  type="button"
                  class="tn-del"
                  title="移除该便签"
                  @click="removeNote(n)"
                >
                  <el-icon><Delete /></el-icon>
                </button>
              </div>
            </div>
          </article>
        </div>
      </div>
    </div>
  </el-drawer>
</template>

<style scoped>
.th-shell {
  height: 100%;
  display: flex;
  flex-direction: column;
  gap: 18px;
  padding: 26px 28px 28px;
  background: var(--ji-bg);
  overflow-y: auto;
}
.th-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--ji-border);
}
.th-head h2 {
  margin: 0;
  font-family: var(--ji-font-serif);
  font-size: 24px;
  line-height: 1.2;
  font-weight: 600;
  color: var(--ji-ink);
  letter-spacing: -0.02em;
}
.th-head p {
  margin: 5px 0 0;
  font-size: 13.5px;
  color: var(--ji-text-secondary);
}
.th-close {
  width: 34px;
  height: 34px;
  padding: 0;
  border: 1px solid var(--ji-border);
  border-radius: 6px;
  background: var(--ji-surface);
  color: var(--ji-text-secondary);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.th-close:hover {
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}

/* 每日一句编辑感纸卡 */
.quote-card {
  position: relative;
  padding: 22px 24px 18px;
  border-radius: 10px;
  background: #FFFDF8;
  border: 1px solid var(--ji-border);
  border-left: 3px solid var(--ji-accent);
}
.qc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.qc-date {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.qc-tag {
  font-size: 12px;
  font-weight: 600;
  padding: 2px 9px;
  border-radius: 4px;
  background: #FBF2EC;
  color: #B85334;
}
.qc-text {
  margin: 0 0 14px;
  font-family: var(--ji-font-serif);
  font-size: 18px;
  line-height: 1.72;
  color: var(--ji-ink);
  font-weight: 500;
  min-height: 58px;
}
.qc-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.qc-author {
  font-size: 13px;
  color: var(--ji-text-secondary);
}
.qc-refresh {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 12px;
  border-radius: 5px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-surface);
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.15s ease;
}
.qc-refresh:hover {
  border-color: var(--ji-accent);
  color: var(--ji-accent);
}
.qc-refresh.loading :deep(svg) {
  animation: thSpin 0.65s linear infinite;
}

.qc-flip-enter-active,
.qc-flip-leave-active {
  transition: opacity 0.2s ease, transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}
.qc-flip-enter-from {
  opacity: 0;
  transform: translateY(6px);
}
.qc-flip-leave-to {
  opacity: 0;
  transform: translateY(-5px);
}

/* 筛选与按钮 */
.th-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.th-moods {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}
.th-mood-btn {
  padding: 6px 11px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.14s ease;
}
.th-mood-btn:hover {
  color: var(--ji-ink);
  background: var(--ji-surface-soft);
}
.th-mood-btn.active {
  background: var(--ji-ink);
  color: var(--ji-bg);
}
.th-write-btn {
  flex-shrink: 0;
  height: 34px;
  padding: 0 14px;
  border: 0;
  border-radius: 6px;
  background: var(--ji-accent);
  color: #ffffff;
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  cursor: pointer;
}
.th-write-btn:hover {
  background: #B85334;
}

/* 写便签 */
.th-composer {
  padding: 16px 18px;
  border-radius: 10px;
  border: 1px solid var(--ji-border-strong);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.th-composer textarea {
  width: 100%;
  border: 0;
  background: transparent;
  resize: none;
  outline: none;
  font-family: inherit;
  font-size: 14.5px;
  line-height: 1.7;
  color: var(--ji-ink);
}
.tc-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}
.tc-moods {
  display: flex;
  gap: 5px;
  flex-wrap: wrap;
}
.tc-chip {
  padding: 3px 9px;
  border-radius: 4px;
  border: 1px solid var(--ji-border-strong);
  background: rgba(255, 255, 255, 0.72);
  font-size: 12px;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
.tc-chip.active {
  border-color: var(--ji-ink);
  background: var(--ji-ink);
  color: var(--ji-bg);
}
.tc-colors {
  display: flex;
  gap: 6px;
}
.tc-dot {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  border: 1.5px solid rgba(20, 20, 19, 0.22);
  cursor: pointer;
  padding: 0;
}
.tc-dot.active {
  border-color: var(--ji-accent);
  transform: scale(1.15);
}
.tc-foot {
  display: flex;
  align-items: center;
  gap: 8px;
}
.tc-nick {
  flex: 1;
  min-width: 0;
  height: 32px;
  padding: 0 10px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: rgba(255, 255, 255, 0.88);
  font-size: 13px;
  color: var(--ji-ink);
  outline: none;
}
.tc-count {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.tc-submit {
  height: 32px;
  padding: 0 14px;
  border: 0;
  border-radius: 6px;
  background: var(--ji-ink);
  color: var(--ji-bg);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.tc-submit:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.th-comp-slide-enter-active,
.th-comp-slide-leave-active {
  transition: opacity 0.2s ease, max-height 0.28s ease, transform 0.22s ease;
  overflow: hidden;
  max-height: 280px;
}
.th-comp-slide-enter-from,
.th-comp-slide-leave-to {
  opacity: 0;
  max-height: 0;
  transform: translateY(-4px);
}

/* 便签墙 */
.th-body {
  flex: 1;
  min-height: 0;
}
.th-empty {
  padding: 32px 18px;
  text-align: center;
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--ji-text-tertiary);
  background: var(--ji-surface-soft);
  border-radius: 10px;
}
.th-grid {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-bottom: 18px;
}
.th-note {
  padding: 16px 18px 14px;
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  transition: border-color 0.16s ease;
}
.th-note:hover {
  border-color: var(--ji-border-strong);
}
.th-note.pinned {
  border-color: rgba(201, 100, 66, 0.35);
}
.tn-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
  font-size: 12px;
}
.tn-mood {
  font-weight: 600;
  color: #B85334;
}
.tn-time {
  color: var(--ji-text-tertiary);
}
.tn-text {
  margin: 0 0 12px;
  font-size: 14.5px;
  line-height: 1.75;
  color: var(--ji-ink);
  white-space: pre-wrap;
  word-break: break-word;
}
.tn-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.tn-author {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}
.tn-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.tn-react {
  height: 28px;
  padding: 0 10px;
  border-radius: 5px;
  border: 1px solid var(--ji-border-strong);
  background: rgba(255, 255, 255, 0.78);
  font-size: 12px;
  color: var(--ji-text-secondary);
  cursor: pointer;
  transition: all 0.14s ease;
}
.tn-react:hover {
  border-color: var(--ji-accent);
  color: var(--ji-accent);
}
.tn-react.done {
  border-color: rgba(201, 100, 66, 0.35);
  background: #FBF2EC;
  color: #B85334;
  font-weight: 600;
}
.tn-del {
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--ji-text-tertiary);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.tn-del:hover {
  background: #FEF2F2;
  color: #B91C1C;
}

@keyframes thSpin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}
</style>

<style>
.ji-treehole-drawer .el-drawer__body {
  padding: 0 !important;
  overflow: hidden !important;
}
</style>
