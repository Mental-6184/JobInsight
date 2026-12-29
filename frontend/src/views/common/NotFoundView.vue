<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const authStore = useAuthStore()

function goHome() {
  router.push(authStore.isAuthenticated ? '/explore' : '/')
}
</script>

<template>
  <div class="nf-page">
    <div class="nf-card">
      <div class="nf-code">404</div>
      <h1>这个页面好像走丢了</h1>
      <p>你访问的地址不存在、已被移动，或对应岗位链接已失效。可以返回首页或去岗位聚合继续探索。</p>
      <div class="nf-actions">
        <button type="button" class="nf-btn primary" @click="goHome">返回首页</button>
        <button v-if="authStore.isAuthenticated" type="button" class="nf-btn ghost" @click="router.push('/jobs')">
          浏览校招岗位
        </button>
        <button type="button" class="nf-btn ghost" @click="router.back()">返回上一页</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.nf-page {
  min-height: calc(100vh - 140px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  background: #faf9f5;
}
.nf-card {
  max-width: 480px;
  width: 100%;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.1);
  border-radius: 14px;
  padding: 42px 36px;
  text-align: center;
}
.nf-code {
  font-size: 56px;
  font-weight: 800;
  letter-spacing: -0.04em;
  color: #c96442;
  line-height: 1;
}
.nf-card h1 {
  margin: 14px 0 10px;
  font-size: 22px;
  color: #141413;
}
.nf-card p {
  margin: 0 0 26px;
  font-size: 14px;
  color: #5e5d59;
  line-height: 1.7;
}
.nf-actions {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 10px;
}
.nf-btn {
  padding: 9px 18px;
  border-radius: 8px;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  border: 1px solid rgba(20, 20, 19, 0.14);
  transition: all 0.15s ease;
}
.nf-btn.primary {
  background: #141413;
  color: #ffffff;
  border-color: #141413;
}
.nf-btn.primary:hover {
  background: #2c2b28;
}
.nf-btn.ghost {
  background: #faf9f5;
  color: #141413;
}
.nf-btn.ghost:hover {
  background: #f0eee6;
}
</style>
