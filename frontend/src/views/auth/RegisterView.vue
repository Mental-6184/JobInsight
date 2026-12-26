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
  <div class="g-auth-page">
    <div class="g-auth-wrapper">
      <div class="g-auth-card">
        <!-- 三只趴在边框偷看的互动小动物（三花猫 / 柴犬 / 长耳兔） -->
        <AuthMascot
          :typing="textFocused"
          :shy="passwordFocused"
          :peeking="showPassword"
          :excited="submitHovered"
          mode="register"
        />

        <div class="g-left-col">
          <div style="display:flex;align-items:center;gap:10px;">
            <BrandLogo :size="30" :show-badge="false" />
            <span style="font-size:13px;font-weight:600;color:#5e5d59;letter-spacing:0.04em;">JOBINSIGHT · 职析</span>
          </div>
          <h1 class="g-title">创建 JobInsight 账号</h1>
          <p class="g-subtitle">请输入您的基本信息，免费解锁全国校招岗位库、省市热力地图与 AI 简历匹配</p>
          <div class="g-benefit-list">
            <span>· 真实校招数据来源，清晰标注来源与核验日期</span>
            <span>· 个人收藏、订阅预警与全流程投递看板</span>
            <span>· 专职 AI Agent 智能匹配与薪资对比</span>
          </div>
        </div>

        <div class="g-right-col">
          <form class="g-form" @submit.prevent="handleRegister">
            <div class="g-field-row">
              <div class="g-field">
                <label>用户名 *</label>
                <el-input v-model="form.username" placeholder="如 zhangsan_2027" size="large" @focus="textFocused = true" @blur="textFocused = false" />
              </div>
              <div class="g-field">
                <label>昵称</label>
                <el-input v-model="form.nickname" placeholder="如 张三" size="large" @focus="textFocused = true" @blur="textFocused = false" />
              </div>
            </div>

            <div class="g-field">
              <label>邮箱（可选）</label>
              <el-input v-model="form.email" placeholder="example@edu.cn" size="large" @focus="textFocused = true" @blur="textFocused = false" />
            </div>

            <div class="g-field">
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

            <div class="g-agree-row" :class="{ shake: agreeShake }">
              <el-checkbox v-model="agreed" class="g-agree-checkbox">
                <span class="g-agree-text">我已阅读并同意</span>
              </el-checkbox>
              <button type="button" class="g-agree-link" @click="openLegal('terms')">《服务条款》</button>
              <span class="g-agree-text">和</span>
              <button type="button" class="g-agree-link" @click="openLegal('privacy')">《隐私权政策》</button>
            </div>

            <div class="g-actions">
              <router-link to="/login" class="g-text-link">已有账号，去登录</router-link>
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
                下一步 · 完成注册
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
  max-width: 940px;
}
.g-auth-card {
  position: relative;
  background: #fcfbf8;
  border-radius: 28px;
  border: 1px solid rgba(28, 25, 23, 0.08);
  padding: 48px 48px 44px;
  display: grid;
  grid-template-columns: 0.95fr 1.05fr;
  gap: 52px;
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
  font-size: 30px;
  font-weight: 500;
  letter-spacing: -0.02em;
  color: #1f1f1f;
}
.g-subtitle {
  margin: 0 0 24px;
  font-size: 14.5px;
  line-height: 1.65;
  color: #444746;
}
.g-benefit-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  font-size: 13px;
  color: #5f6368;
}
.g-form {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.g-field-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}
.g-field label {
  display: block;
  font-size: 13px;
  font-weight: 500;
  color: #444746;
  margin-bottom: 6px;
}
:deep(.g-field .el-input__wrapper) {
  height: 46px;
  border-radius: 10px !important;
  box-shadow: 0 0 0 1px rgba(20, 20, 19, 0.18) inset;
}
:deep(.g-field .el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1.5px #141413 inset !important;
}
.g-actions {
  margin-top: 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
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
  padding: 0 24px;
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
  .g-auth-card,
  .g-field-row {
    grid-template-columns: 1fr;
    padding: 36px 22px 28px;
    gap: 20px;
  }
}
</style>
