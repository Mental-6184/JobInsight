<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from '@/utils/echarts'
import { JI_CHART_PALETTE, JI_CHART_COLORS, warmTooltip, warmAxisLabel, warmSplitLine } from '@/utils/echartsTheme'
import { Plus, Refresh, ChatLineSquare, Bell, User, MagicStick } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { getStatsDashboardApi } from '@/api/stats'
import { loadInterviewPosts } from '@/utils/interviewStore'
import type { StatsDashboardVO } from '@/types/api'

const router = useRouter()
const authStore = useAuthStore()
const loading = ref(true)
const dashboard = ref<StatsDashboardVO | null>(null)
const interviewCount = ref(loadInterviewPosts().length)

const trendRef = ref<HTMLElement | null>(null)
const typeRef = ref<HTMLElement | null>(null)
const cityRef = ref<HTMLElement | null>(null)
const qualityRef = ref<HTMLElement | null>(null)
const charts: echarts.ECharts[] = []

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

function initChart(el: HTMLElement | null, option: echarts.EChartsOption) {
  if (!el) return
  const inst = echarts.init(el)
  inst.setOption(option)
  charts.push(inst)
}

function handleResize() {
  charts.forEach((c) => c.resize())
}

onMounted(async () => {
  window.addEventListener('resize', handleResize)
  try {
    dashboard.value = await getStatsDashboardApi()
    loading.value = false
    await nextTick()

    const d = dashboard.value
    const o = d.overview

    // 1. 近 14 天岗位上新脉冲面积图
    const trendRows = d.dailyTrend || []
    initChart(trendRef.value, {
      tooltip: warmTooltip('axis'),
      grid: { top: 20, left: 16, right: 20, bottom: 26, containLabel: true },
      xAxis: {
        type: 'category',
        boundaryGap: false,
        data: trendRows.map((t) => String(t.date || '').slice(5)),
        axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
        axisLabel: warmAxisLabel()
      },
      yAxis: {
        type: 'value',
        splitLine: warmSplitLine(),
        axisLabel: warmAxisLabel()
      },
      series: [
        {
          name: '每日新增岗位',
          type: 'line',
          smooth: true,
          symbol: 'circle',
          symbolSize: 6,
          lineStyle: { width: 2.5, color: JI_CHART_COLORS.accent },
          itemStyle: { color: JI_CHART_COLORS.accent },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(201,100,66,0.24)' },
              { offset: 1, color: 'rgba(201,100,66,0.02)' }
            ])
          },
          data: trendRows.map((t) => Number(t.count || 0))
        }
      ]
    })

    // 2. 企业性质供给占比环形图
    const typeRows = (d.companyTypeDistribution || []).slice(0, 6)
    initChart(typeRef.value, {
      tooltip: { ...warmTooltip('item'), formatter: '{b}: {c} 岗 ({d}%)' },
      legend: { bottom: 0, itemWidth: 10, itemHeight: 10, textStyle: { color: '#575651', fontSize: 12 } },
      color: JI_CHART_PALETTE,
      series: [
        {
          type: 'pie',
          radius: ['46%', '72%'],
          center: ['50%', '43%'],
          itemStyle: { borderRadius: 4, borderColor: '#ffffff', borderWidth: 2 },
          label: { show: false },
          data: typeRows.map((x) => ({ name: x.name, value: x.value }))
        }
      ]
    })

    // 3. 核心城市在招岗位 Top 10 横向柱图
    const cityRows = (d.cityTop15 || []).slice(0, 10).reverse()
    initChart(cityRef.value, {
      tooltip: { ...warmTooltip('axis'), axisPointer: { type: 'shadow' } },
      grid: { top: 10, left: 10, right: 32, bottom: 16, containLabel: true },
      xAxis: {
        type: 'value',
        splitLine: warmSplitLine(),
        axisLabel: warmAxisLabel()
      },
      yAxis: {
        type: 'category',
        data: cityRows.map((c) => c.name),
        axisLine: { show: false },
        axisTick: { show: false },
        axisLabel: { color: '#141413', fontSize: 12.5, fontWeight: 500 }
      },
      series: [
        {
          name: '在招岗位数',
          type: 'bar',
          barMaxWidth: 18,
          itemStyle: { color: JI_CHART_COLORS.ink, borderRadius: [0, 4, 4, 0] },
          label: { show: true, position: 'right', color: '#575651', fontSize: 12 },
          data: cityRows.map((c) => Number(c.value || 0))
        }
      ]
    })

    // 4. 数据质量与结构完整度柱图
    initChart(qualityRef.value, {
      tooltip: { ...warmTooltip('axis'), axisPointer: { type: 'shadow' } },
      grid: { top: 24, left: 14, right: 18, bottom: 26, containLabel: true },
      xAxis: {
        type: 'category',
        data: ['累计岗位', '在招岗位', '有效坐标', '招聘单位', '覆盖城市'],
        axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
        axisLabel: warmAxisLabel({ color: '#141413' })
      },
      yAxis: {
        type: 'value',
        splitLine: warmSplitLine(),
        axisLabel: warmAxisLabel()
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 34,
          label: { show: true, position: 'top', color: '#141413', fontSize: 12, fontWeight: 600 },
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
  } finally {
    loading.value = false
  }
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  charts.forEach((c) => c.dispose())
})
</script>

<template>
  <div class="adm-dash">
    <!-- 顶部简洁工具条 -->
    <div class="dash-top-row">
      <div>
        <h2>运维概览看板</h2>
        <p>实时监控岗位库存、数据解析覆盖率、城市分布与上新趋势</p>
      </div>
      <div class="dash-top-actions">
        <button type="button" class="dt-btn" @click="router.push('/admin/sync')">
          <el-icon><Refresh /></el-icon><span>同步数据</span>
        </button>
        <button type="button" class="dt-btn primary" @click="router.push('/admin/jobs')">
          <el-icon><Plus /></el-icon><span>录入岗位</span>
        </button>
      </div>
    </div>

    <!-- 4 张高信息密度 KPI 卡（含可视化覆盖率进度条） -->
    <div v-if="dashboard?.overview" class="kpi-strip">
      <div class="k-card">
        <div class="k-head"><span>累计岗位库存</span><em>{{ dashboard.overview.totalCompanies.toLocaleString() }} 企业</em></div>
        <strong class="k-val">{{ dashboard.overview.totalJobs.toLocaleString() }}</strong>
        <div class="k-bar"><i :style="{ width: `${activeRate}%` }" class="emerald" /></div>
        <small>在招占比 {{ activeRate }}%（{{ dashboard.overview.activeJobs.toLocaleString() }} 岗）</small>
      </div>
      <div class="k-card">
        <div class="k-head"><span>有效地理坐标</span><em>{{ dashboard.overview.totalCities }} 城市</em></div>
        <strong class="k-val">{{ dashboard.overview.validGeoJobs.toLocaleString() }}</strong>
        <div class="k-bar"><i :style="{ width: `${geoRate}%` }" class="terracotta" /></div>
        <small>地图落点覆盖率 {{ geoRate }}%</small>
      </div>
      <div class="k-card">
        <div class="k-head"><span>可解析月薪样本</span><em>非面议统计</em></div>
        <strong class="k-val">{{ dashboard.overview.parsedSalaryJobs.toLocaleString() }}</strong>
        <div class="k-bar"><i :style="{ width: `${Math.max(4, salaryRate)}%` }" class="sand" /></div>
        <small>占比 {{ salaryRate }}%（其余多为面议/日薪）</small>
      </div>
      <div class="k-card clickable" @click="router.push('/admin/interviews')">
        <div class="k-head"><span>面经情报条目</span><em>可审核</em></div>
        <strong class="k-val">{{ interviewCount }}</strong>
        <div class="k-bar"><i style="width: 100%" class="ink" /></div>
        <small>点击进入查看、修改与隐藏 →</small>
      </div>
    </div>

    <!-- 2×2 ECharts 数据可视化矩阵 -->
    <el-skeleton v-if="loading" :rows="8" animated />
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
          <h3>核心城市岗位 TOP 10</h3>
          <span>重点招聘高地</span>
        </div>
        <div ref="cityRef" class="c-box tall" />
      </section>

      <section class="c-panel">
        <div class="c-head">
          <h3>平台数据规模总览</h3>
          <span>多维度健康度对账</span>
        </div>
        <div ref="qualityRef" class="c-box tall" />
      </section>
    </div>

    <!-- 底部紧凑快捷操作条（替代原本臃肿的 4 张大卡片） -->
    <div class="quick-strip">
      <span class="qs-label">快捷治理</span>
      <button type="button" class="qs-chip" @click="router.push('/admin/jobs')"><el-icon><Plus /></el-icon> 岗位管理</button>
      <button type="button" class="qs-chip" @click="router.push('/admin/interviews')"><el-icon><ChatLineSquare /></el-icon> 面经管理</button>
      <button type="button" class="qs-chip" @click="router.push('/admin/content')"><el-icon><Bell /></el-icon> 公告敏感词</button>
      <button v-if="authStore.isAdmin" type="button" class="qs-chip" @click="router.push('/admin/users')"><el-icon><User /></el-icon> 用户权限</button>
      <button v-if="authStore.isAdmin" type="button" class="qs-chip" @click="router.push('/admin/ai')"><el-icon><MagicStick /></el-icon> AI 配置</button>
    </div>
  </div>
</template>

<style scoped>
.adm-dash { display: flex; flex-direction: column; gap: 20px; }
.dash-top-row {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ji-border);
}
.dash-top-row h2 {
  margin: 0 0 6px;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.dash-top-row p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }
.dash-top-actions { display: flex; gap: 10px; }
.dt-btn {
  display: inline-flex; align-items: center; gap: 6px; height: 38px; padding: 0 16px;
  border-radius: 6px; border: 1px solid var(--ji-border-strong); background: var(--ji-surface); color: var(--ji-ink);
  font-size: 13px; font-weight: 600; cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}
.dt-btn:hover { background: var(--ji-surface-soft); }
.dt-btn.primary { background: var(--ji-ink); color: var(--ji-bg); border-color: var(--ji-ink); }
.dt-btn.primary:hover { background: var(--ji-accent); border-color: var(--ji-accent); }

.kpi-strip { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; }
.k-card {
  background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 10px; padding: 22px 24px;
  display: flex; flex-direction: column; gap: 10px;
}
.k-card.clickable { cursor: pointer; transition: border-color 0.15s ease, background-color 0.15s ease; }
.k-card.clickable:hover { border-color: var(--ji-accent); background: #FFFDFB; }
.k-head { display: flex; justify-content: space-between; align-items: center; font-size: 13px; font-weight: 500; color: var(--ji-text-secondary); }
.k-head em { font-style: normal; font-size: 12px; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }
.k-val { font-size: 38px; line-height: 1.05; font-weight: 700; letter-spacing: -0.025em; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.k-bar { height: 4px; border-radius: 2px; background: var(--ji-surface-soft); overflow: hidden; }
.k-bar i { display: block; height: 100%; border-radius: 2px; }
.k-bar i.emerald { background: #2B6B56; }
.k-bar i.terracotta { background: #C96442; }
.k-bar i.sand { background: #D49A6A; }
.k-bar i.ink { background: #141413; }
.k-card small { font-size: 12.5px; color: var(--ji-text-tertiary); }

.charts-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; }
.c-panel {
  background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 10px; padding: 22px 24px; min-width: 0;
}
.c-head { display: flex; justify-content: space-between; align-items: baseline; margin-bottom: 14px; }
.c-head h3 { margin: 0; font-size: 16px; font-weight: 600; color: var(--ji-ink); }
.c-head span { font-size: 12px; color: var(--ji-text-tertiary); }
.c-box { width: 100%; height: 300px; }
.c-box.tall { height: 340px; }

.quick-strip {
  display: flex; align-items: center; gap: 10px; flex-wrap: wrap;
  padding: 14px 20px; border-radius: 10px; background: var(--ji-surface); border: 1px solid var(--ji-border);
}
.qs-label { font-size: 12px; font-weight: 700; letter-spacing: 0.04em; color: var(--ji-text-tertiary); margin-right: 4px; }
.qs-chip {
  display: inline-flex; align-items: center; gap: 6px; height: 34px; padding: 0 14px;
  border-radius: 6px; border: 1px solid var(--ji-border-strong); background: var(--ji-bg);
  color: var(--ji-ink); font-size: 13px; font-weight: 500; cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease;
}
.qs-chip:hover { background: var(--ji-ink); color: var(--ji-bg); border-color: var(--ji-ink); }

@media (max-width: 1024px) {
  .kpi-strip, .charts-grid { grid-template-columns: 1fr 1fr; }
}
@media (max-width: 720px) {
  .kpi-strip, .charts-grid { grid-template-columns: 1fr; }
}
</style>
