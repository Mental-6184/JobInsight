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
            style="--el-switch-on-color: #2B6B56"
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
.adm-audit-page { display: flex; flex-direction: column; gap: 20px; }
.aa-head {
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ji-border);
}
.aa-head h2 {
  margin: 0 0 6px;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.aa-head p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }

.cfg-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
.cfg-card {
  background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 10px; padding: 20px 24px;
  display: flex; flex-direction: column; gap: 10px;
}
.cfg-top { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.cfg-key {
  font-family: var(--ji-font-mono);
  font-size: 13px;
  font-weight: 600;
  color: #F4B084;
  background: var(--ji-terminal-bg);
  padding: 4px 10px;
  border-radius: 4px;
}
.cfg-edit-btn {
  height: 32px;
  padding: 0 12px; border-radius: 5px; border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg); color: var(--ji-ink); font-size: 12.5px; font-weight: 600; cursor: pointer;
}
.cfg-edit-btn:hover { background: var(--ji-ink); color: var(--ji-bg); border-color: var(--ji-ink); }
.cfg-desc { margin: 0; font-size: 13px; line-height: 1.55; color: var(--ji-text-secondary); }

.log-panel { background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 10px; padding: 22px 24px; }
.lp-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 16px; }
.lp-head h3 { margin: 0; font-size: 16.5px; font-weight: 600; color: var(--ji-ink); }
.lp-tools { display: flex; gap: 10px; flex-wrap: wrap; }

.mono-time { font-family: var(--ji-font-mono); font-size: 12.5px; color: var(--ji-text-secondary); font-variant-numeric: tabular-nums; }
.mod-pill { font-size: 12px; font-weight: 600; padding: 3px 8px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-ink); }
.act-code { font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; color: #B85334; background: #FBF2EC; padding: 3px 8px; border-radius: 4px; }
.detail-txt { font-size: 13px; color: var(--ji-ink); }
.ip-txt { font-family: var(--ji-font-mono); font-size: 12px; color: var(--ji-text-tertiary); }
.res-pill { font-size: 12px; font-weight: 600; padding: 3px 9px; border-radius: 4px; }
.res-pill.ok { background: #EDF5F1; color: #2B6B56; }
.res-pill.err { background: #FEF2F2; color: #B91C1C; }

@media (max-width: 900px) { .cfg-grid { grid-template-columns: 1fr; } }
</style>
