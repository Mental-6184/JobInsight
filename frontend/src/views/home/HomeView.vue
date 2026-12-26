<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search, Bell, Refresh, ArrowLeft, ArrowRight, Compass, MagicStick } from '@element-plus/icons-vue'
import { getMapDistributionApi, getStatsOverviewApi, type MapDistributionResponse } from '@/api/stats'
import { searchJobsApi, listCompaniesApi, getPublicNoticesApi, getJobFiltersApi } from '@/api/job'
import { detectIpGeo, getManualCityOverride, setManualCityOverride, type IpGeoInfo } from '@/utils/ipGeo'
import { formatDateTime } from '@/utils/format'
import type { CompanyVO, JobVO, StatsOverviewVO } from '@/types/api'
import ChinaJobHeatmap from '@/components/ChinaJobHeatmap.vue'
import NoticeModal, { type NoticeItem } from '@/components/NoticeModal.vue'
import CompanyCard from '@/components/CompanyCard.vue'
import CompanyAiModal, { type CompanyLookupTarget } from '@/components/CompanyAiModal.vue'

const router = useRouter()
const keyword = ref('')
const loading = ref(true)
const mapLoading = ref(true)
const overview = ref<StatsOverviewVO | null>(null)
const latestJobs = ref<JobVO[]>([])
const hotCompanies = ref<CompanyVO[]>([])
const companyJobsMap = ref<Record<number, JobVO[]>>({})
const companyJobsLoading = ref(false)
const aiModalOpen = ref(false)
const aiModalCompany = ref<CompanyLookupTarget | null>(null)
const hotCities = ref<string[]>([])
const notices = ref<NoticeItem[]>([])
const activeNoticeIdx = ref(0)
const noticeModalOpen = ref(false)
const mapData = ref<MapDistributionResponse | null>(null)
const activeJobTab = ref('ALL')
const activeSpotlightIdx = ref(0)
const spotlightPaused = ref(false)

// IP 定位与附近岗位优先推荐
const ipInfo = ref<IpGeoInfo | null>(null)
const ipLoading = ref(false)
const nearbyCity = ref(getManualCityOverride())
const fallbackCity = ref('')
const nearbyJobs = ref<JobVO[]>([])
const nearbyTotal = ref(0)
const cityPickerOpen = ref(false)

const effectiveNearbyCity = computed(() => nearbyCity.value || fallbackCity.value || ipInfo.value?.city || '北京')

let spotlightTimer = 0
let noticeTimer = 0

const jobTabs = [
  { key: 'ALL', label: '全部机会' },
  { key: '27届秋招', label: '27届秋招' },
  { key: '实习', label: '实习机会' },
  { key: '央国企', label: '央国企 / 银行' },
  { key: '事业单位', label: '事业单位' },
  { key: '民企', label: '民企 / 外企' }
]

const filteredJobs = computed(() => {
  if (activeJobTab.value === 'ALL') return latestJobs.value.slice(0, 9)
  return latestJobs.value
    .filter((job) => {
      if (activeJobTab.value === '27届秋招') return (job.recruitBatch || '').includes('秋招')
      if (activeJobTab.value === '实习') return (job.recruitBatch || '').includes('实习')
      if (activeJobTab.value === '央国企') return ['央国企', '银行'].includes(job.companyType || '')
      if (activeJobTab.value === '事业单位') return job.companyType === '事业单位'
      if (activeJobTab.value === '民企') return ['民企', '外企', '外企/合资', '民营企业'].includes(job.companyType || '')
      return true
    })
    .slice(0, 9)
})

const spotlightList = computed(() => latestJobs.value.slice(0, 10))

const spotlightJob = computed(() => {
  if (!spotlightList.value.length) return null
  return spotlightList.value[activeSpotlightIdx.value % spotlightList.value.length]
})

const upcomingSpotlightJobs = computed(() => {
  const list = spotlightList.value
  if (list.length <= 1) return []
  const cur = activeSpotlightIdx.value % list.length
  const out: Array<{ job: JobVO; idx: number }> = []
  for (let i = 1; i <= Math.min(3, list.length - 1); i++) {
    const idx = (cur + i) % list.length
    out.push({ job: list[idx], idx })
  }
  return out
})

function stepSpotlight(delta: number) {
  const len = spotlightList.value.length
  if (len <= 1) return
  activeSpotlightIdx.value = (activeSpotlightIdx.value + delta + len) % len
}

function selectSpotlight(idx: number) {
  activeSpotlightIdx.value = idx
}

const currentNotice = computed(() => {
  if (!notices.value.length) return null
  return notices.value[activeNoticeIdx.value % notices.value.length]
})

const currentNoticePreview = computed(() => {
  if (!currentNotice.value?.content) return ''
  return currentNotice.value.content.replace(/\s+/g, ' ').trim()
})

const heroDateLabel = computed(() => {
  const d = new Date()
  const wk = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][d.getDay()]
  return `${d.getMonth() + 1}月${d.getDate()}日 · ${wk}`
})

function handleSearch() {
  router.push({ path: '/jobs', query: keyword.value ? { keyword: keyword.value } : {} })
}
function goCity(city: string) {
  router.push({ path: '/jobs', query: { city } })
}

function openCompanyAi(company: CompanyVO) {
  aiModalCompany.value = {
    name: company.name,
    industry: company.industry,
    companyType: company.companyType,
    city: company.city,
    scale: company.scale,
    activeJobCount: company.activeJobCount
  }
  aiModalOpen.value = true
}

async function enrichCompanyJobs(companies: CompanyVO[]) {
  if (!companies.length) return
  companyJobsLoading.value = true
  try {
    const results = await Promise.allSettled(
      companies.map((c) =>
        searchJobsApi({ keyword: c.name, status: 'ACTIVE', page: 1, size: 6, sortBy: 'verified_desc' }).then((res) => ({
          id: c.id,
          name: c.name,
          records: res.records.filter((j) => j.companyId === c.id || j.companyName === c.name)
        }))
      )
    )
    const next: Record<number, JobVO[]> = {}
    for (const r of results) {
      if (r.status === 'fulfilled') {
        next[r.value.id] = r.value.records
      }
    }
    companyJobsMap.value = next
  } finally {
    companyJobsLoading.value = false
  }
}

const feishuSources = [
  {
    code: 'SOURCE 01',
    name: '飞书多维表格 · 全量主库',
    badge: '自动增量同步',
    tone: 'emerald',
    desc: '汇总央国企、大厂、银行等全行业校招公告，定时校验链接有效性并去重入库。',
    meta: '核心字段：企业 · 薪资 · 截止 · 投递链接',
    url: 'https://kcnrqqpruo3a.feishu.cn/base/Hmiibiihoav4SXs56Ufc6DkEnxq?from=from_copylink'
  },
  {
    code: 'SOURCE 02',
    name: '飞书多维表格 · 秋招 / 实习精选',
    badge: '人工二次复核',
    tone: 'accent',
    desc: '聚焦应届生热门技术、管培、实习岗位与内推码，与主库交叉补齐关键信息。',
    meta: '覆盖批次：27届秋招 · 暑期 / 日常实习',
    url: 'https://lcnupt5v0egz.feishu.cn/base/V24sbhVkCaJyhJs2zLWcQJNrnec?from=from_copylink'
  }
]

async function loadNearbyByCity(city: string) {
  if (!city) return
  try {
    const res = await searchJobsApi({ city, status: 'ACTIVE', page: 1, size: 4, sortBy: 'verified_desc' })
    nearbyJobs.value = res.records
    nearbyTotal.value = res.total
    return res.total
  } catch {
    nearbyJobs.value = []
    nearbyTotal.value = 0
    return 0
  }
}

async function refreshIpLocation(force = false) {
  ipLoading.value = true
  try {
    const detected = await detectIpGeo(force)
    ipInfo.value = detected
    const targetCity = nearbyCity.value || detected.city || '北京'
    const count = await loadNearbyByCity(targetCity)
    // 若检测到海外/无匹配城市出口 IP（如代理节点），自动回退展示国内核心城市「北京」并保留真实 IP 信息
    if (!nearbyCity.value && count === 0 && targetCity !== '北京') {
      fallbackCity.value = '北京'
      await loadNearbyByCity('北京')
    } else {
      fallbackCity.value = ''
    }
  } finally {
    ipLoading.value = false
  }
}

function chooseNearbyCity(city: string) {
  nearbyCity.value = city
  fallbackCity.value = ''
  setManualCityOverride(city)
  cityPickerOpen.value = false
  if (city) {
    loadNearbyByCity(city)
  } else {
    refreshIpLocation(true)
  }
}

onMounted(async () => {
  spotlightTimer = window.setInterval(() => {
    if (!spotlightPaused.value && spotlightList.value.length > 1) {
      activeSpotlightIdx.value = (activeSpotlightIdx.value + 1) % spotlightList.value.length
    }
  }, 4200)

  noticeTimer = window.setInterval(() => {
    if (notices.value.length > 1) {
      activeNoticeIdx.value = (activeNoticeIdx.value + 1) % notices.value.length
    }
  }, 5000)

  // 并行启动 IP 定位探测与附近岗位推荐
  refreshIpLocation(false)

  try {
    const [ov, jobsRes, compRes, filtersRes, noticeRes] = await Promise.all([
      getStatsOverviewApi(),
      searchJobsApi({ page: 1, size: 18, sortBy: 'verified_desc' }),
      listCompaniesApi({ page: 1, size: 6 }),
      getJobFiltersApi(),
      getPublicNoticesApi()
    ])
    overview.value = ov
    latestJobs.value = jobsRes.records
    hotCompanies.value = compRes.records
    hotCities.value = filtersRes.cities.slice(0, 8)
    notices.value = noticeRes
    enrichCompanyJobs(compRes.records)
  } catch {
    // handled by interceptor
  } finally {
    loading.value = false
  }

  try {
    mapData.value = await getMapDistributionApi({})
  } catch {
    // fallback
  } finally {
    mapLoading.value = false
  }
})

onUnmounted(() => {
  window.clearInterval(spotlightTimer)
  window.clearInterval(noticeTimer)
})
</script>

<template>
  <div class="home-page">
    <!-- 一体化顶部工作台画布（奶白连贯排版，消除碎裂模块感） -->
    <section class="hero-canvas-band">
      <div class="ji-container">
        <!-- 顶部公告胶囊 -->
        <div v-if="currentNotice" class="notice-strip" @click="noticeModalOpen = true">
          <span class="notice-badge">
            <el-icon><Bell /></el-icon>
            平台公告
          </span>
          <span class="notice-text">
            <strong>{{ currentNotice.title }}</strong>
            <span class="notice-sep">—</span>
            <span>{{ currentNoticePreview }}</span>
          </span>
          <span class="notice-more">查看全部 ({{ notices.length }}) ↗</span>
        </div>

        <!-- 主体搜索 + 雷达聚焦区 -->
        <div class="hero-grid">
          <div class="hero-copy">
            <div class="hero-lead-panel">
              <div class="hero-eyebrow-row">
                <span class="hero-eyebrow">JOBINSIGHT · 职析校招工作台</span>
                <span class="hero-eyebrow-meta">{{ heroDateLabel }}</span>
              </div>

              <h1 class="hero-title">
                用真实校招数据<br />
                <span class="hero-title-grad">精准锁定职业坐标</span>
              </h1>

              <p class="hero-desc">
                聚合多源飞书校招表、企业官方直投渠道与高德地理坐标，一站式完成岗位检索、趋势研判与 AI 简历诊断。
              </p>
            </div>

            <div class="search-shell">
              <el-icon class="search-icon"><Search /></el-icon>
              <input
                v-model="keyword"
                type="text"
                class="search-input"
                placeholder="搜索岗位名称、企业、城市或技术栈..."
                @keyup.enter="handleSearch"
              />
              <button type="button" class="search-btn" @click="handleSearch">探索机会 →</button>
            </div>

            <div v-if="hotCities.length" class="hot-cities">
              <span class="hot-label">热门城市</span>
              <button v-for="city in hotCities" :key="city" type="button" class="city-pill" @click="goCity(city)">
                {{ city }}
              </button>
            </div>
          </div>

          <div
            class="hero-radar-console"
            @mouseenter="spotlightPaused = true"
            @mouseleave="spotlightPaused = false"
          >
            <div class="hrc-glow" aria-hidden="true" />
            <div class="hrc-head">
              <div class="hrc-live-wrap">
                <span class="hrc-dot" />
                <strong>实时校招脉冲</strong>
                <span class="hrc-count-chip">{{ (overview?.activeJobs ?? 0).toLocaleString() }} 在招</span>
              </div>
              <div class="hrc-controls">
                <span class="hrc-idx">
                  {{ String((activeSpotlightIdx % Math.max(1, spotlightList.length)) + 1).padStart(2, '0') }}/{{ String(spotlightList.length || 1).padStart(2, '0') }}
                </span>
                <button type="button" class="hrc-arrow" aria-label="上一条" @click="stepSpotlight(-1)">
                  <el-icon><ArrowLeft /></el-icon>
                </button>
                <button type="button" class="hrc-arrow" aria-label="下一条" @click="stepSpotlight(1)">
                  <el-icon><ArrowRight /></el-icon>
                </button>
              </div>
            </div>

            <div v-if="spotlightJob" :key="spotlightJob.id" class="hrc-main-card" @click="router.push(`/jobs/${spotlightJob.id}`)">
              <div class="hrc-mc-top">
                <div class="hrc-logo">{{ (spotlightJob.companyName || '校').slice(0, 1) }}</div>
                <div class="hrc-mc-meta">
                  <strong class="hrc-comp">{{ spotlightJob.companyName }}</strong>
                  <div class="hrc-tags">
                    <span class="hrc-tag accent">{{ spotlightJob.companyType || '校招单位' }}</span>
                    <span class="hrc-tag">{{ spotlightJob.city || '全国' }}</span>
                    <span v-if="spotlightJob.educationReq" class="hrc-tag">{{ spotlightJob.educationReq }}</span>
                  </div>
                </div>
              </div>

              <p class="hrc-job-title">{{ spotlightJob.title }}</p>

              <div class="hrc-mc-foot">
                <div class="hrc-sal-wrap">
                  <span class="hrc-sal-label">参考薪酬</span>
                  <strong class="hrc-salary">{{ spotlightJob.salaryRaw || '薪资面议' }}</strong>
                </div>
                <span class="hrc-cta">立即查看 ↗</span>
              </div>
            </div>

            <div v-if="upcomingSpotlightJobs.length" class="hrc-queue">
              <button
                v-for="item in upcomingSpotlightJobs"
                :key="item.job.id"
                type="button"
                class="hrc-q-row"
                @click="selectSpotlight(item.idx)"
              >
                <span class="hrc-q-dot" />
                <span class="hrc-q-comp">{{ item.job.companyName }}</span>
                <span class="hrc-q-city">{{ item.job.city || '全国' }}</span>
                <em class="hrc-q-sal">{{ item.job.salaryRaw || '面议' }}</em>
              </button>
            </div>

            <div class="hrc-shortcuts">
              <router-link to="/map" class="hrc-sc-btn">
                <el-icon><Compass /></el-icon>
                <span>全国热力地图</span>
                <i>↗</i>
              </router-link>
              <router-link to="/ai" class="hrc-sc-btn primary">
                <el-icon><MagicStick /></el-icon>
                <span>AI 智能助手</span>
                <i>↗</i>
              </router-link>
            </div>
          </div>
        </div>

        <!-- 内嵌滚动资讯条 -->
        <div v-if="latestJobs.length" class="ticker-inline">
          <div class="ticker-track">
            <button
              v-for="(job, idx) in [...latestJobs.slice(0, 10), ...latestJobs.slice(0, 10)]"
              :key="`${job.id}-${idx}`"
              type="button"
              class="ticker-item"
              @click="router.push(`/jobs/${job.id}`)"
            >
              <span class="ticker-dot" />
              <b>{{ job.companyName }}</b>
              <span>{{ job.city || '全国' }}</span>
              <em>{{ job.salaryRaw || '校招直投' }}</em>
            </button>
          </div>
        </div>

        <!-- 无缝底栏：指标 + 快捷能力（融入同一画布，不再分裂为堆叠的白盒子） -->
        <div class="unified-footer-bar">
          <div class="uf-metrics">
            <div class="uf-m">
              <strong>{{ overview?.totalJobs ?? '—' }}</strong>
              <span>累计核验岗位</span>
            </div>
            <div class="uf-m">
              <strong>{{ overview?.activeJobs ?? '—' }}</strong>
              <span>当前在招机会</span>
            </div>
            <div class="uf-m">
              <strong>{{ overview?.totalCompanies ?? '—' }}</strong>
              <span>覆盖招聘单位</span>
            </div>
            <div class="uf-m">
              <strong>{{ overview?.totalCities ?? '—' }}</strong>
              <span>覆盖城市数量</span>
            </div>
          </div>

          <div class="uf-links">
            <button type="button" class="uf-action primary" @click="router.push('/ai')">AI 校招 Agent →</button>
            <button type="button" class="uf-action" @click="router.push('/analysis')">就业决策大屏 →</button>
            <button type="button" class="uf-action" @click="router.push('/user')">个人投递看板 →</button>
          </div>
        </div>
      </div>
    </section>

    <!-- 基于个人 IP 地理定位的附近岗位优先推送 -->
    <section class="ji-container section-block nearby-section">
      <div class="nearby-card">
        <div class="ip-obsidian-bar">
          <div class="iob-left">
            <div class="iob-badge">
              <i class="iob-pulse" />
              <span>实时 IP 定位引擎</span>
            </div>
            <h2>{{ effectiveNearbyCity }} · 附近在招岗位优先推送</h2>
            <p class="iob-sub">
              共匹配 <strong>{{ nearbyTotal.toLocaleString() }}</strong> 个当前在招机会
              <span v-if="fallbackCity" class="iob-note">（检测到海外/代理出口 IP「{{ ipInfo?.city }}」，已自动推荐「{{ fallbackCity }}」）</span>
            </p>
          </div>

          <div class="iob-actions">
            <button type="button" class="iob-btn" @click="cityPickerOpen = true">切换城市</button>
            <button type="button" class="iob-btn" :disabled="ipLoading" @click="refreshIpLocation(true)">
              <el-icon><Refresh /></el-icon>
              <span>{{ ipLoading ? '探测中' : '重新检测' }}</span>
            </button>
            <button type="button" class="iob-btn primary" @click="goCity(effectiveNearbyCity)">
              浏览全部 →
            </button>
          </div>
        </div>

        <div class="ip-telemetry-grid">
          <div class="itg-cell">
            <span>出口公网 IP</span>
            <code>{{ ipInfo?.ip || '检测中…' }}</code>
          </div>
          <div class="itg-cell">
            <span>地理归属位置</span>
            <strong>{{ ipInfo ? `${ipInfo.country || ''} ${ipInfo.province || ''} ${ipInfo.city || '未知'}`.trim() : '—' }}</strong>
          </div>
          <div class="itg-cell">
            <span>网络运营商 / ISP</span>
            <strong>{{ ipInfo?.isp || '—' }}</strong>
          </div>
          <div class="itg-cell">
            <span>ASN / 参考坐标</span>
            <strong>{{ ipInfo?.asn || '—' }}<em v-if="ipInfo?.lng && ipInfo?.lat"> · {{ ipInfo.lng.toFixed(2) }}°E, {{ ipInfo.lat.toFixed(2) }}°N</em></strong>
          </div>
        </div>

        <el-dialog v-model="cityPickerOpen" title="选择附近岗位推荐城市" width="420px" align-center append-to-body>
          <div class="nb-city-picker">
            <div class="nbcp-title">检测到当前出口 IP 归属：{{ ipInfo?.province }} {{ ipInfo?.city || '未知' }}（若使用代理可手动切换）</div>
            <div class="nbcp-grid">
              <button
                v-for="c in ['北京', '上海', '深圳', '广州', '杭州', '成都', '南京', '武汉', '西安', '苏州', '重庆', '合肥']"
                :key="c"
                type="button"
                class="nbcp-item"
                :class="{ active: effectiveNearbyCity === c }"
                @click="chooseNearbyCity(c)"
              >
                {{ c }}
              </button>
            </div>
            <button type="button" class="nbcp-reset" @click="chooseNearbyCity('')">
              恢复按 IP 自动定位
            </button>
          </div>
        </el-dialog>

        <div v-if="nearbyJobs.length" class="nearby-grid">
          <article
            v-for="nj in nearbyJobs"
            :key="nj.id"
            class="nj-item"
            @click="router.push(`/jobs/${nj.id}`)"
          >
            <div class="nj-top">
              <span class="nj-comp">{{ nj.companyName }}</span>
              <span class="nj-sal" :class="{ muted: !nj.salaryRaw || nj.salaryRaw.includes('面议') }">
                {{ nj.salaryRaw || '面议' }}
              </span>
            </div>
            <div class="nj-title">{{ nj.title }}</div>
            <div class="nj-meta">{{ nj.city || effectiveNearbyCity }} · {{ nj.educationReq || '本科' }} · {{ nj.recruitBatch || '校招' }}</div>
          </article>
        </div>
        <div v-else class="nearby-empty">当前定位城市暂无直接匹配岗位，可点击右上角「切换城市」查看周边热点城市。</div>
      </div>
    </section>

    <!-- 下方主体内容：柔和流动分区 -->
    <section class="ji-container section-block">
      <div class="section-heading">
        <div>
          <span class="eyebrow">CHINA GEO HEATMAP RADAR</span>
          <h2>全国省份岗位热力与下钻地图</h2>
          <p>默认锁定滚轮防误触，拖拽即可漫游；点击任意省份平滑飞入省内城市集群。</p>
        </div>
        <router-link to="/map" class="text-link">全屏热力终端 <span>↗</span></router-link>
      </div>

      <div class="map-surface">
        <el-skeleton v-if="mapLoading" :rows="7" animated />
        <ChinaJobHeatmap
          v-else-if="mapData"
          :province-stats="mapData.provinceStats"
          :city-stats="mapData.cityStats"
          :user-location="ipInfo && ipInfo.lng && ipInfo.lat ? { city: ipInfo.city || effectiveNearbyCity, country: ipInfo.country, lng: ipInfo.lng, lat: ipInfo.lat } : null"
          height="490px"
          @select-city="(c) => goCity(c)"
        />
      </div>
    </section>

    <section class="ji-container section-block">
      <div class="section-heading compact">
        <div>
          <span class="eyebrow">FRESHLY VERIFIED</span>
          <h2>最新校招岗位</h2>
        </div>
        <div class="job-tabs">
          <button
            v-for="tab in jobTabs"
            :key="tab.key"
            type="button"
            class="job-tab"
            :class="{ active: activeJobTab === tab.key }"
            @click="activeJobTab = tab.key"
          >
            {{ tab.label }}
          </button>
        </div>
        <router-link to="/jobs" class="text-link">全部岗位 <span>→</span></router-link>
      </div>

      <el-skeleton v-if="loading" :rows="3" animated />
      <el-empty v-else-if="filteredJobs.length === 0" description="该分类暂无岗位数据" />
      <div v-else class="job-grid">
        <div v-for="job in filteredJobs" :key="job.id" class="job-card" @click="router.push(`/jobs/${job.id}`)">
          <div class="job-top">
            <span class="job-company-badge">{{ job.companyName }}</span>
            <span class="job-salary">{{ job.salaryRaw || '薪资面议' }}</span>
          </div>
          <div class="job-title">{{ job.title }}</div>
          <div class="job-meta">
            <span>{{ job.city || '全国' }}</span>
            <span>{{ job.recruitBatch || '校招' }}</span>
            <span>{{ job.educationReq || '本科' }}</span>
          </div>
          <div class="job-foot">
            <span class="job-type">{{ job.companyType || job.industry || '官方核验' }}</span>
            <span class="job-detail-link">查看详情 ↗</span>
          </div>
        </div>
      </div>
    </section>

    <section class="ji-container section-block">
      <div class="section-heading compact">
        <div>
          <span class="eyebrow">HIRING PARTNERS &amp; DATA SOURCES</span>
          <h2>重点招聘单位与公开数据源</h2>
        </div>
        <router-link to="/companies" class="text-link">查看企业名录 <span>→</span></router-link>
      </div>

      <div class="company-grid">
        <CompanyCard
          v-for="company in hotCompanies"
          :key="company.id"
          :company="company"
          :jobs="companyJobsMap[company.id] || []"
          :jobs-loading="companyJobsLoading"
          @open-card="router.push({ path: '/jobs', query: { keyword: $event.name } })"
          @ai-query="openCompanyAi"
        />
      </div>

      <!-- 升级版：多源数据同步中心卡片 -->
      <div class="sources-panel">
        <div class="sp-head">
          <div class="sp-head-left">
            <span class="sp-live-pill">
              <i class="sp-live-dot" />
              实时直连
            </span>
            <strong>多源校招数据同步中心</strong>
          </div>
          <div class="sp-stats" v-if="overview">
            <span>在招 <b>{{ overview.activeJobs }}</b></span>
            <i class="sp-sep" />
            <span>企业 <b>{{ overview.totalCompanies }}</b></span>
            <i class="sp-sep" />
            <span>城市 <b>{{ overview.totalCities }}</b></span>
            <i class="sp-sep" />
            <span class="sp-time">更新于 {{ formatDateTime(overview.dataUpdatedAt) }}</span>
          </div>
        </div>

        <div class="sp-grid">
          <a
            v-for="src in feishuSources"
            :key="src.code"
            :href="src.url"
            target="_blank"
            rel="noopener noreferrer"
            class="sp-card"
            :class="`tone-${src.tone}`"
          >
            <div class="sp-card-top">
              <div class="sp-icon-box">
                <svg v-if="src.tone === 'emerald'" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                  <rect x="3" y="4" width="18" height="16" rx="3" />
                  <path d="M3 10h18M9 10v10" />
                </svg>
                <svg v-else viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                  <polygon points="12 2 2 7 12 12 22 7 12 2" />
                  <polyline points="2 17 12 22 22 17" />
                  <polyline points="2 12 12 17 22 12" />
                </svg>
              </div>
              <div class="sp-card-heading">
                <div class="sp-card-code-row">
                  <span class="sp-code">{{ src.code }}</span>
                  <span class="sp-tag">{{ src.badge }}</span>
                </div>
                <h3>{{ src.name }}</h3>
              </div>
            </div>

            <p class="sp-desc">{{ src.desc }}</p>

            <div class="sp-card-foot">
              <span class="sp-meta">{{ src.meta }}</span>
              <span class="sp-open-btn">打开原表 <span>↗</span></span>
            </div>
          </a>
        </div>

        <div class="sp-footnote">
          所有岗位信息均汇总自公开校招公告与上述共享飞书多维表格，岗位详情页提供直达官方投递入口，请留意核实截止日期并谨防虚假招聘。
        </div>
      </div>
    </section>

    <NoticeModal v-model="noticeModalOpen" :notices="notices" />
    <CompanyAiModal v-model="aiModalOpen" :company="aiModalCompany" />
  </div>
</template>

<style scoped>
.home-page {
  padding-bottom: 68px;
}

/* 一体化暖奶白上部画布（柔和渐变直接铺满背景，文字无边框融为一体） */
.hero-canvas-band {
  background:
    radial-gradient(58% 92% at 10% 34%, rgba(201, 100, 66, 0.11) 0%, rgba(226, 174, 130, 0.05) 42%, rgba(255, 255, 255, 0) 76%),
    radial-gradient(46% 78% at 44% 12%, rgba(218, 178, 140, 0.12) 0%, rgba(255, 255, 255, 0) 70%),
    linear-gradient(135deg, #fffcf6 0%, #fcf7f0 42%, var(--ji-surface) 78%, #faf9f5 100%);
  border-bottom: 1px solid var(--ji-border);
  padding: 18px 0 28px;
  margin-bottom: 44px;
}
.notice-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 9px 14px;
  border-radius: 10px;
  background: rgba(250, 249, 245, 0.88);
  border: 1px solid rgba(20, 20, 19, 0.08);
  margin-bottom: 18px;
  cursor: pointer;
  transition: background-color 0.16s ease, border-color 0.16s ease;
}
.notice-strip:hover {
  background: #f2f0ea;
  border-color: rgba(20, 20, 19, 0.14);
}
.notice-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 8px;
  border-radius: 5px;
  background: #f5ece6;
  color: #b85334;
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}
.notice-text {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  color: var(--ji-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.notice-text strong {
  color: var(--ji-ink);
  font-weight: 600;
}
.notice-sep { margin: 0 6px; color: #a8a29e; }
.notice-more { font-size: 12px; font-weight: 500; color: #b85334; white-space: nowrap; }

.hero-grid {
  display: grid;
  grid-template-columns: 1.08fr 0.92fr;
  gap: 34px;
  align-items: stretch;
  margin-bottom: 24px;
}
/* 关键：prevent grid item overflow/clipping (fixes Fig 6) */
.hero-copy,
.hero-radar-console {
  min-width: 0;
}
.hero-copy {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

/* 左侧主视觉区域：完全无外框/无胶囊，字体直接与背景渐变融为一体 */
.hero-lead-panel {
  position: relative;
  padding: 6px 0 0;
  margin-bottom: 24px;
  background: transparent;
  border: 0;
  box-shadow: none;
}
.hero-eyebrow-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.hero-eyebrow {
  padding: 0;
  background: transparent;
  border: 0;
  color: #8c5a44;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.14em;
}
.hero-eyebrow-meta {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11px;
  color: #9a968e;
  white-space: nowrap;
}
.hero-title {
  margin: 0 0 16px;
  font-size: clamp(36px, 4.1vw, 52px);
  line-height: 1.15;
  letter-spacing: -0.032em;
  font-weight: 700;
  color: var(--ji-ink);
}
.hero-title-grad {
  background: linear-gradient(96deg, #9a3f22 0%, #c96442 52%, #d88a5b 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}
.hero-desc {
  position: relative;
  z-index: 1;
  margin: 0;
  max-width: 580px;
  font-size: 14.5px;
  line-height: 1.72;
  color: var(--ji-text-secondary);
}
.search-shell {
  max-width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 5px 5px 5px 16px;
  border-radius: 13px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.13);
  box-shadow: 0 6px 20px -16px rgba(20, 20, 19, 0.24);
  margin-bottom: 14px;
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}
.search-shell:focus-within {
  background: #ffffff;
  border-color: rgba(20, 20, 19, 0.42);
  box-shadow: 0 0 0 3px rgba(20, 20, 19, 0.05);
}
.search-icon { color: var(--ji-text-secondary); font-size: 16px; }
.search-input { flex: 1; min-width: 0; border: 0; outline: none; font-size: 14px; color: var(--ji-ink); background: transparent; }
.search-btn {
  height: 38px;
  padding: 0 20px;
  border-radius: 9px;
  border: 0;
  background: var(--ji-ink);
  color: #fcfbf8;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 0.15s ease;
}
.search-btn:hover { background: #c96442; }

.hot-cities { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.hot-label { font-size: 12px; color: var(--ji-text-tertiary); margin-right: 2px; }
.city-pill {
  padding: 4px 10px;
  border-radius: 6px;
  border: 1px solid transparent;
  background: rgba(20, 20, 19, 0.045);
  color: var(--ji-text-secondary);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.city-pill:hover { background: #141413; color: #faf9f5; }

/* 全新设计：深炭黑实时校招脉冲终端（与下方 IP 定位引擎色调呼应） */
.hero-radar-console {
  position: relative;
  overflow: hidden;
  padding: 18px;
  border-radius: 20px;
  background: #141413;
  color: #faf9f5;
  border: 1px solid rgba(20, 20, 19, 0.14);
  box-shadow: 0 20px 44px -20px rgba(20, 20, 19, 0.32);
  display: flex;
  flex-direction: column;
  gap: 12px;
  background-image:
    linear-gradient(rgba(255, 255, 255, 0.03) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.03) 1px, transparent 1px);
  background-size: 24px 24px;
}
.hrc-glow {
  position: absolute;
  top: -70px;
  right: -50px;
  width: 220px;
  height: 220px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(201, 100, 66, 0.28) 0%, rgba(201, 100, 66, 0) 70%);
  pointer-events: none;
}
.hrc-head {
  position: relative;
  z-index: 1;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
}
.hrc-live-wrap {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  color: #faf9f5;
}
.hrc-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #34d399;
  box-shadow: 0 0 0 4px rgba(52, 211, 153, 0.2);
}
.hrc-count-chip {
  font-size: 11px;
  font-weight: 600;
  color: #f4b084;
  background: rgba(201, 100, 66, 0.14);
  padding: 2px 7px;
  border-radius: 5px;
  font-variant-numeric: tabular-nums;
}
.hrc-controls {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.hrc-idx {
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 11px;
  color: #8f8e88;
  margin-right: 4px;
}
.hrc-arrow {
  width: 24px;
  height: 24px;
  border-radius: 6px;
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: rgba(255, 255, 255, 0.05);
  color: #d6d4cd;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}
.hrc-arrow:hover {
  background: rgba(255, 255, 255, 0.14);
  color: #ffffff;
}

.hrc-main-card {
  position: relative;
  z-index: 1;
  padding: 16px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.055);
  border: 1px solid rgba(255, 255, 255, 0.11);
  cursor: pointer;
  animation: jiFadeUp 0.28s ease;
  transition: border-color 0.18s ease, background-color 0.18s ease;
}
.hrc-main-card:hover {
  border-color: rgba(244, 176, 132, 0.5);
  background: rgba(255, 255, 255, 0.085);
}
.hrc-mc-top {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 11px;
}
.hrc-logo {
  width: 40px;
  height: 40px;
  border-radius: 11px;
  background: linear-gradient(135deg, #c96442, #8c351b);
  color: #ffffff;
  font-size: 17px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.hrc-mc-meta {
  min-width: 0;
  flex: 1;
}
.hrc-comp {
  display: block;
  font-size: 15.5px;
  font-weight: 700;
  color: #ffffff;
  margin-bottom: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hrc-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}
.hrc-tag {
  font-size: 11px;
  color: #c8c6be;
  background: rgba(255, 255, 255, 0.08);
  padding: 1px 7px;
  border-radius: 5px;
}
.hrc-tag.accent {
  color: #6ee7b7;
  background: rgba(16, 185, 129, 0.16);
}
.hrc-job-title {
  margin: 0 0 13px;
  font-size: 13px;
  line-height: 1.5;
  color: #d6d4cd;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: 38px;
}
.hrc-mc-foot {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  padding-top: 10px;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
}
.hrc-sal-wrap {
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.hrc-sal-label {
  font-size: 10.5px;
  color: #8f8e88;
}
.hrc-salary {
  font-size: 16px;
  font-weight: 700;
  color: #f4b084;
  letter-spacing: -0.01em;
}
.hrc-cta {
  font-size: 12px;
  font-weight: 600;
  color: #141413;
  background: #faf9f5;
  padding: 5px 12px;
  border-radius: 999px;
  white-space: nowrap;
}

.hrc-queue {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.hrc-q-row {
  width: 100%;
  display: grid;
  grid-template-columns: 7px minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 8px;
  padding: 7px 10px;
  border-radius: 9px;
  border: 0;
  background: rgba(255, 255, 255, 0.03);
  color: #c8c6be;
  font-size: 12px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.hrc-q-row:hover {
  background: rgba(255, 255, 255, 0.085);
  color: #ffffff;
}
.hrc-q-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #5c5b56;
}
.hrc-q-row:hover .hrc-q-dot {
  background: #c96442;
}
.hrc-q-comp {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}
.hrc-q-city {
  font-size: 11px;
  color: #8f8e88;
}
.hrc-q-sal {
  font-style: normal;
  font-size: 11px;
  color: #f4b084;
  font-weight: 600;
  white-space: nowrap;
}

.hrc-shortcuts {
  position: relative;
  z-index: 1;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.hrc-sc-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 9px 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.12);
  color: #faf9f5;
  font-size: 12.5px;
  font-weight: 600;
  white-space: nowrap;
  transition: background-color 0.15s ease, border-color 0.15s ease;
}
.hrc-sc-btn i {
  font-style: normal;
  opacity: 0.7;
}
.hrc-sc-btn:hover {
  background: rgba(255, 255, 255, 0.13);
}
.hrc-sc-btn.primary {
  background: #c96442;
  border-color: #c96442;
  color: #ffffff;
}
.hrc-sc-btn.primary:hover {
  background: #b85334;
}

.ticker-inline {
  overflow: hidden;
  border-top: 1px solid var(--ji-border);
  border-bottom: 1px solid var(--ji-border);
  padding: 11px 0;
  margin-bottom: 18px;
}
.ticker-track { display: flex; gap: 28px; width: max-content; animation: tickerScroll 40s linear infinite; }
.ticker-inline:hover .ticker-track { animation-play-state: paused; }
@keyframes tickerScroll { from { transform: translateX(0); } to { transform: translateX(-50%); } }
.ticker-item { display: inline-flex; align-items: center; gap: 8px; background: transparent; border: 0; color: var(--ji-text-secondary); font-size: 12.5px; cursor: pointer; white-space: nowrap; }
.ticker-item:hover { color: var(--ji-primary); }
.ticker-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--ji-primary); }
.ticker-item b { color: var(--ji-ink); }
.ticker-item em { font-style: normal; color: var(--ji-emerald); font-weight: 600; }

.unified-footer-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
}
.uf-metrics { display: flex; align-items: center; gap: 28px; flex-wrap: wrap; }
.uf-m { display: flex; align-items: baseline; gap: 8px; }
.uf-m strong { font-size: 22px; font-weight: 700; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.uf-m span { font-size: 12.5px; color: var(--ji-text-secondary); }
.uf-links { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.uf-action {
  padding: 8px 16px;
  border-radius: 999px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}
.uf-action.primary { background: var(--ji-ink); color: #fcfbf8; border-color: var(--ji-ink); }
.uf-action:hover { border-color: var(--ji-primary); color: var(--ji-primary); }
.uf-action.primary:hover { background: var(--ji-primary); color: #ffffff; }

.nearby-section { margin-top: -12px; margin-bottom: 42px; }
.nearby-card {
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.1);
  border-radius: 16px;
  overflow: hidden;
}
.ip-obsidian-bar {
  background: #141413;
  color: #faf9f5;
  padding: 20px 24px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
}
.iob-left { min-width: 0; }
.iob-badge {
  display: inline-flex; align-items: center; gap: 7px;
  font-size: 11px; font-weight: 600; letter-spacing: 0.06em; color: #f4b084;
  margin-bottom: 6px;
}
.iob-pulse {
  width: 7px; height: 7px; border-radius: 50%; background: #c96442;
  box-shadow: 0 0 0 4px rgba(201, 100, 66, 0.28);
}
.ip-obsidian-bar h2 { margin: 0 0 4px; font-size: 20px; font-weight: 700; color: #faf9f5; letter-spacing: -0.02em; }
.iob-sub { margin: 0; font-size: 12.5px; color: #b7b5ad; }
.iob-sub strong { color: #ffffff; }
.iob-note { color: #f4b084; }
.iob-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.iob-btn {
  display: inline-flex; align-items: center; gap: 5px;
  height: 32px; padding: 0 13px; border-radius: 8px;
  border: 1px solid rgba(255,255,255,0.2); background: rgba(255,255,255,0.08);
  color: #faf9f5; font-size: 12.5px; font-weight: 500; cursor: pointer;
}
.iob-btn:hover { background: rgba(255,255,255,0.16); }
.iob-btn.primary { background: #c96442; border-color: #c96442; color: #ffffff; font-weight: 600; }
.iob-btn.primary:hover { background: #b85334; }

.ip-telemetry-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  background: #faf9f5;
  border-bottom: 1px solid rgba(20, 20, 19, 0.08);
}
.itg-cell {
  padding: 13px 20px;
  border-right: 1px solid rgba(20, 20, 19, 0.07);
  min-width: 0;
}
.itg-cell:last-child { border-right: 0; }
.itg-cell span { display: block; font-size: 11px; color: var(--ji-text-tertiary); margin-bottom: 4px; }
.itg-cell strong { display: block; font-size: 13px; font-weight: 600; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.itg-cell em { font-style: normal; font-weight: 400; color: var(--ji-text-secondary); font-size: 11.5px; }
.itg-cell code { font-family: ui-monospace, SFMono-Regular, monospace; font-size: 14px; font-weight: 700; color: #c96442; }

.nearby-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; padding: 16px 20px; }
.nj-item {
  padding: 13px 14px; border-radius: 10px;
  background: #faf9f5; border: 1px solid rgba(20,20,19,0.06);
  cursor: pointer; min-width: 0; transition: border-color 0.14s ease, background-color 0.14s ease;
}
.nj-item:hover { border-color: rgba(201,100,66,0.45); background: #ffffff; }
.nj-top { display: flex; justify-content: space-between; align-items: center; gap: 6px; margin-bottom: 4px; }
.nj-comp { font-size: 12px; font-weight: 600; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.nj-sal { font-size: 11.5px; font-weight: 600; color: #c96442; white-space: nowrap; }
.nj-sal.muted { color: var(--ji-text-tertiary); font-weight: 500; }
.nj-title { font-size: 12.5px; color: var(--ji-text-secondary); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; line-height: 1.45; min-height: 36px; margin-bottom: 6px; }
.nj-meta { font-size: 11px; color: var(--ji-text-tertiary); }
.nearby-empty { font-size: 12.5px; color: var(--ji-text-secondary); padding: 18px 20px; }
.nb-city-picker { display: flex; flex-direction: column; gap: 10px; }
.nbcp-title { font-size: 12.5px; color: var(--ji-text-secondary); }
.nbcp-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
.nbcp-item { padding: 7px 0; border-radius: 7px; border: 1px solid rgba(20,20,19,0.12); background: #faf9f5; font-size: 12.5px; color: var(--ji-ink); cursor: pointer; }
.nbcp-item.active { background: #141413; color: #faf9f5; border-color: #141413; }
.nbcp-reset { border: 0; background: transparent; color: #c96442; font-size: 12px; font-weight: 500; cursor: pointer; text-align: left; padding: 2px 0; }
@media (max-width: 960px) { .ip-telemetry-grid, .nearby-grid { grid-template-columns: 1fr 1fr; } }

.section-block { margin-bottom: 54px; }
.eyebrow { color: var(--ji-primary); font-size: 10.5px; letter-spacing: 0.12em; font-weight: 700; display: block; }
.section-heading { display: flex; justify-content: space-between; align-items: flex-end; margin-bottom: 18px; gap: 14px; flex-wrap: wrap; }
.section-heading h2 { font-size: 24px; letter-spacing: -0.02em; margin: 6px 0 4px; color: var(--ji-ink); }
.section-heading p { margin: 0; color: var(--ji-text-secondary); font-size: 13.5px; }
.section-heading.compact { align-items: center; }
.text-link { color: var(--ji-primary); font-size: 13.5px; font-weight: 600; white-space: nowrap; }

.map-surface {
  background: transparent;
  border: 0;
  border-radius: 14px;
  padding: 0;
}

.job-tabs { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.job-tab {
  padding: 7px 14px;
  border-radius: 999px;
  border: 1px solid var(--ji-border);
  background: var(--ji-surface);
  color: var(--ji-text-secondary);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}
.job-tab.active { background: var(--ji-ink); color: #fcfbf8; border-color: var(--ji-ink); }

.job-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
.job-card {
  padding: 18px 20px;
  border-radius: 16px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
  transition: transform 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease;
}
.job-card:hover { transform: translateY(-2px); border-color: rgba(20, 20, 19, 0.2); box-shadow: 0 10px 24px -14px rgba(20, 20, 19, 0.14); }
.job-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.job-company-badge {
  font-size: 12px; font-weight: 600; padding: 2px 8px; border-radius: 5px;
  background: var(--ji-surface-soft); color: var(--ji-ink);
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 60%;
}
.job-salary { font-size: 13px; font-weight: 700; color: #c96442; white-space: nowrap; font-variant-numeric: tabular-nums; }
.job-title { font-size: 15px; font-weight: 700; color: var(--ji-ink); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; line-height: 1.45; min-height: 44px; }
.job-meta { display: flex; flex-wrap: wrap; gap: 6px; font-size: 11.5px; color: var(--ji-text-secondary); }
.job-meta span { padding: 2px 7px; border-radius: 5px; background: var(--ji-bg); }
.job-foot { margin-top: auto; padding-top: 10px; border-top: 1px solid var(--ji-border); display: flex; justify-content: space-between; align-items: center; font-size: 12px; }
.job-type { color: var(--ji-text-secondary); }
.job-detail-link { color: var(--ji-primary); font-weight: 600; }

/* ===== 升级版：重点招聘单位卡片 ===== */
.company-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 20px;
}
.company-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 18px 20px 15px;
  border-radius: 18px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  cursor: pointer;
  min-width: 0;
  transition: transform 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
}
.company-card:hover {
  transform: translateY(-2px);
  border-color: rgba(20, 20, 19, 0.2);
  box-shadow: 0 10px 24px -12px rgba(20, 20, 19, 0.12);
}
.cc-head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  min-width: 0;
}
.company-initial {
  width: 42px;
  height: 42px;
  border-radius: 11px;
  border: 1px solid transparent;
  font-size: 16px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.cc-title-wrap {
  flex: 1;
  min-width: 0;
}
.cc-name-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  margin-bottom: 3px;
}
.comp-name {
  font-size: 15px;
  font-weight: 700;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cc-type-tag {
  flex-shrink: 0;
  font-size: 10.5px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 5px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
}
.comp-meta {
  font-size: 12px;
  color: var(--ji-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.comp-count {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 7px;
  border-radius: 6px;
  background: rgba(15, 118, 110, 0.07);
  color: #0f766e;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.cc-live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #0f766e;
}
.cc-facts {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.cc-fact {
  font-size: 11px;
  font-weight: 500;
  padding: 2px 8px;
  border-radius: 6px;
  background: #faf9f5;
  border: 1px solid rgba(20, 20, 19, 0.06);
  color: var(--ji-text-secondary);
}
.cc-fact.accent {
  background: #fdf3ed;
  border-color: rgba(201, 100, 66, 0.18);
  color: #b85334;
  font-weight: 600;
}
.cc-roles {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-height: 66px;
}
.cc-role-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 7px 10px;
  border-radius: 8px;
  background: #faf9f5;
  border: 1px solid transparent;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.cc-role-row:hover {
  background: #ffffff;
  border-color: rgba(201, 100, 66, 0.35);
}
.cc-role-title {
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  min-width: 0;
}
.cc-role-row:hover .cc-role-title {
  color: #c96442;
}
.cc-role-meta {
  flex-shrink: 0;
  font-size: 11px;
  color: var(--ji-text-tertiary);
}
.cc-role-skeleton {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.cc-role-skeleton i {
  display: block;
  height: 30px;
  border-radius: 8px;
  background: linear-gradient(90deg, #f4f2ec 25%, #ece9e1 50%, #f4f2ec 75%);
  background-size: 200% 100%;
  animation: ccShimmer 1.4s ease infinite;
}
@keyframes ccShimmer {
  0% { background-position: 200% 0; }
  100% { background-position: -200% 0; }
}
.cc-desc {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--ji-text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.cc-foot {
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px solid rgba(20, 20, 19, 0.06);
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
}
.cc-foot-note {
  color: var(--ji-text-tertiary);
  font-size: 11.5px;
}
.cc-foot-cta {
  color: var(--ji-ink);
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  transition: color 0.14s ease;
}
.company-card:hover .cc-foot-cta {
  color: #c96442;
}

/* ===== 升级版：多源数据同步中心 ===== */
.sources-panel {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 18px;
  overflow: hidden;
}
.sp-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
  padding: 13px 20px;
  background: #faf9f5;
  border-bottom: 1px solid var(--ji-border);
}
.sp-head-left {
  display: flex;
  align-items: center;
  gap: 10px;
}
.sp-head-left strong {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.sp-live-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #0f766e;
  font-size: 11.5px;
  font-weight: 600;
}
.sp-live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #0f766e;
  box-shadow: 0 0 0 3px rgba(15, 118, 110, 0.18);
}
.sp-stats {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--ji-text-secondary);
}
.sp-stats b {
  color: var(--ji-ink);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.sp-sep {
  width: 1px;
  height: 11px;
  background: rgba(20, 20, 19, 0.14);
}
.sp-time {
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.sp-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
}
.sp-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 20px 22px;
  color: var(--ji-ink);
  transition: background-color 0.18s ease;
}
.sp-card:first-child {
  border-right: 1px solid var(--ji-border);
}
.sp-card:hover {
  background: #fcfbf8;
}
.sp-card-top {
  display: flex;
  align-items: flex-start;
  gap: 13px;
}
.sp-icon-box {
  width: 40px;
  height: 40px;
  border-radius: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.sp-icon-box svg {
  width: 20px;
  height: 20px;
}
.tone-emerald .sp-icon-box {
  background: #ecfdf5;
  color: #0f766e;
  border: 1px solid rgba(15, 118, 110, 0.16);
}
.tone-accent .sp-icon-box {
  background: #fdf3ed;
  color: #c96442;
  border: 1px solid rgba(201, 100, 66, 0.18);
}
.sp-card-heading {
  min-width: 0;
}
.sp-card-code-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.sp-code {
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.08em;
  color: var(--ji-text-tertiary);
}
.sp-tag {
  font-size: 10.5px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 5px;
}
.tone-emerald .sp-tag {
  background: #ecfdf5;
  color: #0f766e;
}
.tone-accent .sp-tag {
  background: #fdf3ed;
  color: #b85334;
}
.sp-card-heading h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--ji-ink);
}
.sp-desc {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--ji-text-secondary);
}
.sp-card-foot {
  margin-top: auto;
  padding-top: 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.sp-meta {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}
.sp-open-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 6px 13px;
  border-radius: 8px;
  background: #141413;
  color: #faf9f5;
  font-size: 12px;
  font-weight: 500;
  transition: background-color 0.16s ease;
}
.sp-card:hover .sp-open-btn {
  background: #c96442;
}
.sp-footnote {
  padding: 10px 20px;
  background: #faf9f5;
  border-top: 1px solid var(--ji-border);
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  line-height: 1.5;
}

.notice-modal-list { display: flex; flex-direction: column; gap: 12px; }
.nm-item { padding: 16px; border-radius: 16px; background: var(--ji-surface-soft); }
.nm-title { font-size: 15px; font-weight: 700; color: var(--ji-ink); margin-bottom: 6px; }
.nm-content { font-size: 13.5px; color: var(--ji-text-secondary); line-height: 1.65; }

@media (max-width: 1060px) {
  .company-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 980px) {
  .hero-grid, .job-grid, .sp-grid {
    grid-template-columns: 1fr;
  }
  .sp-card:first-child {
    border-right: 0;
    border-bottom: 1px solid var(--ji-border);
  }
}
@media (max-width: 680px) {
  .company-grid { grid-template-columns: 1fr; }
}
</style>
