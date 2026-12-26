<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Plus, Delete, EditPen, Check, Hide, View } from '@element-plus/icons-vue'
import {
  adminDeleteNoticeApi,
  adminDeleteSensitiveWordApi,
  adminListNoticesApi,
  adminListSensitiveWordsApi,
  adminSaveNoticeApi,
  adminSaveSensitiveWordApi
} from '@/api/admin'
import { useAuthStore } from '@/stores/auth'
import { loadCampusTalks, saveCampusTalks, type CampusTalkEvent } from '@/utils/campusTalkStore'
import { ElMessage, ElMessageBox } from 'element-plus'

const route = useRoute()
const authStore = useAuthStore()
const adminTab = ref<'notice' | 'talks'>(route.query.tab === 'talks' && authStore.isAdmin ? 'talks' : 'notice')
const talks = ref<CampusTalkEvent[]>(loadCampusTalks())
const editingTalkId = ref<string | null>(null)
const talkForm = reactive({
  title: '',
  organizer: '',
  date: new Date().toISOString().slice(0, 10),
  startTime: '19:00',
  endTime: '20:30',
  mode: '线上宣讲' as CampusTalkEvent['mode'],
  location: '',
  isOfficial: true,
  status: 'PUBLISHED' as 'PUBLISHED' | 'HIDDEN'
})

function resetTalkForm() {
  editingTalkId.value = null
  talkForm.title = ''
  talkForm.organizer = ''
  talkForm.date = new Date().toISOString().slice(0, 10)
  talkForm.startTime = '19:00'
  talkForm.endTime = '20:30'
  talkForm.mode = '线上宣讲'
  talkForm.location = ''
  talkForm.isOfficial = true
  talkForm.status = 'PUBLISHED'
}

function editTalk(row: CampusTalkEvent) {
  editingTalkId.value = row.id
  talkForm.title = row.title
  talkForm.organizer = row.organizer
  talkForm.date = row.date
  talkForm.startTime = row.startTime
  talkForm.endTime = row.endTime
  talkForm.mode = row.mode
  talkForm.location = row.location
  talkForm.isOfficial = Boolean(row.isOfficial)
  talkForm.status = row.status || 'PUBLISHED'
}

function saveTalkRow() {
  if (!authStore.isAdmin) {
    ElMessage.error('仅系统管理员有权新增或修改双选会/宣讲会信息')
    return
  }
  if (!talkForm.title.trim() || !talkForm.date) {
    ElMessage.warning('请填写宣讲标题和日期')
    return
  }
  if (editingTalkId.value) {
    const idx = talks.value.findIndex((t) => t.id === editingTalkId.value)
    if (idx >= 0) {
      talks.value[idx] = {
        ...talks.value[idx],
        title: talkForm.title.trim(),
        organizer: talkForm.organizer.trim() || '招聘单位',
        date: talkForm.date,
        startTime: talkForm.startTime || '19:00',
        endTime: talkForm.endTime || '20:30',
        mode: talkForm.mode,
        location: talkForm.location.trim() || '待通知',
        isOfficial: talkForm.isOfficial,
        status: talkForm.status
      }
      saveCampusTalks(talks.value)
      ElMessage.success('宣讲日程已更新')
    }
  } else {
    talks.value.unshift({
      id: `tk-${Date.now()}`,
      title: talkForm.title.trim(),
      organizer: talkForm.organizer.trim() || '招聘单位',
      date: talkForm.date,
      startTime: talkForm.startTime || '19:00',
      endTime: talkForm.endTime || '20:30',
      mode: talkForm.mode,
      location: talkForm.location.trim() || '待通知',
      isOfficial: talkForm.isOfficial,
      status: talkForm.status
    })
    saveCampusTalks(talks.value)
    ElMessage.success('已发布新宣讲/双选日程')
  }
  resetTalkForm()
}

function toggleTalkStatus(row: CampusTalkEvent) {
  if (!authStore.isAdmin) {
    ElMessage.error('仅系统管理员有权操作宣讲/双选会状态')
    return
  }
  row.status = (row.status || 'PUBLISHED') === 'PUBLISHED' ? 'HIDDEN' : 'PUBLISHED'
  saveCampusTalks(talks.value)
  ElMessage.success(row.status === 'PUBLISHED' ? '已恢复前台展示' : '已隐藏该日程')
}

async function deleteTalkRow(row: CampusTalkEvent) {
  if (!authStore.isAdmin) {
    ElMessage.error('仅系统管理员有权删除宣讲/双选会信息')
    return
  }
  await ElMessageBox.confirm(`确认删除「${row.title}」？`, '删除确认', { type: 'warning' })
  talks.value = talks.value.filter((t) => t.id !== row.id)
  saveCampusTalks(talks.value)
  ElMessage.success('已删除日程')
}

interface WordItem { id: number; word: string; category: string; level: number }
interface NoticeRow { id: number; title: string; content: string; noticeType: string; status: string }

const words = ref<WordItem[]>([])
const notices = ref<NoticeRow[]>([])
const newWord = ref('')
const wordCat = ref('GENERAL')
const editingNoticeId = ref<number | null>(null)
const noticeForm = reactive({ title: '', content: '', noticeType: 'INFO', status: 'PUBLISHED' })

const publishedCount = computed(() => notices.value.filter((n) => n.status === 'PUBLISHED').length)

async function load() {
  const [w, n] = await Promise.all([adminListSensitiveWordsApi(), adminListNoticesApi()])
  words.value = w
  notices.value = n
}

async function addWord() {
  if (!newWord.value.trim()) return
  await adminSaveSensitiveWordApi({ word: newWord.value.trim(), category: wordCat.value, level: 1, enabled: 1 })
  newWord.value = ''
  ElMessage.success('已添加敏感词')
  load()
}

async function delWord(id: number) {
  await adminDeleteSensitiveWordApi(id)
  ElMessage.success('已移除敏感词')
  load()
}

function editNotice(row: NoticeRow) {
  editingNoticeId.value = row.id
  noticeForm.title = row.title
  noticeForm.content = row.content
  noticeForm.noticeType = row.noticeType || 'INFO'
  noticeForm.status = row.status || 'PUBLISHED'
}

function resetNoticeForm() {
  editingNoticeId.value = null
  noticeForm.title = ''
  noticeForm.content = ''
  noticeForm.noticeType = 'INFO'
  noticeForm.status = 'PUBLISHED'
}

async function publishNotice() {
  if (!noticeForm.title.trim() || !noticeForm.content.trim()) {
    ElMessage.warning('请填写公告标题和正文')
    return
  }
  const payload: any = { ...noticeForm, title: noticeForm.title.trim(), content: noticeForm.content.trim() }
  if (editingNoticeId.value) payload.id = editingNoticeId.value
  await adminSaveNoticeApi(payload)
  ElMessage.success(editingNoticeId.value ? '公告已更新' : '公告已发布')
  resetNoticeForm()
  load()
}

async function toggleNoticeStatus(row: NoticeRow) {
  const next = row.status === 'PUBLISHED' ? 'DRAFT' : 'PUBLISHED'
  await adminSaveNoticeApi({ ...row, status: next })
  ElMessage.success(next === 'PUBLISHED' ? '已设为前台发布' : '已撤回为草稿')
  load()
}

async function delNotice(id: number) {
  await ElMessageBox.confirm('确认永久删除该条公告？', '删除确认', { type: 'warning' })
  await adminDeleteNoticeApi(id)
  ElMessage.success('已删除公告')
  load()
}

onMounted(load)
</script>

<template>
  <div class="adm-content-page">
    <div class="ac-head">
      <div>
        <h2>公告与敏感词治理</h2>
        <p>管理前台系统公告排版；敏感词库自动拦截用户发布的深夜树洞、面经复盘、聊天广场、私聊消息与昵称（管理员公告不受拦截）。</p>
      </div>
      <div class="ac-head-right">
        <div class="ac-tab-switch">
          <button type="button" :class="{ active: adminTab === 'notice' }" @click="adminTab = 'notice'">公告与敏感词</button>
          <button v-if="authStore.isAdmin" type="button" :class="{ active: adminTab === 'talks' }" @click="adminTab = 'talks'">宣讲双选管理 ({{ talks.length }})</button>
        </div>
        <div class="ac-pills">
          <span>已发布公告 <b>{{ publishedCount }}</b></span>
          <span>敏感词 <b>{{ words.length }}</b></span>
        </div>
      </div>
    </div>

    <div v-if="adminTab === 'notice'" class="ac-grid">
      <!-- 左侧：敏感词词云面板 -->
      <section class="ac-panel">
        <div class="ap-head">
          <h3>敏感词拦截库</h3>
          <span class="ap-count">{{ words.length }} 词</span>
        </div>

        <div class="word-add-bar">
          <el-input v-model="newWord" placeholder="输入敏感词按回车添加..." style="flex: 1; min-width: 120px" @keyup.enter="addWord" />
          <el-select v-model="wordCat" style="width: 82px; flex-shrink: 0">
            <el-option label="通用" value="GENERAL" />
            <el-option label="广告" value="SPAM" />
            <el-option label="违规" value="RISK" />
          </el-select>
          <button type="button" class="add-btn" @click="addWord">
            <el-icon><Plus /></el-icon> 添加
          </button>
        </div>
        <p class="word-scope-tip">生效范围：深夜树洞 · 面经复盘 · 聊天广场 · 好友私聊 · 用户昵称（自动忽略空格与符号绕过；管理员公告免拦截）</p>

        <div v-if="!words.length" class="empty-zone">
          暂无敏感词记录，可在上方输入关键词实时加入拦截库。
        </div>
        <div v-else class="word-cloud">
          <span v-for="w in words" :key="w.id" class="word-tag">
            <b>{{ w.word }}</b>
            <small>{{ w.category === 'SPAM' ? '广告' : w.category === 'RISK' ? '违规' : '通用' }}</small>
            <button type="button" title="删除" @click="delWord(w.id)">×</button>
          </span>
        </div>
      </section>

      <!-- 右侧：公告发布 + 列表编辑 -->
      <section class="ac-panel span-wide">
        <div class="ap-head">
          <h3>{{ editingNoticeId ? '编辑系统公告' : '发布新系统公告' }}</h3>
          <button v-if="editingNoticeId" type="button" class="cancel-edit" @click="resetNoticeForm">取消编辑</button>
        </div>

        <div class="notice-form">
          <div class="nf-row">
            <el-input v-model="noticeForm.title" placeholder="公告标题" style="flex: 1" />
            <el-select v-model="noticeForm.noticeType" style="width: 112px">
              <el-option label="平台公告" value="INFO" />
              <el-option label="重要提醒" value="WARN" />
              <el-option label="更新日志" value="UPDATE" />
            </el-select>
            <el-select v-model="noticeForm.status" style="width: 102px">
              <el-option label="立即发布" value="PUBLISHED" />
              <el-option label="存为草稿" value="DRAFT" />
            </el-select>
          </div>
          <el-input
            v-model="noticeForm.content"
            type="textarea"
            :rows="5"
            placeholder="支持直接换行分段；使用【小标题】如【招募岗位】【基本要求】将自动渲染为靛蓝竖线分节块，URL 自动转链接"
          />
          <div class="nf-foot">
            <span class="nf-tip">前台公告条与铃铛弹窗均已启用富格式解析</span>
            <button type="button" class="pub-btn" @click="publishNotice">
              <el-icon><Check /></el-icon>
              <span>{{ editingNoticeId ? '保存修改' : '发布公告' }}</span>
            </button>
          </div>
        </div>

        <div class="notice-list">
          <div class="nl-title">已创建公告（{{ notices.length }}）</div>
          <article v-for="n in notices" :key="n.id" class="nl-item">
            <div class="nli-main">
              <div class="nli-top">
                <span class="type-pill" :class="n.noticeType === 'WARN' ? 'warn' : n.noticeType === 'UPDATE' ? 'upd' : 'info'">
                  {{ n.noticeType === 'WARN' ? '重要' : n.noticeType === 'UPDATE' ? '更新' : '公告' }}
                </span>
                <strong>{{ n.title }}</strong>
                <span class="st-pill" :class="n.status === 'PUBLISHED' ? 'pub' : 'dft'">
                  {{ n.status === 'PUBLISHED' ? '已发布' : '草稿' }}
                </span>
              </div>
              <p>{{ n.content }}</p>
            </div>
            <div class="nli-acts">
              <button type="button" class="mini-btn" @click="editNotice(n)"><el-icon><EditPen /></el-icon> 编辑</button>
              <button type="button" class="mini-btn" @click="toggleNoticeStatus(n)">
                {{ n.status === 'PUBLISHED' ? '撤回' : '发布' }}
              </button>
              <button type="button" class="mini-btn danger" @click="delNotice(n.id)"><el-icon><Delete /></el-icon></button>
            </div>
          </article>
        </div>
      </section>
    </div>

    <!-- 宣讲会 / 双选会统一治理面板（仅系统管理员可操作，与前台 /calendar 实时互通） -->
    <div v-else-if="authStore.isAdmin" class="ac-panel">
      <div class="ap-head">
        <h3>{{ editingTalkId ? '编辑宣讲 / 双选日程' : '新增官方宣讲 / 双选日程' }}</h3>
        <button v-if="editingTalkId" type="button" class="cancel-edit" @click="resetTalkForm">取消编辑</button>
      </div>
      <div class="notice-form">
        <div class="nf-row">
          <el-input v-model="talkForm.title" placeholder="活动标题" style="flex: 1.5; min-width: 220px" />
          <el-input v-model="talkForm.organizer" placeholder="主办单位" style="flex: 1; min-width: 150px" />
          <el-select v-model="talkForm.mode" style="width: 112px">
            <el-option v-for="m in ['线上宣讲', '线下宣讲', '双选会']" :key="m" :label="m" :value="m" />
          </el-select>
        </div>
        <div class="nf-row">
          <el-date-picker v-model="talkForm.date" type="date" value-format="YYYY-MM-DD" style="width: 150px" />
          <el-input v-model="talkForm.startTime" placeholder="开始 19:00" style="width: 110px" />
          <el-input v-model="talkForm.endTime" placeholder="结束 20:30" style="width: 110px" />
          <el-input v-model="talkForm.location" placeholder="地点 / 直播链接说明" style="flex: 1; min-width: 180px" />
        </div>
        <div class="nf-foot">
          <div style="display:flex;align-items:center;gap:14px;">
            <el-checkbox v-model="talkForm.isOfficial">标记官方核验</el-checkbox>
            <el-select v-model="talkForm.status" size="small" style="width: 100px">
              <el-option label="展示中" value="PUBLISHED" />
              <el-option label="已隐藏" value="HIDDEN" />
            </el-select>
          </div>
          <button type="button" class="pub-btn" @click="saveTalkRow">
            <el-icon><Check /></el-icon>
            <span>{{ editingTalkId ? '保存修改' : '发布日程' }}</span>
          </button>
        </div>
      </div>

      <div class="notice-list">
        <article v-for="t in talks" :key="t.id" class="nl-item">
          <div class="nli-main">
            <div class="nli-top">
              <span class="type-pill" :class="t.mode === '双选会' ? 'warn' : 'upd'">{{ t.mode }}</span>
              <strong>{{ t.title }}</strong>
              <span v-if="t.isOfficial" class="st-pill pub">官方</span>
              <span class="st-pill" :class="(t.status || 'PUBLISHED') === 'PUBLISHED' ? 'pub' : 'dft'">
                {{ (t.status || 'PUBLISHED') === 'PUBLISHED' ? '展示中' : '已隐藏' }}
              </span>
            </div>
            <p>{{ t.organizer }} · {{ t.date }} {{ t.startTime }}–{{ t.endTime }} · {{ t.location }}</p>
          </div>
          <div class="nli-acts">
            <button type="button" class="mini-btn" @click="editTalk(t)"><el-icon><EditPen /></el-icon> 编辑</button>
            <button type="button" class="mini-btn" @click="toggleTalkStatus(t)">
              <el-icon><component :is="(t.status || 'PUBLISHED') === 'PUBLISHED' ? Hide : View" /></el-icon>
              {{ (t.status || 'PUBLISHED') === 'PUBLISHED' ? '隐藏' : '显示' }}
            </button>
            <button type="button" class="mini-btn danger" @click="deleteTalkRow(t)"><el-icon><Delete /></el-icon></button>
          </div>
        </article>
      </div>
    </div>
  </div>
</template>

<style scoped>
.adm-content-page { display: flex; flex-direction: column; gap: 16px; }
.ac-head { display: flex; justify-content: space-between; align-items: flex-end; gap: 12px; flex-wrap: wrap; }
.ac-head h2 { margin: 0 0 3px; font-size: 20px; font-weight: 700; color: #141413; }
.ac-head p { margin: 0; font-size: 13px; color: #5e5d59; }
.ac-head-right { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.ac-tab-switch { display: inline-flex; padding: 3px; border-radius: 9px; background: #f2f0ea; border: 1px solid rgba(20,20,19,0.08); }
.ac-tab-switch button { border: 0; background: transparent; padding: 5px 12px; border-radius: 6px; font-size: 12px; font-weight: 500; color: #5e5d59; cursor: pointer; }
.ac-tab-switch button.active { background: #141413; color: #faf9f5; font-weight: 600; }
.ac-pills { display: flex; gap: 8px; }
.ac-pills span { padding: 6px 12px; border-radius: 999px; background: #fff; border: 1px solid rgba(20,20,19,0.09); font-size: 12px; color: #5e5d59; }
.ac-pills b { color: #141413; margin-left: 4px; }

.ac-grid { display: grid; grid-template-columns: minmax(280px, 0.72fr) minmax(0, 1.28fr); gap: 14px; align-items: start; }
.ac-panel { background: #fff; border: 1px solid rgba(20,20,19,0.085); border-radius: 14px; padding: 18px 20px; min-width: 0; }
.ap-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.ap-head h3 { margin: 0; font-size: 15px; font-weight: 700; color: #141413; }
.ap-count { font-size: 11.5px; color: #87867f; }
.cancel-edit { border: 0; background: transparent; color: #c96442; font-size: 12px; cursor: pointer; }

.word-add-bar { display: flex; gap: 8px; margin-bottom: 8px; }
.word-scope-tip { margin: 0 0 12px; font-size: 11.5px; line-height: 1.5; color: #87867f; }
.add-btn {
  display: inline-flex; align-items: center; gap: 4px; padding: 0 14px; height: 32px;
  border-radius: 8px; border: 0; background: #141413; color: #faf9f5; font-size: 12.5px; font-weight: 600; cursor: pointer; white-space: nowrap;
}
.empty-zone { padding: 34px 16px; text-align: center; font-size: 12.5px; color: #87867f; background: #faf9f5; border-radius: 10px; border: 1px dashed rgba(20,20,19,0.12); }
.word-cloud { display: flex; flex-wrap: wrap; gap: 8px; }
.word-tag {
  display: inline-flex; align-items: center; gap: 6px; padding: 5px 10px; border-radius: 8px;
  background: #faf9f5; border: 1px solid rgba(20,20,19,0.1); font-size: 12.5px; color: #141413;
}
.word-tag small { font-size: 10px; color: #87867f; }
.word-tag button { border: 0; background: transparent; color: #b91c1c; font-size: 14px; line-height: 1; cursor: pointer; padding: 0 2px; }

.notice-form { display: flex; flex-direction: column; gap: 10px; padding-bottom: 16px; border-bottom: 1px solid rgba(20,20,19,0.08); margin-bottom: 16px; }
.nf-row { display: flex; gap: 8px; flex-wrap: wrap; }
.nf-foot { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.nf-tip { font-size: 11.5px; color: #87867f; }
.pub-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 34px; padding: 0 16px;
  border-radius: 9px; border: 0; background: #141413; color: #faf9f5; font-size: 12.5px; font-weight: 600; cursor: pointer;
}
.pub-btn:hover { background: #c96442; }

.nl-title { font-size: 12px; font-weight: 700; color: #87867f; margin-bottom: 10px; }
.notice-list { display: flex; flex-direction: column; gap: 8px; }
.nl-item {
  display: flex; justify-content: space-between; align-items: flex-start; gap: 14px;
  padding: 12px 14px; border-radius: 11px; background: #faf9f5; border: 1px solid rgba(20,20,19,0.065);
}
.nli-main { min-width: 0; flex: 1; }
.nli-top { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; margin-bottom: 4px; }
.nli-top strong { font-size: 13.5px; color: #141413; }
.nli-main p { margin: 0; font-size: 12px; color: #5e5d59; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; line-height: 1.5; }

.type-pill { font-size: 10.5px; font-weight: 700; padding: 1px 6px; border-radius: 4px; background: #141413; color: #faf9f5; }
.type-pill.warn { background: #b91c1c; }
.type-pill.upd { background: #0f766e; }
.st-pill { font-size: 10.5px; font-weight: 600; padding: 1px 7px; border-radius: 999px; }
.st-pill.pub { background: #ecfdf5; color: #0f766e; }
.st-pill.dft { background: #eae7df; color: #5e5d59; }

.nli-acts { display: flex; gap: 5px; flex-shrink: 0; }
.mini-btn {
  display: inline-flex; align-items: center; gap: 3px; height: 26px; padding: 0 9px;
  border-radius: 6px; border: 1px solid rgba(20,20,19,0.1); background: #fff; color: #141413; font-size: 11.5px; cursor: pointer;
}
.mini-btn:hover { background: #eae7df; }
.mini-btn.danger { color: #b91c1c; border-color: rgba(185,28,28,0.2); background: #fef2f2; }

@media (max-width: 960px) { .ac-grid { grid-template-columns: 1fr; } }
</style>
