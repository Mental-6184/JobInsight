<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { getStatsOverviewApi } from '@/api/stats'
import type { StatsOverviewVO } from '@/types/api'

const router = useRouter()
const authStore = useAuthStore()
const overview = ref<StatsOverviewVO | null>(null)

onMounted(async () => {
  overview.value = await getStatsOverviewApi()
})
</script>

<template>
  <div class="admin-dash">
    <div class="dash-banner">
      <div>
        <span class="db-eyebrow">JOBINSIGHT OPERATIONS CONSOLE</span>
        <h2>控制台数据质量与运维概览</h2>
        <p>实时监控全站校招岗位库存、地理编码覆盖率与多角色协同治理状态。</p>
      </div>
      <div class="db-actions">
        <el-button type="primary" color="#0b57d0" @click="router.push('/admin/jobs')">+ 录入招聘信息</el-button>
        <el-button @click="router.push('/admin/sync')">飞书爬虫同步</el-button>
      </div>
    </div>

    <div class="kpi-grid" v-if="overview">
      <div class="kpi-box">
        <span class="kb-lbl">累计核验岗位</span>
        <strong class="kb-val">{{ overview.totalJobs }}</strong>
        <small>全库已审核岗位记录</small>
      </div>
      <div class="kpi-box">
        <span class="kb-lbl">当前在招机会</span>
        <strong class="kb-val emerald">{{ overview.activeJobs }}</strong>
        <small>前台检索与地图可见</small>
      </div>
      <div class="kpi-box">
        <span class="kb-lbl">薪资已解析样本</span>
        <strong class="kb-val indigo">{{ overview.parsedSalaryJobs }}</strong>
        <small>可参与大屏月薪分布计算</small>
      </div>
      <div class="kpi-box">
        <span class="kb-lbl">有效地理坐标数</span>
        <strong class="kb-val amber">{{ overview.validGeoJobs }}</strong>
        <small>覆盖全国 {{ overview.totalCities }} 座城市</small>
      </div>
    </div>

    <div class="quick-modules">
      <div class="qm-card" @click="router.push('/admin/jobs')">
        <span class="qm-tag">CONTENT & LINK PARSE</span>
        <h4>招聘信息录入与链接抓取</h4>
        <p>粘贴公众号推文或官网链接，自动抽取企业、薪资、截止时间与亮点标签。</p>
        <span class="qm-link">进入工作台 →</span>
      </div>
      <div class="qm-card" @click="router.push('/admin/sync')">
        <span class="qm-tag">FEISHU CRAWLER</span>
        <h4>飞书多维表格同步</h4>
        <p>一键拉取飞书双表最新校招数据，支持批量导入 Excel / CSV / JSON。</p>
        <span class="qm-link">去同步数据 →</span>
      </div>
      <div v-if="authStore.isAdmin" class="qm-card highlight" @click="router.push('/admin/ai')">
        <span class="qm-tag">AI GOVERNANCE</span>
        <h4>AI 模型接入与 Agent 数据库授权</h4>
        <p>新增大模型 API Key、配置角色调用权限并精确分配每个 Agent 可查询的数据库表。</p>
        <span class="qm-link">管理 AI 权限 →</span>
      </div>
      <div v-if="authStore.isAdmin" class="qm-card" @click="router.push('/admin/users')">
        <span class="qm-tag">RBAC & AUDIT</span>
        <h4>用户角色与系统审计</h4>
        <p>调整推广员、运营与管理员权限，查看全链路后台操作审计日志。</p>
        <span class="qm-link">管理账号权限 →</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.admin-dash {
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.dash-banner {
  background: #ffffff;
  border-radius: 26px;
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  padding: 26px 30px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.db-eyebrow {
  display: block;
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.14em;
  color: #0b57d0;
  margin-bottom: 6px;
}
.dash-banner h2 {
  margin: 0 0 6px;
  font-size: 22px;
  color: #111827;
}
.dash-banner p {
  margin: 0;
  font-size: 13.5px;
  color: #5f6368;
}
.db-actions {
  display: flex;
  gap: 10px;
}
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}
.kpi-box {
  background: #ffffff;
  border-radius: 22px;
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  padding: 20px 22px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.kb-lbl {
  font-size: 12.5px;
  font-weight: 600;
  color: #5f6368;
}
.kb-val {
  font-size: 30px;
  font-weight: 700;
  color: #0b57d0;
  font-variant-numeric: tabular-nums;
}
.kb-val.emerald { color: #0f9d58; }
.kb-val.indigo { color: #4f46e5; }
.kb-val.amber { color: #d97706; }
.kpi-box small {
  font-size: 12px;
  color: #6b7280;
}

.quick-modules {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}
.qm-card {
  background: #ffffff;
  border-radius: 24px;
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  padding: 24px 26px;
  cursor: pointer;
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}
.qm-card:hover {
  transform: translateY(-3px);
  box-shadow: var(--ji-shadow-md);
}
.qm-card.highlight {
  background: #111827;
  color: #ffffff;
  border-color: #111827;
}
.qm-tag {
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.1em;
  color: #0b57d0;
}
.qm-card.highlight .qm-tag {
  color: #93c5fd;
}
.qm-card h4 {
  margin: 8px 0 8px;
  font-size: 17px;
}
.qm-card p {
  margin: 0 0 14px;
  font-size: 13px;
  line-height: 1.6;
  color: #5f6368;
}
.qm-card.highlight p {
  color: #cbd5e1;
}
.qm-link {
  font-size: 13px;
  font-weight: 600;
  color: #0b57d0;
}
.qm-card.highlight .qm-link {
  color: #ffffff;
}

@media (max-width: 960px) {
  .kpi-grid,
  .quick-modules {
    grid-template-columns: 1fr;
  }
}
</style>
