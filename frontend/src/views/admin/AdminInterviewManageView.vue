<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Plus, Search, EditPen, Delete, View, Hide } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listCompaniesApi } from '@/api/job'
import {
  adminListInterviewsApi,
  adminCreateInterviewApi,
  adminUpdateInterviewApi,
  adminDeleteInterviewApi,
  type InterviewPostDTO
} from '@/api/content'
import type { CompanyVO } from '@/types/api'
import { loadInterviewPosts, type InterviewPost } from '@/utils/interviewStore'

const posts = ref<InterviewPost[]>([])
const companyOptions = ref<CompanyVO[]>([])
const keyword = ref('')
const roundFilter = ref('')
const statusFilter = ref('')

const dialogOpen = ref(false)
const detailOpen = ref(false)
const viewingPost = ref<InterviewPost | null>(null)
const editingId = ref<string | null>(null)

function mapDto(dto: InterviewPostDTO): InterviewPost {
  return {
    id: String(dto.id),
    companyName: dto.companyName,
    role: dto.role,
    round: dto.round,
    result: dto.result,
    difficulty: dto.difficulty,
    questions: dto.questions,
    advice: dto.advice || '',
    createdAt: (dto.createdAt || '').slice(0, 10),
    author: dto.author || '匿名用户',
    likes: dto.likes || 0,
    status: dto.status || 'PUBLISHED',
    isOfficial: dto.isOfficial === 1
  }
}

async function loadPosts() {
  try {
    const list = await adminListInterviewsApi()
    posts.value = list.map(mapDto)
  } catch {
    posts.value = loadInterviewPosts()
  }
}

const form = reactive({
  companyName: '',
  role: '',
  round: '一面' as InterviewPost['round'],
  result: '通过' as InterviewPost['result'],
  difficulty: '适中' as InterviewPost['difficulty'],
  author: '官方核验整理',
  status: 'PUBLISHED' as 'PUBLISHED' | 'HIDDEN',
  isOfficial: true,
  questions: '',
  advice: ''
})

const stats = computed(() => {
  const total = posts.value.length
  const published = posts.value.filter((p) => (p.status || 'PUBLISHED') === 'PUBLISHED').length
  const hidden = total - published
  const official = posts.value.filter((p) => p.isOfficial).length
  return { total, published, hidden, official }
})

const filteredPosts = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return posts.value.filter((p) => {
    if (roundFilter.value && p.round !== roundFilter.value) return false
    if (statusFilter.value && (p.status || 'PUBLISHED') !== statusFilter.value) return false
    if (!q) return true
    return `${p.companyName} ${p.role} ${p.questions} ${p.advice} ${p.author}`.toLowerCase().includes(q)
  })
})

function openCreate() {
  editingId.value = null
  form.companyName = ''
  form.role = ''
  form.round = '一面'
  form.result = '通过'
  form.difficulty = '适中'
  form.author = '官方核验整理'
  form.status = 'PUBLISHED'
  form.isOfficial = true
  form.questions = ''
  form.advice = ''
  dialogOpen.value = true
}

function openEdit(row: InterviewPost) {
  editingId.value = row.id
  form.companyName = row.companyName
  form.role = row.role
  form.round = row.round
  form.result = row.result
  form.difficulty = row.difficulty
  form.author = row.author
  form.status = row.status || 'PUBLISHED'
  form.isOfficial = Boolean(row.isOfficial)
  form.questions = row.questions
  form.advice = row.advice
  dialogOpen.value = true
}

function openView(row: InterviewPost) {
  viewingPost.value = row
  detailOpen.value = true
}

async function savePost() {
  if (!form.companyName.trim() || !form.questions.trim()) {
    ElMessage.warning('请填写企业名称和真题内容')
    return
  }
  const payload = {
    companyName: form.companyName.trim(),
    role: form.role.trim() || '校招岗位',
    round: form.round,
    result: form.result,
    difficulty: form.difficulty,
    author: form.author.trim() || '官方核验整理',
    status: form.status,
    isOfficial: form.isOfficial ? 1 : 0,
    questions: form.questions.trim(),
    advice: form.advice.trim()
  }
  if (editingId.value) {
    await adminUpdateInterviewApi(Number(editingId.value), payload)
    ElMessage.success('面经记录已更新')
  } else {
    await adminCreateInterviewApi(payload)
    ElMessage.success('已新增面经记录并同步至前台')
  }
  dialogOpen.value = false
  await loadPosts()
}

async function toggleStatus(row: InterviewPost) {
  const nextStatus = (row.status || 'PUBLISHED') === 'PUBLISHED' ? 'HIDDEN' : 'PUBLISHED'
  await adminUpdateInterviewApi(Number(row.id), { status: nextStatus })
  row.status = nextStatus
  ElMessage.success(row.status === 'PUBLISHED' ? '已恢复前台展示' : '已隐藏该条面经')
}

async function removePost(row: InterviewPost) {
  await ElMessageBox.confirm(`确认删除「${row.companyName} - ${row.role}」这条面经记录？`, '删除确认', {
    type: 'warning',
    confirmButtonText: '确认删除',
    cancelButtonText: '取消'
  })
  await adminDeleteInterviewApi(Number(row.id))
  posts.value = posts.value.filter((p) => p.id !== row.id)
  ElMessage.success('已删除面经记录')
}

onMounted(async () => {
  await loadPosts()
  try {
    const res = await listCompaniesApi({ page: 1, size: 60 })
    companyOptions.value = res.records
  } catch {
    // ignore
  }
})
</script>

<template>
  <div class="adm-iv-page">
    <div class="adm-head">
      <div>
        <h2>面经与笔试情报管理</h2>
        <p>查看、审核、修改、隐藏或删除前台面经复盘记录，并支持发布官方核验真题（与前台「面经情报」实时互通）。</p>
      </div>
      <button type="button" class="adm-primary-btn" @click="openCreate">
        <el-icon><Plus /></el-icon>
        <span>新增官方真题</span>
      </button>
    </div>

    <div class="adm-stat-row">
      <div class="as-chip"><span>总记录数</span><strong>{{ stats.total }}</strong></div>
      <div class="as-chip ok"><span>前台展示中</span><strong>{{ stats.published }}</strong></div>
      <div class="as-chip muted"><span>已隐藏</span><strong>{{ stats.hidden }}</strong></div>
      <div class="as-chip accent"><span>官方核验</span><strong>{{ stats.official }}</strong></div>
    </div>

    <div class="adm-panel">
      <div class="adm-toolbar">
        <el-input v-model="keyword" placeholder="搜企业、岗位、真题或发布人..." clearable style="width: 260px">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-select v-model="roundFilter" placeholder="全部轮次" clearable style="width: 120px">
          <el-option v-for="r in ['笔试', '一面', '二面', 'HR面', 'OC/经验']" :key="r" :label="r" :value="r" />
        </el-select>
        <el-select v-model="statusFilter" placeholder="全部状态" clearable style="width: 120px">
          <el-option label="展示中" value="PUBLISHED" />
          <el-option label="已隐藏" value="HIDDEN" />
        </el-select>
        <span class="toolbar-note">共筛选 {{ filteredPosts.length }} 条</span>
      </div>

      <el-table :data="filteredPosts" class="adm-table">
        <el-table-column label="企业 / 岗位" min-width="175">
          <template #default="{ row }">
            <div class="cell-comp">
              <strong>{{ row.companyName }}</strong>
              <span v-if="row.isOfficial" class="mini-official">官方</span>
            </div>
            <div class="cell-sub">{{ row.role }}</div>
          </template>
        </el-table-column>
        <el-table-column label="轮次 / 难度" width="112">
          <template #default="{ row }">
            <span class="round-pill">{{ row.round }}</span>
            <span class="diff-text">{{ row.difficulty }}</span>
          </template>
        </el-table-column>
        <el-table-column label="真题摘要" min-width="195">
          <template #default="{ row }">
            <div class="cell-clamp">{{ row.questions }}</div>
          </template>
        </el-table-column>
        <el-table-column label="发布人 / 日期" width="118">
          <template #default="{ row }">
            <div class="cell-author">{{ row.author }}</div>
            <div class="cell-sub">{{ row.createdAt }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="88">
          <template #default="{ row }">
            <span class="status-pill" :class="(row.status || 'PUBLISHED') === 'PUBLISHED' ? 'pub' : 'hid'">
              {{ (row.status || 'PUBLISHED') === 'PUBLISHED' ? '展示中' : '已隐藏' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="256" align="right">
          <template #default="{ row }">
            <div class="act-group">
              <button type="button" class="act-btn" title="查看" @click="openView(row)">查看</button>
              <button type="button" class="act-btn" title="编辑" @click="openEdit(row)">
                <el-icon><EditPen /></el-icon> 修改
              </button>
              <button type="button" class="act-btn warn" @click="toggleStatus(row)">
                <el-icon><component :is="(row.status || 'PUBLISHED') === 'PUBLISHED' ? Hide : View" /></el-icon>
                {{ (row.status || 'PUBLISHED') === 'PUBLISHED' ? '隐藏' : '显示' }}
              </button>
              <button type="button" class="act-btn danger" @click="removePost(row)">
                <el-icon><Delete /></el-icon>
              </button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 查看详情弹窗 -->
    <el-dialog v-model="detailOpen" title="面经详情预览" width="640px" align-center>
      <div v-if="viewingPost" class="dv-wrap">
        <div class="dv-head">
          <strong>{{ viewingPost.companyName }} · {{ viewingPost.role }}</strong>
          <span class="round-pill">{{ viewingPost.round }}</span>
        </div>
        <div class="dv-meta">{{ viewingPost.author }} · {{ viewingPost.createdAt }} · 结果：{{ viewingPost.result }} · 难度：{{ viewingPost.difficulty }}</div>
        <div class="dv-box">
          <label>真题 / 考察内容</label>
          <p>{{ viewingPost.questions }}</p>
        </div>
        <div v-if="viewingPost.advice" class="dv-box adv">
          <label>复盘与避坑建议</label>
          <p>{{ viewingPost.advice }}</p>
        </div>
      </div>
    </el-dialog>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog v-model="dialogOpen" :title="editingId ? '修改面经记录' : '新增官方核验真题'" width="580px" align-center>
      <el-form label-width="84px">
        <el-form-item label="企业名称">
          <el-select v-model="form.companyName" filterable allow-create placeholder="选择或输入公司" style="width: 100%">
            <el-option v-for="c in companyOptions" :key="c.id" :label="c.name" :value="c.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="岗位名称">
          <el-input v-model="form.role" placeholder="如：Java 后端研发工程师" />
        </el-form-item>
        <el-form-item label="轮次/结果">
          <div style="display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 8px; width: 100%">
            <el-select v-model="form.round"><el-option v-for="x in ['笔试', '一面', '二面', 'HR面', 'OC/经验']" :key="x" :label="x" :value="x" /></el-select>
            <el-select v-model="form.difficulty"><el-option v-for="x in ['偏易', '适中', '偏难']" :key="x" :label="x" :value="x" /></el-select>
            <el-select v-model="form.result"><el-option v-for="x in ['通过', '待通知', '未通过']" :key="x" :label="x" :value="x" /></el-select>
          </div>
        </el-form-item>
        <el-form-item label="发布来源">
          <div style="display: flex; align-items: center; gap: 14px; width: 100%">
            <el-input v-model="form.author" style="flex: 1" />
            <el-checkbox v-model="form.isOfficial">标记官方核验</el-checkbox>
            <el-select v-model="form.status" style="width: 110px">
              <el-option label="展示中" value="PUBLISHED" />
              <el-option label="已隐藏" value="HIDDEN" />
            </el-select>
          </div>
        </el-form-item>
        <el-form-item label="高频真题">
          <el-input v-model="form.questions" type="textarea" :rows="4" />
        </el-form-item>
        <el-form-item label="复盘建议">
          <el-input v-model="form.advice" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogOpen = false">取消</el-button>
        <el-button type="primary" @click="savePost">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.adm-iv-page { display: flex; flex-direction: column; gap: 20px; }
.adm-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ji-border);
}
.adm-head h2 {
  margin: 0 0 6px;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.adm-head p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }
.adm-primary-btn {
  display: inline-flex; align-items: center; gap: 6px; height: 40px; padding: 0 18px;
  border-radius: 6px; border: 0; background: var(--ji-ink); color: var(--ji-bg); font-size: 13.5px; font-weight: 600; cursor: pointer;
  transition: background-color 0.15s ease;
}
.adm-primary-btn:hover { background: var(--ji-accent); }

.adm-stat-row { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; }
.as-chip {
  background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 10px; padding: 20px 22px;
  display: flex; flex-direction: column; gap: 6px;
}
.as-chip span { font-size: 13px; color: var(--ji-text-secondary); }
.as-chip strong { font-size: 34px; line-height: 1.08; font-weight: 700; letter-spacing: -0.02em; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.as-chip.ok strong { color: #2B6B56; }
.as-chip.muted strong { color: var(--ji-text-tertiary); }
.as-chip.accent strong { color: var(--ji-accent); }

.adm-panel { background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 10px; padding: 20px 24px; }
.adm-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 16px; }
.toolbar-note { margin-left: auto; font-size: 13px; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }

.cell-comp { display: flex; align-items: center; gap: 6px; }
.cell-comp strong { font-size: 14px; color: var(--ji-ink); }
.mini-official { font-size: 12px; font-weight: 600; padding: 1px 6px; border-radius: 4px; background: #FBF2EC; color: #B85334; }
.cell-sub { font-size: 12px; color: var(--ji-text-tertiary); margin-top: 3px; }
.cell-author { font-size: 13px; color: var(--ji-ink); }
.round-pill { font-size: 12px; font-weight: 600; padding: 2px 8px; border-radius: 4px; background: var(--ji-ink); color: var(--ji-bg); margin-right: 6px; }
.diff-text { font-size: 12.5px; color: var(--ji-text-secondary); }
.cell-clamp { font-size: 13px; color: var(--ji-text-secondary); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; line-height: 1.55; }

.status-pill { font-size: 12px; font-weight: 600; padding: 3px 9px; border-radius: 4px; }
.status-pill.pub { background: #EDF5F1; color: #2B6B56; }
.status-pill.hid { background: var(--ji-surface-soft); color: var(--ji-text-secondary); }

.act-group { display: inline-flex; align-items: center; justify-content: flex-end; gap: 6px; flex-wrap: nowrap; white-space: nowrap; }
.act-btn {
  display: inline-flex; align-items: center; justify-content: center; gap: 4px; height: 30px; padding: 0 10px;
  border-radius: 5px; border: 1px solid var(--ji-border-strong); background: var(--ji-bg); color: var(--ji-ink);
  font-size: 12.5px; font-weight: 500; cursor: pointer; white-space: nowrap; flex-shrink: 0;
  transition: background-color 0.14s ease, border-color 0.14s ease;
}
.act-btn:hover { background: var(--ji-surface-soft); }
.act-btn.warn { color: #B45309; border-color: rgba(180,83,9,0.24); background: #FEF6E7; }
.act-btn.danger { color: #B91C1C; border-color: rgba(185,28,28,0.22); background: #FEF2F2; padding: 0 8px; }

.dv-wrap { display: flex; flex-direction: column; gap: 14px; }
.dv-head { display: flex; justify-content: space-between; align-items: center; font-family: var(--ji-font-serif); font-size: 19px; color: var(--ji-ink); }
.dv-meta { font-size: 13px; color: var(--ji-text-tertiary); }
.dv-box { padding: 16px 18px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); }
.dv-box.adv { background: #FBF2EC; border-color: rgba(201, 100, 66, 0.22); border-left: 3px solid var(--ji-accent); }
.dv-box label { display: block; font-size: 12px; font-weight: 700; color: var(--ji-text-secondary); margin-bottom: 6px; }
.dv-box p { margin: 0; font-size: 14px; line-height: 1.75; white-space: pre-wrap; color: var(--ji-ink); }

@media (max-width: 900px) { .adm-stat-row { grid-template-columns: 1fr 1fr; } }
</style>
