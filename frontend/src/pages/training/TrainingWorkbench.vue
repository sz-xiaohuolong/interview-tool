<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, ArrowRight, Trash2, Search, Target, CircleCheck, BookOpen, Layers3, GitCompareArrows, Flame, X, ChevronDown } from 'lucide-vue-next'
import { training, writeTraining } from '../../api/training'
import type { Page, ReviewItem, Skill } from '../../models/training'
import { trainingNavigation } from '../../navigation'
import Notice from '../../components/common/Notice.vue'
import LoadingState from '../../components/common/LoadingState.vue'
import ReviewDetails from './Review.vue'
import PracticeAnswer from './Practice.vue'
import PrismFacetTag from '../../components/prism/PrismFacetTag.vue'
import PrismKbd from '../../components/prism/PrismKbd.vue'

interface AttemptSummary { id: string; ordinal: number; status: string; updatedAt?: string }
interface PracticeSummary { id: string; revision: number; question: string; sourceKind: string; sourceId: string; sourceSessionKind?: string; questionIndex?: number; mock: boolean; contextOrigin?: string; latestAttempt?: AttemptSummary }
type State = 'todo' | 'ongoing' | 'done'
interface Row { key: string; kind: 'review' | 'case'; id: string; revision: number; question: string; origin: string; state: State; label: string; cases: PracticeSummary[]; review?: ReviewItem }

const route = useRoute(), router = useRouter()
const reviews = ref<ReviewItem[]>([]), cases = ref<PracticeSummary[]>([]), loading = ref(true), error = ref(''), notice = ref(''), deleting = ref('')
const list = ref<HTMLElement | null>(null), filter = ref('all'), search = ref(''), visibleCount = ref(30)
const searchInput = ref<HTMLInputElement | null>(null), skills = ref<Skill[]>([])
const activeMethod = ref('trace')
const methods = [
  { id: 'trace', title: '盲区溯源', caption: '找到上次遗漏的关键点', icon: BookOpen, tip: '先回看上次薄弱点与原答，找出一个需要补齐的细节。没有明确发现时，从题目要求重新梳理。' },
  { id: 'rebuild', title: '结构重构', caption: '把思路组织成完整回答', icon: Layers3, tip: '先说结论，再展开方案与取舍，最后补充异常边界。用自己的项目细节说明原因，不背固定模板。' },
  { id: 'compare', title: 'AI 差异对比', caption: '看见两次作答的变化', icon: GitCompareArrows, tip: '提交后查看反馈与两次回答的差异，核对这次补齐了什么。首次作答先建立基线，评估完成不等于已经掌握。' },
]
const methodTip = computed(() => methods.find(m => m.id === activeMethod.value)?.tip)
const viewKey = 'training:workbench:view'
let generation = 0, rememberedScroll = 0, rememberedPageScroll = 0

try {
  const saved = JSON.parse(sessionStorage.getItem(viewKey) || 'null')
  if (saved) {
    filter.value = ['all', 'todo', 'ongoing', 'done'].includes(saved.filter) ? saved.filter : 'all'
    search.value = saved.search || ''
    rememberedScroll = saved.scroll || 0
    rememberedPageScroll = saved.pageScroll || 0
  }
} catch {
  /* 无本页缓存时读取服务端记录。 */
}

if (route.query.status === 'RESOLVED') filter.value = 'done'

function related(c: PracticeSummary, r: ReviewItem) {
  return c.sourceKind === 'SESSION' && (c.sourceSessionKind || 'SESSION') === 'SESSION' && c.sourceId === r.sourceSessionId && c.questionIndex === r.questionIndex && c.mock === r.mock
}

function stateOf(group: PracticeSummary[]): State {
  if (group.some(c => c.latestAttempt && c.latestAttempt.ordinal > 0 && c.latestAttempt.status !== 'READY')) return 'ongoing'
  return group.some(c => c.latestAttempt?.status === 'READY') ? 'done' : 'todo'
}

const stateLabels: Record<State, string> = { todo: '待练习', ongoing: '练习中', done: '已完成' }

const rows = computed<Row[]>(() => {
  const attached = new Set<string>()
  const result: Row[] = reviews.value.map(r => {
    const group = cases.value.filter(c => related(c, r))
    group.forEach(c => attached.add(c.id))
    const progress = stateOf(group)
    const state = progress !== 'todo' ? progress : r.status === 'RESOLVED' ? 'done' : 'todo'
    return {
      key: `review:${r.id}`,
      kind: 'review',
      id: r.id,
      revision: r.revision,
      question: r.question,
      origin: '面试复习',
      state,
      label: stateLabels[state],
      cases: group,
      review: r,
    }
  })
  for (const c of cases.value) if (!attached.has(c.id)) {
    const origin = c.contextOrigin === 'REVIEW_GAP' ? '复盘补练' : c.contextOrigin === 'PROJECT_GAP' ? '项目补练' : c.sourceKind === 'STORY' ? '项目故事' : '原题重练'
    const state = stateOf([c])
    result.push({
      key: `case:${c.id}`,
      kind: 'case',
      id: c.id,
      revision: c.revision,
      question: c.question || '题目尚在准备',
      origin,
      state,
      label: stateLabels[state],
      cases: [c],
    })
  }
  return result
})

const practiceId = computed(() => route.path.toLowerCase().startsWith('/practice/') ? String(route.params.id || '') : '')
const reviewId = computed(() => route.path.toLowerCase().startsWith('/review') ? String(route.params.id || route.query.id || '') : '')
const hasSelection = computed(() => !!practiceId.value || !!reviewId.value)
const selected = computed(() => rows.value.find(r => practiceId.value ? r.cases.some(c => c.id === practiceId.value) : r.kind === 'review' && r.id === reviewId.value))
const filtered = computed(() => rows.value.filter(r => (filter.value === 'all' || r.state === filter.value) && `${r.question} ${r.origin}`.toLowerCase().includes(search.value.trim().toLowerCase())))
const visible = computed(() => filtered.value.slice(0, visibleCount.value))

// 统计看板与智能推荐数据
const stats = computed(() => {
  const all = rows.value
  const todo = all.filter(r => r.state === 'todo').length
  const ongoing = all.filter(r => r.state === 'ongoing').length
  const done = all.filter(r => r.state === 'done').length
  return { total: all.length, todo, ongoing, done }
})

const recommendedRow = computed(() => {
  return rows.value.find(r => r.state === 'ongoing') || rows.value.find(r => r.state === 'todo') || rows.value[0] || null
})
const stateFilters = computed(() => [
  { value: 'all', label: '全部', count: stats.value.total },
  { value: 'todo', label: '待攻坚', count: stats.value.todo },
  { value: 'ongoing', label: '练习中', count: stats.value.ongoing },
  { value: 'done', label: '已攻克', count: stats.value.done },
])
const recommendedDomain = computed(() => {
  const ids = recommendedRow.value?.review?.skillIds || []
  return skills.value.filter(s => ids.includes(s.id)).map(s => s.name).join(' / ') || '领域待标注'
})
function rowFacetIndex(row: Row) {
  if (row.origin === '项目故事') return 2
  if (row.origin === '复盘补练') return 4
  if (row.origin === '项目补练') return 1
  if (row.origin === '面试复习') return 0
  return 3
}
function finding(row: Row) {
  return row.review?.findings.find(f => !f.disputed)?.text || ''
}
async function startRecommended() {
  const row = recommendedRow.value
  if (!row) return
  const ongoing = row.cases.find(c => stateOf([c]) === 'ongoing')
  if (ongoing) await openCase(ongoing)
  else await open(row)
}
async function focusSearch(event: KeyboardEvent) {
  if (!(event.metaKey || event.ctrlKey) || event.key.toLowerCase() !== 'k' || event.altKey || event.isComposing) return
  event.preventDefault()
  if (hasSelection.value && window.matchMedia?.('(max-width: 760px)').matches) await back()
  searchInput.value?.focus()
}
async function loadSkills() {
  try { skills.value = (await training<{ items?: Skill[] }>('/skills')).items || [] }
  catch { /* 领域标签不可用时明确显示待标注，不影响题目与作答。 */ }
}

function rememberView() {
  rememberedScroll = list.value?.scrollTop || 0
  if (route.meta.trainingWorkspace && !hasSelection.value) rememberedPageScroll = window.scrollY
  try {
    sessionStorage.setItem(viewKey, JSON.stringify({
      filter: filter.value,
      search: search.value,
      scroll: rememberedScroll,
      pageScroll: rememberedPageScroll,
    }))
  } catch {
    /* 服务端记录不依赖浏览器缓存。 */
  }
}

async function all<T>(path: string) {
  const result: T[] = []
  let cursor = ''
  do {
    const page = await training<Page<T>>(`${path}?limit=100&cursor=${encodeURIComponent(cursor)}`)
    result.push(...page.items)
    cursor = page.nextCursor || ''
  } while (cursor)
  return result
}

async function load() {
  const current = ++generation
  loading.value = true
  error.value = ''
  try {
    const [r, c] = await Promise.all([all<ReviewItem>('/review-items'), all<PracticeSummary>('/practice-cases')])
    if (current !== generation) return
    reviews.value = r
    cases.value = c
    await nextTick()
    if (list.value) list.value.scrollTop = rememberedScroll
    if (!hasSelection.value && rememberedPageScroll) window.scrollTo({ top: rememberedPageScroll })
  } catch (e) {
    if (current === generation) error.value = e instanceof Error ? e.message : '读取失败，请重新加载。'
  } finally {
    if (current === generation) loading.value = false
  }
}

async function open(row: Row) {
  rememberView()
  notice.value = ''
  if (row.kind === 'review') await router.push(`/review/${encodeURIComponent(row.id)}`)
  else await openCase(row.cases[0]!)
}

async function openCase(current: PracticeSummary) {
  rememberView()
  notice.value = ''
  await router.push({
    path: `/practice/${encodeURIComponent(current.id)}`,
    query: current.latestAttempt && current.latestAttempt.ordinal > 0 ? { attemptId: current.latestAttempt.id } : {},
  })
}

async function back() {
  rememberView()
  await router.push('/review')
  await nextTick()
  if (list.value) list.value.scrollTop = rememberedScroll
}

async function remove(row: Row) {
  if (deleting.value || loading.value) return
  if (!window.confirm(`确认删除“${row.question}”？将移除这条重练记录及关联练习入口，原面试报告和原始问答仍保留。`)) return
  deleting.value = row.key
  error.value = ''
  notice.value = ''
  try {
    await writeTraining(`/${row.kind === 'review' ? 'review-items' : 'practice-cases'}/${encodeURIComponent(row.id)}`, { expectedVersion: row.revision }, 'DELETE')
    if (selected.value?.key === row.key) await router.replace('/review')
    for (const c of row.cases) {
      try {
        if (c.latestAttempt) sessionStorage.removeItem(`v2:answer:${c.latestAttempt.id}`)
        sessionStorage.removeItem(`v2:practice-submission:${c.id}`)
      } catch {
        /* 已删除入口以服务端为准。 */
      }
    }
    await load()
    notice.value = '重练记录已删除，原面试报告与问答保留。'
  } catch (e) {
    error.value = e instanceof Error ? e.message : '删除失败，请重试。'
  } finally {
    deleting.value = ''
  }
}

watch([filter, search], () => {
  visibleCount.value = 30
  rememberView()
})

onMounted(() => {
  void load()
  void loadSkills()
  window.addEventListener('keydown', focusSearch)
})
onBeforeUnmount(() => {
  window.removeEventListener('keydown', focusSearch)
  generation++
  rememberView()
})
</script>

<template>
  <div class="page workbench-page">
    <header class="workbench-header-bar">
      <div class="header-main">
        <Target :size="19" aria-hidden="true" />
        <nav class="workbench-tabs" aria-label="持续训练">
          <RouterLink v-for="item in trainingNavigation" :key="item.to" :to="item.to" :class="{ active: item.to === '/review' }" :aria-current="item.to === '/review' ? 'page' : undefined">
            <h1 v-if="item.to === '/review'">{{ item.title }}</h1>
            <span v-else>{{ item.title }}</span>
          </RouterLink>
        </nav>
      </div>
      <div class="header-quick-stats" aria-label="练习进度">
        <span class="stat-pill">待攻坚 <b>{{ stats.todo }}</b></span>
        <span class="stat-pill stat-ongoing"><i :class="{ breathing: stats.ongoing > 0 }" aria-hidden="true" />进行中 <b>{{ stats.ongoing }}</b></span>
        <span class="stat-pill stat-done"><CircleCheck :size="12" aria-hidden="true" />已攻克 <b>{{ stats.done }}</b></span>
      </div>
    </header>

    <Notice :message="error" kind="error" />
    <Notice :message="notice" />
    <button v-if="error" class="btn btn-secondary" :disabled="loading" data-workbench-reload @click="load">重新读取记录</button>

    <div class="workbench-layout" :class="{ 'has-selection': hasSelection }">
      <aside class="workbench-index" data-workbench-list aria-label="重练题目列表">
        <div class="workbench-filters">
          <div class="heading-row">
            <h2>我的题目 <span>{{ rows.length }}</span></h2>
            <span v-if="filtered.length !== rows.length" class="filter-result" aria-live="polite">找到 {{ filtered.length }} 道</span>
          </div>
          <div class="workbench-search">
            <Search :size="16" aria-hidden="true" />
            <input id="workbench-search" ref="searchInput" v-model="search" aria-label="搜索题目或来源" aria-keyshortcuts="Meta+K Control+K" type="search" placeholder="搜索题目或来源…" />
            <button v-if="search" type="button" class="clear-search" aria-label="清空搜索" data-workbench-clear-search @click="search = ''; searchInput?.focus()"><X :size="14" aria-hidden="true" /></button>
            <PrismKbd v-else aria-hidden="true">⌘K</PrismKbd>
          </div>
          <!-- 保留原生 change 和选项契约，交互入口由分段按钮提供。 -->
          <select id="workbench-filter" v-model="filter" class="compat-filter" tabindex="-1" aria-hidden="true">
            <option value="all">全部题目（{{ rows.length }}）</option>
            <option value="todo">待练习（{{ stats.todo }}）</option>
            <option value="ongoing">练习中（{{ stats.ongoing }}）</option>
            <option value="done">已完成（{{ stats.done }}）</option>
          </select>
          <div class="segmented-filter" role="group" aria-label="练习状态">
            <button v-for="item in stateFilters" :key="item.value" type="button" :data-workbench-state="item.value" :aria-pressed="filter === item.value" @click="filter = item.value">
              <span>{{ item.label }}</span> <span class="filter-count">{{ item.count }}</span>
            </button>
          </div>
        </div>
        <LoadingState v-if="loading && !rows.length" label="正在读取重练记录…" />
        <div ref="list" class="workbench-rows" @scroll.passive="rememberView">
          <article v-for="row in visible" :key="row.key" :data-workbench-row="row.key" class="workbench-row" :class="{ selected: selected?.key === row.key }">
            <button class="workbench-open" :data-workbench-open="row.key" :aria-current="selected?.key === row.key ? 'true' : undefined" @click="open(row)">
              <span class="workbench-row-meta">
                <PrismFacetTag :index="rowFacetIndex(row)" class="origin-tag">{{ row.origin }}</PrismFacetTag>
                <span class="status-tag" :class="`status-${row.state}`"><i aria-hidden="true" />{{ row.label }}</span>
                <span v-if="row.review?.mock || row.cases[0]?.mock" class="mock-tag">Mock</span>
              </span>
              <span class="workbench-question">{{ row.question }}</span>
              <span class="workbench-summary">{{ finding(row) || '暂无薄弱点记录，先梳理思路与边界。' }}</span>
            </button>
            <button class="workbench-delete row-delete" :data-workbench-delete="row.key" :aria-label="`删除重练记录：${row.question}`" :disabled="!!deleting || loading" title="删除重练记录（原面试记录不受影响）" @click="remove(row)"><Trash2 :size="14" aria-hidden="true" /></button>
            <details v-if="row.kind === 'review' && row.cases.length" class="workbench-history">
              <summary>同题作答记录（{{ row.cases.length }}）</summary>
              <button v-for="c in row.cases" :key="c.id" class="workbench-case text-link" :data-workbench-case="c.id" :aria-current="practiceId === c.id ? 'true' : undefined" @click="openCase(c)">
                <span>{{ c.question }}</span><span class="case-state-badge">{{ stateLabels[stateOf([c])] }}</span>
              </button>
            </details>
          </article>
          <div v-if="!loading && !visible.length" class="workbench-empty">
            <Search :size="22" aria-hidden="true" />
            <p>{{ rows.length ? '没有符合筛选条件的题目，请尝试重置搜索或状态。' : '还没有重练题目。完成面试后，可从报告中整理待练发现，或直接选择一道原题重新作答。' }}</p>
            <button v-if="rows.length" class="text-link" @click="search = ''; filter = 'all'">重置筛选</button>
          </div>
          <button v-if="visibleCount < filtered.length" class="btn btn-secondary workbench-more" @click="visibleCount += 30">加载更多题目</button>
        </div>
        <div class="index-footer"><BookOpen :size="13" aria-hidden="true" /><span>保留每次作答，回看每一步变化</span></div>
      </aside>

      <section class="workbench-content" data-workbench-content aria-label="选中题目与作答">
        <div v-if="hasSelection" class="workbench-selection-bar">
          <button class="workbench-back" @click="back"><ArrowLeft :size="15" aria-hidden="true" /><span>返回题目列表</span></button>
          <span class="selection-origin-tag">{{ selected?.origin || '历史练习记录' }}</span>
          <button v-if="selected" class="workbench-delete delete-selected-btn" data-workbench-delete-selected :disabled="!!deleting || loading" @click="remove(selected)"><Trash2 :size="14" aria-hidden="true" /><span>删除此项重练</span></button>
        </div>
        <PracticeAnswer v-if="practiceId" :key="`case:${practiceId}`" embedded :case-id="practiceId" @changed="load" />
        <ReviewDetails v-else-if="reviewId" :key="`review:${reviewId}`" embedded :review-id="reviewId" />
        <div v-else class="workbench-welcome">
          <header class="welcome-header">
            <span class="hub-caption"><Target :size="15" aria-hidden="true" />错题攻坚控制台</span>
            <h2>{{ rows.length ? '选一道题，继续练习' : loading ? '正在整理你的练习' : '从一次面试开始' }}</h2>
            <p>{{ rows.length ? '把上次没讲清楚的地方，这次讲透。' : '完成面试后，从报告选一道原题，开始有针对性的重练。' }}</p>
          </header>
          <article v-if="recommendedRow" class="recommendation plate" data-workbench-recommendation>
            <div class="recommendation-topline">
              <span class="recommendation-label"><Flame :size="16" aria-hidden="true" />{{ recommendedRow.state === 'done' ? '巩固已完成的练习' : '推荐攻坚' }}</span>
              <span class="recommendation-reason">{{ recommendedRow.state === 'ongoing' ? '优先继续未完成的作答' : recommendedRow.state === 'todo' ? '从一道待练题开始' : '回看已保存的回答与评估' }}</span>
            </div>
            <div class="recommendation-context">
              <PrismFacetTag :index="rowFacetIndex(recommendedRow)" class="context-chip">{{ recommendedRow.origin }}</PrismFacetTag>
              <span class="context-chip">{{ recommendedDomain }}</span>
              <span v-if="recommendedRow.review?.mock || recommendedRow.cases[0]?.mock" class="context-chip context-mock">Mock 演练</span>
            </div>
            <h3>{{ recommendedRow.question }}</h3>
            <div class="recommendation-gap">
              <span>{{ finding(recommendedRow) ? '上次失分盲区' : '本次练习重点' }}</span>
              <p>{{ finding(recommendedRow) || '暂无明确的薄弱点记录。重新组织思路，讲清方案、取舍与异常边界。' }}</p>
            </div>
            <div class="recommendation-footer">
              <span><CircleCheck :size="14" aria-hidden="true" />{{ recommendedRow.state === 'ongoing' ? '接着写，上次草稿会保留' : '原题与历史回答可随时回看' }}</span>
              <button type="button" class="btn btn-primary start-recommended" data-workbench-start :disabled="loading || !!deleting" @click="startRecommended"><span>{{ recommendedRow.state === 'done' ? '回看本次结果' : '立即攻克此题' }}</span><ArrowRight :size="17" aria-hidden="true" /></button>
            </div>
          </article>
          <div v-if="!rows.length && !loading" class="empty-action-area"><RouterLink to="/configure/quick" class="btn btn-primary">开始快速练习 <ArrowRight :size="16" aria-hidden="true" /></RouterLink></div>
          <section class="methodology" aria-label="科学重练三步法">
            <div class="method-heading"><h3>让每次重练都有收获</h3><span>溯源 → 重构 → 对比</span></div>
            <div class="method-grid">
              <button v-for="method in methods" :key="method.id" type="button" class="method-card" :data-workbench-method="method.id" :aria-expanded="activeMethod === method.id" aria-controls="workbench-method-tip" @click="activeMethod = activeMethod === method.id ? '' : method.id">
                <span class="method-icon"><component :is="method.icon" :size="19" aria-hidden="true" /><ChevronDown :size="13" aria-hidden="true" /></span>
                <strong>{{ method.title }}</strong><span>{{ method.caption }}</span>
              </button>
            </div>
            <p v-if="methodTip" id="workbench-method-tip" class="method-tip" aria-live="polite">{{ methodTip }}</p>
          </section>
          <p class="workbench-scope"><CircleCheck :size="14" aria-hidden="true" /><span>“已攻克”沿用已完成状态：已完成表示本次作答和评估已保存，不代表已经掌握。</span></p>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.workbench-page {
  max-width: 1400px;
  margin: 0 auto;
  padding: 0 36px 28px;
  color: var(--ink);
  background: transparent;
}
.workbench-header-bar,
.header-main,
.header-quick-stats,
.stat-pill,
.workbench-tabs {
  display: flex;
  align-items: center;
}
.workbench-header-bar {
  min-height: 68px;
  padding: 16px 0 18px;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.header-main {
  gap: 12px;
  color: var(--ink-3);
  min-width: 0;
  max-width: 100%;
}
.workbench-tabs {
  gap: 4px;
  padding: 4px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.08);
  box-shadow: inset 0 1px 2px rgba(30, 50, 70, 0.09);
  overflow-x: auto;
  scrollbar-width: none;
  max-width: 100%;
}
.workbench-tabs::-webkit-scrollbar {
  display: none;
}
.workbench-tabs a {
  min-height: 34px;
  padding: 0 15px;
  border-radius: 99px;
  display: inline-flex;
  align-items: center;
  flex: 0 0 auto;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ink-2);
  white-space: nowrap;
  transition: color 0.16s var(--ease-ui), background 0.18s var(--ease-ui), box-shadow 0.18s var(--ease-ui);
}
.workbench-tabs a:hover {
  color: var(--ink);
  background: rgba(255, 255, 255, 0.45);
}
.workbench-tabs a.active {
  color: var(--ink);
  font-weight: 600;
  background: linear-gradient(180deg, #fff, #f4f7f9);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.06), 0 2px 6px rgba(30, 52, 72, 0.14);
}
.workbench-tabs h1 {
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.4;
  letter-spacing: 0;
}
.header-quick-stats {
  gap: 8px;
  flex-wrap: wrap;
}
.stat-pill {
  gap: 6px;
  border-radius: 99px;
  padding: 5px 12px;
  font-size: 12.5px;
  line-height: 1.4;
  color: var(--ink-2);
  background: rgba(255, 255, 255, 0.68);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.07);
  backdrop-filter: blur(12px);
  white-space: nowrap;
}
.stat-pill b {
  font-family: var(--mono);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: var(--ink);
}
.stat-ongoing {
  background: rgba(70, 163, 228, 0.14);
  color: var(--accent-ink);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.65), 0 0 0 1px rgba(70, 163, 228, 0.24);
}
.stat-ongoing b {
  color: var(--accent-ink);
}
.stat-done {
  background: var(--success-soft);
  color: var(--success);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.65), 0 0 0 1px rgba(11, 138, 112, 0.22);
}
.stat-done b {
  color: var(--success);
}
.stat-ongoing i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}
.breathing {
  animation: status-breathe 2.8s ease-in-out infinite;
}
@keyframes status-breathe {
  50% { opacity: 0.35; }
}

.workbench-layout {
  display: grid;
  grid-template-columns: 348px minmax(0, 1fr);
  gap: 38px;
  min-height: 600px;
  height: calc(100dvh - 154px);
  align-items: start;
}
.workbench-index {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  height: 100%;
  background: transparent;
}
.workbench-filters {
  padding: 6px 0 16px;
}
.heading-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.heading-row h2 {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
}
.heading-row h2 span {
  color: var(--ink-3);
  font: 12.5px var(--mono);
  padding: 1px 7px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.08);
}
.filter-result {
  font-size: 12.5px;
  color: var(--ink-3);
}
.workbench-search {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 40px;
  padding: 0 12px;
  border-radius: 14px;
  color: var(--ink-3);
  background: rgba(255, 255, 255, 0.72);
  box-shadow: inset 0 1px 2px rgba(30, 50, 70, 0.06), 0 0 0 1px rgba(30, 52, 72, 0.09);
  backdrop-filter: blur(14px);
  transition: box-shadow 0.16s var(--ease-ui), background 0.16s var(--ease-ui);
}
.workbench-search:focus-within {
  background: rgba(255, 255, 255, 0.96);
  box-shadow: 0 0 0 3px rgba(70, 163, 228, 0.2), 0 0 0 1px var(--f3);
}
.workbench-search input {
  flex: 1;
  width: 0;
  padding: 8px 0;
  border: 0;
  background: transparent;
  font-size: 13.5px;
  color: var(--ink);
  outline: none;
  box-shadow: none;
}
.workbench-search input::-webkit-search-cancel-button {
  display: none;
}
.clear-search {
  display: grid;
  place-items: center;
  border: 0;
  padding: 4px;
  color: var(--ink-3);
  background: transparent;
  border-radius: 8px;
}
.clear-search:hover {
  color: var(--ink);
  background: rgba(38, 60, 80, 0.08);
}
.compat-filter {
  display: none;
}
.segmented-filter {
  display: flex;
  gap: 2px;
  padding: 3px;
  margin-top: 12px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.08);
  box-shadow: inset 0 1px 2px rgba(30, 50, 70, 0.09);
}
.segmented-filter button {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  min-width: 0;
  padding: 6px 4px;
  border: 0;
  border-radius: 99px;
  background: transparent;
  color: var(--ink-2);
  font-size: 12px;
  font-weight: 500;
  white-space: nowrap;
  transition: color 0.15s ease, background 0.16s ease, box-shadow 0.16s ease;
}
.segmented-filter button[aria-pressed="true"] {
  color: var(--ink);
  background: linear-gradient(180deg, #fff, #f4f7f9);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.06), 0 2px 5px rgba(30, 52, 72, 0.14);
  font-weight: 600;
}
.filter-count {
  font: 11px var(--mono);
  color: var(--ink-3);
}
.segmented-filter button[aria-pressed="true"] .filter-count {
  color: var(--ink-2);
}

.workbench-rows {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  margin: 0 -12px;
  padding: 4px 12px 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  scrollbar-width: thin;
  scrollbar-color: rgba(93, 105, 117, 0.25) transparent;
}
.workbench-row {
  position: relative;
  border-radius: 16px;
  background: transparent;
  transition: background 0.16s var(--ease-ui), box-shadow 0.18s var(--ease-ui), opacity 0.2s;
}
.workbench-row:hover {
  background: rgba(255, 255, 255, 0.48);
}
.workbench-row.selected {
  background: rgba(255, 255, 255, 0.88);
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.06),
    0 12px 24px -14px rgba(30, 52, 72, 0.36);
}
.workbench-open {
  display: flex;
  flex-direction: column;
  gap: 7px;
  width: 100%;
  min-width: 0;
  padding: 14px 38px 14px 14px;
  text-align: left;
  border: 0;
  border-radius: 16px;
  background: transparent;
  color: inherit;
}
.workbench-open:focus-visible {
  outline-offset: -2px;
}
.workbench-row-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 12px;
}
.origin-tag {
  font-size: 12px;
  color: var(--ink-2);
  gap: 5px;
}
.origin-tag :deep(i) {
  width: 8px;
  height: 8px;
}
.status-tag {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--ink-3);
  font-size: 11.5px;
  font-weight: 500;
  line-height: 1.35;
  padding: 2px 7px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.07);
}
.status-tag i {
  width: 5px;
  height: 5px;
  border: 1.2px solid currentColor;
  border-radius: 50%;
}
.status-ongoing {
  color: var(--accent-ink);
  background: var(--accent-soft);
}
.status-ongoing i {
  background: currentColor;
  border-color: transparent;
}
.status-done {
  color: var(--success);
  background: var(--success-soft);
}
.status-done i {
  background: currentColor;
  border-color: transparent;
}
.mock-tag {
  color: var(--warning);
  background: var(--warning-soft);
  padding: 1px 6px;
  border-radius: 99px;
  font-size: 11px;
  font-weight: 500;
}
.workbench-question {
  width: 100%;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  font-size: 14.5px;
  font-weight: 550;
  line-height: 1.5;
  color: var(--ink);
}
.workbench-summary {
  width: 100%;
  padding-left: 9px;
  border-left: 2px solid rgba(30, 52, 72, 0.14);
  color: var(--ink-3);
  font-size: 12.5px;
  line-height: 1.55;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.workbench-delete {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: var(--ink-3);
  min-height: 32px;
  padding: 6px 8px;
  font-size: 12.5px;
  transition: opacity 0.15s ease, color 0.15s ease, background 0.15s ease;
}
.workbench-delete:hover {
  color: var(--danger);
  background: var(--danger-soft);
}
.row-delete {
  position: absolute;
  top: 10px;
  right: 8px;
  opacity: 0;
}
.workbench-row:hover .row-delete,
.workbench-row:focus-within .row-delete,
.workbench-row.selected .row-delete {
  opacity: 1;
}
.workbench-history {
  padding: 0 14px 12px;
  color: var(--ink-3);
  font-size: 12px;
}
.workbench-history summary {
  cursor: pointer;
  padding: 2px 0;
}
.workbench-case {
  display: flex;
  align-items: start;
  justify-content: space-between;
  width: 100%;
  gap: 12px;
  padding: 7px 0;
  border: 0;
  background: transparent;
  font-size: 12.5px;
  text-align: left;
}
.workbench-case span:first-child {
  overflow-wrap: anywhere;
}
.case-state-badge {
  flex-shrink: 0;
  font-size: 11.5px;
  color: var(--ink-3);
}
.workbench-empty {
  display: grid;
  justify-items: start;
  gap: 12px;
  margin: 24px 4px;
  padding: 20px;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.52);
  border: 1px solid rgba(30, 52, 72, 0.06);
  color: var(--ink-2);
  font-size: 13.5px;
}
.workbench-more {
  margin: 10px 4px;
  align-self: stretch;
}
.index-footer {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 12px 4px 0;
  color: var(--ink-3);
  font-size: 12px;
}

.workbench-content {
  min-width: 0;
  min-height: 0;
  height: 100%;
  overflow-y: auto;
  padding: 4px 4px 28px;
  scrollbar-width: thin;
}
.workbench-welcome {
  max-width: 900px;
  margin: 0 auto;
  padding: 8px 4px 24px;
}
.welcome-header {
  margin-bottom: 24px;
}
.hub-caption {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--ink-3);
  font-size: 12.5px;
  font-weight: 550;
  margin-bottom: 10px;
}
.welcome-header h2 {
  font-size: clamp(24px, 2.5vw, 32px);
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: -0.02em;
  color: var(--ink);
}
.welcome-header p {
  color: var(--ink-2);
  font-size: 15px;
  margin-top: 8px;
  max-width: 56ch;
}

.recommendation {
  position: relative;
  overflow: hidden;
  border-radius: 26px;
  padding: 28px 32px 24px;
}
.recommendation::before {
  content: '';
  position: absolute;
  inset: 0 0 auto;
  height: 3px;
  background: linear-gradient(90deg, var(--f0), var(--f1), var(--f2), var(--f3), var(--f4));
}
.recommendation-topline {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 18px;
}
.recommendation-label {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
}
.recommendation-label svg {
  color: var(--f0);
}
.recommendation-reason {
  font-size: 12.5px;
  color: var(--ink-3);
}
.recommendation-context {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
  font-size: 12.5px;
  color: var(--ink-2);
}
.context-chip {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.06);
  box-shadow: inset 0 0 0 1px rgba(30, 52, 72, 0.06);
  font-size: 12.5px;
}
.context-mock {
  color: var(--warning);
  background: var(--warning-soft);
}
.recommendation h3 {
  max-width: 72ch;
  font-size: clamp(20px, 1.9vw, 25px);
  font-weight: 600;
  line-height: 1.48;
  letter-spacing: -0.01em;
  overflow-wrap: anywhere;
  text-wrap: pretty;
  color: var(--ink);
}
.recommendation-gap {
  margin-top: 20px;
  padding: 16px 18px;
  border-radius: 18px;
  background: linear-gradient(180deg, rgba(237, 242, 245, 0.9), rgba(244, 247, 249, 0.8));
  box-shadow: inset 0 1px 3px rgba(30, 50, 70, 0.08);
}
.recommendation-gap > span {
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-3);
}
.recommendation-gap p {
  margin-top: 6px;
  font-size: 14.5px;
  line-height: 1.78;
  color: var(--ink);
  max-width: 72ch;
  overflow-wrap: anywhere;
}
.recommendation-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 16px;
  margin-top: 24px;
}
.recommendation-footer > span {
  display: flex;
  gap: 6px;
  align-items: center;
  color: var(--ink-3);
  font-size: 12.5px;
}
.start-recommended {
  min-height: 44px;
  border-radius: 14px;
  padding: 0 20px;
  font-size: 14px;
  gap: 10px;
}

.methodology {
  margin-top: 28px;
}
.method-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}
.method-heading h3 {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--ink);
}
.method-heading > span {
  color: var(--ink-3);
  font-size: 12.5px;
}
.method-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}
.method-card {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 6px;
  padding: 18px 18px 16px;
  border: 1px solid rgba(30, 52, 72, 0.06);
  border-radius: 18px;
  text-align: left;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.72), rgba(252, 254, 255, 0.5));
  color: var(--ink-2);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.85), 0 8px 20px -16px rgba(30, 52, 72, 0.22);
  transition: transform 0.15s var(--ease-ui), background 0.16s var(--ease-ui), box-shadow 0.18s var(--ease-ui), border-color 0.16s var(--ease-ui);
}
.method-card:hover {
  background: rgba(255, 255, 255, 0.86);
  transform: translateY(-1px);
}
.method-card[aria-expanded="true"] {
  background: rgba(255, 255, 255, 0.94);
  border-color: rgba(70, 163, 228, 0.38);
  box-shadow: inset 0 1px 0 #fff, 0 12px 24px -16px rgba(30, 52, 72, 0.3);
}
.method-icon {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
  color: var(--ink-2);
}
.method-icon svg:last-child {
  transition: transform 0.15s ease;
  color: var(--ink-3);
}
.method-card[aria-expanded="true"] .method-icon svg:last-child {
  transform: rotate(180deg);
}
.method-card strong {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
}
.method-card > span:last-child {
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--ink-3);
}
.method-tip {
  margin-top: 12px;
  padding: 13px 16px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.56);
  font-size: 13.5px;
  line-height: 1.75;
  color: var(--ink-2);
  max-width: 72ch;
}
.workbench-scope {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  border-top: 1px solid var(--line);
  padding-top: 16px;
  margin-top: 24px;
  color: var(--ink-3);
  font-size: 12.5px;
  line-height: 1.75;
}
.workbench-scope svg {
  flex-shrink: 0;
  margin-top: 4px;
}
.empty-action-area {
  margin: 22px 0;
}

.workbench-selection-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  min-height: 44px;
  padding: 0 2px 14px;
}
.workbench-back {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 0;
  border-radius: 99px;
  padding: 6px 14px;
  background: rgba(255, 255, 255, 0.72);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.08);
  font-size: 13px;
  font-weight: 500;
  color: var(--ink);
  transition: background 0.15s ease;
}
.workbench-back:hover {
  background: #fff;
}
.selection-origin-tag {
  color: var(--ink-3);
  font-size: 12.5px;
}
.delete-selected-btn {
  margin-left: auto;
}

.workbench-content :deep(.page) {
  max-width: 960px;
  margin: 0 auto;
  padding: 0;
}
.workbench-content :deep(.panel) {
  border-radius: 24px;
  padding: 26px 30px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.92), rgba(250, 252, 254, 0.78));
  box-shadow:
    inset 0 1px 0 #fff,
    inset 0 0 0 1px rgba(255, 255, 255, 0.6),
    0 0 0 1px rgba(30, 52, 72, 0.06),
    0 20px 44px -22px rgba(30, 52, 72, 0.24);
  backdrop-filter: blur(22px) saturate(1.25);
}
.workbench-content :deep(.practice-question h2) {
  font-size: clamp(20px, 1.8vw, 24px);
  max-width: 72ch;
}
.workbench-content :deep(.practice-canvas) {
  margin-top: 18px;
}
.workbench-content :deep(.practice-canvas textarea) {
  min-height: 290px;
  max-width: 100%;
}
.workbench-content :deep(.practice-answer-footer) {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--line);
}
.workbench-content :deep(.practice-result) {
  margin-top: 18px;
}

@media (hover: none) {
  .row-delete {
    opacity: 1;
    min-width: 36px;
    min-height: 36px;
  }
}
@media (max-width: 1180px) {
  .workbench-page {
    padding: 0 24px 28px;
  }
  .workbench-layout {
    grid-template-columns: 316px minmax(0, 1fr);
    gap: 26px;
  }
  .recommendation {
    padding: 24px 24px 22px;
  }
  .recommendation-footer > span {
    width: 100%;
  }
  .method-heading > span {
    display: none;
  }
}
@media (max-width: 900px) and (min-width: 761px) {
  .workbench-page {
    padding: 0 18px 28px;
  }
  .workbench-layout {
    grid-template-columns: 280px minmax(0, 1fr);
    gap: 20px;
  }
  .method-grid {
    grid-template-columns: 1fr;
  }
  .method-card {
    display: grid;
    grid-template-columns: 24px 1fr;
    gap: 4px 12px;
  }
  .method-icon {
    grid-row: span 2;
    margin: 0;
  }
  .method-icon svg:last-child {
    display: none;
  }
  .workbench-tabs a {
    padding: 0 12px;
    font-size: 13px;
  }
}
@media (max-width: 760px) {
  .workbench-page {
    padding: 0 14px 104px;
  }
  .workbench-header-bar {
    gap: 10px;
    padding: 14px 0 12px;
  }
  .header-main {
    width: 100%;
  }
  .header-main > svg {
    display: none;
  }
  .workbench-tabs {
    width: 100%;
  }
  .workbench-tabs a {
    min-height: 40px;
    padding: 0 13px;
    font-size: 13px;
  }
  .header-quick-stats {
    width: 100%;
  }
  .workbench-layout {
    display: flex;
    flex-direction: column;
    gap: 20px;
    height: auto;
    min-height: 0;
  }
  .workbench-index {
    width: 100%;
    height: auto;
  }
  .workbench-rows {
    overflow: visible;
    margin: 0 -6px;
    padding: 4px 6px 12px;
  }
  .workbench-content {
    width: 100%;
    height: auto;
    overflow: visible;
    order: -1;
    padding: 0;
  }
  .workbench-welcome {
    padding: 6px 0 10px;
  }
  .welcome-header {
    margin-bottom: 18px;
  }
  .welcome-header h2 {
    font-size: 24px;
  }
  .recommendation {
    padding: 22px 18px 20px;
    border-radius: 22px;
  }
  .recommendation-footer {
    margin-top: 20px;
    gap: 14px;
  }
  .start-recommended {
    width: 100%;
    justify-content: space-between;
  }
  .method-grid {
    gap: 8px;
    grid-template-columns: 1fr;
  }
  .method-card {
    padding: 14px 16px;
  }
  .method-icon {
    margin-bottom: 6px;
  }
  .method-heading > span {
    display: none;
  }
  .workbench-scope {
    margin-top: 18px;
  }
  .has-selection .workbench-index {
    display: none;
  }
  .workbench-selection-bar {
    padding: 0 0 12px;
    gap: 8px;
  }
  .selection-origin-tag {
    display: none;
  }
  .workbench-back,
  .workbench-delete {
    min-height: 44px;
  }
  .row-delete {
    opacity: 1;
  }
  .workbench-search {
    min-height: 44px;
  }
  .workbench-search input {
    font-size: 16px;
  }
  .segmented-filter button {
    min-height: 40px;
  }
  .workbench-content :deep(.panel) {
    padding: 20px 18px;
    border-radius: 20px;
  }
  .workbench-content :deep(.practice-question h2) {
    font-size: 19px;
  }
  .workbench-content :deep(.practice-canvas textarea) {
    font-size: 16px;
    min-height: 260px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .workbench-page *,
  .workbench-page *::before {
    animation: none !important;
    transition: none !important;
  }
}
</style>
