<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from '@/utils/echarts'
import { JI_CHART_PALETTE, JI_CHART_COLORS, warmTooltip, warmAxisLabel, warmSplitLine } from '@/utils/echartsTheme'
import { Plus, Refresh, ChatLineSquare, Bell, User, MagicStick, Monitor } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { getStatsDashboardApi } from '@/api/stats'
import { adminGetMonitorSummaryApi, type MonitorSummaryVO } from '@/api/admin'
import { adminListInterviewsApi, listInterviewsApi } from '@/api/content'
import { loadInterviewPosts } from '@/utils/interviewStore'
import type { StatsDashboardVO } from '@/types/api'

const router = useRouter()
const authStore = useAuthStore()
const loading = ref(true)
const dashboard = ref<StatsDashboardVO | null>(null)
const interviewCount = ref<number>(0)
const monitorSummary = ref<MonitorSummaryVO | null>(null)

const dashRootRef = ref<HTMLElement | null>(null)
const trendRef = ref<HTMLElement | null>(null)
const typeRef = ref<HTMLElement | null>(null)
const cityRef = ref<HTMLElement | null>(null)
const qualityRef = ref<HTMLElement | null>(null)
const charts: echarts.ECharts[] = []
let resizeObserver: ResizeObserver | null = null
let resizeRafId = 0

const geoRate = computed(() => {
  const o = dashboard.value?.overview
  if (!o || !o.totalJobs) return 0
  return Math.min(100, Math.round((o.validGeoJobs / o.totalJobs) * 1000) / 10)
})

const activeRate = computed(() => {
  const o = dashboard.value?.overview
  if (!o || !o.totalJobs) return 0
  return Math.min(100, Math.round((o.activeJobs / o.totalJobs) * 1000) / 10)
})

const salaryRate = computed(() => {
  const o = dashboard.value?.overview
  if (!o || !o.totalJobs) return 0
  return Math.min(100, Math.round((o.parsedSalaryJobs / o.totalJobs) * 1000) / 10)
})

function disposeCharts() {
  while (charts.length) {
    charts.pop()?.dispose()
  }
}

function initChart(el: HTMLElement | null, option: echarts.EChartsOption) {
  if (!el) return
  const inst = echarts.init(el)
  inst.setOption(option)
  charts.push(inst)
}

function handleResize() {
  if (resizeRafId) return
  resizeRafId = window.requestAnimationFrame(() => {
    resizeRafId = 0
    charts.forEach((c) => c.resize())
  })
}

function renderCharts() {
  if (!dashboard.value) return
  disposeCharts()

  const d = dashboard.value
  const o = d.overview

  // 1. 近 14 天岗位上新脉冲面积图
  const trendRows = d.dailyTrend || []
  initChart(trendRef.value, {
    tooltip: warmTooltip('axis'),
    grid: { top: 14, left: 8, right: 14, bottom: 4, containLabel: true },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: trendRows.map((t) => String(t.date || '').slice(5)),
      axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
      axisLabel: warmAxisLabel({ fontSize: 11 })
    },
    yAxis: {
      type: 'value',
      splitNumber: 4,
      splitLine: warmSplitLine(),
      axisLabel: warmAxisLabel({ fontSize: 11 })
    },
    series: [
      {
        name: '每日新增岗位',
        type: 'line',
        smooth: true,
        symbol: 'circle',
        symbolSize: 5,
        lineStyle: { width: 2.2, color: JI_CHART_COLORS.accent },
        itemStyle: { color: JI_CHART_COLORS.accent },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(201,100,66,0.22)' },
            { offset: 1, color: 'rgba(201,100,66,0.02)' }
          ])
        },
        data: trendRows.map((t) => Number(t.count || 0))
      }
    ]
  })

  // 2. 企业性质供给占比（左环右图例，一屏布局绝不裁剪图例）
  const typeRows = (d.companyTypeDistribution || []).slice(0, 6)
  const typeTotal = Math.max(1, typeRows.reduce((s, r) => s + Number(r.value || 0), 0))
  const typeMap = new Map(typeRows.map((r) => [r.name, Number(r.value || 0)]))
  initChart(typeRef.value, {
    tooltip: { ...warmTooltip('item'), formatter: '{b}: {c} 岗 ({d}%)' },
    legend: {
      orient: 'vertical',
      right: 12,
      top: 'middle',
      itemWidth: 10,
      itemHeight: 10,
      itemGap: 10,
      textStyle: { color: '#575651', fontSize: 12 },
      formatter: (name: string) => {
        const val = typeMap.get(name) || 0
        const pct = ((val / typeTotal) * 100).toFixed(1)
        return `${name}  ${pct}%`
      }
    },
    color: JI_CHART_PALETTE,
    series: [
      {
        type: 'pie',
        radius: ['50%', '78%'],
        center: ['33%', '50%'],
        avoidLabelOverlap: false,
        itemStyle: { borderRadius: 3, borderColor: '#ffffff', borderWidth: 2 },
        label: { show: false },
        data: typeRows.map((x) => ({ name: x.name, value: x.value }))
      }
    ]
  })

  // 3. 核心城市岗位 TOP 8 横向柱图（一屏清晰不拥挤）
  const cityRows = (d.cityTop15 || []).slice(0, 8).reverse()
  initChart(cityRef.value, {
    tooltip: { ...warmTooltip('axis'), axisPointer: { type: 'shadow' } },
    grid: { top: 4, left: 6, right: 38, bottom: 2, containLabel: true },
    xAxis: {
      type: 'value',
      splitNumber: 4,
      splitLine: warmSplitLine(),
      axisLabel: warmAxisLabel({ fontSize: 11 })
    },
    yAxis: {
      type: 'category',
      data: cityRows.map((c) => c.name),
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: '#141413', fontSize: 11.5, fontWeight: 500 }
    },
    series: [
      {
        name: '在招岗位数',
        type: 'bar',
        barMaxWidth: 12,
        itemStyle: { color: JI_CHART_COLORS.ink, borderRadius: [0, 3, 3, 0] },
        label: { show: true, position: 'right', color: '#575651', fontSize: 11 },
        data: cityRows.map((c) => Number(c.value || 0))
      }
    ]
  })

  // 4. 平台数据规模总览
  initChart(qualityRef.value, {
    tooltip: { ...warmTooltip('axis'), axisPointer: { type: 'shadow' } },
    grid: { top: 22, left: 8, right: 24, bottom: 4, containLabel: true },
    xAxis: {
      type: 'category',
      data: ['累计岗位', '在招岗位', '有效坐标', '招聘单位', '覆盖城市'],
      axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
      axisLabel: warmAxisLabel({ color: '#141413', fontSize: 11.5 })
    },
    yAxis: {
      type: 'value',
      splitNumber: 4,
      splitLine: warmSplitLine(),
      axisLabel: warmAxisLabel({ fontSize: 11 })
    },
    series: [
      {
        type: 'bar',
        barMaxWidth: 32,
        label: { show: true, position: 'top', color: '#141413', fontSize: 11, fontWeight: 600 },
        data: [
          { value: o.totalJobs, itemStyle: { color: '#141413', borderRadius: [4, 4, 0, 0] } },
          { value: o.activeJobs, itemStyle: { color: '#2B6B56', borderRadius: [4, 4, 0, 0] } },
          { value: o.validGeoJobs, itemStyle: { color: '#C96442', borderRadius: [4, 4, 0, 0] } },
          { value: o.totalCompanies, itemStyle: { color: '#D49A6A', borderRadius: [4, 4, 0, 0] } },
          { value: o.totalCities, itemStyle: { color: '#8C5A46', borderRadius: [4, 4, 0, 0] } }
        ]
      }
    ]
  })
}

async function loadAll() {
  loading.value = true
  try {
    const [dashRes, ivRes, monRes] = await Promise.all([
      getStatsDashboardApi(),
      (authStore.isOperator ? adminListInterviewsApi() : listInterviewsApi()).catch(() => null),
      authStore.isAdmin ? adminGetMonitorSummaryApi().catch(() => null) : Promise.resolve(null)
    ])
    dashboard.value = dashRes
    interviewCount.value = ivRes ? ivRes.length : loadInterviewPosts().length
    monitorSummary.value = monRes
    loading.value = false
    await nextTick()
    renderCharts()
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  window.addEventListener('resize', handleResize)
  resizeObserver = new ResizeObserver(() => handleResize())
  if (dashRootRef.value) resizeObserver.observe(dashRootRef.value)
  await loadAll()
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  if (resizeRafId) window.cancelAnimationFrame(resizeRafId)
  resizeObserver?.disconnect()
  disposeCharts()
})
</script>

<template>
  <div ref="dashRootRef" class="adm-dash">
    <!-- 顶部紧凑工具条（合并原底部快捷治理栏，节省整整一行纵向空间） -->
    <div class="dash-top-row">
      <div class="dt-heading">
        <h2>运维概览看板</h2>
        <span class="dt-sub">实时监控岗位库存、解析覆盖率、城市分布与上新趋势</span>
      </div>
      <div class="dash-top-actions">
        <div class="dt-quick-chips">
          <button v-if="authStore.isAdmin" type="button" class="dt-chip" @click="router.push('/admin/monitor')">
            <el-icon><Monitor /></el-icon><span>监控</span>
          </button>
          <button v-if="authStore.isOperator" type="button" class="dt-chip" @click="router.push('/admin/interviews')">
            <el-icon><ChatLineSquare /></el-icon><span>面经</span>
          </button>
          <button v-if="authStore.isOperator" type="button" class="dt-chip" @click="router.push('/admin/content')">
            <el-icon><Bell /></el-icon><span>公告</span>
          </button>
          <button v-if="authStore.isAdmin" type="button" class="dt-chip" @click="router.push('/admin/users')">
            <el-icon><User /></el-icon><span>用户</span>
          </button>
          <button v-if="authStore.isAdmin" type="button" class="dt-chip" @click="router.push('/admin/ai')">
            <el-icon><MagicStick /></el-icon><span>AI</span>
          </button>
        </div>
        <span class="dt-sep" aria-hidden="true" />
        <button type="button" class="dt-btn" @click="router.push('/admin/sync')">
          <el-icon><Refresh /></el-icon><span>同步数据</span>
        </button>
        <button type="button" class="dt-btn primary" @click="router.push('/admin/jobs')">
          <el-icon><Plus /></el-icon><span>录入岗位</span>
        </button>
      </div>
    </div>

    <!-- 紧凑高密度 KPI 指标条（管理员 5 卡含访问与注册实时概览，其他角色 4 卡） -->
    <div v-if="dashboard?.overview" class="kpi-strip" :class="{ 'cols-5': authStore.isAdmin }">
      <div class="k-card">
        <div class="k-head"><span>累计岗位库存</span><em>{{ dashboard.overview.totalCompanies.toLocaleString() }} 企业</em></div>
        <div class="k-val-row">
          <strong class="k-val">{{ dashboard.overview.totalJobs.toLocaleString() }}</strong>
          <small>在招 {{ activeRate }}%（{{ dashboard.overview.activeJobs.toLocaleString() }}）</small>
        </div>
        <div class="k-bar"><i :style="{ width: `${activeRate}%` }" class="emerald" /></div>
      </div>

      <div class="k-card">
        <div class="k-head"><span>有效地理坐标</span><em>{{ dashboard.overview.totalCities }} 城市</em></div>
        <div class="k-val-row">
          <strong class="k-val">{{ dashboard.overview.validGeoJobs.toLocaleString() }}</strong>
          <small>落点覆盖率 {{ geoRate }}%</small>
        </div>
        <div class="k-bar"><i :style="{ width: `${geoRate}%` }" class="terracotta" /></div>
      </div>

      <div class="k-card">
        <div class="k-head"><span>可解析月薪样本</span><em>非面议统计</em></div>
        <div class="k-val-row">
          <strong class="k-val">{{ dashboard.overview.parsedSalaryJobs.toLocaleString() }}</strong>
          <small>占比 {{ salaryRate }}%</small>
        </div>
        <div class="k-bar"><i :style="{ width: `${Math.max(4, salaryRate)}%` }" class="sand" /></div>
      </div>

      <div class="k-card clickable" @click="router.push('/admin/interviews')">
        <div class="k-head"><span>面经情报条目</span><em>点击审核 →</em></div>
        <div class="k-val-row">
          <strong class="k-val">{{ interviewCount }}</strong>
          <small>实时同步云端库</small>
        </div>
        <div class="k-bar"><i style="width: 100%" class="ink" /></div>
      </div>

      <div v-if="authStore.isAdmin" class="k-card clickable" @click="router.push('/admin/monitor')">
        <div class="k-head">
          <span>注册与今日访问</span>
          <em>运行监控 →</em>
        </div>
        <div class="k-val-row">
          <strong class="k-val">{{ (monitorSummary?.totalUsers ?? 0).toLocaleString() }}</strong>
          <small>PV {{ monitorSummary?.todayPv ?? 0 }} · UV {{ monitorSummary?.todayUv ?? 0 }} · +{{ monitorSummary?.todayNewUsers ?? 0 }}</small>
        </div>
        <div class="k-bar"><i style="width: 100%" class="terracotta" /></div>
      </div>
    </div>

    <!-- 2×2 弹性一屏图表矩阵（自动撑满剩余视口高度，不翻页、不溢出） -->
    <el-skeleton v-if="loading" :rows="6" animated class="dash-skeleton" />
    <div v-show="!loading" class="charts-grid">
      <section class="c-panel">
        <div class="c-head">
          <h3>近 14 天岗位上新脉冲</h3>
          <span>飞书同步 + 后台录入</span>
        </div>
        <div ref="trendRef" class="c-box" />
      </section>

      <section class="c-panel">
        <div class="c-head">
          <h3>企业性质供给占比</h3>
          <span>全库活跃在招分布</span>
        </div>
        <div ref="typeRef" class="c-box" />
      </section>

      <section class="c-panel">
        <div class="c-head">
          <h3>核心城市岗位 TOP 8</h3>
          <span>重点招聘高地</span>
        </div>
        <div ref="cityRef" class="c-box" />
      </section>

      <section class="c-panel">
        <div class="c-head">
          <h3>平台数据规模总览</h3>
          <span>多维度健康度对账</span>
        </div>
        <div ref="qualityRef" class="c-box" />
      </section>
    </div>
  </div>
</template>

<style scoped>
.adm-dash {
  height: 100%;
  min-height: 0;
  display: grid;
  grid-template-rows: auto auto minmax(0, 1fr);
  gap: 12px;
}

.dash-top-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--ji-border);
  min-width: 0;
}
.dt-heading {
  display: flex;
  align-items: baseline;
  gap: 12px;
  min-width: 0;
  flex-wrap: wrap;
}
.dt-heading h2 {
  margin: 0;
  font-family: var(--ji-font-serif);
  font-size: 22px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
  white-space: nowrap;
}
.dt-sub {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.dash-top-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
.dt-quick-chips {
  display: flex;
  align-items: center;
  gap: 6px;
}
.dt-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 30px;
  padding: 0 10px;
  border-radius: 5px;
  border: 1px solid var(--ji-border);
  background: var(--ji-surface);
  color: var(--ji-text-secondary);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease;
}
.dt-chip:hover {
  border-color: var(--ji-border-strong);
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}
.dt-sep {
  width: 1px;
  height: 18px;
  background: var(--ji-border-strong);
  margin: 0 2px;
}
.dt-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 13px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-surface);
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease;
}
.dt-btn:hover { background: var(--ji-surface-soft); }
.dt-btn.primary { background: var(--ji-ink); color: var(--ji-bg); border-color: var(--ji-ink); }
.dt-btn.primary:hover { background: var(--ji-accent); border-color: var(--ji-accent); }

.kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}
.kpi-strip.cols-5 {
  grid-template-columns: repeat(5, minmax(0, 1fr));
}
.k-card {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}
.k-card.clickable {
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}
.k-card.clickable:hover { border-color: var(--ji-accent); background: #fffdfb; }
.k-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  font-weight: 500;
  color: var(--ji-text-secondary);
}
.k-head em {
  font-style: normal;
  font-size: 11px;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.k-val-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  min-width: 0;
}
.k-val {
  font-size: 26px;
  line-height: 1.05;
  font-weight: 700;
  letter-spacing: -0.025em;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}
.k-val-row small {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.k-bar {
  height: 3.5px;
  border-radius: 2px;
  background: var(--ji-surface-soft);
  overflow: hidden;
}
.k-bar i { display: block; height: 100%; border-radius: 2px; }
.k-bar i.emerald { background: #2b6b56; }
.k-bar i.terracotta { background: #c96442; }
.k-bar i.sand { background: #d49a6a; }
.k-bar i.ink { background: #141413; }

.dash-skeleton {
  min-height: 0;
  overflow: hidden;
}

.charts-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  grid-template-rows: repeat(2, minmax(0, 1fr));
  gap: 12px;
  min-height: 0;
}
.c-panel {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 13px 18px 10px;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.c-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  margin-bottom: 6px;
  flex-shrink: 0;
}
.c-head h3 { margin: 0; font-size: 14px; font-weight: 600; color: var(--ji-ink); }
.c-head span { font-size: 11.5px; color: var(--ji-text-tertiary); }
.c-box {
  flex: 1;
  min-height: 0;
  width: 100%;
}

@media (max-width: 1320px) {
  .dt-sub { display: none; }
  .kpi-strip.cols-5 { grid-template-columns: repeat(5, minmax(0, 1fr)); }
  .k-val-row { flex-direction: column; align-items: flex-start; gap: 2px; }
}
@media (max-width: 1180px) {
  .dt-quick-chips, .dt-sep { display: none; }
}
@media (max-width: 1024px), (max-height: 600px) {
  .adm-dash {
    height: auto;
    grid-template-rows: auto auto auto;
  }
  .dash-top-row { flex-wrap: wrap; }
  .kpi-strip, .kpi-strip.cols-5 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .charts-grid {
    grid-template-columns: 1fr;
    grid-template-rows: auto;
  }
  .c-box { flex: none; height: 260px; }
}
@media (max-width: 640px) {
  .kpi-strip, .kpi-strip.cols-5 { grid-template-columns: 1fr; }
}
</style>
