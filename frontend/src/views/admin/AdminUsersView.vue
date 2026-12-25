<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { adminDeleteUserApi, adminListUsersApi, adminUpdateUserRolesApi, adminUpdateUserStatusApi } from '@/api/admin'
import { useAuthStore } from '@/stores/auth'
import { ElMessage, ElMessageBox } from 'element-plus'
import UserAvatar from '@/components/UserAvatar.vue'

const authStore = useAuthStore()

interface UserRow {
  id: number
  username: string
  nickname: string
  email?: string
  avatar?: string
  status: number
  roles: string[]
}

const users = ref<UserRow[]>([])
const keyword = ref('')
const roleFilter = ref('')

const roleOptions = [
  { value: 'ROLE_USER', label: '普通用户' },
  { value: 'ROLE_PROMOTER', label: '推广员' },
  { value: 'ROLE_OPERATOR', label: '运营专员' },
  { value: 'ROLE_ADMIN', label: '系统管理员' }
]

const roleLabels: Record<string, string> = {
  ROLE_ADMIN: '系统管理员',
  ROLE_OPERATOR: '运营专员',
  ROLE_PROMOTER: '推广员',
  ROLE_USER: '普通用户'
}

const counts = computed(() => ({
  total: users.value.length,
  admin: users.value.filter((u) => u.roles.includes('ROLE_ADMIN')).length,
  op: users.value.filter((u) => u.roles.includes('ROLE_OPERATOR')).length,
  pro: users.value.filter((u) => u.roles.includes('ROLE_PROMOTER')).length
}))

const filteredUsers = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return users.value.filter((u) => {
    if (roleFilter.value && !u.roles.includes(roleFilter.value)) return false
    if (!q) return true
    return `${u.username} ${u.nickname} ${u.email || ''}`.toLowerCase().includes(q)
  })
})

async function load() {
  const res = await adminListUsersApi(1, 100)
  users.value = res.records
}

async function toggleStatus(row: UserRow) {
  const next = row.status === 1 ? 0 : 1
  await ElMessageBox.confirm(`确认${next === 1 ? '启用' : '禁用'}账号「${row.username}」？`, '状态确认', { type: 'warning' })
  await adminUpdateUserStatusApi(row.id, next)
  ElMessage.success('账号状态已更新')
  load()
}

async function changeRole(row: UserRow, role: string) {
  const oldRole = row.roles[0]
  if (role === oldRole) return
  try {
    await ElMessageBox.confirm(`确认将「${row.username}」角色变更为「${roleLabels[role] || role}」？`, '权限变更', { type: 'warning' })
    await adminUpdateUserRolesApi(row.id, [role])
    ElMessage.success('角色权限已更新')
    load()
  } catch {
    load()
  }
}

async function deleteUser(row: UserRow) {
  if (row.id === authStore.user?.userId) {
    ElMessage.warning('不能删除当前正在登录的管理员账号')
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

onMounted(load)
</script>

<template>
  <div class="adm-users-page">
    <div class="au-head">
      <div>
        <h2>用户与角色权限</h2>
        <p>管理平台账号启停与四级 RBAC 权限分配，所有变更均自动写入操作审计日志。</p>
      </div>
    </div>

    <div class="au-stats">
      <div class="aus-card"><span>全部账号</span><strong>{{ counts.total }}</strong></div>
      <div class="aus-card red"><span>系统管理员</span><strong>{{ counts.admin }}</strong></div>
      <div class="aus-card amber"><span>运营专员</span><strong>{{ counts.op }}</strong></div>
      <div class="aus-card green"><span>校招推广员</span><strong>{{ counts.pro }}</strong></div>
    </div>

    <div class="au-panel">
      <div class="au-toolbar">
        <el-input v-model="keyword" placeholder="搜索用户名、昵称或邮箱..." clearable style="width: 260px">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-select v-model="roleFilter" placeholder="全部角色" clearable style="width: 130px">
          <el-option v-for="o in roleOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <span class="au-total">共 {{ filteredUsers.length }} 位用户</span>
      </div>

      <el-table :data="filteredUsers" class="au-table">
        <el-table-column label="用户" min-width="220">
          <template #default="{ row }">
            <div class="u-cell">
              <UserAvatar :avatar="row.avatar" :name="(row.nickname || row.username).slice(0, 1)" :size="32" />
              <div class="u-meta">
                <strong>{{ row.nickname || row.username }}</strong>
                <small>@{{ row.username }} <span v-if="row.email">· {{ row.email }}</span></small>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="当前角色" width="150">
          <template #default="{ row }">
            <span
              v-for="r in row.roles"
              :key="r"
              class="r-pill"
              :class="r === 'ROLE_ADMIN' ? 'adm' : r === 'ROLE_OPERATOR' ? 'op' : r === 'ROLE_PROMOTER' ? 'pro' : 'usr'"
            >
              {{ roleLabels[r] || r }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="账号状态" width="100">
          <template #default="{ row }">
            <span class="s-pill" :class="row.status === 1 ? 'on' : 'off'">
              <i /> {{ row.status === 1 ? '正常' : '已禁用' }}
            </span>
          </template>
        </el-table-column>

        <el-table-column label="变更角色" width="160">
          <template #default="{ row }">
            <el-select
              :model-value="row.roles[0] || 'ROLE_USER'"
              size="small"
              style="width: 132px"
              @change="(val: string) => changeRole(row, val)"
            >
              <el-option v-for="o in roleOptions" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="148" align="right">
          <template #default="{ row }">
            <div class="op-actions">
              <button
                type="button"
                class="st-toggle-btn"
                :class="{ enable: row.status !== 1 }"
                @click="toggleStatus(row)"
              >
                {{ row.status === 1 ? '禁用' : '启用' }}
              </button>
              <button
                type="button"
                class="st-del-btn"
                :disabled="row.id === authStore.user?.userId"
                :title="row.id === authStore.user?.userId ? '不能删除当前登录账号' : '删除该账号'"
                @click="deleteUser(row)"
              >
                删除
              </button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<style scoped>
.adm-users-page { display: flex; flex-direction: column; gap: 16px; }
.au-head h2 { margin: 0 0 3px; font-size: 20px; font-weight: 700; color: #141413; }
.au-head p { margin: 0; font-size: 13px; color: #5e5d59; }

.au-stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.aus-card {
  background: #fff; border: 1px solid rgba(20,20,19,0.085); border-radius: 12px; padding: 14px 18px;
  display: flex; justify-content: space-between; align-items: baseline;
}
.aus-card span { font-size: 12.5px; color: #5e5d59; }
.aus-card strong { font-size: 22px; font-weight: 700; color: #141413; font-variant-numeric: tabular-nums; }
.aus-card.red strong { color: #b91c1c; }
.aus-card.amber strong { color: #b45309; }
.aus-card.green strong { color: #0f766e; }

.au-panel { background: #fff; border: 1px solid rgba(20,20,19,0.085); border-radius: 14px; padding: 16px 18px; }
.au-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 14px; }
.au-total { margin-left: auto; font-size: 12px; color: #87867f; }

.u-cell { display: flex; align-items: center; gap: 10px; }
.u-meta { display: flex; flex-direction: column; min-width: 0; }
.u-meta strong { font-size: 13.5px; color: #141413; }
.u-meta small { font-size: 11.5px; color: #87867f; }

.r-pill { display: inline-block; font-size: 11px; font-weight: 600; padding: 2px 9px; border-radius: 6px; margin-right: 4px; }
.r-pill.adm { background: #fef2f2; color: #b91c1c; }
.r-pill.op { background: #fffbeb; color: #b45309; }
.r-pill.pro { background: #ecfdf5; color: #0f766e; }
.r-pill.usr { background: #f2f0ea; color: #5e5d59; }

.s-pill { display: inline-flex; align-items: center; gap: 5px; font-size: 12px; font-weight: 500; }
.s-pill i { width: 6px; height: 6px; border-radius: 50%; }
.s-pill.on { color: #0f766e; }
.s-pill.on i { background: #10b981; }
.s-pill.off { color: #b91c1c; }
.s-pill.off i { background: #ef4444; }

.op-actions {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.st-toggle-btn {
  height: 26px; padding: 0 11px; border-radius: 6px; font-size: 11.5px; font-weight: 600; cursor: pointer;
  border: 1px solid rgba(185,28,28,0.22); background: #fef2f2; color: #b91c1c;
}
.st-toggle-btn.enable { border-color: rgba(15,118,110,0.25); background: #ecfdf5; color: #0f766e; }
.st-del-btn {
  height: 26px; padding: 0 10px; border-radius: 6px; font-size: 11.5px; font-weight: 600; cursor: pointer;
  border: 1px solid rgba(20,20,19,0.12); background: #faf9f5; color: #5e5d59;
  transition: all 0.14s ease;
}
.st-del-btn:hover:not(:disabled) {
  border-color: #b91c1c;
  background: #b91c1c;
  color: #ffffff;
}
.st-del-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

@media (max-width: 900px) { .au-stats { grid-template-columns: 1fr 1fr; } }
</style>
