import axios, { AxiosError, InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { ApiResult } from '@/types/api'

const request = axios.create({
  baseURL: '/api/v1',
  timeout: 15000
})

request.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = localStorage.getItem('ji_token')
  if (token && config.headers) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

request.interceptors.response.use(
  (response) => {
    const res = response.data as ApiResult
    if (res && typeof res.code === 'number' && res.code !== 200) {
      ElMessage.error(res.message || '请求失败')
      return Promise.reject(new Error(res.message || 'Request error'))
    }
    return response
  },
  (error: AxiosError<ApiResult>) => {
    const status = error.response?.status
    const msg = error.response?.data?.message
    if (status === 401) {
      localStorage.removeItem('ji_token')
      ElMessage.warning(msg || '登录状态已失效，请重新登录')
    } else if (status === 403) {
      ElMessage.error(msg || '权限不足，禁止访问该资源')
    } else if (status === 500) {
      ElMessage.error(msg || '服务器内部错误，请稍后重试')
    } else {
      ElMessage.error(msg || error.message || '网络请求异常')
    }
    return Promise.reject(error)
  }
)

export default request
