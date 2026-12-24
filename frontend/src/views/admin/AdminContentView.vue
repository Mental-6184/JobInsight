<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import {
  adminDeleteNoticeApi,
  adminDeleteSensitiveWordApi,
  adminListNoticesApi,
  adminListSensitiveWordsApi,
  adminSaveNoticeApi,
  adminSaveSensitiveWordApi
} from '@/api/admin'
import { ElMessage } from 'element-plus'

const words = ref<Array<{ id: number; word: string; category: string; level: number }>>([])
const notices = ref<Array<{ id: number; title: string; content: string; noticeType: string; status: string }>>([])
const newWord = ref('')
const noticeForm = reactive({ title: '', content: '', noticeType: 'INFO', status: 'PUBLISHED' })

async function load() {
  const [w, n] = await Promise.all([adminListSensitiveWordsApi(), adminListNoticesApi()])
  words.value = w
  notices.value = n
}

async function addWord() {
  if (!newWord.value.trim()) return
  await adminSaveSensitiveWordApi({ word: newWord.value.trim(), category: 'GENERAL', level: 1, enabled: 1 })
  newWord.value = ''
  ElMessage.success('已添加敏感词')
  load()
}

async function delWord(id: number) {
  await adminDeleteSensitiveWordApi(id)
  load()
}

async function publishNotice() {
  if (!noticeForm.title || !noticeForm.content) return
  await adminSaveNoticeApi({ ...noticeForm })
  noticeForm.title = ''
  noticeForm.content = ''
  ElMessage.success('公告已发布')
  load()
}

async function delNotice(id: number) {
  await adminDeleteNoticeApi(id)
  load()
}

onMounted(load)
</script>

<template>
  <div class="grid">
    <el-card shadow="never" header="敏感词管理">
      <div class="row">
        <el-input v-model="newWord" placeholder="输入敏感词" style="width: 200px" />
        <el-button type="primary" @click="addWord">添加</el-button>
      </div>
      <el-table :data="words" size="small" style="margin-top: 12px">
        <el-table-column prop="word" label="敏感词" />
        <el-table-column prop="category" label="分类" width="100" />
        <el-table-column label="操作" width="80">
          <template #default="{ row }">
            <el-button link type="danger" size="small" @click="delWord(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="never" header="系统公告管理">
      <el-form label-width="60px">
        <el-form-item label="标题"><el-input v-model="noticeForm.title" /></el-form-item>
        <el-form-item label="内容"><el-input v-model="noticeForm.content" type="textarea" :rows="3" /></el-form-item>
        <el-form-item><el-button type="primary" @click="publishNotice">发布公告</el-button></el-form-item>
      </el-form>
      <el-table :data="notices" size="small">
        <el-table-column prop="title" label="标题" />
        <el-table-column prop="status" label="状态" width="100" />
        <el-table-column label="操作" width="80">
          <template #default="{ row }">
            <el-button link type="danger" size="small" @click="delNotice(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<style scoped>
.grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(400px, 1fr)); gap: 16px; }
.row { display: flex; gap: 8px; }
</style>
