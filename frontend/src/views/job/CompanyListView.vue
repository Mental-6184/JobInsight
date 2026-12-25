<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { getCompanyCategoriesApi, listCompaniesApi, searchJobsApi } from '@/api/job'
import type { CompanyVO, JobVO } from '@/types/api'
import SectionSubTabs from '@/components/SectionSubTabs.vue'

const companyTabs = [
  { label: '企业名录', to: '/companies' },
  { label: '面经情报', to: '/interviews', badge: 'NEW' }
]

const router = useRouter()
const keyword = ref('')
const activeIndustry = ref('')
const activeCompanyType = ref('')
const loading = ref(false)
const companies = ref<CompanyVO[]>([])
const total = ref(0)
const page = ref(1)
const categories = ref<Array<{ industry: string; count: number }>>([])

const drawerOpen = ref(false)
const activeCompany = ref<CompanyVO | null>(null)
const companyJobs = ref<JobVO[]>([])
const loadingCompanyJobs = ref(false)

const companyTypeOptions = ['全部性质', '央国企', '民营企业', '事业单位', '银行', '外企/合资']

function avatarGradient(_name?: string) {
  return '#f2f0ea'
}

function qichachaUrl(name: string) {
  return `https://www.qichacha.com/web/search?key=${encodeURIComponent(name)}`
}

async function load() {
  loading.value = true
  try {
    const res = await listCompaniesApi({
      keyword: keyword.value || undefined,
      industry: activeIndustry.value || undefined,
      companyType: activeCompanyType.value || undefined,
      page: page.value,
      size: 12
    })
    companies.value = res.records
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function selectIndustry(val: string) {
  activeIndustry.value = activeIndustry.value === val ? '' : val
  page.value = 1
  load()
}

function selectCompanyType(val: string) {
  activeCompanyType.value = val === '全部性质' ? '' : val
  page.value = 1
  load()
}

async function openCompanyDrawer(c: CompanyVO) {
  activeCompany.value = c
  drawerOpen.value = true
  loadingCompanyJobs.value = true
  try {
    const res = await searchJobsApi({ keyword: c.name, page: 1, size: 15, status: 'ACTIVE' })
    companyJobs.value = res.records
  } finally {
    loadingCompanyJobs.value = false
  }
}

onMounted(async () => {
  try {
    categories.value = await getCompanyCategoriesApi()
  } catch {
    // ignore
  }
  load()
})
</script>

<template>
  <div class="ji-container companies-page">
    <SectionSubTabs :items="companyTabs" />
    <div class="comp-hero">
      <div class="ch-head">
        <div>
          <span class="ch-eyebrow">VERIFIED EMPLOYERS DIRECTORY · 12 STANDARD SECTORS</span>
          <h1>校招重点企业名录</h1>
          <p>已完成全部 {{ total }} 家用人单位的行业标准重分类，点击卡片可预览在招岗位或一键跳转企查查</p>
        </div>
        <div class="ch-search">
          <el-icon class="ch-s-icon"><Search /></el-icon>
          <input
            v-model="keyword"
            type="text"
            placeholder="搜索企业名称..."
            @keyup.enter="page = 1; load()"
          />
          <button type="button" @click="page = 1; load()">搜索</button>
        </div>
      </div>

      <!-- 行业分类（动态读取数据库真实归类计数） -->
      <div class="ch-filter-row">
        <span class="filter-lbl">行业分类：</span>
        <button
          type="button"
          class="ind-chip"
          :class="{ active: activeIndustry === '' }"
          @click="activeIndustry = ''; page = 1; load()"
        >
          全部行业
        </button>
        <button
          v-for="cat in categories"
          :key="cat.industry"
          type="button"
          class="ind-chip"
          :class="{ active: activeIndustry === cat.industry }"
          @click="selectIndustry(cat.industry)"
        >
          {{ cat.industry }} <em>{{ cat.count }}</em>
        </button>
      </div>

      <!-- 企业性质筛选 -->
      <div class="ch-filter-row" style="margin-top: 10px">
        <span class="filter-lbl">单位性质：</span>
        <button
          v-for="t in companyTypeOptions"
          :key="t"
          type="button"
          class="type-chip"
          :class="{ active: (t === '全部性质' && !activeCompanyType) || activeCompanyType === t }"
          @click="selectCompanyType(t)"
        >
          {{ t }}
        </button>
      </div>
    </div>

    <el-skeleton v-if="loading" :rows="6" animated />
    <el-empty v-else-if="companies.length === 0" description="暂无匹配企业记录" />
    <div v-else class="comp-grid">
      <article v-for="c in companies" :key="c.id" class="comp-card" @click="openCompanyDrawer(c)">
        <div class="cc-top">
          <div class="cc-avatar" :style="{ background: avatarGradient(c.name) }">
            {{ c.name.slice(0, 1) }}
          </div>
          <div class="cc-badges">
            <span class="cc-type">{{ c.companyType || '校招单位' }}</span>
          </div>
        </div>

        <h3 class="cc-name">{{ c.name }}</h3>
        <div class="cc-meta">
          <span class="ind-tag">{{ c.industry || '咨询/服务/综合' }}</span>
          <span>· {{ c.city || '全国' }}</span>
          <span v-if="c.scale">· {{ c.scale }}</span>
        </div>
        <p class="cc-desc">
          {{ c.description || '已核验校招合作单位，点击卡片预览在招岗位或跳转企查查核验工商信息。' }}
        </p>

        <div class="cc-foot">
          <span class="cc-count">在招 {{ c.activeJobCount }} 岗</span>
          <div class="cc-actions">
            <a :href="qichachaUrl(c.name)" target="_blank" rel="noopener noreferrer" class="cc-qcc" @click.stop>
              企查查 ↗
            </a>
            <button
              type="button"
              class="cc-go"
              @click.stop="router.push({ path: '/jobs', query: { keyword: c.name } })"
            >
              全部岗位 →
            </button>
          </div>
        </div>
      </article>
    </div>

    <div class="pager" v-if="total > 0">
      <el-pagination
        v-model:current-page="page"
        :page-size="12"
        :total="total"
        background
        layout="total, prev, pager, next"
        @current-change="load"
      />
    </div>

    <el-drawer v-model="drawerOpen" :title="activeCompany?.name || '企业详情'" size="520px">
      <template v-if="activeCompany">
        <div class="drawer-comp-head">
          <div class="cc-avatar" :style="{ background: avatarGradient(activeCompany.name) }">
            {{ activeCompany.name.slice(0, 1) }}
          </div>
          <div style="flex: 1; min-width: 0">
            <h3>{{ activeCompany.name }}</h3>
            <p>{{ activeCompany.industry || '综合行业' }} · {{ activeCompany.companyType || '企业' }} · {{ activeCompany.city || '全国' }}</p>
          </div>
          <a :href="qichachaUrl(activeCompany.name)" target="_blank" rel="noopener noreferrer" class="drawer-qcc-btn">
            企查查 ↗
          </a>
        </div>

        <div class="drawer-section-title">当前在招岗位 ({{ companyJobs.length }})</div>
        <el-skeleton v-if="loadingCompanyJobs" :rows="4" animated />
        <el-empty v-else-if="!companyJobs.length" description="暂无在招岗位" :image-size="60" />
        <div v-else class="drawer-jobs">
          <div
            v-for="job in companyJobs"
            :key="job.id"
            class="dj-item"
            @click="router.push(`/jobs/${job.id}`)"
          >
            <div class="dj-top">
              <strong>{{ job.title }}</strong>
              <span>{{ job.salaryRaw || '薪资面议' }}</span>
            </div>
            <div class="dj-meta">{{ job.city || '全国' }} · {{ job.recruitBatch || '校招' }} · {{ job.educationReq || '本科' }}</div>
          </div>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<style scoped>
.companies-page { padding-top: 24px; padding-bottom: 64px; }
.comp-hero {
  background: var(--ji-surface);
  border-radius: 28px;
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  padding: 28px 32px;
  margin-bottom: 22px;
}
.ch-head { display: flex; justify-content: space-between; align-items: center; gap: 18px; flex-wrap: wrap; margin-bottom: 18px; }
.ch-eyebrow { display: inline-block; font-size: 10.5px; font-weight: 700; letter-spacing: 0.14em; color: var(--ji-primary); margin-bottom: 6px; }
.comp-hero h1 { margin: 0 0 6px; font-size: 26px; color: var(--ji-ink); }
.comp-hero p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }
.ch-search {
  display: flex; align-items: center; gap: 8px; padding: 5px 5px 5px 16px;
  border-radius: 999px; background: var(--ji-bg); border: 1px solid var(--ji-border); min-width: 300px;
}
.ch-s-icon { color: var(--ji-text-secondary); }
.ch-search input { flex: 1; border: 0; outline: none; background: transparent; font-size: 13.5px; }
.ch-search button {
  height: 36px; padding: 0 18px; border-radius: 999px; border: 0;
  background: var(--ji-primary); color: #ffffff; font-size: 13px; font-weight: 600; cursor: pointer;
}
.ch-filter-row { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; }
.filter-lbl { font-size: 12px; font-weight: 600; color: var(--ji-text-secondary); margin-right: 4px; }
.ind-chip, .type-chip {
  padding: 5px 12px;
  border-radius: 999px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-text-secondary);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.16s ease;
}
.ind-chip em { font-style: normal; opacity: 0.72; margin-left: 3px; font-size: 11px; }
.ind-chip:hover, .type-chip:hover { background: #eef2ff; color: var(--ji-primary); }
.ind-chip.active, .type-chip.active { background: var(--ji-ink); color: #fcfbf8; border-color: var(--ji-ink); }

.comp-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; }
.comp-card {
  background: var(--ji-surface);
  border-radius: 24px;
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  padding: 22px 24px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  min-width: 0;
  transition: transform 0.22s ease, box-shadow 0.22s ease;
}
.comp-card:hover { transform: translateY(-3px); box-shadow: var(--ji-shadow-md); }
.cc-top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.cc-avatar { width: 42px; height: 42px; border-radius: 10px; color: var(--ji-ink); border: 1px solid var(--ji-border); font-size: 16px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
.cc-type { font-size: 11.5px; font-weight: 600; padding: 4px 11px; border-radius: 999px; background: var(--ji-surface-soft); color: var(--ji-ink); }
.cc-name { margin: 0 0 8px; font-size: 16.5px; font-weight: 700; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cc-meta { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; font-size: 12.5px; color: var(--ji-text-secondary); margin-bottom: 10px; }
.ind-tag { padding: 2px 9px; border-radius: 999px; background: var(--ji-bg); color: var(--ji-ink); font-weight: 500; }
.cc-desc { margin: 0 0 16px; font-size: 13px; line-height: 1.6; color: var(--ji-text-secondary); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; flex: 1; }
.cc-foot { padding-top: 12px; border-top: 1px solid var(--ji-border); display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.cc-count { font-size: 12px; font-weight: 600; padding: 4px 11px; border-radius: 999px; background: #eef2ff; color: var(--ji-primary); }
.cc-actions { display: flex; align-items: center; gap: 10px; }
.cc-qcc { font-size: 12px; font-weight: 600; color: var(--ji-emerald); }
.cc-qcc:hover { text-decoration: underline; }
.cc-go { border: 0; background: transparent; color: var(--ji-primary); font-size: 12.5px; font-weight: 600; cursor: pointer; }
.pager { margin-top: 26px; display: flex; justify-content: center; }

.drawer-comp-head { display: flex; align-items: center; gap: 14px; padding-bottom: 16px; border-bottom: 1px solid var(--ji-border); margin-bottom: 16px; }
.drawer-comp-head h3 { margin: 0 0 4px; font-size: 18px; }
.drawer-comp-head p { margin: 0; font-size: 13px; color: var(--ji-text-secondary); }
.drawer-qcc-btn { padding: 6px 14px; border-radius: 999px; background: #eef2ff; color: var(--ji-primary); font-size: 12px; font-weight: 600; white-space: nowrap; }
.drawer-section-title { font-size: 13px; font-weight: 700; color: var(--ji-ink); margin-bottom: 12px; }
.drawer-jobs { display: flex; flex-direction: column; gap: 10px; }
.dj-item { padding: 14px 16px; border-radius: 16px; background: var(--ji-bg); cursor: pointer; }
.dj-item:hover { background: #eef2ff; }
.dj-top { display: flex; justify-content: space-between; gap: 8px; margin-bottom: 4px; }
.dj-top strong { font-size: 14px; color: var(--ji-ink); }
.dj-top span { font-size: 13px; font-weight: 700; color: var(--ji-coral); white-space: nowrap; }
.dj-meta { font-size: 12px; color: var(--ji-text-secondary); }

@media (max-width: 960px) { .comp-grid { grid-template-columns: 1fr; } }
</style>
