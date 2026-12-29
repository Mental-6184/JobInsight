<script setup lang="ts">
import SplashScreen from '@/components/SplashScreen.vue'
import MusicPlayer from '@/components/MusicPlayer.vue'
import { useAuthStore } from '@/stores/auth'

const authStore = useAuthStore()
</script>

<template>
  <SplashScreen />
  <router-view />
  <!-- 全局常驻音乐/白噪音/番茄钟（登录后跨前台、大屏、管理端切换不断线） -->
  <MusicPlayer v-if="authStore.isAuthenticated" />
</template>
