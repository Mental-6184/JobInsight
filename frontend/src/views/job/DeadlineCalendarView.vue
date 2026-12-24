<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Calendar, ArrowLeft, ArrowRight, CopyDocument } from '@element-plus/icons-vue'
import { searchJobsApi, listCompaniesApi } from '@/api/job'
import type { CompanyVO, JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'

const router = useRouter()
const activeTab = ref<'calendar' | 'referrals'>('calendar')
const loading = ref(true)
const deadlineJobs = ref<JobVO[]>([])
const hotCompanies = ref<CompanyVO[]>([])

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
      <div class="tab-switch">
        <button type="button" :class="{ active: activeTab === 'calendar' }" @click="activeTab = 'calendar'">
          <el-icon><Calendar /></el-icon> 截止日历
        </button>
        <button type="button" :class="{ active: activeTab === 'referrals' }" @click="activeTab = 'referrals'">
          热度榜与内推码
        </button>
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
            <div class="di-meta">{{ j.city || '全国' }} · {{ j.salaryRaw || '薪资面议' }}</div>
          </div>
        </div>
      </aside>
    </div>

    <!-- 2. 活跃企业热度榜 & 内推码共享池 -->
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

@media (max-width: 980px) {
  .cal-grid, .hot-comp-grid { grid-template-columns: 1fr; }
}
</style>
