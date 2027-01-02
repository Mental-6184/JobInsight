import request from '@/utils/request'
import type { ApiResult } from '@/types/api'

// ========== 面经复盘 API ==========
export interface InterviewPostDTO {
  id: number
  userId?: number
  companyName: string
  role: string
  round: '笔试' | '一面' | '二面' | 'HR面' | 'OC/经验'
  result: '通过' | '待通知' | '未通过'
  difficulty: '偏易' | '适中' | '偏难'
  questions: string
  advice: string
  author: string
  likes: number
  status: 'PUBLISHED' | 'HIDDEN'
  isOfficial: number
  createdAt: string
}

export function listInterviewsApi(params?: { keyword?: string; round?: string; difficulty?: string }) {
  return request.get<ApiResult<InterviewPostDTO[]>>('/interviews', { params }).then((r) => r.data.data)
}

export function createInterviewApi(data: Partial<InterviewPostDTO>) {
  return request.post<ApiResult<InterviewPostDTO>>('/interviews', data).then((r) => r.data.data)
}

export function toggleInterviewLikeApi(id: number, liked: boolean) {
  return request.post<ApiResult<InterviewPostDTO>>(`/interviews/${id}/like`, { liked }).then((r) => r.data.data)
}

export function deleteInterviewApi(id: number) {
  return request.delete<ApiResult<void>>(`/interviews/${id}`).then((r) => r.data.data)
}

export function adminListInterviewsApi(params?: { keyword?: string; status?: string }) {
  return request.get<ApiResult<InterviewPostDTO[]>>('/admin/interviews', { params }).then((r) => r.data.data)
}

export function adminCreateInterviewApi(data: Partial<InterviewPostDTO>) {
  return request.post<ApiResult<InterviewPostDTO>>('/admin/interviews', data).then((r) => r.data.data)
}

export function adminUpdateInterviewApi(id: number, data: Partial<InterviewPostDTO>) {
  return request.put<ApiResult<InterviewPostDTO>>(`/admin/interviews/${id}`, data).then((r) => r.data.data)
}

export function adminDeleteInterviewApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/interviews/${id}`).then((r) => r.data.data)
}

// ========== 宣讲会与双选会 API ==========
export interface CampusTalkDTO {
  id: number
  title: string
  organizer: string
  eventDate: string
  startTime: string
  endTime: string
  mode: '线上宣讲' | '线下宣讲' | '双选会'
  location: string
  link?: string
  status: 'PUBLISHED' | 'HIDDEN'
  isOfficial: number
}

export function listCampusTalksApi() {
  return request.get<ApiResult<CampusTalkDTO[]>>('/campus-talks').then((r) => r.data.data)
}

export function adminListCampusTalksApi() {
  return request.get<ApiResult<CampusTalkDTO[]>>('/admin/campus-talks').then((r) => r.data.data)
}

export function adminCreateCampusTalkApi(data: Partial<CampusTalkDTO>) {
  return request.post<ApiResult<CampusTalkDTO>>('/admin/campus-talks', data).then((r) => r.data.data)
}

export function adminUpdateCampusTalkApi(id: number, data: Partial<CampusTalkDTO>) {
  return request.put<ApiResult<CampusTalkDTO>>(`/admin/campus-talks/${id}`, data).then((r) => r.data.data)
}

export function adminDeleteCampusTalkApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/campus-talks/${id}`).then((r) => r.data.data)
}

// ========== 用户工作台云端存档 API ==========
export interface WorkspaceDocVO {
  docType: string
  contentJson: string | null
  updatedAt?: string
}

export function getWorkspaceDocApi(docType: 'RESUME_STUDIO' | 'OFFER_COMPARE' | 'ONBOARDING') {
  return request.get<ApiResult<WorkspaceDocVO>>(`/workspace-docs/${docType}`).then((r) => r.data.data)
}

export function saveWorkspaceDocApi(docType: 'RESUME_STUDIO' | 'OFFER_COMPARE' | 'ONBOARDING', contentJson: string) {
  return request.put<ApiResult<void>>(`/workspace-docs/${docType}`, { contentJson }).then((r) => r.data.data)
}

// ========== 岗位纠错与用户反馈 API ==========
export interface JobFeedbackDTO {
  id: number
  userId?: number
  username?: string
  jobId?: number
  jobTitle?: string
  companyName?: string
  feedbackType: 'LINK_BROKEN' | 'CLOSED' | 'SALARY_ERROR' | 'SUGGESTION'
  content: string
  status: 'PENDING' | 'RESOLVED' | 'IGNORED'
  adminReply?: string
  createdAt: string
}

export function submitFeedbackApi(data: {
  jobId?: number
  jobTitle?: string
  companyName?: string
  feedbackType: string
  content: string
}) {
  return request.post<ApiResult<JobFeedbackDTO>>('/feedbacks', data).then((r) => r.data.data)
}

export function adminListFeedbacksApi(status?: string) {
  return request
    .get<ApiResult<JobFeedbackDTO[]>>('/admin/feedbacks', { params: status ? { status } : undefined })
    .then((r) => r.data.data)
}

export function adminHandleFeedbackApi(id: number, data: { status: string; adminReply?: string }) {
  return request.put<ApiResult<JobFeedbackDTO>>(`/admin/feedbacks/${id}`, data).then((r) => r.data.data)
}
