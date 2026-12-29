<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Picture,
  Plus,
  Document,
  Promotion,
  Search,
  CopyDocument,
  ChatLineRound,
  Briefcase,
  User,
  Check,
  Close,
  Delete
} from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listConversationsApi,
  listFriendsApi,
  listMessagesApi,
  removeFriendApi,
  respondFriendRequestApi,
  searchCommunityUsersApi,
  sendFriendRequestApi,
  sendMessageApi,
  uploadCommunityImageApi
} from '@/api/community'
import { searchJobsApi } from '@/api/job'
import { useAuthStore } from '@/stores/auth'
import { loadInterviewPosts } from '@/utils/interviewStore'
import type {
  ChatConversationItem,
  ChatMessageItem,
  CommunityAuthor,
  FriendRelationItem,
  JobVO
} from '@/types/api'
import CommunitySubNav from '@/components/CommunitySubNav.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import EmojiPickerPopover from '@/components/EmojiPickerPopover.vue'

type RailTab = 'chats' | 'contacts' | 'discover'
type ShareModalTab = 'job' | 'offer' | 'interview'
type VaultTab = 'cards' | 'images'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

// 左侧一体化导航栏状态：消息 / 通讯录(含申请) / 找同学
const railTab = ref<RailTab>(
  route.query.tab === 'contacts'
    ? 'contacts'
    : route.query.tab === 'discover'
      ? 'discover'
      : 'chats'
)
const railKeyword = ref('')
const unreadOnly = ref(false)

const conversations = ref<ChatConversationItem[]>([])
const friends = ref<FriendRelationItem[]>([])
const incoming = ref<FriendRelationItem[]>([])
const outgoing = ref<FriendRelationItem[]>([])
const directoryUsers = ref<CommunityAuthor[]>([])
const directoryLoading = ref(false)

// 当前聊天会话状态
const activePeer = ref<CommunityAuthor | null>(null)
const messages = ref<ChatMessageItem[]>([])
const draft = ref('')
const sending = ref(false)
const uploading = ref(false)
const msgBoxRef = ref<HTMLElement | null>(null)
const imgInputRef = ref<HTMLInputElement | null>(null)
const quotingMsg = ref<ChatMessageItem | null>(null)

// 会话内搜记录 & 右侧资料夹开关
const historySearchOpen = ref(false)
const historyKeyword = ref('')
const inspectorOpen = ref(true)
const vaultTab = ref<VaultTab>('cards')

// 灯箱预览
const previewOpen = ref(false)
const previewImgUrl = ref('')
function openPreview(url: string) {
  previewImgUrl.value = url
  previewOpen.value = true
}

// 统一卡片发送弹窗（支持：真实在招岗位 / Offer 卡片 / 面经真题）
const shareDlgOpen = ref(false)
const shareTab = ref<ShareModalTab>('job')
const jobSearchKw = ref('')
const jobPickerList = ref<JobVO[]>([])
const jobPickerLoading = ref(false)
const offerForm = ref({ company: '', role: '', city: '', package: '', bonus: '' })
const interviews = ref(loadInterviewPosts().filter((p) => (p.status || 'PUBLISHED') === 'PUBLISHED'))

const icebreakers = [
  '你好！在职析看到你的动态，方便交流下秋招投递进度吗？',
  '同学你好，想请教一下你近期投递岗位的笔面试体验～',
  '同求职方向！我们可以互换一下近期靠谱的内推码与招聘情报。',
  '祝秋招顺利，早日拿下心仪的 Offer！'
]

let pollTimer: number | undefined
let dirSearchTimer: number | undefined

const totalUnreadMsgs = computed(() =>
  conversations.value.reduce((acc, cur) => acc + (cur.unreadCount || 0), 0)
)

const filteredConvs = computed(() => {
  const q = railKeyword.value.trim().toLowerCase()
  return conversations.value.filter((c) => {
    if (unreadOnly.value && !(c.unreadCount > 0)) return false
    if (!q) return true
    return `${c.peer.nickname} ${c.peer.username} ${c.lastMessage || ''}`.toLowerCase().includes(q)
  })
})

const filteredFriends = computed(() => {
  const q = railKeyword.value.trim().toLowerCase()
  if (!q) return friends.value
  return friends.value.filter((f) =>
    `${f.user.nickname} ${f.user.username}`.toLowerCase().includes(q)
  )
})

const filteredDirectory = computed(() => {
  const myId = authStore.user?.userId
  return directoryUsers.value.filter((u) => u.userId !== myId)
})

const displayedMessages = computed(() => {
  const q = historyKeyword.value.trim().toLowerCase()
  if (!historySearchOpen.value || !q) return messages.value
  return messages.value.filter((m) => {
    const pStr = m.payload ? JSON.stringify(m.payload) : ''
    return `${m.content || ''} ${pStr}`.toLowerCase().includes(q)
  })
})

// 自动提取当前会话共享卡片与聊天图片
const sharedCardsInChat = computed(() => {
  return messages.value
    .filter(
      (m) =>
        m.msgType === 'OFFER' ||
        m.msgType === 'INTERVIEW' ||
        m.payload?.cardKind === 'JOB'
    )
    .slice()
    .reverse()
})

const sharedImagesInChat = computed(() => {
  return messages.value
    .filter((m) => m.msgType === 'IMAGE' && m.payload?.url)
    .map((m) => ({ id: m.id, url: String(m.payload!.url), time: fmtClock(m.createdAt) }))
    .reverse()
})

const activePeerRelation = computed(() => {
  if (!activePeer.value) return null
  const uid = activePeer.value.userId
  if (friends.value.some((f) => f.user.userId === uid)) return 'ACCEPTED'
  if (incoming.value.some((f) => f.user.userId === uid)) return 'PENDING_IN'
  if (outgoing.value.some((f) => f.user.userId === uid)) return 'PENDING_OUT'
  return activePeer.value.friendStatus || 'NONE'
})

function roleLabel(role?: string): string {
  if (role === 'ROLE_SUPER_ADMIN' || role === 'ROLE_ADMIN') return '管理员'
  if (role === 'ROLE_OPERATOR') return '运营'
  if (role === 'ROLE_PROMOTER') return '推广员'
  return ''
}

function getDateKey(iso?: string): string {
  if (!iso) return ''
  return iso.slice(0, 10)
}

function formatDateDivider(iso: string): string {
  const day = iso.slice(0, 10)
  const today = new Date().toISOString().slice(0, 10)
  const yestDate = new Date(Date.now() - 86400000).toISOString().slice(0, 10)
  if (day === today) return '今天'
  if (day === yestDate) return '昨天'
  const [, m, d] = day.split('-')
  return `${Number(m)} 月 ${Number(d)} 日`
}

function fmtClock(iso?: string | null): string {
  if (!iso) return ''
  return iso.slice(11, 16) || iso.slice(5, 16)
}

function fmtConvTime(iso?: string | null): string {
  if (!iso) return ''
  const day = iso.slice(0, 10)
  const today = new Date().toISOString().slice(0, 10)
  if (day === today) return iso.slice(11, 16)
  const yestDate = new Date(Date.now() - 86400000).toISOString().slice(0, 10)
  if (day === yestDate) return '昨天'
  return iso.slice(5, 10)
}

function shouldShowDateDivider(list: ChatMessageItem[], idx: number): boolean {
  if (idx === 0) return true
  return getDateKey(list[idx].createdAt) !== getDateKey(list[idx - 1].createdAt)
}

function isGroupedWithPrev(list: ChatMessageItem[], idx: number): boolean {
  if (idx === 0 || shouldShowDateDivider(list, idx)) return false
  return list[idx].senderId === list[idx - 1].senderId
}

// 解析结构化引用或历史文本引用前缀
function parseMessageDisplay(m: ChatMessageItem): { quote: string | null; body: string } {
  if (m.payload?.quote?.excerpt) {
    const who = m.payload.quote.senderName ? `${m.payload.quote.senderName}：` : ''
    return { quote: `${who}${m.payload.quote.excerpt}`, body: m.content || '' }
  }
  const raw = m.content || ''
  const match = raw.match(/^>\s*引用「([^」]+)」\n([\s\S]*)$/)
  if (match) {
    return { quote: match[1], body: match[2] }
  }
  return { quote: null, body: raw }
}

function summarizeMsgForQuote(m: ChatMessageItem): string {
  if (m.msgType === 'IMAGE') return '[图片]'
  if (m.payload?.cardKind === 'JOB') return `[岗位] ${m.payload.companyName} · ${m.payload.title}`
  if (m.msgType === 'OFFER') return `[Offer] ${m.content}`
  if (m.msgType === 'INTERVIEW') return `[面经] ${m.content}`
  return parseMessageDisplay(m).body.slice(0, 48)
}

const lastMyMsgId = computed(() => {
  const uid = authStore.user?.userId
  for (let i = messages.value.length - 1; i >= 0; i--) {
    if (messages.value[i].senderId === uid) return messages.value[i].id
  }
  return -1
})

function scrollToBottom() {
  nextTick(() => {
    if (msgBoxRef.value) {
      msgBoxRef.value.scrollTop = msgBoxRef.value.scrollHeight
    }
  })
}

async function fetchConversations() {
  const list = await listConversationsApi()
  conversations.value = list || []
}

async function fetchContactsAndUsers() {
  const [fRes, uRes] = await Promise.all([
    listFriendsApi().catch(() => ({ friends: [], incoming: [], outgoing: [] })),
    searchCommunityUsersApi(railTab.value === 'discover' ? railKeyword.value.trim() : '').catch(() => [])
  ])
  friends.value = fRes.friends || []
  incoming.value = fRes.incoming || []
  outgoing.value = fRes.outgoing || []
  directoryUsers.value = uRes || []
}

async function searchDirectoryUsers() {
  directoryLoading.value = true
  try {
    directoryUsers.value = await searchCommunityUsersApi(railKeyword.value.trim())
  } finally {
    directoryLoading.value = false
  }
}

watch(railKeyword, () => {
  if (railTab.value === 'discover') {
    window.clearTimeout(dirSearchTimer)
    dirSearchTimer = window.setTimeout(searchDirectoryUsers, 220)
  }
})

watch(
  () => route.query.tab,
  (tab) => {
    if (tab === 'contacts') railTab.value = 'contacts'
    else if (tab === 'discover') railTab.value = 'discover'
  }
)

function switchRailTab(tab: RailTab) {
  railTab.value = tab
  if (tab === 'discover') {
    searchDirectoryUsers()
  } else if (tab === 'contacts') {
    fetchContactsAndUsers()
  }
}

async function openPeer(peer: CommunityAuthor, switchToChatTab = false) {
  activePeer.value = peer
  historySearchOpen.value = false
  historyKeyword.value = ''
  quotingMsg.value = null
  if (switchToChatTab) {
    railTab.value = 'chats'
  }
  const rows = await listMessagesApi(peer.userId)
  messages.value = rows || []
  const hit = conversations.value.find((c) => c.peer.userId === peer.userId)
  if (hit) hit.unreadCount = 0
  scrollToBottom()
  window.dispatchEvent(new Event('ji-community-unread-refresh'))
}

async function pollNewMessages() {
  if (document.hidden) return
  try {
    await fetchConversations()
    if (activePeer.value) {
      const lastId = messages.value.length ? messages.value[messages.value.length - 1].id : 0
      const news = await listMessagesApi(activePeer.value.userId, lastId)
      if (news?.length) {
        messages.value = [...messages.value, ...news]
        scrollToBottom()
        window.dispatchEvent(new Event('ji-community-unread-refresh'))
      }
    }
  } catch {
    // ignore
  }
}

async function sendText(overrideText?: string) {
  if (!activePeer.value) return
  const rawText = (overrideText ?? draft.value).trim()
  if (!rawText) return

  let payload: Record<string, any> | undefined = undefined
  if (quotingMsg.value && !overrideText) {
    const senderName =
      quotingMsg.value.senderId === authStore.user?.userId
        ? '我'
        : activePeer.value.nickname
    payload = {
      quote: {
        id: quotingMsg.value.id,
        senderName,
        excerpt: summarizeMsgForQuote(quotingMsg.value)
      }
    }
  }

  sending.value = true
  try {
    const msg = await sendMessageApi({
      receiverId: activePeer.value.userId,
      msgType: 'TEXT',
      content: rawText,
      payload
    })
    messages.value = [...messages.value, msg]
    if (!overrideText) {
      draft.value = ''
      quotingMsg.value = null
    }
    scrollToBottom()
    fetchConversations()
  } finally {
    sending.value = false
  }
}

function onKeyDown(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendText()
  }
}

async function copyMsgText(m: ChatMessageItem) {
  const txt = parseMessageDisplay(m).body || m.content || ''
  try {
    await navigator.clipboard.writeText(txt)
    ElMessage.success('已复制消息文本')
  } catch {
    ElMessage.info('复制失败，请手动选中')
  }
}

async function onChatPaste(e: ClipboardEvent) {
  if (!activePeer.value) return
  const items = Array.from(e.clipboardData?.items || [])
  const imgItem = items.find((it) => it.type.startsWith('image/'))
  if (!imgItem) return
  const file = imgItem.getAsFile()
  if (!file) return
  e.preventDefault()
  uploading.value = true
  try {
    const res = await uploadCommunityImageApi(file)
    const msg = await sendMessageApi({
      receiverId: activePeer.value.userId,
      msgType: 'IMAGE',
      content: '[图片]',
      payload: res.url
    })
    messages.value = [...messages.value, msg]
    scrollToBottom()
    fetchConversations()
    ElMessage.success('已粘贴并发送截图')
  } finally {
    uploading.value = false
  }
}

async function onImageSelected(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || !activePeer.value) return
  uploading.value = true
  try {
    const res = await uploadCommunityImageApi(file)
    const msg = await sendMessageApi({
      receiverId: activePeer.value.userId,
      msgType: 'IMAGE',
      content: '[图片]',
      payload: res.url
    })
    messages.value = [...messages.value, msg]
    scrollToBottom()
    fetchConversations()
  } finally {
    uploading.value = false
  }
}

// 打开卡片选择器（支持搜在招岗位 / Offer 卡片 / 面经）
async function openShareModal(tab: ShareModalTab) {
  shareTab.value = tab
  shareDlgOpen.value = true
  if (tab === 'job' && !jobPickerList.value.length) {
    searchPickerJobs()
  }
}

async function searchPickerJobs() {
  jobPickerLoading.value = true
  try {
    const res = await searchJobsApi({
      keyword: jobSearchKw.value.trim() || undefined,
      status: 'ACTIVE',
      sortBy: 'salary_desc',
      page: 1,
      size: 10
    })
    jobPickerList.value = res.records || []
  } finally {
    jobPickerLoading.value = false
  }
}

async function sendJobCard(job: JobVO) {
  if (!activePeer.value) return
  const msg = await sendMessageApi({
    receiverId: activePeer.value.userId,
    msgType: 'TEXT',
    content: `[岗位推荐] ${job.companyName} · ${job.title}`,
    payload: {
      cardKind: 'JOB',
      jobId: job.id,
      companyName: job.companyName,
      title: job.title,
      city: job.city || '全国',
      salaryRaw: job.salaryRaw || '校招直投',
      recruitBatch: job.recruitBatch || '校招',
      educationReq: job.educationReq || '本科'
    }
  })
  messages.value = [...messages.value, msg]
  shareDlgOpen.value = false
  scrollToBottom()
  fetchConversations()
}

async function sendOfferCard() {
  if (!activePeer.value) return
  if (!offerForm.value.company.trim() || !offerForm.value.role.trim()) {
    ElMessage.warning('请填写公司和岗位名称')
    return
  }
  const msg = await sendMessageApi({
    receiverId: activePeer.value.userId,
    msgType: 'OFFER',
    content: `${offerForm.value.company} · ${offerForm.value.role}`,
    payload: { ...offerForm.value }
  })
  messages.value = [...messages.value, msg]
  offerForm.value = { company: '', role: '', city: '', package: '', bonus: '' }
  shareDlgOpen.value = false
  scrollToBottom()
  fetchConversations()
}

async function sendInterviewCard(iv: ReturnType<typeof loadInterviewPosts>[number]) {
  if (!activePeer.value) return
  const msg = await sendMessageApi({
    receiverId: activePeer.value.userId,
    msgType: 'INTERVIEW',
    content: `${iv.companyName} · ${iv.round}面经`,
    payload: {
      companyName: iv.companyName,
      role: iv.role,
      round: iv.round,
      difficulty: iv.difficulty,
      excerpt: iv.questions.slice(0, 140)
    }
  })
  messages.value = [...messages.value, msg]
  shareDlgOpen.value = false
  scrollToBottom()
  fetchConversations()
}

// 好友关系管理（全在当前工作台内闭环完成，零跳转）
async function requestFriend(user: CommunityAuthor) {
  const res = await sendFriendRequestApi(user.userId, '你好，在职析看到你，想加个好友交流校招～')
  ElMessage.success(res.message)
  await fetchContactsAndUsers()
  if (activePeer.value?.userId === user.userId) {
    activePeer.value = { ...activePeer.value, friendStatus: 'PENDING_OUT' }
  }
  window.dispatchEvent(new Event('ji-community-unread-refresh'))
}

async function respondRequest(rel: FriendRelationItem, accept: boolean) {
  await respondFriendRequestApi(rel.relationId, accept)
  ElMessage.success(accept ? `已同意「${rel.user.nickname}」的好友申请` : '已忽略该申请')
  await fetchContactsAndUsers()
  if (accept && !activePeer.value) {
    openPeer(rel.user, false)
  }
  window.dispatchEvent(new Event('ji-community-unread-refresh'))
}

async function removeFriend(user: CommunityAuthor) {
  await ElMessageBox.confirm(`确认解除与「${user.nickname}」的好友关系吗？`, '解除好友', {
    type: 'warning'
  })
  await removeFriendApi(user.userId)
  ElMessage.success('已移除好友')
  await fetchContactsAndUsers()
}

onMounted(async () => {
  await Promise.all([fetchConversations(), fetchContactsAndUsers()])
  const targetId = Number(route.query.peerId || 0)
  if (targetId) {
    const existing = conversations.value.find((c) => c.peer.userId === targetId)
    if (existing) {
      openPeer(existing.peer)
    } else {
      const fromFriends = friends.value.find((f) => f.user.userId === targetId)?.user
      if (fromFriends) {
        openPeer(fromFriends)
      } else {
        const users = await searchCommunityUsersApi('')
        const found = users.find((u) => u.userId === targetId)
        if (found) openPeer(found)
      }
    }
  } else if (conversations.value.length) {
    openPeer(conversations.value[0].peer)
  } else if (friends.value.length) {
    openPeer(friends.value[0].user)
  }
  pollTimer = window.setInterval(pollNewMessages, 3500)
})

onUnmounted(() => {
  if (pollTimer) window.clearInterval(pollTimer)
  window.clearTimeout(dirSearchTimer)
})
</script>

<template>
  <div class="im-workspace-root">
    <CommunitySubNav />

    <div class="im-stage-wrap">
      <div class="im-frame" :class="{ 'no-inspector': !inspectorOpen || !activePeer }">
        <!-- 左栏：一体化消息 / 通讯录审批 / 找同学 -->
        <aside class="im-rail">
          <div class="ir-top">
            <div class="ir-search-box">
              <el-icon class="irs-ico"><Search /></el-icon>
              <input
                v-model="railKeyword"
                type="text"
                :placeholder="railTab === 'discover' ? '搜全站同学昵称或账号...' : '搜索会话或好友...'"
              />
              <button v-if="railKeyword" type="button" class="irs-clear" @click="railKeyword = ''">×</button>
            </div>
            <button
              type="button"
              class="ir-find-btn"
              :class="{ active: railTab === 'discover' }"
              title="查找全站同学"
              @click="switchRailTab('discover')"
            >
              <el-icon><Plus /></el-icon>
            </button>
          </div>

          <div class="ir-tabs" role="tablist">
            <button
              type="button"
              class="ir-tab"
              :class="{ active: railTab === 'chats' }"
              @click="switchRailTab('chats')"
            >
              <span>会话</span>
              <em v-if="totalUnreadMsgs > 0" class="ir-badge">{{ totalUnreadMsgs > 99 ? '99+' : totalUnreadMsgs }}</em>
            </button>
            <button
              type="button"
              class="ir-tab"
              :class="{ active: railTab === 'contacts' }"
              @click="switchRailTab('contacts')"
            >
              <span>通讯录</span>
              <em v-if="incoming.length > 0" class="ir-badge">{{ incoming.length }}</em>
              <span v-else class="ir-sub-cnt">{{ friends.length }}</span>
            </button>
            <button
              type="button"
              class="ir-tab"
              :class="{ active: railTab === 'discover' }"
              @click="switchRailTab('discover')"
            >
              <span>找同学</span>
            </button>
          </div>

          <!-- 左栏面板 1：会话列表 -->
          <div v-if="railTab === 'chats'" class="ir-scroll">
            <div v-if="totalUnreadMsgs > 0" class="ir-filter-strip">
              <span>共 {{ conversations.length }} 个会话</span>
              <button type="button" :class="{ active: unreadOnly }" @click="unreadOnly = !unreadOnly">
                {{ unreadOnly ? '显示全部' : `只看未读 (${totalUnreadMsgs})` }}
              </button>
            </div>

            <template v-if="filteredConvs.length">
              <button
                v-for="c in filteredConvs"
                :key="c.peer.userId"
                type="button"
                class="conv-item"
                :class="{ active: activePeer?.userId === c.peer.userId }"
                @click="openPeer(c.peer)"
              >
                <div class="ci-av">
                  <UserAvatar :avatar="c.peer.avatar" :name="c.peer.nickname" :size="40" />
                  <i v-if="c.unreadCount > 0" class="ci-unread">{{ c.unreadCount > 99 ? '99+' : c.unreadCount }}</i>
                </div>
                <div class="ci-body">
                  <div class="ci-row1">
                    <strong>{{ c.peer.nickname }}</strong>
                    <time>{{ fmtConvTime(c.lastTime) }}</time>
                  </div>
                  <p class="ci-preview">{{ c.lastMessage || '点击开始对话' }}</p>
                </div>
              </button>
            </template>

            <div v-else class="ir-empty-state">
              <p>{{ railKeyword ? '未找到匹配会话' : '暂无近期私聊记录' }}</p>
              <button type="button" class="ir-empty-cta" @click="switchRailTab('discover')">
                浏览同学并发起第一条私信 →
              </button>
            </div>
          </div>

          <!-- 左栏面板 2：通讯录与好友申请内联审批 -->
          <div v-else-if="railTab === 'contacts'" class="ir-scroll">
            <div v-if="incoming.length" class="ir-sec-block pending">
              <div class="irs-title">收到好友申请 ({{ incoming.length }})</div>
              <div v-for="req in incoming" :key="req.relationId" class="contact-card">
                <UserAvatar :avatar="req.user.avatar" :name="req.user.nickname" :size="36" />
                <div class="cc-info">
                  <strong>{{ req.user.nickname }}</strong>
                  <small>{{ req.note || `@${req.user.username} 请求添加好友` }}</small>
                </div>
                <div class="cc-acts">
                  <button type="button" class="cca-btn ok" title="同意" @click="respondRequest(req, true)">
                    <el-icon><Check /></el-icon>
                  </button>
                  <button type="button" class="cca-btn no" title="忽略" @click="respondRequest(req, false)">
                    <el-icon><Close /></el-icon>
                  </button>
                </div>
              </div>
            </div>

            <div class="ir-sec-block">
              <div class="irs-title">我的好友 ({{ filteredFriends.length }})</div>
              <div v-if="!filteredFriends.length" class="ir-empty-mini">
                还没有添加好友，切到「找同学」一键添加同届求职伙伴。
              </div>
              <div
                v-for="fr in filteredFriends"
                :key="fr.relationId"
                class="contact-card clickable"
                :class="{ active: activePeer?.userId === fr.user.userId }"
                @click="openPeer(fr.user, true)"
              >
                <UserAvatar :avatar="fr.user.avatar" :name="fr.user.nickname" :size="36" />
                <div class="cc-info">
                  <strong>{{ fr.user.nickname }}</strong>
                  <small>@{{ fr.user.username }}</small>
                </div>
                <span class="cc-chat-tag">发消息</span>
              </div>
            </div>

            <div v-if="outgoing.length" class="ir-sec-block">
              <div class="irs-title">等待对方确认 ({{ outgoing.length }})</div>
              <div v-for="out in outgoing" :key="out.relationId" class="contact-card">
                <UserAvatar :avatar="out.user.avatar" :name="out.user.nickname" :size="32" />
                <div class="cc-info">
                  <strong>{{ out.user.nickname }}</strong>
                  <small>@{{ out.user.username }}</small>
                </div>
                <span class="cc-wait-tag">待通过</span>
              </div>
            </div>
          </div>

          <!-- 左栏面板 3：找同学（无需离开聊天页即可直接私聊或加好友） -->
          <div v-else class="ir-scroll">
            <div class="irs-title" style="padding: 6px 6px 8px">
              平台活跃同学 {{ directoryLoading ? '· 搜索中…' : `(${filteredDirectory.length})` }}
            </div>
            <div v-if="!directoryLoading && !filteredDirectory.length" class="ir-empty-mini">
              没有找到匹配的同学账号
            </div>
            <div v-for="u in filteredDirectory" :key="u.userId" class="contact-card">
              <UserAvatar :avatar="u.avatar" :name="u.nickname" :size="36" />
              <div class="cc-info">
                <div class="cc-name-line">
                  <strong>{{ u.nickname }}</strong>
                  <span v-if="roleLabel(u.role)" class="cc-role">{{ roleLabel(u.role) }}</span>
                </div>
                <small>@{{ u.username }}</small>
              </div>
              <div class="cc-acts">
                <button type="button" class="cca-text-btn dark" @click="openPeer(u, true)">私聊</button>
                <button
                  v-if="u.friendStatus === 'NONE'"
                  type="button"
                  class="cca-text-btn"
                  @click="requestFriend(u)"
                >
                  +好友
                </button>
                <span v-else-if="u.friendStatus === 'ACCEPTED'" class="cc-wait-tag ok">好友</span>
                <span v-else class="cc-wait-tag">已申请</span>
              </div>
            </div>
          </div>
        </aside>

        <!-- 中栏：高质感编辑风消息流与复合输入舱 -->
        <main class="im-center">
          <template v-if="activePeer">
            <header class="imc-head">
              <div class="imch-peer">
                <UserAvatar :avatar="activePeer.avatar" :name="activePeer.nickname" :size="38" />
                <div class="imch-meta">
                  <div class="imch-title-row">
                    <strong>{{ activePeer.nickname }}</strong>
                    <span v-if="roleLabel(activePeer.role)" class="cc-role">{{ roleLabel(activePeer.role) }}</span>
                    <span v-if="activePeerRelation === 'ACCEPTED'" class="rel-pill ok">互为好友</span>
                    <span v-else-if="activePeerRelation === 'PENDING_OUT'" class="rel-pill">已发好友申请</span>
                    <button
                      v-else-if="activePeerRelation === 'NONE'"
                      type="button"
                      class="rel-add-btn"
                      @click="requestFriend(activePeer)"
                    >
                      + 加为好友
                    </button>
                  </div>
                  <small>@{{ activePeer.username }} · 支持粘贴截图、发送在招岗位与 Offer 卡片</small>
                </div>
              </div>

              <div class="imch-tools">
                <button
                  type="button"
                  class="imch-tool-btn"
                  :class="{ active: historySearchOpen }"
                  title="搜索当前对话记录"
                  @click="historySearchOpen = !historySearchOpen; historyKeyword = ''"
                >
                  <el-icon><Search /></el-icon>
                  <span>搜记录</span>
                </button>
                <button
                  type="button"
                  class="imch-tool-btn"
                  title="搜索并发送库内在招岗位卡片"
                  @click="openShareModal('job')"
                >
                  <el-icon><Briefcase /></el-icon>
                  <span>发岗位</span>
                </button>
                <button
                  type="button"
                  class="imch-tool-btn"
                  :class="{ active: inspectorOpen }"
                  title="展开或收起右侧资料栏"
                  @click="inspectorOpen = !inspectorOpen"
                >
                  <el-icon><User /></el-icon>
                  <span>资料夹</span>
                </button>
              </div>
            </header>

            <!-- 会话内搜索条 -->
            <div v-if="historySearchOpen" class="imc-search-strip">
              <el-icon><Search /></el-icon>
              <input
                v-model="historyKeyword"
                type="text"
                placeholder="输入关键词筛选当前聊天记录..."
              />
              <span v-if="historyKeyword" class="iss-count">匹配 {{ displayedMessages.length }} 条</span>
              <button type="button" @click="historySearchOpen = false; historyKeyword = ''">关闭</button>
            </div>

            <!-- 消息流 -->
            <div ref="msgBoxRef" class="imc-stream">
              <!-- 空对话破冰引导卡 -->
              <div v-if="!messages.length" class="icebreaker-box">
                <UserAvatar :avatar="activePeer.avatar" :name="activePeer.nickname" :size="52" />
                <h3>与 {{ activePeer.nickname }} 开启校招交流</h3>
                <p>点击下方快捷破冰语一键发送，或通过下方工具栏分享真实在招岗位、Offer 晒单与面经真题。</p>
                <div class="ib-chips">
                  <button
                    v-for="ib in icebreakers"
                    :key="ib"
                    type="button"
                    class="ib-chip"
                    @click="sendText(ib)"
                  >
                    {{ ib }}
                  </button>
                </div>
              </div>

              <div v-else-if="!displayedMessages.length" class="imc-no-match">
                没有匹配「{{ historyKeyword }}」的聊天记录
              </div>

              <template v-for="(m, idx) in displayedMessages" :key="m.id">
                <div v-if="shouldShowDateDivider(displayedMessages, idx)" class="msg-day-line">
                  <span>{{ formatDateDivider(m.createdAt) }}</span>
                </div>

                <div
                  class="msg-item"
                  :class="{
                    mine: m.senderId === authStore.user?.userId,
                    grouped: isGroupedWithPrev(displayedMessages, idx)
                  }"
                >
                  <div v-if="m.senderId !== authStore.user?.userId" class="mi-avatar">
                    <UserAvatar
                      v-if="!isGroupedWithPrev(displayedMessages, idx)"
                      :avatar="activePeer.avatar"
                      :name="activePeer.nickname"
                      :size="34"
                    />
                  </div>

                  <div class="mi-body">
                    <div class="mi-content-line">
                      <!-- 1. 图片消息 -->
                      <img
                        v-if="m.msgType === 'IMAGE' && m.payload?.url"
                        :src="String(m.payload.url)"
                        alt="聊天图片"
                        class="mi-image"
                        @click="openPreview(String(m.payload.url))"
                      />

                      <!-- 2. 在招岗位推荐卡片（新增！） -->
                      <div
                        v-else-if="m.payload?.cardKind === 'JOB'"
                        class="rich-card job-share-card"
                        @click="router.push(`/jobs/${m.payload.jobId}`)"
                      >
                        <div class="rsc-top">
                          <span class="rsc-tag job">在招岗位</span>
                          <span class="rsc-city">{{ m.payload.city }} · {{ m.payload.recruitBatch }}</span>
                        </div>
                        <strong class="rsc-title">{{ m.payload.title }}</strong>
                        <div class="rsc-comp-row">
                          <span>{{ m.payload.companyName }}</span>
                          <em class="rsc-sal">{{ m.payload.salaryRaw }}</em>
                        </div>
                        <div class="rsc-foot">
                          <span>{{ m.payload.educationReq || '本科' }}</span>
                          <span class="rsc-link">查看岗位详情 ↗</span>
                        </div>
                      </div>

                      <!-- 3. Offer 晒单卡片 -->
                      <div v-else-if="m.msgType === 'OFFER' && m.payload" class="rich-card offer-share-card">
                        <div class="rsc-top">
                          <span class="rsc-tag offer">OFFER 卡片</span>
                          <span class="rsc-city">{{ m.payload.city || '全国' }}</span>
                        </div>
                        <strong class="rsc-title">{{ m.payload.company }} · {{ m.payload.role }}</strong>
                        <div class="osc-pkg">{{ m.payload.package || '薪资保密' }}</div>
                        <div class="rsc-foot dark">
                          <span>{{ m.payload.bonus || '校招录用' }}</span>
                          <button type="button" class="rsc-link-btn" @click="router.push('/offers')">
                            带入对比器算账 ↗
                          </button>
                        </div>
                      </div>

                      <!-- 4. 面经真题卡片 -->
                      <div v-else-if="m.msgType === 'INTERVIEW' && m.payload" class="rich-card iv-share-card">
                        <div class="rsc-top">
                          <span class="rsc-tag iv">面经 · {{ m.payload.round }}</span>
                          <span class="rsc-city">难度：{{ m.payload.difficulty || '适中' }}</span>
                        </div>
                        <strong class="rsc-title">{{ m.payload.companyName }} · {{ m.payload.role }}</strong>
                        <p class="isc-excerpt">{{ m.payload.excerpt }}</p>
                        <div class="rsc-foot">
                          <span>笔面试复盘</span>
                          <button type="button" class="rsc-link-btn light" @click="router.push('/interviews')">
                            查看真题库 ↗
                          </button>
                        </div>
                      </div>

                      <!-- 5. 文本 / 结构化引用气泡 -->
                      <div v-else class="mi-bubble">
                        <div v-if="parseMessageDisplay(m).quote" class="mi-quote-box">
                          {{ parseMessageDisplay(m).quote }}
                        </div>
                        <div class="mi-text">{{ parseMessageDisplay(m).body }}</div>
                      </div>

                      <!-- 悬停操作 -->
                      <div class="mi-actions">
                        <button type="button" title="引用回复" @click="quotingMsg = m">
                          <el-icon><ChatLineRound /></el-icon>
                        </button>
                        <button v-if="m.msgType === 'TEXT'" type="button" title="复制内容" @click="copyMsgText(m)">
                          <el-icon><CopyDocument /></el-icon>
                        </button>
                      </div>
                    </div>

                    <span v-if="m.id === lastMyMsgId || !isGroupedWithPrev(displayedMessages, idx)" class="mi-time">
                      {{ fmtClock(m.createdAt) }}
                      <template v-if="m.id === lastMyMsgId">
                        · <b :class="{ read: m.isRead === 1 }">{{ m.isRead === 1 ? '对方已读' : '已送达' }}</b>
                      </template>
                    </span>
                  </div>

                  <div v-if="m.senderId === authStore.user?.userId" class="mi-avatar">
                    <UserAvatar
                      v-if="!isGroupedWithPrev(displayedMessages, idx)"
                      :avatar="authStore.user?.avatar"
                      :name="authStore.user?.nickname || authStore.user?.username || '我'"
                      :size="34"
                    />
                  </div>
                </div>
              </template>
            </div>

            <!-- 底部一体化框式输入舱 -->
            <footer class="imc-composer-wrap">
              <div class="composer-box">
                <div v-if="quotingMsg" class="cb-quote-strip">
                  <span>回复引用：{{ summarizeMsgForQuote(quotingMsg) }}</span>
                  <button type="button" @click="quotingMsg = null">×</button>
                </div>

                <div class="cb-toolbar">
                  <EmojiPickerPopover @select="(em) => (draft += em)" />
                  <button type="button" class="cbt-btn" :disabled="uploading" @click="imgInputRef?.click()">
                    <el-icon><Picture /></el-icon>
                    <span>{{ uploading ? '上传中…' : '图片' }}</span>
                  </button>
                  <button type="button" class="cbt-btn" @click="openShareModal('job')">
                    <el-icon><Briefcase /></el-icon>
                    <span>在招岗位</span>
                  </button>
                  <button type="button" class="cbt-btn" @click="openShareModal('offer')">
                    <el-icon><Document /></el-icon>
                    <span>Offer卡</span>
                  </button>
                  <button type="button" class="cbt-btn" @click="openShareModal('interview')">
                    <el-icon><ChatLineRound /></el-icon>
                    <span>面经卡</span>
                  </button>
                  <span class="cbt-hint">Enter 发送 · Shift+Enter 换行 · Ctrl+V 粘贴截图</span>
                </div>

                <div class="cb-editor-row">
                  <textarea
                    v-model="draft"
                    rows="2"
                    maxlength="1000"
                    :placeholder="`发送消息给 ${activePeer.nickname}…`"
                    @keydown="onKeyDown"
                    @paste="onChatPaste"
                  />
                  <button
                    type="button"
                    class="cb-send-btn"
                    :disabled="sending || !draft.trim()"
                    @click="sendText()"
                  >
                    <el-icon><Promotion /></el-icon>
                    <span>发送</span>
                  </button>
                </div>
              </div>

              <input
                ref="imgInputRef"
                type="file"
                accept="image/jpeg,image/png,image/webp,image/gif"
                style="display: none"
                @change="onImageSelected"
              />
            </footer>
          </template>

          <!-- 未选中联系人欢迎引导 -->
          <div v-else class="im-welcome-empty">
            <div class="iwe-card">
              <span class="iwe-eyebrow">UNIFIED MESSAGING &amp; CONTACTS</span>
              <h2>选择会话或直接找同学开聊</h2>
              <p>已将「私聊会话、好友申请审批、全站找同学」整合在同一工作台，支持一键转发库内在招岗位、Offer 晒单卡片与高清截图。</p>
              <div class="iwe-btns">
                <button type="button" class="iwe-btn primary" @click="switchRailTab('discover')">
                  浏览全站同学 →
                </button>
                <button type="button" class="iwe-btn" @click="switchRailTab('contacts')">
                  查看我的通讯录 ({{ friends.length }})
                </button>
              </div>
            </div>
          </div>
        </main>

        <!-- 右栏（可折叠）：对方档案卡 + 会话共享资料夹 -->
        <aside v-if="inspectorOpen && activePeer" class="im-inspector">
          <div class="imi-profile">
            <UserAvatar :avatar="activePeer.avatar" :name="activePeer.nickname" :size="54" />
            <strong>{{ activePeer.nickname }}</strong>
            <small>@{{ activePeer.username }}</small>
            <div class="imi-prof-btns">
              <button
                v-if="activePeerRelation === 'NONE'"
                type="button"
                class="imi-btn primary"
                @click="requestFriend(activePeer)"
              >
                + 添加好友
              </button>
              <button
                v-else-if="activePeerRelation === 'ACCEPTED'"
                type="button"
                class="imi-btn danger-ghost"
                @click="removeFriend(activePeer)"
              >
                <el-icon><Delete /></el-icon>
                <span>解除好友</span>
              </button>
              <span v-else class="imi-pending-note">好友申请等待处理</span>
            </div>
          </div>

          <div class="imi-vault">
            <div class="imiv-tabs">
              <button
                type="button"
                :class="{ active: vaultTab === 'cards' }"
                @click="vaultTab = 'cards'"
              >
                共享卡片 ({{ sharedCardsInChat.length }})
              </button>
              <button
                type="button"
                :class="{ active: vaultTab === 'images' }"
                @click="vaultTab = 'images'"
              >
                聊天图片 ({{ sharedImagesInChat.length }})
              </button>
            </div>

            <div v-if="vaultTab === 'cards'" class="imiv-list">
              <div v-if="!sharedCardsInChat.length" class="imiv-empty">
                往来发送的在招岗位、Offer 与面经卡片会自动归档于此，方便随时回看。
              </div>
              <button
                v-for="sc in sharedCardsInChat"
                :key="sc.id"
                type="button"
                class="vault-card-item"
                @click="
                  sc.payload?.cardKind === 'JOB'
                    ? router.push(`/jobs/${sc.payload.jobId}`)
                    : sc.msgType === 'OFFER'
                      ? router.push('/offers')
                      : router.push('/interviews')
                "
              >
                <span class="vci-badge">
                  {{ sc.payload?.cardKind === 'JOB' ? '岗位' : sc.msgType === 'OFFER' ? 'OFFER' : '面经' }}
                </span>
                <div class="vci-meta">
                  <strong>{{ sc.content.replace(/^\[岗位推荐\]\s*/, '') }}</strong>
                  <small>{{ fmtConvTime(sc.createdAt) }} · 点击查看 ↗</small>
                </div>
              </button>
            </div>

            <div v-else class="imiv-imgs">
              <div v-if="!sharedImagesInChat.length" class="imiv-empty">
                当前会话暂无收发图片记录。
              </div>
              <div v-else class="vault-img-grid">
                <img
                  v-for="im in sharedImagesInChat"
                  :key="im.id"
                  :src="im.url"
                  alt="共享图片"
                  @click="openPreview(im.url)"
                />
              </div>
            </div>
          </div>
        </aside>
      </div>
    </div>

    <!-- 统一发送卡片弹窗（在招岗位库检索 / Offer 卡片 / 面经真题） -->
    <el-dialog v-model="shareDlgOpen" title="向会话发送结构化校招卡片" width="580px" align-center>
      <div class="sd-tabs">
        <button type="button" :class="{ active: shareTab === 'job' }" @click="shareTab = 'job'; !jobPickerList.length && searchPickerJobs()">
          选在招岗位
        </button>
        <button type="button" :class="{ active: shareTab === 'offer' }" @click="shareTab = 'offer'">
          发 Offer 卡片
        </button>
        <button type="button" :class="{ active: shareTab === 'interview' }" @click="shareTab = 'interview'">
          转面经真题
        </button>
      </div>

      <!-- 1. 搜索真实在招岗位库 -->
      <div v-if="shareTab === 'job'" class="sd-job-pane">
        <div class="sd-job-search">
          <el-input
            v-model="jobSearchKw"
            placeholder="搜索公司、岗位、城市（如 华为 / Java / 杭州）..."
            clearable
            @keyup.enter="searchPickerJobs"
            @clear="searchPickerJobs"
          >
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
          <el-button type="primary" :loading="jobPickerLoading" @click="searchPickerJobs">检索</el-button>
        </div>
        <div class="sd-iv-list">
          <div v-if="!jobPickerLoading && !jobPickerList.length" class="imiv-empty">未找到匹配在招岗位</div>
          <button
            v-for="jb in jobPickerList"
            :key="jb.id"
            type="button"
            class="sd-iv-row"
            @click="sendJobCard(jb)"
          >
            <div class="sdir-head">
              <strong>{{ jb.companyName }} · {{ jb.title }}</strong>
              <span class="sdir-sal">{{ jb.salaryRaw || '校招直投' }}</span>
            </div>
            <small>{{ jb.city || '全国' }} · {{ jb.recruitBatch || '校招' }} · {{ jb.educationReq || '本科' }} · 点击立即发送 →</small>
          </button>
        </div>
      </div>

      <!-- 2. 发送 Offer 卡片 -->
      <div v-else-if="shareTab === 'offer'" class="sd-offer-form">
        <el-input v-model="offerForm.company" placeholder="企业名称（必填）*" />
        <el-input v-model="offerForm.role" placeholder="岗位名称（必填）*" />
        <div class="sd-two-col">
          <el-input v-model="offerForm.city" placeholder="工作城市（如 杭州）" />
          <el-input v-model="offerForm.package" placeholder="总包薪资（如 22k × 15薪）" />
        </div>
        <el-input v-model="offerForm.bonus" placeholder="签字费 / 房补 / 福利说明（选填）" />
        <el-button type="primary" @click="sendOfferCard">发送 Offer 卡片</el-button>
      </div>

      <!-- 3. 转发面经真题 -->
      <div v-else class="sd-iv-list">
        <button
          v-for="iv in interviews"
          :key="iv.id"
          type="button"
          class="sd-iv-row"
          @click="sendInterviewCard(iv)"
        >
          <div class="sdir-head">
            <strong>{{ iv.companyName }} · {{ iv.role }}</strong>
            <span class="sdir-round">{{ iv.round }} · {{ iv.difficulty }}</span>
          </div>
          <small>{{ iv.questions.slice(0, 88) }}</small>
        </button>
      </div>
    </el-dialog>

    <!-- 大图灯箱 -->
    <el-dialog v-model="previewOpen" width="auto" align-center destroy-on-close>
      <img
        v-if="previewImgUrl"
        :src="previewImgUrl"
        alt="大图预览"
        style="max-width: 84vw; max-height: 84vh; border-radius: 8px; display: block"
      />
    </el-dialog>
  </div>
</template>

<style scoped>
.im-workspace-root {
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--ji-bg);
  overflow: hidden;
}
.im-stage-wrap {
  flex: 1;
  min-height: 0;
  padding: 14px 24px 18px;
  display: flex;
  justify-content: center;
  overflow: hidden;
}
.im-frame {
  width: 100%;
  max-width: 1380px;
  height: 100%;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  box-shadow: 0 14px 36px -22px rgba(20, 20, 19, 0.14);
  display: grid;
  grid-template-columns: 328px minmax(0, 1fr) 272px;
  overflow: hidden;
}
.im-frame.no-inspector {
  grid-template-columns: 328px minmax(0, 1fr);
}

/* ================= 左栏：消息 / 通讯录 / 找同学 ================= */
.im-rail {
  background: #FAF8F4;
  border-right: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.ir-top {
  padding: 14px 14px 10px;
  display: flex;
  align-items: center;
  gap: 8px;
}
.ir-search-box {
  flex: 1;
  height: 36px;
  padding: 0 10px;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid var(--ji-border-strong);
  display: flex;
  align-items: center;
  gap: 7px;
}
.ir-search-box:focus-within {
  border-color: var(--ji-ink);
}
.irs-ico {
  font-size: 14px;
  color: var(--ji-text-tertiary);
}
.ir-search-box input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: none;
  background: transparent;
  font-size: 13px;
  color: var(--ji-ink);
}
.irs-clear {
  border: 0;
  background: transparent;
  color: var(--ji-text-tertiary);
  font-size: 15px;
  cursor: pointer;
  padding: 0 2px;
}
.ir-find-btn {
  width: 36px;
  height: 36px;
  padding: 0;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  color: var(--ji-ink);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex-shrink: 0;
  transition: all 0.14s ease;
}
.ir-find-btn:hover,
.ir-find-btn.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}

.ir-tabs {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  padding: 0 14px;
  border-bottom: 1px solid var(--ji-border);
  gap: 4px;
}
.ir-tab {
  position: relative;
  padding: 8px 4px 10px;
  border: 0;
  background: transparent;
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  cursor: pointer;
}
.ir-tab:hover { color: var(--ji-ink); }
.ir-tab.active { color: var(--ji-ink); font-weight: 600; }
.ir-tab.active::after {
  content: '';
  position: absolute;
  left: 8px;
  right: 8px;
  bottom: -1px;
  height: 2px;
  background: var(--ji-accent);
}
.ir-badge {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 700;
  min-width: 17px;
  height: 17px;
  padding: 0 4px;
  border-radius: 4px;
  background: var(--ji-accent);
  color: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-variant-numeric: tabular-nums;
}
.ir-sub-cnt {
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}

.ir-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 10px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.ir-filter-strip {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 2px 6px 6px;
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.ir-filter-strip button {
  border: 0;
  background: transparent;
  font-size: 12px;
  font-weight: 600;
  color: var(--ji-accent-dark);
  cursor: pointer;
}

.conv-item {
  position: relative;
  width: 100%;
  padding: 11px 12px;
  border: 1px solid transparent;
  border-radius: 7px;
  background: transparent;
  display: flex;
  align-items: center;
  gap: 11px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease;
}
.conv-item:hover {
  background: rgba(20, 20, 19, 0.04);
}
.conv-item.active {
  background: #ffffff;
  border-color: var(--ji-border);
  box-shadow: 0 2px 6px rgba(20, 20, 19, 0.04);
}
.conv-item.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 10px;
  bottom: 10px;
  width: 3px;
  border-radius: 0 2px 2px 0;
  background: var(--ji-accent);
}
.ci-av { position: relative; flex-shrink: 0; }
.ci-unread {
  position: absolute;
  top: -4px;
  right: -4px;
  min-width: 18px;
  height: 18px;
  padding: 0 4px;
  border-radius: 4px;
  background: var(--ji-accent);
  color: #ffffff;
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.ci-body { flex: 1; min-width: 0; }
.ci-row1 {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 6px;
  margin-bottom: 3px;
}
.ci-row1 strong {
  font-size: 14px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ci-row1 time {
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  flex-shrink: 0;
}
.ci-preview {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ir-sec-block {
  margin-bottom: 12px;
}
.ir-sec-block.pending {
  padding: 8px;
  border-radius: 8px;
  background: #FBF2EC;
  border: 1px solid rgba(201, 100, 66, 0.24);
}
.irs-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--ji-text-tertiary);
  padding: 4px 6px 6px;
}
.ir-sec-block.pending .irs-title {
  color: #B85334;
}
.contact-card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border-radius: 7px;
  border: 1px solid transparent;
  transition: background-color 0.14s ease;
}
.contact-card.clickable {
  cursor: pointer;
}
.contact-card.clickable:hover,
.contact-card:hover {
  background: rgba(20, 20, 19, 0.04);
}
.contact-card.active {
  background: #ffffff;
  border-color: var(--ji-border);
}
.cc-info {
  flex: 1;
  min-width: 0;
}
.cc-name-line {
  display: flex;
  align-items: center;
  gap: 5px;
}
.cc-info strong {
  display: block;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cc-info small {
  display: block;
  font-size: 12px;
  color: var(--ji-text-tertiary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cc-role {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 5px;
  border-radius: 3px;
  background: #F2F0EA;
  color: var(--ji-text-secondary);
  flex-shrink: 0;
}
.cc-acts {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex-shrink: 0;
}
.cca-btn {
  width: 28px;
  height: 28px;
  padding: 0;
  border-radius: 5px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.cca-btn.ok {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}
.cca-btn.ok:hover {
  background: #2B6B56;
  border-color: #2B6B56;
}
.cca-btn.no:hover {
  background: #FEF2F2;
  color: #B91C1C;
}
.cca-text-btn {
  height: 26px;
  padding: 0 9px;
  border-radius: 4px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  color: var(--ji-ink);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}
.cca-text-btn.dark {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}
.cca-text-btn.dark:hover {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
}
.cc-chat-tag {
  font-size: 12px;
  font-weight: 600;
  color: var(--ji-accent-dark);
  flex-shrink: 0;
}
.cc-wait-tag {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  flex-shrink: 0;
}
.cc-wait-tag.ok {
  color: #2B6B56;
  font-weight: 600;
}
.ir-empty-state {
  padding: 36px 14px;
  text-align: center;
  font-size: 13px;
  color: var(--ji-text-tertiary);
}
.ir-empty-cta {
  margin-top: 10px;
  padding: 7px 14px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}
.ir-empty-cta:hover {
  border-color: var(--ji-ink);
}
.ir-empty-mini {
  padding: 18px 10px;
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
  text-align: center;
  line-height: 1.55;
}

/* ================= 中栏：对话主画布 ================= */
.im-center {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  background: #ffffff;
}
.imc-head {
  height: 62px;
  padding: 0 22px;
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-shrink: 0;
}
.imch-peer {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}
.imch-meta { min-width: 0; }
.imch-title-row {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}
.imch-title-row strong {
  font-size: 15.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.imch-meta small {
  display: block;
  font-size: 12px;
  color: var(--ji-text-tertiary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.rel-pill {
  font-size: 11.5px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
}
.rel-pill.ok {
  background: #EDF5F1;
  color: #2B6B56;
}
.rel-add-btn {
  height: 24px;
  padding: 0 8px;
  border-radius: 4px;
  border: 1px solid rgba(201, 100, 66, 0.32);
  background: #FBF2EC;
  color: #B85334;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.rel-add-btn:hover {
  background: var(--ji-accent);
  color: #ffffff;
}

.imch-tools {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}
.imch-tool-btn {
  height: 32px;
  padding: 0 10px;
  border-radius: 6px;
  border: 1px solid var(--ji-border);
  background: #FAF9F5;
  color: var(--ji-text-secondary);
  font-size: 12.5px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  cursor: pointer;
}
.imch-tool-btn:hover,
.imch-tool-btn.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}

.imc-search-strip {
  padding: 8px 22px;
  background: #FAF9F5;
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--ji-text-secondary);
}
.imc-search-strip input {
  flex: 1;
  border: 0;
  outline: none;
  background: transparent;
  font-size: 13px;
  color: var(--ji-ink);
}
.iss-count {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: var(--ji-accent-dark);
}
.imc-search-strip button {
  border: 0;
  background: transparent;
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
  cursor: pointer;
}

.imc-stream {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 20px 24px;
  background: #FCFBF9;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

/* 破冰引导卡 */
.icebreaker-box {
  margin: auto;
  max-width: 480px;
  padding: 26px 24px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}
.icebreaker-box h3 {
  margin: 4px 0 0;
  font-family: var(--ji-font-serif);
  font-size: 20px;
  font-weight: 600;
  color: var(--ji-ink);
}
.icebreaker-box p {
  margin: 0 0 6px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--ji-text-secondary);
}
.ib-chips {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 7px;
}
.ib-chip {
  width: 100%;
  padding: 9px 13px;
  border-radius: 6px;
  border: 1px solid var(--ji-border);
  background: #FAF9F5;
  color: var(--ji-ink);
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.ib-chip:hover {
  border-color: var(--ji-accent);
  background: #FBF2EC;
}
.imc-no-match {
  margin: auto;
  font-size: 13.5px;
  color: var(--ji-text-tertiary);
}

.msg-day-line {
  display: flex;
  justify-content: center;
  margin: 4px 0;
}
.msg-day-line span {
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  padding: 2px 10px;
  border-radius: 4px;
  background: rgba(20, 20, 19, 0.04);
}
.msg-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.msg-item.grouped {
  margin-top: -8px;
}
.msg-item.mine {
  justify-content: flex-end;
}
.mi-avatar {
  width: 34px;
  flex-shrink: 0;
}
.mi-body {
  display: flex;
  flex-direction: column;
  gap: 4px;
  max-width: 72%;
  align-items: flex-start;
}
.msg-item.mine .mi-body {
  align-items: flex-end;
}
.mi-content-line {
  display: flex;
  align-items: center;
  gap: 6px;
}
.msg-item.mine .mi-content-line {
  flex-direction: row-reverse;
}
.mi-bubble {
  padding: 10px 14px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  color: var(--ji-ink);
  font-size: 14px;
  line-height: 1.65;
  word-break: break-word;
}
.msg-item.mine .mi-bubble {
  background: #141413;
  border-color: #141413;
  color: #FAF9F5;
}
.mi-quote-box {
  margin-bottom: 7px;
  padding: 5px 9px;
  border-radius: 4px;
  border-left: 2.5px solid var(--ji-accent);
  background: rgba(20, 20, 19, 0.045);
  font-size: 12px;
  color: var(--ji-text-secondary);
}
.msg-item.mine .mi-quote-box {
  background: rgba(250, 249, 245, 0.1);
  color: #D6D4CD;
}
.mi-text {
  white-space: pre-wrap;
}
.mi-image {
  max-width: 280px;
  max-height: 240px;
  border-radius: 8px;
  border: 1px solid var(--ji-border);
  cursor: zoom-in;
  background: #ffffff;
}

/* 富媒体卡片（岗位 / Offer / 面经） */
.rich-card {
  width: 288px;
  max-width: 100%;
  padding: 14px 16px;
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  gap: 7px;
}
.job-share-card {
  background: #ffffff;
  border: 1px solid var(--ji-border-strong);
  border-left: 3px solid var(--ji-ink);
  cursor: pointer;
  transition: border-color 0.14s ease;
}
.job-share-card:hover {
  border-color: var(--ji-accent);
}
.offer-share-card {
  background: #141413;
  color: #FAF9F5;
  border: 1px solid rgba(250, 249, 245, 0.12);
}
.iv-share-card {
  background: #ffffff;
  border: 1px solid var(--ji-border);
  border-left: 3px solid var(--ji-accent);
}
.rsc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.rsc-tag {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 700;
  padding: 2px 7px;
  border-radius: 4px;
}
.rsc-tag.job {
  background: #141413;
  color: #FAF9F5;
}
.rsc-tag.offer {
  background: var(--ji-accent);
  color: #ffffff;
}
.rsc-tag.iv {
  background: #FBF2EC;
  color: #B85334;
}
.rsc-city {
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.offer-share-card .rsc-city {
  color: #A8A69E;
}
.rsc-title {
  font-size: 14.5px;
  font-weight: 600;
  line-height: 1.4;
}
.rsc-comp-row {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 8px;
  font-size: 13px;
  color: var(--ji-text-secondary);
}
.rsc-sal {
  font-style: normal;
  font-family: var(--ji-font-mono);
  font-weight: 700;
  color: var(--ji-accent);
}
.osc-pkg {
  font-family: var(--ji-font-mono);
  font-size: 20px;
  font-weight: 700;
  color: #F4B084;
}
.isc-excerpt {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--ji-text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.rsc-foot {
  padding-top: 8px;
  border-top: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.rsc-foot.dark {
  border-top-color: rgba(250, 249, 245, 0.12);
  color: #A8A69E;
}
.rsc-link {
  font-weight: 600;
  color: var(--ji-ink);
}
.rsc-link-btn {
  border: 0;
  background: transparent;
  padding: 0;
  font-size: 12px;
  font-weight: 600;
  color: #F4B084;
  cursor: pointer;
}
.rsc-link-btn.light {
  color: var(--ji-accent-dark);
}

.mi-actions {
  display: inline-flex;
  gap: 3px;
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.14s ease;
}
.msg-item:hover .mi-actions {
  opacity: 1;
  pointer-events: auto;
}
.mi-actions button {
  width: 26px;
  height: 26px;
  padding: 0;
  border: 1px solid var(--ji-border);
  border-radius: 5px;
  background: #ffffff;
  color: var(--ji-text-secondary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.mi-actions button:hover {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}
.mi-time {
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}
.mi-time b {
  font-weight: 500;
}
.mi-time b.read {
  color: #2B6B56;
}

/* 框式一体化输入区 */
.imc-composer-wrap {
  padding: 12px 20px 16px;
  background: #ffffff;
  border-top: 1px solid var(--ji-border);
}
.composer-box {
  border: 1px solid var(--ji-border-strong);
  border-radius: 8px;
  background: #ffffff;
  overflow: hidden;
  transition: border-color 0.15s ease;
}
.composer-box:focus-within {
  border-color: var(--ji-ink);
}
.cb-quote-strip {
  padding: 6px 12px;
  background: #FBF2EC;
  border-bottom: 1px solid rgba(201, 100, 66, 0.2);
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  color: #B85334;
}
.cb-quote-strip button {
  border: 0;
  background: transparent;
  color: #B85334;
  font-size: 15px;
  cursor: pointer;
}
.cb-toolbar {
  padding: 6px 10px;
  background: #FAF9F5;
  border-bottom: 1px solid rgba(20, 20, 19, 0.06);
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}
.cbt-btn {
  height: 28px;
  padding: 0 9px;
  border: 0;
  border-radius: 5px;
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 12.5px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
}
.cbt-btn:hover {
  background: #ECEAE3;
  color: var(--ji-ink);
}
.cbt-hint {
  margin-left: auto;
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}
.cb-editor-row {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  padding: 8px 10px 8px 12px;
}
.cb-editor-row textarea {
  flex: 1;
  border: 0;
  outline: none;
  resize: none;
  background: transparent;
  font-family: inherit;
  font-size: 14px;
  line-height: 1.6;
  color: var(--ji-ink);
}
.cb-send-btn {
  height: 36px;
  padding: 0 16px;
  border: 0;
  border-radius: 6px;
  background: var(--ji-ink);
  color: #FAF9F5;
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  cursor: pointer;
  flex-shrink: 0;
}
.cb-send-btn:hover:not(:disabled) {
  background: var(--ji-accent);
}
.cb-send-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.im-welcome-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px;
  background: #FCFBF9;
}
.iwe-card {
  max-width: 440px;
  text-align: center;
}
.iwe-eyebrow {
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--ji-accent);
}
.iwe-card h2 {
  margin: 8px 0 10px;
  font-family: var(--ji-font-serif);
  font-size: 26px;
  font-weight: 600;
  color: var(--ji-ink);
}
.iwe-card p {
  margin: 0 0 20px;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--ji-text-secondary);
}
.iwe-btns {
  display: inline-flex;
  gap: 10px;
  flex-wrap: wrap;
}
.iwe-btn {
  height: 38px;
  padding: 0 16px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  color: var(--ji-ink);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.iwe-btn.primary {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}
.iwe-btn.primary:hover {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
}

/* ================= 右栏：对方名片 & 会话共享资料夹 ================= */
.im-inspector {
  background: #FAF9F5;
  border-left: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.imi-profile {
  padding: 22px 18px 18px;
  border-bottom: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 4px;
}
.imi-profile strong {
  margin-top: 6px;
  font-size: 15.5px;
  color: var(--ji-ink);
}
.imi-profile small {
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.imi-prof-btns {
  margin-top: 10px;
  width: 100%;
}
.imi-btn {
  width: 100%;
  height: 32px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  font-size: 12.5px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  cursor: pointer;
}
.imi-btn.primary {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
}
.imi-btn.danger-ghost {
  color: #B91C1C;
  border-color: rgba(185, 28, 28, 0.2);
}
.imi-btn.danger-ghost:hover {
  background: #FEF2F2;
}
.imi-pending-note {
  display: block;
  font-size: 12px;
  color: var(--ji-text-tertiary);
}

.imi-vault {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.imiv-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  border-bottom: 1px solid var(--ji-border);
}
.imiv-tabs button {
  position: relative;
  padding: 10px 6px;
  border: 0;
  background: transparent;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
.imiv-tabs button.active {
  color: var(--ji-ink);
  font-weight: 600;
}
.imiv-tabs button.active::after {
  content: '';
  position: absolute;
  left: 14px;
  right: 14px;
  bottom: -1px;
  height: 2px;
  background: var(--ji-ink);
}
.imiv-list,
.imiv-imgs {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.imiv-empty {
  padding: 24px 10px;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--ji-text-tertiary);
  text-align: center;
}
.vault-card-item {
  width: 100%;
  padding: 10px;
  border-radius: 6px;
  border: 1px solid var(--ji-border);
  background: #ffffff;
  display: flex;
  align-items: flex-start;
  gap: 8px;
  text-align: left;
  cursor: pointer;
}
.vault-card-item:hover {
  border-color: var(--ji-accent);
}
.vci-badge {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  font-weight: 700;
  padding: 2px 6px;
  border-radius: 4px;
  background: #FBF2EC;
  color: #B85334;
  flex-shrink: 0;
}
.vci-meta {
  min-width: 0;
  flex: 1;
}
.vci-meta strong {
  display: block;
  font-size: 12.5px;
  color: var(--ji-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.vci-meta small {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}
.vault-img-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.vault-img-grid img {
  width: 100%;
  height: 88px;
  object-fit: cover;
  border-radius: 6px;
  border: 1px solid var(--ji-border);
  cursor: zoom-in;
}

/* 弹窗样式 */
.sd-tabs {
  display: flex;
  gap: 8px;
  margin-bottom: 14px;
}
.sd-tabs button {
  border: 1px solid var(--ji-border);
  background: #FAF9F5;
  padding: 6px 14px;
  border-radius: 6px;
  font-size: 13px;
  font-weight: 500;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
.sd-tabs button.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #FAF9F5;
  font-weight: 600;
}
.sd-job-pane {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.sd-job-search {
  display: flex;
  gap: 8px;
}
.sd-offer-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.sd-two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
.sd-iv-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 330px;
  overflow-y: auto;
}
.sd-iv-row {
  text-align: left;
  padding: 12px 14px;
  border-radius: 6px;
  border: 1px solid var(--ji-border);
  background: #FAF9F5;
  cursor: pointer;
}
.sd-iv-row:hover {
  border-color: var(--ji-accent);
  background: #ffffff;
}
.sdir-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 4px;
}
.sdir-head strong {
  font-size: 14px;
  color: var(--ji-ink);
}
.sdir-sal {
  font-family: var(--ji-font-mono);
  font-size: 13px;
  font-weight: 700;
  color: var(--ji-accent);
  white-space: nowrap;
}
.sdir-round {
  font-size: 12px;
  color: var(--ji-text-secondary);
  white-space: nowrap;
}
.sd-iv-row small {
  display: block;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}

@media (max-width: 1120px) {
  .im-frame {
    grid-template-columns: 296px minmax(0, 1fr);
  }
  .im-inspector {
    display: none;
  }
}
@media (max-width: 820px) {
  .im-stage-wrap {
    padding: 8px;
  }
  .im-frame,
  .im-frame.no-inspector {
    grid-template-columns: 1fr;
  }
  .im-rail {
    max-height: 230px;
    border-right: 0;
    border-bottom: 1px solid var(--ji-border);
  }
  .cbt-hint {
    display: none;
  }
}
</style>
