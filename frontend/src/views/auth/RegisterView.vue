<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Hide, View } from '@element-plus/icons-vue'
import { registerApi } from '@/api/auth'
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
const loading = ref(false)
const textFocused = ref(false)
const passwordFocused = ref(false)
const showPassword = ref(false)
const submitHovered = ref(false)
const form = reactive({
  username: '',
  password: '',
  nickname: '',
  email: '',
  captchaId: '',
  captchaCode: ''
})

function togglePassword() {
  showPassword.value = !showPassword.value
}

async function handleRegister() {
  if (!form.username || !form.password) {
    ElMessage.warning('请填写用户名和密码')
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
    await registerApi({
      username: form.username,
      password: form.password,
      nickname: form.nickname || undefined,
      email: form.email || undefined,
      captchaId: form.captchaId,
      captchaCode: form.captchaCode.trim(),
      agreed: agreed.value
    })
    ElMessage.success('注册成功，请登录开启校招探索')
    router.push('/login')
  } catch {
    captchaRef.value?.refresh(true)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <div class="auth-shell">
      <div class="auth-card">
        <!-- 炭墨陶土互动小猫 -->
        <AuthMascot
          :typing="textFocused"
          :shy="passwordFocused"
          :peeking="showPassword"
          :excited="submitHovered"
          mode="register"
        />

        <!-- 左侧：深炭黑编辑风品牌画报栏 -->
        <aside class="auth-aside">
          <div class="aside-top">
            <div class="aside-brand">
              <BrandLogo :size="28" :show-badge="false" />
              <span class="aside-brand-text">JOBINSIGHT · 职析</span>
            </div>

            <h1 class="aside-title">
              开启你的<br />
              <span>校招数据工作台</span>
            </h1>
            <p class="aside-desc">
              免费创建账号，解锁全国核验校招库、地理热力下钻、AI 简历匹配与个人投递看板。
            </p>

            <div class="aside-pillars">
              <div class="pillar-item">
                <span class="pillar-idx">01</span>
                <span>多源飞书与企业官网直投，清晰溯源</span>
              </div>
              <div class="pillar-item">
                <span class="pillar-idx">02</span>
                <span>收藏、订阅预警与 5 列投递流转看板</span>
              </div>
              <div class="pillar-item">
                <span class="pillar-idx">03</span>
                <span>多专职 AI Agent 匹配与薪资净结余算账</span>
              </div>
            </div>
          </div>

          <div class="aside-note">
            <span>DATA-DRIVEN CAMPUS RECRUITMENT</span>
          </div>
        </aside>

        <!-- 右侧：纯白极简注册表单 -->
        <section class="auth-main">
          <div class="main-head">
            <div>
              <span class="main-kicker">GET STARTED</span>
              <h2 class="main-title">创建新账号</h2>
            </div>
            <router-link to="/login" class="switch-link">已有账号，去登录 →</router-link>
          </div>

          <form class="auth-form" @submit.prevent="handleRegister">
            <div class="f-row">
              <div class="f-group">
                <label for="reg-username">用户名 *</label>
                <el-input
                  id="reg-username"
                  v-model="form.username"
                  placeholder="如 zhangsan_2027"
                  size="large"
                  @focus="textFocused = true"
                  @blur="textFocused = false"
                />
              </div>
              <div class="f-group">
                <label for="reg-nickname">昵称</label>
                <el-input
                  id="reg-nickname"
                  v-model="form.nickname"
                  placeholder="如 张三"
                  size="large"
                  @focus="textFocused = true"
                  @blur="textFocused = false"
                />
              </div>
            </div>

            <div class="f-group">
              <label for="reg-email">邮箱（可选）</label>
              <el-input
                id="reg-email"
                v-model="form.email"
                placeholder="example@edu.cn"
                size="large"
                @focus="textFocused = true"
                @blur="textFocused = false"
              />
            </div>

            <div class="f-group">
              <label for="reg-password">密码（至少 8 位，需含字母与数字）*</label>
              <el-input
                id="reg-password"
                v-model="form.password"
                :type="showPassword ? 'text' : 'password'"
                placeholder="请设置密码"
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
              input-id="reg-captcha"
              @focus="textFocused = true"
              @blur="textFocused = false"
            />

            <div class="agree-row" :class="{ shake: agreeShake }">
              <el-checkbox v-model="agreed" class="agree-checkbox">
                <span class="agree-text">我已阅读并同意</span>
              </el-checkbox>
              <button type="button" class="agree-link" @click="openLegal('terms')">《服务条款》</button>
              <span class="agree-text">和</span>
              <button type="button" class="agree-link" @click="openLegal('privacy')">《隐私权政策》</button>
            </div>

            <el-button
              type="primary"
              class="submit-btn"
              :loading="loading"
              native-type="submit"
              @mouseenter="submitHovered = true"
              @mouseleave="submitHovered = false"
              @focus="submitHovered = true"
              @blur="submitHovered = false"
            >
              完成注册 →
            </el-button>
          </form>
        </section>
      </div>

      <div class="auth-foot">
        <span>简体中文 · JobInsight 2026</span>
        <div class="auth-foot-links">
          <button type="button" class="foot-link" @click="openLegal('about')">关于平台</button>
          <button type="button" class="foot-link" @click="openLegal('privacy')">隐私权政策</button>
          <button type="button" class="foot-link" @click="openLegal('terms')">服务条款</button>
        </div>
      </div>
    </div>

    <LegalInfoModal v-model="legalOpen" :initial-tab="legalTab" />
  </div>
</template>

<style scoped>
.auth-page {
  height: calc(100vh - 64px);
  overflow: hidden;
  background:
    radial-gradient(60% 50% at 15% 15%, rgba(201, 100, 66, 0.05) 0%, transparent 65%),
    var(--ji-bg);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 50px 24px 14px;
}

.auth-shell {
  width: 100%;
  max-width: 1040px;
}

.auth-card {
  position: relative;
  display: grid;
  grid-template-columns: 0.88fr 1.12fr;
  border-radius: 14px;
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.11);
  box-shadow: 0 24px 60px -28px rgba(20, 20, 19, 0.16);
}

.auth-aside {
  position: relative;
  padding: 32px 34px 28px;
  border-radius: 13px 0 0 13px;
  background:
    radial-gradient(circle at 85% 12%, rgba(201, 100, 66, 0.22) 0%, transparent 48%),
    #141413;
  color: #faf9f5;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 20px;
  overflow: hidden;
}

.aside-brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 18px;
}
.aside-brand-text {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.1em;
  color: #c7c5bd;
}

.aside-title {
  margin: 0 0 12px;
  font-family: var(--ji-font-serif);
  font-size: 32px;
  line-height: 1.15;
  font-weight: 500;
  letter-spacing: -0.025em;
  color: #faf9f5;
}
.aside-title span {
  color: #e69d7a;
}

.aside-desc {
  margin: 0 0 20px;
  font-size: 13.5px;
  line-height: 1.7;
  color: #a8a69e;
}

.aside-pillars {
  display: flex;
  flex-direction: column;
  border-top: 1px solid rgba(250, 249, 245, 0.1);
}
.pillar-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 9px 0;
  border-bottom: 1px solid rgba(250, 249, 245, 0.08);
  font-size: 12.5px;
  color: #d6d4cd;
}
.pillar-idx {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  color: #c96442;
  font-weight: 600;
}

.aside-note {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  letter-spacing: 0.12em;
  color: #706e67;
}

.auth-main {
  padding: 28px 40px 26px;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.main-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.main-kicker {
  display: block;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.14em;
  color: var(--ji-accent);
  margin-bottom: 3px;
}
.main-title {
  margin: 0;
  font-family: var(--ji-font-serif);
  font-size: 25px;
  font-weight: 500;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.switch-link {
  font-size: 13px;
  font-weight: 600;
  color: var(--ji-text-secondary);
  transition: color 0.14s ease;
}
.switch-link:hover {
  color: var(--ji-accent);
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 11px;
}
.f-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}
.f-group label {
  display: block;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  margin-bottom: 4px;
}
:deep(.f-group .el-input__wrapper) {
  height: 38px;
  border-radius: 8px !important;
  box-shadow: 0 0 0 1px rgba(20, 20, 19, 0.16) inset;
}
:deep(.f-group .el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1.5px #141413 inset !important;
}

.pwd-eye-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 16px;
  cursor: pointer;
  transition: color 0.15s ease, background-color 0.15s ease;
}
.pwd-eye-btn:hover {
  color: var(--ji-ink);
  background: var(--ji-surface-soft);
}

.agree-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  line-height: 1.45;
  margin-top: 2px;
}
.agree-row.shake {
  animation: jiAgreeShake 0.36s ease;
}
.agree-checkbox {
  height: auto;
  margin-right: 0;
}
:deep(.agree-checkbox .el-checkbox__label) {
  padding-left: 7px;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}
.agree-text {
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}
.agree-link {
  padding: 0 2px;
  border: 0;
  background: transparent;
  color: var(--ji-accent);
  font-size: 12.5px;
  font-weight: 600;
  font-family: inherit;
  cursor: pointer;
}
.agree-link:hover {
  text-decoration: underline;
}

.submit-btn {
  width: 100%;
  height: 40px;
  margin-top: 2px;
  border-radius: 8px;
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
  font-size: 14.5px;
  font-weight: 600;
}
.submit-btn:hover {
  background: #c96442;
  border-color: #c96442;
}

.auth-foot {
  margin-top: 10px;
  padding: 0 6px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
  flex-wrap: wrap;
  gap: 10px;
}
.auth-foot-links {
  display: flex;
  gap: 18px;
}
.foot-link {
  padding: 2px 4px;
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 12.5px;
  font-family: inherit;
  cursor: pointer;
  transition: color 0.14s ease;
}
.foot-link:hover {
  color: var(--ji-ink);
}

@keyframes jiAgreeShake {
  0%, 100% { transform: translateX(0); }
  22% { transform: translateX(-5px); }
  44% { transform: translateX(5px); }
  66% { transform: translateX(-3px); }
  88% { transform: translateX(3px); }
}

@media (max-width: 820px) {
  .auth-page {
    height: auto;
    min-height: calc(100vh - 64px);
    overflow-y: auto;
    padding: 84px 16px 28px;
  }
  .auth-card {
    grid-template-columns: 1fr;
  }
  .auth-aside {
    border-radius: 13px 13px 0 0;
    padding: 28px 24px;
    gap: 18px;
  }
  .aside-pillars,
  .aside-note {
    display: none;
  }
  .auth-main {
    padding: 28px 24px 26px;
  }
  .f-row {
    grid-template-columns: 1fr;
  }
}
</style>
