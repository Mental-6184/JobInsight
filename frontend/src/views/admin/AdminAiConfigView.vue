<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import * as echarts from '@/utils/echarts'
import {
  JI_CHART_COLORS,
  JI_CHART_PALETTE,
  warmAxisLabel,
  warmSplitLine,
  warmTooltip
} from '@/utils/echartsTheme'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  adminCreateAiModelApi,
  adminDeleteAiModelApi,
  adminGetAiUsageApi,
  adminListAiAgentsApi,
  adminListAiDatabasesApi,
  adminListAiModelsApi,
  adminUpdateAiAgentApi,
  adminUpdateAiModelApi
} from '@/api/admin'
import type { AiAgentPolicyItem, AiModelConfigItem, AiUsageStatsVO } from '@/types/api'
import { ElMessage, ElMessageBox } from 'element-plus'

type AiTab = 'usage' | 'models' | 'agents'

const pageRootRef = ref<HTMLElement | null>(null)
const activeTab = ref<AiTab>('usage')
const loading = ref(true)
const usageLoading = ref(false)
const usageDays = ref<7 | 14 | 30>(7)
const usageStats = ref<AiUsageStatsVO | null>(null)

const trendChartEl = ref<HTMLElement | null>(null)
const mixChartEl = ref<HTMLElement | null>(null)
let trendChart: echarts.ECharts | null = null
let mixChart: echarts.ECharts | null = null
let resizeObserver: ResizeObserver | null = null
let resizeRafId = 0

const models = ref<AiModelConfigItem[]>([])
const agents = ref<AiAgentPolicyItem[]>([])
const databases = ref<Array<{ key: string; name: string; description: string; recordCount: number }>>([])

const modelDialogOpen = ref(false)
const editingModelId = ref<number | null>(null)
const savingModel = ref(false)
const savingAgentCode = ref<string | null>(null)

const roleOptions = [
  { label: '普通用户', value: 'ROLE_USER' },
  { label: '推广员', value: 'ROLE_PROMOTER' },
  { label: '运营专员', value: 'ROLE_OPERATOR' },
  { label: '系统管理员', value: 'ROLE_ADMIN' }
]

const providerPresets: Record<
  string,
  { baseUrl: string; modelId: string; maxTokens: number; temp: number; thinking: number }
> = {
  ZHIPU_GLM: {
    baseUrl: 'https://open.bigmodel.cn/api/paas/v4',
    modelId: 'GLM-4-Flash-250414',
    maxTokens: 16384,
    temp: 0.6,
    thinking: 1
  },
  DEEPSEEK: {
    baseUrl: 'https://api.deepseek.com/v1',
    modelId: 'deepseek-chat',
    maxTokens: 8192,
    temp: 0.3,
    thinking: 0
  },
  QWEN: {
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    modelId: 'qwen-max',
    maxTokens: 8192,
    temp: 0.3,
    thinking: 0
  },
  OPENAI_COMPAT: {
    baseUrl: 'https://api.openai.com/v1',
    modelId: 'gpt-4o-mini',
    maxTokens: 4096,
    temp: 0.3,
    thinking: 0
  }
}

const modelForm = reactive({
  name: '',
  provider: 'ZHIPU_GLM',
  modelId: 'GLM-4-Flash-250414',
  baseUrl: 'https://open.bigmodel.cn/api/paas/v4',
  apiKey: '',
  temperature: 0.6,
  topP: 0.95,
  maxTokens: 16384,
  thinkingEnabled: 1,
  reasoningEffort: 'high',
  isDefault: 0,
  enabled: 1,
  allowedRolesArr: ['ROLE_USER', 'ROLE_PROMOTER', 'ROLE_OPERATOR', 'ROLE_ADMIN'],
  description: ''
})

const agentEditState = reactive<
  Record<
    string,
    {
      enabled: boolean
      roles: string[]
      dbs: string[]
      dailyQuota: number
      defaultModelId?: number | null
      systemPrompt: string
    }
  >
>({})

const promptRatio = computed(() => {
  const s = usageStats.value?.summary
  if (!s) return 0
  const total = Math.max(1, (s.totalPromptTokens || 0) + (s.totalCompletionTokens || 0))
  return Math.min(100, Math.round(((s.totalPromptTokens || 0) / total) * 1000) / 10)
})

const enabledModelCount = computed(() => models.value.filter((m) => m.enabled === 1).length)
const defaultModelName = computed(
  () => models.value.find((m) => m.isDefault === 1)?.name || '未设置默认'
)
const enabledAgentCount = computed(() => agents.value.filter((a) => a.enabled === 1).length)

const successRateBarClass = computed(() => {
  const rate = usageStats.value?.summary.successRate ?? 0
  if (rate >= 85) return 'emerald'
  if (rate >= 60) return 'sand'
  return 'terracotta'
})

const todayReqRatio = computed(() => {
  const s = usageStats.value?.summary
  if (!s || !s.totalRequests) return 0
  return Math.min(100, Math.max(s.todayRequests ? 8 : 0, Math.round((s.todayRequests / s.totalRequests) * 100)))
})

const todayTokenRatio = computed(() => {
  const s = usageStats.value?.summary
  if (!s || !s.totalTokens) return 0
  return Math.min(100, Math.max(s.todayTokens ? 8 : 0, Math.round((s.todayTokens / s.totalTokens) * 100)))
})

function formatTokens(n?: number | null): string {
  const v = Number(n || 0)
  if (v >= 1_000_000) return `${(v / 1_000_000).toFixed(2)}M`
  if (v >= 10_000) return `${(v / 1_000).toFixed(1)}K`
  return v.toLocaleString('zh-CN')
}

function effortLabel(effort?: string): string {
  if (effort === 'high') return '最高'
  if (effort === 'low') return '轻量'
  return '均衡'
}

function statusTagType(status: string): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'SUCCESS') return 'success'
  if (status === 'FALLBACK') return 'warning'
  if (status === 'ERROR') return 'danger'
  return 'info'
}

function statusLabel(status: string): string {
  if (status === 'SUCCESS') return '成功'
  if (status === 'FALLBACK') return '规则降级'
  if (status === 'ERROR') return '失败'
  return status
}

function disposeCharts() {
  trendChart?.dispose()
  mixChart?.dispose()
  trendChart = null
  mixChart = null
}

function renderCharts() {
  if (activeTab.value !== 'usage' || !usageStats.value) return

  // 1. 每日请求与 Token 消耗趋势（对齐概览/监控规范：图例居顶无重叠，精致窄柱 + 平滑面积曲线）
  if (trendChartEl.value) {
    if (!trendChart) {
      trendChart = echarts.init(trendChartEl.value)
    }
    const rows = usageStats.value.dailyTrend || []
    trendChart.setOption({
      tooltip: warmTooltip('axis'),
      legend: {
        top: 0,
        right: 4,
        itemWidth: 10,
        itemHeight: 8,
        itemGap: 14,
        textStyle: { color: '#575651', fontSize: 11.5 }
      },
      grid: { top: 28, left: 8, right: 10, bottom: 4, containLabel: true },
      xAxis: {
        type: 'category',
        data: rows.map((r) => String(r.date || '').slice(5)),
        axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
        axisLabel: warmAxisLabel({ fontSize: 11 })
      },
      yAxis: [
        {
          type: 'value',
          minInterval: 1,
          splitNumber: 4,
          splitLine: warmSplitLine(),
          axisLabel: warmAxisLabel({ fontSize: 11 })
        },
        {
          type: 'value',
          splitNumber: 4,
          splitLine: { show: false },
          axisLabel: warmAxisLabel({
            fontSize: 11,
            color: '#7a7870',
            formatter: (v: number) => (v >= 1000 ? `${(v / 1000).toFixed(1)}k` : `${v}`)
          })
        }
      ],
      series: [
        {
          name: '请求次数',
          type: 'bar',
          yAxisIndex: 0,
          barMaxWidth: 14,
          itemStyle: { color: JI_CHART_COLORS.ink, borderRadius: [3, 3, 0, 0] },
          data: rows.map((r) => Number(r.requests || 0))
        },
        {
          name: 'Token 消耗',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          symbol: 'circle',
          symbolSize: 5,
          itemStyle: { color: JI_CHART_COLORS.accent },
          lineStyle: { color: JI_CHART_COLORS.accent, width: 2.2 },
          areaStyle: {
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: 'rgba(201,100,66,0.18)' },
              { offset: 1, color: 'rgba(201,100,66,0.01)' }
            ])
          },
          data: rows.map((r) => Number(r.totalTokens || 0))
        }
      ]
    })
  }

  // 2. 按 Agent Token 消耗占比（左环右图例，与概览看板完全统一）
  if (mixChartEl.value) {
    if (!mixChart) {
      mixChart = echarts.init(mixChartEl.value)
    }
    const agentRows = (usageStats.value.byAgent || []).slice(0, 6)
    const mixData = agentRows.length
      ? agentRows.map((a) => ({ name: a.agentCode, value: Number(a.totalTokens || 0) }))
      : [
          { name: 'Prompt 输入', value: Number(usageStats.value.summary.totalPromptTokens || 0) },
          { name: 'Completion 输出', value: Number(usageStats.value.summary.totalCompletionTokens || 0) }
        ]
    const total = Math.max(1, mixData.reduce((s, x) => s + x.value, 0))
    const valMap = new Map(mixData.map((x) => [x.name, x.value]))

    mixChart.setOption({
      tooltip: {
        ...warmTooltip('item'),
        formatter: (p: any) => `${p.name}: ${formatTokens(p.value)} Tokens (${p.percent}%)`
      },
      legend: {
        orient: 'vertical',
        right: 6,
        top: 'middle',
        itemWidth: 10,
        itemHeight: 10,
        itemGap: 10,
        textStyle: { color: '#575651', fontSize: 11.5 },
        formatter: (name: string) => {
          const short = name.length > 13 ? `${name.slice(0, 12)}…` : name
          const pct = (((valMap.get(name) || 0) / total) * 100).toFixed(1)
          return `${short}  ${pct}%`
        }
      },
      color: JI_CHART_PALETTE,
      series: [
        {
          type: 'pie',
          radius: ['50%', '78%'],
          center: ['31%', '50%'],
          avoidLabelOverlap: false,
          itemStyle: { borderRadius: 3, borderColor: '#ffffff', borderWidth: 2 },
          label: { show: false },
          data: mixData
        }
      ]
    })
  }
}

function handleResize() {
  if (resizeRafId) return
  resizeRafId = window.requestAnimationFrame(() => {
    resizeRafId = 0
    trendChart?.resize()
    mixChart?.resize()
  })
}

async function loadUsage() {
  usageLoading.value = true
  try {
    usageStats.value = await adminGetAiUsageApi(usageDays.value)
    usageLoading.value = false
    await nextTick()
    renderCharts()
  } catch {
    usageStats.value = null
  } finally {
    usageLoading.value = false
  }
}

async function loadAll() {
  loading.value = true
  try {
    const [mList, aList, dbList] = await Promise.all([
      adminListAiModelsApi(),
      adminListAiAgentsApi(),
      adminListAiDatabasesApi()
    ])
    models.value = mList
    agents.value = aList
    databases.value = dbList
    for (const a of aList) {
      agentEditState[a.agentCode] = {
        enabled: a.enabled === 1,
        roles: (a.allowedRoles || '').split(',').map((s) => s.trim()).filter(Boolean),
        dbs: (a.allowedDatabases || '').split(',').map((s) => s.trim()).filter(Boolean),
        dailyQuota: a.dailyQuota || 50,
        defaultModelId: a.defaultModelId ?? undefined,
        systemPrompt: a.systemPrompt || ''
      }
    }
  } finally {
    loading.value = false
  }
  loadUsage()
}

function handleProviderChange(provider: string) {
  const preset = providerPresets[provider]
  if (!preset || editingModelId.value) return
  modelForm.baseUrl = preset.baseUrl
  if (!modelForm.modelId) modelForm.modelId = preset.modelId
  modelForm.maxTokens = preset.maxTokens
  modelForm.temperature = preset.temp
  modelForm.thinkingEnabled = preset.thinking
}

function openCreateModel() {
  editingModelId.value = null
  Object.assign(modelForm, {
    name: '',
    provider: 'ZHIPU_GLM',
    modelId: 'GLM-4-Flash-250414',
    baseUrl: 'https://open.bigmodel.cn/api/paas/v4',
    apiKey: '',
    temperature: 0.6,
    topP: 0.95,
    maxTokens: 16384,
    thinkingEnabled: 1,
    reasoningEffort: 'high',
    isDefault: 0,
    enabled: 1,
    allowedRolesArr: ['ROLE_USER', 'ROLE_PROMOTER', 'ROLE_OPERATOR', 'ROLE_ADMIN'],
    description: ''
  })
  modelDialogOpen.value = true
}

function openEditModel(row: AiModelConfigItem) {
  editingModelId.value = row.id ?? null
  Object.assign(modelForm, {
    name: row.name,
    provider: row.provider,
    modelId: row.modelId,
    baseUrl: row.baseUrl || '',
    apiKey: row.apiKey || '',
    temperature: row.temperature ?? 0.6,
    topP: row.topP ?? 0.95,
    maxTokens: row.maxTokens ?? 16384,
    thinkingEnabled: row.thinkingEnabled ?? 0,
    reasoningEffort: row.reasoningEffort || 'high',
    isDefault: row.isDefault ?? 0,
    enabled: row.enabled ?? 1,
    allowedRolesArr: (row.allowedRoles || '').split(',').map((s) => s.trim()).filter(Boolean),
    description: row.description || ''
  })
  modelDialogOpen.value = true
}

async function saveModel() {
  if (!modelForm.name.trim() || !modelForm.modelId.trim()) {
    ElMessage.warning('请填写模型名称和 Model ID')
    return
  }
  savingModel.value = true
  try {
    const payload: AiModelConfigItem = {
      name: modelForm.name,
      provider: modelForm.provider,
      modelId: modelForm.modelId,
      baseUrl: modelForm.baseUrl,
      apiKey: modelForm.apiKey,
      temperature: modelForm.temperature,
      topP: modelForm.topP,
      maxTokens: modelForm.maxTokens,
      thinkingEnabled: modelForm.thinkingEnabled,
      reasoningEffort: modelForm.reasoningEffort,
      isDefault: modelForm.isDefault,
      enabled: modelForm.enabled,
      allowedRoles: modelForm.allowedRolesArr.join(','),
      description: modelForm.description
    }
    if (editingModelId.value) {
      await adminUpdateAiModelApi(editingModelId.value, payload)
      ElMessage.success('模型配置已更新')
    } else {
      await adminCreateAiModelApi(payload)
      ElMessage.success('新模型已接入')
    }
    modelDialogOpen.value = false
    loadAll()
  } finally {
    savingModel.value = false
  }
}

async function deleteModel(row: AiModelConfigItem) {
  if (!row.id) return
  await ElMessageBox.confirm(`确认删除模型「${row.name}」？`, '删除确认', { type: 'warning' })
  await adminDeleteAiModelApi(row.id)
  ElMessage.success('已删除模型')
  loadAll()
}

async function saveAgentPolicy(agent: AiAgentPolicyItem) {
  const state = agentEditState[agent.agentCode]
  if (!state) return
  savingAgentCode.value = agent.agentCode
  try {
    await adminUpdateAiAgentApi(agent.agentCode, {
      enabled: state.enabled ? 1 : 0,
      allowedRoles: state.roles.join(','),
      allowedDatabases: state.dbs.join(','),
      dailyQuota: state.dailyQuota,
      defaultModelId: state.defaultModelId ?? null,
      systemPrompt: state.systemPrompt
    })
    ElMessage.success(`已保存「${agent.agentName}」权限配置`)
    loadAll()
  } finally {
    savingAgentCode.value = null
  }
}

watch(usageDays, loadUsage)

watch(activeTab, async (tab) => {
  if (tab === 'usage') {
    await nextTick()
    disposeCharts()
    renderCharts()
  } else {
    disposeCharts()
  }
})

onMounted(() => {
  window.addEventListener('resize', handleResize)
  resizeObserver = new ResizeObserver(() => handleResize())
  if (pageRootRef.value) resizeObserver.observe(pageRootRef.value)
  loadAll()
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  if (resizeRafId) window.cancelAnimationFrame(resizeRafId)
  resizeObserver?.disconnect()
  disposeCharts()
})
</script>

<template>
  <div ref="pageRootRef" class="adm-ai">
    <!-- 顶部单行紧凑工具条（与概览看板保持完全一致的排版颗粒度） -->
    <div class="dash-top-row">
      <div class="dt-heading">
        <h2>AI 算力与权限中心</h2>
        <span class="dt-sub">观测调用频次与 Token 消耗，配置模型路由与 Agent 数据库授权</span>
      </div>

      <div class="dash-top-actions">
        <div class="seg-group" role="tablist" aria-label="AI 控制台视图切换">
          <button
            type="button"
            class="seg-btn"
            :class="{ active: activeTab === 'usage' }"
            @click="activeTab = 'usage'"
          >
            用量监控
          </button>
          <button
            type="button"
            class="seg-btn"
            :class="{ active: activeTab === 'models' }"
            @click="activeTab = 'models'"
          >
            模型路由<em>{{ models.length }}</em>
          </button>
          <button
            type="button"
            class="seg-btn"
            :class="{ active: activeTab === 'agents' }"
            @click="activeTab = 'agents'"
          >
            Agent 授权<em>{{ agents.length }}</em>
          </button>
        </div>

        <span class="dt-sep" aria-hidden="true" />

        <div v-if="activeTab === 'usage'" class="seg-group" role="group" aria-label="统计周期">
          <button
            v-for="d in ([7, 14, 30] as const)"
            :key="d"
            type="button"
            class="seg-btn"
            :class="{ active: usageDays === d }"
            @click="usageDays = d"
          >
            {{ d }} 天
          </button>
        </div>

        <button type="button" class="dt-btn" :disabled="usageLoading || loading" @click="activeTab === 'usage' ? loadUsage() : loadAll()">
          <el-icon><Refresh /></el-icon><span>刷新</span>
        </button>
        <button type="button" class="dt-btn primary" @click="openCreateModel">
          <el-icon><Plus /></el-icon><span>接入模型</span>
        </button>
      </div>
    </div>

    <!-- 页签 1：用量监控（扁平零套娃，与概览看板一致的 KPI 条 + 图表卡 + 明细表） -->
    <template v-if="activeTab === 'usage'">
      <el-skeleton v-if="usageLoading && !usageStats" :rows="6" animated />

      <template v-else-if="usageStats">
        <div class="kpi-strip">
          <div class="k-card">
            <div class="k-head">
              <span>周期请求次数</span>
              <em>今日 +{{ usageStats.summary.todayRequests }} 次</em>
            </div>
            <div class="k-val-row">
              <strong class="k-val">{{ usageStats.summary.totalRequests.toLocaleString('zh-CN') }}</strong>
              <small>规则降级 {{ usageStats.summary.fallbackRequests }} 次</small>
            </div>
            <div class="k-bar"><i :style="{ width: `${todayReqRatio}%` }" class="ink" /></div>
          </div>

          <div class="k-card">
            <div class="k-head">
              <span>累计 Token 消耗</span>
              <em>今日 {{ formatTokens(usageStats.summary.todayTokens) }}</em>
            </div>
            <div class="k-val-row">
              <strong class="k-val accent">{{ formatTokens(usageStats.summary.totalTokens) }}</strong>
              <small>含思考与输出 Token</small>
            </div>
            <div class="k-bar"><i :style="{ width: `${todayTokenRatio}%` }" class="terracotta" /></div>
          </div>

          <div class="k-card">
            <div class="k-head">
              <span>输入 / 输出分布</span>
              <em>输入占 {{ promptRatio }}%</em>
            </div>
            <div class="k-val-row">
              <strong class="k-val split">
                {{ formatTokens(usageStats.summary.totalPromptTokens) }}
                <span>/</span>
                {{ formatTokens(usageStats.summary.totalCompletionTokens) }}
              </strong>
              <small>Prompt / Output</small>
            </div>
            <div class="k-bar"><i :style="{ width: `${promptRatio}%` }" class="sand" /></div>
          </div>

          <div class="k-card">
            <div class="k-head">
              <span>调用成功率</span>
              <em>失败 {{ usageStats.summary.errorRequests }} 次</em>
            </div>
            <div class="k-val-row">
              <strong class="k-val">{{ usageStats.summary.successRate }}%</strong>
              <small>均耗 {{ usageStats.summary.avgLatencyMs }} ms</small>
            </div>
            <div class="k-bar">
              <i :style="{ width: `${Math.min(100, Math.max(0, usageStats.summary.successRate))}%` }" :class="successRateBarClass" />
            </div>
          </div>
        </div>

        <div class="charts-row">
          <section class="c-panel">
            <div class="c-head">
              <h3>每日请求与 Token 消耗趋势</h3>
              <span>近 {{ usageDays }} 天 · 左轴请求次数 / 右轴 Tokens</span>
            </div>
            <div ref="trendChartEl" class="c-box" />
          </section>

          <section class="c-panel">
            <div class="c-head">
              <h3>Agent Token 消耗占比</h3>
              <span>各模块算力分配</span>
            </div>
            <div ref="mixChartEl" class="c-box" />
          </section>
        </div>

        <div class="breakdown-row">
          <section class="c-panel table-panel">
            <div class="c-head">
              <h3>按模型统计</h3>
              <span>{{ usageStats.byModel.length }} 个活跃模型</span>
            </div>
            <el-table :data="usageStats.byModel" stripe size="small" empty-text="暂无调用记录">
              <el-table-column prop="modelId" label="Model ID" min-width="140" show-overflow-tooltip />
              <el-table-column prop="requests" label="请求" width="76" align="right" />
              <el-table-column label="总 Tokens" width="96" align="right">
                <template #default="{ row }">
                  <span class="mono-num">{{ formatTokens(row.totalTokens) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="均耗" width="84" align="right">
                <template #default="{ row }">
                  <span class="mono-num">{{ row.avgLatencyMs }}ms</span>
                </template>
              </el-table-column>
            </el-table>
          </section>

          <section class="c-panel table-panel">
            <div class="c-head">
              <h3>按 Agent 模块统计</h3>
              <span>{{ usageStats.byAgent.length }} 个已触发模块</span>
            </div>
            <el-table :data="usageStats.byAgent" stripe size="small" empty-text="暂无调用记录">
              <el-table-column prop="agentCode" label="Agent" min-width="130" show-overflow-tooltip />
              <el-table-column prop="requests" label="请求" width="76" align="right" />
              <el-table-column label="总 Tokens" width="96" align="right">
                <template #default="{ row }">
                  <span class="mono-num">{{ formatTokens(row.totalTokens) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="均耗" width="84" align="right">
                <template #default="{ row }">
                  <span class="mono-num">{{ row.avgLatencyMs }}ms</span>
                </template>
              </el-table-column>
            </el-table>
          </section>
        </div>

        <section v-if="usageStats.recentLogs.length" class="c-panel table-panel">
          <div class="c-head">
            <h3>最近调用明细</h3>
            <span>最新 {{ usageStats.recentLogs.length }} 条</span>
          </div>
          <div class="table-scroll-wrap">
            <el-table :data="usageStats.recentLogs" stripe size="small" style="width: 100%">
              <el-table-column prop="createdAt" label="时间" width="152" />
              <el-table-column prop="agentCode" label="Agent" width="136" show-overflow-tooltip />
              <el-table-column prop="modelId" label="模型" min-width="150" show-overflow-tooltip />
              <el-table-column label="输入 / 输出 / 总 Token" width="176" align="right">
                <template #default="{ row }">
                  <span class="mono-num">{{ row.promptTokens }} / {{ row.completionTokens }} / <b>{{ row.totalTokens }}</b></span>
                </template>
              </el-table-column>
              <el-table-column label="耗时" width="82" align="right">
                <template #default="{ row }"><span class="mono-num">{{ row.latencyMs }}ms</span></template>
              </el-table-column>
              <el-table-column label="状态" width="88" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="statusTagType(row.status)">{{ statusLabel(row.status) }}</el-tag>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </section>
      </template>

      <section v-else class="c-panel">
        <el-empty description="后端统计接口暂未就绪，请重启后端后刷新" :image-size="64" />
      </section>
    </template>

    <!-- 页签 2：模型路由配置 -->
    <template v-else-if="activeTab === 'models'">
      <div class="kpi-strip cols-3">
        <div class="k-card">
          <div class="k-head"><span>已接入模型</span><em>含规则引擎兜底</em></div>
          <div class="k-val-row">
            <strong class="k-val">{{ models.length }}</strong>
            <small>启用 {{ enabledModelCount }} 个</small>
          </div>
          <div class="k-bar">
            <i :style="{ width: `${models.length ? (enabledModelCount / models.length) * 100 : 0}%` }" class="emerald" />
          </div>
        </div>

        <div class="k-card">
          <div class="k-head"><span>当前默认路由</span><em>全局缺省模型</em></div>
          <div class="k-val-row">
            <strong class="k-val text-val">{{ defaultModelName }}</strong>
          </div>
          <div class="k-bar"><i style="width: 100%" class="ink" /></div>
        </div>

        <div class="k-card">
          <div class="k-head"><span>深度思考已开启</span><em>Reasoning Mode</em></div>
          <div class="k-val-row">
            <strong class="k-val">{{ models.filter((m) => m.thinkingEnabled === 1).length }}</strong>
            <small>支持高强度推理</small>
          </div>
          <div class="k-bar"><i style="width: 100%" class="terracotta" /></div>
        </div>
      </div>

      <section class="c-panel table-panel">
        <div class="c-head">
          <h3>AI 推理模型列表</h3>
          <span>支持智谱 GLM / DeepSeek / Qwen / OpenAI 兼容接口</span>
        </div>
        <div class="table-scroll-wrap">
          <el-table :data="models" v-loading="loading" stripe size="small" style="width: 100%">
            <el-table-column prop="name" label="模型名称" min-width="200" show-overflow-tooltip />
            <el-table-column prop="provider" label="类型" width="126">
              <template #default="{ row }">
                <el-tag size="small" :type="row.provider === 'LOCAL_RULE' ? 'info' : 'primary'">
                  {{ row.provider }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="modelId" label="Model ID" min-width="150" show-overflow-tooltip />
            <el-table-column label="API Key" width="112">
              <template #default="{ row }">
                <span class="muted-cell mono-num">{{ row.apiKey || '未配置' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="思考 &amp; 上限" width="146">
              <template #default="{ row }">
                <div class="status-cell">
                  <el-tag v-if="row.thinkingEnabled === 1" size="small" type="danger" effect="plain">
                    思考·{{ effortLabel(row.reasoningEffort) }}
                  </el-tag>
                  <span class="muted-cell mono-num">{{ row.maxTokens || 2048 }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="122">
              <template #default="{ row }">
                <div class="status-cell">
                  <el-tag size="small" :type="row.enabled === 1 ? 'success' : 'info'">
                    {{ row.enabled === 1 ? '启用' : '停用' }}
                  </el-tag>
                  <el-tag v-if="row.isDefault === 1" size="small" type="warning">默认</el-tag>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="适用角色" min-width="160">
              <template #default="{ row }">
                <div class="role-tags-cell">
                  <el-tag
                    v-for="r in (row.allowedRoles || '').split(',').filter(Boolean)"
                    :key="r"
                    size="small"
                    effect="plain"
                  >
                    {{ r.replace('ROLE_', '') }}
                  </el-tag>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="108" align="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openEditModel(row)">配置</el-button>
                <el-button
                  v-if="row.provider !== 'LOCAL_RULE'"
                  link
                  type="danger"
                  size="small"
                  @click="deleteModel(row)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </section>
    </template>

    <!-- 页签 3：Agent 权限与数据库授权（直接扁平白卡，去除灰白嵌套） -->
    <template v-else>
      <div class="kpi-strip cols-3">
        <div class="k-card">
          <div class="k-head"><span>专职 Agent 总数</span><em>独立隔离策略</em></div>
          <div class="k-val-row">
            <strong class="k-val">{{ agents.length }}</strong>
            <small>启用 {{ enabledAgentCount }} 个</small>
          </div>
          <div class="k-bar">
            <i :style="{ width: `${agents.length ? (enabledAgentCount / agents.length) * 100 : 0}%` }" class="emerald" />
          </div>
        </div>

        <div class="k-card">
          <div class="k-head"><span>可授权数据表域</span><em>按需最小权限</em></div>
          <div class="k-val-row">
            <strong class="k-val">{{ databases.length }}</strong>
            <small>防止越权检索与幻觉</small>
          </div>
          <div class="k-bar"><i style="width: 100%" class="terracotta" /></div>
        </div>

        <div class="k-card">
          <div class="k-head"><span>可用推理模型</span><em>支持单 Agent 绑定</em></div>
          <div class="k-val-row">
            <strong class="k-val">{{ enabledModelCount }}</strong>
            <small>留空即跟随默认路由</small>
          </div>
          <div class="k-bar"><i style="width: 100%" class="ink" /></div>
        </div>
      </div>

      <div class="agents-grid">
        <section v-for="ag in agents" :key="ag.agentCode" class="agent-policy-card">
          <div class="apc-top">
            <div style="min-width: 0">
              <span class="apc-code">{{ ag.agentCode }}</span>
              <h4>{{ ag.agentName }}</h4>
            </div>
            <el-switch v-model="agentEditState[ag.agentCode].enabled" />
          </div>

          <p class="apc-desc">{{ ag.description }}</p>

          <div class="apc-block">
            <label>授权调用角色</label>
            <el-checkbox-group v-model="agentEditState[ag.agentCode].roles" class="role-checks">
              <el-checkbox v-for="r in roleOptions" :key="r.value" :label="r.value">{{ r.label }}</el-checkbox>
            </el-checkbox-group>
          </div>

          <div class="apc-block">
            <label>可访问的数据库范围</label>
            <el-checkbox-group v-model="agentEditState[ag.agentCode].dbs" class="db-checks">
              <el-checkbox v-for="db in databases" :key="db.key" :label="db.key" class="db-check-item">
                <span class="db-label-text">{{ db.name }} <small class="db-cnt">{{ db.recordCount }}</small></span>
              </el-checkbox>
            </el-checkbox-group>
          </div>

          <div class="apc-row-2">
            <div class="apc-block">
              <label>默认绑定模型</label>
              <el-select
                v-model="agentEditState[ag.agentCode].defaultModelId"
                clearable
                placeholder="跟随系统默认"
                style="width: 100%"
              >
                <el-option v-for="m in models" :key="m.id" :label="m.name" :value="m.id!" />
              </el-select>
            </div>
            <div class="apc-block">
              <label>每日配额 (次/人)</label>
              <el-input-number v-model="agentEditState[ag.agentCode].dailyQuota" :min="1" :max="1000" style="width: 100%" />
            </div>
          </div>

          <div class="apc-block">
            <label>System Prompt</label>
            <el-input v-model="agentEditState[ag.agentCode].systemPrompt" type="textarea" :rows="2" />
          </div>

          <div class="apc-foot">
            <el-button type="primary" size="small" :loading="savingAgentCode === ag.agentCode" @click="saveAgentPolicy(ag)">
              保存权限配置
            </el-button>
          </div>
        </section>
      </div>
    </template>

    <!-- 模型编辑弹窗 -->
    <el-dialog v-model="modelDialogOpen" :title="editingModelId ? '配置 AI 模型' : '接入新 AI 模型'" width="600px">
      <el-form label-position="top">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="展示名称 *" required>
              <el-input v-model="modelForm.name" placeholder="如 智谱 GLM-4-Flash-250414" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="服务商类型">
              <el-select v-model="modelForm.provider" style="width: 100%" @change="handleProviderChange">
                <el-option label="智谱 GLM (BigModel)" value="ZHIPU_GLM" />
                <el-option label="DeepSeek" value="DEEPSEEK" />
                <el-option label="通义千问 Qwen" value="QWEN" />
                <el-option label="OpenAI 兼容接口" value="OPENAI_COMPAT" />
                <el-option label="内置规则引擎" value="LOCAL_RULE" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="Model ID *" required>
              <el-input v-model="modelForm.modelId" placeholder="如 GLM-4-Flash-250414" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="Base URL">
              <el-input v-model="modelForm.baseUrl" placeholder="https://open.bigmodel.cn/api/paas/v4" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="API Key（留空或保持脱敏则不覆盖）">
              <el-input v-model="modelForm.apiKey" type="password" show-password placeholder="填入对应平台 API Key" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="Temperature">
              <el-input-number v-model="modelForm.temperature" :min="0" :max="1" :step="0.05" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="Top-P">
              <el-input-number v-model="modelForm.topP" :min="0.1" :max="1" :step="0.05" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="Max Tokens">
              <el-input-number v-model="modelForm.maxTokens" :min="256" :max="32768" :step="512" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="深度思考模式">
              <el-switch
                v-model="modelForm.thinkingEnabled"
                :active-value="1"
                :inactive-value="0"
                active-text="开启"
                inactive-text="关闭"
              />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="思考强度">
              <el-select v-model="modelForm.reasoningEffort" :disabled="modelForm.thinkingEnabled !== 1" style="width: 100%">
                <el-option label="最高 (high)" value="high" />
                <el-option label="均衡 (medium)" value="medium" />
                <el-option label="轻量 (low)" value="low" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="开关与默认">
              <div style="display: flex; gap: 12px; align-items: center; height: 32px">
                <el-checkbox v-model="modelForm.enabled" :true-label="1" :false-label="0">启用</el-checkbox>
                <el-checkbox v-model="modelForm.isDefault" :true-label="1" :false-label="0">默认</el-checkbox>
              </div>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="适用角色">
              <el-checkbox-group v-model="modelForm.allowedRolesArr">
                <el-checkbox v-for="r in roleOptions" :key="r.value" :label="r.value">{{ r.label }}</el-checkbox>
              </el-checkbox-group>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="模型说明">
              <el-input v-model="modelForm.description" placeholder="说明适用场景与限流策略" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="modelDialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="savingModel" @click="saveModel">保存模型</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.adm-ai {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
}

/* 与 AdminDashboardView.vue 完全一致的紧凑单行头部 */
.dash-top-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--ji-border);
  min-width: 0;
  flex-wrap: wrap;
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
  flex-wrap: wrap;
  flex-shrink: 0;
}
.seg-group {
  display: inline-flex;
  align-items: center;
  padding: 2px;
  border-radius: 6px;
  background: var(--ji-surface-soft);
  border: 1px solid var(--ji-border);
  gap: 2px;
}
.seg-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 26px;
  padding: 0 10px;
  border: 0;
  border-radius: 4px;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.seg-btn:hover {
  color: var(--ji-ink);
}
.seg-btn.active {
  background: var(--ji-surface);
  color: var(--ji-ink);
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(20, 20, 19, 0.08);
}
.seg-btn em {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 10.5px;
  color: var(--ji-text-tertiary);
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
.dt-btn:hover:not(:disabled) {
  background: var(--ji-surface-soft);
}
.dt-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.dt-btn.primary {
  background: var(--ji-ink);
  color: var(--ji-bg);
  border-color: var(--ji-ink);
}
.dt-btn.primary:hover {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
}

/* 与 AdminDashboardView.vue 完全一致的 KPI 卡片颗粒度 */
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}
.kpi-strip.cols-3 {
  grid-template-columns: repeat(3, minmax(0, 1fr));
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
  white-space: nowrap;
}
.k-val.accent {
  color: var(--ji-accent);
}
.k-val.split {
  font-size: 21px;
}
.k-val.split span {
  font-size: 15px;
  font-weight: 400;
  color: var(--ji-text-tertiary);
  margin: 0 2px;
}
.k-val.text-val {
  font-size: 17px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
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
.k-bar i {
  display: block;
  height: 100%;
  border-radius: 2px;
}
.k-bar i.emerald {
  background: #2b6b56;
}
.k-bar i.terracotta {
  background: #c96442;
}
.k-bar i.sand {
  background: #d49a6a;
}
.k-bar i.ink {
  background: #141413;
}

/* 扁平白底图表与表格面板（零套娃） */
.charts-row {
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr);
  gap: 12px;
}
.breakdown-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.c-panel {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 13px 18px 12px;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.table-panel {
  padding-bottom: 14px;
}
.c-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 12px;
  margin-bottom: 8px;
  flex-shrink: 0;
}
.c-head h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
}
.c-head span {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
}
.c-box {
  width: 100%;
  height: 256px;
}
.table-scroll-wrap {
  width: 100%;
  overflow-x: auto;
}
.mono-num {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: var(--ji-text-secondary);
}
.muted-cell {
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.status-cell,
.role-tags-cell {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
}

/* Agent 权限卡片（直接扁平白卡，去除三层套娃） */
.agents-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.agent-policy-card {
  padding: 16px 20px;
  border-radius: 10px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
}
.apc-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
}
.apc-code {
  display: inline-block;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 600;
  color: #f4b084;
  background: var(--ji-terminal-bg);
  padding: 2px 7px;
  border-radius: 4px;
  margin-bottom: 4px;
}
.apc-top h4 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--ji-ink);
}
.apc-desc {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  line-height: 1.5;
}
.apc-block {
  min-width: 0;
}
.apc-block label {
  display: block;
  font-size: 12px;
  font-weight: 600;
  color: var(--ji-text-secondary);
  margin-bottom: 6px;
}
.role-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 14px;
}
.db-checks {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px 12px;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
}
:deep(.db-check-item) {
  height: auto !important;
  margin-right: 0 !important;
  align-items: flex-start;
  white-space: normal;
}
:deep(.db-check-item .el-checkbox__label) {
  white-space: normal;
  line-height: 1.45;
  font-size: 12.5px;
}
.db-label-text {
  color: var(--ji-ink);
}
.db-cnt {
  color: var(--ji-text-tertiary);
  font-size: 11px;
  margin-left: 3px;
  font-variant-numeric: tabular-nums;
}
.apc-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  min-width: 0;
}
.apc-foot {
  display: flex;
  justify-content: flex-end;
  padding-top: 8px;
  border-top: 1px solid var(--ji-border);
}

@media (max-width: 1320px) {
  .dt-sub {
    display: none;
  }
  .k-val-row {
    flex-direction: column;
    align-items: flex-start;
    gap: 2px;
  }
}
@media (max-width: 1120px) {
  .charts-row,
  .breakdown-row,
  .agents-grid {
    grid-template-columns: 1fr;
  }
  .kpi-strip,
  .kpi-strip.cols-3 {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 680px) {
  .kpi-strip,
  .kpi-strip.cols-3,
  .db-checks,
  .apc-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
