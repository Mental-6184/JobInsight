<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { adminListAuditLogsApi, adminListConfigsApi, adminUpdateConfigApi } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'

interface AuditLogRow {
  id: number
  operatorName: string
  module: string
  action: string
  detail: string
  ipAddress: string
  result: string
  createdAt: string
}
interface ConfigRow {
  id: number
  configKey: string
  configValue: string
  isSensitive: number
  description: string
}

const logs = ref<AuditLogRow[]>([])
const configs = ref<ConfigRow[]>([])
const keyword = ref('')
const moduleFilter = ref('')

const modules = computed(() => Array.from(new Set(logs.value.map((l) => l.module).filter(Boolean))))

const filteredLogs = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return logs.value.filter((l) => {
    if (moduleFilter.value && l.module !== moduleFilter.value) return false
    if (!q) return true
    return `${l.operatorName} ${l.module} ${l.action} ${l.detail || ''}`.toLowerCase().includes(q)
  })
})

function isBooleanVal(val: string) {
  return val === 'true' || val === 'false'
}

function fmtIp(ip?: string) {
  if (!ip) return '—'
  if (ip === '0:0:0:0:0:0:0:1' || ip === '::1') return 'localhost'
  return ip
}

function fmtTime(raw?: string) {
  if (!raw) return '—'
  return raw.replace('T', ' ').slice(0, 19)
}

async function load() {
  const [l, c] = await Promise.all([adminListAuditLogsApi(1, 50), adminListConfigsApi()])
  logs.value = l.records
  configs.value = c
}

async function toggleBoolConfig(row: ConfigRow, next: boolean) {
  await adminUpdateConfigApi(row.configKey, String(next))
  row.configValue = String(next)
  ElMessage.success(`已将 ${row.configKey} 更新为 ${next ? '开启' : '关闭'}`)
  const l = await adminListAuditLogsApi(1, 50)
  logs.value = l.records
}

async function editConfig(row: ConfigRow) {
  const { value } = await ElMessageBox.prompt(`修改参数 ${row.configKey}`, '系统参数配置', {
    inputValue: row.configValue
  })
  await adminUpdateConfigApi(row.configKey, value)
  ElMessage.success('参数已更新并写入审计日志')
  load()
}

onMounted(load)
</script>

<template>
  <div class="adm-audit-page">
    <div class="aa-head">
      <div>
        <h2>审计日志与系统参数</h2>
        <p>实时开关核心系统能力，并可追溯每一次管理员变更记录。</p>
      </div>
    </div>

    <!-- 系统参数卡片网格（布尔值直接用拨动开关） -->
    <section class="cfg-grid">
      <div v-for="c in configs" :key="c.id" class="cfg-card">
        <div class="cfg-top">
          <code class="cfg-key">{{ c.configKey }}</code>
          <el-switch
            v-if="isBooleanVal(c.configValue)"
            :model-value="c.configValue === 'true'"
            active-color="#0f766e"
            @change="(val: any) => toggleBoolConfig(c, Boolean(val))"
          />
          <button v-else type="button" class="cfg-edit-btn" @click="editConfig(c)">
            {{ c.configValue }} · 修改
          </button>
        </div>
        <p class="cfg-desc">{{ c.description }}</p>
      </div>
    </section>

    <!-- 审计日志面板 -->
    <section class="log-panel">
      <div class="lp-head">
        <h3>后台操作审计日志</h3>
        <div class="lp-tools">
          <el-input v-model="keyword" placeholder="搜索操作人、动作或详情..." clearable style="width: 240px">
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
          <el-select v-model="moduleFilter" placeholder="全部模块" clearable style="width: 120px">
            <el-option v-for="m in modules" :key="m" :label="m" :value="m" />
          </el-select>
        </div>
      </div>

      <el-table :data="filteredLogs" class="log-table">
        <el-table-column label="时间" width="166">
          <template #default="{ row }">
            <span class="mono-time">{{ fmtTime(row.createdAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="operatorName" label="操作人" width="104" />
        <el-table-column label="模块" width="104">
          <template #default="{ row }">
            <span class="mod-pill">{{ row.module }}</span>
          </template>
        </el-table-column>
        <el-table-column label="动作" width="156">
          <template #default="{ row }">
            <code class="act-code">{{ row.action }}</code>
          </template>
        </el-table-column>
        <el-table-column prop="detail" label="变更详情" min-width="200">
          <template #default="{ row }">
            <span class="detail-txt">{{ row.detail || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="来源 IP" width="110">
          <template #default="{ row }">
            <span class="ip-txt">{{ fmtIp(row.ipAddress) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="84" align="right">
          <template #default="{ row }">
            <span class="res-pill" :class="row.result === 'SUCCESS' ? 'ok' : 'err'">
              {{ row.result === 'SUCCESS' ? '成功' : '失败' }}
            </span>
          </template>
        </el-table-column>
      </el-table>
    </section>
  </div>
</template>

<style scoped>
.adm-audit-page { display: flex; flex-direction: column; gap: 16px; }
.aa-head h2 { margin: 0 0 3px; font-size: 20px; font-weight: 700; color: #141413; }
.aa-head p { margin: 0; font-size: 13px; color: #5e5d59; }

.cfg-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.cfg-card {
  background: #ffffff; border: 1px solid rgba(20,20,19,0.085); border-radius: 13px; padding: 15px 18px;
  display: flex; flex-direction: column; gap: 6px;
}
.cfg-top { display: flex; justify-content: space-between; align-items: center; gap: 10px; }
.cfg-key { font-family: ui-monospace, SFMono-Regular, monospace; font-size: 13px; font-weight: 700; color: #141413; background: #f2f0ea; padding: 2px 8px; border-radius: 6px; }
.cfg-edit-btn {
  padding: 4px 11px; border-radius: 7px; border: 1px solid rgba(20,20,19,0.14);
  background: #faf9f5; color: #141413; font-size: 12px; font-weight: 600; cursor: pointer;
}
.cfg-edit-btn:hover { background: #141413; color: #faf9f5; }
.cfg-desc { margin: 0; font-size: 12.5px; color: #5e5d59; }

.log-panel { background: #ffffff; border: 1px solid rgba(20,20,19,0.085); border-radius: 14px; padding: 16px 18px; }
.lp-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 14px; }
.lp-head h3 { margin: 0; font-size: 15px; font-weight: 700; color: #141413; }
.lp-tools { display: flex; gap: 8px; flex-wrap: wrap; }

.mono-time { font-family: ui-monospace, SFMono-Regular, monospace; font-size: 12px; color: #5e5d59; font-variant-numeric: tabular-nums; }
.mod-pill { font-size: 11px; font-weight: 600; padding: 2px 8px; border-radius: 5px; background: #f2f0ea; color: #141413; }
.act-code { font-family: ui-monospace, SFMono-Regular, monospace; font-size: 11.5px; color: #2563eb; background: #eff6ff; padding: 2px 6px; border-radius: 4px; }
.detail-txt { font-size: 12.5px; color: #3f3e3b; }
.ip-txt { font-family: ui-monospace, SFMono-Regular, monospace; font-size: 11.5px; color: #87867f; }
.res-pill { font-size: 11px; font-weight: 600; padding: 2px 8px; border-radius: 999px; }
.res-pill.ok { background: #ecfdf5; color: #0f766e; }
.res-pill.err { background: #fef2f2; color: #b91c1c; }

@media (max-width: 900px) { .cfg-grid { grid-template-columns: 1fr; } }
</style>
