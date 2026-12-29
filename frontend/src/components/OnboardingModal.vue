<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { updatePreferenceApi, updateProfileApi } from '@/api/auth'
import { saveWorkspaceDocApi } from '@/api/content'
import { createSubscriptionApi } from '@/api/track'
import StepIndicator from '@/components/ui/StepIndicator.vue'
import SpringTagInput from '@/components/ui/SpringTagInput.vue'

const onboardingSteps = [{ label: '意向城市与方向' }, { label: '学历与技能' }, { label: '完成定制' }]

defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'completed'): void
}>()

const step = ref<1 | 2 | 3>(1)
const saving = ref(false)

const cityOptions = ['北京', '上海', '深圳', '杭州', '广州', '成都', '南京', '武汉', '西安', '苏州']
const directionOptions = ['后端开发', '前端开发', '算法/AI', '数据分析', '测试开发', '产品经理', '嵌入式/硬件', '央国企科技岗']
const skillOptions = ['Java', 'Python', 'Vue/React', 'Go', 'C++', 'SQL', 'Linux', 'Docker', 'LLM/RAG', '机器学习']

const form = reactive({
  targetCities: ['北京', '上海'] as string[],
  targetDirection: '后端开发',
  education: '本科',
  graduationYear: 2027,
  skills: ['Java', 'SQL'] as string[],
  enableSub: true
})

function toggleItem(arr: string[], item: string, max = 5) {
  const idx = arr.indexOf(item)
  if (idx >= 0) {
    arr.splice(idx, 1)
  } else if (arr.length < max) {
    arr.push(item)
  } else {
    ElMessage.info(`最多选择 ${max} 项`)
  }
}

async function markDone(skipped = false) {
  const payload = JSON.stringify({ completed: true, skipped, completedAt: new Date().toISOString() })
  localStorage.setItem('ji_onboarding_done', '1')
  saveWorkspaceDocApi('ONBOARDING', payload).catch(() => {})
  emit('update:modelValue', false)
  if (!skipped) emit('completed')
}

async function finishOnboarding() {
  saving.value = true
  try {
    await Promise.all([
      updateProfileApi({
        education: form.education,
        graduationYear: form.graduationYear,
        skills: form.skills.join(',')
      }).catch(() => {}),
      updatePreferenceApi({
        targetCities: form.targetCities.join(','),
        targetCategories: form.targetDirection
      }).catch(() => {})
    ])
    if (form.enableSub && form.targetDirection) {
      await createSubscriptionApi({
        ruleName: `${form.targetDirection} · 智能校招订阅`,
        keywords: form.targetDirection,
        targetCities: form.targetCities.join(','),
        notifyChannel: 'SITE',
        enabled: 1
      }).catch(() => {})
    }
    ElMessage.success('已为你定制求职画像与首页推荐')
    await markDone(false)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    width="540px"
    :show-close="true"
    :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <template #header>
      <div class="ob-head">
        <span class="ob-kicker">QUICK SETUP · {{ step }} / 3</span>
        <h3>30 秒定制你的校招工作台</h3>
      </div>
    </template>

    <StepIndicator :steps="onboardingSteps" :current="step" class="ob-steps" />

    <div v-if="step === 1" class="ob-step">
      <p class="ob-desc">选择你最关注的意向城市（最多 4 个）与求职方向，我们将优先为你推送相关岗位。</p>
      <div class="ob-label">意向城市</div>
      <div class="ob-chips">
        <button
          v-for="c in cityOptions"
          :key="c"
          type="button"
          class="ob-chip"
          :class="{ active: form.targetCities.includes(c) }"
          @click="toggleItem(form.targetCities, c, 4)"
        >
          {{ c }}
        </button>
      </div>
      <div class="ob-label">主攻岗位方向</div>
      <div class="ob-chips">
        <button
          v-for="d in directionOptions"
          :key="d"
          type="button"
          class="ob-chip"
          :class="{ active: form.targetDirection === d }"
          @click="form.targetDirection = d"
        >
          {{ d }}
        </button>
      </div>
    </div>

    <div v-else-if="step === 2" class="ob-step">
      <p class="ob-desc">补充学历届别与核心技能，AI 简历诊断与岗位匹配将立即变得更精准。</p>
      <div class="ob-row">
        <div class="ob-col">
          <div class="ob-label">学历层次</div>
          <el-select v-model="form.education" style="width: 100%">
            <el-option label="本科" value="本科" />
            <el-option label="硕士" value="硕士" />
            <el-option label="博士" value="博士" />
            <el-option label="大专" value="大专" />
          </el-select>
        </div>
        <div class="ob-col">
          <div class="ob-label">毕业年份</div>
          <el-select v-model="form.graduationYear" style="width: 100%">
            <el-option label="2026 届" :value="2026" />
            <el-option label="2027 届" :value="2027" />
            <el-option label="2028 届" :value="2028" />
          </el-select>
        </div>
      </div>
      <div class="ob-label">核心技能标签（可点选或自定义添加，最多 8 个）</div>
      <div class="ob-chips">
        <button
          v-for="s in skillOptions"
          :key="s"
          type="button"
          class="ob-chip"
          :class="{ active: form.skills.includes(s) }"
          @click="toggleItem(form.skills, s, 8)"
        >
          {{ s }}
        </button>
      </div>
      <SpringTagInput
        v-model="form.skills"
        placeholder="输入自定义技能后回车"
        add-label="自定义技能"
        :max="8"
      />
    </div>

    <div v-else class="ob-step">
      <p class="ob-desc">最后一步：是否自动为你创建一条「{{ form.targetDirection }}」校招上新订阅规则？</p>
      <div class="ob-summary-card">
        <div><strong>意向城市：</strong>{{ form.targetCities.join(' / ') || '全国' }}</div>
        <div><strong>求职方向：</strong>{{ form.targetDirection }}</div>
        <div><strong>学历届别：</strong>{{ form.graduationYear }} 届 · {{ form.education }}</div>
        <div><strong>核心技能：</strong>{{ form.skills.join('、') || '暂未填写' }}</div>
      </div>
      <el-checkbox v-model="form.enableSub">
        同时开启「{{ form.targetDirection }}」站内上新与截止预警订阅
      </el-checkbox>
    </div>

    <template #footer>
      <div class="ob-footer">
        <button type="button" class="ob-skip" @click="markDone(true)">先跳过，以后在个人中心填</button>
        <div class="ob-btns">
          <el-button v-if="step > 1" @click="step = (step - 1) as 1 | 2">上一步</el-button>
          <el-button v-if="step < 3" type="primary" @click="step = (step + 1) as 2 | 3">下一步</el-button>
          <el-button v-else type="primary" :loading="saving" @click="finishOnboarding">完成并进入工作台</el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.ob-steps {
  margin-bottom: 16px;
}
.ob-head h3 {
  margin: 4px 0 0;
  font-size: 18px;
  color: #141413;
}
.ob-kicker {
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  color: #c96442;
}
.ob-step {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.ob-desc {
  margin: 0;
  font-size: 13px;
  color: #5e5d59;
  line-height: 1.6;
}
.ob-label {
  font-size: 13px;
  font-weight: 600;
  color: #141413;
  margin-top: 4px;
}
.ob-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.ob-chip {
  padding: 6px 12px;
  border-radius: 6px;
  border: 1px solid rgba(20, 20, 19, 0.14);
  background: #faf9f5;
  color: #141413;
  font-size: 13px;
  cursor: pointer;
  transition: all 0.15s ease;
}
.ob-chip.active {
  background: #141413;
  color: #ffffff;
  border-color: #141413;
}
.ob-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}
.ob-col {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.ob-summary-card {
  padding: 14px 16px;
  background: #faf9f5;
  border: 1px solid rgba(20, 20, 19, 0.1);
  border-radius: 8px;
  font-size: 13px;
  color: #3d3c38;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.ob-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  width: 100%;
}
.ob-skip {
  background: none;
  border: none;
  color: #7c7a74;
  font-size: 12.5px;
  cursor: pointer;
  padding: 0;
}
.ob-skip:hover {
  color: #141413;
  text-decoration: underline;
}
.ob-btns {
  display: flex;
  gap: 8px;
}
</style>
