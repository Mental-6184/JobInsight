<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import axios from 'axios'
import { useRouter } from 'vue-router'
import { MagicStick, Search } from '@element-plus/icons-vue'
import { getCompanyCategoriesApi, listCompaniesApi, searchJobsApi } from '@/api/job'
import { getAiqichaUrl, getMonogramStyle, getQichachaUrl, getTianyanchaUrl } from '@/utils/company'
import type { CompanyVO, JobVO, PageResult } from '@/types/api'
import SectionSubTabs from '@/components/SectionSubTabs.vue'
import CompanyCard from '@/components/CompanyCard.vue'
import CompanyAiModal, { type CompanyLookupTarget } from '@/components/CompanyAiModal.vue'

const companyTabs = [
  { label: '企业名录', to: '/companies' },
  { label: '面经情报', to: '/interviews', badge: 'NEW' }
]

const CLIENT_CACHE_TTL_MS = 60_000
const CLIENT_CACHE_MAX_SIZE = 40

const router = useRouter()
const keyword = ref('')
const activeIndustry = ref('')
const activeCompanyType = ref('')
const loading = ref(false)
const companies = ref<CompanyVO[]>([])
const total = ref(0)
const page = ref(1)
const categories = ref<Array<{ industry: string; count: number }>>([])

const totalDirectoryCount = computed(() => {
  const sum = categories.value.reduce((acc, item) => acc + (Number(item.count) || 0), 0)
  return sum > 0 ? sum : total.value
})
const hasActiveFilter = computed(() => Boolean(keyword.value.trim() || activeIndustry.value || activeCompanyType.value))

const drawerOpen = ref(false)
const activeCompany = ref<CompanyVO | null>(null)
const companyJobs = ref<JobVO[]>([])
const loadingCompanyJobs = ref(false)

const aiModalOpen = ref(false)
const aiModalCompany = ref<CompanyLookupTarget | null>(null)

const companyTypeOptions = ['全部性质', '央国企', '民营企业', '事业单位', '银行', '外企/合资']

// 客户端短期内存缓存 + AbortController 取消 + 请求序号防竞态，杜绝连点风暴与旧结果覆盖新结果
const listCache = new Map<string, { data: PageResult<CompanyVO>; expireAt: number }>()
let listAbortCtrl: AbortController | null = null
let drawerAbortCtrl: AbortController | null = null
let loadDebounceTimer = 0
let listSeq = 0

function openCompanyAi(c: CompanyVO) {
  aiModalCompany.value = {
    name: c.name,
    industry: c.industry,
    companyType: c.companyType,
    city: c.city,
    scale: c.scale,
    activeJobCount: c.activeJobCount
  }
  aiModalOpen.value = true
}

function getCachedList(key: string): PageResult<CompanyVO> | null {
  const entry = listCache.get(key)
  if (!entry) return null
  if (entry.expireAt < Date.now()) {
    listCache.delete(key)
    return null
  }
  // 刷新 LRU 顺序
  listCache.delete(key)
  listCache.set(key, entry)
  return entry.data
}

function setCachedList(key: string, data: PageResult<CompanyVO>) {
  if (listCache.size >= CLIENT_CACHE_MAX_SIZE) {
    const oldestKey = listCache.keys().next().value
    if (oldestKey !== undefined) listCache.delete(oldestKey)
  }
  listCache.set(key, { data, expireAt: Date.now() + CLIENT_CACHE_TTL_MS })
}

async function load(immediate = false) {
  window.clearTimeout(loadDebounceTimer)

  const params = {
    keyword: keyword.value.trim() || undefined,
    industry: activeIndustry.value || undefined,
    companyType: activeCompanyType.value || undefined,
    page: page.value,
    size: 12
  }
  const cacheKey = JSON.stringify(params)

  // 命中本地缓存时瞬间切换（0ms、0 网络请求）
  const cached = getCachedList(cacheKey)
  if (cached) {
    if (listAbortCtrl) {
      listAbortCtrl.abort()
      listAbortCtrl = null
    }
    listSeq++
    companies.value = cached.records
    total.value = cached.total
    loading.value = false
    return
  }

  const runFetch = async () => {
    if (listAbortCtrl) {
      listAbortCtrl.abort()
    }
    const ctrl = new AbortController()
    listAbortCtrl = ctrl
    const seq = ++listSeq
    loading.value = true
    try {
      const res = await listCompaniesApi(params, ctrl.signal)
      if (seq !== listSeq) return
      companies.value = res.records
      total.value = res.total
      setCachedList(cacheKey, res)
    } catch (err) {
      if (axios.isCancel(err)) return
    } finally {
      if (seq === listSeq) {
        loading.value = false
      }
    }
  }

  if (immediate) {
    await runFetch()
  } else {
    // 60ms 微防抖：连续狂点分类时仅发最后一次真实请求
    loadDebounceTimer = window.setTimeout(runFetch, 60)
  }
}

function selectIndustry(val: string) {
  const next = val ? (activeIndustry.value === val ? '' : val) : ''
  if (activeIndustry.value === next) return
  activeIndustry.value = next
  page.value = 1
  load(false)
}

function selectCompanyType(val: string) {
  const next = val === '全部性质' ? '' : val
  if (activeCompanyType.value === next) return
  activeCompanyType.value = next
  page.value = 1
  load(false)
}

async function openCompanyDrawer(c: CompanyVO) {
  activeCompany.value = c
  drawerOpen.value = true
  // 先用列表已带回的 previewJobs 立刻展示，再静默补全最多 15 条完整岗位
  companyJobs.value = c.previewJobs || []
  loadingCompanyJobs.value = !(c.previewJobs && c.previewJobs.length)
  if (drawerAbortCtrl) drawerAbortCtrl.abort()
  const ctrl = new AbortController()
  drawerAbortCtrl = ctrl
  try {
    const res = await searchJobsApi({ keyword: c.name, page: 1, size: 15, status: 'ACTIVE' }, ctrl.signal)
    if (activeCompany.value?.id === c.id) {
      companyJobs.value = res.records
    }
  } catch (err) {
    if (axios.isCancel(err)) return
  } finally {
    if (drawerAbortCtrl === ctrl) {
      loadingCompanyJobs.value = false
    }
  }
}

onMounted(async () => {
  try {
    categories.value = await getCompanyCategoriesApi()
  } catch {
    // ignore
  }
  load(true)
})

onUnmounted(() => {
  window.clearTimeout(loadDebounceTimer)
  listAbortCtrl?.abort()
  drawerAbortCtrl?.abort()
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
          <p>
            已完成全部 {{ totalDirectoryCount }} 家用人单位的行业标准重分类，与首页卡片保持一致，支持直达企查查与 AI 弹窗深度背调
            <span v-if="hasActiveFilter" class="ch-hit-badge">当前筛选命中 {{ total }} 家</span>
          </p>
        </div>
        <div class="ch-search">
          <el-icon class="ch-s-icon"><Search /></el-icon>
          <input
            v-model="keyword"
            type="text"
            placeholder="搜索企业名称..."
            @keyup.enter="page = 1; load(true)"
          />
          <button type="button" @click="page = 1; load(true)">搜索</button>
        </div>
      </div>

      <div class="ch-filter-row">
        <span class="filter-lbl">行业分类：</span>
        <button
          type="button"
          class="ind-chip"
          :class="{ active: activeIndustry === '' }"
          @click="selectIndustry('')"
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
      <CompanyCard
        v-for="c in companies"
        :key="c.id"
        :company="c"
        :jobs="c.previewJobs || []"
        :jobs-loading="false"
        @open-card="openCompanyDrawer"
        @ai-query="openCompanyAi"
      />
    </div>

    <div class="pager" v-if="total > 0">
      <el-pagination
        v-model:current-page="page"
        :page-size="12"
        :total="total"
        background
        layout="total, prev, pager, next"
        @current-change="load(true)"
      />
    </div>

    <el-drawer v-model="drawerOpen" :title="activeCompany?.name || '企业详情'" size="560px">
      <template v-if="activeCompany">
        <div class="drawer-comp-head">
          <div class="cc-avatar" :style="getMonogramStyle(activeCompany.name)">
            {{ activeCompany.name.slice(0, 1) }}
          </div>
          <div style="flex: 1; min-width: 0">
            <h3>{{ activeCompany.name }}</h3>
            <p>{{ activeCompany.industry || '综合行业' }} · {{ activeCompany.companyType || '企业' }} · {{ activeCompany.city || '全国' }}</p>
          </div>
        </div>

        <div class="drawer-actions-row">
          <button type="button" class="drawer-ai-btn" @click="openCompanyAi(activeCompany)">
            <el-icon><MagicStick /></el-icon>
            <span>AI 查企业背调</span>
          </button>
          <a :href="getQichachaUrl(activeCompany.name)" target="_blank" rel="noopener noreferrer" class="drawer-qcc-btn">
            企查查 ↗
          </a>
          <a :href="getTianyanchaUrl(activeCompany.name)" target="_blank" rel="noopener noreferrer" class="drawer-alt-btn">
            天眼查 ↗
          </a>
          <a :href="getAiqichaUrl(activeCompany.name)" target="_blank" rel="noopener noreferrer" class="drawer-alt-btn">
            爱企查 ↗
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

    <CompanyAiModal v-model="aiModalOpen" :company="aiModalCompany" />
  </div>
</template>

<style scoped>
.companies-page { padding-top: 28px; padding-bottom: 84px; }
/* 开放式暖纸页头，彻底告别白盒包裹 */
.comp-hero {
  background: transparent;
  border-radius: 0;
  border: 0;
  border-bottom: 1px solid var(--ji-border);
  padding: 0 0 24px;
  margin-bottom: 26px;
}
.ch-head { display: flex; justify-content: space-between; align-items: flex-end; gap: 20px; flex-wrap: wrap; margin-bottom: 20px; }
.ch-eyebrow { display: inline-block; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.12em; color: var(--ji-accent); margin-bottom: 6px; }
.comp-hero h1 { margin: 0 0 8px; font-family: var(--ji-font-serif); font-size: 34px; font-weight: 500; letter-spacing: -0.025em; color: var(--ji-ink); line-height: 1.15; }
.comp-hero p { margin: 0; font-size: 14.5px; color: var(--ji-text-secondary); }
.ch-hit-badge {
  display: inline-flex;
  align-items: center;
  margin-left: 8px;
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.ch-search {
  display: flex; align-items: center; gap: 8px; height: 44px; padding: 0 5px 0 14px;
  border-radius: 8px; background: #ffffff; border: 1px solid rgba(20, 20, 19, 0.16); min-width: 360px;
  transition: border-color 0.15s ease;
}
.ch-search:focus-within {
  border-color: var(--ji-ink);
}
.ch-s-icon { color: var(--ji-text-tertiary); font-size: 16px; }
.ch-search input { flex: 1; border: 0; outline: none; background: transparent; font-size: 14px; color: var(--ji-ink); }
.ch-search button {
  height: 34px; padding: 0 18px; border-radius: 6px; border: 0;
  background: var(--ji-ink); color: #faf9f5; font-size: 13.5px; font-weight: 600; cursor: pointer;
  transition: background-color 0.15s ease;
}
.ch-search button:hover { background: var(--ji-accent); }
.ch-filter-row { display: flex; flex-wrap: wrap; align-items: center; gap: 7px; }
.filter-lbl { font-size: 13px; font-weight: 600; color: var(--ji-text-tertiary); margin-right: 4px; }
.ind-chip, .type-chip {
  padding: 6px 12px; border-radius: 5px; border: 1px solid var(--ji-border);
  background: #ffffff; color: var(--ji-text-secondary); font-size: 13px; font-weight: 500;
  cursor: pointer; transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;
}
.ind-chip em { font-style: normal; opacity: 0.7; margin-left: 4px; font-family: var(--ji-font-mono); font-size: 12px; font-variant-numeric: tabular-nums; }
.ind-chip:hover, .type-chip:hover { background: var(--ji-surface-soft); color: var(--ji-ink); }
.ind-chip.active, .type-chip.active { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }

.comp-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 20px; }
.comp-grid > * { content-visibility: auto; contain-intrinsic-size: auto 240px; }
.pager { margin-top: 32px; display: flex; justify-content: center; }

.drawer-comp-head { display: flex; align-items: center; gap: 14px; margin-bottom: 14px; }
.cc-avatar {
  width: 48px; height: 48px; border-radius: 8px; border: 1px solid transparent;
  font-size: 18px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex-shrink: 0;
}
.drawer-comp-head h3 { margin: 0 0 4px; font-size: 20px; color: var(--ji-ink); }
.drawer-comp-head p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }

.drawer-actions-row {
  display: flex; align-items: center; gap: 8px; flex-wrap: wrap;
  padding-bottom: 18px; border-bottom: 1px solid var(--ji-border); margin-bottom: 18px;
}
.drawer-ai-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 34px; padding: 0 14px; border-radius: 6px;
  border: 0; background: var(--ji-ink); color: #faf9f5; font-size: 13px; font-weight: 600; cursor: pointer;
  transition: background-color 0.15s ease;
}
.drawer-ai-btn:hover { background: var(--ji-accent); }
.drawer-qcc-btn {
  display: inline-flex; align-items: center; height: 34px; padding: 0 13px; border-radius: 6px;
  background: var(--ji-bg); border: 1px solid var(--ji-border-strong);
  color: var(--ji-ink); font-size: 13px; font-weight: 600; white-space: nowrap;
  transition: background-color 0.15s ease, color 0.15s ease;
}
.drawer-qcc-btn:hover { background: var(--ji-ink); color: #faf9f5; }
.drawer-alt-btn {
  display: inline-flex; align-items: center; height: 34px; padding: 0 12px; border-radius: 6px;
  background: transparent; border: 1px solid var(--ji-border);
  color: var(--ji-text-secondary); font-size: 12.5px; font-weight: 500; white-space: nowrap;
  transition: border-color 0.15s ease, color 0.15s ease;
}
.drawer-alt-btn:hover { border-color: var(--ji-ink); color: var(--ji-ink); }

.drawer-section-title { font-size: 14px; font-weight: 600; color: var(--ji-ink); margin-bottom: 14px; }
.drawer-jobs { display: flex; flex-direction: column; gap: 10px; }
.dj-item { padding: 16px 18px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); cursor: pointer; transition: border-color 0.14s ease, background-color 0.14s ease; }
.dj-item:hover { background: #ffffff; border-color: var(--ji-accent); }
.dj-top { display: flex; justify-content: space-between; gap: 10px; margin-bottom: 5px; }
.dj-top strong { font-size: 14.5px; color: var(--ji-ink); }
.dj-top span { font-family: var(--ji-font-mono); font-size: 14px; font-weight: 700; color: var(--ji-accent); white-space: nowrap; }
.dj-meta { font-size: 12.5px; color: var(--ji-text-secondary); }

@media (max-width: 1060px) { .comp-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 680px) { .comp-grid { grid-template-columns: 1fr; } .ch-search { min-width: 100%; } }
</style>
