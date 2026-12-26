<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Search, Delete, ChatDotRound } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listFriendsApi,
  removeFriendApi,
  respondFriendRequestApi,
  searchCommunityUsersApi,
  sendFriendRequestApi
} from '@/api/community'
import type { CommunityAuthor, FriendRelationItem } from '@/types/api'
import CommunitySubNav from '@/components/CommunitySubNav.vue'
import UserAvatar from '@/components/UserAvatar.vue'

const router = useRouter()

const keyword = ref('')
const searchResults = ref<CommunityAuthor[]>([])
const friends = ref<FriendRelationItem[]>([])
const incoming = ref<FriendRelationItem[]>([])
const outgoing = ref<FriendRelationItem[]>([])
const loading = ref(false)

async function loadAll() {
  loading.value = true
  try {
    const [fRes, uRes] = await Promise.all([
      listFriendsApi(),
      searchCommunityUsersApi(keyword.value.trim())
    ])
    friends.value = fRes.friends || []
    incoming.value = fRes.incoming || []
    outgoing.value = fRes.outgoing || []
    searchResults.value = uRes || []
  } finally {
    loading.value = false
  }
}

async function doSearch() {
  searchResults.value = await searchCommunityUsersApi(keyword.value.trim())
}

async function addFriend(user: CommunityAuthor) {
  const { value } = await ElMessageBox.prompt(
    `向「${user.nickname}（@${user.username}）」发送好友申请`,
    '添加好友',
    {
      confirmButtonText: '发送申请',
      cancelButtonText: '取消',
      inputPlaceholder: '打个招呼（可选），例如：同届求职交流～'
    }
  ).catch(() => ({ value: null as unknown as string }))
  if (value === null) return
  const res = await sendFriendRequestApi(user.userId, value || '')
  ElMessage.success(res.message)
  await loadAll()
  window.dispatchEvent(new Event('ji-community-unread-refresh'))
}

async function respond(rel: FriendRelationItem, accept: boolean) {
  await respondFriendRequestApi(rel.relationId, accept)
  ElMessage.success(accept ? `已同意与「${rel.user.nickname}」成为好友` : '已拒绝申请')
  await loadAll()
  window.dispatchEvent(new Event('ji-community-unread-refresh'))
}

async function remove(rel: FriendRelationItem) {
  await ElMessageBox.confirm(`确认删除好友「${rel.user.nickname}」？`, '删除好友', { type: 'warning' })
  await removeFriendApi(rel.user.userId)
  ElMessage.success('已移除好友')
  await loadAll()
}

function goChat(userId: number) {
  router.push({ path: '/community/chat', query: { peerId: String(userId) } })
}

onMounted(loadAll)
</script>

<template>
  <div class="fr-shell">
    <CommunitySubNav />
    <div class="fr-scroll">
      <div class="ji-container fr-page">

    <header class="fr-head">
      <div>
        <span class="eyebrow">FRIENDS &amp; NETWORK</span>
        <h1>好友通讯录</h1>
        <p>搜索平台用户发起好友申请，通过后即可在「好友私聊」里一对一互发文字、图片、表情与 Offer 卡片。</p>
      </div>
    </header>

    <div class="fr-grid">
      <!-- 左侧：好友列表 & 申请 -->
      <div class="fr-col">
        <section v-if="incoming.length" class="fr-panel highlight">
          <h3>新的好友申请（{{ incoming.length }}）</h3>
          <div class="fr-list">
            <div v-for="r in incoming" :key="r.relationId" class="fr-row">
              <UserAvatar :avatar="r.user.avatar" :name="r.user.nickname" :size="38" />
              <div class="fr-meta">
                <strong>{{ r.user.nickname }}</strong>
                <small>@{{ r.user.username }}<template v-if="r.note"> · “{{ r.note }}”</template></small>
              </div>
              <div class="fr-btns">
                <button type="button" class="fb-ok" @click="respond(r, true)">同意</button>
                <button type="button" class="fb-no" @click="respond(r, false)">拒绝</button>
              </div>
            </div>
          </div>
        </section>

        <section class="fr-panel">
          <h3>我的好友（{{ friends.length }}）</h3>
          <div v-if="!friends.length" class="fr-empty">暂无好友，快在右侧搜一搜并添加同学吧。</div>
          <div v-else class="fr-list">
            <div v-for="r in friends" :key="r.relationId" class="fr-row">
              <UserAvatar :avatar="r.user.avatar" :name="r.user.nickname" :size="38" />
              <div class="fr-meta">
                <strong>{{ r.user.nickname }}</strong>
                <small>@{{ r.user.username }}</small>
              </div>
              <div class="fr-btns">
                <button type="button" class="fb-ok" @click="goChat(r.user.userId)">
                  <el-icon><ChatDotRound /></el-icon> 发私信
                </button>
                <button type="button" class="fb-del" title="删除好友" @click="remove(r)">
                  <el-icon><Delete /></el-icon>
                </button>
              </div>
            </div>
          </div>
        </section>

        <section v-if="outgoing.length" class="fr-panel">
          <h3>我发出的申请（{{ outgoing.length }}）</h3>
          <div class="fr-list">
            <div v-for="r in outgoing" :key="r.relationId" class="fr-row">
              <UserAvatar :avatar="r.user.avatar" :name="r.user.nickname" :size="34" />
              <div class="fr-meta">
                <strong>{{ r.user.nickname }}</strong>
                <small>@{{ r.user.username }} · 等待对方确认</small>
              </div>
              <span class="fr-pending-txt">待通过</span>
            </div>
          </div>
        </section>
      </div>

      <!-- 右侧：发现与搜索用户 -->
      <div class="fr-col">
        <section class="fr-panel">
          <div class="fr-search-head">
            <h3>发现同学 / 添加好友</h3>
            <div class="fr-search-bar">
              <el-input
                v-model="keyword"
                placeholder="输入用户名或昵称..."
                clearable
                @keyup.enter="doSearch"
                @clear="doSearch"
              >
                <template #prefix><el-icon><Search /></el-icon></template>
              </el-input>
              <button type="button" class="fb-ok" @click="doSearch">搜索</button>
            </div>
          </div>

          <div v-if="loading" class="fr-empty">正在加载用户列表…</div>
          <div v-else-if="!searchResults.length" class="fr-empty">没有找到匹配的用户</div>
          <div v-else class="fr-list">
            <div v-for="u in searchResults" :key="u.userId" class="fr-row">
              <UserAvatar :avatar="u.avatar" :name="u.nickname" :size="36" />
              <div class="fr-meta">
                <strong>{{ u.nickname }}</strong>
                <small>@{{ u.username }}</small>
              </div>
              <div class="fr-btns">
                <button
                  v-if="u.friendStatus === 'NONE'"
                  type="button"
                  class="fb-ok"
                  @click="addFriend(u)"
                >
                  <el-icon><Plus /></el-icon> 加好友
                </button>
                <button
                  v-else-if="u.friendStatus === 'ACCEPTED'"
                  type="button"
                  class="fb-no"
                  @click="goChat(u.userId)"
                >
                  私聊
                </button>
                <span v-else class="fr-pending-txt">
                  {{ u.friendStatus === 'PENDING_OUT' ? '已申请' : '待你通过' }}
                </span>
              </div>
            </div>
          </div>
        </section>
      </div>
    </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.fr-shell { height: 100%; display: flex; flex-direction: column; overflow: hidden; }
.fr-scroll { flex: 1; min-height: 0; overflow-y: auto; }
.fr-scroll::-webkit-scrollbar { width: 6px; }
.fr-scroll::-webkit-scrollbar-thumb { background: rgba(20, 20, 19, 0.14); border-radius: 999px; }
.fr-scroll::-webkit-scrollbar-track { background: transparent; }
.fr-page { padding: 22px 0 36px; }
.eyebrow { display: inline-block; font-size: 11px; font-weight: 700; letter-spacing: 0.12em; color: #c96442; margin-bottom: 6px; }
.fr-head { margin-bottom: 20px; }
.fr-head h1 { margin: 0 0 6px; font-size: 28px; color: #141413; letter-spacing: -0.025em; }
.fr-head p { margin: 0; font-size: 13.5px; color: #5e5d59; }

.fr-grid { display: grid; grid-template-columns: 1.05fr 0.95fr; gap: 18px; align-items: start; }
.fr-col { display: flex; flex-direction: column; gap: 14px; }
.fr-panel { background: #fff; border: 1px solid rgba(20,20,19,0.085); border-radius: 16px; padding: 18px; }
.fr-panel.highlight { border-color: rgba(201, 100, 66, 0.35); background: #fffcfa; }
.fr-panel h3 { margin: 0 0 12px; font-size: 15px; color: #141413; }

.fr-search-head { display: flex; flex-direction: column; gap: 10px; margin-bottom: 12px; }
.fr-search-bar { display: flex; gap: 8px; }

.fr-empty { padding: 26px 12px; text-align: center; font-size: 13px; color: #87867f; background: #faf9f5; border-radius: 10px; }
.fr-list { display: flex; flex-direction: column; gap: 8px; }
.fr-row {
  display: flex; align-items: center; gap: 10px; padding: 10px 12px;
  border-radius: 12px; background: #faf9f5; border: 1px solid rgba(20,20,19,0.05);
}
.fr-meta { flex: 1; min-width: 0; }
.fr-meta strong { display: block; font-size: 13.5px; color: #141413; }
.fr-meta small { font-size: 11.5px; color: #87867f; }
.fr-btns { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }
.fb-ok {
  height: 28px; padding: 0 11px; border: 0; border-radius: 7px; background: #141413; color: #faf9f5;
  font-size: 12px; font-weight: 600; display: inline-flex; align-items: center; gap: 4px; cursor: pointer; white-space: nowrap;
}
.fb-ok:hover { background: #c96442; }
.fb-no {
  height: 28px; padding: 0 11px; border: 1px solid rgba(20,20,19,0.14); border-radius: 7px; background: #fff;
  color: #3d3d3a; font-size: 12px; font-weight: 500; cursor: pointer; white-space: nowrap;
}
.fb-del {
  width: 28px; height: 28px; padding: 0; border: 0; border-radius: 7px; background: transparent;
  color: #9b9991; cursor: pointer; display: inline-flex; align-items: center; justify-content: center;
}
.fb-del:hover { background: #fef2f2; color: #b91c1c; }
.fr-pending-txt { font-size: 11.5px; color: #87867f; }

@media (max-width: 900px) { .fr-grid { grid-template-columns: 1fr; } }
</style>
