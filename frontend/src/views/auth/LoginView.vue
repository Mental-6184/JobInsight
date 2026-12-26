<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { Hide, View } from '@element-plus/icons-vue'
import { loginApi } from '@/api/auth'
import { useAuthStore } from '@/stores/auth'
import { ElMessage } from 'element-plus'
import BrandLogo from '@/components/BrandLogo.vue'
import AuthMascot from '@/components/AuthMascot.vue'
import LegalInfoModal, { type LegalTab } from '@/components/LegalInfoModal.vue'
import CaptchaField from '@/components/CaptchaField.vue'

const legalOpen = ref(false)
const legalTab = ref<LegalTab>('about')
const captchaRef = ref<InstanceType<typeof CaptchaField> | null>(null)
const agreed = ref(false)
const agreeShake = ref(false)

function openLegal(tab: LegalTab) {
  legalTab.value = tab
  legalOpen.value = true
}

function triggerAgreeHint() {
  agreeShake.value = false
  window.requestAnimationFrame(() => {
    agreeShake.value = true
    window.setTimeout(() => {
      agreeShake.value = false
    }, 450)
  })
}

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()
const loading = ref(false)
const textFocused = ref(false)
const passwordFocused = ref(false)
const showPassword = ref(false)
const submitHovered = ref(false)
const form = reactive({
  username: '',
  password: '',
  captchaId: '',
  captchaCode: ''
})

function togglePassword() {
  showPassword.value = !showPassword.value
}

function fillDemo(username: string, password: string) {
  form.username = username
  form.password = password
}

async function handleLogin() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  if (!form.captchaCode.trim() || !form.captchaId) {
    ElMessage.warning('请输入图形验证码')
    return
  }
  if (!agreed.value) {
    triggerAgreeHint()
    ElMessage.warning('请先阅读并勾选同意《服务条款》和《隐私权政策》')
    return
  }
  loading.value = true
  try {
    const res = await loginApi({
      username: form.username,
      password: form.password,
      captchaId: form.captchaId,
      captchaCode: form.captchaCode.trim(),
      agreed: agreed.value
    })
    authStore.setAuth(res)
    ElMessage.success('登录成功，欢迎回来')
    const redirect = (route.query.redirect as string) || '/explore'
    router.push(redirect)
  } catch {
    captchaRef.value?.refresh(true)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="g-auth-page">
    <div class="g-auth-wrapper">
      <div class="g-auth-card">
        <!-- 三只趴在边框偷看的互动小动物（三花猫 / 柴犬 / 长耳兔） -->
        <AuthMascot
          :typing="textFocused"
          :shy="passwordFocused"
          :peeking="showPassword"
          :excited="submitHovered"
          mode="login"
        />

        <!-- 左侧：品牌导语与快速演示 -->
        <div class="g-left-col">
          <div style="display:flex;align-items:center;gap:10px;">
            <BrandLogo :size="30" :show-badge="false" />
            <span style="font-size:13px;font-weight:600;color:#5e5d59;letter-spacing:0.04em;">JOBINSIGHT · 职析</span>
          </div>
          <h1 class="g-title">登录 JobInsight</h1>
          <p class="g-subtitle">使用您的职析账号继续访问校招岗位聚合、全国热力地图与 AI 匹配工作台</p>

          <div class="g-demo-area">
            <div class="g-demo-label">快速体验演示账号</div>
            <div class="g-demo-chips">
              <button type="button" class="g-chip" @click="fillDemo('student', 'Student@2026!')">应届生</button>
              <button type="button" class="g-chip" @click="fillDemo('promoter', 'Promoter@2026!')">推广员</button>
              <button type="button" class="g-chip" @click="fillDemo('admin', 'Admin@2026!')">管理员</button>
            </div>
          </div>
        </div>

        <!-- 右侧：极简输入框与胶囊按钮 -->
        <div class="g-right-col">
          <form class="g-form" @submit.prevent="handleLogin">
            <div class="g-field">
              <label for="login-username">用户名</label>
              <el-input
                id="login-username"
                v-model="form.username"
                placeholder="请输入用户名"
                size="large"
                clearable
                @focus="textFocused = true"
                @blur="textFocused = false"
              />
            </div>

            <div class="g-field">
              <label for="login-password">密码</label>
              <el-input
                id="login-password"
                v-model="form.password"
                :type="showPassword ? 'text' : 'password'"
                placeholder="请输入您的密码"
                size="large"
                @focus="passwordFocused = true"
                @blur="passwordFocused = false"
              >
                <template #suffix>
                  <button
                    type="button"
                    class="pwd-eye-btn"
                    :aria-label="showPassword ? '隐藏密码' : '显示密码'"
                    :title="showPassword ? '隐藏密码' : '显示密码'"
                    @mousedown.prevent
                    @click="togglePassword"
                  >
                    <el-icon><View v-if="showPassword" /><Hide v-else /></el-icon>
                  </button>
                </template>
              </el-input>
            </div>

            <CaptchaField
              ref="captchaRef"
              v-model="form.captchaCode"
              v-model:captcha-id="form.captchaId"
              input-id="login-captcha"
              @focus="textFocused = true"
              @blur="textFocused = false"
            />

            <div class="g-agree-row" :class="{ shake: agreeShake }">
              <el-checkbox v-model="agreed" class="g-agree-checkbox">
                <span class="g-agree-text">我已阅读并同意</span>
              </el-checkbox>
              <button type="button" class="g-agree-link" @click="openLegal('terms')">《服务条款》</button>
              <span class="g-agree-text">和</span>
              <button type="button" class="g-agree-link" @click="openLegal('privacy')">《隐私权政策》</button>
            </div>

            <div class="g-actions">
              <router-link to="/register" class="g-text-link">创建账号</router-link>
              <el-button
                type="primary"
                class="g-next-btn"
                :loading="loading"
                native-type="submit"
                @mouseenter="submitHovered = true"
                @mouseleave="submitHovered = false"
                @focus="submitHovered = true"
                @blur="submitHovered = false"
              >
                下一步
              </el-button>
            </div>
          </form>
        </div>
      </div>

      <div class="g-bottom-bar">
        <span>简体中文 · JobInsight 2026</span>
        <div class="g-bottom-links">
          <button type="button" class="g-legal-btn" @click="openLegal('about')">关于平台</button>
          <button type="button" class="g-legal-btn" @click="openLegal('privacy')">隐私权政策</button>
          <button type="button" class="g-legal-btn" @click="openLegal('terms')">服务条款</button>
        </div>
      </div>
    </div>

    <LegalInfoModal v-model="legalOpen" :initial-tab="legalTab" />
  </div>
</template>

<style scoped>
.g-auth-page {
  min-height: calc(100vh - 59px);
  background: #f6f4ef;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 76px 20px 32px;
}
.g-auth-wrapper {
  width: 100%;
  max-width: 920px;
}
.g-auth-card {
  position: relative;
  background: #fcfbf8;
  border-radius: 28px;
  border: 1px solid rgba(28, 25, 23, 0.08);
  padding: 48px 48px 44px;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 56px;
  align-items: center;
  box-shadow: 0 2px 10px rgba(15, 23, 42, 0.03), 0 18px 40px rgba(15, 23, 42, 0.05);
}
.g-left-col {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}
.g-title {
  margin: 20px 0 10px;
  font-size: 32px;
  font-weight: 500;
  letter-spacing: -0.02em;
  color: #1f1f1f;
}
.g-subtitle {
  margin: 0;
  font-size: 15px;
  line-height: 1.65;
  color: #444746;
}
.g-demo-area {
  margin-top: 32px;
  padding-top: 20px;
  border-top: 1px solid #eef2f6;
  width: 100%;
}
.g-demo-label {
  font-size: 12px;
  color: #5f6368;
  margin-bottom: 10px;
}
.g-demo-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.g-chip {
  padding: 5px 11px;
  border-radius: 7px;
  border: 1px solid rgba(20, 20, 19, 0.12);
  background: #ffffff;
  color: #3d3d3a;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}
.g-chip:hover {
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}
.g-form {
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.g-field label {
  display: block;
  font-size: 13px;
  font-weight: 500;
  color: #444746;
  margin-bottom: 7px;
}
:deep(.g-field .el-input__wrapper) {
  height: 48px;
  border-radius: 10px !important;
  box-shadow: 0 0 0 1px rgba(20, 20, 19, 0.18) inset;
}
:deep(.g-field .el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1.5px #141413 inset !important;
}
.g-hint {
  font-size: 12.5px;
  color: #5f6368;
  line-height: 1.5;
}
.g-agree-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px;
  font-size: 12.5px;
  color: #5f6368;
  line-height: 1.4;
}
.g-agree-row.shake {
  animation: jiAgreeShake 0.36s ease;
}
.g-agree-checkbox {
  height: auto;
  margin-right: 0;
}
:deep(.g-agree-checkbox .el-checkbox__label) {
  padding-left: 7px;
  font-size: 12.5px;
  color: #5f6368;
}
.g-agree-text {
  font-size: 12.5px;
  color: #5f6368;
}
.g-agree-link {
  padding: 0 2px;
  border: 0;
  background: transparent;
  color: #c96442;
  font-size: 12.5px;
  font-weight: 500;
  font-family: inherit;
  cursor: pointer;
}
.g-agree-link:hover {
  text-decoration: underline;
}
@keyframes jiAgreeShake {
  0%, 100% { transform: translateX(0); }
  22% { transform: translateX(-5px); }
  44% { transform: translateX(5px); }
  66% { transform: translateX(-3px); }
  88% { transform: translateX(3px); }
}
.pwd-eye-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: #5f6368;
  font-size: 16px;
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease;
}
.pwd-eye-btn:hover {
  color: #1f1f1f;
  background: rgba(28, 25, 23, 0.06);
}
.g-actions {
  margin-top: 12px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.g-text-link {
  font-size: 13.5px;
  font-weight: 600;
  color: #5e5d59;
  padding: 7px 10px;
  margin-left: -10px;
  border-radius: 8px;
  transition: background-color 0.15s ease, color 0.15s ease;
}
.g-text-link:hover {
  color: #141413;
  background: rgba(20, 20, 19, 0.055);
}
.g-next-btn {
  height: 42px;
  padding: 0 26px;
  border-radius: 10px;
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
  font-size: 14px;
  font-weight: 600;
}
.g-next-btn:hover {
  background: #c96442;
  border-color: #c96442;
}
.g-bottom-bar {
  margin-top: 18px;
  padding: 0 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  color: #444746;
  flex-wrap: wrap;
  gap: 10px;
}
.g-bottom-links {
  display: flex;
  gap: 20px;
}
.g-legal-btn {
  padding: 2px 6px;
  margin: -2px -6px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #444746;
  font-size: 12px;
  font-family: inherit;
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease;
}
.g-legal-btn:hover {
  color: #141413;
  background: rgba(20, 20, 19, 0.05);
}
@media (max-width: 780px) {
  .g-auth-page {
    padding: 112px 16px 32px;
  }
  .g-auth-card {
    grid-template-columns: 1fr;
    padding: 36px 24px 28px;
    gap: 28px;
  }
}
</style>
