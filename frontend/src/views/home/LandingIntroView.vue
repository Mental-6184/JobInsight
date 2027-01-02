<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { copyToClipboard } from '@/utils/clipboard'
import { getCompanyShowcaseApi, getStatsDashboardApi, getStatsOverviewApi } from '@/api/stats'
import { detectIpGeo, type IpGeoInfo } from '@/utils/ipGeo'
import TutorialVideoSection from '@/components/TutorialVideoSection.vue'
import type { CompanyShowcaseItem, StatsDashboardVO, StatsOverviewVO } from '@/types/api'

const router = useRouter()
const authStore = useAuthStore()

const leafletBgEl = ref<HTMLElement | null>(null)
const tilesLoaded = ref(false)
const overview = ref<StatsOverviewVO | null>(null)
const dashboardData = ref<StatsDashboardVO | null>(null)
const ipInfo = ref<IpGeoInfo | null>(null)
const showcaseCompanies = ref<CompanyShowcaseItem[]>([])
const activeCompanyIdx = ref(0)
const pinnedCityName = ref<string | null>(null)
const radarPaused = ref(false)
const radarProgress = ref(0)

const cityCoordCatalog: Record<string, { lat: number; lng: number; region: string }> = {
  北京: { lat: 39.9042, lng: 116.4074, region: '京津冀核心枢纽' },
  上海: { lat: 31.2304, lng: 121.4737, region: '长三角金融科技中心' },
  深圳: { lat: 22.5431, lng: 114.0579, region: '大湾区硬科技高地' },
  杭州: { lat: 30.2741, lng: 120.1551, region: '数字经济与云智中心' },
  广州: { lat: 23.1291, lng: 113.2644, region: '华南综合产业重镇' },
  成都: { lat: 30.5723, lng: 104.0665, region: '西南研发与电子重镇' },
  南京: { lat: 32.0603, lng: 118.7969, region: '长三角科教与软件基地' },
  武汉: { lat: 30.5928, lng: 114.3055, region: '华中光谷与智造枢纽' },
  西安: { lat: 34.3416, lng: 108.9398, region: '西北军工与硬核研发' },
  苏州: { lat: 31.2989, lng: 120.5853, region: '高端制造与生物医药' },
  合肥: { lat: 31.8206, lng: 117.2272, region: '集成电路与量子科创' },
  重庆: { lat: 29.563, lng: 106.5516, region: '成渝智能网联与制造' },
  天津: { lat: 39.0842, lng: 117.201, region: '北方先进制造与港航' },
  长沙: { lat: 28.2282, lng: 112.9388, region: '工程机械与新消费中心' }
}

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
    title: '多专职 AI Agent 与检索增强匹配',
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
  const ok = await copyToClipboard(CLONE_CMD)
  if (ok) {
    cloneCopied.value = true
    ElMessage.success('已复制克隆命令')
    window.setTimeout(() => { cloneCopied.value = false }, 2200)
  } else {
    ElMessage.info(`请手动复制：${CLONE_CMD}`)
  }
}

const statsLoaded = ref(false)
const animatedJobs = ref(0)
const animatedCompanies = ref(0)
const animatedCities = ref(0)

let bgMap: L.Map | null = null
let activeMarker: L.Marker | null = null
let hubLayer: L.LayerGroup | null = null
let arcLayer: L.LayerGroup | null = null
let rotateTimer = 0
let demoTimer = 0
let resizeRafId = 0
let heroInView = true
let reelInView = true
let revealObserver: IntersectionObserver | null = null
let visibilityObserver: IntersectionObserver | null = null

interface CityDossierItem {
  city: string
  region: string
  jobCount: number
  sharePct: string
  avgSalaryLabel: string
  lat: number
  lng: number
  sampleCompanies: string[]
}

const defaultCitySeed: Array<{ city: string; count: number; avgSal: number; samples: string[] }> = [
  { city: '北京', count: 1860, avgSal: 18200, samples: ['中国工商银行', '字节跳动', '国网数科'] },
  { city: '上海', count: 1490, avgSal: 17800, samples: ['中国银联', '拼多多', '宝信软件'] },
  { city: '深圳', count: 1280, avgSal: 18500, samples: ['华为技术', '腾讯科技', '比亚迪'] },
  { city: '杭州', count: 920, avgSal: 17400, samples: ['阿里巴巴', '海康威视', '网易'] },
  { city: '广州', count: 780, avgSal: 15600, samples: ['南方电网', '广汽研究院', '唯品会'] },
  { city: '成都', count: 690, avgSal: 14800, samples: ['中国电科', '东方电气', '极米科技'] }
]

const orbitalCities = computed<CityDossierItem[]>(() => {
  const dash = dashboardData.value
  const totalBase = Math.max(1, overview.value?.activeJobs || overview.value?.totalJobs || 1)
  const salaryMap = new Map<string, number>()
  for (const s of dash?.citySalaryTop || []) {
    if (s.name && s.avgSalary && Number(s.avgSalary) > 0) {
      salaryMap.set(s.name.replace(/市$/, ''), Number(s.avgSalary))
    }
  }

  const companyByCity = new Map<string, string[]>()
  for (const item of showcaseCompanies.value) {
    const cleanCity = (item.city || '').replace(/市$/, '').trim()
    if (!cleanCity || !item.companyName) continue
    const arr = companyByCity.get(cleanCity) || []
    const shortName = item.companyName.replace(/（.*?）|\(.*?\)/g, '').trim()
    if (shortName && !arr.includes(shortName) && arr.length < 3) {
      arr.push(shortName)
      companyByCity.set(cleanCity, arr)
    }
  }

  const rawTop = (dash?.cityTop15 || [])
    .map((x) => ({ city: String(x.name || '').replace(/市$/, '').trim(), count: Number(x.value || 0) }))
    .filter((x) => x.city && x.city !== '全国' && x.city !== '未知' && x.count > 5)
    .slice(0, 6)

  if (rawTop.length >= 4) {
    return rawTop.map((row, idx) => {
      const seed = defaultCitySeed.find((d) => d.city === row.city) || defaultCitySeed[idx % defaultCitySeed.length]
      const meta = cityCoordCatalog[row.city]
      const matchedShowcase = showcaseCompanies.value.find((c) => (c.city || '').includes(row.city))
      const lat = meta?.lat ?? Number(matchedShowcase?.lat || seed ? cityCoordCatalog[seed.city].lat : 34.5)
      const lng = meta?.lng ?? Number(matchedShowcase?.lng || seed ? cityCoordCatalog[seed.city].lng : 113.5)
      const sal = salaryMap.get(row.city)
      const pct = ((row.count / totalBase) * 100).toFixed(1)
      return {
        city: row.city,
        region: meta?.region || '重点校招城市集群',
        jobCount: row.count,
        sharePct: `${pct}%`,
        avgSalaryLabel: sal ? `¥${(sal / 1000).toFixed(1)}K/月` : `占比 ${pct}%`,
        lat,
        lng,
        sampleCompanies: companyByCity.get(row.city)?.length ? companyByCity.get(row.city)! : (seed?.samples || ['重点校招名企'])
      }
    })
  }

  return defaultCitySeed.map((seed) => {
    const meta = cityCoordCatalog[seed.city]
    const pct = ((seed.count / totalBase) * 100).toFixed(1)
    return {
      city: seed.city,
      region: meta.region,
      jobCount: seed.count,
      sharePct: `${pct}%`,
      avgSalaryLabel: `¥${(seed.avgSal / 1000).toFixed(1)}K/月`,
      lat: meta.lat,
      lng: meta.lng,
      sampleCompanies: companyByCity.get(seed.city)?.length ? companyByCity.get(seed.city)! : seed.samples
    }
  })
})

const activeCityDossier = computed<CityDossierItem>(() => {
  const list = orbitalCities.value
  if (pinnedCityName.value) {
    const hit = list.find((c) => c.city.includes(pinnedCityName.value!))
    if (hit) return hit
  }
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
          fillColor: '#221F1D',
          fillOpacity: 0.34,
          color: 'rgba(244, 176, 132, 0.34)',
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
      fillColor: '#F4B084',
      fillOpacity: 0.88,
      color: 'rgba(250,249,245,0.65)',
      weight: 1.2,
      interactive: false
    }).addTo(hubLayer)
  }
}

function syncActiveCompanyOnMap(animate = true) {
  const c = activeCityDossier.value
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

  // 中心点略向右偏移（视觉避开左侧文案区）
  const offsetCenter: [number, number] = [lat + 0.6, lng + 3.2]
  if (animate) {
    bgMap.panTo(offsetCenter, { animate: true, duration: 0.75, easeLinearity: 0.25 })
  } else {
    bgMap.setView(offsetCenter, 5, { animate: false })
  }

  const labelText = escapeLabel(`${c.city} · ${c.jobCount.toLocaleString()} 在招`)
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
  pinnedCityName.value = null
  activeCompanyIdx.value = idx
  radarProgress.value = 0
  syncActiveCompanyOnMap(true)
  const cur = orbitalCities.value[idx % orbitalCities.value.length]
  if (cur?.city) {
    window.dispatchEvent(new CustomEvent('ji-hero-city-sync', { detail: { city: cur.city } }))
  }
}

function stepShowcase(delta: number) {
  pinnedCityName.value = null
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

  if (window.scrollY > 360) {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  radarProgress.value = 0

  if (city === '全国') {
    pinnedCityName.value = null
    radarPaused.value = false
    bgMap?.flyTo([35.2, 108.5], 4, { animate: true, duration: 0.85, easeLinearity: 0.25 })
    return
  }

  const orbitalIdx = orbitalCities.value.findIndex((item) => item.city && item.city.includes(city))
  if (orbitalIdx >= 0) {
    pinnedCityName.value = null
    activeCompanyIdx.value = orbitalIdx
    syncActiveCompanyOnMap(true)
    return
  }

  const coords = remoteCityCenters[city]
  if (coords && bgMap) {
    pinnedCityName.value = city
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
  if (resizeRafId) return
  resizeRafId = window.requestAnimationFrame(() => {
    resizeRafId = 0
    bgMap?.invalidateSize({ animate: false })
  })
}

const timelineSteps = [
  { num: '01', title: '多源聚合去重', desc: '飞书双表采集与推广员外链抓取双管齐下，按业务指纹自动去重清洗并定期更新截止状态。' },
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
  { tag: 'FEISHU SYNC', title: '多源飞书实时同步引擎', desc: '深度解析飞书多维表格与公众号/官网原文链接，精准同步最新校招、实习、央国企与事业编机会。', path: '/jobs', accent: '#141413' },
  { tag: 'GEO HEATMAP', title: '高德坐标与省市下钻地图', desc: '标准路网 / 暗夜 / 卫星三底图叠加暖陶土热力，平滑飞行放大至省内城市气泡与全球 IP 定位信标。', path: '/map', accent: '#2B6B56' },
  { tag: 'DECISION BI', title: '就业分析与独立态势大屏', desc: '双轴薪酬对比、行业结构环形图与暖纸全屏态势大屏（/screen），叠加终端 IP 与安全运行监控。', path: '/analysis', accent: '#C96442' },
  { tag: 'AI AGENTS', title: '双模式 AI Agent 工作台', desc: '支持数据库检索智能体与自由对话，流式输出推理过程、工具轨迹 Trace 与站内岗位引用卡片。', path: '/ai', accent: '#8C5A46' },
  { tag: 'OFFER & RESUME', title: 'Offer 对比器与简历工坊', desc: '最多 4 个 Offer 横向算清税后年包、生活成本与净结余；多版本简历关联真实库一键诊断技能缺口。', path: '/offers', accent: '#C96442' },
  { tag: 'INTERVIEW & DDL', title: '面经情报与宣讲 .ics 日历', desc: '企业库绑定笔面试真题与避坑指南，截止日历与宣讲双选日程支持一键导出至手机/电脑系统日历。', path: '/interviews', accent: '#575651' },
  { tag: 'WORKFLOW', title: '拖拽看板与 32 款头像工坊', desc: '5 列 Trello 式投递看板配复盘笔记、订阅自动匹配提醒与 8 大系列共 32 款个性化头像实时切换。', path: '/user', accent: '#B45309' },
  { tag: 'COMPANION', title: '伴学音乐舱与深夜树洞', desc: '悬浮黑胶纯音 + 多格式音频上传、5 路 Web Audio 白噪音混音、联动番茄钟与匿名心情树洞便签墙。', path: '/explore', accent: '#2B6B56' },
  { tag: 'GOVERNANCE & SDL', title: '后台治理与全链路安全', desc: 'Redis 查询缓存防风暴、SVG 图形验证码、AES-256-GCM 加密、安全删号与批量音频上传管理。', path: '/admin/jobs', accent: '#141413' }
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

  // 并行拉取全库聚合指标、城市分布榜单与真实企业样本
  Promise.all([
    getStatsOverviewApi().catch(() => null),
    getCompanyShowcaseApi(60).catch(() => []),
    getStatsDashboardApi().catch(() => null)
  ]).then(([ov, showcase, dash]) => {
    if (ov) {
      overview.value = ov
      statsLoaded.value = true
      countUp(ov.activeJobs || ov.totalJobs || 0, (v) => (animatedJobs.value = v))
      countUp(ov.totalCompanies || 0, (v) => (animatedCompanies.value = v))
      countUp(ov.totalCities || 0, (v) => (animatedCities.value = v))
    }
    if (dash) {
      dashboardData.value = dash
    }
    if (Array.isArray(showcase) && showcase.length) {
      showcaseCompanies.value = showcase
    }
    activeCompanyIdx.value = 0
    syncActiveCompanyOnMap(false)
  })

  // 监听 Hero 与产品演播厅是否在视口内，离屏自动暂停 90ms 进度定时器
  const heroEl = document.querySelector('.hero-stage')
  const reelEl = document.querySelector('.video-theatre')
  if (typeof IntersectionObserver !== 'undefined' && (heroEl || reelEl)) {
    visibilityObserver = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.target === heroEl) heroInView = entry.isIntersecting
          if (entry.target === reelEl) reelInView = entry.isIntersecting
        })
      },
      { threshold: 0 }
    )
    if (heroEl) visibilityObserver.observe(heroEl)
    if (reelEl) visibilityObserver.observe(reelEl)
  }

  // 右侧轨迹仪平滑进度条驱动（悬停、离屏或后台标签页自动暂停）
  rotateTimer = window.setInterval(() => {
    if (radarPaused.value || document.hidden || !heroInView) return
    radarProgress.value += 2.2
    if (radarProgress.value >= 100) {
      radarProgress.value = 0
      pinnedCityName.value = null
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

  // 产品演播室进度条驱动（支持 1x / 1.5x 倍速，离屏或后台自动暂停）
  demoTimer = window.setInterval(() => {
    if (!demoPlaying.value || document.hidden || !reelInView) return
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
  if (resizeRafId) window.cancelAnimationFrame(resizeRafId)
  window.clearInterval(rotateTimer)
  window.clearInterval(demoTimer)
  revealObserver?.disconnect()
  visibilityObserver?.disconnect()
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
              <strong>{{ statsLoaded ? `${animatedJobs.toLocaleString()}+` : '—' }}</strong>
              <span>核验在招校招岗位</span>
            </div>
            <div class="hs-div" />
            <div class="hs-item">
              <strong>{{ statsLoaded ? `${animatedCompanies.toLocaleString()}+` : '—' }}</strong>
              <span>重点覆盖招聘单位</span>
            </div>
            <div class="hs-div" />
            <div class="hs-item">
              <strong>{{ statsLoaded ? `${animatedCities.toLocaleString()}+` : '—' }}</strong>
              <span>覆盖全国核心城市</span>
            </div>
          </div>
        </div>

        <div class="hero-right">
          <div
            class="geo-hud"
            @mouseenter="radarPaused = true"
            @mouseleave="radarPaused = false"
          >
            <div class="gh-top">
              <div class="gh-status">
                <span class="gh-dot" />
                <span>LIVE GEO</span>
                <template v-if="activeCityDossier">
                  <span class="gh-sep">/</span>
                  <span class="gh-coord">
                    {{ activeCityDossier.lng.toFixed(2) }}°E · {{ activeCityDossier.lat.toFixed(2) }}°N
                  </span>
                </template>
              </div>
              <div class="gh-nav">
                <button type="button" class="gh-nav-btn" aria-label="上一城市" @click="stepShowcase(-1)">‹</button>
                <button type="button" class="gh-nav-btn" aria-label="下一城市" @click="stepShowcase(1)">›</button>
              </div>
            </div>

            <div v-if="activeCityDossier" :key="activeCityDossier.city" class="gh-body">
              <div class="gh-city-head">
                <h3 class="gh-city">{{ activeCityDossier.city }}</h3>
                <span class="gh-region">{{ activeCityDossier.region }}</span>
              </div>

              <div class="gh-metrics">
                <div class="gh-metric">
                  <strong>{{ activeCityDossier.jobCount.toLocaleString() }}</strong>
                  <span>当前核验在招岗位</span>
                </div>
                <div class="gh-metric-div" />
                <div class="gh-metric">
                  <strong class="warm">{{ activeCityDossier.avgSalaryLabel }}</strong>
                  <span>参考月薪 · 全国占 {{ activeCityDossier.sharePct }}</span>
                </div>
              </div>
            </div>

            <div class="gh-cities" role="tablist" aria-label="核心城市切换">
              <button
                v-for="(item, idx) in orbitalCities"
                :key="item.city"
                type="button"
                class="gh-city-tab"
                :class="{ active: activeCityDossier?.city === item.city }"
                @click="selectShowcaseIdx(idx)"
              >
                <span class="gct-name">{{ item.city }}</span>
                <span class="gct-track">
                  <i
                    v-if="activeCityDossier?.city === item.city"
                    :style="{ width: `${radarProgress}%` }"
                  />
                </span>
              </button>
            </div>

            <div class="gh-foot">
              <span v-if="activeCityDossier" class="gh-samples">
                {{ activeCityDossier.sampleCompanies.join(' · ') }}
              </span>
              <button type="button" class="gh-link" @click="goFeature('/map')">
                {{ authStore.isAuthenticated ? '进入热力地图' : '探索全库坐标' }} <span>↗</span>
              </button>
            </div>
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
    <section class="ji-container section-space reel-section ji-reveal">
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
                <div v-for="item in orbitalCities.slice(0, 4)" :key="item.city">
                  <span>{{ item.city }}</span>
                  <i><b :style="{ width: `${Math.min(100, Math.max(18, Math.round((item.jobCount / Math.max(1, orbitalCities[0]?.jobCount || 1)) * 100)))}%` }" /></i>
                  <em>{{ item.jobCount.toLocaleString() }} 岗</em>
                </div>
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
              <h3>四维简历诊断 + 数据库检索增强问答</h3>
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
            <b>已落图 {{ (overview?.validGeoJobs || overview?.activeJobs || 0).toLocaleString() }} 岗</b>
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
            <li>所有岗位推荐均检索自 MySQL 实时在招库，并支持一键跳转原岗位核验</li>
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
            <span><i>✓</i> {{ statsLoaded ? `${animatedJobs.toLocaleString()}+` : '实时同步' }} 在招岗位</span>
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
  color: #faf9f5;
  background: #141413;
  padding: 56px 0 46px;
}
.hero-instant-mesh {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(circle at 72% 40%, rgba(201, 100, 66, 0.2) 0%, transparent 50%),
    radial-gradient(circle at 22% 72%, rgba(244, 176, 132, 0.1) 0%, transparent 45%),
    linear-gradient(135deg, #111110 0%, #191815 55%, #121210 100%);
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
/* 高德瓦片暗夜炭墨滤镜 */
:deep(.leaflet-bg-layer .leaflet-tile-pane) {
  filter: invert(94%) sepia(14%) saturate(0.45) brightness(0.62) contrast(1.12);
  opacity: 0.5;
  transition: opacity 0.55s ease;
}
:deep(.leaflet-bg-layer.tiles-ready .leaflet-tile-pane) {
  opacity: 0.85;
}
:deep(.leaflet-bg-layer .leaflet-container),
.leaflet-bg-layer {
  background: transparent !important;
}

.hero-scrim {
  position: absolute;
  inset: 0;
  z-index: 1;
  background: linear-gradient(
    95deg,
    rgba(20, 20, 19, 0.92) 0%,
    rgba(20, 20, 19, 0.68) 46%,
    rgba(20, 20, 19, 0.28) 100%
  );
  pointer-events: none;
}
.hero-inner {
  position: relative;
  z-index: 2;
  display: grid;
  grid-template-columns: 1.06fr 0.94fr;
  gap: 52px;
  align-items: center;
}
.hero-left,
.hero-right {
  min-width: 0;
}
.hero-pill {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  color: #c8c6be;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.08em;
  margin-bottom: 20px;
}
.live-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #c96442;
  animation: jiPulseRing 2s infinite;
}
.hero-h1 {
  margin: 0 0 20px;
  font-family: var(--ji-font-serif);
  font-size: clamp(40px, 4.6vw, 60px);
  line-height: 1.1;
  letter-spacing: -0.03em;
  font-weight: 500;
}
.hero-h1 span {
  color: #e69d7a;
}
.hero-lead {
  margin: 0 0 32px;
  font-size: 16px;
  line-height: 1.8;
  color: #d6d4cd;
  max-width: 580px;
}
.hero-lead strong { color: #faf9f5; }
.hero-cta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 36px;
}
.btn-primary {
  height: 48px;
  padding: 0 26px;
  border-radius: 8px;
  border: 0;
  background: #faf9f5;
  color: #141413;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.16s ease, color 0.16s ease;
}
.btn-primary:hover {
  background: #c96442;
  color: #ffffff;
}
.btn-outline {
  height: 48px;
  padding: 0 24px;
  border-radius: 8px;
  border: 1px solid rgba(250, 249, 245, 0.28);
  background: rgba(255, 255, 255, 0.06);
  color: #faf9f5;
  font-size: 14.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.16s ease, border-color 0.16s ease;
}
.btn-outline:hover { background: rgba(255, 255, 255, 0.14); border-color: rgba(250, 249, 245, 0.48); }
.btn-gh-pill {
  height: 48px;
  padding: 0 18px;
  border-radius: 8px;
  border: 1px solid rgba(250, 249, 245, 0.18);
  background: rgba(20, 20, 19, 0.56);
  color: #d6d4cd;
  font-size: 14px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  transition: background-color 0.16s ease, border-color 0.16s ease, color 0.16s ease;
}
.btn-gh-pill:hover {
  background: rgba(255, 255, 255, 0.14);
  border-color: rgba(250, 249, 245, 0.42);
  color: #faf9f5;
}
.hero-stats { display: flex; align-items: center; gap: 28px; flex-wrap: wrap; }
.hs-item strong { display: block; font-size: 40px; font-weight: 600; letter-spacing: -0.03em; line-height: 1.05; color: #faf9f5; font-variant-numeric: tabular-nums; margin-bottom: 4px; }
.hs-item span { font-size: 13px; color: #b7b5ad; }
.hs-div { width: 1px; height: 42px; background: rgba(250, 249, 245, 0.16); }

/* 暗夜半透明地理观测台（与暗夜中国路网融为一体，低噪克制） */
.geo-hud {
  position: relative;
  padding: 28px 30px 24px;
  border-radius: 14px;
  background: rgba(20, 20, 19, 0.54);
  backdrop-filter: blur(20px) saturate(125%);
  -webkit-backdrop-filter: blur(20px) saturate(125%);
  border: 1px solid rgba(250, 249, 245, 0.13);
  box-shadow: 0 28px 64px -20px rgba(0, 0, 0, 0.6);
  display: flex;
  flex-direction: column;
  gap: 24px;
  overflow: hidden;
}
.geo-hud::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 1px;
  background: linear-gradient(90deg, rgba(201, 100, 66, 0.72), rgba(250, 249, 245, 0.08) 65%, transparent);
  pointer-events: none;
}
.gh-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.gh-status {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  letter-spacing: 0.08em;
  color: #a8a69e;
}
.gh-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #c96442;
  box-shadow: 0 0 0 4px rgba(201, 100, 66, 0.2);
}
.gh-sep {
  color: rgba(250, 249, 245, 0.22);
}
.gh-coord {
  color: #d6d4cd;
  font-variant-numeric: tabular-nums;
}
.gh-nav {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.gh-nav-btn {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  border: 1px solid rgba(250, 249, 245, 0.14);
  background: rgba(250, 249, 245, 0.04);
  color: #d6d4cd;
  font-size: 16px;
  line-height: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}
.gh-nav-btn:hover {
  background: rgba(250, 249, 245, 0.14);
  border-color: rgba(250, 249, 245, 0.32);
  color: #faf9f5;
}

.gh-body {
  display: flex;
  flex-direction: column;
  gap: 22px;
  animation: jiFadeUp 0.24s ease;
}
.gh-city-head {
  display: flex;
  align-items: baseline;
  gap: 14px;
  flex-wrap: wrap;
}
.gh-city {
  margin: 0;
  font-family: var(--ji-font-serif);
  font-size: 42px;
  line-height: 1.05;
  font-weight: 500;
  letter-spacing: -0.025em;
  color: #faf9f5;
}
.gh-region {
  font-size: 13.5px;
  color: #a8a69e;
}

.gh-metrics {
  display: flex;
  align-items: stretch;
  gap: 28px;
}
.gh-metric {
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.gh-metric strong {
  font-family: var(--ji-font-mono);
  font-size: 30px;
  line-height: 1.05;
  font-weight: 600;
  letter-spacing: -0.025em;
  color: #faf9f5;
  font-variant-numeric: tabular-nums;
}
.gh-metric strong.warm {
  color: #e69d7a;
}
.gh-metric span {
  font-size: 12px;
  color: #8f8d85;
}
.gh-metric-div {
  width: 1px;
  background: rgba(250, 249, 245, 0.12);
}

.gh-cities {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
  padding-top: 4px;
}
.gh-city-tab {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 7px;
  padding: 6px 0 0;
  border: 0;
  background: transparent;
  color: #8f8d85;
  cursor: pointer;
  transition: color 0.15s ease;
}
.gh-city-tab:hover {
  color: #d6d4cd;
}
.gh-city-tab.active {
  color: #faf9f5;
}
.gct-name {
  font-size: 13px;
  font-weight: 500;
  letter-spacing: 0.01em;
}
.gh-city-tab.active .gct-name {
  font-weight: 600;
}
.gct-track {
  width: 100%;
  height: 2px;
  border-radius: 1px;
  background: rgba(250, 249, 245, 0.12);
  overflow: hidden;
}
.gct-track i {
  display: block;
  height: 100%;
  background: #c96442;
  transition: width 0.09s linear;
}

.gh-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding-top: 16px;
  border-top: 1px solid rgba(250, 249, 245, 0.1);
}
.gh-samples {
  font-size: 12.5px;
  color: #9e9c94;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.gh-link {
  flex-shrink: 0;
  border: 0;
  background: transparent;
  padding: 0;
  color: #faf9f5;
  font-size: 13px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  transition: color 0.15s ease;
}
.gh-link:hover {
  color: #e69d7a;
}
.scroll-cue {
  position: relative;
  z-index: 2;
  margin-top: 38px;
  text-align: center;
  font-size: 12.5px;
  color: rgba(250, 249, 245, 0.65);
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

/* 实景模拟演播室 */
.section-space { padding-top: 104px; }
/* 紧跟紧凑型 IP 定位条之后，收窄留白避免视觉断层 */
.reel-section { padding-top: 48px; }
.section-center { text-align: center; max-width: 720px; margin: 0 auto 44px; }
.sec-eyebrow { display: inline-block; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.14em; color: var(--ji-accent); margin-bottom: 12px; }
.section-center h2 { margin: 0 0 14px; font-family: var(--ji-font-serif); font-size: 40px; font-weight: 500; letter-spacing: -0.025em; line-height: 1.15; color: var(--ji-ink); }
.section-center p { margin: 0; font-size: 16px; line-height: 1.75; color: var(--ji-text-secondary); }

.video-theatre {
  background: var(--ji-surface);
  border-radius: 12px;
  border: 1px solid var(--ji-border);
  overflow: hidden;
}
.vt-toolbar {
  padding: 14px 24px;
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  background: var(--ji-surface-soft);
}
.vt-dots { display: flex; gap: 6px; }
.vt-dots i { width: 10px; height: 10px; border-radius: 50%; background: #d6d3cd; }
.vt-dots i:first-child { background: #c96442; }
.vt-dots i:nth-child(2) { background: #d49a6a; }
.vt-dots i:nth-child(3) { background: #2b6b56; }
.vt-title { font-size: 13px; font-weight: 600; color: var(--ji-text-secondary); }
.vt-controls { display: inline-flex; align-items: center; gap: 8px; }
.vt-timecode { font-family: var(--ji-font-mono); font-size: 12px; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }
.vt-speed-btn {
  padding: 5px 11px;
  border-radius: 5px;
  border: 1px solid var(--ji-border-strong);
  background: transparent;
  color: var(--ji-text-secondary);
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.vt-speed-btn:hover { background: var(--ji-surface); color: var(--ji-ink); }
.vt-play-btn {
  padding: 5px 14px;
  border-radius: 5px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-surface);
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}
.reel-img-frame {
  position: relative;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 0.12);
  aspect-ratio: 16 / 9;
  background: #141413;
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
  border-radius: 4px;
  background: rgba(20, 20, 19, 0.86);
  border: 1px solid rgba(244, 176, 132, 0.45);
  color: #f4b084;
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.06em;
}
.reel-live-chip.emerald {
  border-color: rgba(250, 249, 245, 0.35);
  color: #faf9f5;
}
.vt-stage {
  position: relative;
  padding: 40px 44px 48px;
  background: #141413;
  color: #faf9f5;
  min-height: 330px;
}
.scene-box {
  display: grid;
  grid-template-columns: 1.1fr 0.9fr;
  gap: 36px;
  align-items: center;
  animation: jiFadeUp 0.4s ease;
}
.sb-tag {
  display: inline-block;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.12em;
  color: #f4b084;
  margin-bottom: 10px;
}
.scene-box h3 { margin: 0 0 12px; font-family: var(--ji-font-serif); font-size: 28px; font-weight: 500; }
.scene-box p { margin: 0 0 20px; font-size: 14.5px; color: #c8c6be; line-height: 1.75; }
.sb-log-stream { display: flex; flex-direction: column; gap: 8px; font-family: var(--ji-font-mono); font-size: 12.5px; }
.log-row { padding: 9px 13px; border-radius: 6px; background: #1e1d1b; color: #c8c6be; }
.log-row.ok { color: #faf9f5; }
.log-row.active { border: 1px solid rgba(201, 100, 66, 0.55); color: #f4b084; }

.mock-card {
  padding: 22px;
  border-radius: 10px;
  background: #1e1d1b;
  border: 1px solid rgba(250, 249, 245, 0.12);
}
.mc-row { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; font-size: 12.5px; color: #c8c6be; }
.mc-badge { font-style: normal; padding: 3px 9px; border-radius: 4px; background: rgba(201, 100, 66, 0.22); color: #f4b084; font-weight: 600; }
.mc-fields { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; }
.mc-fields label { display: block; font-size: 12px; color: #a8a69e; margin-bottom: 3px; }
.mc-fields strong { font-size: 14.5px; color: #faf9f5; }

.sb-city-bars { display: flex; flex-direction: column; gap: 12px; }
.sb-city-bars > div { display: grid; grid-template-columns: 48px 1fr 72px; gap: 12px; align-items: center; font-size: 13px; }
.sb-city-bars i { height: 6px; border-radius: 2px; background: rgba(255, 255, 255, 0.12); overflow: hidden; }
.sb-city-bars b { display: block; height: 100%; border-radius: 2px; background: linear-gradient(90deg, #c96442, #f4b084); }
.sb-city-bars em { font-style: normal; font-family: var(--ji-font-mono); color: #f4b084; text-align: right; }

.mock-radar-vis {
  position: relative;
  height: 220px;
  border-radius: 10px;
  background: radial-gradient(circle, rgba(201, 100, 66, 0.18) 0%, #1e1d1b 75%);
  border: 1px solid rgba(244, 176, 132, 0.28);
  display: grid;
  place-items: center;
  overflow: hidden;
}
.mrv-ring { position: absolute; border-radius: 50%; border: 1px dashed rgba(244, 176, 132, 0.4); animation: spinSlow 14s linear infinite; }
.mrv-ring.r1 { width: 120px; height: 120px; }
.mrv-ring.r2 { width: 196px; height: 196px; animation-direction: reverse; }
@keyframes spinSlow { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
.mrv-center { font-size: 13.5px; font-weight: 600; color: #faf9f5; z-index: 2; }
.mrv-pin { position: absolute; padding: 4px 10px; border-radius: 4px; background: #141413; border: 1px solid rgba(244, 176, 132, 0.45); color: #faf9f5; font-size: 12px; font-weight: 600; }
.mrv-pin.p1 { bottom: 24px; right: 28px; background: #c96442; border-color: #c96442; }
.mrv-pin.p2 { top: 24px; left: 32px; }
.mrv-pin.p3 { top: 44px; right: 28px; }

.ai-mock-chat { display: flex; flex-direction: column; gap: 10px; }
.amc-q { align-self: flex-end; padding: 10px 15px; border-radius: 8px; background: #c96442; color: #ffffff; font-size: 13.5px; }
.amc-a { padding: 12px 15px; border-radius: 8px; background: #1e1d1b; border: 1px solid rgba(244, 176, 132, 0.3); font-size: 13px; color: #e2dfd7; }
.mock-score-card {
  padding: 22px;
  border-radius: 10px;
  background: #1e1d1b;
  border: 1px solid rgba(250, 249, 245, 0.12);
  display: flex;
  align-items: center;
  gap: 22px;
}
.msc-circle {
  width: 104px; height: 104px; border-radius: 50%; border: 4px solid #f4b084;
  display: flex; flex-direction: column; align-items: center; justify-content: center; flex-shrink: 0;
}
.msc-circle strong { font-size: 34px; line-height: 1; color: #f4b084; font-variant-numeric: tabular-nums; }
.msc-circle span { font-size: 11.5px; color: #c8c6be; margin-top: 4px; }
.msc-bars { display: flex; flex-direction: column; gap: 9px; font-size: 13px; color: #e2dfd7; }

.vt-progress-track { position: absolute; left: 0; right: 0; bottom: 0; height: 3px; background: rgba(255, 255, 255, 0.12); }
.vt-progress-fill { height: 100%; background: linear-gradient(90deg, #c96442, #f4b084); transition: width 0.09s linear; }

.vt-scene-tabs {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  border-top: 1px solid var(--ji-border);
  background: var(--ji-surface);
}
.vt-scene-btn {
  padding: 18px 22px;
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
.vs-step { font-family: var(--ji-font-mono); font-size: 12.5px; font-weight: 700; color: var(--ji-accent); padding-top: 2px; }
.vt-scene-btn strong { display: block; font-size: 14.5px; color: var(--ji-ink); margin-bottom: 4px; }
.vt-scene-btn small { font-size: 12.5px; color: var(--ji-text-secondary); line-height: 1.55; }

/* 时间线一体化排版 */
.timeline-flow {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 28px;
  padding: 36px 0;
  border-top: 1px solid var(--ji-border);
  border-bottom: 1px solid var(--ji-border);
}
.tf-step { min-width: 0; }
.tf-num {
  display: inline-block;
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-weight: 700;
  padding: 3px 9px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-accent-dark);
  margin-bottom: 14px;
}
.tf-step h4 { margin: 0 0 9px; font-size: 18px; font-weight: 600; color: var(--ji-ink); }
.tf-step p { margin: 0; font-size: 14px; color: var(--ji-text-secondary); line-height: 1.75; }

.compare-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 22px; }
.compare-card {
  padding: 22px;
  border-radius: 10px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cmp-before { padding: 16px 18px; border-radius: 8px; background: var(--ji-bg); }
.cmp-after { padding: 16px 18px; border-radius: 8px; background: var(--ji-surface-soft); }
.cmp-tag { display: inline-block; font-size: 12px; font-weight: 600; padding: 2px 8px; border-radius: 4px; margin-bottom: 9px; }
.cmp-tag.bad { background: var(--ji-surface-muted); color: var(--ji-text-secondary); }
.cmp-tag.good { background: var(--ji-ink); color: #faf9f5; }
.compare-card h4 { margin: 0 0 6px; font-size: 16.5px; color: var(--ji-ink); }
.compare-card p { margin: 0; font-size: 13.5px; line-height: 1.7; color: var(--ji-text-secondary); }

.bento-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 20px; }
.bento-item {
  padding: 28px 30px;
  border-radius: 10px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  cursor: pointer;
  transition: border-color 0.18s ease, background-color 0.18s ease;
}
.bento-item:hover { border-color: rgba(20, 20, 19, 0.32); background: #fcfbf8; }
.bi-top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; }
.bi-tag { font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.08em; color: var(--ji-accent) !important; }
.bi-pill { font-size: 12px; padding: 3px 9px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-text-secondary); font-weight: 500; }
.bento-item h3 { margin: 0 0 10px; font-size: 19px; font-weight: 600; color: var(--ji-ink); }
.bento-item p { margin: 0; font-size: 14px; line-height: 1.75; color: var(--ji-text-secondary); }

.cta-section { padding-top: 72px; }
.cta-launchpad {
  position: relative;
  overflow: hidden;
  padding: 48px 52px;
  border-radius: 12px;
  background: #141413;
  color: #faf9f5;
  border: 1px solid rgba(255, 255, 255, 0.08);
  display: grid;
  grid-template-columns: 1.15fr 0.85fr;
  gap: 40px;
  align-items: center;
  background-image:
    radial-gradient(rgba(255, 255, 255, 0.05) 1px, transparent 1px);
  background-size: 22px 22px;
}
.cta-glow {
  position: absolute;
  top: -120px;
  left: -80px;
  width: 360px;
  height: 360px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(201, 100, 66, 0.24) 0%, transparent 65%);
  pointer-events: none;
}
.cta-lp-left, .cta-lp-right { position: relative; z-index: 1; min-width: 0; }
.cta-eyebrow {
  display: inline-block;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.14em;
  color: #f4b084;
  margin-bottom: 12px;
}
.cta-lp-left h2 {
  margin: 0 0 12px;
  font-family: var(--ji-font-serif);
  font-size: 36px;
  font-weight: 500;
  letter-spacing: -0.025em;
  line-height: 1.15;
  color: #ffffff;
}
.cta-lp-left p {
  margin: 0 0 22px;
  color: #c8c6be;
  font-size: 15.5px;
  line-height: 1.75;
  max-width: 540px;
}
.cta-trust-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 26px;
}
.cta-trust-pills span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 11px;
  border-radius: 4px;
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.12);
  color: #e2e1db;
  font-size: 12.5px;
}
.cta-trust-pills i { font-style: normal; color: #f4b084; font-weight: 700; }
.cta-actions { display: flex; gap: 12px; flex-wrap: wrap; }
.cta-btn-white {
  height: 48px;
  padding: 0 28px;
  border-radius: 8px;
  border: 0;
  background: #faf9f5;
  color: #141413;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.16s ease, color 0.16s ease;
}
.cta-btn-white:hover { background: #c96442; color: #ffffff; }
.cta-btn-ghost {
  height: 48px;
  padding: 0 24px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.28);
  background: rgba(255, 255, 255, 0.05);
  color: #ffffff;
  font-size: 14.5px;
  cursor: pointer;
}
.cta-btn-ghost:hover { background: rgba(255, 255, 255, 0.14); }

.cta-lp-right {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cta-path-card {
  position: relative;
  width: 100%;
  padding: 16px 42px 16px 18px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: #1e1d1b;
  color: #faf9f5;
  text-align: left;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 4px;
  transition: border-color 0.16s ease, background-color 0.16s ease;
}
.cta-path-card:hover {
  border-color: rgba(244, 176, 132, 0.55);
  background: #252420;
}
.cpc-tag {
  display: inline-block;
  align-self: flex-start;
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 4px;
  background: rgba(201, 100, 66, 0.22);
  color: #f4b084;
  margin-bottom: 3px;
}
.cpc-tag.blue { background: rgba(250, 249, 245, 0.14); color: #faf9f5; }
.cpc-tag.green { background: rgba(212, 154, 106, 0.2); color: #e2c09d; }
.cta-path-card strong { font-size: 15.5px; color: #ffffff; }
.cta-path-card small { font-size: 13px; color: #a8a69e; }
.cta-path-card em {
  position: absolute;
  right: 18px;
  top: 50%;
  transform: translateY(-50%);
  font-style: normal;
  font-size: 16px;
  color: #f4b084;
}

/* 访客 IP 地理定位信息条 */
.ip-guest-band { padding-top: 32px; }
.igb-inner {
  display: flex; align-items: center; justify-content: space-between; gap: 18px; flex-wrap: wrap;
  padding: 16px 24px; border-radius: 10px;
  background: #141413; color: #faf9f5;
}
.igb-head { display: inline-flex; align-items: center; gap: 9px; font-size: 14px; white-space: nowrap; }
.igb-dot { width: 7px; height: 7px; border-radius: 50%; background: #c96442; box-shadow: 0 0 0 4px rgba(201,100,66,0.28); }
.igb-cells { display: flex; align-items: center; flex-wrap: wrap; gap: 18px; font-size: 13px; color: #b7b5ad; }
.igb-cells code { font-family: var(--ji-font-mono); color: #f4b084; font-weight: 600; margin-left: 5px; }
.igb-cells b { color: #faf9f5; font-weight: 500; margin-left: 5px; }
.igb-cta {
  height: 34px; padding: 0 15px; border-radius: 6px; border: 0;
  background: #c96442; color: #ffffff; font-size: 13px; font-weight: 600; cursor: pointer; white-space: nowrap;
}
.igb-cta:hover { background: #b85334; }

/* 交替图文实景展示 */
.split-showcase {
  display: grid;
  grid-template-columns: 1.05fr 0.95fr;
  gap: 52px;
  align-items: center;
  margin-bottom: 84px;
}
.split-showcase.reverse { grid-template-columns: 0.95fr 1.05fr; }
.ss-copy { min-width: 0; }
.ss-tag { display: inline-block; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.12em; color: var(--ji-accent); margin-bottom: 12px; }
.ss-copy h3 { margin: 0 0 14px; font-family: var(--ji-font-serif); font-size: 32px; font-weight: 500; line-height: 1.24; letter-spacing: -0.025em; color: var(--ji-ink); }
.ss-copy p { margin: 0 0 18px; font-size: 15px; line-height: 1.78; color: var(--ji-text-secondary); }
.ss-list { margin: 0; padding: 0 0 0 18px; display: flex; flex-direction: column; gap: 9px; font-size: 14.5px; color: var(--ji-ink); }
.ss-visual {
  background: #ffffff;
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 24px;
  min-width: 0;
}
.vm-topbar, .vc-head, .va-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 14px; font-size: 13.5px; color: var(--ji-ink); font-weight: 600; }
.vm-pills { display: inline-flex; gap: 5px; font-size: 12px; font-weight: 500; }
.vm-pills b { background: #141413; color: #faf9f5; padding: 3px 9px; border-radius: 4px; }
.vm-pills span { background: var(--ji-surface-soft); color: var(--ji-text-secondary); padding: 3px 9px; border-radius: 4px; }
.vm-road-canvas {
  position: relative; height: 210px; border-radius: 8px; overflow: hidden;
  background: #eae6dc; border: 1px solid var(--ji-border);
}
.vm-grid-lines {
  position: absolute; inset: 0;
  background-image: linear-gradient(rgba(20,20,19,0.06) 1px, transparent 1px), linear-gradient(90deg, rgba(20,20,19,0.06) 1px, transparent 1px);
  background-size: 28px 28px;
}
.vm-region { position: absolute; padding: 4px 10px; border-radius: 4px; background: #141413; color: #faf9f5; font-size: 12px; font-weight: 600; border: 1.5px solid #ffffff; }
.r-bj { top: 32px; left: 54%; background: #8c351b; }
.r-sh { top: 96px; right: 16%; background: #c96442; }
.r-sz { bottom: 26px; right: 24%; background: #c96442; }
.r-cd { bottom: 58px; left: 20%; background: #141413; }
.vm-legend { margin-top: 12px; font-size: 12.5px; color: var(--ji-text-secondary); }

.vc-grid { display: grid; grid-template-columns: repeat(7, 1fr); gap: 7px; margin-bottom: 14px; }
.vc-day { height: 60px; padding: 7px; border-radius: 6px; background: var(--ji-bg); border: 1px solid var(--ji-border); display: flex; flex-direction: column; justify-content: space-between; font-family: var(--ji-font-mono); font-size: 12px; color: var(--ji-ink); }
.vc-day.hot { background: var(--ji-accent-soft); border-color: rgba(201,100,66,0.35); }
.vc-day i { font-style: normal; font-size: 11px; font-weight: 600; background: var(--ji-accent); color: #ffffff; padding: 1px 5px; border-radius: 3px; }
.vc-cmp-strip { display: flex; justify-content: space-between; align-items: center; padding: 11px 14px; border-radius: 6px; background: #141413; color: #faf9f5; font-size: 13px; }
.vc-cmp-strip b { color: #f4b084; }

.va-head span { font-size: 12px; font-weight: 400; color: var(--ji-text-tertiary); }
.va-trace { display: flex; flex-direction: column; gap: 7px; margin-bottom: 14px; font-size: 12.5px; }
.va-trace div { padding: 8px 12px; border-radius: 6px; background: var(--ji-bg); color: var(--ji-ink); border: 1px solid var(--ji-border); }
.va-score-row { display: flex; align-items: center; gap: 20px; padding: 16px 18px; border-radius: 8px; background: #141413; color: #faf9f5; }
.va-ring { width: 82px; height: 82px; border-radius: 50%; border: 3px solid #c96442; display: flex; flex-direction: column; align-items: center; justify-content: center; flex-shrink: 0; }
.va-ring strong { font-size: 28px; line-height: 1; color: #f4b084; font-variant-numeric: tabular-nums; }
.va-ring small { font-size: 11px; color: #b7b5ad; }
.va-bars { display: flex; flex-direction: column; gap: 7px; font-size: 13px; }

.vk-cols { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; margin-bottom: 14px; }
.vk-col { padding: 10px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); display: flex; flex-direction: column; gap: 7px; }
.vk-col b { font-size: 12px; color: var(--ji-text-secondary); }
.vk-card { padding: 9px 10px; border-radius: 6px; background: #ffffff; border: 1px solid var(--ji-border); font-size: 12.5px; color: var(--ji-ink); font-weight: 500; }
.vk-card small { display: block; margin-top: 3px; font-size: 11.5px; color: var(--ji-accent); }
.vk-card.active { border-color: rgba(201,100,66,0.45); }
.vk-card.done { background: var(--ji-surface-soft); border-color: var(--ji-border-strong); color: var(--ji-ink); }
.vk-avatars { display: flex; align-items: center; gap: 9px; padding-top: 10px; border-top: 1px solid var(--ji-border); font-size: 12.5px; color: var(--ji-text-secondary); }
.vk-avatars span { width: 30px; height: 30px; border-radius: 6px; overflow: hidden; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; }
.vk-avatars span img { width: 88%; height: 88%; object-fit: contain; display: block; }
.av1 { background: #fbf2ec; }
.av2 { background: #f3f1ea; }
.av2 img { width: 100% !important; height: 100% !important; object-fit: cover !important; }
.av3 { background: #eae7df; }
.av4 { background: #141413; }

/* 05 伴学音乐舱 & 深夜树洞展示卡 */
.ss-companion-vis {
  display: flex;
  flex-direction: column;
  gap: 14px;
  background: var(--ji-bg);
}
.comp-mock-player {
  padding: 16px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cmp-top {
  display: flex;
  align-items: center;
  gap: 11px;
}
.cmp-vinyl {
  width: 36px;
  height: 36px;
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
.cmp-meta strong { display: block; font-size: 14px; color: var(--ji-ink); }
.cmp-meta small { display: block; font-size: 12px; color: var(--ji-text-tertiary); }
.cmp-pomo-tag {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 700;
  color: var(--ji-accent-dark);
  background: var(--ji-accent-soft);
  padding: 3px 9px;
  border-radius: 4px;
}
.cmp-mixers {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}
.cmp-mixers > div {
  display: grid;
  grid-template-columns: 48px 1fr 38px;
  align-items: center;
  gap: 10px;
}
.cmp-mixers i {
  height: 4px;
  border-radius: 2px;
  background: var(--ji-surface-muted);
  overflow: hidden;
  display: block;
}
.cmp-mixers b {
  display: block;
  height: 100%;
  border-radius: 2px;
  background: linear-gradient(90deg, #c96442, #e0986f);
}
.cmp-mixers em {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  text-align: right;
  color: var(--ji-text-tertiary);
}
.comp-mock-note {
  padding: 16px 18px;
  border-radius: 8px;
  background: var(--ji-accent-soft);
  border: 1px solid rgba(201, 100, 66, 0.22);
}
.cmn-head {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  margin-bottom: 7px;
}
.cmn-head span { font-weight: 600; color: var(--ji-accent-dark); }
.cmn-head em { font-style: normal; color: var(--ji-text-tertiary); }
.comp-mock-note p {
  margin: 0 0 9px;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--ji-ink);
}
.cmn-foot {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--ji-text-secondary);
}
.cmn-foot b { color: var(--ji-accent-dark); font-weight: 600; }

.ss-photo-frame {
  position: relative;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid var(--ji-border);
  aspect-ratio: 16 / 9;
}
.ss-photo-frame.dark { background: #141413; }
.ss-photo-frame.light { background: var(--ji-bg); }
.ss-photo {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.6s cubic-bezier(0.22, 1, 0.36, 1);
}
.ss-photo-frame:hover .ss-photo { transform: scale(1.03); }
.ss-photo-caption {
  position: absolute;
  left: 14px;
  right: 14px;
  bottom: 14px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  padding: 9px 14px;
  border-radius: 6px;
  background: rgba(20, 20, 19, 0.86);
  backdrop-filter: blur(10px);
  color: #faf9f5;
  font-size: 12.5px;
}
.ss-photo-caption b { color: #f4b084; white-space: nowrap; }
.ss-photo-caption.light {
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid var(--ji-border);
  color: var(--ji-ink);
}
.ss-photo-caption.light b { color: var(--ji-accent); }

/* GitHub 开源项目专区 */
.gh-showcase-card {
  display: grid;
  grid-template-columns: 1.2fr 0.8fr;
  gap: 40px;
  align-items: center;
  padding: 44px 48px;
  border-radius: 12px;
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
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.1em;
  color: #f4b084;
  margin-bottom: 12px;
}
.gh-ver {
  padding: 2px 8px;
  border-radius: 4px;
  background: rgba(255, 255, 255, 0.1);
  color: #d6d4cd;
  font-size: 11.5px;
  font-weight: 600;
}
.gh-left h2 {
  margin: 0 0 12px;
  font-family: var(--ji-font-serif);
  font-size: 34px;
  font-weight: 500;
  letter-spacing: -0.025em;
  color: #ffffff;
}
.gh-left p {
  margin: 0 0 20px;
  font-size: 15px;
  line-height: 1.75;
  color: #c2bfb6;
}
.gh-left p strong { color: #faf9f5; }
.gh-clone-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 11px 11px 11px 16px;
  border-radius: 8px;
  background: #1e1d1b;
  border: 1px solid rgba(255, 255, 255, 0.12);
  margin-bottom: 20px;
}
.gh-clone-box code {
  font-family: var(--ji-font-mono);
  font-size: 13px;
  color: #f4b084;
  overflow-x: auto;
  white-space: nowrap;
}
.gh-copy-btn {
  padding: 6px 14px;
  border-radius: 5px;
  border: 0;
  background: rgba(255, 255, 255, 0.12);
  color: #faf9f5;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}
.gh-copy-btn:hover { background: #c96442; }
.gh-actions { display: flex; flex-wrap: wrap; gap: 10px; }
.gh-btn {
  padding: 11px 20px;
  border-radius: 6px;
  border: 1px solid rgba(255, 255, 255, 0.22);
  background: rgba(255, 255, 255, 0.06);
  color: #faf9f5;
  font-size: 13.5px;
  font-weight: 600;
  transition: background-color 0.15s ease;
}
.gh-btn:hover { background: rgba(255, 255, 255, 0.15); }
.gh-btn.primary { background: #faf9f5; color: #141413; border-color: #faf9f5; }
.gh-btn.primary:hover { background: #c96442; border-color: #c96442; color: #ffffff; }

.gh-repo-meta {
  padding: 24px;
  border-radius: 10px;
  background: #1e1d1b;
  border: 1px solid rgba(255, 255, 255, 0.1);
}
.gh-rm-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.gh-rm-head strong { font-size: 15.5px; color: #ffffff; }
.gh-rm-head span {
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  padding: 2px 8px;
  border-radius: 4px;
  border: 1px solid rgba(255, 255, 255, 0.2);
  color: #d6d4cd;
}
.gh-repo-meta p {
  margin: 0 0 16px;
  font-size: 13.5px;
  color: #a8a69e;
  line-height: 1.6;
}
.gh-stack-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
.gh-stack-grid div {
  padding: 10px 12px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
}
.gh-stack-grid b { display: block; font-family: var(--ji-font-mono); font-size: 11px; color: #f4b084; margin-bottom: 3px; letter-spacing: 0.04em; text-transform: uppercase; }
.gh-stack-grid span { font-size: 13px; color: #e2e1db; font-weight: 500; }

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
/* Leaflet 动态背景脉冲标记与飞线样式 */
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
  border-radius: 4px;
  background: rgba(20, 20, 19, 0.92);
  border: 1px solid rgba(244, 176, 132, 0.45);
  color: #faf9f5;
  font-size: 12px;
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
