<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { Lock, Unlock, Aim } from '@element-plus/icons-vue'
import type { CityStat, ProvinceStat } from '@/types/api'

const props = withDefaults(
  defineProps<{
    provinceStats: ProvinceStat[]
    cityStats: CityStat[]
    height?: string
    initialTheme?: 'light' | 'dark'
    activeProvince?: string
    userLocation?: { city: string; country?: string; lng: number; lat: number } | null
  }>(),
  {
    height: '580px',
    initialTheme: 'light',
    activeProvince: '',
    userLocation: null
  }
)

const emit = defineEmits<{
  (e: 'select-province', province: string): void
  (e: 'select-city', city: string): void
  (e: 'back-national'): void
}>()

const mapEl = ref<HTMLElement | null>(null)
const baseStyle = ref<'road' | 'dark' | 'satellite'>(props.initialTheme === 'dark' ? 'dark' : 'road')
const currentProvince = ref<string>(props.activeProvince || '')
const loadingGeo = ref(false)
const wheelUnlocked = ref(false)
const wheelHintVisible = ref(false)
const showHeatmapTint = ref(true)

let wheelHintTimer = 0
let map: L.Map | null = null
let tileLayer: L.TileLayer | null = null
let geoLayer: L.GeoJSON | null = null
let cityMarkersLayer: L.LayerGroup | null = null
let userMarkerLayer: L.LayerGroup | null = null
let chinaGeoCache: any = null
const provinceLayers = new Map<string, L.Layer>()

const CHINA_BOUNDS: L.LatLngBoundsExpression = [
  [18.0, 73.5],
  [53.6, 135.2]
]

const TILE_CONFIGS = {
  road: {
    url: 'https://webrd0{s}.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x={x}&y={y}&z={z}',
    options: { subdomains: ['1', '2', '3', '4'], maxZoom: 18, minZoom: 3, attribution: '© 高德路网' }
  },
  dark: {
    url: 'https://webrd0{s}.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x={x}&y={y}&z={z}',
    options: { subdomains: ['1', '2', '3', '4'], maxZoom: 18, minZoom: 3, attribution: '© 高德暗夜路网' }
  },
  satellite: {
    url: 'https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}',
    options: { maxZoom: 18, minZoom: 3, attribution: '© Esri Satellite' }
  }
}

const HEAT_BUCKETS = [
  { max: 0, label: '0', light: '#f4efe6', dark: '#232833' },
  { max: 30, label: '1–30', light: '#eedcc5', dark: '#4a3d35' },
  { max: 120, label: '31–120', light: '#e8b88c', dark: '#774a38' },
  { max: 400, label: '121–400', light: '#dc8c5e', dark: '#a85437' },
  { max: 1000, label: '401–1K', light: '#c96442', dark: '#c96442' },
  { max: Infinity, label: '1K+', light: '#8c351b', dark: '#f4a273' }
]

function bucketColor(count: number): string {
  const isDark = baseStyle.value === 'dark'
  for (const b of HEAT_BUCKETS) {
    if (count <= b.max) return isDark ? b.dark : b.light
  }
  return isDark ? '#E99669' : '#8C351B'
}

const provinceMapByName = computed(() => {
  const m = new Map<string, ProvinceStat>()
  for (const p of props.provinceStats) {
    m.set(p.province, p)
    if (p.shortName) m.set(p.shortName, p)
  }
  return m
})

const currentProvinceStat = computed(() => {
  if (!currentProvince.value) return null
  return provinceMapByName.value.get(currentProvince.value) || null
})

const currentProvinceCities = computed(() => {
  if (!currentProvince.value) return []
  return props.cityStats.filter((c) => c.province === currentProvince.value)
})

const externalGoogleMapUrl = computed(() => {
  const target = currentProvince.value || props.userLocation?.city || '中国'
  return `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(target)}`
})

const externalAmapUrl = computed(() => {
  const target = currentProvince.value || props.userLocation?.city || '北京'
  return `https://ditu.amap.com/search?query=${encodeURIComponent(target)}`
})

function findProvinceStatByFeatureName(name: string): ProvinceStat | undefined {
  if (!name) return undefined
  const direct = provinceMapByName.value.get(name)
  if (direct) return direct
  const short = name.replace(/省|市|自治区|回族|维吾尔|壮族|特别行政区/g, '')
  return provinceMapByName.value.get(short)
}

function buildTooltipHtml(stat: ProvinceStat | undefined, rawName: string): string {
  const isDark = baseStyle.value === 'dark'
  const fg = isDark ? '#FAF9F5' : '#141413'
  const muted = isDark ? '#A8A7A1' : '#5E5D59'
  const soft = isDark ? 'rgba(255,255,255,0.08)' : '#FAF9F5'
  if (!stat || stat.jobCount === 0) {
    return `<div style="min-width:150px;color:${fg};font-family:'Inter','PingFang SC',sans-serif;">
      <div style="font-weight:600;font-size:13px;">${rawName}</div>
      <div style="font-size:11.5px;color:${muted};margin-top:2px;">当前筛选暂无在招岗位</div>
    </div>`
  }
  const avgSal = stat.avgSalary ? `¥${(stat.avgSalary / 1000).toFixed(1)}K` : '面议为主'
  const cities = (stat.topCities || [])
    .slice(0, 3)
    .map(
      (c) =>
        `<span style="display:inline-block;padding:1px 6px;border-radius:4px;background:${isDark ? 'rgba(201,100,66,0.22)' : '#F5ECE6'};color:${isDark ? '#F4B084' : '#9A3412'};font-size:10.5px;margin:2px 4px 0 0;">${c.city} ${c.count}</span>`
    )
    .join('')
  return `<div style="min-width:205px;color:${fg};font-family:'Inter','PingFang SC',sans-serif;">
    <div style="display:flex;justify-content:space-between;align-items:center;gap:10px;margin-bottom:7px;">
      <strong style="font-size:13.5px;font-weight:600;">${stat.province}</strong>
      <span style="font-size:10.5px;padding:1px 7px;border-radius:4px;background:#141413;color:#FAF9F5;font-weight:600;">${stat.jobCount} 岗</span>
    </div>
    <div style="display:grid;grid-template-columns:1fr 1fr;gap:6px;margin-bottom:6px;font-size:11.5px;">
      <div style="padding:5px 7px;border-radius:6px;background:${soft};"><div style="color:${muted};font-size:10px;">招聘单位</div><strong>${stat.companyCount} 家</strong></div>
      <div style="padding:5px 7px;border-radius:6px;background:${soft};"><div style="color:${muted};font-size:10px;">参考均薪</div><strong style="color:#C96442;">${avgSal}</strong></div>
    </div>
    ${cities ? `<div style="margin-bottom:5px;">${cities}</div>` : ''}
    <div style="font-size:10.5px;color:#C96442;font-weight:500;">点击放大至真实路网与城市分布 →</div>
  </div>`
}

function getFeatureStyle(feature: any): L.PathOptions {
  const name = feature?.properties?.name || ''
  const stat = findProvinceStatByFeatureName(name)
  const count = stat?.jobCount || 0
  const isSelected = Boolean(currentProvince.value && stat?.province === currentProvince.value)
  const isDimmed = Boolean(currentProvince.value && stat?.province !== currentProvince.value)
  const isSat = baseStyle.value === 'satellite'
  const isDark = baseStyle.value === 'dark'

  let fillOpacity = 0
  if (showHeatmapTint.value) {
    if (isSelected) fillOpacity = 0.14
    else if (isDimmed) fillOpacity = isSat ? 0.08 : 0.18
    else fillOpacity = count > 0 ? (isSat ? 0.34 : isDark ? 0.44 : 0.4) : (isSat ? 0.05 : 0.12)
  }

  return {
    fillColor: bucketColor(count),
    fillOpacity,
    color: isSelected
      ? '#C96442'
      : isSat
        ? 'rgba(255,255,255,0.68)'
        : isDark
          ? 'rgba(255,255,255,0.22)'
          : 'rgba(20,20,19,0.28)',
    weight: isSelected ? 2.4 : 1,
    opacity: isDimmed ? 0.45 : 0.9
  }
}

async function ensureChinaGeo() {
  if (chinaGeoCache) return chinaGeoCache
  loadingGeo.value = true
  try {
    const resp = await fetch('/geo/china.json')
    if (resp.ok) {
      chinaGeoCache = await resp.json()
    }
  } finally {
    loadingGeo.value = false
  }
  return chinaGeoCache
}

function applyTileLayer() {
  if (!map) return
  if (tileLayer) {
    map.removeLayer(tileLayer)
  }
  const cfg = TILE_CONFIGS[baseStyle.value]
  tileLayer = L.tileLayer(cfg.url, cfg.options).addTo(map)
}

async function renderGeoOverlay() {
  if (!map) return
  const geo = await ensureChinaGeo()
  if (!geo) return

  if (geoLayer) {
    map.removeLayer(geoLayer)
    provinceLayers.clear()
  }

  geoLayer = L.geoJSON(geo, {
    style: (feature) => getFeatureStyle(feature),
    onEachFeature: (feature, layer) => {
      const name = String(feature?.properties?.name || '')
      const stat = findProvinceStatByFeatureName(name)
      if (stat?.province) {
        provinceLayers.set(stat.province, layer)
      }
      layer.bindTooltip(() => buildTooltipHtml(findProvinceStatByFeatureName(name), name), {
        sticky: true,
        direction: 'top',
        offset: [0, -8],
        className: `ji-leaflet-tip ${baseStyle.value === 'dark' ? 'is-dark' : ''}`
      })

      layer.on({
        mouseover: (e: L.LeafletMouseEvent) => {
          const target = e.target as L.Path
          if (stat?.province !== currentProvince.value) {
            target.setStyle({
              weight: 2.1,
              color: '#c96442',
              fillOpacity: showHeatmapTint.value ? 0.62 : 0.16
            })
          }
          if (target.bringToFront && !currentProvince.value) {
            target.bringToFront()
          }
        },
        mouseout: (e: L.LeafletMouseEvent) => {
          geoLayer?.resetStyle(e.target)
        },
        click: () => {
          const provName = stat?.province || name
          if (provName) {
            void drillDownProvince(provName)
          }
        }
      })
    }
  }).addTo(map)
}

function renderCityMarkers() {
  if (!map) return
  if (cityMarkersLayer) {
    cityMarkersLayer.clearLayers()
  } else {
    cityMarkersLayer = L.layerGroup().addTo(map)
  }

  const list = currentProvince.value
    ? currentProvinceCities.value
    : props.cityStats.slice(0, 12)

  const isDark = baseStyle.value === 'dark'

  for (const c of list) {
    if (c.lat == null || c.lng == null) continue
    const isDrill = Boolean(currentProvince.value)
    // 全国视图使用精致纤细的暖陶土微光坐标点（告别丑陋大黑点）；省份下钻视图显示清晰数值徽章
    const size = isDrill
      ? Math.max(24, Math.min(36, 20 + Math.log2(c.jobCount + 1) * 3.2))
      : 10

    const html = isDrill
      ? `<div class="ji-city-pill" style="min-width:${size}px;height:22px;"><span>${c.jobCount}</span></div>`
      : `<div class="ji-city-dot" aria-hidden="true"></div>`

    const marker = L.marker([c.lat, c.lng], {
      icon: L.divIcon({
        className: 'ji-city-div-icon',
        html,
        iconSize: isDrill ? [size + 10, 22] : [size, size],
        iconAnchor: isDrill ? [(size + 10) / 2, 11] : [size / 2, size / 2]
      })
    })

    const salText = c.avgSalary ? `¥${(c.avgSalary / 1000).toFixed(1)}K/月` : '面议为主'
    marker.bindTooltip(
      `<div style="font-family:'Inter','PingFang SC',sans-serif;min-width:140px;color:${isDark ? '#FAF9F5' : '#141413'};">
        <div style="display:flex;justify-content:space-between;gap:8px;align-items:center;">
          <strong>${c.city}</strong>
          <span style="font-size:11px;font-weight:600;color:#C96442;">${c.jobCount} 岗</span>
        </div>
        <div style="font-size:11px;color:${isDark ? '#A8A7A1' : '#5E5D59'};margin-top:2px;">${c.companyCount} 家单位 · ${salText}</div>
      </div>`,
      {
        direction: 'top',
        offset: [0, -size / 2],
        className: `ji-leaflet-tip ${isDark ? 'is-dark' : ''}`
      }
    )

    marker.on('click', () => {
      const cityName = String(c.city || '').replace(/市$/, '')
      if (currentProvince.value) {
        map?.flyTo([c.lat, c.lng], Math.max(map.getZoom(), 9), { duration: 0.5 })
      }
      emit('select-city', cityName)
    })

    cityMarkersLayer.addLayer(marker)
  }
}

function escapeTip(str = ''): string {
  return str.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

function renderUserMarker() {
  if (!map) return
  if (userMarkerLayer) {
    userMarkerLayer.clearLayers()
  } else {
    userMarkerLayer = L.layerGroup().addTo(map)
  }
  const u = props.userLocation
  if (!u || !Number.isFinite(Number(u.lng)) || !Number.isFinite(Number(u.lat))) return

  // 同时支持国内与海外/代理出口 IP 定位标记，不再隐藏国外坐标
  const inChina = u.lng >= 72 && u.lng <= 136 && u.lat >= 17 && u.lat <= 55
  const labelLoc = escapeTip([u.country && !inChina ? u.country : '', u.city || '当前 IP'].filter(Boolean).join(' · '))

  const m = L.marker([u.lat, u.lng], {
    zIndexOffset: 1200,
    icon: L.divIcon({
      className: 'ji-user-div-icon',
      html: `<div class="ji-ip-beacon">
        <span class="jib-ring"></span>
        <span class="jib-dot"></span>
        <span class="jib-label">我的 IP · ${labelLoc}</span>
      </div>`,
      iconSize: [18, 18],
      iconAnchor: [9, 9]
    })
  })
  m.bindTooltip(
    `<div style="font-family:'Inter','PingFang SC',sans-serif;font-size:12px;">
      <strong>当前出口 IP 定位</strong>
      <div style="color:#5e5d59;margin-top:2px;">${labelLoc}${inChina ? '' : '（海外/代理节点）'}</div>
      <div style="color:#87867f;font-size:10.5px;font-family:ui-monospace,monospace;margin-top:2px;">${Number(u.lng).toFixed(3)}°E, ${Number(u.lat).toFixed(3)}°N</div>
    </div>`,
    {
      direction: 'top',
      offset: [0, -14],
      className: `ji-leaflet-tip ${baseStyle.value === 'dark' ? 'is-dark' : ''}`
    }
  )
  userMarkerLayer.addLayer(m)
}

function flyToUserIp() {
  const u = props.userLocation
  if (!map || !u || !Number.isFinite(Number(u.lng)) || !Number.isFinite(Number(u.lat))) return
  currentProvince.value = ''
  refreshOverlays()
  map.flyTo([u.lat, u.lng], 8.5, { duration: 0.9 })
}

function refreshOverlays() {
  if (!geoLayer) return
  geoLayer.setStyle((feature) => getFeatureStyle(feature))
  renderCityMarkers()
  renderUserMarker()
}

async function drillDownProvince(provinceName: string) {
  currentProvince.value = provinceName
  emit('select-province', provinceName)
  refreshOverlays()
  const layer = provinceLayers.get(provinceName) as any
  if (map && layer?.getBounds) {
    map.flyToBounds(layer.getBounds(), { padding: [44, 44], maxZoom: 8, duration: 0.65 })
  }
}

async function backToNational() {
  currentProvince.value = ''
  emit('back-national')
  refreshOverlays()
  if (map) {
    map.flyToBounds(CHINA_BOUNDS, { padding: [10, 10], duration: 0.55 })
  }
}

function highlightProvince(provinceName: string) {
  if (!geoLayer || currentProvince.value) return
  geoLayer.eachLayer((l: any) => geoLayer?.resetStyle(l))
  if (provinceName) {
    const target = provinceLayers.get(provinceName) as L.Path | undefined
    if (target) {
      target.setStyle({ weight: 2.3, color: '#c96442', fillOpacity: showHeatmapTint.value ? 0.62 : 0.16 })
      target.bringToFront?.()
    }
  }
}

function setStyleMode(mode: 'road' | 'dark' | 'satellite') {
  baseStyle.value = mode
  applyTileLayer()
  refreshOverlays()
}

function toggleHeatmapTint() {
  showHeatmapTint.value = !showHeatmapTint.value
  refreshOverlays()
}

function toggleWheelLock() {
  wheelUnlocked.value = !wheelUnlocked.value
  wheelHintVisible.value = false
  if (map) {
    if (wheelUnlocked.value) map.scrollWheelZoom.enable()
    else map.scrollWheelZoom.disable()
  }
}

function adjustZoom(delta: number) {
  if (!map) return
  if (delta > 0) map.zoomIn()
  else map.zoomOut()
}

function resetViewport() {
  if (!map) return
  if (currentProvince.value) {
    const layer = provinceLayers.get(currentProvince.value) as any
    if (layer?.getBounds) {
      map.flyToBounds(layer.getBounds(), { padding: [44, 44], maxZoom: 8, duration: 0.5 })
      return
    }
  }
  map.flyToBounds(CHINA_BOUNDS, { padding: [10, 10], duration: 0.5 })
}

function onShellWheel(e: WheelEvent) {
  if (wheelUnlocked.value) return
  if (e.ctrlKey || e.metaKey) {
    e.preventDefault()
    adjustZoom(e.deltaY < 0 ? 1 : -1)
    return
  }
  wheelHintVisible.value = true
  window.clearTimeout(wheelHintTimer)
  wheelHintTimer = window.setTimeout(() => {
    wheelHintVisible.value = false
  }, 1600)
}

watch(
  () => [props.provinceStats, props.cityStats, props.userLocation],
  () => {
    refreshOverlays()
  },
  { deep: true }
)

watch(
  () => props.activeProvince,
  (val) => {
    if ((val || '') !== currentProvince.value) {
      if (val) {
        void drillDownProvince(val)
      } else {
        void backToNational()
      }
    }
  }
)

onMounted(async () => {
  await nextTick()
  if (!mapEl.value) return

  map = L.map(mapEl.value, {
    center: [35.4, 105.0],
    zoom: 4.25,
    zoomSnap: 0.25,
    zoomDelta: 0.5,
    minZoom: 2,
    maxZoom: 18,
    zoomControl: false,
    scrollWheelZoom: false,
    attributionControl: true
  })
  map.attributionControl?.setPrefix(false)

  applyTileLayer()
  await renderGeoOverlay()
  renderCityMarkers()
  renderUserMarker()
  map.fitBounds(CHINA_BOUNDS, { padding: [10, 10] })
})

onUnmounted(() => {
  map?.remove()
  map = null
})

defineExpose({ drillDownProvince, backToNational, highlightProvince, flyToUserIp })
</script>

<template>
  <div
    class="heatmap-shell"
    :class="{ dark: baseStyle === 'dark' }"
    :style="height === '100%' ? { height: '100%' } : undefined"
    @wheel.passive="onShellWheel"
  >
    <!-- 左上角简洁导航控件 -->
    <!-- 顶部自适应 Flex HUD 栏（防重叠、防裁切） -->
    <div class="heatmap-hud-bar">
      <div class="heatmap-hud-left">
        <div class="breadcrumb-bar">
          <button type="button" class="crumb-btn" :class="{ active: !currentProvince }" @click="backToNational">
            全国路网
          </button>
          <template v-if="currentProvince">
            <span class="crumb-sep">/</span>
            <span class="crumb-current">{{ currentProvince }}</span>
            <span v-if="currentProvinceStat" class="crumb-count">{{ currentProvinceStat.jobCount }} 岗</span>
          </template>
        </div>

        <el-select
          v-if="!currentProvince"
          :model-value="currentProvince"
          placeholder="跳转省份"
          filterable
          clearable
          size="small"
          style="width: 118px"
          class="prov-jump-select"
          @change="(v: string) => v && drillDownProvince(v)"
        >
          <el-option v-for="p in provinceStats" :key="p.province" :label="`${p.shortName || p.province} (${p.jobCount})`" :value="p.province" />
        </el-select>

        <button v-if="currentProvince" type="button" class="back-btn" @click="backToNational">
          ← 返回全国
        </button>
      </div>

      <!-- 右上角底图样式与热力蒙层开关 -->
      <div class="heatmap-hud-right">
        <button v-if="userLocation && userLocation.lng && userLocation.lat" type="button" class="hud-btn ip-fly-btn" @click="flyToUserIp">
          <el-icon><Aim /></el-icon>
          <span>定位 IP</span>
        </button>
        <button type="button" class="hud-btn" :class="{ active: showHeatmapTint }" @click="toggleHeatmapTint">
          热力着色
        </button>
        <button type="button" class="hud-btn" :class="{ active: wheelUnlocked }" @click="toggleWheelLock">
          <el-icon><Unlock v-if="wheelUnlocked" /><Lock v-else /></el-icon>
          <span>{{ wheelUnlocked ? '滚轮开' : '防误触' }}</span>
        </button>
        <div class="theme-group">
          <button type="button" class="theme-btn" :class="{ active: baseStyle === 'road' }" @click="setStyleMode('road')">
            路网
          </button>
          <button type="button" class="theme-btn" :class="{ active: baseStyle === 'dark' }" @click="setStyleMode('dark')">
            暗夜
          </button>
          <button type="button" class="theme-btn" :class="{ active: baseStyle === 'satellite' }" @click="setStyleMode('satellite')">
            卫星
          </button>
        </div>
        <a :href="externalAmapUrl" target="_blank" rel="noopener noreferrer" class="hud-btn ext-map-link" title="在高德地图打开">
          高德 ↗
        </a>
        <a :href="externalGoogleMapUrl" target="_blank" rel="noopener noreferrer" class="hud-btn ext-map-link" title="在 Google 地图打开">
          Google ↗
        </a>
      </div>
    </div>

    <div v-if="wheelHintVisible && !wheelUnlocked" class="wheel-toast">
      按住 Ctrl + 滚轮缩放，或使用右下角 + / − 按钮浏览街道与路网
    </div>

    <!-- 左下角分级热力图例 -->
    <div class="heat-legend">
      <span v-for="b in HEAT_BUCKETS" :key="b.label" class="hl-item">
        <i :style="{ background: baseStyle === 'dark' ? b.dark : b.light }" />
        {{ b.label }}
      </span>
    </div>

    <!-- 右下角缩放控件 -->
    <div class="zoom-controls">
      <button type="button" class="zm-btn" title="放大" @click="adjustZoom(1)">+</button>
      <button type="button" class="zm-btn" title="缩小" @click="adjustZoom(-1)">−</button>
      <button type="button" class="zm-btn reset" title="重置视角" @click="resetViewport">⌖</button>
    </div>

    <div ref="mapEl" class="leaflet-canvas" :style="{ height }" />

    <div v-if="loadingGeo" class="geo-loading">正在加载真实路网与行政边界…</div>
  </div>
</template>

<style scoped>
.heatmap-shell {
  position: relative;
  border-radius: 10px;
  overflow: hidden;
  background: #f2f0ea;
  border: 1px solid var(--ji-border);
  isolation: isolate;
}
.heatmap-shell.dark :deep(.leaflet-tile-pane) {
  filter: invert(92%) hue-rotate(186deg) brightness(0.76) contrast(1.08) saturate(0.72);
}
.heatmap-shell.dark {
  background: #141413;
  border-color: rgba(255, 255, 255, 0.12);
}
.leaflet-canvas {
  width: 100%;
  z-index: 1;
}

.heatmap-hud-bar {
  position: absolute;
  top: 12px;
  left: 12px;
  right: 12px;
  z-index: 500;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  pointer-events: none;
}

.heatmap-hud-left {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  pointer-events: auto;
  max-width: 100%;
}
.breadcrumb-bar {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 34px;
  padding: 0 13px;
  border-radius: 6px;
  background: rgba(250, 249, 245, 0.96);
  backdrop-filter: blur(10px);
  border: 1px solid rgba(20, 20, 19, 0.12);
  font-size: 13px;
}
.heatmap-shell.dark .breadcrumb-bar {
  background: rgba(20, 20, 19, 0.92);
  border-color: rgba(255, 255, 255, 0.16);
  color: #e2e0d9;
}
.crumb-btn { border: 0; background: transparent; color: #575651; font-size: 13px; font-weight: 500; cursor: pointer; padding: 0; }
.crumb-btn.active { color: #141413; font-weight: 600; }
.heatmap-shell.dark .crumb-btn.active { color: #faf9f5; }
.crumb-sep { color: #a8a7a1; }
.crumb-current { font-weight: 600; color: #c96442; }
.crumb-count { font-family: var(--ji-font-mono); font-size: 12px; color: #575651; font-variant-numeric: tabular-nums; }
.back-btn {
  height: 34px; padding: 0 13px; border-radius: 6px; border: 0;
  background: #141413; color: #faf9f5; font-size: 13px; font-weight: 500; cursor: pointer;
}
.back-btn:hover { background: #c96442; }
:deep(.prov-jump-select .el-select__wrapper) {
  height: 34px; min-height: 34px; border-radius: 6px !important;
  background: rgba(250, 249, 245, 0.96);
  box-shadow: 0 0 0 1px rgba(20, 20, 19, 0.12) inset;
}

.heatmap-hud-right {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
  flex-wrap: wrap;
  pointer-events: auto;
  max-width: 100%;
}
.hud-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 32px;
  padding: 0 9px;
  border-radius: 6px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: rgba(250, 249, 245, 0.96);
  backdrop-filter: blur(10px);
  color: #575651;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  text-decoration: none;
  transition: border-color 0.15s ease, color 0.15s ease, background-color 0.15s ease;
}
.hud-btn:hover { color: #141413; border-color: rgba(20, 20, 19, 0.28); background: #ffffff; }
.hud-btn.active { background: #141413; color: #faf9f5; border-color: #141413; }
.heatmap-shell.dark .hud-btn { background: rgba(20, 20, 19, 0.92); color: #d6d4cd; border-color: rgba(255, 255, 255, 0.16); }

.hud-btn.ip-fly-btn {
  color: #faf9f5;
  border-color: #141413;
  background: #141413;
  font-weight: 600;
}
.hud-btn.ip-fly-btn:hover {
  background: #c96442;
  color: #ffffff;
  border-color: #c96442;
}
.heatmap-shell.dark .hud-btn.ip-fly-btn {
  background: #c96442;
  color: #faf9f5;
  border-color: #c96442;
}
.theme-group {
  display: inline-flex;
  padding: 2px;
  height: 34px;
  border-radius: 6px;
  background: rgba(250, 249, 245, 0.96);
  border: 1px solid rgba(20, 20, 19, 0.12);
}
.heatmap-shell.dark .theme-group {
  background: rgba(20, 20, 19, 0.92);
  border-color: rgba(255, 255, 255, 0.16);
}
.theme-btn {
  padding: 0 10px; border: 0; border-radius: 4px; background: transparent;
  color: #575651; font-size: 12.5px; font-weight: 500; cursor: pointer;
}
.heatmap-shell.dark .theme-btn { color: #b7b5ad; }
.theme-btn.active { background: #141413; color: #faf9f5; font-weight: 600; }
.heatmap-shell.dark .theme-btn.active { background: #c96442; color: #faf9f5; }

.wheel-toast {
  position: absolute;
  left: 50%;
  top: 56px;
  transform: translateX(-50%);
  z-index: 600;
  padding: 7px 15px;
  border-radius: 6px;
  background: rgba(20, 20, 19, 0.92);
  color: #faf9f5;
  font-size: 12.5px;
  pointer-events: none;
}

.heat-legend {
  position: absolute;
  left: 14px;
  bottom: 14px;
  z-index: 500;
  display: inline-flex;
  align-items: center;
  gap: 12px;
  padding: 8px 14px;
  border-radius: 6px;
  background: rgba(250, 249, 245, 0.96);
  backdrop-filter: blur(10px);
  border: 1px solid rgba(20, 20, 19, 0.11);
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: #575651;
}
.heatmap-shell.dark .heat-legend { background: rgba(20, 20, 19, 0.92); color: #d6d4cd; border-color: rgba(255, 255, 255, 0.16); }
.hl-item { display: inline-flex; align-items: center; gap: 5px; }
.hl-item i { display: inline-block; width: 14px; height: 10px; border-radius: 2px; border: 1px solid rgba(20,20,19,0.1); }

.zoom-controls {
  position: absolute;
  right: 14px;
  bottom: 30px;
  z-index: 500;
  display: flex;
  flex-direction: column;
  border-radius: 6px;
  overflow: hidden;
  background: rgba(250, 249, 245, 0.96);
  border: 1px solid rgba(20, 20, 19, 0.12);
}
.heatmap-shell.dark .zoom-controls { background: rgba(20, 20, 19, 0.92); border-color: rgba(255, 255, 255, 0.16); }
.zm-btn {
  width: 34px; height: 32px; border: 0; background: transparent;
  color: #141413; font-size: 16px; font-weight: 500; cursor: pointer; display: grid; place-items: center;
}
.heatmap-shell.dark .zm-btn { color: #faf9f5; }
.zm-btn + .zm-btn { border-top: 1px solid rgba(20, 20, 19, 0.09); }
.zm-btn:hover { background: rgba(20, 20, 19, 0.06); }

.geo-loading {
  position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%);
  padding: 9px 18px; border-radius: 6px; background: rgba(20, 20, 19, 0.92);
  color: #faf9f5; font-size: 13px; z-index: 600;
}
</style>

<style>
.ji-leaflet-tip {
  background: rgba(255, 255, 255, 0.98) !important;
  border: 1px solid rgba(20, 20, 19, 0.14) !important;
  border-radius: 8px !important;
  padding: 11px 14px !important;
  box-shadow: 0 10px 26px rgba(20, 20, 19, 0.14) !important;
}
.ji-leaflet-tip.is-dark {
  background: rgba(20, 20, 19, 0.96) !important;
  border-color: rgba(255, 255, 255, 0.16) !important;
}
.ji-leaflet-tip::before {
  display: none !important;
}
.ji-city-div-icon,
.ji-user-div-icon {
  background: transparent !important;
  border: 0 !important;
}
/* 全国视图：纤细暖陶土色微光枢纽点 */
.ji-city-dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #c96442;
  border: 1.5px solid #ffffff;
  box-shadow: 0 0 0 3px rgba(201, 100, 66, 0.24), 0 2px 6px rgba(20, 20, 19, 0.22);
  cursor: pointer;
  transition: transform 0.16s ease, box-shadow 0.16s ease;
}
.ji-city-dot:hover {
  transform: scale(1.45);
  box-shadow: 0 0 0 5px rgba(201, 100, 66, 0.32), 0 3px 10px rgba(20, 20, 19, 0.28);
}

/* 省份下钻视图：锐利矩形数据铭牌（去胶囊） */
.ji-city-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 24px;
  padding: 0 8px;
  border-radius: 4px;
  background: #141413;
  color: #faf9f5;
  border: 1.5px solid #ffffff;
  box-shadow: 0 3px 10px rgba(20, 20, 19, 0.28);
  font-family: ui-monospace, SFMono-Regular, monospace;
  font-size: 12px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition: transform 0.15s ease, background-color 0.15s ease;
}
.ji-city-pill:hover {
  transform: scale(1.08);
  background: #c96442;
}

/* 全球 IP 定位脉冲信标（暖纸炭黑 + 陶土红脉冲） */
.ji-ip-beacon {
  position: relative;
  width: 18px;
  height: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.jib-dot {
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: #c96442;
  border: 2px solid #ffffff;
  box-shadow: 0 2px 8px rgba(201, 100, 66, 0.55);
  z-index: 2;
}
.jib-ring {
  position: absolute;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  border: 2px solid rgba(201, 100, 66, 0.72);
  animation: jiIpPulse 2s ease-out infinite;
}
.jib-label {
  position: absolute;
  left: 50%;
  bottom: 22px;
  transform: translateX(-50%);
  white-space: nowrap;
  padding: 3px 9px;
  border-radius: 4px;
  background: #141413;
  color: #faf9f5;
  font-size: 12px;
  font-weight: 600;
  box-shadow: 0 4px 12px rgba(20, 20, 19, 0.25);
  pointer-events: none;
}
@keyframes jiIpPulse {
  0% { transform: scale(0.8); opacity: 0.9; }
  100% { transform: scale(2.4); opacity: 0; }
}
.leaflet-control-attribution {
  font-size: 9.5px !important;
  color: #87867f !important;
  background: rgba(255, 255, 255, 0.76) !important;
  padding: 1px 7px !important;
  border-top-left-radius: 6px !important;
}
</style>
