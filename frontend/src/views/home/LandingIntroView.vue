<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { getCompanyShowcaseApi, getStatsOverviewApi } from '@/api/stats'
import { formatLocation } from '@/utils/format'
import { detectIpGeo, type IpGeoInfo } from '@/utils/ipGeo'
import BrandLogo from '@/components/BrandLogo.vue'
import TutorialVideoSection from '@/components/TutorialVideoSection.vue'
import type { CompanyShowcaseItem, StatsOverviewVO } from '@/types/api'

const router = useRouter()
const authStore = useAuthStore()

const leafletBgEl = ref<HTMLElement | null>(null)
const tilesLoaded = ref(false)
const overview = ref<StatsOverviewVO | null>(null)
const ipInfo = ref<IpGeoInfo | null>(null)
const showcaseCompanies = ref<CompanyShowcaseItem[]>([])
const activeCompanyIdx = ref(0)
const pinnedCompany = ref<CompanyShowcaseItem | null>(null)
const radarPaused = ref(false)
const radarProgress = ref(0)

const remoteCityCenters: Record<string, [number, number]> = {
  北京: [39.9042, 116.4074],
  上海: [31.2304, 121.4737],
  深圳: [22.5431, 114.0579],
  杭州: [30.2741, 120.1551],
  成都: [30.5723, 104.0665]
}

// 实景模拟演播室状态（4 大核心工作流动态模拟演示）
const demoPlaying = ref(true)
const demoSpeed = ref<1 | 1.5>(1)
const activeDemoScene = ref(0)
const demoProgress = ref(0)
const demoScenes = [
  {
    id: 'feishu',
    step: '01',
    timeRange: '00:00 – 00:05',
    title: '飞书双表采集 & 外链正文抽取',
    subtitle: '并发解析多维表超链接、公众号推文与官网 JD，自动提取薪资与截止时间',
    durationMs: 5000
  },
  {
    id: 'heatmap',
    step: '02',
    timeRange: '00:05 – 00:10',
    title: '高德真实路网 & 省市平滑下钻',
    subtitle: '标准路网 / 暗夜 / 卫星三底图叠加半透明热力，省份下钻直达城市集群',
    durationMs: 5000
  },
  {
    id: 'nearby',
    step: '03',
    timeRange: '00:10 – 00:15',
    title: 'IP 地理定位 & 附近岗位推送',
    subtitle: '实时识别出口 IP、归属省市与运营商，优先推荐当前城市在招机会',
    durationMs: 5000
  },
  {
    id: 'agent',
    step: '04',
    timeRange: '00:15 – 00:20',
    title: '多专职 AI Agent 匹配与防幻觉引用',
    subtitle: '基于授权真实数据库流式诊断契合度，附带官方直投链接与准备清单',
    durationMs: 5000
  }
]

const totalDemoSeconds = 20
const currentDemoSecond = computed(() => {
  const sec = activeDemoScene.value * 5 + (demoProgress.value / 100) * 5
  return Math.min(totalDemoSeconds, Math.floor(sec))
})
const formattedTimecode = computed(() => {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `00:${pad(currentDemoSecond.value)} / 00:${pad(totalDemoSeconds)}`
})

const GITHUB_URL = 'https://github.com/Mental-6184/JobInsight'
const CLONE_CMD = 'git clone https://github.com/Mental-6184/JobInsight.git'
const cloneCopied = ref(false)

async function copyCloneCmd() {
  try {
    await navigator.clipboard.writeText(CLONE_CMD)
    cloneCopied.value = true
    ElMessage.success('已复制克隆命令')
    window.setTimeout(() => { cloneCopied.value = false }, 2200)
  } catch {
    ElMessage.info(`请手动复制：${CLONE_CMD}`)
  }
}

const animatedJobs = ref(0)
const animatedCompanies = ref(0)
const animatedCities = ref(0)

let bgMap: L.Map | null = null
let activeMarker: L.Marker | null = null
let hubLayer: L.LayerGroup | null = null
let arcLayer: L.LayerGroup | null = null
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
  if (pinnedCompany.value) return pinnedCompany.value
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

const orbitalCities = computed(() => companiesList.value.slice(0, 8))

const maxOrbitalJobs = computed(() => {
  return Math.max(1, ...orbitalCities.value.map((c) => c.activeJobCount || 1))
})

function buildArcPoints(from: [number, number], to: [number, number], steps = 18): [number, number][] {
  const [lat1, lng1] = from
  const [lat2, lng2] = to
  const midLat = (lat1 + lat2) / 2
  const midLng = (lng1 + lng2) / 2
  const dx = lng2 - lng1
  const dy = lat2 - lat1
  const dist = Math.hypot(dx, dy) || 1
  const curveOffset = Math.min(4.8, dist * 0.22)
  const ctrlLat = midLat + (dx / dist) * curveOffset * 0.45
  const ctrlLng = midLng - (dy / dist) * curveOffset * 0.25
  const pts: [number, number][] = []
  for (let i = 0; i <= steps; i++) {
    const t = i / steps
    const inv = 1 - t
    pts.push([
      inv * inv * lat1 + 2 * inv * t * ctrlLat + t * t * lat2,
      inv * inv * lng1 + 2 * inv * t * ctrlLng + t * t * lng2
    ])
  }
  return pts
}

function escapeLabel(s: string): string {
  return s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

/**
 * 极速双层暗夜地图引擎：
 * 1) 立即挂载本地 Leaflet（无外链 JS SDK 下载等待），先渲染 /geo/china.json 矢量轮廓保证 <50ms 首屏可视；
 * 2) 并行从高德 4 分片 CDN 流式拉取真实暗夜路网瓦片并平滑淡入，彻底告别黑屏等待。
 */
async function initBackgroundGeoMap() {
  if (!leafletBgEl.value || bgMap) return

  bgMap = L.map(leafletBgEl.value, {
    center: [34.4, 111.2],
    zoom: 5,
    minZoom: 4,
    maxZoom: 7,
    zoomControl: false,
    attributionControl: false,
    dragging: false,
    scrollWheelZoom: false,
    doubleClickZoom: false,
    boxZoom: false,
    keyboard: false,
    touchZoom: false,
    preferCanvas: true,
    fadeAnimation: true
  })

  // 层 1：高德多域名暗夜路网瓦片（零 API Key、并行 4 通道快速加载）
  const tileLayer = L.tileLayer(
    'https://webrd0{s}.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x={x}&y={y}&z={z}',
    {
      subdomains: ['1', '2', '3', '4'],
      maxZoom: 9,
      minZoom: 4,
      keepBuffer: 2,
      updateWhenIdle: true,
      crossOrigin: true
    }
  )
  tileLayer.on('load', () => {
    tilesLoaded.value = true
  })
  tileLayer.addTo(bgMap)

  hubLayer = L.layerGroup().addTo(bgMap)
  arcLayer = L.layerGroup().addTo(bgMap)

  // 层 2：即时本地中国边界轮廓（~15ms，未等瓦片完成前即有完整暗夜地图轮廓）
  fetch('/geo/china.json')
    .then((r) => (r.ok ? r.json() : null))
    .then((geoJson) => {
      if (!geoJson || !bgMap) return
      L.geoJSON(geoJson, {
        interactive: false,
        style: () => ({
          fillColor: '#13284b',
          fillOpacity: 0.28,
          color: 'rgba(96, 165, 250, 0.32)',
          weight: 1.1
        })
      }).addTo(bgMap)
    })
    .catch(() => {})

  syncActiveCompanyOnMap(false)
}

function renderStaticHubDots() {
  if (!bgMap || !hubLayer) return
  hubLayer.clearLayers()
  const list = orbitalCities.value
  for (const c of list) {
    const lat = Number(c.lat)
    const lng = Number(c.lng)
    if (!Number.isFinite(lat) || !Number.isFinite(lng)) continue
    L.circleMarker([lat, lng], {
      radius: 4.5,
      fillColor: '#60a5fa',
      fillOpacity: 0.85,
      color: 'rgba(255,255,255,0.65)',
      weight: 1.2,
      interactive: false
    }).addTo(hubLayer)
  }
}

function syncActiveCompanyOnMap(animate = true) {
  const c = activeCompany.value
  if (!bgMap || !c) return
  const lat = Number(c.lat)
  const lng = Number(c.lng)
  if (!Number.isFinite(lat) || !Number.isFinite(lng)) return

  renderStaticHubDots()

  // 飞线轨迹连接其余节点到当前高亮城市
  if (arcLayer) {
    arcLayer.clearLayers()
    const target: [number, number] = [lat, lng]
    orbitalCities.value
      .filter((item) => item.city !== c.city)
      .slice(0, 4)
      .forEach((src) => {
        const sLat = Number(src.lat)
        const sLng = Number(src.lng)
        if (!Number.isFinite(sLat) || !Number.isFinite(sLng)) return
        const pts = buildArcPoints([sLat, sLng], target)
        L.polyline(pts, {
          color: '#f4b084',
          weight: 1.4,
          opacity: 0.55,
          dashArray: '5 7',
          className: 'ji-orbit-arc',
          interactive: false
        }).addTo(arcLayer!)
      })
  }

  // 中心点略向右偏移（视觉避开左侧文案区，将城市落在屏幕中央偏左一点或右卡片左缘）
  const offsetCenter: [number, number] = [lat + 0.6, lng + 3.2]
  if (animate) {
    bgMap.panTo(offsetCenter, { animate: true, duration: 0.75, easeLinearity: 0.25 })
  } else {
    bgMap.setView(offsetCenter, 5, { animate: false })
  }

  const labelText = escapeLabel(`${c.city || ''} · ${c.companyName.slice(0, 12)}`)
  const icon = L.divIcon({
    className: 'ji-bg-radar-pin',
    html: `<div class="jbrp-wrap">
      <span class="jbrp-ring"></span>
      <span class="jbrp-core"></span>
      <span class="jbrp-tag">${labelText}</span>
    </div>`,
    iconSize: [24, 24],
    iconAnchor: [12, 12]
  })

  if (activeMarker) {
    activeMarker.setLatLng([lat, lng])
    activeMarker.setIcon(icon)
  } else {
    activeMarker = L.marker([lat, lng], { icon, interactive: false, zIndexOffset: 1000 }).addTo(bgMap)
  }
}

function selectShowcaseIdx(idx: number) {
  pinnedCompany.value = null
  activeCompanyIdx.value = idx
  radarProgress.value = 0
  syncActiveCompanyOnMap(true)
  const cur = orbitalCities.value[idx % orbitalCities.value.length]
  if (cur?.city) {
    window.dispatchEvent(new CustomEvent('ji-hero-city-sync', { detail: { city: cur.city } }))
  }
}

function stepShowcase(delta: number) {
  pinnedCompany.value = null
  const len = orbitalCities.value.length
  if (len <= 1) return
  activeCompanyIdx.value = (activeCompanyIdx.value + delta + len) % len
  radarProgress.value = 0
  syncActiveCompanyOnMap(true)
  const cur = orbitalCities.value[activeCompanyIdx.value % len]
  if (cur?.city) {
    window.dispatchEvent(new CustomEvent('ji-hero-city-sync', { detail: { city: cur.city } }))
  }
}

function handleHeaderCitySelect(e: Event) {
  const custom = e as CustomEvent<{ city?: string }>
  const city = (custom.detail?.city || '').trim()
  if (!city) return

  // 若用户在页面下方，先平滑滚回 Hero 地图方便直观看到飞线飞行
  if (window.scrollY > 360) {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  radarProgress.value = 0

  if (city === '全国') {
    pinnedCompany.value = null
    radarPaused.value = false
    bgMap?.flyTo([35.2, 108.5], 4, { animate: true, duration: 0.85, easeLinearity: 0.25 })
    return
  }

  const orbitalIdx = orbitalCities.value.findIndex((item) => item.city && item.city.includes(city))
  if (orbitalIdx >= 0) {
    pinnedCompany.value = null
    activeCompanyIdx.value = orbitalIdx
    syncActiveCompanyOnMap(true)
    return
  }

  const fromAll =
    companiesList.value.find((item) => item.city && item.city.includes(city)) ||
    fallbackShowcase.find((item) => item.city && item.city.includes(city))

  if (fromAll) {
    pinnedCompany.value = fromAll
    syncActiveCompanyOnMap(true)
    return
  }

  const coords = remoteCityCenters[city]
  if (coords && bgMap) {
    pinnedCompany.value = null
    bgMap.flyTo([coords[0] + 0.5, coords[1] + 2.6], 5.6, { animate: true, duration: 0.8 })
  }
}

function selectDemoScene(idx: number) {
  activeDemoScene.value = idx
  demoProgress.value = 0
}

function toggleDemoPlay() {
  demoPlaying.value = !demoPlaying.value
}

function toggleDemoSpeed() {
  demoSpeed.value = demoSpeed.value === 1 ? 1.5 : 1
}

function scrollToTop() {
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function handleResize() {
  bgMap?.invalidateSize({ animate: false })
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
  { tag: 'GEO HEATMAP', title: '高德坐标与省市下钻地图', desc: '标准路网 / 暗夜 / 卫星三底图叠加暖陶土热力，平滑飞行放大至省内城市气泡与全球 IP 定位信标。', path: '/map', accent: '#0f766e' },
  { tag: 'DECISION BI', title: '就业分析与独立态势大屏', desc: '双轴薪酬对比、行业结构环形图与暖纸全屏态势大屏（/screen），叠加终端 IP 与安全运行监控。', path: '/analysis', accent: '#4f46e5' },
  { tag: 'AI AGENTS', title: '双模式 AI Agent 工作台', desc: '支持数据库智能体与自由对话，流式输出思考过程、工具轨迹 Trace 与真实岗位防幻觉引用卡片。', path: '/ai', accent: '#0284c7' },
  { tag: 'OFFER & RESUME', title: 'Offer 对比器与简历工坊', desc: '最多 4 个 Offer 横向算清税后年包、生活成本与净结余；多版本简历关联真实库一键诊断技能缺口。', path: '/offers', accent: '#c96442' },
  { tag: 'INTERVIEW & DDL', title: '面经情报与宣讲 .ics 日历', desc: '企业库绑定笔面试真题与避坑指南，截止日历与宣讲双选日程支持一键导出至手机/电脑系统日历。', path: '/interviews', accent: '#7c3aed' },
  { tag: 'WORKFLOW', title: '拖拽看板与 32 款头像工坊', desc: '5 列 Trello 式投递看板配复盘笔记、订阅自动匹配提醒与 8 大系列共 32 款个性化头像实时切换。', path: '/user', accent: '#d97706' },
  { tag: 'COMPANION', title: '伴学音乐舱与深夜树洞', desc: '悬浮黑胶纯音 + 多格式音频上传、5 路 Web Audio 白噪音混音、联动番茄钟与匿名心情树洞便签墙。', path: '/explore', accent: '#059669' },
  { tag: 'GOVERNANCE & SDL', title: '后台治理与全链路安全', desc: 'Redis 查询缓存防风暴、SVG 图形验证码、AES-256-GCM 加密、安全删号与批量音频上传管理。', path: '/admin/jobs', accent: '#be185d' }
]

onMounted(async () => {
  window.addEventListener('resize', handleResize)
  window.addEventListener('ji-hero-city-select', handleHeaderCitySelect)

  // 注册每次向下滑入视口均重新触发的动态显现观察器
  revealObserver = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add('is-visible')
        } else if (entry.boundingClientRect.top > 0) {
          // 仅在元素回到视口下方（向上滚过它）时重置，确保下次下滑重新播放首次入场动效
          entry.target.classList.remove('is-visible')
        }
      })
    },
    { threshold: 0.12, rootMargin: '0px 0px -36px 0px' }
  )
  document.querySelectorAll('.ji-reveal').forEach((el) => revealObserver?.observe(el))

  // 立即并行初始化极速暗夜背景地图，不再等待任何后端接口！
  initBackgroundGeoMap()

  // 静默探测访客出口 IP 与地理位置
  detectIpGeo(false).then((info) => {
    ipInfo.value = info
  })

  // 并行拉取统计数据与真实企业轮播样本
  Promise.all([
    getStatsOverviewApi().catch(() => null),
    getCompanyShowcaseApi(45).catch(() => [])
  ]).then(([ov, showcase]) => {
    if (ov) {
      overview.value = ov
      countUp(ov.activeJobs || ov.totalJobs || 0, (v) => (animatedJobs.value = v))
      countUp(ov.totalCompanies || 0, (v) => (animatedCompanies.value = v))
      countUp(ov.totalCities || 0, (v) => (animatedCities.value = v))
    }
    if (Array.isArray(showcase) && showcase.length) {
      showcaseCompanies.value = showcase
      activeCompanyIdx.value = 0
      syncActiveCompanyOnMap(false)
    }
  })

  // 右侧轨迹仪平滑进度条驱动（悬停暂停）
  rotateTimer = window.setInterval(() => {
    if (radarPaused.value) return
    radarProgress.value += 2.5
    if (radarProgress.value >= 100) {
      radarProgress.value = 0
      pinnedCompany.value = null
      const len = orbitalCities.value.length
      if (len > 1) {
        activeCompanyIdx.value = (activeCompanyIdx.value + 1) % len
        syncActiveCompanyOnMap(true)
        const cur = orbitalCities.value[activeCompanyIdx.value % len]
        if (cur?.city) {
          window.dispatchEvent(new CustomEvent('ji-hero-city-sync', { detail: { city: cur.city } }))
        }
      }
    }
  }, 90)

  // 产品演播室进度条驱动（支持 1x / 1.5x 倍速）
  demoTimer = window.setInterval(() => {
    if (!demoPlaying.value) return
    demoProgress.value += 1.8 * demoSpeed.value
    if (demoProgress.value >= 100) {
      demoProgress.value = 0
      activeDemoScene.value = (activeDemoScene.value + 1) % demoScenes.length
    }
  }, 90)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  window.removeEventListener('ji-hero-city-select', handleHeaderCitySelect)
  window.clearInterval(rotateTimer)
  window.clearInterval(demoTimer)
  revealObserver?.disconnect()
  bgMap?.remove()
  bgMap = null
})
</script>

<template>
  <div class="landing-page">
    <!-- Hero：极速暗夜 Leaflet + 高德路网背景 + 飞线追踪 + 创新地理轨迹轨道仪 -->
    <section class="hero-stage">
      <div class="hero-instant-mesh" aria-hidden="true" />
      <div ref="leafletBgEl" class="leaflet-bg-layer" :class="{ 'tiles-ready': tilesLoaded }" aria-hidden="true" />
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
            <a :href="GITHUB_URL" target="_blank" rel="noopener noreferrer" class="btn-gh-pill">
              <svg viewBox="0 0 16 16" width="15" height="15" fill="currentColor" aria-hidden="true">
                <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0016 8c0-4.42-3.58-8-8-8z"/>
              </svg>
              <span>GitHub 开源</span>
            </a>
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
          <div
            class="geo-orbit-console"
            @mouseenter="radarPaused = true"
            @mouseleave="radarPaused = false"
          >
            <div class="goc-sweep" aria-hidden="true" />
            <div class="goc-head">
              <div class="goc-brand">
                <BrandLogo :size="20" :show-badge="false" />
                <span>GEO-ORBIT RADAR</span>
              </div>
              <div class="goc-head-right">
                <span class="goc-live"><i /> LIVE</span>
                <button type="button" class="goc-ctrl" aria-label="上一城市" @click="stepShowcase(-1)">‹</button>
                <button type="button" class="goc-ctrl" aria-label="下一城市" @click="stepShowcase(1)">›</button>
              </div>
            </div>

            <!-- 顶部自动轮播进度细线 -->
            <div class="goc-progress-bar">
              <span :style="{ width: `${radarProgress}%` }" />
            </div>

            <!-- 核心聚焦坐标卡 -->
            <div v-if="activeCompany" class="goc-core" :key="activeCompany.companyId">
              <div class="goc-core-top">
                <span class="goc-pin-pill">
                  <i class="goc-pin-dot" />
                  {{ formatLocation(activeCompany.province, activeCompany.city) }}
                </span>
                <span class="goc-coords">
                  {{ Number(activeCompany.lng).toFixed(3) }}°E · {{ Number(activeCompany.lat).toFixed(3) }}°N
                </span>
              </div>

              <div class="goc-core-mid">
                <div class="goc-monogram">{{ (activeCompany.companyName || '企').slice(0, 1) }}</div>
                <div class="goc-core-info">
                  <h3 class="goc-company">{{ activeCompany.companyName }}</h3>
                  <div class="goc-tags">
                    <span>{{ activeCompany.companyType || '校招单位' }}</span>
                    <span>{{ activeCompany.industry || '综合行业' }}</span>
                  </div>
                </div>
              </div>

              <div class="goc-core-metrics">
                <div class="goc-job-stat">
                  <strong>{{ activeCompany.activeJobCount }}</strong>
                  <span>当前在招岗位</span>
                </div>
                <div class="goc-signal-bars" aria-hidden="true">
                  <i style="height: 36%" />
                  <i style="height: 58%" />
                  <i style="height: 44%" />
                  <i style="height: 82%" />
                  <i style="height: 66%" />
                  <i style="height: 96%" class="hot" />
                </div>
              </div>
            </div>

            <!-- 创新城市节点矩阵（点击即时飞行联动背景暗夜路网） -->
            <div class="goc-matrix">
              <button
                v-for="(item, idx) in orbitalCities"
                :key="item.companyId + '-' + idx"
                type="button"
                class="goc-node"
                :class="{ active: activeCompany?.city === item.city }"
                @click="selectShowcaseIdx(idx)"
              >
                <div class="goc-node-top">
                  <span class="goc-node-dot" />
                  <span class="goc-node-city">{{ item.city }}</span>
                  <em>{{ item.activeJobCount }}</em>
                </div>
                <div class="goc-node-bar">
                  <i :style="{ width: `${Math.max(18, Math.round(((item.activeJobCount || 1) / maxOrbitalJobs) * 100))}%` }" />
                </div>
              </button>
            </div>

            <!-- 底部遥测 + 主 CTA -->
            <div class="goc-telemetry-strip">
              <span><b>数据源</b> 飞书双表 + 官网直投</span>
              <span><b>底图</b> 高德多通道暗夜路网</span>
            </div>

            <button type="button" class="goc-foot-btn" @click="goFeature('/map')">
              <span>{{ authStore.isAuthenticated ? '进入全国热力地图与公司分布' : '注册解锁全部企业坐标与岗位' }}</span>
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
          <div class="vt-title">JobInsight 2026 · 产品实景演播厅（{{ demoScenes[activeDemoScene].title }}）</div>
          <div class="vt-controls">
            <span class="vt-timecode">{{ formattedTimecode }}</span>
            <button type="button" class="vt-speed-btn" @click="toggleDemoSpeed">{{ demoSpeed }}x</button>
            <button type="button" class="vt-play-btn" @click="toggleDemoPlay">
              {{ demoPlaying ? '⏸ 暂停' : '▶ 播放' }}
            </button>
          </div>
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

          <!-- 场景 2：地图热力与省市平滑下钻模拟（融合高精视觉演示帧 + 动态叠层） -->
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
              <div class="reel-img-frame">
                <img src="/images/heatmap-showcase.jpg" alt="JobInsight 全国热力雷达动态预览" class="reel-ken-burns" />
                <span class="reel-live-chip">● REALTIME HEATMAP · 211 CITIES</span>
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
              <div class="reel-img-frame">
                <img src="/images/ai-workbench-showcase.jpg" alt="JobInsight AI Agent 匹配工作台预览" class="reel-ken-burns" />
                <span class="reel-live-chip emerald">● MATCH SCORE 92% · RAG VERIFIED</span>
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

      <!-- 1. 左图右文：高德真实路网与热力探索（高清视觉图展示） -->
      <div class="split-showcase ji-reveal">
        <div class="ss-photo-frame dark">
          <img src="/images/heatmap-showcase.jpg" alt="高德真实路网与全国校招热力地图" class="ss-photo" />
          <div class="ss-photo-caption">
            <span>高德路网 · 暗夜 · 卫星三底图切换</span>
            <b>已落图 9,595 岗</b>
          </div>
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
            <li>月视图高亮「今天」与截止角标，支持导出 `.ics` 至系统日历</li>
            <li>底部浮动对比坞随时收纳，生成清晰横向对照表</li>
            <li>配套 Offer 税后年包算账对比器与面经笔试情报专区</li>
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

      <!-- 3. 左图右文：多专职 AI Agent 协同诊断（高清视觉图展示） -->
      <div class="split-showcase ji-reveal">
        <div class="ss-photo-frame light">
          <img src="/images/ai-workbench-showcase.jpg" alt="JobInsight 多专职 AI Agent 与简历诊断工作台" class="ss-photo" />
          <div class="ss-photo-caption light">
            <span>4 大专职 Agent · 流式 Trace 引用</span>
            <b>匹配分 92%</b>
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

      <!-- 4. 右图左文：拖拽投递看板与 32 款头像工坊 -->
      <div class="split-showcase reverse ji-reveal">
        <div class="ss-copy">
          <span class="ss-tag">04 · KANBAN &amp; PROFILE STUDIO</span>
          <h3>拖拽式投递进度看板，搭配 32 款个性化头像工坊</h3>
          <p>将每条校招申请变成直观的 5 列进度卡片，从待投递一路拖拽到笔试、面试与 Offer，随时记录面试复盘笔记；同时提供萌宠动物、二次元动漫、次元幻想等 8 大系列共 32 款头像实时预览同步。</p>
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
            <span class="av1"><img src="/avatars/animal-fox.webp" alt="赤狐萌主" /></span>
            <span class="av2"><img src="/avatars/anime-neko-girl.svg" alt="猫耳少女" /></span>
            <span class="av3"><img src="/avatars/animal-panda.webp" alt="团子熊猫" /></span>
            <span class="av4"><img src="/avatars/acg-robot.webp" alt="机甲小宝" /></span>
            <small>32 款萌宠 / 二次元 / 几何头像实时切换</small>
          </div>
        </div>
      </div>
      <!-- 5. 左图右文：伴学音乐舱（白噪音 + 番茄钟）与深夜树洞 -->
      <div class="split-showcase ji-reveal">
        <div class="ss-visual ss-companion-vis">
          <div class="comp-mock-player">
            <div class="cmp-top">
              <span class="cmp-vinyl"><i /></span>
              <div class="cmp-meta">
                <strong>晨光暖雾 · 原创温柔纯音</strong>
                <small>音乐 / 白噪音混音 / 专注番茄钟</small>
              </div>
              <span class="cmp-pomo-tag">25:00</span>
            </div>
            <div class="cmp-mixers">
              <div><span>雨声</span><i><b style="width: 68%" /></i><em>68%</em></div>
              <div><span>咖啡馆</span><i><b style="width: 42%" /></i><em>42%</em></div>
              <div><span>翻书声</span><i><b style="width: 50%" /></i><em>50%</em></div>
            </div>
          </div>
          <div class="comp-mock-note">
            <div class="cmn-head"><span>每日一句 · 深夜树洞</span><em>刚刚</em></div>
            <p>“允许自己偶尔慢半拍，听一会儿雨声、喝杯热饮，明天继续加油。”</p>
            <div class="cmn-foot"><span>— 晚风旅人</span><b>抱抱 28 · 同感 19</b></div>
          </div>
        </div>
        <div class="ss-copy">
          <span class="ss-tag">05 · FOCUS &amp; COMPANION STUDIO</span>
          <h3>悬浮黑胶伴学音乐舱与深夜树洞，让准备期更有温度</h3>
          <p>除了硬核校招数据，职析也为你留了一处温柔安静的角落。内置原创免版权纯音，支持后台批量上传 MP3 / M4A 等多格式音频，可叠加零版权白噪音混音与联动番茄钟，累了还能在匿名树洞留一张心情纸条。</p>
          <ul class="ss-list">
            <li>Web Audio 实时合成雨声、咖啡馆、壁炉、蝉鸣与翻书声</li>
            <li>15 / 25 / 45 分钟番茄钟自动联动音乐，结束播放温柔风铃</li>
            <li>「每日一句」翻页纸卡 + 匿名树洞便签墙，支持抱抱与同感</li>
          </ul>
        </div>
      </div>
    </section>

    <!-- 板块 1.8：左边高清带配音教学视频 + 右边分节操作目录 -->
    <TutorialVideoSection />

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
        <h2>九大核心模块，注册登录后全面解锁</h2>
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

    <!-- 板块 4：GitHub 开源项目介绍专区 -->
    <section class="ji-container section-space ji-reveal">
      <div class="gh-showcase-card">
        <div class="gh-left">
          <div class="gh-eyebrow">
            <svg viewBox="0 0 16 16" width="16" height="16" fill="currentColor" aria-hidden="true">
              <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0016 8c0-4.42-3.58-8-8-8z"/>
            </svg>
            <span>OPEN SOURCE ON GITHUB</span>
            <span class="gh-ver">main · v1.0</span>
          </div>
          <h2>代码完全透明，欢迎 Star、Fork 与共建</h2>
          <p>
            <strong>Mental-6184 / JobInsight</strong> 采用前后端分离与 Docker Compose 一键部署架构，完整开源飞书多维表格采集脚本、Leaflet 热力地图、就业决策 BI 大屏与多专职 AI Agent 治理代码。
          </p>

          <div class="gh-clone-box">
            <code>{{ CLONE_CMD }}</code>
            <button type="button" class="gh-copy-btn" @click="copyCloneCmd">
              {{ cloneCopied ? '已复制 ✓' : '复制命令' }}
            </button>
          </div>

          <div class="gh-actions">
            <a :href="GITHUB_URL" target="_blank" rel="noopener noreferrer" class="gh-btn primary">
              访问 GitHub 仓库 ↗
            </a>
            <a :href="`${GITHUB_URL}/stargazers`" target="_blank" rel="noopener noreferrer" class="gh-btn">
              ★ Star 支持项目
            </a>
            <a :href="`${GITHUB_URL}/issues`" target="_blank" rel="noopener noreferrer" class="gh-btn">
              提交 Issue / 建议
            </a>
          </div>
        </div>

        <div class="gh-right">
          <div class="gh-repo-meta">
            <div class="gh-rm-head">
              <strong>Mental-6184 / JobInsight</strong>
              <span>Public</span>
            </div>
            <p>校招岗位信息聚合、地理热力雷达、截止日历与 AI Agent 分析平台</p>
            <div class="gh-stack-grid">
              <div><b>Backend</b><span>Spring Boot 3.2 · JWT</span></div>
              <div><b>Frontend</b><span>Vue 3 · TypeScript · Vite</span></div>
              <div><b>Storage</b><span>MySQL 8.0 · Redis 7</span></div>
              <div><b>Visual</b><span>Leaflet · ECharts 5</span></div>
              <div><b>Security</b><span>SVG 验证码 · AES-256 · SSRF</span></div>
              <div><b>AI &amp; Cozy</b><span>4 Agents · 白噪音 · 树洞</span></div>
            </div>
          </div>
        </div>
      </div>
    </section>

    <section class="ji-container cta-section ji-reveal">
      <div class="cta-launchpad">
        <div class="cta-glow" aria-hidden="true" />
        <div class="cta-lp-left">
          <span class="cta-eyebrow">START YOUR JOURNEY · FREE &amp; OPEN SOURCE</span>
          <h2>准备好开启数据驱动的校招季了吗？</h2>
          <p>30 秒完成免费注册，解锁全国省市热力地图、Offer 算账对比、简历一键诊断与 4 大专职 AI Agent。</p>

          <div class="cta-trust-pills">
            <span><i>✓</i> {{ animatedJobs || '10,336' }}+ 实时在招</span>
            <span><i>✓</i> 全屏极光开场 + 教学视频</span>
            <span><i>✓</i> 伴学白噪音 · 番茄钟 · 树洞</span>
            <span><i>✓</i> 免费开源零广告</span>
          </div>

          <div class="cta-actions">
            <template v-if="!authStore.isAuthenticated">
              <button type="button" class="cta-btn-white" @click="router.push('/register')">免费注册 · 立即出发 →</button>
              <button type="button" class="cta-btn-ghost" @click="router.push('/login')">已有账号登录</button>
            </template>
            <button v-else type="button" class="cta-btn-white" @click="router.push('/explore')">进入求职工作台 →</button>
          </div>
        </div>

        <div class="cta-lp-right">
          <button type="button" class="cta-path-card" @click="goFeature('/jobs')">
            <span class="cpc-tag">应届求职者</span>
            <strong>精准筛选 &amp; 投递追踪</strong>
            <small>10,000+ 岗位聚合 · 截止日历 .ics 提醒</small>
            <em>↗</em>
          </button>
          <button type="button" class="cta-path-card" @click="goFeature('/offers')">
            <span class="cpc-tag blue">决策对比党</span>
            <strong>热力地图 &amp; Offer 算账</strong>
            <small>税后年包 · 城市生活成本 · 结余排行</small>
            <em>↗</em>
          </button>
          <a :href="GITHUB_URL" target="_blank" rel="noopener noreferrer" class="cta-path-card">
            <span class="cpc-tag green">开源开发者</span>
            <strong>Fork / Star 源码共建</strong>
            <small>Spring Boot 3 + Vue 3 + Leaflet 全栈</small>
            <em>↗</em>
          </a>
        </div>
      </div>
    </section>

    <!-- 底部极简一键返回顶部入口（居中开放排版，不遮挡右下角悬浮黑胶播放器） -->
    <div class="ji-container back-top-band">
      <span class="btb-line" aria-hidden="true" />
      <button type="button" class="btb-btn" @click="scrollToTop">
        <span class="btb-arrow" aria-hidden="true">↑</span>
        <span>返回顶部</span>
      </button>
      <span class="btb-line" aria-hidden="true" />
    </div>
  </div>
</template>

<style scoped>
.landing-page {
  padding-bottom: 36px;
}
.back-top-band {
  margin-top: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 18px;
}
.btb-line {
  flex: 1;
  max-width: 180px;
  height: 1px;
  background: linear-gradient(90deg, rgba(20, 20, 19, 0.02), rgba(20, 20, 19, 0.12));
}
.btb-line:last-child {
  background: linear-gradient(90deg, rgba(20, 20, 19, 0.12), rgba(20, 20, 19, 0.02));
}
.btb-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 6px 14px;
  border: 0;
  background: transparent;
  font-family: inherit;
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
  transition: color 0.18s ease, transform 0.18s ease;
}
.btb-arrow {
  display: inline-flex;
  transition: transform 0.22s cubic-bezier(0.22, 1, 0.36, 1);
}
.btb-btn:hover {
  color: #c96442;
}
.btb-btn:hover .btb-arrow {
  transform: translateY(-3px);
}
.hero-stage {
  position: relative;
  overflow: hidden;
  color: #ffffff;
  background: #0a1428;
  padding: 46px 0 36px;
}
.hero-instant-mesh {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(circle at 68% 42%, rgba(37, 99, 235, 0.22) 0%, transparent 48%),
    radial-gradient(circle at 24% 68%, rgba(201, 100, 66, 0.14) 0%, transparent 44%),
    linear-gradient(135deg, #070e1c 0%, #0d182d 55%, #091224 100%);
  pointer-events: none;
  z-index: 0;
}
.leaflet-bg-layer {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
  z-index: 0;
  background: transparent;
  opacity: 0.92;
  transition: opacity 0.45s ease;
}
/* 高德瓦片暗夜深蓝滤镜（零 API Key、多域名分片秒开、保留真实路网/水系/境界） */
:deep(.leaflet-bg-layer .leaflet-tile-pane) {
  filter: invert(92%) hue-rotate(188deg) brightness(0.68) contrast(1.16) saturate(0.88);
  opacity: 0.55;
  transition: opacity 0.55s ease;
}
:deep(.leaflet-bg-layer.tiles-ready .leaflet-tile-pane) {
  opacity: 0.9;
}
:deep(.leaflet-bg-layer .leaflet-container),
.leaflet-bg-layer {
  background: transparent !important;
}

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
  color: #cbd5e1;
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.08em;
  margin-bottom: 18px;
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
  height: 44px;
  padding: 0 24px;
  border-radius: 10px;
  border: 0;
  background: #fcfbf8;
  color: #141413;
  font-size: 14.5px;
  font-weight: 600;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease, background-color 0.18s ease;
}
.btn-primary:hover {
  transform: translateY(-1px);
  background: #ffffff;
  box-shadow: 0 10px 24px rgba(255, 255, 255, 0.18);
}
.btn-outline {
  height: 44px;
  padding: 0 22px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.28);
  background: rgba(255, 255, 255, 0.08);
  color: #ffffff;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.16s ease, border-color 0.16s ease;
}
.btn-outline:hover { background: rgba(255, 255, 255, 0.16); border-color: rgba(255, 255, 255, 0.45); }
.btn-gh-pill {
  height: 44px;
  padding: 0 16px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.18);
  background: rgba(20, 20, 19, 0.42);
  color: #e2e8f0;
  font-size: 13.5px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  transition: background-color 0.16s ease, border-color 0.16s ease, color 0.16s ease;
}
.btn-gh-pill:hover {
  background: rgba(255, 255, 255, 0.16);
  border-color: rgba(255, 255, 255, 0.42);
  color: #ffffff;
}
.hero-stats { display: flex; align-items: center; gap: 24px; flex-wrap: wrap; }
.hs-item strong { display: block; font-size: 28px; font-weight: 700; color: #ffffff; font-variant-numeric: tabular-nums; }
.hs-item span { font-size: 12px; color: #cbd5e1; }
.hs-div { width: 1px; height: 34px; background: rgba(255, 255, 255, 0.18); }

/* 创新重设计：GEO-ORBIT RADAR 地理轨迹轨道仪（图5） */
.geo-orbit-console {
  position: relative;
  overflow: hidden;
  padding: 18px;
  border-radius: 22px;
  background: rgba(11, 16, 28, 0.76);
  backdrop-filter: blur(22px) saturate(165%);
  -webkit-backdrop-filter: blur(22px) saturate(165%);
  border: 1px solid rgba(255, 255, 255, 0.15);
  box-shadow: 0 28px 64px rgba(0, 0, 0, 0.46), inset 0 1px 0 rgba(255, 255, 255, 0.08);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.goc-sweep {
  position: absolute;
  top: -110px;
  right: -90px;
  width: 280px;
  height: 280px;
  border-radius: 50%;
  background: conic-gradient(from 0deg, rgba(201, 100, 66, 0.22), rgba(56, 189, 248, 0.08) 25%, transparent 55%);
  animation: spinSlow 11s linear infinite;
  pointer-events: none;
}
.goc-head {
  position: relative;
  z-index: 1;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.goc-brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.1em;
  color: #e2e8f0;
}
.goc-head-right {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.goc-live {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.08em;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(16, 185, 129, 0.18);
  border: 1px solid rgba(52, 211, 153, 0.35);
  color: #6ee7b7;
}
.goc-live i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #34d399;
}
.goc-ctrl {
  width: 22px;
  height: 22px;
  border-radius: 6px;
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: rgba(255, 255, 255, 0.06);
  color: #e2e8f0;
  font-size: 14px;
  line-height: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.goc-ctrl:hover {
  background: rgba(255, 255, 255, 0.16);
}
.goc-progress-bar {
  position: relative;
  z-index: 1;
  height: 2px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.09);
  overflow: hidden;
}
.goc-progress-bar span {
  display: block;
  height: 100%;
  background: linear-gradient(90deg, #c96442, #f4b084);
  transition: width 0.09s linear;
}
.goc-core {
  position: relative;
  z-index: 1;
  padding: 15px 16px;
  border-radius: 15px;
  background: linear-gradient(135deg, rgba(255, 255, 255, 0.085), rgba(255, 255, 255, 0.035));
  border: 1px solid rgba(255, 255, 255, 0.13);
  animation: jiFadeUp 0.28s ease;
}
.goc-core-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}
.goc-pin-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  font-weight: 600;
  color: #f4b084;
  background: rgba(201, 100, 66, 0.2);
  border: 1px solid rgba(244, 176, 132, 0.3);
  padding: 2px 9px;
  border-radius: 999px;
}
.goc-pin-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #f4b084;
}
.goc-coords {
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 11px;
  color: #94a3b8;
  font-variant-numeric: tabular-nums;
}
.goc-core-mid {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 12px;
}
.goc-monogram {
  width: 40px;
  height: 40px;
  border-radius: 11px;
  background: linear-gradient(135deg, #c96442, #7c2d12);
  color: #ffffff;
  font-size: 17px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  box-shadow: 0 8px 18px rgba(201, 100, 66, 0.28);
}
.goc-core-info {
  min-width: 0;
  flex: 1;
}
.goc-company {
  margin: 0 0 6px;
  font-size: 16px;
  font-weight: 700;
  line-height: 1.35;
  color: #ffffff;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.goc-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.goc-tags span {
  font-size: 11px;
  color: #cbd5e1;
  background: rgba(255, 255, 255, 0.08);
  padding: 1px 7px;
  border-radius: 5px;
}
.goc-core-metrics {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  padding-top: 10px;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
}
.goc-job-stat {
  display: flex;
  align-items: baseline;
  gap: 7px;
}
.goc-job-stat strong {
  font-size: 22px;
  font-weight: 700;
  color: #6ee7b7;
  line-height: 1;
  font-variant-numeric: tabular-nums;
}
.goc-job-stat span {
  font-size: 11.5px;
  color: #94a3b8;
}
.goc-signal-bars {
  display: inline-flex;
  align-items: flex-end;
  gap: 3px;
  height: 22px;
}
.goc-signal-bars i {
  width: 4px;
  border-radius: 2px;
  background: rgba(148, 163, 184, 0.35);
}
.goc-signal-bars i.hot {
  background: #f4b084;
}

.goc-matrix {
  position: relative;
  z-index: 1;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 6px;
}
.goc-node {
  padding: 7px 8px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(255, 255, 255, 0.04);
  color: #cbd5e1;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.16s ease, background-color 0.16s ease, transform 0.16s ease;
}
.goc-node:hover {
  border-color: rgba(244, 176, 132, 0.4);
  background: rgba(255, 255, 255, 0.09);
  transform: translateY(-1px);
}
.goc-node.active {
  background: rgba(201, 100, 66, 0.2);
  border-color: rgba(244, 176, 132, 0.65);
  color: #ffffff;
}
.goc-node-top {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 5px;
}
.goc-node-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #475569;
  flex-shrink: 0;
}
.goc-node.active .goc-node-dot {
  background: #f4b084;
}
.goc-node-city {
  font-size: 11px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  flex: 1;
}
.goc-node-top em {
  font-style: normal;
  font-size: 10px;
  color: #94a3b8;
  font-variant-numeric: tabular-nums;
}
.goc-node.active .goc-node-top em {
  color: #f4b084;
}
.goc-node-bar {
  height: 3px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.08);
  overflow: hidden;
}
.goc-node-bar i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: rgba(96, 165, 250, 0.55);
}
.goc-node.active .goc-node-bar i {
  background: #f4b084;
}

.goc-telemetry-strip {
  position: relative;
  z-index: 1;
  display: flex;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 11px;
  color: #94a3b8;
  padding: 2px 2px 0;
}
.goc-telemetry-strip b {
  color: #cbd5e1;
  font-weight: 600;
  margin-right: 4px;
}

.goc-foot-btn {
  position: relative;
  z-index: 1;
  width: 100%;
  padding: 11px 16px;
  border-radius: 12px;
  border: 0;
  background: #c96442;
  color: #ffffff;
  font-size: 12.5px;
  font-weight: 600;
  display: flex;
  justify-content: space-between;
  align-items: center;
  cursor: pointer;
  transition: background-color 0.16s ease, transform 0.16s ease;
}
.goc-foot-btn:hover {
  background: #b85334;
  transform: translateY(-1px);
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
.vt-controls { display: inline-flex; align-items: center; gap: 8px; }
.vt-timecode { font-family: ui-monospace, SFMono-Regular, monospace; font-size: 11.5px; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }
.vt-speed-btn {
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid var(--ji-border);
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}
.vt-speed-btn:hover { background: var(--ji-surface); color: var(--ji-ink); }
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
.reel-img-frame {
  position: relative;
  border-radius: 16px;
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 0.14);
  aspect-ratio: 16 / 9;
  background: #0d1117;
}
.reel-ken-burns {
  width: 100%;
  height: 100%;
  object-fit: cover;
  animation: kenBurns 9s ease-in-out infinite alternate;
}
@keyframes kenBurns {
  from { transform: scale(1) translate(0, 0); }
  to { transform: scale(1.07) translate(-1.2%, -0.8%); }
}
.reel-live-chip {
  position: absolute;
  left: 12px;
  bottom: 12px;
  padding: 4px 10px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.82);
  border: 1px solid rgba(244, 176, 132, 0.45);
  color: #f4b084;
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.06em;
}
.reel-live-chip.emerald {
  border-color: rgba(52, 211, 153, 0.45);
  color: #6ee7b7;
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

.cta-section { padding-top: 56px; }
.cta-launchpad {
  position: relative;
  overflow: hidden;
  padding: 40px 44px;
  border-radius: 26px;
  background: #141413;
  color: #faf9f5;
  border: 1px solid rgba(255, 255, 255, 0.08);
  display: grid;
  grid-template-columns: 1.15fr 0.85fr;
  gap: 36px;
  align-items: center;
  background-image:
    radial-gradient(rgba(255, 255, 255, 0.06) 1px, transparent 1px);
  background-size: 22px 22px;
}
.cta-glow {
  position: absolute;
  top: -120px;
  left: -80px;
  width: 360px;
  height: 360px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(201, 100, 66, 0.28) 0%, transparent 65%);
  pointer-events: none;
}
.cta-lp-left, .cta-lp-right { position: relative; z-index: 1; min-width: 0; }
.cta-eyebrow {
  display: inline-block;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.14em;
  color: #f4b084;
  margin-bottom: 10px;
}
.cta-lp-left h2 {
  margin: 0 0 10px;
  font-size: 29px;
  letter-spacing: -0.025em;
  color: #ffffff;
}
.cta-lp-left p {
  margin: 0 0 18px;
  color: #c8c6be;
  font-size: 14.5px;
  line-height: 1.7;
  max-width: 520px;
}
.cta-trust-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 22px;
}
.cta-trust-pills span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 11px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.07);
  border: 1px solid rgba(255, 255, 255, 0.1);
  color: #e2e1db;
  font-size: 12px;
}
.cta-trust-pills i { font-style: normal; color: #6ee7b7; font-weight: 700; }
.cta-actions { display: flex; gap: 12px; flex-wrap: wrap; }
.cta-btn-white {
  height: 46px;
  padding: 0 26px;
  border-radius: 999px;
  border: 0;
  background: #faf9f5;
  color: #141413;
  font-size: 14.5px;
  font-weight: 600;
  cursor: pointer;
  transition: transform 0.16s ease, background-color 0.16s ease;
}
.cta-btn-white:hover { background: #ffffff; transform: translateY(-1px); }
.cta-btn-ghost {
  height: 46px;
  padding: 0 22px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.28);
  background: rgba(255, 255, 255, 0.05);
  color: #ffffff;
  font-size: 14px;
  cursor: pointer;
}
.cta-btn-ghost:hover { background: rgba(255, 255, 255, 0.14); }

.cta-lp-right {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.cta-path-card {
  position: relative;
  width: 100%;
  padding: 14px 40px 14px 16px;
  border-radius: 14px;
  border: 1px solid rgba(255, 255, 255, 0.11);
  background: rgba(255, 255, 255, 0.055);
  backdrop-filter: blur(8px);
  color: #faf9f5;
  text-align: left;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 3px;
  transition: border-color 0.16s ease, background-color 0.16s ease, transform 0.16s ease;
}
.cta-path-card:hover {
  border-color: rgba(244, 176, 132, 0.5);
  background: rgba(255, 255, 255, 0.1);
  transform: translateX(3px);
}
.cpc-tag {
  display: inline-block;
  align-self: flex-start;
  font-size: 10.5px;
  font-weight: 700;
  padding: 1px 8px;
  border-radius: 5px;
  background: rgba(201, 100, 66, 0.22);
  color: #f4b084;
  margin-bottom: 2px;
}
.cpc-tag.blue { background: rgba(59, 130, 246, 0.22); color: #93c5fd; }
.cpc-tag.green { background: rgba(16, 185, 129, 0.22); color: #6ee7b7; }
.cta-path-card strong { font-size: 14.5px; color: #ffffff; }
.cta-path-card small { font-size: 12px; color: #a8a7a1; }
.cta-path-card em {
  position: absolute;
  right: 16px;
  top: 50%;
  transform: translateY(-50%);
  font-style: normal;
  font-size: 15px;
  color: #f4b084;
}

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
.vk-avatars span { width: 28px; height: 28px; border-radius: 8px; overflow: hidden; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; }
.vk-avatars span img { width: 88%; height: 88%; object-fit: contain; display: block; }
.av1 { background: linear-gradient(135deg,#FFF4E6,#FFD8A8); }
.av2 { background: #FCE7F3; }
.av2 img { width: 100% !important; height: 100% !important; object-fit: cover !important; }
.av3 { background: linear-gradient(135deg,#F1F5F9,#CBD5E1); }
.av4 { background: linear-gradient(135deg,#1E293B,#334155); }

/* 05 伴学音乐舱 & 深夜树洞展示卡 */
.ss-companion-vis {
  display: flex;
  flex-direction: column;
  gap: 12px;
  background: linear-gradient(145deg, #fffdfa 0%, #f7f1e8 100%);
}
.comp-mock-player {
  padding: 14px;
  border-radius: 14px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.08);
  display: flex;
  flex-direction: column;
  gap: 11px;
}
.cmp-top {
  display: flex;
  align-items: center;
  gap: 10px;
}
.cmp-vinyl {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: #141413;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.cmp-vinyl i {
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: #c96442;
  border: 2px solid #faf9f5;
}
.cmp-meta { flex: 1; min-width: 0; }
.cmp-meta strong { display: block; font-size: 13px; color: #141413; }
.cmp-meta small { display: block; font-size: 11px; color: #7c7b74; }
.cmp-pomo-tag {
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 11.5px;
  font-weight: 700;
  color: #b85334;
  background: #fdf3ed;
  padding: 3px 8px;
  border-radius: 6px;
}
.cmp-mixers {
  display: flex;
  flex-direction: column;
  gap: 7px;
  font-size: 11.5px;
  color: #5e5d59;
}
.cmp-mixers > div {
  display: grid;
  grid-template-columns: 44px 1fr 34px;
  align-items: center;
  gap: 8px;
}
.cmp-mixers i {
  height: 4px;
  border-radius: 999px;
  background: #eceae3;
  overflow: hidden;
  display: block;
}
.cmp-mixers b {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #c96442, #e0986f);
}
.cmp-mixers em {
  font-style: normal;
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 10.5px;
  text-align: right;
  color: #87867f;
}
.comp-mock-note {
  padding: 13px 15px;
  border-radius: 14px;
  background: #fdf3ed;
  border: 1px solid rgba(201, 100, 66, 0.16);
  transform: rotate(-0.6deg);
}
.cmn-head {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  margin-bottom: 6px;
}
.cmn-head span { font-weight: 600; color: #b85334; }
.cmn-head em { font-style: normal; color: #9b8c83; }
.comp-mock-note p {
  margin: 0 0 8px;
  font-size: 12.5px;
  line-height: 1.62;
  color: #2c2825;
}
.cmn-foot {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: #7c7b74;
}
.cmn-foot b { color: #b85334; font-weight: 600; }

.ss-photo-frame {
  position: relative;
  border-radius: 20px;
  overflow: hidden;
  border: 1px solid rgba(20, 20, 19, 0.1);
  aspect-ratio: 16 / 9;
  box-shadow: 0 18px 42px -22px rgba(20, 20, 19, 0.25);
}
.ss-photo-frame.dark { background: #141413; }
.ss-photo-frame.light { background: #faf9f5; }
.ss-photo {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.6s cubic-bezier(0.22, 1, 0.36, 1);
}
.ss-photo-frame:hover .ss-photo { transform: scale(1.035); }
.ss-photo-caption {
  position: absolute;
  left: 14px;
  right: 14px;
  bottom: 14px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  padding: 8px 13px;
  border-radius: 10px;
  background: rgba(20, 20, 19, 0.8);
  backdrop-filter: blur(10px);
  color: #faf9f5;
  font-size: 11.5px;
}
.ss-photo-caption b { color: #f4b084; white-space: nowrap; }
.ss-photo-caption.light {
  background: rgba(255, 255, 255, 0.9);
  border: 1px solid rgba(20, 20, 19, 0.08);
  color: #141413;
}
.ss-photo-caption.light b { color: #c96442; }

/* GitHub 开源项目专区 */
.gh-showcase-card {
  display: grid;
  grid-template-columns: 1.2fr 0.8fr;
  gap: 36px;
  align-items: center;
  padding: 36px 40px;
  border-radius: 26px;
  background: #141413;
  color: #faf9f5;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background-image:
    radial-gradient(circle at 86% 18%, rgba(201, 100, 66, 0.2) 0%, transparent 45%),
    linear-gradient(rgba(255, 255, 255, 0.025) 1px, transparent 1px),
    linear-gradient(90deg, rgba(255, 255, 255, 0.025) 1px, transparent 1px);
  background-size: auto, 28px 28px, 28px 28px;
}
.gh-eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 11.5px;
  font-weight: 700;
  letter-spacing: 0.1em;
  color: #f4b084;
  margin-bottom: 12px;
}
.gh-ver {
  padding: 1px 8px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.1);
  color: #d6d4cd;
  font-size: 10.5px;
  font-weight: 600;
}
.gh-left h2 {
  margin: 0 0 12px;
  font-size: 28px;
  letter-spacing: -0.02em;
  color: #ffffff;
}
.gh-left p {
  margin: 0 0 18px;
  font-size: 14px;
  line-height: 1.75;
  color: #b7b5ad;
}
.gh-left p strong { color: #faf9f5; }
.gh-clone-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 10px 10px 14px;
  border-radius: 12px;
  background: rgba(0, 0, 0, 0.42);
  border: 1px solid rgba(255, 255, 255, 0.12);
  margin-bottom: 18px;
}
.gh-clone-box code {
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 12.5px;
  color: #6ee7b7;
  overflow-x: auto;
  white-space: nowrap;
}
.gh-copy-btn {
  padding: 6px 12px;
  border-radius: 8px;
  border: 0;
  background: rgba(255, 255, 255, 0.12);
  color: #faf9f5;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}
.gh-copy-btn:hover { background: rgba(255, 255, 255, 0.22); }
.gh-actions { display: flex; flex-wrap: wrap; gap: 10px; }
.gh-btn {
  padding: 10px 18px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.2);
  background: rgba(255, 255, 255, 0.06);
  color: #faf9f5;
  font-size: 13px;
  font-weight: 600;
  transition: background-color 0.15s ease, transform 0.15s ease;
}
.gh-btn:hover { background: rgba(255, 255, 255, 0.15); transform: translateY(-1px); }
.gh-btn.primary { background: #faf9f5; color: #141413; border-color: #faf9f5; }
.gh-btn.primary:hover { background: #e8e6df; }

.gh-repo-meta {
  padding: 20px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.055);
  border: 1px solid rgba(255, 255, 255, 0.11);
}
.gh-rm-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
}
.gh-rm-head strong { font-size: 14.5px; color: #ffffff; }
.gh-rm-head span {
  font-size: 10.5px;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.2);
  color: #cbd5e1;
}
.gh-repo-meta p {
  margin: 0 0 14px;
  font-size: 12.5px;
  color: #a8a7a1;
  line-height: 1.55;
}
.gh-stack-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.gh-stack-grid div {
  padding: 8px 10px;
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.07);
}
.gh-stack-grid b { display: block; font-size: 10px; color: #f4b084; margin-bottom: 2px; letter-spacing: 0.04em; text-transform: uppercase; }
.gh-stack-grid span { font-size: 12px; color: #e2e1db; font-weight: 500; }

@media (max-width: 980px) {
  .hero-inner, .scene-box, .vt-scene-tabs, .timeline-flow, .compare-grid, .bento-grid, .split-showcase, .split-showcase.reverse, .gh-showcase-card, .cta-launchpad {
    grid-template-columns: 1fr;
  }
  .goc-matrix {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>

<style>
/* Leaflet 动态背景脉冲标记与飞线样式（非 scoped，供 L.divIcon / SVG 路径直接渲染） */
.ji-bg-radar-pin {
  background: transparent !important;
  border: 0 !important;
}
.jbrp-wrap {
  position: relative;
  width: 24px;
  height: 24px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.jbrp-core {
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: #f4b084;
  border: 2px solid #ffffff;
  box-shadow: 0 0 16px rgba(244, 176, 132, 0.95);
  z-index: 2;
}
.jbrp-ring {
  position: absolute;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  border: 2px solid rgba(244, 176, 132, 0.85);
  animation: jiRadarPulse 2s ease-out infinite;
}
.jbrp-tag {
  position: absolute;
  bottom: 24px;
  left: 50%;
  transform: translateX(-50%);
  white-space: nowrap;
  padding: 3px 9px;
  border-radius: 7px;
  background: rgba(11, 16, 28, 0.88);
  border: 1px solid rgba(244, 176, 132, 0.45);
  color: #faf9f5;
  font-size: 11px;
  font-weight: 600;
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.4);
}
.ji-orbit-arc {
  animation: jiArcFlow 18s linear infinite;
}
@keyframes jiRadarPulse {
  0% { transform: scale(0.75); opacity: 0.9; }
  100% { transform: scale(2.6); opacity: 0; }
}
@keyframes jiArcFlow {
  from { stroke-dashoffset: 0; }
  to { stroke-dashoffset: -120; }
}
</style>
