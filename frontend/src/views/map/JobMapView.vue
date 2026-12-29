<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { getMapDistributionApi, type MapDistributionResponse, type MapPointItem } from '@/api/stats'
import { detectIpGeo, type IpGeoInfo } from '@/utils/ipGeo'
import ChinaJobHeatmap from '@/components/ChinaJobHeatmap.vue'
import SectionSubTabs from '@/components/SectionSubTabs.vue'

const analysisTabs = [
  { label: '趋势大屏', to: '/analysis' },
  { label: '热力地图', to: '/map' },
  { label: 'Offer 对比', to: '/offers', badge: 'NEW' }
]

const router = useRouter()
const loading = ref(true)
const nationalData = ref<MapDistributionResponse | null>(null)
const drillData = ref<MapDistributionResponse | null>(null)
const selectedProvince = ref('')
const selectedCity = ref('')
const ipInfo = ref<IpGeoInfo | null>(null)
const heatmapRef = ref<InstanceType<typeof ChinaJobHeatmap> | null>(null)

const filters = reactive({
  keyword: '',
  companyType: '',
  recruitBatch: ''
})

const companyTypeOptions = ['央国企', '银行', '事业单位', '民企', '外企']
const batchOptions = ['27届秋招', '26届秋招', '春招', '实习']

const activePoints = computed<MapPointItem[]>(() => {
  const list = selectedProvince.value ? (drillData.value?.points || []) : (nationalData.value?.points || [])
  if (!selectedCity.value) return list
  return list.filter((p) => (p.city || '').includes(selectedCity.value))
})

const activeProvinceCities = computed(() => {
  if (!selectedProvince.value) return []
  return (nationalData.value?.cityStats || []).filter((c) => c.province === selectedProvince.value)
})

const mappedJobsTotal = computed(() => {
  const d = nationalData.value
  if (!d) return 0
  if (typeof d.mappedJobsCount === 'number') return d.mappedJobsCount
  return d.provinceStats.reduce((sum, p) => sum + Number(p.jobCount || 0), 0)
})

const unmappedJobsTotal = computed(() => {
  const d = nationalData.value
  if (!d) return 0
  if (typeof d.unmappedJobsCount === 'number') return d.unmappedJobsCount
  return Math.max(0, d.totalMatchedJobs - mappedJobsTotal.value)
})

const activeCompaniesTotal = computed(() => {
  const d = nationalData.value
  if (!d) return 0
  if (typeof d.activeCompanyCount === 'number') return d.activeCompanyCount
  return d.provinceStats.reduce((sum, p) => sum + Number(p.companyCount || 0), 0)
})

async function loadNational() {
  loading.value = true
  try {
    nationalData.value = await getMapDistributionApi({
      keyword: filters.keyword || undefined,
      companyType: filters.companyType || undefined,
      recruitBatch: filters.recruitBatch || undefined
    })
    if (selectedProvince.value) {
      await loadProvinceDetail(selectedProvince.value)
    }
  } finally {
    loading.value = false
  }
}

async function loadProvinceDetail(province: string) {
  selectedProvince.value = province
  selectedCity.value = ''
  drillData.value = await getMapDistributionApi({
    province,
    keyword: filters.keyword || undefined,
    companyType: filters.companyType || undefined,
    recruitBatch: filters.recruitBatch || undefined
  })
}

function handleBackNational() {
  selectedProvince.value = ''
  selectedCity.value = ''
  drillData.value = null
}

function handleSelectCity(city: string) {
  selectedCity.value = selectedCity.value === city ? '' : city
}

function resetFilters() {
  filters.keyword = ''
  filters.companyType = ''
  filters.recruitBatch = ''
  loadNational()
}

function openExternal(url?: string) {
  if (url && /^https?:\/\//i.test(url)) {
    window.open(url, '_blank', 'noopener,noreferrer')
  }
}

onMounted(() => {
  loadNational()
  detectIpGeo(false).then((info) => {
    ipInfo.value = info
  })
})
</script>

<template>
  <div class="ji-container--wide map-page">
    <SectionSubTabs :items="analysisTabs" />
    <div class="map-header">
      <div>
        <span class="eyebrow">GEOGRAPHY INTELLIGENCE</span>
        <h1>全国岗位热力地图</h1>
        <p class="sub">悬浮右侧榜单高亮对应省份 · 点击任意省份平滑下钻省内城市集群</p>
      </div>
      <div class="filter-bar">
        <el-input
          v-model="filters.keyword"
          placeholder="搜索岗位 / 企业 / 城市"
          clearable
          style="width: 204px"
          @keyup.enter="loadNational"
        />
        <el-select v-model="filters.companyType" placeholder="企业性质" clearable style="width: 126px" @change="loadNational">
          <el-option v-for="t in companyTypeOptions" :key="t" :label="t" :value="t" />
        </el-select>
        <el-select v-model="filters.recruitBatch" placeholder="校招批次" clearable style="width: 126px" @change="loadNational">
          <el-option v-for="b in batchOptions" :key="b" :label="b" :value="b" />
        </el-select>
        <el-button type="primary" @click="loadNational">刷新热力</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>
    </div>

    <div v-if="nationalData" class="kpi-strip">
      <div class="ks-cell">
        <span>在招岗位总计</span>
        <strong>{{ nationalData.totalMatchedJobs.toLocaleString() }}</strong>
      </div>
      <div class="ks-cell">
        <span>已落图岗位</span>
        <strong>{{ mappedJobsTotal.toLocaleString() }}</strong>
      </div>
      <div class="ks-cell">
        <span>活跃招聘单位</span>
        <strong>{{ activeCompaniesTotal.toLocaleString() }}</strong>
      </div>
      <div class="ks-cell">
        <span>覆盖省份 / 城市</span>
        <strong>{{ nationalData.provinceStats.length }} <em>省 · {{ nationalData.cityStats.length }} 城</em></strong>
      </div>
      <div v-if="selectedProvince" class="ks-cell active">
        <span>当前下钻 · {{ selectedProvince }}</span>
        <strong>{{ (drillData?.totalMatchedJobs ?? 0).toLocaleString() }} <em>岗</em></strong>
      </div>
      <div v-else class="ks-cell">
        <span>全国 / 远程不限</span>
        <strong>{{ unmappedJobsTotal.toLocaleString() }}</strong>
      </div>
    </div>

    <el-skeleton v-if="loading" :rows="10" animated />
    <div v-else-if="nationalData" class="map-workspace">
      <div class="map-main">
        <ChinaJobHeatmap
          ref="heatmapRef"
          :province-stats="nationalData.provinceStats"
          :city-stats="nationalData.cityStats"
          :active-province="selectedProvince"
          :user-location="ipInfo && ipInfo.lng && ipInfo.lat ? { city: ipInfo.city || '当前定位', country: ipInfo.country, lng: ipInfo.lng, lat: ipInfo.lat } : null"
          height="100%"
          @select-province="loadProvinceDetail"
          @select-city="handleSelectCity"
          @back-national="handleBackNational"
        />
      </div>

      <aside class="side-panel">
        <template v-if="!selectedProvince">
          <div class="panel-head">
            <div>
              <strong>省份热度排行</strong>
              <small>悬浮高亮地图 · 点击下钻</small>
            </div>
            <span class="panel-count">{{ nationalData.provinceStats.length }} 省</span>
          </div>
          <div class="panel-body">
            <button
              v-for="(p, idx) in nationalData.provinceStats"
              :key="p.province"
              type="button"
              class="rank-row"
              @mouseenter="heatmapRef?.highlightProvince(p.province)"
              @mouseleave="heatmapRef?.highlightProvince('')"
              @click="loadProvinceDetail(p.province)"
            >
              <span class="rank-idx" :class="{ top: idx < 3 }">{{ String(idx + 1).padStart(2, '0') }}</span>
              <div class="rank-info">
                <div class="rank-top">
                  <strong>{{ p.province }}</strong>
                  <span class="rank-val">{{ p.jobCount }}</span>
                </div>
                <div class="rank-bar">
                  <i
                    :style="{
                      width: `${Math.max(5, (p.jobCount / Math.max(1, nationalData.provinceStats[0]?.jobCount || 1)) * 100)}%`
                    }"
                  />
                </div>
                <div class="rank-sub">
                  <span>{{ p.companyCount }} 家单位</span>
                  <span v-if="p.avgSalary">均薪 ¥{{ (p.avgSalary / 1000).toFixed(1) }}K</span>
                </div>
              </div>
            </button>
            <el-empty v-if="!nationalData.provinceStats.length" description="暂无省份热力数据" />
          </div>
        </template>

        <template v-else>
          <div class="panel-head">
            <div>
              <strong>{{ selectedProvince }} 岗位分布</strong>
              <small>{{ selectedCity ? `已筛选：${selectedCity}` : '点击城市气泡快速聚焦' }}</small>
            </div>
            <button type="button" class="back-text-btn" @click="handleBackNational">返回全国</button>
          </div>

          <div v-if="activeProvinceCities.length" class="city-chips">
            <button type="button" class="city-chip" :class="{ active: !selectedCity }" @click="selectedCity = ''">
              全部 ({{ drillData?.totalMatchedJobs ?? 0 }})
            </button>
            <button
              v-for="c in activeProvinceCities"
              :key="c.city"
              type="button"
              class="city-chip"
              :class="{ active: selectedCity === c.city }"
              @click="handleSelectCity(c.city)"
            >
              {{ c.city }} · {{ c.jobCount }}
            </button>
          </div>

          <div class="panel-body">
            <div v-for="pt in activePoints" :key="pt.id" class="job-mini-card" @click="router.push(`/jobs/${pt.id}`)">
              <div class="jmc-top">
                <strong class="jmc-comp">{{ pt.companyName }}</strong>
                <span class="jmc-sal" :class="{ muted: !pt.salaryRaw || pt.salaryRaw.includes('面议') }">
                  {{ pt.salaryRaw || '面议' }}
                </span>
              </div>
              <div class="jmc-title">{{ pt.title }}</div>
              <div class="jmc-foot">
                <span class="jmc-meta">{{ pt.city }} · {{ pt.recruitBatch || '校招' }}</span>
                <button v-if="pt.applyUrl" type="button" class="jmc-apply" @click.stop="openExternal(pt.applyUrl)">
                  投递 ↗
                </button>
              </div>
            </div>
            <el-empty v-if="!activePoints.length" description="该区域暂无匹配岗位" :image-size="64" />
          </div>
        </template>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.map-page {
  height: 100%;
  display: flex;
  flex-direction: column;
  padding-top: 20px;
  padding-bottom: 20px;
  overflow: hidden;
}
.map-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 14px;
  flex-shrink: 0;
}
.eyebrow {
  display: block;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--ji-accent);
  margin-bottom: 4px;
}
.map-header h1 {
  margin: 0 0 4px;
  font-family: var(--ji-font-serif);
  font-size: 30px;
  font-weight: 500;
  letter-spacing: -0.025em;
  color: var(--ji-ink);
  line-height: 1.15;
}
.sub {
  margin: 0;
  font-size: 13.5px;
  color: var(--ji-text-secondary);
}
.filter-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

/* 5 列细线地理 KPI 矩阵 */
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  background: #ffffff;
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  overflow: hidden;
  margin-bottom: 14px;
  flex-shrink: 0;
}
.ks-cell {
  padding: 12px 18px;
  border-right: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}
.ks-cell:last-child { border-right: 0; }
.ks-cell.active {
  background: var(--ji-accent-soft);
  border-left: 3px solid var(--ji-accent);
}
.ks-cell span {
  font-size: 12px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.ks-cell strong {
  font-size: 24px;
  font-weight: 600;
  letter-spacing: -0.025em;
  line-height: 1.1;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}
.ks-cell.active strong { color: var(--ji-accent); }
.ks-cell em {
  font-style: normal;
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
}

.map-workspace {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 396px;
  gap: 18px;
  align-items: stretch;
}
.map-main {
  min-width: 0;
  height: 100%;
  min-height: 0;
}
.side-panel {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  overflow: hidden;
  min-width: 0;
}
.panel-head {
  padding: 16px 20px;
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.panel-head strong {
  display: block;
  font-size: 15.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.panel-head small {
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.panel-count {
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  font-variant-numeric: tabular-nums;
}
.back-text-btn {
  border: 0;
  background: transparent;
  color: var(--ji-accent);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.city-chips {
  padding: 12px 16px;
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  max-height: 104px;
  overflow-y: auto;
}
.city-chip {
  padding: 4px 10px;
  border-radius: 4px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-text-secondary);
  font-size: 12.5px;
  cursor: pointer;
}
.city-chip.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}
.panel-body {
  flex: 1;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 4px 0;
}
.rank-row {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 13px 20px;
  border: 0;
  border-bottom: 1px solid rgba(20, 20, 19, 0.06);
  background: transparent;
  cursor: pointer;
  text-align: left;
  transition: background-color 0.14s ease;
}
.rank-row:last-child {
  border-bottom: 0;
}
.rank-row:hover {
  background: var(--ji-bg);
}
.rank-idx {
  width: 24px;
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}
.rank-idx.top {
  color: var(--ji-accent);
}
.rank-info {
  flex: 1;
  min-width: 0;
}
.rank-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
}
.rank-top strong {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
}
.rank-val {
  font-family: var(--ji-font-mono);
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
}
.rank-bar {
  height: 5px;
  border-radius: 2px;
  background: var(--ji-surface-soft);
  overflow: hidden;
  margin-bottom: 5px;
}
.rank-bar i {
  display: block;
  height: 100%;
  border-radius: 2px;
  background: var(--ji-accent);
}
.rank-sub {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.job-mini-card {
  padding: 14px 20px;
  border-bottom: 1px solid rgba(20, 20, 19, 0.06);
  cursor: pointer;
  transition: background-color 0.14s ease;
}
.job-mini-card:hover {
  background: var(--ji-bg);
}
.jmc-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}
.jmc-comp {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ji-ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.jmc-sal {
  font-family: var(--ji-font-mono);
  font-size: 13px;
  font-weight: 600;
  color: var(--ji-accent);
  white-space: nowrap;
}
.jmc-sal.muted {
  color: var(--ji-text-secondary);
  font-weight: 500;
}
.jmc-title {
  font-size: 13.5px;
  color: var(--ji-text-secondary);
  margin-bottom: 7px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.jmc-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
}
.jmc-meta {
  color: var(--ji-text-tertiary);
}
.jmc-apply {
  border: 0;
  background: transparent;
  color: var(--ji-accent);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}
@media (max-width: 1080px) {
  .kpi-strip { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .ks-cell { border-bottom: 1px solid var(--ji-border); }
}
@media (max-width: 1024px) {
  .map-page {
    height: auto;
    overflow: visible;
  }
  .map-workspace {
    grid-template-columns: 1fr;
  }
  .map-main {
    height: 520px;
  }
  .side-panel {
    height: 460px;
  }
}
</style>
