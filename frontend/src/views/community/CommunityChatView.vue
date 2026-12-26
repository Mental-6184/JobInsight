<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Picture, Plus, Document, Promotion, Search, CopyDocument, ChatLineRound } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import {
  listConversationsApi,
  listMessagesApi,
  searchCommunityUsersApi,
  sendFriendRequestApi,
  sendMessageApi,
  uploadCommunityImageApi
} from '@/api/community'
import { useAuthStore } from '@/stores/auth'
import { loadInterviewPosts } from '@/utils/interviewStore'
import type { ChatConversationItem, ChatMessageItem, CommunityAuthor } from '@/types/api'
import CommunitySubNav from '@/components/CommunitySubNav.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import EmojiPickerPopover from '@/components/EmojiPickerPopover.vue'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const conversations = ref<ChatConversationItem[]>([])
const convSearch = ref('')
const activePeer = ref<CommunityAuthor | null>(null)
const messages = ref<ChatMessageItem[]>([])
const draft = ref('')
const sending = ref(false)
const uploading = ref(false)
const msgBoxRef = ref<HTMLElement | null>(null)
const imgInputRef = ref<HTMLInputElement | null>(null)
const previewOpen = ref(false)
const previewImgUrl = ref('')
const quotingMsg = ref<ChatMessageItem | null>(null)
function openPreview(url: string) {
  previewImgUrl.value = url
  previewOpen.value = true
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
function shouldShowDateDivider(idx: number): boolean {
  if (idx === 0) return true
  return getDateKey(messages.value[idx].createdAt) !== getDateKey(messages.value[idx - 1].createdAt)
}
function isGroupedWithPrev(idx: number): boolean {
  if (idx === 0 || shouldShowDateDivider(idx)) return false
  return messages.value[idx].senderId === messages.value[idx - 1].senderId
}
const lastMyMsgId = computed(() => {
  const uid = authStore.user?.userId
  for (let i = messages.value.length - 1; i >= 0; i--) {
    if (messages.value[i].senderId === uid) return messages.value[i].id
  }
  return -1
})
async function copyMsgText(m: ChatMessageItem) {
  try {
    await navigator.clipboard.writeText(m.content || '')
    ElMessage.success('已复制消息')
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
    ElMessage.success('已粘贴并发送图片')
  } finally {
    uploading.value = false
  }
}

// 转发卡片弹窗
const shareDlgOpen = ref(false)
const shareTab = ref<'offer' | 'interview'>('offer')
const offerForm = ref({ company: '', role: '', city: '', package: '', bonus: '' })
const interviews = ref(loadInterviewPosts().filter((p) => (p.status || 'PUBLISHED') === 'PUBLISHED'))

let pollTimer: number | undefined

const filteredConvs = computed(() => {
  const q = convSearch.value.trim().toLowerCase()
  if (!q) return conversations.value
  return conversations.value.filter((c) =>
    `${c.peer.nickname} ${c.peer.username}`.toLowerCase().includes(q)
  )
})

function scrollToBottom() {
  nextTick(() => {
    if (msgBoxRef.value) {
      msgBoxRef.value.scrollTop = msgBoxRef.value.scrollHeight
    }
  })
}

function fmtTime(iso?: string | null): string {
  if (!iso) return ''
  return iso.slice(11, 16) || iso.slice(5, 16)
}

async function fetchConversations() {
  const list = await listConversationsApi()
  conversations.value = list || []
}

async function openPeer(peer: CommunityAuthor) {
  activePeer.value = peer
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

async function sendText() {
  if (!activePeer.value) return
  const rawText = draft.value.trim()
  if (!rawText) return
  const text = quotingMsg.value
    ? `> 引用「${quotingMsg.value.content.slice(0, 36)}」\n${rawText}`
    : rawText
  sending.value = true
  try {
    const msg = await sendMessageApi({
      receiverId: activePeer.value.userId,
      msgType: 'TEXT',
      content: text
    })
    messages.value = [...messages.value, msg]
    draft.value = ''
    quotingMsg.value = null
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

async function sendOfferCard() {
  if (!activePeer.value) return
  if (!offerForm.value.company.trim() || !offerForm.value.role.trim()) {
    ElMessage.warning('请填写公司和岗位')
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

async function quickAddFriend() {
  if (!activePeer.value) return
  const res = await sendFriendRequestApi(activePeer.value.userId, '你好，想加你为好友交流校招～')
  ElMessage.success(res.message)
  window.dispatchEvent(new Event('ji-community-unread-refresh'))
}

onMounted(async () => {
  await fetchConversations()
  const targetId = Number(route.query.peerId || 0)
  if (targetId) {
    const existing = conversations.value.find((c) => c.peer.userId === targetId)
    if (existing) {
      openPeer(existing.peer)
    } else {
      const users = await searchCommunityUsersApi('')
      const found = users.find((u) => u.userId === targetId)
      if (found) openPeer(found)
    }
  } else if (conversations.value.length) {
    openPeer(conversations.value[0].peer)
  }
  pollTimer = window.setInterval(pollNewMessages, 3000)
})

onUnmounted(() => {
  if (pollTimer) window.clearInterval(pollTimer)
})
</script>

<template>
  <div class="chat-shell-root">
    <CommunitySubNav />
    <div class="chat-immersive">
    <!-- 左侧沉浸会话栏（无外框，以页面为底） -->
    <aside class="chat-aside">
      <div class="ca-search">
        <el-input v-model="convSearch" placeholder="搜索联系人..." size="small" clearable>
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <button type="button" class="ca-add-btn" title="添加好友" @click="router.push('/community/friends')">
          <el-icon><Plus /></el-icon>
        </button>
      </div>

      <div class="ca-list">
        <div v-if="!filteredConvs.length" class="ca-empty">
          还没有会话记录，去<button type="button" @click="router.push('/community/friends')">通讯录</button>找人聊聊吧。
        </div>
        <button
          v-for="c in filteredConvs"
          :key="c.peer.userId"
          type="button"
          class="ca-row"
          :class="{ active: activePeer?.userId === c.peer.userId }"
          @click="openPeer(c.peer)"
        >
          <div class="car-av">
            <UserAvatar :avatar="c.peer.avatar" :name="c.peer.nickname" :size="38" />
            <i v-if="c.unreadCount > 0" class="car-badge">{{ c.unreadCount > 99 ? '99+' : c.unreadCount }}</i>
          </div>
          <div class="car-meta">
            <div class="car-top">
              <strong>{{ c.peer.nickname }}</strong>
              <small>{{ fmtTime(c.lastTime) }}</small>
            </div>
            <p>{{ c.lastMessage }}</p>
          </div>
        </button>
      </div>
    </aside>

    <!-- 右侧全屏沉浸聊天画布 -->
    <main class="chat-main">
      <template v-if="activePeer">
        <header class="cm-head">
          <div class="cmh-left">
            <UserAvatar :avatar="activePeer.avatar" :name="activePeer.nickname" :size="34" />
            <div>
              <strong>{{ activePeer.nickname }}</strong>
              <small>@{{ activePeer.username }}</small>
            </div>
          </div>
          <div class="cmh-right">
            <button
              v-if="activePeer.friendStatus !== 'ACCEPTED'"
              type="button"
              class="cmh-btn"
              @click="quickAddFriend"
            >
              <el-icon><Plus /></el-icon> 加好友
            </button>
          </div>
        </header>

        <div ref="msgBoxRef" class="cm-messages">
          <div v-if="!messages.length" class="cm-empty-msg">
            打个招呼吧，支持发送表情、图片、Offer 卡片和面经转发 👋
          </div>

          <template v-for="(m, idx) in messages" :key="m.id">
            <div v-if="shouldShowDateDivider(idx)" class="msg-date-divider">
              <span>{{ formatDateDivider(m.createdAt) }}</span>
            </div>

            <div
              class="msg-row"
              :class="{
                mine: m.senderId === authStore.user?.userId,
                grouped: isGroupedWithPrev(idx)
              }"
            >
              <div v-if="m.senderId !== authStore.user?.userId" class="msg-av-slot">
                <UserAvatar
                  v-if="!isGroupedWithPrev(idx)"
                  :avatar="activePeer.avatar"
                  :name="activePeer.nickname"
                  :size="32"
                />
              </div>
              <div class="msg-col">
                <div class="msg-bubble-wrap">
                  <img
                    v-if="m.msgType === 'IMAGE' && m.payload?.url"
                    :src="m.payload.url"
                    alt="聊天图片"
                    class="msg-img"
                    @click="openPreview(m.payload.url)"
                  />
                  <div v-else-if="m.msgType === 'OFFER' && m.payload" class="msg-card offer">
                    <span class="mc-tag">OFFER 卡片</span>
                    <strong>{{ m.payload.company }} · {{ m.payload.role }}</strong>
                    <small>{{ m.payload.city || '全国' }} · {{ m.payload.package || '面议' }}</small>
                  </div>
                  <div v-else-if="m.msgType === 'INTERVIEW' && m.payload" class="msg-card iv">
                    <span class="mc-tag iv">面经 · {{ m.payload.round }}</span>
                    <strong>{{ m.payload.companyName }} · {{ m.payload.role }}</strong>
                    <p>{{ m.payload.excerpt }}</p>
                  </div>
                  <div v-else class="msg-bubble">{{ m.content }}</div>

                  <div class="msg-hover-acts">
                    <button v-if="m.msgType === 'TEXT'" type="button" title="复制" @click="copyMsgText(m)">
                      <el-icon><CopyDocument /></el-icon>
                    </button>
                    <button type="button" title="引用回复" @click="quotingMsg = m">
                      <el-icon><ChatLineRound /></el-icon>
                    </button>
                  </div>
                </div>
                <span v-if="m.id === lastMyMsgId || !isGroupedWithPrev(idx)" class="msg-time">
                  {{ fmtTime(m.createdAt) }}
                  <template v-if="m.id === lastMyMsgId"> · {{ m.isRead === 1 ? '已读' : '已送达' }}</template>
                </span>
              </div>
              <div v-if="m.senderId === authStore.user?.userId" class="msg-av-slot">
                <UserAvatar
                  v-if="!isGroupedWithPrev(idx)"
                  :avatar="authStore.user?.avatar"
                  :name="authStore.user?.nickname || authStore.user?.username || '我'"
                  :size="32"
                />
              </div>
            </div>
          </template>
        </div>

        <footer class="cm-input-area">
          <div v-if="quotingMsg" class="cia-quote-bar">
            <span>引用：{{ quotingMsg.content.slice(0, 60) }}</span>
            <button type="button" @click="quotingMsg = null">×</button>
          </div>
          <div class="cia-composer-inner">
            <div class="cia-tools">
              <EmojiPickerPopover @select="(em) => (draft += em)" />
              <button type="button" class="cia-btn" :disabled="uploading" title="发送图片" @click="imgInputRef?.click()">
                <el-icon><Picture /></el-icon>
              </button>
              <button type="button" class="cia-btn" title="转发 Offer / 面经卡片" @click="shareDlgOpen = true">
                <el-icon><Document /></el-icon>
              </button>
              <span class="cia-hint">Enter 发送 · Shift+Enter 换行 · Ctrl+V 粘贴截图</span>
            </div>
            <div class="cia-row">
              <textarea
                v-model="draft"
                rows="2"
                maxlength="1000"
                placeholder="给对方发一条消息…"
                @keydown="onKeyDown"
                @paste="onChatPaste"
              />
              <button type="button" class="cia-send" :disabled="sending || !draft.trim()" @click="sendText">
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

      <div v-else class="cm-placeholder">
        <strong>选择一位好友开始聊天</strong>
        <small>支持文字、表情、截图粘贴、Offer 卡片与面经转发</small>
      </div>
    </main>
    </div>

    <!-- 转发卡片弹窗 -->
    <el-dialog v-model="shareDlgOpen" title="发送 Offer / 面经卡片" width="520px" align-center>
      <div class="sd-tabs">
        <button type="button" :class="{ active: shareTab === 'offer' }" @click="shareTab = 'offer'">Offer 卡片</button>
        <button type="button" :class="{ active: shareTab === 'interview' }" @click="shareTab = 'interview'">转发面经</button>
      </div>
      <div v-if="shareTab === 'offer'" class="sd-offer-form">
        <el-input v-model="offerForm.company" placeholder="企业名称 *" />
        <el-input v-model="offerForm.role" placeholder="岗位名称 *" />
        <el-input v-model="offerForm.city" placeholder="城市" />
        <el-input v-model="offerForm.package" placeholder="薪资包（如 20k × 15薪）" />
        <el-button type="primary" @click="sendOfferCard">发送 Offer 卡片</el-button>
      </div>
      <div v-else class="sd-iv-list">
        <button
          v-for="iv in interviews"
          :key="iv.id"
          type="button"
          class="sd-iv-row"
          @click="sendInterviewCard(iv)"
        >
          <strong>{{ iv.companyName }} · {{ iv.role }}（{{ iv.round }}）</strong>
          <small>{{ iv.questions.slice(0, 80) }}</small>
        </button>
      </div>
    </el-dialog>

    <el-dialog v-model="previewOpen" width="auto" align-center destroy-on-close>
      <img v-if="previewImgUrl" :src="previewImgUrl" alt="大图预览" style="max-width: 82vw; max-height: 82vh; border-radius: 10px; display: block" />
    </el-dialog>
  </div>
</template>

<style scoped>
.chat-shell-root {
  height: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.chat-immersive {
  flex: 1;
  min-height: 0;
  width: 100%;
  display: grid;
  grid-template-columns: 300px minmax(0, 1fr);
  background: #faf9f5;
  overflow: hidden;
}

.chat-aside {
  border-right: 1px solid rgba(20, 20, 19, 0.08);
  background: #f4f2ec;
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.ca-search {
  padding: 12px 12px 10px;
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
.ca-add-btn {
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: #141413;
  color: #faf9f5;
  cursor: pointer;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.ca-add-btn:hover {
  background: #c96442;
}
.ca-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 0 8px 16px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.ca-empty { padding: 28px 12px; font-size: 12.5px; color: #87867f; text-align: center; line-height: 1.6; }
.ca-empty button { border: 0; background: transparent; color: #c96442; font-weight: 600; cursor: pointer; }
.ca-row {
  width: 100%; padding: 10px 10px; border: 0; border-radius: 9px; background: transparent;
  display: flex; align-items: center; gap: 10px; text-align: left; cursor: pointer;
  transition: background-color 0.14s ease;
}
.ca-row:hover { background: rgba(20, 20, 19, 0.045); }
.ca-row.active { background: #ffffff; }
.car-av { position: relative; flex-shrink: 0; }
.car-badge {
  position: absolute; top: -4px; right: -4px; min-width: 16px; height: 16px; padding: 0 4px;
  border-radius: 999px; background: #c96442; color: #fff; font-size: 10px; font-weight: 700;
  font-style: normal; display: inline-flex; align-items: center; justify-content: center;
}
.car-meta { flex: 1; min-width: 0; }
.car-top { display: flex; justify-content: space-between; align-items: baseline; gap: 6px; }
.car-top strong { font-size: 13px; color: #141413; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.car-top small { font-size: 10.5px; color: #9b9991; flex-shrink: 0; }
.car-meta p { margin: 3px 0 0; font-size: 11.5px; color: #7c7b74; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.chat-main {
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: #faf9f5;
}
.cm-head {
  height: 54px;
  padding: 0 28px;
  border-bottom: 1px solid rgba(20, 20, 19, 0.07);
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-shrink: 0;
  background: rgba(250, 249, 245, 0.92);
}
.cmh-left { display: flex; align-items: center; gap: 10px; }
.cmh-left strong { display: block; font-size: 14px; color: #141413; }
.cmh-left small { font-size: 11px; color: #87867f; }
.cmh-btn {
  display: inline-flex; align-items: center; gap: 4px; height: 28px; padding: 0 10px;
  border-radius: 7px; border: 1px solid rgba(20,20,19,0.12); background: transparent; font-size: 12px; cursor: pointer;
}
.cmh-btn:hover { background: #efede6; }

.cm-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 20px 32px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
/* 纤细温润滚动条，替代刺眼的原生宽灰条 */
.cm-messages::-webkit-scrollbar,
.ca-list::-webkit-scrollbar {
  width: 6px;
}
.cm-messages::-webkit-scrollbar-thumb,
.ca-list::-webkit-scrollbar-thumb {
  background: rgba(20, 20, 19, 0.14);
  border-radius: 999px;
}
.cm-messages::-webkit-scrollbar-thumb:hover,
.ca-list::-webkit-scrollbar-thumb:hover {
  background: rgba(20, 20, 19, 0.28);
}
.cm-messages::-webkit-scrollbar-track,
.ca-list::-webkit-scrollbar-track {
  background: transparent;
}
.cm-empty-msg { margin: auto; font-size: 13px; color: #87867f; text-align: center; }
.msg-date-divider {
  display: flex; align-items: center; justify-content: center; margin: 6px 0;
}
.msg-date-divider span {
  font-size: 11px; color: #8c8a82;
}
.msg-row { display: flex; align-items: flex-start; gap: 10px; }
.msg-row.grouped { margin-top: -8px; }
.msg-row.mine { justify-content: flex-end; }
.msg-av-slot { width: 32px; flex-shrink: 0; }
.msg-col { display: flex; flex-direction: column; gap: 3px; max-width: 68%; align-items: flex-start; }
.msg-row.mine .msg-col { align-items: flex-end; }
.msg-bubble-wrap { display: flex; align-items: center; gap: 6px; }
/* 自己的消息把操作图标放在左侧（靠近画布中央），对方消息放在右侧（紧贴头像对齐！） */
.msg-row.mine .msg-bubble-wrap { flex-direction: row-reverse; }
.msg-hover-acts {
  display: inline-flex; gap: 3px; opacity: 0; pointer-events: none; transition: opacity 0.14s ease;
}
.msg-row:hover .msg-hover-acts { opacity: 1; pointer-events: auto; }
.msg-hover-acts button {
  width: 24px; height: 24px; padding: 0; border: 0; border-radius: 6px;
  background: rgba(20, 20, 19, 0.06); color: #5e5d59; font-size: 12px; cursor: pointer;
  display: inline-flex; align-items: center; justify-content: center;
}
.msg-hover-acts button:hover { background: #141413; color: #faf9f5; }
.msg-bubble {
  padding: 9px 14px; border-radius: 14px 14px 14px 4px;
  background: #ffffff; border: 1px solid rgba(20, 20, 19, 0.06);
  color: #141413; font-size: 13.5px; line-height: 1.6;
  white-space: pre-wrap; word-break: break-word;
}
.msg-row.mine .msg-bubble {
  border-radius: 14px 14px 4px 14px;
  border-color: #141413;
  background: #141413; color: #faf9f5;
}
.msg-img { max-width: 260px; max-height: 240px; border-radius: 12px; cursor: zoom-in; border: 1px solid rgba(20,20,19,0.08); background: #fff; }
.msg-card {
  padding: 12px 15px; border-radius: 12px; background: #1d1c1a; color: #faf9f5;
  display: flex; flex-direction: column; gap: 4px; min-width: 220px;
}
.msg-card.iv { background: #ffffff; color: #141413; border: 1px solid rgba(20,20,19,0.09); border-left: 3px solid #3730a3; }
.mc-tag { align-self: flex-start; font-size: 10px; font-weight: 700; padding: 1px 6px; border-radius: 4px; background: #c96442; color: #fff; }
.mc-tag.iv { background: #eef2ff; color: #3730a3; }
.msg-card strong { font-size: 13px; }
.msg-card small { font-size: 12px; color: #f4b084; }
.msg-card p { margin: 2px 0 0; font-size: 12px; color: #5e5d59; line-height: 1.5; }
.msg-time { font-size: 10.5px; color: #a8a7a1; }

.cm-input-area {
  border-top: 1px solid rgba(20, 20, 19, 0.08);
  padding: 10px 28px 14px;
  background: #faf9f5;
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex-shrink: 0;
}
.cia-quote-bar {
  display: flex; align-items: center; justify-content: space-between; gap: 8px;
  padding: 5px 10px; border-radius: 8px; background: #fdf3ed; border-left: 3px solid #c96442;
  font-size: 11.5px; color: #7c4734;
}
.cia-quote-bar button { border: 0; background: transparent; color: #b85334; font-size: 14px; cursor: pointer; }
.cia-composer-inner {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.cia-tools { display: flex; align-items: center; gap: 6px; }
.cia-hint { margin-left: auto; font-size: 11px; color: #9b9991; }
.cia-btn {
  width: 30px; height: 30px; padding: 0; border: 0; border-radius: 7px; background: transparent;
  color: #5e5d59; font-size: 16px; cursor: pointer; display: inline-flex; align-items: center; justify-content: center;
}
.cia-btn:hover { background: rgba(20, 20, 19, 0.06); color: #141413; }
.cia-row { display: flex; align-items: flex-end; gap: 12px; }
.cia-row textarea {
  flex: 1; resize: none; border: 1px solid rgba(20, 20, 19, 0.1); border-radius: 10px;
  padding: 9px 12px; font-family: inherit; font-size: 13.5px; outline: none; background: #ffffff;
  transition: border-color 0.15s ease;
}
.cia-row textarea:focus {
  border-color: rgba(20, 20, 19, 0.28);
}
.cia-send {
  height: 40px; padding: 0 18px; border: 0; border-radius: 10px; background: #141413; color: #faf9f5;
  font-size: 13px; font-weight: 600; display: inline-flex; align-items: center; gap: 5px; cursor: pointer;
}
.cia-send:hover:not(:disabled) { background: #c96442; }
.cia-send:disabled { opacity: 0.45; cursor: not-allowed; }

.cm-placeholder { margin: auto; display: flex; flex-direction: column; align-items: center; gap: 6px; color: #87867f; }
.cm-placeholder strong { font-size: 15px; color: #141413; }

.sd-tabs { display: flex; gap: 6px; margin-bottom: 12px; }
.sd-tabs button { border: 0; background: #f2f0ea; padding: 5px 12px; border-radius: 7px; font-size: 12.5px; cursor: pointer; }
.sd-tabs button.active { background: #141413; color: #faf9f5; font-weight: 600; }
.sd-offer-form { display: flex; flex-direction: column; gap: 10px; }
.sd-iv-list { display: flex; flex-direction: column; gap: 8px; max-height: 300px; overflow-y: auto; }
.sd-iv-row {
  text-align: left; padding: 10px 12px; border-radius: 9px; border: 1px solid rgba(20,20,19,0.1);
  background: #faf9f5; cursor: pointer;
}
.sd-iv-row:hover { border-color: #c96442; }
.sd-iv-row strong { display: block; font-size: 13px; color: #141413; margin-bottom: 3px; }
.sd-iv-row small { font-size: 12px; color: #5e5d59; }

@media (max-width: 820px) {
  .chat-immersive { grid-template-columns: 1fr; }
  .chat-aside { max-height: 240px; border-right: 0; border-bottom: 1px solid rgba(20,20,19,0.08); }
  .cm-messages { min-height: 360px; }
}
</style>
