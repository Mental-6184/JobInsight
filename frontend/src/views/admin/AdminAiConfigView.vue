<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { Plus } from '@element-plus/icons-vue'
import {
  adminCreateAiModelApi,
  adminDeleteAiModelApi,
  adminListAiAgentsApi,
  adminListAiDatabasesApi,
  adminListAiModelsApi,
  adminUpdateAiAgentApi,
  adminUpdateAiModelApi
} from '@/api/admin'
import type { AiAgentPolicyItem, AiModelConfigItem } from '@/types/api'
import { ElMessage, ElMessageBox } from 'element-plus'

const loading = ref(true)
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

const modelForm = reactive({
  name: '',
  provider: 'OPENAI_COMPAT',
  modelId: '',
  baseUrl: 'https://api.deepseek.com/v1',
  apiKey: '',
  temperature: 0.3,
  maxTokens: 4096,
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
}

function openCreateModel() {
  editingModelId.value = null
  Object.assign(modelForm, {
    name: '',
    provider: 'OPENAI_COMPAT',
    modelId: '',
    baseUrl: 'https://api.deepseek.com/v1',
    apiKey: '',
    temperature: 0.3,
    maxTokens: 4096,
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
    temperature: row.temperature ?? 0.3,
    maxTokens: row.maxTokens ?? 2048,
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
      maxTokens: modelForm.maxTokens,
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

onMounted(loadAll)
</script>

<template>
  <div class="ai-admin-page">
    <!-- 1. AI 模型配置与角色权限 -->
    <div class="admin-panel">
      <div class="panel-head">
        <div>
          <h3>AI 推理模型接入与角色权限</h3>
          <p>接入 OpenAI / DeepSeek / Qwen 兼容大模型，控制各角色可用模型与默认优先级</p>
        </div>
        <el-button type="primary" :icon="Plus" @click="openCreateModel">接入新模型</el-button>
      </div>

      <div class="table-scroll-wrap">
        <el-table :data="models" v-loading="loading" stripe style="width: 100%">
          <el-table-column prop="name" label="模型名称" min-width="190" show-overflow-tooltip />
          <el-table-column prop="provider" label="类型" width="128">
            <template #default="{ row }">
              <el-tag size="small" :type="row.provider === 'LOCAL_RULE' ? 'info' : 'primary'">{{ row.provider }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="modelId" label="Model ID" min-width="130" show-overflow-tooltip />
          <el-table-column label="API Key" width="110">
            <template #default="{ row }">
              <span class="muted-cell">{{ row.apiKey || '未配置' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="136">
            <template #default="{ row }">
              <div class="status-cell">
                <el-tag size="small" :type="row.enabled === 1 ? 'success' : 'info'">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
                <el-tag v-if="row.isDefault === 1" size="small" type="warning">默认</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="适用角色" min-width="180">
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

    <el-dialog v-model="modelDialogOpen" :title="editingModelId ? '配置 AI 模型' : '接入新 AI 模型'" width="580px">
      <el-form label-position="top">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="展示名称 *" required>
              <el-input v-model="modelForm.name" placeholder="如 DeepSeek-V3 / Qwen-Max" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="服务商类型">
              <el-select v-model="modelForm.provider" style="width: 100%">
                <el-option label="OpenAI 兼容接口" value="OPENAI_COMPAT" />
                <el-option label="DeepSeek" value="DEEPSEEK" />
                <el-option label="通义千问 Qwen" value="QWEN" />
                <el-option label="内置规则引擎" value="LOCAL_RULE" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="Model ID *" required>
              <el-input v-model="modelForm.modelId" placeholder="如 deepseek-chat / gpt-4o-mini" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="Base URL">
              <el-input v-model="modelForm.baseUrl" placeholder="https://api.deepseek.com/v1" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="API Key（留空或保持脱敏则不覆盖）">
              <el-input v-model="modelForm.apiKey" type="password" show-password placeholder="sk-..." />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="Temperature">
              <el-input-number v-model="modelForm.temperature" :min="0" :max="1.5" :step="0.1" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="Max Tokens">
              <el-input-number v-model="modelForm.maxTokens" :min="256" :max="32768" :step="512" style="width: 100%" />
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
}
.admin-panel {
  background: var(--ji-surface);
  border-radius: 18px;
  border: 1px solid var(--ji-border);
  padding: 22px 24px;
  min-width: 0;
  overflow: hidden;
}
.panel-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}
.panel-head h3 {
  margin: 0 0 4px;
  font-size: 16.5px;
  color: var(--ji-ink);
}
.panel-head p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}
.table-scroll-wrap {
  width: 100%;
  overflow-x: auto;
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
}

.agents-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}
.agent-policy-card {
  padding: 18px 20px;
  border-radius: 14px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 12px;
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
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 10.5px;
  font-weight: 600;
  color: var(--ji-text-secondary);
  background: var(--ji-surface-soft);
  padding: 2px 7px;
  border-radius: 5px;
  margin-bottom: 4px;
}
.apc-top h4 {
  margin: 0;
  font-size: 15px;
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
  font-size: 11.5px;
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
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border-radius: 10px;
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
  line-height: 1.45;
  font-size: 12.5px;
}
.db-label-text {
  color: var(--ji-ink);
}
.db-cnt {
  color: var(--ji-text-tertiary);
  font-size: 11px;
  margin-left: 4px;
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
  padding-top: 4px;
}

@media (max-width: 1140px) {
  .agents-grid,
  .apc-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
