<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from '@/utils/echarts'
import { Back, FullScreen, Refresh } from '@element-plus/icons-vue'
import { getMapDistributionApi, getSecurityTelemetryApi, getStatsDashboardApi, type MapDistributionResponse, type SecurityTelemetryVO } from '@/api/stats'
import { searchJobsApi } from '@/api/job'
import { adminListAuditLogsApi } from '@/api/admin'
import { useAuthStore } from '@/stores/auth'
import { detectIpGeo, type IpGeoInfo } from '@/utils/ipGeo'
import { formatDateTime } from '@/utils/format'
import BrandLogo from '@/components/BrandLogo.vue'
import type { JobVO, StatsDashboardVO } from '@/types/api'

const router = useRouter()
const authStore = useAuthStore()
const screenEl = ref<HTMLElement | null>(null)
const isFullscreen = ref(false)
const loading = ref(true)
const nowText = ref('')
const rightTopMode = ref<'category' | 'trend'>('category')

const dashboard = ref<StatsDashboardVO | null>(null)
const mapData = ref<MapDistributionResponse | null>(null)
const tickerJobs = ref<JobVO[]>([])
const ipInfo = ref<IpGeoInfo | null>(null)
const ipLoading = ref(false)
const auditTotal = ref<number | null>(null)
const auditBlocked = ref<number>(0)
const secTelemetry = ref<SecurityTelemetryVO | null>(null)
const loadError = ref<string>('')
const isHttps = computed(() => window.location.protocol === 'https:')

const ipLocationLabel = computed(() => {
  if (!ipInfo.value) return '—'
  const parts = [ipInfo.value.province, ipInfo.value.city].filter(Boolean)
  return parts.join(' · ') || ipInfo.value.country || '未知'
})

const securityChips = computed(() => {
  if (secTelemetry.value?.controls?.length) {
    return secTelemetry.value.controls.slice(0, 6).map((c) => ({
      name: c.name === 'SSRF 逐跳防护' ? 'SSRF 防护' : c.name,
      status: c.status,
      detail: c.detail,
      count: c.count7d
    }))
  }
  return [
    { name: 'SSRF 防护', status: 'ACTIVE', detail: '等待遥测连接', count: 0 },
    { name: 'AES-256-GCM', status: 'ACTIVE', detail: '等待遥测连接', count: 0 },
    { name: 'PromptGuard', status: 'ACTIVE', detail: '等待遥测连接', count: 0 },
    { name: '防爆破锁定', status: 'ACTIVE', detail: '等待遥测连接', count: 0 },
    { name: 'CSP 安全头', status: 'ACTIVE', detail: '等待遥测连接', count: 0 },
    { name: 'JWT 黑名单', status: 'ACTIVE', detail: '等待遥测连接', count: 0 }
  ]
})

const mapRef = ref<HTMLElement | null>(null)
const cityTopRef = ref<HTMLElement | null>(null)
const compTypeRef = ref<HTMLElement | null>(null)
const rightTopRef = ref<HTMLElement | null>(null)
const skillRef = ref<HTMLElement | null>(null)

const charts: echarts.ECharts[] = []
let clockTimer = 0
let refreshTimer = 0

function updateClock() {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, '0')
  nowText.value = `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}

const avgSalaryLabel = computed(() => {
  const list = (dashboard.value?.citySalaryTop || []).filter((c) => c.avgSalary && Number(c.avgSalary) > 0)
  if (!list.length) return '面议'
  const avg = list.reduce((acc, c) => acc + Number(c.avgSalary || 0), 0) / list.length
  return `¥${(avg / 1000).toFixed(1)}K`
})

const kpis = computed(() => {
  const ov = dashboard.value?.overview
  return [
    { label: '在招岗位总量', val: ov?.activeJobs ?? 0, unit: '岗', sub: `累计核验 ${ov?.totalJobs?.toLocaleString('zh-CN') ?? 0} 条`, accent: true },
    { label: '覆盖招聘企业', val: ov?.totalCompanies ?? 0, unit: '家', sub: '均完成行业标准归类', accent: false },
    { label: '覆盖全国城市', val: ov?.totalCities ?? 0, unit: '城', sub: `含 ${ov?.validGeoJobs?.toLocaleString('zh-CN') ?? 0} 条精准坐标`, accent: false },
    { label: '今日新增收录', val: ov?.todayNewJobs ?? 0, unit: '条', sub: '每日 03:00 自动增量同步', accent: false },
    { label: '样本参考均薪', val: avgSalaryLabel.value, unit: '/月', sub: `有效解析 ${ov?.parsedSalaryJobs?.toLocaleString('zh-CN') ?? 0} 条样本`, accent: false }
  ]
})

function disposeCharts() {
  while (charts.length) {
    charts.pop()?.dispose()
  }
}

function makeChart(el: HTMLElement | null, option: echarts.EChartsOption, onClick?: (p: any) => void) {
  if (!el) return
  const inst = echarts.init(el)
  inst.setOption(option)
  if (onClick) inst.on('click', onClick)
  charts.push(inst)
}

async function ensureChinaGeo() {
  if (echarts.getMap('china')) return true
  try {
    const resp = await fetch('/geo/china.json')
    if (!resp.ok) return false
    const geo = await resp.json()
    echarts.registerMap('china', geo)
    return true
  } catch {
    return false
  }
}

function renderRightTopChart() {
  const d = dashboard.value
  if (!d || !rightTopRef.value) return
  const existing = echarts.getInstanceByDom(rightTopRef.value)
  if (existing) {
    existing.dispose()
    const idx = charts.indexOf(existing)
    if (idx >= 0) charts.splice(idx, 1)
  }

  if (rightTopMode.value === 'trend' && (d.dailyTrend || []).length > 0) {
    const trendRows = d.dailyTrend || []
    makeChart(rightTopRef.value, {
      grid: { left: 46, right: 18, top: 18, bottom: 26 },
      tooltip: {
        trigger: 'axis',
        backgroundColor: '#141413',
        borderColor: '#141413',
        textStyle: { color: '#faf9f5', fontSize: 12 }
      },
      xAxis: {
        type: 'category',
        data: trendRows.map((r) => String(r.date).slice(5)),
        axisLine: { lineStyle: { color: 'rgba(20,20,19,0.12)' } },
        axisLabel: { color: '#5e5d59', fontSize: 11 }
      },
      yAxis: {
        type: 'value',
        axisLabel: { color: '#87867f', fontSize: 10.5 },
        splitLine: { lineStyle: { color: 'rgba(20,20,19,0.06)' } }
      },
      series: [
        {
          name: '收录岗位',
          type: 'line',
          smooth: true,
          symbol: 'circle',
          symbolSize: 6,
          data: trendRows.map((r) => r.count),
          lineStyle: { color: '#c96442', width: 2.4 },
          itemStyle: { color: '#c96442' },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(201,100,66,0.22)' },
              { offset: 1, color: 'rgba(201,100,66,0.01)' }
            ])
          }
        }
      ]
    })
  } else {
    const cats = [...(d.categoryDistribution || [])].slice(0, 8).reverse()
    makeChart(
      rightTopRef.value,
      {
        grid: { left: 72, right: 26, top: 10, bottom: 22 },
        tooltip: {
          trigger: 'axis',
          axisPointer: { type: 'shadow' },
          backgroundColor: '#141413',
          borderColor: '#141413',
          textStyle: { color: '#faf9f5', fontSize: 12 }
        },
        xAxis: {
          type: 'value',
          axisLabel: { color: '#87867f', fontSize: 10 },
          splitLine: { lineStyle: { color: 'rgba(20,20,19,0.06)' } }
        },
        yAxis: {
          type: 'category',
          data: cats.map((c) => c.name),
          axisLabel: { color: '#3f3e3b', fontSize: 11 },
          axisLine: { show: false },
          axisTick: { show: false }
        },
        series: [
          {
            name: '在招岗位',
            type: 'bar',
            barMaxWidth: 13,
            data: cats.map((c) => c.value),
            itemStyle: {
              borderRadius: [0, 5, 5, 0],
              color: '#c96442'
            }
          }
        ]
      },
      (p) => router.push({ path: '/jobs', query: { category: String(p.name) } })
    )
  }
}

function switchRightTop(mode: 'category' | 'trend') {
  rightTopMode.value = mode
  nextTick(renderRightTopChart)
}

async function renderAllCharts() {
  disposeCharts()
  const d = dashboard.value
  if (!d) return

  // 1. 热门城市岗位密度 Top 10（附均薪提示，避免仅 3 条数据的空旷问题）
  const citySalaryMap = new Map<string, number>()
  for (const cs of d.citySalaryTop || []) {
    if (cs.avgSalary && Number(cs.avgSalary) > 0) {
      citySalaryMap.set(cs.name, Number(cs.avgSalary))
    }
  }
  const cityRows = [...(d.cityTop15 || [])].slice(0, 10).reverse()
  makeChart(
    cityTopRef.value,
    {
      grid: { left: 52, right: 36, top: 8, bottom: 22 },
      tooltip: {
        trigger: 'axis',
        axisPointer: { type: 'shadow' },
        backgroundColor: '#141413',
        borderColor: '#141413',
        textStyle: { color: '#faf9f5', fontSize: 12 },
        formatter: (params: any) => {
          const item = Array.isArray(params) ? params[0] : params
          const sal = citySalaryMap.get(item.name)
          return `${item.name}<br/>在招岗位：<b>${item.value}</b>${sal ? `<br/>参考均薪：<b>¥${(sal / 1000).toFixed(1)}K/月</b>` : ''}`
        }
      },
      xAxis: {
        type: 'value',
        axisLabel: { color: '#87867f', fontSize: 10 },
        splitLine: { lineStyle: { color: 'rgba(20,20,19,0.06)' } }
      },
      yAxis: {
        type: 'category',
        data: cityRows.map((r) => r.name),
        axisLabel: { color: '#141413', fontSize: 11.5, fontWeight: 500 },
        axisLine: { show: false },
        axisTick: { show: false }
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 13,
          data: cityRows.map((r, i) => ({
            value: r.value,
            itemStyle: {
              borderRadius: [0, 5, 5, 0],
              color: i >= cityRows.length - 3 ? '#141413' : '#9c988f'
            }
          }))
        }
      ]
    },
    (p) => router.push({ path: '/jobs', query: { city: String(p.name) } })
  )

  // 2. 用人单位性质分布（品牌暖色盘）
  const typeRows = (d.companyTypeDistribution || []).slice(0, 6)
  makeChart(compTypeRef.value, {
    tooltip: {
      trigger: 'item',
      backgroundColor: '#141413',
      borderColor: '#141413',
      textStyle: { color: '#faf9f5', fontSize: 12 },
      formatter: '{b}: {c} 岗 ({d}%)'
    },
    legend: {
      bottom: 0,
      itemWidth: 9,
      itemHeight: 9,
      textStyle: { color: '#5e5d59', fontSize: 11 }
    },
    series: [
      {
        type: 'pie',
        radius: ['46%', '72%'],
        center: ['50%', '43%'],
        itemStyle: { borderRadius: 5, borderColor: '#ffffff', borderWidth: 2 },
        label: { show: false },
        color: ['#141413', '#c96442', '#0f766e', '#d49a6a', '#64748b', '#a8a29e'],
        data: typeRows.map((r) => ({ name: r.name, value: r.value }))
      }
    ]
  })

  // 3. 右上：岗位类别分布 / 趋势切换
  renderRightTopChart()

  // 4. 高频核心技能 Top 10
  const skills = [...(d.skillWordCloud || [])].slice(0, 10).reverse()
  makeChart(
    skillRef.value,
    {
      grid: { left: 72, right: 26, top: 8, bottom: 22 },
      tooltip: {
        trigger: 'axis',
        axisPointer: { type: 'shadow' },
        backgroundColor: '#141413',
        borderColor: '#141413',
        textStyle: { color: '#faf9f5', fontSize: 12 }
      },
      xAxis: {
        type: 'value',
        axisLabel: { color: '#87867f', fontSize: 10 },
        splitLine: { lineStyle: { color: 'rgba(20,20,19,0.06)' } }
      },
      yAxis: {
        type: 'category',
        data: skills.map((s) => s.name),
        axisLabel: { color: '#3f3e3b', fontSize: 11 },
        axisLine: { show: false },
        axisTick: { show: false }
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 13,
          data: skills.map((s) => s.value),
          itemStyle: {
            borderRadius: [0, 5, 5, 0],
            color: '#0f766e'
          }
        }
      ]
    },
    (p) => router.push({ path: '/jobs', query: { keyword: String(p.name) } })
  )

  // 5. 全国热力分布地图（放大布局 + 分档暖纸陶土色阶，避免极值压平其他省份）
  const geoOk = await ensureChinaGeo()
  if (geoOk && mapRef.value) {
    const provCounts = mapData.value?.provinceCounts || {}
    const provPoints = Object.entries(provCounts).map(([name, value]) => ({
      name,
      value: Number(value || 0)
    }))
    makeChart(
      mapRef.value,
      {
        tooltip: {
          trigger: 'item',
          backgroundColor: '#141413',
          borderColor: '#141413',
          borderWidth: 0,
          padding: [8, 12],
          extraCssText: 'box-shadow:0 8px 24px rgba(20,20,19,0.22);border-radius:10px;',
          textStyle: { color: '#faf9f5', fontSize: 12 },
          formatter: (p: any) => `${p.name}<br/>在招岗位：<b>${p.value || 0}</b>`
        },
        visualMap: {
          type: 'piecewise',
          left: 12,
          bottom: 10,
          itemWidth: 12,
          itemHeight: 10,
          itemGap: 5,
          textStyle: { color: '#5e5d59', fontSize: 10.5 },
          pieces: [
            { min: 1000, label: '1000+', color: '#8f3d22' },
            { min: 400, max: 999, label: '400–999', color: '#c96442' },
            { min: 150, max: 399, label: '150–399', color: '#de8b6b' },
            { min: 50, max: 149, label: '50–149', color: '#ebb69f' },
            { min: 1, max: 49, label: '1–49', color: '#f5dcd0' },
            { value: 0, label: '0', color: '#f2f0ea' }
          ]
        },
        series: [
          {
            name: '校招热度',
            type: 'map',
            map: 'china',
            roam: true,
            scaleLimit: { min: 1, max: 5 },
            layoutCenter: ['50%', '52%'],
            layoutSize: '118%',
            itemStyle: {
              areaColor: '#f2f0ea',
              borderColor: '#ffffff',
              borderWidth: 1.15
            },
            emphasis: {
              label: { show: true, color: '#ffffff', fontSize: 11, fontWeight: 600 },
              itemStyle: { areaColor: '#141413', borderColor: '#141413' }
            },
            data: provPoints
          }
        ]
      },
      (p) => {
        if (p?.name) router.push({ path: '/map' })
      }
    )
  }
}

async function loadIpAndSecurity(forceIp = false) {
  ipLoading.value = true
  try {
    ipInfo.value = await detectIpGeo(forceIp)
  } catch {
    ipInfo.value = null
  } finally {
    ipLoading.value = false
  }
  try {
    secTelemetry.value = await getSecurityTelemetryApi()
  } catch {
    secTelemetry.value = null
  }
  if (authStore.isAdmin) {
    try {
      const logs = await adminListAuditLogsApi(1, 50)
      auditTotal.value = logs.total
      auditBlocked.value = (logs.records || []).filter((r) => r.result === 'BLOCKED' || r.result === 'FAIL').length
    } catch {
      auditTotal.value = null
    }
  }
}

async function loadData() {
  loading.value = true
  loadError.value = ''
  loadIpAndSecurity(false)
  try {
    const [d, m, j] = await Promise.all([
      getStatsDashboardApi(),
      getMapDistributionApi({}),
      searchJobsApi({ status: 'ACTIVE', page: 1, size: 14, sortBy: 'verified_desc' })
    ])
    dashboard.value = d
    mapData.value = m
    tickerJobs.value = j.records
    loading.value = false
    await nextTick()
    await renderAllCharts()
  } catch (err: any) {
    const status = err?.response?.status
    loadError.value = status === 401
      ? '认证已失效，请重新登录后查看大屏实时数据'
      : '大屏数据暂未加载成功，请检查后端服务状态后重试'
  } finally {
    loading.value = false
  }
}

async function toggleFullscreen() {
  try {
    if (!document.fullscreenElement) {
      await (screenEl.value || document.documentElement).requestFullscreen()
      isFullscreen.value = true
    } else {
      await document.exitFullscreen()
      isFullscreen.value = false
    }
  } catch {
    // ignore unsupported fullscreen
  }
}

function onFullscreenChange() {
  isFullscreen.value = Boolean(document.fullscreenElement)
  window.setTimeout(() => charts.forEach((c) => c.resize()), 120)
}

let resizeRafId = 0

function handleResize() {
  if (resizeRafId) return
  resizeRafId = window.requestAnimationFrame(() => {
    resizeRafId = 0
    charts.forEach((c) => c.resize())
  })
}

function handleVisibilityChange() {
  if (!document.hidden) {
    updateClock()
  }
}

onMounted(() => {
  updateClock()
  clockTimer = window.setInterval(() => {
    if (!document.hidden) updateClock()
  }, 1000)
  refreshTimer = window.setInterval(() => {
    if (!document.hidden) loadData()
  }, 120_000)
  window.addEventListener('resize', handleResize)
  document.addEventListener('fullscreenchange', onFullscreenChange)
  document.addEventListener('visibilitychange', handleVisibilityChange)
  loadData()
})

onUnmounted(() => {
  if (resizeRafId) window.cancelAnimationFrame(resizeRafId)
  window.clearInterval(clockTimer)
  window.clearInterval(refreshTimer)
  window.removeEventListener('resize', handleResize)
  document.removeEventListener('fullscreenchange', onFullscreenChange)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  disposeCharts()
})
</script>

<template>
  <div ref="screenEl" class="data-screen">
    <!-- 顶部极简暖纸指挥栏 -->
    <header class="ds-header">
      <div class="dsh-left">
        <button type="button" class="ds-btn" @click="router.push('/analysis')">
          <el-icon><Back /></el-icon>
          <span>返回工作台</span>
        </button>
        <div class="dsh-brand">
          <BrandLogo :size="24" :show-badge="false" />
          <strong>JobInsight · 全国校招就业态势大屏</strong>
        </div>
        <span class="ds-live"><i /> 实时核验直连</span>
      </div>

      <div class="dsh-right">
        <span class="ds-updated">更新于 {{ formatDateTime(dashboard?.overview?.dataUpdatedAt) }}</span>
        <span class="ds-clock">{{ nowText }}</span>
        <button type="button" class="ds-btn icon-only" title="刷新数据" @click="loadData">
          <el-icon><Refresh /></el-icon>
        </button>
        <button type="button" class="ds-btn primary" @click="toggleFullscreen">
          <el-icon><FullScreen /></el-icon>
          <span>{{ isFullscreen ? '退出全屏' : '全屏演示' }}</span>
        </button>
      </div>
    </header>

    <!-- 5 项核心指标卡 -->
    <div v-if="loadError" class="ds-error-banner">
      <span>{{ loadError }}</span>
      <button type="button" class="ds-btn" @click="loadData">重新加载</button>
    </div>
    <section class="ds-kpis">
      <div v-for="k in kpis" :key="k.label" class="kpi-tile" :class="{ accent: k.accent }">
        <span class="kt-label">{{ k.label }}</span>
        <div class="kt-val">
          <strong>{{ typeof k.val === 'number' ? k.val.toLocaleString('zh-CN') : k.val }}</strong>
          <em>{{ k.unit }}</em>
        </div>
        <small class="kt-sub">{{ k.sub }}</small>
      </div>
    </section>

    <!-- 三栏等高 Bento 舞台 -->
    <main class="ds-grid">
      <section class="ds-col">
        <div class="panel">
          <div class="panel-head">
            <span class="panel-title">热门城市岗位密度 Top 10</span>
            <span class="panel-badge">可点击</span>
          </div>
          <div ref="cityTopRef" class="chart-fill" />
        </div>
        <div class="panel">
          <div class="panel-head">
            <span class="panel-title">用人单位性质结构</span>
            <span class="panel-hint">央国企 / 民企 / 事业 / 银行</span>
          </div>
          <div ref="compTypeRef" class="chart-fill" />
        </div>
      </section>

      <section class="ds-col center">
        <div class="panel map-panel">
          <div class="panel-head">
            <span class="panel-title">全国省市校招岗位热度分布</span>
            <button type="button" class="panel-link" @click="router.push('/map')">进入交互地图 →</button>
          </div>
          <div ref="mapRef" class="chart-fill" />
        </div>

        <div class="center-bottom-split">
          <div class="panel ticker-panel">
            <div class="panel-head">
              <span class="panel-title">最新核验岗位播报</span>
              <span class="panel-hint">悬停暂停</span>
            </div>
            <div class="ticker-window">
              <div class="ticker-track">
                <div
                  v-for="(job, idx) in [...tickerJobs, ...tickerJobs]"
                  :key="`${job.id}-${idx}`"
                  class="ticker-row"
                  @click="router.push(`/jobs/${job.id}`)"
                >
                  <span class="tr-comp">{{ job.companyName }}</span>
                  <span class="tr-title">{{ job.title }}</span>
                  <span class="tr-sal">{{ job.salaryRaw || '面议' }}</span>
                </div>
              </div>
            </div>
          </div>

          <div class="panel sec-panel">
            <div class="panel-head">
              <span class="panel-title">终端 IP 与安全态势</span>
              <button type="button" class="panel-link" @click="loadIpAndSecurity(true)">
                {{ ipLoading ? '探测中…' : '刷新 IP' }}
              </button>
            </div>
            <div class="sec-ip-grid">
              <div class="sip-cell">
                <span>访问 IP</span>
                <code>{{ ipInfo?.ip || '探测中' }}</code>
              </div>
              <div class="sip-cell">
                <span>归属城市</span>
                <strong>{{ ipLocationLabel }}</strong>
              </div>
              <div class="sip-cell">
                <span>网络/协议</span>
                <strong>{{ ipInfo?.isp || (ipInfo?.isPrivate ? '局域网' : '公网') }} · {{ isHttps ? 'HTTPS' : 'HTTP' }}</strong>
              </div>
              <div class="sip-cell">
                <span>安全审计</span>
                <strong v-if="secTelemetry" :title="`今日审计 ${secTelemetry.todayAuditTotal} 条 · 今日拦截 ${secTelemetry.todayBlockedTotal} 条 · 7日 Prompt/SSRF/锁定 ${secTelemetry.promptInjectionBlocked7d}/${secTelemetry.ssrfBlocked7d}/${secTelemetry.loginLocked7d}`">
                  今日 {{ secTelemetry.todayAuditTotal }} <em class="sip-warn">· 拦截 {{ secTelemetry.todayBlockedTotal }}</em>
                </strong>
                <strong v-else-if="auditTotal !== null" :title="`审计总数 ${auditTotal} 条，近 50 条中拦截/失败 ${auditBlocked} 条`">
                  {{ auditTotal }} 条 <em class="sip-warn">· 拦截 {{ auditBlocked }}</em>
                </strong>
                <strong v-else>RBAC / 留痕启用</strong>
              </div>
            </div>
            <div class="sec-chips">
              <span
                v-for="chk in securityChips"
                :key="chk.name"
                class="sec-chip"
                :class="{ derived: chk.status === 'DERIVED' }"
                :title="chk.detail"
              >
                <i /> {{ chk.name }}<em v-if="chk.count > 0" class="chip-cnt">{{ chk.count }}</em>
              </span>
            </div>
          </div>
        </div>
      </section>

      <section class="ds-col">
        <div class="panel">
          <div class="panel-head">
            <span class="panel-title">{{ rightTopMode === 'category' ? '岗位类别供给排行' : '近期岗位收录趋势' }}</span>
            <div class="mini-tabs">
              <button type="button" :class="{ active: rightTopMode === 'category' }" @click="switchRightTop('category')">类别</button>
              <button type="button" :class="{ active: rightTopMode === 'trend' }" @click="switchRightTop('trend')">趋势</button>
            </div>
          </div>
          <div ref="rightTopRef" class="chart-fill" />
        </div>
        <div class="panel">
          <div class="panel-head">
            <span class="panel-title">高频核心技能需求 Top 10</span>
            <span class="panel-badge">可点击</span>
          </div>
          <div ref="skillRef" class="chart-fill" />
        </div>
      </section>
    </main>
  </div>
</template>

<style scoped>
/* Anthropic 暖纸 × 暗黑终端 态势大屏（桌面端锁定 100vh 一屏无滚动） */
.data-screen {
  height: 100vh;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px 20px 14px;
  background: var(--ji-bg, #faf9f5);
  color: var(--ji-ink, #141413);
}

.ds-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 9px 18px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.09);
  flex-shrink: 0;
}
.dsh-left, .dsh-right { display: flex; align-items: center; gap: 12px; min-width: 0; }
.dsh-brand { display: inline-flex; align-items: center; gap: 10px; min-width: 0; }
.dsh-brand strong {
  font-family: var(--ji-font-serif);
  font-size: 18px;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: #141413;
  white-space: nowrap;
}
.ds-live {
  display: inline-flex; align-items: center; gap: 6px;
  font-family: var(--ji-font-mono);
  font-size: 12px; font-weight: 600; color: #2b6b56;
  padding: 3px 9px; border-radius: 4px;
  background: rgba(43, 107, 86, 0.08); border: 1px solid rgba(43, 107, 86, 0.2);
  white-space: nowrap;
}
.ds-live i {
  width: 6px; height: 6px; border-radius: 50%; background: #2b6b56;
  box-shadow: 0 0 0 3px rgba(43, 107, 86, 0.18);
}
.ds-updated { font-size: 12.5px; color: #7a7870; white-space: nowrap; }
.ds-clock {
  font-family: var(--ji-font-mono);
  font-size: 13px; font-weight: 600; color: #141413;
  padding: 5px 11px; border-radius: 6px; background: #f3f1ea;
  white-space: nowrap; font-variant-numeric: tabular-nums;
}
.ds-btn {
  display: inline-flex; align-items: center; gap: 6px; height: 34px; padding: 0 13px;
  border-radius: 6px; border: 1px solid rgba(20, 20, 19, 0.14);
  background: #faf9f5; color: #141413; font-size: 13px; font-weight: 500;
  cursor: pointer; white-space: nowrap; transition: all 0.15s ease;
}
.ds-btn.icon-only { width: 34px; padding: 0; justify-content: center; }
.ds-btn:hover { border-color: #141413; background: #ffffff; }
.ds-btn.primary { background: #141413; border-color: #141413; color: #faf9f5; font-weight: 600; }
.ds-btn.primary:hover { background: #c96442; border-color: #c96442; }

/* 5 项 KPI 细线矩阵 */
.ds-kpis {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  background: #ffffff;
  border-radius: 10px;
  border: 1px solid rgba(20, 20, 19, 0.09);
  overflow: hidden;
  flex-shrink: 0;
}
.kpi-tile {
  padding: 11px 18px;
  border-right: 1px solid rgba(20, 20, 19, 0.08);
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.kpi-tile:last-child { border-right: 0; }
.kpi-tile.accent {
  background: #fbf5f0;
}
.kt-label { font-size: 12.5px; font-weight: 500; color: #575651; }
.kt-val { display: flex; align-items: baseline; gap: 5px; }
.kt-val strong {
  font-size: clamp(24px, 2vw, 32px);
  font-weight: 600;
  letter-spacing: -0.03em;
  color: #141413;
  font-variant-numeric: tabular-nums;
  line-height: 1.08;
}
.kpi-tile.accent .kt-val strong { color: #c96442; }
.kt-val em { font-style: normal; font-size: 12.5px; color: #7a7870; }
.kt-sub { font-size: 11.5px; color: #7a7870; }

/* 主三栏 Bento（严格自适应剩余视口高度，不产生纵向滚动） */
.ds-grid {
  flex: 1;
  min-height: 0;
  overflow: hidden;
  display: grid;
  grid-template-columns: 0.94fr 1.68fr 0.94fr;
  gap: 10px;
}
.ds-col {
  display: grid;
  grid-template-rows: 1.08fr 0.92fr;
  gap: 10px;
  min-height: 0;
}
.ds-col.center {
  grid-template-rows: 1.48fr 1fr;
}
.center-bottom-split {
  display: grid;
  grid-template-columns: 1.04fr 1fr;
  gap: 10px;
  min-height: 0;
}
.panel {
  display: flex;
  flex-direction: column;
  padding: 12px 16px 10px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.09);
  min-height: 0;
  overflow: hidden;
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
  flex-shrink: 0;
}
.panel-title {
  font-size: 14.5px;
  font-weight: 600;
  color: #141413;
  padding-left: 10px;
  border-left: 3px solid #c96442;
}
.panel-badge {
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 4px;
  background: #f3f1ea;
  color: #575651;
}
.panel-hint { font-size: 12px; color: #7a7870; }
.panel-link {
  border: 0; background: transparent; color: #c96442;
  font-size: 12.5px; font-weight: 600; cursor: pointer; padding: 0;
}
.panel-link:hover { text-decoration: underline; }
.mini-tabs {
  display: inline-flex; padding: 2px; border-radius: 6px;
  background: #f3f1ea; gap: 2px;
}
.mini-tabs button {
  border: 0; background: transparent; padding: 3px 10px; border-radius: 4px;
  font-size: 12px; color: #575651; cursor: pointer;
}
.mini-tabs button.active { background: #141413; color: #faf9f5; font-weight: 600; }

.chart-fill { flex: 1; min-height: 0; width: 100%; }

/* 滚动播报条 */
.ticker-window { flex: 1; overflow: hidden; position: relative; }
.ticker-track { display: flex; flex-direction: column; gap: 6px; animation: tickerScroll 28s linear infinite; }
.ticker-window:hover .ticker-track { animation-play-state: paused; }
.ticker-row {
  display: grid;
  grid-template-columns: 1fr 1.35fr 0.65fr;
  gap: 10px;
  align-items: center;
  padding: 8px 12px;
  border-radius: 6px;
  background: #faf9f5;
  border: 1px solid rgba(20, 20, 19, 0.06);
  font-size: 13px;
  cursor: pointer;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.ticker-row:hover {
  background: #ffffff;
  border-color: rgba(201, 100, 66, 0.45);
}
.tr-comp { color: #141413; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tr-title { color: #575651; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tr-sal { color: #b85334; font-family: var(--ji-font-mono); font-weight: 600; text-align: right; font-size: 12.5px; white-space: nowrap; }

/* 高对比暗黑终端安全面板（Anthropic 终端锚点） */
.sec-panel {
  gap: 8px;
  padding: 12px 14px;
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}
.sec-panel .panel-head { margin-bottom: 0; }
.sec-panel .panel-title { color: #faf9f5; border-left-color: #c96442; }
.sec-panel .panel-link { color: #f4b084; }
.sec-ip-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
  flex: 1;
  min-height: 0;
}
.sip-cell {
  padding: 6px 9px;
  border-radius: 6px;
  background: #1e1d1b;
  border: 1px solid rgba(250, 249, 245, 0.08);
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 2px;
  min-width: 0;
}
.sip-cell span { font-size: 11.5px; line-height: 1.25; color: #a8a69e; }
.sip-cell strong {
  font-size: 13px;
  line-height: 1.35;
  font-weight: 600;
  color: #faf9f5;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sip-cell code {
  font-family: var(--ji-font-mono);
  font-size: 13px;
  line-height: 1.35;
  font-weight: 700;
  color: #f4b084;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sip-warn { font-style: normal; color: #f4b084; font-weight: 600; }
.sec-chips {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 6px;
  flex-shrink: 0;
}
.sec-chip {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  padding: 5px 6px;
  border-radius: 4px;
  background: rgba(250, 249, 245, 0.06);
  border: 1px solid rgba(250, 249, 245, 0.12);
  color: #e2dfd7;
  font-size: 11.5px;
  font-weight: 500;
  line-height: 1.2;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.sec-chip i { width: 5px; height: 5px; border-radius: 50%; background: #c96442; flex-shrink: 0; }
.sec-chip.derived {
  background: rgba(201, 100, 66, 0.16);
  border-color: rgba(201, 100, 66, 0.32);
  color: #f4b084;
}
.sec-chip.derived i { background: #f4b084; }
.chip-cnt {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 700;
  color: #f4b084;
  margin-left: 2px;
}
.ds-error-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 16px;
  border-radius: 8px;
  background: #fbf2ec;
  border: 1px solid rgba(201, 100, 66, 0.3);
  color: #9e4326;
  font-size: 13px;
  flex-shrink: 0;
}
@keyframes tickerScroll {
  0% { transform: translateY(0); }
  100% { transform: translateY(-50%); }
}

@media (max-width: 1120px) {
  .data-screen { height: auto; min-height: 100vh; overflow-y: auto; }
  .ds-header { flex-wrap: wrap; }
  .ds-kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .kpi-tile { border-bottom: 1px solid rgba(20, 20, 19, 0.08); }
  .ds-grid, .center-bottom-split { grid-template-columns: 1fr; overflow: visible; }
  .ds-col, .ds-col.center { grid-template-rows: auto auto; }
  .panel { min-height: 280px; }
  .chart-fill { min-height: 210px; }
}
</style>
