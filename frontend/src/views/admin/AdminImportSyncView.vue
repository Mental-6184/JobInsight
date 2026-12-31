<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { Refresh, View, RefreshRight, WarningFilled } from '@element-plus/icons-vue'
import {
  adminCompleteGeoApi,
  adminDownloadTemplateApi,
  adminImportJobsApi,
  adminListSyncLogsApi,
  adminRunFeishuCrawlerApi
} from '@/api/admin'
import type { SyncTaskLog } from '@/types/api'
import { ElMessage } from 'element-plus'

const logs = ref<SyncTaskLog[]>([])
const loadingLogs = ref(false)
const uploading = ref(false)
const startingSync = ref(false)
const completingGeo = ref(false)
const downloadingTemplate = ref(false)
const sinceDate = ref('2026-10-01')
const enrichLinks = ref(true)
const maxEnrich = ref(60)
const elapsedSec = ref(0)
const detailOpen = ref(false)
const detailRow = ref<SyncTaskLog | null>(null)

let pollTimer: number | undefined
let elapsedTimer: number | undefined
let trackedRunningId: number | null = null

const activeRunningLog = computed(() => logs.value.find((l) => l.status === 'RUNNING') || null)
const isSyncBusy = computed(() => startingSync.value || Boolean(activeRunningLog.value))

const feishuReadOnlySources = [
  {
    label: '飞书校招多维表格 · 表一（校招信息汇总）',
    url: 'https://kcnrqqpruo3a.feishu.cn/base/Hmiibiihoav4SXs56Ufc6DkEnxq?from=from_copylink'
  },
  {
    label: '飞书校招多维表格 · 表二（校招与实习精选）',
    url: 'https://lcnupt5v0egz.feishu.cn/base/V24sbhVkCaJyhJs2zLWcQJNrnec?from=from_copylink'
  }
]

function copyCollectorCmd(url: string) {
  const enrichFlag = enrichLinks.value ? ` --enrich-links --max-enrich ${maxEnrich.value}` : ''
  const cmd = `python collector/feishu_collector.py --url "${url}" --since ${sinceDate.value}${enrichFlag} --out collector/output/feishu_jobs.csv`
  navigator.clipboard?.writeText(cmd)
  ElMessage.success('已复制采集命令')
}

function formatDuration(ms?: number) {
  if (ms == null || ms < 0) return '—'
  if (ms < 1000) return `${ms}ms`
  const sec = ms / 1000
  if (sec < 60) return `${sec.toFixed(1)}s`
  const m = Math.floor(sec / 60)
  const s = Math.round(sec % 60)
  return `${m}m${s}s`
}

function statusLabel(status: string) {
  if (status === 'SUCCESS') return '成功'
  if (status === 'PARTIAL') return '部分成功'
  if (status === 'FAILED') return '失败'
  if (status === 'RUNNING') return '执行中'
  return status
}

function statusClass(status: string) {
  if (status === 'SUCCESS') return 'ok'
  if (status === 'PARTIAL') return 'warn'
  if (status === 'FAILED') return 'err'
  return 'run'
}

function updateElapsed(runningLog: SyncTaskLog | null) {
  if (!runningLog?.startedAt) {
    elapsedSec.value = 0
    return
  }
  const startedMs = new Date(runningLog.startedAt.replace(' ', 'T')).getTime()
  if (Number.isNaN(startedMs)) {
    elapsedSec.value = 0
    return
  }
  elapsedSec.value = Math.max(0, Math.floor((Date.now() - startedMs) / 1000))
}

function stopPolling() {
  if (pollTimer) {
    window.clearInterval(pollTimer)
    pollTimer = undefined
  }
  if (elapsedTimer) {
    window.clearInterval(elapsedTimer)
    elapsedTimer = undefined
  }
}

function ensurePolling() {
  if (!activeRunningLog.value) {
    stopPolling()
    return
  }
  updateElapsed(activeRunningLog.value)
  if (!elapsedTimer) {
    elapsedTimer = window.setInterval(() => updateElapsed(activeRunningLog.value), 1000)
  }
  if (!pollTimer) {
    pollTimer = window.setInterval(() => {
      if (!document.hidden) void loadLogs(true)
    }, 2500)
  }
}

async function loadLogs(silent = false) {
  if (!silent) loadingLogs.value = true
  try {
    const prevRunningId = trackedRunningId
    const res = await adminListSyncLogsApi(1, 20)
    logs.value = res.records || []
    const currentRunning = activeRunningLog.value
    trackedRunningId = currentRunning ? currentRunning.id : null

    if (prevRunningId && !currentRunning) {
      const done = logs.value.find((l) => l.id === prevRunningId)
      if (done) {
        if (done.status === 'SUCCESS') {
          ElMessage.success(
            `飞书同步完成：读取 ${done.totalRead} 条，新增 ${done.insertedCount} 条，更新 ${done.updatedCount} 条（耗时 ${formatDuration(done.durationMs)}）`
          )
        } else if (done.status === 'PARTIAL') {
          ElMessage.warning(
            `飞书同步部分成功：读取 ${done.totalRead} 条，新增 ${done.insertedCount}，更新 ${done.updatedCount}，失败 ${done.failedCount}（点击“详情”查看原因）`
          )
        } else if (done.status === 'FAILED') {
          ElMessage.error(`飞书同步失败：${done.errorSummary || '请点击“详情”查看具体原因'}`)
        }
      }
    }
    ensurePolling()
  } finally {
    loadingLogs.value = false
  }
}

async function handleFileChange(uploadFile: { raw?: File }) {
  if (!uploadFile.raw) return
  uploading.value = true
  try {
    const res = await adminImportJobsApi(uploadFile.raw)
    if (res.status === 'PARTIAL') {
      ElMessage.warning(`导入部分成功：读取 ${res.totalRead}，新增 ${res.insertedCount}，更新 ${res.updatedCount}，失败 ${res.failedCount}`)
    } else if (res.status === 'FAILED') {
      ElMessage.error(`导入失败：${res.errorSummary || '请检查文件格式与必填字段'}`)
    } else {
      ElMessage.success(`导入完成：读取 ${res.totalRead}，新增 ${res.insertedCount}，更新 ${res.updatedCount}`)
    }
    await loadLogs()
  } finally {
    uploading.value = false
  }
}

async function runCrawlerSync(overrideSince?: string) {
  if (isSyncBusy.value) {
    ElMessage.info('当前已有同步任务在运行中，请等待其完成')
    return
  }
  const targetSince = overrideSince || sinceDate.value || '2026-10-01'
  startingSync.value = true
  try {
    const task = await adminRunFeishuCrawlerApi(targetSince, enrichLinks.value, maxEnrich.value, true)
    trackedRunningId = task.id
    logs.value = [task, ...logs.value.filter((l) => l.id !== task.id)]
    ElMessage.info('已提交后台同步任务，完成后将自动刷新日志（无需保持请求等待，不会超时中断）')
    ensurePolling()
  } finally {
    startingSync.value = false
  }
}

function retryFromLog(row: SyncTaskLog) {
  const m = row.sourceName?.match(/>=(\d{4}-\d{2}-\d{2})/)
  void runCrawlerSync(m ? m[1] : sinceDate.value)
}

function openDetail(row: SyncTaskLog) {
  detailRow.value = row
  detailOpen.value = true
}

async function completeGeo() {
  if (completingGeo.value) return
  completingGeo.value = true
  try {
    const res = await adminCompleteGeoApi(100)
    ElMessage.success(`省市地理坐标补全完成，本次更新 ${res.updatedCount} 条`)
  } finally {
    completingGeo.value = false
  }
}

async function downloadTemplate() {
  if (downloadingTemplate.value) return
  downloadingTemplate.value = true
  try {
    const blob = await adminDownloadTemplateApi()
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'JobInsight_岗位导入模板.xlsx'
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    URL.revokeObjectURL(url)
    ElMessage.success('模板下载已开始')
  } finally {
    downloadingTemplate.value = false
  }
}

onMounted(() => {
  void loadLogs()
})

onUnmounted(() => {
  stopPolling()
})
</script>

<template>
  <div class="adm-sync-page">
    <div class="ais-head">
      <div>
        <h2>飞书多维表格同步与批量数据导入</h2>
        <p class="desc">
          异步后台执行飞书双表同步（自动重试、429 限流退避、单任务互斥防冲突、临时文件隔离防脏读），避免网关超时导致中断；亦支持 CSV / Excel / JSON 批量导入。
        </p>
      </div>
    </div>

    <section class="ais-panel">
      <div class="crawler-box">
        <div class="cb-head">
          <span class="cb-badge">FEISHU SYNC TERMINAL</span>
          <span class="cb-sub">后台异步采集 + 失败自动退避重试 + 90s 外链抓取预算保护</span>
          <span v-if="activeRunningLog" class="cb-running-pill">
            <i /> 任务 #{{ activeRunningLog.id }} 执行中 · 已耗时 {{ elapsedSec }}s
          </span>
        </div>
        <div class="cb-row">
          <span class="cb-label">起始发布日期：</span>
          <el-date-picker
            v-model="sinceDate"
            type="date"
            value-format="YYYY-MM-DD"
            :clearable="false"
            style="width: 158px"
            class="cb-date-picker"
          />
          <el-checkbox v-model="enrichLinks">并发抓取外链正文补全 JD</el-checkbox>
          <el-select
            v-if="enrichLinks"
            v-model="maxEnrich"
            size="small"
            style="width: 108px"
            class="cb-select"
          >
            <el-option :value="30" label="最多 30 条" />
            <el-option :value="60" label="最多 60 条" />
            <el-option :value="120" label="最多 120 条" />
          </el-select>
          <el-button
            type="primary"
            color="#C96442"
            :loading="isSyncBusy"
            class="cb-run-btn"
            @click="runCrawlerSync()"
          >
            {{ activeRunningLog ? `同步中 (${elapsedSec}s)...` : '一键同步飞书招聘数据' }}
          </el-button>
        </div>
      </div>

      <div class="ops">
        <el-upload :auto-upload="false" :show-file-list="false" accept=".xlsx,.csv,.json" :on-change="handleFileChange">
          <el-button type="primary" plain :loading="uploading">上传 CSV / Excel / JSON 导入</el-button>
        </el-upload>
        <el-button :loading="downloadingTemplate" @click="downloadTemplate">下载标准 Excel 导入模板</el-button>
        <el-button type="info" plain :loading="completingGeo" @click="completeGeo">一键补全缺失地理坐标</el-button>
      </div>

      <div class="feishu-sources">
        <div class="feishu-title">已接入的飞书多维表格数据源</div>
        <div v-for="item in feishuReadOnlySources" :key="item.url" class="feishu-row">
          <a :href="item.url" target="_blank" rel="noopener noreferrer" class="feishu-url">{{ item.label }} ↗</a>
          <el-button link type="primary" @click="copyCollectorCmd(item.url)">复制 CLI 采集命令</el-button>
        </div>
      </div>
    </section>

    <section class="ais-panel">
      <div class="ais-panel-head">
        <h3>同步与导入任务日志</h3>
        <div class="aph-right">
          <span>最近 {{ logs.length }} 次任务</span>
          <button type="button" class="refresh-log-btn" :disabled="loadingLogs" @click="loadLogs()">
            <el-icon :class="{ spinning: loadingLogs }"><Refresh /></el-icon>
            <span>刷新</span>
          </button>
        </div>
      </div>
      <el-table v-loading="loadingLogs" :data="logs" stripe>
        <el-table-column prop="id" label="ID" width="62">
          <template #default="{ row }"><span class="mono-num">{{ row.id }}</span></template>
        </el-table-column>
        <el-table-column prop="sourceType" label="来源" width="110" />
        <el-table-column prop="sourceName" label="来源名称" min-width="180" show-overflow-tooltip />
        <el-table-column label="状态" width="96">
          <template #default="{ row }">
            <span class="ais-status" :class="statusClass(row.status)">
              {{ statusLabel(row.status) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="totalRead" label="读取" width="68" align="right">
          <template #default="{ row }"><span class="mono-num">{{ row.totalRead }}</span></template>
        </el-table-column>
        <el-table-column prop="insertedCount" label="新增" width="68" align="right">
          <template #default="{ row }"><span class="mono-num ok">{{ row.insertedCount }}</span></template>
        </el-table-column>
        <el-table-column prop="updatedCount" label="更新" width="68" align="right">
          <template #default="{ row }"><span class="mono-num">{{ row.updatedCount }}</span></template>
        </el-table-column>
        <el-table-column prop="failedCount" label="失败" width="68" align="right">
          <template #default="{ row }"><span class="mono-num" :class="{ err: row.failedCount > 0 }">{{ row.failedCount }}</span></template>
        </el-table-column>
        <el-table-column label="耗时" width="76" align="right">
          <template #default="{ row }">
            <span class="mono-num muted">{{ row.status === 'RUNNING' ? `${elapsedSec}s...` : formatDuration(row.durationMs) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="errorSummary" label="摘要" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.errorSummary" class="err-snippet">{{ row.errorSummary }}</span>
            <span v-else class="mono-num muted">—</span>
          </template>
        </el-table-column>
        <el-table-column prop="startedAt" label="开始时间" width="160">
          <template #default="{ row }"><span class="mono-num">{{ row.startedAt }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="122" align="right" fixed="right">
          <template #default="{ row }">
            <div class="row-acts">
              <button v-if="row.errorSummary" type="button" class="mini-act" @click="openDetail(row)">
                <el-icon><View /></el-icon> 详情
              </button>
              <button
                v-if="(row.status === 'FAILED' || row.status === 'PARTIAL') && row.sourceType === 'FEISHU_WEB'"
                type="button"
                class="mini-act retry"
                :disabled="isSyncBusy"
                @click="retryFromLog(row)"
              >
                <el-icon><RefreshRight /></el-icon> 重试
              </button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="detailOpen" :title="`任务 #${detailRow?.id ?? ''} 异常与执行详情`" width="600px" destroy-on-close>
      <div v-if="detailRow" class="sync-detail-wrap">
        <div class="sd-meta">
          <div><span>来源</span><strong>{{ detailRow.sourceName }}</strong></div>
          <div><span>状态</span><span class="ais-status" :class="statusClass(detailRow.status)">{{ statusLabel(detailRow.status) }}</span></div>
          <div><span>读取 / 新增 / 更新 / 失败</span><strong class="mono-num">{{ detailRow.totalRead }} / {{ detailRow.insertedCount }} / {{ detailRow.updatedCount }} / {{ detailRow.failedCount }}</strong></div>
          <div><span>耗时</span><strong class="mono-num">{{ formatDuration(detailRow.durationMs) }}</strong></div>
        </div>
        <div class="sd-err-box">
          <div class="sd-err-head"><el-icon><WarningFilled /></el-icon><span>错误摘要 / 采集日志</span></div>
          <pre>{{ detailRow.errorSummary || '无错误信息' }}</pre>
        </div>
      </div>
      <template #footer>
        <el-button @click="detailOpen = false">关闭</el-button>
        <el-button
          v-if="detailRow?.sourceType === 'FEISHU_WEB'"
          type="primary"
          color="#C96442"
          :disabled="isSyncBusy"
          @click="detailOpen = false; retryFromLog(detailRow)"
        >
          立即重试同步
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.adm-sync-page {
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.ais-head {
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ji-border);
}
.ais-head h2 {
  margin: 0 0 6px;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.desc { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); line-height: 1.6; max-width: 820px; }

.ais-panel {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 22px 24px;
}
.ais-panel-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}
.ais-panel-head h3 {
  margin: 0;
  font-size: 16.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.aph-right { display: flex; align-items: center; gap: 10px; font-size: 12.5px; color: var(--ji-text-tertiary); }
.refresh-log-btn {
  display: inline-flex; align-items: center; gap: 4px; height: 28px; padding: 0 10px;
  border-radius: 5px; border: 1px solid var(--ji-border-strong); background: var(--ji-bg);
  color: var(--ji-ink); font-size: 12px; font-weight: 500; cursor: pointer;
}
.refresh-log-btn:hover { background: var(--ji-surface-soft); }
.refresh-log-btn:disabled { opacity: 0.6; cursor: not-allowed; }
.spinning { animation: spin 0.9s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }

/* 深色终端同步卡片 */
.crawler-box {
  padding: 18px 20px;
  border-radius: 10px;
  background: var(--ji-terminal-bg);
  color: #faf9f5;
  border: 1px solid rgba(250, 249, 245, 0.1);
  margin-bottom: 16px;
}
.cb-head {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.cb-badge {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.06em;
  color: #f4b084;
  background: rgba(201, 100, 66, 0.18);
  padding: 3px 9px;
  border-radius: 4px;
}
.cb-sub {
  font-size: 12.5px;
  color: rgba(250, 249, 245, 0.65);
}
.cb-running-pill {
  margin-left: auto;
  display: inline-flex; align-items: center; gap: 6px; padding: 3px 10px; border-radius: 4px;
  background: rgba(201, 100, 66, 0.22); color: #f7c7a8; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600;
}
.cb-running-pill i {
  width: 6px; height: 6px; border-radius: 50%; background: #f4b084;
}
.cb-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; font-size: 13.5px; }
.cb-label { color: rgba(250, 249, 245, 0.85); font-weight: 500; }

/* 修复深色终端内日期选择器白底浅字导致看不清的样式问题 */
.crawler-box :deep(.el-checkbox__label) { color: rgba(250, 249, 245, 0.88); font-size: 13px; }
.crawler-box :deep(.el-date-editor.el-input__wrapper),
.crawler-box :deep(.el-input__wrapper),
.crawler-box :deep(.el-select__wrapper) {
  background-color: #242320 !important;
  box-shadow: 0 0 0 1px rgba(250, 249, 245, 0.24) inset !important;
}
.crawler-box :deep(.el-date-editor .el-input__inner),
.crawler-box :deep(.el-input__inner),
.crawler-box :deep(.el-select__selected-item),
.crawler-box :deep(.el-select__placeholder) {
  color: #faf9f5 !important;
  -webkit-text-fill-color: #faf9f5;
}
.crawler-box :deep(.el-input__prefix),
.crawler-box :deep(.el-input__suffix),
.crawler-box :deep(.el-select__caret) {
  color: rgba(250, 249, 245, 0.72) !important;
}
.cb-run-btn { margin-left: auto; font-weight: 600; }

.ops { display: flex; flex-wrap: wrap; gap: 12px; }
.feishu-sources {
  margin-top: 16px;
  padding: 14px 18px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.feishu-title { font-size: 12.5px; font-weight: 600; color: var(--ji-text-secondary); }
.feishu-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.feishu-url { font-size: 13.5px; color: var(--ji-accent); font-weight: 500; }
.feishu-url:hover { text-decoration: underline; }

.mono-num {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: var(--ji-ink);
}
.mono-num.ok { color: #2b6b56; font-weight: 600; }
.mono-num.err { color: #b91c1c; font-weight: 600; }
.mono-num.muted { color: var(--ji-text-tertiary); }
.err-snippet { font-size: 12px; color: #b91c1c; }

.ais-status {
  display: inline-block;
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 4px;
}
.ais-status.ok { background: #edf5f1; color: #2b6b56; }
.ais-status.warn { background: #fef6e7; color: #b45309; }
.ais-status.err { background: #fef2f2; color: #b91c1c; }
.ais-status.run { background: #fbf2ec; color: #b85334; }

.row-acts { display: inline-flex; gap: 6px; align-items: center; }
.mini-act {
  display: inline-flex; align-items: center; gap: 3px; height: 26px; padding: 0 8px;
  border-radius: 4px; border: 1px solid var(--ji-border-strong); background: var(--ji-bg);
  color: var(--ji-ink); font-size: 12px; cursor: pointer;
}
.mini-act:hover { background: var(--ji-surface-soft); }
.mini-act.retry { color: #b85334; border-color: rgba(201, 100, 66, 0.35); background: #fbf2ec; }
.mini-act:disabled { opacity: 0.5; cursor: not-allowed; }

.sync-detail-wrap { display: flex; flex-direction: column; gap: 14px; }
.sd-meta {
  display: grid; grid-template-columns: 1fr 1fr; gap: 10px;
  padding: 12px 14px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border);
}
.sd-meta div { display: flex; flex-direction: column; gap: 3px; font-size: 12.5px; }
.sd-meta span { color: var(--ji-text-tertiary); font-size: 12px; }
.sd-err-box {
  border-radius: 8px; border: 1px solid rgba(185, 28, 28, 0.2); background: #fef2f2; overflow: hidden;
}
.sd-err-head {
  display: flex; align-items: center; gap: 6px; padding: 8px 12px;
  font-size: 12.5px; font-weight: 600; color: #b91c1c; border-bottom: 1px solid rgba(185, 28, 28, 0.12);
}
.sd-err-box pre {
  margin: 0; padding: 12px; font-family: var(--ji-font-mono); font-size: 12px;
  line-height: 1.6; color: #7f1d1d; white-space: pre-wrap; word-break: break-word; max-height: 300px; overflow-y: auto;
}
</style>
