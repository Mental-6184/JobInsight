import { getJobDetailApi } from '@/api/job'
import type { JobDetailVO } from '@/types/api'

type AMapWindow = Window & {
  AMap?: any
  _AMapSecurityConfig?: { securityJsCode?: string }
}

export type MapPoint = {
  id: number
  title: string
  companyName: string
  city: string
  salaryRaw: string
  lng: number
  lat: number
}

export type MapStyleKey = 'whitesmoke' | 'darkblue' | 'normal'

let amapLoadPromise: Promise<any> | null = null
const detailCache = new Map<number, JobDetailVO>()

export function getAmapKey(): string | undefined {
  const key = import.meta.env.VITE_AMAP_KEY as string | undefined
  return key?.trim() || undefined
}

export function loadAmap(): Promise<any> {
  const key = getAmapKey()
  if (!key) {
    return Promise.reject(new Error('VITE_AMAP_KEY is not configured'))
  }

  const win = window as AMapWindow
  if (win.AMap) {
    return Promise.resolve(win.AMap)
  }

  const securityJsCode = (import.meta.env.VITE_AMAP_SECURITY_JS_CODE as string | undefined)?.trim()
  if (securityJsCode) {
    win._AMapSecurityConfig = { securityJsCode }
  }

  if (!amapLoadPromise) {
    amapLoadPromise = new Promise((resolve, reject) => {
      const existing = document.querySelector<HTMLScriptElement>('script[data-ji-amap="true"]')
      if (existing) {
        existing.addEventListener('load', () => resolve(win.AMap), { once: true })
        existing.addEventListener('error', () => {
          amapLoadPromise = null
          reject(new Error('AMap load failed'))
        }, { once: true })
        return
      }

      const script = document.createElement('script')
      script.dataset.jiAmap = 'true'
      script.src = `https://webapi.amap.com/maps?v=2.0&key=${encodeURIComponent(key)}`
      script.onload = () => {
        if (win.AMap) {
          resolve(win.AMap)
        } else {
          amapLoadPromise = null
          reject(new Error('AMap global not available after script load'))
        }
      }
      script.onerror = () => {
        amapLoadPromise = null
        reject(new Error('AMap load failed'))
      }
      document.head.appendChild(script)
    })
  }

  return amapLoadPromise
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

function getPinPalette(pt: MapPoint): { fill: string; ring: string } {
  const name = pt.companyName || ''
  if (/银行|集团|中国|国|宝信|十月|南方财经|太保/.test(name)) {
    return { fill: '#141413', ring: 'rgba(20, 20, 19, 0.22)' }
  }
  if (/医院|大学|研究所|研究院|教育|中学|学校|中心|事业单位/.test(name)) {
    return { fill: '#D49A6A', ring: 'rgba(212, 154, 106, 0.28)' }
  }
  return { fill: '#C96442', ring: 'rgba(201, 100, 66, 0.24)' }
}

function buildInfoWindowHtml(pt: MapPoint, detail?: JobDetailVO | null): string {
  const targetUrl = detail?.applyUrl || detail?.sourceUrl || ''
  const company = escapeHtml(pt.companyName || '招聘单位')
  const title = escapeHtml(pt.title || '校招岗位')
  const city = escapeHtml(pt.city || '全国')
  const salary = escapeHtml(pt.salaryRaw || '薪资面议')
  const safeHref = targetUrl && /^https?:\/\//i.test(targetUrl) ? escapeHtml(targetUrl) : ''

  return `
    <div style="min-width:250px;max-width:310px;padding:8px 6px;font-family:'Inter',-apple-system,BlinkMacSystemFont,'PingFang SC',sans-serif;">
      <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:8px;">
        <span style="font-size:12px;font-weight:600;color:#B85334;background:#FBF2EC;padding:2px 8px;border-radius:4px;">${city}</span>
        <span style="font-size:13px;font-weight:700;color:#C96442;font-variant-numeric:tabular-nums;">${salary}</span>
      </div>
      <div style="font-size:14.5px;font-weight:700;color:#141413;margin-bottom:4px;line-height:1.35;">${company}</div>
      <div style="font-size:12.5px;color:#575651;margin-bottom:12px;line-height:1.5;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;">${title}</div>
      <div style="display:flex;align-items:center;gap:8px;border-top:1px solid rgba(20,20,19,0.1);padding-top:10px;">
        ${
          safeHref
            ? `<a href="${safeHref}" target="_blank" rel="noopener noreferrer" style="flex:1;text-align:center;padding:7px 12px;border-radius:5px;background:#141413;color:#FAF9F5;font-size:12.5px;font-weight:600;text-decoration:none;">直达招聘链接 ↗</a>`
            : ''
        }
        <a href="/jobs/${pt.id}" style="padding:7px 12px;border-radius:5px;background:#F2F0EA;color:#141413;font-size:12.5px;font-weight:500;text-decoration:none;">岗位详情</a>
      </div>
    </div>
  `
}

export async function renderJobMarkersOnMap(
  AMap: any,
  mapInstance: any,
  points: MapPoint[],
  options?: { directOpenLink?: boolean }
) {
  if (!points.length) {
    return { focusPoint: (_id: number) => {} }
  }

  const infoWindow = new AMap.InfoWindow({
    offset: new AMap.Pixel(0, -14),
    closeWhenClickMap: true
  })

  const markerMap = new Map<number, { marker: any; point: MapPoint }>()

  const openPointCard = async (pt: MapPoint, marker: any) => {
    let detail = detailCache.get(pt.id) || null
    if (!detail) {
      infoWindow.setContent(buildInfoWindowHtml(pt, null))
      infoWindow.open(mapInstance, marker.getPosition())
      try {
        detail = await getJobDetailApi(pt.id)
        detailCache.set(pt.id, detail)
      } catch {
        // keep basic info
      }
    }

    if (options?.directOpenLink && detail) {
      const url = detail.applyUrl || detail.sourceUrl
      if (url && /^https?:\/\//i.test(url)) {
        window.open(url, '_blank', 'noopener,noreferrer')
        return
      }
    }

    infoWindow.setContent(buildInfoWindowHtml(pt, detail))
    infoWindow.open(mapInstance, marker.getPosition())
  }

  const markers = points.map((pt) => {
    const palette = getPinPalette(pt)
    const companyShort = escapeHtml(pt.companyName || pt.city)
    const markerContent = `
      <div class="ji-pin-wrap" style="position:relative;display:flex;align-items:center;justify-content:center;width:24px;height:24px;cursor:pointer;"
           onmouseenter="this.querySelector('.ji-pin-dot').style.transform='scale(1.35)';this.querySelector('.ji-pin-tip').style.opacity='1';this.querySelector('.ji-pin-tip').style.transform='translate(-50%,-4px)';"
           onmouseleave="this.querySelector('.ji-pin-dot').style.transform='scale(1)';this.querySelector('.ji-pin-tip').style.opacity='0';this.querySelector('.ji-pin-tip').style.transform='translate(-50%,0px)';">
        <span class="ji-pin-dot" style="width:13px;height:13px;border-radius:50%;background:${palette.fill};border:2.5px solid #ffffff;box-shadow:0 0 0 5px ${palette.ring}, 0 3px 8px rgba(20,20,19,0.28);transition:transform 0.18s ease;"></span>
        <span class="ji-pin-tip" style="pointer-events:none;position:absolute;bottom:26px;left:50%;transform:translate(-50%,0px);opacity:0;transition:opacity 0.18s ease, transform 0.18s ease;white-space:nowrap;padding:4px 9px;border-radius:4px;background:rgba(20,20,19,0.94);color:#FAF9F5;font-size:12px;font-weight:600;box-shadow:0 6px 16px rgba(20,20,19,0.28);">${companyShort}</span>
      </div>
    `
    const marker = new AMap.Marker({
      position: [pt.lng, pt.lat],
      title: `${pt.companyName} - ${pt.title}`,
      content: markerContent,
      offset: new AMap.Pixel(-12, -12)
    })

    marker.on('click', () => openPointCard(pt, marker))
    markerMap.set(pt.id, { marker, point: pt })
    return marker
  })

  mapInstance.add(markers)
  mapInstance.setFitView(markers, false, [60, 60, 60, 60], 11)

  return {
    focusPoint(id: number) {
      const entry = markerMap.get(id)
      if (!entry) return
      mapInstance.setZoomAndCenter(11, [entry.point.lng, entry.point.lat], false, 450)
      openPointCard(entry.point, entry.marker)
    }
  }
}
