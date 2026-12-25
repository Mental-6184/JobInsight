import request from '@/utils/request'
import type { ApiResult, DailyQuote, PageResult, TreeHoleNote } from '@/types/api'

export function getDailyQuoteApi(random = false) {
  return request
    .get<ApiResult<DailyQuote>>('/tree-hole/quote', { params: { random } })
    .then((r) => r.data.data)
}

export function listTreeHoleNotesApi(mood = '', page = 1, size = 24) {
  return request
    .get<ApiResult<PageResult<TreeHoleNote>>>('/tree-hole/notes', {
      params: { mood: mood || undefined, page, size }
    })
    .then((r) => r.data.data)
}

export function createTreeHoleNoteApi(payload: {
  content: string
  mood: string
  paperColor: string
  nickname?: string
}) {
  return request.post<ApiResult<TreeHoleNote>>('/tree-hole/notes', payload).then((r) => r.data.data)
}

export function reactTreeHoleNoteApi(id: number, type: 'hug' | 'empathy') {
  return request
    .post<ApiResult<TreeHoleNote>>(`/tree-hole/notes/${id}/react`, null, { params: { type } })
    .then((r) => r.data.data)
}

export function adminDeleteTreeHoleNoteApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/tree-hole/notes/${id}`)
}
