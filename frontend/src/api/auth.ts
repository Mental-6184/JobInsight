import request from '@/utils/request'
import type { ApiResult, CaptchaVO, LoginVO, UserProfileVO } from '@/types/api'

export function getCaptchaApi() {
  return request.get<ApiResult<CaptchaVO>>('/auth/captcha').then((r) => r.data.data)
}

export function loginApi(data: {
  username: string
  password: string
  captchaId: string
  captchaCode: string
  agreed: boolean
  rememberMe?: boolean
}) {
  return request.post<ApiResult<LoginVO>>('/auth/login', data).then((r) => r.data.data)
}

export function sendPasswordResetCodeApi(data: {
  account: string
  captchaId: string
  captchaCode: string
}) {
  return request
    .post<ApiResult<{ maskedEmail: string; mailSent: boolean; devHintCode?: string }>>('/auth/password-reset/send', data)
    .then((r) => r.data.data)
}

export function confirmPasswordResetApi(data: {
  account: string
  code: string
  newPassword: string
}) {
  return request.post<ApiResult<void>>('/auth/password-reset/confirm', data)
}

export function registerApi(data: {
  username: string
  password: string
  nickname?: string
  email?: string
  captchaId: string
  captchaCode: string
  agreed: boolean
}) {
  return request.post<ApiResult<void>>('/auth/register', data)
}

export function logoutApi() {
  return request.post<ApiResult<void>>('/auth/logout')
}

export function getProfileApi() {
  return request.get<ApiResult<UserProfileVO>>('/user/profile').then((r) => r.data.data)
}

export function updateProfileApi(data: Record<string, unknown>) {
  return request.put<ApiResult<void>>('/user/profile', data)
}

export function updatePreferenceApi(data: Record<string, unknown>) {
  return request.put<ApiResult<void>>('/user/preference', data)
}

export function updatePasswordApi(data: { oldPassword: string; newPassword: string }) {
  return request.put<ApiResult<void>>('/user/password', data)
}
