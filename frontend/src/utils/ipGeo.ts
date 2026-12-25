import type { ApiResult } from '@/types/api'

export interface IpGeoInfo {
  ip: string
  country: string
  province: string
  city: string
  isp: string
  org: string
  asn: string
  lng: number | null
  lat: number | null
  isPrivate: boolean
  source: string
}

const CACHE_KEY = 'ji_ip_geo_v1'
const CACHE_TTL_MS = 10 * 60 * 1000

const EN_CITY_MAP: Record<string, string> = {
  beijing: '北京',
  shanghai: '上海',
  tianjin: '天津',
  chongqing: '重庆',
  shenzhen: '深圳',
  guangzhou: '广州',
  hangzhou: '杭州',
  chengdu: '成都',
  nanjing: '南京',
  wuhan: '武汉',
  xian: '西安',
  "xi'an": '西安',
  suzhou: '苏州',
  changsha: '长沙',
  hefei: '合肥',
  zhengzhou: '郑州',
  jinan: '济南',
  qingdao: '青岛',
  dalian: '大连',
  shenyang: '沈阳',
  harbin: '哈尔滨',
  fuzhou: '福州',
  xiamen: '厦门',
  kunming: '昆明',
  taiyuan: '太原',
  nanchang: '南昌',
  nanning: '南宁',
  guiyang: '贵阳',
  lanzhou: '兰州',
  urumqi: '乌鲁木齐',
  hohhot: '呼和浩特',
  changchun: '长春',
  shijiazhuang: '石家庄',
  ningbo: '宁波',
  wuxi: '无锡',
  zhuhai: '珠海',
  dongguan: '东莞',
  foshan: '佛山',
  haikou: '海口'
}

const EN_PROV_MAP: Record<string, string> = {
  beijing: '北京市',
  shanghai: '上海市',
  tianjin: '天津市',
  chongqing: '重庆市',
  guangdong: '广东省',
  zhejiang: '浙江省',
  jiangsu: '江苏省',
  sichuan: '四川省',
  hubei: '湖北省',
  shaanxi: '陕西省',
  shandong: '山东省',
  henan: '河南省',
  hunan: '湖南省',
  anhui: '安徽省',
  fujian: '福建省',
  hebei: '河北省',
  shanxi: '山西省',
  liaoning: '辽宁省',
  jilin: '吉林省',
  heilongjiang: '黑龙江省',
  jiangxi: '江西省',
  yunnan: '云南省',
  guizhou: '贵州省',
  guangxi: '广西壮族自治区',
  gansu: '甘肃省',
  xinjiang: '新疆维吾尔自治区',
  hainan: '海南省',
  ningxia: '宁夏回族自治区',
  qinghai: '青海省',
  tibet: '西藏自治区',
  'inner mongolia': '内蒙古自治区'
}

function normalizeCityName(raw?: string | null): string {
  const s = (raw || '').trim()
  if (!s) return ''
  const lower = s.toLowerCase().replace(/\s+city$/, '')
  return EN_CITY_MAP[lower] || s.replace(/市$/, '')
}

function normalizeProvName(raw?: string | null): string {
  const s = (raw || '').trim()
  if (!s) return ''
  const lower = s.toLowerCase().replace(/\s+province$/, '')
  return EN_PROV_MAP[lower] || s
}

export async function detectIpGeo(forceRefresh = false): Promise<IpGeoInfo> {
  if (!forceRefresh) {
    try {
      const cached = sessionStorage.getItem(CACHE_KEY)
      if (cached) {
        const parsed = JSON.parse(cached)
        if (parsed?.ts && Date.now() - parsed.ts < CACHE_TTL_MS && parsed?.data?.ip) {
          return parsed.data as IpGeoInfo
        }
      }
    } catch {
      // ignore
    }
  }

  // 1. 优先静默调用后端 /api/v1/stats/ip-info（不用 axios 拦截器，避免未重启时弹出错误提示或误清 token）
  try {
    const ctrl = new AbortController()
    const timer = window.setTimeout(() => ctrl.abort(), 3500)
    const token = sessionStorage.getItem('ji_token')
    const resp = await fetch('/api/v1/stats/ip-info', {
      signal: ctrl.signal,
      headers: token ? { Authorization: `Bearer ${token}` } : {}
    })
    window.clearTimeout(timer)
    if (resp.ok) {
      const json = (await resp.json()) as ApiResult<IpGeoInfo>
      const d = json?.data
      if (d && d.ip && (d.city || d.isp || d.source !== 'fallback')) {
        const normalized: IpGeoInfo = {
          ...d,
          city: normalizeCityName(d.city),
          province: normalizeProvName(d.province)
        }
        sessionStorage.setItem(CACHE_KEY, JSON.stringify({ ts: Date.now(), data: normalized }))
        return normalized
      }
    }
  } catch {
    // 后端未重启或超时，平滑回退到浏览器 HTTPS 探测
  }

  // 2. 浏览器直连 ipwho.is（HTTPS，支持 CORS）
  try {
    const ctrl = new AbortController()
    const timer = window.setTimeout(() => ctrl.abort(), 4500)
    const resp = await fetch('https://ipwho.is/', { signal: ctrl.signal })
    window.clearTimeout(timer)
    if (resp.ok) {
      const root = await resp.json()
      if (root?.success) {
        const info: IpGeoInfo = {
          ip: root.ip || '',
          country: root.country || '',
          province: normalizeProvName(root.region),
          city: normalizeCityName(root.city),
          isp: root.connection?.isp || root.connection?.org || '',
          org: root.connection?.org || '',
          asn: root.connection?.asn ? `AS${root.connection.asn}` : '',
          lng: typeof root.longitude === 'number' ? root.longitude : null,
          lat: typeof root.latitude === 'number' ? root.latitude : null,
          isPrivate: false,
          source: 'ipwho.is'
        }
        sessionStorage.setItem(CACHE_KEY, JSON.stringify({ ts: Date.now(), data: info }))
        return info
      }
    }
  } catch {
    // ignore
  }

  // 3. 优雅兜底
  return {
    ip: '未检测到公网 IP',
    country: '中国',
    province: '北京市',
    city: '北京',
    isp: '网络探测受限或离线',
    org: '',
    asn: '',
    lng: 116.4074,
    lat: 39.9042,
    isPrivate: true,
    source: 'default'
  }
}

export function getManualCityOverride(): string {
  return localStorage.getItem('ji_nearby_city') || ''
}

export function setManualCityOverride(city: string) {
  if (city) {
    localStorage.setItem('ji_nearby_city', city)
  } else {
    localStorage.removeItem('ji_nearby_city')
  }
}
