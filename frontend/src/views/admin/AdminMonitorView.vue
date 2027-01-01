<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import * as echarts from '@/utils/echarts'
import { JI_CHART_COLORS, warmAxisLabel, warmSplitLine, warmTooltip } from '@/utils/echartsTheme'
import { Refresh, VideoPause, VideoPlay } from '@element-plus/icons-vue'
import { adminGetMonitorOverviewApi, type MonitorOverviewVO } from '@/api/admin'

const days = ref<7 | 14 | 30>(14)
const loading = ref(true)
const refreshing = ref(false)
const autoRefresh = ref(true)
const data = ref<MonitorOverviewVO | null>(null)
const errorMsg = ref('')

const monitorRootRef = ref<HTMLElement | null>(null)
const trafficChartRef = ref<HTMLElement | null>(null)
const regChartRef = ref<HTMLElement | null>(null)
const realtimeChartRef = ref<HTMLElement | null>(null)
const charts: echarts.ECharts[] = []
let resizeObserver: ResizeObserver | null = null
let resizeRafId = 0
let timer: number | undefined

const server = computed(() => data.value?.server)
const traffic = computed(() => data.value?.traffic)
const reg = computed(() => data.value?.registration)

function formatUptime(sec?: number): string {
  if (!sec || sec < 0) return '—'
  const d = Math.floor(sec / 86400)
  const h = Math.floor((sec % 86400) / 3600)
  const m = Math.floor((sec % 3600) / 60)
  const s = Math.floor(sec % 60)
  if (d > 0) return `${d}天 ${h}小时 ${m}分`
  if (h > 0) return `${h}小时 ${m}分 ${s}秒`
  if (m > 0) return `${m}分 ${s}秒`
  return `${s}秒`
}

function formatMbToGb(mb?: number): string {
  if (mb == null || mb < 0) return '—'
  if (mb >= 1024) return `${(mb / 1024).toFixed(2)} GB`
  return `${mb.toFixed(0)} MB`
}

function pctTone(pct?: number): 'ok' | 'warn' | 'danger' | 'muted' {
  if (pct == null || pct < 0) return 'muted'
  if (pct >= 85) return 'danger'
  if (pct >= 70) return 'warn'
  return 'ok'
}

function clampBar(pct?: number): number {
  if (pct == null || pct < 0) return 0
  return Math.max(2, Math.min(100, pct))
}

function safePct(pct?: number): string {
  if (pct == null || pct < 0) return 'N/A'
  return `${pct.toFixed(1)}%`
}

const maxTopPage = computed(() => {
  const pages = traffic.value?.topPages || []
  return Math.max(1, ...pages.map((p) => p.count || 0))
})

const activeUserRate = computed(() => {
  const t = reg.value?.totalUsers || 0
  const a = reg.value?.activeUsers || 0
  if (!t) return 0
  return Math.round((a / t) * 1000) / 10
})

const poolUsagePct = computed(() => {
  const max = server.value?.mysql?.poolMax || 0
  const active = server.value?.mysql?.poolActive || 0
  if (!max) return 0
  return Math.min(100, Math.round((active / max) * 1000) / 10)
})

interface MiddlewareRow {
  key: 'mysql' | 'redis'
  name: string
  version: string
  status: string
  latencyMs: number
  primaryMetric: string
  secondaryMetric: string
  extraLabel: string
  extraValue: string
  extraTone: 'ok' | 'warn' | 'danger' | 'muted'
  barPct?: number
  barTone?: 'ok' | 'warn' | 'danger' | 'muted'
}

const middlewareRows = computed<MiddlewareRow[]>(() => {
  const mysql = server.value?.mysql
  const redis = server.value?.redis
  const poolMax = mysql?.poolMax ?? 0
  const poolActive = mysql?.poolActive ?? 0
  const poolIdle = mysql?.poolIdle ?? 0
  const poolAwaiting = mysql?.poolAwaiting ?? 0

  return [
    {
      key: 'mysql',
      name: 'MySQL',
      version: mysql?.version ? `v${mysql.version}` : '—',
      status: mysql?.status || 'DOWN',
      latencyMs: mysql?.latencyMs ?? -1,
      primaryMetric: `${mysql?.dbSizeMb ?? 0} MB · ${mysql?.tableCount ?? 0} 表`,
      secondaryMetric: `Hikari 活跃 ${poolActive} / 空闲 ${poolIdle} / 上限 ${poolMax}`,
      extraLabel: '连接等待',
      extraValue: `${poolAwaiting}`,
      extraTone: poolAwaiting > 0 ? 'danger' : 'ok',
      barPct: poolUsagePct.value,
      barTone: pctTone(poolUsagePct.value)
    },
    {
      key: 'redis',
      name: 'Redis',
      version: redis?.version ? `v${redis.version}` : '—',
      status: redis?.status || 'DOWN',
      latencyMs: redis?.latencyMs ?? -1,
      primaryMetric: `${redis?.usedMemoryHuman || '—'} · ${redis?.totalKeys ?? 0} Keys`,
      secondaryMetric: `客户端 ${redis?.connectedClients ?? 0} · QPS ${redis?.opsPerSec ?? 0}/s`,
      extraLabel: '连续运行',
      extraValue: `${redis?.uptimeDays ?? 0} 天`,
      extraTone: 'muted'
    }
  ]
})

const middlewareUpCount = computed(() => middlewareRows.value.filter((r) => r.status === 'UP').length)

const envRows = computed(() => {
  const host = server.value?.host
  const jvm = server.value?.jvm
  const osFull = [host?.osName, host?.osArch].filter(Boolean).join(' ') || '—'
  const osTitle = [host?.osName, host?.osVersion, host?.osArch].filter(Boolean).join(' ')
  const jvmTitle = [jvm?.name, jvm?.version, jvm?.vendor].filter(Boolean).join(' · ')
  const tzDisplay = host?.timezone || '—'
  const serverTime = host?.serverTime || ''

  return [
    {
      leftLabel: '主机名',
      leftValue: host?.hostname || '—',
      rightLabel: '操作系统',
      rightValue: osFull,
      rightTitle: osTitle
    },
    {
      leftLabel: '运行环境',
      leftValue: `${host?.activeProfile || '—'} : ${host?.serverPort ?? '—'}`,
      rightLabel: '时区',
      rightValue: tzDisplay,
      rightTitle: serverTime ? `服务器时间 ${serverTime}` : tzDisplay
    },
    {
      leftLabel: 'Java 版本',
      leftValue: jvm?.version || '—',
      rightLabel: 'JVM 厂商',
      rightValue: jvm?.vendor || '—',
      rightTitle: jvmTitle
    },
    {
      leftLabel: 'JVM 线程',
      leftValue: jvm ? `${jvm.threadCount} / 峰 ${jvm.peakThreadCount} · 守护 ${jvm.daemonThreadCount}` : '—',
      rightLabel: 'GC 累计',
      rightValue: jvm ? `${jvm.gcCount} 次 · ${jvm.gcTimeMs}ms` : '—'
    },
    {
      leftLabel: '已运行时长',
      leftValue: formatUptime(jvm?.uptimeSeconds),
      leftHighlight: true,
      rightLabel: '启动时间',
      rightValue: jvm?.startTime || '—'
    }
  ]
})

function disposeCharts() {
  while (charts.length) {
    charts.pop()?.dispose()
  }
}

function renderCharts() {
  if (!data.value) return
  disposeCharts()

  // 1. 访问量与独立访客趋势
  if (trafficChartRef.value) {
    const inst = echarts.init(trafficChartRef.value)
    const rows = data.value.traffic.dailyTrend || []
    inst.setOption({
      tooltip: warmTooltip('axis'),
      legend: {
        top: 0,
        right: 4,
        itemWidth: 10,
        itemHeight: 8,
        itemGap: 12,
        textStyle: { color: '#575651', fontSize: 11.5 }
      },
      grid: { top: 24, left: 6, right: 8, bottom: 2, containLabel: true },
      xAxis: {
        type: 'category',
        boundaryGap: false,
        data: rows.map((r) => r.date.slice(5)),
        axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
        axisLabel: warmAxisLabel({ fontSize: 11.5 })
      },
      yAxis: [
        {
          type: 'value',
          minInterval: 1,
          splitLine: warmSplitLine(),
          axisLabel: warmAxisLabel({ fontSize: 11.5 })
        },
        {
          type: 'value',
          minInterval: 1,
          splitLine: { show: false },
          axisLabel: warmAxisLabel({ fontSize: 11, color: '#7a7870' })
        }
      ],
      series: [
        {
          name: '页面访问 PV',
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
          data: rows.map((r) => r.pv)
        },
        {
          name: '独立访客 UV',
          type: 'line',
          smooth: true,
          symbol: 'circle',
          symbolSize: 5,
          lineStyle: { width: 2, color: JI_CHART_COLORS.ink },
          itemStyle: { color: JI_CHART_COLORS.ink },
          data: rows.map((r) => r.uv)
        },
        {
          name: '接口请求数',
          type: 'bar',
          yAxisIndex: 1,
          barMaxWidth: 12,
          itemStyle: { color: 'rgba(212,154,106,0.38)', borderRadius: [3, 3, 0, 0] },
          data: rows.map((r) => r.apiRequests)
        }
      ]
    })
    charts.push(inst)
  }

  // 2. 用户注册增长趋势
  if (regChartRef.value) {
    const inst = echarts.init(regChartRef.value)
    const rows = data.value.registration.dailyTrend || []
    inst.setOption({
      tooltip: warmTooltip('axis'),
      legend: {
        top: 0,
        right: 4,
        itemWidth: 10,
        itemHeight: 8,
        itemGap: 12,
        textStyle: { color: '#575651', fontSize: 11.5 }
      },
      grid: { top: 24, left: 6, right: 8, bottom: 2, containLabel: true },
      xAxis: {
        type: 'category',
        data: rows.map((r) => r.date.slice(5)),
        axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
        axisLabel: warmAxisLabel({ fontSize: 11.5 })
      },
      yAxis: [
        {
          type: 'value',
          minInterval: 1,
          splitLine: warmSplitLine(),
          axisLabel: warmAxisLabel({ fontSize: 11.5 })
        },
        {
          type: 'value',
          minInterval: 1,
          splitLine: { show: false },
          axisLabel: warmAxisLabel({ fontSize: 11, color: '#7a7870' })
        }
      ],
      series: [
        {
          name: '每日新增注册',
          type: 'bar',
          barMaxWidth: 18,
          itemStyle: { color: JI_CHART_COLORS.emerald, borderRadius: [3, 3, 0, 0] },
          data: rows.map((r) => r.count)
        },
        {
          name: '累计用户数',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          symbol: 'circle',
          symbolSize: 5,
          lineStyle: { width: 2.2, color: JI_CHART_COLORS.ink },
          itemStyle: { color: JI_CHART_COLORS.ink },
          data: rows.map((r) => r.cumulative)
        }
      ]
    })
    charts.push(inst)
  }

  // 3. 近 30 分钟实时请求与响应耗时
  if (realtimeChartRef.value) {
    const inst = echarts.init(realtimeChartRef.value)
    const rows = data.value.traffic.realtimeTrend || []
    inst.setOption({
      tooltip: warmTooltip('axis'),
      legend: {
        top: 0,
        right: 4,
        itemWidth: 10,
        itemHeight: 8,
        itemGap: 12,
        textStyle: { color: '#575651', fontSize: 11.5 }
      },
      grid: { top: 24, left: 6, right: 8, bottom: 2, containLabel: true },
      xAxis: {
        type: 'category',
        data: rows.map((r) => r.time),
        axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
        axisLabel: warmAxisLabel({ fontSize: 11, interval: 4 })
      },
      yAxis: [
        {
          type: 'value',
          minInterval: 1,
          splitLine: warmSplitLine(),
          axisLabel: warmAxisLabel({ fontSize: 11 })
        },
        {
          type: 'value',
          splitLine: { show: false },
          axisLabel: warmAxisLabel({ fontSize: 11, formatter: '{value}ms', color: '#7a7870' })
        }
      ],
      series: [
        {
          name: '每分钟请求数',
          type: 'bar',
          barMaxWidth: 10,
          itemStyle: { color: JI_CHART_COLORS.ink, borderRadius: [2, 2, 0, 0] },
          data: rows.map((r) => r.requests)
        },
        {
          name: '平均耗时(ms)',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          symbol: 'none',
          lineStyle: { width: 2, color: JI_CHART_COLORS.accent },
          data: rows.map((r) => r.avgLatencyMs)
        }
      ]
    })
    charts.push(inst)
  }
}

async function fetchData(isSilent = false) {
  if (isSilent) refreshing.value = true
  else loading.value = true
  errorMsg.value = ''
  try {
    data.value = await adminGetMonitorOverviewApi(days.value)
    await nextTick()
    renderCharts()
  } catch (e: any) {
    errorMsg.value = e?.message || '监控数据加载失败，请确认管理员权限与后端服务状态'
  } finally {
    loading.value = false
    refreshing.value = false
  }
}

function startPolling() {
  stopPolling()
  if (!autoRefresh.value) return
  timer = window.setInterval(() => {
    if (!document.hidden) fetchData(true)
  }, 15_000)
}

function stopPolling() {
  if (timer) {
    window.clearInterval(timer)
    timer = undefined
  }
}

function toggleAutoRefresh() {
  autoRefresh.value = !autoRefresh.value
  if (autoRefresh.value) {
    startPolling()
    fetchData(true)
  } else {
    stopPolling()
  }
}

function handleResize() {
  if (resizeRafId) return
  resizeRafId = window.requestAnimationFrame(() => {
    resizeRafId = 0
    charts.forEach((c) => c.resize())
  })
}

watch(days, () => {
  fetchData(true)
})

onMounted(async () => {
  await fetchData(false)
  startPolling()
  window.addEventListener('resize', handleResize)
  resizeObserver = new ResizeObserver(() => handleResize())
  if (monitorRootRef.value) resizeObserver.observe(monitorRootRef.value)
})

onUnmounted(() => {
  stopPolling()
  window.removeEventListener('resize', handleResize)
  if (resizeRafId) window.cancelAnimationFrame(resizeRafId)
  resizeObserver?.disconnect()
  disposeCharts()
})
</script>

<template>
  <div ref="monitorRootRef" class="adm-monitor">
    <!-- 顶部标题与控制栏（加载中/报错时显示；加载完成后内置于首屏容器） -->
    <div v-if="!data" class="mon-head">
      <div>
        <div class="mon-title-row">
          <h2>访问与系统监控</h2>
          <span class="live-pill" :class="{ paused: !autoRefresh }">
            <i /> {{ autoRefresh ? '每 15 秒实时采集' : '已暂停自动刷新' }}
          </span>
        </div>
      </div>
      <div class="mon-actions">
        <div class="seg-group" role="group" aria-label="统计周期">
          <button
            v-for="opt in ([7, 14, 30] as const)"
            :key="opt"
            type="button"
            :class="{ active: days === opt }"
            @click="days = opt"
          >
            {{ opt }}天
          </button>
        </div>
        <button type="button" class="mon-btn" @click="toggleAutoRefresh">
          <el-icon><component :is="autoRefresh ? VideoPause : VideoPlay" /></el-icon>
          <span>{{ autoRefresh ? '暂停' : '继续' }}</span>
        </button>
        <button type="button" class="mon-btn primary" :disabled="refreshing" @click="fetchData(true)">
          <el-icon :class="{ spinning: refreshing }"><Refresh /></el-icon>
          <span>刷新</span>
        </button>
      </div>
    </div>

    <div v-if="errorMsg && !data" class="mon-error">{{ errorMsg }}</div>
    <el-skeleton v-else-if="loading && !data" :rows="10" animated />

    <template v-else-if="data">
      <!-- 首屏精确一屏区（红框范围：标题 + 5项KPI + 4项资源 + 2张主趋势图） -->
      <div class="mon-above-fold">
        <!-- 顶部标题与控制栏 -->
        <div class="mon-head">
          <div>
            <div class="mon-title-row">
              <h2>访问与系统监控</h2>
              <span class="live-pill" :class="{ paused: !autoRefresh }">
                <i /> {{ autoRefresh ? '每 15 秒实时采集' : '已暂停自动刷新' }}
              </span>
              <span v-if="traffic?.trackingSince" class="since-inline">埋点自 {{ traffic.trackingSince }} 起累计</span>
            </div>
          </div>
          <div class="mon-actions">
            <div class="seg-group" role="group" aria-label="统计周期">
              <button
                v-for="opt in ([7, 14, 30] as const)"
                :key="opt"
                type="button"
                :class="{ active: days === opt }"
                @click="days = opt"
              >
                {{ opt }}天
              </button>
            </div>
            <button type="button" class="mon-btn" @click="toggleAutoRefresh">
              <el-icon><component :is="autoRefresh ? VideoPause : VideoPlay" /></el-icon>
              <span>{{ autoRefresh ? '暂停' : '继续' }}</span>
            </button>
            <button type="button" class="mon-btn primary" :disabled="refreshing" @click="fetchData(true)">
              <el-icon :class="{ spinning: refreshing }"><Refresh /></el-icon>
              <span>刷新</span>
            </button>
          </div>
        </div>

        <!-- 1. 访问量与注册核心 KPI（5 卡） -->
        <section class="kpi-row">
          <div class="kpi-card">
            <div class="kc-top"><span>今日访问量 (PV)</span><em>累计 {{ traffic?.totalPv.toLocaleString() }}</em></div>
            <strong>{{ traffic?.todayPv.toLocaleString() }}</strong>
            <small>近 {{ days }} 日共 {{ traffic?.periodPv.toLocaleString() }} 次浏览</small>
          </div>
          <div class="kpi-card">
            <div class="kc-top"><span>今日独立访客 (UV)</span><em>在线 {{ traffic?.onlineUsers15m }} 人</em></div>
            <strong>{{ traffic?.todayUv.toLocaleString() }}</strong>
            <small>近 15 分钟活跃登录用户 {{ traffic?.onlineUsers15m }} 位</small>
          </div>
          <div class="kpi-card">
            <div class="kc-top"><span>累计注册用户</span><em>正常 {{ reg?.activeUsers }}</em></div>
            <strong>{{ reg?.totalUsers.toLocaleString() }}</strong>
            <small>启用占比 {{ activeUserRate }}%</small>
          </div>
          <div class="kpi-card">
            <div class="kc-top"><span>今日新增注册</span><em>近 7 日 +{{ reg?.weekNewUsers }}</em></div>
            <strong>{{ reg?.todayNewUsers.toLocaleString() }}</strong>
            <small>近 30 日累计新增 {{ reg?.monthNewUsers }} 位</small>
          </div>
          <div class="kpi-card">
            <div class="kc-top"><span>今日 API 请求</span><em>QPS {{ traffic?.realtimeQps }}</em></div>
            <strong>{{ traffic?.todayApiRequests.toLocaleString() }}</strong>
            <small>
              均耗时 {{ traffic?.todayAvgLatencyMs }} ms ·
              <span :class="{ 'err-text': (traffic?.todayApiErrors || 0) > 0 }">5xx {{ traffic?.todayApiErrors }}</span>
            </small>
          </div>
        </section>

        <!-- 2. 服务器资源负载（4 卡） -->
        <section class="res-row">
          <div class="res-card">
            <div class="rc-head">
              <span>CPU 使用率</span>
              <em :class="pctTone(server?.cpu.systemUsagePct)">{{ server?.cpu.cores }} 核</em>
            </div>
            <div class="rc-val-line">
              <strong>{{ safePct(server?.cpu.systemUsagePct) }}</strong>
              <span>进程 {{ safePct(server?.cpu.processUsagePct) }}</span>
            </div>
            <div class="rc-bar"><i :class="pctTone(server?.cpu.systemUsagePct)" :style="{ width: `${clampBar(server?.cpu.systemUsagePct)}%` }" /></div>
            <small>
              <template v-if="server?.cpu.loadAvgSupported">
                Load {{ server.cpu.loadAvg1m }} / {{ server.cpu.loadAvg5m >= 0 ? server.cpu.loadAvg5m : '—' }} / {{ server.cpu.loadAvg15m >= 0 ? server.cpu.loadAvg15m : '—' }}
              </template>
              <template v-else>
                Load Avg 仅 Linux 服务器采集
              </template>
            </small>
          </div>

          <div class="res-card">
            <div class="rc-head">
              <span>系统内存</span>
              <em :class="pctTone(server?.memory.usagePct)">{{ safePct(server?.memory.usagePct) }}</em>
            </div>
            <div class="rc-val-line">
              <strong>{{ formatMbToGb(server?.memory.usedMb) }}</strong>
              <span>/ {{ formatMbToGb(server?.memory.totalMb) }}</span>
            </div>
            <div class="rc-bar"><i :class="pctTone(server?.memory.usagePct)" :style="{ width: `${clampBar(server?.memory.usagePct)}%` }" /></div>
            <small>剩余可用 {{ formatMbToGb(server?.memory.freeMb) }}</small>
          </div>

          <div class="res-card">
            <div class="rc-head">
              <span>磁盘存储（{{ server?.disk.mount }}）</span>
              <em :class="pctTone(server?.disk.usagePct)">{{ safePct(server?.disk.usagePct) }}</em>
            </div>
            <div class="rc-val-line">
              <strong>{{ server?.disk.usedGb.toFixed(1) }} GB</strong>
              <span>/ {{ server?.disk.totalGb.toFixed(1) }} GB</span>
            </div>
            <div class="rc-bar"><i :class="pctTone(server?.disk.usagePct)" :style="{ width: `${clampBar(server?.disk.usagePct)}%` }" /></div>
            <small>可用空间 {{ server?.disk.freeGb.toFixed(1) }} GB</small>
          </div>

          <div class="res-card">
            <div class="rc-head">
              <span>JVM 堆内存</span>
              <em :class="pctTone(server?.jvm.heapUsagePct)">{{ server?.jvm.threadCount }} 线程</em>
            </div>
            <div class="rc-val-line">
              <strong>{{ server?.jvm.heapUsedMb.toFixed(0) }} MB</strong>
              <span>/ {{ server?.jvm.heapMaxMb.toFixed(0) }} MB</span>
            </div>
            <div class="rc-bar"><i :class="pctTone(server?.jvm.heapUsagePct)" :style="{ width: `${clampBar(server?.jvm.heapUsagePct)}%` }" /></div>
            <small>非堆 {{ server?.jvm.nonHeapUsedMb.toFixed(0) }} MB · GC {{ server?.jvm.gcCount }} 次 ({{ server?.jvm.gcTimeMs }}ms)</small>
          </div>
        </section>

        <!-- 3. 访问趋势 & 注册增长趋势（弹性填满首屏剩余高度，杜绝下方卡片露半截） -->
        <section class="charts-2col fold-charts">
          <div class="panel fill-panel">
            <div class="panel-head">
              <h3>近 {{ days }} 天访问量与独立访客</h3>
              <span>含 PV / UV / API 请求</span>
            </div>
            <div ref="trafficChartRef" class="chart-box flex-fill" />
          </div>

          <div class="panel fill-panel">
            <div class="panel-head">
              <h3>近 {{ days }} 天用户注册趋势</h3>
              <span>每日新增与累计总量</span>
            </div>
            <div ref="regChartRef" class="chart-box flex-fill" />
          </div>
        </section>
      </div>

      <!-- 4. 近 30 分钟实时吞吐 & 今日热门页面 -->
      <section class="charts-asym">
        <div class="panel">
          <div class="panel-head">
            <h3>近 30 分钟实时请求与耗时</h3>
            <span>每分钟吞吐 / 平均响应 ms</span>
          </div>
          <div ref="realtimeChartRef" class="chart-box short" />
        </div>

        <div class="panel">
          <div class="panel-head">
            <h3>今日热门页面排行</h3>
            <span>匿名页面访问计数</span>
          </div>
          <div v-if="!(traffic?.topPages?.length)" class="empty-tip">
            今日暂无页面浏览记录，前台用户访问后将在此实时聚合。
          </div>
          <ul v-else class="page-rank-list">
            <li v-for="(p, idx) in traffic.topPages" :key="p.path">
              <div class="pr-meta">
                <span class="pr-idx">{{ idx + 1 }}</span>
                <span class="pr-label">{{ p.label }}</span>
                <code class="pr-path">{{ p.path }}</code>
                <strong class="pr-val">{{ p.count }}</strong>
              </div>
              <div class="pr-bar"><i :style="{ width: `${Math.max(4, (p.count / maxTopPage) * 100)}%` }" /></div>
            </li>
          </ul>
        </div>
      </section>

      <!-- 5. 中间件健康、服务器环境 & 近期注册 -->
      <section class="bottom-2col">
        <div class="panel env-panel">
          <div class="panel-head">
            <h3>服务中间件与运行环境</h3>
            <div class="env-head-meta">
              <span class="mw-summary-tag" :class="middlewareUpCount === middlewareRows.length ? 'up' : 'down'">
                <i /> 健康 {{ middlewareUpCount }}/{{ middlewareRows.length }}
              </span>
              <span class="mono-dim">采样 {{ data.collectedAt }}</span>
            </div>
          </div>

          <el-table :data="middlewareRows" size="small" class="mon-table mw-table">
            <el-table-column label="组件" min-width="96">
              <template #default="{ row }">
                <div class="mw-name-cell">
                  <strong>{{ row.name }}</strong>
                  <small class="mono-dim">{{ row.version }}</small>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态 / 延迟" width="118">
              <template #default="{ row }">
                <div class="mw-status-cell">
                  <span class="status-pill" :class="row.status === 'UP' ? 'up' : 'down'">
                    <i /> {{ row.status }}
                  </span>
                  <span class="mono-dim">{{ row.latencyMs >= 0 ? `${row.latencyMs}ms` : '超时' }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="容量与吞吐" min-width="196">
              <template #default="{ row }">
                <div class="mw-metric-cell">
                  <span class="mw-metric-main">{{ row.primaryMetric }}</span>
                  <span class="mw-metric-sub">{{ row.secondaryMetric }}</span>
                  <div v-if="row.barPct != null" class="rc-bar slim mw-bar">
                    <i :class="row.barTone || 'ok'" :style="{ width: `${Math.max(3, row.barPct)}%` }" />
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="等待 / 运行" width="102" align="right">
              <template #default="{ row }">
                <div class="mw-extra-cell">
                  <strong :class="row.extraTone === 'danger' ? 'err-text' : ''">{{ row.extraValue }}</strong>
                  <small>{{ row.extraLabel }}</small>
                </div>
              </template>
            </el-table-column>
          </el-table>

          <div class="env-subhead">
            <span>运行环境与主机参数</span>
            <span class="env-profile-tag">{{ server?.host.activeProfile || 'default' }} : {{ server?.host.serverPort ?? '—' }}</span>
          </div>

          <div class="env-table-wrap">
            <table class="env-table" aria-label="运行环境与主机参数">
              <thead>
                <tr>
                  <th>参数项</th>
                  <th>当前值</th>
                  <th>参数项</th>
                  <th>当前值</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in envRows" :key="row.leftLabel">
                  <th scope="row">{{ row.leftLabel }}</th>
                  <td :class="{ 'env-highlight': row.leftHighlight }" :title="row.leftValue">{{ row.leftValue }}</td>
                  <th scope="row" class="env-split">{{ row.rightLabel }}</th>
                  <td :title="row.rightTitle || row.rightValue">{{ row.rightValue }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="panel">
          <div class="panel-head">
            <h3>近期注册与角色结构</h3>
            <div class="role-chips">
              <span v-for="r in reg?.roleDistribution" :key="r.roleCode">
                {{ r.roleName }} <b>{{ r.value }}</b>
              </span>
            </div>
          </div>

          <el-table :data="reg?.recentUsers || []" size="small" class="mon-table">
            <el-table-column label="用户" min-width="140">
              <template #default="{ row }">
                <div class="u-cell">
                  <strong>{{ row.nickname || row.username }}</strong>
                  <small>@{{ row.username }}</small>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="role" label="角色" width="96">
              <template #default="{ row }">
                <span class="role-tag">{{ row.role }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="emailMasked" label="邮箱" min-width="120">
              <template #default="{ row }">
                <span class="mono-dim">{{ row.emailMasked || '未绑定' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="createdAt" label="注册时间" width="142" align="right">
              <template #default="{ row }">
                <span class="mono-dim">{{ row.createdAt?.slice(0, 16) || '—' }}</span>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.adm-monitor { display: flex; flex-direction: column; gap: 14px; }
.mon-above-fold {
  height: calc(100vh - 64px - 32px);
  height: calc(100dvh - 64px - 32px);
  min-height: 500px;
  display: grid;
  grid-template-rows: auto auto auto minmax(190px, 1fr);
  gap: 10px;
}
.mon-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding-bottom: 9px;
  border-bottom: 1px solid var(--ji-border);
}
.mon-title-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.mon-head h2 {
  margin: 0;
  font-family: var(--ji-font-serif);
  font-size: 21px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.since-inline { font-size: 12px; color: var(--ji-text-tertiary); }

.live-pill {
  display: inline-flex; align-items: center; gap: 5px; padding: 2px 8px;
  border-radius: 4px; background: #edf5f1; color: #2b6b56; font-size: 11.5px; font-weight: 600;
}
.live-pill i { width: 5px; height: 5px; border-radius: 50%; background: #2b6b56; }
.live-pill.paused { background: var(--ji-surface-soft); color: var(--ji-text-secondary); }
.live-pill.paused i { background: var(--ji-text-tertiary); }

.mon-actions { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; }
.seg-group {
  display: inline-flex; padding: 2px; border-radius: 6px;
  background: var(--ji-surface-soft); border: 1px solid var(--ji-border);
}
.seg-group button {
  height: 26px; padding: 0 10px; border: 0; border-radius: 4px; background: transparent;
  color: var(--ji-text-secondary); font-size: 12px; font-weight: 500; cursor: pointer;
}
.seg-group button.active { background: var(--ji-ink); color: var(--ji-bg); font-weight: 600; }
.mon-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 30px; padding: 0 11px;
  border-radius: 6px; border: 1px solid var(--ji-border-strong); background: var(--ji-surface);
  color: var(--ji-ink); font-size: 12px; font-weight: 600; cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease;
}
.mon-btn:hover { background: var(--ji-surface-soft); }
.mon-btn.primary { background: var(--ji-ink); border-color: var(--ji-ink); color: var(--ji-bg); }
.mon-btn.primary:hover { background: var(--ji-accent); border-color: var(--ji-accent); }
.mon-btn:disabled { opacity: 0.65; cursor: not-allowed; }
.spinning { animation: spin 0.9s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }

.mon-error {
  padding: 16px; border-radius: 10px; background: #fef2f2; border: 1px solid rgba(185, 28, 28, 0.2);
  color: #b91c1c; font-size: 13px;
}

.kpi-row { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; }
.kpi-card {
  background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 9px; padding: 10px 14px;
  display: flex; flex-direction: column; gap: 3px; min-width: 0;
}
.kc-top { display: flex; justify-content: space-between; align-items: center; gap: 6px; font-size: 11.5px; color: var(--ji-text-secondary); }
.kc-top em { font-style: normal; font-size: 11px; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; white-space: nowrap; }
.kpi-card strong { font-size: 22px; line-height: 1.08; font-weight: 700; letter-spacing: -0.025em; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.kpi-card small { font-size: 11px; color: var(--ji-text-tertiary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.err-text { color: #b91c1c; font-weight: 600; }

.res-row { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
.res-card {
  background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 9px; padding: 10px 14px;
  display: flex; flex-direction: column; gap: 5px; min-width: 0;
}
.rc-head { display: flex; justify-content: space-between; align-items: center; font-size: 11.5px; color: var(--ji-text-secondary); }
.rc-head em { font-style: normal; font-family: var(--ji-font-mono); font-size: 11px; font-weight: 600; padding: 1px 6px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-text-secondary); }
.rc-head em.ok { background: #edf5f1; color: #2b6b56; }
.rc-head em.warn { background: #fef6e7; color: #b45309; }
.rc-head em.danger { background: #fef2f2; color: #b91c1c; }
.rc-val-line { display: flex; align-items: baseline; gap: 6px; flex-wrap: wrap; }
.rc-val-line strong { font-size: 19px; line-height: 1.1; font-weight: 700; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.rc-val-line span { font-size: 11.5px; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }
.rc-bar { height: 4px; border-radius: 2px; background: var(--ji-surface-soft); overflow: hidden; }
.rc-bar.slim { height: 3.5px; margin-top: 3px; }
.rc-bar i { display: block; height: 100%; border-radius: 2px; transition: width 0.35s ease; }
.rc-bar i.ok { background: #2b6b56; }
.rc-bar i.warn { background: #d97706; }
.rc-bar i.danger { background: #b91c1c; }
.rc-bar i.muted { background: #a6a298; }
.res-card small { font-size: 11px; color: var(--ji-text-tertiary); font-family: var(--ji-font-mono); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

.charts-2col { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.charts-2col.fold-charts { min-height: 0; }
.charts-asym { display: grid; grid-template-columns: 1.35fr 0.85fr; gap: 10px; }
.bottom-2col { display: grid; grid-template-columns: 1.15fr 1fr; gap: 10px; align-items: stretch; }

.panel {
  background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 9px; padding: 12px 16px 10px; min-width: 0;
}
.panel.fill-panel {
  display: flex; flex-direction: column; min-height: 0;
}
.panel-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 6px; flex-shrink: 0; }
.panel-head h3 { margin: 0; font-size: 13.5px; font-weight: 600; color: var(--ji-ink); }
.panel-head span { font-size: 11.5px; color: var(--ji-text-tertiary); }
.mono-dim { font-family: var(--ji-font-mono); font-size: 11px; color: var(--ji-text-tertiary); }
.chart-box { width: 100%; height: 210px; }
.chart-box.flex-fill { flex: 1; min-height: 0; height: auto; }
.chart-box.short { height: 196px; }

.empty-tip {
  padding: 46px 16px; text-align: center; font-size: 12.5px; color: var(--ji-text-tertiary);
  background: var(--ji-bg); border: 1px dashed var(--ji-border-strong); border-radius: 8px;
}
.page-rank-list { list-style: none; padding: 0; margin: 0; display: flex; flex-direction: column; gap: 10px; }
.pr-meta { display: flex; align-items: center; gap: 8px; font-size: 12.5px; margin-bottom: 4px; }
.pr-idx {
  width: 18px; height: 18px; border-radius: 4px; background: var(--ji-surface-soft);
  color: var(--ji-text-secondary); font-size: 11px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center;
}
.pr-label { font-weight: 600; color: var(--ji-ink); white-space: nowrap; }
.pr-path { font-family: var(--ji-font-mono); font-size: 11px; color: var(--ji-text-tertiary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.pr-val { margin-left: auto; font-variant-numeric: tabular-nums; color: var(--ji-ink); }
.pr-bar { height: 4px; border-radius: 2px; background: var(--ji-surface-soft); overflow: hidden; }
.pr-bar i { display: block; height: 100%; background: var(--ji-accent); border-radius: 2px; }

.env-panel { display: flex; flex-direction: column; gap: 10px; padding-bottom: 14px; }
.env-head-meta { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.mw-summary-tag {
  display: inline-flex; align-items: center; gap: 5px;
  padding: 2px 7px; border-radius: 4px; font-size: 11px; font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.mw-summary-tag i { width: 5px; height: 5px; border-radius: 50%; background: currentColor; }
.mw-summary-tag.up { background: #edf5f1; color: #2b6b56; }
.mw-summary-tag.down { background: #fef2f2; color: #b91c1c; }

.mw-table { width: 100%; border: 1px solid var(--ji-border); border-radius: 7px; overflow: hidden; }
.mw-table :deep(.el-table__inner-wrapper::before) { display: none; }
.mw-table :deep(th.el-table__cell) { padding: 7px 10px; font-size: 11.5px; }
.mw-table :deep(td.el-table__cell) { padding: 9px 10px; }
.mw-table :deep(tr:last-child td.el-table__cell) { border-bottom: 0; }

.mw-name-cell { display: flex; flex-direction: column; gap: 2px; line-height: 1.25; }
.mw-name-cell strong { font-size: 13px; color: var(--ji-ink); font-weight: 600; }

.mw-status-cell { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.status-pill {
  display: inline-flex; align-items: center; gap: 4px;
  font-family: var(--ji-font-mono); font-size: 10.5px; font-weight: 700;
  padding: 1.5px 6px; border-radius: 4px; line-height: 1.4;
}
.status-pill i { width: 5px; height: 5px; border-radius: 50%; background: currentColor; }
.status-pill.up { background: #edf5f1; color: #2b6b56; }
.status-pill.down { background: #fef2f2; color: #b91c1c; }

.mw-metric-cell { display: flex; flex-direction: column; gap: 2px; line-height: 1.3; min-width: 0; }
.mw-metric-main { font-family: var(--ji-font-mono); font-size: 11.5px; font-weight: 600; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.mw-metric-sub { font-size: 11px; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }
.mw-bar { max-width: 196px; margin-top: 3px; }

.mw-extra-cell { display: flex; flex-direction: column; align-items: flex-end; gap: 2px; line-height: 1.25; }
.mw-extra-cell strong { font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.mw-extra-cell small { font-size: 10.5px; color: var(--ji-text-tertiary); }

.env-subhead {
  display: flex; justify-content: space-between; align-items: center; gap: 8px;
  margin-top: 2px; font-size: 12px; font-weight: 600; color: var(--ji-text-secondary);
}
.env-profile-tag {
  font-family: var(--ji-font-mono); font-size: 11px; font-weight: 600;
  padding: 1.5px 7px; border-radius: 4px;
  background: var(--ji-surface-soft); border: 1px solid var(--ji-border); color: var(--ji-ink);
}

.env-table-wrap {
  width: 100%; overflow-x: auto;
  border: 1px solid var(--ji-border); border-radius: 7px;
  background: var(--ji-surface);
}
.env-table {
  width: 100%; min-width: 480px; border-collapse: collapse; table-layout: fixed;
  font-size: 12px;
}
.env-table thead th {
  height: 32px;
  padding: 0 10px;
  text-align: left;
  font-size: 11.5px;
  font-weight: 600;
  color: #575651;
  background: #f6f4ee;
  border-bottom: 1px solid rgba(20, 20, 19, 0.075);
}
.env-table thead th:nth-child(1),
.env-table thead th:nth-child(3) { width: 88px; }
.env-table thead th:nth-child(3) { border-left: 1px solid rgba(20, 20, 19, 0.075); }
.env-table tbody tr { transition: background-color 0.14s ease; }
.env-table tbody tr:hover { background: #faf8f3; }
.env-table tbody tr:not(:last-child) th,
.env-table tbody tr:not(:last-child) td {
  border-bottom: 1px solid rgba(20, 20, 19, 0.065);
}
.env-table tbody th {
  padding: 7px 10px;
  text-align: left;
  font-weight: 500;
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
  background: rgba(246, 244, 238, 0.42);
}
.env-table tbody th.env-split {
  border-left: 1px solid rgba(20, 20, 19, 0.075);
}
.env-table tbody td {
  padding: 7px 10px;
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  font-weight: 500;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.env-table tbody td.env-highlight {
  color: var(--ji-accent);
  font-weight: 600;
}

.role-chips { display: flex; gap: 6px; flex-wrap: wrap; }
.role-chips span {
  padding: 2px 7px; border-radius: 4px; background: var(--ji-bg); border: 1px solid var(--ji-border);
  font-size: 11px; color: var(--ji-text-secondary);
}
.role-chips b { color: var(--ji-ink); margin-left: 3px; font-variant-numeric: tabular-nums; }

.u-cell { display: flex; flex-direction: column; line-height: 1.3; }
.u-cell strong { font-size: 12.5px; color: var(--ji-ink); }
.u-cell small { font-size: 11px; color: var(--ji-text-tertiary); }
.role-tag { font-size: 11px; font-weight: 600; padding: 2px 7px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-text-secondary); }

@media (max-width: 1280px) {
  .kpi-row { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
@media (max-width: 1024px), (max-height: 600px) {
  .mon-above-fold {
    height: auto;
    min-height: 0;
    grid-template-rows: auto auto auto auto;
  }
  .chart-box.flex-fill { flex: none; height: 210px; }
  .kpi-row, .res-row, .charts-2col, .charts-asym, .bottom-2col {
    grid-template-columns: 1fr;
  }
}
@media (prefers-reduced-motion: reduce) {
  .spinning { animation: none; }
  .rc-bar i { transition: none; }
}
</style>
