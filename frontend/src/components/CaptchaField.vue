<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { getCaptchaApi } from '@/api/auth'

const props = withDefaults(
  defineProps<{
    modelValue: string
    captchaId: string
    inputId?: string
  }>(),
  {
    inputId: 'auth-captcha'
  }
)

const emit = defineEmits<{
  'update:modelValue': [value: string]
  'update:captchaId': [value: string]
  focus: []
  blur: []
}>()

const imageDataUrl = ref('')
const loading = ref(false)
const loadError = ref(false)

async function refresh(clearInput = false) {
  if (loading.value) return
  loading.value = true
  loadError.value = false
  if (clearInput) {
    emit('update:modelValue', '')
  }
  try {
    const res = await getCaptchaApi()
    emit('update:captchaId', res.captchaId)
    imageDataUrl.value = res.imageDataUrl
  } catch {
    loadError.value = true
    imageDataUrl.value = ''
    emit('update:captchaId', '')
  } finally {
    loading.value = false
  }
}

function handleInput(val: string) {
  const cleaned = val.replace(/\s+/g, '').slice(0, 4)
  emit('update:modelValue', cleaned)
}

onMounted(() => {
  refresh(false)
})

defineExpose({
  refresh
})
</script>

<template>
  <div class="g-field captcha-field">
    <label :for="props.inputId">图形验证码</label>
    <div class="captcha-row">
      <el-input
        :id="props.inputId"
        :model-value="props.modelValue"
        placeholder="请输入右侧字符"
        size="large"
        maxlength="4"
        autocomplete="off"
        class="captcha-input"
        @update:model-value="handleInput"
        @focus="emit('focus')"
        @blur="emit('blur')"
      />

      <button
        type="button"
        class="captcha-img-btn"
        :disabled="loading"
        title="看不清？点击刷新验证码"
        aria-label="刷新图形验证码"
        @click="refresh(true)"
      >
        <img
          v-if="imageDataUrl && !loadError"
          :src="imageDataUrl"
          alt="图形验证码"
          class="captcha-img"
          draggable="false"
        />
        <span v-else-if="loading" class="captcha-placeholder">加载中...</span>
        <span v-else class="captcha-placeholder error">点击重试</span>

        <span v-if="imageDataUrl && !loadError" class="captcha-refresh-tip" aria-hidden="true">
          <el-icon><Refresh /></el-icon>
        </span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.captcha-field label {
  display: block;
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary, #575651);
  margin-bottom: 5px;
}
.captcha-row {
  display: grid;
  grid-template-columns: 1fr 122px;
  gap: 10px;
  align-items: center;
}
:deep(.captcha-input .el-input__wrapper) {
  height: 40px;
  border-radius: 8px !important;
}
:deep(.captcha-input .el-input__inner) {
  letter-spacing: 0.14em;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-weight: 600;
  text-transform: uppercase;
}
.captcha-img-btn {
  position: relative;
  width: 122px;
  height: 40px;
  padding: 0;
  border-radius: 8px;
  border: 1px solid rgba(20, 20, 19, 0.16);
  background: #f4f1ea;
  overflow: hidden;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}
.captcha-img-btn:hover {
  border-color: #0b57d0;
  box-shadow: 0 2px 8px rgba(11, 87, 208, 0.12);
}
.captcha-img-btn:disabled {
  cursor: wait;
  opacity: 0.72;
}
.captcha-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.captcha-placeholder {
  font-size: 12px;
  color: #5e5d59;
  font-weight: 500;
}
.captcha-placeholder.error {
  color: #c96442;
}
.captcha-refresh-tip {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(20, 20, 19, 0.42);
  color: #ffffff;
  font-size: 18px;
  opacity: 0;
  transition: opacity 0.16s ease;
}
.captcha-img-btn:hover .captcha-refresh-tip {
  opacity: 1;
}
</style>
