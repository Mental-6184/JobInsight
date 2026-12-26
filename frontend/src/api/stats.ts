import request from '@/utils/request'
import { cachedFetch } from '@/utils/cache'
import type { ApiResult, CityStat, CompanyShowcaseItem, ProvinceStat, StatsDashboardVO, StatsOverviewVO } from '@/types/api'

export interface MapPointItem {
  id: number
  title: string
  companyName: string
  province?: string
  city: string
  salaryRaw: string
  recruitBatch?: string
  deadlineRaw?: string
  companyType?: string
  applyUrl?: string
  lng: number
  lat: number
}

export interface MapDistributionResponse {
  amapConfigured: boolean
  totalMatchedJobs: number
  mappedJobsCount?: number
  unmappedJobsCount?: number
  activeCompanyCount?: number
  validGeoCount: number
  provinceStats: ProvinceStat[]
  cityStats: CityStat[]
  points: MapPointItem[]
  cityCounts: Record<string, number>
  provinceCounts: Record<string, number>
}

export function getStatsOverviewApi() {
  return cachedFetch(
    'stats:overview',
    () => request.get<ApiResult<StatsOverviewVO>>('/stats/overview').then((r) => r.data.data),
    90_000
  )
}

export function getCompanyShowcaseApi(limit = 40) {
  return cachedFetch(
    `stats:showcase:${limit}`,
    () => request.get<ApiResult<CompanyShowcaseItem[]>>('/stats/company-showcase', { params: { limit } }).then((r) => r.data.data),
    180_000
  )
}

export function getStatsDashboardApi() {
  return cachedFetch(
    'stats:dashboard',
    () => request.get<ApiResult<StatsDashboardVO>>('/stats/dashboard').then((r) => r.data.data),
    90_000
  )
}

export interface SecurityControlItem {
  name: string
  status: 'ACTIVE' | 'DERIVED' | string
  count7d: number
  detail: string
}

export interface SecurityTelemetryVO {
  todayAuditTotal: number
  todayBlockedTotal: number
  loginLocked7d: number
  promptInjectionBlocked7d: number
  ssrfBlocked7d: number
  sensitiveWordBlocked7d: number
  independentMasterKeyConfigured: boolean
  cryptoSelfCheckOk: boolean
  redisLockoutEnabled: boolean
  cspEnabled: boolean
  jwtBlacklistEnabled: boolean
  controls: SecurityControlItem[]
}

export function getSecurityTelemetryApi() {
  return request.get<ApiResult<SecurityTelemetryVO>>('/stats/security-telemetry').then((r) => r.data.data)
}

export function getMapDistributionApi(params: Record<string, unknown>) {
  const key = `map:dist:${JSON.stringify(Object.entries(params || {}).filter(([, v]) => v !== undefined && v !== '').sort())}`
  return cachedFetch(
    key,
    () => request.get<ApiResult<MapDistributionResponse>>('/map/distribution', { params }).then((r) => r.data.data),
    90_000
  )
}
