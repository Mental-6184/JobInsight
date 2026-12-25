import request from '@/utils/request'
import type { ApiResult, MusicTrack } from '@/types/api'

export function getPublicMusicTracksApi() {
  return request.get<ApiResult<MusicTrack[]>>('/music/tracks').then((r) => r.data.data)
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
