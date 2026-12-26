<script setup lang="ts">
import { ref } from 'vue'

const emit = defineEmits<{ (e: 'select', emoji: string): void }>()
const visible = ref(false)
const activeGroup = ref(0)

const groups = [
  {
    name: '表情',
    items: [
      '😀', '😄', '😁', '😆', '🥹', '😅', '😂', '🤣', '😊', '🥰',
      '😍', '🤩', '😘', '😋', '😎', '🤓', '🥳', '😌', '😉', '🤔',
      '😐', '😏', '😮‍💨', '😔', '😢', '😭', '😤', '🤯', '😴', '🫠'
    ]
  },
  {
    name: '手势',
    items: [
      '👍', '👏', '🙌', '🤝', '🙏', '💪', '✌️', '🤞', '👌', '🫶',
      '❤️', '🧡', '💛', '💚', '💙', '💜', '🤍', '💯', '🔥', '✨'
    ]
  },
  {
    name: '求职',
    items: [
      '🎉', '🎊', '🏆', '🎓', '💼', '💻', '📄', '📝', '📊', '📌',
      '🚀', '🎯', '💡', '⏰', '📅', '✉️', '💬', '🎧', '☕', '🍀'
    ]
  },
  {
    name: '氛围',
    items: [
      '🌤️', '🌈', '🌙', '⭐', '🌟', '🌧️', '🍃', '🌸', '🌻', '🐱',
      '🐶', '🐼', '🦊', '🐰', '🍵', '🧋', '🍰', '🍜', '🎵', '🫶'
    ]
  }
]

function pick(emoji: string) {
  emit('select', emoji)
  visible.value = false
}
</script>

<template>
  <el-popover
    v-model:visible="visible"
    trigger="click"
    placement="top-start"
    :width="304"
    :show-arrow="false"
    popper-class="ji-emoji-popper"
  >
    <template #reference>
      <button type="button" class="emoji-trigger-btn" title="插入表情" aria-label="插入表情">
        😊
      </button>
    </template>

    <div class="ep-panel">
      <div class="ep-tabs">
        <button
          v-for="(g, i) in groups"
          :key="g.name"
          type="button"
          class="ep-tab"
          :class="{ active: activeGroup === i }"
          @click="activeGroup = i"
        >
          {{ g.name }}
        </button>
      </div>
      <div class="ep-grid">
        <button
          v-for="item in groups[activeGroup].items"
          :key="item"
          type="button"
          class="ep-cell"
          @click="pick(item)"
        >
          {{ item }}
        </button>
      </div>
    </div>
  </el-popover>
</template>

<style scoped>
.emoji-trigger-btn {
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: transparent;
  font-size: 16px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.14s ease, transform 0.12s ease;
}
.emoji-trigger-btn:hover {
  background: #f0eee7;
  transform: scale(1.08);
}
.ep-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.ep-tabs {
  display: flex;
  gap: 4px;
  border-bottom: 1px solid rgba(20, 20, 19, 0.08);
  padding-bottom: 6px;
}
.ep-tab {
  border: 0;
  background: transparent;
  padding: 3px 9px;
  border-radius: 6px;
  font-size: 12px;
  color: #7c7b74;
  cursor: pointer;
}
.ep-tab.active {
  background: #141413;
  color: #faf9f5;
  font-weight: 600;
}
.ep-grid {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 4px;
  max-height: 196px;
  overflow-y: auto;
}
.ep-cell {
  height: 36px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  font-size: 19px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}
.ep-cell:hover {
  background: #f2f0ea;
}
</style>

<style>
.ji-emoji-popper {
  background: #fffdfb !important;
  border: 1px solid rgba(20, 20, 19, 0.11) !important;
  border-radius: 14px !important;
  padding: 10px !important;
  box-shadow: 0 14px 36px -14px rgba(20, 20, 19, 0.22) !important;
}
</style>
