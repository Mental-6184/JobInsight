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
            <span class="mono-dim">采样 {{ data.collectedAt }}</span>
          </div>

          <div class="mw-grid">
            <div class="mw-box">
              <div class="mw-head">
                <strong>MySQL</strong>
                <span class="status-pill" :class="server?.mysql.status === 'UP' ? 'up' : 'down'">
                  {{ server?.mysql.status }} · {{ server?.mysql.latencyMs }}ms
                </span>
              </div>
              <div class="mw-kv"><span>版本</span><b>{{ server?.mysql.version || '—' }}</b></div>
              <div class="mw-kv"><span>库体积 / 表数</span><b>{{ server?.mysql.dbSizeMb }} MB · {{ server?.mysql.tableCount }} 表</b></div>
              <div class="mw-kv">
                <span>连接池 (Hikari)</span>
                <b>活跃 {{ server?.mysql.poolActive ?? 0 }} / 空闲 {{ server?.mysql.poolIdle ?? 0 }} / 上限 {{ server?.mysql.poolMax ?? 0 }}</b>
              </div>
              <div class="rc-bar slim"><i class="ok" :style="{ width: `${Math.max(3, poolUsagePct)}%` }" /></div>
            </div>

            <div class="mw-box">
              <div class="mw-head">
                <strong>Redis</strong>
                <span class="status-pill" :class="server?.redis.status === 'UP' ? 'up' : 'down'">
                  {{ server?.redis.status }} · {{ server?.redis.latencyMs }}ms
                </span>
              </div>
              <div class="mw-kv"><span>版本</span><b>{{ server?.redis.version || '—' }}</b></div>
              <div class="mw-kv"><span>内存 / 键数量</span><b>{{ server?.redis.usedMemoryHuman || '—' }} · {{ server?.redis.totalKeys ?? 0 }} Keys</b></div>
              <div class="mw-kv"><span>连接客户端 / QPS</span><b>{{ server?.redis.connectedClients ?? 0 }} · {{ server?.redis.opsPerSec ?? 0 }}/s</b></div>
              <div class="mw-kv"><span>连续运行</span><b>{{ server?.redis.uptimeDays ?? 0 }} 天</b></div>
            </div>
          </div>

          <div class="host-kv-grid">
            <div><span>主机名</span><code>{{ server?.host.hostname }}</code></div>
            <div><span>操作系统</span><code>{{ server?.host.osName }} {{ server?.host.osArch }}</code></div>
            <div><span>Java / JVM</span><code>{{ server?.jvm.version }} ({{ server?.jvm.vendor }})</code></div>
            <div><span>运行环境 / 端口</span><code>{{ server?.host.activeProfile }} : {{ server?.host.serverPort }}</code></div>
            <div><span>已运行时长</span><code>{{ formatUptime(server?.jvm.uptimeSeconds) }}</code></div>
            <div><span>启动时间</span><code>{{ server?.jvm.startTime }}</code></div>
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
.bottom-2col { display: grid; grid-template-columns: 1.15fr 1fr; gap: 10px; }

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

.mw-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; margin-bottom: 14px; }
.mw-box {
  padding: 13px 15px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border);
  display: flex; flex-direction: column; gap: 7px;
}
.mw-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 2px; }
.mw-head strong { font-size: 14px; color: var(--ji-ink); }
.status-pill { font-family: var(--ji-font-mono); font-size: 11px; font-weight: 600; padding: 2px 7px; border-radius: 4px; }
.status-pill.up { background: #edf5f1; color: #2b6b56; }
.status-pill.down { background: #fef2f2; color: #b91c1c; }
.mw-kv { display: flex; justify-content: space-between; align-items: center; gap: 8px; font-size: 12px; }
.mw-kv span { color: var(--ji-text-tertiary); }
.mw-kv b { color: var(--ji-ink); font-weight: 600; font-family: var(--ji-font-mono); font-size: 11.5px; text-align: right; }

.host-kv-grid {
  display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 14px;
  padding: 12px 14px; border-radius: 8px; background: var(--ji-terminal-bg);
}
.host-kv-grid div { display: flex; justify-content: space-between; align-items: center; gap: 8px; font-size: 12px; min-width: 0; }
.host-kv-grid span { color: rgba(250, 249, 245, 0.56); white-space: nowrap; }
.host-kv-grid code {
  font-family: var(--ji-font-mono); font-size: 11.5px; color: #f4b084;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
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
  .kpi-row, .res-row, .charts-2col, .charts-asym, .bottom-2col, .mw-grid, .host-kv-grid {
    grid-template-columns: 1fr;
  }
}
@media (prefers-reduced-motion: reduce) {
  .spinning { animation: none; }
  .rc-bar i { transition: none; }
}
</style>
