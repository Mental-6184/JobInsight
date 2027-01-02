import axios, { AxiosError, InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { ApiResult } from '@/types/api'
import { useAuthStore } from '@/stores/auth'
import { getOrCreateVisitorId } from '@/utils/visitor'

const request = axios.create({
  baseURL: '/api/v1',
  timeout: 15000
})

request.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = sessionStorage.getItem('ji_token') || localStorage.getItem('ji_token')
  if (token && config.headers) {
    config.headers.Authorization = `Bearer ${token}`
  }
  const vid = getOrCreateVisitorId()
  if (vid && config.headers) {
    config.headers['X-Visitor-Id'] = vid
  }
  return config
})

request.interceptors.response.use(
  (response) => {
    const res = response.data as ApiResult
    if (res && typeof res.code === 'number' && res.code !== 200) {
      ElMessage.error({ message: res.message || '请求失败', grouping: true })
      return Promise.reject(new Error(res.message || 'Request error'))
    }
    return response
  },
  (error: AxiosError<ApiResult>) => {
    // 主动取消的竞态旧请求（快速切换筛选条件触发）静默忽略，绝不弹出报错
    if (axios.isCancel(error) || error.code === 'ERR_CANCELED') {
      return Promise.reject(error)
    }
    const status = error.response?.status
    const msg = error.response?.data?.message
    if (status === 401) {
      const hadAuthHeader = Boolean(error.config?.headers?.Authorization)
      const hadStoredToken = Boolean(sessionStorage.getItem('ji_token') || localStorage.getItem('ji_token'))
      if (hadAuthHeader || hadStoredToken) {
        try {
          useAuthStore().clearAuth()
        } catch {
          sessionStorage.removeItem('ji_token')
          sessionStorage.removeItem('ji_user')
          localStorage.removeItem('ji_token')
          localStorage.removeItem('ji_user')
        }
        ElMessage.warning({ message: msg || '登录状态已失效，请重新登录', grouping: true })
      }
    } else if (status === 403) {
      ElMessage.error({ message: msg || '权限不足，禁止访问该资源', grouping: true })
    } else if (status === 429) {
      ElMessage.warning({ message: msg || '操作太快啦，请稍等片刻再试', grouping: true })
    } else if (status === 500) {
      ElMessage.error({ message: msg || '服务器内部错误，请稍后重试', grouping: true })
    } else {
      ElMessage.error({ message: msg || error.message || '网络请求异常', grouping: true })
    }
    return Promise.reject(error)
  }
)

export default request
