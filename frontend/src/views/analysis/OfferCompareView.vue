<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from '@/utils/echarts'
import { warmTooltip, warmAxisLabel, warmSplitLine } from '@/utils/echartsTheme'
import { Plus, Delete, Trophy, Search, Download } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { searchJobsApi } from '@/api/job'
import { getWorkspaceDocApi, saveWorkspaceDocApi } from '@/api/content'
import type { JobVO } from '@/types/api'
import SectionSubTabs from '@/components/SectionSubTabs.vue'
import RollingNumber from '@/components/ui/RollingNumber.vue'

interface OfferItem {
  id: string
  company: string
  role: string
  city: string
  baseMonthly: number // 元/月
  months: number // 薪数（如 14/15/16）
  signOnBonus: number // 签字费/年（摊销按首年计）
  housingFundRate: number // 公积金个人/公司比例 % (如 12)
  monthlySubsidy: number // 餐补+房补/月
  monthlyRent: number // 预估月租
  monthlyLiving: number // 预估日常餐饮通勤开销
  stabilityScore: number // 1-10
  growthScore: number // 1-10
  wlbScore: number // 1-10
  notes: string
}

const STORAGE_KEY = 'ji_offer_compare_v1'

const CITY_COST_PRESETS: Record<string, { rent: number; living: number }> = {
  北京: { rent: 3200, living: 2200 },
  上海: { rent: 3100, living: 2300 },
  深圳: { rent: 2700, living: 2100 },
  杭州: { rent: 2200, living: 1900 },
  广州: { rent: 2100, living: 1900 },
  成都: { rent: 1500, living: 1600 },
  武汉: { rent: 1400, living: 1500 },
  南京: { rent: 1900, living: 1800 },
  苏州: { rent: 1800, living: 1700 },
  西安: { rent: 1300, living: 1450 },
  合肥: { rent: 1350, living: 1500 },
  重庆: { rent: 1300, living: 1500 }
}

const analysisTabs = [
  { label: '趋势大屏', to: '/analysis' },
  { label: '热力地图', to: '/map' },
  { label: 'Offer 对比', to: '/offers', badge: 'NEW' }
]

const defaultOffers: OfferItem[] = [
  {
    id: 'offer-1',
    company: '示例 · 互联网大厂',
    role: 'Java 后端研发工程师',
    city: '杭州',
    baseMonthly: 20000,
    months: 15,
    signOnBonus: 20000,
    housingFundRate: 12,
    monthlySubsidy: 1200,
    monthlyRent: 2200,
    monthlyLiving: 1900,
    stabilityScore: 7,
    growthScore: 9,
    wlbScore: 6,
    notes: '技术氛围好，双倍公积金 12%，含房补餐补'
  },
  {
    id: 'offer-2',
    company: '示例 · 央国企 / 银行总行',
    role: '软件开发与数据岗',
    city: '北京',
    baseMonthly: 16000,
    months: 14,
    signOnBonus: 0,
    housingFundRate: 12,
    monthlySubsidy: 1500,
    monthlyRent: 3200,
    monthlyLiving: 2200,
    stabilityScore: 10,
    growthScore: 6,
    wlbScore: 9,
    notes: '稳定不加班，可解决户口/落户积分与补充医疗'
  },
  {
    id: 'offer-3',
    company: '示例 · 硬科技独角兽',
    role: 'AI 应用工程师',
    city: '深圳',
    baseMonthly: 22000,
    months: 14,
    signOnBonus: 15000,
    housingFundRate: 7,
    monthlySubsidy: 800,
    monthlyRent: 2700,
    monthlyLiving: 2100,
    stabilityScore: 7,
    growthScore: 9,
    wlbScore: 7,
    notes: '业务增长快，有期权激励，公积金比例较低'
  }
]

function loadOffers(): OfferItem[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed) && parsed.length) return parsed
    }
  } catch {
    // fallback
  }
  return defaultOffers.map((o) => ({ ...o }))
}

const offers = ref<OfferItem[]>(loadOffers())
const chartEl = ref<HTMLElement | null>(null)
let chart: echarts.ECharts | null = null

// 从真实在招岗位库导入 Offer
const importOpen = ref(false)
const importQuery = ref('')
const importLoading = ref(false)
const importJobs = ref<JobVO[]>([])

async function loadImportJobs() {
  importLoading.value = true
  try {
    const res = await searchJobsApi({
      keyword: importQuery.value.trim() || undefined,
      status: 'ACTIVE',
      page: 1,
      size: 16,
      sortBy: 'verified_desc'
    })
    importJobs.value = res.records
  } finally {
    importLoading.value = false
  }
}

function openImportModal() {
  importOpen.value = true
  if (!importJobs.value.length) void loadImportJobs()
}

function parseMonthlyFromJob(j: JobVO): number {
  if (j.salaryMin && j.salaryMax) {
    const avg = (Number(j.salaryMin) + Number(j.salaryMax)) / 2
    if (avg > 1000) return Math.round(avg)
  }
  const raw = j.salaryRaw || ''
  const mk = raw.match(/(\d+(?:\.\d+)?)\s*[-–~至]\s*(\d+(?:\.\d+)?)\s*[kK千]/)
  if (mk) return Math.round(((Number(mk[1]) + Number(mk[2])) / 2) * 1000)
  const sk = raw.match(/(\d+(?:\.\d+)?)\s*[kK千]/)
  if (sk) return Math.round(Number(sk[1]) * 1000)
  return 16000
}

function importJobAsOffer(j: JobVO) {
  if (offers.value.length >= 4) {
    ElMessage.warning('最多同时对比 4 个 Offer，请先删除一项')
    return
  }
  const cleanCity = (j.city || '北京').replace(/市$/, '').split(/[·、,/]/)[0].trim() || '北京'
  const preset = CITY_COST_PRESETS[cleanCity] || { rent: 2000, living: 1800 }
  const monthly = parseMonthlyFromJob(j)
  offers.value.push({
    id: `offer-${Date.now()}`,
    company: j.companyName,
    role: j.title.slice(0, 28),
    city: cleanCity,
    baseMonthly: monthly,
    months: 14,
    signOnBonus: 0,
    housingFundRate: 12,
    monthlySubsidy: 1000,
    monthlyRent: preset.rent,
    monthlyLiving: preset.living,
    stabilityScore: ['央国企', '银行', '事业单位'].includes(j.companyType || '') ? 9 : 7,
    growthScore: 8,
    wlbScore: ['央国企', '银行', '事业单位'].includes(j.companyType || '') ? 9 : 7,
    notes: j.salaryRaw ? `原始薪资标注：${j.salaryRaw}（导入自真实岗位库，可手动微调）` : '导入自真实岗位库（薪资面议，请按实际 Offer 调整）'
  })
  importOpen.value = false
  ElMessage.success(`已导入「${j.companyName}」到对比表`)
}

// 简化中国年度综合所得个人所得税速算
function estimateAnnualTax(taxableAnnual: number): number {
  if (taxableAnnual <= 0) return 0
  if (taxableAnnual <= 36000) return taxableAnnual * 0.03
  if (taxableAnnual <= 144000) return taxableAnnual * 0.1 - 2520
  if (taxableAnnual <= 300000) return taxableAnnual * 0.2 - 16920
  if (taxableAnnual <= 420000) return taxableAnnual * 0.25 - 31920
  if (taxableAnnual <= 660000) return taxableAnnual * 0.3 - 52920
  return taxableAnnual * 0.35 - 85920
}

function calcMetrics(o: OfferItem) {
  const grossAnnual = o.baseMonthly * o.months + o.signOnBonus + o.monthlySubsidy * 12
  // 个人五险一金：养老8% + 医疗2% + 失业0.5% + 公积金（按基数上限约 35000 估算）
  const baseForIns = Math.min(o.baseMonthly, 35000)
  const personalSocialAnnual = baseForIns * (0.105 + o.housingFundRate / 100) * 12
  const companyFundAnnual = baseForIns * (o.housingFundRate / 100) * 12
  const taxable = Math.max(0, grossAnnual - personalSocialAnnual - 60000)
  const taxAnnual = Math.round(estimateAnnualTax(taxable))
  const netCashAnnual = Math.round(grossAnnual - personalSocialAnnual - taxAnnual)
  // 加上个人+公司双边公积金可视为隐形资产池
  const totalRealAnnual = Math.round(netCashAnnual + baseForIns * (o.housingFundRate / 100) * 2 * 12)
  const livingCostAnnual = Math.round((o.monthlyRent + o.monthlyLiving) * 12)
  const annualSavings = Math.round(netCashAnnual - livingCostAnnual)
  return {
    grossAnnual: Math.round(grossAnnual),
    taxAnnual,
    personalSocialAnnual: Math.round(personalSocialAnnual),
    companyFundAnnual: Math.round(companyFundAnnual),
    netCashAnnual,
    totalRealAnnual,
    livingCostAnnual,
    annualSavings
  }
}

const evaluated = computed(() => {
  const rows = offers.value.map((o) => ({ offer: o, m: calcMetrics(o) }))
  const maxSave = Math.max(1, ...rows.map((r) => Math.max(0, r.m.annualSavings)))
  return rows.map((r) => {
    const saveNorm = Math.max(0, r.m.annualSavings) / maxSave
    const totalScore = Math.round(
      saveNorm * 45 +
        (r.offer.stabilityScore / 10) * 20 +
        (r.offer.growthScore / 10) * 20 +
        (r.offer.wlbScore / 10) * 15
    )
    return { ...r, totalScore }
  })
})

const bestOffer = computed(() => {
  if (!evaluated.value.length) return null
  return [...evaluated.value].sort((a, b) => b.totalScore - a.totalScore)[0]
})

function fmtWan(val: number): string {
  return `${(val / 10000).toFixed(2)} 万`
}

function applyCityCost(o: OfferItem) {
  const preset = CITY_COST_PRESETS[o.city]
  if (preset) {
    o.monthlyRent = preset.rent
    o.monthlyLiving = preset.living
    ElMessage.success(`已填充「${o.city}」参考房租与生活成本`)
  }
}

const router = useRouter()

function shareOfferToPlaza(o: OfferItem) {
  router.push({
    path: '/community',
    query: {
      shareOffer: '1',
      company: o.company,
      role: o.role,
      city: o.city,
      pkg: `${Math.round(o.baseMonthly / 1000)}k × ${o.months}薪`
    }
  })
}

function addOffer() {
  if (offers.value.length >= 4) {
    ElMessage.warning('最多同时对比 4 个 Offer')
    return
  }
  offers.value.push({
    id: `offer-${Date.now()}`,
    company: `新建 Offer ${offers.value.length + 1}`,
    role: '校招岗位',
    city: '上海',
    baseMonthly: 18000,
    months: 14,
    signOnBonus: 0,
    housingFundRate: 12,
    monthlySubsidy: 1000,
    monthlyRent: 3100,
    monthlyLiving: 2300,
    stabilityScore: 8,
    growthScore: 8,
    wlbScore: 7,
    notes: ''
  })
}

function validateBaseMonthly(offer: OfferItem, val: number | undefined) {
  if (val === undefined || val === null || Number.isNaN(val) || val <= 0) {
    ElMessage.warning('月薪 Base 必须大于 0 元，请填写有效的正数月薪（已恢复为 3000 元保底值）')
    offer.baseMonthly = 3000
    return
  }
  if (val < 1000) {
    ElMessage.warning('输入的月薪低于 1000 元，请核对是否误填（单位为元/月）')
  } else if (val > 200000) {
    ElMessage.warning('月薪上限为 200,000 元/月，已自动调整')
    offer.baseMonthly = 200000
  }
}

function removeOffer(id: string) {
  if (offers.value.length <= 1) {
    ElMessage.warning('至少保留 1 个 Offer')
    return
  }
  offers.value = offers.value.filter((o) => o.id !== id)
}

function resetDemo() {
  offers.value = defaultOffers.map((o) => ({ ...o }))
  ElMessage.success('已恢复示例对比方案')
}

function renderChart() {
  if (!chartEl.value) return
  if (!chart) chart = echarts.init(chartEl.value)
  const names = evaluated.value.map((r) => `${r.offer.company} (${r.offer.city})`)
  chart.setOption({
    tooltip: {
      ...warmTooltip('axis'),
      axisPointer: { type: 'shadow' },
      valueFormatter: (v: any) => `${Number(v).toFixed(2)} 万/年`
    },
    legend: {
      top: 0,
      right: 6,
      itemWidth: 10,
      itemHeight: 10,
      textStyle: { color: '#575651', fontSize: 12.5 }
    },
    grid: { top: 56, left: 20, right: 24, bottom: 28, containLabel: true },
    xAxis: {
      type: 'category',
      data: names,
      axisLine: { lineStyle: { color: 'rgba(20,20,19,0.12)' } },
      axisTick: { show: false },
      axisLabel: warmAxisLabel({ color: '#141413', interval: 0 })
    },
    yAxis: {
      type: 'value',
      name: '万元 / 年',
      nameGap: 16,
      nameTextStyle: { color: '#7a7870', fontSize: 12, padding: [0, 0, 4, 0] },
      splitLine: warmSplitLine(),
      axisLabel: warmAxisLabel()
    },
    series: [
      {
        name: '税前总包',
        type: 'bar',
        barMaxWidth: 30,
        barGap: '22%',
        label: { show: true, position: 'top', color: '#7a7870', fontSize: 11.5, formatter: '{c}' },
        itemStyle: { color: '#dedbd3', borderRadius: [3, 3, 0, 0] },
        data: evaluated.value.map((r) => Number((r.m.grossAnnual / 10000).toFixed(1)))
      },
      {
        name: '税后到手现金',
        type: 'bar',
        barMaxWidth: 30,
        label: { show: true, position: 'top', color: '#141413', fontSize: 11.5, formatter: '{c}' },
        itemStyle: { color: '#141413', borderRadius: [3, 3, 0, 0] },
        data: evaluated.value.map((r) => Number((r.m.netCashAnnual / 10000).toFixed(1)))
      },
      {
        name: '年度预计结余',
        type: 'bar',
        barMaxWidth: 30,
        label: { show: true, position: 'top', color: '#c96442', fontSize: 11.5, formatter: '{c}' },
        itemStyle: { color: '#c96442', borderRadius: [3, 3, 0, 0] },
        data: evaluated.value.map((r) => Number((r.m.annualSavings / 10000).toFixed(1)))
      },
      {
        name: '双边公积金',
        type: 'bar',
        barMaxWidth: 30,
        label: { show: true, position: 'top', color: '#2b6b56', fontSize: 11.5, formatter: '{c}' },
        itemStyle: { color: '#2b6b56', borderRadius: [3, 3, 0, 0] },
        data: evaluated.value.map((r) => Number(((r.m.companyFundAnnual * 2) / 10000).toFixed(1)))
      }
    ]
  })
}

let offerSyncTimer: number | null = null
let offerCloudHydrated = false

watch(
  offers,
  (val) => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(val))
    } catch {
      // ignore
    }
    nextTick(renderChart)
    if (!offerCloudHydrated) return
    if (offerSyncTimer) window.clearTimeout(offerSyncTimer)
    offerSyncTimer = window.setTimeout(() => {
      saveWorkspaceDocApi('OFFER_COMPARE', JSON.stringify(val)).catch(() => {})
    }, 1000)
  },
  { deep: true }
)

async function hydrateCloudOffers() {
  try {
    const doc = await getWorkspaceDocApi('OFFER_COMPARE')
    if (doc?.contentJson) {
      const parsed = JSON.parse(doc.contentJson)
      if (Array.isArray(parsed) && parsed.length) {
        offers.value = parsed
      }
    } else if (offers.value.length) {
      saveWorkspaceDocApi('OFFER_COMPARE', JSON.stringify(offers.value)).catch(() => {})
    }
  } catch {
    // ignore
  } finally {
    offerCloudHydrated = true
    nextTick(renderChart)
  }
}

function handleResize() {
  chart?.resize()
}

onMounted(() => {
  window.addEventListener('resize', handleResize)
  nextTick(renderChart)
  hydrateCloudOffers()
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  chart?.dispose()
})
</script>

<template>
  <div class="ji-container--wide offer-page">
    <SectionSubTabs :items="analysisTabs" />

    <header class="oc-header">
      <div>
        <span class="eyebrow">OFFER DECISION CALCULATOR</span>
        <h1>Offer 薪酬与城市性价比对比器</h1>
        <p>自动估算五险一金、年度个税、双边公积金与城市房租生活支出，算出真正能存下来的「有效年薪」。所有数据仅保存在本地浏览器。</p>
      </div>
      <div class="oc-head-actions">
        <button type="button" class="oc-btn import" @click="openImportModal">
          <el-icon><Download /></el-icon>
          <span>从在招库导入</span>
        </button>
        <button type="button" class="oc-btn ghost" @click="resetDemo">重置示例</button>
        <button type="button" class="oc-btn primary" @click="addOffer">
          <el-icon><Plus /></el-icon>
          <span>新增 Offer ({{ offers.length }}/4)</span>
        </button>
      </div>
    </header>

    <!-- 拍板推荐横幅 -->
    <section v-if="bestOffer" class="winner-banner">
      <div class="wb-left">
        <div class="wb-badge">
          <el-icon><Trophy /></el-icon>
          <span>综合性价比最优推荐</span>
        </div>
        <h2>{{ bestOffer.offer.company }} · {{ bestOffer.offer.city }}</h2>
        <p>
          {{ bestOffer.offer.role }} · 税后现金约
          <strong><RollingNumber :value="bestOffer.m.netCashAnnual / 10000" :decimals="2" suffix="万" /></strong> / 年 · 扣完房租生活费预计结余
          <strong><RollingNumber :value="bestOffer.m.annualSavings / 10000" :decimals="2" suffix="万" /></strong> / 年
        </p>
      </div>
      <div class="wb-score">
        <strong><RollingNumber :value="bestOffer.totalScore" /></strong>
        <span>综合评分</span>
      </div>
    </section>

    <!-- 可视化对比图 -->
    <section class="chart-card">
      <div class="cc-head">
        <h3>年包 / 到手现金 / 预计结余 / 双边公积金对比</h3>
        <span>按中国现行综合所得累进税率近似估算，仅供参考</span>
      </div>
      <div ref="chartEl" class="cc-canvas" />
    </section>

    <!-- 可编辑对比矩阵卡片 -->
    <section class="offer-grid">
      <article
        v-for="row in evaluated"
        :key="row.offer.id"
        class="offer-card"
        :class="{ best: bestOffer?.offer.id === row.offer.id }"
      >
        <div class="card-top">
          <span class="score-chip">{{ row.totalScore }} 分</span>
          <div class="card-top-actions">
            <button type="button" class="share-plaza-btn" @click="shareOfferToPlaza(row.offer)">
              晒到广场
            </button>
            <button type="button" class="del-btn" title="移除" @click="removeOffer(row.offer.id)">
              <el-icon><Delete /></el-icon>
            </button>
          </div>
        </div>

        <!-- 结果置顶：一眼看清年度净结余与税后到手 -->
        <div class="result-hero">
          <div class="rh-main">
            <span>年度预计净结余</span>
            <strong><RollingNumber :value="row.m.annualSavings / 10000" :decimals="2" suffix="万" /></strong>
          </div>
          <div class="rh-sub">
            <div><span>税后现金</span><b><RollingNumber :value="row.m.netCashAnnual / 10000" :decimals="2" suffix="万" /></b></div>
            <div><span>双边公积金</span><b class="teal"><RollingNumber :value="(row.m.companyFundAnnual * 2) / 10000" :decimals="2" prefix="+" suffix="万" /></b></div>
          </div>
        </div>

        <div class="field-group">
          <label>公司名称</label>
          <el-input v-model="row.offer.company" />
        </div>
        <div class="field-row">
          <div class="field-group">
            <label>岗位</label>
            <el-input v-model="row.offer.role" />
          </div>
          <div class="field-group">
            <label>城市（切换自动填基准）</label>
            <el-select
              v-model="row.offer.city"
              filterable
              allow-create
              @change="applyCityCost(row.offer)"
            >
              <el-option v-for="c in Object.keys(CITY_COST_PRESETS)" :key="c" :label="c" :value="c" />
            </el-select>
          </div>
        </div>

        <div class="field-row">
          <div class="field-group">
            <label>月薪 Base (元)</label>
            <el-input-number
              v-model="row.offer.baseMonthly"
              :max="200000"
              :step="1000"
              controls-position="right"
              style="width: 100%"
              @change="(val: number | undefined) => validateBaseMonthly(row.offer, val)"
            />
          </div>
          <div class="field-group">
            <label>年薪月数</label>
            <el-input-number v-model="row.offer.months" :min="12" :max="24" :step="0.5" controls-position="right" style="width: 100%" />
          </div>
        </div>

        <div class="field-row">
          <div class="field-group">
            <label>签字费 / 一次性 (元)</label>
            <el-input-number v-model="row.offer.signOnBonus" :min="0" :max="300000" :step="5000" controls-position="right" style="width: 100%" />
          </div>
          <div class="field-group">
            <label>公积金比例 (%)</label>
            <el-input-number v-model="row.offer.housingFundRate" :min="5" :max="12" :step="1" controls-position="right" style="width: 100%" />
          </div>
        </div>

        <div class="field-row">
          <div class="field-group">
            <label>月补贴 (房+餐补)</label>
            <el-input-number v-model="row.offer.monthlySubsidy" :min="0" :max="10000" :step="200" controls-position="right" style="width: 100%" />
          </div>
          <div class="field-group">
            <label>预估月租 (元)</label>
            <el-input-number v-model="row.offer.monthlyRent" :min="0" :max="15000" :step="200" controls-position="right" style="width: 100%" />
          </div>
        </div>

        <div class="field-group">
          <label>日常消费估算 / 月 (元)</label>
          <el-input-number v-model="row.offer.monthlyLiving" :min="0" :max="15000" :step="200" controls-position="right" style="width: 100%" />
        </div>

        <div class="slider-box">
          <div><span>稳定性 <b>{{ row.offer.stabilityScore }}</b></span><el-slider v-model="row.offer.stabilityScore" :min="1" :max="10" :show-tooltip="false" /></div>
          <div><span>成长性 <b>{{ row.offer.growthScore }}</b></span><el-slider v-model="row.offer.growthScore" :min="1" :max="10" :show-tooltip="false" /></div>
          <div><span>WLB <b>{{ row.offer.wlbScore }}</b></span><el-slider v-model="row.offer.wlbScore" :min="1" :max="10" :show-tooltip="false" /></div>
        </div>

        <div class="summary-panel">
          <div class="sp-row"><span>税前总包</span><strong>{{ fmtWan(row.m.grossAnnual) }}</strong></div>
          <div class="sp-row"><span>估算个税 + 个人五险一金</span><span>-{{ fmtWan(row.m.taxAnnual + row.m.personalSocialAnnual) }}</span></div>
          <div class="sp-row"><span>年度房租 + 生活成本</span><span>-{{ fmtWan(row.m.livingCostAnnual) }}</span></div>
        </div>

        <el-input v-model="row.offer.notes" type="textarea" :rows="2" placeholder="备注：落户、加班强度、期权归属期、通勤时长..." />
      </article>
    </section>

    <!-- 从真实在招岗位库导入 Offer 弹窗 -->
    <el-dialog v-model="importOpen" title="从真实在招岗位库导入 Offer" width="580px" align-center>
      <div style="display:flex;gap:8px;margin-bottom:14px;">
        <el-input v-model="importQuery" placeholder="搜企业或岗位，如：华为 / 银行 / 算法..." clearable @keyup.enter="loadImportJobs">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button type="primary" :loading="importLoading" @click="loadImportJobs">搜索</el-button>
      </div>
      <div class="imp-list">
        <button v-for="j in importJobs" :key="j.id" type="button" class="imp-row" @click="importJobAsOffer(j)">
          <div class="imp-main">
            <strong>{{ j.companyName }}</strong>
            <small>{{ j.title }}</small>
          </div>
          <div class="imp-right">
            <span>{{ j.city || '全国' }}</span>
            <b>{{ j.salaryRaw || '面议' }}</b>
          </div>
        </button>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.offer-page { padding-top: 28px; padding-bottom: 88px; }
.oc-header { display: flex; justify-content: space-between; align-items: flex-end; gap: 24px; flex-wrap: wrap; padding-bottom: 24px; border-bottom: 1px solid var(--ji-border); margin-bottom: 24px; }
.eyebrow { display: block; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.12em; color: var(--ji-accent); margin-bottom: 6px; }
.oc-header h1 { margin: 0 0 8px; font-family: var(--ji-font-serif); font-size: 34px; font-weight: 500; letter-spacing: -0.025em; color: var(--ji-ink); line-height: 1.15; }
.oc-header p { margin: 0; font-size: 14.5px; color: var(--ji-text-secondary); max-width: 700px; }
.oc-head-actions { display: flex; gap: 10px; flex-wrap: wrap; }
.oc-btn { display: inline-flex; align-items: center; gap: 6px; height: 40px; padding: 0 18px; border-radius: 6px; font-size: 13.5px; font-weight: 600; cursor: pointer; transition: all 0.15s ease; }
.oc-btn.import { background: var(--ji-accent-soft); border: 1px solid rgba(201,100,66,0.35); color: var(--ji-accent-dark); }
.oc-btn.import:hover { background: var(--ji-accent); color: #fff; border-color: var(--ji-accent); }
.oc-btn.ghost { background: #ffffff; border: 1px solid var(--ji-border-strong); color: var(--ji-ink); }
.oc-btn.ghost:hover { background: var(--ji-surface-soft); }
.imp-list { display: flex; flex-direction: column; gap: 8px; max-height: 400px; overflow-y: auto; padding-right: 4px; }
.imp-row {
  width: 100%; display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: center; gap: 12px;
  padding: 12px 14px; border-radius: 8px; border: 1px solid var(--ji-border); background: var(--ji-bg);
  text-align: left; cursor: pointer;
}
.imp-row:hover { border-color: var(--ji-accent); background: #fff; }
.imp-main { min-width: 0; }
.imp-main strong { display: block; font-size: 14px; color: var(--ji-ink); }
.imp-main small { display: block; font-size: 12.5px; color: var(--ji-text-secondary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.imp-right { text-align: right; white-space: nowrap; }
.imp-right span { display: block; font-size: 12px; color: var(--ji-text-tertiary); }
.imp-right b { font-family: var(--ji-font-mono); font-size: 13px; color: var(--ji-accent); }
.oc-btn.primary { background: var(--ji-ink); border: 0; color: #faf9f5; }
.oc-btn.primary:hover { background: var(--ji-accent); }

.winner-banner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 24px;
  padding: 28px 34px;
  border-radius: 12px;
  background: #141413;
  color: #faf9f5;
  margin-bottom: 22px;
  flex-wrap: wrap;
}
.wb-badge { display: inline-flex; align-items: center; gap: 7px; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; color: #f4b084; margin-bottom: 8px; letter-spacing: 0.06em; }
.wb-left h2 { margin: 0 0 6px; font-family: var(--ji-font-serif); font-size: 26px; font-weight: 500; }
.wb-left p { margin: 0; font-size: 14.5px; color: #c2bfb6; }
.wb-left p strong { color: #ffffff; font-variant-numeric: tabular-nums; }
.wb-score { text-align: center; padding: 14px 26px; border-radius: 8px; background: rgba(201,100,66,0.18); border: 1px solid rgba(244,176,132,0.4); }
.wb-score strong { display: block; font-size: 44px; font-weight: 600; line-height: 1; color: #f4b084; font-variant-numeric: tabular-nums; letter-spacing: -0.03em; }
.wb-score span { display: block; margin-top: 4px; font-size: 12px; color: #e2e1db; }

.chart-card {
  padding: 26px 28px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  margin-bottom: 24px;
}
.cc-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 14px; flex-wrap: wrap; }
.cc-head h3 { margin: 0; font-size: 18px; font-weight: 600; color: var(--ji-ink); }
.cc-head span { font-size: 13px; color: var(--ji-text-tertiary); }
.cc-canvas { width: 100%; height: 380px; }

.offer-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(336px, 1fr)); gap: 20px; }
.offer-card {
  padding: 22px 24px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.offer-card.best { border-top: 3px solid var(--ji-accent); border-color: rgba(201,100,66,0.45); }
.card-top { display: flex; justify-content: space-between; align-items: center; }
.card-top-actions { display: flex; align-items: center; gap: 8px; }
.score-chip { font-family: var(--ji-font-mono); font-size: 12.5px; font-weight: 700; padding: 3px 9px; border-radius: 4px; background: var(--ji-accent-soft); color: var(--ji-accent-dark); font-variant-numeric: tabular-nums; }
.share-plaza-btn { border: 1px solid rgba(201,100,66,0.28); background: var(--ji-accent-soft); color: var(--ji-accent-dark); font-size: 12px; font-weight: 600; padding: 4px 10px; border-radius: 5px; cursor: pointer; }
.share-plaza-btn:hover { background: var(--ji-accent); color: #fff; }
.del-btn { width: 30px; height: 30px; border-radius: 6px; border: 0; background: transparent; color: var(--ji-text-tertiary); cursor: pointer; display: inline-flex; align-items: center; justify-content: center; }
.del-btn:hover { background: #fef2f2; color: #b91c1c; }

/* 置顶巨幅结论区 */
.result-hero {
  padding: 16px 18px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.rh-main span { display: block; font-size: 12px; color: var(--ji-text-secondary); margin-bottom: 3px; }
.rh-main strong { display: block; font-size: 30px; font-weight: 600; letter-spacing: -0.03em; line-height: 1.05; color: var(--ji-accent); font-variant-numeric: tabular-nums; }
.rh-sub { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; padding-top: 10px; border-top: 1px solid var(--ji-border); }
.rh-sub span { display: block; font-size: 12px; color: var(--ji-text-tertiary); }
.rh-sub b { display: block; font-size: 16px; font-weight: 600; color: var(--ji-ink); font-variant-numeric: tabular-nums; margin-top: 2px; }
.rh-sub b.teal { color: var(--ji-emerald); }

.field-row { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.field-group label { display: block; font-size: 12.5px; font-weight: 500; color: var(--ji-text-secondary); margin-bottom: 4px; }

.slider-box { padding: 10px 14px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); }
.slider-box > div { display: grid; grid-template-columns: 74px 1fr; align-items: center; gap: 10px; font-size: 12.5px; color: var(--ji-text-secondary); }
.slider-box b { color: var(--ji-ink); font-variant-numeric: tabular-nums; }

.summary-panel { padding: 12px 14px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); display: flex; flex-direction: column; gap: 6px; }
.sp-row { display: flex; justify-content: space-between; font-size: 13px; color: var(--ji-text-secondary); font-variant-numeric: tabular-nums; }
.sp-row strong { color: var(--ji-ink); }
</style>
