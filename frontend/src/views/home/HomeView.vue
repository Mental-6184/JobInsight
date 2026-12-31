<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  Search,
  Bell,
  Refresh,
  MagicStick,
  ChatDotRound
} from '@element-plus/icons-vue'
import {
  getMapDistributionApi,
  getStatsDashboardApi,
  getStatsOverviewApi,
  type MapDistributionResponse
} from '@/api/stats'
import { searchJobsApi, listCompaniesApi, getPublicNoticesApi, getJobFiltersApi } from '@/api/job'
import { getMusicRankingApi } from '@/api/music'
import { subscribeNoticesUpdated } from '@/utils/visitor'
import { listCommunityPostsApi } from '@/api/community'
import { getWorkspaceDocApi, listCampusTalksApi, listInterviewsApi } from '@/api/content'
import { detectIpGeo, getManualCityOverride, setManualCityOverride, type IpGeoInfo } from '@/utils/ipGeo'
import { formatDateTime } from '@/utils/format'
import { loadInterviewPosts, type InterviewPost } from '@/utils/interviewStore'
import { loadCampusTalks, type CampusTalkEvent } from '@/utils/campusTalkStore'
import type {
  CommunityPostItem,
  CompanyVO,
  JobVO,
  MusicRankingItem,
  MusicRankingVO,
  StatsDashboardVO,
  StatsOverviewVO
} from '@/types/api'
import ChinaJobHeatmap from '@/components/ChinaJobHeatmap.vue'
import NoticeModal, { type NoticeItem } from '@/components/NoticeModal.vue'
import CompanyCard from '@/components/CompanyCard.vue'
import CompanyAiModal, { type CompanyLookupTarget } from '@/components/CompanyAiModal.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import OnboardingModal from '@/components/OnboardingModal.vue'

const router = useRouter()
const onboardingOpen = ref(false)
const keyword = ref('')
const loading = ref(true)
const mapLoading = ref(true)
const overview = ref<StatsOverviewVO | null>(null)
const dashboard = ref<StatsDashboardVO | null>(null)

// 顶部滚动条实时数据池
const salaryPool = ref<JobVO[]>([])
const freshPool = ref<JobVO[]>([])

const aiQuickPrompts: Array<{ label: string; agent: string; prompt: string }> = [
  {
    label: '简历匹配诊断',
    agent: 'RESUME_MATCH',
    prompt: '请结合我的简历与当前在招校招岗位，评估匹配度并推荐最适合投递的 5 个方向。'
  },
  {
    label: '筛高薪央国企',
    agent: 'JOB_SEARCH',
    prompt: '请从当前已核验在招库中，筛选薪资明确且口碑较好的央国企与研发类校招岗位。'
  },
  {
    label: '冲刺面试清单',
    agent: 'CAREER_PLAN',
    prompt: '请为我制定一份未来两周的校招投递与高频技术面试冲刺准备清单。'
  }
]

function launchAiQuick(item: { agent: string; prompt: string }) {
  router.push({
    path: '/ai',
    query: { agent: item.agent, autoSend: '1', prompt: item.prompt }
  })
}

// 地图下方：实时后端驱动岗位探索工作台
const explorerLoading = ref(false)
const explorerJobs = ref<JobVO[]>([])
const explorerTotal = ref(0)
const explorerPage = ref(1)
const activeJobTab = ref('ALL')
const explorerSort = ref<'verified_desc' | 'publish_desc' | 'salary_desc'>('verified_desc')

// 地图下方：三维实时校招脉搏矩阵
const rankMode = ref<'citySalary' | 'category'>('citySalary')
const livePosts = ref<CommunityPostItem[]>([])
const latestInterviews = ref<InterviewPost[]>(
  loadInterviewPosts()
    .filter((p) => (p.status || 'PUBLISHED') === 'PUBLISHED')
    .slice(0, 3)
)
const upcomingTalks = ref<CampusTalkEvent[]>(
  loadCampusTalks()
    .filter((t) => (t.status || 'PUBLISHED') === 'PUBLISHED')
    .slice(0, 3)
)

// 重点招聘单位（支持行业/性质实时切换）
const hotCompanies = ref<CompanyVO[]>([])
const activeCompFilter = ref('ALL')
const companyLoading = ref(false)
const companyJobsMap = ref<Record<number, JobVO[]>>({})
const companyJobsLoading = ref(false)
const aiModalOpen = ref(false)
const aiModalCompany = ref<CompanyLookupTarget | null>(null)

const hotCities = ref<string[]>([])
const notices = ref<NoticeItem[]>([])
const activeNoticeIdx = ref(0)
const noticeModalOpen = ref(false)
const musicRanking = ref<MusicRankingVO | null>(null)
const playingTrackId = ref<number | null>(null)
const isMusicPlaying = ref(false)

const musicTop3 = computed<MusicRankingItem[]>(() => {
  const list = musicRanking.value?.topTracks || []
  return list.slice(0, 3)
})

async function fetchMusicRanking() {
  try {
    musicRanking.value = await getMusicRankingApi(5)
  } catch {
    // 后端暂未更新时静默回退
  }
}

function handleMusicPlayFromCard(trackId?: number) {
  window.dispatchEvent(new CustomEvent('ji-music-play-track', { detail: { trackId } }))
}

function openMusicDock() {
  window.dispatchEvent(new CustomEvent('ji-music-play-track', { detail: { openPanel: true } }))
}

function handleMusicStateChange(e: Event) {
  const d = (e as CustomEvent<{ trackId?: number; isPlaying?: boolean }>).detail
  playingTrackId.value = d?.trackId ?? null
  isMusicPlaying.value = Boolean(d?.isPlaying)
}

function handleMusicPlayRecorded(e: Event) {
  const d = (e as CustomEvent<{ trackId?: number; playCount?: number }>).detail
  if (d?.trackId) {
    void fetchMusicRanking()
  }
}
const mapData = ref<MapDistributionResponse | null>(null)

// IP 定位与附近岗位优先推荐
const ipInfo = ref<IpGeoInfo | null>(null)
const ipLoading = ref(false)
const nearbyCity = ref(getManualCityOverride())
const fallbackCity = ref('')
const nearbyJobs = ref<JobVO[]>([])
const nearbyTotal = ref(0)
const cityPickerOpen = ref(false)

const effectiveNearbyCity = computed(() => nearbyCity.value || fallbackCity.value || ipInfo.value?.city || '北京')

let noticeTimer = 0
let unsubHomeNotices: (() => void) | undefined

async function refreshHomeNotices() {
  try {
    const fresh = await getPublicNoticesApi(true)
    notices.value = fresh || []
    activeNoticeIdx.value = 0
  } catch {
    // 静默忽略
  }
}

function handleHomeVisibility() {
  if (!document.hidden) {
    refreshHomeNotices()
  }
}

function hasExplicitSalary(job?: JobVO | null): boolean {
  const raw = (job?.salaryRaw || '').trim()
  return Boolean(raw && !raw.includes('面议') && !raw.includes('未知') && !raw.includes('待定'))
}

// 实时岗位探索台配置（点击直接请求后端真实筛选）
const jobTabs: Array<{ key: string; label: string; params: Record<string, unknown> }> = [
  { key: 'ALL', label: '全部精选', params: {} },
  { key: 'HIGH_SAL', label: '明确高薪 (12K+)', params: { salaryMin: 12000 } },
  { key: 'AUTUMN', label: '27届校招', params: { keyword: '秋招' } },
  { key: 'INTERN', label: '日常 / 暑期实习', params: { keyword: '实习' } },
  { key: 'SOE', label: '央国企', params: { companyType: '央国企' } },
  { key: 'BANK_INST', label: '银行 · 事业单位', params: { keyword: '银行' } },
  { key: 'TECH', label: 'AI · 研发技术', params: { keyword: '工程师' } }
]

async function fetchExplorerJobs(page = 1) {
  explorerLoading.value = true
  try {
    const tab = jobTabs.find((t) => t.key === activeJobTab.value) || jobTabs[0]
    const effectiveSort =
      activeJobTab.value === 'HIGH_SAL' && explorerSort.value === 'verified_desc'
        ? 'salary_desc'
        : explorerSort.value
    const res = await searchJobsApi({
      status: 'ACTIVE',
      page,
      size: 9,
      sortBy: effectiveSort,
      ...tab.params
    })
    explorerJobs.value = res.records || []
    explorerTotal.value = res.total || 0
    explorerPage.value = page
  } finally {
    explorerLoading.value = false
  }
}

function selectExplorerTab(key: string) {
  activeJobTab.value = key
  if (key === 'HIGH_SAL') {
    explorerSort.value = 'salary_desc'
  }
  fetchExplorerJobs(1)
}

function changeExplorerSort(sort: 'verified_desc' | 'publish_desc' | 'salary_desc') {
  explorerSort.value = sort
  fetchExplorerJobs(1)
}

function cycleExplorerPage() {
  const maxPage = Math.max(1, Math.min(12, Math.ceil(explorerTotal.value / 9)))
  const next = explorerPage.value >= maxPage ? 1 : explorerPage.value + 1
  fetchExplorerJobs(next)
}

function extractJobHighlights(job: JobVO): string[] {
  const tags: string[] = []
  if (job.referralCode) tags.push(`内推码 ${job.referralCode}`)
  if (job.highlights) {
    for (const raw of job.highlights.split(/[,，、;/|]+/)) {
      const clean = raw.trim()
      if (clean && clean.length <= 10 && !tags.includes(clean)) {
        tags.push(clean)
      }
      if (tags.length >= 3) break
    }
  }
  if (tags.length < 2 && job.majorReq && job.majorReq !== '专业不限') {
    const m = job.majorReq.split(/[,，、/]+/)[0]?.trim()
    if (m && m.length <= 10) tags.push(m)
  }
  if (tags.length < 2 && job.deadlineRaw && !job.deadlineRaw.includes('招满')) {
    tags.push(`截止 ${job.deadlineRaw.slice(0, 10)}`)
  }
  return tags.slice(0, 3)
}

function askAiAboutJob(job: JobVO) {
  const prompt = `请帮我分析「${job.companyName}」的「${job.title}」（城市：${job.city || '全国'}，薪资：${job.salaryRaw || '面议'}，学历要求：${job.educationReq || '本科'}），评估与我个人画像的匹配度并给出投递与面试准备建议。`
  router.push({
    path: '/ai',
    query: { agent: 'RESUME_MATCH', autoSend: '1', prompt }
  })
}

function shareJobToCommunity(job: JobVO) {
  router.push({
    path: '/community',
    query: {
      shareJob: '1',
      jobId: String(job.id),
      company: job.companyName,
      role: job.title,
      city: job.city || '全国',
      pkg: job.salaryRaw || '校招直投'
    }
  })
}

// 市场脉搏计算数据
const topSalaryCities = computed(() => {
  const rows = (dashboard.value?.citySalaryTop || [])
    .filter((r) => r.name && r.avgSalary && Number(r.avgSalary) > 0)
    .slice(0, 6)
  const max = Math.max(1, ...rows.map((r) => Number(r.avgSalary || 0)))
  return rows.map((r) => ({
    name: r.name,
    avgK: `¥${(Number(r.avgSalary) / 1000).toFixed(1)}K`,
    count: r.jobCount || r.parsedCount || 0,
    pct: Math.max(16, Math.round((Number(r.avgSalary) / max) * 100))
  }))
})

const topCategories = computed(() => {
  const rows = (dashboard.value?.categoryDistribution || [])
    .filter((r) => r.name && Number(r.value) > 0)
    .slice(0, 6)
  const max = Math.max(1, ...rows.map((r) => Number(r.value || 0)))
  return rows.map((r) => ({
    name: r.name,
    value: Number(r.value),
    pct: Math.max(14, Math.round((Number(r.value) / max) * 100))
  }))
})

const topSkills = computed(() => {
  return (dashboard.value?.skillWordCloud || [])
    .filter((s) => s.name && Number(s.value) > 0)
    .slice(0, 14)
})

// 重点招聘企业行业切换
const companyFilterTabs = [
  { key: 'ALL', label: '全部名企', keyword: '' },
  { key: 'SOE', label: '央国企 · 银行', keyword: '中国' },
  { key: 'TECH', label: '互联网 · 软件', keyword: '科技' },
  { key: 'SEMI', label: '电子 · 半导体', keyword: '电子' },
  { key: 'MFG', label: '智造 · 能源', keyword: '集团' }
]

async function selectCompanyTab(tabKey: string) {
  activeCompFilter.value = tabKey
  const hit = companyFilterTabs.find((t) => t.key === tabKey) || companyFilterTabs[0]
  companyLoading.value = true
  try {
    const res = await listCompaniesApi({
      page: 1,
      size: 6,
      keyword: hit.keyword || undefined
    })
    hotCompanies.value = res.records || []
    enrichCompanyJobs(hotCompanies.value)
  } finally {
    companyLoading.value = false
  }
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

const tickerJobs = computed(() => {
  const base = salaryPool.value.length >= 6 ? salaryPool.value.slice(0, 10) : freshPool.value.slice(0, 10)
  return base.length ? [...base, ...base] : []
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

const feishuLinks = [
  {
    label: '飞书校招全量主库 ↗',
    url: 'https://kcnrqqpruo3a.feishu.cn/base/Hmiibiihoav4SXs56Ufc6DkEnxq?from=from_copylink'
  },
  {
    label: '秋招与实习精选表 ↗',
    url: 'https://lcnupt5v0egz.feishu.cn/base/V24sbhVkCaJyhJs2zLWcQJNrnec?from=from_copylink'
  }
]

async function loadNearbyByCity(city: string) {
  if (!city) return 0
  try {
    const res = await searchJobsApi({ city, status: 'ACTIVE', page: 1, size: 4, sortBy: 'salary_desc' })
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

function fmtRelativeTime(iso?: string): string {
  if (!iso) return '近期'
  const t = new Date(iso.replace(' ', 'T')).getTime()
  if (!Number.isFinite(t)) return iso.slice(5, 10)
  const min = Math.floor(Math.max(0, Date.now() - t) / 60000)
  if (min < 1) return '刚刚'
  if (min < 60) return `${min}分钟前`
  const hr = Math.floor(min / 60)
  if (hr < 24) return `${hr}小时前`
  return iso.slice(5, 10)
}

onMounted(async () => {
  unsubHomeNotices = subscribeNoticesUpdated(() => refreshHomeNotices())
  document.addEventListener('visibilitychange', handleHomeVisibility)
  window.addEventListener('ji-music-state-changed', handleMusicStateChange)
  window.addEventListener('ji-music-play-recorded', handleMusicPlayRecorded)
  window.addEventListener('ji-music-updated', fetchMusicRanking)
  window.dispatchEvent(new Event('ji-music-query-state'))
  void fetchMusicRanking()
  noticeTimer = window.setInterval(() => {
    if (document.hidden || notices.value.length <= 1) return
    activeNoticeIdx.value = (activeNoticeIdx.value + 1) % notices.value.length
  }, 5000)

  refreshIpLocation(false)

  try {
    const [ov, dashRes, salRes, freshRes, compRes, filtersRes, noticeRes, commRes, ivRes, talkRes] = await Promise.all([
      getStatsOverviewApi(),
      getStatsDashboardApi().catch(() => null),
      searchJobsApi({ status: 'ACTIVE', salaryMin: 8000, sortBy: 'salary_desc', page: 1, size: 10 }).catch(() => null),
      searchJobsApi({ status: 'ACTIVE', sortBy: 'verified_desc', page: 1, size: 12 }),
      listCompaniesApi({ page: 1, size: 6 }),
      getJobFiltersApi(),
      getPublicNoticesApi(true),
      listCommunityPostsApi({ page: 1, size: 3 }).catch(() => null),
      listInterviewsApi().catch(() => null),
      listCampusTalksApi().catch(() => null)
    ])

    overview.value = ov
    dashboard.value = dashRes
    freshPool.value = freshRes.records || []
    salaryPool.value = (salRes?.records || []).filter(hasExplicitSalary)

    explorerJobs.value = (freshRes.records || []).slice(0, 9)
    explorerTotal.value = freshRes.total || 0

    hotCompanies.value = compRes.records || []
    hotCities.value = (filtersRes.cities || []).slice(0, 8)
    notices.value = noticeRes || []
    livePosts.value = commRes?.records || []
    if (ivRes && ivRes.length) {
      latestInterviews.value = ivRes.slice(0, 3).map((d) => ({
        id: String(d.id),
        companyName: d.companyName,
        role: d.role,
        round: d.round,
        result: d.result,
        difficulty: d.difficulty,
        questions: d.questions,
        advice: d.advice || '',
        createdAt: (d.createdAt || '').slice(0, 10),
        author: d.author || '匿名求职者',
        likes: d.likes || 0,
        status: d.status || 'PUBLISHED',
        isOfficial: d.isOfficial === 1
      }))
    }
    if (talkRes && talkRes.length) {
      upcomingTalks.value = talkRes.slice(0, 3).map((t) => ({
        id: String(t.id),
        title: t.title,
        organizer: t.organizer,
        date: t.eventDate,
        startTime: t.startTime,
        endTime: t.endTime,
        mode: t.mode,
        location: t.location,
        link: t.link,
        status: t.status || 'PUBLISHED',
        isOfficial: t.isOfficial === 1
      }))
    }
    enrichCompanyJobs(hotCompanies.value)

    // 检查是否需要展示新用户 30 秒引导向导
    if (!localStorage.getItem('ji_onboarding_done')) {
      getWorkspaceDocApi('ONBOARDING')
        .then((doc) => {
          if (doc?.contentJson) {
            localStorage.setItem('ji_onboarding_done', '1')
          } else {
            onboardingOpen.value = true
          }
        })
        .catch(() => {})
    }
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
  window.clearInterval(noticeTimer)
  unsubHomeNotices?.()
  document.removeEventListener('visibilitychange', handleHomeVisibility)
  window.removeEventListener('ji-music-state-changed', handleMusicStateChange)
  window.removeEventListener('ji-music-play-recorded', handleMusicPlayRecorded)
  window.removeEventListener('ji-music-updated', fetchMusicRanking)
})
</script>

<template>
  <div class="home-page">
    <!-- 一体化暖纸编辑风首屏画布（去除沉重纯黑大块，左右视觉质感高度统一） -->
    <section class="hero-canvas-band">
      <OnboardingModal v-model="onboardingOpen" />
      <div class="ji-container">
        <!-- 顶部公告条 -->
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

        <!-- 主体搜索 + 暖纸编辑感今日校招情报简报台 -->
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

            <div>
              <div class="search-shell">
                <el-icon class="search-icon"><Search /></el-icon>
                <input
                  v-model="keyword"
                  type="text"
                  class="search-input"
                  placeholder="搜索岗位名称、企业、城市或技术栈（支持 ⌘K 全局唤起）..."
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
          </div>

          <!-- 右侧：非对称编辑风核心工作台入口矩阵（炭黑 AI 锚点 + 双列暖纸能力卡） -->
          <div class="hero-command-grid">
            <div class="hcg-ai-card" @click="router.push('/ai')">
              <div class="hcg-ai-top">
                <span class="hcg-ai-kicker">
                  <i class="hcg-ai-dot" />
                  AI WORKSPACE · 4 AGENTS
                </span>
                <span class="hcg-ai-arrow">进入工作台 ↗</span>
              </div>

              <h2 class="hcg-ai-title">让 AI 读懂你的简历，精准锁定高匹配岗位</h2>
              <p class="hcg-ai-desc">
                直连全库 {{ (overview?.activeJobs ?? 0).toLocaleString() }} 条真实核验数据，防幻觉输出匹配诊断与官方直投通道。
              </p>

              <div class="hcg-ai-prompts">
                <button
                  v-for="item in aiQuickPrompts"
                  :key="item.label"
                  type="button"
                  class="hcg-prompt-btn"
                  @click.stop="launchAiQuick(item)"
                >
                  <span>{{ item.label }}</span>
                  <i>→</i>
                </button>
              </div>
            </div>

            <div class="hcg-sub-grid">
              <button type="button" class="hcg-sub-card" @click="router.push('/map')">
                <div class="hcg-sub-top">
                  <span>01 / GEO MAP</span>
                  <i>↗</i>
                </div>
                <strong class="hcg-sub-title">全国校招热力图</strong>
                <div class="hcg-sub-metric">
                  <b>{{ (overview?.totalCities ?? 0).toLocaleString() }}</b>
                  <span>座覆盖城市 · 省市平滑下钻</span>
                </div>
              </button>

              <div class="hcg-sub-card hcg-music-card">
                <div class="hcg-sub-top hcg-music-head" @click="openMusicDock">
                  <span>
                    02 / {{ musicRanking?.hasPlays ? 'MUSIC CHART' : 'DAILY PICK' }}
                    <em class="hcg-music-chip">{{ musicRanking?.hasPlays ? `热听 · ${musicRanking.totalPlays}次` : '今日推荐' }}</em>
                  </span>
                  <i title="展开完整歌单">↗</i>
                </div>
                <div v-if="musicTop3.length" class="hcg-music-list">
                  <button
                    v-for="(tk, idx) in musicTop3"
                    :key="tk.id"
                    type="button"
                    class="hcg-music-row"
                    :class="{ playing: playingTrackId === tk.id && isMusicPlaying }"
                    :title="`点击${playingTrackId === tk.id && isMusicPlaying ? '暂停' : '播放'}《${tk.title}》- ${tk.artist}`"
                    @click="handleMusicPlayFromCard(tk.id)"
                  >
                    <span v-if="playingTrackId === tk.id && isMusicPlaying" class="hcg-eq" aria-hidden="true">
                      <i /><i /><i />
                    </span>
                    <span v-else class="hcg-rank" :class="{ top: idx === 0 }">0{{ idx + 1 }}</span>
                    <strong class="hcg-song">{{ tk.title }}</strong>
                    <span class="hcg-artist">{{ tk.artist }}</span>
                    <em class="hcg-plays">
                      <template v-if="tk.playCount > 0">{{ tk.playCount }}次</template>
                      <template v-else-if="musicRanking?.dailyPick?.id === tk.id">今日荐</template>
                      <template v-else>试听</template>
                    </em>
                  </button>
                </div>
                <button v-else type="button" class="hcg-music-empty" @click="openMusicDock">
                  点击展开伴学音乐播放器 →
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- 内嵌高薪/最新滚动资讯条 -->
        <div v-if="tickerJobs.length" class="ticker-inline">
          <div class="ticker-track">
            <button
              v-for="(job, idx) in tickerJobs"
              :key="`${job.id}-${idx}`"
              type="button"
              class="ticker-item"
              @click="router.push(`/jobs/${job.id}`)"
            >
              <span class="ticker-dot" />
              <b>{{ job.companyName }}</b>
              <span>{{ job.title.slice(0, 18) }}</span>
              <span>· {{ job.city || '全国' }}</span>
              <em>{{ hasExplicitSalary(job) ? job.salaryRaw : (job.recruitBatch || '官方直投') }}</em>
            </button>
          </div>
        </div>

        <!-- 4 列建筑级细线 KPI 指标矩阵带 -->
        <div class="unified-footer-bar">
          <div class="uf-metrics">
            <div class="uf-m">
              <strong>{{ overview ? overview.totalJobs.toLocaleString() : '—' }}</strong>
              <span>累计核验岗位</span>
            </div>
            <div class="uf-m">
              <strong>{{ overview ? overview.activeJobs.toLocaleString() : '—' }}</strong>
              <span>当前在招机会</span>
            </div>
            <div class="uf-m">
              <strong>{{ overview ? overview.totalCompanies.toLocaleString() : '—' }}</strong>
              <span>覆盖招聘单位</span>
            </div>
            <div class="uf-m">
              <strong>{{ overview ? overview.totalCities.toLocaleString() : '—' }}</strong>
              <span>覆盖城市数量</span>
            </div>
          </div>

          <div class="uf-links">
            <button type="button" class="uf-action primary" @click="router.push('/ai')">AI 校招 Agent →</button>
            <button type="button" class="uf-action" @click="router.push('/analysis')">就业趋势看板 →</button>
            <button type="button" class="uf-action" @click="router.push('/community')">职析社区广场 →</button>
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
            <h2>{{ effectiveNearbyCity }} · 同城高价值在招机会</h2>
            <p class="iob-sub">
              共匹配 <strong>{{ nearbyTotal.toLocaleString() }}</strong> 个当前在招岗位，已优先按明确薪酬排序展示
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
              <span class="nj-sal" :class="{ muted: !hasExplicitSalary(nj) }">
                {{ hasExplicitSalary(nj) ? nj.salaryRaw : (nj.companyType || '校招直投') }}
              </span>
            </div>
            <div class="nj-title">{{ nj.title }}</div>
            <div class="nj-meta">{{ nj.city || effectiveNearbyCity }} · {{ nj.educationReq || '本科' }} · {{ nj.recruitBatch || '校招' }}</div>
          </article>
        </div>
        <div v-else class="nearby-empty">当前定位城市暂无直接匹配岗位，可点击右上角「切换城市」查看周边热点城市。</div>
      </div>
    </section>

    <!-- 全国省份岗位热力与下钻地图 -->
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
          height="580px"
          @select-city="(c) => goCity(c)"
        />
      </div>
    </section>

    <!-- 模块 1（地图下方活数据升级）：实时校招岗位探索工作台（后端实时检索 + 排序切换 + 换一批翻页 + 一键 AI 诊断） -->
    <section class="ji-container section-block">
      <div class="explorer-head">
        <div>
          <span class="eyebrow">LIVE CAMPUS JOB EXPLORER</span>
          <h2>实时校招岗位探索工作台</h2>
          <p>直连全库 {{ explorerTotal.toLocaleString() }} 条匹配记录，支持按批次/性质/明确高薪动态检索与一键 AI 契合度诊断。</p>
        </div>
        <div class="explorer-actions">
          <div class="sort-switch">
            <button
              type="button"
              :class="{ active: explorerSort === 'verified_desc' }"
              @click="changeExplorerSort('verified_desc')"
            >
              最新核验
            </button>
            <button
              type="button"
              :class="{ active: explorerSort === 'salary_desc' }"
              @click="changeExplorerSort('salary_desc')"
            >
              薪资优先
            </button>
            <button
              type="button"
              :class="{ active: explorerSort === 'publish_desc' }"
              @click="changeExplorerSort('publish_desc')"
            >
              最新发布
            </button>
          </div>
          <button type="button" class="cycle-btn" :disabled="explorerLoading" @click="cycleExplorerPage">
            <el-icon><Refresh /></el-icon>
            <span>换一批 ({{ explorerPage }})</span>
          </button>
          <router-link to="/jobs" class="text-link">全库筛选 <span>→</span></router-link>
        </div>
      </div>

      <div class="job-tabs-bar">
        <div class="job-tabs">
          <button
            v-for="tab in jobTabs"
            :key="tab.key"
            type="button"
            class="job-tab"
            :class="{ active: activeJobTab === tab.key }"
            @click="selectExplorerTab(tab.key)"
          >
            {{ tab.label }}
          </button>
        </div>
        <span class="explorer-count-hint">当前分类共 <b>{{ explorerTotal.toLocaleString() }}</b> 岗</span>
      </div>

      <el-skeleton v-if="loading || explorerLoading" :rows="5" animated />
      <el-empty v-else-if="explorerJobs.length === 0" description="该分类暂无匹配岗位，可切换其他维度查看" />
      <div v-else class="job-grid">
        <article
          v-for="job in explorerJobs"
          :key="job.id"
          class="job-card"
          @click="router.push(`/jobs/${job.id}`)"
        >
          <div class="jc-head">
            <div class="jc-comp-wrap">
              <span class="jc-mono">{{ (job.companyName || '企').slice(0, 1) }}</span>
              <div class="jc-comp-meta">
                <strong class="jc-comp">{{ job.companyName }}</strong>
                <small>{{ job.companyType || job.industry || '校招单位' }} · {{ job.city || '全国' }}</small>
              </div>
            </div>
            <span class="job-salary" :class="{ subtle: !hasExplicitSalary(job) }">
              {{ hasExplicitSalary(job) ? job.salaryRaw : (job.recruitType || '官方直投') }}
            </span>
          </div>

          <h3 class="job-title">{{ job.title }}</h3>

          <div class="job-meta">
            <span>{{ job.recruitBatch || '27届校招' }}</span>
            <span>{{ job.educationReq || '本科' }}</span>
            <span v-for="hl in extractJobHighlights(job).slice(0, 2)" :key="hl" class="hl-chip">{{ hl }}</span>
          </div>

          <div class="job-foot">
            <div class="jf-quick-btns">
              <button type="button" class="jf-mini-btn" title="用 AI 评估此岗位与我的匹配度" @click.stop="askAiAboutJob(job)">
                <el-icon><MagicStick /></el-icon>
                <span>AI 诊断</span>
              </button>
              <button type="button" class="jf-mini-btn" title="转发到社区广场讨论或求内推" @click.stop="shareJobToCommunity(job)">
                <el-icon><ChatDotRound /></el-icon>
                <span>讨论</span>
              </button>
            </div>
            <span class="job-detail-link">详情 ↗</span>
          </div>
        </article>
      </div>
    </section>

    <!-- 模块 2（新增）：三维实时校招市场脉搏矩阵（薪酬赛道榜 · 技术栈与日程 · 社区晒单与面经真题） -->
    <section class="ji-container section-block">
      <div class="section-heading">
        <div>
          <span class="eyebrow">REAL-TIME MARKET &amp; COMMUNITY PULSE</span>
          <h2>校招市场风向与社区实时情报</h2>
          <p>实时聚合城市平均薪酬、热门技术栈需求、近期宣讲节点与同学最新面经/晒单动态。</p>
        </div>
        <router-link to="/analysis" class="text-link">完整就业分析看板 <span>→</span></router-link>
      </div>

      <div class="pulse-bento">
        <!-- 左栏：高薪城市 & 热门赛道实时榜 -->
        <div class="pb-card">
          <div class="pbc-head">
            <div class="pbc-switch">
              <button
                type="button"
                :class="{ active: rankMode === 'citySalary' }"
                @click="rankMode = 'citySalary'"
              >
                城市均薪榜
              </button>
              <button
                type="button"
                :class="{ active: rankMode === 'category' }"
                @click="rankMode = 'category'"
              >
                热门岗位方向
              </button>
            </div>
            <router-link to="/offers" class="pbc-more">算税后 ↗</router-link>
          </div>

          <div v-if="rankMode === 'citySalary'" class="pbc-rank-list">
            <button
              v-for="(row, idx) in topSalaryCities"
              :key="row.name"
              type="button"
              class="pbc-rank-row"
              @click="goCity(row.name)"
            >
              <span class="pbr-idx">{{ String(idx + 1).padStart(2, '0') }}</span>
              <span class="pbr-name">{{ row.name }}</span>
              <span class="pbr-bar"><i :style="{ width: `${row.pct}%` }" /></span>
              <strong class="pbr-val accent">{{ row.avgK }}/月</strong>
            </button>
            <div v-if="!topSalaryCities.length" class="pbc-empty">正在聚合城市薪酬样本…</div>
          </div>

          <div v-else class="pbc-rank-list">
            <button
              v-for="(cat, idx) in topCategories"
              :key="cat.name"
              type="button"
              class="pbc-rank-row"
              @click="router.push({ path: '/jobs', query: { category: cat.name } })"
            >
              <span class="pbr-idx">{{ String(idx + 1).padStart(2, '0') }}</span>
              <span class="pbr-name">{{ cat.name }}</span>
              <span class="pbr-bar"><i class="ink" :style="{ width: `${cat.pct}%` }" /></span>
              <strong class="pbr-val">{{ cat.value }} 岗</strong>
            </button>
          </div>

          <div class="pbc-foot">
            <span>点击任意城市或赛道直接进入对应岗位池</span>
          </div>
        </div>

        <!-- 中栏：高频考察技术栈 + 近期宣讲双选日程 -->
        <div class="pb-card">
          <div class="pbc-head">
            <h3>高频考察技术栈 &amp; 校招日程</h3>
            <router-link to="/calendar" class="pbc-more">校招日历 ↗</router-link>
          </div>

          <div class="pbc-skills-cloud">
            <button
              v-for="sk in topSkills"
              :key="sk.name"
              type="button"
              class="skill-pill"
              @click="router.push({ path: '/jobs', query: { skill: sk.name } })"
            >
              <span>{{ sk.name }}</span>
              <em>{{ sk.value }}</em>
            </button>
            <div v-if="!topSkills.length" class="pbc-empty">正在提取全库 JD 技能图谱…</div>
          </div>

          <div class="pbc-divider" />

          <div class="pbc-subhead">
            <span>近期官方宣讲与双选会</span>
            <router-link to="/calendar">导出 .ics →</router-link>
          </div>
          <div class="pbc-talks">
            <button
              v-for="tk in upcomingTalks"
              :key="tk.id"
              type="button"
              class="talk-mini-row"
              @click="router.push('/calendar')"
            >
              <span class="tmr-date">{{ tk.date.slice(5) }}</span>
              <div class="tmr-main">
                <strong>{{ tk.title }}</strong>
                <small>{{ tk.mode }} · {{ tk.startTime }} · {{ tk.location }}</small>
              </div>
            </button>
          </div>
        </div>

        <!-- 右栏：社区实时晒单与最新面经真题 -->
        <div class="pb-card">
          <div class="pbc-head">
            <h3>社区动态 &amp; 最新面经真题</h3>
            <router-link to="/community" class="pbc-more">去广场 ↗</router-link>
          </div>

          <div v-if="livePosts.length" class="pbc-comm-list">
            <button
              v-for="p in livePosts"
              :key="p.id"
              type="button"
              class="comm-mini-row"
              @click="router.push('/community')"
            >
              <UserAvatar :avatar="p.author?.avatar" :name="p.author?.nickname || 'U'" :size="28" />
              <div class="cmr-body">
                <div class="cmr-top">
                  <strong>{{ p.author?.nickname || '同学' }}</strong>
                  <span class="cmr-tag"># {{ p.topic }}</span>
                  <small>{{ fmtRelativeTime(p.createdAt) }}</small>
                </div>
                <p>{{ p.title || p.content }}</p>
              </div>
            </button>
          </div>

          <div v-if="livePosts.length && latestInterviews.length" class="pbc-divider" />

          <div class="pbc-subhead">
            <span>最新核验笔面试真题</span>
            <router-link to="/interviews">真题库 →</router-link>
          </div>
          <div class="pbc-iv-list">
            <button
              v-for="iv in latestInterviews.slice(0, livePosts.length ? 2 : 3)"
              :key="iv.id"
              type="button"
              class="iv-mini-row"
              @click="router.push('/interviews')"
            >
              <div class="imr-top">
                <span class="imr-round">{{ iv.round }}</span>
                <strong>{{ iv.companyName }} · {{ iv.role }}</strong>
                <small>{{ iv.difficulty }}</small>
              </div>
              <p>{{ iv.questions }}</p>
            </button>
          </div>
        </div>
      </div>
    </section>

    <!-- 模块 3：重点招聘单位矩阵（支持行业实时切换）+ 极简单行实时数据溯源条 -->
    <section class="ji-container section-block employers-section">
      <div class="explorer-head">
        <div>
          <span class="eyebrow">FEATURED EMPLOYERS</span>
          <h2>重点招聘单位矩阵</h2>
        </div>
        <div class="comp-filter-row">
          <div class="job-tabs">
            <button
              v-for="ct in companyFilterTabs"
              :key="ct.key"
              type="button"
              class="job-tab"
              :class="{ active: activeCompFilter === ct.key }"
              @click="selectCompanyTab(ct.key)"
            >
              {{ ct.label }}
            </button>
          </div>
          <router-link to="/companies" class="text-link">全部企业名录 <span>→</span></router-link>
        </div>
      </div>

      <el-skeleton v-if="companyLoading" :rows="4" animated />
      <div v-else class="company-grid">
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

      <!-- 建筑风单层数据溯源坞（无绿点，收紧与页脚间距） -->
      <div class="provenance-bar">
        <div class="pb-identity">
          <span class="pb-eyebrow">DATA PROVENANCE</span>
          <strong>多源校招数据同步</strong>
          <small>每日 03:00 自动增量采集 · 飞书与官方网申双源核验</small>
        </div>

        <span class="pb-divider" aria-hidden="true" />

        <div class="pb-stats">
          <div class="pb-stat">
            <strong>{{ overview ? overview.activeJobs.toLocaleString() : '—' }}</strong>
            <span>在招岗位</span>
          </div>
          <div class="pb-stat">
            <strong>{{ overview ? overview.totalCompanies.toLocaleString() : '—' }}</strong>
            <span>覆盖单位</span>
          </div>
          <div class="pb-stat">
            <strong class="pb-time">{{ overview ? formatDateTime(overview.dataUpdatedAt) : '—' }}</strong>
            <span>最近更新</span>
          </div>
        </div>

        <div class="pb-right">
          <div class="pb-actions">
            <a
              v-for="(fl, idx) in feishuLinks"
              :key="fl.url"
              :href="fl.url"
              target="_blank"
              rel="noopener noreferrer"
              class="pb-src-btn"
              :class="{ primary: idx === 0 }"
            >
              {{ fl.label }}
            </a>
          </div>
          <nav class="pb-quick-nav" aria-label="快捷入口">
            <router-link to="/screen">态势大屏</router-link>
            <router-link to="/calendar">截止日历</router-link>
            <router-link to="/interviews">面经情报</router-link>
            <router-link to="/resume">简历工坊</router-link>
          </nav>
        </div>
      </div>
    </section>

    <NoticeModal v-model="noticeModalOpen" :notices="notices" />
    <CompanyAiModal v-model="aiModalOpen" :company="aiModalCompany" />
  </div>
</template>

<style scoped>
.home-page {
  padding-bottom: 28px;
}

/* 克制暖纸上部画布 */
.hero-canvas-band {
  background:
    radial-gradient(50% 80% at 8% 20%, rgba(201, 100, 66, 0.05) 0%, rgba(250, 249, 245, 0) 70%),
    #faf9f5;
  border-bottom: 1px solid var(--ji-border);
  padding: 22px 0 36px;
  margin-bottom: 48px;
}
.notice-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 11px 16px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  margin-bottom: 24px;
  cursor: pointer;
  transition: background-color 0.16s ease, border-color 0.16s ease;
}
.notice-strip:hover {
  background: var(--ji-surface-soft);
  border-color: var(--ji-border-strong);
}
.notice-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 9px;
  border-radius: 4px;
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}
.notice-text {
  flex: 1;
  min-width: 0;
  font-size: 13.5px;
  color: var(--ji-text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.notice-text strong {
  color: var(--ji-ink);
  font-weight: 600;
}
.notice-sep { margin: 0 8px; color: #a8a29e; }
.notice-more { font-size: 13px; font-weight: 600; color: var(--ji-accent-dark); white-space: nowrap; }

.hero-grid {
  display: grid;
  grid-template-columns: 1.04fr 0.96fr;
  gap: 36px;
  align-items: stretch;
  margin-bottom: 28px;
}
.hero-copy,
.hero-command-grid {
  min-width: 0;
}
.hero-copy {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 24px;
}
.hero-lead-panel {
  padding: 6px 0 0;
}
.hero-eyebrow-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.hero-eyebrow {
  color: var(--ji-accent-dark);
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.14em;
}
.hero-eyebrow-meta {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
}
.hero-title {
  margin: 0 0 18px;
  font-family: var(--ji-font-serif);
  font-size: clamp(38px, 4.3vw, 54px);
  line-height: 1.12;
  letter-spacing: -0.03em;
  font-weight: 500;
  color: var(--ji-ink);
}
.hero-title-grad {
  color: var(--ji-accent);
}
.hero-desc {
  margin: 0;
  max-width: 590px;
  font-size: 15.5px;
  line-height: 1.75;
  color: var(--ji-text-secondary);
}
.search-shell {
  max-width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 6px 6px 18px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.16);
  margin-bottom: 16px;
  transition: border-color 0.16s ease;
}
.search-shell:focus-within {
  border-color: var(--ji-ink);
}
.search-icon { color: var(--ji-text-secondary); font-size: 17px; }
.search-input { flex: 1; min-width: 0; border: 0; outline: none; font-size: 15px; color: var(--ji-ink); background: transparent; }
.search-btn {
  height: 40px;
  padding: 0 22px;
  border-radius: 6px;
  border: 0;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 0.15s ease;
}
.search-btn:hover { background: var(--ji-accent); }

.hot-cities { display: flex; align-items: center; flex-wrap: wrap; gap: 7px; }
.hot-label { font-size: 13px; color: var(--ji-text-tertiary); margin-right: 4px; }
.city-pill {
  padding: 5px 11px;
  border-radius: 5px;
  border: 1px solid var(--ji-border);
  background: #ffffff;
  color: var(--ji-text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;
}
.city-pill:hover { background: var(--ji-ink); border-color: var(--ji-ink); color: #faf9f5; }

/* 非对称编辑风核心工作台入口矩阵 */
.hero-command-grid {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.hcg-ai-card {
  position: relative;
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 24px 26px 22px;
  border-radius: 12px;
  background: #141413;
  color: #faf9f5;
  border: 1px solid #141413;
  cursor: pointer;
  overflow: hidden;
  transition: border-color 0.18s ease, transform 0.18s ease;
}
.hcg-ai-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 1px;
  background: linear-gradient(90deg, rgba(201, 100, 66, 0.8), rgba(250, 249, 245, 0.08) 65%, transparent);
}
.hcg-ai-card:hover {
  border-color: #2f2e2b;
}
.hcg-ai-card:hover .hcg-ai-arrow {
  color: #e69d7a;
}

.hcg-ai-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.hcg-ai-kicker {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.09em;
  color: #a8a69e;
}
.hcg-ai-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #c96442;
  box-shadow: 0 0 0 3px rgba(201, 100, 66, 0.25);
}
.hcg-ai-arrow {
  font-size: 12.5px;
  font-weight: 500;
  color: #d6d4cd;
  transition: color 0.15s ease;
}

.hcg-ai-title {
  margin: 0 0 8px;
  font-family: var(--ji-font-serif);
  font-size: 24px;
  line-height: 1.28;
  font-weight: 500;
  letter-spacing: -0.02em;
  color: #faf9f5;
}
.hcg-ai-desc {
  margin: 0 0 20px;
  font-size: 13.5px;
  line-height: 1.65;
  color: #a3a199;
}

.hcg-ai-prompts {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.hcg-prompt-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 12px;
  border-radius: 6px;
  border: 1px solid rgba(250, 249, 245, 0.15);
  background: rgba(250, 249, 245, 0.05);
  color: #e6e4dc;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}
.hcg-prompt-btn i {
  font-style: normal;
  color: #c96442;
  transition: transform 0.15s ease;
}
.hcg-prompt-btn:hover {
  background: rgba(201, 100, 66, 0.16);
  border-color: rgba(201, 100, 66, 0.55);
  color: #faf9f5;
}
.hcg-prompt-btn:hover i {
  transform: translateX(2px);
}

.hcg-sub-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}
.hcg-sub-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  text-align: left;
  padding: 18px 20px;
  border-radius: 12px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  cursor: pointer;
  transition: border-color 0.16s ease, background-color 0.16s ease;
}
.hcg-sub-card:hover {
  border-color: var(--ji-ink);
  background: #fcfbf8;
}
.hcg-sub-card:hover .hcg-sub-top i {
  color: var(--ji-accent);
  transform: translate(2px, -2px);
}
.hcg-music-card {
  cursor: default;
  padding: 13px 16px;
  gap: 6px;
}
.hcg-music-card:hover {
  background: #ffffff;
  border-color: var(--ji-border-strong);
}
.hcg-music-head {
  margin-bottom: 2px;
  cursor: pointer;
}
.hcg-music-head span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.hcg-music-chip {
  font-style: normal;
  font-family: var(--ji-font-sans);
  font-size: 10.5px;
  font-weight: 600;
  letter-spacing: 0;
  padding: 1px 6px;
  border-radius: 4px;
  background: #fbf2ec;
  color: #b85334;
}
.hcg-music-list {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.hcg-music-row {
  width: 100%;
  display: grid;
  grid-template-columns: 18px minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 7px;
  height: 24px;
  padding: 0 6px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  cursor: pointer;
  text-align: left;
  transition: background-color 0.14s ease;
}
.hcg-music-row:hover {
  background: #f5f2ea;
}
.hcg-music-row.playing {
  background: #fbf2ec;
}
.hcg-rank {
  font-family: var(--ji-font-mono);
  font-size: 10.5px;
  font-weight: 700;
  color: var(--ji-text-tertiary);
}
.hcg-rank.top {
  color: var(--ji-accent);
}
.hcg-song {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hcg-music-row:hover .hcg-song,
.hcg-music-row.playing .hcg-song {
  color: var(--ji-accent);
}
.hcg-artist {
  font-size: 11px;
  color: var(--ji-text-tertiary);
  max-width: 72px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.hcg-plays {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 10.5px;
  font-weight: 600;
  color: var(--ji-text-secondary);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.hcg-music-row.playing .hcg-plays {
  color: var(--ji-accent);
}
.hcg-eq {
  display: inline-flex;
  align-items: flex-end;
  justify-content: center;
  gap: 2px;
  height: 11px;
  width: 16px;
}
.hcg-eq i {
  display: block;
  width: 2.5px;
  border-radius: 1px;
  background: var(--ji-accent);
  animation: ji-eq-bounce 0.8s ease-in-out infinite alternate;
}
.hcg-eq i:nth-child(2) { animation-delay: 0.2s; }
.hcg-eq i:nth-child(3) { animation-delay: 0.4s; }
@keyframes ji-eq-bounce {
  from { height: 3px; }
  to { height: 11px; }
}
.hcg-music-empty {
  width: 100%;
  border: 0;
  background: transparent;
  padding: 16px 0;
  text-align: left;
  font-size: 13px;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
@media (prefers-reduced-motion: reduce) {
  .hcg-eq i { animation: none; height: 8px; }
}
.hcg-sub-top {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  letter-spacing: 0.08em;
  color: var(--ji-text-tertiary);
  margin-bottom: 12px;
}
.hcg-sub-top i {
  font-style: normal;
  font-size: 14px;
  color: var(--ji-text-secondary);
  transition: transform 0.15s ease, color 0.15s ease;
}
.hcg-sub-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--ji-ink);
  margin-bottom: 10px;
}
.hcg-sub-metric {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}
.hcg-sub-metric b {
  font-family: var(--ji-font-mono);
  font-size: 24px;
  line-height: 1;
  font-weight: 600;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}
.hcg-sub-metric span {
  font-size: 12px;
  color: var(--ji-text-tertiary);
}

.ticker-inline {
  overflow: hidden;
  border-top: 1px solid var(--ji-border);
  border-bottom: 1px solid var(--ji-border);
  padding: 12px 0;
  margin-bottom: 24px;
}
.ticker-track { display: flex; gap: 32px; width: max-content; animation: tickerScroll 44s linear infinite; }
.ticker-inline:hover .ticker-track { animation-play-state: paused; }
@keyframes tickerScroll { from { transform: translateX(0); } to { transform: translateX(-50%); } }
.ticker-item { display: inline-flex; align-items: center; gap: 8px; background: transparent; border: 0; color: var(--ji-text-secondary); font-size: 13px; cursor: pointer; white-space: nowrap; }
.ticker-item:hover { color: var(--ji-accent); }
.ticker-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--ji-accent); }
.ticker-item b { color: var(--ji-ink); }
.ticker-item em { font-style: normal; color: var(--ji-accent-dark); font-family: var(--ji-font-mono); font-weight: 600; }

/* 4 列建筑级细线 KPI 指标矩阵带 */
.unified-footer-bar {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.uf-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  background: #ffffff;
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  overflow: hidden;
}
.uf-m {
  padding: 20px 24px;
  border-right: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column-reverse;
  gap: 6px;
}
.uf-m:last-child { border-right: 0; }
.uf-m strong {
  font-size: 36px;
  font-weight: 600;
  letter-spacing: -0.03em;
  line-height: 1.05;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}
.uf-m span {
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
}
.uf-links { display: flex; align-items: center; justify-content: flex-end; gap: 10px; flex-wrap: wrap; }
.uf-action {
  height: 36px;
  padding: 0 16px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  color: var(--ji-ink);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;
}
.uf-action.primary { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }
.uf-action:hover { border-color: var(--ji-ink); background: var(--ji-surface-soft); }
.uf-action.primary:hover { background: var(--ji-accent); border-color: var(--ji-accent); color: #ffffff; }

.nearby-section { margin-top: -16px; margin-bottom: 56px; }
.nearby-card {
  background: #ffffff;
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  overflow: hidden;
}
.ip-obsidian-bar {
  background: #141413;
  color: #faf9f5;
  padding: 22px 26px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
}
.iob-left { min-width: 0; }
.iob-badge {
  display: inline-flex; align-items: center; gap: 8px;
  font-family: var(--ji-font-mono);
  font-size: 12px; font-weight: 600; letter-spacing: 0.08em; color: #f4b084;
  margin-bottom: 6px;
}
.iob-pulse {
  width: 7px; height: 7px; border-radius: 50%; background: #c96442;
  box-shadow: 0 0 0 4px rgba(201, 100, 66, 0.28);
}
.ip-obsidian-bar h2 {
  margin: 0 0 5px;
  font-family: var(--ji-font-serif);
  font-size: 24px;
  font-weight: 500;
  color: #faf9f5;
  letter-spacing: -0.02em;
}
.iob-sub { margin: 0; font-size: 13.5px; color: #c2bfb6; }
.iob-sub strong { color: #ffffff; }
.iob-note { color: #f4b084; }
.iob-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.iob-btn {
  display: inline-flex; align-items: center; gap: 6px;
  height: 36px; padding: 0 14px; border-radius: 6px;
  border: 1px solid rgba(255,255,255,0.2); background: rgba(255,255,255,0.06);
  color: #faf9f5; font-size: 13px; font-weight: 500; cursor: pointer;
}
.iob-btn:hover { background: rgba(255,255,255,0.14); }
.iob-btn.primary { background: #c96442; border-color: #c96442; color: #ffffff; font-weight: 600; }
.iob-btn.primary:hover { background: #b85334; }

.ip-telemetry-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  background: #faf9f5;
  border-bottom: 1px solid var(--ji-border);
}
.itg-cell {
  padding: 15px 24px;
  border-right: 1px solid var(--ji-border);
  min-width: 0;
}
.itg-cell:last-child { border-right: 0; }
.itg-cell span { display: block; font-size: 12px; color: var(--ji-text-tertiary); margin-bottom: 4px; }
.itg-cell strong { display: block; font-size: 14px; font-weight: 600; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.itg-cell em { font-style: normal; font-weight: 400; color: var(--ji-text-secondary); font-size: 12.5px; }
.itg-cell code { font-family: var(--ji-font-mono); font-size: 15.5px; font-weight: 700; color: var(--ji-accent); }

.nearby-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; padding: 20px 24px; }
.nj-item {
  padding: 16px 18px; border-radius: 8px;
  background: #faf9f5; border: 1px solid var(--ji-border);
  cursor: pointer; min-width: 0; transition: border-color 0.14s ease, background-color 0.14s ease;
}
.nj-item:hover { border-color: var(--ji-accent); background: #ffffff; }
.nj-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: 6px; }
.nj-comp { font-size: 13.5px; font-weight: 600; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.nj-sal { font-family: var(--ji-font-mono); font-size: 13.5px; font-weight: 700; color: var(--ji-accent); white-space: nowrap; }
.nj-sal.muted { font-family: var(--ji-font-sans); font-size: 12px; color: var(--ji-text-secondary); font-weight: 500; }
.nj-title { font-size: 14px; color: var(--ji-text-secondary); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; line-height: 1.5; min-height: 42px; margin-bottom: 8px; }
.nj-meta { font-size: 12px; color: var(--ji-text-tertiary); }
.nearby-empty { font-size: 13.5px; color: var(--ji-text-secondary); padding: 20px 24px; }
.nb-city-picker { display: flex; flex-direction: column; gap: 12px; }
.nbcp-title { font-size: 13px; color: var(--ji-text-secondary); }
.nbcp-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; }
.nbcp-item { padding: 8px 0; border-radius: 6px; border: 1px solid var(--ji-border-strong); background: #faf9f5; font-size: 13.5px; color: var(--ji-ink); cursor: pointer; }
.nbcp-item.active { background: #141413; color: #faf9f5; border-color: #141413; }
.nbcp-reset { border: 0; background: transparent; color: #c96442; font-size: 13px; font-weight: 500; cursor: pointer; text-align: left; padding: 2px 0; }

.section-block { margin-bottom: 68px; }
.eyebrow { font-family: var(--ji-font-mono); color: var(--ji-accent); font-size: 12px; letter-spacing: 0.12em; font-weight: 600; display: block; }
.section-heading { display: flex; justify-content: space-between; align-items: flex-end; margin-bottom: 22px; gap: 16px; flex-wrap: wrap; }
.section-heading h2,
.explorer-head h2 { font-family: var(--ji-font-serif); font-size: 30px; font-weight: 500; letter-spacing: -0.025em; margin: 6px 0 6px; color: var(--ji-ink); }
.section-heading p,
.explorer-head p { margin: 0; color: var(--ji-text-secondary); font-size: 14.5px; }
.text-link { color: var(--ji-ink); font-size: 14px; font-weight: 600; white-space: nowrap; }
.text-link:hover { color: var(--ji-accent); }

.map-surface {
  border-radius: 10px;
}

/* 实时岗位探索工作台 */
.explorer-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 18px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}
.explorer-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.sort-switch {
  display: inline-flex;
  padding: 3px;
  border-radius: 6px;
  background: #F2F0EA;
  border: 1px solid var(--ji-border);
}
.sort-switch button {
  border: 0;
  background: transparent;
  padding: 5px 11px;
  border-radius: 4px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
.sort-switch button.active {
  background: #ffffff;
  color: var(--ji-ink);
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(20, 20, 19, 0.06);
}
.cycle-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 34px;
  padding: 0 13px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  color: var(--ji-ink);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.cycle-btn:hover:not(:disabled) {
  border-color: var(--ji-ink);
  background: var(--ji-surface-soft);
}
.job-tabs-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  border-bottom: 1px solid var(--ji-border);
  margin-bottom: 22px;
}
.job-tabs {
  display: flex;
  align-items: center;
  gap: 22px;
  flex-wrap: wrap;
}
.job-tab {
  position: relative;
  padding: 8px 2px 11px;
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: color 0.15s ease;
}
.job-tab:hover { color: var(--ji-ink); }
.job-tab.active { color: var(--ji-ink); font-weight: 600; }
.job-tab.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  background: var(--ji-ink);
}
.explorer-count-hint {
  font-size: 13px;
  color: var(--ji-text-tertiary);
  padding-bottom: 8px;
}
.explorer-count-hint b {
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}

.job-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 18px; }
.job-card {
  padding: 20px 22px;
  border-radius: 10px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
  transition: border-color 0.18s ease, background-color 0.18s ease;
}
.job-card:hover { border-color: rgba(20, 20, 19, 0.28); background: #FCFBF8; }
.jc-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 10px;
}
.jc-comp-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  flex: 1;
}
.jc-mono {
  width: 34px;
  height: 34px;
  border-radius: 6px;
  background: #F2F0EA;
  color: var(--ji-ink);
  font-family: var(--ji-font-serif);
  font-size: 15px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.jc-comp-meta {
  min-width: 0;
}
.jc-comp {
  display: block;
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.jc-comp-meta small {
  display: block;
  font-size: 12px;
  color: var(--ji-text-tertiary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.job-salary {
  font-family: var(--ji-font-mono);
  font-size: 16px;
  font-weight: 700;
  color: var(--ji-accent);
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.job-salary.subtle {
  font-family: var(--ji-font-sans);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-text-secondary);
  background: #FAF9F5;
  border: 1px solid var(--ji-border);
  padding: 2px 8px;
  border-radius: 4px;
}
.job-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--ji-ink);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  line-height: 1.45;
  min-height: 46px;
}
.job-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
  color: var(--ji-text-secondary);
}
.job-meta span {
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--ji-bg);
  border: 1px solid rgba(20, 20, 19, 0.06);
}
.job-meta span.hl-chip {
  background: #FBF2EC;
  border-color: rgba(201, 100, 66, 0.2);
  color: #B85334;
}
.job-foot {
  margin-top: auto;
  padding-top: 12px;
  border-top: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.jf-quick-btns {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.jf-mini-btn {
  height: 28px;
  padding: 0 9px;
  border-radius: 5px;
  border: 1px solid var(--ji-border-strong);
  background: #FAF9F5;
  color: var(--ji-text-secondary);
  font-size: 12px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease;
}
.jf-mini-btn:hover {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}
.job-detail-link { font-size: 13px; color: var(--ji-ink); font-weight: 600; }
.job-card:hover .job-detail-link { color: var(--ji-accent); }

/* 三维实时校招脉搏矩阵 */
.pulse-bento {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 18px;
  align-items: stretch;
}
.pb-card {
  background: #ffffff;
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 20px 22px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
}
.pbc-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--ji-border);
}
.pbc-head h3 {
  margin: 0;
  font-size: 15.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.pbc-switch {
  display: inline-flex;
  gap: 14px;
}
.pbc-switch button {
  position: relative;
  border: 0;
  background: transparent;
  padding: 2px 0;
  font-size: 14px;
  font-weight: 500;
  color: var(--ji-text-tertiary);
  cursor: pointer;
}
.pbc-switch button.active {
  color: var(--ji-ink);
  font-weight: 600;
}
.pbc-switch button.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -13px;
  height: 2px;
  background: var(--ji-ink);
}
.pbc-more {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-accent-dark);
  white-space: nowrap;
}
.pbc-rank-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.pbc-rank-row {
  width: 100%;
  display: grid;
  grid-template-columns: 24px 86px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 8px 8px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease;
}
.pbc-rank-row:hover {
  background: #FAF8F3;
}
.pbr-idx {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.pbr-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pbr-bar {
  height: 4px;
  border-radius: 2px;
  background: #ECEAE3;
  overflow: hidden;
}
.pbr-bar i {
  display: block;
  height: 100%;
  border-radius: 2px;
  background: var(--ji-accent);
}
.pbr-bar i.ink {
  background: var(--ji-ink);
}
.pbr-val {
  font-family: var(--ji-font-mono);
  font-size: 13px;
  font-weight: 600;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.pbr-val.accent {
  color: var(--ji-accent);
}
.pbc-foot {
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px dashed var(--ji-border);
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.pbc-empty {
  padding: 18px 0;
  font-size: 13px;
  color: var(--ji-text-tertiary);
  text-align: center;
}

.pbc-skills-cloud {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}
.skill-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border-radius: 5px;
  border: 1px solid var(--ji-border);
  background: #FAF9F5;
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease;
}
.skill-pill em {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.skill-pill:hover {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}
.skill-pill:hover em {
  color: #F4B084;
}

.pbc-divider {
  height: 1px;
  background: var(--ji-border);
}
.pbc-subhead {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-text-secondary);
}
.pbc-subhead a {
  color: var(--ji-ink);
  font-weight: 600;
}
.pbc-subhead a:hover {
  color: var(--ji-accent);
}

.pbc-talks {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.talk-mini-row {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 8px 10px;
  border: 1px solid var(--ji-border);
  border-radius: 6px;
  background: #FAF9F5;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.talk-mini-row:hover {
  border-color: var(--ji-ink);
  background: #ffffff;
}
.tmr-date {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 700;
  padding: 4px 7px;
  border-radius: 4px;
  background: #141413;
  color: #FAF9F5;
  flex-shrink: 0;
}
.tmr-main {
  min-width: 0;
  flex: 1;
}
.tmr-main strong {
  display: block;
  font-size: 13px;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.tmr-main small {
  display: block;
  font-size: 12px;
  color: var(--ji-text-tertiary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pbc-comm-list,
.pbc-iv-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.comm-mini-row {
  width: 100%;
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 8px 10px;
  border: 0;
  border-radius: 6px;
  background: #FAF9F5;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease;
}
.comm-mini-row:hover {
  background: #F2F0EA;
}
.cmr-body {
  min-width: 0;
  flex: 1;
}
.cmr-top {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 3px;
}
.cmr-top strong {
  font-size: 13px;
  color: var(--ji-ink);
}
.cmr-tag {
  font-size: 11.5px;
  color: #B85334;
  background: #FBF2EC;
  padding: 0 6px;
  border-radius: 3px;
}
.cmr-top small {
  margin-left: auto;
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}
.cmr-body p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.iv-mini-row {
  width: 100%;
  padding: 9px 11px;
  border: 1px solid var(--ji-border);
  border-radius: 6px;
  background: #ffffff;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.14s ease;
}
.iv-mini-row:hover {
  border-color: var(--ji-accent);
}
.imr-top {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-bottom: 4px;
}
.imr-round {
  font-size: 11.5px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 3px;
  background: #141413;
  color: #FAF9F5;
  flex-shrink: 0;
}
.imr-top strong {
  font-size: 13px;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  flex: 1;
}
.imr-top small {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  flex-shrink: 0;
}
.iv-mini-row p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 重点招聘企业区 + 单行数据溯源条 */
.comp-filter-row {
  display: flex;
  align-items: center;
  gap: 24px;
  flex-wrap: wrap;
}
.employers-section {
  margin-bottom: 0;
}
.company-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 18px;
  margin-bottom: 24px;
}
.provenance-bar {
  display: flex;
  align-items: center;
  gap: 28px;
  padding: 20px 26px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
}
.pb-identity {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
  flex-shrink: 0;
}
.pb-eyebrow {
  font-family: var(--ji-font-mono);
  font-size: 10.5px;
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--ji-accent);
}
.pb-identity strong {
  font-size: 15.5px;
  font-weight: 600;
  color: var(--ji-ink);
  line-height: 1.3;
}
.pb-identity small {
  font-size: 12px;
  color: var(--ji-text-tertiary);
  line-height: 1.4;
}
.pb-divider {
  width: 1px;
  height: 44px;
  background: var(--ji-border);
  flex-shrink: 0;
}
.pb-stats {
  display: flex;
  align-items: flex-end;
  gap: 30px;
  flex: 1;
  min-width: 0;
}
.pb-stat {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.pb-stat strong {
  height: 24px;
  display: inline-flex;
  align-items: flex-end;
  font-family: var(--ji-font-mono);
  font-size: 21px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
.pb-stat strong.pb-time {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--ji-text-secondary);
  letter-spacing: 0;
}
.pb-stat span {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
}
.pb-right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 9px;
  flex-shrink: 0;
}
.pb-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.pb-src-btn {
  display: inline-flex;
  align-items: center;
  height: 32px;
  padding: 0 13px;
  border-radius: 6px;
  background: #faf9f5;
  border: 1px solid var(--ji-border-strong);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-ink);
  white-space: nowrap;
  transition: border-color 0.15s ease, color 0.15s ease, background-color 0.15s ease;
}
.pb-src-btn:hover {
  border-color: var(--ji-accent);
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
}
.pb-src-btn.primary {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}
.pb-src-btn.primary:hover {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
  color: #ffffff;
}
.pb-quick-nav {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}
.pb-quick-nav a {
  font-size: 12px;
  font-weight: 500;
  color: var(--ji-text-tertiary);
  transition: color 0.14s ease;
}
.pb-quick-nav a:hover {
  color: var(--ji-accent-dark);
}

@media (max-width: 1080px) {
  .pulse-bento { grid-template-columns: 1fr; }
  .company-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .provenance-bar {
    flex-wrap: wrap;
    gap: 18px 24px;
  }
  .pb-divider { display: none; }
  .pb-right {
    width: 100%;
    flex-direction: row;
    align-items: center;
    justify-content: space-between;
    padding-top: 14px;
    border-top: 1px dashed var(--ji-border);
  }
}
@media (max-width: 980px) {
  .hero-grid, .job-grid {
    grid-template-columns: 1fr;
  }
  .ip-telemetry-grid, .nearby-grid, .uf-metrics { grid-template-columns: 1fr 1fr; }
  .uf-m { border-bottom: 1px solid var(--ji-border); }
}
@media (max-width: 680px) {
  .company-grid { grid-template-columns: 1fr; }
  .hcg-sub-grid { grid-template-columns: 1fr; }
  .provenance-bar { padding: 18px 18px; }
  .pb-stats { flex-wrap: wrap; gap: 16px 24px; }
  .pb-right {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
  }
}
</style>
