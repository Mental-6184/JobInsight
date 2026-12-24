import request from '@/utils/request'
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
  return request.get<ApiResult<StatsOverviewVO>>('/stats/overview').then((r) => r.data.data)
}

export function getCompanyShowcaseApi(limit = 40) {
  return request.get<ApiResult<CompanyShowcaseItem[]>>('/stats/company-showcase', { params: { limit } }).then((r) => r.data.data)
}

export function getStatsDashboardApi() {
  return request.get<ApiResult<StatsDashboardVO>>('/stats/dashboard').then((r) => r.data.data)
}

export function getMapDistributionApi(params: Record<string, unknown>) {
  return request.get<ApiResult<MapDistributionResponse>>('/map/distribution', { params }).then((r) => r.data.data)
}
