<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Plus, Setting, Check, Top } from '@element-plus/icons-vue'
import { getAiWorkspaceApi, streamSsePost } from '@/api/ai'
import { useAuthStore } from '@/stores/auth'
import { sanitizeHtml } from '@/utils/sanitize'
import BrandLogo from '@/components/BrandLogo.vue'
import SectionSubTabs from '@/components/SectionSubTabs.vue'
import type { AiAgentTrace, AiWorkspaceInfo, JobVO } from '@/types/api'
import { ElMessage } from 'element-plus'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const aiTabs = [
  { label: 'AI 对话', to: '/ai' },
  { label: '简历工坊', to: '/resume', badge: 'NEW' }
]

interface ChatMsg {
  role: 'user' | 'assistant'
  content: string
  refs?: JobVO[]
  trace?: AiAgentTrace
}

const workspace = ref<AiWorkspaceInfo | null>(null)
const loadingWorkspace = ref(true)
const selectedAgentCode = ref('JOB_RAG')
const selectedModelId = ref<number | undefined>(undefined)

const question = ref('')
const streaming = ref(false)
const chatScrollEl = ref<HTMLElement | null>(null)
const messages = ref<ChatMsg[]>([])

const agentPrompts: Record<string, Array<{ title: string; prompt: string }>> = {
  JOB_RAG: [
    { title: '城市 + 技术栈检索', prompt: '北京有哪些 Java 后端或大模型开发校招岗位？' },
    { title: '高薪机会筛选', prompt: '15K 以上的算法或 AI 工程师岗位有哪些？' },
    { title: '区域定向搜索', prompt: '杭州或上海有哪些在招研发或产品岗位？' }
  ],
  RESUME_MATCH: [
    { title: '结合我的技能匹配', prompt: '请结合我的个人技能画像和意向城市，推荐最契合的在招岗位并说明差距。' },
    { title: '后端方向诊断', prompt: '我熟悉 Java 和 MySQL，投递秋招后端研发需要重点补充哪些能力？' },
    { title: '免笔试直通机会', prompt: '帮我筛选适合我当前学历背景的免笔试或高契合岗位。' }
  ],
  COMPANY_COMPARE: [
    { title: '央国企 vs 民企对比', prompt: '对比一下北京和上海的央国企、银行与互联网研发岗位薪资与特点。' },
    { title: '城市薪酬横向分析', prompt: '杭州、深圳、成都的技术岗位在薪资和机会数上有什么差异？' },
    { title: '事业单位与研究院', prompt: '平台中有哪些研究所或事业单位在招？待遇和要求如何？' }
  ],
  CAREER_PLANNER: [
    { title: '近期投递冲刺计划', prompt: '结合我的投递看板和近期即将截止的岗位，给我一份本周校招投递规划。' },
    { title: '最新校招公告梳理', prompt: '帮我梳理当前平台最新公告提醒和值得优先跟进的秋招批次。' },
    { title: '面试准备优先级', prompt: '根据平台热门技术栈和截止时间，建议我优先投递哪些岗位？' }
  ]
}

const currentAgent = computed(() => {
  return workspace.value?.agents.find((a) => a.agentCode === selectedAgentCode.value) || workspace.value?.agents[0]
})

const currentPrompts = computed(() => {
  return agentPrompts[selectedAgentCode.value] || agentPrompts.JOB_RAG
})

const dbLabels: Record<string, string> = {
  job: '岗位主库',
  company: '企业名录',
  job_skill: '技能图谱',
  user_profile: '个人画像',
  job_application: '投递看板',
  system_notice: '公告政策'
}

function formatRichMarkdown(raw: string): string {
  if (!raw) return ''
  const escaped = raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
  const html = escaped
    .replace(/^### (.+)$/gm, '<h4>$1</h4>')
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/^- (.+)$/gm, '<li>$1</li>')
    .replace(/(<li>.*<\/li>)/gs, '<ul>$1</ul>')
    .replace(/\n/g, '<br/>')
  return sanitizeHtml(html)
}

function scrollToBottom() {
  nextTick(() => {
    if (chatScrollEl.value) {
      chatScrollEl.value.scrollTop = chatScrollEl.value.scrollHeight
    }
  })
}

function selectAgent(agentCode: string) {
  selectedAgentCode.value = agentCode
  const found = workspace.value?.agents.find((a) => a.agentCode === agentCode)
  if (found?.defaultModelId && workspace.value?.models.some((m) => m.id === found.defaultModelId)) {
    selectedModelId.value = found.defaultModelId
  }
}

function resetConversation() {
  messages.value = []
}

async function sendQuestion(text?: string) {
  const q = (text ?? question.value).trim()
  if (!q || streaming.value) return
  if (!authStore.isAuthenticated) {
    ElMessage.warning('请先登录后使用 AI 助手')
    router.push({ path: '/login', query: { redirect: '/ai' } })
    return
  }
  question.value = ''
  messages.value.push({ role: 'user', content: q })
  messages.value.push({ role: 'assistant', content: '', refs: [] })
  // 关键：获取 Vue 响应式 Proxy 对象，避免直接修改原始字面量导致视图不更新
  const activeIdx = messages.value.length - 1
  streaming.value = true
  scrollToBottom()

  try {
    await streamSsePost(
      '/ai/qa/stream',
      {
        question: q,
        agentCode: selectedAgentCode.value,
        modelId: selectedModelId.value
      },
      (chunk) => {
        messages.value[activeIdx].content += chunk
        scrollToBottom()
      },
      (refs) => {
        messages.value[activeIdx].refs = refs
        scrollToBottom()
      },
      () => {
        streaming.value = false
        scrollToBottom()
      },
      (trace) => {
        messages.value[activeIdx].trace = trace
        scrollToBottom()
      }
    )
  } catch (err) {
    messages.value[activeIdx].content = err instanceof Error ? err.message : '问答服务暂时不可用'
  } finally {
    streaming.value = false
    scrollToBottom()
  }
}

onMounted(async () => {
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
      question.value = route.query.prompt.trim()
    }
  } finally {
    loadingWorkspace.value = false
  }
})
</script>

<template>
  <div class="ji-container ai-workspace-wrap">
    <SectionSubTabs :items="aiTabs" />
    <div class="ai-shell">
      <!-- 紧凑左侧控制栏（1440×900 一屏完整可见 Agent + 模型 + 上下文） -->
      <aside class="ai-sidebar">
        <div class="sb-top">
          <div class="sb-brand">
            <BrandLogo :size="26" :show-badge="false" />
            <strong>职析 AI Agents</strong>
          </div>
          <button type="button" class="new-chat-btn" @click="resetConversation">
            <el-icon><Plus /></el-icon>
            <span>新对话</span>
          </button>
        </div>

        <div class="sb-section">
          <div class="sb-sec-title">专职 Agent</div>
          <el-skeleton v-if="loadingWorkspace" :rows="3" animated />
          <div v-else class="agent-list">
            <button
              v-for="ag in workspace?.agents || []"
              :key="ag.agentCode"
              type="button"
              class="agent-item"
              :class="{ active: selectedAgentCode === ag.agentCode }"
              @click="selectAgent(ag.agentCode)"
            >
              <div class="ag-head">
                <strong>{{ ag.agentName }}</strong>
                <span class="ag-quota">{{ ag.dailyQuota }}/日</span>
              </div>
              <div class="ag-dbs">
                <span v-for="db in ag.allowedDatabases" :key="db" class="db-pill">
                  {{ dbLabels[db] || db }}
                </span>
              </div>
            </button>
          </div>
        </div>

        <div class="sb-section">
          <div class="sb-sec-title">推理模型</div>
          <el-select v-model="selectedModelId" size="default" style="width: 100%" placeholder="选择可用模型">
            <el-option
              v-for="m in workspace?.models || []"
              :key="m.id"
              :label="`${m.name}${m.externalReady ? ' · 云端' : ' · 本地'}`"
              :value="m.id"
            />
          </el-select>
        </div>

        <div v-if="workspace?.userContext" class="ctx-card">
          <div class="ctx-head">
            <span>个人求职上下文</span>
            <button type="button" @click="router.push('/user')">编辑</button>
          </div>
          <div class="ctx-line">
            {{ workspace.userContext.education || '本科' }} · {{ workspace.userContext.major || '未填专业' }}
          </div>
          <div class="ctx-line">
            技能：{{ workspace.userContext.skills?.length ? workspace.userContext.skills.slice(0, 4).join('、') : '暂未填写' }}
          </div>
          <div class="ctx-line">投递看板：{{ workspace.userContext.applicationCount }} 条记录</div>
        </div>
      </aside>

      <!-- 右侧对话舞台 -->
      <main class="ai-stage">
        <header class="stage-head">
          <div class="sh-left">
            <span class="sh-title">{{ currentAgent?.agentName || '校招智能助手' }}</span>
            <span v-if="currentAgent?.allowedDatabases?.length" class="sh-dbs">
              已授权：{{ currentAgent.allowedDatabases.map((d) => dbLabels[d] || d).join(' · ') }}
            </span>
          </div>
          <button v-if="authStore.isAdmin" type="button" class="admin-ai-link" @click="router.push('/admin/ai')">
            <el-icon><Setting /></el-icon>
            <span>模型与库权限</span>
          </button>
        </header>

        <div ref="chatScrollEl" class="stage-messages">
          <div v-if="messages.length === 0" class="welcome-stage">
            <BrandLogo :size="44" :show-badge="false" />
            <h2>{{ currentAgent?.agentName || '职析校招助手' }}</h2>
            <p>{{ currentAgent?.description || '严格基于管理员授权的平台真实数据库作答，附带岗位引用。' }}</p>

            <div class="prompt-grid">
              <button
                v-for="p in currentPrompts"
                :key="p.title"
                type="button"
                class="prompt-card"
                @click="sendQuestion(p.prompt)"
              >
                <strong>{{ p.title }}</strong>
                <span>{{ p.prompt }}</span>
              </button>
            </div>
          </div>

          <template v-else>
            <div v-for="(msg, idx) in messages" :key="idx" class="msg-row" :class="msg.role">
              <div v-if="msg.role === 'user'" class="user-bubble">{{ msg.content }}</div>

              <div v-else class="assistant-bubble">
                <div v-if="msg.trace" class="trace-box">
                  <div class="trace-head">
                    <span>{{ msg.trace.agentName }}</span>
                    <span class="trace-model">{{ msg.trace.modelName }}</span>
                  </div>
                  <div class="trace-steps">
                    <span v-for="(s, si) in msg.trace.steps" :key="si">
                      <el-icon><Check /></el-icon> {{ s }}
                    </span>
                  </div>
                </div>

                <div v-if="msg.content" class="rich-answer" v-html="formatRichMarkdown(msg.content)" />
                <span v-if="streaming && idx === messages.length - 1" class="cursor-blink">▌</span>

                <div v-if="msg.refs && msg.refs.length" class="refs-section">
                  <div class="refs-title">引用真实在招岗位（点击查看详情与投递）：</div>
                  <div class="refs-grid">
                    <div
                      v-for="r in msg.refs"
                      :key="r.id"
                      class="ref-job-card"
                      @click="router.push(`/jobs/${r.id}`)"
                    >
                      <div class="rjc-top">
                        <strong>{{ r.companyName }}</strong>
                        <span>{{ r.salaryRaw || '面议' }}</span>
                      </div>
                      <div class="rjc-title">{{ r.title }}</div>
                      <div class="rjc-meta">{{ r.city || '全国' }} · {{ r.recruitBatch || '校招' }}</div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </template>
        </div>

        <div class="composer-wrap">
          <div class="composer-box">
            <textarea
              v-model="question"
              rows="2"
              class="composer-input"
              :disabled="streaming"
              placeholder="输入校招问题，Enter 发送，Shift + Enter 换行..."
              @keydown.enter.exact.prevent="sendQuestion()"
            />
            <div class="composer-foot">
              <span class="composer-hint">严格基于授权真实库推理 · 结果仅供参考</span>
              <button
                type="button"
                class="send-btn"
                :disabled="streaming || !question.trim()"
                @click="sendQuestion()"
              >
                <span>{{ streaming ? '检索中…' : '发送' }}</span>
                <el-icon v-if="!streaming"><Top /></el-icon>
              </button>
            </div>
          </div>
        </div>
      </main>
    </div>
  </div>
</template>

<style scoped>
.ai-workspace-wrap {
  padding-top: 16px;
  padding-bottom: 28px;
}
.ai-shell {
  display: grid;
  grid-template-columns: 276px minmax(0, 1fr);
  gap: 16px;
  height: calc(100vh - 102px);
  min-height: 580px;
}
.ai-sidebar {
  background: var(--ji-surface);
  border-radius: 18px;
  border: 1px solid var(--ji-border);
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
  overflow-y: auto;
}
.sb-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--ji-border);
}
.sb-brand {
  display: flex;
  align-items: center;
  gap: 8px;
}
.sb-brand strong {
  font-size: 13.5px;
  color: var(--ji-ink);
  white-space: nowrap;
}
.new-chat-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 28px;
  padding: 0 10px;
  border-radius: 8px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
}
.new-chat-btn:hover {
  background: var(--ji-surface-soft);
}
.sb-sec-title {
  font-size: 11px;
  font-weight: 600;
  color: var(--ji-text-tertiary);
  letter-spacing: 0.04em;
  margin-bottom: 6px;
}
.agent-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.agent-item {
  width: 100%;
  text-align: left;
  padding: 9px 11px;
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  cursor: pointer;
  transition: all 0.14s ease;
}
.agent-item:hover {
  background: var(--ji-surface-soft);
}
.agent-item.active {
  background: var(--ji-surface);
  border-color: var(--ji-ink);
}
.ag-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 6px;
  margin-bottom: 5px;
}
.ag-head strong {
  font-size: 12.5px;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ag-quota {
  font-size: 10px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
}
.ag-dbs {
  display: flex;
  flex-wrap: wrap;
  gap: 3px;
}
.db-pill {
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--ji-surface);
  color: var(--ji-text-secondary);
  border: 1px solid var(--ji-border);
}
.ctx-card {
  margin-top: auto;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  font-size: 11.5px;
  color: var(--ji-text-secondary);
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.ctx-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
  color: var(--ji-ink);
  margin-bottom: 2px;
}
.ctx-head button {
  border: 0;
  background: transparent;
  color: var(--ji-data-blue);
  font-size: 11.5px;
  font-weight: 500;
  cursor: pointer;
}

.ai-stage {
  background: var(--ji-surface);
  border-radius: 18px;
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  min-width: 0;
}
.stage-head {
  padding: 12px 20px;
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.sh-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}
.sh-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  white-space: nowrap;
}
.sh-dbs {
  font-size: 12px;
  color: var(--ji-text-tertiary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.admin-ai-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 11px;
  border-radius: 8px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
}
.admin-ai-link:hover {
  background: var(--ji-surface-soft);
}

.stage-messages {
  flex: 1;
  overflow-y: auto;
  padding: 20px 24px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.welcome-stage {
  margin: auto;
  max-width: 660px;
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
}
.welcome-stage h2 {
  margin: 14px 0 6px;
  font-size: 22px;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.welcome-stage p {
  margin: 0 0 24px;
  font-size: 13.5px;
  color: var(--ji-text-secondary);
}
.prompt-grid {
  width: 100%;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}
.prompt-card {
  padding: 14px;
  border-radius: 12px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  text-align: left;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 5px;
  transition: border-color 0.16s ease, background-color 0.16s ease;
}
.prompt-card:hover {
  background: var(--ji-surface-soft);
  border-color: var(--ji-border-strong);
}
.prompt-card strong {
  font-size: 13px;
  color: var(--ji-ink);
}
.prompt-card span {
  font-size: 12px;
  color: var(--ji-text-secondary);
  line-height: 1.5;
}

.msg-row { display: flex; }
.msg-row.user { justify-content: flex-end; }
.user-bubble {
  max-width: 72%;
  padding: 10px 15px;
  border-radius: 14px 14px 4px 14px;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 13.5px;
  line-height: 1.6;
}
.assistant-bubble {
  width: 100%;
  max-width: 92%;
  padding: 16px 18px;
  border-radius: 14px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
}
.trace-box {
  padding: 9px 12px;
  border-radius: 10px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  margin-bottom: 12px;
}
.trace-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  font-weight: 600;
  color: var(--ji-ink);
  margin-bottom: 5px;
}
.trace-model {
  padding: 1px 7px;
  border-radius: 5px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
  font-size: 11px;
}
.trace-steps {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 11.5px;
  color: var(--ji-text-secondary);
}
.trace-steps span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.rich-answer {
  font-size: 13.5px;
  line-height: 1.75;
  color: var(--ji-ink);
}
.rich-answer :deep(h4) { margin: 10px 0 5px; font-size: 14.5px; }
.rich-answer :deep(ul) { margin: 5px 0; padding-left: 18px; }
.rich-answer :deep(code) { padding: 1px 5px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-ink); font-size: 12px; }
.cursor-blink { color: var(--ji-ink); font-weight: 700; }

.refs-section {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--ji-border);
}
.refs-title {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--ji-text-tertiary);
  margin-bottom: 8px;
}
.refs-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 8px;
}
.ref-job-card {
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  cursor: pointer;
  min-width: 0;
}
.ref-job-card:hover { border-color: var(--ji-ink); }
.rjc-top { display: flex; justify-content: space-between; gap: 6px; font-size: 12px; margin-bottom: 3px; }
.rjc-top strong { color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rjc-top span { color: var(--ji-emerald); font-weight: 600; white-space: nowrap; }
.rjc-title { font-size: 12px; color: var(--ji-text-secondary); margin-bottom: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.rjc-meta { font-size: 11px; color: var(--ji-text-tertiary); }

.composer-wrap { padding: 12px 20px 16px; border-top: 1px solid var(--ji-border); }
.composer-box { padding: 10px 14px; border-radius: 14px; background: var(--ji-bg); border: 1px solid var(--ji-border-strong); }
.composer-input { width: 100%; border: 0; outline: none; resize: none; background: transparent; font-family: inherit; font-size: 13.5px; color: var(--ji-ink); }
.composer-foot { display: flex; justify-content: space-between; align-items: center; margin-top: 6px; }
.composer-hint { font-size: 11px; color: var(--ji-text-tertiary); }
.send-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 14px;
  border-radius: 8px;
  border: 0;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}
.send-btn:disabled { opacity: 0.45; cursor: not-allowed; }

@media (max-width: 960px) {
  .ai-shell, .prompt-grid { grid-template-columns: 1fr; height: auto; }
}
</style>
