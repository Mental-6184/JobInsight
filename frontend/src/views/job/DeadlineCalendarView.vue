<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Calendar, ArrowLeft, ArrowRight, Download } from '@element-plus/icons-vue'
import { searchJobsApi, listCompaniesApi } from '@/api/job'
import { listCampusTalksApi } from '@/api/content'
import { useAuthStore } from '@/stores/auth'
import { downloadIcsFile, type CalendarExportEvent } from '@/utils/exportIcs'
import { loadCampusTalks, type CampusTalkEvent } from '@/utils/campusTalkStore'
import type { CompanyVO, JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import CopyPill from '@/components/ui/CopyPill.vue'

const calendarTabOptions = [
  { label: '网申截止', value: 'calendar' },
  { label: '宣讲双选', value: 'talks' },
  { label: '热度榜与内推', value: 'referrals' }
]

const router = useRouter()
const authStore = useAuthStore()
const activeTab = ref<'calendar' | 'talks' | 'referrals'>('calendar')
const loading = ref(true)
const deadlineJobs = ref<JobVO[]>([])
const hotCompanies = ref<CompanyVO[]>([])

const campusTalks = ref<CampusTalkEvent[]>(loadCampusTalks())
const visibleTalks = computed(() =>
  campusTalks.value
    .filter((t) => (t.status || 'PUBLISHED') === 'PUBLISHED' && Boolean(t.date))
    .slice()
    .sort((a, b) => {
      const aExpired = a.date < todayStr ? 1 : 0
      const bExpired = b.date < todayStr ? 1 : 0
      if (aExpired !== bExpired) return aExpired - bExpired
      return a.date.localeCompare(b.date) || (a.startTime || '').localeCompare(b.startTime || '')
    })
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
  for (const t of visibleTalks.value) {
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

const now = new Date()
const todayStr = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
const viewYear = ref(now.getFullYear())
const viewMonth = ref(now.getMonth()) // 0-based
const selectedDateStr = ref('')

function jumpToToday() {
  viewYear.value = now.getFullYear()
  viewMonth.value = now.getMonth()
  selectedDateStr.value = todayStr
}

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
  if (mShort) {
    const baseYear = job.publishDate ? Number(job.publishDate.slice(0, 4)) || now.getFullYear() : now.getFullYear()
    return `${baseYear}-${pad(Number(mShort[1]))}-${pad(Number(mShort[2]))}`
  }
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
  return deadlineJobs.value
    .map((j) => ({ job: j, dl: parseDeadlineDate(j) }))
    .filter((item): item is { job: JobVO; dl: string } => typeof item.dl === 'string' && item.dl >= todayStr)
    .sort((a, b) => a.dl.localeCompare(b.dl))
    .slice(0, 12)
    .map((item) => item.job)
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

onMounted(async () => {
  loading.value = true
  try {
    const [jobsRes, compRes, talksRes] = await Promise.all([
      searchJobsApi({ status: 'ACTIVE', page: 1, size: 120, sortBy: 'verified_desc' }),
      listCompaniesApi({ page: 1, size: 18 }),
      listCampusTalksApi().catch(() => null)
    ])
    deadlineJobs.value = jobsRes.records
    hotCompanies.value = compRes.records
    if (talksRes && talksRes.length) {
      campusTalks.value = talksRes.map((t) => ({
        id: String(t.id),
        title: t.title,
        organizer: t.organizer,
        date: t.eventDate,
        startTime: t.startTime,
        endTime: t.endTime,
        mode: t.mode,
        location: t.location,
        link: t.link,
        status: t.status,
        isOfficial: t.isOfficial === 1
      }))
    }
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
        <SegmentedControl
          v-model="activeTab"
          :options="calendarTabOptions"
          aria-label="日历与内推频道切换"
        >
          <template #icon="{ option }">
            <el-icon v-if="option.value === 'calendar'"><Calendar /></el-icon>
          </template>
        </SegmentedControl>
      </div>
    </header>

    <el-skeleton v-if="loading" :rows="8" animated />

    <!-- 1. 校招截止日历 -->
    <div v-else-if="activeTab === 'calendar'" class="cal-grid">
      <div class="cal-board">
        <div class="cal-nav">
          <button type="button" @click="prevMonth"><el-icon><ArrowLeft /></el-icon></button>
          <div class="cal-nav-center">
            <strong>{{ monthTitle }}</strong>
            <button type="button" class="today-jump-btn" @click="jumpToToday">回到今天 ({{ todayStr.slice(5) }})</button>
          </div>
          <button type="button" @click="nextMonth"><el-icon><ArrowRight /></el-icon></button>
        </div>

        <div class="week-row">
          <span v-for="w in ['日', '一', '二', '三', '四', '五', '六']" :key="w">{{ w }}</span>
        </div>

        <Transition name="cal-month-fade" mode="out-in">
          <div :key="`${viewYear}-${viewMonth}`" class="days-grid">
            <button
              v-for="c in calendarCells"
              :key="c.dateStr"
              type="button"
              class="day-cell"
              :class="{
                empty: !c.inMonth,
                selected: selectedDateStr === c.dateStr,
                isToday: c.dateStr === todayStr,
                hasJobs: c.count > 0
              }"
              :disabled="!c.inMonth"
              @click="selectedDateStr = selectedDateStr === c.dateStr ? '' : c.dateStr"
            >
              <template v-if="c.inMonth">
                <div class="d-top-row">
                  <span class="d-num">{{ c.day }}</span>
                  <span v-if="c.dateStr === todayStr" class="d-today-tag">今天</span>
                </div>
                <span v-if="c.count > 0" class="d-badge">{{ c.count }} 截止</span>
              </template>
            </button>
          </div>
        </Transition>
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
            <p class="talks-sub">日程由平台管理员在后台统一审核发布，支持一键导出 .ics 文件到 iPhone / Android / Outlook 系统日历（提前 1 天提醒）</p>
          </div>
          <button v-if="authStore.isAdmin" type="button" class="add-talk-btn" @click="router.push('/admin/content?tab=talks')">
            前往后台管理 ↗
          </button>
        </div>

        <el-empty v-if="!visibleTalks.length" description="暂无已发布的宣讲会或双选会日程" :image-size="60" />
        <div v-else class="talks-list">
          <article v-for="t in visibleTalks" :key="t.id" class="talk-item" :class="{ 'is-expired': t.date < todayStr }">
            <div class="tk-date-box">
              <strong>{{ t.date }}</strong>
              <span>{{ t.startTime }}</span>
            </div>
            <div class="tk-main">
              <div class="tk-tags">
                <span class="tk-mode" :class="{ fair: t.mode === '双选会' }">{{ t.mode }}</span>
                <span v-if="t.date < todayStr" class="tk-sample">已结束</span>
                <span v-if="t.isOfficial" class="tk-sample official">官方核验</span>
                <span v-else-if="t.isSample" class="tk-sample">示例日程</span>
                <strong class="tk-org">{{ t.organizer }}</strong>
              </div>
              <h4>{{ t.title }}</h4>
              <p>{{ t.location }} · {{ t.startTime }}–{{ t.endTime }}</p>
            </div>
            <div class="tk-actions">
              <button type="button" class="copy-btn" @click="exportTalkIcs(t)">
                <el-icon><Download /></el-icon> 导出 .ics
              </button>
            </div>
          </article>
        </div>
      </div>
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
            <CopyPill
              v-if="rj.referralCode"
              :text="rj.referralCode"
              prefix="内推码"
              :toast-text="`已复制内推码：${rj.referralCode}`"
            />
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
.cal-page { padding-top: 28px; padding-bottom: 84px; }
.cal-header { display: flex; justify-content: space-between; align-items: flex-end; gap: 18px; flex-wrap: wrap; padding-bottom: 22px; border-bottom: 1px solid var(--ji-border); margin-bottom: 24px; }
.eyebrow { display: block; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.12em; color: var(--ji-accent); margin-bottom: 6px; }
.cal-header h1 { margin: 0 0 6px; font-family: var(--ji-font-serif); font-size: 34px; font-weight: 500; color: var(--ji-ink); letter-spacing: -0.025em; line-height: 1.15; }
.cal-header p { margin: 0; font-size: 14.5px; color: var(--ji-text-secondary); }
.tab-switch { display: inline-flex; gap: 20px; border-bottom: 1px solid var(--ji-border); }
.tab-switch button {
  position: relative;
  display: inline-flex; align-items: center; gap: 6px; border: 0; background: transparent;
  padding: 8px 2px 10px; font-size: 14px; font-weight: 500; color: var(--ji-text-secondary); cursor: pointer;
}
.tab-switch button:hover { color: var(--ji-ink); }
.tab-switch button.active { color: var(--ji-ink); font-weight: 600; }
.tab-switch button.active::after {
  content: ''; position: absolute; left: 0; right: 0; bottom: -1px; height: 2px; background: var(--ji-ink);
}

.cal-grid { display: grid; grid-template-columns: minmax(0, 1fr) 400px; gap: 22px; align-items: start; }
.cal-board, .ddl-panel, .ref-card {
  background: #ffffff; border: 1px solid var(--ji-border); border-radius: 10px; padding: 24px 26px;
}
.cal-nav { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; }
.cal-nav button {
  width: 34px; height: 34px; border-radius: 6px; border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg); cursor: pointer; display: grid; place-items: center; color: var(--ji-ink);
}
.cal-nav button:hover { border-color: var(--ji-ink); }
.cal-nav strong { font-size: 17px; font-weight: 600; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.week-row { display: grid; grid-template-columns: repeat(7, 1fr); text-align: center; font-size: 12.5px; font-weight: 600; color: var(--ji-text-tertiary); margin-bottom: 10px; }
.days-grid { display: grid; grid-template-columns: repeat(7, 1fr); gap: 8px; }
.day-cell {
  height: 100px; padding: 10px; border-radius: 6px; border: 1px solid var(--ji-border);
  background: var(--ji-bg); display: flex; flex-direction: column; justify-content: space-between; align-items: flex-start; cursor: pointer;
  transition: border-color 0.16s ease, background-color 0.16s ease, transform 0.2s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1)), box-shadow 0.18s ease;
}
.day-cell:hover:not(.empty) { border-color: var(--ji-border-strong); background: #ffffff; transform: translateY(-1px); }
.day-cell:active:not(.empty) { transform: scale(0.97); }
.cal-month-fade-enter-active,
.cal-month-fade-leave-active {
  transition: opacity 0.18s ease, transform 0.22s var(--ji-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}
.cal-month-fade-enter-from { opacity: 0; transform: translateY(6px); }
.cal-month-fade-leave-to { opacity: 0; transform: translateY(-6px); }
.day-cell.empty { background: transparent; border-color: transparent; cursor: default; }
.day-cell.hasJobs { background: var(--ji-accent-soft); border-color: rgba(201,100,66,0.3); }
.cal-nav-center { display: flex; align-items: center; gap: 12px; }
.cal-nav .today-jump-btn {
  width: auto;
  height: 30px;
  padding: 0 12px;
  border-radius: 6px;
  border: 1px solid rgba(201,100,66,0.35);
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}
.cal-nav .today-jump-btn:hover { background: var(--ji-accent); color: #ffffff; border-color: var(--ji-accent); }
.d-top-row { width: 100%; display: flex; justify-content: space-between; align-items: center; gap: 4px; }
.d-today-tag {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 3px;
  background: var(--ji-accent);
  color: #ffffff;
}
.day-cell.isToday {
  border: 2px solid var(--ji-accent);
  background: #fff7f2;
}
.day-cell.isToday .d-num {
  color: var(--ji-accent);
  font-weight: 700;
}
.day-cell.selected { background: var(--ji-ink); border-color: var(--ji-ink); color: #faf9f5; }
.day-cell.isToday.selected {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
}
.day-cell.isToday.selected .d-num { color: #ffffff; }
.day-cell.isToday.selected .d-today-tag { background: #f4b084; color: #141413; }
.tk-sample.official { background: var(--ji-surface-soft); color: var(--ji-ink); font-weight: 600; }
.d-num { font-family: var(--ji-font-mono); font-size: 14px; font-weight: 600; font-variant-numeric: tabular-nums; }
.d-badge { font-family: var(--ji-font-mono); font-size: 11.5px; font-weight: 600; padding: 2px 7px; border-radius: 4px; background: var(--ji-accent); color: #ffffff; }
.day-cell.selected .d-badge { background: #f4b084; color: #141413; }

.dp-head { display: flex; justify-content: space-between; align-items: center; padding-bottom: 14px; margin-bottom: 12px; border-bottom: 1px solid var(--ji-border); }
.dp-head strong { font-size: 16px; font-weight: 600; color: var(--ji-ink); }
.dp-clear { border: 0; background: transparent; color: var(--ji-accent); font-size: 13px; font-weight: 500; cursor: pointer; }
.ddl-list { max-height: 600px; overflow-y: auto; display: flex; flex-direction: column; gap: 10px; }
.ddl-item { padding: 14px 16px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); cursor: pointer; }
.ddl-item:hover { border-color: var(--ji-accent); background: #ffffff; }
.di-top { display: flex; justify-content: space-between; gap: 8px; margin-bottom: 4px; font-size: 14px; }
.di-top strong { color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.di-date { font-family: var(--ji-font-mono); color: var(--ji-accent); font-weight: 600; white-space: nowrap; font-size: 12.5px; }
.di-title { font-size: 13.5px; color: var(--ji-text-secondary); margin-bottom: 6px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.di-meta { font-size: 12px; color: var(--ji-text-tertiary); }

.ref-section { display: flex; flex-direction: column; gap: 20px; }
.ref-card h3 { margin: 0 0 14px; font-size: 18px; font-weight: 600; color: var(--ji-ink); }
.ref-empty { font-size: 14px; color: var(--ji-text-secondary); padding: 16px 18px; background: var(--ji-bg); border-radius: 8px; }
.ref-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 12px; }
.rj-item { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 14px 16px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); }
.rj-item strong { display: block; font-size: 14px; color: var(--ji-ink); }
.rj-item span { font-size: 13px; color: var(--ji-text-secondary); }
.copy-btn { display: inline-flex; align-items: center; gap: 5px; height: 32px; padding: 0 12px; border-radius: 6px; border: 0; background: var(--ji-ink); color: #faf9f5; font-size: 12.5px; font-weight: 500; cursor: pointer; }
.copy-btn:hover { background: var(--ji-accent); }
.hot-comp-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.hc-item { display: flex; align-items: center; gap: 12px; padding: 14px 16px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); cursor: pointer; min-width: 0; }
.hc-item:hover { border-color: var(--ji-accent); background: #ffffff; }
.hc-rank { font-family: var(--ji-font-mono); font-size: 13px; font-weight: 700; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }
.hc-rank.top { color: var(--ji-accent); }
.hc-info { flex: 1; min-width: 0; }
.hc-info strong { display: block; font-size: 14px; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.hc-info small { font-size: 12px; color: var(--ji-text-tertiary); }
.hc-jobs { font-family: var(--ji-font-mono); font-size: 13px; font-weight: 600; color: var(--ji-ink); white-space: nowrap; }

.header-right-tools { display: flex; align-items: center; gap: 16px; flex-wrap: wrap; }
.ics-export-btn {
  display: inline-flex; align-items: center; gap: 6px; height: 38px; padding: 0 16px;
  border-radius: 6px; border: 0; background: var(--ji-ink); color: #faf9f5;
  font-size: 13.5px; font-weight: 600; cursor: pointer;
}
.ics-export-btn:hover { background: var(--ji-accent); }
.di-meta-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.mini-ics-btn {
  border: 1px solid var(--ji-border-strong); background: #ffffff; color: var(--ji-accent-dark);
  font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; padding: 2px 8px; border-radius: 4px; cursor: pointer;
}
.mini-ics-btn:hover { background: var(--ji-accent-soft); }

.talks-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 14px; flex-wrap: wrap; margin-bottom: 18px; }
.talks-head h3 { margin: 0 0 5px; font-size: 18px; color: var(--ji-ink); }
.talks-sub { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }
.add-talk-btn {
  display: inline-flex; align-items: center; gap: 6px; height: 38px; padding: 0 16px;
  border-radius: 6px; border: 0; background: var(--ji-ink); color: #faf9f5; font-size: 13.5px; font-weight: 600; cursor: pointer;
}
.add-talk-btn:hover { background: var(--ji-accent); }
.talks-list { display: flex; flex-direction: column; gap: 12px; }
.talk-item {
  display: grid; grid-template-columns: 88px minmax(0, 1fr) auto; align-items: center; gap: 18px;
  padding: 18px 20px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border);
}
.tk-date-box {
  padding: 12px 8px; border-radius: 6px; background: #141413; color: #faf9f5; text-align: center;
}
.tk-date-box strong { display: block; font-family: var(--ji-font-mono); font-size: 18px; line-height: 1.2; color: #f4b084; font-variant-numeric: tabular-nums; }
.tk-date-box span { font-family: var(--ji-font-mono); font-size: 12px; color: #c8c6be; }
.tk-main { min-width: 0; }
.tk-tags { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 5px; }
.tk-mode { font-size: 12px; font-weight: 600; padding: 2px 8px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-ink); }
.tk-mode.fair { background: var(--ji-accent-soft); color: var(--ji-accent-dark); }
.tk-sample { font-size: 12px; padding: 2px 7px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-text-secondary); }
.tk-org { font-size: 13.5px; color: var(--ji-ink); }
.tk-main h4 { margin: 0 0 4px; font-size: 16px; color: var(--ji-ink); }
.tk-main p { margin: 0; font-size: 13px; color: var(--ji-text-secondary); }
.tk-actions { display: flex; align-items: center; gap: 8px; }
.tk-del { width: 32px; height: 32px; border-radius: 6px; border: 0; background: transparent; color: #b91c1c; cursor: pointer; display: inline-flex; align-items: center; justify-content: center; }

@media (max-width: 980px) {
  .cal-grid, .hot-comp-grid, .talk-item { grid-template-columns: 1fr; }
}
</style>
