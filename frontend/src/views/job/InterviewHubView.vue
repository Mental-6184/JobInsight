<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import SpringLikeButton from '@/components/ui/SpringLikeButton.vue'
import SpringAccordion from '@/components/ui/SpringAccordion.vue'

const roundSegmentOptions = [
  { label: '全部', value: '全部' },
  { label: '笔试', value: '笔试' },
  { label: '一面', value: '一面' },
  { label: '二面', value: '二面' },
  { label: 'HR面', value: 'HR面' },
  { label: 'OC/经验', value: 'OC/经验' }
]
import { listCompaniesApi } from '@/api/job'
import {
  listInterviewsApi,
  createInterviewApi,
  deleteInterviewApi,
  toggleInterviewLikeApi,
  type InterviewPostDTO
} from '@/api/content'
import type { CompanyVO } from '@/types/api'
import SectionSubTabs from '@/components/SectionSubTabs.vue'
import { loadInterviewPosts, saveInterviewPosts, type InterviewPost } from '@/utils/interviewStore'

const router = useRouter()
const authStore = useAuthStore()

const companyTabs = [
  { label: '企业名录', to: '/companies' },
  { label: '面经情报', to: '/interviews', badge: 'NEW' }
]

const posts = ref<InterviewPost[]>([])
const loading = ref(true)
const companyOptions = ref<CompanyVO[]>([])
const keyword = ref('')
const roundFilter = ref('全部')
const dialogOpen = ref(false)
const likedIds = ref<Set<string>>(new Set())

function mapDto(dto: InterviewPostDTO): InterviewPost {
  const id = String(dto.id)
  return {
    id,
    userId: dto.userId,
    companyName: dto.companyName,
    role: dto.role,
    round: dto.round,
    result: dto.result,
    difficulty: dto.difficulty,
    questions: dto.questions,
    advice: dto.advice || '',
    createdAt: (dto.createdAt || '').slice(0, 10),
    author: dto.author || '匿名求职者',
    likes: dto.likes || 0,
    liked: likedIds.value.has(id),
    status: dto.status || 'PUBLISHED',
    isOfficial: dto.isOfficial === 1
  }
}

async function fetchPosts() {
  loading.value = true
  try {
    const list = await listInterviewsApi()
    posts.value = list.map(mapDto)
    saveInterviewPosts(posts.value)
  } catch {
    posts.value = loadInterviewPosts()
  } finally {
    loading.value = false
  }
}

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

async function toggleLike(p: InterviewPost) {
  const nextLiked = !p.liked
  p.liked = nextLiked
  p.likes = Math.max(0, p.likes + (nextLiked ? 1 : -1))
  if (nextLiked) likedIds.value.add(p.id)
  else likedIds.value.delete(p.id)
  const numId = Number(p.id)
  if (!Number.isNaN(numId)) {
    try {
      const updated = await toggleInterviewLikeApi(numId, nextLiked)
      p.likes = updated.likes
    } catch {
      // ignore
    }
  }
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
    const created = await createInterviewApi({
      companyName: form.companyName.trim(),
      role: form.role.trim() || '校招岗位',
      round: form.round,
      result: form.result,
      difficulty: form.difficulty,
      questions: form.questions.trim(),
      advice: form.advice.trim()
    })
    posts.value.unshift(mapDto(created))
    dialogOpen.value = false
    ElMessage.success('已同步保存至云端面经库')
  } catch {
    // 错误已由全局拦截器提示（含敏感词拦截）
  }
}

function forwardToPlaza(p: InterviewPost) {
  router.push({ path: '/community', query: { shareInterviewId: p.id } })
}

function canDeletePost(p: InterviewPost & { userId?: number }) {
  if (p.isSample) return false
  if (authStore.isAdmin) return true
  const currentId = authStore.user?.userId
  return Boolean(currentId && p.userId && Number(p.userId) === Number(currentId))
}

async function deletePost(id: string) {
  const numId = Number(id)
  try {
    await ElMessageBox.confirm('确认永久删除这条面经记录吗？删除后后台与前台将同步移除。', '删除面经', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    })
    if (Number.isFinite(numId) && numId > 0) {
      await deleteInterviewApi(numId)
    }
    posts.value = posts.value.filter((p) => p.id !== id)
    saveInterviewPosts(posts.value)
    ElMessage.success('已从云端面经库永久删除')
  } catch {
    // 取消或接口报错
  }
}

onMounted(async () => {
  await fetchPosts()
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
      <SegmentedControl
        v-model="roundFilter"
        :options="roundSegmentOptions"
        size="sm"
        aria-label="面试轮次筛选"
      />
    </div>

    <div v-if="loading" class="iv-list" aria-busy="true" aria-label="正在加载面经真题">
      <div v-for="n in 3" :key="n" class="iv-card iv-skel-card">
        <div class="ivsk-head">
          <span class="ivsk-pill ji-shimmer" />
          <span class="ivsk-title ji-shimmer" />
          <span class="ivsk-badge ji-shimmer" />
        </div>
        <div class="ic-body">
          <div class="ivsk-block ji-shimmer" />
          <div class="ivsk-block ji-shimmer" />
        </div>
      </div>
    </div>
    <div v-else-if="!filteredPosts.length" class="iv-empty">暂无符合条件的面经记录，点击右上角添加第一条复盘吧！</div>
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
          <div v-if="p.advice" class="ic-advice-wrap">
            <SpringAccordion title="复盘与避坑建议" subtitle="展开查看" :default-open="true">
              <p class="ic-advice-text">{{ p.advice }}</p>
            </SpringAccordion>
          </div>
        </div>

        <div class="ic-foot">
          <span class="ic-meta">{{ p.author }} · {{ p.createdAt }}</span>
          <div class="ic-actions">
            <SpringLikeButton
              :active="Boolean(p.liked)"
              :count="p.likes"
              label="有用"
              active-label="已赞"
              @click="toggleLike(p)"
            />
            <button type="button" class="like-btn" @click="forwardToPlaza(p)">
              转发到广场
            </button>
            <button v-if="canDeletePost(p)" type="button" class="del-btn" @click="deletePost(p.id)">删除</button>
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
.iv-page { padding-top: 28px; padding-bottom: 84px; }
.ic-advice-wrap { margin-top: 0; }
.ic-advice-text { margin: 0; font-size: 13.5px; line-height: 1.7; color: var(--ji-ink-secondary, #5e5d59); white-space: pre-wrap; }
.iv-header { display: flex; justify-content: space-between; align-items: flex-end; gap: 18px; flex-wrap: wrap; padding-bottom: 22px; border-bottom: 1px solid var(--ji-border); margin-bottom: 22px; }
.eyebrow { display: block; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.12em; color: var(--ji-accent); margin-bottom: 6px; }
.iv-header h1 { margin: 0 0 8px; font-family: var(--ji-font-serif); font-size: 34px; font-weight: 500; letter-spacing: -0.025em; color: var(--ji-ink); line-height: 1.15; }
.iv-header p { margin: 0; font-size: 14.5px; color: var(--ji-text-secondary); }
.iv-add-btn {
  display: inline-flex; align-items: center; gap: 6px; height: 40px; padding: 0 18px; border-radius: 6px; border: 0;
  background: var(--ji-ink); color: #faf9f5; font-size: 13.5px; font-weight: 600; cursor: pointer;
  transition: background-color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.iv-add-btn:hover { background: var(--ji-accent); }
.iv-add-btn:active { transform: scale(0.97); }

.iv-toolbar { display: flex; justify-content: space-between; align-items: center; gap: 14px; flex-wrap: wrap; margin-bottom: 22px; }
.iv-search {
  display: flex; align-items: center; gap: 9px; height: 42px; padding: 0 14px; border-radius: 8px;
  background: #fff; border: 1px solid rgba(20,20,19,0.16); min-width: 340px;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}
.iv-search:focus-within {
  border-color: var(--ji-ink);
  box-shadow: 0 0 0 3px rgba(20, 20, 19, 0.06);
}
.iv-search input { border: 0; outline: none; background: transparent; flex: 1; font-size: 14px; color: var(--ji-ink); }
.iv-rounds { display: flex; gap: 7px; flex-wrap: wrap; }
.round-pill {
  padding: 6px 14px; border-radius: 6px; border: 1px solid var(--ji-border); background: #fff;
  color: var(--ji-text-secondary); font-size: 13px; font-weight: 500; cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease, transform 0.12s var(--ji-ease-out);
}
.round-pill:hover { border-color: var(--ji-border-strong); color: var(--ji-ink); }
.round-pill:active { transform: scale(0.96); }
.round-pill.active { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }

.iv-empty { padding: 56px 0; text-align: center; color: var(--ji-text-secondary); font-size: 14.5px; background: #fff; border-radius: 10px; border: 1px solid var(--ji-border); }
.iv-list { display: flex; flex-direction: column; gap: 18px; }
.iv-card {
  padding: 26px 28px; border-radius: 10px; background: #fff; border: 1px solid var(--ji-border);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.75);
  transition: border-color var(--ji-dur-base) ease, box-shadow var(--ji-dur-base) ease;
}
.iv-card:hover {
  border-color: rgba(20, 20, 19, 0.18);
  box-shadow: var(--ji-shadow-hover);
}
.iv-skel-card { pointer-events: none; }
.ivsk-head { display: flex; align-items: center; gap: 12px; margin-bottom: 16px; }
.ivsk-pill { width: 52px; height: 24px; border-radius: 4px; }
.ivsk-title { width: 180px; height: 24px; border-radius: 4px; }
.ivsk-badge { margin-left: auto; width: 92px; height: 24px; border-radius: 4px; }
.ivsk-block { height: 96px; border-radius: 8px; }
.ic-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 16px; }
.ic-left { display: flex; align-items: center; gap: 11px; flex-wrap: wrap; }
.ic-round { padding: 3px 9px; border-radius: 4px; background: var(--ji-ink); color: #faf9f5; font-size: 12px; font-weight: 600; }
.ic-left h3 { margin: 0; font-size: 18px; font-weight: 600; color: var(--ji-ink); cursor: pointer; transition: color 0.14s ease; }
.ic-left h3:hover { color: var(--ji-accent); }
.ic-role { font-size: 13.5px; color: var(--ji-text-secondary); }
.ic-badges { display: flex; gap: 7px; }
.badge { font-size: 12px; font-weight: 600; padding: 3px 9px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-text-secondary); }
.badge.sample { background: var(--ji-surface-soft); color: var(--ji-ink); }
.badge.res.ok { background: rgba(43,107,86,0.1); color: var(--ji-emerald); }
.badge.res.no { background: #fef2f2; color: #b91c1c; }
.badge.res.wait { background: var(--ji-accent-soft); color: var(--ji-accent-dark); }

.ic-body { display: grid; grid-template-columns: 1.3fr 0.7fr; gap: 16px; margin-bottom: 16px; }
.ic-block { padding: 16px 20px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); }
.ic-block.advice { background: var(--ji-accent-soft); border-color: rgba(201,100,66,0.22); }
.ic-block label { display: block; font-size: 12px; font-weight: 600; color: var(--ji-text-tertiary); margin-bottom: 6px; }
.ic-block.advice label { color: var(--ji-accent-dark); }
.ic-block p { margin: 0; font-size: 14.5px; line-height: 1.8; color: var(--ji-ink); white-space: pre-wrap; }

.ic-foot { display: flex; justify-content: space-between; align-items: center; padding-top: 12px; border-top: 1px solid var(--ji-border); }
.ic-meta { font-size: 13px; color: var(--ji-text-tertiary); }
.ic-actions { display: flex; align-items: center; gap: 10px; }
.like-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 32px; padding: 0 12px; border-radius: 6px;
  border: 1px solid var(--ji-border-strong); background: #fff; color: var(--ji-text-secondary);
  font-size: 13px; cursor: pointer;
  transition: border-color 0.14s ease, color 0.14s ease, background-color 0.14s ease, transform 0.12s var(--ji-ease-out);
}
.like-btn:hover { border-color: var(--ji-ink); color: var(--ji-ink); }
.like-btn:active { transform: scale(0.95); }
.like-btn.active { border-color: var(--ji-accent); color: var(--ji-accent-dark); background: var(--ji-accent-soft); }
.del-btn { border: 0; background: transparent; color: #b91c1c; font-size: 13px; cursor: pointer; transition: opacity 0.14s ease; }
.del-btn:hover { opacity: 0.78; }

@media (max-width: 900px) {
  .ic-body { grid-template-columns: 1fr; }
  .iv-search { min-width: 100%; }
}
</style>
