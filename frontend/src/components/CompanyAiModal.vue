<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowDown, ArrowRight, Check, CopyDocument, Cpu, MagicStick, TopRight, VideoPause } from '@element-plus/icons-vue'
import { streamSsePost } from '@/api/ai'
import { useAuthStore } from '@/stores/auth'
import { getAiqichaUrl, getMonogramStyle, getQichachaUrl, getTianyanchaUrl, renderRichMarkdown } from '@/utils/company'
import type { AiAgentTrace, JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'

export interface CompanyLookupTarget {
  name: string
  industry?: string
  companyType?: string
  city?: string
  scale?: string
  activeJobCount?: number
}

const props = defineProps<{
  modelValue: boolean
  company: CompanyLookupTarget | null
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
}>()

const router = useRouter()
const authStore = useAuthStore()

const open = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v)
})

const loading = ref(false)
const content = ref('')
const thinking = ref('')
const thinkingOpen = ref(false)
const trace = ref<AiAgentTrace | null>(null)
const traceOpen = ref(false)
const refs = ref<JobVO[]>([])
const activePreset = ref('overview')
let abortCtrl: AbortController | null = null

const presets = [
  { key: 'overview', label: '综合背景', suffix: '请简要分析这家企业的主营业务、行业地位、企业性质特点及校招口碑，并以表格总结核心看点与风险提示。' },
  { key: 'salary', label: '薪酬与福利', suffix: '结合平台真实岗位数据，分析该企业的薪资水平、福利亮点与培养机制，与同类单位横向对比。' },
  { key: 'interview', label: '笔面试重点', suffix: '如果是应届生投递该企业校招，通常需要准备哪些笔试/面试重点？给出 3 条实用建议。' },
  { key: 'major', label: '适合专业', suffix: '结合该公司在招岗位，分析哪些专业和技能栈最有优势，并推荐优先投递的岗位方向。' }
]

const renderedHtml = computed(() => renderRichMarkdown(content.value))

function stopStream() {
  abortCtrl?.abort()
  abortCtrl = null
  loading.value = false
}

async function runQuery(presetKey = 'overview') {
  const c = props.company
  if (!c?.name) return
  if (!authStore.isAuthenticated) {
    open.value = false
    ElMessage.info('请先登录后使用 AI 查企业')
    router.push({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
    return
  }

  stopStream()
  activePreset.value = presetKey
  content.value = ''
  thinking.value = ''
  thinkingOpen.value = true
  trace.value = null
  traceOpen.value = false
  refs.value = []
  loading.value = true

  const preset = presets.find((p) => p.key === presetKey) || presets[0]
  const metaParts = [
    c.industry && `行业：${c.industry}`,
    c.companyType && `性质：${c.companyType}`,
    c.city && `城市：${c.city}`,
    c.scale && `规模：${c.scale}`,
    c.activeJobCount != null && `在招岗位数：${c.activeJobCount}`
  ].filter(Boolean)

  const prompt = `请查询并分析用人单位「${c.name}」（${metaParts.join('，') || '校招单位'}）。${preset.suffix}`

  abortCtrl = new AbortController()
  let collapsed = false
  try {
    await streamSsePost(
      '/ai/qa/stream',
      {
        question: prompt,
        agentCode: 'COMPANY_COMPARE'
      },
      (chunk) => {
        if (!collapsed && thinking.value) {
          thinkingOpen.value = false
          collapsed = true
        }
        content.value += chunk
      },
      (list) => {
        refs.value = list
      },
      () => {
        loading.value = false
      },
      (t) => {
        trace.value = t
      },
      {
        signal: abortCtrl.signal,
        onThinking: (text) => {
          thinking.value += text
        }
      }
    )
  } catch (err: any) {
    if (err?.name !== 'AbortError') {
      content.value = content.value || err?.message || 'AI 查询服务暂不可用，请检查后端模型配置或直接点击上方企查查 / 天眼查核验。'
    }
  } finally {
    loading.value = false
    abortCtrl = null
  }
}

function copyResult() {
  if (!content.value) return
  navigator.clipboard?.writeText(content.value)
  ElMessage.success('已复制企业分析报告')
}

function jumpToFullAi() {
  const name = props.company?.name
  if (!name) return
  stopStream()
  open.value = false
  router.push({
    path: '/ai',
    query: {
      prompt: `请深入分析校招企业「${name}」的发展前景、岗位薪资水平与面试准备策略。`,
      autoSend: '1'
    }
  })
}

watch(
  () => [props.modelValue, props.company?.name] as const,
  ([isOpen, name]) => {
    if (isOpen && name) {
      runQuery('overview')
    } else if (!isOpen) {
      stopStream()
    }
  }
)
</script>

<template>
  <el-dialog
    v-model="open"
    width="820px"
    class="company-ai-dialog"
    destroy-on-close
    @close="stopStream"
  >
    <template #header>
      <div v-if="company" class="cam-head">
        <span class="cam-mono" :style="getMonogramStyle(company.name)">{{ company.name.slice(0, 1) }}</span>
        <div class="cam-head-copy">
          <h3>{{ company.name }}</h3>
          <p>
            {{ company.industry || '综合行业' }}
            <template v-if="company.companyType"> · {{ company.companyType }}</template>
            <template v-if="company.city"> · {{ company.city }}</template>
            <template v-if="company.scale"> · {{ company.scale }}</template>
          </p>
        </div>
        <div class="cam-ext-links">
          <a :href="getQichachaUrl(company.name)" target="_blank" rel="noopener noreferrer" class="cam-ext primary">
            企查查 <el-icon><TopRight /></el-icon>
          </a>
          <a :href="getTianyanchaUrl(company.name)" target="_blank" rel="noopener noreferrer" class="cam-ext">
            天眼查
          </a>
          <a :href="getAiqichaUrl(company.name)" target="_blank" rel="noopener noreferrer" class="cam-ext">
            爱企查
          </a>
        </div>
      </div>
    </template>

    <div class="cam-presets">
      <button
        v-for="p in presets"
        :key="p.key"
        type="button"
        class="cam-preset-btn"
        :class="{ active: activePreset === p.key }"
        :disabled="loading && activePreset === p.key"
        @click="runQuery(p.key)"
      >
        <el-icon v-if="p.key === 'overview'"><MagicStick /></el-icon>
        <span>{{ p.label }}</span>
      </button>
    </div>

    <div class="cam-body">
      <div v-if="trace" class="cam-trace">
        <button type="button" class="cam-sub-toggle" @click="traceOpen = !traceOpen">
          <el-icon><ArrowDown v-if="traceOpen" /><ArrowRight v-else /></el-icon>
          <el-icon style="color: #f4b084"><Cpu /></el-icon>
          <span>已调用 {{ trace.toolSteps?.length || trace.steps.length }} 项工具 · {{ trace.modelName }}</span>
        </button>
        <div v-if="traceOpen" class="cam-trace-body">
          <div v-for="(ts, i) in trace.toolSteps || []" :key="i" class="cam-ts-row">
            <span class="cts-l"><el-icon><Check /></el-icon> {{ ts.label }}</span>
            <span class="cts-d">{{ ts.detail }}</span>
            <span class="cts-m">命中 {{ ts.count }} · {{ ts.latencyMs }}ms</span>
          </div>
        </div>
      </div>

      <div v-if="thinking" class="cam-thinking">
        <button type="button" class="cam-sub-toggle warn" @click="thinkingOpen = !thinkingOpen">
          <el-icon><ArrowDown v-if="thinkingOpen" /><ArrowRight v-else /></el-icon>
          <span>深度思考过程（{{ thinking.length }} 字）</span>
        </button>
        <div v-if="thinkingOpen" class="cam-think-body">{{ thinking }}</div>
      </div>

      <div v-if="content" class="cam-prose" v-html="renderedHtml" />
      <div v-else-if="loading" class="cam-loading">
        <i /><i /><i />
        <span>正在检索「{{ company?.name }}」真实岗位并生成 AI 分析…</span>
      </div>

      <div v-if="refs.length" class="cam-refs">
        <div class="cam-refs-title">关联真实在招岗位（{{ refs.length }}）</div>
        <div class="cam-refs-grid">
          <button
            v-for="r in refs.slice(0, 4)"
            :key="r.id"
            type="button"
            class="cam-ref-item"
            @click="open = false; router.push(`/jobs/${r.id}`)"
          >
            <strong>{{ r.title }}</strong>
            <span>{{ r.city || '全国' }} · {{ r.salaryRaw || '面议' }}</span>
          </button>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="cam-foot">
        <span class="cam-disclaimer">注：工商实况请以企查查/天眼查官网为准；AI 分析结合平台核验数据生成。</span>
        <div class="cam-foot-btns">
          <button v-if="loading" type="button" class="cam-btn danger" @click="stopStream">
            <el-icon><VideoPause /></el-icon> 停止
          </button>
          <button v-if="content" type="button" class="cam-btn" @click="copyResult">
            <el-icon><CopyDocument /></el-icon> 复制
          </button>
          <button type="button" class="cam-btn primary" @click="jumpToFullAi">
            去 AI 助手深聊 ↗
          </button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.cam-head { display: flex; align-items: center; gap: 14px; flex-wrap: wrap; padding-right: 24px; }
.cam-mono {
  width: 44px; height: 44px; border-radius: 8px; border: 1px solid transparent;
  font-size: 17px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0;
}
.cam-head-copy { flex: 1; min-width: 180px; }
.cam-head-copy h3 { margin: 0 0 3px; font-family: var(--ji-font-serif); font-size: 20px; font-weight: 600; color: var(--ji-ink); }
.cam-head-copy p { margin: 0; font-size: 13px; color: var(--ji-text-secondary); }
.cam-ext-links { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; }
.cam-ext {
  display: inline-flex; align-items: center; gap: 4px; padding: 5px 11px; border-radius: 5px;
  border: 1px solid var(--ji-border-strong); background: var(--ji-bg); color: var(--ji-text-secondary); font-size: 12.5px; font-weight: 600;
}
.cam-ext:hover { border-color: var(--ji-ink); color: var(--ji-ink); }
.cam-ext.primary { background: var(--ji-ink); border-color: var(--ji-ink); color: #faf9f5; }
.cam-ext.primary:hover { background: var(--ji-accent); border-color: var(--ji-accent); }

/* 通栏细线下划线预设切换（去胶囊） */
.cam-presets { display: flex; flex-wrap: wrap; gap: 20px; border-bottom: 1px solid var(--ji-border); margin-bottom: 18px; }
.cam-preset-btn {
  position: relative;
  display: inline-flex; align-items: center; gap: 5px; padding: 8px 2px 11px; border: 0;
  background: transparent; color: var(--ji-text-secondary); font-size: 13.5px; font-weight: 500; cursor: pointer;
}
.cam-preset-btn:hover { color: var(--ji-ink); }
.cam-preset-btn.active { color: var(--ji-ink); font-weight: 600; }
.cam-preset-btn.active::after {
  content: ''; position: absolute; left: 0; right: 0; bottom: -1px; height: 2px; background: var(--ji-ink);
}

.cam-body { max-height: 64vh; overflow-y: auto; display: flex; flex-direction: column; gap: 14px; padding-right: 4px; }
/* 高对比暗黑终端检索轨迹 */
.cam-trace { border: 1px solid #141413; border-radius: 8px; overflow: hidden; background: #141413; color: #faf9f5; }
.cam-thinking { border: 1px solid var(--ji-border); border-radius: 8px; overflow: hidden; background: #ffffff; }
.cam-sub-toggle {
  width: 100%; padding: 9px 14px; border: 0; background: #1e1d1b; color: #faf9f5;
  font-family: var(--ji-font-mono); font-size: 12.5px; font-weight: 500; display: flex; align-items: center; gap: 7px; cursor: pointer;
}
.cam-sub-toggle.warn { background: var(--ji-accent-soft); color: var(--ji-accent-dark); font-family: var(--ji-font-sans); }
.cam-trace-body { padding: 10px 14px; display: flex; flex-direction: column; gap: 7px; }
.cam-ts-row { display: flex; justify-content: space-between; gap: 10px; flex-wrap: wrap; font-size: 12.5px; }
.cts-l { display: inline-flex; align-items: center; gap: 5px; color: #f4b084; font-weight: 600; }
.cts-d { flex: 1; color: #c8c6be; }
.cts-m { color: #f4b084; font-family: var(--ji-font-mono); font-size: 12px; }
.cam-think-body { padding: 12px 14px; font-size: 13px; line-height: 1.65; color: var(--ji-text-secondary); white-space: pre-wrap; max-height: 180px; overflow-y: auto; }

.cam-prose { font-size: 14.5px; line-height: 1.8; color: var(--ji-ink); }
.cam-prose :deep(.md-h) { margin: 14px 0 6px; font-size: 16px; font-weight: 600; }
.cam-prose :deep(.md-p) { margin: 6px 0; }
.cam-prose :deep(.md-ul), .cam-prose :deep(.md-ol) { margin: 6px 0; padding-left: 20px; }
.cam-prose :deep(li) { margin: 4px 0; }
.cam-prose :deep(code) { padding: 2px 6px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-accent-dark); font-family: var(--ji-font-mono); font-size: 12.5px; }
.cam-prose :deep(.md-table-wrap) { margin: 10px 0; overflow-x: auto; border: 1px solid var(--ji-border); border-radius: 8px; }
.cam-prose :deep(.md-table) { width: 100%; border-collapse: collapse; font-size: 13.5px; }
.cam-prose :deep(.md-table th), .cam-prose :deep(.md-table td) { padding: 10px 14px; border-bottom: 1px solid var(--ji-border); text-align: left; }
.cam-prose :deep(.md-table th) { background: var(--ji-bg); font-weight: 600; }

.cam-loading { display: inline-flex; align-items: center; gap: 7px; padding: 28px 0; font-size: 14px; color: var(--ji-text-tertiary); }
.cam-loading i { width: 6px; height: 6px; border-radius: 50%; background: var(--ji-accent); animation: camPulse 1.2s ease-in-out infinite; }
.cam-loading i:nth-child(2) { animation-delay: 0.2s; }
.cam-loading i:nth-child(3) { animation-delay: 0.4s; }
@keyframes camPulse { 0%, 80%, 100% { opacity: 0.25; } 40% { opacity: 1; } }

.cam-refs { padding-top: 14px; border-top: 1px solid var(--ji-border); }
.cam-refs-title { font-size: 12.5px; font-weight: 600; color: var(--ji-text-tertiary); margin-bottom: 8px; }
.cam-refs-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.cam-ref-item {
  padding: 10px 13px; border-radius: 6px; border: 1px solid var(--ji-border); background: var(--ji-bg);
  text-align: left; cursor: pointer; display: flex; flex-direction: column; gap: 3px;
}
.cam-ref-item:hover { border-color: var(--ji-accent); background: #fff; }
.cam-ref-item strong { font-size: 13.5px; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cam-ref-item span { font-family: var(--ji-font-mono); font-size: 12px; color: var(--ji-accent); font-weight: 600; }

.cam-foot { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.cam-disclaimer { font-size: 12px; color: var(--ji-text-tertiary); }
.cam-foot-btns { display: flex; align-items: center; gap: 8px; }
.cam-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 34px; padding: 0 14px; border-radius: 6px;
  border: 1px solid var(--ji-border-strong); background: var(--ji-bg); color: var(--ji-ink); font-size: 13px; font-weight: 500; cursor: pointer;
}
.cam-btn.danger { color: #b91c1c; border-color: rgba(185,28,28,0.28); background: #fef2f2; }
.cam-btn.primary { background: var(--ji-ink); border-color: var(--ji-ink); color: #faf9f5; }
.cam-btn.primary:hover { background: var(--ji-accent); border-color: var(--ji-accent); }

@media (max-width: 640px) {
  .cam-refs-grid { grid-template-columns: 1fr; }
}
</style>
