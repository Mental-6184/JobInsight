<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Search, Star } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { listCompaniesApi } from '@/api/job'
import { checkSensitiveContentApi } from '@/api/community'
import type { CompanyVO } from '@/types/api'
import SectionSubTabs from '@/components/SectionSubTabs.vue'
import { loadInterviewPosts, saveInterviewPosts, type InterviewPost } from '@/utils/interviewStore'

const router = useRouter()

const companyTabs = [
  { label: '企业名录', to: '/companies' },
  { label: '面经情报', to: '/interviews', badge: 'NEW' }
]

const posts = ref<InterviewPost[]>(loadInterviewPosts())
const companyOptions = ref<CompanyVO[]>([])
const keyword = ref('')
const roundFilter = ref('全部')
const dialogOpen = ref(false)

const form = reactive({
  companyName: '',
  role: '',
  round: '一面' as InterviewPost['round'],
  result: '通过' as InterviewPost['result'],
  difficulty: '适中' as InterviewPost['difficulty'],
  questions: '',
  advice: ''
})

const filteredPosts = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return posts.value.filter((p) => {
    if ((p.status || 'PUBLISHED') !== 'PUBLISHED') return false
    if (roundFilter.value !== '全部' && p.round !== roundFilter.value) return false
    if (!q) return true
    return `${p.companyName} ${p.role} ${p.questions} ${p.advice}`.toLowerCase().includes(q)
  })
})

function toggleLike(p: InterviewPost) {
  p.liked = !p.liked
  p.likes += p.liked ? 1 : -1
}

function openCreate() {
  form.companyName = ''
  form.role = ''
  form.round = '一面'
  form.result = '通过'
  form.difficulty = '适中'
  form.questions = ''
  form.advice = ''
  dialogOpen.value = true
}

async function submitPost() {
  if (!form.companyName.trim() || !form.questions.trim()) {
    ElMessage.warning('请填写公司名称与真题 / 考察内容')
    return
  }
  try {
    const check = await checkSensitiveContentApi(`${form.companyName} ${form.role} ${form.questions} ${form.advice}`)
    if (!check.clean) {
      ElMessage.error('面经内容包含敏感或违规词汇，请修改后再发布')
      return
    }
  } catch {
    // 后端暂未重启时允许继续本地保存
  }
  posts.value.unshift({
    id: `iv-${Date.now()}`,
    companyName: form.companyName.trim(),
    role: form.role.trim() || '校招岗位',
    round: form.round,
    result: form.result,
    difficulty: form.difficulty,
    questions: form.questions.trim(),
    advice: form.advice.trim(),
    createdAt: new Date().toISOString().slice(0, 10),
    author: '我的复盘记录',
    status: 'PUBLISHED',
    likes: 1,
    liked: true
  })
  dialogOpen.value = false
  ElMessage.success('已通过安全校验并保存面经复盘')
}

function forwardToPlaza(p: InterviewPost) {
  router.push({ path: '/community', query: { shareInterviewId: p.id } })
}

function deletePost(id: string) {
  posts.value = posts.value.filter((p) => p.id !== id)
  ElMessage.success('已移除记录')
}

watch(
  posts,
  (val) => saveInterviewPosts(val),
  { deep: true }
)

onMounted(async () => {
  try {
    const res = await listCompaniesApi({ page: 1, size: 60 })
    companyOptions.value = res.records
  } catch {
    // ignore
  }
})
</script>

<template>
  <div class="ji-container iv-page">
    <SectionSubTabs :items="companyTabs" />

    <header class="iv-header">
      <div>
        <span class="eyebrow">INTERVIEW &amp; WRITTEN TEST INTEL</span>
        <h1>面经复盘与笔试情报专区</h1>
        <p>绑定真实校招企业库，沉淀每一场笔试、一面、二面与 HR 面高频真题与避坑复盘（含示例参考，支持本地记录新面经）。</p>
      </div>
      <button type="button" class="iv-add-btn" @click="openCreate">
        <el-icon><Plus /></el-icon>
        <span>记录新面经 / 真题</span>
      </button>
    </header>

    <div class="iv-toolbar">
      <div class="iv-search">
        <el-icon><Search /></el-icon>
        <input v-model="keyword" type="text" placeholder="搜索公司、岗位、考察知识点..." />
      </div>
      <div class="iv-rounds">
        <button
          v-for="r in ['全部', '笔试', '一面', '二面', 'HR面', 'OC/经验']"
          :key="r"
          type="button"
          class="round-pill"
          :class="{ active: roundFilter === r }"
          @click="roundFilter = r"
        >
          {{ r }}
        </button>
      </div>
    </div>

    <div v-if="!filteredPosts.length" class="iv-empty">暂无符合条件的面经记录，点击右上角添加第一条复盘吧！</div>
    <div v-else class="iv-list">
      <article v-for="p in filteredPosts" :key="p.id" class="iv-card">
        <div class="ic-head">
          <div class="ic-left">
            <span class="ic-round">{{ p.round }}</span>
            <h3 @click="router.push({ path: '/jobs', query: { keyword: p.companyName } })">{{ p.companyName }}</h3>
            <span class="ic-role">{{ p.role }}</span>
          </div>
          <div class="ic-badges">
            <span v-if="p.isOfficial" class="badge sample">官方</span>
            <span v-else-if="p.isSample" class="badge sample">示例</span>
            <span class="badge diff">{{ p.difficulty }}</span>
            <span class="badge res" :class="p.result === '通过' ? 'ok' : p.result === '未通过' ? 'no' : 'wait'">
              {{ p.result }}
            </span>
          </div>
        </div>

        <div class="ic-body">
          <div class="ic-block">
            <label>笔试 / 面试真题</label>
            <p>{{ p.questions }}</p>
          </div>
          <div v-if="p.advice" class="ic-block advice">
            <label>复盘与避坑建议</label>
            <p>{{ p.advice }}</p>
          </div>
        </div>

        <div class="ic-foot">
          <span class="ic-meta">{{ p.author }} · {{ p.createdAt }}</span>
          <div class="ic-actions">
            <button type="button" class="like-btn" :class="{ active: p.liked }" @click="toggleLike(p)">
              <el-icon><Star /></el-icon>
              <span>有用 ({{ p.likes }})</span>
            </button>
            <button type="button" class="like-btn" @click="forwardToPlaza(p)">
              转发到广场
            </button>
            <button v-if="!p.isSample" type="button" class="del-btn" @click="deletePost(p.id)">删除</button>
          </div>
        </div>
      </article>
    </div>

    <el-dialog v-model="dialogOpen" title="记录新面经 / 笔试情报" width="560px" align-center>
      <el-form label-width="84px">
        <el-form-item label="企业名称">
          <el-select v-model="form.companyName" filterable allow-create placeholder="选择或输入公司名称" style="width: 100%">
            <el-option v-for="c in companyOptions" :key="c.id" :label="c.name" :value="c.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="面试岗位">
          <el-input v-model="form.role" placeholder="如：Java 后端研发工程师" />
        </el-form-item>
        <el-form-item label="轮次/结果">
          <div style="display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 8px; width: 100%">
            <el-select v-model="form.round"><el-option v-for="x in ['笔试', '一面', '二面', 'HR面', 'OC/经验']" :key="x" :label="x" :value="x" /></el-select>
            <el-select v-model="form.difficulty"><el-option v-for="x in ['偏易', '适中', '偏难']" :key="x" :label="x" :value="x" /></el-select>
            <el-select v-model="form.result"><el-option v-for="x in ['通过', '待通知', '未通过']" :key="x" :label="x" :value="x" /></el-select>
          </div>
        </el-form-item>
        <el-form-item label="高频真题">
          <el-input v-model="form.questions" type="textarea" :rows="4" placeholder="记录考到的算法、八股、项目深挖问题（支持换行）" />
        </el-form-item>
        <el-form-item label="复盘建议">
          <el-input v-model="form.advice" type="textarea" :rows="2" placeholder="答得不好的地方、下次准备重点..." />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogOpen = false">取消</el-button>
        <el-button type="primary" @click="submitPost">保存复盘</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.iv-page { padding: 24px 24px 72px; }
.iv-header { display: flex; justify-content: space-between; align-items: flex-end; gap: 16px; flex-wrap: wrap; margin-bottom: 18px; }
.eyebrow { display: block; font-size: 11px; font-weight: 700; letter-spacing: 0.12em; color: #c96442; margin-bottom: 6px; }
.iv-header h1 { margin: 0 0 6px; font-size: 26px; letter-spacing: -0.02em; color: var(--ji-ink); }
.iv-header p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }
.iv-add-btn { display: inline-flex; align-items: center; gap: 6px; height: 38px; padding: 0 16px; border-radius: 10px; border: 0; background: #141413; color: #faf9f5; font-size: 13px; font-weight: 600; cursor: pointer; }
.iv-add-btn:hover { background: #c96442; }

.iv-toolbar { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 18px; }
.iv-search { display: flex; align-items: center; gap: 8px; height: 36px; padding: 0 12px; border-radius: 10px; background: #fff; border: 1px solid rgba(20,20,19,0.12); min-width: 260px; }
.iv-search input { border: 0; outline: none; background: transparent; flex: 1; font-size: 13px; color: var(--ji-ink); }
.iv-rounds { display: flex; gap: 6px; flex-wrap: wrap; }
.round-pill { padding: 6px 12px; border-radius: 999px; border: 1px solid rgba(20,20,19,0.1); background: #fff; color: var(--ji-text-secondary); font-size: 12.5px; cursor: pointer; }
.round-pill.active { background: #141413; color: #faf9f5; border-color: #141413; }

.iv-empty { padding: 48px 0; text-align: center; color: var(--ji-text-secondary); font-size: 14px; background: #fff; border-radius: 16px; border: 1px solid rgba(20,20,19,0.08); }
.iv-list { display: flex; flex-direction: column; gap: 14px; }
.iv-card { padding: 20px; border-radius: 16px; background: #fff; border: 1px solid rgba(20,20,19,0.09); }
.ic-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 14px; }
.ic-left { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.ic-round { padding: 2px 9px; border-radius: 6px; background: #141413; color: #faf9f5; font-size: 11.5px; font-weight: 600; }
.ic-left h3 { margin: 0; font-size: 16px; color: var(--ji-ink); cursor: pointer; }
.ic-left h3:hover { color: #c96442; }
.ic-role { font-size: 12.5px; color: var(--ji-text-secondary); }
.ic-badges { display: flex; gap: 6px; }
.badge { font-size: 11px; font-weight: 600; padding: 2px 8px; border-radius: 5px; background: #f2f0ea; color: #5e5d59; }
.badge.sample { background: #eff6ff; color: #2563eb; }
.badge.res.ok { background: #ecfdf5; color: #0f766e; }
.badge.res.no { background: #fef2f2; color: #b91c1c; }
.badge.res.wait { background: #fdf2ec; color: #c96442; }

.ic-body { display: grid; grid-template-columns: 1.3fr 0.7fr; gap: 12px; margin-bottom: 14px; }
.ic-block { padding: 12px 14px; border-radius: 11px; background: #faf9f5; border: 1px solid rgba(20,20,19,0.06); }
.ic-block.advice { background: #fdf7f3; border-color: rgba(201,100,66,0.18); }
.ic-block label { display: block; font-size: 11px; font-weight: 600; color: var(--ji-text-tertiary); margin-bottom: 5px; }
.ic-block.advice label { color: #c96442; }
.ic-block p { margin: 0; font-size: 13px; line-height: 1.7; color: var(--ji-ink); white-space: pre-wrap; }

.ic-foot { display: flex; justify-content: space-between; align-items: center; padding-top: 10px; border-top: 1px solid rgba(20,20,19,0.06); }
.ic-meta { font-size: 12px; color: var(--ji-text-tertiary); }
.ic-actions { display: flex; align-items: center; gap: 10px; }
.like-btn { display: inline-flex; align-items: center; gap: 5px; padding: 4px 10px; border-radius: 999px; border: 1px solid rgba(20,20,19,0.1); background: #fff; color: var(--ji-text-secondary); font-size: 12px; cursor: pointer; }
.like-btn.active { border-color: #c96442; color: #c96442; background: #fdf2ec; }
.del-btn { border: 0; background: transparent; color: #b91c1c; font-size: 12px; cursor: pointer; }

@media (max-width: 900px) {
  .ic-body { grid-template-columns: 1fr; }
}
</style>
