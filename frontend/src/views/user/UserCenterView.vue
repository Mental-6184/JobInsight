<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Location, Refresh, Check } from '@element-plus/icons-vue'
import { getProfileApi, updatePasswordApi, updatePreferenceApi, updateProfileApi } from '@/api/auth'
import {
  createSubscriptionApi,
  deleteApplicationApi,
  deleteSubscriptionApi,
  listApplicationsApi,
  listFavoritesApi,
  listNotificationsApi,
  listSubscriptionsApi,
  markAllNotificationsReadApi,
  matchSubscriptionNowApi,
  removeFavoriteApi,
  updateApplicationApi
} from '@/api/track'
import { useAuthStore } from '@/stores/auth'
import { AVATAR_GROUPS, AVATAR_PRESETS, getSavedAvatar, saveLocalAvatar, type AvatarPreset } from '@/utils/avatars'
import { detectIpGeo, type IpGeoInfo } from '@/utils/ipGeo'
import UserAvatar from '@/components/UserAvatar.vue'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import RollingNumber from '@/components/ui/RollingNumber.vue'
import MorphButton from '@/components/ui/MorphButton.vue'
import type { ApplicationVO, JobVO, NotificationItem, SubscriptionRule, UserProfileVO } from '@/types/api'
import { ElMessage, ElMessageBox } from 'element-plus'

const router = useRouter()
const authStore = useAuthStore()
const activeTab = ref('applications')
const csvExportState = ref<'idle' | 'success'>('idle')
const hubTabOptions = computed(() => [
  { label: '投递进度看板', value: 'applications', badge: applications.value.length || undefined },
  { label: '我的收藏夹', value: 'favorites', badge: favorites.value.length || undefined },
  { label: '订阅与消息', value: 'subscriptions', badge: unreadCount.value ? `${unreadCount.value} 未读` : undefined },
  { label: '简历画像、头像与偏好', value: 'profile' }
])

function copyAppBrief(app: ApplicationVO) {
  const text = `【${app.companyName || '校招企业'}】${app.jobTitle || '校招岗位'}（${app.city || '全国'}）`
  navigator.clipboard?.writeText(text)
  ElMessage.success('已复制岗位摘要')
}
const profile = ref<UserProfileVO | null>(null)
const favorites = ref<JobVO[]>([])
const applications = ref<ApplicationVO[]>([])
const subscriptions = ref<SubscriptionRule[]>([])
const notifications = ref<NotificationItem[]>([])

const selectedAvatar = ref<string>(authStore.user?.avatar || getSavedAvatar(authStore.user?.userId))
const activeAvatarGroup = ref<AvatarPreset['group']>('萌宠动物')
const ipInfo = ref<IpGeoInfo | null>(null)
const ipLoading = ref(false)

const profileForm = reactive({
  nickname: '',
  realName: '',
  email: '',
  phone: '',
  school: '',
  major: '',
  graduationYear: 2027,
  education: '本科',
  skillsText: ''
})

const prefForm = reactive({
  targetCities: '',
  targetCategories: '',
  expectedSalaryMin: 12000,
  expectedSalaryMax: 25000,
  recruitBatch: '27届秋招'
})

const pwdForm = reactive({ oldPassword: '', newPassword: '' })

const subForm = reactive<SubscriptionRule>({
  ruleName: '',
  targetCities: '',
  keywords: '',
  jobCategory: '',
  minSalary: undefined,
  enabled: 1
})

const kanbanColumns = [
  { key: 'TO_APPLY', label: '待投递' },
  { key: 'APPLIED', label: '已投递' },
  { key: 'WRITTEN_TEST', label: '笔试中' },
  { key: 'INTERVIEW', label: '面试中' },
  { key: 'OFFER', label: '已 Offer' }
]

const draggingAppId = ref<number | null>(null)
const dragOverCol = ref<string>('')
const noteModalOpen = ref(false)
const editingApp = ref<ApplicationVO | null>(null)
const editingNoteText = ref('')

function appsInColumn(colKey: string) {
  return applications.value.filter((a) => a.status === colKey)
}

function onDragStart(appId: number) {
  draggingAppId.value = appId
}

async function onDropColumn(targetStatus: string) {
  dragOverCol.value = ''
  const id = draggingAppId.value
  draggingAppId.value = null
  if (!id) return
  const app = applications.value.find((a) => a.id === id)
  if (!app || app.status === targetStatus) return
  await changeAppStatus(app, targetStatus)
}

function openNoteModal(app: ApplicationVO) {
  editingApp.value = app
  editingNoteText.value = app.notes || ''
  noteModalOpen.value = true
}

async function saveAppNote() {
  if (!editingApp.value) return
  await updateApplicationApi(editingApp.value.id, {
    status: editingApp.value.status,
    notes: editingNoteText.value
  })
  editingApp.value.notes = editingNoteText.value
  noteModalOpen.value = false
  ElMessage.success('面试复盘笔记已保存')
}

const popularSkills = ['Java', 'Spring Boot', 'MySQL', 'Python', 'Vue', 'React', 'TypeScript', 'C++', 'Go', '大模型/LLM', '数据分析', 'SQL', '产品经理', '测试开发', 'Linux']
const popularCities = ['北京', '上海', '深圳', '杭州', '广州', '成都', '南京', '武汉', '西安', '苏州']
const batchOptions = ['27届秋招', '26届秋招', '26届春招', '实习']

const unreadCount = computed(() => notifications.value.filter((n) => !n.isRead).length)
const interviewingCount = computed(
  () => applications.value.filter((a) => ['WRITTEN_TEST', 'INTERVIEW'].includes(a.status)).length
)
const offerCount = computed(() => applications.value.filter((a) => a.status === 'OFFER').length)

const userInitial = computed(() => (profile.value?.nickname || profile.value?.username || 'J').slice(0, 1).toUpperCase())

const groupAvatars = computed(() => AVATAR_PRESETS.filter((p) => p.group === activeAvatarGroup.value))

const currentSkillList = computed(() =>
  profileForm.skillsText.split(/[,，\s]+/).map((s) => s.trim()).filter(Boolean)
)

const currentCityList = computed(() =>
  prefForm.targetCities.split(/[,，\s]+/).map((s) => s.trim()).filter(Boolean)
)

// 画像完整度计算（实时引导用户补充，增强 AI 匹配精准度）
const completenessItems = computed(() => [
  { label: '昵称与头像', ok: Boolean(profileForm.nickname.trim()) },
  { label: '毕业院校', ok: Boolean(profileForm.school.trim()) },
  { label: '所学专业', ok: Boolean(profileForm.major.trim()) },
  { label: '核心技能标签', ok: currentSkillList.value.length > 0 },
  { label: '意向城市', ok: currentCityList.value.length > 0 },
  { label: '联系方式', ok: Boolean(profileForm.email.trim() || profileForm.phone.trim()) }
])

const completenessPct = computed(() => {
  const list = completenessItems.value
  const done = list.filter((i) => i.ok).length
  return Math.round((done / list.length) * 100)
})

function toggleSkillChip(skill: string) {
  const list = [...currentSkillList.value]
  const idx = list.findIndex((s) => s.toLowerCase() === skill.toLowerCase())
  if (idx >= 0) {
    list.splice(idx, 1)
  } else {
    list.push(skill)
  }
  profileForm.skillsText = list.join(', ')
}

function toggleCityChip(city: string) {
  const list = [...currentCityList.value]
  const idx = list.indexOf(city)
  if (idx >= 0) {
    list.splice(idx, 1)
  } else {
    list.push(city)
  }
  prefForm.targetCities = list.join(',')
}

async function selectAvatarPreset(presetId: string) {
  selectedAvatar.value = presetId
  authStore.setAvatar(presetId)
  saveLocalAvatar(authStore.user?.userId, presetId)
  // 同步尝试写入后端（后端重启后跨设备持久化）
  try {
    await updateProfileApi({
      ...profileForm,
      avatar: presetId,
      skills: currentSkillList.value
    })
    ElMessage.success('头像风格已更新')
  } catch {
    ElMessage.success('头像预览已切换并保存在本地')
  }
}

async function runIpCheck(force = false) {
  ipLoading.value = true
  try {
    ipInfo.value = await detectIpGeo(force)
  } finally {
    ipLoading.value = false
  }
}

async function loadAll() {
  const [p, fav, apps, subs, notifs] = await Promise.all([
    getProfileApi(),
    listFavoritesApi(1, 50),
    listApplicationsApi(),
    listSubscriptionsApi(),
    listNotificationsApi()
  ])
  profile.value = p
  const chosenAvatar = p.avatar || authStore.user?.avatar || getSavedAvatar(p.userId)
  selectedAvatar.value = chosenAvatar
  authStore.setAvatar(chosenAvatar)

  Object.assign(profileForm, {
    nickname: p.nickname || '',
    realName: p.realName || '',
    email: p.email || '',
    phone: p.phone || '',
    school: p.school || '',
    major: p.major || '',
    graduationYear: p.graduationYear || 2027,
    education: p.education || '本科',
    skillsText: (p.skills || []).join(', ')
  })
  Object.assign(prefForm, {
    targetCities: p.targetCities || '',
    targetCategories: p.targetCategories || '',
    expectedSalaryMin: p.expectedSalaryMin ?? 12000,
    expectedSalaryMax: p.expectedSalaryMax ?? 25000,
    recruitBatch: p.recruitBatch || '27届秋招'
  })
  favorites.value = fav.records
  applications.value = apps
  subscriptions.value = subs
  notifications.value = notifs
}

async function saveProfile() {
  const skills = currentSkillList.value
  await updateProfileApi({ ...profileForm, avatar: selectedAvatar.value, skills })
  authStore.setAvatar(selectedAvatar.value)
  ElMessage.success('个人求职画像与头像已保存')
  loadAll()
}

async function savePreference() {
  await updatePreferenceApi(prefForm)
  ElMessage.success('求职意向偏好已更新')
}

function exportApplicationsCsv() {
  if (!applications.value.length) {
    ElMessage.info('当前投递看板为空，暂无可导出记录')
    return
  }
  const statusMap: Record<string, string> = {
    SAVED: '待投递',
    APPLIED: '已投递',
    WRITTEN_TEST: '笔试中',
    INTERVIEW: '面试中',
    OFFER: '已斩获 Offer',
    REJECTED: '已结束'
  }
  const esc = (v: unknown) => `"${String(v ?? '').replace(/"/g, '""')}"`
  const header = ['企业名称', '岗位名称', '城市', '薪资', '当前阶段', '复盘笔记', '最近更新'].map(esc).join(',')
  const rows = applications.value.map((a) =>
    [
      a.companyName || '',
      a.jobTitle || '',
      a.city || '',
      a.salaryRaw || '',
      statusMap[a.status] || a.status,
      a.notes || '',
      a.statusUpdatedAt || a.appliedAt || ''
    ]
      .map(esc)
      .join(',')
  )
  const csv = '\uFEFF' + [header, ...rows].join('\r\n')
  const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `jobinsight-applications-${new Date().toISOString().slice(0, 10)}.csv`
  link.click()
  URL.revokeObjectURL(url)
  csvExportState.value = 'success'
  ElMessage.success(`已导出 ${applications.value.length} 条投递与复盘记录`)
}

async function savePassword() {
  await updatePasswordApi(pwdForm)
  pwdForm.oldPassword = ''
  pwdForm.newPassword = ''
  ElMessage.success('密码修改成功')
}

async function changeAppStatus(app: ApplicationVO, status: string) {
  await updateApplicationApi(app.id, { status, notes: app.notes })
  app.status = status
  ElMessage.success('投递进度已更新')
}

async function removeApp(id: number) {
  await ElMessageBox.confirm('确认删除该投递记录？', '提示', { type: 'warning' })
  await deleteApplicationApi(id)
  applications.value = applications.value.filter((a) => a.id !== id)
  ElMessage.success('已删除')
}

async function removeFav(jobId: number) {
  await removeFavoriteApi(jobId)
  favorites.value = favorites.value.filter((f) => f.id !== jobId)
  ElMessage.success('已取消收藏')
}

async function addSub() {
  if (!subForm.ruleName) {
    ElMessage.warning('请填写规则名称')
    return
  }
  const created = await createSubscriptionApi({ ...subForm })
  subscriptions.value.unshift(created)
  subForm.ruleName = ''
  subForm.targetCities = ''
  subForm.keywords = ''
  ElMessage.success('订阅规则已创建')
}

async function removeSub(id: number) {
  await deleteSubscriptionApi(id)
  subscriptions.value = subscriptions.value.filter((s) => s.id !== id)
  ElMessage.success('已删除订阅')
}

async function runSubMatchNow(id: number) {
  const res = await matchSubscriptionNowApi(id)
  if (res.createdNotifications > 0) {
    ElMessage.success(`即时扫描命中 ${res.matchedCount} 岗，新增 ${res.createdNotifications} 条站内通知`)
  } else if (res.matchedCount > 0) {
    ElMessage.info(`共命中 ${res.matchedCount} 岗（相关通知已推送过，未重复发送）`)
  } else {
    ElMessage.info('当前最新 200 条在招岗位中暂未命中该规则')
  }
  notifications.value = await listNotificationsApi()
}

async function readAll() {
  await markAllNotificationsReadApi()
  notifications.value.forEach((n) => (n.isRead = 1))
  ElMessage.success('已全部标为已读')
}

onMounted(() => {
  loadAll()
  runIpCheck(false)
})
</script>

<template>
  <div class="ji-container user-hub">
    <!-- 顶部个人信息名片 + 关键数据 -->
    <div class="hub-header">
      <div class="hub-profile">
        <div class="hub-av-wrap" title="点击切换头像风格" @click="activeTab = 'profile'">
          <UserAvatar :avatar="selectedAvatar" :name="userInitial" :size="64" rounded="squircle" />
          <span class="av-edit-hint">换头像</span>
        </div>
        <div class="hub-info">
          <div class="hub-name-row">
            <h1>{{ profile?.nickname || profile?.username || '我的求职工作台' }}</h1>
            <span class="hub-edu-pill">{{ profile?.education || '本科' }}</span>
            <span v-if="profile?.graduationYear" class="hub-edu-pill">{{ profile.graduationYear }}届</span>
            <span v-if="ipInfo?.city" class="hub-loc-pill">
              <el-icon><Location /></el-icon> {{ ipInfo.city }}
            </span>
          </div>
          <p class="hub-sub">
            {{ profile?.school || '完善院校信息' }} · {{ profile?.major || '完善专业方向' }} · 意向城市：{{ profile?.targetCities || '全国机会' }}
          </p>
          <div v-if="profile?.skills?.length" class="hub-skills">
            <span v-for="sk in profile.skills.slice(0, 6)" :key="sk">{{ sk }}</span>
          </div>
        </div>
      </div>

      <div class="hub-kpis">
        <div class="hk-item"><strong><RollingNumber :value="applications.length" /></strong><span>看板追踪</span></div>
        <div class="hk-item"><strong><RollingNumber :value="interviewingCount" /></strong><span>笔试/面试</span></div>
        <div class="hk-item"><strong><RollingNumber :value="offerCount" /></strong><span>斩获 Offer</span></div>
        <div class="hk-item"><strong><RollingNumber :value="favorites.length" /></strong><span>收藏岗位</span></div>
      </div>
    </div>

    <!-- 弹性滑动分段导航 -->
    <div class="hub-nav">
      <SegmentedControl
        v-model="activeTab"
        :options="hubTabOptions"
        aria-label="个人工作台频道切换"
      />
    </div>

    <!-- 1. Trello 风格拖拽投递进度看板 + 面试复盘笔记 -->
    <div v-if="activeTab === 'applications'" class="hub-panel">
      <div class="kb-hint-row">
        <div class="kb-hint">支持跨列拖拽卡片更新投递状态，点击「复盘笔记」记录笔试时间与面试问题</div>
        <MorphButton
          v-if="applications.length"
          :state="csvExportState"
          label="导出 CSV 备份"
          success-label="已导出 CSV"
          size="sm"
          :auto-reset-ms="1800"
          @click="exportApplicationsCsv"
          @reset="csvExportState = 'idle'"
        />
      </div>
      <div v-if="applications.length === 0" class="kb-empty-wrap">
        <el-empty description="暂无投递记录，前往岗位详情页点击「加入投递看板」即可开始拖拽管理">
          <el-button type="primary" @click="router.push('/jobs')">去浏览在招岗位</el-button>
        </el-empty>
      </div>
      <div v-else class="kanban-board">
        <div
          v-for="col in kanbanColumns"
          :key="col.key"
          class="kb-col"
          :class="{ over: dragOverCol === col.key }"
          @dragover.prevent="dragOverCol = col.key"
          @dragleave="dragOverCol = ''"
          @drop.prevent="onDropColumn(col.key)"
        >
          <div class="kb-col-head">
            <strong>{{ col.label }}</strong>
            <span>{{ appsInColumn(col.key).length }}</span>
          </div>
          <div class="kb-col-body">
            <div
              v-for="app in appsInColumn(col.key)"
              :key="app.id"
              class="kb-card"
              :class="{ dragging: draggingAppId === app.id }"
              draggable="true"
              @dragstart="onDragStart(app.id)"
              @dragend="draggingAppId = null; dragOverCol = ''"
            >
              <strong class="kb-title" @click="router.push(`/jobs/${app.jobId}`)">{{ app.jobTitle || '校招岗位' }}</strong>
              <div class="kb-comp">{{ app.companyName }} · {{ app.city || '全国' }}</div>
              <div v-if="app.notes" class="kb-note-preview">{{ app.notes }}</div>
              <div class="kb-foot">
                <button type="button" class="ac-link" @click="openNoteModal(app)">复盘笔记</button>
                <el-dropdown trigger="click" placement="bottom-end">
                  <button type="button" class="kb-more-btn" title="更多操作">⋯</button>
                  <template #dropdown>
                    <el-dropdown-menu class="kb-ctx-menu">
                      <el-dropdown-item @click="openNoteModal(app)">
                        <span class="ctx-row"><span>编辑复盘</span><kbd>N</kbd></span>
                      </el-dropdown-item>
                      <el-dropdown-item @click="copyAppBrief(app)">
                        <span class="ctx-row"><span>复制摘要</span><kbd>C</kbd></span>
                      </el-dropdown-item>
                      <el-dropdown-item v-if="app.status !== 'INTERVIEW'" @click="changeAppStatus(app, 'INTERVIEW')">
                        <span class="ctx-row"><span>推进至面试</span><kbd>→</kbd></span>
                      </el-dropdown-item>
                      <el-dropdown-item v-if="app.status !== 'OFFER'" @click="changeAppStatus(app, 'OFFER')">
                        <span class="ctx-row"><span>标记 Offer</span><kbd>✓</kbd></span>
                      </el-dropdown-item>
                      <el-dropdown-item divided @click="removeApp(app.id)">
                        <span class="ctx-row danger"><span>移除记录</span><kbd>⌫</kbd></span>
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </div>
          </div>
        </div>
      </div>

      <el-dialog v-model="noteModalOpen" title="面试复盘笔记与时间记录" width="460px" align-center append-to-body>
        <p v-if="editingApp" class="note-modal-sub">{{ editingApp.companyName }} · {{ editingApp.jobTitle }}</p>
        <el-input
          v-model="editingNoteText"
          type="textarea"
          :rows="5"
          placeholder="记录笔试/面试时间、面试官提问要点、复盘总结与后续跟进..."
        />
        <template #footer>
          <el-button @click="noteModalOpen = false">取消</el-button>
          <el-button type="primary" @click="saveAppNote">保存笔记</el-button>
        </template>
      </el-dialog>
    </div>

    <!-- 2. 收藏夹 -->
    <div v-else-if="activeTab === 'favorites'" class="hub-panel">
      <el-empty v-if="favorites.length === 0" description="暂无收藏岗位" />
      <div v-else class="app-cards-grid">
        <div v-for="fav in favorites" :key="fav.id" class="app-card">
          <div class="ac-top">
            <strong @click="router.push(`/jobs/${fav.id}`)">{{ fav.title }}</strong>
            <span class="ac-sal">{{ fav.salaryRaw || '面议' }}</span>
          </div>
          <div class="ac-comp">{{ fav.companyName }} · {{ fav.city || '全国' }} · {{ fav.recruitBatch || '校招' }}</div>
          <div class="ac-controls">
            <button type="button" class="ac-link" @click="router.push(`/jobs/${fav.id}`)">查看详情与诊断 →</button>
            <button type="button" class="ac-del" @click="removeFav(fav.id)">取消收藏</button>
          </div>
        </div>
      </div>
    </div>

    <!-- 3. 订阅与通知 -->
    <div v-else-if="activeTab === 'subscriptions'" class="hub-panel">
      <div class="sub-card">
        <h3>新增岗位订阅规则</h3>
        <div class="sub-form">
          <el-input v-model="subForm.ruleName" placeholder="规则名称（如 杭州Java）" style="width: 190px" />
          <el-input v-model="subForm.targetCities" placeholder="关注城市（逗号分隔）" style="width: 190px" />
          <el-input v-model="subForm.keywords" placeholder="关键词（如 Java,大模型）" style="width: 190px" />
          <el-input-number v-model="subForm.minSalary" :min="0" :step="1000" placeholder="最低月薪" />
          <el-button type="primary" @click="addSub">创建订阅</el-button>
        </div>

        <div v-if="subscriptions.length" class="sub-list">
          <div v-for="s in subscriptions" :key="s.id" class="sub-item">
            <div>
              <strong>{{ s.ruleName }}</strong>
              <span>城市：{{ s.targetCities || '不限' }} · 关键词：{{ s.keywords || '不限' }} · 起薪：{{ s.minSalary || '不限' }}</span>
            </div>
            <div style="display: flex; align-items: center; gap: 6px; flex-shrink: 0;">
              <el-button link type="primary" @click="runSubMatchNow(s.id!)">立即匹配</el-button>
              <el-button link type="danger" @click="removeSub(s.id!)">删除</el-button>
            </div>
          </div>
        </div>
      </div>

      <div class="notif-card">
        <div class="notif-head">
          <h3>站内消息通知</h3>
          <el-button size="small" @click="readAll">全部标为已读</el-button>
        </div>
        <el-empty v-if="notifications.length === 0" description="暂无站内通知" :image-size="60" />
        <div v-else class="notif-list">
          <div v-for="n in notifications" :key="n.id" class="notif-item" :class="{ unread: !n.isRead }">
            <strong>{{ n.title }}</strong>
            <p>{{ n.content }}</p>
          </div>
        </div>
      </div>
    </div>

    <!-- 4. 丰富版：头像工坊 + 画像完整度 + 技能标签库 + 意向偏好 + IP 定位诊断 -->
    <div v-else class="hub-panel forms-grid">
      <div class="form-col-left">
        <!-- 多风格头像实时预览选择器 -->
        <div class="form-card">
          <div class="card-title-row">
            <h3>个性化头像工坊（{{ AVATAR_PRESETS.length }} 款风格）</h3>
            <span class="sub-badge">点击即刻预览并同步顶栏</span>
          </div>

          <div class="av-studio">
            <div class="av-preview-box">
              <UserAvatar :avatar="selectedAvatar" :name="userInitial" :size="76" rounded="squircle" />
              <div class="avp-label">当前预览</div>
            </div>

            <div class="av-picker-right">
              <div class="av-group-tabs">
                <button
                  v-for="g in AVATAR_GROUPS"
                  :key="g"
                  type="button"
                  class="av-gtab"
                  :class="{ active: activeAvatarGroup === g }"
                  @click="activeAvatarGroup = g"
                >
                  {{ g }}
                </button>
              </div>
              <div class="av-grid">
                <button
                  v-for="av in groupAvatars"
                  :key="av.id"
                  type="button"
                  class="av-option"
                  :class="{ selected: selectedAvatar === av.id }"
                  @click="selectAvatarPreset(av.id)"
                >
                  <UserAvatar :avatar="av.id" :name="userInitial" :size="44" rounded="squircle" />
                  <span>{{ av.label }}</span>
                  <i v-if="selectedAvatar === av.id" class="av-check"><el-icon><Check /></el-icon></i>
                </button>
              </div>
            </div>
          </div>
        </div>

        <!-- 基本信息与技能标签工坊 -->
        <div class="form-card">
          <h3>基本信息与技能栈（驱动 AI 匹配评分）</h3>
          <el-form label-position="top">
            <el-row :gutter="12">
              <el-col :span="12"><el-form-item label="昵称"><el-input v-model="profileForm.nickname" placeholder="展示名称" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="真实姓名（选填）"><el-input v-model="profileForm.realName" placeholder="用于简历导出" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="联系邮箱"><el-input v-model="profileForm.email" placeholder="接收投递提醒" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="手机号"><el-input v-model="profileForm.phone" placeholder="脱敏加密存储" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="毕业院校"><el-input v-model="profileForm.school" placeholder="如 浙江大学" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="所学专业"><el-input v-model="profileForm.major" placeholder="如 计算机科学与技术" /></el-form-item></el-col>
              <el-col :span="12">
                <el-form-item label="最高学历">
                  <el-select v-model="profileForm.education" style="width: 100%">
                    <el-option v-for="e in ['大专', '本科', '硕士', '博士']" :key="e" :label="e" :value="e" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="毕业届别">
                  <el-input-number v-model="profileForm.graduationYear" :min="2024" :max="2030" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :span="24">
                <el-form-item label="个人核心技能（逗号分隔，或点击下方快捷添加）">
                  <el-input v-model="profileForm.skillsText" placeholder="如 Java, Spring Boot, MySQL, Python, Vue" />
                  <div class="chip-pool">
                    <button
                      v-for="sk in popularSkills"
                      :key="sk"
                      type="button"
                      class="pool-chip"
                      :class="{ active: currentSkillList.some((x) => x.toLowerCase() === sk.toLowerCase()) }"
                      @click="toggleSkillChip(sk)"
                    >
                      {{ sk }}
                    </button>
                  </div>
                </el-form-item>
              </el-col>
            </el-row>
            <el-button type="primary" @click="saveProfile">保存简历画像</el-button>
          </el-form>
        </div>
      </div>

      <div class="form-col-right">
        <!-- 画像完整度评估 -->
        <div class="form-card completeness-card">
          <div class="card-title-row">
            <h3>画像完整度</h3>
            <strong class="pct-val">{{ completenessPct }}%</strong>
          </div>
          <div class="pct-track"><i :style="{ width: `${completenessPct}%` }" /></div>
          <div class="comp-checklist">
            <span v-for="it in completenessItems" :key="it.label" class="chk-pill" :class="{ ok: it.ok }">
              <el-icon v-if="it.ok"><Check /></el-icon>
              {{ it.label }}
            </span>
          </div>
        </div>

        <!-- 求职意向偏好 -->
        <div class="form-card">
          <h3>求职意向偏好</h3>
          <el-form label-position="top">
            <el-form-item label="意向城市（可点击快捷多选）">
              <el-input v-model="prefForm.targetCities" placeholder="如 北京,上海,杭州" />
              <div class="chip-pool">
                <button
                  v-for="c in popularCities"
                  :key="c"
                  type="button"
                  class="pool-chip"
                  :class="{ active: currentCityList.includes(c) }"
                  @click="toggleCityChip(c)"
                >
                  {{ c }}
                </button>
              </div>
            </el-form-item>
            <el-form-item label="意向岗位方向">
              <el-input v-model="prefForm.targetCategories" placeholder="如 后端开发, 算法/AI, 产品经理" />
            </el-form-item>
            <el-form-item label="目标招聘批次">
              <el-select v-model="prefForm.recruitBatch" style="width: 100%">
                <el-option v-for="b in batchOptions" :key="b" :label="b" :value="b" />
              </el-select>
            </el-form-item>
            <el-row :gutter="10">
              <el-col :span="12">
                <el-form-item label="期望最低月薪 (元)">
                  <el-input-number v-model="prefForm.expectedSalaryMin" :min="0" :step="1000" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="期望最高月薪 (元)">
                  <el-input-number v-model="prefForm.expectedSalaryMax" :min="0" :step="1000" style="width: 100%" />
                </el-form-item>
              </el-col>
            </el-row>
            <el-button type="primary" @click="savePreference">更新求职偏好</el-button>
          </el-form>
        </div>

        <!-- 网络环境与个人 IP 定位诊断卡 -->
        <div class="form-card ip-card">
          <div class="card-title-row">
            <h3>网络环境与 IP 定位诊断</h3>
            <button type="button" class="ip-refresh" :disabled="ipLoading" @click="runIpCheck(true)">
              <el-icon><Refresh /></el-icon>
              {{ ipLoading ? '检测中' : '重新检测' }}
            </button>
          </div>
          <div class="ip-kv-grid">
            <div><span>出口公网 IP</span><code>{{ ipInfo?.ip || '检测中…' }}</code></div>
            <div><span>地理位置</span><strong>{{ ipInfo ? `${ipInfo.province || ''} ${ipInfo.city || '未知'}`.trim() : '—' }}</strong></div>
            <div><span>网络运营商</span><strong>{{ ipInfo?.isp || '—' }}</strong></div>
            <div><span>组织 / ASN</span><strong>{{ ipInfo?.asn || ipInfo?.org || '—' }}</strong></div>
            <div v-if="ipInfo?.lng && ipInfo?.lat" class="span-full">
              <span>参考经纬度</span>
              <strong>{{ ipInfo.lng.toFixed(4) }}°E, {{ ipInfo.lat.toFixed(4) }}°N</strong>
            </div>
          </div>
          <button
            v-if="ipInfo?.city"
            type="button"
            class="ip-jump-btn"
            @click="router.push({ path: '/jobs', query: { city: ipInfo.city } })"
          >
            优先浏览「{{ ipInfo.city }}」附近在招岗位 →
          </button>
        </div>

        <!-- 账号安全 -->
        <div class="form-card">
          <h3>账号安全 · 修改密码</h3>
          <el-form label-position="top">
            <el-form-item label="原密码"><el-input v-model="pwdForm.oldPassword" type="password" show-password /></el-form-item>
            <el-form-item label="新密码"><el-input v-model="pwdForm.newPassword" type="password" show-password /></el-form-item>
            <el-button type="warning" @click="savePassword">确认修改密码</el-button>
          </el-form>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.user-hub { padding-top: 28px; padding-bottom: 84px; }
.hub-header {
  background: var(--ji-surface);
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.75);
  padding: 32px 36px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 28px;
  flex-wrap: wrap;
  margin-bottom: 24px;
}
.hub-profile { display: flex; align-items: center; gap: 20px; min-width: 0; flex: 1; }
.hub-av-wrap { position: relative; cursor: pointer; flex-shrink: 0; }
.av-edit-hint {
  position: absolute; left: 50%; bottom: -8px; transform: translateX(-50%);
  padding: 2px 8px; border-radius: 4px; background: #141413; color: #faf9f5;
  font-size: 11px; font-weight: 500; white-space: nowrap; border: 1.5px solid #ffffff;
}
.hub-info { min-width: 0; }
.hub-name-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 7px; }
.hub-name-row h1 { margin: 0; font-family: var(--ji-font-serif); font-size: 30px; font-weight: 500; letter-spacing: -0.025em; color: var(--ji-ink); line-height: 1.15; }
.hub-edu-pill { font-size: 12px; font-weight: 600; padding: 3px 9px; border-radius: 4px; background: var(--ji-surface-soft); color: var(--ji-ink); }
.hub-loc-pill { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; font-weight: 600; padding: 3px 9px; border-radius: 4px; background: var(--ji-accent-soft); color: var(--ji-accent-dark); }
.hub-sub { margin: 0 0 10px; font-size: 14px; color: var(--ji-text-secondary); }
.hub-skills { display: flex; flex-wrap: wrap; gap: 6px; }
.hub-skills span { font-size: 12px; padding: 3px 9px; border-radius: 4px; background: var(--ji-bg); border: 1px solid var(--ji-border); color: var(--ji-ink); }

.hub-kpis {
  display: flex;
  align-items: center;
  border-left: 1px solid var(--ji-border);
  padding-left: 24px;
  gap: 0;
  flex-wrap: wrap;
}
.hk-item {
  text-align: left;
  padding: 0 22px;
  border-right: 1px solid var(--ji-border);
  min-width: 96px;
}
.hk-item:last-child { border-right: 0; padding-right: 0; }
.hk-item strong { display: block; font-size: 36px; font-weight: 600; letter-spacing: -0.03em; line-height: 1.05; color: var(--ji-ink); font-variant-numeric: tabular-nums; margin-bottom: 4px; }
.hk-item span { font-size: 13px; color: var(--ji-text-secondary); }

/* 通栏细线下划线导航（去胶囊） */
.hub-nav { display: flex; flex-wrap: wrap; gap: 28px; border-bottom: 1px solid var(--ji-border); margin-bottom: 24px; }
.hn-btn {
  position: relative;
  padding: 11px 2px 13px; border: 0;
  background: transparent; color: var(--ji-text-secondary);
  font-size: 14.5px; font-weight: 500; cursor: pointer;
}
.hn-btn:hover { color: var(--ji-ink); }
.hn-btn.active { color: var(--ji-ink); font-weight: 600; }
.hn-btn.active::after {
  content: ''; position: absolute; left: 0; right: 0; bottom: -1px; height: 2px; background: var(--ji-ink);
}

.hub-panel {
  background: var(--ji-surface);
  border-radius: 10px;
  border: 1px solid var(--ji-border);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.75);
  padding: 26px 28px;
}
.app-cards-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 16px; }
.app-card {
  padding: 18px 20px; border-radius: 8px; background: var(--ji-bg);
  border: 1px solid var(--ji-border); display: flex; flex-direction: column; gap: 10px; min-width: 0;
  transition: border-color var(--ji-dur-base) ease, background-color var(--ji-dur-base) ease, transform var(--ji-dur-base) var(--ji-ease-out), box-shadow var(--ji-dur-base) ease;
}
.app-card:hover {
  background: #ffffff;
  border-color: rgba(20, 20, 19, 0.22);
  transform: translateY(-1.5px);
  box-shadow: var(--ji-shadow-hover);
}
.ac-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; }
.ac-top strong {
  font-size: 15.5px; color: var(--ji-ink); cursor: pointer;
  display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden;
  transition: color 0.14s ease;
}
.ac-top strong:hover { color: var(--ji-accent); }
.ac-sal { font-family: var(--ji-font-mono); font-size: 14px; font-weight: 700; color: var(--ji-accent); white-space: nowrap; }
.ac-comp { font-size: 13px; color: var(--ji-text-secondary); }
.ac-controls { margin-top: auto; padding-top: 10px; display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.ac-actions { display: flex; gap: 12px; }
.ac-link { border: 0; background: transparent; color: var(--ji-ink); font-size: 13px; font-weight: 600; cursor: pointer; }
.ac-del { border: 0; background: transparent; color: #b91c1c; font-size: 13px; cursor: pointer; }

.sub-card { margin-bottom: 28px; }
.sub-card h3, .notif-card h3, .form-card h3 { margin: 0 0 14px; font-size: 17px; font-weight: 600; color: var(--ji-ink); }
.sub-form { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin-bottom: 16px; }
.sub-list { display: flex; flex-direction: column; gap: 10px; }
.sub-item { padding: 14px 18px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.sub-item strong { display: block; font-size: 14.5px; color: var(--ji-ink); }
.sub-item span { font-size: 13px; color: var(--ji-text-secondary); }

.notif-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.notif-list { display: flex; flex-direction: column; gap: 10px; }
.notif-item { padding: 16px 18px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border); }
.notif-item.unread { border-left: 3px solid var(--ji-accent); }
.notif-item strong { display: block; font-size: 14.5px; color: var(--ji-ink); margin-bottom: 4px; }
.notif-item p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); }

/* Profile Studio */
.forms-grid { display: grid; grid-template-columns: 1.18fr 0.82fr; gap: 20px; background: transparent; border: 0; padding: 0; }
.form-col-left, .form-col-right { display: flex; flex-direction: column; gap: 20px; min-width: 0; }
.form-card { background: var(--ji-surface); border-radius: 10px; border: 1px solid var(--ji-border); padding: 24px 26px; }
.card-title-row { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 14px; }
.card-title-row h3 { margin: 0; }
.sub-badge { font-size: 12px; color: var(--ji-text-tertiary); }

/* 头像工坊 */
.av-studio { display: flex; gap: 22px; align-items: flex-start; flex-wrap: wrap; }
.av-preview-box {
  display: flex; flex-direction: column; align-items: center; gap: 10px;
  padding: 16px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border);
}
.avp-label { font-size: 12px; color: var(--ji-text-secondary); font-weight: 500; }
.av-picker-right { flex: 1; min-width: 240px; }
.av-group-tabs { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 14px; }
.av-gtab {
  padding: 5px 11px; border-radius: 5px; border: 1px solid var(--ji-border);
  background: transparent; color: var(--ji-text-secondary); font-size: 12.5px; cursor: pointer;
}
.av-gtab.active { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }
.av-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
.av-option {
  position: relative; display: flex; flex-direction: column; align-items: center; gap: 6px;
  padding: 11px 6px; border-radius: 8px; border: 1px solid var(--ji-border);
  background: var(--ji-bg); cursor: pointer; transition: border-color 0.14s ease, background-color 0.14s ease;
}
.av-option:hover { border-color: var(--ji-border-strong); background: #ffffff; }
.av-option.selected { border-color: var(--ji-accent); background: var(--ji-accent-soft); }
.av-option span { font-size: 12px; color: var(--ji-text-secondary); }
.av-check {
  position: absolute; top: 5px; right: 5px; width: 17px; height: 17px; border-radius: 4px;
  background: var(--ji-accent); color: #ffffff; font-size: 11px; display: grid; place-items: center; font-style: normal;
}

/* 快捷芯片池 */
.chip-pool { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; }
.pool-chip {
  padding: 4px 10px; border-radius: 4px; border: 1px solid var(--ji-border);
  background: var(--ji-bg); color: var(--ji-text-secondary); font-size: 12.5px; cursor: pointer;
}
.pool-chip:hover { border-color: var(--ji-ink); color: var(--ji-ink); }
.pool-chip.active { background: var(--ji-ink); color: #faf9f5; border-color: var(--ji-ink); }

/* 完整度卡片 */
.pct-val { font-family: var(--ji-font-mono); font-size: 32px; font-weight: 600; color: var(--ji-accent); font-variant-numeric: tabular-nums; line-height: 1; }
.pct-track { height: 5px; border-radius: 2px; background: var(--ji-surface-soft); overflow: hidden; margin-bottom: 14px; }
.pct-track i { display: block; height: 100%; border-radius: 2px; background: var(--ji-accent); transition: width 0.25s ease; }
.comp-checklist { display: flex; flex-wrap: wrap; gap: 7px; }
.chk-pill {
  display: inline-flex; align-items: center; gap: 4px; font-size: 12px;
  padding: 3px 9px; border-radius: 4px; background: var(--ji-bg); border: 1px solid var(--ji-border); color: var(--ji-text-tertiary);
}
.chk-pill.ok { background: var(--ji-surface-soft); border-color: var(--ji-border-strong); color: var(--ji-ink); font-weight: 500; }

/* 暗黑终端 IP 定位诊断卡 */
.ip-card {
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}
.ip-card h3 { color: #faf9f5; }
.ip-refresh {
  display: inline-flex; align-items: center; gap: 5px; border: 1px solid rgba(255,255,255,0.18);
  background: rgba(255,255,255,0.06); color: #e2dfd7; padding: 4px 10px; border-radius: 5px;
  font-size: 12px; cursor: pointer;
}
.ip-refresh:hover { background: rgba(255,255,255,0.14); }
.ip-kv-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; margin-bottom: 14px; }
.ip-kv-grid div { padding: 10px 12px; border-radius: 6px; background: #1e1d1b; border: 1px solid rgba(250,249,245,0.08); }
.ip-kv-grid div.span-full { grid-column: 1 / -1; }
.ip-kv-grid span { display: block; font-size: 11.5px; color: #a8a69e; margin-bottom: 3px; }
.ip-kv-grid strong { font-size: 13.5px; color: #faf9f5; font-weight: 600; word-break: break-all; }
.ip-kv-grid code { font-family: var(--ji-font-mono); font-size: 14px; color: #f4b084; font-weight: 600; }
.ip-jump-btn {
  width: 100%; height: 38px; border-radius: 6px; border: 0;
  background: var(--ji-accent); color: #ffffff; font-size: 13px; font-weight: 600; cursor: pointer;
}
.ip-jump-btn:hover { background: var(--ji-accent-dark); }

.kb-hint-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}
.kb-hint-row .kb-hint {
  margin-bottom: 0;
}
.kb-export-btn {
  padding: 6px 14px;
  border-radius: 7px;
  border: 1px solid rgba(20, 20, 19, 0.14);
  background: #ffffff;
  color: #141413;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, border-color 0.15s ease, transform 0.12s var(--ji-ease-out);
}
.kb-export-btn:hover {
  background: #141413;
  color: #ffffff;
  border-color: #141413;
}
.kb-export-btn:active {
  transform: scale(0.96);
}
.kb-hint { font-size: 13px; color: var(--ji-text-tertiary); margin-bottom: 16px; }
.kanban-board { display: grid; grid-template-columns: repeat(5, minmax(236px, 1fr)); gap: 14px; overflow-x: auto; padding-bottom: 6px; }
.kb-col {
  background: var(--ji-bg); border: 1px solid var(--ji-border); border-radius: 8px; min-height: 280px;
  display: flex; flex-direction: column;
  transition: border-color 0.16s ease, background-color 0.16s ease, box-shadow 0.16s ease;
}
.kb-col.over {
  border-color: var(--ji-accent);
  background: var(--ji-accent-soft);
  box-shadow: 0 0 0 2px rgba(201, 100, 66, 0.16);
}
.kb-col-head { display: flex; justify-content: space-between; align-items: center; padding: 12px 14px; border-bottom: 1px solid var(--ji-border); font-size: 13.5px; color: var(--ji-ink); }
.kb-col-head span { font-family: var(--ji-font-mono); font-size: 12px; color: var(--ji-text-tertiary); font-weight: 600; }
.kb-col-body { padding: 10px; display: flex; flex-direction: column; gap: 10px; flex: 1; }
.kb-card {
  padding: 14px 16px; border-radius: 8px; background: #ffffff; border: 1px solid var(--ji-border);
  cursor: grab; display: flex; flex-direction: column; gap: 7px;
  transition: border-color 0.16s ease, transform 0.16s var(--ji-ease-out), box-shadow 0.16s ease, opacity 0.16s ease;
}
.kb-card:hover {
  border-color: rgba(20, 20, 19, 0.24);
  transform: translateY(-1.5px);
  box-shadow: var(--ji-shadow-hover);
}
.kb-card.dragging {
  opacity: 0.48;
  border-style: dashed;
  border-color: var(--ji-accent);
  transform: scale(0.98);
}
.kb-card:active { cursor: grabbing; }
.kb-title { font-size: 14px; font-weight: 600; color: var(--ji-ink); cursor: pointer; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.kb-title:hover { color: var(--ji-accent); }
.kb-comp { font-size: 12.5px; color: var(--ji-text-secondary); }
.kb-note-preview { font-size: 12px; color: var(--ji-text-secondary); background: var(--ji-surface-soft); padding: 6px 9px; border-radius: 5px; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.kb-foot { display: flex; justify-content: space-between; align-items: center; padding-top: 6px; border-top: 1px solid var(--ji-border); }
.kb-more-btn {
  width: 26px; height: 24px; border-radius: 5px; border: 1px solid transparent; background: transparent;
  color: var(--ji-text-tertiary); font-size: 15px; line-height: 1; cursor: pointer;
  display: inline-flex; align-items: center; justify-content: center;
  transition: background-color 0.15s ease, color 0.15s ease, border-color 0.15s ease;
}
.kb-more-btn:hover { background: var(--ji-bg); border-color: var(--ji-border); color: var(--ji-ink); }
.ctx-row { display: flex; align-items: center; justify-content: space-between; gap: 18px; min-width: 126px; font-size: 12.5px; }
.ctx-row kbd {
  font-family: var(--ji-font-mono); font-size: 11px; padding: 1px 5px; border-radius: 4px;
  background: var(--ji-bg); border: 1px solid var(--ji-border); color: var(--ji-text-tertiary);
}
.ctx-row.danger { color: #b8442a; }
.note-modal-sub { margin: 0 0 10px; font-size: 13px; color: var(--ji-text-secondary); }
@media (max-width: 980px) { .forms-grid { grid-template-columns: 1fr; } .hub-kpis { border-left: 0; padding-left: 0; } }
</style>
