<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import {
  adminCreateJobApi,
  adminDeleteJobApi,
  adminEnrichJobLinkApi,
  adminExportJobsCsvApi,
  adminGetJobApi,
  adminListJobsApi,
  adminParseJobUrlApi,
  adminUpdateJobApi,
  adminUpdateJobStatusApi
} from '@/api/admin'
import type { JobSaveDTO, JobVO } from '@/types/api'
import { ElMessage, ElMessageBox } from 'element-plus'

const jobs = ref<JobVO[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const filters = reactive({
  keyword: '',
  recruitBatch: '',
  publishDateFrom: ''
})

// 录入/编辑抽屉
const drawerOpen = ref(false)
const editingId = ref<number | null>(null)
const saving = ref(false)
const parsing = ref(false)
const enrichingId = ref<number | null>(null)

const parseUrlInput = ref('')
const parseRawText = ref('')
const skillsText = ref('')

const highlightPresets = ['免笔试', '六险二金', '五险一金', '解决户口', '人才补贴', '周末双休', '加班少', '国企稳定', '事业编', '包吃住', '年终奖']

function createEmptyForm(): JobSaveDTO {
  return {
    companyName: '',
    industry: '',
    companyType: '民营企业',
    companyScale: '1000人以上',
    companyWebsite: '',
    title: '',
    category: '',
    recruitType: '校招全职',
    recruitBatch: '27届秋招',
    targetGradYears: '2027届',
    province: '',
    city: '',
    district: '',
    rawLocation: '',
    salaryRaw: '',
    educationReq: '本科',
    experienceReq: '应届生',
    majorReq: '',
    headcount: '',
    publishDate: new Date().toISOString().slice(0, 10),
    deadlineRaw: '',
    referralCode: '',
    applyMethod: '',
    applyUrl: '',
    announcementUrl: '',
    highlights: '',
    bonusPoints: '',
    jdClean: '',
    status: 'ACTIVE',
    auditStatus: 'APPROVED',
    linkParseStatus: 'NONE',
    skills: []
  }
}

const form = reactive<JobSaveDTO>(createEmptyForm())

async function load() {
  loading.value = true
  try {
    const res = await adminListJobsApi({
      keyword: filters.keyword || undefined,
      recruitBatch: filters.recruitBatch || undefined,
      publishDateFrom: filters.publishDateFrom || undefined,
      page: page.value,
      size: 15
    })
    jobs.value = res.records
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, createEmptyForm())
  parseUrlInput.value = ''
  parseRawText.value = ''
  skillsText.value = ''
  drawerOpen.value = true
}

async function openEdit(id: number) {
  editingId.value = id
  parseUrlInput.value = ''
  parseRawText.value = ''
  const data = await adminGetJobApi(id)
  Object.assign(form, createEmptyForm(), data)
  skillsText.value = (data.skills || []).join(', ')
  parseUrlInput.value = data.announcementUrl || data.applyUrl || ''
  drawerOpen.value = true
}

async function handleSmartParse() {
  if (!parseUrlInput.value.trim() && !parseRawText.value.trim()) {
    ElMessage.warning('请先输入招聘链接或粘贴招聘推文文本')
    return
  }
  parsing.value = true
  try {
    const parsed = await adminParseJobUrlApi({
      url: parseUrlInput.value.trim() || undefined,
      rawText: parseRawText.value.trim() || undefined
    })
    // 智能回填非空字段
    if (parsed.companyName) form.companyName = parsed.companyName
    if (parsed.title) form.title = parsed.title
    if (parsed.category) form.category = parsed.category
    if (parsed.recruitType) form.recruitType = parsed.recruitType
    if (parsed.recruitBatch) form.recruitBatch = parsed.recruitBatch
    if (parsed.targetGradYears) form.targetGradYears = parsed.targetGradYears
    if (parsed.province) form.province = parsed.province
    if (parsed.city) form.city = parsed.city
    if (parsed.rawLocation) form.rawLocation = parsed.rawLocation
    if (parsed.salaryRaw) form.salaryRaw = parsed.salaryRaw
    if (parsed.educationReq) form.educationReq = parsed.educationReq
    if (parsed.majorReq) form.majorReq = parsed.majorReq
    if (parsed.headcount) form.headcount = parsed.headcount
    if (parsed.publishDate) form.publishDate = parsed.publishDate
    if (parsed.deadlineRaw) form.deadlineRaw = parsed.deadlineRaw
    if (parsed.referralCode) form.referralCode = parsed.referralCode
    if (parsed.applyMethod) form.applyMethod = parsed.applyMethod
    if (parsed.applyUrl) form.applyUrl = parsed.applyUrl
    if (parsed.announcementUrl) form.announcementUrl = parsed.announcementUrl
    if (parsed.highlights) form.highlights = parsed.highlights
    if (parsed.jdClean) form.jdClean = parsed.jdClean
    if (parsed.linkParseStatus) form.linkParseStatus = parsed.linkParseStatus
    if (parsed.skills?.length) {
      skillsText.value = parsed.skills.join(', ')
    }
    if (parsed.linkParseStatus === 'SUCCESS') {
      ElMessage.success('链接内容抓取并智能填充成功，请核对后保存')
    } else if (parsed.linkParseStatus === 'PARTIAL') {
      ElMessage.warning('目标网站存在访问限制，已提取基础信息，建议补充粘贴正文文本再点解析')
    } else {
      ElMessage.info('已完成文本字段智能提取')
    }
  } finally {
    parsing.value = false
  }
}

function toggleHighlight(tag: string) {
  const list = (form.highlights || '')
    .split(/[,，]/)
    .map((s) => s.trim())
    .filter(Boolean)
  const idx = list.indexOf(tag)
  if (idx >= 0) list.splice(idx, 1)
  else list.push(tag)
  form.highlights = list.join(',')
}

function hasHighlight(tag: string) {
  return (form.highlights || '')
    .split(/[,，]/)
    .map((s) => s.trim())
    .includes(tag)
}

async function handleSave() {
  if (!form.companyName?.trim() || !form.title?.trim()) {
    ElMessage.warning('请填写企业名称和岗位名称')
    return
  }
  saving.value = true
  try {
    const payload: JobSaveDTO = {
      ...form,
      skills: skillsText.value
        .split(/[,，、;/]+/)
        .map((s) => s.trim())
        .filter(Boolean)
    }
    if (editingId.value) {
      await adminUpdateJobApi(editingId.value, payload)
      ElMessage.success('招聘信息已更新完善')
    } else {
      await adminCreateJobApi(payload)
      ElMessage.success('新招聘信息录入成功')
    }
    drawerOpen.value = false
    load()
  } finally {
    saving.value = false
  }
}

async function handleEnrichRow(id: number) {
  enrichingId.value = id
  try {
    await adminEnrichJobLinkApi(id)
    ElMessage.success('已从招聘链接抓取并补全岗位详情')
    load()
  } finally {
    enrichingId.value = null
  }
}

async function setStatus(id: number, auditStatus?: string, status?: string) {
  await adminUpdateJobStatusApi(id, auditStatus, status)
  ElMessage.success('状态已更新')
  load()
}

async function remove(id: number) {
  await ElMessageBox.confirm('确认删除该岗位记录？', '二次确认', { type: 'warning' })
  await adminDeleteJobApi(id)
  ElMessage.success('已删除')
  load()
}

const exporting = ref(false)
async function handleExportCsv() {
  exporting.value = true
  try {
    const blob = await adminExportJobsCsvApi({
      keyword: filters.keyword || undefined,
      recruitBatch: filters.recruitBatch || undefined,
      publishDateFrom: filters.publishDateFrom || undefined
    })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `JobInsight_岗位导出_${new Date().toISOString().slice(0, 10)}.csv`
    document.body.appendChild(a)
    a.click()
    a.remove()
    URL.revokeObjectURL(url)
    ElMessage.success('已安全导出 CSV（已防范公式注入）')
  } finally {
    exporting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="adm-jobs-page">
    <div class="ajm-head">
      <div>
        <h2>招聘信息录入与岗位管理</h2>
        <p class="sub">管理员与推广员均可新增录入、输入链接一键抓取正文、完善字段与上下架治理</p>
      </div>
      <div class="ajm-head-actions">
        <el-button :loading="exporting" @click="handleExportCsv">导出 CSV</el-button>
        <el-button type="primary" color="#141413" @click="openCreate">+ 录入招聘信息</el-button>
      </div>
    </div>

    <div class="ajm-panel">
      <div class="bar">
        <div class="search">
          <el-input v-model="filters.keyword" placeholder="搜索企业 / 岗位 / 专业" clearable style="width: 240px" @keyup.enter="load" />
          <el-date-picker
            v-model="filters.publishDateFrom"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="发布日期起(如10月1日)"
            style="width: 190px"
            @change="load"
          />
          <el-button type="primary" plain @click="load">查询</el-button>
        </div>
        <span class="ajm-total">共 {{ total.toLocaleString() }} 条岗位</span>
      </div>

      <el-table :data="jobs" v-loading="loading" stripe class="ajm-table">
        <el-table-column prop="id" label="ID" width="68">
          <template #default="{ row }">
            <span class="ajm-id">{{ row.id }}</span>
          </template>
        </el-table-column>
        <el-table-column label="企业 / 岗位" min-width="250" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="ajm-main-cell">
              <strong class="ajm-comp">{{ row.companyName }}</strong>
              <span class="ajm-title">{{ row.title }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="城市" min-width="104" show-overflow-tooltip>
          <template #default="{ row }">
            <template v-if="row.province && row.city && !row.province.startsWith(row.city)">
              {{ row.province.replace(/省|市|自治区|特别行政区/g, '') }}·{{ row.city }}
            </template>
            <template v-else>{{ row.city || '全国' }}</template>
          </template>
        </el-table-column>
        <el-table-column prop="recruitBatch" label="批次" width="90" show-overflow-tooltip />
        <el-table-column prop="salaryRaw" label="薪资" width="108" show-overflow-tooltip />
        <el-table-column label="发布 / 截止" width="124">
          <template #default="{ row }">
            <div class="ajm-date-cell">
              <span>{{ row.publishDate || '—' }}</span>
              <small>{{ row.deadlineRaw || '招满为止' }}</small>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="84" align="center">
          <template #default="{ row }">
            <span class="ajm-status" :class="row.status === 'ACTIVE' ? 'on' : 'off'">
              <i />{{ row.status === 'ACTIVE' ? '在招' : (row.status === 'OFFLINE' ? '已下架' : '已过期') }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="210" align="right">
          <template #default="{ row }">
            <div class="ajm-ops">
              <el-button link type="primary" @click="openEdit(row.id)">编辑</el-button>
              <el-button
                link
                type="primary"
                :loading="enrichingId === row.id"
                @click="handleEnrichRow(row.id)"
              >
                抓取
              </el-button>
              <el-button
                v-if="row.status === 'ACTIVE'"
                link
                type="warning"
                @click="setStatus(row.id, undefined, 'OFFLINE')"
              >
                下架
              </el-button>
              <el-button
                v-else
                link
                type="success"
                @click="setStatus(row.id, 'APPROVED', 'ACTIVE')"
              >
                上架
              </el-button>
              <el-button link type="danger" @click="remove(row.id)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination v-model:current-page="page" :page-size="15" :total="total" layout="total, prev, pager, next" @current-change="load" />
      </div>
    </div>
  </div>

  <!-- 完善信息录入与链接智能解析抽屉 -->
  <el-drawer
    v-model="drawerOpen"
    :title="editingId ? '编辑完善招聘信息' : '录入新招聘信息（支持链接/文本一键智能解析）'"
    size="780px"
    destroy-on-close
  >
    <div class="smart-box">
      <div class="smart-head">
        <strong>智能链接内容抓取 / 推文文本自动填充</strong>
        <span>支持微信公众号招聘推文、事业单位公告、企业网申页或直接粘贴内推群文本</span>
      </div>
      <div class="smart-url-row">
        <el-input
          v-model="parseUrlInput"
          placeholder="粘贴招聘公告链接或官网网申 URL（如 https://mp.weixin.qq.com/s/...）"
          clearable
        />
        <el-button type="primary" :loading="parsing" @click="handleSmartParse">一键抓取并填充</el-button>
      </div>
      <el-input
        v-model="parseRawText"
        type="textarea"
        :rows="2"
        placeholder="（可选）如目标链接需登录，可直接粘贴招聘原文/群消息文本，点击上方按钮自动抽取企业、城市、薪资、专业、截止日期与内推码"
        style="margin-top: 8px"
      />
    </div>

    <el-form label-position="top" class="job-form">
      <div class="form-sec-title">1. 企业与单位信息</div>
      <el-row :gutter="12">
        <el-col :span="12">
          <el-form-item label="企业 / 招聘单位名称 *" required>
            <el-input v-model="form.companyName" placeholder="如 华为技术有限公司 / 北京友谊医院" />
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="企业性质">
            <el-select v-model="form.companyType" filterable allow-create style="width: 100%">
              <el-option v-for="t in ['央国企', '银行', '事业单位', '民营企业', '外企/合资', '社会组织']" :key="t" :label="t" :value="t" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="所属行业">
            <el-input v-model="form.industry" placeholder="如 互联网/金融/制造" />
          </el-form-item>
        </el-col>
      </el-row>

      <div class="form-sec-title">2. 岗位核心属性</div>
      <el-row :gutter="12">
        <el-col :span="14">
          <el-form-item label="岗位名称 *" required>
            <el-input v-model="form.title" placeholder="如 Java后端开发工程师 / 研发管培生" />
          </el-form-item>
        </el-col>
        <el-col :span="5">
          <el-form-item label="岗位类别">
            <el-input v-model="form.category" placeholder="留空自动推断" />
          </el-form-item>
        </el-col>
        <el-col :span="5">
          <el-form-item label="招聘类型">
            <el-select v-model="form.recruitType" style="width: 100%">
              <el-option v-for="t in ['校招全职', '实习', '管培生', '事业单位编制', '社招补录']" :key="t" :label="t" :value="t" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="校招批次">
            <el-input v-model="form.recruitBatch" placeholder="如 27届秋招 / 实习" />
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="面向届别">
            <el-input v-model="form.targetGradYears" placeholder="如 2027届 / 27-28届" />
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="发布/收录日期">
            <el-date-picker v-model="form.publishDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="截止时间">
            <el-input v-model="form.deadlineRaw" placeholder="如 2026-12-31 或 招满为止" />
          </el-form-item>
        </el-col>
      </el-row>

      <div class="form-sec-title">3. 地点、薪酬与专业要求</div>
      <el-row :gutter="12">
        <el-col :span="6">
          <el-form-item label="工作城市">
            <el-input v-model="form.city" placeholder="如 北京 / 深圳（自动归属省份）" />
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="省份（可自动识别）">
            <el-input v-model="form.province" placeholder="如 广东省 / 北京市" />
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="薪资待遇">
            <el-input v-model="form.salaryRaw" placeholder="如 18k-25k·14薪 / 15万左右" />
          </el-form-item>
        </el-col>
        <el-col :span="6">
          <el-form-item label="学历要求">
            <el-select v-model="form.educationReq" style="width: 100%">
              <el-option v-for="e in ['本科', '硕士', '博士', '大专', '不限']" :key="e" :label="e" :value="e" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="完整工作地点（支持多城市）">
            <el-input v-model="form.rawLocation" placeholder="如 北京、上海、深圳、杭州" />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="专业要求">
            <el-input v-model="form.majorReq" placeholder="如 计算机/电子信息 或 专业不限" />
          </el-form-item>
        </el-col>
        <el-col :span="4">
          <el-form-item label="招聘人数">
            <el-input v-model="form.headcount" placeholder="如 20人" />
          </el-form-item>
        </el-col>
      </el-row>

      <div class="form-sec-title">4. 投递渠道、内推码与亮点标签</div>
      <el-row :gutter="12">
        <el-col :span="12">
          <el-form-item label="官网/网申投递链接">
            <el-input v-model="form.applyUrl" placeholder="https://..." />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item label="招聘公告/推文原文链接">
            <el-input v-model="form.announcementUrl" placeholder="https://mp.weixin.qq.com/s/..." />
          </el-form-item>
        </el-col>
        <el-col :span="8">
          <el-form-item label="内推码 / 暗号">
            <el-input v-model="form.referralCode" placeholder="如 NT2027" />
          </el-form-item>
        </el-col>
        <el-col :span="16">
          <el-form-item label="投递方式说明 / 投递邮箱">
            <el-input v-model="form.applyMethod" placeholder="如 官网直投 或 邮箱 hr@company.com（命名：姓名-岗位）" />
          </el-form-item>
        </el-col>
        <el-col :span="24">
          <el-form-item label="岗位亮点与福利标签（点击快捷勾选）">
            <div class="preset-tags">
              <el-check-tag
                v-for="tag in highlightPresets"
                :key="tag"
                :checked="hasHighlight(tag)"
                @change="toggleHighlight(tag)"
              >
                {{ tag }}
              </el-check-tag>
            </div>
            <el-input v-model="form.highlights" placeholder="逗号分隔，如 免笔试,六险二金,解决户口" style="margin-top: 6px" />
          </el-form-item>
        </el-col>
        <el-col :span="24">
          <el-form-item label="技能标签（逗号分隔，保存时也会自动从 JD 提取）">
            <el-input v-model="skillsText" placeholder="如 Java, Spring Boot, MySQL, Python, LLM" />
          </el-form-item>
        </el-col>
        <el-col :span="24">
          <el-form-item label="岗位职责与任职要求（JD 正文）">
            <el-input v-model="form.jdClean" type="textarea" :rows="7" placeholder="请输入或通过上方链接自动抓取完整岗位 JD 描述" />
          </el-form-item>
        </el-col>
      </el-row>
    </el-form>

    <template #footer>
      <el-button @click="drawerOpen = false">取消</el-button>
      <el-button type="primary" color="#141413" :loading="saving" @click="handleSave">
        {{ editingId ? '保存修改' : '确认录入并发布' }}
      </el-button>
    </template>
  </el-drawer>
</template>

<style scoped>
.adm-jobs-page {
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.ajm-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ji-border);
}
.ajm-head h2 {
  margin: 0 0 6px;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.sub { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }
.ajm-head-actions { display: flex; gap: 10px; flex-wrap: wrap; }

.ajm-panel {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  padding: 20px 24px;
}
.bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 16px;
}
.search { display: flex; gap: 10px; flex-wrap: wrap; align-items: center; }
.ajm-total {
  font-size: 13px;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.pager { margin-top: 18px; display: flex; justify-content: flex-end; }

/* 深色终端风格智能链接解析面板 */
.smart-box {
  padding: 18px 20px;
  border-radius: 10px;
  background: var(--ji-terminal-bg);
  color: #FAF9F5;
  border: 1px solid rgba(250, 249, 245, 0.1);
  margin-bottom: 22px;
}
.smart-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}
.smart-head strong {
  font-size: 14px;
  font-weight: 600;
  color: #F4B084;
  letter-spacing: 0.01em;
}
.smart-head span { font-size: 12px; color: rgba(250, 249, 245, 0.62); }
.smart-url-row { display: flex; gap: 10px; }
.smart-box :deep(.el-input__wrapper),
.smart-box :deep(.el-textarea__inner) {
  background-color: #1F1E1C;
  box-shadow: 0 0 0 1px rgba(250, 249, 245, 0.14) inset;
  color: #FAF9F5;
}
.smart-box :deep(.el-input__inner),
.smart-box :deep(.el-textarea__inner) {
  color: #FAF9F5;
}
.smart-box :deep(.el-input__inner::placeholder),
.smart-box :deep(.el-textarea__inner::placeholder) {
  color: rgba(250, 249, 245, 0.42);
}
.smart-box :deep(.el-button--primary) {
  background: #C96442;
  border-color: #C96442;
  color: #FAF9F5;
  font-weight: 600;
}
.smart-box :deep(.el-button--primary:hover) {
  background: #B85334;
  border-color: #B85334;
}

.form-sec-title {
  font-size: 14px;
  font-weight: 700;
  color: var(--ji-ink);
  padding-left: 10px;
  border-left: 3px solid var(--ji-accent);
  margin: 14px 0 14px;
}
.preset-tags { display: flex; flex-wrap: wrap; gap: 8px; }
.ajm-table { width: 100%; }
.ajm-id {
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.ajm-main-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}
.ajm-comp {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ajm-title {
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ajm-date-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
  color: var(--ji-ink);
}
.ajm-date-cell small {
  font-family: var(--ji-font-sans);
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.ajm-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  font-weight: 600;
  white-space: nowrap;
}
.ajm-status i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}
.ajm-status.on { color: #2B6B56; }
.ajm-status.on i { background: #2B6B56; }
.ajm-status.off { color: var(--ji-text-tertiary); }
.ajm-status.off i { background: #A6A298; }
.ajm-ops {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
  white-space: nowrap;
}
.ajm-ops :deep(.el-button + .el-button) {
  margin-left: 6px;
}
</style>
