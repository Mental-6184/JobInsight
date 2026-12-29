<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Delete, CopyDocument, Search, MagicStick } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { searchJobsApi } from '@/api/job'
import { getWorkspaceDocApi, saveWorkspaceDocApi } from '@/api/content'
import type { JobVO } from '@/types/api'
import SectionSubTabs from '@/components/SectionSubTabs.vue'
import SpringTagInput from '@/components/ui/SpringTagInput.vue'
import RollingNumber from '@/components/ui/RollingNumber.vue'

interface ResumeVersion {
  id: string
  name: string
  targetRole: string
  targetCities: string[]
  education: string
  expectedSalaryK: number
  skills: string[]
  highlights: string
  summary: string
  updatedAt: string
}

const STORAGE_KEY = 'ji_resume_studio_v1'
const router = useRouter()

const aiTabs = [
  { label: 'AI 对话', to: '/ai' },
  { label: '简历工坊', to: '/resume', badge: 'NEW' }
]

const SKILL_BANK = [
  'Java', 'Spring Boot', 'MySQL', 'Redis', 'Vue', 'TypeScript', 'Python',
  'Go', 'C++', 'SQL', 'PyTorch', 'LLM / 大模型', 'Docker', 'Kubernetes',
  '数据分析', 'Excel', '产品设计', '用户研究', '公文写作', '行测申论'
]

const CITY_OPTIONS = ['北京', '上海', '深圳', '杭州', '广州', '成都', '南京', '武汉', '西安', '苏州', '合肥', '重庆']

const defaultResumes: ResumeVersion[] = [
  {
    id: 'res-java',
    name: 'Java 后端研发版',
    targetRole: '后端开发工程师',
    targetCities: ['北京', '杭州', '上海'],
    education: '本科',
    expectedSalaryK: 16,
    skills: ['Java', 'Spring Boot', 'MySQL', 'Redis', 'Docker'],
    highlights: '主导校招聚合平台后端开发，完成多源飞书数据清洗与 JWT/RBAC 权限治理，接口 QPS 提升 2.4 倍。',
    summary: '计算机相关专业应届生，具备扎实的 Java/数据库基础与全栈项目落地经验。',
    updatedAt: new Date().toISOString().slice(0, 10)
  },
  {
    id: 'res-soe',
    name: '央国企 / 银行管培版',
    targetRole: '信息科技 / 综合管培',
    targetCities: ['北京', '南京', '武汉'],
    education: '本科',
    expectedSalaryK: 12,
    skills: ['Python', 'SQL', '数据分析', 'Excel', '公文写作'],
    highlights: '参与校园大数据分析竞赛获奖，熟悉数据可视化与项目文档撰写，具备良好沟通协作能力。',
    summary: '学习能力强、踏实稳重，关注央国企信息科技与数字化转型方向。',
    updatedAt: new Date().toISOString().slice(0, 10)
  }
]

function loadResumes(): ResumeVersion[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed) && parsed.length) return parsed
    }
  } catch {
    // ignore
  }
  return defaultResumes.map((r) => ({ ...r, skills: [...r.skills], targetCities: [...r.targetCities] }))
}

const resumes = ref<ResumeVersion[]>(loadResumes())
const activeId = ref(resumes.value[0]?.id || '')
const isDraggingFile = ref(false)
const uploadedFileState = ref<{ name: string; status: 'idle' | 'parsing' | 'done' }>({
  name: '',
  status: 'idle'
})
const fileInputRef = ref<HTMLInputElement | null>(null)

async function parseResumeFile(file: File) {
  if (!activeResume.value) return
  uploadedFileState.value = { name: file.name, status: 'parsing' }
  try {
    const text = await file.text()
    const lower = text.toLowerCase()
    const foundSkills = SKILL_BANK.filter((sk) => lower.includes(sk.toLowerCase().split(' / ')[0]))
    if (foundSkills.length) {
      const merged = Array.from(new Set([...activeResume.value.skills, ...foundSkills]))
      activeResume.value.skills = merged
    }
    const cleanExcerpt = text.replace(/\r/g, '').trim().slice(0, 600)
    if (cleanExcerpt && !activeResume.value.highlights.includes(cleanExcerpt.slice(0, 30))) {
      activeResume.value.highlights = activeResume.value.highlights
        ? `${activeResume.value.highlights}\n\n${cleanExcerpt}`
        : cleanExcerpt
    }
    uploadedFileState.value = { name: file.name, status: 'done' }
    ElMessage.success(
      foundSkills.length
        ? `已解析「${file.name}」，自动提取 ${foundSkills.length} 项技能关键词`
        : `已导入「${file.name}」内容至项目亮点`
    )
  } catch {
    uploadedFileState.value = { name: '', status: 'idle' }
    ElMessage.error('读取文件失败，请上传 UTF-8 编码的 .txt 或 .md 简历文件')
  }
}

function onFileDrop(e: DragEvent) {
  isDraggingFile.value = false
  const file = e.dataTransfer?.files?.[0]
  if (file) parseResumeFile(file)
}

function onFilePicked(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (file) parseResumeFile(file)
  input.value = ''
}

// 右侧岗位检索与一键诊断
const jobQuery = ref('')
const jobResults = ref<JobVO[]>([])
const loadingJobs = ref(false)
const selectedJob = ref<JobVO | null>(null)

const activeResume = computed(() => resumes.value.find((r) => r.id === activeId.value) || resumes.value[0])

function createResume() {
  const id = `res-${Date.now()}`
  resumes.value.push({
    id,
    name: `新简历版本 ${resumes.value.length + 1}`,
    targetRole: '',
    targetCities: ['北京'],
    education: '本科',
    expectedSalaryK: 15,
    skills: ['Python', 'SQL'],
    highlights: '',
    summary: '',
    updatedAt: new Date().toISOString().slice(0, 10)
  })
  activeId.value = id
}

function duplicateResume() {
  if (!activeResume.value) return
  const id = `res-${Date.now()}`
  resumes.value.push({
    ...activeResume.value,
    id,
    name: `${activeResume.value.name} (副本)`,
    skills: [...activeResume.value.skills],
    targetCities: [...activeResume.value.targetCities],
    updatedAt: new Date().toISOString().slice(0, 10)
  })
  activeId.value = id
  ElMessage.success('已复制简历版本')
}

function deleteResume(id: string) {
  if (resumes.value.length <= 1) {
    ElMessage.warning('至少保留一份简历')
    return
  }
  resumes.value = resumes.value.filter((r) => r.id !== id)
  if (activeId.value === id) activeId.value = resumes.value[0].id
}

function toggleSkill(skill: string) {
  if (!activeResume.value) return
  const idx = activeResume.value.skills.indexOf(skill)
  if (idx >= 0) activeResume.value.skills.splice(idx, 1)
  else activeResume.value.skills.push(skill)
}

function toggleCity(city: string) {
  if (!activeResume.value) return
  const idx = activeResume.value.targetCities.indexOf(city)
  if (idx >= 0) activeResume.value.targetCities.splice(idx, 1)
  else activeResume.value.targetCities.push(city)
}

async function fetchJobs() {
  loadingJobs.value = true
  try {
    const res = await searchJobsApi({
      keyword: jobQuery.value.trim() || undefined,
      status: 'ACTIVE',
      page: 1,
      size: 12,
      sortBy: 'verified_desc'
    })
    jobResults.value = res.records
    if (res.records.length && (!selectedJob.value || !res.records.some((j) => j.id === selectedJob.value?.id))) {
      selectedJob.value = res.records[0]
    }
  } finally {
    loadingJobs.value = false
  }
}

const EDU_RANK: Record<string, number> = { 不限: 0, 大专: 1, 本科: 2, 硕士: 3, 博士: 4 }

const diagnostic = computed(() => {
  const r = activeResume.value
  const j = selectedJob.value
  if (!r || !j) return null

  const jobBlob = `${j.title || ''} ${j.companyName || ''} ${j.category || ''} ${j.majorReq || ''} ${(j.skills || []).join(' ')}`.toLowerCase()
  const resumeSkillsLower = r.skills.map((s) => s.toLowerCase())

  const expectedKeywords = SKILL_BANK.filter((sk) => {
    const base = sk.toLowerCase().split(' / ')[0]
    return jobBlob.includes(base)
  })

  const targetKeywords = expectedKeywords.length
    ? expectedKeywords
    : jobBlob.includes('算法') || jobBlob.includes('ai') || jobBlob.includes('大模型')
      ? ['Python', 'PyTorch', 'LLM / 大模型', 'SQL']
      : jobBlob.includes('前端')
        ? ['Vue', 'TypeScript', 'SQL']
        : jobBlob.includes('数据') || jobBlob.includes('分析')
          ? ['SQL', 'Python', '数据分析', 'Excel']
          : ['Java', 'Spring Boot', 'MySQL', 'Redis']

  const matchedSkills = targetKeywords.filter((k) => {
    const kLow = k.toLowerCase().split(' / ')[0]
    return resumeSkillsLower.some((rs) => rs.includes(kLow) || kLow.includes(rs))
  })
  const missingSkills = targetKeywords.filter((k) => !matchedSkills.includes(k))
  const skillScore = Math.round((matchedSkills.length / Math.max(1, targetKeywords.length)) * 50)

  const reqEduText = j.educationReq || '本科'
  let reqRank = 2
  if (reqEduText.includes('博士')) reqRank = 4
  else if (reqEduText.includes('硕士') || reqEduText.includes('研')) reqRank = 3
  else if (reqEduText.includes('大专') || reqEduText.includes('专科')) reqRank = 1
  else if (reqEduText.includes('不限')) reqRank = 0
  const userRank = EDU_RANK[r.education] ?? 2
  const eduPass = userRank >= reqRank
  const eduScore = eduPass ? 20 : 8

  const cityStr = j.city || '全国'
  const cityPass = cityStr.includes('全国') || r.targetCities.some((c) => cityStr.includes(c))
  const cityScore = cityPass ? 15 : 6

  const highlightBonus = r.highlights.length >= 25 ? 15 : r.highlights.length >= 10 ? 9 : 4
  const totalScore = Math.min(100, skillScore + eduScore + cityScore + highlightBonus)

  const tips: string[] = []
  if (missingSkills.length) {
    tips.push(`建议在「项目亮点」中补充并量化：${missingSkills.join('、')} 的实际使用场景与成果数据。`)
  }
  if (!eduPass) {
    tips.push(`该岗位要求「${reqEduText}」，当前学历为「${r.education}」，可重点突出竞赛/实习/工程成果。`)
  }
  if (!cityPass) {
    tips.push(`目标城市（${r.targetCities.join('/') || '未填'}）与岗位地点（${cityStr}）不完全重合，投递时可补充迁居意愿说明。`)
  }
  if (r.highlights.length < 30) {
    tips.push('建议用 STAR 法则重写核心经历，加入量化指标（如响应时间降低 X%、准确率提升 Y%）。')
  }
  if (!tips.length) {
    tips.push('当前简历与岗位核心维度高度契合，建议点击下方按钮发送到 AI 助手生成定制自我介绍。')
  }

  const ringRadius = 36
  const ringCirc = 2 * Math.PI * ringRadius
  const ringOffset = ringCirc * (1 - totalScore / 100)

  return {
    totalScore,
    ringCirc,
    ringOffset,
    skillScore,
    eduScore,
    cityScore,
    highlightBonus,
    matchedSkills,
    missingSkills,
    eduPass,
    cityPass,
    dims: [
      { label: '技能关键词', val: skillScore, max: 50, ok: skillScore >= 30 },
      { label: '学历门槛', val: eduScore, max: 20, ok: eduPass },
      { label: '城市预期', val: cityScore, max: 15, ok: cityPass },
      { label: '亮点详实度', val: highlightBonus, max: 15, ok: highlightBonus >= 12 }
    ],
    tips
  }
})

function sendToAiPolish() {
  if (!activeResume.value || !selectedJob.value) return
  const prompt = `请使用简历诊断模式帮我润色「${activeResume.value.name}」以投递「${selectedJob.value.companyName} - ${selectedJob.value.title}」(${selectedJob.value.city || '全国'})。我当前技能：${activeResume.value.skills.join('、')}；经历亮点：${activeResume.value.highlights || '暂无'}。请指出最需要改写的 3 个地方并给出 STAR 句式范例。`
  router.push({ path: '/ai', query: { prompt, autoSend: '1' } })
}

let syncTimer: number | null = null
let cloudHydrated = false

watch(
  resumes,
  (val) => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(val))
    } catch {
      // ignore
    }
    if (!cloudHydrated) return
    if (syncTimer) window.clearTimeout(syncTimer)
    syncTimer = window.setTimeout(() => {
      saveWorkspaceDocApi('RESUME_STUDIO', JSON.stringify(val)).catch(() => {})
    }, 1000)
  },
  { deep: true }
)

async function hydrateCloudResumes() {
  try {
    const doc = await getWorkspaceDocApi('RESUME_STUDIO')
    if (doc?.contentJson) {
      const parsed = JSON.parse(doc.contentJson)
      if (Array.isArray(parsed) && parsed.length) {
        resumes.value = parsed
        activeId.value = parsed[0].id
      }
    } else if (resumes.value.length) {
      saveWorkspaceDocApi('RESUME_STUDIO', JSON.stringify(resumes.value)).catch(() => {})
    }
  } catch {
    // ignore offline
  } finally {
    cloudHydrated = true
  }
}

onMounted(() => {
  fetchJobs()
  hydrateCloudResumes()
})
</script>

<template>
  <div class="ji-container resume-page">
    <SectionSubTabs :items="aiTabs" />

    <header class="rs-header">
      <div class="rs-head-copy">
        <span class="eyebrow">RESUME STUDIO &amp; JOB DIAGNOSTIC</span>
        <h1>简历工坊与岗位一键诊断</h1>
        <p>维护多方向简历版本（研发 / 国央企 / 算法），选择任意真实在招岗位即时计算匹配缺口与改写建议。</p>
      </div>
      <div class="rs-head-actions">
        <button type="button" class="rs-btn ghost" @click="duplicateResume">
          <el-icon><CopyDocument /></el-icon><span>复制当前版本</span>
        </button>
        <button type="button" class="rs-btn primary" @click="createResume">
          <el-icon><Plus /></el-icon><span>新建简历版本</span>
        </button>
      </div>
    </header>

    <!-- 多版本切换条 -->
    <div class="ver-strip">
      <button
        v-for="ver in resumes"
        :key="ver.id"
        type="button"
        class="ver-pill"
        :class="{ active: activeId === ver.id }"
        @click="activeId = ver.id"
      >
        <span class="ver-dot" />
        <span class="ver-name">{{ ver.name }}</span>
        <small>{{ ver.skills.length }} 项技能</small>
      </button>
    </div>

    <!-- 主工作台：严格 minmax(0, ...) 防止长文本撑破两栏 -->
    <div class="rs-layout">
      <!-- 左侧：结构化简历编辑器 -->
      <section v-if="activeResume" class="rs-card editor-card">
        <div class="card-head">
          <div>
            <h3>编辑简历版本</h3>
            <p class="card-sub">所有改动自动保存在当前浏览器</p>
          </div>
          <button type="button" class="del-link" @click="deleteResume(activeResume.id)">
            <el-icon><Delete /></el-icon><span>删除</span>
          </button>
        </div>

        <div class="form-section">
          <div class="sec-label">基础定位</div>
          <div class="f-row">
            <div class="f-item">
              <label>版本名称</label>
              <el-input v-model="activeResume.name" placeholder="如：Java 后端研发版" />
            </div>
            <div class="f-item">
              <label>目标岗位方向</label>
              <el-input v-model="activeResume.targetRole" placeholder="如：后端开发工程师" />
            </div>
          </div>
          <div class="f-row">
            <div class="f-item">
              <label>学历背景</label>
              <el-select v-model="activeResume.education" style="width: 100%">
                <el-option v-for="e in ['大专', '本科', '硕士', '博士']" :key="e" :label="e" :value="e" />
              </el-select>
            </div>
            <div class="f-item">
              <label>期望月薪 (K)</label>
              <el-input-number v-model="activeResume.expectedSalaryK" :min="5" :max="60" controls-position="right" style="width: 100%" />
            </div>
          </div>
        </div>

        <div class="form-section">
          <div class="sec-label">意向城市 <small>（已选 {{ activeResume.targetCities.length }}）</small></div>
          <div class="chip-grid">
            <button
              v-for="c in CITY_OPTIONS"
              :key="c"
              type="button"
              class="chip"
              :class="{ active: activeResume.targetCities.includes(c) }"
              @click="toggleCity(c)"
            >
              {{ c }}
            </button>
          </div>
        </div>

        <div class="form-section">
          <div class="sec-label">核心技能栈 <small>（已选 {{ activeResume.skills.length }}）</small></div>
          <div class="chip-grid">
            <button
              v-for="sk in SKILL_BANK"
              :key="sk"
              type="button"
              class="chip skill"
              :class="{ active: activeResume.skills.includes(sk) }"
              @click="toggleSkill(sk)"
            >
              {{ sk }}
            </button>
          </div>
          <div class="custom-skill-row">
            <SpringTagInput
              v-model="activeResume.skills"
              placeholder="输入自定义技能按回车"
              add-label="自定义技能"
              :max="24"
            />
          </div>
        </div>

        <div class="form-section">
          <div class="sec-label">经历与优势</div>
          <div
            class="drop-upload-zone"
            :class="{ dragging: isDraggingFile }"
            @dragover.prevent="isDraggingFile = true"
            @dragleave="isDraggingFile = false"
            @drop.prevent="onFileDrop"
            @click="fileInputRef?.click()"
          >
            <input
              ref="fileInputRef"
              type="file"
              accept=".txt,.md,.markdown"
              style="display: none"
              @change="onFilePicked"
            />
            <div class="duz-title">拖拽简历文件到此处，或点击上传</div>
            <div class="duz-sub">支持 .md / .txt 纯文本简历，自动识别技能栈并填充到亮点</div>
          </div>
          <div v-if="uploadedFileState.name" class="upload-state-bar" :class="uploadedFileState.status">
            <span class="usb-name">{{ uploadedFileState.name }}</span>
            <span class="usb-badge">
              {{ uploadedFileState.status === 'parsing' ? '解析中...' : '✓ 已导入' }}
            </span>
          </div>
          <div class="f-item">
            <label>核心项目 / 实习亮点（建议用 STAR + 量化数据）</label>
            <el-input v-model="activeResume.highlights" type="textarea" :rows="4" placeholder="描述关键产出、技术栈与量化结果..." />
          </div>
          <div class="f-item">
            <label>一句话自我优势</label>
            <el-input v-model="activeResume.summary" type="textarea" :rows="2" />
          </div>
        </div>
      </section>

      <!-- 右侧：真实岗位一键诊断台 -->
      <section class="rs-card diag-panel">
        <div class="card-head">
          <div>
            <h3>选择真实岗位一键诊断</h3>
            <p class="card-sub">实时拉取在招库，逐维计算匹配度</p>
          </div>
          <span class="live-chip">{{ jobResults.length }} 条候选</span>
        </div>

        <div class="job-search-row">
          <el-input
            v-model="jobQuery"
            placeholder="搜企业或岗位，如：华为 / 银行 / Java"
            clearable
            @keyup.enter="fetchJobs"
          >
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
          <button type="button" class="search-mini-btn" :disabled="loadingJobs" @click="fetchJobs">
            {{ loadingJobs ? '搜索中' : '检索' }}
          </button>
        </div>

        <div class="job-pick-list">
          <button
            v-for="job in jobResults"
            :key="job.id"
            type="button"
            class="jp-row"
            :class="{ active: selectedJob?.id === job.id }"
            @click="selectedJob = job"
          >
            <div class="jp-copy">
              <strong class="jp-comp">{{ job.companyName }}</strong>
              <small class="jp-title">{{ job.title }}</small>
            </div>
            <span class="jp-city">{{ job.city || '全国' }}</span>
          </button>
        </div>

        <!-- 诊断结果仪表盘 -->
        <div v-if="diagnostic && selectedJob" class="diag-console">
          <div class="dc-target">
            <span>当前诊断岗位</span>
            <strong>{{ selectedJob.companyName }} · {{ selectedJob.city || '全国' }}</strong>
          </div>

          <div class="dc-score-row">
            <div class="dc-ring-wrap">
              <svg viewBox="0 0 88 88" class="dc-ring-svg">
                <circle cx="44" cy="44" r="36" class="ring-track" />
                <circle
                  cx="44"
                  cy="44"
                  r="36"
                  class="ring-fill"
                  :stroke-dasharray="diagnostic.ringCirc"
                  :stroke-dashoffset="diagnostic.ringOffset"
                />
              </svg>
              <div class="dc-ring-val">
                <strong><RollingNumber :value="diagnostic.totalScore" /></strong>
                <small>匹配分</small>
              </div>
            </div>

            <div class="dc-bars">
              <div v-for="d in diagnostic.dims" :key="d.label" class="dc-bar-item">
                <div class="dc-bar-head">
                  <span>{{ d.label }}</span>
                  <b :class="{ warn: !d.ok }">{{ d.val }}/{{ d.max }}</b>
                </div>
                <div class="dc-bar-track">
                  <i :class="{ warn: !d.ok }" :style="{ width: `${Math.round((d.val / d.max) * 100)}%` }" />
                </div>
              </div>
            </div>
          </div>

          <div class="dc-skills">
            <div class="ds-box">
              <label>已命中技能</label>
              <div class="ds-tags">
                <span v-for="s in diagnostic.matchedSkills" :key="s" class="dt ok">✓ {{ s }}</span>
                <span v-if="!diagnostic.matchedSkills.length" class="dt muted">暂无直接命中</span>
              </div>
            </div>
            <div class="ds-box">
              <label>建议补充 / 突出</label>
              <div class="ds-tags">
                <span v-for="s in diagnostic.missingSkills" :key="s" class="dt miss">+ {{ s }}</span>
                <span v-if="!diagnostic.missingSkills.length" class="dt ok">已覆盖关键技能</span>
              </div>
            </div>
          </div>

          <div class="dc-tips">
            <strong>改写与投递建议</strong>
            <ul>
              <li v-for="(t, i) in diagnostic.tips" :key="i">{{ t }}</li>
            </ul>
          </div>

          <button type="button" class="ai-polish-btn" @click="sendToAiPolish">
            <el-icon><MagicStick /></el-icon>
            <span>发送到 AI 助手深度润色此简历 ↗</span>
          </button>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.resume-page { padding-top: 28px; padding-bottom: 84px; }

.drop-upload-zone {
  padding: 16px;
  border-radius: 8px;
  border: 1.5px dashed var(--ji-border-strong, #d5d2c5);
  background: var(--ji-bg-subtle, #faf9f5);
  text-align: center;
  cursor: pointer;
  margin-bottom: 12px;
  transition: border-color 0.18s ease, background-color 0.18s ease, transform 0.2s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}
.drop-upload-zone:hover,
.drop-upload-zone.dragging {
  border-color: var(--ji-accent, #c96442);
  background: rgba(201, 100, 66, 0.04);
  transform: scale(1.01);
}
.duz-title { font-size: 13px; font-weight: 600; color: var(--ji-ink, #141413); }
.duz-sub { font-size: 12px; color: var(--ji-ink-muted, #87867f); margin-top: 3px; }
.upload-state-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  border-radius: 7px;
  border: 1px solid var(--ji-border, #e8e6dc);
  background: #ffffff;
  font-size: 12.5px;
  margin-bottom: 12px;
  transition: border-color 0.2s ease, background-color 0.2s ease;
}
.upload-state-bar.done {
  border-color: rgba(43, 107, 86, 0.35);
  background: rgba(43, 107, 86, 0.06);
}
.usb-name { font-family: var(--ji-font-mono, 'JetBrains Mono', monospace); color: var(--ji-ink, #141413); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.usb-badge { font-weight: 600; color: var(--ji-emerald, #2b6b56); flex-shrink: 0; margin-left: 8px; }

.rs-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 18px;
  flex-wrap: wrap;
  padding-bottom: 22px;
  border-bottom: 1px solid var(--ji-border);
  margin-bottom: 22px;
}
.rs-head-copy { min-width: 0; }
.eyebrow {
  display: block;
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--ji-accent);
  margin-bottom: 6px;
}
.rs-header h1 {
  margin: 0 0 8px;
  font-family: var(--ji-font-serif);
  font-size: 34px;
  font-weight: 500;
  letter-spacing: -0.025em;
  color: var(--ji-ink);
  line-height: 1.15;
}
.rs-header p {
  margin: 0;
  font-size: 14.5px;
  color: var(--ji-text-secondary);
}
.rs-head-actions { display: flex; gap: 10px; flex-shrink: 0; }
.rs-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 40px;
  padding: 0 18px;
  border-radius: 6px;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}
.rs-btn.ghost { background: #ffffff; border: 1px solid var(--ji-border-strong); color: var(--ji-ink); }
.rs-btn.ghost:hover { background: var(--ji-surface-soft); }
.rs-btn.primary { background: var(--ji-ink); border: 0; color: #faf9f5; }
.rs-btn.primary:hover { background: var(--ji-accent); }

/* 细线目录页签（去药丸） */
.ver-strip {
  display: flex;
  gap: 20px;
  flex-wrap: wrap;
  border-bottom: 1px solid var(--ji-border);
  margin-bottom: 22px;
}
.ver-pill {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 10px 2px 12px;
  border: 0;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: color 0.15s ease;
}
.ver-dot { display: none; }
.ver-pill small { font-family: var(--ji-font-mono); font-size: 12px; color: var(--ji-text-tertiary); }
.ver-pill:hover { color: var(--ji-ink); }
.ver-pill.active { color: var(--ji-ink); font-weight: 600; }
.ver-pill.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  background: var(--ji-ink);
}
.ver-pill.active small { color: var(--ji-accent); }

.rs-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.06fr) minmax(0, 0.94fr);
  gap: 24px;
  align-items: start;
}
.rs-card {
  min-width: 0;
  overflow: hidden;
  padding: 28px 30px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.diag-panel { position: sticky; top: 80px; }

.card-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--ji-border);
}
.card-head h3 { margin: 0 0 3px; font-size: 18px; font-weight: 600; color: var(--ji-ink); }
.card-sub { margin: 0; font-size: 13px; color: var(--ji-text-tertiary); }
.live-chip {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
  white-space: nowrap;
  flex-shrink: 0;
  font-variant-numeric: tabular-nums;
}
.del-link {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 11px;
  border-radius: 6px;
  border: 1px solid rgba(185, 28, 28, 0.22);
  background: #fef2f2;
  color: #b91c1c;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}

.form-section {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-bottom: 18px;
  border-bottom: 1px solid var(--ji-border);
}
.form-section:last-child { padding-bottom: 0; border-bottom: 0; }
.sec-label {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  display: flex;
  align-items: center;
  gap: 8px;
}
.sec-label small { font-weight: 400; color: var(--ji-text-tertiary); font-size: 12.5px; }

.f-row { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 14px; }
.f-item { min-width: 0; }
.f-item label {
  display: block;
  font-size: 13px;
  color: var(--ji-text-secondary);
  margin-bottom: 6px;
}

.chip-grid { display: flex; flex-wrap: wrap; gap: 7px; }
.chip {
  padding: 6px 12px;
  border-radius: 4px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease;
}
.chip:hover { border-color: var(--ji-border-strong); color: var(--ji-ink); background: #ffffff; }
.chip.active { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }
.chip.skill.active { background: var(--ji-accent); color: #ffffff; border-color: var(--ji-accent); }

.custom-skill-row { display: flex; gap: 8px; }
.add-mini-btn {
  padding: 0 16px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}
.add-mini-btn:hover { background: var(--ji-ink); color: #faf9f5; }

.job-search-row { display: flex; gap: 8px; min-width: 0; }
.search-mini-btn {
  height: 36px;
  padding: 0 18px;
  border-radius: 6px;
  border: 0;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}
.search-mini-btn:hover { background: var(--ji-accent); }

.job-pick-list {
  display: flex;
  flex-direction: column;
  gap: 7px;
  max-height: 290px;
  overflow-y: auto;
  padding-right: 4px;
}
.jp-row {
  width: 100%;
  min-width: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 11px 14px;
  border-radius: 6px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.jp-row:hover { border-color: var(--ji-border-strong); background: #ffffff; }
.jp-row.active { border-color: var(--ji-accent); background: var(--ji-accent-soft); }
.jp-copy { min-width: 0; overflow: hidden; }
.jp-comp {
  display: block;
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  margin-bottom: 2px;
}
.jp-title {
  display: block;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.jp-city {
  font-size: 12px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  background: #ffffff;
  border: 1px solid var(--ji-border);
  padding: 2px 8px;
  border-radius: 4px;
  white-space: nowrap;
  flex-shrink: 0;
}

/* 右侧高对比暗黑诊断控制台 */
.diag-console {
  padding: 24px;
  border-radius: 10px;
  background: #141413;
  color: #faf9f5;
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.dc-target {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  padding-bottom: 12px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
  font-size: 12.5px;
  color: #a8a69e;
}
.dc-target strong {
  color: #faf9f5;
  font-size: 14px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.dc-score-row {
  display: grid;
  grid-template-columns: 118px minmax(0, 1fr);
  gap: 22px;
  align-items: center;
}
.dc-ring-wrap { position: relative; width: 116px; height: 116px; }
.dc-ring-svg { width: 116px; height: 116px; transform: rotate(-90deg); }
.ring-track { fill: none; stroke: rgba(255, 255, 255, 0.12); stroke-width: 7; }
.ring-fill {
  fill: none;
  stroke: #f4b084;
  stroke-width: 7;
  stroke-linecap: butt;
  transition: stroke-dashoffset 0.45s cubic-bezier(0.22, 1, 0.36, 1);
}
.dc-ring-val {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}
.dc-ring-val strong { font-size: 40px; font-weight: 600; letter-spacing: -0.03em; line-height: 1; color: #f4b084; font-variant-numeric: tabular-nums; }
.dc-ring-val small { font-size: 12px; color: #c2bfb6; margin-top: 4px; }

.dc-bars { display: flex; flex-direction: column; gap: 10px; min-width: 0; }
.dc-bar-head { display: flex; justify-content: space-between; font-size: 12.5px; margin-bottom: 4px; }
.dc-bar-head span { color: #c2bfb6; }
.dc-bar-head b { font-family: var(--ji-font-mono); color: #faf9f5; font-variant-numeric: tabular-nums; }
.dc-bar-head b.warn { color: #f4b084; }
.dc-bar-track { height: 6px; border-radius: 2px; background: rgba(255, 255, 255, 0.12); overflow: hidden; }
.dc-bar-track i { display: block; height: 100%; border-radius: 2px; background: #faf9f5; transition: width 0.35s ease; }
.dc-bar-track i.warn { background: #c96442; }

.dc-skills { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 12px; }
.ds-box { padding: 12px 14px; border-radius: 8px; background: #1e1d1b; border: 1px solid rgba(255, 255, 255, 0.08); }
.ds-box label { display: block; font-size: 12px; color: #a8a69e; margin-bottom: 8px; }
.ds-tags { display: flex; flex-wrap: wrap; gap: 6px; }
.dt { font-size: 12px; font-weight: 500; padding: 3px 8px; border-radius: 4px; }
.dt.ok { background: rgba(250, 249, 245, 0.14); color: #faf9f5; }
.dt.miss { background: rgba(201, 100, 66, 0.26); color: #f4b084; }
.dt.muted { background: rgba(255, 255, 255, 0.08); color: #a8a69e; }

.dc-tips { padding: 14px 16px; border-radius: 8px; background: #1e1d1b; }
.dc-tips strong { display: block; font-size: 13px; color: #f4b084; margin-bottom: 6px; }
.dc-tips ul { margin: 0; padding-left: 18px; font-size: 13px; color: #d6d4cd; line-height: 1.7; }

.ai-polish-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 44px;
  border-radius: 6px;
  border: 0;
  background: var(--ji-accent);
  color: #ffffff;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease;
}
.ai-polish-btn:hover { background: var(--ji-accent-dark); }

@media (max-width: 1024px) {
  .rs-layout, .dc-skills, .f-row { grid-template-columns: 1fr; }
  .diag-panel { position: static; }
}
</style>
