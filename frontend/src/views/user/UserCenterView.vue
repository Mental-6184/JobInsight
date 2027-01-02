<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowLeft,
  ArrowRight,
  Check,
  Compass,
  Document,
  EditPen,
  Location,
  Lock,
  MagicStick,
  Refresh,
  Search,
  SwitchButton,
  User
} from '@element-plus/icons-vue'
import {
  getProfileApi,
  logoutApi,
  updatePasswordApi,
  updatePreferenceApi,
  updateProfileApi
} from '@/api/auth'
import {
  createApplicationApi,
  createSubscriptionApi,
  deleteApplicationApi,
  deleteSubscriptionApi,
  listApplicationsApi,
  listFavoritesApi,
  listNotificationsApi,
  listSubscriptionsApi,
  markAllNotificationsReadApi,
  markNotificationReadApi,
  matchSubscriptionNowApi,
  removeFavoriteApi,
  updateApplicationApi,
  updateSubscriptionApi
} from '@/api/track'
import { useAuthStore } from '@/stores/auth'
import {
  AVATAR_GROUPS,
  AVATAR_PRESETS,
  findAvatarPreset,
  getSavedAvatar,
  saveLocalAvatar,
  type AvatarPreset
} from '@/utils/avatars'
import {
  detectIpGeo,
  getManualCityOverride,
  setManualCityOverride,
  type IpGeoInfo
} from '@/utils/ipGeo'
import { formatDateTime } from '@/utils/format'
import UserAvatar from '@/components/UserAvatar.vue'
import SegmentedControl from '@/components/ui/SegmentedControl.vue'
import RollingNumber from '@/components/ui/RollingNumber.vue'
import MorphButton from '@/components/ui/MorphButton.vue'
import SpringTagInput from '@/components/ui/SpringTagInput.vue'
import type {
  ApplicationVO,
  JobVO,
  NotificationItem,
  SubscriptionRule,
  UserProfileVO
} from '@/types/api'
import { ElMessage, ElMessageBox } from 'element-plus'

type HubTab = 'applications' | 'favorites' | 'subscriptions' | 'settings'
type SettingsSection = 'profile' | 'preferences' | 'network' | 'security'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

function parseTabQuery(raw: unknown): HubTab {
  const v = String(raw || '').toLowerCase()
  if (v === 'favorites') return 'favorites'
  if (v === 'subscriptions') return 'subscriptions'
  if (v === 'settings' || v === 'profile') return 'settings'
  return 'applications'
}

function parseSectionQuery(raw: unknown): SettingsSection {
  const v = String(raw || '').toLowerCase()
  if (v === 'preferences' || v === 'network' || v === 'security') return v
  return 'profile'
}

const activeTab = ref<HubTab>(parseTabQuery(route.query.tab))
const settingsSection = ref<SettingsSection>(parseSectionQuery(route.query.section))

const csvExportState = ref<'idle' | 'success'>('idle')
const profileSaving = ref(false)
const prefSaving = ref(false)
const pwdSaving = ref(false)
const avatarSaving = ref(false)
const ipLoading = ref(false)

const profile = ref<UserProfileVO | null>(null)
const favorites = ref<JobVO[]>([])
const applications = ref<ApplicationVO[]>([])
const subscriptions = ref<SubscriptionRule[]>([])
const notifications = ref<NotificationItem[]>([])

const selectedAvatar = ref<string>(authStore.user?.avatar || getSavedAvatar(authStore.user?.userId))
const activeAvatarGroup = ref<AvatarPreset['group']>('萌宠动物')
const ipInfo = ref<IpGeoInfo | null>(null)
const manualCity = ref<string>(getManualCityOverride())

// 看板与收藏检索过滤
const kanbanSearch = ref('')
const kanbanOnlyNotes = ref(false)
const favSearch = ref('')
const notifFilter = ref<'all' | 'unread'>('all')

// 拖拽与笔记弹窗
const draggingAppId = ref<number | null>(null)
const dragOverCol = ref<string>('')
const noteModalOpen = ref(false)
const editingApp = ref<ApplicationVO | null>(null)
const editingNoteText = ref('')

// 表单数据
const profileForm = reactive({
  nickname: '',
  realName: '',
  email: '',
  phone: '',
  school: '',
  major: '',
  graduationYear: 2027,
  education: '本科',
  skills: [] as string[]
})

const prefForm = reactive({
  targetCities: [] as string[],
  targetCategories: [] as string[],
  expectedSalaryMin: 12000,
  expectedSalaryMax: 25000,
  recruitBatch: '27届秋招'
})

const profileSnapshot = ref('')
const prefSnapshot = ref('')

const pwdForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
})

const subForm = reactive<SubscriptionRule>({
  ruleName: '',
  targetCities: '',
  keywords: '',
  jobCategory: '',
  minSalary: undefined,
  enabled: 1
})

const kanbanColumns = [
  { key: 'TO_APPLY', label: '待投递', dot: '#7a7870' },
  { key: 'APPLIED', label: '已投递', dot: '#141413' },
  { key: 'WRITTEN_TEST', label: '笔试中', dot: '#b45309' },
  { key: 'INTERVIEW', label: '面试中', dot: '#c96442' },
  { key: 'OFFER', label: '已 Offer', dot: '#2b6b56' }
] as const

const statusLabelMap: Record<string, string> = {
  TO_APPLY: '待投递',
  SAVED: '待投递',
  APPLIED: '已投递',
  WRITTEN_TEST: '笔试中',
  INTERVIEW: '面试中',
  OFFER: '已 Offer',
  REJECTED: '已结束'
}

const popularSkills = [
  'Java',
  'Spring Boot',
  'MySQL',
  'Python',
  'Vue',
  'React',
  'TypeScript',
  'C++',
  'Go',
  '大模型/LLM',
  '数据分析',
  'SQL',
  '产品经理',
  '测试开发',
  'Linux'
]
const popularCities = ['北京', '上海', '深圳', '杭州', '广州', '成都', '南京', '武汉', '西安', '苏州']
const popularCategories = [
  '后端开发',
  '前端开发',
  '算法/AI',
  '测试开发',
  '数据分析',
  '产品经理',
  '管培生',
  '硬件/嵌入式'
]
const batchOptions = ['27届秋招', '26届秋招', '26届春招', '实习']

const roleLabelMap: Record<string, string> = {
  ROLE_SUPER_ADMIN: '超级管理员',
  ROLE_ADMIN: '管理员',
  ROLE_OPERATOR: '运营人员',
  ROLE_PROMOTER: '推广员',
  ROLE_USER: '求职者'
}

const settingsNav = [
  { key: 'profile' as SettingsSection, label: '资料与头像', desc: '基本信息、技能栈、32 款头像', icon: User },
  { key: 'preferences' as SettingsSection, label: '求职偏好', desc: '意向城市、批次与期望薪资', icon: Compass },
  { key: 'network' as SettingsSection, label: '定位与网络', desc: 'IP 诊断与默认推荐城市', icon: Location },
  { key: 'security' as SettingsSection, label: '账号与安全', desc: '登录凭证、密码强度与会话', icon: Lock }
]

const hubTabOptions = computed(() => [
  { label: '投递看板', value: 'applications', badge: applications.value.length || undefined },
  { label: '收藏夹', value: 'favorites', badge: favorites.value.length || undefined },
  {
    label: '订阅与消息',
    value: 'subscriptions',
    badge: unreadCount.value ? `${unreadCount.value}` : undefined
  },
  { label: '个人设置', value: 'settings' }
])

const unreadCount = computed(() => notifications.value.filter((n) => !n.isRead).length)
const interviewingCount = computed(
  () => applications.value.filter((a) => ['WRITTEN_TEST', 'INTERVIEW'].includes(a.status)).length
)
const offerCount = computed(() => applications.value.filter((a) => a.status === 'OFFER').length)

const userInitial = computed(() =>
  (profile.value?.nickname || profile.value?.username || authStore.user?.nickname || 'J')
    .slice(0, 1)
    .toUpperCase()
)

const displayName = computed(
  () => profile.value?.nickname || authStore.user?.nickname || profile.value?.username || '我的求职工作台'
)

const primaryRoleLabel = computed(() => {
  const roles = profile.value?.roles || authStore.user?.roles || []
  const priority = ['ROLE_SUPER_ADMIN', 'ROLE_ADMIN', 'ROLE_OPERATOR', 'ROLE_PROMOTER', 'ROLE_USER']
  for (const key of priority) {
    if (roles.includes(key)) return roleLabelMap[key] || key
  }
  return '求职者'
})

const currentAvatarPreset = computed(() => findAvatarPreset(selectedAvatar.value))
const groupAvatars = computed(() => AVATAR_PRESETS.filter((p) => p.group === activeAvatarGroup.value))

// 顶部摘要副标题（避免展示“完善院校信息 · 完善专业方向”式占位拼接）
const hasHeaderMeta = computed(() =>
  Boolean(profile.value?.school || profile.value?.major || profile.value?.targetCities)
)
const headerSubtitle = computed(() => {
  const parts: string[] = []
  if (profile.value?.school) parts.push(profile.value.school)
  if (profile.value?.major) parts.push(profile.value.major)
  if (profile.value?.targetCities) parts.push(`意向：${profile.value.targetCities.replace(/,/g, ' / ')}`)
  return parts.join(' · ')
})

const completenessItems = computed(() => [
  { label: '昵称', ok: Boolean(profileForm.nickname.trim()), section: 'profile' as SettingsSection },
  { label: '毕业院校', ok: Boolean(profileForm.school.trim()), section: 'profile' as SettingsSection },
  { label: '所学专业', ok: Boolean(profileForm.major.trim()), section: 'profile' as SettingsSection },
  { label: '技能标签', ok: profileForm.skills.length > 0, section: 'profile' as SettingsSection },
  { label: '意向城市', ok: prefForm.targetCities.length > 0, section: 'preferences' as SettingsSection },
  { label: '联系方式', ok: Boolean(profileForm.email.trim() || profileForm.phone.trim()), section: 'profile' as SettingsSection }
])

const completenessPct = computed(() => {
  const done = completenessItems.value.filter((i) => i.ok).length
  return Math.round((done / completenessItems.value.length) * 100)
})

function serializeProfile() {
  return JSON.stringify({
    nickname: profileForm.nickname.trim(),
    realName: profileForm.realName.trim(),
    email: profileForm.email.trim(),
    phone: profileForm.phone.trim(),
    school: profileForm.school.trim(),
    major: profileForm.major.trim(),
    graduationYear: profileForm.graduationYear,
    education: profileForm.education,
    skills: profileForm.skills
  })
}

function serializePref() {
  return JSON.stringify({
    targetCities: prefForm.targetCities,
    targetCategories: prefForm.targetCategories,
    expectedSalaryMin: prefForm.expectedSalaryMin,
    expectedSalaryMax: prefForm.expectedSalaryMax,
    recruitBatch: prefForm.recruitBatch
  })
}

const profileDirty = computed(
  () => Boolean(profileSnapshot.value) && serializeProfile() !== profileSnapshot.value
)
const prefDirty = computed(
  () => Boolean(prefSnapshot.value) && serializePref() !== prefSnapshot.value
)

// 薪资滑块双端联动
const salarySlider = computed<[number, number]>({
  get() {
    const lo = Math.max(0, Math.min(50000, Number(prefForm.expectedSalaryMin) || 0))
    const hi = Math.max(lo, Math.min(50000, Number(prefForm.expectedSalaryMax) || lo))
    return [lo, hi]
  },
  set([lo, hi]) {
    prefForm.expectedSalaryMin = lo
    prefForm.expectedSalaryMax = hi
  }
})

const salaryInvalid = computed(
  () => (Number(prefForm.expectedSalaryMin) || 0) > (Number(prefForm.expectedSalaryMax) || 0)
)

const salarySummary = computed(() => {
  const min = Number(prefForm.expectedSalaryMin) || 0
  const max = Number(prefForm.expectedSalaryMax) || 0
  if (min > max) return '最低月薪不能高于最高月薪'
  const k = (v: number) => `${(v / 1000).toFixed(v % 1000 === 0 ? 0 : 1)}K`
  const w = (v: number) => `${((v * 12) / 10000).toFixed(1)}W`
  return `${k(min)} – ${k(max)} / 月 · 约 ${w(min)} – ${w(max)} 年包参考`
})

// 密码实时强度与校验（与后端 6–64 位校验保持一致）
const pwdRules = computed(() => {
  const np = pwdForm.newPassword
  const hasLen = np.length >= 6 && np.length <= 64
  const hasMix = /[A-Za-z]/.test(np) && /\d/.test(np)
  const diffOld = Boolean(np) && np !== pwdForm.oldPassword
  const matched = Boolean(np) && np === pwdForm.confirmPassword
  return [
    { label: '长度 6–64 位', ok: hasLen },
    { label: '含字母与数字', ok: hasMix },
    { label: '与原密码不同', ok: diffOld },
    { label: '两次输入一致', ok: matched }
  ]
})

const pwdStrength = computed(() => {
  const np = pwdForm.newPassword
  if (!np) return { score: 0, label: '未输入', color: 'var(--ji-border-strong)' }
  let score = 0
  if (np.length >= 6) score += 1
  if (np.length >= 10) score += 1
  if (/[A-Za-z]/.test(np) && /\d/.test(np)) score += 1
  if (/[^A-Za-z0-9]/.test(np)) score += 1
  if (score <= 1) return { score: 1, label: '较弱', color: '#b91c1c' }
  if (score === 2) return { score: 2, label: '一般', color: '#b45309' }
  if (score === 3) return { score: 3, label: '良好', color: '#c96442' }
  return { score: 4, label: '很强', color: '#2b6b56' }
})

const canSubmitPassword = computed(() =>
  Boolean(pwdForm.oldPassword) &&
  pwdForm.newPassword.length >= 6 &&
  pwdForm.newPassword.length <= 64 &&
  pwdForm.newPassword === pwdForm.confirmPassword &&
  pwdForm.newPassword !== pwdForm.oldPassword
)

// 过滤后的看板记录与漏斗分布
const filteredApplications = computed(() => {
  const q = kanbanSearch.value.trim().toLowerCase()
  return applications.value.filter((a) => {
    if (kanbanOnlyNotes.value && !(a.notes || '').trim()) return false
    if (!q) return true
    return `${a.companyName || ''} ${a.jobTitle || ''} ${a.city || ''}`.toLowerCase().includes(q)
  })
})

const filteredFavorites = computed(() => {
  const q = favSearch.value.trim().toLowerCase()
  if (!q) return favorites.value
  return favorites.value.filter((f) =>
    `${f.companyName || ''} ${f.title || ''} ${f.city || ''}`.toLowerCase().includes(q)
  )
})

const filteredNotifications = computed(() => {
  if (notifFilter.value === 'unread') {
    return notifications.value.filter((n) => !n.isRead)
  }
  return notifications.value
})

const trackedJobIds = computed(() => new Set(applications.value.map((a) => a.jobId)))

function appsInColumn(colKey: string) {
  return filteredApplications.value.filter((a) => a.status === colKey)
}

function rawCountInColumn(colKey: string) {
  return applications.value.filter((a) => a.status === colKey).length
}

function colIndexOf(status: string) {
  return kanbanColumns.findIndex((c) => c.key === status)
}

function safeExternalUrl(url?: string | null): string {
  const raw = (url || '').trim()
  if (!raw) return ''
  return /^https?:\/\//i.test(raw) ? raw : ''
}

function splitTokens(raw?: string | null): string[] {
  return (raw || '')
    .split(/[,，、;\s]+/)
    .map((s) => s.trim())
    .filter(Boolean)
}

function toggleArrayItem(list: string[], value: string, caseInsensitive = false) {
  const idx = list.findIndex((item) =>
    caseInsensitive ? item.toLowerCase() === value.toLowerCase() : item === value
  )
  if (idx >= 0) {
    list.splice(idx, 1)
  } else {
    list.push(value)
  }
}

function syncRouteQuery() {
  const query: Record<string, string> = {}
  if (activeTab.value !== 'applications') query.tab = activeTab.value
  if (activeTab.value === 'settings' && settingsSection.value !== 'profile') {
    query.section = settingsSection.value
  }
  router.replace({ path: '/user', query })
}

watch([activeTab, settingsSection], syncRouteQuery)

watch(
  () => route.query,
  (q) => {
    const nextTab = parseTabQuery(q.tab)
    const nextSection = parseSectionQuery(q.section)
    if (activeTab.value !== nextTab) activeTab.value = nextTab
    if (settingsSection.value !== nextSection) settingsSection.value = nextSection
  }
)

function goSettingsSection(sec: SettingsSection) {
  activeTab.value = 'settings'
  settingsSection.value = sec
}

function hydrateForms(p: UserProfileVO) {
  Object.assign(profileForm, {
    nickname: p.nickname || '',
    realName: p.realName || '',
    email: p.email || '',
    phone: p.phone || '',
    school: p.school || '',
    major: p.major || '',
    graduationYear: p.graduationYear || 2027,
    education: p.education || '本科',
    skills: [...(p.skills || [])]
  })
  Object.assign(prefForm, {
    targetCities: splitTokens(p.targetCities),
    targetCategories: splitTokens(p.targetCategories),
    expectedSalaryMin: p.expectedSalaryMin ?? 12000,
    expectedSalaryMax: p.expectedSalaryMax ?? 25000,
    recruitBatch: p.recruitBatch || '27届秋招'
  })
  profileSnapshot.value = serializeProfile()
  prefSnapshot.value = serializePref()
}

function resetProfileForm() {
  if (profile.value) hydrateForms(profile.value)
}

function resetPrefForm() {
  if (!profile.value) return
  Object.assign(prefForm, {
    targetCities: splitTokens(profile.value.targetCities),
    targetCategories: splitTokens(profile.value.targetCategories),
    expectedSalaryMin: profile.value.expectedSalaryMin ?? 12000,
    expectedSalaryMax: profile.value.expectedSalaryMax ?? 25000,
    recruitBatch: profile.value.recruitBatch || '27届秋招'
  })
  prefSnapshot.value = serializePref()
}

async function selectAvatarPreset(presetId: string) {
  if (presetId === selectedAvatar.value || avatarSaving.value) return
  selectedAvatar.value = presetId
  authStore.setAvatar(presetId)
  saveLocalAvatar(authStore.user?.userId, presetId)
  const preset = findAvatarPreset(presetId)
  if (preset) activeAvatarGroup.value = preset.group

  // 使用服务端已保存资料构造更新体，避免误提交表单中尚未保存的半截内容
  const saved = profile.value
  if (!saved) return
  avatarSaving.value = true
  try {
    await updateProfileApi({
      nickname: saved.nickname || '',
      avatar: presetId,
      email: saved.email || '',
      phone: saved.phone || '',
      realName: saved.realName || '',
      school: saved.school || '',
      major: saved.major || '',
      graduationYear: saved.graduationYear || 2027,
      education: saved.education || '本科',
      skills: saved.skills || []
    })
    saved.avatar = presetId
    ElMessage.success('头像已更新并同步至账号')
  } catch {
    ElMessage.success('头像预览已切换并保存在本地')
  } finally {
    avatarSaving.value = false
  }
}

function randomizeAvatar() {
  const candidates = AVATAR_PRESETS.filter((p) => p.id !== selectedAvatar.value)
  const pick = candidates[Math.floor(Math.random() * candidates.length)]
  if (pick) selectAvatarPreset(pick.id)
}

async function runIpCheck(force = false) {
  ipLoading.value = true
  try {
    ipInfo.value = await detectIpGeo(force)
  } finally {
    ipLoading.value = false
  }
}

function applyManualCity(city: string) {
  manualCity.value = city
  setManualCityOverride(city)
  ElMessage.success(city ? `首页附近岗位已锁定为「${city}」` : '已恢复跟随出口 IP 自动定位')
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
  const matchedPreset = findAvatarPreset(chosenAvatar)
  if (matchedPreset) activeAvatarGroup.value = matchedPreset.group
  authStore.setProfileMeta({ nickname: p.nickname, avatar: chosenAvatar })

  hydrateForms(p)
  favorites.value = fav.records
  applications.value = apps
  subscriptions.value = subs
  notifications.value = notifs
}

async function saveProfile() {
  if (!profileForm.nickname.trim()) {
    ElMessage.warning('请填写昵称')
    return
  }
  profileSaving.value = true
  try {
    await updateProfileApi({
      nickname: profileForm.nickname.trim(),
      realName: profileForm.realName.trim(),
      email: profileForm.email.trim(),
      phone: profileForm.phone.trim(),
      school: profileForm.school.trim(),
      major: profileForm.major.trim(),
      graduationYear: profileForm.graduationYear,
      education: profileForm.education,
      avatar: selectedAvatar.value,
      skills: profileForm.skills
    })
    authStore.setProfileMeta({
      nickname: profileForm.nickname.trim(),
      avatar: selectedAvatar.value
    })
    ElMessage.success('个人资料已保存并同步顶栏')
    await loadAll()
  } finally {
    profileSaving.value = false
  }
}

async function savePreference() {
  if (salaryInvalid.value) {
    ElMessage.warning('期望最低月薪不能高于最高月薪')
    return
  }
  prefSaving.value = true
  try {
    const payload = {
      targetCities: prefForm.targetCities.join(','),
      targetCategories: prefForm.targetCategories.join(','),
      expectedSalaryMin: prefForm.expectedSalaryMin,
      expectedSalaryMax: prefForm.expectedSalaryMax,
      recruitBatch: prefForm.recruitBatch
    }
    await updatePreferenceApi(payload)
    if (profile.value) {
      Object.assign(profile.value, payload)
    }
    prefSnapshot.value = serializePref()
    ElMessage.success('求职意向偏好已更新')
  } finally {
    prefSaving.value = false
  }
}

async function savePassword() {
  if (!canSubmitPassword.value) return
  pwdSaving.value = true
  try {
    await updatePasswordApi({
      oldPassword: pwdForm.oldPassword,
      newPassword: pwdForm.newPassword
    })
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
    ElMessage.success('密码修改成功，请妥善保管新密码')
  } finally {
    pwdSaving.value = false
  }
}

async function handleSignOut() {
  await ElMessageBox.confirm('确定退出当前账号登录？', '退出确认', {
    confirmButtonText: '退出登录',
    cancelButtonText: '取消',
    type: 'warning'
  })
  try {
    await logoutApi()
  } catch {
    // 忽略退出接口异常，继续清理本地凭证
  }
  authStore.clearAuth()
  router.push('/login')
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

function stepAppStage(app: ApplicationVO, delta: -1 | 1) {
  const idx = colIndexOf(app.status)
  const next = kanbanColumns[idx + delta]
  if (next) changeAppStatus(app, next.key)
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

function copyAppBrief(app: ApplicationVO) {
  const text = `【${app.companyName || '校招企业'}】${app.jobTitle || '校招岗位'}（${app.city || '全国'}）`
  navigator.clipboard?.writeText(text)
  ElMessage.success('已复制岗位摘要')
}

async function changeAppStatus(app: ApplicationVO, status: string) {
  await updateApplicationApi(app.id, { status, notes: app.notes })
  app.status = status
  app.statusUpdatedAt = new Date().toISOString()
  ElMessage.success(`已移至「${statusLabelMap[status] || status}」`)
}

async function removeApp(id: number) {
  await ElMessageBox.confirm('确认从看板移除该投递记录？', '移除确认', { type: 'warning' })
  await deleteApplicationApi(id)
  applications.value = applications.value.filter((a) => a.id !== id)
  ElMessage.success('已移除记录')
}

async function addFavToKanban(fav: JobVO) {
  if (trackedJobIds.value.has(fav.id)) {
    activeTab.value = 'applications'
    return
  }
  const created = await createApplicationApi({ jobId: fav.id, status: 'TO_APPLY' })
  applications.value.unshift(created)
  ElMessage.success('已加入投递看板「待投递」列')
}

async function removeFav(jobId: number) {
  await removeFavoriteApi(jobId)
  favorites.value = favorites.value.filter((f) => f.id !== jobId)
  ElMessage.success('已取消收藏')
}

function exportApplicationsCsv() {
  if (!applications.value.length) {
    ElMessage.info('当前投递看板为空，暂无可导出记录')
    return
  }
  const esc = (v: unknown) => `"${String(v ?? '').replace(/"/g, '""')}"`
  const header = ['企业名称', '岗位名称', '城市', '薪资', '当前阶段', '复盘笔记', '最近更新']
    .map(esc)
    .join(',')
  const rows = applications.value.map((a) =>
    [
      a.companyName || '',
      a.jobTitle || '',
      a.city || '',
      a.salaryRaw || '',
      statusLabelMap[a.status] || a.status,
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

async function addSub() {
  if (!subForm.ruleName.trim()) {
    ElMessage.warning('请填写规则名称')
    return
  }
  const created = await createSubscriptionApi({
    ...subForm,
    ruleName: subForm.ruleName.trim()
  })
  subscriptions.value.unshift(created)
  subForm.ruleName = ''
  subForm.targetCities = ''
  subForm.keywords = ''
  subForm.minSalary = undefined
  ElMessage.success('订阅规则已创建，正在同步匹配通知')
  try {
    notifications.value = await listNotificationsApi()
  } catch {
    // ignore
  }
}

async function toggleSubEnabled(sub: SubscriptionRule) {
  if (!sub.id) return
  const next = sub.enabled ? 0 : 1
  await updateSubscriptionApi(sub.id, { ...sub, enabled: next })
  sub.enabled = next
  ElMessage.success(next ? '已启用该订阅规则' : '已暂停该订阅规则')
}

async function removeSub(id: number) {
  await deleteSubscriptionApi(id)
  subscriptions.value = subscriptions.value.filter((s) => s.id !== id)
  ElMessage.success('已删除订阅规则')
}

async function runSubMatchNow(id: number) {
  const res = await matchSubscriptionNowApi(id)
  if (res.createdNotifications > 0) {
    ElMessage.success(`命中 ${res.matchedCount} 岗，新增 ${res.createdNotifications} 条站内通知`)
  } else if (res.matchedCount > 0) {
    ElMessage.info(`共命中 ${res.matchedCount} 岗（相关通知已推送过，未重复发送）`)
  } else {
    ElMessage.info('当前最新在招岗位中暂未命中该规则')
  }
  notifications.value = await listNotificationsApi()
}

async function readOne(item: NotificationItem) {
  if (item.isRead) return
  await markNotificationReadApi(item.id)
  item.isRead = 1
}

async function readAll() {
  if (!unreadCount.value) return
  await markAllNotificationsReadApi()
  notifications.value.forEach((n) => (n.isRead = 1))
  ElMessage.success('已全部标为已读')
}

onMounted(() => {
  loadAll()
  runIpCheck(false)
})

watch(activeTab, async (tab) => {
  if (tab === 'subscriptions') {
    try {
      notifications.value = await listNotificationsApi()
    } catch {
      // ignore
    }
  }
})
</script>

<template>
  <div class="ji-container user-hub">
    <!-- 顶部编辑风个人名片与核心漏斗 KPI -->
    <header class="hub-header">
      <div class="hub-profile">
        <button
          type="button"
          class="hub-av-btn"
          aria-label="更换头像"
          title="前往头像工坊更换头像"
          @click="goSettingsSection('profile')"
        >
          <UserAvatar :avatar="selectedAvatar" :name="userInitial" :size="68" rounded="squircle" />
          <span class="hub-av-overlay" aria-hidden="true">
            <el-icon><EditPen /></el-icon>
          </span>
        </button>

        <div class="hub-info">
          <div class="hub-name-row">
            <h1>{{ displayName }}</h1>
            <span class="hub-role-pill">{{ primaryRoleLabel }}</span>
            <span class="hub-meta-pill">{{ profile?.education || '本科' }} · {{ profile?.graduationYear || 2027 }}届</span>
            <span v-if="manualCity || ipInfo?.city" class="hub-loc-pill">
              <el-icon><Location /></el-icon>
              {{ manualCity || ipInfo?.city }}
            </span>
          </div>

          <p v-if="hasHeaderMeta" class="hub-sub">{{ headerSubtitle }}</p>
          <p v-else class="hub-sub muted">
            尚未完善院校与意向信息，补充后 AI 匹配评分与岗位推送更精准
            <button type="button" class="inline-link-btn" @click="goSettingsSection('profile')">
              去完善 →
            </button>
          </p>

          <div v-if="profile?.skills?.length" class="hub-skills">
            <span v-for="sk in profile.skills.slice(0, 6)" :key="sk">{{ sk }}</span>
            <span v-if="profile.skills.length > 6" class="more">+{{ profile.skills.length - 6 }}</span>
          </div>
        </div>
      </div>

      <div class="hub-kpis-wrap">
        <div class="hub-kpis">
          <button type="button" class="hk-item" @click="activeTab = 'applications'">
            <strong><RollingNumber :value="applications.length" /></strong>
            <span>看板追踪</span>
          </button>
          <button type="button" class="hk-item" @click="activeTab = 'applications'">
            <strong><RollingNumber :value="interviewingCount" /></strong>
            <span>笔试 / 面试</span>
          </button>
          <button type="button" class="hk-item" @click="activeTab = 'applications'">
            <strong class="accent"><RollingNumber :value="offerCount" /></strong>
            <span>斩获 Offer</span>
          </button>
          <button type="button" class="hk-item" @click="activeTab = 'favorites'">
            <strong><RollingNumber :value="favorites.length" /></strong>
            <span>收藏岗位</span>
          </button>
        </div>

        <button
          v-if="completenessPct < 100"
          type="button"
          class="hub-complete-bar"
          @click="goSettingsSection('profile')"
        >
          <span>资料完整度 <b>{{ completenessPct }}%</b></span>
          <i class="hcb-track"><em :style="{ width: `${completenessPct}%` }" /></i>
          <small>完善画像 →</small>
        </button>
      </div>
    </header>

    <!-- 无多余底线堆叠的清爽频道导航行 -->
    <div class="hub-nav-row">
      <SegmentedControl
        v-model="activeTab"
        :options="hubTabOptions"
        aria-label="个人工作台频道切换"
      />
      <div class="hub-nav-actions">
        <button type="button" class="nav-ghost-btn" @click="router.push('/resume')">
          <el-icon><Document /></el-icon>
          <span>简历工坊</span>
        </button>
        <button type="button" class="nav-solid-btn" @click="router.push('/jobs')">
          <span>去逛在招岗位</span>
          <el-icon><ArrowRight /></el-icon>
        </button>
      </div>
    </div>

    <!-- 1. 响应式五列投递进度看板（支持拖拽 + 单指针箭头按钮） -->
    <section v-if="activeTab === 'applications'" class="hub-panel">
      <div class="panel-toolbar">
        <div class="pt-left">
          <div class="search-box">
            <el-icon class="sb-ico"><Search /></el-icon>
            <input
              v-model="kanbanSearch"
              type="text"
              placeholder="搜公司 / 岗位 / 城市..."
              aria-label="筛选看板岗位"
            />
          </div>
          <button
            type="button"
            class="filter-toggle"
            :class="{ active: kanbanOnlyNotes }"
            @click="kanbanOnlyNotes = !kanbanOnlyNotes"
          >
            仅看有复盘笔记
          </button>
        </div>

        <div class="pt-right">
          <MorphButton
            v-if="applications.length"
            :state="csvExportState"
            label="导出 CSV"
            success-label="已导出 CSV"
            size="sm"
            :auto-reset-ms="1800"
            @click="exportApplicationsCsv"
            @reset="csvExportState = 'idle'"
          />
        </div>
      </div>

      <!-- 漏斗分布条 -->
      <div v-if="applications.length" class="funnel-strip">
        <div class="fs-track" role="img" aria-label="各投递阶段岗位分布">
          <span
            v-for="col in kanbanColumns"
            :key="col.key"
            :style="{
              width: `${(rawCountInColumn(col.key) / Math.max(1, applications.length)) * 100}%`,
              background: col.dot
            }"
            :title="`${col.label}：${rawCountInColumn(col.key)} 岗`"
          />
        </div>
        <div class="fs-legend">
          <span v-for="col in kanbanColumns" :key="col.key">
            <i :style="{ background: col.dot }" />
            {{ col.label }} <b>{{ rawCountInColumn(col.key) }}</b>
          </span>
        </div>
      </div>

      <div v-if="applications.length === 0" class="empty-wrap">
        <el-empty description="暂无投递记录，前往岗位详情页点击「加入投递看板」即可追踪进度">
          <el-button type="primary" @click="router.push('/jobs')">浏览在招岗位</el-button>
        </el-empty>
      </div>
      <div v-else-if="filteredApplications.length === 0" class="empty-wrap">
        <el-empty description="当前筛选条件下没有匹配记录">
          <el-button @click="kanbanSearch = ''; kanbanOnlyNotes = false">清空筛选</el-button>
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
            <span class="kb-col-title">
              <i :style="{ background: col.dot }" />
              <strong>{{ col.label }}</strong>
            </span>
            <span class="kb-col-count">{{ appsInColumn(col.key).length }}</span>
          </div>

          <div class="kb-col-body">
            <article
              v-for="app in appsInColumn(col.key)"
              :key="app.id"
              class="kb-card"
              :class="{ dragging: draggingAppId === app.id }"
              draggable="true"
              @dragstart="onDragStart(app.id)"
              @dragend="draggingAppId = null; dragOverCol = ''"
            >
              <strong class="kb-title" @click="router.push(`/jobs/${app.jobId}`)">
                {{ app.jobTitle || '校招岗位' }}
              </strong>
              <div class="kb-meta">
                <span>{{ app.companyName || '招聘单位' }}</span>
                <span>· {{ app.city || '全国' }}</span>
              </div>
              <div v-if="app.salaryRaw" class="kb-sal">{{ app.salaryRaw }}</div>
              <div v-if="app.notes" class="kb-note-preview">{{ app.notes }}</div>

              <div class="kb-foot">
                <div class="kb-foot-left">
                  <button type="button" class="ac-link" @click="openNoteModal(app)">复盘笔记</button>
                  <a
                    v-if="safeExternalUrl(app.applyUrl)"
                    :href="safeExternalUrl(app.applyUrl)"
                    target="_blank"
                    rel="noopener noreferrer"
                    class="kb-ext-link"
                    @click.stop
                  >
                    网申 ↗
                  </a>
                </div>

                <div class="kb-foot-right">
                  <button
                    v-if="colIndexOf(app.status) > 0"
                    type="button"
                    class="kb-step-btn"
                    title="移至上一阶段"
                    aria-label="移至上一阶段"
                    @click="stepAppStage(app, -1)"
                  >
                    <el-icon><ArrowLeft /></el-icon>
                  </button>
                  <button
                    v-if="colIndexOf(app.status) < kanbanColumns.length - 1"
                    type="button"
                    class="kb-step-btn"
                    title="推进至下一阶段"
                    aria-label="推进至下一阶段"
                    @click="stepAppStage(app, 1)"
                  >
                    <el-icon><ArrowRight /></el-icon>
                  </button>
                  <el-dropdown trigger="click" placement="bottom-end">
                    <button type="button" class="kb-more-btn" aria-label="更多操作" title="更多操作">⋯</button>
                    <template #dropdown>
                      <el-dropdown-menu>
                        <el-dropdown-item @click="openNoteModal(app)">
                          <span class="ctx-row"><span>编辑复盘</span><kbd>N</kbd></span>
                        </el-dropdown-item>
                        <el-dropdown-item @click="copyAppBrief(app)">
                          <span class="ctx-row"><span>复制摘要</span><kbd>C</kbd></span>
                        </el-dropdown-item>
                        <el-dropdown-item
                          v-for="target in kanbanColumns.filter((c) => c.key !== app.status)"
                          :key="target.key"
                          @click="changeAppStatus(app, target.key)"
                        >
                          <span class="ctx-row"><span>移至「{{ target.label }}」</span></span>
                        </el-dropdown-item>
                        <el-dropdown-item divided @click="removeApp(app.id)">
                          <span class="ctx-row danger"><span>移除记录</span><kbd>⌫</kbd></span>
                        </el-dropdown-item>
                      </el-dropdown-menu>
                    </template>
                  </el-dropdown>
                </div>
              </div>
            </article>

            <div v-if="appsInColumn(col.key).length === 0" class="kb-col-empty">
              拖拽或点击卡片箭头移入
            </div>
          </div>
        </div>
      </div>

      <el-dialog v-model="noteModalOpen" title="面试复盘笔记与时间记录" width="480px" align-center append-to-body>
        <p v-if="editingApp" class="note-modal-sub">{{ editingApp.companyName }} · {{ editingApp.jobTitle }}</p>
        <el-input
          v-model="editingNoteText"
          type="textarea"
          :rows="5"
          placeholder="记录笔试 / 面试时间、面试官提问要点、复盘总结与后续跟进..."
        />
        <template #footer>
          <el-button @click="noteModalOpen = false">取消</el-button>
          <el-button type="primary" @click="saveAppNote">保存笔记</el-button>
        </template>
      </el-dialog>
    </section>

    <!-- 2. 收藏夹（支持检索与一键加入投递看板） -->
    <section v-else-if="activeTab === 'favorites'" class="hub-panel">
      <div class="panel-toolbar">
        <div class="pt-left">
          <div class="search-box">
            <el-icon class="sb-ico"><Search /></el-icon>
            <input
              v-model="favSearch"
              type="text"
              placeholder="搜收藏的公司 / 岗位 / 城市..."
              aria-label="筛选收藏岗位"
            />
          </div>
        </div>
        <div class="pt-count">共 {{ filteredFavorites.length }} 个收藏</div>
      </div>

      <el-empty v-if="favorites.length === 0" description="暂无收藏岗位，遇到心仪机会可以随时收藏">
        <el-button type="primary" @click="router.push('/jobs')">去探索岗位</el-button>
      </el-empty>
      <el-empty v-else-if="filteredFavorites.length === 0" description="未找到匹配的收藏岗位">
        <el-button @click="favSearch = ''">清空搜索</el-button>
      </el-empty>
      <div v-else class="fav-grid">
        <article v-for="fav in filteredFavorites" :key="fav.id" class="fav-card">
          <div class="fav-top">
            <strong @click="router.push(`/jobs/${fav.id}`)">{{ fav.title }}</strong>
            <span class="fav-sal">{{ fav.salaryRaw || '面议' }}</span>
          </div>
          <div class="fav-comp">{{ fav.companyName }} · {{ fav.city || '全国' }} · {{ fav.recruitBatch || '校招' }}</div>
          <div class="fav-actions">
            <div class="fav-left-btns">
              <button
                type="button"
                class="fav-track-btn"
                :class="{ tracked: trackedJobIds.has(fav.id) }"
                @click="addFavToKanban(fav)"
              >
                <el-icon v-if="trackedJobIds.has(fav.id)"><Check /></el-icon>
                <span>{{ trackedJobIds.has(fav.id) ? '已在看板' : '+ 加入看板' }}</span>
              </button>
              <button type="button" class="ac-link" @click="router.push(`/jobs/${fav.id}`)">详情 →</button>
            </div>
            <button type="button" class="ac-del" @click="removeFav(fav.id)">取消收藏</button>
          </div>
        </article>
      </div>
    </section>

    <!-- 3. 订阅规则与站内消息（现代双栏布局） -->
    <section v-else-if="activeTab === 'subscriptions'" class="sub-inbox-grid">
      <div class="si-card">
        <div class="si-head">
          <div>
            <h3>岗位订阅规则</h3>
            <p>按城市、关键词与起薪自动匹配新核验岗位</p>
          </div>
          <span class="si-count">{{ subscriptions.length }} 条规则</span>
        </div>

        <form class="sub-form-grid" @submit.prevent="addSub">
          <el-input v-model="subForm.ruleName" placeholder="规则名称（如 杭州Java）" />
          <el-input v-model="subForm.targetCities" placeholder="关注城市（逗号分隔）" />
          <el-input v-model="subForm.keywords" placeholder="关键词（如 Java,大模型）" />
          <el-input-number v-model="subForm.minSalary" :min="0" :step="1000" placeholder="最低月薪" style="width: 100%" />
          <el-button type="primary" native-type="submit" class="sub-submit-btn">创建订阅规则</el-button>
        </form>

        <el-empty v-if="subscriptions.length === 0" description="暂无订阅规则" :image-size="56" />
        <div v-else class="sub-list">
          <div v-for="s in subscriptions" :key="s.id" class="sub-item" :class="{ paused: !s.enabled }">
            <div class="sub-info">
              <div class="sub-title-row">
                <strong>{{ s.ruleName }}</strong>
                <span class="sub-state" :class="{ on: s.enabled }">{{ s.enabled ? '运行中' : '已暂停' }}</span>
              </div>
              <p>城市：{{ s.targetCities || '不限' }} · 关键词：{{ s.keywords || '不限' }} · 起薪：{{ s.minSalary || '不限' }}</p>
            </div>
            <div class="sub-ops">
              <el-switch
                :model-value="Boolean(s.enabled)"
                size="small"
                @change="toggleSubEnabled(s)"
              />
              <button type="button" class="ac-link" @click="runSubMatchNow(s.id!)">立即匹配</button>
              <button type="button" class="ac-del" @click="removeSub(s.id!)">删除</button>
            </div>
          </div>
        </div>
      </div>

      <div class="si-card">
        <div class="si-head">
          <div>
            <h3>站内消息通知</h3>
            <p>{{ unreadCount ? `${unreadCount} 条未读提醒` : '全部消息已处理完毕' }}</p>
          </div>
          <div class="notif-tools">
            <div class="mini-filter">
              <button type="button" :class="{ active: notifFilter === 'all' }" @click="notifFilter = 'all'">全部</button>
              <button type="button" :class="{ active: notifFilter === 'unread' }" @click="notifFilter = 'unread'">
                未读
              </button>
            </div>
            <el-button size="small" :disabled="!unreadCount" @click="readAll">全部已读</el-button>
          </div>
        </div>

        <el-empty
          v-if="filteredNotifications.length === 0"
          :description="notifFilter === 'unread' ? '没有未读消息' : '暂无站内通知'"
          :image-size="56"
        />
        <div v-else class="notif-list">
          <article
            v-for="n in filteredNotifications"
            :key="n.id"
            class="notif-item"
            :class="{ unread: !n.isRead }"
            @click="readOne(n)"
          >
            <div class="ni-top">
              <strong>{{ n.title }}</strong>
              <span class="ni-time">{{ formatDateTime(n.createdAt) }}</span>
            </div>
            <p>{{ n.content }}</p>
          </article>
        </div>
      </div>
    </section>

    <!-- 4. 现代 SaaS 左侧栏个人设置工作台 -->
    <section v-else class="settings-layout">
      <aside class="settings-rail">
        <nav class="rail-nav" aria-label="个人设置分组">
          <button
            v-for="item in settingsNav"
            :key="item.key"
            type="button"
            class="rail-item"
            :class="{ active: settingsSection === item.key }"
            @click="settingsSection = item.key"
          >
            <el-icon class="rail-ico"><component :is="item.icon" /></el-icon>
            <div class="rail-copy">
              <strong>{{ item.label }}</strong>
              <small>{{ item.desc }}</small>
            </div>
          </button>
        </nav>

        <div class="rail-completeness">
          <div class="rc-top">
            <span>画像完整度</span>
            <strong>{{ completenessPct }}%</strong>
          </div>
          <div class="rc-track"><i :style="{ width: `${completenessPct}%` }" /></div>
          <div class="rc-list">
            <button
              v-for="it in completenessItems"
              :key="it.label"
              type="button"
              class="rc-pill"
              :class="{ ok: it.ok }"
              @click="settingsSection = it.section"
            >
              <el-icon v-if="it.ok"><Check /></el-icon>
              <span>{{ it.label }}</span>
            </button>
          </div>
        </div>
      </aside>

      <div class="settings-stage">
        <!-- 子面板 A：资料与头像 -->
        <template v-if="settingsSection === 'profile'">
          <div class="set-card">
            <div class="set-head">
              <div>
                <span class="set-eyebrow">AVATAR STUDIO</span>
                <h3>个性化头像（{{ AVATAR_PRESETS.length }} 款风格）</h3>
                <p>点击任意头像即时切换并自动同步顶部导航与社区名片</p>
              </div>
              <button type="button" class="outline-mini-btn" :disabled="avatarSaving" @click="randomizeAvatar">
                <el-icon><MagicStick /></el-icon>
                <span>随机换一个</span>
              </button>
            </div>

            <div class="av-studio">
              <div class="av-preview-box">
                <UserAvatar :avatar="selectedAvatar" :name="userInitial" :size="76" rounded="squircle" />
                <strong>{{ currentAvatarPreset?.label || '默认头像' }}</strong>
                <small>{{ currentAvatarPreset?.group || '个性预设' }}</small>
              </div>

              <div class="av-picker">
                <div class="av-group-tabs" role="tablist" aria-label="头像风格分组">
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
                    <i v-if="selectedAvatar === av.id" class="av-check">
                      <el-icon><Check /></el-icon>
                    </i>
                  </button>
                </div>
              </div>
            </div>
          </div>

          <div class="set-card">
            <div class="set-head">
              <div>
                <span class="set-eyebrow">PROFILE &amp; SKILLS</span>
                <h3>基本资料与技能画像</h3>
                <p>完善院校、专业与技能栈后，AI 匹配评分与岗位推荐将显著更精准</p>
              </div>
              <span v-if="profileDirty" class="dirty-pill">有未保存修改</span>
            </div>

            <el-form label-position="top" class="clean-form">
              <el-row :gutter="16">
                <el-col :xs="24" :sm="12">
                  <el-form-item label="显示昵称">
                    <el-input v-model="profileForm.nickname" placeholder="展示在导航栏与社区" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="真实姓名（选填）">
                    <el-input v-model="profileForm.realName" placeholder="用于简历导出" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="联系邮箱">
                    <el-input v-model="profileForm.email" placeholder="接收投递与找回密码验证码" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="手机号">
                    <el-input v-model="profileForm.phone" placeholder="服务端脱敏展示，修改时填完整号码" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="毕业院校">
                    <el-input v-model="profileForm.school" placeholder="如 浙江大学" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="所学专业">
                    <el-input v-model="profileForm.major" placeholder="如 计算机科学与技术" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="最高学历">
                    <el-select v-model="profileForm.education" style="width: 100%">
                      <el-option v-for="e in ['大专', '本科', '硕士', '博士']" :key="e" :label="e" :value="e" />
                    </el-select>
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="毕业届别">
                    <el-input-number v-model="profileForm.graduationYear" :min="2024" :max="2032" style="width: 100%" />
                  </el-form-item>
                </el-col>
                <el-col :span="24">
                  <el-form-item label="核心技能标签（回车批量添加，或点选下方热门技能）">
                    <div class="tag-editor-wrap">
                      <SpringTagInput
                        v-model="profileForm.skills"
                        placeholder="如 Java, Vue, 大模型"
                        add-label="添加技能"
                        :max="24"
                      />
                    </div>
                    <div class="chip-pool">
                      <button
                        v-for="sk in popularSkills"
                        :key="sk"
                        type="button"
                        class="pool-chip"
                        :class="{ active: profileForm.skills.some((x) => x.toLowerCase() === sk.toLowerCase()) }"
                        @click="toggleArrayItem(profileForm.skills, sk, true)"
                      >
                        {{ sk }}
                      </button>
                    </div>
                  </el-form-item>
                </el-col>
              </el-row>
            </el-form>

            <!-- 关联简历快照行 -->
            <div class="resume-link-row">
              <div>
                <strong>在线简历附件</strong>
                <span>
                  {{
                    profile?.resumeFileName
                      ? `已上传：${profile.resumeFileName}`
                      : profile?.hasResumeText
                        ? '已保存简历文本，可用于 AI 诊断'
                        : '暂未上传简历，前往简历工坊完善即可一键诊断'
                  }}
                </span>
              </div>
              <button type="button" class="outline-mini-btn" @click="router.push('/resume')">
                <span>前往简历工坊</span>
                <el-icon><ArrowRight /></el-icon>
              </button>
            </div>

            <div class="save-bar" :class="{ dirty: profileDirty }">
              <span>{{ profileDirty ? '检测到尚未保存的资料修改' : '资料已与云端同步' }}</span>
              <div class="sb-btns">
                <el-button v-if="profileDirty" @click="resetProfileForm">放弃更改</el-button>
                <el-button type="primary" :loading="profileSaving" @click="saveProfile">保存个人资料</el-button>
              </div>
            </div>
          </div>
        </template>

        <!-- 子面板 B：求职偏好 -->
        <template v-else-if="settingsSection === 'preferences'">
          <div class="set-card">
            <div class="set-head">
              <div>
                <span class="set-eyebrow">JOB PREFERENCES</span>
                <h3>求职意向与薪酬区间</h3>
                <p>影响 AI 岗位推荐权重、个人工作台展示以及匹配诊断评分</p>
              </div>
              <span v-if="prefDirty" class="dirty-pill">有未保存修改</span>
            </div>

            <div class="pref-section">
              <label class="pref-label">意向工作城市</label>
              <div class="tag-editor-wrap">
                <SpringTagInput
                  v-model="prefForm.targetCities"
                  placeholder="输入城市后回车"
                  add-label="添加城市"
                  :max="12"
                />
              </div>
              <div class="chip-pool">
                <button
                  v-for="c in popularCities"
                  :key="c"
                  type="button"
                  class="pool-chip"
                  :class="{ active: prefForm.targetCities.includes(c) }"
                  @click="toggleArrayItem(prefForm.targetCities, c)"
                >
                  {{ c }}
                </button>
              </div>
            </div>

            <div class="pref-section">
              <label class="pref-label">意向岗位方向</label>
              <div class="tag-editor-wrap">
                <SpringTagInput
                  v-model="prefForm.targetCategories"
                  placeholder="如 后端开发, 产品经理"
                  add-label="添加方向"
                  :max="10"
                />
              </div>
              <div class="chip-pool">
                <button
                  v-for="cat in popularCategories"
                  :key="cat"
                  type="button"
                  class="pool-chip"
                  :class="{ active: prefForm.targetCategories.includes(cat) }"
                  @click="toggleArrayItem(prefForm.targetCategories, cat)"
                >
                  {{ cat }}
                </button>
              </div>
            </div>

            <div class="pref-section">
              <label class="pref-label">目标招聘批次</label>
              <div class="batch-grid">
                <button
                  v-for="b in batchOptions"
                  :key="b"
                  type="button"
                  class="batch-card"
                  :class="{ active: prefForm.recruitBatch === b }"
                  @click="prefForm.recruitBatch = b"
                >
                  <strong>{{ b }}</strong>
                  <i v-if="prefForm.recruitBatch === b"><el-icon><Check /></el-icon></i>
                </button>
              </div>
            </div>

            <div class="pref-section">
              <div class="salary-head">
                <label class="pref-label">期望月薪区间（元 / 月）</label>
                <span class="salary-preview" :class="{ invalid: salaryInvalid }">{{ salarySummary }}</span>
              </div>
              <el-slider
                v-model="salarySlider"
                range
                :min="0"
                :max="50000"
                :step="1000"
                class="salary-slider"
              />
              <div class="salary-inputs">
                <div>
                  <small>最低月薪</small>
                  <el-input-number v-model="prefForm.expectedSalaryMin" :min="0" :max="200000" :step="1000" style="width: 100%" />
                </div>
                <span class="sal-dash">—</span>
                <div>
                  <small>最高月薪</small>
                  <el-input-number v-model="prefForm.expectedSalaryMax" :min="0" :max="200000" :step="1000" style="width: 100%" />
                </div>
              </div>
            </div>

            <div class="save-bar" :class="{ dirty: prefDirty }">
              <span>{{ prefDirty ? '检测到尚未保存的偏好修改' : '求职偏好已与云端同步' }}</span>
              <div class="sb-btns">
                <el-button v-if="prefDirty" @click="resetPrefForm">放弃更改</el-button>
                <el-button type="primary" :loading="prefSaving" :disabled="salaryInvalid" @click="savePreference">
                  保存求职偏好
                </el-button>
              </div>
            </div>
          </div>
        </template>

        <!-- 子面板 C：定位与网络 -->
        <template v-else-if="settingsSection === 'network'">
          <div class="set-card ip-terminal-card">
            <div class="set-head dark">
              <div>
                <span class="set-eyebrow warm">NETWORK &amp; GEOLOCATION</span>
                <h3>当前出口 IP 与地理定位</h3>
                <p>用于自动识别所在城市并优先推送附近在招机会（仅保存在当前浏览器）</p>
              </div>
              <button type="button" class="ip-refresh-btn" :disabled="ipLoading" @click="runIpCheck(true)">
                <el-icon><Refresh /></el-icon>
                <span>{{ ipLoading ? '探测中…' : '重新检测' }}</span>
              </button>
            </div>

            <div class="ip-kv-grid">
              <div><span>出口公网 IP</span><code>{{ ipInfo?.ip || '检测中…' }}</code></div>
              <div>
                <span>归属省市</span>
                <strong>{{ ipInfo ? `${ipInfo.province || ''} ${ipInfo.city || '未知'}`.trim() : '—' }}</strong>
              </div>
              <div><span>网络运营商</span><strong>{{ ipInfo?.isp || '—' }}</strong></div>
              <div><span>组织 / ASN</span><strong>{{ ipInfo?.asn || ipInfo?.org || '—' }}</strong></div>
              <div v-if="ipInfo?.lng && ipInfo?.lat">
                <span>参考经纬度</span>
                <strong>{{ ipInfo.lng.toFixed(4) }}°E, {{ ipInfo.lat.toFixed(4) }}°N</strong>
              </div>
              <div><span>探测数据源</span><strong>{{ ipInfo?.source || '—' }}</strong></div>
            </div>

            <button
              v-if="ipInfo?.city"
              type="button"
              class="ip-jump-btn"
              @click="router.push({ path: '/jobs', query: { city: manualCity || ipInfo.city } })"
            >
              浏览「{{ manualCity || ipInfo.city }}」附近在招岗位 →
            </button>
          </div>

          <div class="set-card">
            <div class="set-head">
              <div>
                <span class="set-eyebrow">LOCAL OVERRIDE</span>
                <h3>默认附近推荐城市</h3>
                <p>如果正在使用代理或异地网络，可在此锁定首页「附近在招推荐」的目标城市（立即生效）</p>
              </div>
            </div>

            <div class="override-row">
              <button
                type="button"
                class="pool-chip"
                :class="{ active: !manualCity }"
                @click="applyManualCity('')"
              >
                跟随 IP 自动识别（{{ ipInfo?.city || '检测中' }}）
              </button>
              <button
                v-for="c in popularCities"
                :key="c"
                type="button"
                class="pool-chip"
                :class="{ active: manualCity === c }"
                @click="applyManualCity(c)"
              >
                {{ c }}
              </button>
            </div>
          </div>
        </template>

        <!-- 子面板 D：账号与安全 -->
        <template v-else>
          <div class="set-card">
            <div class="set-head">
              <div>
                <span class="set-eyebrow">ACCOUNT OVERVIEW</span>
                <h3>账号信息与权限角色</h3>
                <p>查看登录账号、授权角色与绑定联系方式</p>
              </div>
            </div>

            <div class="account-meta-grid">
              <div><span>登录用户名</span><strong>@{{ profile?.username || authStore.user?.username }}</strong></div>
              <div><span>账号编号</span><strong>#{{ profile?.userId || authStore.user?.userId }}</strong></div>
              <div><span>当前权限角色</span><strong>{{ primaryRoleLabel }}</strong></div>
              <div><span>绑定邮箱</span><strong>{{ profile?.email || '未绑定' }}</strong></div>
            </div>
          </div>

          <div class="set-card">
            <div class="set-head">
              <div>
                <span class="set-eyebrow">PASSWORD &amp; SECURITY</span>
                <h3>修改登录密码</h3>
                <p>建议使用字母、数字与符号组合的强密码，修改后立即生效</p>
              </div>
            </div>

            <el-form label-position="top" class="clean-form pwd-form">
              <el-form-item label="原密码">
                <el-input v-model="pwdForm.oldPassword" type="password" show-password placeholder="请输入当前密码" />
              </el-form-item>
              <el-row :gutter="16">
                <el-col :xs="24" :sm="12">
                  <el-form-item label="新密码">
                    <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="6–64 位字符" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="确认新密码">
                    <el-input v-model="pwdForm.confirmPassword" type="password" show-password placeholder="再次输入新密码" />
                  </el-form-item>
                </el-col>
              </el-row>

              <div class="pwd-strength-box">
                <div class="psb-head">
                  <span>密码强度</span>
                  <strong :style="{ color: pwdStrength.color }">{{ pwdStrength.label }}</strong>
                </div>
                <div class="psb-bars">
                  <i
                    v-for="idx in 4"
                    :key="idx"
                    :style="{
                      background: idx <= pwdStrength.score ? pwdStrength.color : 'var(--ji-surface-muted)'
                    }"
                  />
                </div>
                <div class="psb-rules">
                  <span v-for="r in pwdRules" :key="r.label" :class="{ ok: r.ok }">
                    <el-icon v-if="r.ok"><Check /></el-icon>
                    {{ r.label }}
                  </span>
                </div>
              </div>

              <div class="pwd-submit-row">
                <el-button
                  type="primary"
                  :loading="pwdSaving"
                  :disabled="!canSubmitPassword"
                  @click="savePassword"
                >
                  确认修改密码
                </el-button>
              </div>
            </el-form>
          </div>

          <div class="set-card danger-card">
            <div class="danger-row">
              <div>
                <strong>退出当前会话</strong>
                <p>清理当前浏览器的登录令牌与缓存凭证，重新登录后可恢复云端工作台</p>
              </div>
              <button type="button" class="danger-outline-btn" @click="handleSignOut">
                <el-icon><SwitchButton /></el-icon>
                <span>退出登录</span>
              </button>
            </div>
          </div>
        </template>
      </div>
    </section>
  </div>
</template>

<style scoped>
.user-hub {
  padding-top: 26px;
  padding-bottom: 56px;
}

/* 顶部编辑风名片 */
.hub-header {
  background: var(--ji-surface);
  border-radius: 12px;
  border: 1px solid var(--ji-border);
  padding: 26px 30px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 28px;
  flex-wrap: wrap;
  margin-bottom: 20px;
}
.hub-profile {
  display: flex;
  align-items: center;
  gap: 18px;
  min-width: 0;
  flex: 1;
}
.hub-av-btn {
  position: relative;
  padding: 0;
  border: 0;
  background: transparent;
  cursor: pointer;
  flex-shrink: 0;
  border-radius: 16px;
  overflow: hidden;
  display: inline-flex;
}
.hub-av-overlay {
  position: absolute;
  inset: 0;
  background: rgba(20, 20, 19, 0.56);
  color: #faf9f5;
  font-size: 18px;
  display: grid;
  place-items: center;
  opacity: 0;
  transition: opacity 0.16s ease;
}
.hub-av-btn:hover .hub-av-overlay,
.hub-av-btn:focus-visible .hub-av-overlay {
  opacity: 1;
}
.hub-info {
  min-width: 0;
}
.hub-name-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}
.hub-name-row h1 {
  margin: 0;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  font-weight: 500;
  letter-spacing: -0.025em;
  color: var(--ji-ink);
  line-height: 1.15;
}
.hub-role-pill {
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--ji-ink);
  color: #faf9f5;
}
.hub-meta-pill {
  font-size: 12px;
  font-weight: 500;
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
}
.hub-loc-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
}
.hub-sub {
  margin: 0 0 8px;
  font-size: 13.5px;
  color: var(--ji-text-secondary);
}
.hub-sub.muted {
  color: var(--ji-text-tertiary);
}
.inline-link-btn {
  border: 0;
  background: transparent;
  padding: 0 0 0 6px;
  color: var(--ji-accent-dark);
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.inline-link-btn:hover {
  text-decoration: underline;
}
.hub-skills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.hub-skills span {
  font-size: 11.5px;
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  color: var(--ji-ink);
}
.hub-skills span.more {
  color: var(--ji-text-tertiary);
}

.hub-kpis-wrap {
  display: flex;
  flex-direction: column;
  gap: 10px;
  flex-shrink: 0;
}
.hub-kpis {
  display: grid;
  grid-template-columns: repeat(4, minmax(84px, auto));
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  border-radius: 10px;
  overflow: hidden;
}
.hk-item {
  border: 0;
  border-right: 1px solid var(--ji-border);
  background: transparent;
  padding: 13px 18px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease;
}
.hk-item:last-child {
  border-right: 0;
}
.hk-item:hover {
  background: var(--ji-surface-soft);
}
.hk-item strong {
  display: block;
  font-family: var(--ji-font-mono);
  font-size: 24px;
  font-weight: 600;
  line-height: 1.1;
  color: var(--ji-ink);
  font-variant-numeric: tabular-nums;
  margin-bottom: 3px;
}
.hk-item strong.accent {
  color: var(--ji-emerald);
}
.hk-item span {
  font-size: 12px;
  color: var(--ji-text-secondary);
  white-space: nowrap;
}

.hub-complete-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 7px 12px;
  border-radius: 7px;
  border: 1px dashed var(--ji-border-strong);
  background: transparent;
  font-size: 12px;
  color: var(--ji-text-secondary);
  cursor: pointer;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.hub-complete-bar:hover {
  border-color: var(--ji-accent);
  background: var(--ji-accent-soft);
}
.hub-complete-bar b {
  color: var(--ji-ink);
  font-family: var(--ji-font-mono);
}
.hcb-track {
  flex: 1;
  height: 4px;
  border-radius: 2px;
  background: var(--ji-surface-muted);
  overflow: hidden;
  display: block;
}
.hcb-track em {
  display: block;
  height: 100%;
  background: var(--ji-accent);
  transition: width 0.25s ease;
}
.hub-complete-bar small {
  color: var(--ji-accent-dark);
  font-weight: 600;
  white-space: nowrap;
}

/* 顶部频道行 */
.hub-nav-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 20px;
}
.hub-nav-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.nav-ghost-btn,
.nav-solid-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 14px;
  border-radius: 7px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}
.nav-ghost-btn {
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-surface);
  color: var(--ji-ink);
}
.nav-ghost-btn:hover {
  background: var(--ji-surface-soft);
  border-color: var(--ji-ink);
}
.nav-solid-btn {
  border: 1px solid var(--ji-ink);
  background: var(--ji-ink);
  color: #faf9f5;
}
.nav-solid-btn:hover {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
}

/* 通用面板 */
.hub-panel {
  background: var(--ji-surface);
  border-radius: 12px;
  border: 1px solid var(--ji-border);
  padding: 22px 24px;
}
.panel-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}
.pt-left {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.pt-count {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}
.search-box {
  position: relative;
  display: flex;
  align-items: center;
  width: 248px;
}
.sb-ico {
  position: absolute;
  left: 11px;
  color: var(--ji-text-tertiary);
  font-size: 14px;
  pointer-events: none;
}
.search-box input {
  width: 100%;
  height: 34px;
  padding: 0 12px 0 33px;
  border-radius: 7px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 13px;
  outline: none;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}
.search-box input:focus {
  border-color: var(--ji-ink);
  background: #ffffff;
}
.filter-toggle {
  height: 34px;
  padding: 0 12px;
  border-radius: 7px;
  border: 1px solid var(--ji-border-strong);
  background: #ffffff;
  color: var(--ji-text-secondary);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}
.filter-toggle.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}

/* 阶段漏斗条 */
.funnel-strip {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  padding: 10px 14px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  margin-bottom: 16px;
}
.fs-track {
  flex: 1;
  min-width: 160px;
  height: 6px;
  border-radius: 3px;
  background: var(--ji-surface-muted);
  display: flex;
  overflow: hidden;
  gap: 2px;
}
.fs-track span {
  display: block;
  height: 100%;
  transition: width 0.3s ease;
}
.fs-legend {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--ji-text-secondary);
}
.fs-legend span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.fs-legend i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}
.fs-legend b {
  font-family: var(--ji-font-mono);
  color: var(--ji-ink);
}

/* 响应式五列看板 */
.kanban-board {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
}
.kb-col {
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  border-radius: 9px;
  min-height: 300px;
  display: flex;
  flex-direction: column;
  min-width: 0;
  transition: border-color 0.16s ease, background-color 0.16s ease, box-shadow 0.16s ease;
}
.kb-col.over {
  border-color: var(--ji-accent);
  background: var(--ji-accent-soft);
  box-shadow: 0 0 0 2px rgba(201, 100, 66, 0.16);
}
.kb-col-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 11px 12px;
  border-bottom: 1px solid var(--ji-border);
  font-size: 13px;
  color: var(--ji-ink);
}
.kb-col-title {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}
.kb-col-title i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}
.kb-col-count {
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  padding: 1px 6px;
  border-radius: 4px;
}
.kb-col-body {
  padding: 9px;
  display: flex;
  flex-direction: column;
  gap: 9px;
  flex: 1;
}
.kb-col-empty {
  margin: auto 0;
  padding: 20px 8px;
  text-align: center;
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.kb-card {
  padding: 12px 13px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
  cursor: grab;
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  transition: border-color 0.16s ease, transform 0.16s var(--ji-ease-out), box-shadow 0.16s ease;
}
.kb-card:hover {
  border-color: rgba(20, 20, 19, 0.24);
  transform: translateY(-1px);
  box-shadow: var(--ji-shadow-hover);
}
.kb-card.dragging {
  opacity: 0.45;
  border-style: dashed;
  border-color: var(--ji-accent);
}
.kb-card:active {
  cursor: grabbing;
}
.kb-title {
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--ji-ink);
  cursor: pointer;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.kb-title:hover {
  color: var(--ji-accent);
}
.kb-meta {
  font-size: 12px;
  color: var(--ji-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.kb-sal {
  align-self: flex-start;
  font-family: var(--ji-font-mono);
  font-size: 11.5px;
  font-weight: 600;
  color: var(--ji-accent-dark);
  background: var(--ji-accent-soft);
  padding: 1px 6px;
  border-radius: 4px;
}
.kb-note-preview {
  font-size: 12px;
  color: var(--ji-text-secondary);
  background: var(--ji-bg);
  border-left: 2px solid var(--ji-accent);
  padding: 5px 8px;
  border-radius: 0 4px 4px 0;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.kb-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 6px;
  margin-top: 2px;
  padding-top: 7px;
  border-top: 1px solid var(--ji-border);
}
.kb-foot-left,
.kb-foot-right {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.ac-link {
  border: 0;
  background: transparent;
  padding: 0;
  color: var(--ji-ink);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.ac-link:hover {
  color: var(--ji-accent);
}
.ac-del {
  border: 0;
  background: transparent;
  padding: 0;
  color: #b91c1c;
  font-size: 12px;
  cursor: pointer;
}
.kb-ext-link {
  font-size: 12px;
  color: var(--ji-accent-dark);
  font-weight: 600;
  margin-left: 6px;
}
.kb-step-btn,
.kb-more-btn {
  width: 24px;
  height: 24px;
  border-radius: 5px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--ji-text-tertiary);
  font-size: 12px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.14s ease, color 0.14s ease, border-color 0.14s ease;
}
.kb-step-btn:hover,
.kb-more-btn:hover {
  background: var(--ji-bg);
  border-color: var(--ji-border);
  color: var(--ji-ink);
}
.ctx-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-width: 124px;
  font-size: 12.5px;
}
.ctx-row kbd {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  padding: 1px 5px;
  border-radius: 4px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  color: var(--ji-text-tertiary);
}
.ctx-row.danger {
  color: #b91c1c;
}
.note-modal-sub {
  margin: 0 0 10px;
  font-size: 13px;
  color: var(--ji-text-secondary);
}

/* 收藏夹 */
.fav-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}
.fav-card {
  padding: 18px 20px;
  border-radius: 9px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
  transition: border-color 0.16s ease, background-color 0.16s ease;
}
.fav-card:hover {
  background: #ffffff;
  border-color: rgba(20, 20, 19, 0.24);
}
.fav-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 10px;
}
.fav-top strong {
  font-size: 15px;
  color: var(--ji-ink);
  cursor: pointer;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.fav-top strong:hover {
  color: var(--ji-accent);
}
.fav-sal {
  font-family: var(--ji-font-mono);
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ji-accent);
  white-space: nowrap;
}
.fav-comp {
  font-size: 13px;
  color: var(--ji-text-secondary);
}
.fav-actions {
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.fav-left-btns {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}
.fav-track-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 28px;
  padding: 0 10px;
  border-radius: 5px;
  border: 1px solid var(--ji-ink);
  background: var(--ji-ink);
  color: #faf9f5;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.fav-track-btn:hover {
  background: var(--ji-accent);
  border-color: var(--ji-accent);
}
.fav-track-btn.tracked {
  background: var(--ji-surface);
  border-color: var(--ji-emerald);
  color: var(--ji-emerald);
}

/* 订阅与消息双栏 */
.sub-inbox-grid {
  display: grid;
  grid-template-columns: 1.05fr 0.95fr;
  gap: 18px;
  align-items: start;
}
.si-card {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 12px;
  padding: 22px 24px;
}
.si-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}
.si-head h3 {
  margin: 0 0 3px;
  font-size: 16.5px;
  font-weight: 600;
  color: var(--ji-ink);
}
.si-head p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}
.si-count {
  font-family: var(--ji-font-mono);
  font-size: 12px;
  color: var(--ji-text-secondary);
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  padding: 2px 8px;
  border-radius: 4px;
}
.sub-form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  padding: 14px;
  border-radius: 9px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  margin-bottom: 16px;
}
.sub-submit-btn {
  grid-column: 1 / -1;
}
.sub-list,
.notif-list {
  display: flex;
  flex-direction: column;
  gap: 9px;
}
.sub-item {
  padding: 13px 15px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.sub-item.paused {
  opacity: 0.72;
}
.sub-info {
  min-width: 0;
}
.sub-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 3px;
}
.sub-title-row strong {
  font-size: 14px;
  color: var(--ji-ink);
}
.sub-state {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--ji-surface-muted);
  color: var(--ji-text-tertiary);
}
.sub-state.on {
  background: rgba(43, 107, 86, 0.12);
  color: var(--ji-emerald);
}
.sub-info p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}
.sub-ops {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}
.notif-tools {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.mini-filter {
  display: inline-flex;
  padding: 2px;
  border-radius: 6px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
}
.mini-filter button {
  border: 0;
  background: transparent;
  padding: 4px 9px;
  border-radius: 4px;
  font-size: 12px;
  color: var(--ji-text-secondary);
  cursor: pointer;
}
.mini-filter button.active {
  background: #ffffff;
  color: var(--ji-ink);
  font-weight: 600;
}
.notif-item {
  padding: 13px 15px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  cursor: pointer;
  transition: border-color 0.14s ease;
}
.notif-item:hover {
  border-color: var(--ji-border-strong);
}
.notif-item.unread {
  border-left: 3px solid var(--ji-accent);
  background: #fffdfb;
}
.ni-top {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 4px;
}
.ni-top strong {
  font-size: 13.5px;
  color: var(--ji-ink);
}
.ni-time {
  font-family: var(--ji-font-mono);
  font-size: 11px;
  color: var(--ji-text-tertiary);
  white-space: nowrap;
}
.notif-item p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  line-height: 1.55;
}

/* 现代左侧栏个人设置工作台 */
.settings-layout {
  display: grid;
  grid-template-columns: 244px minmax(0, 1fr);
  gap: 22px;
  align-items: start;
}
.settings-rail {
  position: sticky;
  top: 84px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.rail-nav {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 12px;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.rail-item {
  width: 100%;
  display: flex;
  align-items: flex-start;
  gap: 11px;
  padding: 11px 12px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  color: var(--ji-text-secondary);
  transition: background-color 0.14s ease, color 0.14s ease;
}
.rail-item:hover {
  background: var(--ji-bg);
  color: var(--ji-ink);
}
.rail-item.active {
  background: var(--ji-ink);
  color: #faf9f5;
}
.rail-ico {
  margin-top: 2px;
  font-size: 15px;
  flex-shrink: 0;
}
.rail-copy strong {
  display: block;
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.3;
}
.rail-copy small {
  display: block;
  font-size: 11.5px;
  opacity: 0.72;
  margin-top: 2px;
  line-height: 1.35;
}

.rail-completeness {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 12px;
  padding: 16px;
}
.rc-top {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  margin-bottom: 8px;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}
.rc-top strong {
  font-family: var(--ji-font-mono);
  font-size: 20px;
  color: var(--ji-accent);
}
.rc-track {
  height: 5px;
  border-radius: 3px;
  background: var(--ji-surface-soft);
  overflow: hidden;
  margin-bottom: 12px;
}
.rc-track i {
  display: block;
  height: 100%;
  background: var(--ji-accent);
  transition: width 0.25s ease;
}
.rc-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.rc-pill {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 2px 7px;
  border-radius: 4px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-text-tertiary);
  font-size: 11.5px;
  cursor: pointer;
}
.rc-pill.ok {
  border-color: rgba(43, 107, 86, 0.28);
  background: rgba(43, 107, 86, 0.08);
  color: var(--ji-emerald);
}

.settings-stage {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}
.set-card {
  background: var(--ji-surface);
  border: 1px solid var(--ji-border);
  border-radius: 12px;
  padding: 24px 26px;
}
.set-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 14px;
  flex-wrap: wrap;
  margin-bottom: 20px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--ji-border);
}
.set-head.dark {
  border-bottom-color: rgba(250, 249, 245, 0.12);
}
.set-eyebrow {
  display: block;
  font-family: var(--ji-font-mono);
  font-size: 10.5px;
  font-weight: 600;
  letter-spacing: 0.12em;
  color: var(--ji-accent);
  margin-bottom: 4px;
}
.set-eyebrow.warm {
  color: #f4b084;
}
.set-head h3 {
  margin: 0 0 4px;
  font-family: var(--ji-font-serif);
  font-size: 21px;
  font-weight: 500;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.set-head p {
  margin: 0;
  font-size: 13px;
  color: var(--ji-text-secondary);
}
.set-head.dark h3 {
  color: #faf9f5;
}
.set-head.dark p {
  color: #b7b5ad;
}
.dirty-pill {
  font-size: 11.5px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 4px;
  background: var(--ji-accent-soft);
  color: var(--ji-accent-dark);
}
.outline-mini-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 12px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}
.outline-mini-btn:hover {
  border-color: var(--ji-ink);
  background: var(--ji-surface-soft);
}

/* 头像工坊 */
.av-studio {
  display: flex;
  gap: 24px;
  align-items: flex-start;
  flex-wrap: wrap;
}
.av-preview-box {
  width: 128px;
  padding: 18px 12px;
  border-radius: 10px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
.av-preview-box strong {
  font-size: 13px;
  color: var(--ji-ink);
}
.av-preview-box small {
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
}
.av-picker {
  flex: 1;
  min-width: 260px;
}
.av-group-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 14px;
}
.av-gtab {
  padding: 5px 11px;
  border-radius: 5px;
  border: 1px solid var(--ji-border);
  background: transparent;
  color: var(--ji-text-secondary);
  font-size: 12.5px;
  cursor: pointer;
}
.av-gtab:hover {
  color: var(--ji-ink);
  border-color: var(--ji-border-strong);
}
.av-gtab.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}
.av-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}
.av-option {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 11px 6px;
  border-radius: 9px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  cursor: pointer;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}
.av-option:hover {
  border-color: var(--ji-border-strong);
  background: #ffffff;
}
.av-option.selected {
  border-color: var(--ji-accent);
  background: var(--ji-accent-soft);
}
.av-option span {
  font-size: 12px;
  color: var(--ji-text-secondary);
}
.av-check {
  position: absolute;
  top: 5px;
  right: 5px;
  width: 17px;
  height: 17px;
  border-radius: 4px;
  background: var(--ji-accent);
  color: #ffffff;
  font-size: 11px;
  display: grid;
  place-items: center;
  font-style: normal;
}

/* 标签输入与快捷芯片 */
.tag-editor-wrap {
  width: 100%;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
}
.chip-pool {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}
.pool-chip {
  padding: 4px 10px;
  border-radius: 5px;
  border: 1px solid var(--ji-border);
  background: var(--ji-surface);
  color: var(--ji-text-secondary);
  font-size: 12.5px;
  cursor: pointer;
  transition: border-color 0.14s ease, color 0.14s ease, background-color 0.14s ease;
}
.pool-chip:hover {
  border-color: var(--ji-ink);
  color: var(--ji-ink);
}
.pool-chip.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}

.resume-link-row {
  margin-top: 8px;
  padding: 14px 16px;
  border-radius: 9px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.resume-link-row strong {
  display: block;
  font-size: 13.5px;
  color: var(--ji-ink);
  margin-bottom: 2px;
}
.resume-link-row span {
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}

.save-bar {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--ji-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}
.save-bar.dirty {
  color: var(--ji-accent-dark);
  font-weight: 500;
}
.sb-btns {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

/* 偏好面板 */
.pref-section {
  margin-bottom: 22px;
}
.pref-label {
  display: block;
  font-size: 13px;
  font-weight: 600;
  color: var(--ji-ink);
  margin-bottom: 9px;
}
.batch-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}
.batch-card {
  position: relative;
  padding: 13px 14px;
  border-radius: 8px;
  border: 1px solid var(--ji-border);
  background: var(--ji-bg);
  color: var(--ji-text-secondary);
  text-align: left;
  cursor: pointer;
  display: flex;
  justify-content: space-between;
  align-items: center;
  transition: border-color 0.14s ease, color 0.14s ease, background-color 0.14s ease;
}
.batch-card:hover {
  border-color: var(--ji-border-strong);
  color: var(--ji-ink);
}
.batch-card.active {
  background: var(--ji-ink);
  border-color: var(--ji-ink);
  color: #faf9f5;
}
.batch-card i {
  font-style: normal;
  display: inline-flex;
}
.salary-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 10px;
  flex-wrap: wrap;
}
.salary-preview {
  font-family: var(--ji-font-mono);
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ji-accent-dark);
}
.salary-preview.invalid {
  color: #b91c1c;
}
.salary-slider {
  margin: 4px 0 14px;
  --el-slider-main-bg-color: #c96442;
}
.salary-inputs {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  gap: 12px;
  align-items: end;
}
.salary-inputs small {
  display: block;
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  margin-bottom: 5px;
}
.sal-dash {
  padding-bottom: 7px;
  color: var(--ji-text-tertiary);
}

/* 暗黑 IP 终端 */
.ip-terminal-card {
  background: #141413;
  border-color: #141413;
  color: #faf9f5;
}
.ip-refresh-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 12px;
  border-radius: 6px;
  border: 1px solid rgba(250, 249, 245, 0.2);
  background: rgba(250, 249, 245, 0.06);
  color: #e2dfd7;
  font-size: 12.5px;
  cursor: pointer;
}
.ip-refresh-btn:hover {
  background: rgba(250, 249, 245, 0.14);
}
.ip-kv-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 16px;
}
.ip-kv-grid div {
  padding: 12px 14px;
  border-radius: 7px;
  background: #1e1d1b;
  border: 1px solid rgba(250, 249, 245, 0.08);
}
.ip-kv-grid span {
  display: block;
  font-size: 11.5px;
  color: #a8a69e;
  margin-bottom: 4px;
}
.ip-kv-grid strong {
  font-size: 13.5px;
  color: #faf9f5;
  font-weight: 600;
  word-break: break-word;
}
.ip-kv-grid code {
  font-family: var(--ji-font-mono);
  font-size: 14.5px;
  color: #f4b084;
  font-weight: 600;
}
.ip-jump-btn {
  width: 100%;
  height: 38px;
  border-radius: 7px;
  border: 0;
  background: var(--ji-accent);
  color: #ffffff;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.ip-jump-btn:hover {
  background: var(--ji-accent-dark);
}
.override-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

/* 账号与安全 */
.account-meta-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}
.account-meta-grid div {
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
}
.account-meta-grid span {
  display: block;
  font-size: 11.5px;
  color: var(--ji-text-tertiary);
  margin-bottom: 4px;
}
.account-meta-grid strong {
  font-size: 13.5px;
  color: var(--ji-ink);
  word-break: break-all;
}
.pwd-strength-box {
  padding: 13px 15px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  margin-bottom: 16px;
}
.psb-head {
  display: flex;
  justify-content: space-between;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
  margin-bottom: 8px;
}
.psb-bars {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
  margin-bottom: 10px;
}
.psb-bars i {
  height: 4px;
  border-radius: 2px;
  transition: background-color 0.2s ease;
}
.psb-rules {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 14px;
  font-size: 12px;
  color: var(--ji-text-tertiary);
}
.psb-rules span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.psb-rules span.ok {
  color: var(--ji-emerald);
  font-weight: 500;
}
.pwd-submit-row {
  display: flex;
  justify-content: flex-end;
}
.danger-card {
  border-color: rgba(185, 28, 28, 0.22);
  background: #fffafa;
}
.danger-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}
.danger-row strong {
  display: block;
  font-size: 14.5px;
  color: #991b1b;
  margin-bottom: 3px;
}
.danger-row p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ji-text-secondary);
}
.danger-outline-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 15px;
  border-radius: 7px;
  border: 1px solid rgba(185, 28, 28, 0.35);
  background: #ffffff;
  color: #b91c1c;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.danger-outline-btn:hover {
  background: #b91c1c;
  color: #ffffff;
  border-color: #b91c1c;
}

/* 响应式 */
@media (max-width: 1180px) {
  .kanban-board {
    grid-template-columns: repeat(5, minmax(236px, 1fr));
    overflow-x: auto;
    padding-bottom: 8px;
  }
  .fav-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .account-meta-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .ip-kv-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 960px) {
  .settings-layout,
  .sub-inbox-grid {
    grid-template-columns: 1fr;
  }
  .settings-rail {
    position: static;
  }
  .rail-nav {
    flex-direction: row;
    overflow-x: auto;
  }
  .rail-item {
    min-width: 150px;
  }
  .rail-copy small {
    display: none;
  }
}
@media (max-width: 680px) {
  .hub-header {
    padding: 20px;
  }
  .hub-kpis {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .fav-grid,
  .batch-grid,
  .sub-form-grid,
  .ip-kv-grid,
  .account-meta-grid {
    grid-template-columns: 1fr;
  }
  .av-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .search-box {
    width: 100%;
  }
  .pt-left {
    width: 100%;
  }
}
</style>
