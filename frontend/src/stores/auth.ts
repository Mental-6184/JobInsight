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
  const token = ref<string>(localStorage.getItem('ji_token') || '')
  const savedUser = localStorage.getItem('ji_user')
  const parsedUser: UserInfo | null = savedUser ? JSON.parse(savedUser) : null
  if (parsedUser && !parsedUser.avatar) {
    parsedUser.avatar = getSavedAvatar(parsedUser.userId)
  }
  const user = ref<UserInfo | null>(parsedUser)

  const isAuthenticated = computed(() => Boolean(token.value))
  const isAdmin = computed(() => user.value?.roles?.includes('ROLE_ADMIN') ?? false)
  const isPromoter = computed(() => user.value?.roles?.includes('ROLE_PROMOTER') ?? false)
  const isOperator = computed(
    () =>
      (user.value?.roles?.includes('ROLE_OPERATOR') || user.value?.roles?.includes('ROLE_ADMIN')) ??
      false
  )
  const canAccessConsole = computed(
    () =>
      (user.value?.roles?.includes('ROLE_ADMIN') ||
        user.value?.roles?.includes('ROLE_OPERATOR') ||
        user.value?.roles?.includes('ROLE_PROMOTER')) ??
      false
  )

  function setAuth(loginVO: LoginVO) {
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
    localStorage.setItem('ji_token', loginVO.token)
    localStorage.setItem('ji_user', JSON.stringify(user.value))
  }

  function setAvatar(avatarId: string) {
    if (!user.value) return
    user.value = { ...user.value, avatar: avatarId }
    saveLocalAvatar(user.value.userId, avatarId)
    localStorage.setItem('ji_user', JSON.stringify(user.value))
  }

  function clearAuth() {
    token.value = ''
    user.value = null
    localStorage.removeItem('ji_token')
    localStorage.removeItem('ji_user')
  }

  return {
    token,
    user,
    isAuthenticated,
    isAdmin,
    isPromoter,
    isOperator,
    canAccessConsole,
    setAuth,
    setAvatar,
    clearAuth
  }
})
