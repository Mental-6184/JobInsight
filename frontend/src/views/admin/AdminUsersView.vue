<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { adminListUsersApi, adminUpdateUserRolesApi, adminUpdateUserStatusApi } from '@/api/admin'
import { ElMessage, ElMessageBox } from 'element-plus'

const users = ref<Array<{ id: number; username: string; nickname: string; email?: string; status: number; roles: string[] }>>([])

const roleLabels: Record<string, string> = {
  ROLE_ADMIN: '系统管理员',
  ROLE_OPERATOR: '运营人员',
  ROLE_PROMOTER: '推广员',
  ROLE_USER: '普通用户'
}

async function load() {
  const res = await adminListUsersApi(1, 50)
  users.value = res.records
}

async function toggleStatus(row: { id: number; status: number }) {
  const next = row.status === 1 ? 0 : 1
  await ElMessageBox.confirm(`确认${next === 1 ? '启用' : '禁用'}该账号？`, '二次确认', { type: 'warning' })
  await adminUpdateUserStatusApi(row.id, next)
  ElMessage.success('状态已更新')
  load()
}

async function setRole(row: { id: number }, role: string) {
  await ElMessageBox.confirm(`确认将用户角色变更为「${roleLabels[role] || role}」？`, '二次确认', { type: 'warning' })
  await adminUpdateUserRolesApi(row.id, [role])
  ElMessage.success('角色已更新')
  load()
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" style="border-radius: 24px; padding: 8px">
    <template #header>
      <div style="display: flex; justify-content: space-between; align-items: center">
        <div>
          <strong style="font-size: 16px; color: #111827">用户与角色权限管理</strong>
          <div style="font-size: 12.5px; color: #5f6368; margin-top: 2px">仅系统管理员可调整账号启停状态及推广员/运营/管理员角色</div>
        </div>
      </div>
    </template>
    <el-table :data="users" stripe>
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="username" label="用户名" width="130" />
      <el-table-column prop="nickname" label="昵称" width="130" />
      <el-table-column label="当前角色" min-width="180">
        <template #default="{ row }">
          <el-tag
            v-for="r in row.roles"
            :key="r"
            size="small"
            :type="r === 'ROLE_ADMIN' ? 'danger' : r === 'ROLE_PROMOTER' ? 'success' : r === 'ROLE_OPERATOR' ? 'warning' : 'info'"
            style="margin-right: 4px"
          >
            {{ roleLabels[r] || r }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="84">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">{{ row.status === 1 ? '正常' : '禁用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="340">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="toggleStatus(row)">{{ row.status === 1 ? '禁用' : '启用' }}</el-button>
          <el-button link type="success" size="small" @click="setRole(row, 'ROLE_PROMOTER')">设为推广员</el-button>
          <el-button link type="warning" size="small" @click="setRole(row, 'ROLE_OPERATOR')">设为运营</el-button>
          <el-button link type="danger" size="small" @click="setRole(row, 'ROLE_ADMIN')">设为管理员</el-button>
          <el-button link type="info" size="small" @click="setRole(row, 'ROLE_USER')">普通用户</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>
