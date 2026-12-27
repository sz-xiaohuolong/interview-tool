<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  BookOpen,
  BriefcaseBusiness,
  CornerDownLeft,
  History,
  LayoutDashboard,
  Library,
  MessagesSquare,
  Play,
  Search,
  Settings2,
  Sparkles,
  Zap,
} from 'lucide-vue-next'
import PrismKbd from '../prism/PrismKbd.vue'

interface PaletteItem {
  id: string
  icon: unknown
  label: string
  hint: string
  keywords: string
  run: () => void
}

const props = withDefaults(defineProps<{
  open: boolean
  trainingEnabled?: boolean
}>(), {
  trainingEnabled: true,
})

const emit = defineEmits<{
  'update:open': [value: boolean]
  'open-model-settings': []
}>()

const router = useRouter()
const query = ref('')
const selectedIndex = ref(0)
const inputEl = ref<HTMLInputElement | null>(null)
const listEl = ref<HTMLDivElement | null>(null)

function close() {
  emit('update:open', false)
}

function go(path: string) {
  close()
  void router.push(path)
}

function openModelSettings() {
  close()
  emit('open-model-settings')
}

const allItems = computed<PaletteItem[]>(() => {
  const items: PaletteItem[] = [
    { id: 'act-interview', icon: Play, label: '开始综合面试', hint: '快捷动作', keywords: 'start mock interview 模拟 面试', run: () => go('/interviews') },
    { id: 'act-quick', icon: Zap, label: '开始快速练习', hint: '快捷动作', keywords: 'quick practice 练习', run: () => go('/configure/quick') },
    { id: 'act-model', icon: Settings2, label: '打开模型配置', hint: '快捷动作', keywords: 'model api key config 设置 连接', run: openModelSettings },
    { id: 'nav-home', icon: LayoutDashboard, label: '练习概览', hint: '页面', keywords: 'dashboard home today 首页 今天', run: () => go('/') },
    { id: 'nav-quick', icon: Zap, label: '快速练习', hint: '页面', keywords: 'configure quick 题量 岗位', run: () => go('/configure/quick') },
    { id: 'nav-interviews', icon: MessagesSquare, label: '综合面试', hint: '页面', keywords: 'interviews room 四阶段 模拟', run: () => go('/interviews') },
  ]
  if (props.trainingEnabled) {
    items.push(
      { id: 'nav-review', icon: BookOpen, label: '专项训练 · 错题重练', hint: '页面', keywords: 'review mistakes 错题 复盘', run: () => go('/review') },
      { id: 'nav-stories', icon: Sparkles, label: '专项训练 · 项目经历', hint: '页面', keywords: 'stories project 项目 经历', run: () => go('/stories') },
    )
  }
  items.push(
    { id: 'nav-materials', icon: Library, label: '个人资料库', hint: '页面', keywords: 'materials resume jd 简历 项目 资料', run: () => go('/materials') },
    { id: 'nav-job-search', icon: Search, label: '岗位搜索', hint: '页面', keywords: 'job search 找工作 招聘 岗位', run: () => go('/job-search') },
    { id: 'nav-job-apps', icon: BriefcaseBusiness, label: '求职管理', hint: '页面', keywords: 'job applications 投递 进度 面试安排', run: () => go('/job-applications') },
    { id: 'nav-history', icon: History, label: '面试历史', hint: '页面', keywords: 'history replay reports 复盘 记录', run: () => go('/history') },
  )
  return items
})

const filteredItems = computed(() => {
  const keyword = query.value.trim().toLowerCase()
  if (!keyword) return allItems.value
  return allItems.value.filter(item =>
    `${item.label} ${item.hint} ${item.keywords}`.toLowerCase().includes(keyword),
  )
})

watch(() => props.open, async isOpen => {
  if (isOpen) {
    query.value = ''
    selectedIndex.value = 0
    await nextTick()
    inputEl.value?.focus()
  }
})

watch(query, () => {
  selectedIndex.value = 0
})

watch(selectedIndex, async () => {
  await nextTick()
  const active = listEl.value?.querySelector<HTMLElement>('[aria-selected="true"]')
  active?.scrollIntoView?.({ block: 'nearest' })
})

function onKeydown(event: KeyboardEvent) {
  if (event.isComposing) return
  if (event.key === 'Escape') {
    event.preventDefault()
    close()
    return
  }
  if (!filteredItems.value.length) return
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    selectedIndex.value = Math.min(selectedIndex.value + 1, filteredItems.value.length - 1)
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    selectedIndex.value = Math.max(selectedIndex.value - 1, 0)
  } else if (event.key === 'Enter') {
    event.preventDefault()
    filteredItems.value[selectedIndex.value]?.run()
  }
}

function onGlobalKeydown(event: KeyboardEvent) {
  if (props.open && event.key === 'Escape') {
    event.preventDefault()
    close()
  }
}

watch(() => props.open, isOpen => {
  if (isOpen) window.addEventListener('keydown', onGlobalKeydown)
  else window.removeEventListener('keydown', onGlobalKeydown)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onGlobalKeydown)
})
</script>

<template>
  <Teleport to="body">
    <Transition name="palette-fade">
      <div
        v-if="open"
        class="scrim palette-scrim"
        @pointerdown.self="close"
      >
        <div
          class="palette"
          role="dialog"
          aria-modal="true"
          aria-label="命令面板"
        >
          <label class="palette-in">
            <Search :size="18" aria-hidden="true" />
            <input
              ref="inputEl"
              v-model="query"
              type="text"
              autocomplete="off"
              spellcheck="false"
              placeholder="跳转页面或执行动作，如“综合面试”“模型配置”"
              @keydown="onKeydown"
            />
            <PrismKbd>esc</PrismKbd>
          </label>
          <div ref="listEl" class="palette-list" role="listbox" aria-label="快捷结果">
            <button
              v-for="(item, index) in filteredItems"
              :key="item.id"
              type="button"
              role="option"
              :aria-selected="index === selectedIndex"
              @pointermove="selectedIndex = index"
              @click="item.run"
            >
              <component :is="item.icon" :size="16" aria-hidden="true" />
              <span>{{ item.label }}</span>
              <em>{{ item.hint }}</em>
              <CornerDownLeft v-if="index === selectedIndex" :size="14" aria-hidden="true" />
            </button>
            <p v-if="!filteredItems.length" class="palette-none">
              没有找到“{{ query }}”。试试“练习”“简历”“岗位”或“模型”。
            </p>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.palette-scrim {
  position: fixed;
  inset: 0;
  z-index: 60;
  display: grid;
  place-items: start center;
  padding: 24px;
  overflow: auto;
}
.palette {
  width: 100%;
  max-width: 600px;
  margin-top: 10vh;
  border-radius: 24px;
  overflow: hidden;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(246, 249, 252, 0.92));
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.08),
    0 40px 80px -30px rgba(20, 40, 60, 0.48);
  backdrop-filter: blur(22px) saturate(1.3);
}
:root[data-theme="room"] .palette {
  background: linear-gradient(180deg, rgba(28, 37, 46, 0.96), rgba(18, 24, 30, 0.94));
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.1),
    0 0 0 1px rgba(200, 222, 240, 0.12),
    0 40px 80px -24px #000;
}
.palette-in {
  display: flex;
  align-items: center;
  gap: 12px;
  height: 60px;
  padding: 0 18px;
  margin: 0;
  border-bottom: 1px solid var(--line);
  color: var(--ink-3);
}
.palette-in input {
  flex: 1;
  min-width: 0;
  border: 0;
  background: none;
  box-shadow: none;
  outline: 0;
  padding: 0;
  font-size: 16px;
  color: var(--ink);
}
.palette-in input:hover:not(:disabled),
.palette-in input:focus {
  background: none;
  border: 0;
  outline: 0;
  box-shadow: none;
}
.palette-list {
  padding: 8px;
  max-height: 396px;
  overflow: auto;
}
.palette-list button {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 12px;
  border: 0;
  border-radius: 13px;
  background: transparent;
  color: var(--ink-2);
  text-align: left;
  transition: background 0.14s ease, color 0.14s ease;
}
.palette-list button span {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 14.5px;
  color: var(--ink);
}
.palette-list button em {
  font-size: 12.5px;
  color: var(--ink-3);
  white-space: nowrap;
}
.palette-list button[aria-selected="true"] {
  background: rgba(38, 60, 80, 0.08);
  color: var(--ink);
}
:root[data-theme="room"] .palette-list button[aria-selected="true"] {
  background: rgba(210, 228, 244, 0.12);
}
.palette-none {
  padding: 24px 14px;
  font-size: 14px;
  color: var(--ink-2);
}

.palette-fade-enter-active,
.palette-fade-leave-active {
  transition: opacity 0.16s ease;
}
.palette-fade-enter-active .palette,
.palette-fade-leave-active .palette {
  transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.16s ease;
}
.palette-fade-enter-from,
.palette-fade-leave-to {
  opacity: 0;
}
.palette-fade-enter-from .palette,
.palette-fade-leave-to .palette {
  transform: translateY(-10px) scale(0.985);
}

@media (max-width: 600px) {
  .palette-scrim { padding: 14px; }
  .palette { margin-top: 6vh; border-radius: 20px; }
  .palette-in input { font-size: 15px; }
}
</style>
