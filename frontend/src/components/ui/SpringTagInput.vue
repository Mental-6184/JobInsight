<script setup lang="ts">
import { nextTick, ref } from 'vue'

const props = withDefaults(
  defineProps<{
    modelValue: string[]
    placeholder?: string
    addLabel?: string
    max?: number
  }>(),
  {
    placeholder: '输入后回车',
    addLabel: '添加',
    max: 24
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', v: string[]): void
}>()

const adding = ref(false)
const draft = ref('')
const inputRef = ref<HTMLInputElement | null>(null)

function openInput() {
  if (props.modelValue.length >= props.max) return
  adding.value = true
  nextTick(() => inputRef.value?.focus())
}

function commitDraft() {
  const raw = draft.value.trim()
  if (raw) {
    const parts = raw
      .split(/[,，、;；]/)
      .map((s) => s.trim())
      .filter(Boolean)
    const merged = [...props.modelValue]
    for (const p of parts) {
      if (!merged.includes(p) && merged.length < props.max) {
        merged.push(p)
      }
    }
    emit('update:modelValue', merged)
  }
  draft.value = ''
  adding.value = false
}

function removeTag(tag: string) {
  emit(
    'update:modelValue',
    props.modelValue.filter((t) => t !== tag)
  )
}
</script>

<template>
  <div class="ji-tag-input">
    <TransitionGroup name="ji-tag-pop" tag="div" class="ji-tag-list">
      <span v-for="tag in modelValue" :key="tag" class="ji-tag-chip">
        <span>{{ tag }}</span>
        <button
          type="button"
          class="ji-tag-del"
          :aria-label="`移除 ${tag}`"
          @click="removeTag(tag)"
        >
          ×
        </button>
      </span>

      <input
        v-if="adding"
        key="__draft__"
        ref="inputRef"
        v-model="draft"
        type="text"
        class="ji-tag-editor"
        :placeholder="placeholder"
        @keydown.enter.prevent="commitDraft"
        @keydown.esc.prevent="adding = false; draft = ''"
        @blur="commitDraft"
      />
      <button
        v-else-if="modelValue.length < max"
        key="__add__"
        type="button"
        class="ji-tag-add"
        @click="openInput"
      >
        + {{ addLabel }}
      </button>
    </TransitionGroup>
  </div>
</template>

<style scoped>
.ji-tag-list {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px;
}

.ji-tag-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 8px 4px 10px;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid var(--ji-border, #e8e6dc);
  color: var(--ji-ink, #141413);
  font-size: 12.5px;
  font-weight: 500;
  box-shadow: 0 1px 2px rgba(20, 20, 19, 0.03);
}

.ji-tag-del {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--ji-ink-muted, #87867f);
  font-size: 14px;
  line-height: 1;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.ji-tag-del:hover {
  background: rgba(201, 100, 66, 0.12);
  color: var(--ji-accent, #c96442);
}

.ji-tag-add {
  display: inline-flex;
  align-items: center;
  padding: 4px 10px;
  border-radius: 6px;
  border: 1px dashed #d3d0c3;
  background: var(--ji-bg-subtle, #f7f6f1);
  color: var(--ji-ink-secondary, #5e5d59);
  font-family: inherit;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  transition:
    border-color 0.18s ease,
    color 0.18s ease,
    background-color 0.18s ease,
    transform 0.14s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-tag-add:hover {
  border-color: var(--ji-accent, #c96442);
  color: var(--ji-accent, #c96442);
  background: #ffffff;
}

.ji-tag-add:active {
  transform: scale(0.96);
}

.ji-tag-editor {
  width: 132px;
  padding: 4px 9px;
  border-radius: 6px;
  border: 1px solid var(--ji-accent, #c96442);
  background: #ffffff;
  color: var(--ji-ink, #141413);
  font-family: inherit;
  font-size: 12.5px;
  outline: none;
  box-shadow: 0 0 0 3px var(--ji-ring-color, rgba(201, 100, 66, 0.16));
}

.ji-tag-pop-enter-active,
.ji-tag-pop-leave-active {
  transition:
    opacity 0.2s ease,
    transform 0.24s var(--ji-ease-spring, cubic-bezier(0.34, 1.56, 0.64, 1));
}

.ji-tag-pop-enter-from,
.ji-tag-pop-leave-to {
  opacity: 0;
  transform: scale(0.84);
}

.ji-tag-pop-move {
  transition: transform 0.24s var(--ji-ease-out, cubic-bezier(0.22, 1, 0.36, 1));
}

@media (prefers-reduced-motion: reduce) {
  .ji-tag-pop-enter-active,
  .ji-tag-pop-leave-active,
  .ji-tag-pop-move {
    transition: none;
  }
}
</style>
