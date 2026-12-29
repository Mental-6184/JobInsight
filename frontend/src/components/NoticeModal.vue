<script setup lang="ts">
import { computed } from 'vue'
import { formatDateTime } from '@/utils/format'

export interface NoticeItem {
  id: number
  title: string
  content: string
  noticeType?: string
  publishedAt?: string
}

const props = defineProps<{
  modelValue: boolean
  notices: NoticeItem[]
  title?: string
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', val: boolean): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v)
})

type InlineToken =
  | { kind: 'text'; value: string }
  | { kind: 'url'; value: string }

interface NoticeBlock {
  heading?: string
  tokens: InlineToken[]
  isBlank?: boolean
}

const URL_RE = /(https?:\/\/[^\s<>"{}|\\^`[\]]+)/g
const SECTION_RE = /(【[^】\n]{1,24}】)/g

function tokenizeInline(text: string): InlineToken[] {
  const tokens: InlineToken[] = []
  let lastIndex = 0
  URL_RE.lastIndex = 0
  let match: RegExpExecArray | null
  while ((match = URL_RE.exec(text)) !== null) {
    if (match.index > lastIndex) {
      tokens.push({ kind: 'text', value: text.slice(lastIndex, match.index) })
    }
    tokens.push({ kind: 'url', value: match[1] })
    lastIndex = match.index + match[1].length
  }
  if (lastIndex < text.length) {
    tokens.push({ kind: 'text', value: text.slice(lastIndex) })
  }
  return tokens
}

function parseNoticeContent(raw?: string): NoticeBlock[] {
  if (!raw) return []
  const normalized = raw.replace(/\r\n/g, '\n').replace(/\r/g, '\n')
  const rawLines = normalized.split('\n')
  const blocks: NoticeBlock[] = []

  // 将每个【小标题】及其紧随的正文行归并到同一逻辑区块内，避免标题与正文分离
  for (const line of rawLines) {
    const trimmed = line.trim()
    if (!trimmed) {
      if (blocks.length > 0 && !blocks[blocks.length - 1].isBlank && !blocks[blocks.length - 1].heading) {
        blocks.push({ isBlank: true, tokens: [] })
      }
      continue
    }

    SECTION_RE.lastIndex = 0
    const parts = line.split(SECTION_RE)
    let pendingHeading: string | undefined

    for (const part of parts) {
      if (!part) continue
      if (/^【[^】\n]{1,24}】$/.test(part)) {
        if (pendingHeading) {
          blocks.push({ heading: pendingHeading, tokens: [] })
        }
        pendingHeading = part.slice(1, -1)
      } else {
        const cleaned = part.replace(/^\s+/, '')
        if (!cleaned && !pendingHeading) continue
        if (pendingHeading) {
          blocks.push({ heading: pendingHeading, tokens: tokenizeInline(cleaned) })
          pendingHeading = undefined
        } else if (blocks.length && blocks[blocks.length - 1].heading) {
          const prev = blocks[blocks.length - 1]
          if (prev.tokens.length) prev.tokens.push({ kind: 'text', value: '\n' })
          prev.tokens.push(...tokenizeInline(part))
        } else {
          blocks.push({ tokens: tokenizeInline(part) })
        }
      }
    }

    if (pendingHeading) {
      blocks.push({ heading: pendingHeading, tokens: [] })
    }
  }

  while (blocks.length && blocks[blocks.length - 1].isBlank) {
    blocks.pop()
  }
  return blocks
}

function noticeTypeLabel(type?: string): string {
  if (type === 'WARN' || type === 'IMPORTANT') return '重要提醒'
  if (type === 'UPDATE') return '更新日志'
  return '平台公告'
}

function noticeTypeClass(type?: string): string {
  if (type === 'WARN' || type === 'IMPORTANT') return 'warn'
  if (type === 'UPDATE') return 'update'
  return 'info'
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="title || '平台公告与校招提醒'"
    width="700px"
    align-center
    append-to-body
    class="ji-notice-modal"
  >
    <div v-if="!notices.length" class="nm-empty">暂无已发布的平台公告</div>
    <div v-else class="nm-list">
      <article v-for="n in notices" :key="n.id" class="nm-card">
        <div class="nm-head">
          <span class="nm-badge" :class="noticeTypeClass(n.noticeType)">
            {{ noticeTypeLabel(n.noticeType) }}
          </span>
          <time v-if="n.publishedAt" class="nm-time">{{ formatDateTime(n.publishedAt) }}</time>
        </div>
        <h3 class="nm-title">{{ n.title }}</h3>
        <div class="nm-body">
          <template v-for="(block, bIdx) in parseNoticeContent(n.content)" :key="bIdx">
            <div v-if="block.isBlank" class="nm-spacer" />
            <div v-else-if="block.heading" class="nm-section">
              <span class="nm-sec-chip">{{ block.heading }}</span>
              <span v-if="block.tokens.length" class="nm-sec-text">
                <template v-for="(tk, tIdx) in block.tokens" :key="tIdx">
                  <a v-if="tk.kind === 'url'" :href="tk.value" target="_blank" rel="noopener noreferrer" class="nm-link">{{ tk.value }}</a>
                  <span v-else>{{ tk.value }}</span>
                </template>
              </span>
            </div>
            <p v-else class="nm-line">
              <template v-for="(tk, tIdx) in block.tokens" :key="tIdx">
                <a v-if="tk.kind === 'url'" :href="tk.value" target="_blank" rel="noopener noreferrer" class="nm-link">{{ tk.value }}</a>
                <span v-else>{{ tk.value }}</span>
              </template>
            </p>
          </template>
        </div>
      </article>
    </div>
  </el-dialog>
</template>

<style scoped>
.nm-empty {
  padding: 44px 0;
  text-align: center;
  color: var(--ji-text-secondary);
  font-size: 14px;
}
.nm-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-height: 70vh;
  overflow-y: auto;
  padding-right: 4px;
}
.nm-card {
  padding: 22px 24px;
  border-radius: 10px;
  background: #ffffff;
  border: 1px solid var(--ji-border);
}
.nm-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
/* 顶层公告类型徽章：深炭黑 / 深赤红 / 深松青高对比实体徽章 */
.nm-badge {
  display: inline-flex;
  align-items: center;
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.03em;
  padding: 3px 9px;
  border-radius: 4px;
  background: #141413;
  color: #FAF9F5;
}
.nm-badge.info {
  background: #141413;
  color: #FAF9F5;
}
.nm-badge.warn {
  background: #B91C1C;
  color: #ffffff;
}
.nm-badge.update {
  background: #2B6B56;
  color: #ffffff;
}
.nm-time {
  font-size: 12.5px;
  color: var(--ji-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.nm-title {
  margin: 0 0 14px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--ji-border);
  font-family: var(--ji-font-serif);
  font-size: 19px;
  font-weight: 600;
  color: var(--ji-ink);
  line-height: 1.4;
}
.nm-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
  font-size: 14.5px;
  line-height: 1.8;
  color: var(--ji-text-secondary);
  word-break: break-word;
}
.nm-line {
  margin: 0;
  white-space: pre-wrap;
}
.nm-spacer {
  height: 4px;
}
/* 正文内【小标题】：暖陶土竖线分节 + 暖纸浅底 */
.nm-section {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 6px;
  padding: 14px 16px;
  border-radius: 0 8px 8px 0;
  border-left: 3px solid #C96442;
  background: #FAF6F0;
}
.nm-sec-chip {
  display: inline-flex;
  align-self: flex-start;
  font-size: 13px;
  font-weight: 700;
  color: #B85334;
  letter-spacing: 0.02em;
}
.nm-sec-text {
  color: var(--ji-ink);
  font-size: 14.5px;
  white-space: pre-wrap;
  line-height: 1.8;
}
.nm-link {
  color: #C96442;
  text-decoration: underline;
  text-underline-offset: 3px;
  word-break: break-all;
}
.nm-link:hover {
  color: #B85334;
}
</style>
