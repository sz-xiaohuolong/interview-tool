<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { training } from '../../api/training'
import type { Page } from '../../models/training'

const props = withDefaults(defineProps<{ modelValue: string[]; kinds?: string[] }>(), {
  kinds: () => ['RESUME', 'PROJECT'],
})
const emit = defineEmits<{ 'update:modelValue': [string[]] }>()

interface Material { id: string; kind: string; name: string }
const items = ref<Material[]>([])
const cursor = ref<string | null>(null)
const error = ref('')
const busy = ref(false)

const kindLabels: Record<string, string> = { RESUME: '简历', PROJECT: '项目', JD: 'JD' }
const kindFacet: Record<string, number> = { RESUME: 3, PROJECT: 2, JD: 4 }
const filteredItems = computed(() => items.value.filter(m => props.kinds.includes(m.kind)))

async function load(more = false) {
  busy.value = true
  error.value = ''
  try {
    const p = await training<Page<Material>>(`/available-materials?limit=20&cursor=${encodeURIComponent(more ? cursor.value || '' : '')}`)
    items.value = more ? [...items.value, ...p.items] : p.items
    cursor.value = p.nextCursor
  } catch (e) {
    error.value = e instanceof Error ? e.message : '资料读取失败'
  } finally {
    busy.value = false
  }
}

function toggle(id: string, checked: boolean) {
  emit('update:modelValue', checked ? [...props.modelValue, id] : props.modelValue.filter(x => x !== id))
}

onMounted(() => load())
</script>

<template>
  <fieldset class="plate material-picker training-fieldset">
    <legend class="picker-legend">
      <span>选择本机资料（最多 5 份）</span>
      <span class="picker-count mono">{{ modelValue.length }} / 5</span>
    </legend>
    <p class="tiny muted picker-desc">只发送随后预览的文本快照。没有资料也可继续，缺失事实保持未知。</p>
    <p v-if="error" class="picker-error" role="alert">{{ error }}</p>

    <div v-if="filteredItems.length" class="picker-grid training-checks">
      <label
        v-for="m in filteredItems"
        :key="m.id"
        class="picker-option"
        :class="{
          selected: modelValue.includes(m.id),
          disabled: !modelValue.includes(m.id) && modelValue.length >= 5,
        }"
      >
        <input
          type="checkbox"
          :value="m.id"
          :checked="modelValue.includes(m.id)"
          :disabled="!modelValue.includes(m.id) && modelValue.length >= 5"
          @change="toggle(m.id, ($event.target as HTMLInputElement).checked)"
        />
        <span class="picker-name">{{ m.name }}</span>
        <span class="picker-kind">
          <i class="picker-facet-dot" :style="{ background: `var(--f${kindFacet[m.kind] ?? 3})` }" aria-hidden="true" />
          <span>{{ kindLabels[m.kind] || m.kind }}</span>
        </span>
      </label>
    </div>

    <p v-if="!items.length && !busy" class="picker-empty muted">没有可选资料，可在资料库中添加。</p>
    <button v-if="cursor" type="button" class="btn btn-glass btn-sm picker-more" :disabled="busy" @click="load(true)">
      <span v-if="busy" class="spinner" aria-hidden="true" />
      <span>继续读取资料</span>
    </button>
  </fieldset>
</template>

<style scoped>
.material-picker.training-fieldset {
  padding: 18px 20px;
  border-radius: 18px;
  border: 0;
  min-width: 0;
}
.material-picker.training-fieldset legend.picker-legend {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  float: left;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
  margin: 0 0 6px;
  padding: 0;
}
.picker-count {
  font-size: 12px;
  font-weight: 500;
  color: var(--ink-3);
  padding: 2px 9px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.06);
}
.picker-desc {
  clear: both;
  margin-bottom: 12px;
}
.picker-error {
  margin-bottom: 10px;
  padding: 8px 12px;
  border-radius: 11px;
  background: var(--danger-soft);
  border: 1px solid rgba(213, 56, 47, 0.25);
  color: var(--danger);
  font-size: 13px;
}
.picker-grid.training-checks {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 220px), 1fr));
  gap: 8px;
  margin: 0;
}
.picker-option {
  display: flex;
  align-items: center;
  gap: 9px;
  min-height: 40px;
  padding: 8px 12px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(30, 52, 72, 0.1);
  color: var(--ink-2);
  font-size: 13.5px;
  font-weight: 500;
  margin: 0;
  cursor: pointer;
  transition: background 0.15s ease, border-color 0.15s ease, box-shadow 0.15s ease, opacity 0.15s ease;
}
.picker-option:hover:not(.disabled) {
  background: rgba(255, 255, 255, 0.94);
  border-color: rgba(30, 52, 72, 0.2);
}
.picker-option.selected {
  color: var(--ink);
  background: linear-gradient(180deg, #ffffff, rgba(70, 163, 228, 0.08));
  border-color: rgba(70, 163, 228, 0.45);
  box-shadow: 0 2px 8px -4px rgba(70, 163, 228, 0.35);
}
.picker-option.disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
.picker-option input[type="checkbox"] {
  flex: 0 0 16px;
  width: 16px;
  height: 16px;
  margin: 0;
  accent-color: var(--accent);
}
.picker-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.picker-kind {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  color: var(--ink-3);
}
.picker-facet-dot {
  width: 7px;
  height: 7px;
  flex: none;
  display: inline-block;
  clip-path: polygon(50% 0, 100% 38%, 81% 100%, 19% 100%, 0 38%);
}
.picker-empty {
  font-size: 13.5px;
  margin: 4px 0 0;
}
.picker-more {
  margin-top: 12px;
}

@media (max-width: 600px) {
  .material-picker.training-fieldset {
    padding: 16px;
  }
  .picker-option,
  .picker-more {
    min-height: 44px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .picker-option {
    transition: none;
  }
}
</style>
