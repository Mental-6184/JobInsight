<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ChatDotRound,
  Delete,
  Picture,
  Plus,
  Search,
  Share,
  Star,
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
import { useAuthStore } from '@/stores/auth'
import { loadInterviewPosts, type InterviewPost } from '@/utils/interviewStore'
import type {
  CommunityCommentItem,
  CommunityPostItem,
  CommunityPostType,
  FriendRelationItem
} from '@/types/api'
import CommunitySubNav from '@/components/CommunitySubNav.vue'
import UserAvatar from '@/components/UserAvatar.vue'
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
const keyword = ref('')
const friends = ref<FriendRelationItem[]>([])
const interviewOptions = ref<InterviewPost[]>(loadInterviewPosts().filter((p) => (p.status || 'PUBLISHED') === 'PUBLISHED'))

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

function switchComposerType(type: CommunityPostType) {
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
  if (composer.postType === 'OFFER') {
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
  // 支持从面经/Offer 页跳转自动预填转发卡片
  if (route.query.shareInterviewId) {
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
</script>

<template>
  <div class="cp-shell">
    <CommunitySubNav />
    <div class="cp-scroll">
      <div class="ji-container cp-page">

    <header class="cp-head">
      <div>
        <span class="eyebrow">JOBINSIGHT COMMUNITY</span>
        <h1>聊天广场</h1>
        <p>晒 Offer、转面经、发图片和表情自由聊；遇到同频的同学可以直接加好友、发起一对一私聊。</p>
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
        <!-- 发布器 -->
        <section class="cp-composer">
          <div class="cc-type-row">
            <button
              v-for="t in [
                { key: 'CHAT', label: '发动态' },
                { key: 'OFFER', label: '晒 Offer' },
                { key: 'INTERVIEW', label: '转面经' },
                { key: 'HELP', label: '求职互助' }
              ]"
              :key="t.key"
              type="button"
              class="cc-type-btn"
              :class="{ active: composer.postType === t.key }"
              @click="switchComposerType(t.key as CommunityPostType)"
            >
              {{ t.label }}
            </button>
          </div>

          <input
            v-model="composer.title"
            type="text"
            class="cc-title-input"
            maxlength="80"
            placeholder="可选标题，比如：分享一下我的秋招上岸进度"
          />

          <textarea
            v-model="composer.content"
            class="cc-textarea"
            rows="3"
            maxlength="1500"
            placeholder="聊聊今天的求职进展、吐槽、经验或好消息…（支持 Ctrl+V 粘贴截图、表情、Ctrl+Enter 快捷发布）"
            @paste="onComposerPaste"
            @keydown="onComposerKeydown"
          />

          <!-- Offer 结构化卡片编辑区 -->
          <div v-if="composer.postType === 'OFFER'" class="cc-card-editor offer">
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
          <div v-else-if="composer.postType === 'INTERVIEW'" class="cc-card-editor iv">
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

          <div class="cc-foot">
            <div class="cc-tools">
              <EmojiPickerPopover @select="appendEmojiToComposer" />
              <button
                type="button"
                class="cc-tool-btn"
                :disabled="uploadingImg || composer.images.length >= 4"
                @click="imgInputRef?.click()"
              >
                <el-icon><Picture /></el-icon>
                <span>{{ uploadingImg ? '上传中…' : '图片' }}</span>
              </button>
              <select v-model="composer.topic" class="cc-topic-select">
                <option v-for="tp in hotTopics" :key="tp" :value="tp"># {{ tp }}</option>
              </select>
            </div>
            <div class="cc-right-pub">
              <span class="cc-char-count">{{ composer.content.length }}/1500</span>
              <button type="button" class="cc-send-btn" :disabled="publishing" @click="publishPost">
                {{ publishing ? '发布中…' : '发布到广场' }}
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
          <span v-if="activeTopic" class="cf-topic-chip" @click="activeTopic = ''; fetchPosts()">
            # {{ activeTopic }} ×
          </span>
        </div>

        <!-- 动态流 -->
        <div v-if="loading" class="cp-empty">正在加载广场动态…</div>
        <div v-else-if="!posts.length" class="cp-empty">还没有相关动态，来发第一条吧！</div>

        <article v-for="p in posts" :key="p.id" class="cp-post-card" :class="{ pinned: p.pinned === 1 }">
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

          <!-- Offer 展示卡片 -->
          <div v-if="p.postType === 'OFFER' && p.sharePayload" class="share-offer-card">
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
            <button type="button" class="pf-btn" :class="{ liked: p.liked }" @click="onToggleLike(p)">
              <el-icon><Star /></el-icon>
              <span>{{ p.liked ? '已赞' : '赞' }} {{ p.likeCount || 0 }}</span>
            </button>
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
            <button type="button" class="uc-btn dark" @click="router.push('/community/chat')">打开私聊</button>
            <button type="button" class="uc-btn" @click="router.push('/community/friends')">加好友</button>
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
            <button type="button" @click="router.push('/community/friends')">全部 →</button>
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
        你还没有好友，先去<button type="button" @click="forwardDlgOpen = false; router.push('/community/friends')">好友通讯录</button>添加一位同学吧。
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
.cp-scroll::-webkit-scrollbar { width: 6px; }
.cp-scroll::-webkit-scrollbar-thumb { background: rgba(20, 20, 19, 0.14); border-radius: 999px; }
.cp-scroll::-webkit-scrollbar-track { background: transparent; }
.cp-page { padding: 22px 0 48px; }
.cp-head {
  display: flex; justify-content: space-between; align-items: flex-end; gap: 16px; flex-wrap: wrap;
  margin-bottom: 20px;
}
.eyebrow { display: inline-block; font-size: 11px; font-weight: 700; letter-spacing: 0.12em; color: #c96442; margin-bottom: 6px; }
.cp-head h1 { margin: 0 0 6px; font-size: 28px; color: #141413; letter-spacing: -0.025em; }
.cp-head p { margin: 0; font-size: 13.5px; color: #5e5d59; }

.cp-layout { display: grid; grid-template-columns: minmax(0, 1fr) 292px; gap: 20px; align-items: start; }
.cp-main { display: flex; flex-direction: column; gap: 14px; min-width: 0; }

/* 发布器 */
.cp-composer {
  background: #ffffff; border: 1px solid rgba(20, 20, 19, 0.09); border-radius: 16px;
  padding: 16px 18px; display: flex; flex-direction: column; gap: 10px;
}
.cc-type-row { display: flex; gap: 6px; flex-wrap: wrap; border-bottom: 1px solid rgba(20, 20, 19, 0.06); padding-bottom: 10px; }
.cc-type-btn {
  padding: 4px 12px; border: 0; border-radius: 7px; background: transparent;
  font-size: 12.5px; font-weight: 500; color: #7c7b74; cursor: pointer;
}
.cc-type-btn.active { background: #141413; color: #faf9f5; font-weight: 600; }
.cc-title-input {
  border: 0; border-bottom: 1px dashed rgba(20, 20, 19, 0.1); padding: 4px 2px 7px;
  font-size: 14px; font-weight: 600; color: #141413; outline: none; background: transparent;
}
.cc-textarea {
  width: 100%; border: 0; resize: vertical; outline: none; background: transparent;
  font-family: inherit; font-size: 13.5px; line-height: 1.65; color: #141413;
}
.cc-card-editor {
  padding: 12px; border-radius: 12px; background: #faf9f5; border: 1px solid rgba(20, 20, 19, 0.08);
}
.cc-card-editor.offer { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
.cc-card-editor.offer input,
.cc-card-editor.offer select {
  height: 32px; padding: 0 9px; border-radius: 7px; border: 1px solid rgba(20, 20, 19, 0.12);
  background: #fff; font-size: 12.5px; color: #141413; outline: none;
}
.cc-iv-preview { margin: 8px 0 0; font-size: 12px; color: #5e5d59; line-height: 1.5; }
.cc-img-grid { display: flex; gap: 8px; flex-wrap: wrap; }
.cc-img-box { position: relative; width: 82px; height: 82px; border-radius: 9px; overflow: hidden; border: 1px solid rgba(20, 20, 19, 0.1); }
.cc-img-box img { width: 100%; height: 100%; object-fit: cover; cursor: zoom-in; display: block; }
.cc-img-box button {
  position: absolute; top: 3px; right: 3px; width: 18px; height: 18px; padding: 0;
  border: 0; border-radius: 50%; background: rgba(20, 20, 19, 0.72); color: #fff; font-size: 12px; cursor: pointer;
}
.cc-foot { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.cc-tools { display: flex; align-items: center; gap: 8px; }
.cc-tool-btn {
  height: 30px; padding: 0 10px; border: 0; border-radius: 7px; background: #f5f4ef;
  color: #3d3d3a; font-size: 12px; cursor: pointer; display: inline-flex; align-items: center; gap: 5px;
}
.cc-tool-btn:hover:not(:disabled) { background: #eae7df; }
.cc-topic-select {
  height: 30px; padding: 0 8px; border-radius: 7px; border: 1px solid rgba(20, 20, 19, 0.1);
  background: #faf9f5; font-size: 12px; color: #5e5d59; outline: none;
}
.cc-send-btn {
  height: 34px; padding: 0 18px; border: 0; border-radius: 9px; background: #141413;
  color: #faf9f5; font-size: 13px; font-weight: 600; cursor: pointer;
}
.cc-send-btn:hover:not(:disabled) { background: #c96442; }

/* 筛选 */
.cp-filters { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.cf-tabs { display: flex; gap: 6px; flex-wrap: wrap; }
.cf-tab {
  padding: 5px 12px; border: 0; border-radius: 8px; background: transparent;
  font-size: 13px; font-weight: 500; color: #7c7b74; cursor: pointer;
}
.cf-tab.active { background: #141413; color: #faf9f5; font-weight: 600; }
.cf-topic-chip { font-size: 12px; font-weight: 500; color: #b85334; background: rgba(201, 100, 66, 0.09); padding: 3px 9px; border-radius: 6px; cursor: pointer; }

.cp-empty { padding: 38px 16px; text-align: center; font-size: 13px; color: #87867f; background: #fff; border-radius: 14px; border: 1px dashed rgba(20,20,19,0.12); }

/* 动态卡 */
.cp-post-card {
  background: #ffffff; border: 1px solid rgba(20, 20, 19, 0.085); border-radius: 14px;
  padding: 16px 18px; display: flex; flex-direction: column; gap: 11px;
  content-visibility: auto; contain-intrinsic-size: auto 220px;
}
.cp-post-card.pinned { border-color: rgba(201, 100, 66, 0.28); background: #fffdfa; }
.post-head { display: flex; align-items: center; gap: 10px; }
.ph-meta { flex: 1; min-width: 0; }
.ph-name-row { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.ph-name-row strong { font-size: 14px; color: #141413; }
.ph-role { font-size: 10px; font-weight: 600; padding: 1px 6px; border-radius: 4px; background: #f2f0ea; color: #5e5d59; }
.ph-type { font-size: 10.5px; font-weight: 600; padding: 1px 6px; border-radius: 4px; background: #f2f0ea; color: #5e5d59; }
.ph-type.offer { background: #fdf3ed; color: #b85334; }
.ph-type.interview { background: #eef2ff; color: #3730a3; }
.ph-type.help { background: #ecfdf5; color: #0f766e; }
.ph-meta small { display: block; margin-top: 2px; font-size: 11.5px; color: #87867f; }
.ph-actions { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }
.ph-mini-btn {
  display: inline-flex; align-items: center; gap: 3px; height: 26px; padding: 0 9px;
  border-radius: 7px; border: 1px solid rgba(20, 20, 19, 0.12); background: #faf9f5;
  color: #141413; font-size: 11.5px; font-weight: 500; cursor: pointer;
}
.ph-mini-btn.dark { background: #141413; color: #faf9f5; border-color: #141413; }
.ph-state-txt { font-size: 11px; color: #87867f; }
.ph-del-btn {
  width: 26px; height: 26px; padding: 0; border: 0; border-radius: 6px; background: transparent;
  color: #9b9991; cursor: pointer; display: inline-flex; align-items: center; justify-content: center;
}
.ph-del-btn:hover { background: #fef2f2; color: #b91c1c; }

.post-title { margin: 0; font-size: 15.5px; font-weight: 700; color: #141413; }
.post-content { margin: 0; font-size: 13.5px; line-height: 1.7; color: #2b2a27; white-space: pre-wrap; word-break: break-word; }

/* Offer 分享卡 */
.share-offer-card {
  padding: 13px 15px; border-radius: 12px;
  background: linear-gradient(135deg, #1b1a18 0%, #2a2420 100%); color: #faf9f5;
}
.soc-head { display: flex; align-items: center; gap: 8px; margin-bottom: 6px; }
.soc-badge { font-size: 10px; font-weight: 700; padding: 1px 6px; border-radius: 4px; background: #c96442; color: #fff; }
.soc-head strong { font-size: 14.5px; }
.soc-city { margin-left: auto; font-size: 12px; color: #d6d4cd; }
.soc-body { display: flex; justify-content: space-between; align-items: baseline; gap: 10px; flex-wrap: wrap; }
.soc-role { font-size: 13px; color: #e2e1db; }
.soc-pkg { font-size: 16px; font-weight: 700; color: #f4b084; }
.soc-foot { margin-top: 7px; padding-top: 7px; border-top: 1px solid rgba(255,255,255,0.1); display: flex; gap: 12px; font-size: 11.5px; color: #b7b5ad; }

/* 面经转发卡 */
.share-iv-card {
  padding: 13px 15px; border-radius: 12px; background: #f8f7f2;
  border: 1px solid rgba(20, 20, 19, 0.08); border-left: 3px solid #3730a3;
}
.siv-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 6px; }
.siv-badge { font-size: 10.5px; font-weight: 700; padding: 1px 6px; border-radius: 4px; background: #eef2ff; color: #3730a3; }
.siv-head strong { font-size: 13.5px; color: #141413; }
.siv-diff { margin-left: auto; font-size: 11px; color: #7c7b74; }
.siv-excerpt { margin: 0 0 8px; font-size: 12.5px; line-height: 1.6; color: #4a4945; white-space: pre-wrap; }
.siv-link { border: 0; background: transparent; padding: 0; color: #3730a3; font-size: 12px; font-weight: 600; cursor: pointer; }

/* 图片宫格 */
.post-img-grid { display: grid; gap: 6px; }
.post-img-grid.c-1 { grid-template-columns: minmax(0, 320px); }
.post-img-grid.c-2 { grid-template-columns: repeat(2, minmax(0, 220px)); }
.post-img-grid.c-3, .post-img-grid.c-4 { grid-template-columns: repeat(2, minmax(0, 210px)); }
.post-img-grid img { width: 100%; height: 170px; object-fit: cover; border-radius: 10px; border: 1px solid rgba(20,20,19,0.08); cursor: zoom-in; display: block; }

.post-foot { display: flex; gap: 14px; padding-top: 8px; border-top: 1px solid rgba(20, 20, 19, 0.06); }
.pf-btn {
  display: inline-flex; align-items: center; gap: 5px; border: 0; background: transparent;
  padding: 4px 8px; border-radius: 7px; font-size: 12.5px; color: #5e5d59; cursor: pointer;
}
.pf-btn:hover { background: #f5f4ef; color: #141413; }
.pf-btn.liked { color: #c96442; font-weight: 600; }

/* 评论区 */
.post-comments { padding-top: 10px; border-top: 1px dashed rgba(20, 20, 19, 0.1); display: flex; flex-direction: column; gap: 10px; }
.pc-empty { font-size: 12px; color: #87867f; }
.pc-list { display: flex; flex-direction: column; gap: 8px; }
.pc-item { display: flex; gap: 8px; align-items: flex-start; }
.pc-body { flex: 1; background: #faf9f5; padding: 7px 11px; border-radius: 10px; }
.pc-meta { display: flex; justify-content: space-between; font-size: 11px; color: #87867f; margin-bottom: 2px; }
.pc-meta strong { color: #141413; }
.pc-body p { margin: 0; font-size: 12.5px; color: #2b2a27; line-height: 1.5; }
.pc-input-row { display: flex; align-items: center; gap: 6px; }
.pc-input-row input {
  flex: 1; height: 32px; padding: 0 11px; border-radius: 8px; border: 1px solid rgba(20,20,19,0.12);
  background: #faf9f5; font-size: 12.5px; outline: none;
}
.pc-input-row button {
  height: 32px; padding: 0 13px; border: 0; border-radius: 8px; background: #141413; color: #faf9f5; font-size: 12px; font-weight: 600; cursor: pointer;
}

/* 侧栏 */
.cp-side { display: flex; flex-direction: column; gap: 14px; position: sticky; top: 76px; }
.side-card { background: #fff; border: 1px solid rgba(20,20,19,0.085); border-radius: 16px; padding: 16px; }
.side-card h4 { margin: 0 0 10px; font-size: 13.5px; color: #141413; }
.uc-row { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; }
.uc-row strong { display: block; font-size: 14.5px; color: #141413; }
.uc-row small { font-size: 11.5px; color: #87867f; }
.uc-stats { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; padding: 10px 0; border-top: 1px solid rgba(20,20,19,0.06); border-bottom: 1px solid rgba(20,20,19,0.06); margin-bottom: 12px; text-align: center; }
.uc-stats strong { display: block; font-size: 18px; color: #141413; }
.uc-stats span { font-size: 11px; color: #87867f; }
.uc-btns { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
.uc-btn { height: 32px; border-radius: 8px; border: 1px solid rgba(20,20,19,0.12); background: #faf9f5; color: #141413; font-size: 12.5px; font-weight: 600; cursor: pointer; }
.uc-btn.dark { background: #141413; color: #faf9f5; border-color: #141413; }

.topic-list { display: flex; flex-wrap: wrap; gap: 6px; }
.topic-chip { padding: 4px 10px; border-radius: 7px; border: 1px solid rgba(20,20,19,0.08); background: #faf9f5; font-size: 12px; color: #5e5d59; cursor: pointer; }
.topic-chip.active { background: #141413; color: #faf9f5; border-color: #141413; }

.sc-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.sc-head h4 { margin: 0; }
.sc-head button { border: 0; background: transparent; color: #c96442; font-size: 11.5px; font-weight: 600; cursor: pointer; }
.sc-empty { display: flex; align-items: center; gap: 6px; font-size: 12px; color: #87867f; padding: 8px 0; }
.sc-friend-row {
  width: 100%; padding: 7px 6px; border: 0; border-radius: 9px; background: transparent;
  display: flex; align-items: center; gap: 9px; text-align: left; cursor: pointer;
}
.sc-friend-row:hover { background: #f5f4ef; }
.sfr-meta { flex: 1; min-width: 0; }
.sfr-meta strong { display: block; font-size: 12.5px; color: #141413; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.sfr-meta small { font-size: 11px; color: #87867f; }
.sfr-cta { font-size: 11px; font-weight: 600; color: #c96442; }

.cc-right-pub { display: flex; align-items: center; gap: 10px; }
.cc-char-count { font-family: ui-monospace, SFMono-Regular, monospace; font-size: 11px; color: #9b9991; }
.pc-reply-tag { font-style: normal; font-size: 11px; color: #b85334; margin-left: 6px; }
.pc-meta-r { display: inline-flex; align-items: center; gap: 8px; }
.pc-reply-btn { border: 0; background: transparent; padding: 0; font-size: 11px; color: #7c7b74; cursor: pointer; }
.pc-reply-btn:hover { color: #c96442; }
.pc-replying-bar {
  display: flex; align-items: center; justify-content: space-between;
  padding: 5px 10px; border-radius: 7px; background: #fdf3ed; font-size: 11.5px; color: #9a5136;
}
.pc-replying-bar button { border: 0; background: transparent; color: #b85334; font-weight: 600; cursor: pointer; }
.fwd-empty { text-align: center; padding: 20px 10px; font-size: 13px; color: #7c7b74; }
.fwd-empty button { border: 0; background: transparent; color: #c96442; font-weight: 600; cursor: pointer; }
.fwd-list { display: flex; flex-direction: column; gap: 6px; max-height: 300px; overflow-y: auto; }
.fwd-row {
  width: 100%; display: flex; align-items: center; gap: 10px; padding: 9px 11px;
  border-radius: 10px; border: 1px solid rgba(20,20,19,0.08); background: #faf9f5; cursor: pointer; text-align: left;
}
.fwd-row:hover { border-color: #c96442; background: #fffdfb; }
.fwd-meta { flex: 1; min-width: 0; }
.fwd-meta strong { display: block; font-size: 13px; color: #141413; }
.fwd-meta small { font-size: 11px; color: #87867f; }
.fwd-row span { font-size: 12px; font-weight: 600; color: #c96442; }

@media (max-width: 980px) {
  .cp-layout { grid-template-columns: 1fr; }
  .cc-card-editor.offer { grid-template-columns: 1fr 1fr; }
  .cp-side { position: static; }
}
</style>
