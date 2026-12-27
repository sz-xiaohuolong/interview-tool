<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowRight, RefreshCw, MessagesSquare, CircleCheck, ArrowLeft } from 'lucide-vue-next'
import { request, post, errorMessage } from '../../api'
import type { Report, Session } from '../../types'
import { shortDate, modeNames, levelNames } from '../../format'
import Notice from '../../components/common/Notice.vue'
import LoadingState from '../../components/common/LoadingState.vue'
import SourceCodeEvidence from '../../components/interview/SourceCodeEvidence.vue'
import ProjectEvidenceMatrix from '../../components/material/ProjectEvidenceMatrix.vue'
import InterviewTimelineTape, { type TimelineTurn } from '../../components/interview/InterviewTimelineTape.vue'
import PrismPolygon, { type PrismPolygonAxis } from '../../components/prism/PrismPolygon.vue'

const route = useRoute()
const id = String(route.params.id)
const session = ref<Session | null>(null)
const report = ref<Report | null>(null)
const error = ref('')
const loading = ref(true)
const busy = ref(false)
const hoverDim = ref<number | null>(null)
let timer: ReturnType<typeof setTimeout> | undefined
let disposed = false

async function load() {
  try {
    session.value = await request<Session>(`/sessions/${id}`)
    if (session.value.reportStatus === 'READY') {
      report.value = await request<Report>(`/sessions/${id}/report`)
      error.value = ''
    } else if (session.value.reportStatus === 'GENERATING' && !disposed) {
      timer = setTimeout(() => { void load() }, 1500)
    }
  } catch (e) {
    error.value = errorMessage(e)
  } finally {
    loading.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => { disposed = true; clearTimeout(timer) })

async function regenerate() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    report.value = await post<Report>(`/sessions/${id}/report`)
    await load()
  } catch (e) {
    error.value = errorMessage(e)
    await load()
  } finally {
    busy.value = false
  }
}

function locateQuestion(index: number) {
  const node = document.getElementById(`report-question-${index}`)
  node?.scrollIntoView?.({ block: 'start' })
  node?.focus({ preventScroll: true })
}

function locateTimelineTurn(turnId: string) {
  const idx = Number(turnId)
  if (Number.isFinite(idx)) locateQuestion(idx)
}

const answeredCount = computed(() => session.value ? session.value.messages.filter(m => m.role === 'USER').length : 0)
const mainQuestionCount = computed(() => session.value ? new Set(session.value.messages.filter(m => m.role === 'ASSISTANT' && !m.followUp).map(m => m.questionIndex)).size : 0)

const dimensionAxes = computed<PrismPolygonAxis[]>(() => {
  const dims = report.value?.dimensions || []
  return dims.map((d, i) => ({
    key: d.name,
    label: d.name.length > 8 ? `${d.name.slice(0, 8)}…` : d.name,
    value: Math.max(12, Math.min(100, (d.score / 4) * 100)),
    color: `var(--f${i % 5})`,
    detail: `${d.score} / 4`,
  }))
})

const hoveredDimension = computed(() => {
  const dims = report.value?.dimensions || []
  if (hoverDim.value === null) return null
  return dims[hoverDim.value] || null
})

function truncateTitle(text: string, maxLen = 14): string {
  const clean = text.replace(/\s+/g, ' ').trim()
  return clean.length > maxLen ? `${clean.slice(0, maxLen)}…` : clean
}

const timelineTurns = computed<TimelineTurn[]>(() => {
  if (!session.value || !report.value?.questions?.length) return []
  return report.value.questions.map((q, idx) => {
    const msgs = session.value!.messages.filter(m => m.questionIndex === q.questionIndex)
    const userMsgs = msgs.filter(m => m.role === 'USER')
    const hasAnswer = userMsgs.length > 0
    const hasGap = q.incorrect.length > 0 || q.missing.length > 0
    const isClear = hasAnswer && q.correct.length > 0 && !hasGap
    const status: TimelineTurn['status'] = !hasAnswer ? 'unverified' : hasGap ? 'partial' : isClear ? 'clear' : 'unverified'
    const statusLabel = status === 'clear' ? '表现较稳' : status === 'partial' ? '待补强' : '待核实'
    const answerText = userMsgs.map(m => m.content).join('\n\n')
    const obsParts: string[] = []
    if (q.correct.length) obsParts.push(`正确要点 ${q.correct.length} 项`)
    if (q.incorrect.length) obsParts.push(`明确答错 ${q.incorrect.length} 项`)
    if (q.missing.length) obsParts.push(`缺失关键点 ${q.missing.length} 项`)
    if (q.uncertain.length) obsParts.push(`建议核实 ${q.uncertain.length} 项`)
    const firstMsgWithTime = userMsgs[0] || msgs[0]
    return {
      id: String(q.questionIndex),
      label: `第 ${q.questionIndex + 1} 题`,
      shortTitle: truncateTitle(q.question, 14),
      question: q.question,
      answer: answerText || undefined,
      status,
      statusLabel,
      kindLabel: msgs.some(m => m.followUp) ? '含追问' : '主问题',
      createdAt: firstMsgWithTime?.createdAt,
      hasCodeEvidence: msgs.some(m => m.hasCodeEvidence),
      observation: obsParts.length ? obsParts.join(' · ') : undefined,
      suggestion: q.answerOutline || undefined,
      facetIndex: status === 'clear' ? 2 : status === 'partial' ? 1 : idx % 5,
    }
  })
})

const categories = [
  { key: 'correct', title: '回答中正确的内容' },
  { key: 'incorrect', title: '明确答错的内容' },
  { key: 'missing', title: '没有提到的关键点' },
  { key: 'uncertain', title: '表述存疑 / 建议补充技术细节' },
] as const
</script>

<template>
  <div class="page report-page">
    <Notice :message="error" kind="error" />
    <LoadingState v-if="loading" label="正在加载复盘…" />

    <template v-else-if="session">
      <Notice
        v-if="session.mock"
        kind="warning"
        message="这是一份 Mock 测试报告。评分与建议仅为流程示意，不是对你实际能力的评价。"
      />

      <!-- 尚未结束 / 正在生成 / 生成失败 -->
      <template v-if="session.status !== 'COMPLETED' || !report">
        <header class="page-heading report-heading">
          <RouterLink to="/history" class="text-link report-back"><ArrowLeft :size="15" aria-hidden="true" />返回历史</RouterLink>
          <h1>面试复盘</h1>
          <p>回到你的原始回答，看清优势、缺口与下一步。</p>
        </header>
        <div v-if="session.status !== 'COMPLETED'" class="plate report-status">
          <h2>本场面试还没有结束</h2>
          <p class="muted">结束后统一生成复盘，避免影响正式面试过程。</p>
          <RouterLink :to="`/sessions/${id}`" class="btn btn-ink">继续面试 <ArrowRight :size="16" /></RouterLink>
        </div>
        <div v-else class="plate report-status">
          <LoadingState v-if="session.reportStatus === 'GENERATING' || busy" label="正在分析完整问答并生成复盘…" />
          <template v-else>
            <h2>对话已保存，报告尚未生成</h2>
            <Notice :message="session.error" kind="error" />
            <p class="muted">可以重试生成；你的原始回答会保留。</p>
            <button type="button" class="btn btn-ink" :disabled="busy" @click="regenerate"><RefreshCw :size="17" />重试生成报告</button>
          </template>
        </div>
      </template>

      <!-- 完整棱面复盘页 -->
      <template v-else>
        <header class="replay-head plate">
          <div class="replay-head-main">
            <RouterLink to="/history" class="text-link report-back"><ArrowLeft :size="15" aria-hidden="true" />返回历史</RouterLink>
            <h1>面试复盘</h1>
            <div class="report-metadata">
              <span class="badge">{{ session.role }}</span>
              <span class="badge badge-gray">{{ modeNames[session.mode] }}</span>
              <span class="badge badge-gray">{{ levelNames[session.level] }}</span>
              <span class="badge badge-gray">{{ shortDate(session.createdAt) }}</span>
              <span class="badge badge-gray">{{ mainQuestionCount }} 道主问题 · {{ answeredCount }} 次回答</span>
            </div>
            <p class="replay-summary">{{ report.summary }}</p>

            <div class="report-metric-strip" aria-label="本场复盘指标">
              <div>
                <span>已提交回答</span>
                <strong class="num">{{ answeredCount }}</strong>
              </div>
              <div>
                <span>已复盘主问题</span>
                <strong class="num">{{ report.questions.length }}</strong>
              </div>
              <div>
                <span>评分维度</span>
                <strong class="num">{{ report.dimensions.length }}</strong>
              </div>
              <div>
                <span>待练方向</span>
                <strong class="num">{{ report.weaknesses.length }}</strong>
              </div>
            </div>
          </div>

          <div v-if="dimensionAxes.length >= 3" class="replay-score">
            <PrismPolygon
              :size="248"
              :axes="dimensionAxes"
              show-names
              :highlight="hoverDim"
              aria-label="本场维度评分分布图"
              @hover="hoverDim = $event"
            />
            <div class="replay-score-info">
              <div class="dimension-compact-list">
                <button
                  v-for="(d, i) in report.dimensions"
                  :key="d.name"
                  type="button"
                  class="dim-pill"
                  :data-on="hoverDim === i"
                  @pointerenter="hoverDim = i"
                  @pointerleave="hoverDim = null"
                >
                  <i :style="{ background: `var(--f${i % 5})` }" aria-hidden="true" />
                  <span class="dim-pill-name">{{ d.name }}</span>
                  <strong class="num">{{ d.score }}<small> / 4</small></strong>
                </button>
              </div>
              <p v-if="hoveredDimension" class="dim-hover-reason">{{ hoveredDimension.reason }}</p>
              <span class="fine">0～4 分制 · 悬停查看评分依据</span>
            </div>
          </div>
        </header>

        <InterviewTimelineTape
          v-if="timelineTurns.length"
          :turns="timelineTurns"
          @locate="locateTimelineTurn"
        />

        <div class="report-workspace">
          <nav v-if="report.questions.length" class="report-question-index plate" aria-label="复盘题目索引">
            <h2>本场问题</h2>
            <button v-for="q in report.questions" :key="q.questionIndex" type="button" @click="locateQuestion(q.questionIndex)">
              <span class="mono">{{ String(q.questionIndex + 1).padStart(2, '0') }}</span>
              <span class="index-q-title">{{ q.question }}</span>
            </button>
          </nav>

          <main class="report-reading">
            <SourceCodeEvidence :source="report.sourceCode" :questions="report.sourceQuestions" review />
            <ProjectEvidenceMatrix v-if="report.matrix" :matrix="report.matrix" source-kind="SESSION" :source-id="id" />

            <section class="report-questions-section">
              <h2 class="report-section-heading">逐题回看，找到可改进的细节</h2>
              <p v-if="!report.questions.length" class="report-empty muted">本次报告没有可展示的逐题分析，原始对话仍可查看。</p>
              <article
                v-for="q in report.questions"
                :key="q.questionIndex"
                :id="`report-question-${q.questionIndex}`"
                class="plate question-analysis"
                tabindex="-1"
              >
                <div class="prediction-question">
                  <span class="question-number">{{ String(q.questionIndex + 1).padStart(2, '0') }}</span>
                  <h3>{{ q.question }}</h3>
                </div>
                <details open class="raw-dialogue-disclosure">
                  <summary>查看这一题的原始问答</summary>
                  <div class="raw-dialogue">
                    <div v-for="m in session.messages.filter(m => m.questionIndex === q.questionIndex)" :key="m.id" class="report-utterance">
                      <strong class="tiny" :class="m.role === 'USER' ? '' : 'muted'">{{ m.role === 'USER' ? '我的回答' : m.followUp ? '面试官追问' : '面试官主问题' }}</strong>
                      <pre class="tiny">{{ m.content }}</pre>
                    </div>
                  </div>
                </details>
                <div class="analysis-grid">
                  <section v-for="category in categories" :key="category.key" class="analysis-block" :class="`analysis-block-${category.key}`">
                    <h4>{{ category.title }}</h4>
                    <p v-if="category.key === 'uncertain' && q[category.key].length" class="report-category-intro">你表达的核心方向正确，但以下语句较为口语化，面试官可能产生技术怀疑：</p>
                    <ul v-if="q[category.key].length"><li v-for="(text, i) in q[category.key]" :key="i">{{ text }}</li></ul>
                    <p v-else class="tiny muted">本项没有列出内容。</p>
                  </section>
                </div>
                <div class="form-section report-explanation">
                  <section class="report-answer-outline">
                    <h3>推荐回答思路</h3>
                    <pre class="tiny">{{ q.answerOutline }}</pre>
                  </section>
                  <section class="report-knowledge">
                    <h3>必要的知识点解释</h3>
                    <pre class="tiny">{{ q.knowledgeExplanation }}</pre>
                    <div v-if="q.evidence.length" class="evidence">
                      <strong>资料或回答依据</strong>
                      <p v-for="(item, i) in q.evidence" :key="i">{{ item }}</p>
                    </div>
                  </section>
                </div>
              </article>
            </section>

            <div class="two-columns section report-next-steps">
              <section class="plate">
                <h2>下一次，重点练这些</h2>
                <p v-if="!report.weaknesses.length" class="tiny muted">目前没有足够证据列出薄弱项。可以继续完整练习。</p>
                <div v-for="(weakness, i) in report.weaknesses" :key="i" class="list-row">
                  <div class="list-body"><p>{{ weakness }}</p></div>
                  <RouterLink :to="{ path: '/interviews', query: { focus: weakness, role: session.role, level: session.level } }" class="btn btn-glass btn-sm">专项练习 <ArrowRight :size="13" /></RouterLink>
                </div>
              </section>
              <section class="plate">
                <CircleCheck :size="22" class="report-next-icon" />
                <h2>后续练习建议</h2>
                <p v-if="!report.suggestions.length" class="report-empty muted">本次报告没有列出练习建议。</p>
                <ul class="reading-list"><li v-for="(suggestion, i) in report.suggestions" :key="i">{{ suggestion }}</li></ul>
              </section>
            </div>
          </main>

          <aside class="report-overview" aria-label="复盘概览与评分">
            <div class="plate report-dimensions-card">
              <div class="report-dimensions-heading">
                <h2>维度评分明细</h2>
                <p class="tiny muted">0～4 分 · 每一项都有依据</p>
              </div>
              <div class="dimension-grid">
                <article
                  v-for="(d, i) in report.dimensions"
                  :key="d.name"
                  class="dimension"
                  :data-on="hoverDim === i"
                  @pointerenter="hoverDim = i"
                  @pointerleave="hoverDim = null"
                >
                  <h3><i class="dim-dot" :style="{ background: `var(--f${i % 5})` }" aria-hidden="true" />{{ d.name }}</h3>
                  <strong>{{ d.score }} <small>/ 4</small></strong>
                  <p>{{ d.reason }}</p>
                </article>
              </div>
              <p v-if="!report.dimensions.length" class="report-empty muted">本次报告没有可展示的维度评分，不能据此推断能力。</p>
              <details class="tiny muted report-score-guide">
                <summary>了解评分标准</summary>
                <p>0：没有可确认的有效表现；1：明显薄弱；2：基本掌握但有关键缺口；3：准确完整且能解释；4：深入严谨并讨论边界。没有足够回答时，以各维度说明为准，不能据此推断能力。</p>
              </details>
            </div>

            <slot name="report-tools" />

            <details class="plate report-transcript">
              <summary><MessagesSquare :size="18" aria-hidden="true" />查看完整原始对话（{{ session.messages.length }} 条）</summary>
              <div class="report-transcript-body">
                <div v-for="m in session.messages" :key="m.id" class="report-transcript-message">
                  <span class="badge" :class="m.role === 'USER' ? 'badge-orange' : ''">{{ m.role === 'USER' ? '我的回答' : '面试官' }} · 第 {{ m.questionIndex + 1 }} 题{{ m.followUp ? '追问' : '' }}</span>
                  <pre>{{ m.content }}</pre>
                </div>
                <p v-if="!session.messages.length" class="muted tiny">本场没有生成对话。</p>
              </div>
            </details>
          </aside>
        </div>
      </template>
    </template>
  </div>
</template>

<style src="../../styles/report.css"></style>
