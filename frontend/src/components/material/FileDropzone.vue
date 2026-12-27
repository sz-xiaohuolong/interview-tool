<script setup lang="ts">
import { ref } from 'vue'
import { Upload, X } from 'lucide-vue-next'

defineProps<{
  id: string
  label: string
  accept: string
  multiple?: boolean
  disabled?: boolean
  files?: File[]
}>()
const emit = defineEmits<{ files: [files: File[]]; remove: [index: number] }>()

const input = ref<HTMLInputElement>()
const dragging = ref(false)
let dragDepth = 0

function fileExt(filename: string) {
  return filename.split('.').pop()?.toUpperCase() || 'FILE'
}

function fileSize(size: number) {
  return size < 1024 ? `${size} B` : size < 1024 * 1024 ? `${(size / 1024).toFixed(1)} KiB` : `${(size / 1024 / 1024).toFixed(1)} MiB`
}

function choose(event: Event) {
  const target = event.target as HTMLInputElement
  emit('files', Array.from(target.files || []))
  target.value = ''
}

function onDragEnter() {
  dragDepth++
  dragging.value = true
}

function onDragLeave() {
  dragDepth = Math.max(0, dragDepth - 1)
  if (dragDepth === 0) dragging.value = false
}

function onDrop(event: DragEvent, disabled?: boolean) {
  dragDepth = 0
  dragging.value = false
  if (!disabled) emit('files', Array.from(event.dataTransfer?.files || []))
}
</script>

<template>
  <div
    class="file-dropzone"
    :class="{ dragging: dragging && !disabled, disabled }"
    data-dropzone
    @dragenter.prevent="onDragEnter"
    @dragover.prevent="dragging = !disabled"
    @dragleave.prevent="onDragLeave"
    @drop.prevent="onDrop($event, disabled)"
  >
    <label class="sr-only" :for="id">{{ label }}</label>
    <input
      :id="id"
      ref="input"
      hidden
      type="file"
      :accept="accept"
      :multiple="multiple"
      :disabled="disabled"
      @change="choose"
    />
    <button
      type="button"
      class="dropzone-control"
      :disabled="disabled"
      :aria-describedby="`${id}-hint`"
      @click="input?.click()"
    >
      <span class="dropzone-icon" aria-hidden="true">
        <Upload :size="19" />
      </span>
      <span class="dropzone-label">{{ label }}</span>
      <small>点击选择，或将文件拖到这里</small>
    </button>
    <p :id="`${id}-hint`" class="dropzone-hint"><slot />选择后仍需确认上传。</p>

    <ul v-if="files && files.length" class="dropzone-file-list" aria-label="待上传文件">
      <li v-for="(file, index) in files" :key="`${file.name}-${file.size}-${index}`" class="dropzone-file-item">
        <span class="dropzone-ext mono">{{ fileExt(file.name) }}</span>
        <div class="dropzone-file-meta">
          <strong>{{ file.name }}</strong>
          <span class="mono">{{ fileSize(file.size) }}</span>
        </div>
        <button
          v-if="!disabled"
          type="button"
          class="icon-button dropzone-remove"
          :aria-label="`移除 ${file.name}`"
          @click="emit('remove', index)"
        >
          <X :size="14" />
        </button>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.file-dropzone {
  position: relative;
  border: 1.5px dashed rgba(30, 52, 72, 0.22);
  border-radius: 18px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.72), rgba(244, 248, 251, 0.5));
  padding: 18px 16px;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.88);
  backdrop-filter: blur(14px);
  transition: border-color var(--duration-ui) var(--ease-ui), background var(--duration-ui) var(--ease-ui), box-shadow var(--duration-ui) var(--ease-ui);
}
.file-dropzone.dragging,
.file-dropzone:focus-within {
  border-color: var(--f3);
  background: linear-gradient(180deg, rgba(70, 163, 228, 0.1), rgba(255, 255, 255, 0.78));
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 4px rgba(70, 163, 228, 0.18),
    0 12px 28px -18px rgba(70, 163, 228, 0.45);
}
.dropzone-control {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  width: 100%;
  border: 0;
  border-radius: 12px;
  background: transparent;
  color: var(--ink-2);
  padding: 12px;
  min-height: 44px;
  font-size: 14px;
  transition: color var(--duration-ui) var(--ease-ui);
}
.dropzone-control:hover:not(:disabled) {
  color: var(--ink);
}
.dropzone-control:focus-visible {
  outline: 2px solid var(--f3);
  outline-offset: 2px;
}
.dropzone-icon {
  width: 40px;
  height: 40px;
  display: grid;
  place-items: center;
  border-radius: 12px;
  background: linear-gradient(180deg, #ffffff, #f0f4f8);
  color: var(--accent-ink);
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.08),
    0 4px 10px -5px rgba(30, 52, 72, 0.25);
  transition: transform 0.2s var(--ease-ui), color 0.2s var(--ease-ui);
}
.file-dropzone.dragging .dropzone-icon,
.dropzone-control:hover:not(:disabled) .dropzone-icon {
  transform: translateY(-2px);
  color: var(--f3);
}
.dropzone-label {
  font-weight: 600;
  color: var(--ink);
}
.dropzone-control small,
.dropzone-hint {
  font-size: 12px;
  line-height: 1.65;
  color: var(--ink-3);
}
.dropzone-hint {
  text-align: center;
  margin-top: 4px;
}

.dropzone-file-list {
  list-style: none;
  margin: 14px 0 0;
  padding: 12px 0 0;
  border-top: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.dropzone-file-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 11px;
  background: rgba(255, 255, 255, 0.85);
  border: 1px solid rgba(30, 52, 72, 0.08);
  min-width: 0;
}
.dropzone-ext {
  flex: none;
  padding: 3px 7px;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 600;
  color: var(--accent-ink);
  background: var(--accent-soft);
}
.dropzone-file-meta {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.dropzone-file-meta strong {
  font-size: 13px;
  font-weight: 550;
  color: var(--ink);
  overflow-wrap: anywhere;
}
.dropzone-file-meta span {
  font-size: 11.5px;
  color: var(--ink-3);
}
.dropzone-remove {
  width: 30px;
  height: 30px;
  min-width: 30px;
  min-height: 30px;
}
.disabled {
  opacity: 0.62;
}
@media (max-width: 768px) {
  .dropzone-remove {
    min-width: 44px;
    min-height: 44px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .file-dropzone,
  .dropzone-control,
  .dropzone-icon {
    transition: none;
  }
}
</style>
