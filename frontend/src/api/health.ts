import request from '@/utils/request'
import type { ApiResult, HealthStatus } from '@/types/api'

export function fetchHealthStatus() {
  return request.get<ApiResult<HealthStatus>>('/health').then((res) => res.data.data)
}
