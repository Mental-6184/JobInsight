import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { getSavedAvatar, saveLocalAvatar } from '@/utils/avatars'
import type { LoginVO } from '@/types/api'

export interface UserInfo {
  userId: number
  username: string
  nickname: string
  avatar?: string
  roles: string[]
}

export const useAuthStore = defineStore('auth', () => {
  // 优先读取 sessionStorage，其次读取勾选了「记住登录」时写入的 localStorage
  const token = ref<string>(sessionStorage.getItem('ji_token') || localStorage.getItem('ji_token') || '')
  const savedUser = sessionStorage.getItem('ji_user') || localStorage.getItem('ji_user')
  const parsedUser: UserInfo | null = savedUser ? JSON.parse(savedUser) : null
  if (parsedUser && !parsedUser.avatar) {
    parsedUser.avatar = getSavedAvatar(parsedUser.userId)
  }
  const user = ref<UserInfo | null>(parsedUser)

  const isAuthenticated = computed(() => Boolean(token.value))
  const isSuperAdmin = computed(
    () =>
      (user.value?.roles?.includes('ROLE_SUPER_ADMIN') ||
        user.value?.username?.toLowerCase() === 'admin') ??
      false
  )
  const isAdmin = computed(
    () => (isSuperAdmin.value || user.value?.roles?.includes('ROLE_ADMIN')) ?? false
  )
  const isPromoter = computed(() => user.value?.roles?.includes('ROLE_PROMOTER') ?? false)
  const isOperator = computed(
    () => (isAdmin.value || user.value?.roles?.includes('ROLE_OPERATOR')) ?? false
  )
  const canAccessConsole = computed(() => (isOperator.value || isPromoter.value) ?? false)

  function setAuth(loginVO: LoginVO, rememberMe = false) {
    token.value = loginVO.token
    const avatarId = loginVO.avatar || getSavedAvatar(loginVO.userId)
    user.value = {
      userId: loginVO.userId,
      username: loginVO.username,
      nickname: loginVO.nickname,
      avatar: avatarId,
      roles: loginVO.roles
    }
    saveLocalAvatar(loginVO.userId, avatarId)
    sessionStorage.setItem('ji_token', loginVO.token)
    sessionStorage.setItem('ji_user', JSON.stringify(user.value))
    if (rememberMe) {
      localStorage.setItem('ji_token', loginVO.token)
      localStorage.setItem('ji_user', JSON.stringify(user.value))
    } else {
      localStorage.removeItem('ji_token')
      localStorage.removeItem('ji_user')
    }
  }

  function setAvatar(avatarId: string) {
    if (!user.value) return
    user.value = { ...user.value, avatar: avatarId }
    saveLocalAvatar(user.value.userId, avatarId)
    sessionStorage.setItem('ji_user', JSON.stringify(user.value))
    if (localStorage.getItem('ji_token')) {
      localStorage.setItem('ji_user', JSON.stringify(user.value))
    }
  }

  function setProfileMeta(patch: { nickname?: string; avatar?: string }) {
    if (!user.value) return
    const next: UserInfo = {
      ...user.value,
      ...(patch.nickname?.trim() ? { nickname: patch.nickname.trim() } : {}),
      ...(patch.avatar ? { avatar: patch.avatar } : {})
    }
    user.value = next
    if (patch.avatar) {
      saveLocalAvatar(next.userId, patch.avatar)
    }
    sessionStorage.setItem('ji_user', JSON.stringify(next))
    if (localStorage.getItem('ji_token')) {
      localStorage.setItem('ji_user', JSON.stringify(next))
    }
  }

  function clearAuth() {
    token.value = ''
    user.value = null
    sessionStorage.removeItem('ji_token')
    sessionStorage.removeItem('ji_user')
    localStorage.removeItem('ji_token')
    localStorage.removeItem('ji_user')
  }

  return {
    token,
    user,
    isAuthenticated,
    isSuperAdmin,
    isAdmin,
    isPromoter,
    isOperator,
    canAccessConsole,
    setAuth,
    setAvatar,
    setProfileMeta,
    clearAuth
  }
})
