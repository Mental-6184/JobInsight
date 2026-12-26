<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Search, RefreshRight, Close } from '@element-plus/icons-vue'
import { searchJobsApi, getJobFiltersApi } from '@/api/job'
import type { JobFilterOptionsVO, JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const jobs = ref<JobVO[]>([])
const total = ref(0)
const filters = ref<JobFilterOptionsVO | null>(null)
const compareList = ref<JobVO[]>([])
const compareModalOpen = ref(false)

function isInCompare(id: number) {
  return compareList.value.some((j) => j.id === id)
}

function toggleCompare(job: JobVO) {
  const idx = compareList.value.findIndex((j) => j.id === job.id)
  if (idx >= 0) {
    compareList.value.splice(idx, 1)
  } else if (compareList.value.length >= 4) {
    ElMessage.warning('最多同时对比 4 个岗位')
  } else {
    compareList.value.push(job)
  }
}

const query = reactive({
  keyword: (route.query.keyword as string) || '',
  city: (route.query.city as string) || '',
  industry: '',
  category: (route.query.category as string) || '',
  education: '',
  recruitBatch: '',
  skill: (route.query.skill as string) || '',
  status: 'ACTIVE',
  salaryMin: undefined as number | undefined,
  sortBy: 'updated_desc',
  page: 1,
  size: 15
})

const quickPresets = [
  { label: '27届秋招', apply: () => (query.recruitBatch = query.recruitBatch === '27届秋招' ? '' : '27届秋招') },
  { label: '实习', apply: () => (query.recruitBatch = query.recruitBatch === '实习' ? '' : '实习') },
  { label: '15K+', apply: () => (query.salaryMin = query.salaryMin === 15000 ? undefined : 15000) },
  { label: '20K+', apply: () => (query.salaryMin = query.salaryMin === 20000 ? undefined : 20000) },
  { label: '免笔试', apply: () => (query.keyword = query.keyword === '免笔试' ? '' : '免笔试') },
  { label: 'Java', apply: () => (query.skill = query.skill === 'Java' ? '' : 'Java') }
]

const activeChips = computed(() => {
  const list: Array<{ key: string; label: string; clear: () => void }> = []
  if (query.city) list.push({ key: 'city', label: `城市：${query.city}`, clear: () => { query.city = ''; handleSearch() } })
  if (query.category) list.push({ key: 'category', label: `类别：${query.category}`, clear: () => { query.category = ''; handleSearch() } })
  if (query.industry) list.push({ key: 'industry', label: `行业：${query.industry}`, clear: () => { query.industry = ''; handleSearch() } })
  if (query.recruitBatch) list.push({ key: 'batch', label: `批次：${query.recruitBatch}`, clear: () => { query.recruitBatch = ''; handleSearch() } })
  if (query.education) list.push({ key: 'edu', label: `学历：${query.education}`, clear: () => { query.education = ''; handleSearch() } })
  if (query.skill) list.push({ key: 'skill', label: `技能：${query.skill}`, clear: () => { query.skill = ''; handleSearch() } })
  if (query.salaryMin) list.push({ key: 'sal', label: `${query.salaryMin / 1000}K 以上`, clear: () => { query.salaryMin = undefined; handleSearch() } })
  if (query.keyword) list.push({ key: 'kw', label: `关键词：${query.keyword}`, clear: () => { query.keyword = ''; handleSearch() } })
  return list
})

function isPresetActive(label: string) {
  if (label === '27届秋招') return query.recruitBatch === '27届秋招'
  if (label === '实习') return query.recruitBatch === '实习'
  if (label === '15K+') return query.salaryMin === 15000
  if (label === '20K+') return query.salaryMin === 20000
  if (label === '免笔试') return query.keyword === '免笔试'
  if (label === 'Java') return query.skill === 'Java'
  return false
}

function togglePreset(p: { label: string; apply: () => void }) {
  p.apply()
  handleSearch()
}

function isNegotiable(sal?: string) {
  return !sal || sal.includes('面议') || sal.includes('未知')
}

function formatDateShort(raw?: string) {
  if (!raw) return ''
  return raw.slice(0, 10)
}

async function loadJobs() {
  loading.value = true
  try {
    const res = await searchJobsApi(query)
    jobs.value = res.records
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  query.page = 1
  loadJobs()
}

function resetFilters() {
  query.keyword = ''
  query.city = ''
  query.industry = ''
  query.category = ''
  query.education = ''
  query.recruitBatch = ''
  query.skill = ''
  query.status = 'ACTIVE'
  query.salaryMin = undefined
  query.sortBy = 'updated_desc'
  query.page = 1
  loadJobs()
}

onMounted(async () => {
  try {
    filters.value = await getJobFiltersApi()
  } catch {
    // ignore
  }
  loadJobs()
})
</script>

<template>
  <div class="ji-container jobs-page">
    <!-- 简洁开放式页头（无笨重大白框） -->
    <header class="jobs-header">
      <div class="jh-row">
        <div class="jh-titles">
          <h1>校招岗位</h1>
          <span class="jh-total">{{ total.toLocaleString() }} 个机会</span>
        </div>

        <div class="jh-sort">
          <span class="sort-lbl">排序</span>
          <el-select v-model="query.sortBy" size="default" style="width: 138px" @change="handleSearch">
            <el-option label="最近更新" value="updated_desc" />
            <el-option label="最近核验" value="verified_desc" />
            <el-option label="薪资从高到低" value="salary_desc" />
            <el-option label="薪资从低到高" value="salary_asc" />
          </el-select>
        </div>
      </div>

      <div class="search-row">
        <div class="search-input-wrap">
          <el-icon class="search-ico"><Search /></el-icon>
          <input
            v-model="query.keyword"
            type="text"
            class="search-input"
            placeholder="搜索岗位名称、企业、专业要求或技能关键词…"
            @keyup.enter="handleSearch"
          />
          <button v-if="query.keyword" type="button" class="clear-kw-btn" @click="query.keyword = ''; handleSearch()">
            <el-icon><Close /></el-icon>
          </button>
          <button type="button" class="search-submit" @click="handleSearch">搜索</button>
        </div>

        <div class="quick-strip">
          <button
            v-for="p in quickPresets"
            :key="p.label"
            type="button"
            class="quick-chip"
            :class="{ active: isPresetActive(p.label) }"
            @click="togglePreset(p)"
          >
            {{ p.label }}
          </button>
        </div>
      </div>
    </header>

    <!-- 开放式双栏：左侧极简无框筛选列 + 右侧统一细线岗位名录 -->
    <div class="jobs-workspace">
      <aside class="filter-rail">
        <div class="rail-head">
          <span>筛选条件</span>
          <button type="button" class="rail-reset" @click="resetFilters">
            <el-icon><RefreshRight /></el-icon> 重置
          </button>
        </div>

        <div class="rail-group">
          <label>工作城市</label>
          <el-select v-model="query.city" placeholder="全部城市" clearable filterable style="width: 100%" @change="handleSearch">
            <el-option v-for="c in filters?.cities || []" :key="c" :label="c" :value="c" />
          </el-select>
        </div>

        <div class="rail-group">
          <label>岗位类别</label>
          <el-select v-model="query.category" placeholder="全部类别" clearable style="width: 100%" @change="handleSearch">
            <el-option v-for="c in filters?.categories || []" :key="c" :label="c" :value="c" />
          </el-select>
        </div>

        <div class="rail-group">
          <label>所属行业</label>
          <el-select v-model="query.industry" placeholder="全部行业" clearable style="width: 100%" @change="handleSearch">
            <el-option v-for="i in filters?.industries || []" :key="i" :label="i" :value="i" />
          </el-select>
        </div>

        <div class="rail-group">
          <label>校招批次</label>
          <el-select v-model="query.recruitBatch" placeholder="全部批次" clearable style="width: 100%" @change="handleSearch">
            <el-option v-for="b in filters?.recruitBatches || []" :key="b" :label="b" :value="b" />
          </el-select>
        </div>

        <div class="rail-group">
          <label>学历要求</label>
          <el-select v-model="query.education" placeholder="不限学历" clearable style="width: 100%" @change="handleSearch">
            <el-option v-for="e in filters?.educations || []" :key="e" :label="e" :value="e" />
          </el-select>
        </div>

        <div class="rail-group">
          <label>核心技能</label>
          <el-select v-model="query.skill" placeholder="全部技能" clearable filterable style="width: 100%" @change="handleSearch">
            <el-option v-for="s in filters?.topSkills || []" :key="s" :label="s" :value="s" />
          </el-select>
        </div>

        <div class="rail-group">
          <label>最低月薪</label>
          <el-select v-model="query.salaryMin" placeholder="不限" clearable style="width: 100%" @change="handleSearch">
            <el-option label="10K 以上" :value="10000" />
            <el-option label="15K 以上" :value="15000" />
            <el-option label="20K 以上" :value="20000" />
            <el-option label="25K 以上" :value="25000" />
          </el-select>
        </div>

        <div class="rail-group">
          <label>在招状态</label>
          <el-select v-model="query.status" clearable style="width: 100%" @change="handleSearch">
            <el-option label="在招中" value="ACTIVE" />
            <el-option label="待核验" value="PENDING_VERIFY" />
            <el-option label="已失效" value="EXPIRED" />
          </el-select>
        </div>
      </aside>

      <div class="feed-col">
        <div v-if="activeChips.length" class="active-chips-bar">
          <button
            v-for="chip in activeChips"
            :key="chip.key"
            type="button"
            class="active-chip"
            @click="chip.clear()"
          >
            <span>{{ chip.label }}</span>
            <el-icon><Close /></el-icon>
          </button>
          <button type="button" class="clear-all-link" @click="resetFilters">清空全部</button>
        </div>

        <div class="feed-meta-bar">
          <span>共 <strong>{{ total }}</strong> 条结果</span>
          <span>第 {{ query.page }} 页 · 每页 {{ query.size }} 条</span>
        </div>

        <div class="job-directory">
          <el-skeleton v-if="loading" :rows="10" animated style="padding: 20px" />
          <el-empty v-else-if="jobs.length === 0" description="未找到符合条件的岗位，请调整筛选条件" style="padding: 48px 0" />
          <template v-else>
            <article
              v-for="job in jobs"
              :key="job.id"
              class="job-row"
              @click="router.push(`/jobs/${job.id}`)"
            >
              <div class="jr-avatar">{{ (job.companyName || 'J').slice(0, 1) }}</div>

              <div class="jr-main">
                <div class="jr-title-line">
                  <h3>{{ job.title }}</h3>
                </div>

                <div class="jr-meta">
                  <strong>{{ job.companyName }}</strong>
                  <span class="dot">·</span>
                  <span>{{ job.city || '全国' }}</span>
                  <span class="dot">·</span>
                  <span>{{ job.category || '校招岗位' }}</span>
                  <span class="dot">·</span>
                  <span>{{ job.educationReq || '本科' }}</span>
                  <template v-if="job.recruitBatch">
                    <span class="dot">·</span>
                    <span>{{ job.recruitBatch }}</span>
                  </template>
                  <template v-if="job.targetGradYears">
                    <span class="dot">·</span>
                    <span>{{ job.targetGradYears }}</span>
                  </template>
                </div>

                <div class="jr-tags">
                  <span class="status-inline" :class="{ active: job.status === 'ACTIVE' }">
                    <i />{{ job.status === 'ACTIVE' ? '在招' : job.status }}
                  </span>
                  <span
                    v-for="hl in (job.highlights || '').split(/[,，]/).filter(Boolean).slice(0, 3)"
                    :key="hl"
                    class="micro-tag hl"
                  >
                    {{ hl }}
                  </span>
                  <span v-for="sk in (job.skills || []).slice(0, 5)" :key="sk" class="micro-tag">
                    {{ sk }}
                  </span>
                </div>
              </div>

              <div class="jr-side">
                <div class="jr-salary" :class="{ negotiable: isNegotiable(job.salaryRaw) }">
                  {{ job.salaryRaw || '薪资面议' }}
                </div>
                <div class="jr-date">
                  <span v-if="job.deadlineRaw">截止：{{ job.deadlineRaw }}</span>
                  <span v-else>发布：{{ formatDateShort(job.publishDate || job.lastVerifiedAt) }}</span>
                </div>
                <span class="jr-action">详情 →</span>
                <button
                  type="button"
                  class="jr-cmp-btn"
                  :class="{ active: isInCompare(job.id) }"
                  @click.stop="toggleCompare(job)"
                >
                  {{ isInCompare(job.id) ? '已加入对比' : '+ 对比' }}
                </button>
              </div>
            </article>
          </template>
        </div>

        <!-- 浮动岗位横向对比坞 -->
        <div v-if="compareList.length" class="compare-dock">
          <div class="cd-items">
            <strong>对比 ({{ compareList.length }}/4)：</strong>
            <span v-for="cj in compareList" :key="cj.id" class="cd-chip" @click="toggleCompare(cj)">
              {{ cj.companyName }} ×
            </span>
          </div>
          <div class="cd-actions">
            <button type="button" class="cd-clear" @click="compareList = []">清空</button>
            <button type="button" class="cd-go" :disabled="compareList.length < 2" @click="compareModalOpen = true">
              打开对比矩阵 →
            </button>
          </div>
        </div>

        <el-dialog v-model="compareModalOpen" title="岗位横向对比矩阵" width="880px" align-center append-to-body>
          <div class="cmp-table-wrap">
            <table class="cmp-table">
              <thead>
                <tr>
                  <th>维度</th>
                  <th v-for="cj in compareList" :key="cj.id">{{ cj.companyName }}</th>
                </tr>
              </thead>
              <tbody>
                <tr><td>岗位名称</td><td v-for="cj in compareList" :key="cj.id"><strong>{{ cj.title }}</strong></td></tr>
                <tr><td>工作城市</td><td v-for="cj in compareList" :key="cj.id">{{ cj.city || '全国' }}</td></tr>
                <tr><td>薪资水平</td><td v-for="cj in compareList" :key="cj.id" class="cmp-sal">{{ cj.salaryRaw || '面议' }}</td></tr>
                <tr><td>单位性质</td><td v-for="cj in compareList" :key="cj.id">{{ cj.companyType || '—' }}</td></tr>
                <tr><td>学历要求</td><td v-for="cj in compareList" :key="cj.id">{{ cj.educationReq || '本科' }}</td></tr>
                <tr><td>校招批次</td><td v-for="cj in compareList" :key="cj.id">{{ cj.recruitBatch || '校招' }}</td></tr>
                <tr><td>截止时间</td><td v-for="cj in compareList" :key="cj.id">{{ cj.deadlineRaw || '招满为止' }}</td></tr>
                <tr><td>核心技能</td><td v-for="cj in compareList" :key="cj.id">{{ (cj.skills || []).slice(0, 5).join('、') || '—' }}</td></tr>
              </tbody>
            </table>
          </div>
        </el-dialog>

        <div class="pager-wrap" v-if="total > 0">
          <el-pagination
            v-model:current-page="query.page"
            v-model:page-size="query.size"
            :total="total"
            background
            layout="total, prev, pager, next"
            @current-change="loadJobs"
          />
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.jobs-page {
  padding-top: 28px;
  padding-bottom: 64px;
}

.jobs-header {
  padding-bottom: 20px;
  margin-bottom: 24px;
  border-bottom: 1px solid rgba(20, 20, 19, 0.08);
}
.jh-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  margin-bottom: 16px;
}
.jh-titles {
  display: flex;
  align-items: baseline;
  gap: 12px;
}
.jh-titles h1 {
  margin: 0;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: -0.025em;
  color: var(--ji-ink);
}
.jh-total {
  font-size: 13px;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.jh-sort {
  display: flex;
  align-items: center;
  gap: 8px;
}
.sort-lbl {
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}

.search-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.search-input-wrap {
  flex: 1;
  min-width: 300px;
  max-width: 620px;
  display: flex;
  align-items: center;
  gap: 8px;
  height: 42px;
  padding: 0 5px 0 13px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.12);
  transition: border-color 0.15s ease;
}
.search-input-wrap:focus-within {
  border-color: var(--ji-ink);
}
.search-ico {
  color: var(--ji-text-tertiary);
  font-size: 15px;
  flex-shrink: 0;
}
.search-input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: none;
  background: transparent;
  font-size: 13.5px;
  color: var(--ji-ink);
}
.clear-kw-btn {
  border: 0;
  background: transparent;
  color: var(--ji-text-tertiary);
  cursor: pointer;
  display: grid;
  place-items: center;
  padding: 4px;
}
.clear-kw-btn:hover {
  color: var(--ji-ink);
}
.search-submit {
  height: 32px;
  padding: 0 16px;
  border-radius: 7px;
  border: 0;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
}
.search-submit:hover {
  background: #2f2f2c;
}

.quick-strip {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.quick-chip {
  height: 30px;
  padding: 0 11px;
  border-radius: 7px;
  border: 1px solid rgba(20, 20, 19, 0.09);
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.14s ease;
}
.quick-chip:hover {
  background: var(--ji-surface-soft);
  color: var(--ji-ink);
}
.quick-chip.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}

/* 开放式双栏布局 */
.jobs-workspace {
  display: grid;
  grid-template-columns: 224px minmax(0, 1fr);
  gap: 28px;
  align-items: start;
}
.filter-rail {
  position: sticky;
  top: 78px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-right: 20px;
  border-right: 1px solid rgba(20, 20, 19, 0.07);
}
.rail-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-bottom: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--ji-ink);
  letter-spacing: 0.02em;
}
.rail-reset {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  border: 0;
  background: transparent;
  color: var(--ji-text-tertiary);
  font-size: 11.5px;
  cursor: pointer;
  padding: 0;
}
.rail-reset:hover {
  color: #c96442;
}
.rail-group label {
  display: block;
  font-size: 11.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  margin-bottom: 5px;
}

.feed-col {
  min-width: 0;
}
.active-chips-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 10px;
}
.active-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 9px;
  border-radius: 6px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: #ffffff;
  color: var(--ji-ink);
  font-size: 11.5px;
  cursor: pointer;
}
.active-chip:hover {
  border-color: #c96442;
  color: #c96442;
}
.clear-all-link {
  border: 0;
  background: transparent;
  color: var(--ji-text-tertiary);
  font-size: 11.5px;
  cursor: pointer;
  padding: 3px 6px;
}
.clear-all-link:hover {
  color: var(--ji-ink);
}

.feed-meta-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-bottom: 10px;
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.feed-meta-bar strong {
  color: var(--ji-ink);
}

/* 统一细线岗位目录列表 */
.job-directory {
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.08);
  border-radius: 12px;
  overflow: hidden;
}
.job-row {
  display: grid;
  grid-template-columns: 38px minmax(0, 1fr) 154px;
  align-items: start;
  gap: 14px;
  padding: 16px 20px;
  border-bottom: 1px solid rgba(20, 20, 19, 0.06);
  cursor: pointer;
  content-visibility: auto;
  contain-intrinsic-size: auto 96px;
  transition: background-color 0.14s ease;
}
.job-row:last-child {
  border-bottom: 0;
}
.job-row:hover {
  background: #faf9f5;
}
.jr-avatar {
  width: 36px;
  height: 36px;
  margin-top: 2px;
  border-radius: 8px;
  background: #f2f0ea;
  border: 1px solid rgba(20, 20, 19, 0.06);
  color: var(--ji-ink);
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
}
.jr-main {
  min-width: 0;
}
.jr-title-line h3 {
  margin: 0 0 5px;
  font-size: 14.5px;
  font-weight: 600;
  line-height: 1.45;
  color: var(--ji-ink);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.job-row:hover .jr-title-line h3 {
  color: #c96442;
}
.jr-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  margin-bottom: 8px;
}
.jr-meta strong {
  color: #2f2f2c;
  font-weight: 500;
}
.jr-meta .dot {
  color: rgba(20, 20, 19, 0.25);
}
.jr-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.status-inline {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  padding-right: 4px;
}
.status-inline i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #a8a7a1;
}
.status-inline.active {
  color: #0f766e;
}
.status-inline.active i {
  background: #10b981;
}
.micro-tag {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 5px;
  background: #f6f5f1;
  color: var(--ji-text-secondary);
  border: 1px solid rgba(20, 20, 19, 0.06);
}
.micro-tag.hl {
  background: #f0f9f4;
  color: #0f766e;
  border-color: rgba(15, 118, 110, 0.14);
}

.jr-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 5px;
  text-align: right;
  padding-top: 1px;
}
.jr-salary {
  font-size: 14.5px;
  font-weight: 600;
  color: #c96442;
  font-variant-numeric: tabular-nums;
}
.jr-salary.negotiable {
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
}
.jr-date {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.jr-action {
  font-size: 11.5px;
  font-weight: 500;
  color: var(--ji-text-tertiary);
  margin-top: 4px;
  transition: color 0.14s ease, transform 0.14s ease;
}
.jr-cmp-btn {
  margin-top: 4px;
  padding: 2px 8px;
  border-radius: 5px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 11px;
  cursor: pointer;
}
.jr-cmp-btn.active {
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}
.compare-dock {
  position: sticky;
  bottom: 16px;
  margin-top: 14px;
  padding: 12px 18px;
  border-radius: 12px;
  background: #141413;
  color: #faf9f5;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  z-index: 40;
  box-shadow: 0 12px 28px rgba(20, 20, 19, 0.22);
}
.cd-items { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 12.5px; }
.cd-chip { padding: 2px 8px; border-radius: 5px; background: rgba(255,255,255,0.14); cursor: pointer; font-size: 11.5px; }
.cd-actions { display: flex; align-items: center; gap: 8px; }
.cd-clear { border: 0; background: transparent; color: #b7b5ad; font-size: 12px; cursor: pointer; }
.cd-go { height: 30px; padding: 0 14px; border-radius: 7px; border: 0; background: #c96442; color: #fff; font-size: 12px; font-weight: 600; cursor: pointer; }
.cd-go:disabled { opacity: 0.45; cursor: not-allowed; }
.cmp-table-wrap { overflow-x: auto; }
.cmp-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.cmp-table th, .cmp-table td { padding: 10px 12px; border: 1px solid rgba(20,20,19,0.08); text-align: left; vertical-align: top; }
.cmp-table th { background: #faf9f5; font-weight: 600; color: var(--ji-ink); }
.cmp-table th:first-child,
.cmp-table td:first-child { width: 100px; white-space: nowrap; font-weight: 500; color: var(--ji-text-secondary); background: #faf9f5; }
.cmp-sal { color: #c96442; font-weight: 600; }
.job-row:hover .jr-action {
  color: var(--ji-ink);
  transform: translateX(2px);
}

.pager-wrap {
  margin-top: 22px;
  display: flex;
  justify-content: center;
}

@media (max-width: 960px) {
  .jobs-workspace {
    grid-template-columns: 1fr;
    gap: 18px;
  }
  .filter-rail {
    position: static;
    padding-right: 0;
    border-right: 0;
    border-bottom: 1px solid rgba(20, 20, 19, 0.08);
    padding-bottom: 16px;
  }
  .job-row {
    grid-template-columns: 36px minmax(0, 1fr);
  }
  .jr-side {
    grid-column: 1 / -1;
    flex-direction: row;
    justify-content: space-between;
    align-items: center;
    padding-top: 8px;
    border-top: 1px solid rgba(20, 20, 19, 0.05);
  }
}
</style>
