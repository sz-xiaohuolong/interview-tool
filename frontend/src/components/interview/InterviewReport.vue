<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { CircleCheck, CircleAlert, ArrowDownRight } from 'lucide-vue-next'
import type { InterviewSession, ReviewFinding } from '../../models/interview'
import SourceCodeEvidence from './SourceCodeEvidence.vue'
import ProjectEvidenceMatrix from '../material/ProjectEvidenceMatrix.vue'
import InterviewTimelineTape, { type TimelineTurn } from './InterviewTimelineTape.vue'
import PrismPolygon, { type PrismPolygonAxis } from '../prism/PrismPolygon.vue'
import PrismCrystal from '../prism/PrismCrystal.vue'
import Notice from '../common/Notice.vue'
import ModelRecovery from '../training/ModelRecovery.vue'
import { training, writeTraining, ApiError } from '../../api/training'
import { agentTopicLabels } from '../../api/interviews'

const props = defineProps<{ session: InterviewSession }>()
const router = useRouter()
const container = ref<HTMLElement | null>(null)
const expanded = ref<Record<string, boolean>>({})
const hoverAxis = ref<number | null>(null)
interface Gap { questionId: string; caseId: string; status: string; operationId?: string; latestAttempt?: { id: string; status: string } }
const gaps = ref<Gap[]>([])
const busy = ref('')
const practiceBusy = ref('')
const error = ref('')
const recovery = ref<ApiError | null>(null)

const report = computed(() => props.session.report!)
const topicCoverage = computed(() => props.session.status === 'REPORT_READY' ? report.value.topicCoverage : undefined)
const diagnostics = computed(() => props.session.status === 'REPORT_READY'
  ? (report.value.diagnostics || []).filter(item => item.diagnosis && props.session.messages.some(message => message.id === item.answerMessageId && message.role === 'USER' && message.questionId === item.questionId))
  : [])
const diagnosisLabels = {
  SUFFICIENT: '当时观察：回答较充分',
  INCOMPLETE: '内容待补充',
  INCORRECT: '技术表述待核对',
  UNCERTAIN: '判断待核实',
  CONTRADICTORY: '表述存在矛盾',
  NO_EVIDENCE: '缺少实现依据',
}
const assessment = computed(() => report.value.detailedAssessment)
const assessmentSections = computed(() => assessment.value ? [
  { title: '亮点分析', items: assessment.value.strengths, empty: '尚无足够证据提炼亮点，可结合后续回答继续验证。' },
  { title: '可提升空间', items: assessment.value.improvements, empty: '暂无可确认的改进项，未覆盖内容仍需后续验证。' },
] : [])
const findings = computed(() => report.value.findings || [])
const strengths = computed(() => findings.value.filter(f => f.answerStatus === 'CLEAR' && f.answerQuote).slice(0, 3))
const improvements = computed(() => findings.value.filter(f => f.answerStatus === 'PARTIAL' && f.answerQuote).sort((a, b) => (a.priority || 3) - (b.priority || 3)).slice(0, 3))
const gapTraining = computed(() => findings.value.filter(f => f.answerStatus === 'PARTIAL'))

const groups = computed(() => {
  const result: { id: string; title: string; entries: { question: InterviewSession['messages'][number]; answer?: InterviewSession['messages'][number]; finding?: ReviewFinding }[] }[] = []
  for (let i = 0; i < props.session.messages.length; i++) {
    const q = props.session.messages[i]
    if (!q || q.role !== 'ASSISTANT' || !q.questionId) continue
    const root = q.rootQuestionId || q.questionId
    let group = result.find(item => item.id === root)
    if (!group) {
      group = { id: root, title: q.content, entries: [] }
      result.push(group)
    }
    const next = props.session.messages[i + 1]
    group.entries.push({
      question: q,
      answer: next?.role === 'USER' && next.questionId === q.questionId ? next : undefined,
      finding: findings.value.find(f => f.questionId === q.questionId),
    })
  }
  return result
})

const stageLabels: Record<string, string> = { NOT_STARTED: '未进行', IN_PROGRESS: '未完成', COMPLETED: '已完成', SKIPPED: '已跳过' }
const stageNameMap = computed(() => {
  const map: Record<string, string> = {}
  for (const s of report.value.stages || []) map[s.id] = s.label
  return map
})
const contentLabels = { CLEAR: '已讲清', PARTIAL: '待补强', UNVERIFIED: '尚未验证' }
const matrixStatusLabels = { CLEAR: '已讲清', PARTIAL: '待补强', UNCOVERED: '未覆盖' }
const matrixStatusValues = { CLEAR: 92, PARTIAL: 54, UNCOVERED: 18 }
const matrixStatusColors = { CLEAR: 'var(--f2)', PARTIAL: 'var(--f1)', UNCOVERED: '#93a2af' }
const endLabels: Record<string, string> = {
  USER_FINISHED: '主动结束',
  TIME_LIMIT: '实战时间到达',
  QUESTIONS_COMPLETED: '题目流程结束',
  USER_SKIPPED_FINAL_STAGE: '跳过反问后结束',
  SYSTEM_INTERRUPTED: '系统中断后结束',
}

const answeredCount = computed(() => report.value.overview?.answeredCount ?? props.session.messages.filter(m => m.role === 'USER').length)
const mainQuestionCount = computed(() => report.value.overview?.mainQuestionCount ?? groups.value.length)
const followUpCount = computed(() => report.value.overview?.followUpCount ?? Math.max(0, groups.value.reduce((acc, g) => acc + Math.max(0, g.entries.length - 1), 0)))
const supportedCount = computed(() => findings.value.filter(f => f.status === 'SUPPORTED').length)
const partialCount = computed(() => findings.value.filter(f => f.answerStatus === 'PARTIAL').length)
const clearCount = computed(() => findings.value.filter(f => f.answerStatus === 'CLEAR').length)
const unverifiedCount = computed(() => findings.value.filter(f => !f.answerStatus || f.answerStatus === 'UNVERIFIED').length)

const shortMatrixLabels: Record<string, string> = {
  BUSINESS: '业务背景',
  RESPONSIBILITY: '个人职责',
  ARCHITECTURE: '架构链路',
  TECH_CHOICE: '技术选型',
  FAILURE: '故障处理',
  PERFORMANCE: '性能证据',
  TRADEOFF: '权衡取舍',
}

const matrixAxes = computed<PrismPolygonAxis[]>(() => {
  const items = report.value.matrix?.items || []
  return items.map(item => ({
    key: item.checkpointId,
    label: shortMatrixLabels[item.checkpointId] || item.title.slice(0, 4),
    value: matrixStatusValues[item.status],
    color: matrixStatusColors[item.status],
    detail: `${item.title}：${matrixStatusLabels[item.status]}`,
  }))
})

const matrixCounts = computed(() => {
  const items = report.value.matrix?.items || []
  return {
    total: items.length,
    clear: items.filter(i => i.status === 'CLEAR').length,
    partial: items.filter(i => i.status === 'PARTIAL').length,
    uncovered: items.filter(i => i.status === 'UNCOVERED').length,
  }
})

const hoveredMatrixItem = computed(() => {
  const items = report.value.matrix?.items || []
  if (hoverAxis.value === null) return null
  return items[hoverAxis.value] || null
})

// 无 7 维矩阵时，依据本场真实诊断分布映射晶体切面权重（绝不展示虚构数字分）
const reportCrystalWeights = computed(() => {
  const total = Math.max(1, clearCount.value + partialCount.value + unverifiedCount.value)
  const clearRatio = clearCount.value / total
  const partialRatio = partialCount.value / total
  const unverifiedRatio = unverifiedCount.value / total
  return [
    52 + Math.round(partialRatio * 34),
    56 + Math.round((clearRatio + partialRatio) * 26),
    54 + Math.round(clearRatio * 40),
    50 + Math.round(unverifiedRatio * 34),
    58 + Math.round((supportedCount.value / Math.max(1, findings.value.length)) * 30),
  ]
})

const reportCrystalGlow = computed(() => [
  partialCount.value > 0 ? 0.55 : 0.1,
  partialCount.value > 0 ? 0.35 : 0.1,
  clearCount.value > 0 ? 0.72 : 0.1,
  unverifiedCount.value > 0 ? 0.32 : 0.1,
  supportedCount.value > 0 ? 0.5 : 0.1,
])

function truncateTitle(text: string, maxLen = 14): string {
  const clean = text.replace(/\s+/g, ' ').trim()
  return clean.length > maxLen ? `${clean.slice(0, maxLen)}…` : clean
}

const timelineTurns = computed<TimelineTurn[]>(() => {
  const turns: TimelineTurn[] = []
  groups.value.forEach((group, groupIndex) => {
    let followIdx = 0
    group.entries.forEach(entry => {
      const q = entry.question
      if (!q.questionId) return
      const isFollow = q.questionKind === 'FOLLOW_UP'
      if (isFollow) followIdx++
      const statusRaw = entry.finding?.answerStatus || 'UNVERIFIED'
      const status: TimelineTurn['status'] = statusRaw === 'CLEAR' ? 'clear' : statusRaw === 'PARTIAL' ? 'partial' : 'unverified'
      turns.push({
        id: q.questionId,
        label: isFollow ? `Q${groupIndex + 1}·追${followIdx}` : `第 ${groupIndex + 1} 题`,
        shortTitle: truncateTitle(q.content, 14),
        question: q.content,
        answer: entry.answer?.content,
        answerQuote: entry.finding?.answerQuote,
        status,
        statusLabel: contentLabels[statusRaw],
        kindLabel: isFollow ? '追问' : '主问题',
        stageLabel: q.stage ? stageNameMap.value[q.stage] : undefined,
        createdAt: entry.answer?.createdAt || q.createdAt,
        hasCodeEvidence: Boolean(q.hasCodeEvidence || entry.answer?.hasCodeEvidence),
        observation: entry.finding?.observation,
        suggestion: entry.finding?.suggestion,
        facetIndex: status === 'clear' ? 2 : status === 'partial' ? 1 : 3,
      })
    })
  })
  return turns
})

function sourceLabel(f: ReviewFinding) {
  return f.status === 'SUPPORTED' ? '技术核实：有依据支持该判断' : f.status === 'CONFLICTING' ? '技术核实：来源存在冲突' : '技术核实：依据不足，待核实'
}
function sourceIds(f: ReviewFinding) {
  return f.sourceIds.filter(id => props.session.sources.some(s => s.id === id))
}
function seedUrl(value?: string) {
  try {
    const url = new URL(value || '')
    if (url.protocol !== 'https:' || url.username || url.password || url.port || url.search) return ''
    if (url.hostname === 'javabetter.cn' && url.pathname.startsWith('/ai/video/')) return url.href
    if (url.hostname === 'www.mianshiya.com' && url.pathname.startsWith('/bank/') && url.pathname.includes('/question/')) return url.href
    return ''
  } catch { return '' }
}
function seedDifficulty(value?: string) {
  return ({ EASY: '基础', MEDIUM: '中等', HARD: '进阶' } as Record<string, string>)[value || ''] || '难度未标明'
}
async function locate(qid: string) {
  const group = groups.value.find(item => item.entries.some(entry => entry.question.questionId === qid))
  if (!group) return
  expanded.value[group.id] = true
  await nextTick()
  const element = Array.from(container.value?.querySelectorAll<HTMLElement>('[data-answer]') || []).find(item => item.dataset.answer === qid)
  element?.scrollIntoView?.({ block: 'center' })
  element?.focus({ preventScroll: true })
}
const base = computed(() => `/api/review-gaps/V3/${encodeURIComponent(props.session.id)}`)
function gap(qid: string) { return gaps.value.find(item => item.questionId === qid) }
let generation = 0
let disposed = false
onUnmounted(() => { disposed = true; generation++ })
async function load() {
  const current = ++generation
  try {
    const result = await training<{ items: Gap[] }>(base.value)
    if (current === generation) gaps.value = result.items || []
  } catch (e) {
    if (current === generation) error.value = e instanceof Error ? e.message : '补练记录暂时无法读取，可继续查看原复盘。'
  }
}
function recover(item: Gap) {
  if (item.operationId) recovery.value = Object.assign(new ApiError('补练尚未就绪，请查看已保存的任务并显式恢复。'), { operationId: item.operationId })
}
async function create(qid: string) {
  if (busy.value) return
  const sourceId = props.session.id
  busy.value = qid
  error.value = ''
  recovery.value = null
  try {
    const saved = await writeTraining<Gap>(`${base.value}/${encodeURIComponent(qid)}`, {})
    if (disposed || props.session.id !== sourceId) return
    gaps.value = [...gaps.value.filter(item => item.questionId !== qid), saved]
    if (saved.status === 'READY' && saved.caseId) await router.push(`/practice/${encodeURIComponent(saved.caseId)}`)
    else recover(saved)
  } catch (e) {
    if (disposed || props.session.id !== sourceId) return
    error.value = e instanceof Error ? e.message : '补练尚未完成，原复盘已保留。'
    recovery.value = e instanceof ApiError ? e : null
    await load()
  } finally {
    if (!disposed && props.session.id === sourceId) busy.value = ''
  }
}
async function practiceOriginal(messageId: string) {
  if (practiceBusy.value || !messageId) return
  const sourceId = props.session.id
  practiceBusy.value = messageId
  error.value = ''
  try {
    const created = await writeTraining<{ id: string }>('/practice-cases', {
      sourceKind: 'SESSION',
      sourceSessionKind: 'V3',
      sourceId,
      messageId,
    })
    if (disposed || props.session.id !== sourceId) return
    await router.push(`/practice/${encodeURIComponent(created.id)}`)
  } catch (e) {
    if (!disposed && props.session.id === sourceId) error.value = e instanceof Error ? e.message : '原题重练创建失败，原复盘已保留。'
  } finally {
    if (!disposed && props.session.id === sourceId) practiceBusy.value = ''
  }
}
async function recovered() { recovery.value = null; error.value = ''; await load() }
watch(() => props.session.id, () => {
  busy.value = ''
  gaps.value = []
  expanded.value = {}
  hoverAxis.value = null
  recovery.value = null
  error.value = ''
  void load()
}, { immediate: true })
</script>

<template>
  <div ref="container" class="review-prism-shell">
    <!-- 顶部棱面复盘首屏 -->
    <header class="replay-head plate">
      <div class="replay-head-main">
        <h1>{{ session.role ? `${session.role} · 复盘报告` : '本场复盘报告' }}</h1>
        <p class="replay-subtitle">
          {{ answeredCount }} 次作答 · {{ mainQuestionCount }} 道主问题、{{ followUpCount }} 次追问
          <template v-if="report.overview?.endReason"> · {{ endLabels[report.overview.endReason] || '结束原因未记录' }}</template>
          <template v-if="session.plannedQuestionCount"> · 原计划 {{ session.plannedQuestionCount }} 道主问题</template>
        </p>

        <div class="review-metrics" aria-label="本场复盘指标">
          <div>
            <span>已提交回答</span>
            <strong class="num">{{ answeredCount }}</strong>
          </div>
          <div>
            <span>主问题</span>
            <strong class="num">{{ mainQuestionCount }}</strong>
          </div>
          <div>
            <span>有依据支持</span>
            <strong class="num">{{ supportedCount }}</strong>
          </div>
          <div>
            <span>待补强</span>
            <strong class="num">{{ partialCount }}</strong>
          </div>
        </div>
      </div>

      <div v-if="matrixAxes.length >= 3" class="replay-score">
        <PrismPolygon
          :size="248"
          :axes="matrixAxes"
          show-names
          :highlight="hoverAxis"
          aria-label="项目七维证据覆盖分布图"
          @hover="hoverAxis = $event"
        />
        <div class="replay-score-info">
          <strong class="num replay-score-big">{{ matrixCounts.clear }}<small> / {{ matrixCounts.total }}</small></strong>
          <p class="replay-score-lead">已讲清的项目维度</p>
          <p v-if="hoveredMatrixItem" class="replay-score-hover">
            <strong>{{ hoveredMatrixItem.title }} · {{ matrixStatusLabels[hoveredMatrixItem.status] }}</strong>
            <span>{{ hoveredMatrixItem.reason }}</span>
          </p>
          <ul v-else class="matrix-legend">
            <li><i style="background: var(--f2)" aria-hidden="true" />已讲清 {{ matrixCounts.clear }}</li>
            <li><i style="background: var(--f1)" aria-hidden="true" />待补强 {{ matrixCounts.partial }}</li>
            <li><i style="background: #93a2af" aria-hidden="true" />未覆盖 {{ matrixCounts.uncovered }}</li>
          </ul>
          <span class="fine">悬停节点查看对应理由 · 无百分制虚构分</span>
        </div>
      </div>

      <div v-else class="replay-score is-crystal">
        <div class="report-gem-box" aria-hidden="true">
          <PrismCrystal
            class="report-gem"
            :scores="reportCrystalWeights"
            :glow="reportCrystalGlow"
            :scale="0.33"
            :center="[0.5, 0.5]"
            :fallback-size="184"
          />
        </div>
        <div class="replay-score-info">
          <strong class="num replay-score-big">{{ findings.length }}</strong>
          <p class="replay-score-lead">本场问答诊断记录</p>
          <ul class="matrix-legend">
            <li><i style="background: var(--f2)" aria-hidden="true" />已讲清 {{ clearCount }}</li>
            <li><i style="background: var(--f1)" aria-hidden="true" />待补强 {{ partialCount }}</li>
            <li><i style="background: #93a2af" aria-hidden="true" />尚未验证 {{ unverifiedCount }}</li>
          </ul>
          <span class="fine">晶体形态映射真实诊断分布，不代表数字分</span>
        </div>
      </div>
    </header>

    <!-- 真实逐轮问答时间轴 / 节拍条 -->
    <InterviewTimelineTape
      v-if="timelineTurns.length"
      :turns="timelineTurns"
      @locate="locate"
    />

    <!-- 主体双栏工作台 -->
    <div class="review-reading">
      <nav v-if="groups.length" class="review-index plate" aria-label="复盘题目索引">
        <h2>本场问题</h2>
        <button
          v-for="(group, index) in groups"
          :key="group.id"
          type="button"
          :data-review-index="group.id"
          @click="locate(group.entries[0]!.question.questionId!)"
        >
          <span class="mono">{{ String(index + 1).padStart(2, '0') }}</span>
          <span class="index-title">{{ group.title }}</span>
          <span
            class="index-dot"
            :class="{
              clear: group.entries[0]?.finding?.answerStatus === 'CLEAR',
              unverified: !group.entries[0]?.finding?.answerStatus || group.entries[0]?.finding?.answerStatus === 'UNVERIFIED',
            }"
            aria-hidden="true"
          />
        </button>
      </nav>

      <div class="review-detail">
        <div class="review-highlights">
          <section class="plate review-strengths" data-strengths aria-labelledby="review-strengths-title">
            <h2 id="review-strengths-title"><CircleCheck :size="18" aria-hidden="true" />本场已讲清的内容</h2>
            <article v-for="f in strengths" :key="f.questionId" data-strength-item class="diagnosis-item">
              <h3>{{ f.headline }}</h3>
              <p>{{ f.observation }}</p>
              <button type="button" class="text-link" :data-locate="f.questionId" @click="locate(f.questionId)">核对原回答</button>
            </article>
            <p v-if="!strengths.length" class="review-help">尚无足够证据提炼优势，可从逐题原答继续核对；不强凑结论。</p>
          </section>

          <section class="plate review-improvements" data-improvements aria-labelledby="review-improvements-title">
            <h2 id="review-improvements-title"><CircleAlert :size="18" aria-hidden="true" />待补强</h2>
            <article v-for="(f, index) in improvements" :key="f.questionId" data-improvement-item class="diagnosis-item">
              <h3>{{ index + 1 }}. {{ f.headline }}</h3>
              <p>{{ f.observation }}</p>
              <p><strong>下一步：</strong>{{ f.suggestion }}</p>
              <button type="button" class="text-link" :data-locate="f.questionId" @click="locate(f.questionId)">定位原回答</button>
            </article>
            <p v-if="!improvements.length" class="review-help">本场没有形成可引用的优先补强结论。尚未验证的内容留待后续训练。</p>
          </section>
        </div>

        <section class="plate review-assessment" data-overview aria-labelledby="review-overview-title">
          <h2 id="review-overview-title">详细评估</h2>
          <div v-if="assessment" data-detailed-assessment class="detailed-assessment">
            <section>
              <h3>整体印象</h3>
              <p>{{ assessment.overall.text }}</p>
              <div v-if="assessment.overall.questionIds.length" class="review-actions">
                <button v-for="(qid, index) in assessment.overall.questionIds" :key="qid" type="button" class="text-link" :data-assessment-locate="qid" @click="locate(qid)">查看依据 {{ index + 1 }}</button>
              </div>
            </section>
            <section v-for="section in assessmentSections" :key="section.title">
              <h3>{{ section.title }}</h3>
              <article v-for="(item, index) in section.items" :key="index" class="assessment-paragraph">
                <p>{{ item.text }}</p>
                <div class="review-actions">
                  <button v-for="(qid, evidenceIndex) in item.questionIds" :key="qid" type="button" class="text-link" :data-assessment-locate="qid" @click="locate(qid)">查看依据 {{ evidenceIndex + 1 }}</button>
                </div>
              </article>
              <p v-if="!section.items.length" class="review-help">{{ section.empty }}</p>
            </section>
            <section>
              <h3>下一步行动</h3>
              <ol v-if="assessment.nextSteps.length" class="assessment-actions">
                <li v-for="(item, index) in assessment.nextSteps" :key="index">
                  <p>{{ item.text }}</p>
                  <div class="review-actions">
                    <button v-for="(qid, evidenceIndex) in item.questionIds" :key="qid" type="button" class="text-link" :data-assessment-locate="qid" @click="locate(qid)">查看依据 {{ evidenceIndex + 1 }}</button>
                  </div>
                </li>
              </ol>
              <p v-else class="review-help">本场尚无证据充分的定向行动，可继续作答后再复盘。</p>
            </section>
          </div>
          <p v-else class="review-assessment-body">{{ report.summary }}</p>
          <p v-if="report.overview" class="review-meta">
            {{ report.overview.answeredCount }} 次作答 · {{ report.overview.mainQuestionCount }} 道主问题、{{ report.overview.followUpCount }} 次追问 · {{ endLabels[report.overview.endReason] || '结束原因未记录' }}<span v-if="session.plannedQuestionCount"> · 原计划 {{ session.plannedQuestionCount }} 道主问题</span>
          </p>
          <ol v-if="(!session.sessionType || session.sessionType === 'COMPREHENSIVE') && report.stages?.length" class="review-stages" aria-label="本场四阶段完成情况">
            <li v-for="stage in report.stages || []" :key="stage.id">
              <strong>{{ stage.label }}</strong>
              <span>{{ stageLabels[stage.status] }} · {{ stage.answeredCount }} 次作答</span>
            </li>
          </ol>
          <p class="review-help">未进行或未作答表示本场尚未验证，不算答错。以下仅评价已提交文字；引用不代表经历真实性认证。</p>
        </section>

        <SourceCodeEvidence v-if="session.status === 'REPORT_READY'" :source="report.sourceCode" :questions="report.sourceQuestions" review />
        <ProjectEvidenceMatrix v-if="report.matrix" class="review-matrix" :matrix="report.matrix" source-kind="V3" :source-id="session.id" />

        <section v-if="topicCoverage" class="plate topic-coverage" data-topic-coverage aria-labelledby="topic-coverage-title">
          <div class="topic-coverage-head">
            <h2 id="topic-coverage-title">本场考点回顾</h2>
            <p class="review-help">已问 {{ topicCoverage.askedCount }} · 已答 {{ topicCoverage.answeredCount }} · 新练 {{ topicCoverage.newCount }} · 复习 {{ topicCoverage.reviewCount }}</p>
          </div>
          <ul v-if="topicCoverage.items.length" class="topic-coverage-list">
            <li v-for="item in topicCoverage.items" :key="`${item.pointId}-${item.questionId}`" :data-topic-point="item.pointId">
              <div>
                <span class="review-help">{{ agentTopicLabels[item.theme] || '其他主题' }}</span>
                <h3>{{ item.title }}</h3>
                <p class="review-help">{{ item.review ? '复习' : '新练' }} · {{ item.answered ? '已答' : '未答' }}</p>
                <p v-if="item.seedQuestionId" :data-seed-question="item.seedQuestionId" class="review-help">
                  参考原题：<a v-if="seedUrl(item.seedQuestionUrl)" :href="seedUrl(item.seedQuestionUrl)" target="_blank" rel="noopener noreferrer" class="text-link">{{ item.seedQuestionTitle || item.seedQuestionId }} ↗</a><span v-else>{{ item.seedQuestionTitle || item.seedQuestionId }}</span> · {{ seedDifficulty(item.seedQuestionDifficulty) }}
                </p>
                <p v-else class="review-help">动态出题或历史记录未关联原题素材</p>
              </div>
              <button type="button" class="text-link" :data-topic-locate="item.questionId" @click="locate(item.questionId)">查看原始问答 <ArrowDownRight :size="14" aria-hidden="true" /></button>
            </li>
          </ul>
          <p v-else class="review-help">本场尚无可回顾的已问考点。</p>
        </section>

        <section class="review-groups" aria-labelledby="review-groups-title">
          <div class="review-groups-head">
            <h2 id="review-groups-title">按主问题回顾本场</h2>
            <p class="review-help">展开后逐题查看原问、原答、内容观察与技术依据；主问题和追问分别保留判断。</p>
          </div>
          <details
            v-for="(group, index) in groups"
            :key="group.id"
            class="plate question-group"
            data-question-group
            :open="expanded[group.id]"
            @toggle="expanded[group.id] = ($event.target as HTMLDetailsElement).open"
          >
            <summary>
              <span class="mono q-idx">{{ String(index + 1).padStart(2, '0') }}</span>
              <span class="q-sum-title">{{ index + 1 }}. {{ group.title }}</span>
              <span class="review-help q-sum-count"> · {{ group.entries.length - 1 }} 次追问</span>
            </summary>
            <article v-for="entry in group.entries" :key="entry.question.questionId" :data-answer="entry.question.questionId" tabindex="-1" class="review-entry">
              <h3>{{ entry.question.questionKind === 'FOLLOW_UP' ? '追问' : '主问题' }}：{{ entry.question.content }}</h3>
              <p v-if="entry.question.fallback" class="review-help">本题采用准备阶段的相关备用问题。</p>
              <blockquote v-if="entry.answer"><strong>你的原答：</strong>{{ entry.answer.content }}</blockquote>
              <p v-else class="review-unanswered">未作答，本题尚未验证。</p>
              <template v-if="entry.finding">
                <p class="finding-badge-row">
                  <span
                    class="badge"
                    :class="{
                      'badge-orange': entry.finding.answerStatus === 'PARTIAL',
                      'badge-gray': !entry.finding.answerStatus || entry.finding.answerStatus === 'UNVERIFIED',
                    }"
                  >回答内容：{{ contentLabels[entry.finding.answerStatus || 'UNVERIFIED'] }}</span>
                </p>
                <p>{{ entry.finding.observation }}</p>
                <blockquote v-if="entry.finding.answerQuote"><strong>原答摘录：</strong>“{{ entry.finding.answerQuote }}”</blockquote>
                <p class="review-help">{{ sourceLabel(entry.finding) }}。有来源支持不代表回答正确。</p>
                <p>{{ entry.finding.assessment }}</p>
                <blockquote v-if="entry.finding.sourceQuote"><strong>官方原文：</strong>{{ entry.finding.sourceQuote }}</blockquote>
                <p><strong>改进建议：</strong>{{ entry.finding.suggestion }}</p>
                <dl v-if="entry.finding.terms?.length" class="review-terms">
                  <template v-for="term in entry.finding.terms" :key="term.term">
                    <dt>{{ term.term }}</dt>
                    <dd>{{ term.explanation }}</dd>
                  </template>
                </dl>
                <div v-if="sourceIds(entry.finding).length" class="review-actions">
                  <a v-for="sid in sourceIds(entry.finding)" :key="sid" class="text-link" :href="`#interview-source-${sid}`">{{ session.sources.find(s => s.id === sid)?.title }}</a>
                </div>
              </template>
              <div v-if="entry.answer" class="review-actions">
                <button
                  type="button"
                  class="btn btn-glass btn-sm"
                  :disabled="practiceBusy === entry.question.id"
                  :data-practice-original="entry.question.id"
                  @click="practiceOriginal(entry.question.id)"
                >
                  {{ practiceBusy === entry.question.id ? '正在准备原题…' : '原题重练' }}
                </button>
              </div>
            </article>
          </details>
          <p v-if="!groups.length" class="review-help">本场尚无已问问题，未生成逐题能力判断。</p>
        </section>

        <details v-if="diagnostics.length" class="plate review-disclosure" data-followup-diagnostics>
          <summary>查看追问依据</summary>
          <p class="review-help">以下是当时的追问观察，请结合对应原答与最终逐题复盘核对。</p>
          <article v-for="(item, index) in diagnostics" :key="`${item.answerMessageId}-${index}`" class="diagnosis-item">
            <h3>{{ diagnosisLabels[item.diagnosis.category] }}</h3>
            <blockquote v-if="item.diagnosis.answerQuote"><strong>原答摘录：</strong>“{{ item.diagnosis.answerQuote }}”</blockquote>
            <p v-if="item.diagnosis.coveredPoints.length"><strong>当时识别的要点：</strong>{{ item.diagnosis.coveredPoints.join('；') }}</p>
            <p v-if="item.diagnosis.gap"><strong>待核对：</strong>{{ item.diagnosis.gap }}</p>
            <p v-if="item.diagnosis.nextGoal"><strong>后续考查目标：</strong>{{ item.diagnosis.nextGoal }}</p>
            <p>{{ item.diagnosis.reason }}</p>
            <button type="button" class="text-link" :data-diagnosis-locate="item.questionId" @click="locate(item.questionId)">核对对应原答</button>
          </article>
        </details>

        <details :key="session.id" class="plate review-disclosure" data-review-training>
          <summary>定向补练</summary>
          <p class="review-help">结合本场岗位、项目与原回答生成一道新题。练习结果单独保存，原复盘保持本场记录。</p>
          <div v-for="f in gapTraining" :key="f.questionId" class="diagnosis-item">
            <h3>{{ f.headline }}</h3>
            <div class="review-actions">
              <template v-if="gap(f.questionId)?.status === 'READY'">
                <RouterLink :to="`/practice/${encodeURIComponent(gap(f.questionId)!.caseId)}`" class="btn btn-glass btn-sm" :data-review-gap-continue="f.questionId">继续定向补练</RouterLink>
                <RouterLink v-if="gap(f.questionId)?.latestAttempt" :to="{ path: `/practice/${encodeURIComponent(gap(f.questionId)!.caseId)}`, query: { attemptId: gap(f.questionId)!.latestAttempt!.id } }" class="text-link">查看补练结果</RouterLink>
              </template>
              <button v-else-if="gap(f.questionId)" type="button" class="btn btn-glass btn-sm" @click="recover(gap(f.questionId)!)">查看已保存的补练任务</button>
              <button v-else type="button" class="btn btn-glass btn-sm" :disabled="!!busy" :data-review-gap-create="f.questionId" @click="create(f.questionId)">{{ busy === f.questionId ? '正在生成定向问题…' : '定向补练一道新题' }}</button>
            </div>
          </div>
          <p v-if="!gapTraining.length" class="review-help">当前没有已确认的回答内容缺口，可通过下一场面试继续验证。</p>
          <Notice :message="error" kind="error" />
          <button v-if="error" type="button" class="btn btn-glass btn-sm" @click="recovered">重新读取补练记录</button>
          <ModelRecovery :key="recovery?.operationId" :error="recovery" @recovered="recovered" />
        </details>

        <details class="plate review-disclosure">
          <summary>查看完整原始对话</summary>
          <article v-for="m in session.messages" :key="m.id" class="review-entry">
            <strong>{{ m.role === 'USER' ? '你' : m.kind === 'REPLY' ? '面试官回应' : '面试官' }}</strong>
            <p>{{ m.content }}</p>
          </article>
        </details>
      </div>
    </div>
  </div>
</template>

<style scoped>
.review-prism-shell {
  display: grid;
  gap: 28px;
  min-width: 0;
}

/* 顶部棱面复盘首屏（复刻 .replay-head） */
.replay-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 36px;
  padding: 28px 32px;
  min-width: 0;
}
.replay-head-main {
  flex: 1 1 360px;
  min-width: 0;
  display: grid;
  gap: 12px;
}
.replay-head h1 {
  font-size: clamp(24px, 2.8vw, 36px);
  line-height: 1.24;
  letter-spacing: -0.02em;
  color: var(--ink);
  word-break: keep-all;
  overflow-wrap: break-word;
}
.replay-subtitle {
  font-size: 14px;
  color: var(--ink-2);
  margin: 0;
}
.review-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin-top: 8px;
}
.review-metrics > div {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.58);
  box-shadow: inset 0 0 0 1px rgba(30, 52, 72, 0.06);
  min-width: 0;
}
.review-metrics span {
  color: var(--ink-3);
  font-size: 12px;
  white-space: nowrap;
}
.review-metrics strong {
  font-size: 24px;
  line-height: 1.1;
  font-weight: 600;
  color: var(--ink);
}

.replay-score {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 24px;
}
.replay-score-info {
  min-width: 168px;
  max-width: 260px;
  display: grid;
  gap: 6px;
}
.replay-score-info .fine {
  word-break: keep-all;
  overflow-wrap: break-word;
  line-height: 1.55;
  text-wrap: pretty;
}
.replay-score-big {
  font-size: 46px;
  line-height: 1;
  font-weight: 600;
  letter-spacing: -0.04em;
  color: var(--ink);
}
.replay-score-big small {
  font-size: 18px;
  font-weight: 500;
  color: var(--ink-3);
}
.replay-score-lead {
  font-size: 13.5px;
  color: var(--ink-2);
  margin: 0;
}
.replay-score-hover {
  display: grid;
  gap: 4px;
  padding: 8px 10px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.72);
  box-shadow: inset 0 0 0 1px rgba(30, 52, 72, 0.08);
  font-size: 12.5px;
  line-height: 1.5;
  margin: 0;
}
.replay-score-hover span {
  color: var(--ink-2);
}
.matrix-legend {
  list-style: none;
  padding: 0;
  margin: 4px 0;
  display: grid;
  gap: 5px;
  font-size: 12.5px;
  color: var(--ink-2);
}
.matrix-legend li {
  display: flex;
  align-items: center;
  gap: 8px;
  white-space: nowrap;
}
.matrix-legend i {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  flex: none;
}
.report-gem-box {
  width: 184px;
  height: 184px;
  position: relative;
  flex: none;
}
.report-gem {
  position: absolute;
  inset: 0;
}

/* 主体双栏工作台 */
.review-reading {
  display: grid;
  grid-template-columns: 224px minmax(0, 1fr);
  gap: 24px;
  align-items: start;
  min-width: 0;
}
.review-index {
  position: sticky;
  top: 88px;
  min-width: 0;
  padding: 14px 10px;
  display: grid;
  gap: 4px;
  border-radius: 18px;
}
.review-index h2 {
  color: var(--ink-3);
  font-size: 12px;
  font-weight: 600;
  padding: 4px 10px 8px;
}
.review-index button {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  border: 0;
  border-radius: 11px;
  background: transparent;
  padding: 9px 10px;
  text-align: left;
  font-size: 12.5px;
  color: var(--ink-2);
  transition: background 0.15s ease, color 0.15s ease;
}
.review-index button:hover {
  background: rgba(255, 255, 255, 0.85);
  color: var(--ink);
}
.review-index .index-title {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  flex: 1;
  line-height: 1.45;
}
.index-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--f1);
  flex-shrink: 0;
}
.index-dot.clear { background: var(--f2); }
.index-dot.unverified { background: #9aa8b4; }

.review-detail {
  display: grid;
  gap: 22px;
  min-width: 0;
}
.review-reading :is(p, blockquote, dd) {
  font-size: 14px;
  line-height: 1.8;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  margin-top: 8px;
}
.review-reading h2 {
  font-size: 15.5px;
  font-weight: 600;
  color: var(--ink);
  margin-bottom: 10px;
}
.review-reading h3 {
  font-size: 14px;
  line-height: 1.6;
  overflow-wrap: anywhere;
  color: var(--ink);
}
.review-reading .review-help,
.review-reading .review-meta {
  font-size: 12.5px;
  color: var(--ink-3);
}
.review-reading blockquote {
  border-left: 2px solid rgba(30, 52, 72, 0.22);
  padding-left: 14px;
  margin-inline: 0;
  color: var(--ink);
}
.review-reading summary {
  font-size: 14px;
  line-height: 1.6;
  cursor: pointer;
  min-height: 32px;
  overflow-wrap: anywhere;
}
.review-reading :is(button, a) {
  min-height: 32px;
  display: inline-flex;
  align-items: center;
  font-size: 13.5px;
}

.review-highlights {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 18px;
  align-items: stretch;
}
.review-strengths,
.review-improvements {
  padding: 22px 24px;
  border-radius: 20px;
}
.review-strengths {
  background: linear-gradient(180deg, rgba(241, 251, 248, 0.9), rgba(248, 253, 251, 0.7));
}
.review-strengths h2 {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--success);
}
.review-improvements {
  background: linear-gradient(180deg, rgba(254, 249, 238, 0.9), rgba(255, 252, 246, 0.7));
}
.review-improvements h2 {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--warning);
}
.diagnosis-item + .diagnosis-item {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--line);
}
.diagnosis-item p {
  margin-top: 4px;
  color: var(--ink-2);
}

.review-assessment,
.topic-coverage,
.review-disclosure {
  padding: 22px 24px;
  border-radius: 20px;
}
.detailed-assessment {
  display: grid;
  gap: 20px;
  max-width: 75ch;
}
.assessment-paragraph + .assessment-paragraph {
  margin-top: 14px;
}
.assessment-actions {
  list-style: decimal;
  padding-left: 22px;
  display: grid;
  gap: 12px;
}
.detailed-assessment .review-actions {
  margin-top: 6px;
}
.review-assessment-body {
  max-width: 75ch;
  color: var(--ink-2);
}
.review-stages {
  list-style: none;
  padding: 16px 0 0;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin: 16px 0 0;
  border-top: 1px solid var(--line);
}
.review-stages li {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.56);
  font-size: 13px;
}
.review-stages li span {
  color: var(--ink-2);
  font-size: 12.5px;
}

.topic-coverage-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 16px;
  margin-bottom: 8px;
}
.topic-coverage-head h2 { margin-bottom: 0; }
.topic-coverage-list {
  list-style: none;
  padding: 0;
  margin: 8px 0 0;
}
.topic-coverage-list li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 0;
}
.topic-coverage-list li + li {
  border-top: 1px solid var(--line);
}
.topic-coverage-list li > div { min-width: 0; }
.topic-coverage-list button { flex-shrink: 0; gap: 4px; }
.topic-coverage-list p { margin-top: 4px; }

.review-groups-head {
  margin-bottom: 12px;
}
.review-groups-head h2 { margin-bottom: 4px; }
.question-group {
  padding: 14px 20px;
  border-radius: 16px;
}
.question-group + .question-group {
  margin-top: 10px;
}
.question-group summary {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-weight: 550;
  color: var(--ink);
  list-style: none;
}
.question-group summary::-webkit-details-marker { display: none; }
.q-idx {
  font-size: 12px;
  color: var(--ink-3);
  flex: none;
}
.q-sum-title {
  min-width: 0;
  overflow-wrap: anywhere;
}
.q-sum-count {
  flex: none;
  font-weight: 400;
}
.review-entry {
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px solid var(--line);
}
.review-entry p {
  max-width: 75ch;
}
.review-entry:focus {
  outline: 2px solid var(--f3);
  outline-offset: 6px;
  border-radius: 10px;
}
.review-unanswered {
  color: var(--ink-3);
}
.finding-badge-row {
  margin-top: 12px;
}
.review-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 14px;
  margin-top: 10px;
}
.review-disclosure > summary {
  font-weight: 600;
  color: var(--ink);
}
.review-disclosure .diagnosis-item {
  margin-top: 14px;
}
.review-terms dt {
  font-weight: 600;
  font-size: 13.5px;
  margin-top: 12px;
  color: var(--ink);
}
.review-terms dd {
  margin-left: 0;
  font-size: 13.5px;
  color: var(--ink-2);
}

@media (max-width: 1020px) {
  .replay-head {
    flex-direction: column;
    align-items: flex-start;
  }
  .replay-score {
    width: 100%;
    justify-content: flex-start;
    flex-wrap: wrap;
  }
}
@media (max-width: 960px) {
  .review-reading {
    grid-template-columns: minmax(0, 1fr);
  }
  .review-index {
    position: static;
    display: flex;
    align-items: center;
    overflow-x: auto;
    gap: 6px;
    padding: 10px;
  }
  .review-index h2 {
    flex-shrink: 0;
    padding: 0 8px;
    margin: 0;
  }
  .review-index button {
    flex: 0 0 184px;
  }
}
@media (max-width: 720px) {
  .replay-head {
    padding: 20px;
    gap: 22px;
  }
  .review-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .review-highlights {
    grid-template-columns: minmax(0, 1fr);
  }
  .review-stages {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .topic-coverage-list li {
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
  }
  .replay-score {
    justify-content: center;
  }
  .review-reading :is(button, a) {
    min-height: 44px;
  }
  .review-strengths,
  .review-improvements,
  .review-assessment,
  .topic-coverage,
  .review-disclosure {
    padding: 18px;
  }
}
@media (max-width: 400px) {
  .review-stages {
    grid-template-columns: minmax(0, 1fr);
  }
  .report-gem-box {
    width: 152px;
    height: 152px;
  }
}
</style>
