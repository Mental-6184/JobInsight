<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { Search, Plus, Key, View, MoreFilled, Lock, RefreshRight } from '@element-plus/icons-vue'
import {
  adminCreateUserApi,
  adminDeleteUserApi,
  adminForceLogoutUserApi,
  adminGetUserDetailApi,
  adminListUsersApi,
  adminResetUserPasswordApi,
  adminUnlockUserApi,
  adminUpdateUserProfileApi,
  adminUpdateUserRolesApi,
  adminUpdateUserStatusApi,
  type AdminUserDetailVO,
  type AdminUserItem
} from '@/api/admin'
import { useAuthStore } from '@/stores/auth'
import { ElMessage, ElMessageBox } from 'element-plus'
import UserAvatar from '@/components/UserAvatar.vue'

const authStore = useAuthStore()

const users = ref<AdminUserItem[]>([])
const loading = ref(false)
const keyword = ref('')
const roleFilter = ref('')

const roleLabels: Record<string, string> = {
  ROLE_SUPER_ADMIN: '超级管理员',
  ROLE_ADMIN: '系统管理员',
  ROLE_OPERATOR: '运营专员',
  ROLE_PROMOTER: '推广员',
  ROLE_USER: '普通用户'
}

const filterRoleOptions = [
  { value: 'ROLE_SUPER_ADMIN', label: '超级管理员' },
  { value: 'ROLE_ADMIN', label: '系统管理员' },
  { value: 'ROLE_OPERATOR', label: '运营专员' },
  { value: 'ROLE_PROMOTER', label: '推广员' },
  { value: 'ROLE_USER', label: '普通用户' }
]

// 仅超级管理员可任命/撤销系统管理员，且超级管理员本身不可授予他人
const assignableRoleOptions = computed(() => {
  const base = [
    { value: 'ROLE_USER', label: '普通用户' },
    { value: 'ROLE_PROMOTER', label: '推广员' },
    { value: 'ROLE_OPERATOR', label: '运营专员' }
  ]
  if (authStore.isSuperAdmin) {
    base.push({ value: 'ROLE_ADMIN', label: '系统管理员' })
  }
  return base
})

function roleLevel(role?: string) {
  if (role === 'ROLE_SUPER_ADMIN') return 100
  if (role === 'ROLE_ADMIN') return 80
  if (role === 'ROLE_OPERATOR') return 50
  if (role === 'ROLE_PROMOTER') return 30
  return 10
}

function getPrimaryRole(u: AdminUserItem): string {
  if (u.isSuperAdmin || u.roles.includes('ROLE_SUPER_ADMIN') || u.username.toLowerCase() === 'admin') {
    return 'ROLE_SUPER_ADMIN'
  }
  if (u.roles.includes('ROLE_ADMIN')) return 'ROLE_ADMIN'
  if (u.roles.includes('ROLE_OPERATOR')) return 'ROLE_OPERATOR'
  if (u.roles.includes('ROLE_PROMOTER')) return 'ROLE_PROMOTER'
  return 'ROLE_USER'
}

function canManageRow(row: AdminUserItem): boolean {
  if (row.id === authStore.user?.userId) return false
  const targetRole = getPrimaryRole(row)
  if (targetRole === 'ROLE_SUPER_ADMIN') return false
  const myLevel = authStore.isSuperAdmin ? 100 : authStore.isAdmin ? 80 : 10
  return myLevel > roleLevel(targetRole)
}

const counts = computed(() => ({
  total: users.value.length,
  admin: users.value.filter((u) => {
    const r = getPrimaryRole(u)
    return r === 'ROLE_SUPER_ADMIN' || r === 'ROLE_ADMIN'
  }).length,
  op: users.value.filter((u) => getPrimaryRole(u) === 'ROLE_OPERATOR').length,
  locked: users.value.filter((u) => u.locked || u.status !== 1).length
}))

const filteredUsers = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return users.value.filter((u) => {
    const primary = getPrimaryRole(u)
    if (roleFilter.value && primary !== roleFilter.value) return false
    if (!q) return true
    return `${u.username} ${u.nickname} ${u.email || ''} ${u.phone || ''}`.toLowerCase().includes(q)
  })
})

async function load() {
  loading.value = true
  try {
    const res = await adminListUsersApi(1, 100)
    users.value = res.records
  } finally {
    loading.value = false
  }
}

function generateStrongPassword(): string {
  const upper = 'ABCDEFGHJKLMNPQRSTUVWXYZ'
  const lower = 'abcdefghjkmnpqrstuvwxyz'
  const digits = '23456789'
  const symbols = '@#!$'
  const pick = (s: string) => s[Math.floor(Math.random() * s.length)]
  const chars = [
    pick(upper),
    pick(upper),
    pick(lower),
    pick(lower),
    pick(lower),
    pick(digits),
    pick(digits),
    pick(digits),
    pick(symbols),
    pick(lower)
  ]
  return chars.sort(() => Math.random() - 0.5).join('')
}

// ===== 新建账号弹窗 =====
const createOpen = ref(false)
const createSubmitting = ref(false)
const createForm = reactive({
  username: '',
  password: '',
  nickname: '',
  email: '',
  phone: '',
  roleCode: 'ROLE_USER'
})

function openCreateDialog() {
  createForm.username = ''
  createForm.password = generateStrongPassword()
  createForm.nickname = ''
  createForm.email = ''
  createForm.phone = ''
  createForm.roleCode = 'ROLE_USER'
  createOpen.value = true
}

async function submitCreateUser() {
  if (!createForm.username.trim() || !createForm.password.trim()) {
    ElMessage.warning('请填写用户名和初始密码')
    return
  }
  createSubmitting.value = true
  try {
    await adminCreateUserApi({
      username: createForm.username.trim(),
      password: createForm.password.trim(),
      nickname: createForm.nickname.trim() || undefined,
      email: createForm.email.trim() || undefined,
      phone: createForm.phone.trim() || undefined,
      roleCode: createForm.roleCode
    })
    ElMessage.success(`账号「${createForm.username.trim()}」创建成功`)
    createOpen.value = false
    load()
  } finally {
    createSubmitting.value = false
  }
}

// ===== 重置密码弹窗 =====
const pwdOpen = ref(false)
const pwdSubmitting = ref(false)
const pwdTarget = ref<AdminUserItem | null>(null)
const newPassword = ref('')

function openResetPwd(row: AdminUserItem) {
  pwdTarget.value = row
  newPassword.value = generateStrongPassword()
  pwdOpen.value = true
}

async function copyText(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制到剪贴板')
  } catch {
    ElMessage.info(text)
  }
}

async function submitResetPwd() {
  if (!pwdTarget.value) return
  if (newPassword.value.trim().length < 8) {
    ElMessage.warning('新密码至少 8 位且须包含字母和数字')
    return
  }
  pwdSubmitting.value = true
  try {
    await adminResetUserPasswordApi(pwdTarget.value.id, newPassword.value.trim())
    ElMessage.success(`已重置「${pwdTarget.value.username}」密码并强制注销其旧会话`)
    pwdOpen.value = false
    load()
  } finally {
    pwdSubmitting.value = false
  }
}

// ===== 编辑资料弹窗 =====
const editOpen = ref(false)
const editSubmitting = ref(false)
const editTarget = ref<AdminUserItem | null>(null)
const editForm = reactive({ nickname: '', email: '', phone: '' })

function openEditProfile(row: AdminUserItem) {
  editTarget.value = row
  editForm.nickname = row.nickname || ''
  editForm.email = row.email || ''
  editForm.phone = row.phone || ''
  editOpen.value = true
}

async function submitEditProfile() {
  if (!editTarget.value) return
  editSubmitting.value = true
  try {
    await adminUpdateUserProfileApi(editTarget.value.id, {
      nickname: editForm.nickname.trim(),
      email: editForm.email.trim(),
      phone: editForm.phone.trim()
    })
    ElMessage.success('用户资料已更新')
    editOpen.value = false
    load()
  } finally {
    editSubmitting.value = false
  }
}

// ===== 用户全景详情抽屉 =====
const detailOpen = ref(false)
const detailLoading = ref(false)
const detailData = ref<AdminUserDetailVO | null>(null)

async function openUserDetail(row: AdminUserItem) {
  detailOpen.value = true
  detailLoading.value = true
  detailData.value = null
  try {
    detailData.value = await adminGetUserDetailApi(row.id)
  } finally {
    detailLoading.value = false
  }
}

// ===== 角色 / 启停 / 踢下线 / 解锁 / 删除 =====
async function changeRole(row: AdminUserItem, role: string) {
  const oldRole = getPrimaryRole(row)
  if (role === oldRole) return
  try {
    await ElMessageBox.confirm(
      `确认将「${row.username}」角色变更为「${roleLabels[role] || role}」？变更后对方需重新登录生效。`,
      '权限变更',
      { type: 'warning' }
    )
    await adminUpdateUserRolesApi(row.id, [role])
    ElMessage.success('角色权限已更新并刷新对方会话')
    load()
  } catch {
    load()
  }
}

async function toggleStatus(row: AdminUserItem) {
  const next = row.status === 1 ? 0 : 1
  await ElMessageBox.confirm(
    next === 0
      ? `确认禁用账号「${row.username}」？禁用后将立即强制踢下线。`
      : `确认重新启用账号「${row.username}」？`,
    '账号状态确认',
    { type: 'warning' }
  )
  await adminUpdateUserStatusApi(row.id, next)
  ElMessage.success(next === 1 ? '账号已启用' : '账号已禁用并踢下线')
  load()
}

async function forceLogout(row: AdminUserItem) {
  await ElMessageBox.confirm(`确认强制踢出「${row.username}」的当前所有在线会话？`, '强制下线', { type: 'warning' })
  await adminForceLogoutUserApi(row.id)
  ElMessage.success(`已强制踢出「${row.username}」全部登录会话`)
}

async function unlockUser(row: AdminUserItem) {
  await adminUnlockUserApi(row.id)
  ElMessage.success(`已解除「${row.username}」的登录失败锁定`)
  load()
}

async function deleteUser(row: AdminUserItem) {
  if (!canManageRow(row)) {
    ElMessage.warning('权限不足，无法删除该账号')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认永久删除账号「${row.nickname || row.username}（@${row.username}）」吗？删除后该账号将无法继续登录。`,
      '删除账号',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    )
    await adminDeleteUserApi(row.id)
    ElMessage.success('账号已删除')
    load()
  } catch {
    // 取消或报错
  }
}

function handleMoreCommand(cmd: string, row: AdminUserItem) {
  if (cmd === 'edit') openEditProfile(row)
  else if (cmd === 'logout') forceLogout(row)
  else if (cmd === 'unlock') unlockUser(row)
  else if (cmd === 'status') toggleStatus(row)
  else if (cmd === 'delete') deleteUser(row)
}

onMounted(load)
</script>

<template>
  <div class="adm-users-page">
    <div class="au-head">
      <div>
        <div class="au-title-row">
          <h2>用户与最高权限治理</h2>
          <span v-if="authStore.isSuperAdmin" class="super-crown-tag">超级管理员 · 全站最高权限</span>
          <span v-else class="admin-role-tag">系统管理员 · 仅可管理下级角色</span>
        </div>
        <p>五级权限体系：超级管理员不可被任何人降权/禁用/删除，且唯一有权任命或撤销系统管理员；密码采用 BCrypt 单向加密存储，支持一键重置并吊销旧会话。</p>
      </div>
      <button type="button" class="au-create-btn" @click="openCreateDialog">
        <el-icon><Plus /></el-icon>
        <span>新建账号</span>
      </button>
    </div>

    <div class="au-stats">
      <div class="aus-card"><span>全部账号</span><strong>{{ counts.total }}</strong></div>
      <div class="aus-card red"><span>超管 / 管理员</span><strong>{{ counts.admin }}</strong></div>
      <div class="aus-card amber"><span>运营专员</span><strong>{{ counts.op }}</strong></div>
      <div class="aus-card muted"><span>禁用 / 锁定</span><strong>{{ counts.locked }}</strong></div>
    </div>

    <div class="au-panel">
      <div class="au-toolbar">
        <el-input v-model="keyword" placeholder="搜索用户名、昵称、邮箱或手机号..." clearable style="width: 280px">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-select v-model="roleFilter" placeholder="全部角色" clearable style="width: 140px">
          <el-option v-for="o in filterRoleOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <button type="button" class="au-refresh-btn" @click="load">
          <el-icon><RefreshRight /></el-icon>
          <span>刷新</span>
        </button>
        <span class="au-total">共 {{ filteredUsers.length }} 位用户</span>
      </div>

      <el-table v-loading="loading" :data="filteredUsers" class="au-table">
        <el-table-column label="用户" min-width="230">
          <template #default="{ row }">
            <div class="u-cell" @click="openUserDetail(row)">
              <UserAvatar :avatar="row.avatar" :name="(row.nickname || row.username).slice(0, 1)" :size="32" />
              <div class="u-meta">
                <div class="u-name-line">
                  <strong>{{ row.nickname || row.username }}</strong>
                  <span v-if="row.id === authStore.user?.userId" class="self-tag">当前</span>
                </div>
                <small>@{{ row.username }} <span v-if="row.email">· {{ row.email }}</span></small>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="权限等级" width="142">
          <template #default="{ row }">
            <span
              class="r-pill"
              :class="{
                sup: getPrimaryRole(row) === 'ROLE_SUPER_ADMIN',
                adm: getPrimaryRole(row) === 'ROLE_ADMIN',
                op: getPrimaryRole(row) === 'ROLE_OPERATOR',
                pro: getPrimaryRole(row) === 'ROLE_PROMOTER',
                usr: getPrimaryRole(row) === 'ROLE_USER'
              }"
            >
              {{ roleLabels[getPrimaryRole(row)] }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="账号状态" width="128">
          <template #default="{ row }">
            <div class="status-stack">
              <span class="s-pill" :class="row.status === 1 ? 'on' : 'off'">
                <i /> {{ row.status === 1 ? '正常' : '已禁用' }}
              </span>
              <span v-if="row.locked" class="lock-tag" title="密码连续错误被锁定">
                <el-icon><Lock /></el-icon> 已锁定
              </span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="变更角色" width="166">
          <template #default="{ row }">
            <span v-if="getPrimaryRole(row) === 'ROLE_SUPER_ADMIN'" class="protected-hint">
              最高权限 · 受保护
            </span>
            <span v-else-if="!canManageRow(row)" class="protected-hint">
              {{ row.id === authStore.user?.userId ? '当前本人账号' : '无权越级变更' }}
            </span>
            <el-select
              v-else
              :model-value="getPrimaryRole(row)"
              size="small"
              style="width: 136px"
              @change="(val: string) => changeRole(row, val)"
            >
              <el-option v-for="o in assignableRoleOptions" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </template>
        </el-table-column>

        <el-table-column label="治理操作" width="210" align="right">
          <template #default="{ row }">
            <div class="op-actions">
              <button type="button" class="op-btn" title="查看全景档案" @click="openUserDetail(row)">
                <el-icon><View /></el-icon>
                <span>档案</span>
              </button>
              <button
                v-if="canManageRow(row)"
                type="button"
                class="op-btn accent"
                title="重置密码并踢下线"
                @click="openResetPwd(row)"
              >
                <el-icon><Key /></el-icon>
                <span>改密</span>
              </button>
              <el-dropdown
                v-if="canManageRow(row)"
                trigger="click"
                @command="(cmd: string) => handleMoreCommand(cmd, row)"
              >
                <button type="button" class="op-more-btn" title="更多管理操作">
                  <el-icon><MoreFilled /></el-icon>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="edit">编辑用户资料</el-dropdown-item>
                    <el-dropdown-item command="logout">强制踢下线（吊销会话）</el-dropdown-item>
                    <el-dropdown-item v-if="row.locked || (row.failCount || 0) > 0" command="unlock">
                      解除登录锁定
                    </el-dropdown-item>
                    <el-dropdown-item command="status" divided>
                      {{ row.status === 1 ? '禁用账号' : '启用账号' }}
                    </el-dropdown-item>
                    <el-dropdown-item command="delete" style="color: #b91c1c">永久删除账号</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 新建账号弹窗 -->
    <el-dialog v-model="createOpen" title="后台新建用户账号" width="460px" destroy-on-close>
      <div class="dlg-form">
        <div class="df-item">
          <label>用户名 *</label>
          <el-input v-model="createForm.username" placeholder="3-32 位字母/数字/下划线" />
        </div>
        <div class="df-item">
          <label>初始密码 *（至少 8 位含字母与数字）</label>
          <div class="pwd-gen-row">
            <el-input v-model="createForm.password" placeholder="输入或随机生成初始密码" />
            <el-button @click="createForm.password = generateStrongPassword()">随机生成</el-button>
            <el-button @click="copyText(createForm.password)">复制</el-button>
          </div>
        </div>
        <div class="df-row">
          <div class="df-item">
            <label>昵称</label>
            <el-input v-model="createForm.nickname" placeholder="选填，默认同用户名" />
          </div>
          <div class="df-item">
            <label>分配角色 *</label>
            <el-select v-model="createForm.roleCode" style="width: 100%">
              <el-option v-for="o in assignableRoleOptions" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </div>
        </div>
        <div class="df-row">
          <div class="df-item">
            <label>邮箱</label>
            <el-input v-model="createForm.email" placeholder="选填" />
          </div>
          <div class="df-item">
            <label>手机号</label>
            <el-input v-model="createForm.phone" placeholder="选填" />
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="createOpen = false">取消</el-button>
        <el-button type="primary" :loading="createSubmitting" @click="submitCreateUser">创建账号</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码弹窗 -->
    <el-dialog v-model="pwdOpen" :title="`重置密码 · @${pwdTarget?.username || ''}`" width="440px" destroy-on-close>
      <div class="dlg-form">
        <div class="pwd-security-note">
          系统采用 <strong>BCrypt 单向哈希</strong> 存储密码，数据库不留存明文，因此无法反查用户原密码；你可以直接为其设定新密码，生效后将自动踢出其旧会话。
        </div>
        <div class="df-item">
          <label>设置新密码（至少 8 位含字母和数字）</label>
          <div class="pwd-gen-row">
            <el-input v-model="newPassword" />
            <el-button @click="newPassword = generateStrongPassword()">随机</el-button>
            <el-button @click="copyText(newPassword)">复制</el-button>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="pwdOpen = false">取消</el-button>
        <el-button type="primary" :loading="pwdSubmitting" @click="submitResetPwd">确认重置并生效</el-button>
      </template>
    </el-dialog>

    <!-- 编辑资料弹窗 -->
    <el-dialog v-model="editOpen" :title="`编辑资料 · @${editTarget?.username || ''}`" width="420px" destroy-on-close>
      <div class="dlg-form">
        <div class="df-item">
          <label>昵称</label>
          <el-input v-model="editForm.nickname" />
        </div>
        <div class="df-item">
          <label>邮箱</label>
          <el-input v-model="editForm.email" />
        </div>
        <div class="df-item">
          <label>手机号</label>
          <el-input v-model="editForm.phone" />
        </div>
      </div>
      <template #footer>
        <el-button @click="editOpen = false">取消</el-button>
        <el-button type="primary" :loading="editSubmitting" @click="submitEditProfile">保存修改</el-button>
      </template>
    </el-dialog>

    <!-- 用户全景档案抽屉 -->
    <el-drawer v-model="detailOpen" title="用户全景档案" size="540px">
      <el-skeleton v-if="detailLoading" :rows="8" animated />
      <div v-else-if="detailData" class="ud-wrap">
        <div class="ud-head">
          <UserAvatar :avatar="detailData.avatar" :name="(detailData.nickname || detailData.username).slice(0, 1)" :size="48" />
          <div class="ud-head-meta">
            <h3>{{ detailData.nickname || detailData.username }}</h3>
            <p>@{{ detailData.username }} · ID #{{ detailData.id }}</p>
            <span class="r-pill" :class="detailData.isSuperAdmin ? 'sup' : getPrimaryRole(detailData) === 'ROLE_ADMIN' ? 'adm' : 'usr'">
              {{ roleLabels[getPrimaryRole(detailData)] }}
            </span>
          </div>
        </div>

        <div class="ud-kpis">
          <div><strong>{{ detailData.applicationCount }}</strong><span>投递记录</span></div>
          <div><strong>{{ detailData.favoriteCount }}</strong><span>岗位收藏</span></div>
          <div><strong>{{ detailData.postCount }}</strong><span>社区发帖</span></div>
        </div>

        <div class="ud-info-grid">
          <div><span>邮箱</span><strong>{{ detailData.email || '未填写' }}</strong></div>
          <div><span>手机号</span><strong>{{ detailData.phone || '未填写' }}</strong></div>
          <div><span>账号状态</span><strong>{{ detailData.status === 1 ? '正常启用' : '已禁用' }}</strong></div>
          <div><span>安全锁</span><strong>{{ detailData.locked ? `已锁定 (${detailData.failCount}次失败)` : '正常' }}</strong></div>
          <div class="span-2"><span>注册时间</span><strong>{{ detailData.createdAt || '-' }}</strong></div>
        </div>

        <div class="ud-logs">
          <h4>近期关联审计记录</h4>
          <div v-if="!detailData.recentLogs?.length" class="ud-empty">暂无相关审计记录</div>
          <div v-for="lg in detailData.recentLogs" :key="lg.id" class="ud-log-row">
            <div class="ulr-top">
              <strong>{{ lg.module }} · {{ lg.action }}</strong>
              <small>{{ lg.createdAt }}</small>
            </div>
            <p>{{ lg.detail || '-' }}（操作人：{{ lg.operatorName }}）</p>
          </div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.adm-users-page { display: flex; flex-direction: column; gap: 20px; }
.au-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
  padding-bottom: 16px;
  border-bottom: 1px solid var(--ji-border);
}
.au-title-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}
.au-head h2 {
  margin: 0;
  font-family: var(--ji-font-serif);
  font-size: 28px;
  line-height: 1.15;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ji-ink);
}
.au-head p { margin: 0; font-size: 13.5px; color: var(--ji-text-secondary); line-height: 1.6; max-width: 780px; }

.super-crown-tag {
  font-size: 12px;
  font-weight: 600;
  padding: 3px 10px;
  border-radius: 4px;
  background: var(--ji-ink);
  color: #F4B084;
  letter-spacing: 0.02em;
}
.admin-role-tag {
  font-size: 12px;
  font-weight: 600;
  padding: 3px 10px;
  border-radius: 4px;
  background: var(--ji-surface-soft);
  color: var(--ji-text-secondary);
}

.au-create-btn {
  height: 40px;
  padding: 0 18px;
  border: 0;
  border-radius: 6px;
  background: var(--ji-ink);
  color: var(--ji-bg);
  font-size: 13.5px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  flex-shrink: 0;
  transition: background-color 0.15s ease;
}
.au-create-btn:hover { background: var(--ji-accent); }

.au-stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; }
.aus-card {
  background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 10px; padding: 20px 22px;
  display: flex; flex-direction: column; gap: 6px;
}
.aus-card span { font-size: 13px; color: var(--ji-text-secondary); }
.aus-card strong { font-size: 34px; line-height: 1.08; font-weight: 700; letter-spacing: -0.02em; color: var(--ji-ink); font-variant-numeric: tabular-nums; }
.aus-card.red strong { color: var(--ji-accent); }
.aus-card.amber strong { color: #B45309; }
.aus-card.muted strong { color: var(--ji-text-tertiary); }

.au-panel { background: var(--ji-surface); border: 1px solid var(--ji-border); border-radius: 10px; padding: 20px 24px; }
.au-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 16px; }
.au-refresh-btn {
  height: 36px;
  padding: 0 14px;
  border-radius: 6px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-text-secondary);
  font-size: 13px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
}
.au-refresh-btn:hover { color: var(--ji-ink); border-color: var(--ji-ink); }
.au-total { margin-left: auto; font-size: 13px; color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }

.u-cell { display: flex; align-items: center; gap: 10px; cursor: pointer; }
.u-meta { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.u-name-line { display: flex; align-items: center; gap: 6px; }
.u-meta strong { font-size: 14px; color: var(--ji-ink); }
.u-cell:hover .u-meta strong { color: var(--ji-accent); }
.u-meta small { font-size: 12px; color: var(--ji-text-tertiary); }
.self-tag {
  font-size: 12px; font-weight: 600; padding: 1px 6px; border-radius: 4px;
  background: #EDF5F1; color: #2B6B56;
}

.r-pill { display: inline-block; font-size: 12px; font-weight: 600; padding: 3px 9px; border-radius: 4px; }
.r-pill.sup { background: var(--ji-ink); color: #F4B084; }
.r-pill.adm { background: #FBF2EC; color: #B85334; }
.r-pill.op { background: #FEF6E7; color: #B45309; }
.r-pill.pro { background: #EDF5F1; color: #2B6B56; }
.r-pill.usr { background: var(--ji-surface-soft); color: var(--ji-text-secondary); }

.status-stack { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.s-pill { display: inline-flex; align-items: center; gap: 6px; font-size: 12.5px; font-weight: 600; }
.s-pill i { width: 6px; height: 6px; border-radius: 50%; }
.s-pill.on { color: #2B6B56; }
.s-pill.on i { background: #2B6B56; }
.s-pill.off { color: #B91C1C; }
.s-pill.off i { background: #B91C1C; }
.lock-tag {
  display: inline-flex; align-items: center; gap: 3px; font-size: 12px; font-weight: 600;
  color: #B45309; background: #FEF6E7; padding: 2px 7px; border-radius: 4px;
}

.protected-hint {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
}

.op-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.op-btn {
  height: 30px;
  padding: 0 11px;
  border-radius: 5px;
  border: 1px solid var(--ji-border-strong);
  background: var(--ji-bg);
  color: var(--ji-ink);
  font-size: 12.5px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  transition: background-color 0.14s ease, border-color 0.14s ease, color 0.14s ease;
}
.op-btn:hover { background: var(--ji-ink); border-color: var(--ji-ink); color: var(--ji-bg); }
.op-btn.accent { color: #B85334; border-color: rgba(201, 100, 66, 0.3); background: #FBF2EC; }
.op-btn.accent:hover { background: var(--ji-accent); border-color: var(--ji-accent); color: #fff; }
.op-more-btn {
  width: 30px;
  height: 30px;
  border-radius: 5px;
  border: 1px solid var(--ji-border-strong);
  background: transparent;
  color: var(--ji-text-secondary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.op-more-btn:hover { background: var(--ji-surface-soft); color: var(--ji-ink); }

.dlg-form { display: flex; flex-direction: column; gap: 14px; }
.df-row { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.df-item label { display: block; font-size: 13px; font-weight: 500; color: var(--ji-text-secondary); margin-bottom: 6px; }
.pwd-gen-row { display: flex; gap: 6px; }
.pwd-security-note {
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--ji-bg);
  border: 1px solid var(--ji-border);
  font-size: 13px;
  line-height: 1.65;
  color: var(--ji-text-secondary);
}

.ud-wrap { display: flex; flex-direction: column; gap: 20px; }
.ud-head { display: flex; align-items: center; gap: 16px; }
.ud-head-meta h3 { margin: 0 0 3px; font-family: var(--ji-font-serif); font-size: 20px; font-weight: 600; color: var(--ji-ink); }
.ud-head-meta p { margin: 0 0 8px; font-size: 12.5px; color: var(--ji-text-tertiary); }
.ud-kpis {
  display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px;
}
.ud-kpis div {
  padding: 16px 12px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border);
  text-align: center;
}
.ud-kpis strong { display: block; font-size: 28px; line-height: 1.1; font-weight: 700; color: var(--ji-ink); font-variant-numeric: tabular-nums; margin-bottom: 4px; }
.ud-kpis span { font-size: 12px; color: var(--ji-text-tertiary); }
.ud-info-grid {
  display: grid; grid-template-columns: 1fr 1fr; gap: 10px;
}
.ud-info-grid div {
  padding: 12px 14px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border);
}
.ud-info-grid div.span-2 { grid-column: span 2; }
.ud-info-grid span { display: block; font-size: 12px; color: var(--ji-text-tertiary); margin-bottom: 4px; }
.ud-info-grid strong { font-size: 13.5px; color: var(--ji-ink); word-break: break-all; }

.ud-logs h4 { margin: 0 0 12px; font-size: 14.5px; font-weight: 600; color: var(--ji-ink); }
.ud-empty { font-size: 13px; color: var(--ji-text-tertiary); text-align: center; padding: 20px 0; }
.ud-log-row {
  padding: 12px 14px; border-radius: 8px; background: var(--ji-bg); border: 1px solid var(--ji-border);
  margin-bottom: 10px;
}
.ulr-top { display: flex; justify-content: space-between; gap: 8px; font-size: 12.5px; margin-bottom: 4px; }
.ulr-top strong { color: var(--ji-ink); }
.ulr-top small { color: var(--ji-text-tertiary); font-variant-numeric: tabular-nums; }
.ud-log-row p { margin: 0; font-size: 12.5px; color: var(--ji-text-secondary); line-height: 1.55; word-break: break-all; }

@media (max-width: 900px) { .au-stats { grid-template-columns: 1fr 1fr; } }
</style>
