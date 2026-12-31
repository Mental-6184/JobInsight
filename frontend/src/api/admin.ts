import request from '@/utils/request'
import type { AiAgentPolicyItem, AiModelConfigItem, AiUsageStatsVO, ApiResult, JobSaveDTO, JobVO, PageResult, SyncTaskLog } from '@/types/api'

export function adminListJobsApi(params: Record<string, unknown>) {
  return request.get<ApiResult<PageResult<JobVO>>>('/admin/jobs', { params }).then((r) => r.data.data)
}

export function adminGetJobApi(id: number) {
  return request.get<ApiResult<JobSaveDTO>>(`/admin/jobs/${id}`).then((r) => r.data.data)
}

export function adminCreateJobApi(data: JobSaveDTO) {
  return request.post<ApiResult<unknown>>('/admin/jobs', data).then((r) => r.data.data)
}

export function adminUpdateJobApi(id: number, data: JobSaveDTO) {
  return request.put<ApiResult<unknown>>(`/admin/jobs/${id}`, data).then((r) => r.data.data)
}

export function adminParseJobUrlApi(payload: { url?: string; rawText?: string }) {
  return request.post<ApiResult<JobSaveDTO>>('/admin/jobs/parse-url', payload, { timeout: 30000 }).then((r) => r.data.data)
}

export function adminEnrichJobLinkApi(id: number) {
  return request.post<ApiResult<unknown>>(`/admin/jobs/${id}/enrich-link`, null, { timeout: 30000 }).then((r) => r.data.data)
}

export function adminUpdateJobStatusApi(id: number, auditStatus?: string, status?: string) {
  return request.put<ApiResult<void>>(`/admin/jobs/${id}/status`, null, { params: { auditStatus, status } })
}

export function adminDeleteJobApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/jobs/${id}`)
}

export function adminImportJobsApi(file: File) {
  const form = new FormData()
  form.append('file', file)
  return request.post<ApiResult<SyncTaskLog>>('/admin/jobs/import', form, { timeout: 60000 }).then((r) => r.data.data)
}

export function adminExportJobsCsvApi(params: Record<string, unknown>) {
  return request.get('/admin/jobs/export', { params, responseType: 'blob', timeout: 60000 }).then((r) => r.data as Blob)
}

export function adminTriggerSyncApi() {
  return request.post<ApiResult<SyncTaskLog>>('/admin/sync/trigger', null, { timeout: 240000 }).then((r) => r.data.data)
}

export function adminRunFeishuCrawlerApi(
  sinceDate = '2026-10-01',
  enrichLinks = true,
  maxEnrich = 60,
  asyncMode = true
) {
  return request
    .post<ApiResult<SyncTaskLog>>('/admin/sync/feishu-crawler', null, {
      params: { sinceDate, enrichLinks, maxEnrich, async: asyncMode },
      timeout: asyncMode ? 30000 : 240000
    })
    .then((r) => r.data.data)
}

export function adminDownloadTemplateApi() {
  return request.get('/admin/jobs/template', { responseType: 'blob', timeout: 30000 }).then((r) => r.data as Blob)
}

export function adminListSyncLogsApi(page = 1, size = 20) {
  return request.get<ApiResult<PageResult<SyncTaskLog>>>('/admin/sync/logs', { params: { page, size } }).then((r) => r.data.data)
}

export function adminCompleteGeoApi(limit = 30) {
  return request.post<ApiResult<{ updatedCount: number }>>('/admin/geo/complete', null, { params: { limit } }).then((r) => r.data.data)
}

export function adminListSensitiveWordsApi() {
  return request.get<ApiResult<Array<{ id: number; word: string; category: string; level: number; enabled: number }>>>('/admin/sensitive-words').then((r) => r.data.data)
}

export function adminSaveSensitiveWordApi(data: Record<string, unknown>) {
  return request.post<ApiResult<unknown>>('/admin/sensitive-words', data)
}

export function adminDeleteSensitiveWordApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/sensitive-words/${id}`)
}

export interface NoticeRecord {
  id: number
  title: string
  content: string
  noticeType: string
  status: string
  publishedAt?: string
  createdAt?: string
}

export function adminListNoticesApi() {
  return request.get<ApiResult<NoticeRecord[]>>('/admin/notices', { params: { _t: Date.now() } }).then((r) => r.data.data)
}

export function adminSaveNoticeApi(data: Record<string, unknown>) {
  return request.post<ApiResult<NoticeRecord>>('/admin/notices', data).then((r) => r.data.data)
}

export function adminDeleteNoticeApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/notices/${id}`)
}

export interface MonitorSummaryVO {
  totalUsers: number
  todayNewUsers: number
  todayPv: number
  todayUv: number
  todayApiRequests: number
  onlineUsers15m: number
  realtimeQps: number
}

export interface MonitorOverviewVO {
  collectedAt: string
  server: {
    cpu: {
      cores: number
      systemUsagePct: number
      processUsagePct: number
      loadAvg1m: number
      loadAvg5m: number
      loadAvg15m: number
      loadAvgSupported: boolean
    }
    memory: {
      totalMb: number
      usedMb: number
      freeMb: number
      usagePct: number
    }
    disk: {
      mount: string
      totalGb: number
      usedGb: number
      freeGb: number
      usagePct: number
    }
    jvm: {
      version: string
      vendor: string
      name: string
      heapUsedMb: number
      heapCommittedMb: number
      heapMaxMb: number
      heapUsagePct: number
      nonHeapUsedMb: number
      threadCount: number
      peakThreadCount: number
      daemonThreadCount: number
      gcCount: number
      gcTimeMs: number
      uptimeSeconds: number
      startTime: string
    }
    host: {
      hostname: string
      osName: string
      osVersion: string
      osArch: string
      activeProfile: string
      serverPort: number
      serverTime: string
      timezone: string
    }
    mysql: {
      status: string
      latencyMs: number
      version?: string
      dbSizeMb: number
      tableCount: number
      poolMax?: number
      poolActive?: number
      poolIdle?: number
      poolTotal?: number
      poolAwaiting?: number
    }
    redis: {
      status: string
      latencyMs: number
      version?: string
      totalKeys: number
      usedMemoryHuman?: string
      connectedClients?: number
      uptimeDays?: number
      opsPerSec?: number
    }
  }
  traffic: {
    days: number
    todayPv: number
    todayUv: number
    todayApiRequests: number
    todayApiErrors: number
    todayAvgLatencyMs: number
    periodPv: number
    periodUvSum: number
    periodApiRequests: number
    periodApiErrors: number
    totalPv: number
    totalApiRequests: number
    trackingSince: string
    onlineUsers15m: number
    realtimeQps: number
    dailyTrend: Array<{
      date: string
      pv: number
      uv: number
      apiRequests: number
      apiErrors: number
      avgLatencyMs: number
    }>
    realtimeTrend: Array<{
      time: string
      requests: number
      errors: number
      avgLatencyMs: number
    }>
    topPages: Array<{
      path: string
      label: string
      count: number
    }>
  }
  registration: {
    totalUsers: number
    activeUsers: number
    todayNewUsers: number
    weekNewUsers: number
    monthNewUsers: number
    dailyTrend: Array<{
      date: string
      count: number
      cumulative: number
    }>
    roleDistribution: Array<{
      roleCode: string
      roleName: string
      value: number
    }>
    recentUsers: Array<{
      id: number
      username: string
      nickname: string
      emailMasked: string
      status: number
      role: string
      createdAt: string
    }>
  }
}

export function adminGetMonitorOverviewApi(days = 14) {
  return request.get<ApiResult<MonitorOverviewVO>>('/admin/monitor/overview', { params: { days, _t: Date.now() } }).then((r) => r.data.data)
}

export function adminGetMonitorSummaryApi() {
  return request.get<ApiResult<MonitorSummaryVO>>('/admin/monitor/summary', { params: { _t: Date.now() } }).then((r) => r.data.data)
}

export interface AdminUserItem {
  id: number
  username: string
  nickname: string
  avatar?: string
  email?: string
  phone?: string
  status: number
  roles: string[]
  isSuperAdmin?: boolean
  locked?: boolean
  failCount?: number
  createdAt: string
  updatedAt?: string
}

export interface AdminUserDetailVO extends AdminUserItem {
  applicationCount: number
  favoriteCount: number
  postCount: number
  recentLogs: Array<{
    id: number
    operatorName: string
    module: string
    action: string
    detail: string
    result: string
    createdAt: string
  }>
}

export function adminListUsersApi(page = 1, size = 50, keyword?: string) {
  return request.get<ApiResult<PageResult<AdminUserItem>>>('/admin/users', { params: { page, size, keyword } }).then((r) => r.data.data)
}

export function adminGetUserDetailApi(id: number) {
  return request.get<ApiResult<AdminUserDetailVO>>(`/admin/users/${id}/detail`).then((r) => r.data.data)
}

export function adminCreateUserApi(payload: {
  username: string
  password: string
  nickname?: string
  email?: string
  phone?: string
  roleCode: string
}) {
  return request.post<ApiResult<{ id: number; username: string; roleCode: string }>>('/admin/users', payload).then((r) => r.data.data)
}

export function adminUpdateUserStatusApi(id: number, status: number) {
  return request.put<ApiResult<void>>(`/admin/users/${id}/status`, null, { params: { status } })
}

export function adminUpdateUserRolesApi(id: number, roleCodes: string[]) {
  return request.put<ApiResult<void>>(`/admin/users/${id}/roles`, roleCodes)
}

export function adminResetUserPasswordApi(id: number, newPassword: string) {
  return request.put<ApiResult<void>>(`/admin/users/${id}/password`, { newPassword })
}

export function adminForceLogoutUserApi(id: number) {
  return request.post<ApiResult<void>>(`/admin/users/${id}/force-logout`)
}

export function adminUnlockUserApi(id: number) {
  return request.post<ApiResult<void>>(`/admin/users/${id}/unlock`)
}

export function adminUpdateUserProfileApi(id: number, payload: { nickname?: string; email?: string; phone?: string }) {
  return request.put<ApiResult<void>>(`/admin/users/${id}/profile`, payload)
}

export function adminDeleteUserApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/users/${id}`)
}

export function adminListAuditLogsApi(page = 1, size = 20) {
  return request.get<ApiResult<PageResult<{ id: number; operatorName: string; module: string; action: string; targetType: string; targetId: string; detail: string; ipAddress: string; result: string; createdAt: string }>>>('/admin/audit-logs', { params: { page, size } }).then((r) => r.data.data)
}

export function adminListConfigsApi() {
  return request.get<ApiResult<Array<{ id: number; configKey: string; configValue: string; isSensitive: number; description: string }>>>('/admin/configs').then((r) => r.data.data)
}

export function adminUpdateConfigApi(configKey: string, configValue: string) {
  return request.put<ApiResult<void>>('/admin/configs', { configKey, configValue })
}

export function adminListAiModelsApi() {
  return request.get<ApiResult<AiModelConfigItem[]>>('/admin/ai/models').then((r) => r.data.data)
}

export function adminCreateAiModelApi(data: AiModelConfigItem) {
  return request.post<ApiResult<AiModelConfigItem>>('/admin/ai/models', data).then((r) => r.data.data)
}

export function adminUpdateAiModelApi(id: number, data: AiModelConfigItem) {
  return request.put<ApiResult<AiModelConfigItem>>(`/admin/ai/models/${id}`, data).then((r) => r.data.data)
}

export function adminDeleteAiModelApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/ai/models/${id}`)
}

export function adminListAiAgentsApi() {
  return request.get<ApiResult<AiAgentPolicyItem[]>>('/admin/ai/agents').then((r) => r.data.data)
}

export function adminUpdateAiAgentApi(agentCode: string, data: Partial<AiAgentPolicyItem>) {
  return request.put<ApiResult<AiAgentPolicyItem>>(`/admin/ai/agents/${agentCode}`, data).then((r) => r.data.data)
}

export function adminListAiDatabasesApi() {
  return request
    .get<ApiResult<Array<{ key: string; name: string; description: string; recordCount: number }>>>('/admin/ai/databases')
    .then((r) => r.data.data)
}

export function adminGetAiUsageApi(days = 7) {
  return request.get<ApiResult<AiUsageStatsVO>>('/admin/ai/usage', { params: { days } }).then((r) => r.data.data)
}
