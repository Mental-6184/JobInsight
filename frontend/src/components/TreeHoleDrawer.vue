<script setup lang="ts">
import { computed, ref, watch } from 'vue'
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
    :size="460"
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
          @click="showComposer = !showComposer"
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
  gap: 14px;
  padding: 20px 22px 24px;
  background: #faf9f5;
  overflow-y: auto;
}
.th-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.th-head h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: #141413;
  letter-spacing: -0.02em;
}
.th-head p {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: #7c7b74;
}
.th-close {
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: #7c7b74;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.th-close:hover {
  background: #f0eee7;
  color: #141413;
}

/* 每日一句纸卡 */
.quote-card {
  position: relative;
  padding: 18px 20px 15px;
  border-radius: 16px;
  background: linear-gradient(145deg, #fffdf9 0%, #f8f2e9 100%);
  border: 1px solid rgba(20, 20, 19, 0.09);
  box-shadow: 0 10px 28px -18px rgba(20, 20, 19, 0.25);
}
.qc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.qc-date {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11px;
  color: #87867f;
}
.qc-tag {
  font-size: 10.5px;
  font-weight: 600;
  padding: 1px 8px;
  border-radius: 999px;
  background: rgba(201, 100, 66, 0.12);
  color: #b85334;
}
.qc-text {
  margin: 0 0 12px;
  font-size: 15px;
  line-height: 1.72;
  color: #1f1e1c;
  font-weight: 500;
  min-height: 52px;
}
.qc-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.qc-author {
  font-size: 12px;
  color: #7c7b74;
}
.qc-refresh {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: #ffffff;
  color: #3d3d3a;
  font-size: 11.5px;
  cursor: pointer;
  transition: all 0.15s ease;
}
.qc-refresh:hover {
  border-color: #c96442;
  color: #c96442;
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
  gap: 8px;
}
.th-moods {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}
.th-mood-btn {
  padding: 4px 9px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: #7c7b74;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.14s ease;
}
.th-mood-btn:hover {
  color: #141413;
}
.th-mood-btn.active {
  background: #141413;
  color: #faf9f5;
}
.th-write-btn {
  flex-shrink: 0;
  height: 30px;
  padding: 0 11px;
  border: 0;
  border-radius: 8px;
  background: #c96442;
  color: #ffffff;
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  cursor: pointer;
}
.th-write-btn:hover {
  background: #b55434;
}

/* 写便签 */
.th-composer {
  padding: 12px;
  border-radius: 14px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.th-composer textarea {
  width: 100%;
  border: 0;
  background: transparent;
  resize: none;
  outline: none;
  font-family: inherit;
  font-size: 13.5px;
  line-height: 1.65;
  color: #141413;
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
  gap: 4px;
  flex-wrap: wrap;
}
.tc-chip {
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: rgba(255, 255, 255, 0.65);
  font-size: 11px;
  color: #5e5d59;
  cursor: pointer;
}
.tc-chip.active {
  border-color: #141413;
  background: #141413;
  color: #faf9f5;
}
.tc-colors {
  display: flex;
  gap: 6px;
}
.tc-dot {
  width: 16px;
  height: 16px;
  border-radius: 50%;
  border: 1.5px solid rgba(20, 20, 19, 0.18);
  cursor: pointer;
  padding: 0;
}
.tc-dot.active {
  border-color: #c96442;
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
  height: 28px;
  padding: 0 9px;
  border-radius: 7px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: rgba(255, 255, 255, 0.8);
  font-size: 12px;
  color: #141413;
  outline: none;
}
.tc-count {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 10.5px;
  color: #87867f;
}
.tc-submit {
  height: 28px;
  padding: 0 12px;
  border: 0;
  border-radius: 7px;
  background: #141413;
  color: #faf9f5;
  font-size: 12px;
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
  max-height: 240px;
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
  padding: 28px 16px;
  text-align: center;
  font-size: 13px;
  line-height: 1.6;
  color: #87867f;
  background: #f4f2ec;
  border-radius: 12px;
}
.th-grid {
  display: flex;
  flex-direction: column;
  gap: 11px;
  padding-bottom: 16px;
}
.th-note {
  padding: 13px 15px 11px;
  border-radius: 14px;
  border: 1px solid rgba(20, 20, 19, 0.08);
  box-shadow: 0 6px 18px -14px rgba(20, 20, 19, 0.28);
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}
.th-note.tilt-l {
  transform: rotate(-0.45deg);
}
.th-note.tilt-r {
  transform: rotate(0.45deg);
}
.th-note:hover {
  transform: rotate(0deg) translateY(-1px);
  box-shadow: 0 10px 22px -14px rgba(20, 20, 19, 0.34);
}
.th-note.pinned {
  border-color: rgba(201, 100, 66, 0.28);
}
.tn-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 7px;
  font-size: 11px;
}
.tn-mood {
  font-weight: 600;
  color: #b85334;
}
.tn-time {
  color: #9b9991;
}
.tn-text {
  margin: 0 0 10px;
  font-size: 13.5px;
  line-height: 1.68;
  color: #242321;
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
  font-size: 11.5px;
  color: #7c7b74;
}
.tn-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.tn-react {
  height: 24px;
  padding: 0 9px;
  border-radius: 999px;
  border: 1px solid rgba(20, 20, 19, 0.1);
  background: rgba(255, 255, 255, 0.72);
  font-size: 11px;
  color: #5e5d59;
  cursor: pointer;
  transition: all 0.14s ease;
}
.tn-react:hover {
  border-color: #c96442;
  color: #c96442;
}
.tn-react.done {
  border-color: rgba(201, 100, 66, 0.35);
  background: #fdf3ed;
  color: #b85334;
  font-weight: 600;
}
.tn-del {
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #9b9991;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.tn-del:hover {
  background: #fef2f2;
  color: #b91c1c;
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
