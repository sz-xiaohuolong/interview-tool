<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, ArrowUpRight, Compass, History as HistoryIcon, Play, Trash2 } from 'lucide-vue-next'
import { request, errorMessage } from '../../api'
import type { Session } from '../../types'
import { dateTime } from '../../format'
import { interviewRecords, type InterviewRecord } from '../../interview-records'
import { deleteSession as deleteComprehensiveSession, listSessions } from '../../api/interviews'
import type { InterviewSessionSummary } from '../../models/interview'
import Notice from '../../components/common/Notice.vue'
import EmptyState from '../../components/common/EmptyState.vue'
import LoadingState from '../../components/common/LoadingState.vue'
import HistoryOverviewDashboard from '../../components/history/HistoryOverviewDashboard.vue'
import AgentCoverageDashboard from '../../components/history/AgentCoverageDashboard.vue'

const sessions = ref<Session[]>([])
const loading = ref(true)
const error = ref('')
const filter = ref<'all' | 'active' | 'done'>('all')
const deletingKey = ref('')
const route = useRoute()
const router = useRouter()
const comprehensiveSessions = ref<InterviewSessionSummary[]>([])
const interviewEnabled = computed(() => router.getRoutes().some(r => r.path === '/interviews/:id'))
const activeView = ref<'records' | 'coverage'>(route.query.tab === 'coverage' && interviewEnabled.value ? 'coverage' : 'records')
const coverageRefreshKey = ref(0)

watch(() => route.query.tab, (tab) => {
  if (tab === 'coverage' && interviewEnabled.value) activeView.value = 'coverage'
  else if (tab === 'records' || !tab) activeView.value = 'records'
})

function switchView(next: 'records' | 'coverage') {
  activeView.value = next
  const targetTab = next === 'coverage' ? 'coverage' : undefined
  if (route.query.tab !== targetTab) {
    const query = { ...route.query }
    if (targetTab) query.tab = targetTab
    else delete query.tab
    void router.replace({ query })
  }
}

const tabs: { id: 'all' | 'active' | 'done'; name: string }[] = [
  { id: 'all', name: '全部练习' },
  { id: 'active', name: '待继续' },
  { id: 'done', name: '已完成' },
]

const allRecords = computed(() => interviewRecords(sessions.value, comprehensiveSessions.value))
const activeCount = computed(() => allRecords.value.filter(session => !session.done).length)
const doneCount = computed(() => allRecords.value.filter(session => session.done).length)
const shown = computed(() => allRecords.value
  .filter(session => filter.value === 'all' || (filter.value === 'done' ? session.done : !session.done)))

const markPalette = ['#1d3b4f', '#0b8a70', '#6b3cc4', '#2d6a9f', '#9e5a16', '#33485e']
function roleMark(role: string): string {
  const clean = role.trim()
  if (!clean) return '面'
  const first = clean[0]
  return /[a-z]/i.test(first) ? first.toUpperCase() : first
}
function roleTint(record: InterviewRecord): string {
  let hash = 0
  const seed = `${record.source}:${record.role}`
  for (let i = 0; i < seed.length; i++) hash = (hash * 31 + seed.charCodeAt(i)) >>> 0
  return markPalette[hash % markPalette.length]
}
function badgeClass(record: InterviewRecord): string {
  if (record.status === 'FAILED' || record.status === 'INTERRUPTED') return 'badge-red'
  if (record.status === 'CANCELLED') return 'badge-gray'
  if (record.status === 'REPORT_READY' || (record.source === 'legacy' && record.status === 'COMPLETED')) return ''
  return 'badge-orange'
}

onMounted(async () => {
  // 综合面试 启动时先注册路由；旧入口继续只加载旧接口。
  const enabled = interviewEnabled.value
  const results = await Promise.allSettled([
    request<Session[]>('/sessions').then(value => { sessions.value = value }),
    ...(enabled ? [listSessions().then(value => { comprehensiveSessions.value = value })] : []),
  ])
  error.value = results.flatMap((result, index) => result.status === 'rejected'
    ? [`${index === 0 ? '旧版面试' : '快速练习与综合面试'}记录加载失败：${errorMessage(result.reason)}`] : []).join('；')
  loading.value = false
})

async function deleteSession(session: { id: string; role: string; source: 'legacy' | 'interview'; key: string }) {
  if (deletingKey.value || !window.confirm(`删除“${session.role}”这条面试记录？删除后无法继续面试、回放或查看复盘，已整理的错题和独立练习记录会保留。`)) return
  deletingKey.value = session.key
  error.value = ''
  try {
    if (session.source === 'interview') {
      await deleteComprehensiveSession(session.id)
      comprehensiveSessions.value = comprehensiveSessions.value.filter(item => item.id !== session.id)
      coverageRefreshKey.value++
    } else {
      await request(`/sessions/${encodeURIComponent(session.id)}`, { method: 'DELETE' })
      sessions.value = sessions.value.filter(item => item.id !== session.id)
    }
  } catch (e) { error.value = errorMessage(e) }
  finally { deletingKey.value = '' }
}
</script>

<template>
  <div class="page history-page">
    <header class="history-hero">
      <div class="page-heading">
        <h1>每一次练习，都有迹可循。</h1>
        <p>继续上次的对话，或通过仪表盘回看你的练习节奏与考点覆盖。</p>
      </div>
      <div class="history-hero-actions">
        <div v-if="interviewEnabled" class="history-view-switch" role="group" aria-label="历史页面视角切换">
          <button
            type="button"
            class="view-switch-btn"
            :class="{ active: activeView === 'records' }"
            :aria-pressed="activeView === 'records'"
            data-history-view="records"
            @click="switchView('records')"
          >
            <HistoryIcon :size="14" aria-hidden="true" />
            <span>练习历史</span>
          </button>
          <button
            type="button"
            class="view-switch-btn"
            :class="{ active: activeView === 'coverage' }"
            :aria-pressed="activeView === 'coverage'"
            data-history-view="coverage"
            @click="switchView('coverage')"
          >
            <Compass :size="14" aria-hidden="true" />
            <span>Agent 考点覆盖</span>
          </button>
        </div>
        <RouterLink to="/configure/quick" class="btn btn-ink history-start">
          开始练习
          <ArrowRight :size="16" aria-hidden="true" />
        </RouterLink>
      </div>
    </header>

    <Notice :message="error" kind="error" />

    <AgentCoverageDashboard v-if="activeView === 'coverage' && interviewEnabled" :refresh-key="coverageRefreshKey" />

    <template v-else>
      <HistoryOverviewDashboard v-if="!loading && allRecords.length" :records="allRecords" />

      <div class="history-toolbar">
      <div class="tabs seg history-tabs" role="group" aria-label="面试记录筛选">
        <button
          v-for="tab in tabs"
          :key="tab.id"
          type="button"
          class="tab"
          :class="{ active: filter === tab.id }"
          :aria-pressed="filter === tab.id"
          @click="filter = tab.id"
        >
          {{ tab.name }}
        </button>
      </div>

      <dl v-if="!loading && allRecords.length" class="history-stats" aria-label="记录概览">
        <div>
          <dt>全部</dt>
          <dd class="num">{{ allRecords.length }}</dd>
        </div>
        <div>
          <dt>待继续</dt>
          <dd class="num">{{ activeCount }}</dd>
        </div>
        <div>
          <dt>已完成</dt>
          <dd class="num">{{ doneCount }}</dd>
        </div>
      </dl>
    </div>

    <LoadingState v-if="loading" />

    <section v-else class="plate history-plate" aria-label="面试记录列表">
      <div v-if="shown.length" class="history-table-heading">
        <span>岗位 / 面试记录</span>
        <span class="mono">{{ shown.length }} 条记录</span>
      </div>

      <EmptyState
        v-if="!shown.length"
        title="这里还没有面试记录"
        description="开始一场面试，让每次思考都留下记录。"
      >
        <RouterLink to="/configure/quick" class="btn btn-primary">开始第一场面试</RouterLink>
      </EmptyState>

      <ul v-else class="history-list">
        <li v-for="s in shown" :key="s.key" class="list-row history-row">
          <RouterLink :to="s.href" class="history-entry">
            <i class="mark" :style="{ '--tint': roleTint(s) }" aria-hidden="true">{{ roleMark(s.role) }}</i>
            <div class="history-main">
              <h3>{{ s.role }}</h3>
              <p class="history-meta">
                <span>{{ s.modeLabel }}</span>
                <span aria-hidden="true">·</span>
                <span class="mono">{{ dateTime(s.createdAt) }}</span>
                <template v-if="s.answerCount !== undefined">
                  <span aria-hidden="true">·</span>
                  <span>已回答 {{ s.answerCount }} 次</span>
                </template>
                <span v-if="s.mock" class="history-mock-pill">Mock 测试</span>
              </p>
            </div>
            <span class="badge history-status" :class="badgeClass(s)">{{ s.statusLabel }}</span>
          </RouterLink>

          <div class="history-actions">
            <RouterLink v-if="s.done" :to="s.replayHref" class="btn btn-glass btn-sm history-replay">
              <Play :size="14" aria-hidden="true" />回放
            </RouterLink>
            <RouterLink :to="s.href" class="text-link history-open">
              {{ s.actionLabel }} <ArrowUpRight :size="15" aria-hidden="true" />
            </RouterLink>
            <button
              type="button"
              class="btn btn-ghost btn-sm history-delete"
              :disabled="!!deletingKey"
              :aria-label="`删除${s.role}的面试记录`"
              @click="deleteSession(s)"
            >
              <Trash2 :size="15" aria-hidden="true" />{{ deletingKey === s.key ? '删除中…' : '删除' }}
            </button>
          </div>
        </li>
      </ul>
    </section>
    </template>
  </div>
</template>

<style scoped>
.history-page {
  display: grid;
  gap: 20px;
  min-width: 0;
}

.history-hero {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
}
.history-hero .page-heading {
  margin-bottom: 0;
}
.history-hero h1 {
  font-size: clamp(28px, 3.2vw, 38px);
  line-height: 1.24;
  letter-spacing: -0.02em;
  word-break: keep-all;
  overflow-wrap: break-word;
}
.history-start {
  flex: none;
}
.history-hero-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  flex-shrink: 0;
}
.history-view-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 4px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.08);
  box-shadow: inset 0 1px 2px rgba(30, 50, 70, 0.09);
}
.view-switch-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  padding: 6px 14px;
  border: 0;
  border-radius: 99px;
  background: transparent;
  color: var(--ink-2);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background 0.16s var(--ease-ui), color 0.16s var(--ease-ui), box-shadow 0.16s var(--ease-ui);
}
.view-switch-btn:hover:not(.active) {
  color: var(--ink);
  background: rgba(255, 255, 255, 0.45);
}
.view-switch-btn.active {
  color: var(--ink);
  font-weight: 600;
  background: linear-gradient(180deg, #fff, #f4f7f9);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.05), 0 2px 6px rgba(30, 52, 72, 0.14);
}

.history-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 14px 20px;
}

/* 棱面凹槽胶囊筛选条（保留 .tabs/.tab 契约） */
.history-tabs {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  margin-bottom: 0;
  border-bottom: 0;
  padding: 4px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.08);
  box-shadow: inset 0 1px 2px rgba(30, 50, 70, 0.09);
  overflow-x: auto;
  max-width: 100%;
}
.history-tabs .tab {
  min-height: 36px;
  padding: 6px 16px;
  border: 0;
  border-bottom: 0;
  border-radius: 99px;
  color: var(--ink-2);
  font-size: 13.5px;
  font-weight: 500;
  transition: background 0.16s var(--ease-ui), color 0.16s var(--ease-ui), box-shadow 0.16s var(--ease-ui);
}
.history-tabs .tab:hover:not(.active) {
  color: var(--ink);
  background: rgba(255, 255, 255, 0.42);
}
.history-tabs .tab.active {
  color: var(--ink);
  font-weight: 600;
  background: linear-gradient(180deg, #fff, #f4f7f9);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.05), 0 2px 6px rgba(30, 52, 72, 0.14);
}
:global([data-theme="room"]) .history-tabs {
  background: rgba(210, 228, 244, 0.08);
  box-shadow: inset 0 1px 2px rgba(0, 0, 0, 0.4);
}
:global([data-theme="room"]) .history-tabs .tab.active {
  background: linear-gradient(180deg, #35414c, #27313a);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.13), 0 2px 6px rgba(0, 0, 0, 0.4);
}

.history-stats {
  display: inline-flex;
  align-items: center;
  gap: 16px;
  margin: 0;
  padding: 7px 16px;
  border-radius: 99px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.8), rgba(252, 254, 255, 0.56));
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.07);
}
.history-stats > div {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
}
.history-stats > div + div {
  padding-left: 16px;
  border-left: 1px solid var(--line);
}
.history-stats dt {
  font-size: 12px;
  color: var(--ink-3);
  white-space: nowrap;
}
.history-stats dd {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--ink);
}

/* 磨砂玻璃列表容器（借鉴原型 .going） */
.history-plate {
  padding: 8px 18px 12px;
  min-width: 0;
  overflow: hidden;
}
.history-table-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 12px 10px;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-3);
}
.history-list {
  list-style: none;
  margin: 0;
  padding: 4px 0 0;
}
.history-row {
  display: flex;
  align-items: center;
  gap: 16px;
  min-height: 76px;
  padding: 12px;
  border-radius: 16px;
  border-bottom: 1px solid var(--line);
  transition: background 0.16s var(--ease-ui), box-shadow 0.16s var(--ease-ui), transform 0.16s var(--ease-ui);
}
.history-row:last-child {
  border-bottom: 0;
}
.history-row:hover {
  background: rgba(255, 255, 255, 0.8);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.05), 0 8px 20px -14px rgba(30, 52, 72, 0.28);
  transform: translateY(-1px);
  border-bottom-color: transparent;
}
:global([data-theme="room"]) .history-row:hover {
  background: rgba(210, 228, 244, 0.06);
  box-shadow: 0 0 0 1px rgba(210, 228, 244, 0.08);
}

.history-entry {
  display: flex;
  flex: 1 1 320px;
  align-items: center;
  gap: 14px;
  min-width: 0;
  border-radius: 12px;
}
.history-main {
  flex: 1;
  min-width: 0;
  display: grid;
  gap: 3px;
}
.history-main h3 {
  font-size: 15.5px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.history-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 7px;
  font-size: 12.5px;
  line-height: 1.5;
  color: var(--ink-3);
  font-variant-numeric: tabular-nums;
}
.history-mock-pill {
  display: inline-flex;
  align-items: center;
  padding: 1px 7px;
  border-radius: 99px;
  font-size: 11px;
  font-weight: 500;
  color: var(--warning);
  background: var(--warning-soft);
}
.history-status {
  flex-shrink: 0;
}

.history-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 10px 14px;
  flex-shrink: 0;
}
.history-actions .text-link {
  white-space: nowrap;
  font-weight: 550;
}
.history-replay {
  padding-inline: 12px;
}
.history-delete {
  color: var(--danger);
  flex-shrink: 0;
  padding-inline: 10px;
}
.history-delete:hover:not(:disabled) {
  background: var(--danger-soft);
  color: var(--danger);
}

@media (max-width: 960px) {
  .history-row {
    flex-wrap: wrap;
    gap: 12px;
  }
  .history-entry {
    flex-basis: 100%;
  }
  .history-actions {
    width: 100%;
    padding-left: 54px;
    justify-content: flex-start;
  }
  .history-status {
    margin-left: auto;
  }
}

@media (max-width: 768px) {
  .history-hero {
    flex-direction: column;
    align-items: flex-start;
    gap: 14px;
  }
  .history-tabs .tab {
    min-height: 44px;
    padding: 8px 16px;
  }
  .history-actions > a,
  .history-delete {
    min-height: 44px;
    display: inline-flex;
    align-items: center;
  }
}

@media (max-width: 600px) {
  .history-plate {
    padding: 6px 10px 10px;
  }
  .history-row {
    padding: 12px 8px;
  }
  .history-entry {
    flex-wrap: wrap;
    gap: 10px;
  }
  .history-main {
    flex: 1 1 calc(100% - 52px);
  }
  .history-status {
    margin-left: 50px;
  }
  .history-actions {
    padding-left: 0;
    justify-content: space-between;
  }
  .history-stats {
    width: 100%;
    justify-content: space-between;
    padding: 8px 14px;
  }
  .history-stats > div + div {
    padding-left: 12px;
  }
}
</style>
