<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Calendar, ArrowLeft, ArrowRight, CopyDocument, Download, Plus, Delete } from '@element-plus/icons-vue'
import { searchJobsApi, listCompaniesApi } from '@/api/job'
import { downloadIcsFile, type CalendarExportEvent } from '@/utils/exportIcs'
import type { CompanyVO, JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'

interface CampusTalkEvent {
  id: string
  title: string
  organizer: string
  date: string
  startTime: string
  endTime: string
  mode: '线上宣讲' | '线下宣讲' | '双选会'
  location: string
  link?: string
  isSample?: boolean
}

const TALK_STORAGE_KEY = 'ji_campus_talks_v1'
const router = useRouter()
const activeTab = ref<'calendar' | 'talks' | 'referrals'>('calendar')
const loading = ref(true)
const deadlineJobs = ref<JobVO[]>([])
const hotCompanies = ref<CompanyVO[]>([])

const sampleTalks: CampusTalkEvent[] = [
  {
    id: 'tk-1',
    title: '2027 届秋招核心研发专场空中宣讲会',
    organizer: '华为技术有限公司',
    date: '2026-12-28',
    startTime: '19:00',
    endTime: '20:30',
    mode: '线上宣讲',
    location: '线上直播（腾讯会议 / 官方校招频道）',
    isSample: true
  },
  {
    id: 'tk-2',
    title: '高校毕业生央国企 / 银行科技岗冬季双选会',
    organizer: '校就业指导中心',
    date: '2026-12-30',
    startTime: '13:30',
    endTime: '17:00',
    mode: '双选会',
    location: '大学生活动中心一楼招聘大厅',
    isSample: true
  },
  {
    id: 'tk-3',
    title: 'AI 与云计算工程专场技术分享 & 答疑',
    organizer: '阿里云智能',
    date: '2027-01-04',
    startTime: '19:30',
    endTime: '21:00',
    mode: '线上宣讲',
    location: '线上直播间',
    isSample: true
  }
]

function loadTalks(): CampusTalkEvent[] {
  try {
    const raw = localStorage.getItem(TALK_STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed) && parsed.length) return parsed
    }
  } catch {
    // ignore
  }
  return sampleTalks.map((t) => ({ ...t }))
}

const campusTalks = ref<CampusTalkEvent[]>(loadTalks())
const talkDialogOpen = ref(false)
const talkForm = reactive({
  title: '',
  organizer: '',
  date: '',
  startTime: '19:00',
  endTime: '20:30',
  mode: '线上宣讲' as CampusTalkEvent['mode'],
  location: '',
  link: ''
})

watch(
  campusTalks,
  (val) => {
    try {
      localStorage.setItem(TALK_STORAGE_KEY, JSON.stringify(val))
    } catch {
      // ignore
    }
  },
  { deep: true }
)

function exportSingleJobIcs(job: JobVO) {
  const date = parseDeadlineDate(job)
  if (!date) {
    ElMessage.warning('该岗位暂无精确截止日期')
    return
  }
  const ev: CalendarExportEvent = {
    uid: `job-ddl-${job.id}`,
    title: `【截止】${job.companyName} - ${job.title}`,
    date,
    location: job.city || '全国',
    description: `薪资：${job.salaryRaw || '面议'} | 学历：${job.educationReq || '本科'} | 批次：${job.recruitBatch || '校招'}`,
    url: job.applyUrl || undefined
  }
  downloadIcsFile([ev], `jobinsight-ddl-${job.id}.ics`)
  ElMessage.success('已导出 .ics 文件，双击即可导入手机/电脑日历')
}

function exportMonthAllIcs() {
  const monthPrefix = `${viewYear.value}-${pad(viewMonth.value + 1)}`
  const events: CalendarExportEvent[] = []
  for (const j of deadlineJobs.value) {
    const d = parseDeadlineDate(j)
    if (d && d.startsWith(monthPrefix)) {
      events.push({
        uid: `job-ddl-${j.id}`,
        title: `【网申截止】${j.companyName} - ${j.title}`,
        date: d,
        location: j.city || '全国',
        description: `薪资：${j.salaryRaw || '面议'} | 批次：${j.recruitBatch || '校招'}`,
        url: j.applyUrl || undefined
      })
    }
  }
  for (const t of campusTalks.value) {
    if (t.date.startsWith(monthPrefix)) {
      events.push({
        uid: `talk-${t.id}`,
        title: `【${t.mode}】${t.organizer} · ${t.title}`,
        date: t.date,
        startTime: t.startTime,
        endTime: t.endTime,
        location: t.location,
        url: t.link || undefined
      })
    }
  }
  if (!events.length) {
    ElMessage.warning(`${monthPrefix} 暂无可导出的截止或宣讲日程`)
    return
  }
  downloadIcsFile(events, `jobinsight-${monthPrefix}.ics`)
  ElMessage.success(`已导出 ${events.length} 条日程至 ${monthPrefix}.ics`)
}

function exportTalkIcs(t: CampusTalkEvent) {
  downloadIcsFile(
    [
      {
        uid: `talk-${t.id}`,
        title: `【${t.mode}】${t.organizer} · ${t.title}`,
        date: t.date,
        startTime: t.startTime,
        endTime: t.endTime,
        location: t.location,
        url: t.link || undefined
      }
    ],
    `talk-${t.id}.ics`
  )
  ElMessage.success('已导出宣讲/双选会日程 .ics')
}

function openAddTalk() {
  talkForm.title = ''
  talkForm.organizer = ''
  talkForm.date = `${viewYear.value}-${pad(viewMonth.value + 1)}-${pad(Math.min(28, now.getDate() + 2))}`
  talkForm.startTime = '19:00'
  talkForm.endTime = '20:30'
  talkForm.mode = '线上宣讲'
  talkForm.location = ''
  talkForm.link = ''
  talkDialogOpen.value = true
}

function saveTalk() {
  if (!talkForm.title.trim() || !talkForm.date) {
    ElMessage.warning('请填写宣讲标题与日期')
    return
  }
  campusTalks.value.unshift({
    id: `tk-${Date.now()}`,
    title: talkForm.title.trim(),
    organizer: talkForm.organizer.trim() || '招聘单位',
    date: talkForm.date,
    startTime: talkForm.startTime || '19:00',
    endTime: talkForm.endTime || '20:30',
    mode: talkForm.mode,
    location: talkForm.location.trim() || '待通知',
    link: talkForm.link.trim() || undefined
  })
  talkDialogOpen.value = false
  ElMessage.success('已添加宣讲/双选会日程')
}

function removeTalk(id: string) {
  campusTalks.value = campusTalks.value.filter((t) => t.id !== id)
}

const now = new Date()
const viewYear = ref(now.getFullYear())
const viewMonth = ref(now.getMonth()) // 0-based
const selectedDateStr = ref('')

const monthTitle = computed(() => `${viewYear.value} 年 ${viewMonth.value + 1} 月`)

function pad(n: number) {
  return String(n).padStart(2, '0')
}

function parseDeadlineDate(job: JobVO): string | null {
  if (job.deadlineDate) return job.deadlineDate.slice(0, 10)
  const raw = job.deadlineRaw || ''
  const mFull = raw.match(/(20\d{2})[-/年.](\d{1,2})[-/月.](\d{1,2})/)
  if (mFull) return `${mFull[1]}-${pad(Number(mFull[2]))}-${pad(Number(mFull[3]))}`
  const mShort = raw.match(/(\d{1,2})[-/月.](\d{1,2})/)
  if (mShort) return `${viewYear.value}-${pad(Number(mShort[1]))}-${pad(Number(mShort[2]))}`
  return null
}

const jobsByDate = computed(() => {
  const map = new Map<string, JobVO[]>()
  for (const job of deadlineJobs.value) {
    const key = parseDeadlineDate(job)
    if (!key) continue
    if (!map.has(key)) map.set(key, [])
    map.get(key)!.push(job)
  }
  return map
})

const calendarCells = computed(() => {
  const firstDay = new Date(viewYear.value, viewMonth.value, 1)
  const startOffset = firstDay.getDay() // 0 Sun..6 Sat
  const daysInMonth = new Date(viewYear.value, viewMonth.value + 1, 0).getDate()
  const cells: Array<{ dateStr: string; day: number; inMonth: boolean; count: number }> = []

  for (let i = 0; i < startOffset; i++) {
    cells.push({ dateStr: `pad-${i}`, day: 0, inMonth: false, count: 0 })
  }
  for (let d = 1; d <= daysInMonth; d++) {
    const dateStr = `${viewYear.value}-${pad(viewMonth.value + 1)}-${pad(d)}`
    cells.push({
      dateStr,
      day: d,
      inMonth: true,
      count: jobsByDate.value.get(dateStr)?.length || 0
    })
  }
  return cells
})

const activeDayJobs = computed(() => {
  if (selectedDateStr.value) {
    return jobsByDate.value.get(selectedDateStr.value) || []
  }
  return deadlineJobs.value.filter((j) => Boolean(parseDeadlineDate(j))).slice(0, 12)
})

const referralJobs = computed(() => deadlineJobs.value.filter((j) => Boolean(j.referralCode)))

function prevMonth() {
  if (viewMonth.value === 0) {
    viewYear.value--
    viewMonth.value = 11
  } else {
    viewMonth.value--
  }
}

function nextMonth() {
  if (viewMonth.value === 11) {
    viewYear.value++
    viewMonth.value = 0
  } else {
    viewMonth.value++
  }
}

function copyCode(code?: string) {
  if (!code) return
  navigator.clipboard?.writeText(code)
  ElMessage.success(`已复制内推码：${code}`)
}

onMounted(async () => {
  loading.value = true
  try {
    const [jobsRes, compRes] = await Promise.all([
      searchJobsApi({ status: 'ACTIVE', page: 1, size: 120, sortBy: 'verified_desc' }),
      listCompaniesApi({ page: 1, size: 18 })
    ])
    deadlineJobs.value = jobsRes.records
    hotCompanies.value = compRes.records
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="ji-container cal-page">
    <header class="cal-header">
      <div>
        <span class="eyebrow">DDL RADAR &amp; REFERRALS</span>
        <h1>校招截止日历与内推热度榜</h1>
        <p>聚合真实网申截止日期提醒与活跃企业热度，助你不错过黄金投递窗口</p>
      </div>
      <div class="header-right-tools">
        <button type="button" class="ics-export-btn" @click="exportMonthAllIcs">
          <el-icon><Download /></el-icon>
          <span>导出本月 .ics 日历</span>
        </button>
        <div class="tab-switch">
          <button type="button" :class="{ active: activeTab === 'calendar' }" @click="activeTab = 'calendar'">
            <el-icon><Calendar /></el-icon> 网申截止
          </button>
          <button type="button" :class="{ active: activeTab === 'talks' }" @click="activeTab = 'talks'">
            宣讲双选
          </button>
          <button type="button" :class="{ active: activeTab === 'referrals' }" @click="activeTab = 'referrals'">
            热度榜与内推
          </button>
        </div>
      </div>
    </header>

    <el-skeleton v-if="loading" :rows="8" animated />

    <!-- 1. 校招截止日历 -->
    <div v-else-if="activeTab === 'calendar'" class="cal-grid">
      <div class="cal-board">
        <div class="cal-nav">
          <button type="button" @click="prevMonth"><el-icon><ArrowLeft /></el-icon></button>
          <strong>{{ monthTitle }}</strong>
          <button type="button" @click="nextMonth"><el-icon><ArrowRight /></el-icon></button>
        </div>

        <div class="week-row">
          <span v-for="w in ['日', '一', '二', '三', '四', '五', '六']" :key="w">{{ w }}</span>
        </div>

        <div class="days-grid">
          <button
            v-for="c in calendarCells"
            :key="c.dateStr"
            type="button"
            class="day-cell"
            :class="{
              empty: !c.inMonth,
              selected: selectedDateStr === c.dateStr,
              hasJobs: c.count > 0
            }"
            :disabled="!c.inMonth"
            @click="selectedDateStr = selectedDateStr === c.dateStr ? '' : c.dateStr"
          >
            <template v-if="c.inMonth">
              <span class="d-num">{{ c.day }}</span>
              <span v-if="c.count > 0" class="d-badge">{{ c.count }} 截止</span>
            </template>
          </button>
        </div>
      </div>

      <aside class="ddl-panel">
        <div class="dp-head">
          <strong>{{ selectedDateStr ? `${selectedDateStr} 截止岗位` : '近期重点截止清单' }}</strong>
          <button v-if="selectedDateStr" type="button" class="dp-clear" @click="selectedDateStr = ''">查看全部</button>
        </div>

        <el-empty v-if="activeDayJobs.length === 0" description="该日期暂无明确截止日期的岗位" :image-size="60" />
        <div v-else class="ddl-list">
          <div v-for="j in activeDayJobs" :key="j.id" class="ddl-item" @click="router.push(`/jobs/${j.id}`)">
            <div class="di-top">
              <strong>{{ j.companyName }}</strong>
              <span class="di-date">{{ j.deadlineRaw || parseDeadlineDate(j) }}</span>
            </div>
            <div class="di-title">{{ j.title }}</div>
            <div class="di-meta-row">
              <div class="di-meta">{{ j.city || '全国' }} · {{ j.salaryRaw || '薪资面议' }}</div>
              <button type="button" class="mini-ics-btn" title="导出此岗位截止提醒到手机日历" @click.stop="exportSingleJobIcs(j)">
                .ics ↗
              </button>
            </div>
          </div>
        </div>
      </aside>
    </div>

    <!-- 2. 宣讲会 / 双选会日历 -->
    <div v-else-if="activeTab === 'talks'" class="talks-section">
      <div class="ref-card">
        <div class="talks-head">
          <div>
            <h3>近期宣讲会与线下双选会</h3>
            <p class="talks-sub">支持一键导出 `.ics` 文件到 iPhone / Android / Outlook 系统日历（提前 1 天自动提醒）</p>
          </div>
          <button type="button" class="add-talk-btn" @click="openAddTalk">
            <el-icon><Plus /></el-icon>
            <span>新增日程</span>
          </button>
        </div>

        <div class="talks-list">
          <article v-for="t in campusTalks" :key="t.id" class="talk-item">
            <div class="tk-date-box">
              <strong>{{ t.date.slice(5) }}</strong>
              <span>{{ t.startTime }}</span>
            </div>
            <div class="tk-main">
              <div class="tk-tags">
                <span class="tk-mode" :class="{ fair: t.mode === '双选会' }">{{ t.mode }}</span>
                <span v-if="t.isSample" class="tk-sample">示例日程</span>
                <strong class="tk-org">{{ t.organizer }}</strong>
              </div>
              <h4>{{ t.title }}</h4>
              <p>{{ t.location }} · {{ t.startTime }}–{{ t.endTime }}</p>
            </div>
            <div class="tk-actions">
              <button type="button" class="copy-btn" @click="exportTalkIcs(t)">
                <el-icon><Download /></el-icon> 导出 .ics
              </button>
              <button v-if="!t.isSample" type="button" class="tk-del" title="删除" @click="removeTalk(t.id)">
                <el-icon><Delete /></el-icon>
              </button>
            </div>
          </article>
        </div>
      </div>

      <el-dialog v-model="talkDialogOpen" title="添加宣讲会 / 双选会日程" width="480px" align-center>
        <el-form label-width="80px">
          <el-form-item label="活动标题"><el-input v-model="talkForm.title" placeholder="如：XX 集团校园宣讲会" /></el-form-item>
          <el-form-item label="主办单位"><el-input v-model="talkForm.organizer" placeholder="公司或高校就业中心" /></el-form-item>
          <el-form-item label="类型">
            <el-select v-model="talkForm.mode" style="width: 100%">
              <el-option v-for="m in ['线上宣讲', '线下宣讲', '双选会']" :key="m" :label="m" :value="m" />
            </el-select>
          </el-form-item>
          <el-form-item label="日期">
            <el-date-picker v-model="talkForm.date" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
          <el-form-item label="时间">
            <div style="display: grid; grid-template-columns: 1fr 1fr; gap: 8px; width: 100%">
              <el-input v-model="talkForm.startTime" placeholder="19:00" />
              <el-input v-model="talkForm.endTime" placeholder="20:30" />
            </div>
          </el-form-item>
          <el-form-item label="地点/链接"><el-input v-model="talkForm.location" placeholder="线上会议号或教学楼/体育馆" /></el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="talkDialogOpen = false">取消</el-button>
          <el-button type="primary" @click="saveTalk">保存并加入日历</el-button>
        </template>
      </el-dialog>
    </div>

    <!-- 3. 活跃企业热度榜 & 内推码共享池 -->
    <div v-else class="ref-section">
      <div class="ref-card">
        <h3>校招内推码共享池</h3>
        <div v-if="referralJobs.length === 0" class="ref-empty">
          当前同步批次暂未标注公开内推码。你可以前往岗位详情页查看官方直投链接，或在管理后台录入最新核验内推码。
        </div>
        <div v-else class="ref-grid">
          <div v-for="rj in referralJobs" :key="rj.id" class="rj-item">
            <div>
              <strong>{{ rj.companyName }}</strong>
              <span>{{ rj.title }}</span>
            </div>
            <button type="button" class="copy-btn" @click="copyCode(rj.referralCode)">
              <el-icon><CopyDocument /></el-icon> {{ rj.referralCode }}
            </button>
          </div>
        </div>
      </div>

      <div class="ref-card">
        <h3>近期活跃招聘单位 Top 18</h3>
        <div class="hot-comp-grid">
          <div
            v-for="(c, idx) in hotCompanies"
            :key="c.id"
            class="hc-item"
            @click="router.push({ path: '/jobs', query: { keyword: c.name } })"
          >
            <span class="hc-rank" :class="{ top: idx < 3 }">{{ String(idx + 1).padStart(2, '0') }}</span>
            <div class="hc-info">
              <strong>{{ c.name }}</strong>
              <small>{{ c.industry || '综合行业' }} · {{ c.city || '全国' }}</small>
            </div>
            <span class="hc-jobs">{{ c.activeJobCount }} 岗</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.cal-page { padding-top: 28px; padding-bottom: 64px; }
.cal-header { display: flex; justify-content: space-between; align-items: flex-end; gap: 16px; flex-wrap: wrap; margin-bottom: 20px; }
.eyebrow { display: block; font-size: 10.5px; font-weight: 600; letter-spacing: 0.12em; color: #c96442; margin-bottom: 4px; }
.cal-header h1 { margin: 0 0 4px; font-size: 24px; color: var(--ji-ink); letter-spacing: -0.02em; }
.cal-header p { margin: 0; font-size: 13px; color: var(--ji-text-secondary); }
.tab-switch { display: inline-flex; padding: 3px; border-radius: 9px; background: #f2f0ea; border: 1px solid var(--ji-border); }
.tab-switch button {
  display: inline-flex; align-items: center; gap: 5px; border: 0; background: transparent;
  padding: 6px 14px; border-radius: 7px; font-size: 12.5px; font-weight: 500; color: var(--ji-text-secondary); cursor: pointer;
}
.tab-switch button.active { background: #ffffff; color: var(--ji-ink); font-weight: 600; }

.cal-grid { display: grid; grid-template-columns: minmax(0, 1fr) 360px; gap: 18px; align-items: start; }
.cal-board, .ddl-panel, .ref-card {
  background: #ffffff; border: 1px solid var(--ji-border); border-radius: 14px; padding: 20px;
}
.cal-nav { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.cal-nav button {
  width: 30px; height: 30px; border-radius: 7px; border: 1px solid var(--ji-border);
  background: #faf9f5; cursor: pointer; display: grid; place-items: center; color: var(--ji-ink);
}
.cal-nav strong { font-size: 15px; color: var(--ji-ink); }
.week-row { display: grid; grid-template-columns: repeat(7, 1fr); text-align: center; font-size: 12px; color: var(--ji-text-tertiary); margin-bottom: 8px; }
.days-grid { display: grid; grid-template-columns: repeat(7, 1fr); gap: 6px; }
.day-cell {
  height: 76px; padding: 8px; border-radius: 9px; border: 1px solid rgba(20,20,19,0.06);
  background: #faf9f5; display: flex; flex-direction: column; justify-content: space-between; align-items: flex-start; cursor: pointer;
}
.day-cell.empty { background: transparent; border-color: transparent; cursor: default; }
.day-cell.hasJobs { background: #fdf7f3; border-color: rgba(201,100,66,0.28); }
.day-cell.selected { background: #141413; border-color: #141413; color: #faf9f5; }
.d-num { font-size: 12.5px; font-weight: 600; }
.d-badge { font-size: 10px; font-weight: 600; padding: 1px 6px; border-radius: 4px; background: #c96442; color: #ffffff; }
.day-cell.selected .d-badge { background: #f4b084; color: #141413; }

.dp-head { display: flex; justify-content: space-between; align-items: center; padding-bottom: 12px; margin-bottom: 10px; border-bottom: 1px solid var(--ji-border); }
.dp-head strong { font-size: 14px; color: var(--ji-ink); }
.dp-clear { border: 0; background: transparent; color: #c96442; font-size: 12px; cursor: pointer; }
.ddl-list { max-height: 490px; overflow-y: auto; display: flex; flex-direction: column; gap: 8px; }
.ddl-item { padding: 11px 13px; border-radius: 10px; background: #faf9f5; border: 1px solid rgba(20,20,19,0.06); cursor: pointer; }
.ddl-item:hover { border-color: rgba(201,100,66,0.45); background: #ffffff; }
.di-top { display: flex; justify-content: space-between; gap: 8px; margin-bottom: 3px; font-size: 12.5px; }
.di-top strong { color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.di-date { color: #c96442; font-weight: 600; white-space: nowrap; font-size: 11.5px; }
.di-title { font-size: 12.5px; color: var(--ji-text-secondary); margin-bottom: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.di-meta { font-size: 11px; color: var(--ji-text-tertiary); }

.ref-section { display: flex; flex-direction: column; gap: 16px; }
.ref-card h3 { margin: 0 0 12px; font-size: 15.5px; color: var(--ji-ink); }
.ref-empty { font-size: 13px; color: var(--ji-text-secondary); padding: 14px; background: #faf9f5; border-radius: 10px; }
.ref-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(280px, 1fr)); gap: 10px; }
.rj-item { display: flex; justify-content: space-between; align-items: center; gap: 10px; padding: 12px 14px; border-radius: 10px; background: #faf9f5; border: 1px solid var(--ji-border); }
.rj-item strong { display: block; font-size: 13px; color: var(--ji-ink); }
.rj-item span { font-size: 12px; color: var(--ji-text-secondary); }
.copy-btn { display: inline-flex; align-items: center; gap: 4px; padding: 5px 10px; border-radius: 6px; border: 0; background: #141413; color: #faf9f5; font-size: 11.5px; cursor: pointer; }
.hot-comp-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.hc-item { display: flex; align-items: center; gap: 10px; padding: 11px 13px; border-radius: 10px; background: #faf9f5; border: 1px solid rgba(20,20,19,0.06); cursor: pointer; min-width: 0; }
.hc-item:hover { border-color: rgba(201,100,66,0.45); background: #ffffff; }
.hc-rank { font-size: 12px; font-weight: 700; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }
.hc-rank.top { color: #c96442; }
.hc-info { flex: 1; min-width: 0; }
.hc-info strong { display: block; font-size: 13px; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.hc-info small { font-size: 11px; color: var(--ji-text-tertiary); }
.hc-jobs { font-size: 11.5px; font-weight: 600; color: var(--ji-ink); white-space: nowrap; }

.header-right-tools { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.ics-export-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 34px; padding: 0 13px;
  border-radius: 9px; border: 1px solid rgba(20,20,19,0.14); background: #141413; color: #faf9f5;
  font-size: 12.5px; font-weight: 600; cursor: pointer;
}
.ics-export-btn:hover { background: #c96442; border-color: #c96442; }
.di-meta-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.mini-ics-btn {
  border: 1px solid rgba(20,20,19,0.12); background: #ffffff; color: #c96442;
  font-size: 10.5px; font-weight: 600; padding: 1px 7px; border-radius: 5px; cursor: pointer;
}
.mini-ics-btn:hover { background: #fdf2ec; }

.talks-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; margin-bottom: 14px; }
.talks-head h3 { margin: 0 0 4px; font-size: 16px; color: var(--ji-ink); }
.talks-sub { margin: 0; font-size: 12.5px; color: var(--ji-text-secondary); }
.add-talk-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 34px; padding: 0 14px;
  border-radius: 9px; border: 0; background: #141413; color: #faf9f5; font-size: 12.5px; font-weight: 600; cursor: pointer;
}
.add-talk-btn:hover { background: #c96442; }
.talks-list { display: flex; flex-direction: column; gap: 10px; }
.talk-item {
  display: grid; grid-template-columns: 76px minmax(0, 1fr) auto; align-items: center; gap: 14px;
  padding: 14px 16px; border-radius: 12px; background: #faf9f5; border: 1px solid rgba(20,20,19,0.07);
}
.tk-date-box {
  padding: 8px 6px; border-radius: 9px; background: #141413; color: #faf9f5; text-align: center;
}
.tk-date-box strong { display: block; font-size: 15px; line-height: 1.2; color: #f4b084; font-variant-numeric: tabular-nums; }
.tk-date-box span { font-size: 11px; color: #d6d4cd; }
.tk-main { min-width: 0; }
.tk-tags { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; margin-bottom: 4px; }
.tk-mode { font-size: 10.5px; font-weight: 600; padding: 1px 7px; border-radius: 5px; background: #eff6ff; color: #2563eb; }
.tk-mode.fair { background: #fdf2ec; color: #c96442; }
.tk-sample { font-size: 10.5px; padding: 1px 6px; border-radius: 5px; background: #f2f0ea; color: #5e5d59; }
.tk-org { font-size: 12.5px; color: var(--ji-ink); }
.tk-main h4 { margin: 0 0 3px; font-size: 14.5px; color: var(--ji-ink); }
.tk-main p { margin: 0; font-size: 12px; color: var(--ji-text-secondary); }
.tk-actions { display: flex; align-items: center; gap: 6px; }
.tk-del { width: 28px; height: 28px; border-radius: 7px; border: 0; background: transparent; color: #b91c1c; cursor: pointer; display: inline-flex; align-items: center; justify-content: center; }

@media (max-width: 980px) {
  .cal-grid, .hot-comp-grid, .talk-item { grid-template-columns: 1fr; }
}
</style>
