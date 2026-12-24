<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { adminListAuditLogsApi, adminListConfigsApi, adminUpdateConfigApi } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'

const logs = ref<Array<{ id: number; operatorName: string; module: string; action: string; detail: string; ipAddress: string; result: string; createdAt: string }>>([])
const configs = ref<Array<{ id: number; configKey: string; configValue: string; isSensitive: number; description: string }>>([])

async function load() {
  const [l, c] = await Promise.all([adminListAuditLogsApi(1, 30), adminListConfigsApi()])
  logs.value = l.records
  configs.value = c
}

async function editConfig(row: { configKey: string; configValue: string }) {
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
  <el-card shadow="never" style="margin-bottom: 18px; border-radius: 24px; padding: 6px">
    <template #header>
      <strong style="font-size: 16px; color: #111827">系统参数配置（敏感项已脱敏）</strong>
    </template>
    <el-table :data="configs" size="small">
      <el-table-column prop="configKey" label="参数键" width="200" />
      <el-table-column prop="configValue" label="参数值" width="160" />
      <el-table-column prop="description" label="说明" min-width="260" />
      <el-table-column label="操作" width="90">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="editConfig(row)">修改</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-card shadow="never" style="border-radius: 24px; padding: 6px">
    <template #header>
      <strong style="font-size: 16px; color: #111827">后台操作审计日志</strong>
    </template>
    <el-table :data="logs" size="small" stripe>
      <el-table-column prop="operatorName" label="操作人" width="110" />
      <el-table-column prop="module" label="模块" width="90" />
      <el-table-column prop="action" label="动作" width="140" />
      <el-table-column prop="detail" label="详情" min-width="220" />
      <el-table-column prop="ipAddress" label="IP" width="130" />
      <el-table-column prop="result" label="结果" width="90" />
      <el-table-column prop="createdAt" label="时间" width="160" />
    </el-table>
  </el-card>
</template>
