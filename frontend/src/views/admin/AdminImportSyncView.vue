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
  <el-card shadow="never" style="margin-bottom: 16px">
    <h3 style="margin-top: 0">飞书多维表格同步与批量数据导入</h3>
    <p class="desc">
      支持直接调用 Python 深度网络拦截爬虫同步飞书双表（自动解析超链接 URL、日期、单选/多选字段并并发抓取外链正文），亦支持 CSV / Excel / JSON 批量导入。
    </p>

    <div class="crawler-box">
      <div class="cb-row">
        <span>起始发布日期：</span>
        <el-date-picker v-model="sinceDate" type="date" value-format="YYYY-MM-DD" style="width: 155px" />
        <el-checkbox v-model="enrichLinks">并发抓取招聘链接（公众号/官网）正文补全 JD</el-checkbox>
        <el-button type="primary" color="#0f172a" :loading="syncing" @click="runCrawlerSync">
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
      <div class="feishu-title">已接入的飞书多维表格数据源：</div>
      <div v-for="item in feishuReadOnlySources" :key="item.url" class="feishu-row">
        <a :href="item.url" target="_blank" rel="noopener noreferrer" class="feishu-url">{{ item.label }} ↗</a>
        <el-button size="small" link type="primary" @click="copyCollectorCmd(item.url)">复制 CLI 采集命令</el-button>
      </div>
    </div>
  </el-card>

  <el-card shadow="never" header="同步与导入任务日志">
    <el-table :data="logs" stripe size="small">
      <el-table-column prop="id" label="ID" width="60" />
      <el-table-column prop="sourceType" label="来源类型" width="110" />
      <el-table-column prop="sourceName" label="来源名称" min-width="180" />
      <el-table-column prop="status" label="状态" width="90" />
      <el-table-column prop="totalRead" label="读取" width="66" />
      <el-table-column prop="insertedCount" label="新增" width="66" />
      <el-table-column prop="updatedCount" label="更新" width="66" />
      <el-table-column prop="failedCount" label="失败" width="66" />
      <el-table-column prop="errorSummary" label="摘要" min-width="180" show-overflow-tooltip />
      <el-table-column prop="startedAt" label="开始时间" width="160" />
    </el-table>
  </el-card>
</template>

<style scoped>
.desc { margin: 0 0 14px; font-size: 13px; color: var(--ji-text-secondary); }
.crawler-box {
  padding: 14px 16px;
  border-radius: 12px;
  background: var(--ji-surface-soft);
  border: 1px solid var(--ji-border);
  margin-bottom: 14px;
}
.cb-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; font-size: 13px; }
.ops { display: flex; flex-wrap: wrap; gap: 12px; }
.feishu-sources {
  margin-top: 16px;
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.feishu-title { font-size: 12px; font-weight: 600; color: var(--ji-text-secondary); }
.feishu-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.feishu-url { font-size: 13px; color: var(--ji-primary); font-weight: 500; }
.feishu-url:hover { text-decoration: underline; }
</style>
