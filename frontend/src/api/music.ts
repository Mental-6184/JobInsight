import request from '@/utils/request'
import type { ApiResult, MusicAdminStatsVO, MusicRankingVO, MusicTrack } from '@/types/api'

export function getPublicMusicTracksApi() {
  return request.get<ApiResult<MusicTrack[]>>('/music/tracks').then((r) => r.data.data)
}

export function getMusicRankingApi(limit = 5) {
  return request.get<ApiResult<MusicRankingVO>>('/music/ranking', { params: { limit, _t: Date.now() } }).then((r) => r.data.data)
}

export function recordMusicPlayApi(id: number) {
  return request.post<ApiResult<{ trackId: number; playCount: number }>>(`/music/tracks/${id}/play`).then((r) => r.data.data)
}

export function getAdminMusicStatsApi(days = 14) {
  return request.get<ApiResult<MusicAdminStatsVO>>('/admin/music/stats', { params: { days, _t: Date.now() } }).then((r) => r.data.data)
}

export function getAdminMusicTracksApi() {
  return request.get<ApiResult<MusicTrack[]>>('/admin/music/tracks').then((r) => r.data.data)
}

export function uploadMusicMp3Api(file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return request
    .post<ApiResult<{ fileName: string; fileUrl: string; originalName: string; size: number }>>(
      '/admin/music/upload',
      formData,
      { headers: { 'Content-Type': 'multipart/form-data' }, timeout: 60000 }
    )
    .then((r) => r.data.data)
}

export function createMusicTrackApi(data: Partial<MusicTrack>) {
  return request.post<ApiResult<MusicTrack>>('/admin/music/tracks', data).then((r) => r.data.data)
}

export function updateMusicTrackApi(id: number, data: Partial<MusicTrack>) {
  return request.put<ApiResult<MusicTrack>>(`/admin/music/tracks/${id}`, data).then((r) => r.data.data)
}

export function deleteMusicTrackApi(id: number) {
  return request.delete<ApiResult<void>>(`/admin/music/tracks/${id}`)
}
