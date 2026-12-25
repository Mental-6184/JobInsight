import request from '@/utils/request'
import type { ApiResult, CompanyVO, JobDetailVO, JobFilterOptionsVO, JobVO, PageResult } from '@/types/api'

export function searchJobsApi(params: Record<string, unknown>, signal?: AbortSignal) {
  return request.get<ApiResult<PageResult<JobVO>>>('/jobs', { params, signal }).then((r) => r.data.data)
}

export function getJobFiltersApi() {
  return request.get<ApiResult<JobFilterOptionsVO>>('/jobs/filters').then((r) => r.data.data)
}

export function getJobDetailApi(id: number | string) {
  return request.get<ApiResult<JobDetailVO>>(`/jobs/${id}`).then((r) => r.data.data)
}

export function listCompaniesApi(params: Record<string, unknown>, signal?: AbortSignal) {
  return request.get<ApiResult<PageResult<CompanyVO>>>('/companies', { params, signal }).then((r) => r.data.data)
}

export function getCompanyCategoriesApi() {
  return request.get<ApiResult<Array<{ industry: string; count: number }>>>('/companies/categories').then((r) => r.data.data)
}

export function getPublicNoticesApi() {
  return request.get<ApiResult<Array<{ id: number; title: string; content: string; noticeType: string; publishedAt: string }>>>('/notices/public').then((r) => r.data.data)
}
