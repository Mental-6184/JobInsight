<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ChatDotRound,
  Delete,
  Picture,
  Plus,
  Search,
  Share,
  User as UserIcon
} from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createCommunityCommentApi,
  createCommunityPostApi,
  deleteCommunityPostApi,
  listCommunityCommentsApi,
  listCommunityPostsApi,
  listFriendsApi,
  sendFriendRequestApi,
  sendMessageApi,
  toggleCommunityLikeApi,
  uploadCommunityImageApi
} from '@/api/community'
import { searchJobsApi } from '@/api/job'
import { useAuthStore } from '@/stores/auth'
import { loadInterviewPosts, type InterviewPost } from '@/utils/interviewStore'
import type {
  CommunityCommentItem,
  CommunityPostItem,
  CommunityPostType,
  FriendRelationItem,
  JobVO
} from '@/types/api'
import CommunitySubNav from '@/components/CommunitySubNav.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import SpringLikeButton from '@/components/ui/SpringLikeButton.vue'
import EmojiPickerPopover from '@/components/EmojiPickerPopover.vue'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const typeTabs: Array<{ key: '' | CommunityPostType; label: string }> = [
  { key: '', label: '全部动态' },
  { key: 'OFFER', label: '晒 Offer' },
  { key: 'INTERVIEW', label: '面经转发' },
  { key: 'CHAT', label: '日常聊聊' },
  { key: 'HELP', label: '求职互助' }
]

const hotTopics = ['晒Offer', '面经分享', '求职吐槽', '经验交流', '日常聊聊', '内推互助']

const posts = ref<CommunityPostItem[]>([])
const total = ref(0)
const loading = ref(false)
const activeType = ref<'' | CommunityPostType>('')
const activeTopic = ref('')
const feedSort = ref<'latest' | 'hot'>('latest')
const keyword = ref('')
const friends = ref<FriendRelationItem[]>([])
const interviewOptions = ref<InterviewPost[]>(loadInterviewPosts().filter((p) => (p.status || 'PUBLISHED') === 'PUBLISHED'))

const sortedPosts = computed(() => {
  if (feedSort.value === 'latest') return posts.value
  return [...posts.value].sort((a, b) => {
    if (b.pinned !== a.pinned) return b.pinned - a.pinned
    const scoreB = (b.likeCount || 0) * 2 + (b.commentCount || 0) * 3
    const scoreA = (a.likeCount || 0) * 2 + (a.commentCount || 0) * 3
    return scoreB - scoreA
  })
})

// 发布框（新增 JOB_SHARE 模式：支持搜索并附带真实在招岗位卡片到广场）
type ComposerKind = CommunityPostType | 'JOB_SHARE'
const composerKind = ref<ComposerKind>('CHAT')
const jobOptions = ref<JobVO[]>([])
const jobSearching = ref(false)
const selectedJobCard = ref<{
  jobId: number
  companyName: string
  title: string
  city: string
  salaryRaw: string
} | null>(null)

async function searchComposerJobs(q = '') {
  jobSearching.value = true
  try {
    const res = await searchJobsApi({
      keyword: q.trim() || undefined,
      status: 'ACTIVE',
      sortBy: 'salary_desc',
      page: 1,
      size: 12
    })
    jobOptions.value = res.records || []
  } finally {
    jobSearching.value = false
  }
}

function pickJobOption(id: number) {
  const hit = jobOptions.value.find((j) => j.id === id)
  if (!hit) return
  selectedJobCard.value = {
    jobId: hit.id,
    companyName: hit.companyName,
    title: hit.title,
    city: hit.city || '全国',
    salaryRaw: hit.salaryRaw || '校招直投'
  }
}

// 发布框
const imgInputRef = ref<HTMLInputElement | null>(null)
const uploadingImg = ref(false)
const publishing = ref(false)
const composer = reactive({
  postType: 'CHAT' as CommunityPostType,
  topic: '日常聊聊',
  title: '',
  content: '',
  images: [] as string[],
  offer: {
    company: '',
    role: '',
    city: '',
    package: '',
    bonus: '',
    education: '本科'
  },
  selectedInterviewId: ''
})

// 评论展开缓存与引用回复
const openCommentIds = ref<Set<number>>(new Set())
const commentsMap = ref<Record<number, CommunityCommentItem[]>>({})
const commentDrafts = ref<Record<number, string>>({})
const commentReplyTo = ref<Record<number, { userId: number; nickname: string } | null>>({})
const commentLoading = ref<Record<number, boolean>>({})

// 转发动态给好友弹窗
const forwardDlgOpen = ref(false)
const forwardingPost = ref<CommunityPostItem | null>(null)

function openForwardModal(post: CommunityPostItem) {
  forwardingPost.value = post
  forwardDlgOpen.value = true
}

async function forwardPostToFriend(friend: FriendRelationItem) {
  const post = forwardingPost.value
  if (!post) return
  let msgType: 'TEXT' | 'OFFER' | 'INTERVIEW' = 'TEXT'
  let payload: any = undefined
  let content = post.title ? `分享动态：${post.title}\n${post.content.slice(0, 120)}` : `分享动态：${post.content.slice(0, 140)}`
  if (post.postType === 'OFFER' && post.sharePayload) {
    msgType = 'OFFER'
    payload = post.sharePayload
    content = `${post.sharePayload.company} · ${post.sharePayload.role}`
  } else if (post.postType === 'INTERVIEW' && post.sharePayload) {
    msgType = 'INTERVIEW'
    payload = post.sharePayload
    content = `${post.sharePayload.companyName} · ${post.sharePayload.round}面经`
  }
  await sendMessageApi({ receiverId: friend.user.userId, msgType, content, payload })
  forwardDlgOpen.value = false
  ElMessage.success(`已转发给「${friend.user.nickname}」`)
  window.dispatchEvent(new Event('ji-community-unread-refresh'))
}

async function onComposerPaste(e: ClipboardEvent) {
  const items = Array.from(e.clipboardData?.items || [])
  const imgItems = items.filter((it) => it.type.startsWith('image/'))
  if (!imgItems.length) return
  const remain = 4 - composer.images.length
  if (remain <= 0) {
    ElMessage.warning('每条动态最多上传 4 张图片')
    return
  }
  e.preventDefault()
  uploadingImg.value = true
  try {
    for (const item of imgItems.slice(0, remain)) {
      const f = item.getAsFile()
      if (!f) continue
      const res = await uploadCommunityImageApi(f)
      composer.images.push(res.url)
    }
    ElMessage.success('已粘贴截图')
  } finally {
    uploadingImg.value = false
  }
}

function onComposerKeydown(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
    e.preventDefault()
    publishPost()
  }
}

// 图片灯箱预览
const previewOpen = ref(false)
const previewImgUrl = ref('')
function openPreview(url: string) {
  previewImgUrl.value = url
  previewOpen.value = true
}

const roleTagText = (role?: string) => {
  if (role === 'ROLE_ADMIN') return '管理员'
  if (role === 'ROLE_OPERATOR') return '运营'
  if (role === 'ROLE_PROMOTER') return '推广员'
  return ''
}

const postTypeLabel: Record<string, string> = {
  CHAT: '动态',
  OFFER: 'Offer',
  INTERVIEW: '面经',
  HELP: '互助'
}

const selectedInterview = computed(() =>
  interviewOptions.value.find((i) => i.id === composer.selectedInterviewId) || null
)

function fmtTime(iso?: string): string {
  if (!iso) return '刚刚'
  const t = new Date(iso.replace(' ', 'T')).getTime()
  if (!Number.isFinite(t)) return iso.slice(5, 16)
  const diff = Math.max(0, Date.now() - t)
  const min = Math.floor(diff / 60000)
  if (min < 1) return '刚刚'
  if (min < 60) return `${min} 分钟前`
  const hr = Math.floor(min / 60)
  if (hr < 24) return `${hr} 小时前`
  return iso.slice(5, 16).replace('T', ' ')
}

async function fetchPosts() {
  loading.value = true
  try {
    const res = await listCommunityPostsApi({
      postType: activeType.value || undefined,
      topic: activeTopic.value || undefined,
      keyword: keyword.value.trim() || undefined,
      page: 1,
      size: 25
    })
    posts.value = res.records || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

async function fetchFriends() {
  try {
    const res = await listFriendsApi()
    friends.value = res.friends || []
  } catch {
    // ignore
  }
}

function switchComposerType(type: ComposerKind) {
  composerKind.value = type
  if (type === 'JOB_SHARE') {
    composer.postType = 'HELP'
    composer.topic = '内推互助'
    if (!jobOptions.value.length) searchComposerJobs()
    return
  }
  composer.postType = type
  if (type === 'OFFER') composer.topic = '晒Offer'
  else if (type === 'INTERVIEW') composer.topic = '面经分享'
  else if (type === 'HELP') composer.topic = '求职互助'
  else composer.topic = '日常聊聊'
}

function appendEmojiToComposer(emoji: string) {
  composer.content += emoji
}

async function onImageSelected(e: Event) {
  const input = e.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (!files.length) return
  const remain = 4 - composer.images.length
  if (remain <= 0) {
    ElMessage.warning('每条动态最多上传 4 张图片')
    return
  }
  uploadingImg.value = true
  try {
    for (const file of files.slice(0, remain)) {
      const res = await uploadCommunityImageApi(file)
      composer.images.push(res.url)
    }
    ElMessage.success('图片已上传')
  } finally {
    uploadingImg.value = false
  }
}

function removeImage(idx: number) {
  composer.images.splice(idx, 1)
}

async function publishPost() {
  let sharePayload: Record<string, any> | null = null
  if (composerKind.value === 'JOB_SHARE') {
    if (!selectedJobCard.value) {
      ElMessage.warning('请先选择一条要分享讨论的在招岗位')
      return
    }
    composer.postType = 'HELP'
    sharePayload = {
      cardKind: 'JOB',
      ...selectedJobCard.value
    }
  } else if (composer.postType === 'OFFER') {
    if (!composer.offer.company.trim() || !composer.offer.role.trim()) {
      ElMessage.warning('请填写 Offer 的企业与岗位名称')
      return
    }
    sharePayload = {
      company: composer.offer.company.trim(),
      role: composer.offer.role.trim(),
      city: composer.offer.city.trim(),
      package: composer.offer.package.trim(),
      bonus: composer.offer.bonus.trim(),
      education: composer.offer.education
    }
  } else if (composer.postType === 'INTERVIEW') {
    const iv = selectedInterview.value
    if (!iv) {
      ElMessage.warning('请选择一条要转发的面经记录')
      return
    }
    sharePayload = {
      companyName: iv.companyName,
      role: iv.role,
      round: iv.round,
      difficulty: iv.difficulty,
      excerpt: iv.questions.slice(0, 180)
    }
  }

  if (!composer.content.trim() && !composer.images.length && !sharePayload) {
    ElMessage.warning('写点什么、传张图或选张卡片再发布吧')
    return
  }

  publishing.value = true
  try {
    const created = await createCommunityPostApi({
      postType: composer.postType,
      topic: composer.topic,
      title: composer.title.trim() || undefined,
      content: composer.content.trim(),
      images: composer.images,
      sharePayload
    })
    posts.value = [created, ...posts.value]
    total.value += 1
    composer.title = ''
    composer.content = ''
    composer.images = []
    composer.offer = { company: '', role: '', city: '', package: '', bonus: '', education: '本科' }
    composer.selectedInterviewId = ''
    selectedJobCard.value = null
    ElMessage.success('发布成功')
  } finally {
    publishing.value = false
  }
}

async function onToggleLike(post: CommunityPostItem) {
  const res = await toggleCommunityLikeApi(post.id)
  post.liked = res.liked
  post.likeCount = res.likeCount
}

async function toggleComments(post: CommunityPostItem) {
  const next = new Set(openCommentIds.value)
  if (next.has(post.id)) {
    next.delete(post.id)
    openCommentIds.value = next
    return
  }
  next.add(post.id)
  openCommentIds.value = next
  commentLoading.value = { ...commentLoading.value, [post.id]: true }
  try {
    const list = await listCommunityCommentsApi(post.id)
    commentsMap.value = { ...commentsMap.value, [post.id]: list }
  } finally {
    commentLoading.value = { ...commentLoading.value, [post.id]: false }
  }
}

async function submitComment(post: CommunityPostItem) {
  const text = (commentDrafts.value[post.id] || '').trim()
  if (!text) return
  const reply = commentReplyTo.value[post.id]
  const created = await createCommunityCommentApi(post.id, text, reply?.userId)
  const list = commentsMap.value[post.id] || []
  commentsMap.value = { ...commentsMap.value, [post.id]: [...list, created] }
  commentDrafts.value = { ...commentDrafts.value, [post.id]: '' }
  commentReplyTo.value = { ...commentReplyTo.value, [post.id]: null }
  post.commentCount += 1
}

function startReplyComment(postId: number, c: CommunityCommentItem) {
  commentReplyTo.value = {
    ...commentReplyTo.value,
    [postId]: { userId: c.userId, nickname: c.author?.nickname || '同学' }
  }
}

function appendEmojiToComment(postId: number, emoji: string) {
  commentDrafts.value = {
    ...commentDrafts.value,
    [postId]: (commentDrafts.value[postId] || '') + emoji
  }
}

async function onDeletePost(post: CommunityPostItem) {
  await ElMessageBox.confirm('确认删除这条动态吗？', '删除动态', { type: 'warning' })
  await deleteCommunityPostApi(post.id)
  posts.value = posts.value.filter((p) => p.id !== post.id)
  total.value = Math.max(0, total.value - 1)
  ElMessage.success('已删除')
}

async function onAddFriend(post: CommunityPostItem) {
  const res = await sendFriendRequestApi(post.userId, `你好，在聊天广场看到你的动态～`)
  post.friendStatus = res.status === 'ACCEPTED' ? 'ACCEPTED' : 'PENDING_OUT'
  ElMessage.success(res.message)
  window.dispatchEvent(new Event('ji-community-unread-refresh'))
}

function goChat(userId: number) {
  router.push({ path: '/community/chat', query: { peerId: String(userId) } })
}

function canDelete(post: CommunityPostItem): boolean {
  return authStore.isOperator || post.userId === authStore.user?.userId
}

onMounted(() => {
  // 支持从岗位/面经/Offer 页跳转自动预填转发卡片
  if (route.query.shareJob === '1' && route.query.jobId) {
    switchComposerType('JOB_SHARE')
    selectedJobCard.value = {
      jobId: Number(route.query.jobId),
      companyName: String(route.query.company || '招聘企业'),
      title: String(route.query.role || '校招岗位'),
      city: String(route.query.city || '全国'),
      salaryRaw: String(route.query.pkg || '校招直投')
    }
    composer.content = `有人投递过「${selectedJobCard.value.companyName} - ${selectedJobCard.value.title}」吗？求交流笔面试进度或内推码～`
  } else if (route.query.shareInterviewId) {
    const id = String(route.query.shareInterviewId)
    if (interviewOptions.value.some((i) => i.id === id)) {
      switchComposerType('INTERVIEW')
      composer.selectedInterviewId = id
      composer.content = '转发一篇值得参考的面经复盘，大家一起看看～'
    }
  } else if (route.query.shareOffer === '1') {
    switchComposerType('OFFER')
    composer.offer.company = String(route.query.company || '')
    composer.offer.role = String(route.query.role || '')
    composer.offer.city = String(route.query.city || '')
    composer.offer.package = String(route.query.pkg || '')
  }
  fetchPosts()
  fetchFriends()
})

watch(keyword, (val, oldVal) => {
  if (oldVal && oldVal.trim() && !val.trim()) {
    fetchPosts()
  }
})
</script>

<template>
  <div class="cp-shell">
    <CommunitySubNav />
    <div class="cp-scroll">
      <div class="ji-container cp-page">

    <header class="cp-head">
      <div>
        <span class="eyebrow">JOBINSIGHT COMMUNITY · PLAZA</span>
        <h1>职析社区 · 动态广场</h1>
        <p>晒 Offer、转面经、荐岗位或求内推互助；遇到同频的同学可一键加好友并进入一体化私聊工作台。</p>
      </div>
      <div class="cp-search-wrap">
        <el-input
          v-model="keyword"
          placeholder="搜索动态、Offer 或面经..."
          clearable
          style="width: 240px"
          @keyup.enter="fetchPosts"
          @clear="fetchPosts"
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
      </div>
    </header>

    <div class="cp-layout">
      <!-- 左侧主内容流 -->
      <main class="cp-main">
        <!-- 发布器（编辑风文档流创作器） -->
        <section class="cp-composer">
          <div class="cc-header">
            <div class="cc-seg" role="tablist" aria-label="选择发布类型">
              <button
                v-for="t in [
                  { key: 'CHAT', label: '发动态' },
                  { key: 'OFFER', label: '晒 Offer' },
                  { key: 'JOB_SHARE', label: '荐岗位' },
                  { key: 'INTERVIEW', label: '转面经' },
                  { key: 'HELP', label: '求职互助' }
                ]"
                :key="t.key"
                type="button"
                class="cc-seg-btn"
                :class="{ active: composerKind === t.key }"
                @click="switchComposerType(t.key as any)"
              >
                {{ t.label }}
              </button>
            </div>
            <span class="cc-shortcut-hint">Ctrl + Enter 发布</span>
          </div>

          <div class="cc-editor-body">
            <input
              v-model="composer.title"
              type="text"
              class="cc-title-input"
              maxlength="80"
              placeholder="添加标题（可选）"
            />

            <textarea
              v-model="composer.content"
              class="cc-textarea"
              rows="3"
              maxlength="1500"
              placeholder="分享今天的校招进展、面经复盘、Offer 选择或求职心得… 支持粘贴截图"
              @paste="onComposerPaste"
              @keydown="onComposerKeydown"
            />

            <!-- 在招岗位选择器 -->
            <div v-if="composerKind === 'JOB_SHARE'" class="cc-card-editor iv">
              <el-select
                :model-value="selectedJobCard?.jobId"
                filterable
                remote
                :remote-method="searchComposerJobs"
                :loading="jobSearching"
                placeholder="输入公司或岗位关键词，从在招岗位库选择一条卡片..."
                style="width: 100%"
                @change="pickJobOption"
              >
                <el-option
                  v-for="jb in jobOptions"
                  :key="jb.id"
                  :label="`${jb.companyName} · ${jb.title}（${jb.city || '全国'} · ${jb.salaryRaw || '校招直投'}）`"
                  :value="jb.id"
                />
              </el-select>
              <div v-if="selectedJobCard" class="cc-job-picked">
                <strong>已关联岗位：{{ selectedJobCard.companyName }} · {{ selectedJobCard.title }}</strong>
                <span>{{ selectedJobCard.city }} · {{ selectedJobCard.salaryRaw }}</span>
              </div>
            </div>

            <!-- Offer 结构化卡片编辑区 -->
            <div v-else-if="composerKind === 'OFFER'" class="cc-card-editor offer">
              <input v-model="composer.offer.company" placeholder="公司名称（必填）*" />
              <input v-model="composer.offer.role" placeholder="岗位名称（必填）*" />
              <input v-model="composer.offer.city" placeholder="城市（如 杭州）" />
              <input v-model="composer.offer.package" placeholder="薪资包（如 20k × 15薪）" />
              <input v-model="composer.offer.bonus" placeholder="签字费/补贴/福利（可选）" />
              <select v-model="composer.offer.education">
                <option value="本科">本科</option>
                <option value="硕士">硕士</option>
                <option value="博士">博士</option>
                <option value="大专">大专</option>
              </select>
            </div>

            <!-- 面经转发选择器 -->
            <div v-else-if="composerKind === 'INTERVIEW'" class="cc-card-editor iv">
              <el-select
                v-model="composer.selectedInterviewId"
                placeholder="从面经库选择一篇要转发的面经真题"
                style="width: 100%"
              >
                <el-option
                  v-for="iv in interviewOptions"
                  :key="iv.id"
                  :label="`${iv.companyName} · ${iv.role}（${iv.round}）`"
                  :value="iv.id"
                />
              </el-select>
              <p v-if="selectedInterview" class="cc-iv-preview">
                {{ selectedInterview.questions.slice(0, 120) }}…
              </p>
            </div>

            <!-- 图片缩略图预览 -->
            <div v-if="composer.images.length" class="cc-img-grid">
              <div v-for="(url, idx) in composer.images" :key="url" class="cc-img-box">
                <img :src="url" alt="待发布图片" @click="openPreview(url)" />
                <button type="button" @click="removeImage(idx)">×</button>
              </div>
            </div>
          </div>

          <div class="cc-foot">
            <div class="cc-tools">
              <div class="cc-emoji-wrap" title="插入表情">
                <EmojiPickerPopover @select="appendEmojiToComposer" />
              </div>
              <button
                type="button"
                class="cc-tool-btn"
                :disabled="uploadingImg || composer.images.length >= 4"
                @click="imgInputRef?.click()"
              >
                <el-icon><Picture /></el-icon>
                <span>{{ uploadingImg ? '上传中…' : composer.images.length ? `图片 ${composer.images.length}/4` : '图片' }}</span>
              </button>
              <label class="cc-topic-pill">
                <span class="ctp-hash">#</span>
                <select v-model="composer.topic" class="cc-topic-select" aria-label="选择话题">
                  <option v-for="tp in hotTopics" :key="tp" :value="tp">{{ tp }}</option>
                </select>
              </label>
            </div>
            <div class="cc-right-pub">
              <span class="cc-char-count">{{ composer.content.length }}/1500</span>
              <button type="button" class="cc-send-btn" :disabled="publishing" @click="publishPost">
                {{ publishing ? '发布中…' : '发布动态 →' }}
              </button>
            </div>
          </div>

          <input
            ref="imgInputRef"
            type="file"
            accept="image/jpeg,image/png,image/webp,image/gif"
            multiple
            style="display: none"
            @change="onImageSelected"
          />
        </section>

        <!-- 分类筛选条 -->
        <div class="cp-filters">
          <div class="cf-tabs">
            <button
              v-for="t in typeTabs"
              :key="t.key"
              type="button"
              class="cf-tab"
              :class="{ active: activeType === t.key }"
              @click="activeType = t.key; activeTopic = ''; fetchPosts()"
            >
              {{ t.label }}
            </button>
          </div>
          <div class="cf-right">
            <span v-if="activeTopic" class="cf-topic-chip" @click="activeTopic = ''; fetchPosts()">
              # {{ activeTopic }} ×
            </span>
            <div class="cf-sort">
              <button type="button" :class="{ active: feedSort === 'latest' }" @click="feedSort = 'latest'">最新</button>
              <button type="button" :class="{ active: feedSort === 'hot' }" @click="feedSort = 'hot'">热议</button>
            </div>
          </div>
        </div>

        <!-- 动态流 -->
        <div v-if="loading" class="cp-empty">正在加载广场动态…</div>
        <div v-else-if="!sortedPosts.length" class="cp-empty">还没有相关动态，来发第一条吧！</div>

        <article v-for="p in sortedPosts" :key="p.id" class="cp-post-card" :class="{ pinned: p.pinned === 1 }">
          <div class="post-head">
            <UserAvatar :avatar="p.author?.avatar" :name="p.author?.nickname || 'U'" :size="38" />
            <div class="ph-meta">
              <div class="ph-name-row">
                <strong>{{ p.author?.nickname || '职析用户' }}</strong>
                <span v-if="roleTagText(p.author?.role)" class="ph-role">{{ roleTagText(p.author?.role) }}</span>
                <span class="ph-type" :class="p.postType.toLowerCase()">{{ p.pinned === 1 ? '置顶 · ' : '' }}{{ postTypeLabel[p.postType] || '动态' }}</span>
              </div>
              <small>{{ fmtTime(p.createdAt) }} · # {{ p.topic }}</small>
            </div>

            <div class="ph-actions">
              <template v-if="p.friendStatus !== 'SELF'">
                <button
                  v-if="p.friendStatus === 'NONE'"
                  type="button"
                  class="ph-mini-btn"
                  @click="onAddFriend(p)"
                >
                  <el-icon><Plus /></el-icon> 加好友
                </button>
                <span v-else-if="p.friendStatus === 'PENDING_OUT'" class="ph-state-txt">已申请</span>
                <button type="button" class="ph-mini-btn dark" @click="goChat(p.userId)">
                  私信
                </button>
              </template>
              <button v-if="canDelete(p)" type="button" class="ph-del-btn" title="删除" @click="onDeletePost(p)">
                <el-icon><Delete /></el-icon>
              </button>
            </div>
          </div>

          <h3 v-if="p.title" class="post-title">{{ p.title }}</h3>
          <p v-if="p.content" class="post-content">{{ p.content }}</p>

          <!-- 在招岗位分享卡片（新增！） -->
          <div
            v-if="p.sharePayload?.cardKind === 'JOB'"
            class="share-iv-card job-plaza-card"
            @click="router.push(`/jobs/${p.sharePayload.jobId}`)"
          >
            <div class="siv-head">
              <span class="siv-badge">在招岗位</span>
              <strong>{{ p.sharePayload.companyName }} · {{ p.sharePayload.title }}</strong>
              <span class="jpc-sal">{{ p.sharePayload.salaryRaw || '校招直投' }}</span>
            </div>
            <div class="jpc-foot">
              <span>{{ p.sharePayload.city || '全国' }}</span>
              <span class="siv-link">查看岗位详情与投递入口 →</span>
            </div>
          </div>

          <!-- Offer 展示卡片 -->
          <div v-else-if="p.postType === 'OFFER' && p.sharePayload" class="share-offer-card">
            <div class="soc-head">
              <span class="soc-badge">OFFER</span>
              <strong>{{ p.sharePayload.company }}</strong>
              <span class="soc-city">{{ p.sharePayload.city || '全国' }}</span>
            </div>
            <div class="soc-body">
              <div class="soc-role">{{ p.sharePayload.role }}</div>
              <div class="soc-pkg">{{ p.sharePayload.package || '薪资保密' }}</div>
            </div>
            <div v-if="p.sharePayload.bonus || p.sharePayload.education" class="soc-foot">
              <span v-if="p.sharePayload.education">{{ p.sharePayload.education }}</span>
              <span v-if="p.sharePayload.bonus">{{ p.sharePayload.bonus }}</span>
            </div>
          </div>

          <!-- 面经转发卡片 -->
          <div v-else-if="p.postType === 'INTERVIEW' && p.sharePayload" class="share-iv-card">
            <div class="siv-head">
              <span class="siv-badge">面经转发 · {{ p.sharePayload.round }}</span>
              <strong>{{ p.sharePayload.companyName }} · {{ p.sharePayload.role }}</strong>
              <span v-if="p.sharePayload.difficulty" class="siv-diff">{{ p.sharePayload.difficulty }}</span>
            </div>
            <p class="siv-excerpt">{{ p.sharePayload.excerpt }}</p>
            <button type="button" class="siv-link" @click="router.push('/interviews')">前往面经专区查看全部 →</button>
          </div>

          <!-- 多图展示 -->
          <div v-if="p.images?.length" class="post-img-grid" :class="`c-${Math.min(4, p.images.length)}`">
            <img
              v-for="img in p.images"
              :key="img"
              :src="img"
              alt="动态图片"
              @click="openPreview(img)"
            />
          </div>

          <div class="post-foot">
            <SpringLikeButton
              :active="Boolean(p.liked)"
              :count="p.likeCount || 0"
              label="赞"
              active-label="已赞"
              @click="onToggleLike(p)"
            />
            <button type="button" class="pf-btn" @click="toggleComments(p)">
              <el-icon><ChatDotRound /></el-icon>
              <span>评论 {{ p.commentCount || 0 }}</span>
            </button>
            <button type="button" class="pf-btn" @click="openForwardModal(p)">
              <el-icon><Share /></el-icon>
              <span>转发给好友</span>
            </button>
          </div>

          <!-- 评论抽屉 -->
          <div v-if="openCommentIds.has(p.id)" class="post-comments">
            <div v-if="commentLoading[p.id]" class="pc-empty">加载评论中…</div>
            <div v-else-if="!(commentsMap[p.id]?.length)" class="pc-empty">暂无评论，抢个沙发吧</div>
            <div v-else class="pc-list">
              <div v-for="c in commentsMap[p.id]" :key="c.id" class="pc-item">
                <UserAvatar :avatar="c.author?.avatar" :name="c.author?.nickname || 'U'" :size="26" />
                <div class="pc-body">
                  <div class="pc-meta">
                    <span>
                      <strong>{{ c.author?.nickname }}</strong>
                      <em v-if="c.replyTo?.nickname" class="pc-reply-tag">回复 {{ c.replyTo.nickname }}</em>
                    </span>
                    <span class="pc-meta-r">
                      <small>{{ fmtTime(c.createdAt) }}</small>
                      <button type="button" class="pc-reply-btn" @click="startReplyComment(p.id, c)">回复</button>
                    </span>
                  </div>
                  <p>{{ c.content }}</p>
                </div>
              </div>
            </div>
            <div v-if="commentReplyTo[p.id]" class="pc-replying-bar">
              <span>正在回复 <strong>@{{ commentReplyTo[p.id]?.nickname }}</strong></span>
              <button type="button" @click="commentReplyTo = { ...commentReplyTo, [p.id]: null }">取消</button>
            </div>
            <div class="pc-input-row">
              <EmojiPickerPopover @select="(em) => appendEmojiToComment(p.id, em)" />
              <input
                v-model="commentDrafts[p.id]"
                type="text"
                maxlength="500"
                :placeholder="commentReplyTo[p.id] ? `回复 @${commentReplyTo[p.id]?.nickname}…` : '写下你的评论…'"
                @keyup.enter="submitComment(p)"
              />
              <button type="button" @click="submitComment(p)">发送</button>
            </div>
          </div>
        </article>
      </main>

      <!-- 右侧边栏 -->
      <aside class="cp-side">
        <div class="side-card user-card">
          <div class="uc-row">
            <UserAvatar
              :avatar="authStore.user?.avatar"
              :name="authStore.user?.nickname || authStore.user?.username || 'U'"
              :size="44"
            />
            <div>
              <strong>{{ authStore.user?.nickname || authStore.user?.username }}</strong>
              <small>@{{ authStore.user?.username }}</small>
            </div>
          </div>
          <div class="uc-stats">
            <div><strong>{{ total }}</strong><span>广场动态</span></div>
            <div><strong>{{ friends.length }}</strong><span>我的好友</span></div>
          </div>
          <div class="uc-btns">
            <button type="button" class="uc-btn dark" @click="router.push('/community/chat')">消息与私聊</button>
            <button type="button" class="uc-btn" @click="router.push({ path: '/community/chat', query: { tab: 'discover' } })">找同学</button>
          </div>
        </div>

        <div class="side-card">
          <h4>热门话题</h4>
          <div class="topic-list">
            <button
              v-for="tp in hotTopics"
              :key="tp"
              type="button"
              class="topic-chip"
              :class="{ active: activeTopic === tp }"
              @click="activeTopic = activeTopic === tp ? '' : tp; fetchPosts()"
            >
              # {{ tp }}
            </button>
          </div>
        </div>

        <div class="side-card">
          <div class="sc-head">
            <h4>快捷私聊好友</h4>
            <button type="button" @click="router.push({ path: '/community/chat', query: { tab: 'contacts' } })">通讯录 →</button>
          </div>
          <div v-if="!friends.length" class="sc-empty">
            <el-icon><UserIcon /></el-icon>
            <span>还没有好友，去通讯录搜搜同学吧</span>
          </div>
          <button
            v-for="f in friends.slice(0, 6)"
            :key="f.relationId"
            type="button"
            class="sc-friend-row"
            @click="goChat(f.user.userId)"
          >
            <UserAvatar :avatar="f.user.avatar" :name="f.user.nickname" :size="30" />
            <div class="sfr-meta">
              <strong>{{ f.user.nickname }}</strong>
              <small>@{{ f.user.username }}</small>
            </div>
            <span class="sfr-cta">聊天</span>
          </button>
        </div>
      </aside>
    </div>

    <!-- 转发给好友弹窗 -->
    <el-dialog v-model="forwardDlgOpen" title="转发动态给好友" width="420px" align-center destroy-on-close>
      <div v-if="!friends.length" class="fwd-empty">
        你还没有好友，先去<button type="button" @click="forwardDlgOpen = false; router.push({ path: '/community/chat', query: { tab: 'discover' } })">找同学添加好友</button>吧。
      </div>
      <div v-else class="fwd-list">
        <button
          v-for="f in friends"
          :key="f.relationId"
          type="button"
          class="fwd-row"
          @click="forwardPostToFriend(f)"
        >
          <UserAvatar :avatar="f.user.avatar" :name="f.user.nickname" :size="34" />
          <div class="fwd-meta">
            <strong>{{ f.user.nickname }}</strong>
            <small>@{{ f.user.username }}</small>
          </div>
          <span>发送 →</span>
        </button>
      </div>
    </el-dialog>

    <!-- 图片灯箱预览 -->
    <el-dialog v-model="previewOpen" width="auto" align-center destroy-on-close class="img-lightbox-dlg">
      <img v-if="previewImgUrl" :src="previewImgUrl" alt="大图预览" style="max-width: 82vw; max-height: 82vh; border-radius: 10px; display: block" />
    </el-dialog>
      </div>
    </div>
  </div>
</template>

<style scoped>
.cp-shell { height: 100%; display: flex; flex-direction: column; overflow: hidden; }
.cp-scroll { flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; }
.cp-page { padding: 30px 0 64px; }
.cp-head {
  display: flex; justify-content: space-between; align-items: flex-end; gap: 16px; flex-wrap: wrap;
  padding-bottom: 20px; border-bottom: 1px solid var(--ji-border);
  margin-bottom: 24px;
}
.eyebrow { display: inline-block; font-family: var(--ji-font-mono); font-size: 12px; font-weight: 600; letter-spacing: 0.12em; color: var(--ji-accent); margin-bottom: 6px; }
.cp-head h1 { margin: 0 0 6px; font-family: var(--ji-font-serif); font-size: 34px; font-weight: 500; color: var(--ji-ink); letter-spacing: -0.025em; line-height: 1.15; }
.cp-head p { margin: 0; font-size: 14.5px; color: var(--ji-text-secondary); }

.cp-layout { display: grid; grid-template-columns: minmax(0, 1fr) 320px; gap: 28px; align-items: start; }
.cp-main { display: flex; flex-direction: column; gap: 18px; min-width: 0; }

/* 发布器（编辑风文档流创作器） */
.cp-composer {
  background: #ffffff;
  border: 1px solid rgba(20, 20, 19, 0.11);
  border-radius: 12px;
  overflow: hidden;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}
.cp-composer:focus-within {
  border-color: rgba(20, 20, 19, 0.36);
  box-shadow: 0 12px 32px -22px rgba(20, 20, 19, 0.18);
}

.cc-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 18px;
  background: #faf9f5;
  border-bottom: 1px solid var(--ji-border);
  flex-wrap: wrap;
}
.cc-seg {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 3px;
  border-radius: 7px;
  background: #efede6;
}
.cc-seg-btn {
  height: 28px;
  padding: 0 12px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.cc-seg-btn:hover {
  color: var(--ji-ink);
}
.cc-seg-btn.active {
  background: #ffffff;
  color: var(--ji-ink);
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(20, 20, 19, 0.08);
}
.cc-shortcut-hint {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  color: var(--ji-text-tertiary);
}

.cc-editor-body {
  padding: 18px 22px 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.cc-title-input {
  width: 100%;
  border: 0;
  padding: 2px 0;
  font-size: 16.5px;
  font-weight: 600;
  color: var(--ji-ink);
  outline: none;
  background: transparent;
}
.cc-title-input::placeholder {
  color: #a5a39b;
  font-weight: 500;
}
.cc-textarea {
  width: 100%;
  min-height: 76px;
  border: 0;
  resize: none;
  outline: none;
  background: transparent;
  font-family: inherit;
  font-size: 14.5px;
  line-height: 1.7;
  color: var(--ji-ink);
}
.cc-textarea::placeholder {
  color: #8f8d85;
}
.cc-card-editor {
  padding: 14px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border);
}
.cc-card-editor.offer { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.cc-card-editor.offer input,
.cc-card-editor.offer select {
  height: 36px; padding: 0 10px; border-radius: 6px; border: 1px solid var(--ji-border-strong);
  background: #fff; font-size: 13px; color: var(--ji-ink); outline: none;
}
.cc-iv-preview { margin: 8px 0 0; font-size: 13px; color: var(--ji-text-secondary); line-height: 1.55; }
.cc-job-picked {
  margin-top: 8px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  color: var(--ji-ink);
}
.cc-job-picked span {
  font-family: var(--ji-font-mono);
  color: var(--ji-accent);
  font-weight: 600;
}
.cf-right { display: flex; align-items: center; gap: 10px; padding-bottom: 6px; }
.cf-sort { display: inline-flex; padding: 2px; border-radius: 5px; background: var(--ji-surface-soft); border: 1px solid var(--ji-border); }
.cf-sort button { border: 0; background: transparent; padding: 3px 10px; border-radius: 4px; font-size: 12px; color: var(--ji-text-secondary); cursor: pointer; }
.cf-sort button.active { background: #ffffff; color: var(--ji-ink); font-weight: 600; }
.job-plaza-card {
  cursor: pointer;
  transition: border-color 0.16s ease, box-shadow 0.16s ease, transform 0.16s var(--ji-ease-out);
}
.job-plaza-card:hover {
  border-color: var(--ji-ink);
  transform: translateY(-1px);
  box-shadow: var(--ji-shadow-hover);
}
.jpc-sal { margin-left: auto; font-family: var(--ji-font-mono); font-size: 14px; font-weight: 700; color: var(--ji-accent); }
.jpc-foot { display: flex; justify-content: space-between; align-items: center; font-size: 12.5px; color: var(--ji-text-tertiary); margin-top: 4px; }
.cc-img-grid { display: flex; gap: 10px; flex-wrap: wrap; }
.cc-img-box { position: relative; width: 88px; height: 88px; border-radius: 6px; overflow: hidden; border: 1px solid var(--ji-border); }
.cc-img-box img { width: 100%; height: 100%; object-fit: cover; cursor: zoom-in; display: block; }
.cc-img-box button {
  position: absolute; top: 4px; right: 4px; width: 20px; height: 20px; padding: 0;
  border: 0; border-radius: 4px; background: rgba(20, 20, 19, 0.78); color: #fff; font-size: 12px; cursor: pointer;
}
.cc-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 11px 18px;
  background: #faf9f5;
  border-top: 1px solid var(--ji-border);
}
.cc-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.cc-emoji-wrap {
  height: 32px;
  min-width: 32px;
  padding: 0 6px;
  border-radius: 6px;
  border: 1px solid var(--ji-border);
  background: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: border-color 0.14s ease;
}
.cc-emoji-wrap:hover {
  border-color: var(--ji-border-strong);
}
.cc-tool-btn {
  height: 32px;
  padding: 0 11px;
  border: 1px solid var(--ji-border);
  border-radius: 6px;
  background: #ffffff;
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  transition: border-color 0.14s ease, color 0.14s ease;
}
.cc-tool-btn:hover:not(:disabled) {
  border-color: var(--ji-ink);
}
.cc-topic-pill {
  height: 32px;
  padding: 0 10px;
  border-radius: 6px;
  border: 1px solid var(--ji-border);
  background: #ffffff;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  transition: border-color 0.14s ease;
}
.cc-topic-pill:focus-within,
.cc-topic-pill:hover {
  border-color: var(--ji-border-strong);
}
.ctp-hash {
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-weight: 700;
  color: var(--ji-accent);
}
.cc-topic-select {
  height: 100%;
  border: 0;
  background: transparent;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-ink);
  outline: none;
  cursor: pointer;
  padding-right: 4px;
}
.cc-send-btn {
  height: 34px;
  padding: 0 18px;
  border: 0;
  border-radius: 7px;
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.cc-send-btn:hover:not(:disabled) {
  background: var(--ji-accent);
}
.cc-send-btn:active:not(:disabled),
.cc-tool-btn:active:not(:disabled) {
  transform: scale(0.96);
}

/* 筛选 */
.cp-filters {
  margin-top: 6px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  border-bottom: 1px solid var(--ji-border);
}
.cf-tabs { display: flex; gap: 22px; flex-wrap: wrap; }
.cf-tab {
  position: relative;
  padding: 6px 2px 10px;
  border: 0;
  background: transparent;
  font-size: 14px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
  transition: color 0.14s ease;
}
.cf-tab:hover { color: var(--ji-ink); }
.cf-tab.active { color: var(--ji-ink); font-weight: 600; }
.cf-tab.active::after {
  content: '';
  position: absolute;
  left: 0;
  right: 0;
  bottom: -1px;
  height: 2px;
  background: var(--ji-accent);
}
.cf-topic-chip { font-size: 12.5px; font-weight: 600; color: var(--ji-accent-dark); background: var(--ji-accent-soft); padding: 4px 10px; border-radius: 4px; cursor: pointer; margin-bottom: 6px; }

.cp-empty { padding: 48px 16px; text-align: center; font-size: 14px; color: var(--ji-text-tertiary); background: #fff; border-radius: 10px; border: 1px dashed var(--ji-border-strong); }

/* 动态卡 */
.cp-post-card {
  background: #ffffff;
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.75);
  padding: 22px 24px;
  display: flex;
  flex-direction: column;
  gap: 13px;
  content-visibility: auto;
  contain-intrinsic-size: auto 240px;
  transition: border-color var(--ji-dur-base) ease, box-shadow var(--ji-dur-base) ease;
}
.cp-post-card:hover {
  border-color: rgba(20, 20, 19, 0.16);
  box-shadow: var(--ji-shadow-hover);
}
.cp-post-card.pinned { border-color: rgba(201, 100, 66, 0.35); border-left: 3px solid var(--ji-accent); }
.post-head { display: flex; align-items: center; gap: 11px; }
.ph-meta { flex: 1; min-width: 0; }
.ph-name-row { display: flex; align-items: center; gap: 7px; flex-wrap: wrap; }
.ph-name-row strong { font-size: 15px; color: var(--ji-ink); }
.ph-role { font-size: 11.5px; font-weight: 600; padding: 2px 7px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-text-secondary); }
.ph-type { font-size: 11.5px; font-weight: 600; padding: 2px 7px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-text-secondary); }
.ph-type.offer { background: var(--ji-accent-soft); color: var(--ji-accent-dark); }
.ph-type.interview { background: var(--ji-surface-soft); color: var(--ji-ink); border: 1px solid var(--ji-border-strong); }
.ph-type.help { background: var(--ji-bg); color: var(--ji-text-secondary); border: 1px solid var(--ji-border-strong); }
.ph-meta small { display: block; margin-top: 2px; font-size: 12px; color: var(--ji-text-tertiary); }
.ph-actions { display: flex; align-items: center; gap: 7px; flex-shrink: 0; }
.ph-mini-btn {
  display: inline-flex; align-items: center; gap: 4px; height: 30px; padding: 0 11px;
  border-radius: 6px; border: 1px solid var(--ji-border-strong); background: var(--ji-bg);
  color: var(--ji-ink); font-size: 12.5px; font-weight: 500; cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, transform 0.12s var(--ji-ease-out);
}
.ph-mini-btn:hover { background: var(--ji-surface-soft); border-color: var(--ji-ink); }
.ph-mini-btn:active { transform: scale(0.96); }
.ph-mini-btn.dark { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }
.ph-mini-btn.dark:hover { background: var(--ji-accent); border-color: var(--ji-accent); }
.ph-state-txt { font-size: 12px; color: var(--ji-text-tertiary); }
.ph-del-btn {
  width: 30px; height: 30px; padding: 0; border: 0; border-radius: 6px; background: transparent;
  color: var(--ji-text-tertiary); cursor: pointer; display: inline-flex; align-items: center; justify-content: center;
}
.ph-del-btn:hover { background: #fef2f2; color: #b91c1c; }

.post-title { margin: 0; font-size: 18px; font-weight: 600; color: var(--ji-ink); line-height: 1.35; }
.post-content { margin: 0; font-size: 15px; line-height: 1.75; color: var(--ji-ink); white-space: pre-wrap; word-break: break-word; }

/* 暗黑终端 Offer 分享卡 */
.share-offer-card {
  padding: 18px 20px; border-radius: 8px;
  background: #141413; color: #faf9f5; border: 1px solid rgba(255,255,255,0.08);
}
.soc-head { display: flex; align-items: center; gap: 9px; margin-bottom: 8px; }
.soc-badge { font-family: var(--ji-font-mono); font-size: 11.5px; font-weight: 700; padding: 2px 7px; border-radius: 4px; background: var(--ji-accent); color: #fff; }
.soc-head strong { font-size: 16px; }
.soc-city { margin-left: auto; font-size: 13px; color: #c8c6be; }
.soc-body { display: flex; justify-content: space-between; align-items: baseline; gap: 12px; flex-wrap: wrap; }
.soc-role { font-size: 14px; color: #e2e1db; }
.soc-pkg { font-family: var(--ji-font-mono); font-size: 24px; font-weight: 700; letter-spacing: -0.02em; color: #f4b084; font-variant-numeric: tabular-nums; }
.soc-foot { margin-top: 10px; padding-top: 10px; border-top: 1px solid rgba(255,255,255,0.1); display: flex; gap: 14px; font-size: 12.5px; color: #a8a69e; }

/* 面经转发卡（暖纸炭黑 + 陶土强调线，去除靛蓝） */
.share-iv-card {
  padding: 16px 18px; border-radius: 8px; background: var(--ji-bg);
  border: 1px solid var(--ji-border); border-left: 3px solid var(--ji-accent);
}
.siv-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 7px; }
.siv-badge { font-size: 12px; font-weight: 600; padding: 2px 7px; border-radius: 4px; background: var(--ji-ink); color: #faf9f5; }
.siv-head strong { font-size: 15px; color: var(--ji-ink); }
.siv-diff { margin-left: auto; font-size: 12px; color: var(--ji-text-tertiary); }
.siv-excerpt { margin: 0 0 10px; font-size: 13.5px; line-height: 1.68; color: var(--ji-text-secondary); white-space: pre-wrap; }
.siv-link { border: 0; background: transparent; padding: 0; color: var(--ji-accent-dark); font-size: 13px; font-weight: 600; cursor: pointer; }

/* 图片宫格 */
.post-img-grid { display: grid; gap: 8px; }
.post-img-grid.c-1 { grid-template-columns: minmax(0, 460px); }
.post-img-grid.c-2 { grid-template-columns: repeat(2, minmax(0, 260px)); }
.post-img-grid.c-3, .post-img-grid.c-4 { grid-template-columns: repeat(2, minmax(0, 240px)); }
.post-img-grid img {
  width: 100%; height: 220px; object-fit: cover; border-radius: 8px;
  border: 1px solid var(--ji-border); cursor: zoom-in; display: block;
  transition: transform 0.22s var(--ji-ease-out), border-color 0.16s ease;
}
.post-img-grid img:hover {
  transform: scale(1.015);
  border-color: var(--ji-border-strong);
}
.post-img-grid.c-1 img { height: 248px; }

.post-foot { display: flex; gap: 16px; padding-top: 10px; border-top: 1px solid var(--ji-border); }
.pf-btn {
  display: inline-flex; align-items: center; gap: 6px; border: 0; background: transparent;
  padding: 5px 10px; border-radius: 6px; font-size: 13.5px; color: var(--ji-text-secondary); cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease, transform 0.12s var(--ji-ease-out);
}
.pf-btn:hover { background: var(--ji-surface-soft); color: var(--ji-ink); }
.pf-btn:active { transform: scale(0.95); }
.pf-btn.liked { color: var(--ji-accent); font-weight: 600; }

/* 评论区 */
.post-comments { padding-top: 12px; border-top: 1px dashed var(--ji-border-strong); display: flex; flex-direction: column; gap: 12px; }
.pc-empty { font-size: 13px; color: var(--ji-text-tertiary); }
.pc-list { display: flex; flex-direction: column; gap: 10px; }
.pc-item { display: flex; gap: 10px; align-items: flex-start; }
.pc-body { flex: 1; background: var(--ji-bg); padding: 9px 13px; border-radius: 8px; }
.pc-meta { display: flex; justify-content: space-between; font-size: 12px; color: var(--ji-text-tertiary); margin-bottom: 3px; }
.pc-meta strong { color: var(--ji-ink); }
.pc-body p { margin: 0; font-size: 13.5px; color: var(--ji-ink); line-height: 1.55; }
.pc-input-row { display: flex; align-items: center; gap: 8px; }
.pc-input-row input {
  flex: 1; height: 36px; padding: 0 12px; border-radius: 6px; border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg); font-size: 13.5px; outline: none;
  transition: border-color 0.15s ease, background-color 0.15s ease, box-shadow 0.15s ease;
}
.pc-input-row input:focus {
  background: #ffffff;
  border-color: var(--ji-ink);
  box-shadow: 0 0 0 3px rgba(20, 20, 19, 0.06);
}
.pc-input-row button {
  height: 36px; padding: 0 16px; border: 0; border-radius: 6px; background: var(--ji-ink); color: #faf9f5;
  font-size: 13px; font-weight: 600; cursor: pointer;
  transition: background-color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.pc-input-row button:hover { background: var(--ji-accent); }
.pc-input-row button:active { transform: scale(0.96); }

/* 侧栏 */
.cp-side { display: flex; flex-direction: column; gap: 18px; position: sticky; top: 82px; }
.side-card { background: #fff; border: 1px solid var(--ji-border); border-radius: 10px; padding: 20px 22px; }
.side-card h4 { margin: 0 0 12px; font-size: 15px; font-weight: 600; color: var(--ji-ink); }
.uc-row { display: flex; align-items: center; gap: 12px; margin-bottom: 14px; }
.uc-row strong { display: block; font-size: 16px; color: var(--ji-ink); }
.uc-row small { font-size: 12.5px; color: var(--ji-text-tertiary); }
.uc-stats { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; padding: 14px 0; border-top: 1px solid var(--ji-border); border-bottom: 1px solid var(--ji-border); margin-bottom: 14px; text-align: center; }
.uc-stats strong { display: block; font-size: 28px; font-weight: 600; letter-spacing: -0.025em; line-height: 1.1; color: var(--ji-ink); font-variant-numeric: tabular-nums; margin-bottom: 3px; }
.uc-stats span { font-size: 12.5px; color: var(--ji-text-tertiary); }
.uc-btns { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.uc-btn {
  height: 36px; border-radius: 6px; border: 1px solid var(--ji-border-strong); background: var(--ji-bg);
  color: var(--ji-ink); font-size: 13px; font-weight: 600; cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, transform 0.12s var(--ji-ease-out);
}
.uc-btn:hover { background: var(--ji-surface-soft); border-color: var(--ji-ink); }
.uc-btn:active { transform: scale(0.97); }
.uc-btn.dark { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }
.uc-btn.dark:hover { background: var(--ji-accent); border-color: var(--ji-accent); }

.topic-list { display: flex; flex-wrap: wrap; gap: 7px; }
.topic-chip {
  padding: 5px 11px; border-radius: 5px; border: 1px solid var(--ji-border); background: var(--ji-bg);
  font-size: 13px; color: var(--ji-text-secondary); cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease, transform 0.12s var(--ji-ease-out);
}
.topic-chip:hover { border-color: var(--ji-border-strong); color: var(--ji-ink); }
.topic-chip:active { transform: scale(0.95); }
.topic-chip.active { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }

.sc-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.sc-head h4 { margin: 0; }
.sc-head button { border: 0; background: transparent; color: var(--ji-accent); font-size: 12.5px; font-weight: 600; cursor: pointer; }
.sc-empty { display: flex; align-items: center; gap: 6px; font-size: 13px; color: var(--ji-text-tertiary); padding: 8px 0; }
.sc-friend-row {
  width: 100%; padding: 8px 8px; border: 0; border-radius: 6px; background: transparent;
  display: flex; align-items: center; gap: 10px; text-align: left; cursor: pointer;
}
.sc-friend-row:hover { background: var(--ji-surface-soft); }
.sfr-meta { flex: 1; min-width: 0; }
.sfr-meta strong { display: block; font-size: 13.5px; color: var(--ji-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.sfr-meta small { font-size: 12px; color: var(--ji-text-tertiary); }
.sfr-cta { font-size: 12.5px; font-weight: 600; color: var(--ji-accent); }

.cc-right-pub { display: flex; align-items: center; gap: 12px; }
.cc-char-count { font-family: var(--ji-font-mono); font-size: 12px; color: var(--ji-text-tertiary); }
.pc-reply-tag { font-style: normal; font-size: 12px; color: var(--ji-accent-dark); margin-left: 6px; }
.pc-meta-r { display: inline-flex; align-items: center; gap: 10px; }
.pc-reply-btn { border: 0; background: transparent; padding: 0; font-size: 12px; color: var(--ji-text-secondary); cursor: pointer; }
.pc-reply-btn:hover { color: var(--ji-accent); }
.pc-replying-bar {
  display: flex; align-items: center; justify-content: space-between;
  padding: 6px 12px; border-radius: 6px; background: var(--ji-accent-soft); font-size: 12.5px; color: var(--ji-accent-dark);
}
.pc-replying-bar button { border: 0; background: transparent; color: var(--ji-accent-dark); font-weight: 600; cursor: pointer; }
.fwd-empty { text-align: center; padding: 22px 10px; font-size: 13.5px; color: var(--ji-text-secondary); }
.fwd-empty button { border: 0; background: transparent; color: var(--ji-accent); font-weight: 600; cursor: pointer; }
.fwd-list { display: flex; flex-direction: column; gap: 8px; max-height: 320px; overflow-y: auto; }
.fwd-row {
  width: 100%; display: flex; align-items: center; gap: 10px; padding: 10px 12px;
  border-radius: 6px; border: 1px solid var(--ji-border); background: var(--ji-bg); cursor: pointer; text-align: left;
}
.fwd-row:hover { border-color: var(--ji-accent); background: #ffffff; }
.fwd-meta { flex: 1; min-width: 0; }
.fwd-meta strong { display: block; font-size: 14px; color: var(--ji-ink); }
.fwd-meta small { font-size: 12px; color: var(--ji-text-tertiary); }
.fwd-row span { font-size: 13px; font-weight: 600; color: var(--ji-accent); }

@media (max-width: 980px) {
  .cp-layout { grid-template-columns: 1fr; }
  .cc-card-editor.offer { grid-template-columns: 1fr 1fr; }
  .cp-side { position: static; }
}
</style>
