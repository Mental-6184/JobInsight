<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import * as echarts from '@/utils/echarts'
import { JI_CHART_COLORS, warmTooltip, warmAxisLabel, warmSplitLine } from '@/utils/echartsTheme'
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

const loading = ref(true)
const usageLoading = ref(false)
const usageDays = ref<7 | 14 | 30>(7)
const usageStats = ref<AiUsageStatsVO | null>(null)
const trendChartEl = ref<HTMLElement | null>(null)
let trendChart: echarts.ECharts | null = null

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

const providerPresets: Record<string, { baseUrl: string; modelId: string; maxTokens: number; temp: number; thinking: number }> = {
  ZHIPU_GLM: { baseUrl: 'https://open.bigmodel.cn/api/paas/v4', modelId: 'GLM-4-Flash-250414', maxTokens: 16384, temp: 0.6, thinking: 1 },
  DEEPSEEK: { baseUrl: 'https://api.deepseek.com/v1', modelId: 'deepseek-chat', maxTokens: 8192, temp: 0.3, thinking: 0 },
  QWEN: { baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1', modelId: 'qwen-max', maxTokens: 8192, temp: 0.3, thinking: 0 },
  OPENAI_COMPAT: { baseUrl: 'https://api.openai.com/v1', modelId: 'gpt-4o-mini', maxTokens: 4096, temp: 0.3, thinking: 0 }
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

function renderTrendChart() {
  if (!trendChartEl.value || !usageStats.value) return
  if (!trendChart) {
    trendChart = echarts.init(trendChartEl.value)
  }
  const rows = usageStats.value.dailyTrend || []
  const dates = rows.map((r) => r.date.slice(5))
  const reqs = rows.map((r) => r.requests)
  const toks = rows.map((r) => r.totalTokens)

  trendChart.setOption({
    grid: { left: 52, right: 60, top: 34, bottom: 28 },
    tooltip: warmTooltip('axis'),
    legend: {
      right: 0,
      top: 0,
      itemWidth: 10,
      itemHeight: 10,
      textStyle: { color: '#575651', fontSize: 12.5 }
    },
    xAxis: {
      type: 'category',
      data: dates,
      axisLine: { lineStyle: { color: JI_CHART_COLORS.axisLine } },
      axisLabel: warmAxisLabel()
    },
    yAxis: [
      {
        type: 'value',
        name: '请求(次)',
        nameTextStyle: { color: '#7A7870', fontSize: 12 },
        splitLine: warmSplitLine(),
        axisLabel: warmAxisLabel()
      },
      {
        type: 'value',
        name: 'Tokens',
        nameTextStyle: { color: '#7A7870', fontSize: 12 },
        splitLine: { show: false },
        axisLabel: warmAxisLabel({
          formatter: (v: number) => (v >= 1000 ? `${(v / 1000).toFixed(1)}k` : `${v}`)
        })
      }
    ],
    series: [
      {
        name: '请求次数',
        type: 'bar',
        yAxisIndex: 0,
        barMaxWidth: 28,
        itemStyle: { color: JI_CHART_COLORS.ink, borderRadius: [4, 4, 0, 0] },
        data: reqs
      },
      {
        name: 'Token 消耗',
        type: 'line',
        yAxisIndex: 1,
        smooth: true,
        symbol: 'circle',
        symbolSize: 6,
        itemStyle: { color: JI_CHART_COLORS.accent },
        lineStyle: { color: JI_CHART_COLORS.accent, width: 2.4 },
        areaStyle: { color: 'rgba(201,100,66,0.12)' },
        data: toks
      }
    ]
  })
}

async function loadUsage() {
  usageLoading.value = true
  try {
    usageStats.value = await adminGetAiUsageApi(usageDays.value)
    await nextTick()
    renderTrendChart()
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

function handleResize() {
  trendChart?.resize()
}

watch(usageDays, loadUsage)

onMounted(() => {
  loadAll()
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  trendChart?.dispose()
  trendChart = null
})
</script>

<template>
  <div class="ai-admin-page">
    <div class="ai-page-head">
      <div>
        <h2>AI 算力监控与 Agent 授权中心</h2>
        <p>统一观测大模型请求频次与 Token 消耗，配置模型路由、深度思考参数及各专职 Agent 数据库授权</p>
      </div>
    </div>

    <!-- 0. AI 请求次数与 Token 用量统计 -->
    <div class="admin-panel" v-loading="usageLoading">
      <div class="panel-head">
        <div>
          <h3>AI 请求次数与 Token 使用统计</h3>
          <p>实时记录智谱 GLM 等大模型的调用频次、输入/输出 Token 消耗、平均延迟与异常降级情况</p>
        </div>
        <div class="usage-toolbar">
          <div class="range-tabs">
            <button
              v-for="d in ([7, 14, 30] as const)"
              :key="d"
              type="button"
              class="range-btn"
              :class="{ active: usageDays === d }"
              @click="usageDays = d"
            >
              近 {{ d }} 天
            </button>
          </div>
          <el-button size="small" :icon="Refresh" @click="loadUsage">刷新</el-button>
        </div>
      </div>

      <template v-if="usageStats">
        <div class="usage-kpi-grid">
          <div class="u-kpi">
            <span class="u-kpi-label">周期请求次数</span>
            <strong>{{ usageStats.summary.totalRequests.toLocaleString('zh-CN') }}</strong>
            <small>今日新增 {{ usageStats.summary.todayRequests }} 次 · 降级 {{ usageStats.summary.fallbackRequests }}</small>
          </div>
          <div class="u-kpi accent">
            <span class="u-kpi-label">累计 Token 消耗</span>
            <strong>{{ formatTokens(usageStats.summary.totalTokens) }}</strong>
            <small>今日 {{ formatTokens(usageStats.summary.todayTokens) }} Tokens</small>
          </div>
          <div class="u-kpi">
            <span class="u-kpi-label">输入 / 输出 Token</span>
            <strong class="u-kpi-split">
              {{ formatTokens(usageStats.summary.totalPromptTokens) }}
              <span>/</span>
              {{ formatTokens(usageStats.summary.totalCompletionTokens) }}
            </strong>
            <small>Prompt 输入 · Completion 含思考输出</small>
          </div>
          <div class="u-kpi">
            <span class="u-kpi-label">调用成功率 &amp; 平均耗时</span>
            <strong>{{ usageStats.summary.successRate }}%</strong>
            <small>平均响应 {{ usageStats.summary.avgLatencyMs }} ms · 失败 {{ usageStats.summary.errorRequests }}</small>
          </div>
        </div>

        <div class="trend-box">
          <div class="sub-section-title">每日请求与 Token 消耗趋势</div>
          <div ref="trendChartEl" class="trend-chart" />
        </div>

        <div class="breakdown-grid">
          <div class="bd-card">
            <div class="sub-section-title">按模型统计</div>
            <el-table :data="usageStats.byModel" stripe empty-text="暂无调用记录">
              <el-table-column prop="modelId" label="Model ID" min-width="140" show-overflow-tooltip />
              <el-table-column prop="requests" label="请求次数" width="92" align="right" />
              <el-table-column label="总 Tokens" width="104" align="right">
                <template #default="{ row }">{{ formatTokens(row.totalTokens) }}</template>
              </el-table-column>
              <el-table-column label="均耗" width="84" align="right">
                <template #default="{ row }">{{ row.avgLatencyMs }}ms</template>
              </el-table-column>
            </el-table>
          </div>

          <div class="bd-card">
            <div class="sub-section-title">按 Agent 模块统计</div>
            <el-table :data="usageStats.byAgent" stripe empty-text="暂无调用记录">
              <el-table-column prop="agentCode" label="Agent" min-width="130" show-overflow-tooltip />
              <el-table-column prop="requests" label="请求次数" width="92" align="right" />
              <el-table-column label="总 Tokens" width="104" align="right">
                <template #default="{ row }">{{ formatTokens(row.totalTokens) }}</template>
              </el-table-column>
              <el-table-column label="均耗" width="84" align="right">
                <template #default="{ row }">{{ row.avgLatencyMs }}ms</template>
              </el-table-column>
            </el-table>
          </div>
        </div>

        <div v-if="usageStats.recentLogs.length" class="recent-logs-box">
          <div class="sub-section-title">最近调用明细（最新 20 条）</div>
          <div class="table-scroll-wrap">
            <el-table :data="usageStats.recentLogs" stripe style="width: 100%">
              <el-table-column prop="createdAt" label="时间" width="152" />
              <el-table-column prop="agentCode" label="Agent" width="132" show-overflow-tooltip />
              <el-table-column prop="modelId" label="模型" min-width="150" show-overflow-tooltip />
              <el-table-column label="输入 / 输出 / 总 Token" width="170" align="right">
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
        </div>
      </template>
      <el-empty v-else description="后端统计接口暂未就绪，请重启后端后刷新" :image-size="64" />
    </div>

    <!-- 1. AI 模型配置与角色权限 -->
    <div class="admin-panel" style="margin-top: 18px">
      <div class="panel-head">
        <div>
          <h3>AI 推理模型接入与角色权限</h3>
          <p>支持智谱 GLM / DeepSeek / Qwen / OpenAI 兼容大模型，灵活配置深度思考与最高性能参数</p>
        </div>
        <el-button type="primary" :icon="Plus" @click="openCreateModel">接入新模型</el-button>
      </div>

      <div class="table-scroll-wrap">
        <el-table :data="models" v-loading="loading" stripe style="width: 100%">
          <el-table-column prop="name" label="模型名称" min-width="210" show-overflow-tooltip />
          <el-table-column prop="provider" label="类型" width="128">
            <template #default="{ row }">
              <el-tag size="small" :type="row.provider === 'LOCAL_RULE' ? 'info' : 'primary'">{{ row.provider }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="modelId" label="Model ID" min-width="150" show-overflow-tooltip />
          <el-table-column label="API Key" width="110">
            <template #default="{ row }">
              <span class="muted-cell">{{ row.apiKey || '未配置' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="思考 &amp; 性能" width="146">
            <template #default="{ row }">
              <div class="status-cell">
                <el-tag v-if="row.thinkingEnabled === 1" size="small" type="danger" effect="plain">
                  思考·{{ effortLabel(row.reasoningEffort) }}
                </el-tag>
                <span class="muted-cell">{{ row.maxTokens || 2048 }} tok</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="132">
            <template #default="{ row }">
              <div class="status-cell">
                <el-tag size="small" :type="row.enabled === 1 ? 'success' : 'info'">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
                <el-tag v-if="row.isDefault === 1" size="small" type="warning">默认</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="适用角色" min-width="170">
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
              <el-button v-if="row.provider !== 'LOCAL_RULE'" link type="danger" size="small" @click="deleteModel(row)">
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </div>

    <!-- 2. Agent 模块权力与数据库访问授权 -->
    <div class="admin-panel" style="margin-top: 18px">
      <div class="panel-head">
        <div>
          <h3>Agent 模块权限与数据库授权</h3>
          <p>为每个专职 Agent 独立分配可调用角色、允许查询的数据库范围、默认模型及系统提示词</p>
        </div>
      </div>

      <div class="agents-grid">
        <div v-for="ag in agents" :key="ag.agentCode" class="agent-policy-card">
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
                <span class="db-label-text">{{ db.name }} <small class="db-cnt">{{ db.recordCount }} 条</small></span>
              </el-checkbox>
            </el-checkbox-group>
          </div>

          <div class="apc-row-2">
            <div class="apc-block">
              <label>默认绑定模型</label>
              <el-select v-model="agentEditState[ag.agentCode].defaultModelId" clearable placeholder="跟随系统默认" style="width: 100%">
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
            <el-button type="primary" :loading="savingAgentCode === ag.agentCode" @click="saveAgentPolicy(ag)">
              保存权限配置
            </el-button>
          </div>
        </div>
      </div>
    </div>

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
.ai-admin-page {
  min-width: 0;
  max-width: 100%;
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.ai-page-head {
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ji-border);
}
.ai-page-head h2 {
  margin: 0 0 6px;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.ai-page-head p {
  margin: 0;
  font-size: 13.5px;
  color: var(--ji-text-secondary);
}
.admin-panel {
  background: var(--ji-surface);
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  padding: 26px 28px;
  min-width: 0;
  overflow: hidden;
  margin-top: 0 !important;
}
.panel-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 20px;
}
.panel-head h3 {
  margin: 0 0 4px;
  font-size: 17px;
  font-weight: 600;
  color: var(--ji-ink);
}
.panel-head p {
  margin: 0;
  font-size: 13px;
  color: var(--ji-text-secondary);
}

/* 用量统计样式 */
.usage-toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.range-tabs {
  display: inline-flex;
  padding: 3px;
  border-radius: 6px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  gap: 2px;
}
.range-btn {
  border: 0;
  background: transparent;
  padding: 6px 12px;
  border-radius: 4px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
.range-btn.active {
  background: var(--ji-ink);
  color: var(--ji-bg);
  font-weight: 600;
}
.usage-kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 20px;
}
.u-kpi {
  padding: 20px 22px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}
.u-kpi.accent {
  background: #FBF2EC;
  border-color: rgba(201, 100, 66, 0.25);
}
.u-kpi-label {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
}
.u-kpi strong {
  font-size: 32px;
  font-weight: 700;
  letter-spacing: -0.025em;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
  line-height: 1.12;
}
.u-kpi.accent strong {
  color: var(--ji-accent);
}
.u-kpi-split span {
  font-size: 20px;
  font-weight: 400;
  color: var(--ji-text-tertiary);
  margin: 0 4px;
}
.u-kpi small {
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.trend-box {
  padding: 18px 20px 12px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  margin-bottom: 18px;
}
.sub-section-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  margin-bottom: 12px;
}
.trend-chart {
  width: 100%;
  height: 300px;
}
.breakdown-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
  margin-bottom: 18px;
}
.bd-card {
  padding: 18px 20px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  min-width: 0;
}
.recent-logs-box {
  padding: 18px 20px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
}
.mono-num {
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
  color: var(--ji-text-secondary);
}

.table-scroll-wrap {
  width: 100%;
  overflow-x: auto;
}
.muted-cell {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}
.status-cell,
.role-tags-cell {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  align-items: center;
}

.agents-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 18px;
}
.agent-policy-card {
  padding: 24px;
  border-radius: 10px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
  overflow: hidden;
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
  font-size: 12px;
  font-weight: 600;
  color: #F4B084;
  background: var(--ji-terminal-bg);
  padding: 3px 9px;
  border-radius: 4px;
  margin-bottom: 6px;
}
.apc-top h4 {
  margin: 0;
  font-size: 16.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.apc-desc {
  margin: 0;
  font-size: 13.5px;
  color: var(--ji-text-secondary);
  line-height: 1.6;
}
.apc-block {
  min-width: 0;
}
.apc-block label {
  display: block;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-text-secondary);
  margin-bottom: 8px;
}
.role-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
}
.db-checks {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--ji-surface);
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
  line-height: 1.5;
  font-size: 13px;
}
.db-label-text {
  color: var(--ji-ink);
}
.db-cnt {
  color: var(--ji-text-tertiary);
  font-size: 12px;
  margin-left: 4px;
  font-variant-numeric: tabular-nums;
}
.apc-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
  min-width: 0;
}
.apc-foot {
  display: flex;
  justify-content: flex-end;
  padding-top: 6px;
}

@media (max-width: 1140px) {
  .usage-kpi-grid,
  .breakdown-grid,
  .agents-grid,
  .apc-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
