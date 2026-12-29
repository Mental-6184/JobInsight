<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { submitFeedbackApi } from '@/api/content'

const props = defineProps<{
  modelValue: boolean
  jobId?: number
  jobTitle?: string
  companyName?: string
}>()

const emit = defineEmits<{ (e: 'update:modelValue', v: boolean): void }>()

const submitting = ref(false)
const form = reactive({
  feedbackType: 'LINK_BROKEN' as 'LINK_BROKEN' | 'CLOSED' | 'SALARY_ERROR' | 'SUGGESTION',
  content: ''
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.feedbackType = props.jobId ? 'LINK_BROKEN' : 'SUGGESTION'
      form.content = ''
    }
  }
)

async function handleSubmit() {
  if (!form.content.trim()) {
    ElMessage.warning('请简要描述遇到的问题或建议')
    return
  }
  submitting.value = true
  try {
    await submitFeedbackApi({
      jobId: props.jobId,
      jobTitle: props.jobTitle,
      companyName: props.companyName,
      feedbackType: form.feedbackType,
      content: form.content.trim()
    })
    ElMessage.success('感谢反馈！运营核实后会第一时间同步更新并通知你')
    emit('update:modelValue', false)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="jobId ? '岗位纠错 / 失效上报' : '平台建议与问题反馈'"
    width="460px"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="fb-body">
      <div v-if="jobTitle" class="fb-target">
        <strong>关联岗位：</strong>{{ companyName }} · {{ jobTitle }}
      </div>
      <div class="fb-field">
        <label>反馈类型</label>
        <el-radio-group v-model="form.feedbackType" size="small">
          <el-radio-button value="LINK_BROKEN">网申链接失效</el-radio-button>
          <el-radio-button value="CLOSED">已停招/招满</el-radio-button>
          <el-radio-button value="SALARY_ERROR">薪资/信息有误</el-radio-button>
          <el-radio-button value="SUGGESTION">功能建议</el-radio-button>
        </el-radio-group>
      </div>
      <div class="fb-field">
        <label>详细说明</label>
        <el-input
          v-model="form.content"
          type="textarea"
          :rows="4"
          maxlength="400"
          show-word-limit
          placeholder="例如：点击网申链接提示岗位已下线 / 官网标注截止日期已更新为 1 月 15 日..."
        />
      </div>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="handleSubmit">提交反馈</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.fb-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.fb-target {
  padding: 10px 12px;
  background: #faf9f5;
  border: 1px solid rgba(20, 20, 19, 0.08);
  border-radius: 8px;
  font-size: 13px;
  color: #3d3c38;
}
.fb-field {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.fb-field label {
  font-size: 13px;
  font-weight: 600;
  color: #141413;
}
</style>
