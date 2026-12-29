<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmPasswordResetApi, sendPasswordResetCodeApi } from '@/api/auth'
import CaptchaField from '@/components/CaptchaField.vue'
import OtpCodeInput from '@/components/ui/OtpCodeInput.vue'
import StepIndicator from '@/components/ui/StepIndicator.vue'

const resetSteps = [{ label: '验证账号' }, { label: '重置密码' }]

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const step = ref<1 | 2>(1)
const sending = ref(false)
const confirming = ref(false)
const maskedEmail = ref('')
const devHintCode = ref('')
const captchaRef = ref<InstanceType<typeof CaptchaField> | null>(null)

const form = reactive({
  account: '',
  captchaId: '',
  captchaCode: '',
  code: '',
  newPassword: '',
  confirmPassword: ''
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      step.value = 1
      maskedEmail.value = ''
      devHintCode.value = ''
      form.captchaCode = ''
      form.code = ''
      form.newPassword = ''
      form.confirmPassword = ''
    }
  }
)

function close() {
  emit('update:modelValue', false)
}

async function handleSendCode() {
  if (!form.account.trim()) {
    ElMessage.warning('请输入用户名或已绑定的邮箱')
    return
  }
  if (!form.captchaCode.trim() || !form.captchaId) {
    ElMessage.warning('请输入图形验证码')
    return
  }
  sending.value = true
  try {
    const res = await sendPasswordResetCodeApi({
      account: form.account.trim(),
      captchaId: form.captchaId,
      captchaCode: form.captchaCode.trim()
    })
    maskedEmail.value = res.maskedEmail
    devHintCode.value = res.devHintCode || ''
    step.value = 2
    ElMessage.success(res.mailSent ? `验证码已发送至 ${res.maskedEmail}` : '已生成重置验证码（开发模式）')
  } catch {
    captchaRef.value?.refresh(true)
  } finally {
    sending.value = false
  }
}

async function handleConfirm() {
  if (!form.code.trim()) {
    ElMessage.warning('请输入 6 位邮箱验证码')
    return
  }
  if (form.newPassword.length < 6) {
    ElMessage.warning('新密码长度至少为 6 位')
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  confirming.value = true
  try {
    await confirmPasswordResetApi({
      account: form.account.trim(),
      code: form.code.trim(),
      newPassword: form.newPassword
    })
    ElMessage.success('密码重置成功，请使用新密码登录')
    close()
  } finally {
    confirming.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="找回账号密码"
    width="440px"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <StepIndicator :steps="resetSteps" :current="step" class="fp-steps" />
    <div v-if="step === 1" class="fp-body">
      <p class="fp-tip">输入您的用户名或已绑定邮箱，系统将向绑定邮箱发送 6 位一次性重置验证码。</p>
      <div class="fp-field">
        <label>用户名 / 绑定邮箱</label>
        <el-input v-model="form.account" placeholder="例如 student 或 xxx@example.com" size="large" />
      </div>
      <div class="fp-field">
        <label>图形验证码</label>
        <CaptchaField
          ref="captchaRef"
          v-model="form.captchaCode"
          v-model:captcha-id="form.captchaId"
        />
      </div>
      <div class="fp-actions">
        <el-button @click="close">取消</el-button>
        <el-button type="primary" :loading="sending" @click="handleSendCode">发送邮箱验证码</el-button>
      </div>
    </div>

    <div v-else class="fp-body">
      <p class="fp-tip">
        验证码已发送至 <strong>{{ maskedEmail }}</strong>（10 分钟内有效）。
      </p>
      <el-alert
        v-if="devHintCode"
        type="info"
        :closable="false"
        style="margin-bottom: 12px"
        :title="`开发模式未配置 SMTP，测试验证码：${devHintCode}`"
      />
      <div class="fp-field">
        <label>6 位邮箱验证码</label>
        <OtpCodeInput v-model="form.code" />
      </div>
      <div class="fp-field">
        <label>新密码（至少 6 位）</label>
        <el-input v-model="form.newPassword" type="password" show-password placeholder="请输入新密码" size="large" />
      </div>
      <div class="fp-field">
        <label>确认新密码</label>
        <el-input v-model="form.confirmPassword" type="password" show-password placeholder="请再次输入新密码" size="large" />
      </div>
      <div class="fp-actions">
        <el-button @click="step = 1">上一步</el-button>
        <el-button type="primary" :loading="confirming" @click="handleConfirm">确认重置密码</el-button>
      </div>
    </div>
  </el-dialog>
</template>

<style scoped>
.fp-steps {
  margin-bottom: 16px;
}
.fp-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.fp-tip {
  margin: 0;
  font-size: 13px;
  color: #5e5d59;
  line-height: 1.6;
}
.fp-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.fp-field label {
  font-size: 13px;
  font-weight: 600;
  color: #141413;
}
.fp-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 6px;
}
</style>
