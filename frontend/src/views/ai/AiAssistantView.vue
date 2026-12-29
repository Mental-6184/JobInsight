<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Plus, Setting, Check, Top, Document, Delete, CopyDocument,
  RefreshRight, ArrowDown, ArrowRight, VideoPause, Cpu,
  ChatDotRound, DataAnalysis
} from '@element-plus/icons-vue'
import { getAiWorkspaceApi, streamSsePost } from '@/api/ai'
import { useAuthStore } from '@/stores/auth'
import { sanitizeHtml } from '@/utils/sanitize'
import BrandLogo from '@/components/BrandLogo.vue'
import type { AiAgentTrace, AiWorkspaceInfo, JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

interface ChatMsg {
  role: 'user' | 'assistant'
  content: string
  thinking?: string
  thinkingOpen?: boolean
  traceOpen?: boolean
  refs?: JobVO[]
  trace?: AiAgentTrace
}

type ChatMode = 'agent' | 'chat'

interface ChatThread {
  id: string
  title: string
  mode?: ChatMode
  agentCode: string
  updatedAt: number
  messages: ChatMsg[]
}

const STORAGE_KEY = computed(() => `ji_ai_threads_v2:${authStore.user?.userId || 'guest'}`)

const workspace = ref<AiWorkspaceInfo | null>(null)
const loadingWorkspace = ref(true)
const chatMode = ref<ChatMode>('agent')
const selectedAgentCode = ref('JOB_RAG')
const selectedModelId = ref<number | undefined>(undefined)

const threads = ref<ChatThread[]>([])
const activeThreadId = ref<string>('')
const messages = ref<ChatMsg[]>([])

const question = ref('')
const streaming = ref(false)
const chatScrollEl = ref<HTMLElement | null>(null)
let abortCtrl: AbortController | null = null

const greetingText = computed(() => {
  const h = new Date().getHours()
  if (h < 12) return '早上好'
  if (h < 18) return '下午好'
  return '晚上好'
})

const userDisplayName = computed(() => authStore.user?.nickname || authStore.user?.username || '同学')

const agentShortDesc: Record<string, string> = {
  JOB_RAG: '多条件检索 + JD/内推引用',
  RESUME_MATCH: '画像四维打分排序 + 改写',
  COMPANY_COMPARE: '实时 SQL 薪酬与性质对比',
  CAREER_PLANNER: '截止日历 + 看板联动规划'
}

const agentPrompts: Record<string, Array<{ title: string; desc: string; prompt: string }>> = {
  JOB_RAG: [
    { title: '北京 Java / 大模型', desc: '梳理城市、薪资与截止日期', prompt: '北京有哪些 Java 后端或大模型开发校招岗位？请列出城市、薪资和截止时间。' },
    { title: '15K+ 高薪算法岗', desc: '生成横向对比表格与要求', prompt: '15K 以上的算法或 AI 工程师岗位有哪些？帮我整理成表格。' },
    { title: '杭州 / 上海研发岗', desc: '精选在招方向并标注内推码', prompt: '杭州或上海有哪些在招研发或产品岗位？有内推码的话请标注。' }
  ],
  RESUME_MATCH: [
    { title: '按我的画像打分排序', desc: '四维契合度诊断与缺口清单', prompt: '请结合我的个人技能画像和意向城市，给我最契合的在招岗位打分并分析缺口。' },
    { title: 'Java 后端差距诊断', desc: '拆解核心技能与项目亮点', prompt: '我熟悉 Java 和 MySQL，投递秋招后端研发需要重点补充哪些能力与项目亮点？' },
    { title: '27届实习匹配推荐', desc: '筛选学历匹配度最高的实习', prompt: '帮我筛选适合我当前学历背景的实习岗位并给出投递优先级。' }
  ],
  COMPANY_COMPARE: [
    { title: '央国企 vs 互联网 vs 银行', desc: '真实统计对比岗位量与均薪', prompt: '请用真实统计数据表格对比央国企、银行与民营企业的岗位数量和平均薪资。' },
    { title: '北上杭深蓉横向对比', desc: '一线与新一线技术岗水位', prompt: '对比一下北京、上海、杭州、深圳、成都的技术岗位数量与平均薪资水位。' },
    { title: '事业单位与研究所', desc: '盘点编制类单位与门槛', prompt: '平台中有哪些研究所或事业单位在招？薪资和学历门槛如何？' }
  ],
  CAREER_PLANNER: [
    { title: '本周投递冲刺计划', desc: '联动看板与 DDL 生成节奏', prompt: '结合我的投递看板和近期即将截止的岗位，给我一份可执行的本周校招投递计划。' },
    { title: '即将截止岗位预警', desc: '按紧迫程度排序与准备建议', prompt: '列出近期最先截止的校招岗位，按紧迫程度给我排序和准备建议。' },
    { title: '最新校招公告梳理', desc: '提炼值得优先跟进的节点', prompt: '帮我梳理当前平台最新公告提醒和值得优先跟进的秋招节点。' }
  ]
}

const freeChatPrompts = [
  { title: '模拟后端面试八股', desc: '逐题提问 Java 并发与 MySQL', prompt: '请模拟一名大厂后端面试官，先问我 3 道高频的 Java 并发与 MySQL 索引面试题，并等我作答。' },
  { title: '1 分钟自我介绍润色', desc: '突出项目成果与工程思路', prompt: '帮我写一份适合秋招技术岗的 1 分钟自我介绍模板，突出项目成果与解决问题的思路。' },
  { title: '谈薪与 Offer 沟通', desc: '专业询问年包、年终与福利', prompt: '校招拿到多个 Offer 后，如何礼貌且专业地向 HR 询问薪资结构、年终奖和年假细节？' },
  { title: '手写算法题讲解', desc: '代码实现、复杂度与退化优化', prompt: '请用 Python 实现快速排序并解释平均/最坏时间复杂度，以及工程上如何避免退化。' }
]

const currentAgent = computed(() => {
  return workspace.value?.agents.find((a) => a.agentCode === selectedAgentCode.value) || workspace.value?.agents[0]
})

const currentPrompts = computed(() => {
  if (chatMode.value === 'chat') return freeChatPrompts
  return agentPrompts[selectedAgentCode.value] || agentPrompts.JOB_RAG
})

const currentModel = computed(() => workspace.value?.models.find((m) => m.id === selectedModelId.value))

function formatModelLabel(m: AiWorkspaceInfo['models'][number]): string {
  const shortName = m.name.replace(/\s*\([^)]*思考[^)]*\)\s*/g, '').replace(/\s*（[^）]*思考[^）]*）\s*/g, '').trim()
  if (!m.externalReady) return `${shortName} · 本地`
  return m.thinkingEnabled ? `${shortName} · 思考` : `${shortName} · 云端`
}

const dbLabels: Record<string, string> = {
  job: '岗位库',
  company: '企业库',
  job_skill: '技能图谱',
  user_profile: '个人画像',
  job_application: '投递看板',
  system_notice: '公告政策'
}

// ---------- 本地多会话持久化 ----------
function loadThreads() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY.value)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed)) {
        threads.value = parsed
      }
    }
  } catch {
    threads.value = []
  }
}

function persistThreads() {
  try {
    localStorage.setItem(STORAGE_KEY.value, JSON.stringify(threads.value.slice(0, 25)))
  } catch {
    // ignore storage quota errors
  }
}

function syncCurrentThread(titleHint?: string) {
  if (!messages.value.length) return
  if (!activeThreadId.value) {
    activeThreadId.value = `t-${Date.now()}`
  }
  const idx = threads.value.findIndex((t) => t.id === activeThreadId.value)
  const cleanTitle =
    (titleHint || threads.value[idx]?.title || messages.value[0]?.content || '新对话')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, 20)
  const snapshot: ChatThread = {
    id: activeThreadId.value,
    title: cleanTitle || '新对话',
    mode: chatMode.value,
    agentCode: selectedAgentCode.value,
    updatedAt: Date.now(),
    messages: messages.value.map((m) => ({ ...m }))
  }
  if (idx >= 0) {
    threads.value.splice(idx, 1)
  }
  threads.value.unshift(snapshot)
  persistThreads()
}

function openThread(t: ChatThread) {
  if (streaming.value) stopStreaming()
  activeThreadId.value = t.id
  chatMode.value = t.mode || 'agent'
  selectedAgentCode.value = t.agentCode || 'JOB_RAG'
  messages.value = t.messages.map((m) => ({ ...m, thinkingOpen: false, traceOpen: false }))
  scrollToBottom()
}

function switchMode(mode: ChatMode) {
  if (chatMode.value === mode) return
  if (streaming.value) stopStreaming()
  chatMode.value = mode
  // 切换模式时开启干净新会话，避免上下文语义混淆
  activeThreadId.value = ''
  messages.value = []
}

function deleteThread(id: string) {
  threads.value = threads.value.filter((t) => t.id !== id)
  if (activeThreadId.value === id) {
    resetConversation()
  }
  persistThreads()
}

// ---------- 增强 Markdown 渲染（支持表格 / 代码块 / 标题 / 有序无序列表） ----------
function escapeHtml(str: string): string {
  return str.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

function inlineMd(text: string): string {
  return text
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/`([^`]+)`/g, '<code>$1</code>')
}

function formatRichMarkdown(raw: string): string {
  if (!raw) return ''
  // 先抽出 fenced code block
  const codeBlocks: string[] = []
  let s = raw.replace(/```([\w-]*)\n([\s\S]*?)```/g, (_m, lang, code) => {
    const idx = codeBlocks.length
    codeBlocks.push(`<pre class="md-pre"><code data-lang="${escapeHtml(lang || '')}">${escapeHtml(code.trimEnd())}</code></pre>`)
    return `\n@@CODEBLOCK_${idx}@@\n`
  })

  const lines = escapeHtml(s).split(/\r?\n/)
  const out: string[] = []
  let i = 0
  while (i < lines.length) {
    const line = lines[i]
    const trimmed = line.trim()

    if (!trimmed) {
      i++
      continue
    }
    const cbMatch = trimmed.match(/^@@CODEBLOCK_(\d+)@@$/)
    if (cbMatch) {
      out.push(codeBlocks[Number(cbMatch[1])] || '')
      i++
      continue
    }
    // Markdown 表格
    if (trimmed.startsWith('|') && i + 1 < lines.length && /^\|?[\s:|-]+\|/.test(lines[i + 1].trim())) {
      const headers = trimmed.split('|').map((c) => c.trim()).filter((_, idx, arr) => !(idx === 0 && _ === '') && !(idx === arr.length - 1 && _ === ''))
      i += 2
      const rows: string[][] = []
      while (i < lines.length && lines[i].trim().startsWith('|')) {
        const cols = lines[i].trim().split('|').map((c) => c.trim()).filter((_, idx, arr) => !(idx === 0 && _ === '') && !(idx === arr.length - 1 && _ === ''))
        rows.push(cols)
        i++
      }
      const thead = `<thead><tr>${headers.map((h) => `<th>${inlineMd(h)}</th>`).join('')}</tr></thead>`
      const tbody = `<tbody>${rows.map((r) => `<tr>${r.map((c) => `<td>${inlineMd(c)}</td>`).join('')}</tr>`).join('')}</tbody>`
      out.push(`<div class="md-table-wrap"><table class="md-table">${thead}${tbody}</table></div>`)
      continue
    }
    // 标题
    const hMatch = trimmed.match(/^(#{1,4})\s+(.+)$/)
    if (hMatch) {
      const level = Math.min(4, Math.max(3, hMatch[1].length))
      out.push(`<h${level} class="md-h">${inlineMd(hMatch[2])}</h${level}>`)
      i++
      continue
    }
    // 无序列表
    if (/^[-*]\s+/.test(trimmed)) {
      const items: string[] = []
      while (i < lines.length && /^[-*]\s+/.test(lines[i].trim())) {
        items.push(`<li>${inlineMd(lines[i].trim().replace(/^[-*]\s+/, ''))}</li>`)
        i++
      }
      out.push(`<ul class="md-ul">${items.join('')}</ul>`)
      continue
    }
    // 有序列表
    if (/^\d+\.\s+/.test(trimmed)) {
      const items: string[] = []
      while (i < lines.length && /^\d+\.\s+/.test(lines[i].trim())) {
        items.push(`<li>${inlineMd(lines[i].trim().replace(/^\d+\.\s+/, ''))}</li>`)
        i++
      }
      out.push(`<ol class="md-ol">${items.join('')}</ol>`)
      continue
    }
    out.push(`<p class="md-p">${inlineMd(trimmed)}</p>`)
    i++
  }
  return sanitizeHtml(out.join(''))
}

function scrollToBottom() {
  nextTick(() => {
    if (chatScrollEl.value) {
      chatScrollEl.value.scrollTop = chatScrollEl.value.scrollHeight
    }
  })
}

function selectAgent(agentCode: string) {
  chatMode.value = 'agent'
  selectedAgentCode.value = agentCode
  const found = workspace.value?.agents.find((a) => a.agentCode === agentCode)
  if (found?.defaultModelId && workspace.value?.models.some((m) => m.id === found.defaultModelId)) {
    selectedModelId.value = found.defaultModelId
  }
}

function resetConversation() {
  if (streaming.value) stopStreaming()
  activeThreadId.value = ''
  messages.value = []
  question.value = ''
}

function stopStreaming() {
  abortCtrl?.abort()
  abortCtrl = null
  streaming.value = false
}

function copyReply(text: string) {
  navigator.clipboard?.writeText(text)
  ElMessage.success('已复制回复内容')
}

function regenerateLast(assistantIdx: number) {
  if (streaming.value || assistantIdx <= 0) return
  const userMsg = messages.value[assistantIdx - 1]
  if (!userMsg || userMsg.role !== 'user') return
  const q = userMsg.content
  messages.value.splice(assistantIdx - 1, 2)
  sendQuestion(q)
}

async function sendQuestion(customPrompt?: string) {
  const q = (customPrompt ?? question.value).trim()
  if (!q || streaming.value) return
  question.value = ''

  // 组装最近 10 条有效多轮对话历史（在推入新问题之前）
  const history = messages.value
    .filter((m) => m.content.trim().length > 0)
    .slice(-10)
    .map((m) => ({ role: m.role, content: m.content }))

  const isFirst = messages.value.length === 0
  messages.value.push({ role: 'user', content: q })
  const assistantIndex = messages.value.length
  messages.value.push({
    role: 'assistant',
    content: '',
    thinking: '',
    thinkingOpen: true,
    traceOpen: false,
    refs: []
  })
  streaming.value = true
  scrollToBottom()

  abortCtrl = new AbortController()
  let collapsedOnContent = false

  try {
    await streamSsePost(
      '/ai/qa/stream',
      {
        question: q,
        chatMode: chatMode.value,
        agentCode: chatMode.value === 'agent' ? selectedAgentCode.value : 'FREE_CHAT',
        modelId: selectedModelId.value,
        history
      },
      (chunk) => {
        const cur = messages.value[assistantIndex]
        if (!cur) return
        if (!collapsedOnContent && cur.thinking) {
          cur.thinkingOpen = false
          collapsedOnContent = true
        }
        cur.content += chunk
        scrollToBottom()
      },
      (refs) => {
        const cur = messages.value[assistantIndex]
        if (!cur) return
        cur.refs = refs
        scrollToBottom()
      },
      () => {
        streaming.value = false
        scrollToBottom()
      },
      (trace) => {
        const cur = messages.value[assistantIndex]
        if (!cur) return
        cur.trace = trace
        scrollToBottom()
      },
      {
        signal: abortCtrl.signal,
        onThinking: (text) => {
          const cur = messages.value[assistantIndex]
          if (!cur) return
          cur.thinking = (cur.thinking || '') + text
          scrollToBottom()
        }
      }
    )
    // 更新前端配额显示（仅智能体模式）
    if (chatMode.value === 'agent' && currentAgent.value) {
      currentAgent.value.todayUsed = (currentAgent.value.todayUsed || 0) + 1
    }
  } catch (err: any) {
    if (err?.name === 'AbortError') {
      const cur = messages.value[assistantIndex]
      if (cur && !cur.content) cur.content = '（已手动停止生成）'
    } else {
      ElMessage.error(err?.message || 'AI 服务调用失败')
      const cur = messages.value[assistantIndex]
      if (cur && !cur.content) {
        cur.content = err?.message || '当前 AI 服务连接异常，请检查网络或联系管理员配置可用模型。'
      }
    }
  } finally {
    streaming.value = false
    abortCtrl = null
    syncCurrentThread(isFirst ? q : undefined)
    scrollToBottom()
  }
}

watch(
  () => authStore.user?.userId,
  () => loadThreads()
)

onMounted(async () => {
  loadThreads()
  loadingWorkspace.value = true
  try {
    const info = await getAiWorkspaceApi()
    workspace.value = info
    if (info.agents.length) {
      selectedAgentCode.value = info.agents[0].agentCode
    }
    const defModel = info.models.find((m) => m.isDefault) || info.models[0]
    if (defModel) {
      selectedModelId.value = defModel.id
    }
    if (typeof route.query.prompt === 'string' && route.query.prompt.trim()) {
      selectedAgentCode.value = 'RESUME_MATCH'
      const incoming = route.query.prompt.trim()
      if (route.query.autoSend === '1') {
        await nextTick()
        sendQuestion(incoming)
      } else {
        question.value = incoming
      }
    }
  } finally {
    loadingWorkspace.value = false
  }
})
</script>

<template>
  <div class="claude-ai-shell">
    <!-- 左侧栏：新对话 + 专职 Agent + 历史会话 -->
    <aside class="cai-sidebar">
      <div class="csb-top">
        <button type="button" class="new-thread-btn" @click="resetConversation">
          <el-icon><Plus /></el-icon>
          <span>开启新对话</span>
        </button>

        <router-link to="/resume" class="resume-jump-link">
          <el-icon><Document /></el-icon>
          <span>简历诊断工坊</span>
          <em>NEW</em>
        </router-link>
      </div>

      <div v-if="chatMode === 'agent'" class="csb-group">
        <div class="csb-label">专职智能体</div>
        <el-skeleton v-if="loadingWorkspace" :rows="4" animated />
        <div v-else class="csb-agents">
          <button
            v-for="ag in workspace?.agents || []"
            :key="ag.agentCode"
            type="button"
            class="csb-agent-row"
            :class="{ active: selectedAgentCode === ag.agentCode }"
            @click="selectAgent(ag.agentCode)"
          >
            <span class="car-dot" />
            <div class="car-copy">
              <strong>{{ ag.agentName.replace(/\s*Agent$/, '') }}</strong>
              <small>{{ agentShortDesc[ag.agentCode] || '真实数据库 RAG 助手' }}</small>
            </div>
          </button>
        </div>
      </div>

      <div v-else class="csb-group">
        <div class="csb-label">自由对话说明</div>
        <div class="free-chat-note">
          <strong>直连当前所选大模型</strong>
          <p>不强制检索岗位库，适合刷面试八股、写代码、改自我介绍、谈薪沟通与通用问答。</p>
        </div>
      </div>

      <!-- 本地多会话历史 -->
      <div v-if="threads.length" class="csb-group threads-group">
        <div class="csb-label">历史对话</div>
        <div class="csb-threads">
          <div
            v-for="t in threads"
            :key="t.id"
            class="thread-item"
            :class="{ active: activeThreadId === t.id }"
            @click="openThread(t)"
          >
            <span class="ti-icon" :class="t.mode === 'chat' ? 'is-chat' : 'is-agent'">
              <el-icon><ChatDotRound v-if="t.mode === 'chat'" /><DataAnalysis v-else /></el-icon>
            </span>
            <span class="ti-title" :title="t.title">{{ t.title }}</span>
            <button
              type="button"
              class="ti-del"
              title="删除会话"
              @click.stop="deleteThread(t.id)"
            >
              <el-icon><Delete /></el-icon>
            </button>
          </div>
        </div>
      </div>

      <div class="csb-bottom">
        <div v-if="workspace?.userContext" class="ctx-mini" @click="router.push('/user')">
          <div class="cm-top">
            <span>个人求职画像</span>
            <em>编辑 ↗</em>
          </div>
          <small>
            {{ workspace.userContext.education || '本科' }} ·
            {{ workspace.userContext.skills?.length ? workspace.userContext.skills.slice(0, 3).join(' / ') : '待补充技能' }} ·
            {{ workspace.userContext.applicationCount }} 条投递
          </small>
        </div>

        <button v-if="authStore.isAdmin" type="button" class="adm-link" @click="router.push('/admin/ai')">
          <el-icon><Setting /></el-icon>
          <span>模型、配额与 Token 统计</span>
        </button>
      </div>
    </aside>

    <!-- 中央开放式阅读与对话舞台 -->
    <main class="cai-stage">
      <header class="cs-topbar">
        <div class="cst-left">
          <div class="topbar-mode-pills">
            <button type="button" :class="{ active: chatMode === 'agent' }" @click="switchMode('agent')">
              数据库智能体
            </button>
            <button type="button" :class="{ active: chatMode === 'chat' }" @click="switchMode('chat')">
              自由对话
            </button>
          </div>
          <template v-if="chatMode === 'agent'">
            <span class="cst-name">{{ currentAgent?.agentName || '职析 AI 助手' }}</span>
            <span v-if="currentAgent?.allowedDatabases?.length" class="cst-scope">
              授权库：{{ currentAgent.allowedDatabases.slice(0, 3).map((d) => dbLabels[d] || d).join(' · ') }}
              <template v-if="currentAgent.allowedDatabases.length > 3">等 {{ currentAgent.allowedDatabases.length }} 库</template>
            </span>
          </template>
          <span v-else class="cst-scope">直连大模型 · 无数据库检索限制</span>
        </div>

        <div class="cst-right">
          <span v-if="chatMode === 'agent' && currentAgent && currentAgent.dailyQuota" class="quota-pill">
            今日 {{ currentAgent.todayUsed || 0 }} / {{ currentAgent.dailyQuota }} 次
          </span>
          <el-select v-model="selectedModelId" size="small" class="model-select" placeholder="选择模型">
            <el-option
              v-for="m in workspace?.models || []"
              :key="m.id"
              :label="formatModelLabel(m)"
              :value="m.id"
            />
          </el-select>
        </div>
      </header>

      <!-- 空状态（无方形 Logo 图标，纯粹编辑式问候） -->
      <section v-if="messages.length === 0" class="cs-welcome">
        <div class="welcome-inner">
          <div class="w-eyebrow">
            <i class="w-eyebrow-dot" :class="{ chat: chatMode === 'chat' }" />
            <span>{{ chatMode === 'chat' ? '自由对话 · 多轮上下文记忆' : `${currentAgent?.agentName || '职析智能体'} · 真实库驱动` }}</span>
          </div>
          <h1 class="w-title">
            {{ greetingText }}，<span>{{ userDisplayName }}</span>
          </h1>
          <p class="w-sub">
            {{
              chatMode === 'chat'
                ? '直连当前所选大模型（已开启多轮记忆与深度思考），无数据库检索限制，像日常 AI 聊天一样自由解答。'
                : (currentAgent?.description || '基于真实核验岗位与企业库，支持多轮上下文追问、深度思考展示与防幻觉引用。')
            }}
          </p>

          <div class="composer-shell centered">
            <textarea
              v-model="question"
              rows="3"
              class="composer-textarea"
              :disabled="streaming"
              :placeholder="
                chatMode === 'chat'
                  ? '自由畅聊，支持写代码、面试八股模拟、文案润色或任意问题…'
                  : '支持多轮追问，例如：对比北京和杭州的央国企与互联网研发岗位薪资？'
              "
              @keydown.enter.exact.prevent="sendQuestion()"
            />
            <div class="composer-bar">
              <span class="cb-meta">
                <i class="cb-dot" />
                {{ chatMode === 'chat' ? '自由对话模式 · 直连 LLM' : (currentModel?.thinkingEnabled ? '深度思考已开启' : '真实库工具增强') }}
                · 支持多轮记忆 · Enter 发送
              </span>
              <button
                type="button"
                class="cb-send"
                :disabled="streaming || !question.trim()"
                aria-label="发送"
                @click="sendQuestion()"
              >
                <el-icon><Top /></el-icon>
              </button>
            </div>
          </div>

          <div class="prompt-grid" :class="{ four: currentPrompts.length >= 4 }">
            <button
              v-for="p in currentPrompts"
              :key="p.title"
              type="button"
              class="prompt-card"
              @click="sendQuestion(p.prompt)"
            >
              <div class="pc-top">
                <strong>{{ p.title }}</strong>
                <span class="pc-arrow">↗</span>
              </div>
              <small>{{ p.desc }}</small>
            </button>
          </div>
        </div>
      </section>

      <!-- 对话进行中 -->
      <template v-else>
        <div ref="chatScrollEl" class="cs-thread">
          <div class="thread-inner">
            <div v-for="(msg, idx) in messages" :key="idx" class="msg-block" :class="msg.role">
              <div v-if="msg.role === 'user'" class="user-msg-pill">
                {{ msg.content }}
              </div>

              <div v-else class="ai-msg-col">
                <div class="amc-head">
                  <BrandLogo :size="18" :show-badge="false" />
                  <strong>{{ chatMode === 'chat' ? (currentModel?.name || 'AI 助手') : (msg.trace?.agentName || currentAgent?.agentName || '职析助手') }}</strong>
                  <span v-if="msg.trace?.modelName && chatMode === 'agent'" class="amc-model">{{ msg.trace.modelName }}</span>
                </div>

                <!-- 真实工具调用轨迹（可展开查看每步耗时与命中数） -->
                <div v-if="msg.trace" class="tool-trace-card">
                  <button type="button" class="tt-toggle" @click="msg.traceOpen = !msg.traceOpen">
                    <el-icon><ArrowDown v-if="msg.traceOpen" /><ArrowRight v-else /></el-icon>
                    <el-icon class="tt-cpu"><Cpu /></el-icon>
                    <span>已调用 {{ msg.trace.toolSteps?.length || msg.trace.steps.length }} 项真实工具完成数据检索</span>
                  </button>
                  <div v-if="msg.traceOpen" class="tt-body">
                    <template v-if="msg.trace.toolSteps?.length">
                      <div v-for="(ts, ti) in msg.trace.toolSteps" :key="ti" class="ts-row">
                        <span class="ts-name"><el-icon><Check /></el-icon> {{ ts.label }}</span>
                        <span class="ts-detail">{{ ts.detail }}</span>
                        <span class="ts-meta">命中 {{ ts.count }} · {{ ts.latencyMs }}ms</span>
                      </div>
                    </template>
                    <template v-else>
                      <div v-for="(s, si) in msg.trace.steps" :key="si" class="ts-row">
                        <span class="ts-name"><el-icon><Check /></el-icon> {{ s }}</span>
                      </div>
                    </template>
                  </div>
                </div>

                <!-- 可折叠「深度思考过程」抽屉 -->
                <div v-if="msg.thinking" class="thinking-card">
                  <button type="button" class="th-toggle" @click="msg.thinkingOpen = !msg.thinkingOpen">
                    <el-icon><ArrowDown v-if="msg.thinkingOpen" /><ArrowRight v-else /></el-icon>
                    <span>深度思考过程（{{ msg.thinking.length }} 字）</span>
                  </button>
                  <div v-if="msg.thinkingOpen" class="th-body">{{ msg.thinking }}</div>
                </div>

                <div v-if="msg.content" class="ai-prose" v-html="formatRichMarkdown(msg.content)" />
                <div v-else-if="streaming && idx === messages.length - 1" class="ai-thinking">
                  <i /><i /><i />
                  <span>{{ msg.thinking ? '深度思考中…' : (chatMode === 'chat' ? '正在生成回复…' : '正在编排数据库工具并生成回答…') }}</span>
                </div>

                <!-- 消息快捷操作 -->
                <div v-if="msg.content && !(streaming && idx === messages.length - 1)" class="msg-actions">
                  <button type="button" class="ma-btn" @click="copyReply(msg.content)">
                    <el-icon><CopyDocument /></el-icon><span>复制</span>
                  </button>
                  <button v-if="idx === messages.length - 1" type="button" class="ma-btn" @click="regenerateLast(idx)">
                    <el-icon><RefreshRight /></el-icon><span>重新生成</span>
                  </button>
                </div>

                <div v-if="msg.refs && msg.refs.length" class="refs-wrap">
                  <div class="rw-label">引用真实岗位（{{ msg.refs.length }}）</div>
                  <div class="rw-grid">
                    <button
                      v-for="r in msg.refs"
                      :key="r.id"
                      type="button"
                      class="ref-card"
                      @click="router.push(`/jobs/${r.id}`)"
                    >
                      <div class="rc-top">
                        <strong>{{ r.companyName }}</strong>
                        <span>{{ r.salaryRaw || '面议' }}</span>
                      </div>
                      <small>{{ r.title }}</small>
                      <em>{{ r.city || '全国' }} · {{ r.deadlineRaw ? `截止 ${r.deadlineRaw}` : (r.recruitBatch || '校招') }}</em>
                    </button>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div class="cs-dock">
          <div class="composer-shell docked">
            <textarea
              v-model="question"
              rows="2"
              class="composer-textarea compact"
              :disabled="streaming"
              placeholder="继续基于上文追问，Enter 发送，Shift + Enter 换行..."
              @keydown.enter.exact.prevent="sendQuestion()"
            />
            <div class="composer-bar">
              <span class="cb-meta">
                <i class="cb-dot" />
                {{ chatMode === 'chat' ? '自由对话模式 · ' : '' }}多轮记忆已携带最近 {{ Math.min(messages.length, 10) }} 条消息
                {{ chatMode === 'chat' ? '' : ' · 结果均来自授权库' }}
              </span>
              <div style="display: flex; gap: 8px; align-items: center;">
                <button v-if="streaming" type="button" class="cb-stop" @click="stopStreaming">
                  <el-icon><VideoPause /></el-icon><span>停止</span>
                </button>
                <button
                  v-else
                  type="button"
                  class="cb-send"
                  :disabled="!question.trim()"
                  aria-label="发送"
                  @click="sendQuestion()"
                >
                  <el-icon><Top /></el-icon>
                </button>
              </div>
            </div>
          </div>
        </div>
      </template>
    </main>
  </div>
</template>

<style scoped>
.claude-ai-shell {
  display: grid;
  grid-template-columns: 276px minmax(0, 1fr);
  height: 100%;
  min-height: 0;
  background: var(--ji-bg);
  overflow: hidden;
}

.cai-sidebar {
  background: #f3f1eb;
  border-right: 1px solid var(--ji-border);
  padding: 18px 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-height: 0;
  overflow: hidden;
}
.csb-top { display: flex; flex-direction: column; gap: 7px; flex-shrink: 0; }
.new-thread-btn {
  width: 100%; height: 40px; padding: 0 14px; border-radius: 6px;
  border: 1px solid var(--ji-border-strong); background: #ffffff; color: var(--ji-ink);
  font-size: 13.5px; font-weight: 600; display: inline-flex; align-items: center; gap: 8px;
  cursor: pointer; transition: background-color 0.15s ease, border-color 0.15s ease;
}
.new-thread-btn:hover { border-color: var(--ji-ink); background: var(--ji-bg); }
.resume-jump-link {
  width: 100%; height: 36px; padding: 0 12px; border-radius: 6px; color: var(--ji-text-secondary);
  font-size: 13px; font-weight: 500; display: inline-flex; align-items: center; gap: 8px;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.resume-jump-link:hover { background: rgba(20, 20, 19, 0.055); color: var(--ji-ink); }
.resume-jump-link em {
  margin-left: auto; font-style: normal; font-family: var(--ji-font-mono); font-size: 11px; font-weight: 600;
  padding: 1px 6px; border-radius: 3px; background: var(--ji-accent-soft); color: var(--ji-accent-dark);
}

.csb-group { display: flex; flex-direction: column; gap: 7px; flex-shrink: 0; }
.csb-label { font-size: 12px; font-weight: 600; letter-spacing: 0.05em; color: var(--ji-text-tertiary); padding: 0 10px; }
.csb-agents { display: flex; flex-direction: column; gap: 3px; }
.csb-agent-row {
  position: relative; width: 100%; padding: 10px 12px; border: 0; border-radius: 6px; background: transparent;
  display: flex; align-items: flex-start; gap: 9px; text-align: left; cursor: pointer;
  transition: background-color 0.14s ease;
}
.csb-agent-row:hover { background: rgba(20, 20, 19, 0.045); }
.csb-agent-row.active { background: #ffffff; border: 1px solid var(--ji-border); }
.csb-agent-row.active::before {
  content: ''; position: absolute; left: 0; top: 9px; bottom: 9px; width: 2.5px; border-radius: 0 2px 2px 0; background: var(--ji-accent);
}
.car-dot { display: none; }
.car-copy { min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.car-copy strong { font-size: 13.5px; font-weight: 600; color: var(--ji-ink); }
.car-copy small { font-size: 12px; color: var(--ji-text-tertiary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.threads-group { flex: 1; min-height: 0; overflow-y: auto; padding-right: 2px; }
.free-chat-note {
  padding: 14px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
}
.free-chat-note strong {
  display: block;
  font-size: 13.5px;
  color: var(--ji-ink);
  margin-bottom: 5px;
}
.free-chat-note p {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--ji-text-secondary);
}
.ti-icon {
  flex-shrink: 0;
  font-size: 14px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--ji-text-tertiary);
}
.ti-icon.is-agent { color: var(--ji-accent); }
.ti-icon.is-chat { color: var(--ji-ink); }

/* 无底框细线下划线模式切换（去胶囊） */
.topbar-mode-pills {
  display: inline-flex;
  align-items: stretch;
  gap: 18px;
  height: 100%;
  flex-shrink: 0;
}
.topbar-mode-pills button {
  position: relative;
  border: 0;
  background: transparent;
  padding: 0 2px;
  font-size: 14px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
  white-space: nowrap;
  transition: color 0.14s ease;
}
.topbar-mode-pills button:hover {
  color: var(--ji-ink);
}
.topbar-mode-pills button.active {
  color: var(--ji-ink);
  font-weight: 600;
}
.topbar-mode-pills button.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  height: 2px;
  background: var(--ji-ink);
}

.csb-threads { display: flex; flex-direction: column; gap: 2px; }
.thread-item {
  display: flex; align-items: center; justify-content: space-between; gap: 8px;
  padding: 8px 10px; border-radius: 6px; cursor: pointer; font-size: 13px; color: var(--ji-text-secondary);
  transition: background-color 0.14s ease, color 0.14s ease;
}
.thread-item:hover { background: rgba(20, 20, 19, 0.05); color: var(--ji-ink); }
.thread-item.active { background: #ffffff; color: var(--ji-ink); font-weight: 500; border: 1px solid var(--ji-border); }
.ti-title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; flex: 1; min-width: 0; }
.ti-del {
  border: 0; background: transparent; color: var(--ji-text-tertiary); cursor: pointer;
  padding: 2px; border-radius: 4px; opacity: 0; transition: opacity 0.14s ease;
}
.thread-item:hover .ti-del { opacity: 1; }
.ti-del:hover { color: #b91c1c; }

.csb-bottom { margin-top: auto; display: flex; flex-direction: column; gap: 8px; flex-shrink: 0; padding-top: 10px; border-top: 1px solid var(--ji-border); }
.ctx-mini {
  padding: 12px 13px; border-radius: 8px; background: #ffffff;
  border: 1px solid var(--ji-border); cursor: pointer;
  transition: border-color 0.15s ease;
}
.ctx-mini:hover { border-color: var(--ji-border-strong); }
.cm-top { display: flex; justify-content: space-between; font-size: 12.5px; font-weight: 600; color: var(--ji-ink); margin-bottom: 4px; }
.cm-top em { font-style: normal; color: var(--ji-accent); font-weight: 500; }
.ctx-mini small { display: block; font-size: 12px; color: var(--ji-text-tertiary); line-height: 1.5; }
.adm-link {
  display: inline-flex; align-items: center; gap: 7px; padding: 8px 10px; border-radius: 6px;
  border: 0; background: transparent; color: var(--ji-text-secondary); font-size: 13px; cursor: pointer;
}
.adm-link:hover { background: rgba(20, 20, 19, 0.055); color: var(--ji-ink); }

.cai-stage { display: flex; flex-direction: column; min-width: 0; height: 100%; overflow: hidden; background: var(--ji-bg); }
.cs-topbar {
  height: 60px; padding: 0 32px; display: flex; align-items: center; justify-content: space-between; gap: 16px;
  flex-shrink: 0; border-bottom: 1px solid var(--ji-border);
}
.cst-left { display: flex; align-items: center; gap: 16px; min-width: 0; height: 100%; }
.cst-name { font-size: 14px; font-weight: 600; color: var(--ji-ink); white-space: nowrap; }
.cst-scope { font-size: 12.5px; color: var(--ji-text-tertiary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cst-right { display: flex; align-items: center; gap: 12px; flex-shrink: 0; }
.quota-pill {
  font-family: var(--ji-font-mono);
  font-size: 12px; font-weight: 500; padding: 4px 9px; border-radius: 4px;
  background: var(--ji-surface-soft); color: var(--ji-text-secondary); white-space: nowrap; font-variant-numeric: tabular-nums;
}
.model-select { width: 276px; }
:deep(.model-select .el-select__wrapper) {
  border-radius: 6px !important; background: #ffffff !important;
  box-shadow: 0 0 0 1px rgba(20, 20, 19, 0.14) inset !important;
}

.cs-welcome { flex: 1; display: flex; align-items: center; justify-content: center; padding: 28px 32px 72px; overflow-y: auto; overscroll-behavior: contain; }
.welcome-inner { width: 100%; max-width: 880px; display: flex; flex-direction: column; align-items: center; text-align: center; }
.w-eyebrow {
  display: inline-flex; align-items: center; gap: 8px; margin-bottom: 16px;
  font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.08em; text-transform: uppercase; color: var(--ji-text-tertiary);
}
.w-eyebrow-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--ji-accent); }
.w-eyebrow-dot.chat { background: var(--ji-ink); }
.w-title {
  margin: 0 0 14px; font-family: var(--ji-font-serif); font-size: clamp(38px, 4vw, 52px); font-weight: 500;
  letter-spacing: -0.03em; line-height: 1.12; color: var(--ji-ink);
}
.w-title span { color: var(--ji-accent); font-weight: 500; }
.w-sub { margin: 0 0 34px; font-size: 15.5px; line-height: 1.7; color: var(--ji-text-secondary); max-width: 600px; }

.composer-shell {
  width: 100%; background: #ffffff; border: 1px solid rgba(20, 20, 19, 0.16); border-radius: 10px;
  padding: 16px 18px 12px;
  text-align: left; transition: border-color 0.18s ease;
}
.composer-shell:focus-within {
  border-color: var(--ji-ink);
}
.composer-textarea { width: 100%; border: 0; outline: none; resize: none; background: transparent; font-family: inherit; font-size: 15px; line-height: 1.65; color: var(--ji-ink); }
.composer-textarea::placeholder { color: var(--ji-text-tertiary); }
.composer-textarea.compact { font-size: 14.5px; }
.composer-bar {
  display: flex; justify-content: space-between; align-items: center; gap: 10px;
  margin-top: 12px; padding-top: 10px; border-top: 1px solid var(--ji-border);
}
.cb-meta { display: inline-flex; align-items: center; gap: 7px; font-size: 12.5px; color: var(--ji-text-tertiary); }
.cb-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--ji-accent); }
.cb-send {
  width: 36px; height: 36px; border-radius: 6px; border: 0; background: var(--ji-ink); color: #faf9f5;
  display: inline-flex; align-items: center; justify-content: center; font-size: 16px; cursor: pointer;
  transition: background-color 0.15s ease;
}
.cb-send:hover:not(:disabled) { background: var(--ji-accent); }
.cb-send:disabled { background: var(--ji-surface-muted); color: var(--ji-text-tertiary); cursor: not-allowed; }
.cb-stop {
  height: 34px; padding: 0 13px; border-radius: 6px; border: 1px solid rgba(185, 28, 28, 0.28);
  background: #fef2f2; color: #b91c1c; font-size: 13px; font-weight: 600;
  display: inline-flex; align-items: center; gap: 5px; cursor: pointer;
}

.prompt-grid {
  width: 100%;
  margin-top: 22px;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}
.prompt-grid.four {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
.prompt-card {
  padding: 16px 18px;
  border-radius: 8px;
  border: 1px solid var(--ji-border);
  background: #ffffff;
  text-align: left;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 5px;
  transition: border-color 0.16s ease, background-color 0.16s ease;
}
.prompt-card:hover {
  background: #fcfbf8;
  border-color: var(--ji-accent);
}
.pc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.pc-top strong {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pc-arrow {
  font-size: 13px;
  color: var(--ji-text-tertiary);
  transition: color 0.15s ease, transform 0.15s ease;
}
.prompt-card:hover .pc-arrow {
  color: var(--ji-accent);
  transform: translate(1px, -1px);
}
.prompt-card small {
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  line-height: 1.5;
}

.cs-thread { flex: 1; overflow-y: auto; overscroll-behavior: contain; padding: 18px 28px 24px; }
.thread-inner { max-width: 880px; margin: 0 auto; display: flex; flex-direction: column; gap: 26px; }
.msg-block.user { display: flex; justify-content: flex-end; }
.user-msg-pill {
  max-width: 78%; padding: 13px 18px; border-radius: 8px;
  background: var(--ji-surface-soft); border: 1px solid var(--ji-border); color: var(--ji-ink); font-size: 15px; line-height: 1.65; white-space: pre-wrap;
}
.ai-msg-col { display: flex; flex-direction: column; gap: 12px; }
.amc-head { display: flex; align-items: center; gap: 9px; font-size: 14px; color: var(--ji-ink); }
.amc-model { font-size: 12px; color: var(--ji-text-tertiary); font-family: var(--ji-font-mono); }

/* 暗黑终端工具调用轨迹（Claude Code 风格） */
.tool-trace-card {
  border-radius: 8px; border: 1px solid #141413; background: #141413; color: #faf9f5; overflow: hidden;
}
.thinking-card {
  border-radius: 8px; border: 1px solid var(--ji-border); background: #ffffff; overflow: hidden;
}
.tt-toggle {
  width: 100%; padding: 9px 14px; border: 0; background: #1e1d1b; color: #faf9f5;
  font-family: var(--ji-font-mono); font-size: 12.5px; font-weight: 500; display: flex; align-items: center; gap: 7px; cursor: pointer; text-align: left;
}
.tt-cpu { color: #f4b084; }
.th-toggle {
  width: 100%; padding: 9px 14px; border: 0; background: var(--ji-accent-soft); color: var(--ji-accent-dark);
  font-size: 12.5px; font-weight: 500; display: flex; align-items: center; gap: 7px; cursor: pointer; text-align: left;
}
.tt-body { padding: 10px 14px; display: flex; flex-direction: column; gap: 7px; }
.ts-row { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; font-size: 12.5px; }
.ts-name { display: inline-flex; align-items: center; gap: 5px; font-weight: 600; color: #f4b084; }
.ts-detail { color: #c8c6be; flex: 1; min-width: 140px; }
.ts-meta { font-family: var(--ji-font-mono); font-size: 12px; color: #f4b084; font-variant-numeric: tabular-nums; }
.th-body {
  padding: 12px 16px; font-size: 13px; line-height: 1.7; color: var(--ji-text-secondary);
  white-space: pre-wrap; max-height: 260px; overflow-y: auto; border-top: 1px solid rgba(201, 100, 66, 0.14);
}

/* 增强 Markdown 正文排版 */
.ai-prose { font-size: 15.5px; line-height: 1.78; color: var(--ji-ink); }
.ai-prose :deep(.md-h) { margin: 18px 0 8px; font-size: 18px; font-weight: 600; color: var(--ji-ink); }
.ai-prose :deep(.md-p) { margin: 7px 0; }
.ai-prose :deep(.md-ul), .ai-prose :deep(.md-ol) { margin: 7px 0; padding-left: 22px; }
.ai-prose :deep(li) { margin: 5px 0; }
.ai-prose :deep(code) {
  padding: 2px 6px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-accent-dark);
  font-family: var(--ji-font-mono); font-size: 13px;
}
.ai-prose :deep(.md-pre) {
  margin: 12px 0; padding: 14px 16px; border-radius: 8px; background: #141413; color: #faf9f5;
  overflow-x: auto; font-family: var(--ji-font-mono); font-size: 13px; line-height: 1.6;
}
.ai-prose :deep(.md-pre code) { background: transparent; color: inherit; padding: 0; }
.ai-prose :deep(.md-table-wrap) { margin: 12px 0; overflow-x: auto; border: 1px solid var(--ji-border); border-radius: 8px; background: #ffffff; }
.ai-prose :deep(.md-table) { width: 100%; border-collapse: collapse; font-size: 14px; }
.ai-prose :deep(.md-table th), .ai-prose :deep(.md-table td) { padding: 10px 14px; border-bottom: 1px solid var(--ji-border); text-align: left; }
.ai-prose :deep(.md-table th) { background: var(--ji-bg); font-weight: 600; color: var(--ji-ink); }

.ai-thinking { display: inline-flex; align-items: center; gap: 7px; font-size: 13.5px; color: var(--ji-text-tertiary); padding: 8px 0; }
.ai-thinking i { width: 6px; height: 6px; border-radius: 50%; background: var(--ji-accent); animation: dotPulse 1.2s ease-in-out infinite; }
.ai-thinking i:nth-child(2) { animation-delay: 0.2s; }
.ai-thinking i:nth-child(3) { animation-delay: 0.4s; }
@keyframes dotPulse { 0%, 80%, 100% { opacity: 0.25; transform: scale(0.8); } 40% { opacity: 1; transform: scale(1.1); } }

.msg-actions { display: flex; gap: 8px; margin-top: 4px; }
.ma-btn {
  display: inline-flex; align-items: center; gap: 5px; padding: 5px 11px; border-radius: 6px;
  border: 1px solid var(--ji-border); background: transparent; color: var(--ji-text-secondary);
  font-size: 12.5px; cursor: pointer;
}
.ma-btn:hover { background: #ffffff; color: var(--ji-ink); border-color: var(--ji-border-strong); }

.refs-wrap { margin-top: 10px; }
.rw-label { font-size: 12.5px; font-weight: 600; color: var(--ji-text-tertiary); margin-bottom: 10px; }
.rw-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(250px, 1fr)); gap: 10px; }
.ref-card {
  padding: 12px 14px; border-radius: 8px; border: 1px solid var(--ji-border); background: #ffffff;
  text-align: left; cursor: pointer; display: flex; flex-direction: column; gap: 4px;
}
.ref-card:hover { border-color: var(--ji-accent); }
.rc-top { display: flex; justify-content: space-between; gap: 8px; font-size: 13.5px; }
.rc-top strong { color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rc-top span { font-family: var(--ji-font-mono); color: var(--ji-accent); font-weight: 600; white-space: nowrap; }
.ref-card small { font-size: 13px; color: var(--ji-text-secondary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ref-card em { font-style: normal; font-size: 12px; color: var(--ji-text-tertiary); }

.cs-dock { padding: 10px 28px 18px; flex-shrink: 0; background: linear-gradient(180deg, rgba(250,249,245,0) 0%, #faf9f5 28%); }
.cs-dock .composer-shell { max-width: 880px; margin: 0 auto; }

@media (max-width: 860px) {
  .claude-ai-shell { grid-template-columns: 1fr; height: auto; min-height: calc(100vh - 64px); overflow: visible; }
  .cai-sidebar { border-right: 0; border-bottom: 1px solid var(--ji-border); }
  .model-select { width: 180px; }
  .prompt-grid, .prompt-grid.four { grid-template-columns: 1fr; }
}
</style>
