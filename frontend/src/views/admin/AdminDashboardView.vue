<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from '@/utils/echarts'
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
      tooltip: { trigger: 'axis' },
      grid: { top: 18, left: 16, right: 20, bottom: 26, containLabel: true },
      xAxis: {
        type: 'category',
        boundaryGap: false,
        data: trendRows.map((t) => String(t.date || '').slice(5)),
        axisLine: { lineStyle: { color: 'rgba(20,20,19,0.1)' } },
        axisLabel: { color: '#87867f', fontSize: 11 }
      },
      yAxis: {
        type: 'value',
        splitLine: { lineStyle: { color: 'rgba(20,20,19,0.06)' } },
        axisLabel: { color: '#87867f', fontSize: 11 }
      },
      series: [
        {
          name: '每日新增岗位',
          type: 'line',
          smooth: true,
          symbol: 'circle',
          symbolSize: 6,
          lineStyle: { width: 2.5, color: '#c96442' },
          itemStyle: { color: '#c96442' },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(201,100,66,0.28)' },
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
      tooltip: { trigger: 'item', formatter: '{b}: {c} 岗 ({d}%)' },
      legend: { bottom: 0, itemWidth: 10, itemHeight: 10, textStyle: { color: '#5e5d59', fontSize: 11.5 } },
      color: ['#141413', '#c96442', '#0f766e', '#2563eb', '#b45309', '#9c9a92'],
      series: [
        {
          type: 'pie',
          radius: ['46%', '72%'],
          center: ['50%', '43%'],
          itemStyle: { borderRadius: 5, borderColor: '#ffffff', borderWidth: 2 },
          label: { show: false },
          data: typeRows.map((x) => ({ name: x.name, value: x.value }))
        }
      ]
    })

    // 3. 核心城市在招岗位 Top 10 横向柱图
    const cityRows = (d.cityTop15 || []).slice(0, 10).reverse()
    initChart(cityRef.value, {
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { top: 10, left: 10, right: 28, bottom: 16, containLabel: true },
      xAxis: {
        type: 'value',
        splitLine: { lineStyle: { color: 'rgba(20,20,19,0.06)' } },
        axisLabel: { color: '#87867f', fontSize: 11 }
      },
      yAxis: {
        type: 'category',
        data: cityRows.map((c) => c.name),
        axisLine: { show: false },
        axisTick: { show: false },
        axisLabel: { color: '#141413', fontSize: 12 }
      },
      series: [
        {
          name: '在招岗位数',
          type: 'bar',
          barMaxWidth: 16,
          itemStyle: { color: '#141413', borderRadius: [0, 5, 5, 0] },
          label: { show: true, position: 'right', color: '#5e5d59', fontSize: 11 },
          data: cityRows.map((c) => Number(c.value || 0))
        }
      ]
    })

    // 4. 数据质量与结构完整度柱图
    initChart(qualityRef.value, {
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      grid: { top: 20, left: 14, right: 18, bottom: 26, containLabel: true },
      xAxis: {
        type: 'category',
        data: ['累计岗位', '在招岗位', '有效坐标', '招聘单位', '覆盖城市'],
        axisLine: { lineStyle: { color: 'rgba(20,20,19,0.1)' } },
        axisLabel: { color: '#5e5d59', fontSize: 11.5 }
      },
      yAxis: {
        type: 'value',
        splitLine: { lineStyle: { color: 'rgba(20,20,19,0.06)' } },
        axisLabel: { color: '#87867f', fontSize: 11 }
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 32,
          label: { show: true, position: 'top', color: '#141413', fontSize: 11, fontWeight: 600 },
          data: [
            { value: o.totalJobs, itemStyle: { color: '#141413', borderRadius: [6, 6, 0, 0] } },
            { value: o.activeJobs, itemStyle: { color: '#0f766e', borderRadius: [6, 6, 0, 0] } },
            { value: o.validGeoJobs, itemStyle: { color: '#c96442', borderRadius: [6, 6, 0, 0] } },
            { value: o.totalCompanies, itemStyle: { color: '#2563eb', borderRadius: [6, 6, 0, 0] } },
            { value: o.totalCities, itemStyle: { color: '#b45309', borderRadius: [6, 6, 0, 0] } }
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
        <div class="k-bar"><i :style="{ width: `${Math.max(4, salaryRate)}%` }" class="blue" /></div>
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
.adm-dash { display: flex; flex-direction: column; gap: 16px; }
.dash-top-row { display: flex; justify-content: space-between; align-items: flex-end; gap: 12px; flex-wrap: wrap; }
.dash-top-row h2 { margin: 0 0 3px; font-size: 20px; font-weight: 700; color: #141413; }
.dash-top-row p { margin: 0; font-size: 13px; color: #5e5d59; }
.dash-top-actions { display: flex; gap: 8px; }
.dt-btn {
  display: inline-flex; align-items: center; gap: 6px; height: 34px; padding: 0 13px;
  border-radius: 8px; border: 1px solid rgba(20,20,19,0.12); background: #fff; color: #141413;
  font-size: 12.5px; font-weight: 600; cursor: pointer;
}
.dt-btn:hover { background: #f2f0ea; }
.dt-btn.primary { background: #141413; color: #faf9f5; border-color: #141413; }
.dt-btn.primary:hover { background: #c96442; border-color: #c96442; }

.kpi-strip { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.k-card {
  background: #ffffff; border: 1px solid rgba(20,20,19,0.085); border-radius: 14px; padding: 16px 18px;
  display: flex; flex-direction: column; gap: 7px;
}
.k-card.clickable { cursor: pointer; transition: border-color 0.15s ease; }
.k-card.clickable:hover { border-color: #c96442; }
.k-head { display: flex; justify-content: space-between; align-items: center; font-size: 12px; color: #5e5d59; }
.k-head em { font-style: normal; font-size: 11px; color: #87867f; }
.k-val { font-size: 28px; line-height: 1.05; font-weight: 700; color: #141413; font-variant-numeric: tabular-nums; }
.k-bar { height: 5px; border-radius: 999px; background: #f2f0ea; overflow: hidden; }
.k-bar i { display: block; height: 100%; border-radius: 999px; }
.k-bar i.emerald { background: #0f766e; }
.k-bar i.terracotta { background: #c96442; }
.k-bar i.blue { background: #2563eb; }
.k-bar i.ink { background: #141413; }
.k-card small { font-size: 11.5px; color: #87867f; }

.charts-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.c-panel {
  background: #ffffff; border: 1px solid rgba(20,20,19,0.085); border-radius: 14px; padding: 16px 18px; min-width: 0;
}
.c-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.c-head h3 { margin: 0; font-size: 14.5px; font-weight: 700; color: #141413; }
.c-head span { font-size: 11px; color: #87867f; }
.c-box { width: 100%; height: 220px; }
.c-box.tall { height: 250px; }

.quick-strip {
  display: flex; align-items: center; gap: 8px; flex-wrap: wrap;
  padding: 12px 16px; border-radius: 12px; background: #ffffff; border: 1px solid rgba(20,20,19,0.08);
}
.qs-label { font-size: 11.5px; font-weight: 700; color: #87867f; margin-right: 4px; }
.qs-chip {
  display: inline-flex; align-items: center; gap: 5px; height: 30px; padding: 0 12px;
  border-radius: 999px; border: 1px solid rgba(20,20,19,0.1); background: #faf9f5;
  color: #141413; font-size: 12px; font-weight: 500; cursor: pointer;
}
.qs-chip:hover { background: #141413; color: #faf9f5; border-color: #141413; }

@media (max-width: 1024px) {
  .kpi-strip, .charts-grid { grid-template-columns: 1fr 1fr; }
}
@media (max-width: 720px) {
  .kpi-strip, .charts-grid { grid-template-columns: 1fr; }
}
</style>
