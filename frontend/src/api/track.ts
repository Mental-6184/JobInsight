import request from '@/utils/request'
import type { ApiResult, ApplicationVO, JobVO, NotificationItem, PageResult, SubscriptionRule } from '@/types/api'

export function addFavoriteApi(jobId: number) {
  return request.post<ApiResult<void>>(`/favorites/${jobId}`)
}

export function removeFavoriteApi(jobId: number) {
  return request.delete<ApiResult<void>>(`/favorites/${jobId}`)
}

export function listFavoritesApi(page = 1, size = 20) {
  return request.get<ApiResult<PageResult<JobVO>>>('/favorites', { params: { page, size } }).then((r) => r.data.data)
}

export function createApplicationApi(data: { jobId: number; status?: string; notes?: string }) {
  return request.post<ApiResult<ApplicationVO>>('/applications', data).then((r) => r.data.data)
}

export function listApplicationsApi(status?: string) {
  return request.get<ApiResult<ApplicationVO[]>>('/applications', { params: { status } }).then((r) => r.data.data)
}

export function updateApplicationApi(id: number, data: { status: string; notes?: string }) {
  return request.put<ApiResult<ApplicationVO>>(`/applications/${id}`, data).then((r) => r.data.data)
}

export function deleteApplicationApi(id: number) {
  return request.delete<ApiResult<void>>(`/applications/${id}`)
}

export function listSubscriptionsApi() {
  return request.get<ApiResult<SubscriptionRule[]>>('/subscriptions').then((r) => r.data.data)
}

export function createSubscriptionApi(data: SubscriptionRule) {
  return request.post<ApiResult<SubscriptionRule>>('/subscriptions', data).then((r) => r.data.data)
}

export function updateSubscriptionApi(id: number, data: SubscriptionRule) {
  return request.put<ApiResult<SubscriptionRule>>(`/subscriptions/${id}`, data).then((r) => r.data.data)
}

export function deleteSubscriptionApi(id: number) {
  return request.delete<ApiResult<void>>(`/subscriptions/${id}`)
}

export function matchSubscriptionNowApi(id: number) {
  return request.post<ApiResult<{ matchedCount: number; createdNotifications: number }>>(`/subscriptions/${id}/match-now`).then((r) => r.data.data)
}

export function listNotificationsApi() {
  return request.get<ApiResult<NotificationItem[]>>('/notifications').then((r) => r.data.data)
}

export function markNotificationReadApi(id: number) {
  return request.put<ApiResult<void>>(`/notifications/${id}/read`)
}

export function markAllNotificationsReadApi() {
  return request.put<ApiResult<void>>('/notifications/read-all')
}
