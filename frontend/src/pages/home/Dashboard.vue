<script setup lang="ts">
import { onModelConfigurationChanged } from '../../model-settings'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  ArrowRight,
  ArrowUpRight,
  CalendarClock,
  Clock,
  FileText,
  Layers,
  LockKeyhole,
  MessagesSquare,
  Zap,
} from 'lucide-vue-next'
import { errorMessage, request } from '../../api'
import { listSessions } from '../../api/interviews'
import { displayJobTime, jobApplications, type JobApplication } from '../../api/job-applications'
import type { InterviewSessionSummary } from '../../models/interview'
import type { Health, Material, Session } from '../../types'
import { dateTime } from '../../format'
import { interviewRecords } from '../../interview-records'
import PrismCrystal from '../../components/prism/PrismCrystal.vue'
import PrismFacetTag from '../../components/prism/PrismFacetTag.vue'
import Notice from '../../components/common/Notice.vue'
import EmptyState from '../../components/common/EmptyState.vue'
import LoadingState from '../../components/common/LoadingState.vue'

const sessions = ref<Session[]>([])
const currentSessions = ref<InterviewSessionSummary[]>([])
const materials = ref<Material[]>([])
const upcomingApps = ref<JobApplication[]>([])
const health = ref<Health | null>(null)
const loading = ref(true)
const error = ref('')
const recordsIncomplete = ref(false)
const materialsUnavailable = ref(false)

const activeFacet = ref<number | null>(null)
const isNarrow = ref(false)
const heroGlow = [0.16, 0.16, 0.16, 0.16, 0.16]

let mediaQuery: MediaQueryList | null = null
const updateNarrow = () => {
  isNarrow.value = mediaQuery ? mediaQuery.matches : false
}

const records = computed(() => interviewRecords(sessions.value, currentSessions.value))
const completed = computed(() => records.value.filter(session => session.completed))
const inProgressRecords = computed(() => records.value.filter(session => !session.done))
const inProgressRecord = computed(() => inProgressRecords.value[0] ?? null)
const knownAnswers = computed(() => records.value.filter(session => session.answerCount !== undefined))
const missingAnswerCounts = computed(() => records.value.length - knownAnswers.value.length)
const answers = computed(() =>
  knownAnswers.value.length
    ? knownAnswers.value.reduce((sum, session) => sum + session.answerCount!, 0)
    : missingAnswerCounts.value
      ? '未提供'
      : 0,
)
const recent = computed(() => records.value.slice(0, 4))

const upcomingInterviews = computed(() => {
  const threshold = Date.now() - 2 * 60 * 60 * 1000
  return upcomingApps.value
    .filter(app => {
      if (app.status !== 'INTERVIEW' || !app.interviewAt) return false
      const ts = Date.parse(app.interviewAt)
      return !Number.isNaN(ts) && ts >= threshold
    })
    .sort((a, b) => Date.parse(a.interviewAt!) - Date.parse(b.interviewAt!))
    .slice(0, 3)
})

const nextInterview = computed(() => upcomingInterviews.value[0] ?? null)

function localDayKey(date: Date) {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

function interviewDateLabel(iso: string | null) {
  if (!iso) return ''
  const target = new Date(iso)
  if (Number.isNaN(target.getTime())) return ''
  const now = new Date()
  const todayKey = localDayKey(now)
  const tomorrow = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1)
  const tomorrowKey = localDayKey(tomorrow)
  const hhmm = `${String(target.getHours()).padStart(2, '0')}:${String(target.getMinutes()).padStart(2, '0')}`
  const targetKey = localDayKey(target)
  if (targetKey === todayKey) return `今天 ${hhmm}`
  if (targetKey === tomorrowKey) return `明天 ${hhmm}`
  return `${target.getMonth() + 1}月${target.getDate()}日 ${hhmm}`
}

function interviewCountdown(iso: string | null) {
  if (!iso) return ''
  const diffMs = Date.parse(iso) - Date.now()
  if (Number.isNaN(diffMs)) return ''
  if (diffMs <= 0) return '面试时间已到或正在进行'
  const totalMinutes = Math.floor(diffMs / 60000)
  if (totalMinutes < 60) return `距离面试还有约 ${Math.max(1, totalMinutes)} 分钟`
  const totalHours = Math.floor(totalMinutes / 60)
  if (totalHours < 24) return `距离面试还有约 ${totalHours} 小时`
  const days = Math.floor(totalHours / 24)
  const remHours = totalHours % 24
  return remHours > 0 ? `距离面试还有 ${days} 天 ${remHours} 小时` : `距离面试还有 ${days} 天`
}

const nextInterviewDateLabel = computed(() => interviewDateLabel(nextInterview.value?.interviewAt ?? null))
const nextInterviewCountdown = computed(() => interviewCountdown(nextInterview.value?.interviewAt ?? null))

const modeActions = [
  {
    facet: 0,
    tag: '快速',
    title: '快速练习',
    why: '选定岗位与题量，从技术原理与工程场景直接开始。',
    act: '开始练习',
    to: '/configure/quick',
    icon: Zap,
  },
  {
    facet: 1,
    tag: '综合',
    title: '综合面试',
    why: '结合岗位与个人经历，完整经历四阶段面试。',
    act: '准备综合面试',
    to: '/interviews',
    icon: MessagesSquare,
  },
  {
    facet: 2,
    tag: '简历',
    title: '简历针对押题',
    why: '从真实经历出发，提前准备最值得关注的问题。',
    act: '分析我的简历',
    to: '/configure/resume',
    icon: FileText,
  },
  {
    facet: 3,
    tag: '项目',
    title: '项目深度面试',
    why: '从整体架构到技术权衡，讲透你真正做过的项目。',
    act: '深入聊一个项目',
    to: '/configure/project',
    icon: Layers,
  },
] as const

const activeMode = computed(() =>
  activeFacet.value !== null ? modeActions[activeFacet.value] ?? null : null,
)

const weekDays = computed(() => {
  const now = new Date()
  const weekdayNames = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  const buckets = new Map<string, { count: number; answers: number; hasAnswers: boolean }>()

  for (const record of records.value) {
    const dt = new Date(record.createdAt)
    if (Number.isNaN(dt.getTime())) continue
    const key = localDayKey(dt)
    const prev = buckets.get(key) ?? { count: 0, answers: 0, hasAnswers: false }
    prev.count += 1
    if (record.answerCount !== undefined) {
      prev.answers += record.answerCount
      prev.hasAnswers = true
    }
    buckets.set(key, prev)
  }

  return Array.from({ length: 7 }, (_, offset) => {
    const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - (6 - offset))
    const key = localDayKey(d)
    const entry = buckets.get(key) ?? { count: 0, answers: 0, hasAnswers: false }
    const isToday = offset === 6
    return {
      key,
      dayNum: d.getDate(),
      label: isToday ? '今天' : weekdayNames[d.getDay()],
      isToday,
      count: entry.count,
      answers: entry.answers,
      hasAnswers: entry.hasAnswers,
    }
  })
})

const weekTotal = computed(() => weekDays.value.reduce((sum, item) => sum + item.count, 0))
const weekMax = computed(() => Math.max(...weekDays.value.map(item => item.count), 1))

const tintPalette = ['#234863', '#355c52', '#4c466e', '#694e3f', '#2f5266']
function companyTint(name: string) {
  let hash = 0
  for (const ch of name) hash = (hash * 31 + ch.charCodeAt(0)) >>> 0
  return tintPalette[hash % tintPalette.length]
}

onModelConfigurationChanged(async () => {
  try { health.value = await request<Health>('/health') }
  catch { health.value = null }
})

onMounted(async () => {
  if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
    mediaQuery = window.matchMedia('(max-width: 900px)')
    updateNarrow()
    mediaQuery.addEventListener?.('change', updateNarrow)
  }

  const results = await Promise.allSettled([
    request<Session[]>('/sessions'),
    listSessions(),
    request<Material[]>('/materials'),
    request<Health>('/health'),
    jobApplications.list({ company: '', status: 'INTERVIEW', archived: 'false', sort: 'interviewAt', direction: 'asc' }),
  ])

  if (results[0].status === 'fulfilled') sessions.value = results[0].value
  if (results[1].status === 'fulfilled') currentSessions.value = results[1].value
  if (results[2].status === 'fulfilled') materials.value = results[2].value
  else materialsUnavailable.value = true
  if (results[3].status === 'fulfilled') health.value = results[3].value
  if (results[4].status === 'fulfilled') upcomingApps.value = results[4].value

  recordsIncomplete.value = results[0].status === 'rejected' || results[1].status === 'rejected'
  const names = ['原有面试记录', '快速练习与综合面试记录', '资料库', '模型状态']
  error.value = results
    .slice(0, 4)
    .flatMap((result, index) => (result.status === 'rejected' ? [`${names[index]}加载失败：${errorMessage(result.reason)}`] : []))
    .join('；')
  loading.value = false
})

onBeforeUnmount(() => {
  mediaQuery?.removeEventListener?.('change', updateNarrow)
})
</script>

<template>
  <div class="today dashboard-page">
    <div v-if="error || (health && !health.configured) || health?.provider === 'mock'" class="home-notices">
      <Notice :message="error" kind="error" />
      <Notice
        v-if="health && !health.configured"
        message="还没有配置模型。请打开模型配置，填写服务地址、密钥和模型名称，然后开始练习。"
        kind="warning"
      />
      <Notice
        v-if="health?.provider === 'mock'"
        message="当前为 Mock 测试模式：可体验完整流程，题目和评分仅供功能验证。正式练习请配置真实模型。"
        kind="warning"
      />
    </div>

    <LoadingState v-if="loading" />

    <template v-else>
      <section class="hero">
        <PrismCrystal
          class="hero-gem"
          :scores="[78, 78, 78, 78, 78]"
          :glow="heroGlow"
          :active="activeFacet"
          :center="[0.48, 0.49]"
          :scale="isNarrow ? 0.235 : 0.295"
        />

        <div class="hero-text">
          <template v-if="nextInterview">
            <h1>
              {{ nextInterviewDateLabel }}，<br />
              <span class="hero-company">{{ nextInterview.company }} · {{ nextInterview.position }}</span>
            </h1>
            <p>
              {{ nextInterviewCountdown }}。围绕目标岗位再练一轮表达结构与临场追问。
            </p>
          </template>
          <template v-else-if="inProgressRecord">
            <h1>
              继续你尚未完成的<br />
              那场面试。
            </h1>
            <p>
              <strong>{{ inProgressRecord.role }}</strong>（{{ inProgressRecord.modeLabel }}） · {{ inProgressRecord.statusLabel }}，可以接着刚才的节奏继续推进。
            </p>
          </template>
          <template v-else>
            <h1>
              把你会的，<br />
              讲得更好。
            </h1>
            <p>
              从一道真实问题开始，练习技术深度、表达结构与临场应对。
            </p>
          </template>

          <div class="hero-cta">
            <RouterLink
              :to="inProgressRecord ? inProgressRecord.href : '/interviews'"
              class="btn btn-ink btn-lg"
            >
              <span>{{ inProgressRecord ? '继续上次面试' : '开始综合面试' }}</span>
              <ArrowRight :size="18" aria-hidden="true" />
            </RouterLink>
            <RouterLink to="/configure/quick" class="btn btn-glass btn-lg">
              快速练习
            </RouterLink>
          </div>
        </div>

        <div class="hero-read" aria-live="polite">
          <div v-if="activeMode" class="hero-read-card">
            <PrismFacetTag :index="activeMode.facet">{{ activeMode.tag }}</PrismFacetTag>
            <b>{{ activeMode.title }}</b>
            <p>{{ activeMode.why }}</p>
          </div>
          <div v-else class="hero-read-overview">
            <b class="num">{{ completed.length }}</b>
            <p>
              已完成面试 · 已沉淀 {{ materialsUnavailable ? '未读取' : `${materials.length} 份` }}资料<br />
              当前进行中 {{ inProgressRecords.length }} 场
            </p>
          </div>
        </div>
      </section>

      <section class="plan plate" aria-label="选择练习方式">
        <RouterLink
          v-for="mode in modeActions"
          :key="mode.to"
          :to="mode.to"
          class="plan-item"
          @pointerenter="activeFacet = mode.facet"
          @pointerleave="activeFacet = null"
          @focus="activeFacet = mode.facet"
          @blur="activeFacet = null"
        >
          <span class="plan-top">
            <PrismFacetTag :index="mode.facet">{{ mode.tag }}</PrismFacetTag>
            <component :is="mode.icon" :size="16" class="plan-icon" aria-hidden="true" />
          </span>
          <b>{{ mode.title }}</b>
          <span class="plan-why">{{ mode.why }}</span>
          <span class="plan-act">
            <span>{{ mode.act }}</span>
            <ArrowRight :size="15" aria-hidden="true" />
          </span>
        </RouterLink>
      </section>

      <section class="stat-section" aria-label="练习统计">
        <div class="stat-strip">
          <div class="stat">
            <div class="stat-value">{{ completed.length }}<span class="tiny muted stat-unit">场</span></div>
            <div class="stat-label">已完成面试</div>
          </div>
          <div class="stat">
            <div class="stat-value">{{ answers }}<span v-if="typeof answers === 'number'" class="tiny muted stat-unit">次</span></div>
            <div class="stat-label">已提交回答</div>
          </div>
          <div class="stat">
            <div class="stat-value">{{ materialsUnavailable ? '未读取' : materials.length }}<span v-if="!materialsUnavailable" class="tiny muted stat-unit">份</span></div>
            <div class="stat-label">保存的个人资料</div>
          </div>
        </div>
        <p v-if="recordsIncomplete" class="form-help">统计不完整：仅汇总已成功读取的面试记录。</p>
        <p v-if="missingAnswerCounts" class="form-help">{{ missingAnswerCounts }} 场记录未提供回答次数，已从回答次数统计中排除。</p>
      </section>

      <div class="lower">
        <div class="lower-col">
          <section class="week">
            <div class="heading-row">
              <h2>近 7 天练了 <span class="num">{{ weekTotal }}</span> 场</h2>
              <span class="tiny muted">按本机日期统计</span>
            </div>
            <div class="week-bars">
              <div
                v-for="day in weekDays"
                :key="day.key"
                class="week-day"
                :data-today="day.isToday"
                tabindex="0"
                :aria-label="`${day.label} ${day.count} 场练习`"
              >
                <span class="tip">
                  {{ day.count ? `${day.count} 场练习${day.hasAnswers ? ` · ${day.answers} 次回答` : ''}` : '未练习' }}
                </span>
                <div class="bar-well">
                  <i
                    :style="{
                      height: day.count ? `${Math.max((day.count / weekMax) * 100, 14)}%` : '4%',
                    }"
                  />
                </div>
                <b class="num">{{ day.dayNum }}</b>
                <small>{{ day.label }}</small>
              </div>
            </div>
          </section>

          <section class="home-materials">
            <div class="heading-row">
              <h2>我的资料</h2>
              <RouterLink to="/materials" class="text-link">管理 <ArrowRight :size="14" aria-hidden="true" /></RouterLink>
            </div>
            <div v-if="materials.length" class="plate home-list-plate">
              <RouterLink
                v-for="m in materials.slice(0, 3)"
                :key="m.id"
                :to="`/materials?kind=${m.kind}`"
                class="list-row"
              >
                <div class="list-icon"><FileText :size="18" aria-hidden="true" /></div>
                <div class="list-body">
                  <h3>{{ m.name }}</h3>
                  <p>{{ { RESUME: '简历', PROJECT: '项目', JD: '目标岗位' }[m.kind] }} · {{ m.documents.length }} 份附件</p>
                </div>
                <ArrowUpRight :size="16" class="muted" aria-hidden="true" />
              </RouterLink>
            </div>
            <div v-else class="plate home-empty-plate">
              <EmptyState title="让练习更贴近你" description="添加简历或项目，获得更有针对性的问题。">
                <RouterLink to="/materials" class="btn btn-glass btn-sm">添加个人资料</RouterLink>
              </EmptyState>
            </div>
          </section>
        </div>

        <div class="lower-col">
          <section v-if="upcomingInterviews.length" class="going">
            <div class="heading-row">
              <h2>即将到来的面试</h2>
              <RouterLink to="/job-applications" class="text-link">求职管理 <ArrowRight :size="14" aria-hidden="true" /></RouterLink>
            </div>
            <ul class="plate going-plate">
              <li v-for="app in upcomingInterviews" :key="app.id">
                <RouterLink to="/job-applications" class="going-row">
                  <i class="mark" :style="{ '--tint': companyTint(app.company) }">
                    {{ app.company.slice(0, 1) || '面' }}
                  </i>
                  <span class="going-main">
                    <b>{{ app.company }}</b>
                    <small>{{ app.position }}</small>
                  </span>
                  <span class="going-when">
                    <b><CalendarClock :size="13" aria-hidden="true" />{{ displayJobTime(app.interviewAt) }}</b>
                    <small>{{ interviewCountdown(app.interviewAt) }}</small>
                  </span>
                  <ArrowUpRight :size="16" class="muted" aria-hidden="true" />
                </RouterLink>
              </li>
            </ul>
          </section>

          <section class="home-recent">
            <div class="heading-row">
              <h2>最近的练习</h2>
              <RouterLink to="/history" class="text-link">全部记录 <ArrowRight :size="14" aria-hidden="true" /></RouterLink>
            </div>
            <div v-if="recent.length" class="plate home-list-plate">
              <RouterLink v-for="s in recent" :key="s.key" :to="s.href" class="list-row">
                <div class="list-icon"><MessagesSquare :size="18" aria-hidden="true" /></div>
                <div class="list-body">
                  <h3>{{ s.role }}</h3>
                  <p>{{ s.modeLabel }} · {{ dateTime(s.createdAt) }}<span v-if="s.mock"> · 测试</span></p>
                </div>
                <span class="badge" :class="s.done ? '' : 'badge-orange'">{{ s.statusLabel }}</span>
                <ArrowUpRight :size="17" class="muted" aria-hidden="true" />
              </RouterLink>
            </div>
            <div v-else class="plate home-empty-plate">
              <EmptyState title="第一场练习，从这里开始" description="完成面试后，你的对话和复盘会保存在这里。" />
            </div>
          </section>
        </div>
      </div>

      <div class="footer-note">
        <LockKeyhole :size="13" aria-hidden="true" />资料与记录保存在本机
        <span style="margin: 0 5px">·</span>
        <Clock :size="13" aria-hidden="true" />按自己的节奏，持续练习
      </div>
    </template>
  </div>
</template>

<style scoped>
.today {
  max-width: 1400px;
  margin: 0 auto;
  padding: 0 36px 48px;
  overflow-x: clip;
}
.home-notices {
  padding-top: 12px;
}

.hero {
  position: relative;
  min-height: clamp(390px, calc(100dvh - 360px), 540px);
  display: flex;
  align-items: center;
}
.hero-gem {
  position: absolute !important;
  left: 36%;
  right: -36px;
  top: -54px;
  bottom: -74px;
  pointer-events: none;
}
.hero-gem :deep(canvas) {
  mask: linear-gradient(90deg, #000 84%, transparent), linear-gradient(#000 82%, transparent 98%);
  mask-composite: intersect;
}
.hero-text {
  position: relative;
  z-index: 2;
  max-width: 560px;
  padding: 28px 0 36px;
}
.hero h1 {
  font-size: clamp(34px, 4vw, 54px);
  line-height: 1.18;
  font-weight: 600;
  letter-spacing: -0.02em;
  color: var(--ink);
}
.hero-company {
  font-size: 0.78em;
  font-weight: 600;
  line-height: 1.28;
  display: inline-block;
  margin-top: 6px;
}
.hero-text p {
  margin: 18px 0 28px;
  font-size: 16.5px;
  line-height: 1.72;
  color: var(--ink-2);
  max-width: 30em;
}
.hero-text p strong {
  color: var(--ink);
  font-weight: 600;
}
.hero-cta {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}

.hero-read {
  position: absolute;
  right: 0;
  top: 26px;
  width: 286px;
  z-index: 2;
  pointer-events: none;
}
.hero-read-overview {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 14px;
  align-items: center;
  padding: 12px 16px;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.56);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.8), 0 0 0 1px rgba(30, 52, 72, 0.06);
  backdrop-filter: blur(14px);
}
.hero-read-overview > b {
  font-size: 44px;
  line-height: 1;
  font-stretch: 116%;
  letter-spacing: -0.04em;
  color: var(--ink);
}
.hero-read-overview p {
  font-size: 13px;
  line-height: 1.55;
  color: var(--ink-2);
}
.hero-read-card {
  display: grid;
  gap: 6px;
  padding: 14px 16px;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.72);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.08), 0 14px 28px -18px rgba(30, 52, 72, 0.3);
  backdrop-filter: blur(16px);
}
.hero-read-card b {
  font-size: 16px;
  color: var(--ink);
}
.hero-read-card p {
  font-size: 13px;
  line-height: 1.55;
  color: var(--ink-2);
}

.plan {
  position: relative;
  z-index: 3;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  padding: 6px;
}
.plan-item {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 18px 20px 17px;
  border-radius: 17px;
  transition: background 0.2s ease, box-shadow 0.2s ease;
}
.plan-item + .plan-item::before {
  content: "";
  position: absolute;
  left: 0;
  top: 22px;
  bottom: 22px;
  width: 1px;
  background: var(--line);
}
.plan-item:hover,
.plan-item:focus-visible {
  background: #fff;
  box-shadow: 0 10px 26px -16px rgba(30, 52, 72, 0.45);
}
.plan-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  color: var(--ink-3);
  margin-bottom: 10px;
}
.plan-icon {
  color: var(--ink-3);
  transition: color 0.18s ease;
}
.plan-item:hover .plan-icon {
  color: var(--ink);
}
.plan-item > b {
  font-size: 18px;
  line-height: 1.4;
  color: var(--ink);
}
.plan-why {
  font-size: 13.5px;
  line-height: 1.6;
  color: var(--ink-2);
  margin: 4px 0 14px;
}
.plan-act {
  margin-top: auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13.5px;
  font-weight: 550;
  color: var(--ink);
}
.plan-act svg {
  transition: transform 0.2s ease;
}
.plan-item:hover .plan-act svg {
  transform: translateX(4px);
}

.stat-section {
  margin-top: 20px;
}
.stat-strip {
  margin-top: 0;
}
.stat-unit {
  margin-left: 6px;
}

.lower {
  display: grid;
  grid-template-columns: minmax(0, 5fr) minmax(0, 7fr);
  gap: 48px;
  margin-top: 48px;
  align-items: start;
}
.lower-col {
  display: grid;
  gap: 36px;
  min-width: 0;
}
.lower h2 {
  font-size: 20px;
}

.week-bars {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 10px;
  margin-top: 10px;
}
.week-day {
  position: relative;
  text-align: center;
  border-radius: 12px;
  outline-offset: 2px;
}
.bar-well {
  height: 136px;
  border-radius: 12px;
  display: flex;
  align-items: flex-end;
  background: linear-gradient(180deg, rgba(38, 60, 80, 0.045), rgba(38, 60, 80, 0.1));
  box-shadow: inset 0 2px 5px rgba(30, 50, 70, 0.09), 0 1px 0 rgba(255, 255, 255, 0.8);
  overflow: hidden;
}
.bar-well i {
  display: block;
  width: 100%;
  border-radius: 6px 6px 0 0;
  background: linear-gradient(180deg, #a9bac7, #8296a6);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.55);
  transition: height 0.45s cubic-bezier(0.22, 1, 0.36, 1);
}
.week-day[data-today="true"] .bar-well i {
  background: linear-gradient(180deg, #3b4753, #161d24);
}
.week-day > b {
  display: block;
  margin-top: 9px;
  font-size: 15px;
  line-height: 1.3;
}
.week-day small {
  color: var(--ink-3);
  font-size: 12.5px;
}
.week-day[data-today="true"] small {
  color: var(--ink);
  font-weight: 600;
}
.week-day .tip {
  position: absolute;
  left: 50%;
  top: -8px;
  transform: translate(-50%, -100%);
  padding: 5px 9px;
  border-radius: 9px;
  font-size: 12px;
  line-height: 1.35;
  color: #fff;
  background: #1a222a;
  white-space: nowrap;
  pointer-events: none;
  opacity: 0;
  transition: opacity 0.14s ease;
  box-shadow: 0 6px 14px -5px rgba(15, 25, 35, 0.5);
  z-index: 4;
}
.week-day:hover .tip,
.week-day:focus-visible .tip {
  opacity: 1;
}

.home-list-plate {
  padding: 6px 10px;
}
.home-empty-plate {
  padding: 8px 16px;
}

.going-plate {
  margin: 0;
  padding: 6px 10px;
  list-style: none;
}
.going-plate li + li {
  border-top: 1px solid var(--line);
}
.going-row {
  display: grid;
  grid-template-columns: 40px minmax(0, 1fr) auto 18px;
  gap: 14px;
  align-items: center;
  padding: 13px 10px;
  border-radius: 14px;
  transition: background 0.15s ease;
}
.going-row:hover {
  background: rgba(255, 255, 255, 0.76);
}
.going-main {
  min-width: 0;
}
.going-main b {
  display: block;
  font-size: 15px;
  line-height: 1.4;
  color: var(--ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.going-main small {
  display: block;
  color: var(--ink-2);
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.going-when {
  text-align: right;
  white-space: nowrap;
}
.going-when b {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 13.5px;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}
.going-when small {
  display: block;
  font-size: 12px;
  color: var(--ink-3);
}

@media (max-width: 1180px) {
  .plan {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .plan-item:nth-child(3)::before {
    display: none;
  }
  .plan-item:nth-child(n + 3) {
    border-top: 1px solid var(--line);
    border-radius: 14px;
  }
  .lower {
    gap: 32px;
  }
}
@media (max-width: 900px) {
  .today {
    padding: 0 18px 40px;
  }
  .hero {
    min-height: auto;
    flex-direction: column;
    align-items: stretch;
  }
  .hero-gem {
    position: relative !important;
    inset: auto;
    height: 300px;
    margin: 0 -18px;
    order: -1;
  }
  .hero-text {
    max-width: none;
    padding: 8px 0 20px;
  }
  .hero-read {
    position: static;
    width: auto;
    margin-bottom: 18px;
  }
  .lower {
    grid-template-columns: minmax(0, 1fr);
    margin-top: 36px;
  }
  .going-row {
    grid-template-columns: 40px minmax(0, 1fr) 16px;
  }
  .going-when {
    grid-column: 2;
    text-align: left;
  }
}
@media (max-width: 640px) {
  .today {
    padding: 0 14px 36px;
  }
  .hero-gem {
    margin: 0 -14px;
    overflow: hidden;
  }
  .plan {
    grid-template-columns: minmax(0, 1fr);
  }
  .plan-item + .plan-item::before {
    left: 18px;
    right: 18px;
    top: 0;
    bottom: auto;
    width: auto;
    height: 1px;
  }
  .plan-item:nth-child(n + 3) {
    border-top: 0;
  }
  .week-bars {
    gap: 6px;
  }
  .bar-well {
    height: 108px;
  }
}
</style>
