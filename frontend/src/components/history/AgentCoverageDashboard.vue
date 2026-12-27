<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ArrowRight, ArrowUpRight, CheckCircle2, Circle, Clock3, RefreshCw, Sparkles } from 'lucide-vue-next'
import { agentTopicLabels, displayDate, getAgentCoverage } from '../../api/interviews'
import { errorMessage } from '../../api'
import type { AgentCoverageLevel, AgentCoveragePoint, AgentCoverageSummary, AgentCoverageTheme } from '../../models/interview'
import PrismPolygon, { type PrismPolygonAxis } from '../prism/PrismPolygon.vue'
import Notice from '../common/Notice.vue'
import LoadingState from '../common/LoadingState.vue'

const props = withDefaults(defineProps<{
  refreshKey?: number
}>(), {
  refreshKey: 0,
})

const levels: { id: AgentCoverageLevel; label: string }[] = [
  { id: 'ALL', label: '全部职级' },
  { id: 'INTERN', label: '实习生' },
  { id: 'JUNIOR', label: '初级' },
  { id: 'SENIOR', label: '中高级' },
]

const statusFilters = [
  { id: 'ALL', label: '全部状态' },
  { id: 'UNPRACTICED', label: '未练' },
  { id: 'ASKED', label: '已问未答' },
  { id: 'ANSWERED', label: '已答' },
] as const

type PointStatusFilter = typeof statusFilters[number]['id']

const selectedLevel = ref<AgentCoverageLevel>('ALL')
const selectedThemeId = ref<string>('ALL')
const selectedStatus = ref<PointStatusFilter>('ALL')
const hoveredThemeIndex = ref<number | null>(null)
const data = ref<AgentCoverageSummary | null>(null)
const loading = ref(true)
const error = ref('')
let requestSeq = 0

const facetColors = ['var(--f3)', 'var(--f2)', 'var(--f4)', 'var(--f1)', 'var(--f0)', '#2d6a9f']

async function load() {
  const seq = ++requestSeq
  loading.value = true
  error.value = ''
  try {
    const res = await getAgentCoverage(selectedLevel.value)
    if (seq !== requestSeq) return
    data.value = res
  } catch (e) {
    if (seq !== requestSeq) return
    error.value = errorMessage(e)
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

onMounted(load)
watch([selectedLevel, () => props.refreshKey], load)

const radarShortLabels: Record<string, string> = {
  AGENT_ARCHITECTURE: '架构与规划',
  AGENT_CONTEXT_MEMORY: '上下文记忆',
  AGENT_HARNESS_TOOL: '工具与执行',
  AGENT_RAG: 'RAG',
  AGENT_EVALUATION: '评测与质量',
  AGENT_FRAMEWORK: '框架与接入',
}

function shortThemeLabel(theme: AgentCoverageTheme) {
  return agentTopicLabels[theme.id] || theme.label
}

const polygonAxes = computed<PrismPolygonAxis[]>(() => {
  if (!data.value) return []
  return data.value.themes.map((theme, idx) => {
    const pct = theme.totalPoints ? Math.round((theme.practicedPoints / theme.totalPoints) * 100) : 0
    return {
      key: theme.id,
      label: radarShortLabels[theme.id] || shortThemeLabel(theme),
      value: pct,
      color: facetColors[idx % facetColors.length],
      detail: `已练 ${theme.practicedPoints}/${theme.totalPoints}（已答 ${theme.answeredPoints}）`,
    }
  })
})

const activeThemeIndex = computed<number | null>(() => {
  if (hoveredThemeIndex.value !== null) return hoveredThemeIndex.value
  if (!data.value || selectedThemeId.value === 'ALL') return null
  const idx = data.value.themes.findIndex(t => t.id === selectedThemeId.value)
  return idx >= 0 ? idx : null
})

function onSelectPolygonAxis(index: number) {
  const theme = data.value?.themes[index]
  if (!theme) return
  selectedThemeId.value = selectedThemeId.value === theme.id ? 'ALL' : theme.id
}

function practiceLink(themeId?: string, preference: 'NEW_FIRST' | 'REVIEW' = 'NEW_FIRST') {
  const query: Record<string, string> = {
    role: '大模型应用 / Agent 开发工程师',
    preference,
  }
  if (selectedLevel.value !== 'ALL') query.level = selectedLevel.value
  if (themeId && themeId !== 'ALL') query.topics = themeId
  return { path: '/configure/quick', query }
}

const unpracticedCount = computed(() =>
  data.value ? Math.max(0, data.value.totalPoints - data.value.practicedPoints) : 0,
)

const coveragePct = computed(() =>
  data.value?.totalPoints ? Math.round((data.value.practicedPoints / data.value.totalPoints) * 100) : 0,
)

interface VisiblePointRow {
  themeId: string
  themeLabel: string
  color: string
  point: AgentCoveragePoint
}

const visiblePoints = computed<VisiblePointRow[]>(() => {
  if (!data.value) return []
  const rows: VisiblePointRow[] = []
  data.value.themes.forEach((theme, idx) => {
    if (selectedThemeId.value !== 'ALL' && theme.id !== selectedThemeId.value) return
    const label = shortThemeLabel(theme)
    const color = facetColors[idx % facetColors.length]
    for (const point of theme.points) {
      if (selectedStatus.value !== 'ALL' && point.status !== selectedStatus.value) continue
      rows.push({ themeId: theme.id, themeLabel: label, color, point })
    }
  })
  return rows
})

function statusLabel(status: AgentCoveragePoint['status']) {
  if (status === 'ANSWERED') return '已答'
  if (status === 'ASKED') return '已问未答'
  return '未练'
}
</script>

<template>
  <section class="coverage-board" aria-label="Agent 考点覆盖仪表盘">
    <div class="cov-toolbar">
      <div class="cov-level-group">
        <div class="tabs seg cov-seg" role="group" aria-label="按目标职级筛选覆盖度">
          <button
            v-for="item in levels"
            :key="item.id"
            type="button"
            class="tab"
            :class="{ active: selectedLevel === item.id }"
            :aria-pressed="selectedLevel === item.id"
            @click="selectedLevel = item.id"
          >
            {{ item.label }}
          </button>
        </div>
        <span class="cov-note">单场防重与复习池按职级隔离；排除 Mock 与已删除记录。</span>
      </div>

      <div v-if="data" class="cov-seed-pill" aria-label="已接入原题素材统计">
        <Sparkles :size="14" aria-hidden="true" />
        <span>
          原题素材 <strong class="num">{{ data.seedCatalog.total }}</strong> 题 · 覆盖
          <strong class="num">{{ data.seedCatalog.mappedPoints }}/{{ data.totalPoints }}</strong> 考点
        </span>
        <span class="cov-seed-sources">
          <template v-for="(src, idx) in data.seedCatalog.sources" :key="src.name">
            <span v-if="idx > 0" aria-hidden="true">·</span>
            <span>{{ src.name }} {{ src.count }}</span>
          </template>
        </span>
      </div>
    </div>

    <Notice :message="error" kind="error">
      <button v-if="error" type="button" class="btn btn-glass btn-sm cov-retry" @click="load">
        <RefreshCw :size="13" aria-hidden="true" />重试
      </button>
    </Notice>

    <LoadingState v-if="loading && !data" />

    <template v-else-if="data">
      <div class="cov-top-grid">
        <article class="plate cov-radar-card">
          <div class="cov-card-head">
            <div>
              <h2>6 主题覆盖棱面</h2>
              <p class="cov-sub">顶点表示各主题已问考点占比，点击顶点筛选下方明细。</p>
            </div>
            <span class="cov-pct num">{{ coveragePct }}%</span>
          </div>

          <div class="cov-polygon-wrap">
            <PrismPolygon
              :size="250"
              :axes="polygonAxes"
              :show-names="true"
              :highlight="activeThemeIndex"
              aria-label="Agent 六大主题真实覆盖率多边形图"
              @hover="hoveredThemeIndex = $event"
              @select="onSelectPolygonAxis"
            />
          </div>

          <dl class="cov-kpis">
            <div>
              <dt>已练考点</dt>
              <dd class="num">{{ data.practicedPoints }}<small>/{{ data.totalPoints }}</small></dd>
            </div>
            <div>
              <dt>已答考点</dt>
              <dd class="num">{{ data.answeredPoints }}</dd>
            </div>
            <div>
              <dt>未练考点</dt>
              <dd class="num">{{ unpracticedCount }}</dd>
            </div>
            <div>
              <dt>有效场次</dt>
              <dd class="num">{{ data.sessionCount }}</dd>
            </div>
          </dl>

          <div v-if="data.sessionCount === 0" class="cov-zero-cta">
            <p>当前职级范围尚无真实 Agent 练习记录（Mock 场次不计入覆盖）。</p>
            <RouterLink :to="practiceLink()" class="btn btn-ink btn-sm">
              开始 Agent 快速练习
              <ArrowRight :size="14" aria-hidden="true" />
            </RouterLink>
          </div>
        </article>

        <article class="plate cov-themes-card">
          <div class="cov-card-head">
            <div>
              <h2>主题进度与快捷开练</h2>
              <p class="cov-sub">点击主题查看 10 个细分考点，或直接带参数发起针对训练。</p>
            </div>
            <button
              v-if="selectedThemeId !== 'ALL'"
              type="button"
              class="btn btn-ghost btn-sm"
              @click="selectedThemeId = 'ALL'"
            >
              查看全部主题
            </button>
          </div>

          <ul class="cov-theme-list">
            <li
              v-for="(theme, idx) in data.themes"
              :key="theme.id"
              class="cov-theme-item"
              :class="{ selected: selectedThemeId === theme.id, active: activeThemeIndex === idx }"
              @mouseenter="hoveredThemeIndex = idx"
              @mouseleave="hoveredThemeIndex = null"
            >
              <button
                type="button"
                class="cov-theme-main"
                :aria-pressed="selectedThemeId === theme.id"
                @click="selectedThemeId = selectedThemeId === theme.id ? 'ALL' : theme.id"
              >
                <div class="cov-theme-row">
                  <span class="cov-theme-title">
                    <i class="cov-dot" :style="{ background: facetColors[idx % facetColors.length] }" aria-hidden="true" />
                    {{ shortThemeLabel(theme) }}
                  </span>
                  <span class="num cov-theme-ratio">{{ theme.practicedPoints }} / {{ theme.totalPoints }}</span>
                </div>
                <div class="cov-progress-track" aria-hidden="true">
                  <span
                    class="cov-progress-fill"
                    :style="{
                      width: `${theme.totalPoints ? (theme.practicedPoints / theme.totalPoints) * 100 : 0}%`,
                      background: facetColors[idx % facetColors.length],
                    }"
                  />
                </div>
                <div class="cov-theme-meta">
                  <span>已答 {{ theme.answeredPoints }} 项</span>
                  <span aria-hidden="true">·</span>
                  <span>素材 {{ theme.seedCount }} 题</span>
                  <template v-if="theme.lastAskedAt">
                    <span aria-hidden="true">·</span>
                    <span class="mono">最近 {{ displayDate(theme.lastAskedAt) }}</span>
                  </template>
                </div>
              </button>

              <div class="cov-theme-actions">
                <RouterLink :to="practiceLink(theme.id, 'NEW_FIRST')" class="btn btn-glass btn-sm cov-action-btn">
                  练未练
                </RouterLink>
                <RouterLink
                  v-if="theme.practicedPoints > 0"
                  :to="practiceLink(theme.id, 'REVIEW')"
                  class="text-link cov-review-link"
                >
                  复习
                </RouterLink>
              </div>
            </li>
          </ul>
        </article>
      </div>

      <article class="plate cov-matrix-card">
        <div class="cov-matrix-head">
          <div>
            <h2>考点明细矩阵</h2>
            <p class="cov-sub">仅展示公开考点标题与真实提问/作答状态，不提前泄露待考题干。</p>
          </div>

          <div class="cov-matrix-filters">
            <div class="tabs seg cov-seg-sm" role="group" aria-label="按考点状态筛选">
              <button
                v-for="item in statusFilters"
                :key="item.id"
                type="button"
                class="tab"
                :class="{ active: selectedStatus === item.id }"
                :aria-pressed="selectedStatus === item.id"
                @click="selectedStatus = item.id"
              >
                {{ item.label }}
              </button>
            </div>
            <span class="mono cov-count">{{ visiblePoints.length }} 项</span>
          </div>
        </div>

        <div v-if="!visiblePoints.length" class="cov-empty">
          当前筛选条件下没有匹配的考点。
          <button type="button" class="text-link" @click="selectedThemeId = 'ALL'; selectedStatus = 'ALL'">重置筛选</button>
        </div>

        <ul v-else class="cov-point-grid">
          <li v-for="row in visiblePoints" :key="row.point.id" class="cov-point-card" :data-status="row.point.status">
            <div class="cov-point-top">
              <span class="cov-point-theme">
                <i class="cov-dot" :style="{ background: row.color }" aria-hidden="true" />
                {{ row.themeLabel }}
              </span>
              <span
                class="badge cov-status-badge"
                :class="row.point.status === 'ANSWERED' ? '' : row.point.status === 'ASKED' ? 'badge-orange' : 'badge-gray'"
              >
                <CheckCircle2 v-if="row.point.status === 'ANSWERED'" :size="12" aria-hidden="true" />
                <Clock3 v-else-if="row.point.status === 'ASKED'" :size="12" aria-hidden="true" />
                <Circle v-else :size="12" aria-hidden="true" />
                {{ statusLabel(row.point.status) }}
              </span>
            </div>

            <h3 class="cov-point-title">{{ row.point.title }}</h3>

            <div class="cov-point-foot">
              <span class="cov-point-meta">
                <template v-if="row.point.seedCount > 0">
                  素材 {{ row.point.seedCount }} 题<template v-if="row.point.usedSeedCount > 0">（已用 {{ row.point.usedSeedCount }}）</template>
                </template>
                <template v-else>动态出题</template>
                <template v-if="row.point.askedCount > 0">
                  · 问过 {{ row.point.askedCount }} 场
                </template>
              </span>

              <RouterLink
                v-if="row.point.lastSessionId"
                :to="`/interviews/${encodeURIComponent(row.point.lastSessionId)}`"
                class="text-link cov-session-link"
              >
                最近场次 <ArrowUpRight :size="13" aria-hidden="true" />
              </RouterLink>
            </div>
          </li>
        </ul>
      </article>
    </template>
  </section>
</template>

<style scoped>
.coverage-board {
  display: grid;
  gap: 18px;
  min-width: 0;
}

.cov-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px 16px;
}

.cov-level-group {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px 14px;
}

.cov-seg,
.cov-seg-sm {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px;
  margin: 0;
  border-bottom: 0;
  padding: 4px;
  border-radius: 20px;
  background: rgba(38, 60, 80, 0.08);
  box-shadow: inset 0 1px 2px rgba(30, 50, 70, 0.09);
  max-width: 100%;
}

.cov-seg .tab {
  min-height: 34px;
  padding: 5px 14px;
  border: 0;
  border-radius: 99px;
  color: var(--ink-2);
  font-size: 13px;
  font-weight: 500;
}

.cov-seg-sm .tab {
  min-height: 30px;
  padding: 4px 12px;
  border: 0;
  border-radius: 99px;
  color: var(--ink-2);
  font-size: 12.5px;
  font-weight: 500;
}

.cov-seg .tab.active,
.cov-seg-sm .tab.active {
  color: var(--ink);
  font-weight: 600;
  background: linear-gradient(180deg, #fff, #f4f7f9);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.05), 0 2px 6px rgba(30, 52, 72, 0.14);
}

.cov-note {
  font-size: 12px;
  color: var(--ink-3);
}

.cov-seed-pill {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  padding: 7px 14px;
  border-radius: 99px;
  font-size: 12.5px;
  color: var(--ink-2);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.84), rgba(252, 254, 255, 0.6));
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.08);
}

.cov-seed-pill strong {
  color: var(--ink);
  font-weight: 600;
}

.cov-seed-sources {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding-left: 8px;
  border-left: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-3);
}

.cov-retry {
  margin-left: 8px;
}

.cov-top-grid {
  display: grid;
  grid-template-columns: minmax(0, 0.92fr) minmax(0, 1.18fr);
  gap: 16px;
  min-width: 0;
}

.cov-radar-card,
.cov-themes-card,
.cov-matrix-card {
  padding: 20px 22px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
  overflow: hidden;
}

.cov-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.cov-card-head h2,
.cov-matrix-head h2 {
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
  margin: 0 0 3px;
}

.cov-sub {
  margin: 0;
  font-size: 12.5px;
  color: var(--ink-3);
}

.cov-pct {
  font-size: 24px;
  font-weight: 600;
  color: var(--ink);
  line-height: 1.1;
}

.cov-polygon-wrap {
  display: grid;
  place-items: center;
  padding: 4px 0;
  width: 100%;
  min-width: 0;
}

.cov-kpis {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin: 0;
}

.cov-kpis > div {
  padding: 10px 11px;
  border-radius: 13px;
  background: rgba(255, 255, 255, 0.62);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.07);
}

.cov-kpis dt {
  font-size: 11.5px;
  color: var(--ink-3);
  margin-bottom: 3px;
}

.cov-kpis dd {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: var(--ink);
}

.cov-kpis dd small {
  font-size: 12px;
  font-weight: 400;
  color: var(--ink-3);
}

.cov-zero-cta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  padding: 12px 14px;
  border-radius: 14px;
  background: rgba(70, 163, 228, 0.09);
  box-shadow: inset 0 0 0 1px rgba(70, 163, 228, 0.22);
}

.cov-zero-cta p {
  margin: 0;
  font-size: 12.5px;
  color: var(--ink-2);
}

.cov-theme-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 10px;
}

.cov-theme-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 13px;
  border-radius: 15px;
  background: rgba(255, 255, 255, 0.62);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.07);
  transition: background 0.16s var(--ease-ui), box-shadow 0.16s var(--ease-ui);
}

.cov-theme-item.active,
.cov-theme-item:hover {
  background: rgba(255, 255, 255, 0.9);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.14), 0 6px 16px -12px rgba(30, 52, 72, 0.35);
}

.cov-theme-item.selected {
  background: #fff;
  box-shadow: inset 0 0 0 1.5px var(--ink), 0 8px 18px -12px rgba(20, 40, 60, 0.35);
}

.cov-theme-main {
  flex: 1;
  min-width: 0;
  display: grid;
  gap: 7px;
  padding: 0;
  border: 0;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.cov-theme-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.cov-theme-title {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
}

.cov-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex: none;
}

.cov-theme-ratio {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
}

.cov-progress-track {
  height: 6px;
  border-radius: 99px;
  background: rgba(30, 52, 72, 0.08);
  overflow: hidden;
}

.cov-progress-fill {
  display: block;
  height: 100%;
  border-radius: 99px;
  min-width: 0;
  transition: width 0.25s var(--ease-ui);
}

.cov-theme-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 6px;
  font-size: 12px;
  color: var(--ink-3);
}

.cov-theme-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.cov-action-btn {
  padding-inline: 11px;
  white-space: nowrap;
}

.cov-review-link {
  font-size: 12.5px;
  font-weight: 550;
  white-space: nowrap;
}

.cov-matrix-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px 16px;
}

.cov-matrix-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.cov-count {
  font-size: 12px;
  color: var(--ink-3);
}

.cov-empty {
  padding: 28px 16px;
  text-align: center;
  font-size: 13.5px;
  color: var(--ink-3);
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

.cov-point-grid {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.cov-point-card {
  padding: 13px 15px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.64);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.07);
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.cov-point-card[data-status="ANSWERED"] {
  background: rgba(255, 255, 255, 0.86);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(11, 138, 112, 0.22);
}

.cov-point-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.cov-point-theme {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--ink-3);
}

.cov-status-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.cov-point-title {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.45;
  color: var(--ink);
}

.cov-point-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: var(--ink-3);
}

.cov-session-link {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  font-size: 12px;
  font-weight: 550;
  white-space: nowrap;
}

@media (max-width: 960px) {
  .cov-top-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 720px) {
  .cov-point-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .cov-kpis {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 600px) {
  .cov-radar-card,
  .cov-themes-card,
  .cov-matrix-card {
    padding: 16px;
  }
  .cov-theme-item {
    flex-direction: column;
    align-items: stretch;
  }
  .cov-theme-actions {
    justify-content: flex-end;
  }
}
</style>
