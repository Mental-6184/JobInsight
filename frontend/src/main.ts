import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import App from './App.vue'
import router from './router'
import { useAuthStore } from './stores/auth'
import './assets/styles/main.css'

const BOOT_ID_KEY = 'ji_boot_id'

/**
 * 与后端当前运行实例的 bootId 对齐：
 * 每次后端重启都会生成全新的 bootId，前端启动时若检测到变更，
 * 立即静默清理旧登录态与开屏标记，直接回到最初的未登录首页状态。
 */
async function syncBackendBootState(authStore: ReturnType<typeof useAuthStore>) {
  const ctrl = new AbortController()
  const timer = window.setTimeout(() => ctrl.abort(), 700)
  try {
    const resp = await fetch('/api/v1/health', { signal: ctrl.signal, cache: 'no-store' })
    if (!resp.ok) return
    const payload = await resp.json()
    const remoteBootId: string | undefined = payload?.data?.bootId
    if (!remoteBootId || remoteBootId === 'persistent') return

    const localBootId = localStorage.getItem(BOOT_ID_KEY)
    if (localBootId !== remoteBootId) {
      localStorage.setItem(BOOT_ID_KEY, remoteBootId)
      if (authStore.isAuthenticated || localBootId !== null) {
        authStore.clearAuth()
        try {
          sessionStorage.removeItem('ji_splash_seen')
        } catch {
          // ignore
        }
      }
    }
  } catch {
    // 后端暂未启动或网络超时时静默跳过，不阻塞页面挂载
  } finally {
    window.clearTimeout(timer)
  }
}

async function bootstrap() {
  const app = createApp(App)
  const pinia = createPinia()
  app.use(pinia)

  const authStore = useAuthStore(pinia)
  // 未登录访客访问公开页时不阻塞首屏挂载，后台异步同步 bootId
  const path = window.location.pathname
  const isPublic = path === '/' || path === '/login' || path === '/register'
  if (authStore.isAuthenticated) {
    await syncBackendBootState(authStore)
  } else {
    void syncBackendBootState(authStore)
  }

  app.use(router)
  app.use(ElementPlus, { locale: zhCn })

  if (!authStore.isAuthenticated && !isPublic) {
    await router.replace('/')
  }
  await router.isReady()

  app.mount('#app')
}

bootstrap()
