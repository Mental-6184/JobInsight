<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { useAuthStore } from '@/stores/auth'
import { getCompanyShowcaseApi, getStatsOverviewApi } from '@/api/stats'
import { getAmapKey, loadAmap } from '@/utils/amap'
import { formatLocation } from '@/utils/format'
import { detectIpGeo, type IpGeoInfo } from '@/utils/ipGeo'
import BrandLogo from '@/components/BrandLogo.vue'
import type { CompanyShowcaseItem, StatsOverviewVO } from '@/types/api'

const router = useRouter()
const authStore = useAuthStore()

const bgMapEl = ref<HTMLElement | null>(null)
const amapBgEl = ref<HTMLElement | null>(null)
const amapReady = ref(false)
const overview = ref<StatsOverviewVO | null>(null)
const ipInfo = ref<IpGeoInfo | null>(null)
const showcaseCompanies = ref<CompanyShowcaseItem[]>([])
const activeCompanyIdx = ref(0)

// 实景模拟演播室状态（4 大核心工作流动态模拟演示）
const demoPlaying = ref(true)
const activeDemoScene = ref(0)
const demoProgress = ref(0)
const demoScenes = [
  {
    id: 'feishu',
    step: '01',
    title: '飞书双表采集 & 外链正文抽取',
    subtitle: '并发解析多维表超链接、公众号推文与官网 JD，自动提取薪资与截止时间',
    durationMs: 4500
  },
  {
    id: 'heatmap',
    step: '02',
    title: '高德真实路网 & 省市平滑下钻',
    subtitle: '标准路网 / 暗夜 / 卫星三底图叠加半透明热力，省份下钻直达城市集群',
    durationMs: 4500
  },
  {
    id: 'nearby',
    step: '03',
    title: 'IP 地理定位 & 附近岗位推送',
    subtitle: '实时识别出口 IP、归属省市与运营商，优先推荐当前城市在招机会',
    durationMs: 4500
  },
  {
    id: 'agent',
    step: '04',
    title: '多专职 AI Agent 匹配与防幻觉引用',
    subtitle: '基于授权真实数据库流式诊断契合度，附带官方直投链接与准备清单',
    durationMs: 4500
  }
]

const animatedJobs = ref(0)
const animatedCompanies = ref(0)
const animatedCities = ref(0)

let mapChart: echarts.ECharts | null = null
let amapInstance: any = null
let amapMarker: any = null
let rotateTimer = 0
let demoTimer = 0
let revealObserver: IntersectionObserver | null = null

const fallbackShowcase: CompanyShowcaseItem[] = [
  { companyId: 1, companyName: '华为技术有限公司', companyType: '民营企业', industry: '电子/通信/半导体', city: '深圳', province: '广东省', lng: 114.0579, lat: 22.5431, activeJobCount: 42 },
  { companyId: 2, companyName: '中国工商银行总行', companyType: '银行', industry: '金融/银行/保险', city: '北京', province: '北京市', lng: 116.4074, lat: 39.9042, activeJobCount: 28 },
  { companyId: 3, companyName: '阿里巴巴集团', companyType: '民营企业', industry: '互联网/AI/软件', city: '杭州', province: '浙江省', lng: 120.1551, lat: 30.2741, activeJobCount: 35 },
  { companyId: 4, companyName: '中科云谷科技有限公司', companyType: '民营企业', industry: '机械/制造/工业', city: '上海', province: '上海市', lng: 121.4737, lat: 31.2304, activeJobCount: 19 },
  { companyId: 5, companyName: '中国电子科技集团', companyType: '央国企', industry: '电子/通信/半导体', city: '成都', province: '四川省', lng: 104.0665, lat: 30.5723, activeJobCount: 31 },
  { companyId: 6, companyName: '长鑫存储技术有限公司', companyType: '民营企业', industry: '电子/通信/半导体', city: '合肥', province: '安徽省', lng: 117.2272, lat: 31.8206, activeJobCount: 22 }
]

// 对展示公司按城市去重优先排序，确保圆点按钮展示多元城市
const companiesList = computed(() => {
  const src = showcaseCompanies.value.length ? showcaseCompanies.value : fallbackShowcase
  const seen = new Set<string>()
  const uniqueCityFirst: CompanyShowcaseItem[] = []
  const rest: CompanyShowcaseItem[] = []
  for (const c of src) {
    if (c.city && !seen.has(c.city)) {
      seen.add(c.city)
      uniqueCityFirst.push(c)
    } else {
      rest.push(c)
    }
  }
  return [...uniqueCityFirst, ...rest]
})

const activeCompany = computed(() => {
  const list = companiesList.value
  return list[activeCompanyIdx.value % list.length]
})

function countUp(target: number, setter: (v: number) => void, duration = 900) {
  const start = performance.now()
  const step = (now: number) => {
    const progress = Math.min(1, (now - start) / duration)
    const eased = 1 - Math.pow(1 - progress, 3)
    setter(Math.round(target * eased))
    if (progress < 1) requestAnimationFrame(step)
  }
  requestAnimationFrame(step)
}

function goFeature(path: string) {
  if (authStore.isAuthenticated) {
    router.push(path)
  } else {
    router.push({ path: '/login', query: { redirect: path } })
  }
}

async function initBackgroundGeoMap() {
  const key = getAmapKey()
  if (key && amapBgEl.value) {
    try {
      const AMap = await loadAmap()
      amapInstance = new AMap.Map(amapBgEl.value, {
        zoom: 5,
        center: [108.5, 34.2],
        mapStyle: 'amap://styles/darkblue',
        dragEnable: false,
        zoomEnable: false,
        doubleClickZoom: false,
        showLabel: true
      })
      amapReady.value = true
      syncActiveCompanyOnMap()
      return
    } catch {
      amapReady.value = false
    }
  }

  if (!bgMapEl.value) return
  try {
    const resp = await fetch('/geo/china.json')
    if (!resp.ok) return
    const geoJson = await resp.json()
    echarts.registerMap('china_landing', geoJson)
    mapChart = echarts.init(bgMapEl.value)
    renderEchartsGeoBackground()
  } catch {
    // ignore
  }
}

function renderEchartsGeoBackground() {
  if (!mapChart) return
  const list = companiesList.value
  const current = activeCompany.value

  const scatterPts = list.map((c) => ({
    name: `${c.companyName} (${c.city})`,
    value: [Number(c.lng), Number(c.lat), c.activeJobCount]
  }))

  const activePt = current
    ? [
        {
          name: `${current.companyName} · ${current.city}`,
          value: [Number(current.lng), Number(current.lat), current.activeJobCount]
        }
      ]
    : []

  // 生成从北京/上海中心到当前轮播公司的轨迹飞线，让高德地理动效清晰醒目
  const flightLines = current
    ? list
        .filter((c) => c.city !== current.city)
        .slice(0, 4)
        .map((c) => ({
          coords: [
            [Number(c.lng), Number(c.lat)],
            [Number(current.lng), Number(current.lat)]
          ]
        }))
    : []

  mapChart.setOption({
    animationDurationUpdate: 850,
    animationEasingUpdate: 'cubicInOut',
    geo: {
      map: 'china_landing',
      roam: false,
      zoom: 1.38,
      center: current ? [Number(current.lng) - 7, Number(current.lat) + 1] : [103, 35.5],
      itemStyle: {
        areaColor: '#162b4d',
        borderColor: 'rgba(96, 165, 250, 0.52)',
        borderWidth: 1.2,
        shadowColor: 'rgba(37, 99, 235, 0.25)',
        shadowBlur: 14
      },
      label: {
        show: true,
        fontSize: 9.5,
        color: 'rgba(191, 219, 254, 0.55)',
        formatter: (p: any) => String(p.name || '').replace(/省|市|自治区|回族|维吾尔|壮族|特别行政区/g, '')
      },
      emphasis: { disabled: true },
      silent: true
    },
    series: [
      {
        type: 'lines',
        coordinateSystem: 'geo',
        zlevel: 2,
        effect: { show: true, period: 3.2, trailLength: 0.35, color: '#34d399', symbolSize: 4 },
        lineStyle: { color: 'rgba(56, 189, 248, 0.28)', width: 1.4, curveness: 0.26 },
        data: flightLines,
        silent: true
      },
      {
        type: 'scatter',
        coordinateSystem: 'geo',
        zlevel: 3,
        symbolSize: 8,
        itemStyle: {
          color: '#60a5fa',
          borderColor: 'rgba(255,255,255,0.6)',
          borderWidth: 1,
          shadowBlur: 10,
          shadowColor: 'rgba(96, 165, 250, 0.8)'
        },
        data: scatterPts,
        silent: true
      },
      {
        type: 'effectScatter',
        coordinateSystem: 'geo',
        zlevel: 4,
        rippleEffect: { brushType: 'stroke', scale: 5.5, period: 2.2 },
        symbolSize: 18,
        itemStyle: {
          color: '#34d399',
          borderColor: '#ffffff',
          borderWidth: 2.5,
          shadowBlur: 22,
          shadowColor: 'rgba(52, 211, 153, 0.95)'
        },
        label: {
          show: true,
          position: 'top',
          distance: 10,
          formatter: (p: any) => p.name,
          color: '#ffffff',
          backgroundColor: 'rgba(15, 23, 42, 0.85)',
          borderColor: 'rgba(52, 211, 153, 0.5)',
          borderWidth: 1,
          borderRadius: 8,
          padding: [5, 10],
          fontSize: 11.5,
          fontWeight: 600
        },
        data: activePt,
        silent: true
      }
    ]
  })
}

function syncActiveCompanyOnMap() {
  const c = activeCompany.value
  if (!c) return
  if (amapInstance && amapReady.value) {
    const pos = [Number(c.lng), Number(c.lat)]
    amapInstance.setZoomAndCenter(7, pos, false, 700)
    const AMap = (window as any).AMap
    if (AMap) {
      if (amapMarker) amapInstance.remove(amapMarker)
      amapMarker = new AMap.Marker({ position: pos, title: c.companyName })
      amapInstance.add(amapMarker)
    }
  } else {
    renderEchartsGeoBackground()
  }
}

function selectShowcaseIdx(idx: number) {
  activeCompanyIdx.value = idx
  syncActiveCompanyOnMap()
}

function selectDemoScene(idx: number) {
  activeDemoScene.value = idx
  demoProgress.value = 0
}

function toggleDemoPlay() {
  demoPlaying.value = !demoPlaying.value
}

function handleResize() {
  mapChart?.resize()
}

const timelineSteps = [
  { num: '01', title: '多源自动聚合', desc: '飞书双表爬虫与推广员外链抓取双管齐下，每日自动清洗入库并标注真实核验日期。' },
  { num: '02', title: '地理坐标雷达', desc: '为每家单位匹配省市经纬度，通过全国热力与省内城市下钻看清各区位真实供需比。' },
  { num: '03', title: '数据决策分析', desc: '对比城市岗位密度与平均薪资水位，一键筛出免笔试、国央企与高匹配核心技术岗。' },
  { num: '04', title: 'AI 诊断与追踪', desc: '多专职 Agent 评估简历匹配分并生成提升建议，配合个人看板全程追踪笔面试排期。' }
]

const painComparisons = [
  {
    beforeTitle: '碎片化表格翻找',
    beforeDesc: '几十个群聊与只读飞书表散落各处，字段杂乱、重复严重，人工筛查耗时耗力。',
    afterTitle: '多源自动采集与去重清洗',
    afterDesc: '飞书多维表格爬虫 + 推广员链接一键抓取，自动抽取薪资、城市、专业与截止日期。'
  },
  {
    beforeTitle: '海量点位重叠失真',
    beforeDesc: '几千条招聘数据全堆在地图散点上，密密麻麻互相遮挡，根本看不清就业热区。',
    afterTitle: '平滑地理热力 + 省内下钻',
    afterDesc: '类谷歌地图的顺滑缩放与省份热力着色，点击省份平滑聚焦市级集群气泡与岗位明细。'
  },
  {
    beforeTitle: '盲目海投缺乏反馈',
    beforeDesc: '不知道简历与岗位的差距在哪，投递几十家公司后进度混乱、错过笔面试。',
    afterTitle: '多专职 Agent + 投递全流程看板',
    afterDesc: '岗位 RAG、简历诊断、企业对比与冲刺规划四维 Agent，配合个人投递状态流转看板。'
  }
]

const features = [
  { tag: 'FEISHU SYNC', title: '多源飞书实时同步引擎', desc: '深度解析飞书多维表格与公众号/官网原文链接，精准同步最新校招、实习、央国企与事业编机会。', path: '/jobs', accent: '#1d4ed8' },
  { tag: 'GEO HEATMAP', title: '高德坐标与省市下钻地图', desc: '全国省级热力分布一览无余，悬浮呈现均薪与单位数，平滑飞行放大至省内城市气泡集群。', path: '/map', accent: '#0f766e' },
  { tag: 'DECISION BI', title: '高洞察就业决策大屏', desc: '城市机会与薪酬双维对比、企业性质结构、技术栈需求热度与点击直达岗位联动筛选。', path: '/analysis', accent: '#4f46e5' },
  { tag: 'AI AGENTS', title: '多角色 AI Agent 工作台', desc: '内置岗位检索、简历诊断、企业对比与校招规划四大 Agent，严格基于管理员授权数据库作答。', path: '/ai', accent: '#0284c7' },
  { tag: 'WORKFLOW', title: '个人收藏与投递进度看板', desc: '从待投递、已投递、笔试、面试到 Offer 全链路追踪，配合个性化订阅规则不错过好机会。', path: '/user', accent: '#d97706' },
  { tag: 'GOVERNANCE', title: '推广员录入与管理员治理', desc: '粘贴链接一键抓取填充字段，管理员可配置 AI 模型接入、数据库权限分配与全链路审计。', path: '/admin/jobs', accent: '#be185d' }
]

onMounted(async () => {
  window.addEventListener('resize', handleResize)

  // 注册向下滑动时动态显现观察器
  revealObserver = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add('is-visible')
          // 仅在首次向下滑入视口时播放入场动效；翻上去再滑下来保持稳定不再重复播放
          revealObserver?.unobserve(entry.target)
        }
      })
    },
    { threshold: 0.14, rootMargin: '0px 0px -36px 0px' }
  )
  document.querySelectorAll('.ji-reveal').forEach((el) => revealObserver?.observe(el))

  // 静默探测访客出口 IP 与地理位置
  detectIpGeo(false).then((info) => {
    ipInfo.value = info
  })

  try {
    const [ov, showcase] = await Promise.all([
      getStatsOverviewApi(),
      getCompanyShowcaseApi(45).catch(() => [])
    ])
    overview.value = ov
    if (Array.isArray(showcase) && showcase.length) {
      showcaseCompanies.value = showcase
    }
    countUp(ov.activeJobs || ov.totalJobs || 0, (v) => (animatedJobs.value = v))
    countUp(ov.totalCompanies || 0, (v) => (animatedCompanies.value = v))
    countUp(ov.totalCities || 0, (v) => (animatedCities.value = v))
  } catch {
    // ignore
  }

  await initBackgroundGeoMap()
  rotateTimer = window.setInterval(() => {
    const len = companiesList.value.length
    if (len > 1) {
      activeCompanyIdx.value = (activeCompanyIdx.value + 1) % len
      syncActiveCompanyOnMap()
    }
  }, 3000)

  // 产品演播室进度条驱动
  demoTimer = window.setInterval(() => {
    if (!demoPlaying.value) return
    demoProgress.value += 2
    if (demoProgress.value >= 100) {
      demoProgress.value = 0
      activeDemoScene.value = (activeDemoScene.value + 1) % demoScenes.length
    }
  }, 90)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  window.clearInterval(rotateTimer)
  window.clearInterval(demoTimer)
  revealObserver?.disconnect()
  mapChart?.dispose()
  amapInstance?.destroy?.()
})
</script>

<template>
  <div class="landing-page">
    <!-- Hero：清晰高德地图背景 + 飞线追踪 + 实时企业轮播 -->
    <section class="hero-stage">
      <div ref="amapBgEl" class="amap-bg-layer" :class="{ active: amapReady }" aria-hidden="true" />
      <div v-show="!amapReady" ref="bgMapEl" class="echarts-geo-bg" aria-hidden="true" />
      <div class="hero-scrim" aria-hidden="true" />

      <div class="ji-container hero-inner">
        <div class="hero-left">
          <div class="hero-pill">
            <span class="live-dot" />
            <span>JOBINSIGHT · 职析校招数据智能平台</span>
          </div>

          <h1 class="hero-h1">
            让每一份校招努力<br />
            <span>都有真实数据指引</span>
          </h1>

          <p class="hero-lead">
            <strong>JobInsight（职析）</strong> 面向高校应届生与校招运营团队，深度打通飞书多维表格、企业网申官网与高德地理坐标。通过省市下钻热力地图、就业决策大屏与多专职 AI Agent，助你精准锁定理想 Offer。
          </p>

          <div class="hero-cta">
            <template v-if="!authStore.isAuthenticated">
              <button type="button" class="btn-primary" @click="router.push('/register')">
                免费注册 · 开启探索 <span>→</span>
              </button>
              <button type="button" class="btn-outline" @click="router.push('/login')">
                账号登录
              </button>
            </template>
            <template v-else>
              <button type="button" class="btn-primary" @click="router.push('/explore')">
                进入求职工作台 <span>→</span>
              </button>
              <button type="button" class="btn-outline" @click="router.push('/map')">
                打开热力地图
              </button>
            </template>
          </div>

          <div class="hero-stats">
            <div class="hs-item">
              <strong>{{ animatedJobs }}+</strong>
              <span>核验在招校招岗位</span>
            </div>
            <div class="hs-div" />
            <div class="hs-item">
              <strong>{{ animatedCompanies }}+</strong>
              <span>重点覆盖招聘单位</span>
            </div>
            <div class="hs-div" />
            <div class="hs-item">
              <strong>{{ animatedCities }}+</strong>
              <span>覆盖全国核心城市</span>
            </div>
          </div>
        </div>

        <div class="hero-right">
          <div class="radar-card">
            <div class="rc-head">
              <div class="rc-brand">
                <BrandLogo :size="24" :show-badge="false" />
                <span>高德地理坐标 · 全国企业轮播</span>
              </div>
              <span class="rc-live"><i></i> LIVE</span>
            </div>

            <div v-if="activeCompany" class="rc-spotlight" :key="activeCompany.companyId">
              <div class="rc-loc-row">
                <span class="rc-pin-tag">
                  {{ formatLocation(activeCompany.province, activeCompany.city) }}
                </span>
                <span class="rc-coords">{{ Number(activeCompany.lng).toFixed(3) }}°E, {{ Number(activeCompany.lat).toFixed(3) }}°N</span>
              </div>
              <h3 class="rc-company">{{ activeCompany.companyName }}</h3>
              <div class="rc-meta">
                <span>{{ activeCompany.companyType || '校招单位' }}</span>
                <span>·</span>
                <span>{{ activeCompany.industry || '综合行业' }}</span>
                <span>·</span>
                <strong class="rc-jobs">{{ activeCompany.activeJobCount }} 个在招岗位</strong>
              </div>
            </div>

            <div class="rc-carousel-dots">
              <button
                v-for="(item, idx) in companiesList.slice(0, 8)"
                :key="item.companyId + '-' + idx"
                type="button"
                class="rc-dot-pill"
                :class="{ active: activeCompanyIdx % companiesList.length === idx }"
                @click="selectShowcaseIdx(idx)"
              >
                {{ item.city }}
              </button>
            </div>

            <button type="button" class="rc-foot-btn" @click="goFeature('/map')">
              <span>{{ authStore.isAuthenticated ? '进入全国热力地图与公司分布' : '注册登录后查看全部企业坐标与岗位' }}</span>
              <strong>立即前往 ↗</strong>
            </button>
          </div>
        </div>
      </div>

      <div class="scroll-cue">
        <span>向下滑动探索平台实景演示</span>
        <i>↓</i>
      </div>
    </section>

    <!-- 实时 IP 地理位置检测条（登录后即推送该城市附近在招岗位） -->
    <section class="ji-container ip-guest-band">
      <div class="igb-inner">
        <div class="igb-head">
          <span class="igb-dot" />
          <strong>当前网络与 IP 地理定位</strong>
        </div>
        <div class="igb-cells">
          <span>出口 IP <code>{{ ipInfo?.ip || '正在探测…' }}</code></span>
          <span>归属 <b>{{ ipInfo ? (`${ipInfo.country || ''} ${ipInfo.province || ''} ${ipInfo.city || ''}`.trim() || '未知') : '定位中' }}</b></span>
          <span v-if="ipInfo?.isp">运营商 <b>{{ ipInfo.isp }}</b></span>
          <span v-if="ipInfo?.asn">ASN <b>{{ ipInfo.asn }}</b></span>
          <span v-if="ipInfo?.lng && ipInfo?.lat">坐标 <b>{{ ipInfo.lng.toFixed(2) }}°E, {{ ipInfo.lat.toFixed(2) }}°N</b></span>
        </div>
        <button type="button" class="igb-cta" @click="router.push('/register')">
          注册后优先推送附近岗位 →
        </button>
      </div>
    </section>

    <!-- 板块 1：交互式产品视频演播室（动态模拟真实操作画面） -->
    <section class="ji-container section-space ji-reveal">
      <div class="section-center">
        <span class="sec-eyebrow">INTERACTIVE PRODUCT REEL</span>
        <h2>平台实景功能动态演播</h2>
        <p>沉浸式预览 JobInsight 如何打通「数据抓取 → 地图下钻 → AI 匹配」三大核心校招工作流。</p>
      </div>

      <div class="video-theatre">
        <div class="vt-toolbar">
          <div class="vt-dots"><i /><i /><i /></div>
          <div class="vt-title">JobInsight 2026 · 交互演播室 ({{ demoScenes[activeDemoScene].title }})</div>
          <button type="button" class="vt-play-btn" @click="toggleDemoPlay">
            {{ demoPlaying ? '⏸ 暂停演示' : '▶ 继续播放' }}
          </button>
        </div>

        <!-- 模拟动态视频画面舞台 -->
        <div class="vt-stage">
          <!-- 场景 1：飞书爬虫 + 链接抽取动态演示 -->
          <div v-if="activeDemoScene === 0" class="scene-box scene-sync">
            <div class="sb-col-left">
              <div class="sb-tag">STEP 01 · 数据源网络层同步</div>
              <h3>飞书双表 + 公众号推文毫秒解析</h3>
              <p>自动绕过前端渲染瓶颈，并发拉取 Gzip 字段并抽取城市、月薪、截止日期与内推码。</p>
              <div class="sb-log-stream">
                <div class="log-row ok">✓ [FEISHU] 表一/表二共拉取 5,536 条 2026-10+ 校招记录</div>
                <div class="log-row ok">✓ [NLP] 自动识别城市与 34 省标准行政区划坐标</div>
                <div class="log-row active">⟳ [EXTRACT] 正在抓取外链正文并生成技能图谱...</div>
              </div>
            </div>
            <div class="sb-col-right">
              <div class="mock-card">
                <div class="mc-row"><span>解析状态</span><em class="mc-badge">SUCCESS · 98% 字段完整</em></div>
                <div class="mc-fields">
                  <div><label>招聘企业</label><strong>华为技术有限公司</strong></div>
                  <div><label>工作地点</label><strong>深圳 · 杭州 · 北京</strong></div>
                  <div><label>参考薪酬</label><strong>22K-35K · 15薪</strong></div>
                  <div><label>福利亮点</label><strong>免笔试 · 人才补贴 · 六险二金</strong></div>
                </div>
              </div>
            </div>
          </div>

          <!-- 场景 2：地图热力与省市平滑下钻模拟 -->
          <div v-else-if="activeDemoScene === 1" class="scene-box scene-map">
            <div class="sb-col-left">
              <div class="sb-tag">STEP 02 · GEO HEATMAP RADAR</div>
              <h3>全国省份热力与城市集群下钻</h3>
              <p>先以省级热力纵览全国机会密度，点击任意省份平滑飞入省内市级气泡分布，千级岗位不重叠。</p>
              <div class="sb-city-bars">
                <div><span>北京</span><i><b style="width: 92%" /></i><em>2,568 岗</em></div>
                <div><span>上海</span><i><b style="width: 68%" /></i><em>1,458 岗</em></div>
                <div><span>深圳</span><i><b style="width: 48%" /></i><em>795 岗</em></div>
                <div><span>杭州</span><i><b style="width: 34%" /></i><em>392 岗</em></div>
              </div>
            </div>
            <div class="sb-col-right">
              <div class="mock-radar-vis">
                <div class="mrv-ring r1" />
                <div class="mrv-ring r2" />
                <div class="mrv-pin p1">广东省 · 830岗</div>
                <div class="mrv-pin p2">北京市 · 2568岗</div>
                <div class="mrv-pin p3">浙江省 · 491岗</div>
                <div class="mrv-center">高德坐标集群引擎</div>
              </div>
            </div>
          </div>

          <!-- 场景 3：IP 定位与附近推荐动态模拟 -->
          <div v-else-if="activeDemoScene === 2" class="scene-box scene-ip">
            <div class="sb-col-left">
              <div class="sb-tag">STEP 03 · REALTIME IP GEOLOCATION</div>
              <h3>自动识别当前位置与网络环境</h3>
              <p>实时探测访客出口 IP、归属省市、运营商与 ASN，优先推送同城在招机会，支持手动切换城市。</p>
              <div class="sb-log-stream">
                <div class="log-row ok">✓ [IP-GEO] 出口 IP：{{ ipInfo?.ip || '检测完成' }}</div>
                <div class="log-row ok">✓ [LOCATION] {{ ipInfo ? `${ipInfo.province} ${ipInfo.city}`.trim() : '北京 / 上海 / 深圳' }} · {{ ipInfo?.isp || '电信/联通/移动' }}</div>
                <div class="log-row active">⟳ [MATCH] 已匹配当前区域最新核验在招岗位</div>
              </div>
            </div>
            <div class="sb-col-right">
              <div class="mock-card">
                <div class="mc-row"><span>网络探测结果</span><em class="mc-badge">LIVE DETECTED</em></div>
                <div class="mc-fields">
                  <div><label>出口公网 IP</label><strong>{{ ipInfo?.ip || '223.xx.xx.xx' }}</strong></div>
                  <div><label>地理归属</label><strong>{{ ipInfo?.city || '北京' }}</strong></div>
                  <div><label>运营商</label><strong>{{ ipInfo?.isp || 'China Telecom' }}</strong></div>
                  <div><label>参考坐标</label><strong>{{ ipInfo?.lng && ipInfo?.lat ? `${ipInfo.lng.toFixed(2)}°E, ${ipInfo.lat.toFixed(2)}°N` : '116.40°E, 39.90°N' }}</strong></div>
                </div>
              </div>
            </div>
          </div>

          <!-- 场景 4：AI Agent 四维诊断动态模拟 -->
          <div v-else class="scene-box scene-ai">
            <div class="sb-col-left">
              <div class="sb-tag">STEP 04 · AI MATCH &amp; RAG AGENTS</div>
              <h3>四维简历诊断 + 授权数据库防幻觉问答</h3>
              <p>逐项计算技能、学历、城市与薪资契合度，只引用真实在招库记录并直达官方网申。</p>
              <div class="ai-mock-chat">
                <div class="amc-q">“杭州有哪些 15K 以上 Java 或大模型岗位？”</div>
                <div class="amc-a">✓ 已检索授权数据库 [job, company, job_skill] → 命中 18 条真实岗位，附带直投链接与截止提醒。</div>
              </div>
            </div>
            <div class="sb-col-right">
              <div class="mock-score-card">
                <div class="msc-circle"><strong>92</strong><span>综合匹配</span></div>
                <div class="msc-bars">
                  <span>技能契合 46/50</span>
                  <span>学历条件 20/20</span>
                  <span>城市预期 15/15</span>
                </div>
              </div>
            </div>
          </div>

          <!-- 视频进度条 -->
          <div class="vt-progress-track">
            <div class="vt-progress-fill" :style="{ width: `${demoProgress}%` }" />
          </div>
        </div>

        <!-- 底部场景切换器 -->
        <div class="vt-scene-tabs">
          <button
            v-for="(sc, idx) in demoScenes"
            :key="sc.id"
            type="button"
            class="vt-scene-btn"
            :class="{ active: activeDemoScene === idx }"
            @click="selectDemoScene(idx)"
          >
            <span class="vs-step">{{ sc.step }}</span>
            <div>
              <strong>{{ sc.title }}</strong>
              <small>{{ sc.subtitle }}</small>
            </div>
          </button>
        </div>
      </div>
    </section>

    <!-- 板块 1.5：交替图文实景能力拆解（左图右文 / 右图左文） -->
    <section class="ji-container section-space">
      <div class="section-center ji-reveal">
        <span class="sec-eyebrow">PRODUCT DEEP DIVE</span>
        <h2>每一处细节，都为真实校招决策而生</h2>
        <p>将零散的飞书表格、官网公告、城市路网与 AI 推理整合成一套流畅连贯的工作台。</p>
      </div>

      <!-- 1. 左图右文：高德真实路网与热力探索 -->
      <div class="split-showcase ji-reveal">
        <div class="ss-visual ss-map-vis">
          <div class="vm-topbar">
            <span>全国路网 / 省份下钻</span>
            <div class="vm-pills"><b>标准路网</b><span>暗夜</span><span>卫星</span></div>
          </div>
          <div class="vm-road-canvas">
            <div class="vm-grid-lines" />
            <span class="vm-region r-bj">北京市 · 2,568</span>
            <span class="vm-region r-sh">上海市 · 1,458</span>
            <span class="vm-region r-sz">广东省 · 1,280</span>
            <span class="vm-region r-cd">四川省 · 420</span>
          </div>
          <div class="vm-legend">已落图 9,595 岗 · 全国/远程 741 岗 · 活跃企业 2,667 家次</div>
        </div>
        <div class="ss-copy">
          <span class="ss-tag">01 · REAL ROAD NETWORK MAP</span>
          <h3>高德真实路网底图，完整呈现周边国家与街道细节</h3>
          <p>告别悬空在空白背景上的简陋轮廓图。切换「标准路网 / 暗夜 / 卫星」三种真实底图，叠加半透明暖陶土色省份热力，点击任意省份即可平滑飞入城市集群与真实交通路网。</p>
          <ul class="ss-list">
            <li>支持防误触滚轮锁，上下浏览页面不再误缩放地图</li>
            <li>一键直达 Google 地图与高德公交/驾车通勤路线</li>
            <li>精确对账在招总计、已落图岗位与全国远程岗位数</li>
          </ul>
        </div>
      </div>

      <!-- 2. 右图左文：截止日历与岗位对比矩阵 -->
      <div class="split-showcase reverse ji-reveal">
        <div class="ss-copy">
          <span class="ss-tag">02 · DDL RADAR &amp; COMPARE MATRIX</span>
          <h3>校招截止日历提醒，多岗位一键横向对比</h3>
          <p>把零散的网申截止日期自动汇总到月度日历，点击任意日期即可筛选当天急需投递的机会；勾选 2–4 个心仪岗位，一屏直观对比薪资、学历门槛、单位性质与核心技能。</p>
          <ul class="ss-list">
            <li>月视图截止角标直击本周黄金投递窗口期</li>
            <li>底部浮动对比坞随时收纳，生成清晰横向对照表</li>
            <li>内置活跃企业热度榜与校招内推码复制专区</li>
          </ul>
        </div>
        <div class="ss-visual ss-cal-vis">
          <div class="vc-head"><strong>2026 年 12 月</strong><span>截止日历</span></div>
          <div class="vc-grid">
            <div v-for="d in [21,22,23,24,25,26,27,28,29,30,31,1,2,3]" :key="d" class="vc-day" :class="{ hot: d === 25 || d === 31 }">
              <span>{{ d }}</span>
              <i v-if="d === 25">1 截止</i>
              <i v-else-if="d === 31">2 截止</i>
            </div>
          </div>
          <div class="vc-cmp-strip">
            <span>横向对比：光大银行 vs 华为技术 vs 阿里巴巴</span>
            <b>打开矩阵 →</b>
          </div>
        </div>
      </div>

      <!-- 3. 左图右文：多专职 AI Agent 协同诊断 -->
      <div class="split-showcase ji-reveal">
        <div class="ss-visual ss-ai-vis">
          <div class="va-head"><strong>职析 AI Agents</strong><span>已授权：job · company · user_profile</span></div>
          <div class="va-trace">
            <div>✓ 身份与模块权限校验通过（简历匹配 Agent）</div>
            <div>✓ 检索真实岗位库：命中 8 条不重复在招岗位</div>
          </div>
          <div class="va-score-row">
            <div class="va-ring"><strong>92</strong><small>匹配分</small></div>
            <div class="va-bars">
              <span>技能契合 46/50</span>
              <span>学历条件 20/20</span>
              <span>城市匹配 15/15</span>
            </div>
          </div>
        </div>
        <div class="ss-copy">
          <span class="ss-tag">03 · MULTI-AGENT GOVERNANCE</span>
          <h3>4 大专职 AI Agent，严控幻觉与数据权限</h3>
          <p>支持岗位 RAG 检索、简历匹配诊断、企业横向对比与校招冲刺规划。管理员可在后台动态增删模型密钥，精细勾选每个 Agent 可访问的真实数据库范围。</p>
          <ul class="ss-list">
            <li>流式输出完整执行轨迹 Trace 与真实岗位引用卡片</li>
            <li>所有推荐均来自 MySQL 真实核验库，杜绝虚构岗位</li>
            <li>无外部 API Key 时自动启用本地规则引擎平稳降级</li>
          </ul>
        </div>
      </div>

      <!-- 4. 右图左文：拖拽投递看板与 16 款头像工坊 -->
      <div class="split-showcase reverse ji-reveal">
        <div class="ss-copy">
          <span class="ss-tag">04 · KANBAN &amp; PROFILE STUDIO</span>
          <h3>拖拽式投递进度看板，搭配 16 款个性化头像工坊</h3>
          <p>将每条校招申请变成直观的 5 列进度卡片，从待投递一路拖拽到笔试、面试与 Offer，随时记录面试复盘笔记；同时提供 4 大系列共 16 款原创矢量头像实时预览同步。</p>
          <ul class="ss-list">
            <li>跨列拖拽即时保存状态，复盘笔记记录面试高频问题</li>
            <li>画像完整度进度条实时引导完善，提升 AI 匹配分精度</li>
            <li>内置网络环境与 IP 定位诊断卡，随时核查所在城市</li>
          </ul>
        </div>
        <div class="ss-visual ss-kb-vis">
          <div class="vk-cols">
            <div class="vk-col"><b>待投递</b><div class="vk-card">字节跳动 · 后端</div><div class="vk-card">招行总行 · 管培</div></div>
            <div class="vk-col"><b>面试中</b><div class="vk-card active">华为技术 · 研发<small>复盘已记录</small></div></div>
            <div class="vk-col"><b>已 Offer</b><div class="vk-card done">阿里巴巴 · AI 工程</div></div>
          </div>
          <div class="vk-avatars">
            <span class="av1" /><span class="av2" /><span class="av3" /><span class="av4" />
            <small>16 款原创头像风格实时切换</small>
          </div>
        </div>
      </div>
    </section>

    <!-- 板块 2：校招全流程赋能时间线（流式一体化展示） -->
    <section class="ji-container section-space ji-reveal">
      <div class="section-center">
        <span class="sec-eyebrow">END-TO-END WORKFLOW</span>
        <h2>从信息采集到拿下 Offer 的四步闭环</h2>
        <p>打破信息差，让校招准备的每一步都有清晰抓手。</p>
      </div>
      <div class="timeline-flow">
        <div v-for="st in timelineSteps" :key="st.num" class="tf-step">
          <span class="tf-num">{{ st.num }}</span>
          <h4>{{ st.title }}</h4>
          <p>{{ st.desc }}</p>
        </div>
      </div>
    </section>

    <!-- 板块 3：痛点对比与核心能力 -->
    <section class="ji-container section-space ji-reveal">
      <div class="section-center">
        <span class="sec-eyebrow">WHY JOBINSIGHT</span>
        <h2>用工程化方案终结校招信息焦虑</h2>
      </div>

      <div class="compare-grid">
        <div v-for="item in painComparisons" :key="item.afterTitle" class="compare-card">
          <div class="cmp-before">
            <span class="cmp-tag bad">传统痛点</span>
            <h4>{{ item.beforeTitle }}</h4>
            <p>{{ item.beforeDesc }}</p>
          </div>
          <div class="cmp-after">
            <span class="cmp-tag good">职析方案</span>
            <h4>{{ item.afterTitle }}</h4>
            <p>{{ item.afterDesc }}</p>
          </div>
        </div>
      </div>
    </section>

    <section class="ji-container section-space ji-reveal">
      <div class="section-center">
        <span class="sec-eyebrow">CORE CAPABILITIES</span>
        <h2>六大核心功能，注册登录后全面解锁</h2>
      </div>

      <div class="bento-grid">
        <div v-for="f in features" :key="f.title" class="bento-item" @click="goFeature(f.path)">
          <div class="bi-top">
            <span class="bi-tag" :style="{ color: f.accent }">{{ f.tag }}</span>
            <span class="bi-pill">{{ authStore.isAuthenticated ? '立即使用 ↗' : '登录后可用' }}</span>
          </div>
          <h3>{{ f.title }}</h3>
          <p>{{ f.desc }}</p>
        </div>
      </div>
    </section>

    <section class="ji-container cta-section ji-reveal">
      <div class="cta-banner">
        <div>
          <span class="cta-eyebrow">START YOUR JOURNEY</span>
          <h2>准备好开启数据驱动的校招季了吗？</h2>
          <p>30 秒完成免费注册，立即解锁全国省市热力地图、高洞察就业大屏与 AI 校招 Agent。</p>
        </div>
        <div class="cta-actions">
          <template v-if="!authStore.isAuthenticated">
            <button type="button" class="cta-btn-white" @click="router.push('/register')">免费注册 →</button>
            <button type="button" class="cta-btn-ghost" @click="router.push('/login')">已有账号登录</button>
          </template>
          <button v-else type="button" class="cta-btn-white" @click="router.push('/explore')">进入求职工作台 →</button>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.landing-page {
  padding-bottom: 84px;
}
.hero-stage {
  position: relative;
  overflow: hidden;
  color: #ffffff;
  background: #0a1428;
  padding: 46px 0 36px;
}
.amap-bg-layer,
.echarts-geo-bg {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
  z-index: 0;
}
.amap-bg-layer { opacity: 0; transition: opacity 0.5s ease; }
.amap-bg-layer.active { opacity: 0.72; }
.echarts-geo-bg { opacity: 0.96; }

/* 仅左侧文字下方柔化遮罩，右半边高德地图清晰透出 */
.hero-scrim {
  position: absolute;
  inset: 0;
  z-index: 1;
  background: linear-gradient(
    95deg,
    rgba(10, 20, 40, 0.88) 0%,
    rgba(10, 20, 40, 0.62) 45%,
    rgba(10, 20, 40, 0.24) 100%
  );
  pointer-events: none;
}
.hero-inner {
  position: relative;
  z-index: 2;
  display: grid;
  grid-template-columns: 1.06fr 0.94fr;
  gap: 44px;
  align-items: center;
}
.hero-left,
.hero-right {
  min-width: 0;
}
.hero-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 7px 14px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.1);
  border: 1px solid rgba(255, 255, 255, 0.18);
  color: #e0f2fe;
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.06em;
  margin-bottom: 20px;
}
.live-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #34d399;
  animation: jiPulseRing 2s infinite;
}
.hero-h1 {
  margin: 0 0 18px;
  font-size: clamp(36px, 4.3vw, 54px);
  line-height: 1.16;
  letter-spacing: -0.03em;
  font-weight: 700;
}
.hero-h1 span {
  color: #e2a286;
}
.hero-lead {
  margin: 0 0 28px;
  font-size: 15.5px;
  line-height: 1.8;
  color: #dbeafe;
  max-width: 560px;
}
.hero-lead strong { color: #ffffff; }
.hero-cta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 32px;
}
.btn-primary {
  height: 48px;
  padding: 0 28px;
  border-radius: 999px;
  border: 0;
  background: #fcfbf8;
  color: #1c1917;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  transition: transform 0.2s ease, box-shadow 0.2s ease;
}
.btn-primary:hover {
  transform: translateY(-2px);
  box-shadow: 0 12px 28px rgba(255, 255, 255, 0.22);
}
.btn-outline {
  height: 48px;
  padding: 0 24px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.32);
  background: rgba(255, 255, 255, 0.1);
  color: #ffffff;
  font-size: 14.5px;
  font-weight: 500;
  cursor: pointer;
}
.btn-outline:hover { background: rgba(255, 255, 255, 0.2); }
.hero-stats { display: flex; align-items: center; gap: 24px; flex-wrap: wrap; }
.hs-item strong { display: block; font-size: 28px; font-weight: 700; color: #ffffff; font-variant-numeric: tabular-nums; }
.hs-item span { font-size: 12px; color: #cbd5e1; }
.hs-div { width: 1px; height: 34px; background: rgba(255, 255, 255, 0.18); }

.radar-card {
  padding: 20px;
  border-radius: 28px;
  background: rgba(15, 23, 42, 0.68);
  backdrop-filter: blur(18px) saturate(160%);
  border: 1px solid rgba(255, 255, 255, 0.18);
  box-shadow: 0 28px 64px rgba(0, 0, 0, 0.38);
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.rc-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; }
.rc-brand { display: inline-flex; align-items: center; gap: 8px; font-size: 12.5px; font-weight: 600; color: #e2e8f0; }
.rc-live { display: inline-flex; align-items: center; gap: 5px; font-size: 10.5px; font-weight: 700; padding: 3px 10px; border-radius: 999px; background: rgba(16, 185, 129, 0.2); color: #34d399; }
.rc-live i { width: 6px; height: 6px; border-radius: 50%; background: #34d399; }
.rc-spotlight {
  padding: 18px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.14);
  animation: jiFadeUp 0.35s ease;
  min-width: 0;
}
.rc-loc-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; margin-bottom: 10px; flex-wrap: wrap; }
.rc-pin-tag { font-size: 12px; font-weight: 600; padding: 3px 10px; border-radius: 999px; background: rgba(52, 211, 153, 0.2); color: #6ee7b7; }
.rc-coords { font-size: 11px; font-family: ui-monospace, SFMono-Regular, monospace; color: #cbd5e1; }
.rc-company { margin: 0 0 8px; font-size: 19px; font-weight: 700; color: #ffffff; word-break: break-word; }
.rc-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; font-size: 12.5px; color: #cbd5e1; }
.rc-jobs { color: #93c5fd; font-weight: 600; }
.rc-carousel-dots { display: flex; flex-wrap: wrap; gap: 6px; }
.rc-dot-pill {
  border: 1px solid rgba(255, 255, 255, 0.16);
  background: rgba(255, 255, 255, 0.06);
  color: #cbd5e1;
  font-size: 11.5px;
  padding: 4px 11px;
  border-radius: 999px;
  cursor: pointer;
}
.rc-dot-pill.active, .rc-dot-pill:hover { background: #fcfbf8; color: #1c1917; border-color: #fcfbf8; font-weight: 600; }
.rc-foot-btn {
  width: 100%;
  padding: 12px 16px;
  border-radius: 999px;
  border: 1px solid rgba(147, 197, 253, 0.3);
  background: rgba(37, 99, 235, 0.28);
  color: #ffffff;
  font-size: 12.5px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  cursor: pointer;
}
.scroll-cue {
  position: relative;
  z-index: 2;
  margin-top: 34px;
  text-align: center;
  font-size: 12px;
  color: rgba(226, 232, 240, 0.72);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}
.scroll-cue i {
  font-style: normal;
  animation: bounceCue 1.8s infinite;
}
@keyframes bounceCue {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(5px); }
}

/* 实景模拟演播室（视频演示区） */
.section-space { padding-top: 76px; }
.section-center { text-align: center; max-width: 680px; margin: 0 auto 36px; }
.sec-eyebrow { display: inline-block; font-size: 11px; font-weight: 700; letter-spacing: 0.14em; color: var(--ji-primary); margin-bottom: 10px; }
.section-center h2 { margin: 0 0 12px; font-size: 32px; letter-spacing: -0.025em; color: var(--ji-ink); }
.section-center p { margin: 0; font-size: 15px; line-height: 1.75; color: var(--ji-text-secondary); }

.video-theatre {
  background: var(--ji-surface);
  border-radius: 28px;
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-md);
  overflow: hidden;
}
.vt-toolbar {
  padding: 14px 22px;
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  background: var(--ji-surface-soft);
}
.vt-dots { display: flex; gap: 6px; }
.vt-dots i { width: 10px; height: 10px; border-radius: 50%; background: #d6d3cd; }
.vt-dots i:first-child { background: #ef4444; }
.vt-dots i:nth-child(2) { background: #f59e0b; }
.vt-dots i:nth-child(3) { background: #10b981; }
.vt-title { font-size: 12.5px; font-weight: 600; color: var(--ji-text-secondary); }
.vt-play-btn {
  padding: 5px 14px;
  border-radius: 999px;
  border: 1px solid var(--ji-border);
  background: var(--ji-surface);
  color: var(--ji-ink);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.vt-stage {
  position: relative;
  padding: 36px 40px 44px;
  background: linear-gradient(135deg, #171923 0%, #111827 100%);
  color: #ffffff;
  min-height: 310px;
}
.scene-box {
  display: grid;
  grid-template-columns: 1.1fr 0.9fr;
  gap: 32px;
  align-items: center;
  animation: jiFadeUp 0.4s ease;
}
.sb-tag {
  display: inline-block;
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.12em;
  color: #6ee7b7;
  margin-bottom: 10px;
}
.scene-box h3 { margin: 0 0 10px; font-size: 24px; }
.scene-box p { margin: 0 0 18px; font-size: 14px; color: #cbd5e1; line-height: 1.7; }
.sb-log-stream { display: flex; flex-direction: column; gap: 8px; font-family: ui-monospace, SFMono-Regular, monospace; font-size: 12px; }
.log-row { padding: 8px 12px; border-radius: 10px; background: rgba(255, 255, 255, 0.06); color: #cbd5e1; }
.log-row.ok { color: #6ee7b7; }
.log-row.active { border: 1px solid rgba(96, 165, 250, 0.4); color: #93c5fd; }

.mock-card {
  padding: 20px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.14);
}
.mc-row { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; font-size: 12px; color: #cbd5e1; }
.mc-badge { font-style: normal; padding: 3px 10px; border-radius: 999px; background: rgba(16, 185, 129, 0.2); color: #34d399; font-weight: 600; }
.mc-fields { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.mc-fields label { display: block; font-size: 11px; color: #94a3b8; margin-bottom: 2px; }
.mc-fields strong { font-size: 13.5px; color: #ffffff; }

.sb-city-bars { display: flex; flex-direction: column; gap: 10px; }
.sb-city-bars > div { display: grid; grid-template-columns: 44px 1fr 68px; gap: 10px; align-items: center; font-size: 12.5px; }
.sb-city-bars i { height: 7px; border-radius: 999px; background: rgba(255, 255, 255, 0.12); overflow: hidden; }
.sb-city-bars b { display: block; height: 100%; border-radius: 999px; background: linear-gradient(90deg, #38bdf8, #3b82f6); }
.sb-city-bars em { font-style: normal; color: #93c5fd; text-align: right; }

.mock-radar-vis {
  position: relative;
  height: 210px;
  border-radius: 22px;
  background: radial-gradient(circle, rgba(37, 99, 235, 0.22) 0%, rgba(15, 23, 42, 0.7) 75%);
  border: 1px solid rgba(96, 165, 250, 0.25);
  display: grid;
  place-items: center;
  overflow: hidden;
}
.mrv-ring { position: absolute; border-radius: 50%; border: 1px dashed rgba(96, 165, 250, 0.4); animation: spinSlow 14s linear infinite; }
.mrv-ring.r1 { width: 120px; height: 120px; }
.mrv-ring.r2 { width: 190px; height: 190px; animation-direction: reverse; }
@keyframes spinSlow { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
.mrv-center { font-size: 13px; font-weight: 700; color: #e0f2fe; z-index: 2; }
.mrv-pin { position: absolute; padding: 4px 10px; border-radius: 999px; background: #0b57d0; color: #fff; font-size: 11px; font-weight: 600; }
.mrv-pin.p1 { bottom: 24px; right: 28px; background: #059669; }
.mrv-pin.p2 { top: 24px; left: 32px; }
.mrv-pin.p3 { top: 44px; right: 28px; background: #d97706; }

.ai-mock-chat { display: flex; flex-direction: column; gap: 10px; }
.amc-q { align-self: flex-end; padding: 9px 14px; border-radius: 16px; background: #2563eb; font-size: 13px; }
.amc-a { padding: 11px 14px; border-radius: 16px; background: rgba(255, 255, 255, 0.09); border: 1px solid rgba(52, 211, 153, 0.3); font-size: 12.5px; color: #d1fae5; }
.mock-score-card {
  padding: 20px;
  border-radius: 22px;
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.14);
  display: flex;
  align-items: center;
  gap: 20px;
}
.msc-circle {
  width: 96px; height: 96px; border-radius: 50%; border: 4px solid #34d399;
  display: flex; flex-direction: column; align-items: center; justify-content: center; flex-shrink: 0;
}
.msc-circle strong { font-size: 30px; line-height: 1; color: #34d399; }
.msc-circle span { font-size: 10.5px; color: #cbd5e1; margin-top: 4px; }
.msc-bars { display: flex; flex-direction: column; gap: 8px; font-size: 12.5px; color: #e2e8f0; }

.vt-progress-track { position: absolute; left: 0; right: 0; bottom: 0; height: 4px; background: rgba(255, 255, 255, 0.12); }
.vt-progress-fill { height: 100%; background: linear-gradient(90deg, #34d399, #60a5fa); transition: width 0.09s linear; }

.vt-scene-tabs {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  border-top: 1px solid var(--ji-border);
  background: var(--ji-surface);
}
.vt-scene-btn {
  padding: 16px 20px;
  border: 0;
  background: transparent;
  display: flex;
  align-items: flex-start;
  gap: 12px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.2s ease;
}
.vt-scene-btn + .vt-scene-btn { border-left: 1px solid var(--ji-border); }
.vt-scene-btn.active { background: var(--ji-surface-soft); }
.vs-step { font-size: 12px; font-weight: 800; color: var(--ji-primary); padding-top: 2px; }
.vt-scene-btn strong { display: block; font-size: 13.5px; color: var(--ji-ink); margin-bottom: 3px; }
.vt-scene-btn small { font-size: 12px; color: var(--ji-text-secondary); line-height: 1.5; }

/* 时间线一体化排版（无生硬盒子割裂） */
.timeline-flow {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 24px;
  padding: 28px 0;
  border-top: 1px solid var(--ji-border);
  border-bottom: 1px solid var(--ji-border);
}
.tf-step { min-width: 0; }
.tf-num {
  display: inline-block;
  font-size: 12px;
  font-weight: 800;
  padding: 3px 10px;
  border-radius: 999px;
  background: var(--ji-surface-soft);
  color: var(--ji-primary);
  margin-bottom: 12px;
}
.tf-step h4 { margin: 0 0 8px; font-size: 17px; color: var(--ji-ink); }
.tf-step p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); line-height: 1.7; }

.compare-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 20px; }
.compare-card {
  padding: 18px;
  border-radius: 18px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.cmp-before { padding: 14px 16px; border-radius: 12px; background: var(--ji-bg); }
.cmp-after { padding: 14px 16px; border-radius: 12px; background: var(--ji-surface-soft); }
.cmp-tag { display: inline-block; font-size: 11px; font-weight: 600; padding: 2px 9px; border-radius: 6px; margin-bottom: 8px; }
.cmp-tag.bad { background: var(--ji-surface-muted); color: var(--ji-text-secondary); }
.cmp-tag.good { background: var(--ji-ink); color: #faf9f5; }
.compare-card h4 { margin: 0 0 6px; font-size: 15.5px; color: var(--ji-ink); }
.compare-card p { margin: 0; font-size: 13px; line-height: 1.65; color: var(--ji-text-secondary); }

.bento-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 18px; }
.bento-item {
  padding: 26px;
  border-radius: 26px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  box-shadow: var(--ji-shadow-sm);
  cursor: pointer;
  transition: transform 0.24s ease, box-shadow 0.24s ease;
}
.bento-item:hover { transform: translateY(-4px); box-shadow: var(--ji-shadow-md); }
.bi-top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.bi-tag { font-size: 11px; font-weight: 600; letter-spacing: 0.08em; color: var(--ji-text-tertiary) !important; }
.bi-pill { font-size: 11.5px; padding: 3px 10px; border-radius: 999px; background: var(--ji-surface-soft); color: var(--ji-text-secondary); font-weight: 500; }
.bento-item h3 { margin: 0 0 8px; font-size: 18px; color: var(--ji-ink); }
.bento-item p { margin: 0; font-size: 13.5px; line-height: 1.7; color: var(--ji-text-secondary); }

.cta-section { padding-top: 72px; }
.cta-banner {
  padding: 40px 44px;
  border-radius: 28px;
  background: #1c1917;
  color: #ffffff;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 24px;
  flex-wrap: wrap;
}
.cta-eyebrow { display: inline-block; font-size: 11px; font-weight: 700; letter-spacing: 0.14em; color: #93c5fd; margin-bottom: 8px; }
.cta-banner h2 { margin: 0 0 8px; font-size: 26px; }
.cta-banner p { margin: 0; color: #d6d3d1; font-size: 14.5px; }
.cta-actions { display: flex; gap: 12px; flex-wrap: wrap; }
.cta-btn-white { height: 46px; padding: 0 26px; border-radius: 999px; border: 0; background: #fcfbf8; color: #1c1917; font-size: 14.5px; font-weight: 600; cursor: pointer; }
.cta-btn-ghost { height: 46px; padding: 0 22px; border-radius: 999px; border: 1px solid rgba(255, 255, 255, 0.28); background: transparent; color: #ffffff; font-size: 14.5px; cursor: pointer; }

/* 访客 IP 地理定位信息条 */
.ip-guest-band { padding-top: 26px; }
.igb-inner {
  display: flex; align-items: center; justify-content: space-between; gap: 16px; flex-wrap: wrap;
  padding: 13px 20px; border-radius: 14px;
  background: #141413; color: #faf9f5;
}
.igb-head { display: inline-flex; align-items: center; gap: 8px; font-size: 13px; white-space: nowrap; }
.igb-dot { width: 7px; height: 7px; border-radius: 50%; background: #c96442; box-shadow: 0 0 0 4px rgba(201,100,66,0.28); }
.igb-cells { display: flex; align-items: center; flex-wrap: wrap; gap: 14px; font-size: 12px; color: #b7b5ad; }
.igb-cells code { font-family: ui-monospace, SFMono-Regular, monospace; color: #f4b084; font-weight: 600; margin-left: 4px; }
.igb-cells b { color: #faf9f5; font-weight: 500; margin-left: 4px; }
.igb-cta {
  height: 30px; padding: 0 13px; border-radius: 7px; border: 0;
  background: #c96442; color: #ffffff; font-size: 12px; font-weight: 600; cursor: pointer; white-space: nowrap;
}
.igb-cta:hover { background: #b85334; }

/* 交替图文实景展示（左图右文 / 右图左文） */
.split-showcase {
  display: grid;
  grid-template-columns: 1.05fr 0.95fr;
  gap: 44px;
  align-items: center;
  margin-bottom: 62px;
}
.split-showcase.reverse { grid-template-columns: 0.95fr 1.05fr; }
.ss-copy { min-width: 0; }
.ss-tag { display: inline-block; font-size: 11px; font-weight: 700; letter-spacing: 0.12em; color: #c96442; margin-bottom: 10px; }
.ss-copy h3 { margin: 0 0 12px; font-size: 26px; line-height: 1.3; letter-spacing: -0.02em; color: var(--ji-ink); }
.ss-copy p { margin: 0 0 16px; font-size: 14.5px; line-height: 1.75; color: var(--ji-text-secondary); }
.ss-list { margin: 0; padding: 0 0 0 18px; display: flex; flex-direction: column; gap: 7px; font-size: 13.5px; color: var(--ji-ink); }
.ss-visual {
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.09);
  border-radius: 18px;
  padding: 20px;
  min-width: 0;
}
.vm-topbar, .vc-head, .va-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 12px; font-size: 12.5px; color: var(--ji-ink); font-weight: 600; }
.vm-pills { display: inline-flex; gap: 4px; font-size: 11px; font-weight: 500; }
.vm-pills b { background: #141413; color: #faf9f5; padding: 2px 8px; border-radius: 5px; }
.vm-pills span { background: #f2f0ea; color: #5e5d59; padding: 2px 8px; border-radius: 5px; }
.vm-road-canvas {
  position: relative; height: 190px; border-radius: 12px; overflow: hidden;
  background: #eae6dc; border: 1px solid rgba(20,20,19,0.06);
}
.vm-grid-lines {
  position: absolute; inset: 0;
  background-image: linear-gradient(rgba(20,20,19,0.06) 1px, transparent 1px), linear-gradient(90deg, rgba(20,20,19,0.06) 1px, transparent 1px);
  background-size: 28px 28px;
}
.vm-region { position: absolute; padding: 4px 10px; border-radius: 6px; background: #141413; color: #faf9f5; font-size: 11px; font-weight: 600; border: 1.5px solid #ffffff; }
.r-bj { top: 32px; left: 54%; background: #8c351b; }
.r-sh { top: 96px; right: 16%; background: #c96442; }
.r-sz { bottom: 26px; right: 24%; background: #c96442; }
.r-cd { bottom: 58px; left: 20%; background: #141413; }
.vm-legend { margin-top: 10px; font-size: 11.5px; color: var(--ji-text-secondary); }

.vc-grid { display: grid; grid-template-columns: repeat(7, 1fr); gap: 6px; margin-bottom: 12px; }
.vc-day { height: 52px; padding: 6px; border-radius: 8px; background: #faf9f5; border: 1px solid rgba(20,20,19,0.06); display: flex; flex-direction: column; justify-content: space-between; font-size: 11px; color: var(--ji-ink); }
.vc-day.hot { background: #fdf7f3; border-color: rgba(201,100,66,0.35); }
.vc-day i { font-style: normal; font-size: 9.5px; font-weight: 600; background: #c96442; color: #ffffff; padding: 1px 4px; border-radius: 4px; }
.vc-cmp-strip { display: flex; justify-content: space-between; align-items: center; padding: 10px 12px; border-radius: 9px; background: #141413; color: #faf9f5; font-size: 12px; }
.vc-cmp-strip b { color: #f4b084; }

.va-head span { font-size: 11px; font-weight: 400; color: var(--ji-text-tertiary); }
.va-trace { display: flex; flex-direction: column; gap: 6px; margin-bottom: 14px; font-size: 12px; }
.va-trace div { padding: 7px 10px; border-radius: 7px; background: #faf9f5; color: #0f766e; border: 1px solid rgba(15,118,110,0.16); }
.va-score-row { display: flex; align-items: center; gap: 18px; padding: 14px; border-radius: 12px; background: #141413; color: #faf9f5; }
.va-ring { width: 72px; height: 72px; border-radius: 50%; border: 3px solid #c96442; display: flex; flex-direction: column; align-items: center; justify-content: center; flex-shrink: 0; }
.va-ring strong { font-size: 24px; line-height: 1; color: #f4b084; }
.va-ring small { font-size: 10px; color: #b7b5ad; }
.va-bars { display: flex; flex-direction: column; gap: 6px; font-size: 12.5px; }

.vk-cols { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin-bottom: 12px; }
.vk-col { padding: 9px; border-radius: 9px; background: #faf9f5; border: 1px solid rgba(20,20,19,0.07); display: flex; flex-direction: column; gap: 6px; }
.vk-col b { font-size: 11px; color: var(--ji-text-secondary); }
.vk-card { padding: 8px 9px; border-radius: 7px; background: #ffffff; border: 1px solid rgba(20,20,19,0.08); font-size: 11.5px; color: var(--ji-ink); font-weight: 500; }
.vk-card small { display: block; margin-top: 2px; font-size: 10px; color: #c96442; }
.vk-card.active { border-color: rgba(201,100,66,0.45); }
.vk-card.done { background: #f0f9f4; border-color: rgba(15,118,110,0.22); color: #0f766e; }
.vk-avatars { display: flex; align-items: center; gap: 8px; padding-top: 8px; border-top: 1px solid rgba(20,20,19,0.06); font-size: 11.5px; color: var(--ji-text-secondary); }
.vk-avatars span { width: 24px; height: 24px; border-radius: 7px; }
.av1 { background: #141413; }
.av2 { background: #c96442; }
.av3 { background: #2f4842; }
.av4 { background: linear-gradient(135deg,#0f172a,#38bdf8); }

@media (max-width: 980px) {
  .hero-inner, .scene-box, .vt-scene-tabs, .timeline-flow, .compare-grid, .bento-grid, .split-showcase, .split-showcase.reverse {
    grid-template-columns: 1fr;
  }
}
</style>
