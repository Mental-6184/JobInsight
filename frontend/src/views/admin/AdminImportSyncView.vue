<script setup lang="ts">
import { onMounted, ref } from 'vue'
import {
  adminCompleteGeoApi,
  adminImportJobsApi,
  adminListSyncLogsApi,
  adminRunFeishuCrawlerApi
} from '@/api/admin'
import type { SyncTaskLog } from '@/types/api'
import { ElMessage } from 'element-plus'

const logs = ref<SyncTaskLog[]>([])
const uploading = ref(false)
const syncing = ref(false)
const sinceDate = ref('2026-10-01')
const enrichLinks = ref(true)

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
  const cmd = `python collector/feishu_collector.py --url "${url}" --since ${sinceDate.value} --enrich-links --out collector/output/feishu_jobs.csv`
  navigator.clipboard?.writeText(cmd)
  ElMessage.success('已复制采集命令')
}

async function loadLogs() {
  const res = await adminListSyncLogsApi(1, 20)
  logs.value = res.records
}

async function handleFileChange(uploadFile: { raw?: File }) {
  if (!uploadFile.raw) return
  uploading.value = true
  try {
    const res = await adminImportJobsApi(uploadFile.raw)
    ElMessage.success(`导入完成：读取 ${res.totalRead}，新增 ${res.insertedCount}，更新 ${res.updatedCount}，失败 ${res.failedCount}`)
    loadLogs()
  } finally {
    uploading.value = false
  }
}

async function runCrawlerSync() {
  syncing.value = true
  try {
    const res = await adminRunFeishuCrawlerApi(sinceDate.value, enrichLinks.value)
    ElMessage.success(
      `飞书爬虫同步完成：共读取 ${res.totalRead} 条，新增 ${res.insertedCount} 条，更新 ${res.updatedCount} 条`
    )
    loadLogs()
  } finally {
    syncing.value = false
  }
}

async function completeGeo() {
  const res = await adminCompleteGeoApi(100)
  ElMessage.success(`省市地理坐标补全完成，本次更新 ${res.updatedCount} 条`)
}

function downloadTemplate() {
  window.open('/api/v1/admin/jobs/template', '_blank')
}

onMounted(loadLogs)
</script>

<template>
  <div class="adm-sync-page">
    <div class="ais-head">
      <div>
        <h2>飞书多维表格同步与批量数据导入</h2>
        <p class="desc">
          支持直接调用 Python 深度网络拦截爬虫同步飞书双表（自动解析超链接 URL、日期、单选/多选字段并并发抓取外链正文），亦支持 CSV / Excel / JSON 批量导入。
        </p>
      </div>
    </div>

    <section class="ais-panel">
      <div class="crawler-box">
        <div class="cb-head">
          <span class="cb-badge">FEISHU SYNC TERMINAL</span>
          <span class="cb-sub">自动并发解析飞书多维表格 + 招聘外链正文</span>
        </div>
        <div class="cb-row">
          <span class="cb-label">起始发布日期：</span>
          <el-date-picker v-model="sinceDate" type="date" value-format="YYYY-MM-DD" style="width: 165px" />
          <el-checkbox v-model="enrichLinks">并发抓取招聘链接（公众号/官网）正文补全 JD</el-checkbox>
          <el-button type="primary" color="#C96442" :loading="syncing" class="cb-run-btn" @click="runCrawlerSync">
            一键同步飞书招聘数据
          </el-button>
        </div>
      </div>

      <div class="ops">
        <el-upload :auto-upload="false" :show-file-list="false" accept=".xlsx,.csv,.json" :on-change="handleFileChange">
          <el-button type="primary" plain :loading="uploading">上传 CSV / Excel / JSON 导入</el-button>
        </el-upload>
        <el-button @click="downloadTemplate">下载标准 Excel 导入模板</el-button>
        <el-button type="info" plain @click="completeGeo">一键补全缺失地理坐标</el-button>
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
        <span>最近 {{ logs.length }} 次任务</span>
      </div>
      <el-table :data="logs" stripe>
        <el-table-column prop="id" label="ID" width="68">
          <template #default="{ row }"><span class="mono-num">{{ row.id }}</span></template>
        </el-table-column>
        <el-table-column prop="sourceType" label="来源类型" width="124" />
        <el-table-column prop="sourceName" label="来源名称" min-width="190" show-overflow-tooltip />
        <el-table-column label="状态" width="104">
          <template #default="{ row }">
            <span class="ais-status" :class="row.status === 'SUCCESS' ? 'ok' : row.status === 'FAILED' ? 'err' : 'run'">
              {{ row.status }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="totalRead" label="读取" width="76" align="right">
          <template #default="{ row }"><span class="mono-num">{{ row.totalRead }}</span></template>
        </el-table-column>
        <el-table-column prop="insertedCount" label="新增" width="76" align="right">
          <template #default="{ row }"><span class="mono-num ok">{{ row.insertedCount }}</span></template>
        </el-table-column>
        <el-table-column prop="updatedCount" label="更新" width="76" align="right">
          <template #default="{ row }"><span class="mono-num">{{ row.updatedCount }}</span></template>
        </el-table-column>
        <el-table-column prop="failedCount" label="失败" width="76" align="right">
          <template #default="{ row }"><span class="mono-num" :class="{ err: row.failedCount > 0 }">{{ row.failedCount }}</span></template>
        </el-table-column>
        <el-table-column prop="errorSummary" label="摘要" min-width="190" show-overflow-tooltip />
        <el-table-column prop="startedAt" label="开始时间" width="172">
          <template #default="{ row }"><span class="mono-num">{{ row.startedAt }}</span></template>
        </el-table-column>
      </el-table>
    </section>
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
  padding: 24px 26px;
}
.ais-panel-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  margin-bottom: 16px;
}
.ais-panel-head h3 {
  margin: 0;
  font-size: 16.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.ais-panel-head span {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}

/* 深色终端同步卡片 */
.crawler-box {
  padding: 20px 22px;
  border-radius: 10px;
  background: var(--ji-terminal-bg);
  color: #FAF9F5;
  border: 1px solid rgba(250, 249, 245, 0.1);
  margin-bottom: 18px;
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
  color: #F4B084;
  background: rgba(201, 100, 66, 0.18);
  padding: 3px 9px;
  border-radius: 4px;
}
.cb-sub {
  font-size: 12.5px;
  color: rgba(250, 249, 245, 0.65);
}
.cb-row { display: flex; align-items: center; gap: 14px; flex-wrap: wrap; font-size: 13.5px; }
.cb-label { color: rgba(250, 249, 245, 0.85); font-weight: 500; }
.crawler-box :deep(.el-checkbox__label) { color: rgba(250, 249, 245, 0.86); font-size: 13px; }
.crawler-box :deep(.el-input__wrapper) {
  background-color: #1F1E1C;
  box-shadow: 0 0 0 1px rgba(250, 249, 245, 0.16) inset;
}
.crawler-box :deep(.el-input__inner) { color: #FAF9F5; }
.cb-run-btn { margin-left: auto; font-weight: 600; }

.ops { display: flex; flex-wrap: wrap; gap: 12px; }
.feishu-sources {
  margin-top: 18px;
  padding: 16px 18px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.feishu-title { font-size: 12.5px; font-weight: 600; color: var(--ji-text-secondary); }
.feishu-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.feishu-url { font-size: 13.5px; color: var(--ji-accent); font-weight: 500; }
.feishu-url:hover { text-decoration: underline; }

.mono-num {
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
  color: var(--ji-ink);
}
.mono-num.ok { color: #2B6B56; font-weight: 600; }
.mono-num.err { color: #B91C1C; font-weight: 600; }
.ais-status {
  display: inline-block;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 4px;
}
.ais-status.ok { background: #EDF5F1; color: #2B6B56; }
.ais-status.err { background: #FEF2F2; color: #B91C1C; }
.ais-status.run { background: #FBF2EC; color: #B85334; }
</style>
