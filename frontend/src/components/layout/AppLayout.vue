<script setup lang="ts">
import { ChevronRight, Search } from 'lucide-vue-next'
import { useRoute } from 'vue-router'
import { computed, nextTick, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import ModelSettingsDialog from '../model/ModelSettingsDialog.vue'
import CommandPalette from './CommandPalette.vue'
import DailyQuote from './DailyQuote.vue'
import PrismLogo from '../prism/PrismLogo.vue'
import PrismKbd from '../prism/PrismKbd.vue'
import { notifyModelConfigurationChanged, type ModelConfiguration } from '../../model-settings'
import { interviewNavigationKey, navigationFor, type InterviewNavigationContext } from '../../navigation'

const props = withDefaults(defineProps<{
  providerLabel: string
  mock: boolean
  configured: boolean
  demo?: boolean
  trainingEnabled?: boolean
}>(), {
  demo: false,
  trainingEnabled: true,
})

const emit = defineEmits<{ 'configuration-changed': [] }>()
const settingsOpen = ref(false)
const paletteOpen = ref(false)
const savedSettings = ref<ModelConfiguration | null>(null)
const topNavRef = ref<HTMLElement | null>(null)

function centerActiveNav() {
  const nav = topNavRef.value
  if (!nav || nav.scrollWidth <= nav.clientWidth) return
  const active = nav.querySelector<HTMLElement>('a[aria-current="page"]')
  if (!active) return
  const target = active.offsetLeft + active.offsetWidth / 2 - nav.clientWidth / 2
  nav.scrollLeft = Math.max(0, Math.min(nav.scrollWidth - nav.clientWidth, target))
}

const label = computed(() =>
  !savedSettings.value
    ? props.providerLabel
    : savedSettings.value.provider === 'mock'
      ? '测试模式 · Mock'
      : savedSettings.value.configured
        ? `模型已配置 · ${savedSettings.value.model}`
        : '模型待配置',
)
const isMock = computed(() => (savedSettings.value ? savedSettings.value.provider === 'mock' : props.mock))
const isConfigured = computed(() => (savedSettings.value ? savedSettings.value.configured : props.configured))

function settingsSaved(value: ModelConfiguration) {
  if (!savedSettings.value || value.revision >= savedSettings.value.revision) savedSettings.value = value
  notifyModelConfigurationChanged()
  emit('configuration-changed')
}

const route = useRoute()
const currentInterview = ref<InterviewNavigationContext | null>(null)
provide(interviewNavigationKey, currentInterview)

const location = computed(() =>
  navigationFor(
    route.path,
    typeof route.meta.title === 'string' ? route.meta.title : '',
    currentInterview.value?.id === String(route.params.id) ? currentInterview.value.sessionType : undefined,
  ),
)

const isOverview = computed(() => location.value.primary === 'overview' && location.value.breadcrumbs.length === 1)

const navigation = [
  { to: '/', title: '练习概览', section: 'overview' },
  { to: '/configure/quick', title: '快速练习', section: 'quick' },
  { to: '/interviews', title: '综合面试', section: 'interview' },
  { to: '/materials', title: '个人资料库', section: 'materials' },
  { to: '/job-search', title: '岗位搜索', section: 'job-search' },
  { to: '/job-applications', title: '求职管理', section: 'jobs' },
  { to: '/history', title: '面试历史', section: 'history' },
]

function onGlobalKeydown(event: KeyboardEvent) {
  if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    paletteOpen.value = !paletteOpen.value
  }
}

onMounted(() => {
  window.addEventListener('keydown', onGlobalKeydown)
  window.addEventListener('resize', centerActiveNav, { passive: true })
  void nextTick(centerActiveNav)
})

watch(() => [location.value.primary, props.trainingEnabled], () => {
  void nextTick(centerActiveNav)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onGlobalKeydown)
  window.removeEventListener('resize', centerActiveNav)
})
</script>

<template>
  <div class="prism-shell">
    <div class="daylight" aria-hidden="true"><i /><i /><i /></div>

    <header class="top">
      <div class="brand-wrap">
        <RouterLink to="/" class="brand" aria-label="棱面，回到练习概览">
          <PrismLogo :size="26" />
          <b>棱面</b>
        </RouterLink>
        <div class="topbar-meta" :class="{ 'is-demo': demo }">
          <span class="connection-dot" :class="{ mock: demo }" aria-hidden="true" />
          <span>{{ demo ? '演示工作空间' : '本地工作空间' }}</span>
          <span class="meta-sep" aria-hidden="true">/</span>
          <span>{{ demo ? '演示版' : '个人版' }}</span>
        </div>
      </div>

      <nav ref="topNavRef" class="top-nav" aria-label="主导航">
        <template v-for="item in navigation" :key="item.to">
          <RouterLink :to="item.to" custom v-slot="{ href, navigate }">
            <a
              :href="href"
              @click="navigate"
              :aria-label="item.title"
              :title="item.title"
              class="nav-item"
              :class="{ 'router-link-active': location.primary === item.section }"
              :aria-current="location.primary === item.section ? 'page' : undefined"
            >
              <span v-if="location.primary === item.section" class="nav-pill" aria-hidden="true" />
              <span class="nav-text">{{ item.title }}</span>
            </a>
          </RouterLink>
          <slot v-if="item.section === 'interview'" name="training-navigation" />
        </template>
      </nav>

      <div class="top-right">
        <button
          type="button"
          class="search"
          data-command-palette
          aria-label="打开命令搜索"
          @click="paletteOpen = true"
        >
          <Search :size="15" aria-hidden="true" />
          <span>搜索</span>
          <PrismKbd>⌘K</PrismKbd>
        </button>

        <button
          type="button"
          class="model-trigger"
          data-model-settings
          aria-label="打开模型配置"
          :title="label"
          :class="{ 'is-mock': isMock, 'is-unconfigured': !isConfigured }"
          @click="settingsOpen = true"
        >
          <span class="connection-dot" :class="{ unavailable: !isConfigured, mock: isMock }" aria-hidden="true" />
          <span class="model-label">{{ label }}</span>
        </button>

        <RouterLink to="/interviews" class="btn btn-ink btn-sm top-cta">开始模拟</RouterLink>
      </div>
    </header>

    <div class="crumb-bar" :class="{ 'is-home': isOverview }">
      <nav class="topbar-path" aria-label="当前位置">
        <ol>
          <li v-for="(step, index) in location.breadcrumbs" :key="index">
            <ChevronRight v-if="index" :size="11" aria-hidden="true" />
            <RouterLink v-if="step.to" :to="step.to">{{ step.title }}</RouterLink>
            <span v-else aria-current="page">{{ step.title }}</span>
          </li>
        </ol>
      </nav>
    </div>

    <main id="main-content" class="prism-main">
      <div v-if="demo" class="demo-notice-wrap">
        <p data-demo-notice class="demo-notice" role="note">
          演示工作空间 · 预置内容为虚构样例；新建练习使用单独配置的真实模型。
        </p>
      </div>
      <slot />
    </main>

    <DailyQuote />

    <CommandPalette
      v-model:open="paletteOpen"
      :training-enabled="trainingEnabled"
      @open-model-settings="settingsOpen = true"
    />
    <ModelSettingsDialog v-model:open="settingsOpen" @saved="settingsSaved" />
  </div>
</template>

<style scoped>
.prism-shell {
  min-height: 100dvh;
  display: flex;
  flex-direction: column;
  position: relative;
}

.top {
  position: sticky;
  top: 0;
  z-index: 30;
  height: 68px;
  padding: 0 28px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}
.top::before {
  content: "";
  position: absolute;
  inset: 0 0 -18px;
  z-index: -1;
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  mask: linear-gradient(#000 56%, transparent);
  -webkit-mask: linear-gradient(#000 56%, transparent);
  pointer-events: none;
}

.brand-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 0 0 auto;
}
.brand {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  font-size: 16.5px;
  font-weight: 600;
  letter-spacing: -0.01em;
  color: var(--ink);
  white-space: nowrap;
  flex-shrink: 0;
}
.topbar-meta {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 26px;
  padding: 0 10px;
  border-radius: 99px;
  font-size: 11.5px;
  font-weight: 500;
  color: var(--ink-2);
  background: rgba(255, 255, 255, 0.56);
  box-shadow: inset 0 0 0 1px rgba(30, 52, 72, 0.08);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.topbar-meta.is-demo {
  color: var(--warning);
  background: var(--warning-soft);
  box-shadow: inset 0 0 0 1px rgba(219, 158, 34, 0.28);
}
.meta-sep { opacity: 0.45; }
:root[data-theme="room"] .topbar-meta {
  background: rgba(210, 228, 244, 0.08);
  box-shadow: inset 0 0 0 1px rgba(210, 228, 244, 0.12);
}

.top-nav {
  display: flex;
  align-items: center;
  flex: 0 1 auto;
  min-width: 0;
  padding: 4px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.075);
  box-shadow: inset 0 1px 2px rgba(30, 50, 70, 0.1), 0 1px 0 rgba(255, 255, 255, 0.8);
  max-width: 100%;
  overflow-x: auto;
  scrollbar-width: none;
}
.top-nav::-webkit-scrollbar { display: none; }
:root[data-theme="room"] .top-nav {
  background: rgba(210, 228, 244, 0.08);
  box-shadow: inset 0 1px 2px rgba(0, 0, 0, 0.35);
}

/* :deep 支持来自 App.vue 插槽的专项训练链接 */
.top-nav :deep(.nav-item),
.top-nav :deep(.nav-link) {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 6px 12px;
  border-radius: 99px;
  color: var(--ink-2);
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  flex-shrink: 0;
  transition: color 0.15s ease;
}
.top-nav :deep(.nav-item:hover),
.top-nav :deep(.nav-link:hover),
.top-nav :deep(a[aria-current="page"]) {
  color: var(--ink);
}
.top-nav :deep(.nav-text) {
  position: relative;
  z-index: 1;
}
.top-nav :deep(.nav-pill) {
  position: absolute;
  inset: 0;
  border-radius: 99px;
  background: linear-gradient(180deg, #fff, #f4f7f9);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.05), 0 2px 5px rgba(30, 52, 72, 0.14);
}
:root[data-theme="room"] .top-nav :deep(.nav-pill) {
  background: linear-gradient(180deg, #35414c, #27313a);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.13), 0 2px 6px rgba(0, 0, 0, 0.4);
}

.top-right {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 8px;
}
.search {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 36px;
  padding: 0 8px 0 11px;
  border: 0;
  border-radius: 11px;
  background: transparent;
  color: var(--ink-2);
  font-size: 13px;
  white-space: nowrap;
  transition: background 0.15s ease, color 0.15s ease;
}
.search:hover {
  background: rgba(255, 255, 255, 0.65);
  color: var(--ink);
}
:root[data-theme="room"] .search:hover {
  background: rgba(210, 228, 244, 0.1);
}

.model-trigger {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 36px;
  max-width: 196px;
  padding: 0 12px;
  border: 0;
  border-radius: 99px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.85), rgba(255, 255, 255, 0.56));
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.08);
  color: var(--ink-2);
  font-size: 12.5px;
  font-weight: 500;
  white-space: nowrap;
  transition: background 0.15s ease, box-shadow 0.15s ease, color 0.15s ease;
}
.model-trigger:hover {
  background: #fff;
  color: var(--ink);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.14);
}
.model-trigger.is-mock {
  color: var(--warning);
}
.model-trigger.is-unconfigured {
  color: var(--danger);
}
.model-label {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
:root[data-theme="room"] .model-trigger {
  background: rgba(210, 228, 244, 0.09);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.1), 0 0 0 1px rgba(210, 228, 244, 0.1);
}

.top-cta {
  height: 36px;
  min-height: 36px;
  padding: 0 14px;
  font-size: 13px;
  border-radius: 11px;
}

.crumb-bar {
  max-width: 1400px;
  width: 100%;
  margin: 0 auto;
  padding: 6px 36px 0;
}
.crumb-bar.is-home {
  padding-top: 2px;
  opacity: 0.68;
}
.topbar-path ol {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  list-style: none;
  margin: 0;
  padding: 0;
  font-size: 12.5px;
  color: var(--ink-3);
}
.topbar-path li {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.topbar-path a {
  color: var(--ink-2);
  transition: color 0.15s ease;
}
.topbar-path a:hover {
  color: var(--ink);
  text-decoration: underline;
  text-underline-offset: 3px;
}
.topbar-path [aria-current="page"] {
  color: var(--ink-2);
  font-weight: 500;
}

.prism-main {
  flex: 1;
  min-width: 0;
}

.demo-notice-wrap {
  max-width: 1400px;
  margin: 0 auto;
  padding: 12px 36px 0;
}
.demo-notice {
  margin: 0;
  padding: 10px 14px;
  border-radius: 12px;
  background: var(--warning-soft);
  border: 1px solid rgba(219, 158, 34, 0.28);
  color: var(--warning);
  font-size: 13px;
  line-height: 1.6;
}

@media (max-width: 1380px) {
  .top {
    padding: 0 20px;
    gap: 10px;
  }
  .topbar-meta { display: none; }
  .model-trigger { max-width: 158px; }
}
@media (max-width: 1240px) {
  .top-nav :deep(.nav-item),
  .top-nav :deep(.nav-link) {
    padding: 6px 10px;
    font-size: 12.5px;
  }
  .search span,
  .search :deep(.kbd) {
    display: none;
  }
  .search {
    width: 36px;
    padding: 0;
    justify-content: center;
  }
  .model-trigger { max-width: 140px; }
}
@media (max-width: 1060px) {
  .top-cta { display: none; }
  .top-nav :deep(.nav-item),
  .top-nav :deep(.nav-link) {
    padding: 6px 8px;
    font-size: 12px;
  }
}
@media (max-width: 900px) {
  .top {
    height: 60px;
    padding: 0 16px;
    gap: 10px;
  }
  .top-nav {
    position: fixed;
    bottom: max(12px, env(safe-area-inset-bottom));
    left: 50%;
    transform: translateX(-50%);
    z-index: 40;
    max-width: calc(100vw - 20px);
    padding: 4px 16px;
    background: rgba(247, 250, 252, 0.96);
    backdrop-filter: blur(22px) saturate(1.35);
    -webkit-backdrop-filter: blur(22px) saturate(1.35);
    box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.1), 0 14px 32px -10px rgba(30, 52, 72, 0.42);
    mask-image: linear-gradient(90deg, transparent 0, #000 18px, #000 calc(100% - 18px), transparent 100%);
    -webkit-mask-image: linear-gradient(90deg, transparent 0, #000 18px, #000 calc(100% - 18px), transparent 100%);
    scroll-snap-type: x proximity;
  }
  :root[data-theme="room"] .top-nav {
    display: none;
  }
  .top-nav :deep(.nav-item),
  .top-nav :deep(.nav-link) {
    padding: 7px 11px;
    font-size: 12.5px;
    scroll-snap-align: center;
  }
  .model-trigger {
    max-width: 150px;
    padding: 0 10px;
    height: 34px;
  }
  .crumb-bar { padding: 4px 18px 0; }
  .demo-notice-wrap { padding: 10px 18px 0; }
}
@media (max-width: 480px) {
  .model-trigger { max-width: 118px; }
  .crumb-bar { padding: 4px 14px 0; }
  .demo-notice-wrap { padding: 8px 14px 0; }
}
</style>
