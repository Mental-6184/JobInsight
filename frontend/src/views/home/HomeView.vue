<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search, Bell, Refresh } from '@element-plus/icons-vue'
import { getMapDistributionApi, getStatsOverviewApi, type MapDistributionResponse } from '@/api/stats'
import { searchJobsApi, listCompaniesApi, getPublicNoticesApi, getJobFiltersApi } from '@/api/job'
import { detectIpGeo, getManualCityOverride, setManualCityOverride, type IpGeoInfo } from '@/utils/ipGeo'
import type { CompanyVO, JobVO, StatsOverviewVO } from '@/types/api'
import ChinaJobHeatmap from '@/components/ChinaJobHeatmap.vue'

const router = useRouter()
const keyword = ref('')
const loading = ref(true)
const mapLoading = ref(true)
const overview = ref<StatsOverviewVO | null>(null)
const latestJobs = ref<JobVO[]>([])
const hotCompanies = ref<CompanyVO[]>([])
const hotCities = ref<string[]>([])
const notices = ref<Array<{ id: number; title: string; content: string; noticeType?: string }>>([])
const activeNoticeIdx = ref(0)
const noticeModalOpen = ref(false)
const mapData = ref<MapDistributionResponse | null>(null)
const activeJobTab = ref('ALL')
const activeSpotlightIdx = ref(0)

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

const spotlightJob = computed(() => {
  if (!latestJobs.value.length) return null
  return latestJobs.value[activeSpotlightIdx.value % latestJobs.value.length]
})

const currentNotice = computed(() => {
  if (!notices.value.length) return null
  return notices.value[activeNoticeIdx.value % notices.value.length]
})

function handleSearch() {
  router.push({ path: '/jobs', query: keyword.value ? { keyword: keyword.value } : {} })
}
function goCity(city: string) {
  router.push({ path: '/jobs', query: { city } })
}

function monogramBg(_name?: string) {
  return '#f2f0ea'
}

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
    if (latestJobs.value.length > 1) {
      activeSpotlightIdx.value = (activeSpotlightIdx.value + 1) % latestJobs.value.length
    }
  }, 3800)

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
            <span>{{ currentNotice.content }}</span>
          </span>
          <span class="notice-more">查看全部 ({{ notices.length }}) ↗</span>
        </div>

        <!-- 主体搜索 + 雷达聚焦区 -->
        <div class="hero-grid">
          <div class="hero-copy">
            <h1 class="hero-title">
              用真实校招数据<br />
              <span>精准锁定职业坐标</span>
            </h1>
            <p class="hero-desc">
              聚合多源飞书校招表、企业官方直投渠道与高德地理坐标，一站式完成岗位检索、趋势研判与 AI 简历诊断。
            </p>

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

          <div class="hero-spotlight-panel">
            <div class="sp-head">
              <span class="sp-live"><i /> 实时校招雷达</span>
              <span class="sp-count">{{ overview?.activeJobs ?? 0 }} 个在招</span>
            </div>

            <div v-if="spotlightJob" class="sp-card" @click="router.push(`/jobs/${spotlightJob.id}`)">
              <div class="sp-meta">
                <span class="sp-tag">{{ spotlightJob.companyType || '校招单位' }}</span>
                <span>{{ spotlightJob.city || '全国' }}</span>
              </div>
              <strong class="sp-comp">{{ spotlightJob.companyName }}</strong>
              <p class="sp-job-title">{{ spotlightJob.title }}</p>
              <div class="sp-foot">
                <span class="sp-salary">{{ spotlightJob.salaryRaw || '薪资面议' }}</span>
                <span class="sp-link">查看详情 ↗</span>
              </div>
            </div>

            <div class="sp-quick-links">
              <router-link to="/map" class="sp-quick-btn">全国热力地图 ↗</router-link>
              <router-link to="/ai" class="sp-quick-btn">AI 智能助手 ↗</router-link>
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
          :user-location="ipInfo && ipInfo.lng && ipInfo.lat ? { city: effectiveNearbyCity, lng: ipInfo.lng, lat: ipInfo.lat } : null"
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
          <span class="eyebrow">HIRING PARTNERS & FEISHU SYNC</span>
          <h2>重点招聘单位与共享飞书数据源</h2>
        </div>
        <router-link to="/companies" class="text-link">查看企业名录 <span>→</span></router-link>
      </div>

      <div class="company-grid">
        <div
          v-for="company in hotCompanies"
          :key="company.id"
          class="company-card"
          @click="router.push({ path: '/jobs', query: { keyword: company.name } })"
        >
          <span class="company-initial" :style="{ background: monogramBg(company.name) }">{{ company.name.slice(0, 1) }}</span>
          <div class="comp-name">{{ company.name }}</div>
          <div class="comp-meta">{{ company.industry || '综合行业' }} · {{ company.city || '全国' }}</div>
          <div class="comp-count">{{ company.activeJobCount }} 个在招岗位</div>
        </div>
      </div>

      <div class="feishu-inline-row">
        <a href="https://kcnrqqpruo3a.feishu.cn/base/Hmiibiihoav4SXs56Ufc6DkEnxq?from=from_copylink" target="_blank" rel="noopener noreferrer" class="feishu-pill">
          <span>飞书多维表格 · 表一（实时自动同步）</span>
          <strong>打开原表 ↗</strong>
        </a>
        <a href="https://lcnupt5v0egz.feishu.cn/base/V24sbhVkCaJyhJs2zLWcQJNrnec?from=from_copylink" target="_blank" rel="noopener noreferrer" class="feishu-pill">
          <span>飞书多维表格 · 表二（秋招/实习精选）</span>
          <strong>打开原表 ↗</strong>
        </a>
      </div>
    </section>

    <el-dialog v-model="noticeModalOpen" title="平台公告与校招提醒" width="560px">
      <div class="notice-modal-list">
        <div v-for="n in notices" :key="n.id" class="nm-item">
          <div class="nm-title">{{ n.title }}</div>
          <div class="nm-content">{{ n.content }}</div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.home-page {
  padding-bottom: 68px;
}

/* 一体化暖奶白上部画布 */
.hero-canvas-band {
  background: var(--ji-surface);
  border-bottom: 1px solid var(--ji-border);
  padding: 20px 0 28px;
  margin-bottom: 44px;
}
.notice-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 9px 14px;
  border-radius: 10px;
  background: #faf9f5;
  border: 1px solid rgba(20, 20, 19, 0.08);
  margin-bottom: 24px;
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
  grid-template-columns: 1.2fr 0.8fr;
  gap: 36px;
  align-items: center;
  margin-bottom: 26px;
}
/* 关键：prevent grid item overflow/clipping (fixes Fig 6) */
.hero-copy,
.hero-spotlight-panel {
  min-width: 0;
}
.hero-eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 5px 12px;
  border-radius: 999px;
  background: var(--ji-surface-soft);
  color: var(--ji-primary);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  margin-bottom: 16px;
}
.live-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #10b981;
  animation: jiPulseRing 2s infinite;
}
.hero-title {
  margin: 0 0 14px;
  font-size: clamp(32px, 3.8vw, 48px);
  line-height: 1.18;
  letter-spacing: -0.03em;
  font-weight: 700;
  color: var(--ji-ink);
}
.hero-title span {
  color: var(--ji-accent);
}
.hero-desc {
  margin: 0 0 22px;
  max-width: 540px;
  font-size: 15px;
  line-height: 1.75;
  color: var(--ji-text-secondary);
}
.search-shell {
  max-width: 580px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 6px 6px 18px;
  border-radius: 999px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  margin-bottom: 16px;
}
.search-shell:focus-within {
  background: #ffffff;
  border-color: var(--ji-primary);
}
.search-icon { color: var(--ji-text-secondary); font-size: 17px; }
.search-input { flex: 1; min-width: 0; border: 0; outline: none; font-size: 14.5px; color: var(--ji-ink); background: transparent; }
.search-btn {
  height: 42px;
  padding: 0 22px;
  border-radius: 999px;
  border: 0;
  background: var(--ji-ink);
  color: #fcfbf8;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}
.search-btn:hover { background: var(--ji-primary); }

.hot-cities { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.hot-label { font-size: 12px; color: var(--ji-text-secondary); }
.city-pill {
  padding: 5px 12px;
  border-radius: 999px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}
.city-pill:hover { background: #eef2ff; color: var(--ji-primary); border-color: rgba(29, 78, 216, 0.25); }

.hero-spotlight-panel {
  padding: 20px;
  border-radius: 24px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.sp-head { display: flex; justify-content: space-between; align-items: center; }
.sp-live { display: inline-flex; align-items: center; gap: 6px; font-size: 11.5px; font-weight: 700; color: var(--ji-primary); }
.sp-live i { width: 7px; height: 7px; border-radius: 50%; background: #10b981; }
.sp-count { font-size: 12px; color: var(--ji-text-secondary); font-weight: 600; }
.sp-card {
  padding: 18px;
  border-radius: 18px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  cursor: pointer;
  min-width: 0;
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}
.sp-card:hover { transform: translateY(-2px); box-shadow: var(--ji-shadow-sm); }
.sp-meta { display: flex; justify-content: space-between; font-size: 11.5px; color: var(--ji-text-secondary); margin-bottom: 8px; }
.sp-tag { padding: 2px 9px; border-radius: 999px; background: var(--ji-surface-soft); color: var(--ji-primary); font-weight: 600; }
.sp-comp { display: block; font-size: 16px; color: var(--ji-ink); margin-bottom: 4px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.sp-job-title { margin: 0 0 12px; font-size: 13px; color: var(--ji-text-secondary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.sp-foot { display: flex; justify-content: space-between; align-items: center; }
.sp-salary { font-size: 13.5px; font-weight: 700; color: var(--ji-emerald); }
.sp-link { font-size: 12px; font-weight: 600; color: var(--ji-primary); }
.sp-quick-links { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.sp-quick-btn {
  text-align: center;
  padding: 10px 10px;
  border-radius: 999px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-ink);
  white-space: nowrap;
}
.sp-quick-btn:hover { background: #eef2ff; color: var(--ji-primary); }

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
  padding: 20px 22px;
  border-radius: 22px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
  transition: transform 0.22s ease, box-shadow 0.22s ease;
}
.job-card:hover { transform: translateY(-3px); box-shadow: var(--ji-shadow-md); }
.job-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.job-company-badge {
  font-size: 12px; font-weight: 600; padding: 3px 10px; border-radius: 999px;
  background: var(--ji-surface-soft); color: var(--ji-ink);
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 60%;
}
.job-salary { font-size: 13px; font-weight: 700; color: var(--ji-coral); white-space: nowrap; }
.job-title { font-size: 15.5px; font-weight: 700; color: var(--ji-ink); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; line-height: 1.45; min-height: 44px; }
.job-meta { display: flex; flex-wrap: wrap; gap: 6px; font-size: 12px; color: var(--ji-text-secondary); }
.job-meta span { padding: 2px 9px; border-radius: 999px; background: var(--ji-bg); }
.job-foot { margin-top: auto; padding-top: 10px; border-top: 1px solid var(--ji-border); display: flex; justify-content: space-between; align-items: center; font-size: 12px; }
.job-type { color: var(--ji-text-secondary); }
.job-detail-link { color: var(--ji-primary); font-weight: 600; }

.company-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; margin-bottom: 18px; }
.company-card {
  padding: 22px;
  border-radius: 24px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  cursor: pointer;
  min-width: 0;
  transition: transform 0.22s ease, box-shadow 0.22s ease;
}
.company-card:hover { transform: translateY(-3px); box-shadow: var(--ji-shadow-md); }
.company-initial { width: 40px; height: 40px; border-radius: 10px; color: var(--ji-ink); border: 1px solid var(--ji-border); font-size: 15px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; margin-bottom: 12px; }
.comp-name { font-size: 15.5px; font-weight: 700; color: var(--ji-ink); margin-bottom: 4px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.comp-meta { font-size: 12.5px; color: var(--ji-text-secondary); margin-bottom: 12px; }
.comp-count { display: inline-block; font-size: 12px; font-weight: 600; padding: 4px 12px; border-radius: 999px; background: var(--ji-primary-light); color: var(--ji-primary); }

.feishu-inline-row { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; }
.feishu-pill {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 14px 20px;
  border-radius: 999px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  font-size: 13px;
  color: var(--ji-ink);
}
.feishu-pill strong { color: var(--ji-primary); }
.feishu-pill:hover { border-color: var(--ji-primary); }

.notice-modal-list { display: flex; flex-direction: column; gap: 12px; }
.nm-item { padding: 16px; border-radius: 16px; background: var(--ji-surface-soft); }
.nm-title { font-size: 15px; font-weight: 700; color: var(--ji-ink); margin-bottom: 6px; }
.nm-content { font-size: 13.5px; color: var(--ji-text-secondary); line-height: 1.65; }

@media (max-width: 980px) {
  .hero-grid, .job-grid, .company-grid, .feishu-inline-row {
    grid-template-columns: 1fr;
  }
}
</style>
